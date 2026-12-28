package com.nuvio.app.features.player.seekpreview

import android.net.Uri
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.DataReader
import androidx.media3.common.Format
import androidx.media3.common.util.ParsableByteArray
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.HttpDataSource
import androidx.media3.extractor.DefaultExtractorInput
import androidx.media3.extractor.DefaultExtractorsFactory
import androidx.media3.extractor.DiscardingTrackOutput
import androidx.media3.extractor.Extractor
import androidx.media3.extractor.ExtractorOutput
import androidx.media3.extractor.PositionHolder
import androidx.media3.extractor.SeekMap
import androidx.media3.extractor.SeekPoint
import androidx.media3.extractor.TrackOutput
import androidx.media3.extractor.mkv.MatroskaExtractor
import java.io.ByteArrayOutputStream
import java.io.EOFException
import java.io.IOException
import java.io.InterruptedIOException
import java.nio.ByteBuffer
import kotlin.math.abs

/**
 * Single keyframes of a video file for the seek previews, without any player: the file's own index
 * (MKV cues, MP4 tables, TS timestamps) says where each keyframe is and only those bytes are asked for, in
 * bounded ranges. Media3's extractors do the parsing. Playlists (HLS, DASH) have no such index: [open] is false.
 *
 * Not thread-safe, except [fetch] once open, and [close].
 */
