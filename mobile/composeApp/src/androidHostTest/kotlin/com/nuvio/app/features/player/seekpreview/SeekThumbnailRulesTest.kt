package com.nuvio.app.features.player.seekpreview

import androidx.media3.common.C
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

    @Test
    fun `only the picture's own bytes reach the decoder`() {
        val block = byteArrayOf(9, 0, 0, 0, 3, 1, 2, 3, 7, 7)
        assertEquals(listOf<Byte>(1, 2, 3), seekPlainSample(block, 1, 10, C.BUFFER_FLAG_HAS_SUPPLEMENTAL_DATA).toList())
        assertEquals(listOf<Byte>(1, 2, 3), seekPlainSample(block, 5, 8, C.BUFFER_FLAG_KEY_FRAME).toList())
        // A size that does not fit the block is a broken file, not a picture.
        assertEquals(true, runCatching { seekPlainSample(block, 1, 7, C.BUFFER_FLAG_HAS_SUPPLEMENTAL_DATA) }.isFailure)
    }

    @Test
    fun `an MKV index says where each picture of the video track is`() {
        fun element(id: String, vararg body: ByteArray): ByteArray {
            val data = body.fold(ByteArray(0)) { all, part -> all + part }
            return id.chunked(2).map { it.toInt(16).toByte() }.toByteArray() + (0x40 or (data.size shr 8)).toByte() + data.size.toByte() + data
        }
        fun number(value: Int) = byteArrayOf((value shr 16).toByte(), (value shr 8).toByte(), value.toByte())
        fun entry(time: Int, track: Int, cluster: Int, block: Int?) = element(
            "BB",
            element("B3", number(time)),
            element("B7", element("F7", number(track)), element("F1", number(cluster)), block?.let { element("F0", number(it)) } ?: ByteArray(0)),
        )
        // The table of contents names the index before it appears.
        val contents = element("53AB", byteArrayOf(0x1C, 0x53, 0xBB.toByte(), 0x6B)) + element("53AC", number(900))
        val index = element("1C53BB6B", entry(0, 1, 500, 12), entry(4_000, 2, 500, 40), entry(9_000, 1, 80_000, null))
        val cues = seekCues(contents + index + ByteArray(30), track = 1)
        assertEquals(listOf(0L, 9_000_000L), cues.map { it.timeUs })
        assertEquals(listOf(500L, 80_000L), cues.map { it.cluster })
        assertEquals(listOf<Long?>(12L, null), cues.map { it.block })
        assertEquals(0, seekCues(contents + index.copyOf(index.size - 5), track = 1).size)
        assertEquals(0, seekCues(ByteArray(3), track = 1).size)
    }

    @Test
    fun `a picture is found where the index points, whatever the size of the cluster header`() {
        val plain = byteArrayOf(0xA3.toByte(), 0x85.toByte(), 0x81.toByte(), 0, 0, 0x80.toByte(), 7)
        val grouped = byteArrayOf(0xA0.toByte(), 0x87.toByte(), 0xA1.toByte(), 0x85.toByte(), 0x81.toByte(), 0, 0, 0, 7)
        for (block in listOf(plain, grouped)) for (before in 0..7) {
            val cluster = checkNotNull(seekBlockInCluster(ByteArray(before) + block, track = 1))
            assertEquals(block.toList(), cluster.takeLast(block.size))
            assertEquals(listOf<Byte>(0x1F, 0x43, 0xB6.toByte(), 0x75), cluster.take(4))
        }
        assertEquals(null, seekBlockInCluster(ByteArray(8) + plain, track = 1))
        assertEquals(null, seekBlockInCluster(plain, track = 2))
        assertEquals(null, seekBlockInCluster(ByteArray(0), track = 1))
    }
}
