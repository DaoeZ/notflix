package com.notflix.mobile.appearance

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameMillis
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import nuvio.composeapp.generated.resources.Res
import nuvio.composeapp.generated.resources.notflix_intro_skip
import org.jetbrains.compose.resources.stringResource
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.tan

/** Device-level switches for the startup intro (same two settings as the TV app). */
internal expect object NotflixIntroStorage {
    fun load(key: String, default: Boolean): Boolean
    fun save(key: String, value: Boolean)
}

/** Plays the intro sound once; stop() releases it early. Null when the platform can't play it. */
internal expect fun notflixIntroPlaySound(uri: String): NotflixIntroSound?

internal fun interface NotflixIntroSound { fun stop() }

internal object NotflixIntroPreference {
    private const val ENABLED = "notflix_intro_enabled"
    private const val SOUND = "notflix_intro_sound"
    var enabled: Boolean
        get() = NotflixIntroStorage.load(ENABLED, true)
        set(v) = NotflixIntroStorage.save(ENABLED, v)
    var sound: Boolean
        get() = NotflixIntroStorage.load(SOUND, true)
        set(v) = NotflixIntroStorage.save(SOUND, v)

    /** Once per process: iOS may mount several Compose roots, only the first one plays it. */
    var played = false
}

private const val INTRO_END = 4.9f

/**
 * Startup intro, drawn from the real wordmark paths (publish/brand/intro-v2 is the reference video):
 * red ribbons glide in from the right into the mirrored N, two deep beats (1.9 s, 2.3 s, in step with
 * assets' notflix_intro.m4a), pull back to the full wordmark, fade to black. A tap skips it.
 */
@Composable
internal fun NotflixIntroOverlay() {
    var running by remember {
        mutableStateOf(!NotflixIntroPreference.played && NotflixIntroPreference.enabled)
    }
    if (!running) return
    var t by remember { mutableFloatStateOf(0f) }
    DisposableEffect(Unit) {
        NotflixIntroPreference.played = true
        val sound = if (NotflixIntroPreference.sound) {
            runCatching { notflixIntroPlaySound(Res.getUri("files/notflix_intro.m4a")) }.getOrNull()
        } else null
        onDispose { sound?.stop() }
    }
    LaunchedEffect(Unit) {
        val start = withFrameMillis { it }
        while (t < INTRO_END) t = withFrameMillis { (it - start) / 1000f }
        running = false
    }
    val skip = stringResource(Res.string.notflix_intro_skip)
    Canvas(
        Modifier.fillMaxSize()
            .semantics { contentDescription = skip }
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) { running = false },
    ) { drawIntro(t) }
}

// ---- Drawing ---------------------------------------------------------------------------------

private val Red = Color(0xFFE50914)
private val RibbonReds = listOf(0xFFE50914, 0xFFB20710, 0xFFFF3B3B, 0xFF7A0006, 0xFFFF6A5C, 0xFFC3000C).map(::Color)

// Real wordmark paths (app/src/main/res/drawable/notflix_wordmark.xml in the TV app), viewBox 738x200.
private val Letters: List<Pair<Float, Path>> by lazy {
    listOf(
        0f to "M0,0h34v200h-34ZM78,0h34v200h-34ZM0.0,179.6L78.0,0.0L112.0,0.0L112.0,20.4L34.0,200.0L0.0,200.0Z",
        128f to "M44,0H56A44,44 0 0 1 100,44V156A44,44 0 0 1 56,200H44A44,44 0 0 1 0,156V44A44,44 0 0 1 44,0ZM48,34H52A14,14 0 0 1 66,48V152A14,14 0 0 1 52,166H48A14,14 0 0 1 34,152V48A14,14 0 0 1 48,34Z",
        244f to "M0,0h104v34h-104ZM35.0,0h34v200h-34Z",
        364f to "M0,0h34v200h-34ZM0,0h92v34h-92ZM0,86h78v32h-78Z",
        472f to "M0,0h34v200h-34ZM0,166h88v34h-88Z",
        576f to "M0,0h34v200h-34Z",
        626f to "M0.0,0.0L38.0,0.0L112.0,200.0L74.0,200.0ZM74.0,0.0L112.0,0.0L38.0,200.0L0.0,200.0Z",
    ).mapIndexed { i, (x, d) ->
        x to PathParser().parsePathString(d).toPath().apply { if (i == 1) fillType = PathFillType.EvenOdd }
    }
}
private val Fold: Path by lazy { PathParser().parsePathString("M0.0,179.6L78.0,0.0L112.0,0.0L112.0,20.4L34.0,200.0L0.0,200.0Z").toPath() }
private val LetterWidths = floatArrayOf(112f, 100f, 104f, 92f, 88f, 34f, 112f)

private class Ribbon(val x: Float, val w: Float, val color: Color, val diagonal: Boolean,
                     val at: Float, val dur: Float, val fromX: Float, val fromScaleY: Float)

// Deterministic, like the reference video: the same ribbons on every start.
private val Ribbons: List<Ribbon> by lazy {
    var seed = 7L
    fun rnd(): Float { seed = (seed * 16807) % 2147483647; return seed / 2147483647f }
    List(34) { i ->
        val w = (6 + rnd() * 26) / 3f
        val t = rnd()
        val zone = i % 3
        val x = when (zone) { 0 -> t * 30f; 1 -> 78f + t * 30f; else -> 22.7f + t * 66.7f }
        Ribbon(x, w, RibbonReds[i % RibbonReds.size], zone == 2,
            at = .1f + rnd() * .3f, dur = .8f + rnd() * .2f,
            fromX = (700 + rnd() * 1100) / 3f, fromScaleY = .3f + rnd() * .5f)
    }
}

