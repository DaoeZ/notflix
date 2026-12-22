package com.nuvio.tv.data.repository

import com.nuvio.tv.core.player.LastPlaybackDiagnostics
import io.mockk.every
import io.mockk.mockk
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PlaybackReportTextTest {
    private fun event(name: String, elapsed: Long, details: Map<String, String>) =
        mockk<PlaybackIssuePlaybackEventInput>(relaxed = true).also {
            every { it.name } returns name
            every { it.elapsedMs } returns elapsed
            every { it.details } returns details
        }

    private fun input(events: List<PlaybackIssuePlaybackEventInput>): PlaybackIssueReportInput {
        val analyticsInput = mockk<PlaybackIssuePlaybackAnalyticsInput>(relaxed = true)
        every { analyticsInput.events } returns events
        every { analyticsInput.videoDecoderName } returns "c2.amlogic.hevc.decoder"
        val loadingInput = mockk<PlaybackIssueLoadingInput>(relaxed = true)
        every { loadingInput.events } returns listOf(
            PlaybackIssueLoadingEventInput(0, 12, "open", null, null, "Secret Film 2160p.mkv from cdn7.tb-cdn.example")
        )
        return mockk<PlaybackIssueReportInput>(relaxed = true).also {
            every { it.title } returns "Secret Film"
            every { it.streamUrl } returns "https://store-01.torbox.app/dl/abc?token=KEY123"
            every { it.streamName } returns "Secret.Film.2160p"
            every { it.addonName } returns "MyPrivateAddon"
            every { it.diagnostics } returns LastPlaybackDiagnostics.EMPTY
            every { it.loading } returns loadingInput
            every { it.playbackSettings } returns null
            every { it.playbackAnalytics } returns analyticsInput
            every { it.error } returns PlaybackIssueErrorInput(
                "MyPrivateAddon failed at https://store-01.torbox.app/dl/abc?token=KEY123", 2001, "ERROR_CODE_IO",
                "HttpDataSourceException", "UnknownHostException",
                "Unable to resolve host \"store-01.torbox.app\" via 192.168.1.44 apikey=9f8e7d6c5b4a39281706f5e4", 403
            )
        }
    }

    private val device = PlaybackReportDevice("Notflix TV test", "Skyworth Leap S3", 1900)

    @Test
    fun keepsWhatExplainsTheFaultAndNothingPrivate() {
        val text = input(
            listOf(event("load_error", 40, mapOf("host" to "store-01.torbox.app", "label" to "Secret Film ES", "httpStatus" to "403", "codecs" to "hvc1.2.4.L150", "mime" to "audio/vnd.dts.hd", "decoder" to "c2.qti.hevc.decoder")))
        ).toReadableReport("ABC234", "2026-12-22 14:00", device)

        listOf("ABC234", "Skyworth Leap S3", "1900 MB", "ERROR_CODE_IO", "HTTP 403", "TorBox", "c2.amlogic.hevc.decoder", "httpStatus=403",
            "hvc1.2.4.L150", "audio/vnd.dts.hd", "c2.qti.hevc.decoder")
            .forEach { assertTrue("missing $it in\n$text", it in text) }
        listOf("Secret", "MyPrivateAddon", "torbox.app", "KEY123", "192.168", "9f8e7d", "https://", "tb-cdn", ".mkv")
            .forEach { assertFalse("leaks $it in\n$text", text.contains(it, ignoreCase = false)) }
    }

    @Test
    fun aLongPlaybackStillFitsInOneMessageWithTheLatestEvents() {
        val many = (1..2_000).map { event("playback_state", it.toLong(), mapOf("state" to "BUFFERING")) }
        val text = input(many).toReadableReport("ABC234", "2026-12-22 14:00", device)
        assertTrue(text.length <= PLAYBACK_REPORT_MAX_CHARS)
        assertTrue("+2000 playback_state" in text)
        assertFalse("+1 playback_state" in text)
    }
}
