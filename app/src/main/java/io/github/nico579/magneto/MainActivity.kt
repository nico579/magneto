package io.github.nico579.magneto

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.app.KeyguardManager
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.Typeface
import android.media.MediaMetadataRetriever
import android.media.MediaPlayer
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.provider.Settings
import android.text.InputType
import android.text.format.DateUtils
import android.text.format.Formatter
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.BaseAdapter
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.PopupMenu
import android.widget.ProgressBar
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.TextView
import android.widget.Toast
import androidx.core.content.FileProvider
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import kotlin.math.roundToInt

/**
 * L'écran unique : en haut le magnétophone (chronomètre, vumètre, bouton
 * rouge et pause), en dessous les prises, la plus récente d'abord ; une prise
 * touchée se lit dans la barre du bas. L'interface est construite en code,
 * sans gabarit XML, comme celle de hike2gpx.
 */
class MainActivity : Activity() {
    private companion object {
        const val PERMISSIONS = 1
        const val EXPORTER = 2
        const val FOND = 0xff121212.toInt()
        const val TEXTE = 0xffeeeeee.toInt()
        const val GRIS = 0xff9e9e9e.toInt()
        const val ALERTE = 0xffffa000.toInt()
    }

    private lateinit var chrono: TextView
    private lateinit var etat: TextView
    private lateinit var vumetre: Vumetre
    private lateinit var boutonEnregistrer: BoutonRond
    private lateinit var boutonPause: BoutonRond
    private lateinit var adaptateur: Adaptateur
    private lateinit var barreLecteur: LinearLayout
    private lateinit var lecteurNom: TextView
    private lateinit var lecteurTemps: TextView
    private lateinit var lecteurPosition: SeekBar
    private lateinit var boutonLecture: BoutonRond
    private lateinit var zonePrivee: LinearLayout
    private lateinit var texteVerrouille: TextView
    private lateinit var boutonMenuGeneral: View
    /** Vrai pendant une prise, pause comprise : l'écran s'affiche par-dessus le verrouillage. */
    private var modePrise = false
    /** Vrai pendant que ça enregistre, pas en pause : l'écran reste allumé. */
    private var ecranAllume = false
    /** Vrai quand le téléphone est verrouillé : les prises et le menu sont cachés. */
    private var masque = false

    private val principal = Handler(Looper.getMainLooper())
    private val calculs = Executors.newSingleThreadExecutor()
    /** Les durées déjà lues, par chemin, date et taille : la liste se redessine sans relire les fichiers. */
    private val durees = ConcurrentHashMap<String, Long>()
    private var prises: List<File> = emptyList()
    private var lecteur: MediaPlayer? = null
    private var enLecture: File? = null
    private var glisse = false
    /** Un message d'erreur qui reste affiché jusqu'au prochain geste. */
    private var message: String? = null
    private var dernierEtat = Magnetophone.etat
    private var aExporter: File? = null
    private var apkEnAttente: File? = null
    private var attenteAutorisation = false

    private fun dp(n: Int) = (n * resources.displayMetrics.density).roundToInt()

