package com.nuvio.app.features.player.seekpreview

import androidx.media3.common.MimeTypes
import kotlin.test.assertEquals
import kotlin.test.Test

class SeekThumbnailRulesTest {
    private val twoGb = 2_000_000_000L
    private val threeGb = 2_900_000_000L

    @Test
    fun `4K is only read ahead with enough memory`() {
        assertEquals(false, seekReadAheadAllowed(twoGb, 3840))
        assertEquals(false, seekReadAheadAllowed(twoGb, 0))
        assertEquals(true, seekReadAheadAllowed(twoGb, 1920))
        assertEquals(true, seekReadAheadAllowed(threeGb, 3840))
    }

    @Test
    fun `the whole title is covered coarsely before the gaps are filled`() {
        val pending = (0L until 1_200_000L step 60_000L).toMutableSet()
        val order = buildList { while (pending.isNotEmpty()) add(seekReadAheadNext(pending, 60_000L, 310_000L).also { pending -= it }) }
        assertEquals(listOf(300_000L, 600_000L, 0L, 900_000L), order.take(4))
        assertEquals(360_000L, order[4])
        assertEquals(20, order.distinct().size)
    }

    @Test
    fun `Dolby Vision goes to the codec inside it`() {
        assertEquals(MimeTypes.VIDEO_H265, seekBaseMime(MimeTypes.VIDEO_DOLBY_VISION, "dvhe.07.06"))
        assertEquals(MimeTypes.VIDEO_H264, seekBaseMime(MimeTypes.VIDEO_DOLBY_VISION, "dvav.09.05"))
        assertEquals(null, seekBaseMime(MimeTypes.VIDEO_H264, "avc1.6E0033"))
        assertEquals(MimeTypes.VIDEO_H264, seekBaseMime(MimeTypes.VIDEO_H264, "avc1.640028"))
        assertEquals(true, seekUsesDolbyColours(MimeTypes.VIDEO_DOLBY_VISION, "dvhe.05.06"))
        assertEquals(false, seekUsesDolbyColours(MimeTypes.VIDEO_DOLBY_VISION, "dvhe.07.06"))
    }

    @Test
    fun `tone mapping keeps black, white and neutral greys`() {
        val black = 0xFF000000.toInt()
        val pixels = intArrayOf(black, 0xFFFFFFFF.toInt(), 0xFF828282.toInt())
        seekToneMapPq(pixels, greyOnly = false)
        assertEquals(black, pixels[0])
        assertEquals(0xFFFFFFFF.toInt(), pixels[1])
        val grey = listOf(pixels[2] shr 16 and 0xFF, pixels[2] shr 8 and 0xFF, pixels[2] and 0xFF)
        assertEquals(true, grey.max() - grey.min() <= 1)
        // 0x82 is about 100 nits: a clear mid-tone, neither lost nor burnt.
        assertEquals(true, grey[0] in 150..215)
    }

    @Test
    fun `a wide film gives a lower picture`() {
        assertEquals(180, seekThumbnailHeight(3840, 2160, 1f))
        assertEquals(134, seekThumbnailHeight(1920, 804, 1f))
        assertEquals(240, seekThumbnailHeight(720, 576, 1.0667f))
    }
}
