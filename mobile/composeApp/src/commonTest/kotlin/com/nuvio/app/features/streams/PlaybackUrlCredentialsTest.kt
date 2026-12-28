package com.nuvio.app.features.streams

import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class PlaybackUrlCredentialsTest {
    @Test
    fun detectsCommonExpiringCredentialParameters() {
        assertTrue("https://example.com/playlist/1234.m3u8?token=abc&expires=1234".hasLikelyExpiringPlaybackCredentials())
        assertTrue("https://example.com/proxy?ext=m3u8&t=abc".hasLikelyExpiringPlaybackCredentials())
        assertTrue("https://example.com/video.mp4?expiresIn=300&signature=sig".hasLikelyExpiringPlaybackCredentials())
    }

    @Test
    fun ignoresStableFormatHints() {
        assertFalse("https://example.com/proxy?ext=m3u8".hasLikelyExpiringPlaybackCredentials())
        assertFalse("https://example.com/video.mp4?quality=1080p&format=mp4".hasLikelyExpiringPlaybackCredentials())
        assertFalse("https://example.com/video.mkv?api_key=static".hasLikelyExpiringPlaybackCredentials())
    }

    @Test
    fun recognisesARefusedLinkFromEitherEngine() {
        assertTrue("HTTP 403 Forbidden [ERROR_CODE_IO_BAD_HTTP_STATUS]".reportsRejectedLink())
        assertTrue("[ffmpeg] https: HTTP error 410 Gone".reportsRejectedLink())
        assertFalse("HTTP 503 [ERROR_CODE_IO_BAD_HTTP_STATUS]".reportsRejectedLink())
        assertFalse("Decoder init failed: 403".reportsRejectedLink())
    }

    @Test
    fun recognisesAnAnswerThatIsNotVideoFromEitherEngine() {
        assertTrue("Source error [ERROR_CODE_PARSING_CONTAINER_UNSUPPORTED]".reportsUnplayableContent())
        assertTrue("unrecognized file format Failed to recognize file format.".reportsUnplayableContent())
        assertFalse("Decoder init failed [ERROR_CODE_DECODER_INIT_FAILED]".reportsUnplayableContent())
    }
}
