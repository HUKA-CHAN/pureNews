package com.example.ui.theme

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

private val LightColorScheme = lightColorScheme(
    primary = BrandCrimson,
    onPrimary = Color.White,
    primaryContainer = Color(0xFFFFE5E5),
    onPrimaryContainer = Color(0xFF5C0A0A),
    secondary = AdGuardEmerald,
    onSecondary = Color.White,
    secondaryContainer = AdGuardEmeraldContainerLight,
    onSecondaryContainer = Color(0xFF0A361C),
    tertiary = BrandNavy,
    onTertiary = Color.White,
    background = PaperBackground,
    onBackground = InkPrimary,
    surface = PaperSurface,
    onSurface = InkPrimary,
    surfaceVariant = PaperSurfaceVariant,
    onSurfaceVariant = InkSecondary,
    outline = OutlineLight,
)

private val DarkColorScheme = darkColorScheme(
    primary = BrandCrimsonDark,
    onPrimary = Color(0xFF3A0404),
    primaryContainer = Color(0xFF5E1414),
    onPrimaryContainer = Color(0xFFFFDAD6),
    secondary = AdGuardEmeraldLight,
    onSecondary = Color(0xFF062916),
    secondaryContainer = AdGuardEmeraldContainerDark,
    onSecondaryContainer = Color(0xFFB7F0CE),
    tertiary = Color(0xFF8AB4F8),
    onTertiary = Color(0xFF0B2545),
    background = SlateBackground,
    onBackground = SlateInkPrimary,
    surface = SlateSurface,
    onSurface = SlateInkPrimary,
    surfaceVariant = SlateSurfaceVariant,
    onSurfaceVariant = SlateInkSecondary,
    outline = OutlineDark,
)

@Composable
fun PureNewsTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    dynamicColor: Boolean = false,
    content: @Composable () -> Unit,
) {
    val colorScheme = when {
        dynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S -> {
            val context = LocalContext.current
            if (darkTheme) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
        }
        darkTheme -> DarkColorScheme
        else -> LightColorScheme
    }

    MaterialTheme(
        colorScheme = colorScheme,
        typography = PureNewsTypography,
        content = content,
    )
}