    // --- Construction de l'écran ---

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Bord à bord sur tous les Android, comme l'impose Android 15 : la marge
        // vient des encarts (barre d'état, barre de navigation, encoche).
        WindowCompat.setDecorFitsSystemWindows(window, false)
        @Suppress("DEPRECATION")
        if (Build.VERSION.SDK_INT < 35) {
            window.statusBarColor = Color.TRANSPARENT
            window.navigationBarColor = Color.TRANSPARENT
        }
        val racine = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(FOND)
        }
        ViewCompat.setOnApplyWindowInsetsListener(racine) { v, encarts ->
            val b = encarts.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout())
            v.setPadding(b.left + dp(16), b.top + dp(8), b.right + dp(16), b.bottom + dp(8))
            WindowInsetsCompat.CONSUMED
        }

        val entete = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL }
        entete.addView(texte(getString(R.string.app_name), 22f, TEXTE).apply { typeface = Typeface.DEFAULT_BOLD })
        // La version installée, sur la ligne de base du titre : on sait d'un coup
        // d'œil si la mise à jour est passée.
        entete.addView(texte(versionInstallee(), 14f, GRIS),
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginStart = dp(8) })
        boutonMenuGeneral = boutonMenu { menuGeneral(it) }
        entete.addView(boutonMenuGeneral, LinearLayout.LayoutParams(dp(48), dp(48)))
        racine.addView(entete)

        chrono = texte("0:00", 64f, TEXTE).apply {
            typeface = Typeface.create("sans-serif-light", Typeface.NORMAL)
            fontFeatureSettings = "tnum"
            gravity = Gravity.CENTER
        }
        racine.addView(chrono, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
            .apply { topMargin = dp(16) })
        etat = texte("", 14f, GRIS).apply { gravity = Gravity.CENTER; minLines = 2 }
        racine.addView(etat, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))

        vumetre = Vumetre(this)
        racine.addView(vumetre, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(10))
            .apply { setMargins(dp(24), dp(12), dp(24), 0) })

        val commandes = LinearLayout(this).apply { gravity = Gravity.CENTER }
        boutonPause = BoutonRond(this, BoutonRond.Genre.PAUSE).apply { setOnClickListener { basculerPause() } }
        boutonEnregistrer = BoutonRond(this, BoutonRond.Genre.ENREGISTRER).apply { setOnClickListener { basculerEnregistrement() } }
        commandes.addView(boutonPause, LinearLayout.LayoutParams(dp(56), dp(56)))
        commandes.addView(boutonEnregistrer, LinearLayout.LayoutParams(dp(84), dp(84)).apply { setMargins(dp(28), 0, dp(28), 0) })
        // Un vide de la taille du bouton pause, pour que le bouton rouge reste au centre.
        commandes.addView(View(this), LinearLayout.LayoutParams(dp(56), dp(56)))
        racine.addView(commandes, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
            .apply { topMargin = dp(20) })

        // Les prises, cachées tant que le téléphone est verrouillé (voir majVerrouillage).
        zonePrivee = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        zonePrivee.addView(texte(getString(R.string.enregistrements), 14f, GRIS).apply { typeface = Typeface.DEFAULT_BOLD },
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
                .apply { setMargins(0, dp(24), 0, dp(4)) })
        val zoneListe = FrameLayout(this)
        val liste = ListView(this)
        val vide = texte(getString(R.string.aucun_enregistrement), 14f, GRIS).apply {
            gravity = Gravity.CENTER
            setPadding(dp(24), dp(24), dp(24), dp(24))
        }
        adaptateur = Adaptateur()
        liste.adapter = adaptateur
        liste.emptyView = vide
        liste.setOnItemClickListener { _, _, position, _ -> lire(prises[position]) }
        zoneListe.addView(liste)
        zoneListe.addView(vide)
        zonePrivee.addView(zoneListe, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        racine.addView(zonePrivee, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        texteVerrouille = texte(getString(R.string.verrouille), 14f, GRIS).apply {
            gravity = Gravity.CENTER
            setPadding(dp(24), dp(32), dp(24), dp(24))
            visibility = View.GONE
        }
        racine.addView(texteVerrouille, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))

        barreLecteur = construireLecteur()
        racine.addView(barreLecteur)

        setContentView(racine)
        rafraichir()
        majLecteur()
        verifierMajAuLancement()
    }

    private fun texte(contenu: String, taille: Float, couleur: Int) = TextView(this).apply {
        text = contenu
        textSize = taille
        setTextColor(couleur)
    }

    private fun boutonMenu(action: (View) -> Unit) = texte("⋮", 24f, TEXTE).apply {
        gravity = Gravity.CENTER
        contentDescription = getString(R.string.menu)
        isClickable = true
        isFocusable = true
        setOnClickListener(action)
    }

    private fun construireLecteur(): LinearLayout {
        val barre = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(8), dp(8), dp(8), dp(4))
            setBackgroundColor(0xff1e1e1e.toInt())
        }
        lecteurNom = texte("", 14f, TEXTE).apply { maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END }
        barre.addView(lecteurNom)
        val ligne = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL }
        boutonLecture = BoutonRond(this, BoutonRond.Genre.LECTURE).apply { setOnClickListener { basculerLecture() } }
        ligne.addView(boutonLecture, LinearLayout.LayoutParams(dp(44), dp(44)))
        lecteurPosition = SeekBar(this).apply {
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(s: SeekBar, position: Int, parUtilisateur: Boolean) {
                    if (parUtilisateur) afficherTemps(position.toLong())
                }
                override fun onStartTrackingTouch(s: SeekBar) { glisse = true }
                override fun onStopTrackingTouch(s: SeekBar) {
                    glisse = false
                    lecteur?.seekTo(s.progress)
                    majPosition()
                }
            })
        }
        ligne.addView(lecteurPosition, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        lecteurTemps = texte("", 13f, GRIS).apply { fontFeatureSettings = "tnum" }
        ligne.addView(lecteurTemps)
        barre.addView(ligne)
        return barre
    }

    // --- Cycle de vie ---

    override fun onResume() {
        super.onResume()
        Magnetophone.ecouteur = { majEtat() }
        Transcriptions.ecouteur = { majTranscriptions() }
        majEtat()
        rafraichir()
        majTranscriptions()
        if (attenteAutorisation) {
            attenteAutorisation = false
            if (packageManager.canRequestPackageInstalls()) installerMaj()
            else Toast.makeText(this, R.string.maj_autorisation_refusee, Toast.LENGTH_LONG).show()
        }
    }

    override fun onPause() {
        Magnetophone.ecouteur = null
        Transcriptions.ecouteur = null
        principal.removeCallbacks(tic)
        super.onPause()
    }

    override fun onDestroy() {
        lecteur?.release()
        lecteur = null
        calculs.shutdownNow()
        super.onDestroy()
    }

    /** Le battement de l'écran : chronomètre et vumètre pendant la prise, position pendant la lecture. */
    private val tic = object : Runnable {
        override fun run() {
            majChrono()
            if (Magnetophone.etat == Magnetophone.Etat.ENREGISTRE)
                vumetre.mesurer(Enregistrements.niveau(Magnetophone.amplitude()))
            majPosition()
            // Le déverrouillage ne prévient pas l'écran affiché par-dessus : on le guette ici.
            majVerrouillage()
            if (Magnetophone.etat != Magnetophone.Etat.ARRETE || lecteur?.isPlaying == true) principal.postDelayed(this, 50)
        }
    }

    private fun relancerTic() {
        principal.removeCallbacks(tic)
        principal.post(tic)
    }

    /**
     * Tant que ça enregistre, l'écran reste allumé : le chronomètre et le
     * vumètre restent sous les yeux, au lieu qu'Android baisse puis éteigne
     * l'écran au bout de son délai de veille. En pause, plus rien ne bouge :
     * l'écran se met en veille comme d'habitude. Le bouton marche-arrêt
     * l'éteint toujours, et la prise continue.
     *
     * Pendant toute la prise, pause comprise, l'écran rallumé s'affiche
     * par-dessus le verrouillage, comme celui d'un appel : on voit le
     * chronomètre et l'on peut reprendre ou arrêter sans déverrouiller. Mais
     * tant que le téléphone est verrouillé, les prises et le menu sont cachés :
     * personne ne doit pouvoir les écouter, les partager ou les supprimer sans
     * le code.
     */
    private fun majVerrouillage() {
        val enregistre = Magnetophone.etat == Magnetophone.Etat.ENREGISTRE
        if (enregistre != ecranAllume) {
            ecranAllume = enregistre
            if (enregistre) window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            else window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
        val prise = Magnetophone.etat != Magnetophone.Etat.ARRETE
        if (prise != modePrise) {
            modePrise = prise
            if (Build.VERSION.SDK_INT >= 27) setShowWhenLocked(prise) else drapeauVerrouillage(prise)
        }
        val verrouille = getSystemService(KeyguardManager::class.java).isKeyguardLocked
        if (verrouille != masque) {
            masque = verrouille
            zonePrivee.visibility = if (masque) View.GONE else View.VISIBLE
            texteVerrouille.visibility = if (masque) View.VISIBLE else View.GONE
            boutonMenuGeneral.visibility = if (masque) View.INVISIBLE else View.VISIBLE
            majLecteur()
        }
    }

    /** Android 8.0 seul : setShowWhenLocked n'existe qu'à partir de 8.1. */
    @Suppress("DEPRECATION")
    private fun drapeauVerrouillage(actif: Boolean) {
        if (actif) window.addFlags(WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED)
        else window.clearFlags(WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED)
    }

    // --- Enregistrement ---

    private fun majEtat() {
        majVerrouillage()
        val e = Magnetophone.etat
        Magnetophone.erreur?.let {
            message = texte(it)
            Magnetophone.erreur = null
        }
        boutonEnregistrer.actif = e != Magnetophone.Etat.ARRETE
        boutonEnregistrer.contentDescription = getString(if (e == Magnetophone.Etat.ARRETE) R.string.enregistrer else R.string.arreter)
        boutonPause.visibility = if (e == Magnetophone.Etat.ARRETE) View.INVISIBLE else View.VISIBLE
        boutonPause.actif = e == Magnetophone.Etat.ENREGISTRE
        boutonPause.contentDescription = getString(if (e == Magnetophone.Etat.PAUSE) R.string.reprendre else R.string.pause)
        etat.setTextColor(if (message != null) ALERTE else GRIS)
        etat.text = message ?: getString(when (e) {
            Magnetophone.Etat.ARRETE -> R.string.etat_pret
            Magnetophone.Etat.ENREGISTRE -> R.string.etat_enregistrement
            Magnetophone.Etat.PAUSE -> R.string.etat_pause
        })
        if (e == Magnetophone.Etat.ARRETE) vumetre.vider()
        if (e != dernierEtat) {
            dernierEtat = e
            rafraichir()
        }
        majChrono()
        relancerTic()
    }

    private fun majChrono() {
        chrono.text = Enregistrements.duree(Magnetophone.duree())
        // En pause, le chronomètre clignote, comme l'afficheur d'un magnétophone.
        chrono.alpha = if (Magnetophone.etat == Magnetophone.Etat.PAUSE && SystemClock.uptimeMillis() / 500 % 2 == 0L) 0.3f else 1f
    }

    private fun basculerEnregistrement() {
        message = null
        if (Magnetophone.etat != Magnetophone.Etat.ARRETE) {
            ServiceEnregistrement.arreter(this)
            return
        }
        val manquantes = buildList {
            add(Manifest.permission.RECORD_AUDIO)
            // La notification du service ; refusée, la prise se fait quand même.
            if (Build.VERSION.SDK_INT >= 33) add(Manifest.permission.POST_NOTIFICATIONS)
        }.filter { checkSelfPermission(it) != PackageManager.PERMISSION_GRANTED }
        if (manquantes.isNotEmpty()) requestPermissions(manquantes.toTypedArray(), PERMISSIONS)
        else commencer()
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode != PERMISSIONS) return
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) commencer()
        else AlertDialog.Builder(this)
            .setMessage(R.string.micro_refuse)
            .setPositiveButton(R.string.reglages) { _, _ ->
                startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$packageName")))
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    private fun commencer() {
        arreterLecture()
        try {
            ServiceEnregistrement.demarrer(this)
        } catch (e: Exception) {
            message = getString(R.string.erreur_micro)
            majEtat()
        }
    }

    private fun basculerPause() {
        when (Magnetophone.etat) {
            Magnetophone.Etat.ENREGISTRE -> ServiceEnregistrement.pause(this)
            Magnetophone.Etat.PAUSE -> ServiceEnregistrement.reprendre(this)
            Magnetophone.Etat.ARRETE -> {}
        }
    }

    // --- Liste des prises ---

    private fun rafraichir() {
        prises = Enregistrements.lister(dossier(this), Magnetophone.fichier)
        if (enLecture != null && enLecture !in prises) arreterLecture()
        adaptateur.notifyDataSetChanged()
    }

    /** La durée d'une prise, lue une fois en arrière-plan ; null tant qu'elle n'est pas connue. */
    private fun dureeDe(f: File): Long? {
        val cle = "${f.path}|${f.lastModified()}|${f.length()}"
        durees[cle]?.let { return it }
        durees[cle] = -2 // en cours de lecture
        calculs.execute {
            val ms = try {
                val r = MediaMetadataRetriever()
                try {
                    r.setDataSource(f.path)
                    r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: -1
                } finally {
                    r.release()
                }
            } catch (e: Exception) {
                -1L
            }
            durees[cle] = ms
            principal.post { if (!isDestroyed) adaptateur.notifyDataSetChanged() }
        }
        return null
    }

    private inner class Adaptateur : BaseAdapter() {
        override fun getCount() = prises.size
        override fun getItem(position: Int) = prises[position]
        override fun getItemId(position: Int) = prises[position].hashCode().toLong()

        override fun getView(position: Int, recyclee: View?, parent: ViewGroup): View {
            val ligne = (recyclee as? LinearLayout) ?: nouvelleLigne()
            val f = prises[position]
            val nom = ligne.getChildAt(0) as LinearLayout
            (nom.getChildAt(0) as TextView).text = f.nameWithoutExtension
            val duree = dureeDe(f)?.takeIf { it >= 0 }?.let { Enregistrements.duree(it) } ?: "…"
            (nom.getChildAt(1) as TextView).text = listOfNotNull(duree,
                Formatter.formatShortFileSize(this@MainActivity, f.length()),
                DateUtils.formatDateTime(this@MainActivity, f.lastModified(),
                    DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_SHOW_TIME or DateUtils.FORMAT_ABBREV_MONTH),
                etatTranscription(f)
            ).joinToString("  ·  ")
            ligne.setBackgroundColor(if (f == enLecture) 0xff1e2a30.toInt() else Color.TRANSPARENT)
            ligne.getChildAt(1).setOnClickListener { menuPrise(it, f) }
            return ligne
        }

        private fun nouvelleLigne(): LinearLayout {
            val ligne = LinearLayout(this@MainActivity).apply {
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(4), dp(10), 0, dp(10))
            }
            val nom = LinearLayout(this@MainActivity).apply { orientation = LinearLayout.VERTICAL }
            nom.addView(texte("", 16f, TEXTE).apply { maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END })
            nom.addView(texte("", 13f, GRIS))
            ligne.addView(nom, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            // Le bouton ⋮ prend son propre clic : la ligne, elle, lance la lecture.
            ligne.addView(boutonMenu {}.apply { isFocusable = false }, LinearLayout.LayoutParams(dp(48), dp(48)))
            return ligne
        }
    }

    /** Ce que la ligne dit de la transcription : avancement, attente, ou « texte » quand elle existe. */
    private fun etatTranscription(f: File): String? = when {
        f == Transcriptions.enCours -> getString(
            if (Transcriptions.etape == Transcriptions.Etape.MODELE) R.string.ligne_modele else R.string.ligne_transcription,
            Transcriptions.pourcent)
        f in Transcriptions.attente -> getString(R.string.ligne_attente)
        Enregistrements.transcription(f).exists() -> getString(R.string.ligne_texte)
        else -> null
    }

    private fun menuPrise(ancre: View, f: File) {
        val occupee = Transcriptions.concerne(f)
        val texte = Enregistrements.transcription(f).exists()
        PopupMenu(this, ancre).apply {
            when {
                occupee -> menu.add(0, 7, 0, R.string.transcription_annuler)
                texte -> menu.add(0, 6, 0, R.string.transcription_voir)
                else -> menu.add(0, 5, 0, R.string.transcrire)
            }
            menu.add(0, 1, 1, R.string.partager)
            menu.add(0, 2, 2, R.string.exporter)
            // Pas de renommage ni de suppression pendant que Whisper lit le fichier.
            if (!occupee) {
                menu.add(0, 3, 3, R.string.renommer)
                menu.add(0, 4, 4, R.string.supprimer)
            }
            setOnMenuItemClickListener {
                when (it.itemId) {
                    1 -> partager(f)
                    2 -> exporter(f)
                    3 -> renommer(f)
                    4 -> supprimer(f)
                    5 -> transcrire(f)
                    6 -> voirTranscription(f)
                    7 -> ServiceTranscription.annuler(this@MainActivity, f)
                }
                true
            }
        }.show()
    }

    // --- Transcription ---

    private fun majTranscriptions() {
        Transcriptions.erreur?.let {
            Transcriptions.erreur = null
            Toast.makeText(this, texte(it), Toast.LENGTH_LONG).show()
        }
        adaptateur.notifyDataSetChanged()
    }

    /** La première fois, le modèle (60 Mo) se télécharge : on le dit avant. */
    private fun transcrire(f: File) {
        if (!Whisper.disponible) {
            Toast.makeText(this, R.string.transcription_indisponible, Toast.LENGTH_LONG).show()
            return
        }
        if (Modele.present(this)) {
            ServiceTranscription.ajouter(this, f)
            return
        }
        AlertDialog.Builder(this)
            .setTitle(R.string.transcrire)
            .setMessage(getString(R.string.modele_question, Formatter.formatShortFileSize(this, Modele.OCTETS)))
            .setPositiveButton(R.string.telecharger) { _, _ -> ServiceTranscription.ajouter(this, f) }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    private fun voirTranscription(f: File) {
        val contenu = try {
            Enregistrements.transcription(f).readText().trim()
        } catch (e: Exception) {
            ""
        }
        val texteAffiche = contenu.ifEmpty { getString(R.string.transcription_vide) }
        val vue = texte(texteAffiche, 16f, TEXTE).apply {
            setTextIsSelectable(true)
            setPadding(dp(24), dp(12), dp(24), dp(12))
        }
        AlertDialog.Builder(this)
            .setTitle(f.nameWithoutExtension)
            .setView(ScrollView(this).apply { addView(vue) })
            .setPositiveButton(R.string.partager) { _, _ ->
                startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND)
                    .setType("text/plain")
                    .putExtra(Intent.EXTRA_SUBJECT, f.nameWithoutExtension)
                    .putExtra(Intent.EXTRA_TEXT, contenu), getString(R.string.partage_texte)))
            }
            .setNeutralButton(R.string.copier) { _, _ ->
                getSystemService(ClipboardManager::class.java)
                    .setPrimaryClip(ClipData.newPlainText(f.nameWithoutExtension, contenu))
                Toast.makeText(this, R.string.copie, Toast.LENGTH_SHORT).show()
            }
            .setNegativeButton(R.string.fermer, null)
            .show()
    }

    private fun partager(f: File) {
        val uri = FileProvider.getUriForFile(this, "$packageName.enregistrements", f)
        val envoi = Intent(Intent.ACTION_SEND)
            .setType(Enregistrements.TYPE)
            .putExtra(Intent.EXTRA_STREAM, uri)
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        startActivity(Intent.createChooser(envoi, getString(R.string.partage_titre)))
    }

    /** « Enregistrer sous… » : le sélecteur de fichiers d'Android choisit où copier, sans permission de stockage. */
    @Suppress("DEPRECATION")
    private fun exporter(f: File) {
        aExporter = f
        startActivityForResult(Intent(Intent.ACTION_CREATE_DOCUMENT)
            .addCategory(Intent.CATEGORY_OPENABLE)
            .setType(Enregistrements.TYPE)
            .putExtra(Intent.EXTRA_TITLE, f.name), EXPORTER)
    }

    @Suppress("DEPRECATION", "OVERRIDE_DEPRECATION")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        val source = aExporter
        val cible = data?.data
        if (requestCode != EXPORTER || resultCode != RESULT_OK || source == null || cible == null) return
        aExporter = null
        Thread {
            val ok = try {
                contentResolver.openOutputStream(cible)!!.use { sortie -> source.inputStream().use { it.copyTo(sortie) } }
                true
            } catch (e: Exception) {
                false
            }
            principal.post {
                Toast.makeText(this, if (ok) R.string.exporte else R.string.export_impossible, Toast.LENGTH_SHORT).show()
            }
        }.start()
    }

    private fun renommer(f: File) {
        val saisie = EditText(this).apply {
            setText(f.nameWithoutExtension)
            inputType = InputType.TYPE_CLASS_TEXT
            setSelectAllOnFocus(true)
        }
        val cadre = FrameLayout(this).apply { setPadding(dp(20), dp(8), dp(20), 0); addView(saisie) }
        AlertDialog.Builder(this)
            .setTitle(R.string.renommer)
            .setView(cadre)
            .setPositiveButton(android.R.string.ok) { _, _ ->
                try {
                    if (f == enLecture) arreterLecture()
                    Enregistrements.renommer(f, saisie.text.toString())
                } catch (e: Exception) {
                    Toast.makeText(this, texte(e), Toast.LENGTH_LONG).show()
                }
                rafraichir()
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
        saisie.requestFocus()
    }

    private fun supprimer(f: File) {
        AlertDialog.Builder(this)
            .setMessage(getString(R.string.supprimer_question, f.nameWithoutExtension))
            .setPositiveButton(R.string.supprimer) { _, _ ->
                if (f == enLecture) arreterLecture()
                Enregistrements.supprimer(f)
                rafraichir()
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    // --- Lecture ---

    private fun lire(f: File) {
        if (Magnetophone.etat != Magnetophone.Etat.ARRETE) {
            Toast.makeText(this, R.string.lecture_pendant_prise, Toast.LENGTH_SHORT).show()
            return
        }
        if (f == enLecture && lecteur != null) {
            basculerLecture()
            return
        }
        arreterLecture()
        val mp = MediaPlayer()
        try {
            mp.setDataSource(f.path)
            mp.prepare()
        } catch (e: Exception) {
            mp.release()
            Toast.makeText(this, R.string.lecture_impossible, Toast.LENGTH_LONG).show()
            return
        }
        mp.setOnCompletionListener { majLecteur() }
        mp.start()
        lecteur = mp
        enLecture = f
        majLecteur()
    }

    private fun basculerLecture() {
        val mp = lecteur ?: return
        if (mp.isPlaying) mp.pause() else mp.start()
        majLecteur()
    }

    private fun arreterLecture() {
        lecteur?.release()
        lecteur = null
        enLecture = null
        majLecteur()
    }

    private fun majLecteur() {
        val mp = lecteur
        barreLecteur.visibility = if (mp == null || masque) View.GONE else View.VISIBLE
        if (mp != null) {
            lecteurNom.text = enLecture?.nameWithoutExtension
            lecteurPosition.max = mp.duration
            majPosition()
        }
        adaptateur.notifyDataSetChanged()
        relancerTic()
    }

    private fun majPosition() {
        val mp = lecteur ?: return
        boutonLecture.actif = mp.isPlaying
        boutonLecture.contentDescription = getString(if (mp.isPlaying) R.string.pause else R.string.lire)
        if (!glisse) {
            lecteurPosition.progress = mp.currentPosition
            afficherTemps(mp.currentPosition.toLong())
        }
    }

    private fun afficherTemps(position: Long) {
        val total = lecteur?.duration?.toLong() ?: 0
        lecteurTemps.text = "${Enregistrements.duree(position)} / ${Enregistrements.duree(total)}"
    }

    // --- Menu général et mise à jour (comme hike2gpx) ---

    private fun menuGeneral(ancre: View) {
        PopupMenu(this, ancre).apply {
            menu.add(0, 1, 0, R.string.maj_verifier)
            // Rendre les 60 Mo du modèle, quand aucune transcription ne s'en sert.
            if (Modele.present(this@MainActivity) && Transcriptions.enCours == null)
                menu.add(0, 3, 1, getString(R.string.modele_supprimer, Formatter.formatShortFileSize(this@MainActivity, Modele.OCTETS)))
            menu.add(0, 2, 2, R.string.a_propos)
            setOnMenuItemClickListener {
                when (it.itemId) {
                    1 -> verifierMaj()
                    2 -> aPropos()
                    3 -> {
                        Modele.supprimer(this@MainActivity)
                        Toast.makeText(this@MainActivity, R.string.modele_supprime, Toast.LENGTH_SHORT).show()
                    }
                }
                true
            }
        }.show()
    }

    private fun versionInstallee(): String = MiseAJour.installee(this).versionName ?: "0.0.0"

    private fun aPropos() {
        AlertDialog.Builder(this)
            .setTitle(R.string.a_propos)
            .setMessage(getString(R.string.a_propos_texte, versionInstallee()))
            .setPositiveButton(R.string.code_source) { _, _ ->
                startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(MiseAJour.DEPOT)))
            }
            .setNegativeButton(android.R.string.ok, null)
            .show()
    }

    /**
     * Au lancement, sans bruit : une version plus récente se propose, un échec
     * ne dit rien. L'APK d'essai (.debug) ne s'y compare pas : la release n'est
     * pas son paquet.
     */
    private fun verifierMajAuLancement() {
        if (packageName.endsWith(".debug")) return
        Thread {
            val publication = try {
                ClientMaj().verifier(versionInstallee())
            } catch (e: Exception) {
                null
            }
            if (publication != null) principal.post { if (!isDestroyed) proposerMaj(publication) }
        }.start()
    }

    /** Depuis le menu : le résultat, quel qu'il soit, s'affiche. */
    private fun verifierMaj() {
        // L'APK d'essai (.debug, version « 0.1.2-essai ») n'est pas le paquet des
        // releases : sans ce garde, sa version refusée par MiseAJour.version
        // donnait « Version de mise à jour invalide ».
        if (packageName.endsWith(".debug")) {
            Toast.makeText(this, R.string.maj_essai, Toast.LENGTH_LONG).show()
            return
        }
        Toast.makeText(this, R.string.maj_verification, Toast.LENGTH_SHORT).show()
        Thread {
            val resultat = try {
                val publication = ClientMaj().verifier(versionInstallee())
                if (publication != null) {
                    principal.post { if (!isDestroyed) proposerMaj(publication) }
                    null
                } else getString(R.string.maj_a_jour, versionInstallee())
            } catch (e: Exception) {
                texte(e)
            }
            if (resultat != null) principal.post {
                if (!isDestroyed) Toast.makeText(this, resultat, Toast.LENGTH_LONG).show()
            }
        }.start()
    }

    private fun proposerMaj(publication: Publication) {
        AlertDialog.Builder(this)
            .setTitle(R.string.maj_titre)
            .setMessage(getString(R.string.maj_disponible, publication.version, versionInstallee(),
                Formatter.formatShortFileSize(this, publication.octets)))
            .setPositiveButton(R.string.maj_installer) { _, _ -> telechargerMaj(publication) }
            .setNegativeButton(R.string.plus_tard, null)
            .show()
    }

    /** L'APK téléchargé, contrôlé (taille, SHA-256, paquet, version, signature), puis confié à l'installateur. */
    private fun telechargerMaj(publication: Publication) {
        val client = ClientMaj()
        val barre = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply { max = 1000 }
        val cadre = FrameLayout(this).apply { setPadding(dp(24), dp(16), dp(24), 0); addView(barre) }
        val dialogue = AlertDialog.Builder(this)
            .setTitle(R.string.maj_telechargement)
            .setView(cadre)
            .setNegativeButton(android.R.string.cancel) { _, _ -> client.annuler() }
            .setCancelable(false)
            .show()
        Thread {
            var dernier = -1
            try {
                val apk = client.telecharger(publication, MiseAJour.dossier(this)) { recus, total ->
                    val pourMille = (recus * 1000 / total).toInt()
                    if (pourMille != dernier) {
                        dernier = pourMille
                        principal.post { barre.progress = pourMille }
                    }
                }
                MiseAJour.verifier(this, apk, publication)
                principal.post {
                    if (!isDestroyed) {
                        dialogue.dismiss()
                        apkEnAttente = apk
                        installerMaj()
                    }
                }
            } catch (e: Abandon) {
                principal.post { if (!isDestroyed) dialogue.dismiss() }
            } catch (e: Exception) {
                principal.post {
                    if (!isDestroyed) {
                        dialogue.dismiss()
                        Toast.makeText(this, texte(e), Toast.LENGTH_LONG).show()
                    }
                }
            }
        }.start()
    }

    /**
     * L'installateur d'Android. La première fois, Android demande d'autoriser
     * magneto à installer des applications : on ouvre ce réglage, et l'on
     * reprend au retour (onResume).
     */
    private fun installerMaj() {
        val apk = apkEnAttente ?: return
        if (!packageManager.canRequestPackageInstalls()) {
            attenteAutorisation = true
            Toast.makeText(this, R.string.maj_autorisation, Toast.LENGTH_LONG).show()
            startActivity(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:$packageName")))
            return
        }
        apkEnAttente = null
        try {
            startActivity(Intent(Intent.ACTION_VIEW)
                .setDataAndType(MiseAJour.uri(this, apk), "application/vnd.android.package-archive")
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION))
        } catch (e: Exception) {
            Toast.makeText(this, R.string.maj_installateur, Toast.LENGTH_LONG).show()
        }
    }
}
