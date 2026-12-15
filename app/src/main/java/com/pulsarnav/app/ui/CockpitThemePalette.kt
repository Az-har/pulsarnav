package com.pulsarnav.app.ui

import com.pulsarnav.app.data.AppSettings

private fun oledRgb(r: Int, g: Int, b: Int): Int =
    (0xFF shl 24) or ((r and 0xFF) shl 16) or ((g and 0xFF) shl 8) or (b and 0xFF)

private fun oledHex(hex: String): Int {
    val clean = hex.removePrefix("#")
    val value = clean.toLong(16).toInt()
    return if (clean.length == 6) (0xFF shl 24) or value else value
}

private const val OLED_BLACK = 0xFF000000.toInt()
private const val OLED_WHITE = 0xFFFFFFFF.toInt()

data class CockpitTheme(
    val id: String,
    val name: String,
    val displayName: String,
    val isLight: Boolean,
    val backgroundColor: Int,
    val surfaceColor: Int,
    val cardColor: Int,
    val cardBorderColor: Int,
    val textPrimaryColor: Int,
    val textSecondaryColor: Int,
    val textTertiaryColor: Int,
    val primaryColor: Int,
    val onPrimaryColor: Int,
    val accentColor: Int,
    val subtleColor: Int,
    val borderColor: Int
)

private data class SurfacePalette(
    val backgroundColor: Int,
    val surfaceColor: Int,
    val cardColor: Int,
    val cardBorderColor: Int,
    val textPrimaryColor: Int,
    val textSecondaryColor: Int,
    val textTertiaryColor: Int
)

private data class AccentSpec(
    val id: String,
    val name: String,
    val primaryHex: String,
    val onPrimary: Int,
    val accentHex: String,
    val subtleHex: String,
    val borderHex: String
)

object CockpitThemePalette {

    private val LIGHT_SURFACE = SurfacePalette(
        backgroundColor = oledHex("#F4F5F8"),
        surfaceColor = oledHex("#FFFFFF"),
        cardColor = oledHex("#FFFFFF"),
        cardBorderColor = oledHex("#E2E8F0"),
        textPrimaryColor = oledHex("#0F172A"),
        textSecondaryColor = oledHex("#475569"),
        textTertiaryColor = oledHex("#64748B")
    )

    private val DARK_SURFACE = SurfacePalette(
        backgroundColor = oledHex("#000000"),
        surfaceColor = oledHex("#000000"),
        cardColor = oledHex("#08090D"),
        cardBorderColor = oledHex("#232632"),
        textPrimaryColor = oledHex("#FFFFFF"),
        textSecondaryColor = oledHex("#B0B4C3"),
        textTertiaryColor = oledHex("#8A8FA3")
    )

    private val AMOLED_DARK_SURFACE = SurfacePalette(
        backgroundColor = oledHex("#000000"),
        surfaceColor = oledHex("#000000"),
        cardColor = oledHex("#000000"),
        cardBorderColor = oledHex("#282B36"),
        textPrimaryColor = oledHex("#FFFFFF"),
        textSecondaryColor = oledHex("#B0B4C3"),
        textTertiaryColor = oledHex("#8A8FA3")
    )

    private val LIGHT_SPECS = mapOf(
        AppSettings.THEME_AMOLED to AccentSpec(AppSettings.THEME_AMOLED, "Pearl Minimal", "#0F172A", OLED_WHITE, "#0F172A", "#F1F5F9", "#CBD5E1"),
        AppSettings.THEME_STEALTH to AccentSpec(AppSettings.THEME_STEALTH, "Stealth Platinum", "#334155", OLED_WHITE, "#334155", "#F1F5F9", "#CBD5E1"),
        AppSettings.THEME_AMBER to AccentSpec(AppSettings.THEME_AMBER, "Neon Amber", "#D97706", OLED_WHITE, "#B45309", "#FEF3C7", "#FDE68A"),
        AppSettings.THEME_MINT to AccentSpec(AppSettings.THEME_MINT, "Hyper Mint", "#059669", OLED_WHITE, "#047857", "#ECFDF5", "#A7F3D0"),
        AppSettings.THEME_BLUE to AccentSpec(AppSettings.THEME_BLUE, "Liquid Blue", "#0284C7", OLED_WHITE, "#0369A1", "#F0F9FF", "#BAE6FD"),
        AppSettings.THEME_WINE_RED to AccentSpec(AppSettings.THEME_WINE_RED, "Wine Red", "#9E1B32", OLED_WHITE, "#9E1B32", "#FDF2F4", "#F8D7DA")
    )

