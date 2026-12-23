package com.fearmikey.thunderclap.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.DeviceFontFamilyName
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

/** Design tokens from docs/design (always-dark range UI, blaze orange for live fire, cyan for dry fire). */
object Tc {
    val Bg = Color(0xFF0C0D0F)
    val Surface1 = Color(0xFF15171A)
    val Surface2 = Color(0xFF1D2024)
    val Surface3 = Color(0xFF262A2F)
    val Line = Color(0xFF2B3036)
    val Ink = Color(0xFFF3F1EC)
    val Muted = Color(0xFF8E939A)
    val Dim = Color(0xFF5D6268)
    val Live = Color(0xFFFF6A1A)
    val LiveBright = Color(0xFFFF8A45)
    val OnLive = Color(0xFF160900)
    val Dry = Color(0xFF35C8E0)
    val OnDry = Color(0xFF021216)
    val Good = Color(0xFF58D27A)
    /** Amber between Good and Bad (the video hit factor gauge's "just under" zone). */
    val Warn = Color(0xFFFFB627)
    val Bad = Color(0xFFFF5148)
}

/**
 * Numbers and labels use the system condensed sans (Roboto Condensed on stock Android), so no font
 * files ship in the APK. Use with FontFeature "tnum" for timer digits (see [Digits]).
 */
val Condensed: FontFamily = FontFamily(
    listOf(FontWeight.Normal, FontWeight.Medium, FontWeight.SemiBold, FontWeight.Bold).map {
        Font(DeviceFontFamilyName("sans-serif-condensed"), it)
    }
)

object Digits {
    fun style(sizeSp: Int, weight: FontWeight = FontWeight.SemiBold) =
        TextStyle(fontFamily = Condensed, fontWeight = weight, fontSize = sizeSp.sp, fontFeatureSettings = "tnum")

    /** Small caps-style section labels ("TOTAL", "FIRST SHOT"). */
    val label = TextStyle(fontFamily = Condensed, fontWeight = FontWeight.Bold, fontSize = 12.sp, letterSpacing = 1.7.sp)
}

private val colors = darkColorScheme(
    primary = Tc.Live, onPrimary = Tc.OnLive,
    secondary = Tc.Dry, onSecondary = Tc.OnDry,
    background = Tc.Bg, onBackground = Tc.Ink,
    surface = Tc.Bg, onSurface = Tc.Ink,
    surfaceVariant = Tc.Surface1, onSurfaceVariant = Tc.Muted,
    surfaceContainer = Tc.Surface1, surfaceContainerHigh = Tc.Surface2, surfaceContainerHighest = Tc.Surface3,
    outline = Tc.Line, outlineVariant = Tc.Line,
    error = Tc.Bad,
)

@Composable
fun ThunderclapTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = colors, typography = Typography(), content = content)
}
