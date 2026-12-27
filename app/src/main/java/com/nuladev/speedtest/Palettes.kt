package com.nuladev.speedtest

import androidx.compose.material3.ColorScheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.ui.graphics.Color

/** A color theme with its dark and light colors. The app remembers it by [id], so the order here can change. */
class Palette(val id: String, val en: String, val sr: String, private val night: IntArray, private val day: IntArray) {
    /** Material 3 colors: background, panel, line, text, quiet text, download, text on download, upload, selected, text on selected */
    fun scheme(dark: Boolean): ColorScheme {
        val c = (if (dark) night else day).map { Color(0xFF000000 or it.toLong()) }
        return if (dark) darkColorScheme(
            background = c[0], surface = c[0], surfaceContainer = c[1], surfaceContainerHigh = c[1], surfaceContainerHighest = c[2], onBackground = c[3], onSurface = c[3],
            onSurfaceVariant = c[4], primary = c[5], onPrimary = c[6], tertiary = c[7], secondaryContainer = c[8], onSecondaryContainer = c[9],
        ) else lightColorScheme(
            background = c[0], surface = c[0], surfaceContainer = c[1], surfaceContainerHigh = c[1], surfaceContainerHighest = c[2], onBackground = c[3], onSurface = c[3],
            onSurfaceVariant = c[4], primary = c[5], onPrimary = c[6], tertiary = c[7], secondaryContainer = c[8], onSecondaryContainer = c[9],
        )
    }
}

private fun tones(vararg c: Int) = c

/**
 * The first six are made with Google's Material color tool from two colors each. Catppuccin (Mocha, Latte) and Nord are the official ones;
 * their light orange and blue are a little darker here, so small text can be read. Every text has a contrast of 4.5 or more.
 */
val PALETTES = listOf(
    Palette(
        "ocean", "Ocean", "Okean",
        tones(0x101418, 0x1C2024, 0x313539, 0xE0E2E8, 0xC2C7CF, 0x94CCFF, 0x003352, 0xFFB4A2, 0x394857, 0xD4E4F6),
        tones(0xF7F9FF, 0xEBEEF3, 0xE0E2E8, 0x181C20, 0x42474E, 0x006399, 0xFFFFFF, 0xA63A1F, 0xD4E4F6, 0x0D1D2A),
    ),
    Palette(
        "forest", "Forest", "Šuma",
        tones(0x10140F, 0x1D211B, 0x323630, 0xE0E4DB, 0xC2C9BD, 0x7BDC78, 0x003909, 0xFFBA22, 0x3B4B38, 0xD6E8CE),
        tones(0xF7FBF1, 0xECEFE6, 0xE0E4DB, 0x191D17, 0x424940, 0x006E1B, 0xFFFFFF, 0x7C5800, 0xD6E8CE, 0x111F0F),
    ),
    Palette(
        "sunset", "Sunset", "Zalazak",
        tones(0x1A110E, 0x271E1A, 0x3D322F, 0xF1DFD9, 0xD8C2BA, 0xFFB598, 0x591C00, 0xD4BBFF, 0x5D4035, 0xFFDBCE),
        tones(0xFFF8F6, 0xFCEAE4, 0xF1DFD9, 0x231A16, 0x53433E, 0xA43D08, 0xFFFFFF, 0x6F46B9, 0xFFDBCE, 0x2C160D),
    ),
    Palette(
        "lavender", "Lavender", "Lavanda",
        tones(0x141318, 0x201F24, 0x36343A, 0xE6E1E9, 0xCAC4CF, 0xCDBDFF, 0x360C8D, 0x00DFBF, 0x494458, 0xE7DEF8),
        tones(0xFDF7FF, 0xF2ECF4, 0xE6E1E9, 0x1C1B20, 0x48454E, 0x6649BD, 0xFFFFFF, 0x006B5A, 0xE7DEF8, 0x1D192B),
    ),
    Palette(
        "berry", "Berry", "Malina",
        tones(0x191113, 0x261D1F, 0x3C3234, 0xF0DEE0, 0xD6C2C4, 0xFFB2BF, 0x660028, 0x8FCDFF, 0x5C3F44, 0xFFD9DE),
        tones(0xFFF8F7, 0xFBEAEB, 0xF0DEE0, 0x22191B, 0x524345, 0xA63454, 0xFFFFFF, 0x006495, 0xFFD9DE, 0x2B1519),
    ),
    Palette(
        "mono", "Mono", "Crno-belo",
        tones(0x131313, 0x1F1F1F, 0x353535, 0xE2E2E2, 0xC6C6C6, 0xF1F1F1, 0x1B1B1B, 0x919191, 0x474747, 0xE2E2E2),
        tones(0xF9F9F9, 0xEEEEEE, 0xE2E2E2, 0x1B1B1B, 0x474747, 0x262626, 0xFFFFFF, 0x6E6E6E, 0xE2E2E2, 0x1B1B1B),
    ),
    Palette(
        "catppuccin", "Catppuccin", "Catppuccin",
        tones(0x1E1E2E, 0x313244, 0x45475A, 0xCDD6F4, 0xBAC2DE, 0xCBA6F7, 0x11111B, 0xFAB387, 0x45475A, 0xCDD6F4),
        tones(0xEFF1F5, 0xE6E9EF, 0xCCD0DA, 0x4C4F69, 0x5C5F77, 0x8839EF, 0xFFFFFF, 0xB54400, 0xCCD0DA, 0x4C4F69),
    ),
    Palette(
        "nord", "Nord", "Nord",
        tones(0x2E3440, 0x3B4252, 0x4C566A, 0xECEFF4, 0xD8DEE9, 0x88C0D0, 0x2E3440, 0xD99580, 0x434C5E, 0xE5E9F0),
        tones(0xECEFF4, 0xE5E9F0, 0xD8DEE9, 0x2E3440, 0x4C566A, 0x466A95, 0xFFFFFF, 0xA3522F, 0xD8DEE9, 0x2E3440),
    ),
)