@OptIn(UnstableApi::class)
internal class SeekKeyframeReader(
    private val uri: Uri,
    private val dataSourceFactory: DataSource.Factory,
    /** Later reads go straight to the redirect's target. Not with credentials: those stay with their own host. */
    private val pinRedirects: Boolean,
) {
    class Keyframe(val format: Format, val timeUs: Long, val data: ByteArray)

    private val http = uri.scheme.orEmpty().startsWith("http", ignoreCase = true)
    private val output = VideoOutput()
    private var extractor: Extractor? = null
    @Volatile private var target = uri
    @Volatile private var chunkBytes = MIN_CHUNK_BYTES
    /** An MKV's own index of the video track, and where its positions count from. Empty for anything else. */
    private var cues = emptyList<SeekCue>()
    private var cuesOrigin = 0L
    private var headerCopy: ByteArrayOutputStream? = null
    @Volatile private var closed = false

    /** The file's size, known once [open] succeeds. */
    var length = C.LENGTH_UNSET.toLong()
        private set
    val durationUs: Long get() = output.seekMap?.durationUs ?: C.TIME_UNSET

    /** Reads the file's header and index; false when it has none this reader can use. */
    fun open(): Boolean {
        headerCopy = ByteArrayOutputStream()
        val first = Segment(0L)
        try {
            val input = first.input
            extractor = DefaultExtractorsFactory().createExtractors(uri, emptyMap()).firstOrNull { candidate ->
                try {
                    candidate.sniff(input)
                } catch (_: EOFException) {
                    false
                } finally {
                    input.resetPeekPosition()
                }
            }?.also { it.init(output) }
        } catch (e: Throwable) {
            first.close()
            throw e
        }
        if (extractor?.underlyingImplementation !is MatroskaExtractor) headerCopy = null
        pump(first, MAX_HEADER_BYTES) { output.seekMap != null && output.tracksEnded }
        readCues()
        return extractor != null && output.hasVideo && output.seekMap?.isSeekable == true
    }

    /** When the keyframe nearest to [positionUs] is shown, without reading it. */
    fun keyframeTimeUs(positionUs: Long): Long? = pointFor(positionUs)?.timeUs

    /** The first bytes of a keyframe, on their way to [read]. */
    inner class Fetched internal constructor(internal val point: SeekPoint, internal val segment: Segment)

    /** Downloads the start of the keyframe nearest to [positionUs]; several may run at once. */
    fun fetch(positionUs: Long): Fetched? {
        val point = pointFor(positionUs) ?: return null
        // A cluster is several MB and its keyframe can be anywhere in it: go straight there when the index says where.
        cues.firstOrNull { it.timeUs == point.timeUs }?.block?.let { block ->
            val direct = Segment(point.position + CLUSTER_ID_BYTES + 1 + block)
            if (direct.preload { seekBlockInCluster(it, checkNotNull(output.videoId)) }) return Fetched(point, direct)
        }
        return Fetched(point, Segment(point.position).also { it.preload { bytes -> bytes } })
    }

    fun read(fetched: Fetched): Keyframe? {
        val source = extractor ?: return null
        source.seek(fetched.point.position, fetched.point.timeUs)
        output.startCapture()
        try {
            pump(fetched.segment, MAX_FRAME_BYTES) { output.keyframe != null }
        } finally {
            output.stopCapture()
        }
        return output.keyframe?.also {
            // One request brings a whole keyframe of this file, with little to spare.
            chunkBytes = (it.data.size + CHUNK_MARGIN_BYTES).coerceIn(chunkBytes, MAX_FIRST_CHUNK_BYTES)
        }
    }

    fun close() {
        closed = true
    }

    private fun readCues() {
        val copy = headerCopy?.toByteArray()
        headerCopy = null
        val found = seekCues(copy ?: return, output.videoId ?: return)
        // Trusted only where it agrees with the extractor's reading of the same index.
        val origin = found.firstNotNullOfOrNull { cue ->
            output.seekMap?.getSeekPoints(cue.timeUs)?.first?.takeIf { it.timeUs == cue.timeUs }?.let { it.position - cue.cluster }
        } ?: return
        cuesOrigin = origin
        cues = found
    }

    private fun pointFor(positionUs: Long): SeekPoint? {
        cues.minByOrNull { abs(it.timeUs - positionUs) }?.let { return SeekPoint(it.timeUs, cuesOrigin + it.cluster) }
        val points = output.seekMap?.takeIf { it.isSeekable }?.getSeekPoints(positionUs.coerceAtLeast(0L)) ?: return null
        return if (abs(points.second.timeUs - positionUs) < abs(points.first.timeUs - positionUs)) points.second else points.first
    }

    private fun pump(first: Segment, maxBytes: Int, done: () -> Boolean) {
        val jump = PositionHolder()
        var segment = first
        var spent = 0L
        var jumps = 0
        try {
            val source = extractor ?: return
            while (!done()) {
                when (source.read(segment.input, jump)) {
                    Extractor.RESULT_SEEK -> {
                        spent += segment.bytesRead
                        segment.close()
                        if (++jumps > MAX_JUMPS) throw IOException("too many jumps")
                        segment = Segment(jump.position)
                    }
                    Extractor.RESULT_END_OF_INPUT -> return
                }
                if (spent + segment.bytesRead > maxBytes) throw IOException("nothing found in $maxBytes bytes")
            }
        } finally {
            segment.close()
        }
    }

    /** The file from [start] on, fetched in ranges that grow while they are read to their end. */
    internal inner class Segment(private val start: Long) : DataReader {
        private var position = start
        private var left = 0L
        private var nextChunk = chunkBytes
        private var source: DataSource? = null
        private var ready = ByteArray(0)
        private var readyUsed = 0
        var bytesRead = 0L
            private set

        val input: DefaultExtractorInput by lazy {
            if (length == C.LENGTH_UNSET.toLong()) connect()
            DefaultExtractorInput(this, start, length)
        }

        override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
            if (length == 0) return 0
            if (readyUsed < ready.size) {
                val count = minOf(length, ready.size - readyUsed)
                ready.copyInto(buffer, offset, readyUsed, readyUsed + count)
                readyUsed += count
                return count
            }
            if (left == 0L && !connect()) return C.RESULT_END_OF_INPUT
            val open = source ?: return C.RESULT_END_OF_INPUT
            val count = open.read(buffer, offset, minOf(length.toLong(), left).toInt())
            if (count == C.RESULT_END_OF_INPUT) throw IOException("the answer was cut short")
            position += count
            left -= count
            bytesRead += count
            headerCopy?.let { if (it.size() + count > MAX_CUES_BYTES) headerCopy = null else it.write(buffer, offset, count) }
            return count
        }

        /** Brings the first bytes into memory, as [prepare] leaves them; false when that is null. */
        fun preload(prepare: (ByteArray) -> ByteArray?): Boolean {
            try {
                if (!connect()) return false
                val bytes = ByteArray(minOf(left, chunkBytes.toLong()).toInt())
                var got = 0
                while (got < bytes.size) got += read(bytes, got, bytes.size - got)
                ready = prepare(bytes) ?: return false
                return true
            } finally {
                close()
            }
        }

        fun close() {
            runCatching { source?.close() }
            source = null
            left = 0L
        }

        private fun connect(): Boolean {
            close()
            if (closed) throw InterruptedIOException("closed")
            val known = this@SeekKeyframeReader.length
            if (known != C.LENGTH_UNSET.toLong() && position >= known) return false
            val opened = try {
                openAt(target)
            } catch (e: HttpDataSource.InvalidResponseCodeException) {
                if (target == uri || e.responseCode !in EXPIRED_LINK) throw e
                target = uri
                openAt(uri)
            }
            val total = if (http) {
                // Without this header the server ignores ranges and would send the whole film.
                source?.responseHeaders?.entries?.firstOrNull { it.key.equals("Content-Range", ignoreCase = true) }
                    ?.value?.firstOrNull()?.substringAfterLast('/')?.trim()?.toLongOrNull()
                    ?: throw IOException("the server does not serve ranges")
            } else {
                position + opened
            }
            this@SeekKeyframeReader.length = total
            left = if (http) minOf(nextChunk.toLong(), total - position) else opened
            nextChunk = (nextChunk * 2).coerceAtMost(MAX_CHUNK_BYTES)
            if (http && pinRedirects) source?.uri?.let { target = it }
            return left > 0L
        }

        private fun openAt(address: Uri): Long {
            close()
            val fresh = dataSourceFactory.createDataSource()
            source = fresh
            return fresh.open(DataSpec(address, position, if (http) nextChunk.toLong() else C.LENGTH_UNSET.toLong()))
        }
    }

    /** Keeps the first keyframe the extractor writes for the first video track and drops everything else. */
    private class VideoOutput : ExtractorOutput, TrackOutput {
        var seekMap: SeekMap? = null
            private set
        var tracksEnded = false
            private set
        var keyframe: Keyframe? = null
            private set
        val hasVideo: Boolean get() = videoId != null
        var videoId: Int? = null
            private set
        private var format: Format? = null
        private var capturing = false
        private var bytes = ByteArray(0)
        private var size = 0
        private val scratch = ByteArray(8 * 1024)

        fun startCapture() {
            keyframe = null
            size = 0
            capturing = true
        }

        fun stopCapture() {
            capturing = false
            size = 0
            bytes = ByteArray(0)
        }

        override fun track(id: Int, type: Int): TrackOutput {
            if (type != C.TRACK_TYPE_VIDEO || (videoId != null && videoId != id)) return DiscardingTrackOutput()
            videoId = id
            return this
        }

        override fun endTracks() {
            tracksEnded = true
        }

        override fun seekMap(seekMap: SeekMap) {
            this.seekMap = seekMap
        }

        override fun format(format: Format) {
            this.format = format
        }

        override fun sampleData(input: DataReader, length: Int, allowEndOfInput: Boolean, sampleDataPart: Int): Int {
            val count = if (capturing) {
                reserve(length)
                input.read(bytes, size, length)
            } else {
                input.read(scratch, 0, minOf(length, scratch.size))
            }
            if (count == C.RESULT_END_OF_INPUT) {
                if (allowEndOfInput) return C.RESULT_END_OF_INPUT
                throw EOFException()
            }
            if (capturing) size += count
            return count
        }

        override fun sampleData(data: ParsableByteArray, length: Int, sampleDataPart: Int) {
            if (!capturing) {
                data.skipBytes(length)
                return
            }
            reserve(length)
            data.readBytes(bytes, size, length)
            size += length
        }

        override fun sampleMetadata(timeUs: Long, flags: Int, size: Int, offset: Int, cryptoData: TrackOutput.CryptoData?) {
            if (!capturing) return
            val end = this.size - offset
            val start = end - size
            val known = format
            if (flags and C.BUFFER_FLAG_KEY_FRAME != 0 && cryptoData == null && known != null && size > 0 && start >= 0) {
                keyframe = Keyframe(known, timeUs, seekPlainSample(bytes, start, end, flags))
                capturing = false
            } else {
                // Not a keyframe: only the bytes of the samples after it are kept.
                if (offset > 0 && end >= 0) bytes.copyInto(bytes, 0, end, this.size)
                this.size = offset
            }
        }

        private fun reserve(more: Int) {
            val needed = size + more
            if (needed > MAX_FRAME_BYTES) throw IOException("keyframe over $MAX_FRAME_BYTES bytes")
            if (needed > bytes.size) bytes = bytes.copyOf(maxOf(needed, minOf(bytes.size * 2, MAX_FRAME_BYTES)))
        }
    }

    private companion object {
        const val MIN_CHUNK_BYTES = 384 * 1024
        const val MAX_FIRST_CHUNK_BYTES = 1024 * 1024
        const val MAX_CHUNK_BYTES = 4 * 1024 * 1024
        const val CHUNK_MARGIN_BYTES = 64 * 1024
        const val MAX_FRAME_BYTES = 16 * 1024 * 1024
        // A long MP4 keeps tens of MB of tables in its header.
        const val MAX_HEADER_BYTES = 48 * 1024 * 1024
        const val MAX_JUMPS = 300
        const val MAX_CUES_BYTES = 8 * 1024 * 1024
        const val CLUSTER_ID_BYTES = 4
        val EXPIRED_LINK = setOf(401, 403, 404, 410)
    }
}

/**
 * The picture's own bytes. MKV tracks that announce extra data per block (Dolby Vision, HDR10+) come as
 * size (4 bytes), picture, extra data; decoders that are handed the size as well give no picture at all.
 */
@OptIn(UnstableApi::class)
internal fun seekPlainSample(bytes: ByteArray, start: Int, end: Int, flags: Int): ByteArray {
    if (flags and C.BUFFER_FLAG_HAS_SUPPLEMENTAL_DATA == 0) return bytes.copyOfRange(start, end)
    val size = if (end - start > 4) ByteBuffer.wrap(bytes, start, 4).int else 0
    if (size !in 1..end - start - 4) throw IOException("bad sample size")
    return bytes.copyOfRange(start + 4, start + 4 + size)
}
