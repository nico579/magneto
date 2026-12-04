package io.github.nico579.magneto

import android.content.Context
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

/**
 * Le modèle de Whisper, téléchargé une fois depuis le dépôt de whisper.cpp
 * sur Hugging Face et gardé dans le dossier privé de l'application.
 *
 * « base » quantifié en 5 bits : 60 Mo, le compromis du téléphone moyen. Le
 * fichier est épinglé à une révision du dépôt, et sa taille et son SHA-256
 * sont écrits ici : Hugging Face redirige vers un CDN dont l'hôte change, et
 * c'est l'empreinte, pas l'adresse, qui garantit ce que l'on charge.
 */
object Modele {
    const val NOM = "ggml-base-q5_1.bin"
    private const val REVISION = "5359861c739e955e79d9a303bcbc70fb988958b1"
    const val URL_MODELE = "https://huggingface.co/ggerganov/whisper.cpp/resolve/$REVISION/$NOM"
    const val OCTETS = 59_707_625L
    const val SHA256 = "422f1ae452ade6f30a004d7e5c6a43195e4433bc370bf23fac9cc591f01a8898"

    fun fichier(context: Context) = File(File(context.filesDir, "modeles"), NOM)

    fun present(context: Context) = fichier(context).let { it.isFile && it.length() == OCTETS }

    /**
     * Télécharge le modèle s'il manque ; suivi(reçus, total) ; continuer()
     * faux abandonne. Le fichier n'est mis en place qu'une fois vérifié.
     */
    fun telecharger(context: Context, suivi: (Long, Long) -> Unit, continuer: () -> Boolean,
                    ouvrir: (URL) -> HttpURLConnection = { it.openConnection() as HttpURLConnection }) {
        if (present(context)) return
        val cible = fichier(context)
        val dossier = cible.parentFile!!
        if (!dossier.isDirectory && !dossier.mkdirs()) throw IOException("dossier $dossier")
        if (dossier.usableSpace < OCTETS + Enregistrements.ESPACE_MIN) throw ErreurTexte(R.string.modele_espace)
        val provisoire = File(dossier, "$NOM.part")
        val c = connexion(URL(URL_MODELE), ouvrir)
        try {
            val h = MessageDigest.getInstance("SHA-256")
            var recus = 0L
            provisoire.outputStream().use { sortie ->
                c.inputStream.use { entree ->
                    val bloc = ByteArray(65536)
                    while (true) {
                        if (!continuer()) throw Abandon()
                        val n = entree.read(bloc)
                        if (n < 0) break
                        recus += n
                        if (recus > OCTETS) throw ErreurTexte(R.string.modele_corrompu)
                        sortie.write(bloc, 0, n)
                        h.update(bloc, 0, n)
                        suivi(recus, OCTETS)
                    }
                }
            }
            if (recus != OCTETS || MiseAJour.hex(h.digest()) != SHA256) throw ErreurTexte(R.string.modele_corrompu)
            if (!provisoire.renameTo(cible)) throw IOException("renommage $provisoire")
        } finally {
            c.disconnect()
            provisoire.delete()
        }
    }

    /** HTTPS de bout en bout, redirections suivies à la main (au plus 6), délais bornés. */
    private fun connexion(depart: URL, ouvrir: (URL) -> HttpURLConnection): HttpURLConnection {
        var url = depart
        repeat(6) {
            if (url.protocol != "https") throw ErreurTexte(R.string.modele_indisponible)
            val c = ouvrir(url)
            c.connectTimeout = 15_000
            c.readTimeout = 30_000
            c.instanceFollowRedirects = false
            c.setRequestProperty("User-Agent", MiseAJour.AGENT)
            val code = try {
                c.responseCode
            } catch (e: IOException) {
                c.disconnect()
                throw ErreurTexte(R.string.modele_indisponible, cause = e)
            }
            if (code in listOf(301, 302, 303, 307, 308)) {
                val suivante = c.getHeaderField("Location")
                c.disconnect()
                url = URL(url, suivante ?: throw ErreurTexte(R.string.modele_indisponible))
            } else {
                if (code != 200) {
                    c.disconnect()
                    throw ErreurTexte(R.string.modele_indisponible)
                }
                return c
            }
        }
        throw ErreurTexte(R.string.modele_indisponible)
    }

    fun supprimer(context: Context) {
        fichier(context).delete()
    }
}
