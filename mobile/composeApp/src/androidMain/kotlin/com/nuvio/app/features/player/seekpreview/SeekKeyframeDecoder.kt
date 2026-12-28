package com.nuvio.app.features.player.seekpreview

import android.graphics.Bitmap
import android.graphics.SurfaceTexture
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaCodecInfo.CodecCapabilities
import android.media.MediaCodecInfo.CodecProfileLevel
import android.media.MediaCodecList
import android.media.MediaFormat
import android.opengl.EGL14
import android.opengl.EGLConfig
import android.opengl.EGLContext
import android.opengl.EGLDisplay
import android.opengl.EGLSurface
import android.opengl.GLES11Ext
import android.opengl.GLES20
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.Surface
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.ColorInfo
import androidx.media3.common.Format
import androidx.media3.common.MimeTypes
import androidx.media3.common.util.MediaFormatUtil
import androidx.media3.common.util.UnstableApi
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.Semaphore
import java.util.concurrent.TimeUnit
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sqrt

/**
 * One keyframe to one small picture. Software decoders go first: they run in a process of the system and
 * leave the video chip to playback. 10-bit video usually has only the chip; it is asked for with the lowest
 * priority, never when the device says it can run a single one, and a decoder that fails once is not used
 * again for this file.
 *
 * All calls on one thread: the OpenGL context belongs to it.
 */
@OptIn(UnstableApi::class)
internal class SeekKeyframeDecoder {
    private class Choice(val name: String, val mime: String, val hardware: Boolean)

    private var codec: MediaCodec? = null
    private var shrinker: FrameShrinker? = null
    private var choice: Choice? = null
    private var format: Format? = null
    private var inputBytes = 0
    private var presentationUs = 0L
    private val failed = HashSet<String>()
    private val proven = HashSet<String>()

    val usesHardware: Boolean get() = choice?.hardware == true

    /** The picture, or null when no decoder of the device can make it. */
    fun decode(keyframe: SeekKeyframeReader.Keyframe): Bitmap? {
        while (open(keyframe)) {
            try {
                val picture = decodeOnce(keyframe)
                if (picture != null) choice?.let { proven += it.name }
                return picture
            } catch (e: IllegalStateException) { // MediaCodec.CodecException is one too.
                val name = choice?.name
                close()
                // It has worked with this file: the keyframe is the odd one, not the decoder.
                if (name in proven) return null
                name?.let { failed += it }
            }
        }
        return null
    }


    fun close() {
        codec?.let { open ->
            runCatching { open.stop() }
            runCatching { open.release() }
        }
        codec = null
        shrinker?.let { runCatching { it.release() } }
        shrinker = null
        choice = null
        format = null
    }

