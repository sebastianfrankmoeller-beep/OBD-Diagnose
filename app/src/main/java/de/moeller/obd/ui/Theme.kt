package de.moeller.obd.ui

import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.dp
import de.moeller.obd.App
import de.moeller.obd.dtc.Severity
import de.moeller.obd.settings.AccentColor
import de.moeller.obd.settings.ThemeMode
import de.moeller.obd.settings.ThemeSettings

private fun scale(t: TextStyle, f: Float) = t.copy(fontSize = t.fontSize * f, lineHeight = t.lineHeight * f)

private fun scaledTypography(f: Float): Typography {
    val b = Typography()
    if (f == 1f) return b
    return Typography(
        displayLarge = scale(b.displayLarge, f), displayMedium = scale(b.displayMedium, f), displaySmall = scale(b.displaySmall, f),
        headlineLarge = scale(b.headlineLarge, f), headlineMedium = scale(b.headlineMedium, f), headlineSmall = scale(b.headlineSmall, f),
        titleLarge = scale(b.titleLarge, f), titleMedium = scale(b.titleMedium, f), titleSmall = scale(b.titleSmall, f),
        bodyLarge = scale(b.bodyLarge, f), bodyMedium = scale(b.bodyMedium, f), bodySmall = scale(b.bodySmall, f),
        labelLarge = scale(b.labelLarge, f), labelMedium = scale(b.labelMedium, f), labelSmall = scale(b.labelSmall, f)
    )
}

private fun schemeFor(accent: Color, dark: Boolean, black: Boolean): ColorScheme {
    val onAccent = if (accent.luminance() > 0.5f) Color(0xFF1A1A1A) else Color.White
    return if (dark) {
        val bg = if (black) Color.Black else Color(0xFF111418)
        val surface = if (black) Color(0xFF0A0A0A) else Color(0xFF171B20)
        darkColorScheme(
            primary = accent, onPrimary = onAccent,
            primaryContainer = accent.copy(alpha = 0.35f).compositeOver(surface), onPrimaryContainer = Color.White,
            secondary = accent, secondaryContainer = accent.copy(alpha = 0.25f).compositeOver(surface),
            background = bg, surface = surface,
            surfaceVariant = if (black) Color(0xFF151515) else Color(0xFF222831),
            surfaceContainer = if (black) Color(0xFF101010) else Color(0xFF1C2127)
        )
    } else {
        lightColorScheme(
            primary = accent, onPrimary = onAccent,
            primaryContainer = accent.copy(alpha = 0.25f).compositeOver(Color.White), onPrimaryContainer = Color(0xFF1A1A1A),
            secondary = accent, secondaryContainer = accent.copy(alpha = 0.18f).compositeOver(Color.White),
            surfaceVariant = Color(0xFFEEF0F3)
        )
    }
}

@Composable
fun ObdTheme(content: @Composable () -> Unit) {
    val t: ThemeSettings by App.instance.settings.theme.collectAsState()
    val systemDark = isSystemInDarkTheme()
    val dark = when (t.mode) {
        ThemeMode.SYSTEM -> systemDark
        ThemeMode.LIGHT -> false
        ThemeMode.DARK, ThemeMode.BLACK -> true
    }
    val black = t.mode == ThemeMode.BLACK
    var scheme = if (t.accent == AccentColor.DYNAMIC && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        val ctx = LocalContext.current
        if (dark) dynamicDarkColorScheme(ctx) else dynamicLightColorScheme(ctx)
    } else {
        val accent = if (t.accent == AccentColor.DYNAMIC) Color(AccentColor.RENAULT.argb) else Color(t.accent.argb)
        schemeFor(accent, dark, black)
    }
    if (black) scheme = scheme.copy(background = Color.Black, surface = Color(0xFF0A0A0A))
    if (t.tintedCards) {
        scheme = scheme.copy(surfaceVariant = scheme.primary.copy(alpha = if (dark) 0.12f else 0.08f).compositeOver(scheme.surface))
    }
    val r = t.corners.dp.dp
    val shapes = Shapes(
        extraSmall = RoundedCornerShape(r / 4), small = RoundedCornerShape(r / 2),
        medium = RoundedCornerShape(r * 3 / 4), large = RoundedCornerShape(r), extraLarge = RoundedCornerShape(r * 3 / 2)
    )
    MaterialTheme(colorScheme = scheme, typography = scaledTypography(t.fontSize.scale), shapes = shapes, content = content)
}

fun severityColor(s: Severity): Color = when (s) {
    Severity.LOW -> Color(0xFF43A047)
    Severity.MEDIUM -> Color(0xFFF9A825)
    Severity.HIGH -> Color(0xFFEF6C00)
    Severity.CRITICAL -> Color(0xFFD32F2F)
}

val OkGreen = Color(0xFF43A047)
val WarnOrange = Color(0xFFEF6C00)
