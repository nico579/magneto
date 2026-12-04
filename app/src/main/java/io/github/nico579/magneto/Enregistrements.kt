package io.github.nico579.magneto

import java.io.File
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.log10

/**
 * Les enregistrements sur le disque : un fichier .m4a par prise, dans le
 * dossier privé de l'application. Son nom est ce que l'utilisateur voit et
 * renomme ; par défaut, la date et l'heure de la prise, qui se trient d'elles-mêmes.
 * Rien ici ne touche à Android : tout se teste sur la JVM.
 */
object Enregistrements {
    const val EXTENSION = "m4a"
    const val TYPE = "audio/mp4"
    /** En dessous, on refuse de commencer : une heure de prise fait environ 58 Mo à 128 kbit/s. */
    const val ESPACE_MIN = 50L * 1024 * 1024
    private const val NOM_MAX = 100
    private val FORMAT_NOM = DateTimeFormatter.ofPattern("yyyy-MM-dd HH.mm.ss")
    private val INTERDITS = Regex("[/\\\\:*?\"<>|\\p{Cntrl}]")

    /** Le fichier d'une nouvelle prise : « 2026-12-04 14.32.05.m4a », suivi de « (2) » si le nom est pris. */
    fun nouveau(dossier: File, maintenant: LocalDateTime): File {
        val base = maintenant.format(FORMAT_NOM)
        var fichier = File(dossier, "$base.$EXTENSION")
        var n = 2
        while (fichier.exists()) fichier = File(dossier, "$base (${n++}).$EXTENSION")
        return fichier
    }

    /** Les prises du dossier, la plus récente d'abord ; exclu : celle en cours d'enregistrement. */
    fun lister(dossier: File, enCours: File? = null): List<File> =
        (dossier.listFiles() ?: emptyArray())
            .filter { it.isFile && it.extension == EXTENSION && it != enCours }
            .sortedWith(compareByDescending<File> { it.lastModified() }.thenByDescending { it.name })

    /**
     * Le nom saisi pour renommer, nettoyé, ou null s'il ne peut pas servir de
     * nom de fichier : vide, trop long, caché (point initial) ou avec un
     * caractère que refusent Android ou un PC qui recevrait le fichier.
     */
    fun nomValide(saisi: String): String? {
        val nom = saisi.trim().removeSuffix(".$EXTENSION").trim()
        if (nom.isEmpty() || nom.length > NOM_MAX || nom.startsWith(".") || INTERDITS.containsMatchIn(nom)) return null
        return nom
    }

    /** La transcription d'une prise : le même nom en .txt, à côté d'elle. */
    fun transcription(fichier: File) = File(fichier.parentFile, "${fichier.nameWithoutExtension}.txt")

    /** Renomme la prise, et sa transcription avec elle ; refuse un nom invalide ou déjà pris par une autre prise. */
    fun renommer(fichier: File, saisi: String): File {
        val nom = nomValide(saisi) ?: throw ErreurTexte(R.string.nom_invalide)
        val cible = File(fichier.parentFile, "$nom.$EXTENSION")
        if (cible == fichier) return fichier
        // Sur un système insensible à la casse, « Note » et « note » sont le même fichier.
        if (cible.exists() && !cible.name.equals(fichier.name, ignoreCase = true)) throw ErreurTexte(R.string.nom_existe, listOf(nom))
        val texte = transcription(fichier)
        if (!fichier.renameTo(cible)) throw ErreurTexte(R.string.nom_impossible)
        if (texte.exists()) texte.renameTo(transcription(cible))
        return cible
    }

    /** Supprime la prise et sa transcription. */
    fun supprimer(fichier: File) {
        fichier.delete()
        transcription(fichier).delete()
    }

    /** La langue à demander à Whisper : celle du téléphone (« fr »), que whisper.cpp remplace par « auto » s'il ne la connaît pas. */
    fun langue(locale: Locale = Locale.getDefault()): String = locale.language.ifEmpty { "auto" }

    /** Une durée lisible : « 0:07 », « 12:34 », « 1:02:03 ». */
    fun duree(millis: Long): String {
        val s = (millis.coerceAtLeast(0) / 1000)
        val h = s / 3600
        val m = (s % 3600) / 60
        val r = s % 60
        // Locale.ROOT : des chiffres latins quelle que soit la langue du téléphone.
        return if (h > 0) String.format(Locale.ROOT, "%d:%02d:%02d", h, m, r)
        else String.format(Locale.ROOT, "%d:%02d", m, r)
    }

    /**
     * Le niveau du vumètre, de 0 à 1, pour l'amplitude crête que donne
     * MediaRecorder (0 à 32767) : l'oreille entend en décibels, l'échelle va
     * donc de -60 dB (silence pratique) à 0 dB (saturation).
     */
    fun niveau(amplitude: Int): Float {
        if (amplitude <= 0) return 0f
        val db = 20 * log10(amplitude.coerceAtMost(32767) / 32767.0)
        return ((db + 60) / 60).toFloat().coerceIn(0f, 1f)
    }
}
