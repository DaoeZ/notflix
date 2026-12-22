package com.nuvio.tv.ui.screens.player

import androidx.media3.common.MimeTypes

/**
 * First-frame watchdog codec recovery after [PlayerFirstFrameWatchdogPolicy]
 * force-play is skipped or already applied — DV mode downgrade, HDR10 base layer, then VC-1 fail.
 */
internal object PlayerFirstFrameCodecRecoveryPolicy {

    data class Input(
        val playWhenReady: Boolean,
        val isManualDv81Mode2Active: Boolean,
        val dv7Mode1AlreadyForced: Boolean,
        val currentVideoTrackIsLikelyVc1: Boolean,
        val canRetryHdr10BaseLayer: Boolean = false,
    )

    sealed class RecoveryAction {
        data object None : RecoveryAction()
        data object RetryDv7Mode1 : RecoveryAction()
        data object RetryHdr10BaseLayer : RecoveryAction()
        data object FailVc1Unsupported : RecoveryAction()
    }

    fun evaluateAfterWatchdogTimeout(input: Input): RecoveryAction {
        if (!input.playWhenReady) return RecoveryAction.None

        if (input.isManualDv81Mode2Active && !input.dv7Mode1AlreadyForced) {
            return RecoveryAction.RetryDv7Mode1
        }
        if (input.canRetryHdr10BaseLayer) return RecoveryAction.RetryHdr10BaseLayer
        if (input.currentVideoTrackIsLikelyVc1) {
            return RecoveryAction.FailVc1Unsupported
        }
        return RecoveryAction.None
    }

    /** Dolby Vision profiles 7 and 8 carry a picture any HEVC decoder shows; profile 5 does not. */
    fun hasHdr10BaseLayer(videoMimeType: String?, codecs: String?): Boolean =
        videoMimeType == MimeTypes.VIDEO_DOLBY_VISION && codecs != null && BASE_LAYER_PROFILES.containsMatchIn(codecs)

    private val BASE_LAYER_PROFILES = Regex("^(dvhe|dvh1)\\.0[78]\\.", RegexOption.IGNORE_CASE)
}
