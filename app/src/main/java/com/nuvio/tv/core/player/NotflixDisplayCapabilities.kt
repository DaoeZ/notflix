package com.nuvio.tv.core.player

import android.content.Context
import android.hardware.display.DisplayManager
import android.view.Display
import com.nuvio.tv.data.local.StreamAutoPlayQuality
import com.nuvio.tv.domain.model.Stream

/**
 * W3 (18-12): what the screen can show, read each time the app comes to the front. Auto-play moves streams the screen cannot
 * show (Dolby Vision, HDR, 4K) behind the others; they are still chosen when nothing else matches.
 * A Dolby Vision stream that also says HDR has an HDR10 picture, so an HDR screen can show it.
 * Unknown capabilities count as supported, so nothing is moved.
 */
object NotflixDisplayCapabilities {
    @Volatile internal var dolbyVision = true
    @Volatile internal var hdr = true
    @Volatile internal var uhd = true

    fun initialize(context: Context) {
        runCatching {
            val display = context.getSystemService(DisplayManager::class.java)
                ?.getDisplay(Display.DEFAULT_DISPLAY) ?: return
            @Suppress("DEPRECATION")
            display.hdrCapabilities?.supportedHdrTypes?.let { types ->
                dolbyVision = Display.HdrCapabilities.HDR_TYPE_DOLBY_VISION in types
                hdr = dolbyVision || Display.HdrCapabilities.HDR_TYPE_HDR10 in types ||
                    Display.HdrCapabilities.HDR_TYPE_HDR10_PLUS in types
            }
            val tallest = display.supportedModes.maxOfOrNull { maxOf(it.physicalHeight, it.physicalWidth) } ?: 0
            if (tallest > 0) uhd = tallest >= 3000
        }
    }

    internal fun canShow(stream: Stream): Boolean {
        if (dolbyVision && hdr && uhd) return true
        val text = listOfNotNull(
            stream.name, stream.title, stream.description, stream.behaviorHints?.filename
        ).joinToString(" ")
        val saysHdr = HDR.containsMatchIn(text)
        if (!dolbyVision && DOLBY_VISION.containsMatchIn(text) && !(hdr && saysHdr)) return false
        if (!hdr && saysHdr) return false
        if (!uhd && StreamAutoPlaySelector.streamPriorityQuality(stream) == StreamAutoPlayQuality.UHD_2160) return false
        return true
    }

    /** Stable: the order inside each group is kept. */
    internal fun <T> showableFirst(items: List<T>, stream: (T) -> Stream): List<T> {
        if (dolbyVision && hdr && uhd) return items
        val (showable, rest) = items.partition { canShow(stream(it)) }
        return showable + rest
    }

    private val DOLBY_VISION = Regex("""(?i)(?<![\p{L}\p{N}])(dv|dovi|dolby[\s._-]*vision)(?![\p{L}\p{N}])""")
    private val HDR = Regex("""(?i)(?<![\p{L}\p{N}])(hdr|hdr10|hdr10\+|hdr10p|hdr10plus)(?![\p{L}\p{N}])""")
}
