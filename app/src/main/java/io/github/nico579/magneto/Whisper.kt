package io.github.nico579.magneto

/**
 * La liaison avec whisper.cpp (src/main/cpp/transcription.c). Un contexte
 * (le modèle chargé, environ 150 Mo de mémoire pour « base ») sert à toutes
 * les tranches d'une même prise, puis se libère.
 */
object Whisper {
    /** Faux si la bibliothèque native manque (processeur sans version compilée). */
    val disponible: Boolean = try {
        System.loadLibrary("magneto_transcription")
        true
    } catch (e: UnsatisfiedLinkError) {
        false
    }

    /** Ce que whisper appelle pendant le calcul, de 0 à 100 pour la tranche en cours. */
    fun interface Suivi {
        fun progres(pourcent: Int)
    }

    /** Le contexte, ou 0 si le modèle ne se charge pas. */
    @JvmStatic external fun charger(chemin: String): Long
    @JvmStatic external fun liberer(contexte: Long)
    /** Lève ou baisse le drapeau d'abandon, lu par whisper pendant le calcul. */
    @JvmStatic external fun annuler(oui: Boolean)
    /** 0 : réussi ; -1 : abandonné ; autre : échec. */
    @JvmStatic external fun transcrire(contexte: Long, audio: FloatArray, langue: String, fils: Int, suivi: Suivi): Int
    @JvmStatic external fun segments(contexte: Long): Int
    /** Le texte d'un segment en UTF-8 brut : un caractère coupé devient « � » au décodage, sans planter. */
    @JvmStatic external fun texte(contexte: Long, i: Int): ByteArray
}
