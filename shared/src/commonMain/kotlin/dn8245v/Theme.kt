package dn8245v

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

private val Light = lightColorScheme(
    primary = Color(0xFF1757AC), onPrimary = Color.White, primaryContainer = Color(0xFFDCE9FB), onPrimaryContainer = Color(0xFF0E3D7E),
    secondaryContainer = Color(0xFFDCE9FB), onSecondaryContainer = Color(0xFF0E3D7E),
    background = Color(0xFFF4F6F8), onBackground = Color(0xFF191C20), surface = Color(0xFFF4F6F8), onSurface = Color(0xFF191C20),
    surfaceContainerLow = Color.White, surfaceContainer = Color.White, surfaceContainerHigh = Color.White, surfaceContainerHighest = Color(0xFFE9EDF2),
    surfaceVariant = Color(0xFFE9EDF2), onSurfaceVariant = Color(0xFF565E68), outline = Color(0xFF8A929C), outlineVariant = Color(0xFFDDE2E8),
    error = Color(0xFFB3261E), errorContainer = Color(0xFFFBE4E2), onErrorContainer = Color(0xFF7A1610),
)
private val Dark = darkColorScheme(
    primary = Color(0xFF84B9F3), onPrimary = Color(0xFF062A5A), primaryContainer = Color(0xFF1B3B63), onPrimaryContainer = Color(0xFFD5E6FB),
    secondaryContainer = Color(0xFF1B3B63), onSecondaryContainer = Color(0xFFD5E6FB),
    background = Color(0xFF111417), onBackground = Color(0xFFE6E9ED), surface = Color(0xFF111417), onSurface = Color(0xFFE6E9ED),
    surfaceContainerLow = Color(0xFF1A1E22), surfaceContainer = Color(0xFF1A1E22), surfaceContainerHigh = Color(0xFF20252A), surfaceContainerHighest = Color(0xFF2A3036),
    surfaceVariant = Color(0xFF2A3036), onSurfaceVariant = Color(0xFFA6AFB9), outline = Color(0xFF78818B), outlineVariant = Color(0xFF2F363D),
    error = Color(0xFFF2A29C), errorContainer = Color(0xFF55211D), onErrorContainer = Color(0xFFFBDAD7),
)

@Composable
fun AppTheme(dark: Boolean = isSystemInDarkTheme(), content: @Composable () -> Unit) = MaterialTheme(
    colorScheme = if (dark) Dark else Light,
    shapes = Shapes(small = RoundedCornerShape(8.dp), medium = RoundedCornerShape(12.dp), large = RoundedCornerShape(16.dp)),
    content = content,
)
