package io.github.nico579.magneto

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import java.io.File

/**
 * Ce que l'écran lit des transcriptions : la prise en cours et son avancement,
 * celles qui attendent. Modifié sur le fil principal seulement, comme
 * Magnetophone.
 */
object Transcriptions {
    enum class Etape { MODELE, TRANSCRIPTION }

    var enCours: File? = null
        internal set
    var etape = Etape.TRANSCRIPTION
        internal set
    var pourcent = 0
        internal set
    internal val attente = ArrayDeque<File>()
    /** Ce qui a fait échouer la dernière transcription, pour l'écran ; il l'efface après l'avoir dit. */
    var erreur: Throwable? = null
    var ecouteur: (() -> Unit)? = null

    fun concerne(f: File) = f == enCours || f in attente

    internal fun prevenir() {
        ecouteur?.invoke()
    }
}

/**
 * La transcription, une prise après l'autre, dans un service de premier plan :
 * Whisper demande à peu près la durée de la prise sur un téléphone moyen, et
 * l'on doit pouvoir éteindre l'écran pendant ce temps. Un verrou de veille
 * partiel garde le processeur éveillé (l'enregistrement, lui, en a un tenu par
 * le système audio). La notification montre l'avancement et offre Annuler.
 */
class ServiceTranscription : Service() {
    companion object {
        private const val AJOUTER = "ajouter"
        private const val ANNULER = "annuler"
        private const val CHEMIN = "chemin"
        private const val CANAL = "transcription"
        private const val NOTIFICATION = 2
        /** Cinq minutes à 16 kHz : 19 Mo par tranche, une coupure de mot possible toutes les cinq minutes. */
        private const val TRANCHE = 5 * 60 * DecodeurAudio.DEBIT

        fun ajouter(context: Context, prise: File) =
            context.startForegroundService(Intent(context, ServiceTranscription::class.java)
                .setAction(AJOUTER).putExtra(CHEMIN, prise.path))

        /** Sans prise : tout arrêter (le bouton de la notification). Avec : cette prise seulement (son menu). */
        fun annuler(context: Context, prise: File? = null) =
            context.startService(Intent(context, ServiceTranscription::class.java)
                .setAction(ANNULER).apply { if (prise != null) putExtra(CHEMIN, prise.path) })
    }

