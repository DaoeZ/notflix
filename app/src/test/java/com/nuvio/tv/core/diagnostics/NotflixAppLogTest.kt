package com.nuvio.tv.core.diagnostics

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class NotflixAppLogTest {
    @Test
    fun privateDataNeverLeavesTheTv() {
        val clean = listOf(
            "12-23 10:00:00.123  900  950 D StreamRepo: Streams success addon=X count=3 url=https://addon.example/KEY123/stream/movie/tt1234567.json",
            "12-23 10:00:00.124  900  950 D Subs: Fetching subtitles for type=movie, id=tt1234567, videoId=tmdb:98765",
            "12-23 10:00:00.125  900  950 D Auth: body={\"access_token\":\"abc.def\",\"email\":\"someone@mail.example\"}",
            "12-23 10:00:00.126  900  950 D Http: Authorization: Bearer shortkey",
            "12-23 10:00:00.127  900  950 D Auth: userCode=AB12CD exchange",
            "12-23 10:00:00.128  900  950 D Player: opening Film.2025.2160p.mkv from 192.168.1.44",
        ).joinToString("\n", transform = NotflixAppLog::cleanLogLine)

        listOf("KEY123", "addon.example", "1234567", "98765", "abc.def", "someone", "shortkey", "AB12CD", "2160p", "192.168")
            .forEach { assertFalse("leaks $it in\n$clean", it in clean) }
        assertTrue("count=3" in clean)
    }

    @Test
    fun whatExplainsAFaultStays() {
        listOf(
            "12-23 10:00:00.123  900  950 E AndroidRuntime: \tat com.nuvio.tv.ui.screens.player.a.tv(SourceFile:12)",
            "12-23 10:00:00.124  900  950 I MediaCodec: [c2.amlogic.hevc.decoder] setting surface generation to 921601",
            "12-23 10:00:00.125  900  950 E ExoPlayerImplInternal: Playback error code=4003 httpStatus=403",
            "12-23 10:00:00.126  900  950 I NotflixScreen: screen=player/{streamUrl}",
        ).forEach { assertEquals(it, NotflixAppLog.cleanLogLine(it)) }
    }

    @Test
    fun aFullLogIsCleanedQuickly() {
        val line = "12-23 10:00:00.124  900  950 I MediaCodec: [c2.amlogic.hevc.decoder] state=READY position=57000 buffered=61000 {codec=hevc}"
        val started = System.nanoTime()
        repeat(35_000) { NotflixAppLog.cleanLogLine(line) }
        val ms = (System.nanoTime() - started) / 1_000_000
        println("CLEAN_35000_LINES_MS=$ms")
        assertTrue("took $ms ms", ms < 10_000)
    }
}
