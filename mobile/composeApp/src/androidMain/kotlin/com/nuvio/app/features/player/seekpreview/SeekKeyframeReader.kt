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
import java.io.EOFException
import java.io.IOException
import java.io.InterruptedIOException
import kotlin.math.abs

/**
 * Single keyframes of a video file for the seek previews, without any player: the file's own index
 * (MKV cues, MP4 tables, TS timestamps) says where each keyframe is and only those bytes are asked for, in
 * bounded ranges. Media3's extractors do the parsing. Playlists (HLS, DASH) have no such index: [open] is false.
 *
 * Not thread-safe; only [close] may come from another thread.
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
    private var target = uri
    private var chunkBytes = MIN_CHUNK_BYTES
    @Volatile private var closed = false

    /** The file's size, known once [open] succeeds. */
    var length = C.LENGTH_UNSET.toLong()
        private set
    val durationUs: Long get() = output.seekMap?.durationUs ?: C.TIME_UNSET

    /** Reads the file's header and index; false when it has none this reader can use. */
    fun open(): Boolean {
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
        pump(first, MAX_HEADER_BYTES) { output.seekMap != null && output.tracksEnded }
        return extractor != null && output.hasVideo && output.seekMap?.isSeekable == true
    }

    /** When the keyframe nearest to [positionUs] is shown, without reading it. */
    fun keyframeTimeUs(positionUs: Long): Long? = pointFor(positionUs)?.timeUs

    fun read(positionUs: Long): Keyframe? {
        val point = pointFor(positionUs) ?: return null
        val source = extractor ?: return null
        source.seek(point.position, point.timeUs)
        output.startCapture()
        try {
            pump(Segment(point.position), MAX_FRAME_BYTES) { output.keyframe != null }
        } finally {
            output.stopCapture()
        }
        return output.keyframe?.also {
            // One request brings a whole keyframe of this file, with little to spare.
            chunkBytes = (it.data.size + CHUNK_MARGIN_BYTES).coerceIn(MIN_CHUNK_BYTES, MAX_CHUNK_BYTES)
        }
    }

    fun close() {
        closed = true
    }

    private fun pointFor(positionUs: Long): SeekPoint? {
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
    private inner class Segment(private val start: Long) : DataReader {
        private var position = start
        private var left = 0L
        private var nextChunk = chunkBytes
        private var source: DataSource? = null
        var bytesRead = 0L
            private set

        val input: DefaultExtractorInput by lazy {
            if (length == C.LENGTH_UNSET.toLong()) connect()
            DefaultExtractorInput(this, start, length)
        }

        override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
            if (length == 0) return 0
            if (left == 0L && !connect()) return C.RESULT_END_OF_INPUT
            val open = source ?: return C.RESULT_END_OF_INPUT
            val count = open.read(buffer, offset, minOf(length.toLong(), left).toInt())
            if (count == C.RESULT_END_OF_INPUT) throw IOException("the answer was cut short")
            position += count
            left -= count
            bytesRead += count
            return count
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
        private var videoId: Int? = null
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
                keyframe = Keyframe(known, timeUs, bytes.copyOfRange(start, end))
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
        const val MIN_CHUNK_BYTES = 256 * 1024
        const val MAX_CHUNK_BYTES = 4 * 1024 * 1024
        const val CHUNK_MARGIN_BYTES = 64 * 1024
        const val MAX_FRAME_BYTES = 16 * 1024 * 1024
        // A long MP4 keeps tens of MB of tables in its header.
        const val MAX_HEADER_BYTES = 48 * 1024 * 1024
        const val MAX_JUMPS = 300
        val EXPIRED_LINK = setOf(401, 403, 404, 410)
    }
}
