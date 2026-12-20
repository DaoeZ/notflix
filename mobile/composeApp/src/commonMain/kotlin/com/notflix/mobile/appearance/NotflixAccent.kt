package com.notflix.mobile.appearance

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import com.notflix.mobile.streams.NotflixProfileStorage

/** Theme colour choices; red is the Notflix default. Same list and stored names as the TV app. */
enum class NotflixAccentColor(val argb: Long) {
    RED(0xFFE50914),
    BLUE(0xFF2D7FF9),
    GREEN(0xFF1DB954),
    PURPLE(0xFF8B5CF6),
    ORANGE(0xFFF5761A),
    PINK(0xFFE5197F);

    val color: Color get() = Color(argb)
}

/**
 * The accent every Notflix screen reads ([NotflixColors.Accent]). Backed by Compose state, so
 * changing it re-themes the running app.
 */
object NotflixAccent {
    // shortcut: one app-wide choice stored under profile 0; per-profile colours would need a reload on profile switch.
    private const val STORAGE_PROFILE = 0
    private const val KEY = "notflix_accent_color"
    private const val AMOLED_KEY = "notflix_amoled"

    private var loaded = false
    private var selectedState by mutableStateOf(NotflixAccentColor.RED)
    private var amoledState by mutableStateOf(false)

    /** AMOLED: pure black behind everything (promoter 20-12), cards a step above so they still read. */
    val amoled: Boolean get() = amoledState

    val selected: NotflixAccentColor get() = selectedState

    val color: Color get() = selected.color

    /** Darker shade for pressed states and secondary fills (the red's was #B20710). */
    val dark: Color get() = lerp(color, Color.Black, 0.22f)

    private val BaseBackground = Color(0xFF0B0B0D)
    private val BaseSurface = Color(0xFF18181D)
    private val BaseCard = Color(0xFF222228)
    private val BaseDivider = Color(0xFF26262C)
    private val AmoledSurface = Color(0xFF0E0E10)
    private val AmoledCard = Color(0xFF17171B)
    private val AmoledDivider = Color(0xFF1C1C21)

    private fun tinted(base: Color): Color = if (selected == NotflixAccentColor.RED) base else lerp(base, color, 0.08f)

    /** Subtle dark tint matching the chosen accent (classic neutral dark for Red); untinted black with AMOLED. */
    val background: Color get() = if (amoled) Color.Black else tinted(BaseBackground)
    val surface: Color get() = tinted(if (amoled) AmoledSurface else BaseSurface)
    val card: Color get() = tinted(if (amoled) AmoledCard else BaseCard)
    val divider: Color get() = tinted(if (amoled) AmoledDivider else BaseDivider)

    fun select(choice: NotflixAccentColor) {
        loaded = true
        selectedState = choice
        NotflixProfileStorage.save(STORAGE_PROFILE, KEY, choice.name)
    }

    fun setAmoled(enabled: Boolean) {
        loaded = true
        amoledState = enabled
        NotflixProfileStorage.save(STORAGE_PROFILE, AMOLED_KEY, enabled.toString())
    }

    fun ensureLoaded() {
        if (loaded) return
        reload()
    }

    fun reload() {
        loaded = true
        val stored = NotflixProfileStorage.load(STORAGE_PROFILE, KEY)
        val choice = NotflixAccentColor.entries.firstOrNull { it.name == stored } ?: NotflixAccentColor.RED
        if (choice != selectedState) selectedState = choice
        val amoled = NotflixProfileStorage.load(STORAGE_PROFILE, AMOLED_KEY) == "true"
        if (amoled != amoledState) amoledState = amoled
    }

    fun hex(): String = "#" + (selected.argb and 0xFFFFFF).toString(16).padStart(6, '0').uppercase()
}