    private fun open(keyframe: SeekKeyframeReader.Keyframe): Boolean {
        val wanted = keyframe.format
        if (codec != null && format == wanted && keyframe.data.size <= inputBytes) return true
        close()
        for (candidate in candidates(wanted)) {
            if (candidate.name in failed) continue
            try {
                inputBytes = maxOf(keyframe.data.size * 3 / 2, MIN_INPUT_BYTES)
                val surface = FrameShrinker(seekThumbnailHeight(wanted.width, wanted.height, wanted.pixelWidthHeightRatio))
                shrinker = surface
                val created = MediaCodec.createByCodecName(candidate.name)
                codec = created
                created.configure(
                    MediaFormat.createVideoFormat(candidate.mime, wanted.width, wanted.height).apply {
                        MediaFormatUtil.setCsdBuffers(this, wanted.initializationData)
                        setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, inputBytes)
                        setInteger(MediaFormat.KEY_PRIORITY, 1)
                    },
                    surface.surface,
                    null,
                    0,
                )
                created.start()
                choice = candidate
                format = wanted
                return true
            } catch (_: Exception) {
                failed += candidate.name
                close()
            }
        }
        return false
    }

    private fun decodeOnce(keyframe: SeekKeyframeReader.Keyframe): Bitmap? {
        val active = checkNotNull(codec)
        val index = active.dequeueInputBuffer(INPUT_WAIT_US)
        check(index >= 0) { "no input buffer" }
        val input = checkNotNull(active.getInputBuffer(index))
        input.clear()
        check(input.capacity() >= keyframe.data.size) { "input buffer too small" }
        input.put(keyframe.data)
        presentationUs += 1_000_000L
        active.queueInputBuffer(index, 0, keyframe.data.size, presentationUs, MediaCodec.BUFFER_FLAG_KEY_FRAME)
        // The end of the stream makes a decoder that waits for later frames hand this one over now.
        val end = active.dequeueInputBuffer(INPUT_WAIT_US)
        if (end >= 0) active.queueInputBuffer(end, 0, 0, presentationUs, MediaCodec.BUFFER_FLAG_END_OF_STREAM)

        val info = MediaCodec.BufferInfo()
        val deadline = SystemClock.elapsedRealtime() + OUTPUT_WAIT_MS
        var picture: Bitmap? = null
        while (true) {
            check(SystemClock.elapsedRealtime() < deadline) { "no picture in time" }
            val out = active.dequeueOutputBuffer(info, OUTPUT_POLL_US)
            if (out < 0) continue
            if (info.size == 0 && info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) {
                active.releaseOutputBuffer(out, false)
                break
            }
            val decodedTransfer = MediaFormatUtil.getInteger(active.outputFormat, MediaFormat.KEY_COLOR_TRANSFER, Format.NO_VALUE)
            picture = checkNotNull(shrinker).draw { active.releaseOutputBuffer(out, true) }
            val transfer = keyframe.format.colorInfo?.colorTransfer?.takeIf { it != Format.NO_VALUE } ?: decodedTransfer
            val ownColours = seekUsesDolbyColours(keyframe.format.sampleMimeType, keyframe.format.codecs)
            if (ownColours || transfer == C.COLOR_TRANSFER_ST2084) picture.toneMap(greyOnly = ownColours)
            break
        }
        if (runCatching { active.flush() }.isFailure) close()
        return picture
    }

    private fun Bitmap.toneMap(greyOnly: Boolean) {
        val pixels = IntArray(width * height)
        getPixels(pixels, 0, width, 0, 0, width, height)
        seekToneMapPq(pixels, greyOnly)
        setPixels(pixels, 0, width, 0, 0, width, height)
    }

    private fun candidates(format: Format): List<Choice> {
        val mime = seekBaseMime(format.sampleMimeType, format.codecs) ?: return emptyList()
        if (format.width <= 0 || format.height <= 0) return emptyList()
        val hevc10 = mime == MimeTypes.VIDEO_H265 && (
            format.sampleMimeType == MimeTypes.VIDEO_DOLBY_VISION ||
                format.codecs.orEmpty().split('.').getOrNull(1)?.endsWith("2") == true ||
                ColorInfo.isTransferHdr(format.colorInfo)
            )
        return MediaCodecList(MediaCodecList.REGULAR_CODECS).codecInfos.filterNot { it.isEncoder }.mapNotNull { info ->
            val type = info.supportedTypes.firstOrNull { it.equals(mime, ignoreCase = true) } ?: return@mapNotNull null
            // A vendor's broken entry must not hide the others.
            val able = runCatching { info.getCapabilitiesForType(type).canDecode(format, hevc10, info.isHardware()) }.getOrDefault(false)
            if (able) Choice(info.name, type, info.isHardware()) else null
        }.sortedBy { it.hardware }
    }

    private fun CodecCapabilities.canDecode(format: Format, hevc10: Boolean, hardware: Boolean): Boolean {
        if (isFeatureRequired(CodecCapabilities.FEATURE_SecurePlayback) ||
            isFeatureRequired(CodecCapabilities.FEATURE_TunneledPlayback)
        ) return false
        if (hardware && maxSupportedInstances < 2) return false
        if (hevc10 && profileLevels.none { it.profile in HEVC_10_BIT }) return false
        val video = videoCapabilities ?: return false
        return video.isSizeSupported(format.width, format.height) ||
            video.isSizeSupported((format.width + 15) / 16 * 16, (format.height + 15) / 16 * 16)
    }

    private fun MediaCodecInfo.isHardware(): Boolean =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) !isSoftwareOnly
        else SOFTWARE_PREFIXES.none { name.startsWith(it, ignoreCase = true) }

    private companion object {
        const val MIN_INPUT_BYTES = 1024 * 1024
        const val INPUT_WAIT_US = 500_000L
        const val OUTPUT_POLL_US = 50_000L
        const val OUTPUT_WAIT_MS = 3_000L
        val SOFTWARE_PREFIXES = listOf("OMX.google.", "c2.android.", "c2.google.", "OMX.ffmpeg.")
        val HEVC_10_BIT = setOf(
            CodecProfileLevel.HEVCProfileMain10,
            CodecProfileLevel.HEVCProfileMain10HDR10,
            CodecProfileLevel.HEVCProfileMain10HDR10Plus,
        )
    }
}

