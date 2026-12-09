package co.camilo.readerldx.ui.theme

import android.os.Build
import androidx.activity.compose.LocalActivity
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialExpressiveTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat

/** Fallback palette below Android 12: warm paper and ink, seeded from a bookbinding brown. */
internal val LightColors = lightColorScheme(
    primary = Color(0xFF805533), onPrimary = Color.White,
    primaryContainer = Color(0xFFFFDCC2), onPrimaryContainer = Color(0xFF2E1500),
    secondary = Color(0xFF735943), onSecondary = Color.White,
    secondaryContainer = Color(0xFFFFDCC2), onSecondaryContainer = Color(0xFF291806),
    tertiary = Color(0xFF5B6237), onTertiary = Color.White,
    tertiaryContainer = Color(0xFFE0E7B1), onTertiaryContainer = Color(0xFF181E00),
    surface = Color(0xFFFFF8F4), onSurface = Color(0xFF211A15),
    background = Color(0xFFFFF8F4), onBackground = Color(0xFF211A15),
    surfaceVariant = Color(0xFFF3DFD2), onSurfaceVariant = Color(0xFF52443A),
    surfaceContainerLowest = Color.White, surfaceContainerLow = Color(0xFFFEF1EA),
    surfaceContainer = Color(0xFFF8EBE4), surfaceContainerHigh = Color(0xFFF2E6DE),
    surfaceContainerHighest = Color(0xFFECE0D8),
    outline = Color(0xFF857468), outlineVariant = Color(0xFFD7C3B6),
    error = Color(0xFFBA1A1A), onError = Color.White,
    errorContainer = Color(0xFFFFDAD6), onErrorContainer = Color(0xFF410002),
)

/** Chrome for the Sepia page: neutrals pulled from its paper (#F4ECD8) and ink (#4A3B2C), no pink or peach. */
val SepiaColors = lightColorScheme(
    primary = Color(0xFF6E5530), onPrimary = Color.White,
    // Deep enough to read as "selected" against the paper-toned containers, like the other themes' accents.
    primaryContainer = Color(0xFFD6BC85), onPrimaryContainer = Color(0xFF2A1F0D),
    secondary = Color(0xFF6A5B44), onSecondary = Color.White,
    secondaryContainer = Color(0xFFD9C79F), onSecondaryContainer = Color(0xFF2A2214),
    tertiary = Color(0xFF55633A), onTertiary = Color.White,
    tertiaryContainer = Color(0xFFDCE6BE), onTertiaryContainer = Color(0xFF161E05),
    surface = Color(0xFFF7F0DF), onSurface = Color(0xFF2E2619),
    background = Color(0xFFF7F0DF), onBackground = Color(0xFF2E2619),
    surfaceVariant = Color(0xFFE9DFC8), onSurfaceVariant = Color(0xFF574B38),
    surfaceContainerLowest = Color(0xFFFBF7EC), surfaceContainerLow = Color(0xFFF3EBD8),
    // A step darker than the paper so glass and buttons read as objects on it.
    surfaceContainer = Color(0xFFEAE0C6), surfaceContainerHigh = Color(0xFFE2D5B6),
    surfaceContainerHighest = Color(0xFFDACCAA),
    outline = Color(0xFF7F7058), outlineVariant = Color(0xFFBFAF8C),
    error = Color(0xFFBA1A1A), onError = Color.White,
    errorContainer = Color(0xFFFFDAD6), onErrorContainer = Color(0xFF410002),
)

internal val DarkColors = darkColorScheme(
    primary = Color(0xFFF4BB91), onPrimary = Color(0xFF4A2808),
    primaryContainer = Color(0xFF653E1D), onPrimaryContainer = Color(0xFFFFDCC2),
    secondary = Color(0xFFE2C0A5), onSecondary = Color(0xFF412C18),
    secondaryContainer = Color(0xFF5A422D), onSecondaryContainer = Color(0xFFFFDCC2),
    tertiary = Color(0xFFC4CB97), onTertiary = Color(0xFF2D330D),
    tertiaryContainer = Color(0xFF434A22), onTertiaryContainer = Color(0xFFE0E7B1),
    surface = Color(0xFF19120D), onSurface = Color(0xFFEFE0D7),
    background = Color(0xFF19120D), onBackground = Color(0xFFEFE0D7),
    surfaceVariant = Color(0xFF52443A), onSurfaceVariant = Color(0xFFD7C3B6),
    surfaceContainerLowest = Color(0xFF130D08), surfaceContainerLow = Color(0xFF211A15),
    surfaceContainer = Color(0xFF261E19), surfaceContainerHigh = Color(0xFF312823),
    surfaceContainerHighest = Color(0xFF3C332D),
    outline = Color(0xFFA08D81), outlineVariant = Color(0xFF52443A),
    error = Color(0xFFFFB4AB), onError = Color(0xFF690005),
    errorContainer = Color(0xFF93000A), onErrorContainer = Color(0xFFFFDAD6),
)

internal val AppShapes = Shapes(
    extraSmall = RoundedCornerShape(12.dp), small = RoundedCornerShape(16.dp),
    medium = RoundedCornerShape(24.dp), large = RoundedCornerShape(28.dp),
    extraLarge = RoundedCornerShape(32.dp),
)

@Composable
fun appColorScheme(darkTheme: Boolean, dynamicColor: Boolean = true): ColorScheme =
    if (dynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        if (darkTheme) dynamicDarkColorScheme(LocalContext.current) else dynamicLightColorScheme(LocalContext.current)
    } else if (darkTheme) DarkColors else LightColors

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun ReaderLdxTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    dynamicColor: Boolean = true,
    colorScheme: ColorScheme? = null,
    content: @Composable () -> Unit,
) {
    // System bar icons follow this theme; a nested theme (the reader's) restores the outer one when it leaves.
    val activity = LocalActivity.current
    if (activity != null) DisposableEffect(darkTheme) {
        val bars = WindowCompat.getInsetsController(activity.window, activity.window.decorView)
        val status = bars.isAppearanceLightStatusBars
        val nav = bars.isAppearanceLightNavigationBars
        bars.isAppearanceLightStatusBars = !darkTheme
        bars.isAppearanceLightNavigationBars = !darkTheme
        onDispose {
            bars.isAppearanceLightStatusBars = status
            bars.isAppearanceLightNavigationBars = nav
        }
    }
    MaterialExpressiveTheme(
        colorScheme = colorScheme ?: appColorScheme(darkTheme, dynamicColor),
        typography = AppTypography,
        shapes = AppShapes,
        content = content,
    )
}
