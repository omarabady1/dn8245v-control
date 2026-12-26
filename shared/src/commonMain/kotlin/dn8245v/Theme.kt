package dn8245v

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

private val Light = lightColorScheme(
    primary = Color(0xFF1757AC), onPrimary = Color.White, primaryContainer = Color(0xFFDCE8FB), onPrimaryContainer = Color(0xFF0E3D7E),
    secondaryContainer = Color(0xFFDCE8FB), onSecondaryContainer = Color(0xFF0E3D7E),
    background = Color(0xFFF1F3F6), onBackground = Color(0xFF15191E), surface = Color(0xFFF1F3F6), onSurface = Color(0xFF15191E),
    surfaceContainerLow = Color.White, surfaceContainer = Color.White, surfaceContainerHigh = Color.White, surfaceContainerHighest = Color(0xFFE8ECF1),
    surfaceVariant = Color(0xFFE8ECF1), onSurfaceVariant = Color(0xFF545D68), outline = Color(0xFF818A95), outlineVariant = Color(0xFFE1E5EA),
    inverseSurface = Color(0xFF242A31), inverseOnSurface = Color(0xFFF1F3F6), inversePrimary = Color(0xFF9CC5F7),
    error = Color(0xFFB3261E), errorContainer = Color(0xFFFBE4E2), onErrorContainer = Color(0xFF7A1610),
)
private val Dark = darkColorScheme(
    primary = Color(0xFF8ABDF6), onPrimary = Color(0xFF062A5A), primaryContainer = Color(0xFF1C3A60), onPrimaryContainer = Color(0xFFD5E6FB),
    secondaryContainer = Color(0xFF1C3A60), onSecondaryContainer = Color(0xFFD5E6FB),
    background = Color(0xFF0E1114), onBackground = Color(0xFFE8EBEF), surface = Color(0xFF0E1114), onSurface = Color(0xFFE8EBEF),
    surfaceContainerLow = Color(0xFF181C21), surfaceContainer = Color(0xFF14181C), surfaceContainerHigh = Color(0xFF1E2328), surfaceContainerHighest = Color(0xFF2A3037),
    surfaceVariant = Color(0xFF2A3037), onSurfaceVariant = Color(0xFFA7B0BB), outline = Color(0xFF78818C), outlineVariant = Color(0xFF282E35),
    inverseSurface = Color(0xFFE8EBEF), inverseOnSurface = Color(0xFF181C21), inversePrimary = Color(0xFF1757AC),
    error = Color(0xFFF2A29C), errorContainer = Color(0xFF4E1F1B), onErrorContainer = Color(0xFFFBDAD7),
)

/** Colors Material has no name for. White text reads well on [hero] in both themes. */
class ExtraColors(val hero: Color, val heroLine: Color)

private val LightExtra = ExtraColors(hero = Color(0xFF174A94), heroLine = Color(0xFFA9CEFF))
private val DarkExtra = ExtraColors(hero = Color(0xFF16365F), heroLine = Color(0xFF9CC5F7))
val LocalExtraColors = staticCompositionLocalOf { LightExtra }

/** Same-width digits, so live numbers don't jitter. */
private fun type(size: Int, line: Int, weight: FontWeight = FontWeight.Normal) = TextStyle(fontSize = size.sp, lineHeight = line.sp, fontWeight = weight, fontFeatureSettings = "tnum")

private val Type = Typography(
    displaySmall = type(38, 44, FontWeight.SemiBold),
    headlineMedium = type(28, 34, FontWeight.SemiBold), headlineSmall = type(24, 30, FontWeight.SemiBold),
    titleLarge = type(20, 26, FontWeight.SemiBold), titleMedium = type(16, 22, FontWeight.SemiBold), titleSmall = type(14, 20, FontWeight.SemiBold),
    bodyLarge = type(16, 22), bodyMedium = type(14, 20), bodySmall = type(13, 18),
    labelLarge = type(14, 20, FontWeight.Medium), labelMedium = type(12, 16, FontWeight.Medium), labelSmall = type(12, 16, FontWeight.Medium),
)

@Composable
fun AppTheme(dark: Boolean = isSystemInDarkTheme(), content: @Composable () -> Unit) =
    CompositionLocalProvider(LocalExtraColors provides if (dark) DarkExtra else LightExtra) {
        MaterialTheme(
            colorScheme = if (dark) Dark else Light, typography = Type,
            shapes = Shapes(small = RoundedCornerShape(10.dp), medium = RoundedCornerShape(14.dp), large = RoundedCornerShape(20.dp), extraLarge = RoundedCornerShape(28.dp)),
            content = content,
        )
    }
