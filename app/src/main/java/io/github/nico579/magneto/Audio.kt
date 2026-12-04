package io.github.nico579.magneto

import android.media.AudioFormat
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import java.io.Closeable
import java.io.File
import java.nio.ByteOrder

/**
 * Rééchantillonnage linéaire au fil de l'eau, d'un débit à un autre (44 100 Hz
 * vers les 16 000 Hz qu'attend whisper). La position fractionnaire et le
 * dernier échantillon passent d'un bloc au suivant : découper l'entrée ne
 * change pas la sortie. Linéaire suffit pour de la voix, dont l'énergie tient
 * sous 8 kHz ; whisper n'y perd rien de mesurable.
 */
class Reechantillonneur(private val entree: Int, private val sortie: Int) {
    private val pas = entree.toDouble() / sortie
    /** Position du prochain échantillon de sortie, comptée depuis le dernier échantillon du bloc précédent. */
    private var position = 0.0
    private var precedent = 0f
    private var premier = true

    fun pousser(bloc: FloatArray, n: Int = bloc.size): FloatArray {
        if (n == 0) return FloatArray(0)
        if (premier) {
            // Le tout premier échantillon tombe pile sur l'entrée 0.
            precedent = bloc[0]
            position = 1.0
            premier = false
        }
        // Indice 0 = precedent, indices 1..n = bloc[0..n-1].
        val resultat = FloatArray(((n - position) / pas).toInt() + 2)
        var k = 0
        while (position <= n) {
            val i = position.toInt()
            val f = (position - i).toFloat()
            val a = if (i == 0) precedent else bloc[i - 1]
            val b = if (i >= n) a else bloc[i]
            resultat[k++] = a + (b - a) * f
            position += pas
        }
        precedent = bloc[n - 1]
        position -= n
        return resultat.copyOf(k)
    }
}

/**
 * Où couper le son sans trancher un mot : au milieu du passage le plus calme,
 * long de `largeur` trames de `trame` échantillons, parmi les `fenetre` derniers
 * échantillons. Dix trames de 20 ms font 200 ms : une pause de cette longueur se
 * trouve presque toujours en dix secondes de parole, alors qu'une trame seule
 * tomberait volontiers dans le silence d'un « p » ou d'un « t », au milieu du
 * mot. Un son trop court pour un tel passage n'est pas coupé.
 */
fun pointDeCoupe(son: FloatArray, fenetre: Int = 10 * DecodeurAudio.DEBIT,
                 trame: Int = DecodeurAudio.DEBIT / 50, largeur: Int = 10): Int {
    val debut = maxOf(0, son.size - fenetre)
    val trames = (son.size - debut) / trame
    if (trames < largeur) return son.size
    val energie = DoubleArray(trames) { t ->
        var s = 0.0
        for (i in debut + t * trame until debut + (t + 1) * trame) s += son[i].toDouble() * son[i]
        s
    }
    var premiere = 0
    var plusCalme = Double.MAX_VALUE
    for (p in 0..trames - largeur) {
        var s = 0.0
        for (t in p until p + largeur) s += energie[t]
        if (s < plusCalme) {
            plusCalme = s
            premiere = p
        }
    }
    return debut + premiere * trame + largeur * trame / 2
}

/**
 * Le son d'une prise, décodé par l'Android (MediaExtractor et MediaCodec),
 * ramené en mono et à 16 kHz, et rendu par tranches : une heure entière
 * pèserait 230 Mo en mémoire.
 */
class DecodeurAudio(fichier: File) : Closeable {
    companion object {
        const val DEBIT = 16_000
    }

    private val extracteur = MediaExtractor()
    private val codec: MediaCodec
    private var canaux: Int
    private var reech: Reechantillonneur
    private val infos = MediaCodec.BufferInfo()
    private var finEntree = false
    private var finSortie = false
    private var enAttente = FloatArray(0)
    /** La durée annoncée par le fichier, en microsecondes (0 si inconnue). */
    val duree: Long

