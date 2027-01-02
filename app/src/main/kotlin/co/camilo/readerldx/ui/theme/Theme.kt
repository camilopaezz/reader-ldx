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
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat

/** Lumbre uses burnt orange for readable accents on light paper and bright amber on dark surfaces. */
internal val LightColors = lightColorScheme(
    primary = Color(0xFF994508), onPrimary = Color.White,
    primaryContainer = Color(0xFFFFEDBF), onPrimaryContainer = Color(0xFF452416),
    secondary = Color(0xFF74452A), onSecondary = Color.White,
    secondaryContainer = Color(0xFFFFD5A3), onSecondaryContainer = Color(0xFF291806),
    tertiary = Color(0xFF5B6237), onTertiary = Color.White,
    tertiaryContainer = Color(0xFFE0E7B1), onTertiaryContainer = Color(0xFF181E00),
    surface = Color(0xFFFFF9EF), onSurface = Color(0xFF281A12),
    background = Color(0xFFFFF9EF), onBackground = Color(0xFF281A12),
    surfaceVariant = Color(0xFFF4E2CD), onSurfaceVariant = Color(0xFF52443A),
    surfaceContainerLowest = Color.White, surfaceContainerLow = Color(0xFFFFF3E1),
    surfaceContainer = Color(0xFFF9EBD8), surfaceContainerHigh = Color(0xFFF4E5D1),
    surfaceContainerHighest = Color(0xFFEFDEC8),
    inverseSurface = Color(0xFF39281E), inverseOnSurface = Color(0xFFFFF3E1), inversePrimary = Color(0xFFFF9549),
    outline = Color(0xFF857468), outlineVariant = Color(0xFFD7C3B6),
    error = Color(0xFFBA1A1A), onError = Color.White,
    errorContainer = Color(0xFFFFDAD6), onErrorContainer = Color(0xFF410002),
)

/** Chrome for the Sepia page: neutrals pulled from its paper (#F4ECD8) and ink (#4A3B2C), no pink or peach. */
internal val SepiaColors = lightColorScheme(
    primary = Color(0xFF685029), onPrimary = Color.White,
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
    inverseSurface = Color(0xFF3B3223), inverseOnSurface = Color(0xFFF7F0DF), inversePrimary = Color(0xFFDEC38A),
    outline = Color(0xFF7F7058), outlineVariant = Color(0xFFBFAF8C),
    error = Color(0xFFA51515), onError = Color.White,
    errorContainer = Color(0xFFFFDAD6), onErrorContainer = Color(0xFF410002),
)

/** Chrome for the Green page: like [SepiaColors], built from its paper (#D5E8D4) and ink (#1F2E21). */
internal val GreenColors = lightColorScheme(
    primary = Color(0xFF2B5C35), onPrimary = Color.White,
    primaryContainer = Color(0xFF8FC295), onPrimaryContainer = Color(0xFF0A2411),
    secondary = Color(0xFF45604A), onSecondary = Color.White,
    secondaryContainer = Color(0xFFA3C9A6), onSecondaryContainer = Color(0xFF122317),
    tertiary = Color(0xFF285C60), onTertiary = Color.White,
    tertiaryContainer = Color(0xFFB2DDDE), onTertiaryContainer = Color(0xFF00201F),
    surface = Color(0xFFDBECDA), onSurface = Color(0xFF18261A),
    background = Color(0xFFDBECDA), onBackground = Color(0xFF18261A),
    surfaceVariant = Color(0xFFC5DBC4), onSurfaceVariant = Color(0xFF384A3A),
    surfaceContainerLowest = Color(0xFFEDF6EC), surfaceContainerLow = Color(0xFFD3E6D2),
    surfaceContainer = Color(0xFFCADFC9), surfaceContainerHigh = Color(0xFFC0D8BF),
    surfaceContainerHighest = Color(0xFFB5CFB4),
    inverseSurface = Color(0xFF263528), inverseOnSurface = Color(0xFFDBECDA), inversePrimary = Color(0xFF9BD0A1),
    outline = Color(0xFF5F7261), outlineVariant = Color(0xFF93AD94),
    error = Color(0xFFA51515), onError = Color.White,
    errorContainer = Color(0xFFFFDAD6), onErrorContainer = Color(0xFF410002),
)

/** Chrome for the White page: this scheme's accents on the page's own neutrals. */
internal fun ColorScheme.onWhitePage() = copy(
    surface = Color.White, onSurface = Color(0xFF1C1B1A),
    background = Color.White, onBackground = Color(0xFF1C1B1A),
    surfaceVariant = Color(0xFFE6E4E1), onSurfaceVariant = Color(0xFF4B4946),
    surfaceContainerLowest = Color.White, surfaceContainerLow = Color(0xFFF7F6F5),
    surfaceContainer = Color(0xFFF2F1EF), surfaceContainerHigh = Color(0xFFEBEAE7),
    surfaceContainerHighest = Color(0xFFE2E1DE),
    inverseSurface = Color(0xFF31302E), inverseOnSurface = Color(0xFFF4F2F0),
    outline = Color(0xFF7A7774), outlineVariant = Color(0xFFC9C6C2),
)