    private val DARK_SPECS = mapOf(
        AppSettings.THEME_AMOLED to AccentSpec(AppSettings.THEME_AMOLED, "Pure OLED Black", "#FFFFFF", OLED_BLACK, "#FFFFFF", "#111319", "#3A3E4D"),
        AppSettings.THEME_STEALTH to AccentSpec(AppSettings.THEME_STEALTH, "Stealth Silver", "#475569", OLED_WHITE, "#CBD5E1", "#10141E", "#334155"),
        AppSettings.THEME_AMBER to AccentSpec(AppSettings.THEME_AMBER, "Neon Amber", "#D97706", OLED_WHITE, "#FBBF24", "#1E1305", "#6B440E"),
        AppSettings.THEME_MINT to AccentSpec(AppSettings.THEME_MINT, "Hyper Mint", "#059669", OLED_WHITE, "#34D399", "#071E15", "#12573E"),
        AppSettings.THEME_BLUE to AccentSpec(AppSettings.THEME_BLUE, "Liquid Blue", "#0284C7", OLED_WHITE, "#38BDF8", "#061A2B", "#154E75"),
        AppSettings.THEME_WINE_RED to AccentSpec(AppSettings.THEME_WINE_RED, "Wine Red", "#B81D38", OLED_WHITE, "#FF4D6D", "#1E090E", "#5E1B2A")
    )

    fun getThemeDefinition(
        themeKey: String,
        isLight: Boolean,
        customRed: Int = 158,
        customGreen: Int = 27,
        customBlue: Int = 50
    ): CockpitTheme {
        val surface = when {
            isLight -> LIGHT_SURFACE
            themeKey == AppSettings.THEME_AMOLED -> AMOLED_DARK_SURFACE
            else -> DARK_SURFACE
        }

        if (themeKey == AppSettings.THEME_CUSTOM) {
            return buildCustomTheme(surface, isLight, customRed, customGreen, customBlue)
        }

        val spec = (if (isLight) LIGHT_SPECS else DARK_SPECS)[themeKey]
            ?: (if (isLight) LIGHT_SPECS else DARK_SPECS).getValue(AppSettings.THEME_WINE_RED)

        return CockpitTheme(
            id = spec.id,
            name = spec.name,
            displayName = spec.name,
            isLight = isLight,
            backgroundColor = surface.backgroundColor,
            surfaceColor = surface.surfaceColor,
            cardColor = surface.cardColor,
            cardBorderColor = surface.cardBorderColor,
            textPrimaryColor = surface.textPrimaryColor,
            textSecondaryColor = surface.textSecondaryColor,
            textTertiaryColor = surface.textTertiaryColor,
            primaryColor = oledHex(spec.primaryHex),
            onPrimaryColor = spec.onPrimary,
            accentColor = oledHex(spec.accentHex),
            subtleColor = oledHex(spec.subtleHex),
            borderColor = oledHex(spec.borderHex)
        )
    }

    internal fun relativeLuminanceRgb(r: Int, g: Int, b: Int): Double {
        fun linearize(channel: Int): Double {
            val c = channel.coerceIn(0, 255) / 255.0
            return if (c <= 0.04045) c / 12.92 else Math.pow((c + 0.055) / 1.055, 2.4)
        }
        return 0.2126 * linearize(r) + 0.7152 * linearize(g) + 0.0722 * linearize(b)
    }

    internal fun contrastRatioRgb(
        fgR: Int,
        fgG: Int,
        fgB: Int,
        bgR: Int,
        bgG: Int,
        bgB: Int
    ): Double {
        val lum1 = relativeLuminanceRgb(fgR, fgG, fgB)
        val lum2 = relativeLuminanceRgb(bgR, bgG, bgB)
        val hi = maxOf(lum1, lum2)
        val lo = minOf(lum1, lum2)
        return (hi + 0.05) / (lo + 0.05)
    }