    init {
        extracteur.setDataSource(fichier.path)
        val piste = (0 until extracteur.trackCount).firstOrNull {
            extracteur.getTrackFormat(it).getString(MediaFormat.KEY_MIME)?.startsWith("audio/") == true
        } ?: throw ErreurTexte(R.string.transcription_illisible)
        extracteur.selectTrack(piste)
        val format = extracteur.getTrackFormat(piste)
        duree = if (format.containsKey(MediaFormat.KEY_DURATION)) format.getLong(MediaFormat.KEY_DURATION) else 0
        canaux = format.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
        reech = Reechantillonneur(format.getInteger(MediaFormat.KEY_SAMPLE_RATE), DEBIT)
        codec = MediaCodec.createDecoderByType(format.getString(MediaFormat.KEY_MIME)!!)
        codec.configure(format, null, null, 0)
        codec.start()
    }

    /**
     * La tranche suivante, d'au plus max échantillons à 16 kHz, ou null à la fin
     * du fichier. Une tranche pleine se coupe dans une pause (pointDeCoupe) : le
     * son d'après passe en tête de la suivante, aucun mot n'est tranché en deux.
     */
    fun lire(max: Int): FloatArray? {
        val tranche = FloatArrayBuilder(max)
        tranche.ajouter(enAttente, 0, enAttente.size)
        enAttente = FloatArray(0)
        while (tranche.taille < max && !finSortie) {
            if (!finEntree) nourrir()
            val sortie = codec.dequeueOutputBuffer(infos, 10_000)
            when {
                sortie == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                    val f = codec.outputFormat
                    canaux = f.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                    reech = Reechantillonneur(f.getInteger(MediaFormat.KEY_SAMPLE_RATE), DEBIT)
                    if (f.containsKey(MediaFormat.KEY_PCM_ENCODING) &&
                        f.getInteger(MediaFormat.KEY_PCM_ENCODING) != AudioFormat.ENCODING_PCM_16BIT)
                        throw ErreurTexte(R.string.transcription_illisible)
                }
                sortie >= 0 -> {
                    val tampon = codec.getOutputBuffer(sortie)!!
                    tampon.position(infos.offset)
                    tampon.limit(infos.offset + infos.size)
                    val pcm = tampon.order(ByteOrder.nativeOrder()).asShortBuffer()
                    val images = pcm.remaining() / canaux
                    val mono = FloatArray(images)
                    for (i in 0 until images) {
                        var somme = 0f
                        for (c in 0 until canaux) somme += pcm.get(i * canaux + c)
                        mono[i] = somme / canaux / 32768f
                    }
                    codec.releaseOutputBuffer(sortie, false)
                    if (infos.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) finSortie = true
                    val r = reech.pousser(mono)
                    val place = max - tranche.taille
                    if (r.size <= place) tranche.ajouter(r, 0, r.size)
                    else {
                        tranche.ajouter(r, 0, place)
                        enAttente = r.copyOfRange(place, r.size)
                    }
                }
            }
        }
        if (tranche.taille == 0 && finSortie) return null
        val son = tranche.tableau()
        // Rien derrière : la fin du fichier, à garder entière.
        if (son.size < max || (finSortie && enAttente.isEmpty())) return son
        val coupe = pointDeCoupe(son)
        enAttente = son.copyOfRange(coupe, son.size) + enAttente
        return son.copyOf(coupe)
    }

    private fun nourrir() {
        val entree = codec.dequeueInputBuffer(10_000)
        if (entree < 0) return
        val tampon = codec.getInputBuffer(entree)!!
        val n = extracteur.readSampleData(tampon, 0)
        if (n < 0) {
            codec.queueInputBuffer(entree, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
            finEntree = true
        } else {
            codec.queueInputBuffer(entree, 0, n, extracteur.sampleTime, 0)
            extracteur.advance()
        }
    }

    override fun close() {
        try {
            codec.stop()
        } catch (e: IllegalStateException) {
            // Déjà arrêté par une erreur de décodage.
        }
        codec.release()
        extracteur.release()
    }
}

/** Un tableau de flottants qui grandit sans passer par des Float en boîte. */
class FloatArrayBuilder(capacite: Int) {
    private var donnees = FloatArray(maxOf(capacite, 16))
    var taille = 0
        private set

    fun ajouter(source: FloatArray, debut: Int, n: Int) {
        if (taille + n > donnees.size) donnees = donnees.copyOf(maxOf(donnees.size * 2, taille + n))
        System.arraycopy(source, debut, donnees, taille, n)
        taille += n
    }

    fun tableau(): FloatArray = donnees.copyOf(taille)
}
