package de.moeller.obd.ui

import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import de.moeller.obd.dtc.Severity

private val Dark = darkColorScheme(
    primary = Color(0xFF64B5F6),
    secondary = Color(0xFFFFC107),
    background = Color(0xFF101418),
    surface = Color(0xFF161B21),
    surfaceVariant = Color(0xFF222932)
)
private val Light = lightColorScheme(
    primary = Color(0xFF0D47A1),
    secondary = Color(0xFFF9A825)
)

@Composable
fun ObdTheme(content: @Composable () -> Unit) {
    val dark = isSystemInDarkTheme()
    val scheme = when {
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.S -> {
            val ctx = LocalContext.current
            if (dark) dynamicDarkColorScheme(ctx) else dynamicLightColorScheme(ctx)
        }
        dark -> Dark
        else -> Light
    }
    MaterialTheme(colorScheme = scheme, content = content)
}

fun severityColor(s: Severity): Color = when (s) {
    Severity.LOW -> Color(0xFF43A047)
    Severity.MEDIUM -> Color(0xFFF9A825)
    Severity.HIGH -> Color(0xFFEF6C00)
    Severity.CRITICAL -> Color(0xFFD32F2F)
}

val OkGreen = Color(0xFF43A047)
val WarnOrange = Color(0xFFEF6C00)