/** The decoder's output surface: draws each frame small on the GPU and reads it back. */
private class FrameShrinker(private val height: Int) {
    private val arrived = Semaphore(0)
    private val pixels: ByteBuffer = ByteBuffer.allocateDirect(SEEK_THUMBNAIL_WIDTH * height * 4).order(ByteOrder.nativeOrder())
    private val matrix = FloatArray(16)
    private var display: EGLDisplay = EGL14.EGL_NO_DISPLAY
    private var context: EGLContext = EGL14.EGL_NO_CONTEXT
    private var target: EGLSurface = EGL14.EGL_NO_SURFACE
    private var program = 0
    private var texture: SurfaceTexture? = null
    lateinit var surface: Surface
        private set

    init {
        try {
            createContext()
            val ids = IntArray(1)
            GLES20.glGenTextures(1, ids, 0)
            GLES20.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, ids[0])
            for ((name, value) in listOf(
                GLES20.GL_TEXTURE_MIN_FILTER to GLES20.GL_LINEAR,
                GLES20.GL_TEXTURE_MAG_FILTER to GLES20.GL_LINEAR,
                GLES20.GL_TEXTURE_WRAP_S to GLES20.GL_CLAMP_TO_EDGE,
                GLES20.GL_TEXTURE_WRAP_T to GLES20.GL_CLAMP_TO_EDGE,
            )) GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, name, value)
            program = createProgram()
            val frames = SurfaceTexture(ids[0])
            texture = frames
            frames.setOnFrameAvailableListener({ arrived.release() }, Handler(Looper.getMainLooper()))
            surface = Surface(frames)
        } catch (e: Exception) {
            release()
            throw e
        }
    }

    /** [send] hands the decoded frame to [surface]; the picture comes back top row first. */
    fun draw(send: () -> Unit): Bitmap {
        arrived.drainPermits()
        send()
        check(arrived.tryAcquire(DRAW_WAIT_MS, TimeUnit.MILLISECONDS)) { "the frame never arrived" }
        val frames = checkNotNull(texture)
        frames.updateTexImage()
        frames.getTransformMatrix(matrix)
        GLES20.glViewport(0, 0, SEEK_THUMBNAIL_WIDTH, height)
        GLES20.glUseProgram(program)
        GLES20.glUniformMatrix4fv(GLES20.glGetUniformLocation(program, "uMatrix"), 1, false, matrix, 0)
        // 4x4 taps spread over the block of source pixels behind each small one.
        GLES20.glUniform2f(GLES20.glGetUniformLocation(program, "uTap"), 0.25f / SEEK_THUMBNAIL_WIDTH, 0.25f / height)
        val corner = GLES20.glGetAttribLocation(program, "aCorner")
        GLES20.glEnableVertexAttribArray(corner)
        GLES20.glVertexAttribPointer(corner, 2, GLES20.GL_FLOAT, false, 0, CORNERS.duplicate())
        GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)
        pixels.clear()
        GLES20.glReadPixels(0, 0, SEEK_THUMBNAIL_WIDTH, height, GLES20.GL_RGBA, GLES20.GL_UNSIGNED_BYTE, pixels)
        check(GLES20.glGetError() == GLES20.GL_NO_ERROR) { "the frame could not be drawn" }
        pixels.rewind()
        return Bitmap.createBitmap(SEEK_THUMBNAIL_WIDTH, height, Bitmap.Config.ARGB_8888).also { it.copyPixelsFromBuffer(pixels) }
    }

    fun release() {
        if (::surface.isInitialized) surface.release()
        texture?.release()
        texture = null
        if (display != EGL14.EGL_NO_DISPLAY) {
            EGL14.eglMakeCurrent(display, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_CONTEXT)
            if (target != EGL14.EGL_NO_SURFACE) EGL14.eglDestroySurface(display, target)
            if (context != EGL14.EGL_NO_CONTEXT) EGL14.eglDestroyContext(display, context)
            EGL14.eglReleaseThread()
            // No eglTerminate: the display is shared with the app's own drawing.
        }
        display = EGL14.EGL_NO_DISPLAY
    }

    private fun createContext() {
        display = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY)
        val version = IntArray(2)
        check(EGL14.eglInitialize(display, version, 0, version, 1)) { "eglInitialize" }
        val wanted = intArrayOf(
            EGL14.EGL_RED_SIZE, 8, EGL14.EGL_GREEN_SIZE, 8, EGL14.EGL_BLUE_SIZE, 8, EGL14.EGL_ALPHA_SIZE, 8,
            EGL14.EGL_RENDERABLE_TYPE, EGL14.EGL_OPENGL_ES2_BIT, EGL14.EGL_SURFACE_TYPE, EGL14.EGL_PBUFFER_BIT,
            EGL14.EGL_NONE,
        )
        val configs = arrayOfNulls<EGLConfig>(1)
        val count = IntArray(1)
        check(EGL14.eglChooseConfig(display, wanted, 0, configs, 0, 1, count, 0) && count[0] > 0) { "no EGL config" }
        context = EGL14.eglCreateContext(
            display, configs[0], EGL14.EGL_NO_CONTEXT, intArrayOf(EGL14.EGL_CONTEXT_CLIENT_VERSION, 2, EGL14.EGL_NONE), 0,
        )
        check(context != EGL14.EGL_NO_CONTEXT) { "eglCreateContext" }
        target = EGL14.eglCreatePbufferSurface(
            display, configs[0], intArrayOf(EGL14.EGL_WIDTH, SEEK_THUMBNAIL_WIDTH, EGL14.EGL_HEIGHT, height, EGL14.EGL_NONE), 0,
        )
        check(target != EGL14.EGL_NO_SURFACE) { "eglCreatePbufferSurface" }
        check(EGL14.eglMakeCurrent(display, target, target, context)) { "eglMakeCurrent" }
    }

    private fun createProgram(): Int {
        val made = GLES20.glCreateProgram()
        for ((type, code) in listOf(GLES20.GL_VERTEX_SHADER to VERTEX, GLES20.GL_FRAGMENT_SHADER to FRAGMENT)) {
            val shader = GLES20.glCreateShader(type)
            GLES20.glShaderSource(shader, code)
            GLES20.glCompileShader(shader)
            GLES20.glAttachShader(made, shader)
        }
        GLES20.glLinkProgram(made)
        val linked = IntArray(1)
        GLES20.glGetProgramiv(made, GLES20.GL_LINK_STATUS, linked, 0)
        check(linked[0] != 0) { "shader: ${GLES20.glGetProgramInfoLog(made)}" }
        return made
    }

    private companion object {
        const val DRAW_WAIT_MS = 1_500L
        val CORNERS = ByteBuffer.allocateDirect(8 * 4).order(ByteOrder.nativeOrder()).asFloatBuffer()
            .apply { put(floatArrayOf(-1f, -1f, 1f, -1f, -1f, 1f, 1f, 1f)).position(0) }

        // Drawn upside down: glReadPixels starts at the bottom row and a Bitmap at the top one.
        const val VERTEX = """
            attribute vec2 aCorner;
            varying vec2 vPlace;
            void main() {
              vPlace = aCorner * 0.5 + 0.5;
              gl_Position = vec4(aCorner.x, -aCorner.y, 0.0, 1.0);
            }"""
        const val FRAGMENT = """#extension GL_OES_EGL_image_external : require
            #ifdef GL_FRAGMENT_PRECISION_HIGH
            precision highp float;
            #else
            precision mediump float;
            #endif
            uniform samplerExternalOES uFrame;
            uniform mat4 uMatrix;
            uniform vec2 uTap;
            varying vec2 vPlace;
            void main() {
              vec3 sum = vec3(0.0);
              for (int y = 0; y < 4; y++) for (int x = 0; x < 4; x++) {
                vec2 place = vPlace + uTap * (vec2(float(x), float(y)) - 1.5);
                sum += texture2D(uFrame, (uMatrix * vec4(place, 0.0, 1.0)).xy).rgb;
              }
              gl_FragColor = vec4(sum / 16.0, 1.0);
            }"""
    }
}

