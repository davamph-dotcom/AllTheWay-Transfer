package com.davide.allthewaytransfer.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Test logica pura sezioni v1.12.0 (piano UI suite): ordine ed
 * etichette del menu "Cosa vuoi fare?", sezione principale,
 * mappa modalità/sezione/sotto-sezione, normalizzazione dei
 * valori salvati pre-v1.12.0, Indietro e riga di stato in testa.
 * Nessun Android richiesto.
 */
class TransferSectionTest {

    @Test fun sectionOrderAndLabels() {
        assertEquals(
            listOf("Invia", "Ricevi", "Utility"),
            TransferSection.entries.map { it.label },
        )
    }

    @Test fun primaryIsInvia() {
        // Prima schermata = azione principale (invio), non impostazioni.
        assertEquals(TransferSection.INVIA, transferPrimarySection())
        assertEquals(TransferSection.INVIA, TransferSection.entries.first())
    }

    @Test fun hintsCoverEverySection() {
        TransferSection.entries.forEach { section ->
            val hint = transferSectionHint(section)
            assertTrue(hint.startsWith(section.label))
            assertTrue(hint.length > section.label.length + 10)
        }
    }

    @Test fun modeMappingRoundTrip() {
        // Ogni sezione esistente resta raggiungibile: passaggio,
        // file e cavo in entrambe le direzioni, più Utility.
        assertEquals("invia", transferModeFor(TransferSection.INVIA, "passaggio"))
        assertEquals("invia-file", transferModeFor(TransferSection.INVIA, "file"))
        assertEquals("invia-cavo", transferModeFor(TransferSection.INVIA, "cavo"))
        assertEquals("ricevi", transferModeFor(TransferSection.RICEVI, "passaggio"))
        assertEquals("ricevi-file", transferModeFor(TransferSection.RICEVI, "file"))
        assertEquals("ricevi-cavo", transferModeFor(TransferSection.RICEVI, "cavo"))
        assertEquals("utility", transferModeFor(TransferSection.UTILITY, "file"))
        listOf("invia", "invia-file", "invia-cavo",
            "ricevi", "ricevi-file", "ricevi-cavo", "utility").forEach { mode ->
            assertEquals(mode, transferModeFor(
                transferSectionForMode(mode), transferSubForMode(mode)))
        }
    }

    @Test fun legacyModesNormalized() {
        // Modalità salvate dalle versioni precedenti: nessuna
        // funzione persa, Home (solo navigazione) diventa Invia.
        assertEquals("invia", transferNormalizeMode("home"))
        assertEquals("invia-file", transferNormalizeMode("file"))
        assertEquals("ricevi-cavo", transferNormalizeMode("cavo"))
        assertEquals("utility", transferNormalizeMode("adblock"))
        assertEquals("invia", transferNormalizeMode("sconosciuta"))
        assertEquals("ricevi-file", transferNormalizeMode("ricevi-file"))
    }

    @Test fun backMatrix() {
        assertNull(transferBackMode("invia"))
        assertEquals("invia", transferBackMode("invia-file"))
        assertEquals("invia", transferBackMode("invia-cavo"))
        assertEquals("invia", transferBackMode("ricevi"))
        assertEquals("ricevi", transferBackMode("ricevi-file"))
        assertEquals("ricevi", transferBackMode("ricevi-cavo"))
        assertEquals("invia", transferBackMode("utility"))
    }

    @Test fun activityLabelPriority() {
        // Trasferimento e cavo vincono su sessione e AdBlock: la
        // testa dichiara sempre il lavoro critico in corso.
        assertEquals(
            "● Trasferimento in corso · 40%",
            transferActivityLabel(transferRunning = true, progressPercent = 40,
                usbRunning = true, sessionOpen = true, adBlockRunning = true),
        )
        assertEquals(
            "● Importazione via cavo USB in corso",
            transferActivityLabel(false, 0, usbRunning = true,
                sessionOpen = true, adBlockRunning = true),
        )
        assertEquals(
            "● Collegato: sessione aperta",
            transferActivityLabel(false, 0, usbRunning = false,
                sessionOpen = true, adBlockRunning = true),
        )
        assertEquals(
            "Pronto · AdBlock attivo",
            transferActivityLabel(false, 0, usbRunning = false,
                sessionOpen = false, adBlockRunning = true),
        )
        assertEquals(
            "Pronto",
            transferActivityLabel(false, 0, usbRunning = false,
                sessionOpen = false, adBlockRunning = false),
        )
    }
}
