package io.github.nico579.magneto

import android.content.Context
import android.media.MediaRecorder
import android.os.Build
import android.os.SystemClock
import java.io.File

/**
 * La prise en cours, une seule à la fois pour tout le processus : l'écran la
 * lit (durée, niveau), le service la commande et la garde en vie écran éteint.
 * Tout se passe sur le fil principal, celui de l'activité comme du service.
 *
 * Format : AAC 128 kbit/s, 44,1 kHz, mono, dans un conteneur MPEG-4 (.m4a),
 * ce que lit n'importe quel téléphone, PC ou Mac. Revers connu du MPEG-4 :
 * l'index du fichier s'écrit à l'arrêt, une prise interrompue par la mort du
 * processus est perdue ; le service de premier plan est là pour l'éviter.
 */
object Magnetophone {
    enum class Etat { ARRETE, ENREGISTRE, PAUSE }

    var etat = Etat.ARRETE
        private set
    /** Le fichier en cours d'écriture, null à l'arrêt. */
    var fichier: File? = null
        private set
    /** Ce qui a empêché la dernière prise de commencer ou d'aboutir, pour l'écran ; il l'efface après l'avoir dit. */
    var erreur: Throwable? = null

    /** Appelé à chaque changement d'état ; l'écran s'y abonne quand il est visible. */
    var ecouteur: (() -> Unit)? = null

    private var recorder: MediaRecorder? = null
    private var cumul = 0L
    private var reprise = 0L

    /** La durée enregistrée, pauses exclues. */
    fun duree(): Long = cumul + if (etat == Etat.ENREGISTRE) SystemClock.elapsedRealtime() - reprise else 0

    /** L'amplitude crête depuis l'appel précédent (0 à 32767), 0 hors enregistrement. */
    fun amplitude(): Int = if (etat != Etat.ENREGISTRE) 0 else try {
        recorder?.maxAmplitude ?: 0
    } catch (e: IllegalStateException) {
        0
    }

    fun demarrer(context: Context, cible: File) {
        check(etat == Etat.ARRETE)
        val dossier = cible.parentFile!!
        if (!dossier.isDirectory && !dossier.mkdirs()) throw ErreurTexte(R.string.erreur_dossier)
        if (dossier.usableSpace < Enregistrements.ESPACE_MIN) throw ErreurTexte(R.string.erreur_espace)
        @Suppress("DEPRECATION")
        val r = if (Build.VERSION.SDK_INT >= 31) MediaRecorder(context) else MediaRecorder()
        try {
            r.setAudioSource(MediaRecorder.AudioSource.MIC)
            r.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
            r.setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
            r.setAudioChannels(1)
            r.setAudioSamplingRate(44_100)
            r.setAudioEncodingBitRate(128_000)
            r.setOutputFile(cible.absolutePath)
            r.prepare()
            r.start()
        } catch (e: Exception) {
            // Micro pris par un appel ou une autre application, le plus souvent.
            r.release()
            cible.delete()
            throw ErreurTexte(R.string.erreur_micro, cause = e)
        }
        recorder = r
        fichier = cible
        cumul = 0
        reprise = SystemClock.elapsedRealtime()
        etat = Etat.ENREGISTRE
        prevenir()
    }

    fun pause() {
        if (etat != Etat.ENREGISTRE) return
        recorder?.pause()
        cumul += SystemClock.elapsedRealtime() - reprise
        etat = Etat.PAUSE
        prevenir()
    }

    fun reprendre() {
        if (etat != Etat.PAUSE) return
        recorder?.resume()
        reprise = SystemClock.elapsedRealtime()
        etat = Etat.ENREGISTRE
        prevenir()
    }

    /** Termine la prise ; rend son fichier, ou null si elle n'a rien donné (trop courte, micro perdu). */
    fun arreter(): File? {
        if (etat == Etat.ARRETE) return null
        val r = recorder
        val f = fichier
        recorder = null
        fichier = null
        etat = Etat.ARRETE
        cumul = 0
        val ok = try {
            r?.stop()
            true
        } catch (e: RuntimeException) {
            // stop() échoue quand aucune donnée n'a été écrite : le fichier est inutilisable.
            erreur = ErreurTexte(R.string.erreur_trop_court, cause = e)
            false
        } finally {
            r?.release()
        }
        if (!ok) f?.delete()
        prevenir()
        return if (ok) f else null
    }

    private fun prevenir() {
        ecouteur?.invoke()
    }
}