internal const val SEEK_THUMBNAIL_WIDTH = 320

/** The picture keeps the film's shape: wide films are lower, never taller than 4:3. */
internal fun seekThumbnailHeight(width: Int, height: Int, pixelRatio: Float): Int {
    val shown = width * (if (pixelRatio > 0f) pixelRatio else 1f)
    return (SEEK_THUMBNAIL_WIDTH * height / shown).roundToInt().coerceIn(120, 240) / 2 * 2
}

/** The plain codec inside a Dolby Vision track; null for one no ordinary decoder makes a picture of. */
@OptIn(UnstableApi::class)
internal fun seekBaseMime(mime: String?, codecs: String?): String? = when {
    mime == MimeTypes.VIDEO_DOLBY_VISION -> when {
        codecs.orEmpty().startsWith("dva") -> MimeTypes.VIDEO_H264
        codecs.orEmpty().startsWith("dav1") -> MimeTypes.VIDEO_AV1
        else -> MimeTypes.VIDEO_H265
    }
    // 10-bit H.264 (some anime): decoders accept it and draw rubbish.
    mime == MimeTypes.VIDEO_H264 && codecs.orEmpty().drop(4).startsWith(".6E", ignoreCase = true) -> null
    else -> mime
}

/** Dolby Vision profile 5 has colours of its own; read as ordinary ones they come out green and purple. */
@OptIn(UnstableApi::class)
internal fun seekUsesDolbyColours(mime: String?, codecs: String?): Boolean =
    mime == MimeTypes.VIDEO_DOLBY_VISION && codecs.orEmpty().split('.').getOrNull(1)?.toIntOrNull() == 5

