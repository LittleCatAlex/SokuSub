package com.sokusub.app.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

/**
 * Blue Archive (BA) visual palette tokens.
 * Strict rules from ba-frontend-style v3.3.3:
 * - Clickable button fills ONLY use: Cyan (#72DAFF), LightBlue (#EAF4FF), White (#FFFFFF), Yellow (#FFD340)
 * - Navy / DeepBlue / Gray are reserved for text, borders, structure, background, and disabled states
 * - ZERO purple in UI controls
 * - Error/Warning colors ONLY for text, icons, or borders (never button fill)
 */
object BaColors {
    val Cyan = Color(0xFF72DAFF)
    val CyanBright = Color(0xFF77DEFF)
    val LightBlue = Color(0xFFEAF4FF)
    val White = Color(0xFFFFFFFF)
    val Yellow = Color(0xFFFFD340)
    val YellowLine = Color(0xEFFFEE00)

    val Navy = Color(0xFF2D4664)
    val DeepBlue = Color(0xFF2D4C72)
    val SlateIcon = Color(0xFF466397)
    val Muted = Color(0xFF5A626E)
    val SecondaryText = Color(0xFF4C5866)
    val DisabledOverlay = Color(0x80556370)

    val CanvasBg = Color(0xFFEDF4FB)
    val PopupSurface = Color(0xFFF8F8F8)
    val Border = Color(0xFFD0E3F5)
    val Divider = Color(0xFFDCE8F4)

    // Semantic text/icon/border ONLY (never button fill)
    val OkText = Color(0xFF0F766E)
    val WarnText = Color(0xFFB45309)
    val ErrorText = Color(0xFFC81E1E)
}

private val BaColorScheme = lightColorScheme(
    primary = BaColors.Cyan,
    onPrimary = BaColors.Navy,
    secondary = BaColors.LightBlue,
    onSecondary = BaColors.Navy,
    tertiary = BaColors.Yellow,
    onTertiary = BaColors.Navy,
    background = BaColors.CanvasBg,
    onBackground = BaColors.Navy,
    surface = BaColors.White,
    onSurface = BaColors.Navy,
    surfaceVariant = BaColors.LightBlue,
    onSurfaceVariant = BaColors.Muted,
    outline = BaColors.Border,
    error = BaColors.ErrorText,
    onError = BaColors.White
)

@Composable
fun SokuSubTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = BaColorScheme,
        content = content
    )
}
