package com.nuvio.tv.ui.screens.player

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ForcedSubtitleHintTest {
    @Test fun recognizesSpanishLabelsAndFiles() {
        listOf("Español (Forzados)", "es_FORZADO.srt", "Pista forzada", "es-forzadas",
            "Castellano [FORCED]", "movie.es.forced.srt", "/sub?forced=true", "es%20Forzados.srt").forEach {
            assertTrue(it, hasForcedSubtitleHint(it))
        }
    }

    @Test fun rejectsFullTracksAndDisabledFlags() {
        listOf("", "Español completo", "unforced", "non-forced", "No forzados", "not_forced",
            "sin forzadas", "reforzados", "/sub?forced=false&lang=es", "forced=0", "no%20forced.srt").forEach {
            assertFalse(it, hasForcedSubtitleHint(it))
        }
    }
}
