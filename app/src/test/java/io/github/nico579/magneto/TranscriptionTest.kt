package io.github.nico579.magneto

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.util.Locale
import kotlin.io.path.createTempDirectory
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin

class TranscriptionTest {
    private val dossier: File = createTempDirectory("magneto").toFile()

    @Test fun le_reechantillonnage_garde_la_duree() {
        val r = Reechantillonneur(44_100, 16_000)
        val sortie = r.pousser(FloatArray(44_100) { 0.5f })
        // Une seconde d'entrée donne une seconde de sortie, à un échantillon près.
        assertTrue("taille ${sortie.size}", abs(sortie.size - 16_000) <= 1)
        assertTrue(sortie.all { abs(it - 0.5f) < 1e-6f })
    }

    @Test fun decouper_l_entree_ne_change_pas_la_sortie() {
        val signal = FloatArray(10_000) { sin(2 * PI * 440 * it / 44_100).toFloat() }
        val dUnCoup = Reechantillonneur(44_100, 16_000).pousser(signal)
        val r = Reechantillonneur(44_100, 16_000)
        val morceaux = listOf(0 until 1, 1 until 777, 777 until 4_096, 4_096 until 10_000)
            .map { r.pousser(signal.copyOfRange(it.first, it.last + 1)) }
        val enMorceaux = morceaux.fold(FloatArray(0)) { a, b -> a + b }
        assertArrayEquals(dUnCoup, enMorceaux, 1e-5f)
    }

    @Test fun un_bloc_vide_ne_rend_rien() {
        assertEquals(0, Reechantillonneur(44_100, 16_000).pousser(FloatArray(0)).size)
    }

    @Test fun la_sinusoide_reste_une_sinusoide() {
        // 440 Hz rééchantillonné : chaque sortie reste proche de la valeur exacte à son instant.
        val entree = FloatArray(44_100) { sin(2 * PI * 440 * it / 44_100).toFloat() }
        val sortie = Reechantillonneur(44_100, 16_000).pousser(entree)
        for (k in sortie.indices step 97) {
            val attendu = sin(2 * PI * 440 * k / 16_000).toFloat()
            assertEquals("échantillon $k", attendu, sortie[k], 0.01f)
        }
    }

    @Test fun le_texte_suit_la_prise_quand_on_la_renomme() {
        val prise = File(dossier, "2026-12-04 14.32.05.m4a").apply { writeText("son") }
        val texte = Enregistrements.transcription(prise).apply { writeText("bonjour") }
        assertEquals("2026-12-04 14.32.05.txt", texte.name)
        val renommee = Enregistrements.renommer(prise, "Réunion")
        assertEquals("bonjour", Enregistrements.transcription(renommee).readText())
        assertFalse(texte.exists())
    }

    @Test fun supprimer_la_prise_supprime_son_texte() {
        val prise = File(dossier, "a.m4a").apply { writeText("son") }
        val texte = Enregistrements.transcription(prise).apply { writeText("bonjour") }
        Enregistrements.supprimer(prise)
        assertFalse(prise.exists())
        assertFalse(texte.exists())
    }

    @Test fun le_texte_n_apparait_pas_comme_une_prise() {
        val prise = File(dossier, "a.m4a").apply { writeText("son") }
        Enregistrements.transcription(prise).writeText("bonjour")
        assertEquals(listOf(prise), Enregistrements.lister(dossier))
    }

    @Test fun whisper_recoit_la_langue_du_telephone() {
        assertEquals("fr", Enregistrements.langue(Locale.FRANCE))
        assertEquals("en", Enregistrements.langue(Locale.US))
        assertEquals("auto", Enregistrements.langue(Locale.ROOT))
    }

    @Test fun le_modele_est_epingle_par_sa_revision_et_son_empreinte() {
        assertTrue(Modele.URL_MODELE.startsWith("https://huggingface.co/ggerganov/whisper.cpp/resolve/"))
        assertTrue(Regex("[0-9a-f]{64}").matches(Modele.SHA256))
        assertFalse("pas la branche mouvante main", Modele.URL_MODELE.contains("/resolve/main/"))
    }

    /** De la « parole » à 16 kHz : une sinusoïde de 220 Hz, muette sur les intervalles donnés. */
    private fun parole(secondes: Int, vararg silences: IntRange): FloatArray {
        val son = FloatArray(secondes * 16_000) { (0.5 * sin(2 * PI * 220 * it / 16_000)).toFloat() }
        for (s in silences) for (i in s) son[i] = 0f
        return son
    }

    @Test fun la_tranche_se_coupe_dans_une_pause() {
        val pause = 25 * 16_000 until 25 * 16_000 + 4_800 // 300 ms, à 25 s
        val coupe = pointDeCoupe(parole(30, pause))
        assertTrue("coupe à $coupe", coupe in pause)
    }

    @Test fun le_silence_d_une_consonne_ne_trompe_pas_la_coupe() {
        // 60 ms muettes au milieu d'un mot (un « t »), puis une vraie pause de 250 ms.
        val consonne = 22 * 16_000 until 22 * 16_000 + 960
        val pause = 27 * 16_000 until 27 * 16_000 + 4_000
        val coupe = pointDeCoupe(parole(30, consonne, pause))
        assertTrue("coupe à $coupe", coupe in pause)
    }

    @Test fun la_coupe_reste_dans_les_dix_dernieres_secondes() {
        // Une pause plus ancienne ne compte pas : la tranche ne raccourcit jamais de plus de 10 s.
        val coupe = pointDeCoupe(parole(30, 5 * 16_000 until 6 * 16_000))
        assertTrue("coupe à $coupe", coupe in 20 * 16_000..30 * 16_000)
    }

    @Test fun un_son_trop_court_ne_se_coupe_pas() {
        assertEquals(1_000, pointDeCoupe(FloatArray(1_000)))
    }
}
