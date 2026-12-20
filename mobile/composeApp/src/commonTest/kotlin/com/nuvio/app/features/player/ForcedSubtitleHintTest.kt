package com.nuvio.app.features.player

import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlin.test.Test

class ForcedSubtitleHintTest {
    @Test fun recognizesSpanishLabelsAndFiles() {
        listOf("Español (Forzados)", "es_FORZADO.srt", "Pista forzada", "es-forzadas",
            "Castellano [FORCED]", "movie.es.forced.srt", "/sub?forced=true", "es%20Forzados.srt").forEach {
            assertTrue(hasForcedSubtitleHint(it), it)
        }
    }

    @Test fun rejectsFullTracksAndDisabledFlags() {
        listOf("", "Español completo", "unforced", "non-forced", "No forzados", "not_forced",
            "sin forzadas", "reforzados", "/sub?forced=false&lang=es", "forced=0", "no%20forced.srt").forEach {
            assertFalse(hasForcedSubtitleHint(it), it)
        }
    }

    @Test fun explicitFlagsAndSongsRemainSupported() {
        assertTrue(inferForcedSubtitleTrack("No forzados", "es", null, true))
        assertTrue(inferForcedSubtitleTrack("Signs & Songs", "en", null))
        assertTrue(inferForcedSubtitleTrack("Forzada", "es", null))
        assertFalse(inferForcedSubtitleTrack("No forzados", "es", null))
        assertTrue(inferForcedSubtitleTrack("No", "es", "forced"))
    }

    @Test fun addonReadsMetadataAndRejectsDisabledFlags() {
        val track = AddonSubtitle("id", "https://example.com/es?forced=false", "es", "Español")
        assertFalse(addonSubtitleIsForced(track))
        assertTrue(addonSubtitleIsForced(track.copy(label = "Forzada")))
        assertTrue(addonSubtitleIsForced(track.copy(title = "es_forzados.srt")))
        assertFalse(addonSubtitleIsForced(track.copy(display = "Sin forzadas")))
    }
}
