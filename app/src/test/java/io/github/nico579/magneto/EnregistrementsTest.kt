package io.github.nico579.magneto

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.File
import java.time.LocalDateTime
import java.util.Locale
import kotlin.io.path.createTempDirectory

class EnregistrementsTest {
    private val dossier: File = createTempDirectory("magneto").toFile()
    private val instant = LocalDateTime.of(2026, 12, 4, 14, 32, 5)

    @Test fun une_prise_porte_sa_date_et_ne_remplace_jamais_une_autre() {
        val premiere = Enregistrements.nouveau(dossier, instant)
        assertEquals("2026-12-04 14.32.05.m4a", premiere.name)
        premiere.writeText("a")
        assertEquals("2026-12-04 14.32.05 (2).m4a", Enregistrements.nouveau(dossier, instant).name)
    }

    @Test fun la_liste_va_de_la_plus_recente_a_la_plus_ancienne_sans_la_prise_en_cours() {
        val ancienne = File(dossier, "ancienne.m4a").apply { writeText("a"); setLastModified(1_000_000) }
        val recente = File(dossier, "recente.m4a").apply { writeText("b"); setLastModified(2_000_000) }
        val enCours = File(dossier, "en cours.m4a").apply { writeText("c"); setLastModified(3_000_000) }
        File(dossier, "autre.txt").writeText("x")
        File(dossier, "sous-dossier.m4a").mkdir()
        assertEquals(listOf(recente, ancienne), Enregistrements.lister(dossier, enCours))
        assertEquals(listOf(enCours, recente, ancienne), Enregistrements.lister(dossier))
        assertEquals(emptyList<File>(), Enregistrements.lister(File(dossier, "absent")))
    }

    @Test fun un_nom_doit_pouvoir_servir_de_nom_de_fichier() {
        assertEquals("Réunion du lundi", Enregistrements.nomValide("  Réunion du lundi  "))
        assertEquals("note", Enregistrements.nomValide("note.m4a"))
        for (mauvais in listOf("", "   ", ".cache", "a/b", "a\\b", "a:b", "a*b", "a?b", "a\"b", "a<b", "a|b", "a\nb", "x".repeat(101)))
            assertNull("refusé : [$mauvais]", Enregistrements.nomValide(mauvais))
    }

    @Test fun renommer_garde_l_extension_et_refuse_un_nom_pris() {
        val f = File(dossier, "2026-12-04 14.32.05.m4a").apply { writeText("son") }
        File(dossier, "Pris.m4a").writeText("autre")
        val renomme = Enregistrements.renommer(f, "Répétition")
        assertEquals("Répétition.m4a", renomme.name)
        assertEquals("son", renomme.readText())
        assertEquals(renomme, Enregistrements.renommer(renomme, "Répétition"))
        try {
            Enregistrements.renommer(renomme, "Pris"); fail()
        } catch (e: ErreurTexte) {
            assertEquals(R.string.nom_existe, e.texte)
            assertEquals(listOf("Pris"), e.args)
        }
        try {
            Enregistrements.renommer(renomme, "a/b"); fail()
        } catch (e: ErreurTexte) {
            assertEquals(R.string.nom_invalide, e.texte)
        }
        assertTrue("l'original reste intact après un refus", renomme.exists())
    }

    @Test fun les_durees_se_lisent_comme_sur_un_magnetophone() {
        assertEquals("0:00", Enregistrements.duree(0))
        assertEquals("0:00", Enregistrements.duree(-5))
        assertEquals("0:07", Enregistrements.duree(7_999))
        assertEquals("12:34", Enregistrements.duree((12 * 60 + 34) * 1000L))
        assertEquals("1:02:03", Enregistrements.duree((3600 + 2 * 60 + 3) * 1000L))
    }

    @Test fun les_durees_restent_en_chiffres_latins_quelle_que_soit_la_langue() {
        val avant = Locale.getDefault()
        try {
            Locale.setDefault(Locale.forLanguageTag("ar-EG"))
            assertEquals("1:02:03", Enregistrements.duree((3600 + 2 * 60 + 3) * 1000L))
        } finally {
            Locale.setDefault(avant)
        }
    }

    @Test fun le_vumetre_suit_une_echelle_en_decibels() {
        assertEquals(0f, Enregistrements.niveau(0), 0f)
        assertEquals(1f, Enregistrements.niveau(32767), 1e-6f)
        assertEquals(1f, Enregistrements.niveau(40000), 1e-6f)
        // -6 dB (moitié de l'amplitude) : 54/60 de l'échelle.
        assertEquals(0.9f, Enregistrements.niveau(16384), 0.01f)
        // -60 dB et en dessous : rien.
        assertEquals(0f, Enregistrements.niveau(30), 0.01f)
    }
}