    /**
     * Preserves the user's chosen hue while nudging luminance just enough to meet WCAG AA contrast
     * (4.5:1 by default) against the active card surface so custom RGB themes never render
     * illegible light-on-light or dark-on-dark accent text/icons.
     */
    internal fun adjustCustomAccentRgb(
        r: Int,
        g: Int,
        b: Int,
        surfaceR: Int,
        surfaceG: Int,
        surfaceB: Int,
        isLight: Boolean,
        minContrast: Double = 4.5
    ): Triple<Int, Int, Int> {
        val cr = r.coerceIn(0, 255)
        val cg = g.coerceIn(0, 255)
        val cb = b.coerceIn(0, 255)
        if (contrastRatioRgb(cr, cg, cb, surfaceR, surfaceG, surfaceB) >= minContrast) {
            return Triple(cr, cg, cb)
        }

        val target = if (isLight) 0 else 255
        var low = 0.0
        var high = 1.0
        for (i in 0 until 18) {
            val mid = (low + high) / 2.0
            val mr = (cr + (target - cr) * mid).toInt().coerceIn(0, 255)
            val mg = (cg + (target - cg) * mid).toInt().coerceIn(0, 255)
            val mb = (cb + (target - cb) * mid).toInt().coerceIn(0, 255)
            if (contrastRatioRgb(mr, mg, mb, surfaceR, surfaceG, surfaceB) >= minContrast) {
                high = mid
            } else {
                low = mid
            }
        }
        val fr = (cr + (target - cr) * high).toInt().coerceIn(0, 255)
        val fg = (cg + (target - cg) * high).toInt().coerceIn(0, 255)
        val fb = (cb + (target - cb) * high).toInt().coerceIn(0, 255)
        return Triple(fr, fg, fb)
    }

    internal fun shouldUseDarkForegroundOnPrimary(r: Int, g: Int, b: Int): Boolean {
        val contrastBlack = contrastRatioRgb(0, 0, 0, r, g, b)
        val contrastWhite = contrastRatioRgb(255, 255, 255, r, g, b)
        return contrastBlack > contrastWhite
    }

    private fun buildCustomTheme(
        surface: SurfacePalette,
        isLight: Boolean,
        r: Int,
        g: Int,
        b: Int
    ): CockpitTheme {
        val cr = r.coerceIn(0, 255)
        val cg = g.coerceIn(0, 255)
        val cb = b.coerceIn(0, 255)
        val customColor = oledRgb(cr, cg, cb)
        val onPrimary = if (shouldUseDarkForegroundOnPrimary(cr, cg, cb)) OLED_BLACK else OLED_WHITE
        val surfaceR = (surface.cardColor shr 16) and 0xFF
        val surfaceG = (surface.cardColor shr 8) and 0xFF
        val surfaceB = surface.cardColor and 0xFF
        val (ar, ag, ab) = adjustCustomAccentRgb(cr, cg, cb, surfaceR, surfaceG, surfaceB, isLight)
        val accentColor = oledRgb(ar, ag, ab)
        val subtle = if (isLight) {
            oledRgb(
                (255 * 0.90 + cr * 0.10).toInt().coerceIn(0, 255),
                (255 * 0.90 + cg * 0.10).toInt().coerceIn(0, 255),
                (255 * 0.90 + cb * 0.10).toInt().coerceIn(0, 255)
            )
        } else {
            oledRgb(
                (cr * 0.16).toInt().coerceIn(0, 255),
                (cg * 0.16).toInt().coerceIn(0, 255),
                (cb * 0.16).toInt().coerceIn(0, 255)
            )
        }
        val border = if (isLight) {
            oledRgb(
                (255 * 0.75 + cr * 0.25).toInt().coerceIn(0, 255),
                (255 * 0.75 + cg * 0.25).toInt().coerceIn(0, 255),
                (255 * 0.75 + cb * 0.25).toInt().coerceIn(0, 255)
            )
        } else {
            oledRgb(
                (cr * 0.36).toInt().coerceIn(0, 255),
                (cg * 0.36).toInt().coerceIn(0, 255),
                (cb * 0.36).toInt().coerceIn(0, 255)
            )
        }

        return CockpitTheme(
            id = AppSettings.THEME_CUSTOM,
            name = "Custom RGB",
            displayName = "Custom RGB",
            isLight = isLight,
            backgroundColor = surface.backgroundColor,
            surfaceColor = surface.surfaceColor,
            cardColor = surface.cardColor,
            cardBorderColor = surface.cardBorderColor,
            textPrimaryColor = surface.textPrimaryColor,
            textSecondaryColor = surface.textSecondaryColor,
            textTertiaryColor = surface.textTertiaryColor,
            primaryColor = customColor,
            onPrimaryColor = onPrimary,
            accentColor = accentColor,
            subtleColor = subtle,
            borderColor = border
        )
    }
}