/** Chrome for the Gray page: this scheme's accents on neutrals stepping up from #222222. */
internal fun ColorScheme.onGrayPage() = copy(
    surface = Color(0xFF222222), onSurface = Color(0xFFE6E3DE),
    background = Color(0xFF222222), onBackground = Color(0xFFE6E3DE),
    surfaceVariant = Color(0xFF494745), onSurfaceVariant = Color(0xFFC4C1BB),
    surfaceContainerLowest = Color(0xFF191918), surfaceContainerLow = Color(0xFF282827),
    surfaceContainer = Color(0xFF2E2D2C), surfaceContainerHigh = Color(0xFF363534),
    surfaceContainerHighest = Color(0xFF42413F),
    inverseSurface = Color(0xFFE6E3DE), inverseOnSurface = Color(0xFF2E2D2C),
    outline = Color(0xFF918E89), outlineVariant = Color(0xFF56534F),
)

/** Chrome for the Black page: this scheme's accents on neutrals stepping up from pure black. */
internal fun ColorScheme.onBlackPage() = copy(
    surface = Color.Black, onSurface = Color(0xFFE3E1DC),
    background = Color.Black, onBackground = Color(0xFFE3E1DC),
    surfaceVariant = Color(0xFF3D3B39), onSurfaceVariant = Color(0xFFC0BDB7),
    surfaceContainerLowest = Color(0xFF0A0A09), surfaceContainerLow = Color(0xFF141413),
    surfaceContainer = Color(0xFF1C1B1A), surfaceContainerHigh = Color(0xFF242322),
    surfaceContainerHighest = Color(0xFF302F2D),
    inverseSurface = Color(0xFFE3E1DC), inverseOnSurface = Color(0xFF242322),
    outline = Color(0xFF8C8984), outlineVariant = Color(0xFF474542),
)

internal val DarkColors = darkColorScheme(
    primary = Color(0xFFFF9549), onPrimary = Color(0xFF452416),
    primaryContainer = Color(0xFF803B0C), onPrimaryContainer = Color(0xFFFFEDBF),
    secondary = Color(0xFFF3C694), onSecondary = Color(0xFF412C18),
    secondaryContainer = Color(0xFF684326), onSecondaryContainer = Color(0xFFFFEDBF),
    tertiary = Color(0xFFC4CB97), onTertiary = Color(0xFF2D330D),
    tertiaryContainer = Color(0xFF434A22), onTertiaryContainer = Color(0xFFE0E7B1),
    surface = Color(0xFF19110D), onSurface = Color(0xFFFFF0DB),
    background = Color(0xFF19110D), onBackground = Color(0xFFFFF0DB),
    surfaceVariant = Color(0xFF52443A), onSurfaceVariant = Color(0xFFD7C3B6),
    surfaceContainerLowest = Color(0xFF130D08), surfaceContainerLow = Color(0xFF281A12),
    surfaceContainer = Color(0xFF2D2018), surfaceContainerHigh = Color(0xFF39281E),
    surfaceContainerHighest = Color(0xFF463427),
    inverseSurface = Color(0xFFF9EBD8), inverseOnSurface = Color(0xFF281A12), inversePrimary = Color(0xFF994508),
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
private fun appColorScheme(darkTheme: Boolean, dynamicColor: Boolean): ColorScheme =
    if (dynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        if (darkTheme) dynamicDarkColorScheme(LocalContext.current) else dynamicLightColorScheme(LocalContext.current)
    } else if (darkTheme) DarkColors else LightColors

/** [adapt] fits the app's color scheme to where it is used (the reader's page colors, say). Without [barIcons] the system bars are left to the theme around it. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun ReaderLdxTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    dynamicColor: Boolean,
    adapt: (ColorScheme) -> ColorScheme = { it },
    barIcons: Boolean = true,
    content: @Composable () -> Unit,
) {
    // System bar icons follow this theme; a nested theme (the reader's) restores the outer one when it leaves.
    val activity = LocalActivity.current
    if (barIcons && activity != null) DisposableEffect(darkTheme) {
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
    val base = appColorScheme(darkTheme, dynamicColor)
    MaterialExpressiveTheme(
        colorScheme = remember(base, adapt) { adapt(base) },
        typography = AppTypography,
        shapes = AppShapes,
        content = content,
    )
}
