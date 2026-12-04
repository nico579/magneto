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
import android.os.IBinder
import java.time.LocalDateTime

/**
 * Le service de premier plan qui garde la prise en vie quand l'écran s'éteint
 * ou que l'on change d'application : sans lui, Android finit par tuer le
 * processus, et la prise avec. Sa notification, obligatoire, montre la durée
 * et offre Pause et Arrêter. Type « microphone », exigé depuis Android 14
 * pour un service qui enregistre.
 */
class ServiceEnregistrement : Service() {
    companion object {
        private const val DEMARRER = "demarrer"
        private const val PAUSE = "pause"
        private const val REPRENDRE = "reprendre"
        private const val ARRETER = "arreter"
        // Un canal ne change plus d'importance une fois créé : la 0.1.0 avait
        // « enregistrement » en importance basse, d'où un nouveau nom.
        private const val CANAL = "prise"
        private const val ANCIEN_CANAL = "enregistrement"
        private const val NOTIFICATION = 1

        /** Depuis l'écran, au premier plan : seul moment où Android permet d'ouvrir le micro en service. */
        fun demarrer(context: Context) =
            context.startForegroundService(Intent(context, ServiceEnregistrement::class.java).setAction(DEMARRER))

        fun pause(context: Context) = envoyer(context, PAUSE)
        fun reprendre(context: Context) = envoyer(context, REPRENDRE)
        fun arreter(context: Context) = envoyer(context, ARRETER)

        // Le service tourne déjà au premier plan : un simple startService suffit et ne
        // l'oblige pas à rappeler startForeground.
        private fun envoyer(context: Context, action: String) {
            context.startService(Intent(context, ServiceEnregistrement::class.java).setAction(action))
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            DEMARRER -> {
                // startForeground d'abord : Android l'exige dans les secondes qui suivent.
                premierPlan()
                try {
                    Magnetophone.demarrer(this, Enregistrements.nouveau(dossier(this), LocalDateTime.now()))
                    notifier()
                } catch (e: Exception) {
                    Magnetophone.erreur = e
                    Magnetophone.ecouteur?.invoke()
                    terminer()
                }
            }
            PAUSE -> { Magnetophone.pause(); notifier() }
            REPRENDRE -> { Magnetophone.reprendre(); notifier() }
            ARRETER -> { Magnetophone.arreter(); terminer() }
            // Relancé par le système sans intention (START_STICKY) : la prise est
            // déjà perdue avec l'ancien processus, rien à garder au premier plan.
            else -> if (Magnetophone.etat == Magnetophone.Etat.ARRETE) terminer()
        }
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        // Arrêt forcé du service (rare) : finir proprement le fichier plutôt que le perdre.
        Magnetophone.arreter()
        super.onDestroy()
    }

    private fun terminer() {
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    private fun premierPlan() {
        val gestionnaire = getSystemService(NotificationManager::class.java)
        // Importance normale, mais sans son ni vibration : en importance basse,
        // Android range la notification parmi les « silencieuses », sans icône
        // dans la barre d'état et masquée sur l'écran de verrouillage. Après la
        // mise en veille, plus rien ne montrait que la prise tournait.
        gestionnaire.deleteNotificationChannel(ANCIEN_CANAL)
        gestionnaire.createNotificationChannel(
            NotificationChannel(CANAL, getString(R.string.canal_enregistrement), NotificationManager.IMPORTANCE_DEFAULT).apply {
                setSound(null, null)
                enableVibration(false)
                setShowBadge(false)
                lockscreenVisibility = Notification.VISIBILITY_PUBLIC
            })
        if (Build.VERSION.SDK_INT >= 29)
            startForeground(NOTIFICATION, notification(), ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE)
        else startForeground(NOTIFICATION, notification())
    }

    private fun notifier() {
        if (Magnetophone.etat == Magnetophone.Etat.ARRETE) return
        getSystemService(NotificationManager::class.java).notify(NOTIFICATION, notification())
    }

    private fun action(action: String, texte: Int): Notification.Action {
        val intention = PendingIntent.getService(this, action.hashCode(),
            Intent(this, ServiceEnregistrement::class.java).setAction(action), PendingIntent.FLAG_IMMUTABLE)
        return Notification.Action.Builder(null, getString(texte), intention).build()
    }

    private fun notification(): Notification {
        val ouvrir = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP), PendingIntent.FLAG_IMMUTABLE)
        val enPause = Magnetophone.etat == Magnetophone.Etat.PAUSE
        val b = Notification.Builder(this, CANAL)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(getString(if (enPause) R.string.etat_pause else R.string.etat_enregistrement))
            .setContentIntent(ouvrir)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setCategory(Notification.CATEGORY_SERVICE)
            .setVisibility(Notification.VISIBILITY_PUBLIC)
        if (enPause) {
            b.setContentText(Enregistrements.duree(Magnetophone.duree()))
            b.addAction(action(REPRENDRE, R.string.reprendre))
        } else {
            // Le chronomètre de la notification avance seul, sans réveiller l'application.
            b.setUsesChronometer(true).setShowWhen(true).setWhen(System.currentTimeMillis() - Magnetophone.duree())
            b.addAction(action(PAUSE, R.string.pause))
        }
        b.addAction(action(ARRETER, R.string.arreter))
        if (Build.VERSION.SDK_INT >= 31) b.setForegroundServiceBehavior(Notification.FOREGROUND_SERVICE_IMMEDIATE)
        return b.build()
    }
}

/** Le dossier des enregistrements, privé à l'application. */
fun dossier(context: Context) = java.io.File(context.filesDir, "enregistrements")
