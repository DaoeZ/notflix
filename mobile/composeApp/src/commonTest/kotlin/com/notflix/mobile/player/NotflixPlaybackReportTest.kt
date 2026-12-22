package com.notflix.mobile.player

import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class NotflixPlaybackReportTest {
    @Test
    fun keepsWhatExplainsTheFaultAndNothingPrivate() {
        val text = cleanReportText(
            "error code=ERROR_CODE_IO HTTP 403 Secret Film.2025.mkv at https://a.torbox.app/x?token=KEY123 " +
                "Unable to resolve host \"a.torbox.app\" via 192.168.1.44 scheme=https,host=cdn.example,port=443 apikey=9f8e7d6c5b4a39281706f5e4 " +
                "from cdn7.tb-cdn.example videoFormat hvc1.2.4.L150 audio/vnd.dts.hd c2.qti.hevc.decoder java.net.SocketException",
            known = listOf("Secret Film", "a.torbox.app"),
        )
        listOf("ERROR_CODE_IO", "HTTP 403", "port=443", "hvc1.2.4.L150", "audio/vnd.dts.hd", "c2.qti.hevc.decoder", "java.net.SocketException").forEach { assertTrue(it in text, "missing $it in $text") }
        listOf("Secret", "torbox", "KEY123", "192.168", "cdn.example", "tb-cdn", "9f8e7d", "https://").forEach {
            assertFalse(it in text, "leaks $it in $text")
        }
    }

    @Test
    fun aLongPlaybackStillFitsInOneMessageWithTheLatestEvents() {
        val text = composeReport(listOf("NOTFLIX REPORT"), (1..2_000).map { "+$it state=BUFFERING" })
        assertTrue(text.length <= PLAYBACK_REPORT_MAX_CHARS)
        assertTrue("+2000 state" in text)
        assertFalse("+1 state" in text)
    }
}
