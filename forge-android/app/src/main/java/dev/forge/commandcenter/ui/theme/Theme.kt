package dev.forge.commandcenter.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

@Immutable
data class ForgeSemanticColors(
    val success: Color,
    val successContainer: Color,
    val warning: Color,
    val warningContainer: Color,
    val danger: Color,
    val dangerContainer: Color,
    val diffAddBg: Color,
    val diffDelBg: Color,
    val subtleSurface: Color,
    val hairline: Color
)

private val DarkSemantic = ForgeSemanticColors(
    success = Color(0xFF34D399),
    successContainer = Color(0x2434D399),
    warning = Color(0xFFFBBF24),
    warningContainer = Color(0x24FBBF24),
    danger = Color(0xFFFB7185),
    dangerContainer = Color(0x24FB7185),
    diffAddBg = Color(0x1F34D399),
    diffDelBg = Color(0x1FFB7185),
    subtleSurface = Color(0xFF161E2B),
    hairline = Color(0xFF253042)
)

private val LightSemantic = ForgeSemanticColors(
    success = Color(0xFF047857),
    successContainer = Color(0x1F059669),
    warning = Color(0xFFB45309),
    warningContainer = Color(0x1FD97706),
    danger = Color(0xFFBE123C),
    dangerContainer = Color(0x1FE11D48),
    diffAddBg = Color(0x18059669),
    diffDelBg = Color(0x18E11D48),
    subtleSurface = Color(0xFFF1F5F9),
    hairline = Color(0xFFE2E8F0)
)

val LocalForgeColors = staticCompositionLocalOf { DarkSemantic }

private val ForgeDarkScheme = darkColorScheme(
    primary = Color(0xFF38BDF8),
    onPrimary = Color(0xFF062335),
    primaryContainer = Color(0xFF0C4A6E),
    onPrimaryContainer = Color(0xFFE0F2FE),
    secondary = Color(0xFF94A3B8),
    onSecondary = Color(0xFF0F172A),
    background = Color(0xFF0B111B),
    onBackground = Color(0xFFE5EDF5),
    surface = Color(0xFF111827),
    onSurface = Color(0xFFE5EDF5),
    surfaceVariant = Color(0xFF1A2332),
    onSurfaceVariant = Color(0xFF94A3B8),
    outline = Color(0xFF2A3649),
    outlineVariant = Color(0xFF1E293B),
    error = Color(0xFFFB7185),
    onError = Color(0xFF3F0616)
)

private val ForgeLightScheme = lightColorScheme(
    primary = Color(0xFF0284C7),
    onPrimary = Color(0xFFFFFFFF),
    primaryContainer = Color(0xFFE0F2FE),
    onPrimaryContainer = Color(0xFF0C4A6E),
    secondary = Color(0xFF475569),
    onSecondary = Color(0xFFFFFFFF),
    background = Color(0xFFF8FAFC),
    onBackground = Color(0xFF0F172A),
    surface = Color(0xFFFFFFFF),
    onSurface = Color(0xFF0F172A),
    surfaceVariant = Color(0xFFF1F5F9),
    onSurfaceVariant = Color(0xFF64748B),
    outline = Color(0xFFCBD5E1),
    outlineVariant = Color(0xFFE2E8F0),
    error = Color(0xFFBE123C),
    onError = Color(0xFFFFFFFF)
)

private val ForgeTypography = Typography(
    titleMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.SemiBold,
        fontSize = 16.sp,
        lineHeight = 22.sp,
        letterSpacing = (-0.2).sp
    ),
    titleSmall = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.SemiBold,
        fontSize = 14.sp,
        lineHeight = 20.sp
    ),
    bodyMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Normal,
        fontSize = 13.5.sp,
        lineHeight = 19.sp
    ),
    bodySmall = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Normal,
        fontSize = 12.sp,
        lineHeight = 16.sp
    ),
    labelMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Medium,
        fontSize = 12.sp,
        lineHeight = 16.sp
    ),
    labelSmall = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Medium,
        fontSize = 11.sp,
        lineHeight = 14.sp
    )
)

@Composable
fun ForgeTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit
) {
    val scheme = if (darkTheme) ForgeDarkScheme else ForgeLightScheme
    val semantics = if (darkTheme) DarkSemantic else LightSemantic

    CompositionLocalProvider(LocalForgeColors provides semantics) {
        MaterialTheme(
            colorScheme = scheme,
            typography = ForgeTypography,
            content = content
        )
    }
}