private val PQ_TO_LIGHT = FloatArray(256) { code ->
    val v = (code / 255.0).pow(1 / 78.84375)
    // 1.0 is 100 nits, the brightness of ordinary video.
    (((v - 0.8359375).coerceAtLeast(0.0) / (18.8515625 - 18.6875 * v)).pow(1 / 0.1593017578125) * 100.0).toFloat()
}
private val LIGHT_TO_SCREEN = IntArray(1024) { step -> ((step / 1023.0).pow(2 / 2.2) * 255).roundToInt() }

/** HDR10 colours to ordinary ones, in place; [greyOnly] keeps just the brightness. */
internal fun seekToneMapPq(pixels: IntArray, greyOnly: Boolean) {
    for (i in pixels.indices) {
        val pixel = pixels[i]
        var r = PQ_TO_LIGHT[pixel shr 16 and 0xFF]
        var g = PQ_TO_LIGHT[pixel shr 8 and 0xFF]
        var b = PQ_TO_LIGHT[pixel and 0xFF]
        if (greyOnly) {
            val light = 0.2627f * r + 0.6780f * g + 0.0593f * b
            r = light
            g = light
            b = light
        }
        // Extended Reinhard on the brightest channel, white at 1000 nits.
        val peak = maxOf(r, g, b)
        val scale = (1f + peak / 100f) / (1f + peak)
        r *= scale
        g *= scale
        b *= scale
        // BT.2020 to BT.709.
        val red = if (greyOnly) r else 1.6605f * r - 0.5876f * g - 0.0728f * b
        val green = if (greyOnly) g else -0.1246f * r + 1.1329f * g - 0.0083f * b
        val blue = if (greyOnly) b else -0.0182f * r - 0.1006f * g + 1.1187f * b
        pixels[i] = (0xFF shl 24) or (screen(red) shl 16) or (screen(green) shl 8) or screen(blue)
    }
}

private fun screen(light: Float): Int = LIGHT_TO_SCREEN[(sqrt(light.coerceIn(0f, 1f)) * 1023f).roundToInt()]