private fun clamp01(v: Float) = v.coerceIn(0f, 1f)
private fun prog(t: Float, from: Float, dur: Float) = clamp01((t - from) / dur)
private fun outCubic(p: Float) = 1 - (1 - p).pow(3)
private fun outQuad(p: Float) = 1 - (1 - p) * (1 - p)
private fun inQuad(p: Float) = p * p
private fun inOutCubic(p: Float) = if (p < .5f) 4 * p * p * p else 1 - (-2 * p + 2).pow(3) / 2
private fun lerp(a: Float, b: Float, p: Float) = a + (b - a) * p

private fun DrawScope.drawIntro(t: Float) {
    drawRect(Color.Black)
    val w = size.width; val h = size.height
    // Close-up N, and the final wordmark at 82 % of the width (portrait) or 57 % (landscape).
    val s0 = min(h * .45f / 200f, w * .55f / 112f)
    val s1 = min(w * .82f, h * 1.6f) / 738f
    val endX = -(369f - 56f) * s1

    // Two soft beats and the final glow, in step with the sound.
    fun beat(at: Float, k: Float) = if (t >= at) .06f * k * (1 - outQuad(prog(t, at, .35f))) else 0f
    fun flashBeat(at: Float, k: Float) = if (t >= at) .5f * k * (1 - outQuad(prog(t, at, .35f))) else 0f
    val pull = inOutCubic(prog(t, 2.75f, .8f))
    val sc = lerp(s0, s1, pull) * (1 + beat(1.9f, 1f) + beat(2.3f, 1.15f))
    val offsetX = lerp(0f, endX, pull)
    val flash = maxOf(
        if (t < 1.55f) .45f * prog(t, 1.35f, .2f) else .45f * (1 - outQuad(prog(t, 1.55f, .3f))),
        flashBeat(1.9f, 1f), flashBeat(2.3f, 1.15f),
        if (t < 4.15f) .22f * prog(t, 3.85f, .3f) else .22f * (1 - prog(t, 4.15f, .6f)),
    )
    val centre = Offset(w / 2, h / 2)
    if (flash > 0f) {
        val r = min(w, h) * .62f
        drawCircle(
            Brush.radialGradient(0f to Color(0xFFFF2A2A).copy(alpha = .8f), .45f to Color(0x55E50914), .75f to Color.Transparent,
                center = centre, radius = r),
            radius = r, center = centre, alpha = clamp01(flash),
        )
    }

    // Ribbons, laid out in the N's own units, then faded out as the N lands.
    val ribbonFade = 1 - inOutQuad(prog(t, 1.3f, .4f))
    if (t < 1.7f) {
        withTransform({
            translate(centre.x - 56f * s0, centre.y - 100f * s0)
            scale(s0, s0, pivot = Offset.Zero)
        }) {
            for (r in Ribbons) {
                val p = outCubic(prog(t, r.at, r.dur))
                val alpha = .9f * p * ribbonFade
                if (alpha <= 0f) continue
                val x = r.x + r.fromX * (1 - p)
                val sy = lerp(r.fromScaleY, 1f, p)
                val skew = if (r.diagonal) -tan(21f * kotlin.math.PI.toFloat() / 180f) * p else 0f
                val top = 100f - 100f * sy
                val brush = Brush.verticalGradient(0f to Color.Transparent, .18f to r.color, .82f to r.color, 1f to Color.Transparent,
                    startY = top, endY = top + 200f * sy)
                // Skewed around the bar's vertical middle, like CSS skewX.
                val path = Path().apply {
                    val dx = skew * 100f * sy
                    moveTo(x - dx, top); lineTo(x + r.w - dx, top)
                    lineTo(x + r.w + dx, top + 200f * sy); lineTo(x + dx, top + 200f * sy); close()
                }
                drawPath(path, brush, alpha = alpha * .35f, style = androidx.compose.ui.graphics.drawscope.Stroke(width = r.w * 1.6f))
                drawPath(path, brush, alpha = alpha)
            }
        }
    }

    // The wordmark: the N from 1.3 s, the other letters from 3.15 s one after another.
    val nAlpha = outQuad(prog(t, 1.3f, .3f))
    if (nAlpha > 0f) {
        withTransform({
            translate(centre.x + offsetX - 56f * sc, centre.y - 100f * sc)
            scale(sc, sc, pivot = Offset.Zero)
        }) {
            Letters.forEachIndexed { i, (x, path) ->
                val a: Float; val ls: Float
                if (i == 0) { a = nAlpha; ls = 1f } else {
                    val p = outQuad(prog(t, 3.15f + (i - 1) * .07f, .35f))
                    a = p; ls = lerp(1.12f, 1f, p)
                }
                if (a <= 0f) return@forEachIndexed
                translate(x, 0f) {
                    withTransform({ scale(ls, ls, pivot = Offset(LetterWidths[i] / 2, 100f)) }) {
                        drawPath(path, Red, alpha = a)
                        if (i == 0) drawPath(Fold, Brush.horizontalGradient(0f to Color.Transparent, .5f to Color.Black.copy(alpha = .38f),
                            1f to Color.Transparent, startX = 0f, endX = 112f), alpha = a)
                    }
                }
            }
        }
    }

    // Fade to black.
    val cut = inQuad(prog(t, 4.4f, .5f))
    if (cut > 0f) drawRect(Color.Black, alpha = cut, size = Size(w, h))
}

private fun inOutQuad(p: Float) = if (p < .5f) 2 * p * p else 1 - (-2 * p + 2).pow(2) / 2