    private val principal = Handler(Looper.getMainLooper())
    @Volatile private var annule = false
    private var travailleur: Thread? = null
    private var verrou: PowerManager.WakeLock? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        premierPlan()
        when (intent?.action) {
            AJOUTER -> {
                val f = File(intent.getStringExtra(CHEMIN) ?: "")
                if (f.isFile && !Transcriptions.concerne(f)) Transcriptions.attente.addLast(f)
                Transcriptions.prevenir()
                demarrer()
            }
            ANNULER -> {
                val f = intent.getStringExtra(CHEMIN)?.let { File(it) }
                if (f == null) Transcriptions.attente.clear() else Transcriptions.attente.remove(f)
                if (f == null || f == Transcriptions.enCours) interrompre(true)
                Transcriptions.prevenir()
                if (travailleur == null) terminer()
            }
            else -> if (travailleur == null) terminer()
        }
        return START_NOT_STICKY
    }

    /** Le drapeau d'abandon, des deux côtés : la boucle Kotlin et le calcul de whisper. */
    private fun interrompre(oui: Boolean) {
        annule = oui
        // Sans bibliothèque native, rien ne tourne côté C, et l'appeler planterait.
        if (Whisper.disponible) Whisper.annuler(oui)
    }

    private fun demarrer() {
        if (travailleur != null) return
        interrompre(false)
        val prise = Transcriptions.attente.removeFirstOrNull() ?: return terminer()
        Transcriptions.enCours = prise
        Transcriptions.pourcent = 0
        Transcriptions.etape = Transcriptions.Etape.TRANSCRIPTION
        Transcriptions.prevenir()
        notifier()
        if (verrou == null) verrou = getSystemService(PowerManager::class.java)
            .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "magneto:transcription").apply {
                setReferenceCounted(false)
                acquire(6 * 3600 * 1000L)
            }
        travailleur = Thread {
            val erreur = try {
                transcrire(prise)
                null
            } catch (e: Abandon) {
                null
            } catch (e: Throwable) {
                e
            }
            principal.post {
                travailleur = null
                Transcriptions.enCours = null
                if (erreur != null) Transcriptions.erreur = erreur
                Transcriptions.prevenir()
                // Annuler a vidé la file : ce qui s'y trouve a été ajouté depuis, on continue.
                if (Transcriptions.attente.isEmpty()) terminer() else demarrer()
            }
        }.apply { name = "transcription"; start() }
    }

    /** Le modèle s'il manque, puis le son tranche par tranche, puis le texte à côté de la prise. */
    private fun transcrire(prise: File) {
        if (!Whisper.disponible) throw ErreurTexte(R.string.transcription_indisponible)
        Modele.telecharger(this, { recus, total ->
            avancer(Transcriptions.Etape.MODELE, (recus * 100 / total).toInt())
        }, { !annule })
        avancer(Transcriptions.Etape.TRANSCRIPTION, 0)
        val contexte = Whisper.charger(Modele.fichier(this).path)
        if (contexte == 0L) {
            // Un modèle qui ne se charge pas ne servira jamais : on le retélécharge la prochaine fois.
            Modele.supprimer(this)
            throw ErreurTexte(R.string.modele_corrompu)
        }
        try {
            val texte = StringBuilder()
            DecodeurAudio(prise).use { audio ->
                val total = (audio.duree * DecodeurAudio.DEBIT / 1_000_000).coerceAtLeast(1)
                val fils = Runtime.getRuntime().availableProcessors().coerceIn(1, 4)
                var faits = 0L
                while (true) {
                    if (annule) throw Abandon()
                    val tranche = audio.lire(TRANCHE) ?: break
                    val r = Whisper.transcrire(contexte, tranche, Enregistrements.langue(), fils) { p ->
                        avancer(Transcriptions.Etape.TRANSCRIPTION, ((faits + tranche.size * p / 100) * 100 / total).toInt())
                    }
                    if (r == -1 || annule) throw Abandon()
                    if (r != 0) throw ErreurTexte(R.string.transcription_echec)
                    for (i in 0 until Whisper.segments(contexte)) {
                        val ligne = String(Whisper.texte(contexte, i), Charsets.UTF_8).trim()
                        if (ligne.isNotEmpty()) texte.append(ligne).append('\n')
                    }
                    faits += tranche.size
                }
            }
            // La prise a pu être supprimée entre-temps : pas de texte orphelin.
            if (!prise.exists()) return
            val cible = Enregistrements.transcription(prise)
            val provisoire = File(cible.parentFile, "${cible.name}.part")
            provisoire.writeText(texte.toString())
            if (!provisoire.renameTo(cible)) {
                provisoire.delete()
                throw ErreurTexte(R.string.transcription_echec)
            }
        } finally {
            Whisper.liberer(contexte)
        }
    }

    /** Depuis le fil de travail : l'avancement passe au fil principal, la notification suit. */
    private fun avancer(etape: Transcriptions.Etape, pourcent: Int) {
        principal.post {
            val p = pourcent.coerceIn(0, 100)
            if (Transcriptions.etape == etape && Transcriptions.pourcent == p) return@post
            Transcriptions.etape = etape
            Transcriptions.pourcent = p
            Transcriptions.prevenir()
            notifier()
        }
    }

    private fun terminer() {
        verrou?.let { if (it.isHeld) it.release() }
        verrou = null
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    /**
     * Depuis Android 15, ces services ont droit à six heures par jour ; au-delà,
     * Android appelle ceci et ferme l'application si le service ne s'arrête pas
     * dans les secondes qui suivent. On abandonne donc tout, proprement.
     */
    override fun onTimeout(startId: Int, fgsType: Int) {
        Transcriptions.attente.clear()
        interrompre(true)
        terminer()
    }

    override fun onDestroy() {
        interrompre(true)
        verrou?.let { if (it.isHeld) it.release() }
        super.onDestroy()
    }

    private fun premierPlan() {
        getSystemService(NotificationManager::class.java).createNotificationChannel(
            NotificationChannel(CANAL, getString(R.string.canal_transcription), NotificationManager.IMPORTANCE_LOW))
        // dataSync jusqu'à Android 14 ; mediaProcessing, prévu pour ce travail, depuis Android 15.
        when {
            Build.VERSION.SDK_INT >= 35 ->
                startForeground(NOTIFICATION, notification(), ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROCESSING)
            Build.VERSION.SDK_INT >= 29 ->
                startForeground(NOTIFICATION, notification(), ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
            else -> startForeground(NOTIFICATION, notification())
        }
    }

    private fun notifier() {
        if (travailleur == null && Transcriptions.enCours == null) return
        getSystemService(NotificationManager::class.java).notify(NOTIFICATION, notification())
    }

    private fun notification(): Notification {
        val ouvrir = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP), PendingIntent.FLAG_IMMUTABLE)
        val annuler = PendingIntent.getService(this, 1, Intent(this, ServiceTranscription::class.java)
            .setAction(ANNULER), PendingIntent.FLAG_IMMUTABLE)
        val nom = Transcriptions.enCours?.nameWithoutExtension ?: ""
        val titre = if (Transcriptions.etape == Transcriptions.Etape.MODELE) getString(R.string.modele_telechargement)
        else getString(R.string.transcription_de, nom)
        return Notification.Builder(this, CANAL)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(titre)
            .setContentText("${Transcriptions.pourcent} %")
            .setProgress(100, Transcriptions.pourcent, false)
            .setContentIntent(ouvrir)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setCategory(Notification.CATEGORY_PROGRESS)
            .addAction(Notification.Action.Builder(null, getString(android.R.string.cancel), annuler).build())
            .build()
    }
}
