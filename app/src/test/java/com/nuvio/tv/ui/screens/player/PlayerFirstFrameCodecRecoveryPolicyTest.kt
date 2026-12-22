package com.nuvio.tv.ui.screens.player

import org.junit.Assert.assertEquals
import org.junit.Test

class PlayerFirstFrameCodecRecoveryPolicyTest {

    @Test
    fun evaluate_whenNotPlayWhenReady_returnsNone() {
        val input = PlayerFirstFrameCodecRecoveryPolicy.Input(
            playWhenReady = false,
            isManualDv81Mode2Active = false,
            dv7Mode1AlreadyForced = false,
            currentVideoTrackIsLikelyVc1 = true,
        )
        assertEquals(PlayerFirstFrameCodecRecoveryPolicy.RecoveryAction.None, PlayerFirstFrameCodecRecoveryPolicy.evaluateAfterWatchdogTimeout(input))
    }

    @Test
    fun evaluate_whenVc1_failsWithoutRetry() {
        val input = PlayerFirstFrameCodecRecoveryPolicy.Input(
            playWhenReady = true,
            isManualDv81Mode2Active = false,
            dv7Mode1AlreadyForced = false,
            currentVideoTrackIsLikelyVc1 = true,
        )
        assertEquals(
            PlayerFirstFrameCodecRecoveryPolicy.RecoveryAction.FailVc1Unsupported,
            PlayerFirstFrameCodecRecoveryPolicy.evaluateAfterWatchdogTimeout(input)
        )
    }

    @Test
    fun evaluate_whenDolbyVisionShowsNothing_retriesMode1ThenHdr10() {
        val input = PlayerFirstFrameCodecRecoveryPolicy.Input(
            playWhenReady = true,
            isManualDv81Mode2Active = true,
            dv7Mode1AlreadyForced = false,
            currentVideoTrackIsLikelyVc1 = false,
            canRetryHdr10BaseLayer = true,
        )
        assertEquals(
            PlayerFirstFrameCodecRecoveryPolicy.RecoveryAction.RetryDv7Mode1,
            PlayerFirstFrameCodecRecoveryPolicy.evaluateAfterWatchdogTimeout(input)
        )
        assertEquals(
            PlayerFirstFrameCodecRecoveryPolicy.RecoveryAction.RetryHdr10BaseLayer,
            PlayerFirstFrameCodecRecoveryPolicy.evaluateAfterWatchdogTimeout(input.copy(dv7Mode1AlreadyForced = true))
        )
    }

    @Test
    fun hdr10BaseLayer_onlyInDolbyVisionProfiles7And8() {
        fun has(mime: String?, codecs: String?) = PlayerFirstFrameCodecRecoveryPolicy.hasHdr10BaseLayer(mime, codecs)
        assertEquals(true, has("video/dolby-vision", "dvhe.07.06"))
        assertEquals(true, has("video/dolby-vision", "dvh1.08.06"))
        assertEquals(false, has("video/dolby-vision", "dvhe.05.06"))
        assertEquals(false, has("video/hevc", "hvc1.2.4.L153"))
        assertEquals(false, has("video/dolby-vision", null))
    }
}
