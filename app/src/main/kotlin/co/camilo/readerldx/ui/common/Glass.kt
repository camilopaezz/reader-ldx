package co.camilo.readerldx.ui.common

import android.os.Build
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterExitState
import androidx.compose.animation.core.Transition
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.systemBarsIgnoringVisibility
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.contentColorFor
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.SemanticsPropertyKey
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.chrisbanes.haze.HazeInputScale
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.HazeStyle
import dev.chrisbanes.haze.HazeTint
import dev.chrisbanes.haze.hazeEffect
import dev.chrisbanes.haze.hazeSource
import dev.chrisbanes.haze.rememberHazeState

/** Glass and layout tokens (TOKENS.md). Every screen reads these; none restates them. */
object GlassTokens {
    val BlurRadius = 20.dp
    const val TintAlpha = .60f
    /** Large sheets over dense text: enough tint that blurred glyphs don't show as smudges. */
    const val SheetTintAlpha = .80f
    val HeaderHeight = 52.dp
    val Gutter = 20.dp
    val HeaderTop = 16.dp
    val HeaderBottom = 4.dp
    val CapsuleGap = 10.dp
    val DockBottom = 16.dp
    val PanelOutside = 20.dp
    val PanelInside = 12.dp
    val PanelGap = 8.dp
    val EdgeBandExtra = 20.dp
    /** How far a sheet floats from the screen edges and the navigation bar (Liquid Glass sheets). */
    val SheetInset = 8.dp
    const val ShortWindowDp = 480
}

/** Every effect samples at this scale (about 2.6 % of the pixels); Haze's default blurs at full resolution. */
val GlassInputScale = HazeInputScale.Fixed(.16f)

/** Marks a live glass effect, so the glass effect test can find and count them (docs/performance). */
val GlassEffectKey = SemanticsPropertyKey<Unit>("GlassEffect")

/** The app's blur switch (Settings → Glass blur). Off, every control draws its solid fill and no screen has a source. */
val LocalBlurAllowed = compositionLocalOf { true }

/**
 * Glass draws solid where it would fade through partial alpha (a crossfade, a covered or leaving screen): a
 * half-transparent blur shows the sharp content through it as doubled text, and a solid fill costs no blur.
 */
val LocalGlassSolid = compositionLocalOf { false }

/** Glass inside [content] draws solid while this scope's transition runs (see [LocalGlassSolid]). */
@Composable
fun Transition<*>.SolidWhileRunning(content: @Composable () -> Unit) {
    val solid = LocalGlassSolid.current || currentState != targetState
    CompositionLocalProvider(LocalGlassSolid provides solid, content = content)
}

/** Glass inside [content] draws solid while this visibility scope is leaving, so an exit fade never doubles text. */
@Composable
fun Transition<EnterExitState>.SolidWhileLeaving(content: @Composable () -> Unit) {
    val solid = LocalGlassSolid.current || targetState == EnterExitState.PostExit
    CompositionLocalProvider(LocalGlassSolid provides solid, content = content)
}

val LocalBackdrop = compositionLocalOf<HazeState?> { null }
val LocalFloatingInsets = compositionLocalOf { WindowInsets(0, 0, 0, 0) }

/** Whether this is the reader, which hides the system bars over the page and floats its controls where they end. */
val LocalHidesBars = compositionLocalOf { false }

/**
 * The system bars a screen keeps clear of. Outside the reader they count while they are still sliding back in, so a
 * screen uncovered by a closing book is in its place from its first frame.
 */
@OptIn(ExperimentalLayoutApi::class)
val ScreenBars: WindowInsets
    @Composable get() = if (LocalHidesBars.current) WindowInsets.systemBars else WindowInsets.systemBarsIgnoringVisibility

val DefaultFloatingInsets: WindowInsets
    @Composable get() = ScreenBars.union(WindowInsets.displayCutout)

/**
 * The content slot is the screen's only blur source, attached only while blur is on and something can sample it
 * (not while the screen is covered, morphing or drawn solid). Controls passed in [controls] draw as siblings above
 * it, so nothing feeds back into its own blur. [backdrop]'s `blurEnabled` is the screen's one blur switch: API 31+
 * and [LocalBlurAllowed].
 */
@Composable
fun GlassScaffold(
    modifier: Modifier = Modifier,
    backdrop: HazeState = rememberHazeState(blurEnabled = Build.VERSION.SDK_INT >= 31 && LocalBlurAllowed.current),
    insets: WindowInsets = DefaultFloatingInsets,
    background: Color = MaterialTheme.colorScheme.surface,
    controls: @Composable BoxScope.() -> Unit = {},
    content: @Composable () -> Unit,
) {
    CompositionLocalProvider(
        LocalBackdrop provides backdrop,
        LocalFloatingInsets provides insets,
        LocalContentColor provides MaterialTheme.colorScheme.contentColorFor(background),
    ) {
        Box(modifier.fillMaxSize().background(background)) {
            val source = backdrop.blurEnabled && !LocalCovered.current && !LocalGlassSolid.current && !isMorphing()
            Box(Modifier.fillMaxSize().then(if (source) Modifier.hazeSource(backdrop) else Modifier)) { content() }
            controls()
        }
    }
}

/**
 * One glass surface per control; children inside are distinguished with tonal fills, never a second glass. With a
 * [morph] key it morphs into the same control on the next screen, its content held at [morphAlignment].
 */
@Composable
fun GlassSurface(
    modifier: Modifier = Modifier,
    shape: Shape = CircleShape,
    blurred: Boolean = true,
    tintAlpha: Float = GlassTokens.TintAlpha,
    morph: Morph? = null,
    morphAlignment: Alignment = Alignment.CenterStart,
    content: @Composable () -> Unit,
) {
    val c = MaterialTheme.colorScheme
    val source = if (blurred && !LocalGlassSolid.current && !LocalCovered.current && !isMorphing()) {
        LocalBackdrop.current?.takeIf { it.blurEnabled } // the scaffold's one blur switch
    } else null
    val rim = remember(c.surface, c.surfaceContainerHigh, c.outlineVariant) {
        Brush.verticalGradient(listOf(
            lerp(c.surfaceContainerHigh, Color.White, .55f).copy(alpha = if (c.surface.luminance() < .5f) .55f else .85f),
            Color.Transparent,
            c.outlineVariant.copy(alpha = .25f),
        ))
    }
    val effect = if (source != null) Modifier.clip(shape).hazeEffect(source, HazeStyle(
        backgroundColor = c.surface,
        tint = HazeTint(c.surfaceContainerHigh.copy(alpha = tintAlpha)),
        blurRadius = GlassTokens.BlurRadius,
        noiseFactor = 0f,
    )) { inputScale = GlassInputScale }
        .semantics { this[GlassEffectKey] = Unit }
    else Modifier
    Surface(
        modifier = (if (morph != null) modifier.morph(morph) else modifier).then(effect),
        shape = shape,
        color = if (source != null) Color.Transparent else c.surfaceContainerHigh,
        contentColor = c.onSurface,
        border = BorderStroke(1.dp, rim),
        content = if (morph == null) content else {{ Box(Modifier.morphContent(morphAlignment)) { content() } }},
    )
}

/**
 * A `surface` gradient scrim, no blur, softening content as it passes under floating controls: opaque at the outer
 * edge, 90 % at the middle, clear at the inner edge. Passes touches through, fades in the draw layer and leaves
 * composition once faded out, so it never recomposes per frame.
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun ScrollEdgeBand(top: Boolean, visible: Boolean, height: Dp, modifier: Modifier = Modifier) {
    val surface = MaterialTheme.colorScheme.surface
    val fade = MaterialTheme.motionScheme.fastEffectsSpec<Float>()
    val brush = remember(surface, top) {
        if (top) Brush.verticalGradient(0f to surface, .5f to surface.copy(alpha = .9f), 1f to Color.Transparent)
        else Brush.verticalGradient(0f to Color.Transparent, .5f to surface.copy(alpha = .9f), 1f to surface)
    }
    AnimatedVisibility(visible, modifier, enter = fadeIn(fade), exit = fadeOut(fade)) {
        Box(Modifier.fillMaxWidth().height(height).background(brush))
    }
}

@Composable
fun Modifier.floatingHeaderPadding(): Modifier =
    fillMaxWidth()
        .windowInsetsPadding(LocalFloatingInsets.current.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal))
        .padding(start = GlassTokens.Gutter, top = GlassTokens.HeaderTop, end = GlassTokens.Gutter, bottom = GlassTokens.HeaderBottom)

@Composable
fun Modifier.floatingBottomPadding(): Modifier =
    fillMaxWidth()
        .windowInsetsPadding(LocalFloatingInsets.current.only(WindowInsetsSides.Bottom + WindowInsetsSides.Horizontal))
        .padding(horizontal = GlassTokens.PanelOutside, vertical = GlassTokens.DockBottom)

/** Joined header: one capsule with back icon and title, plus an optional trailing action capsule. */
@Composable
fun FloatingHeader(
    title: String,
    backIcon: ImageVector,
    backLabel: String,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    titleMaxLines: Int = 1,
    morph: Morph? = Morph.TopBar,
    actions: (@Composable RowScope.() -> Unit)? = null,
) {
    Row(
        modifier.floatingHeaderPadding(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(GlassTokens.CapsuleGap),
    ) {
        // The title takes the free width (wrapping its capsule to its text), so actions always sit at the end edge.
        Box(Modifier.weight(1f), contentAlignment = Alignment.CenterStart) { GlassSurface(morph = morph) {
            Row(Modifier.heightIn(min = GlassTokens.HeaderHeight).padding(end = 20.dp), verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onBack, shapes = IconButtonDefaults.shapes(), modifier = Modifier.size(GlassTokens.HeaderHeight)) { Icon(backIcon, backLabel) }
                // A new title (a catalog folder, say) crossfades while the capsule resizes to it.
                AnimatedContent(title, transitionSpec = crossfadeTransition(), label = "header title") { text ->
                    Text(
                        text, style = if (titleMaxLines > 1) MaterialTheme.typography.titleSmall else MaterialTheme.typography.titleMedium,
                        maxLines = titleMaxLines, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(vertical = 8.dp),
                    )
                }
            }
        } }
        if (actions != null) GlassSurface {
            Row(Modifier.heightIn(min = GlassTokens.HeaderHeight).padding(horizontal = 2.dp), verticalAlignment = Alignment.CenterVertically, content = actions)
        }
    }
}

/** Detached bottom panel for the screen's commit or navigation controls. */
@Composable
fun FloatingActionPanel(modifier: Modifier = Modifier, inline: Boolean = false, content: @Composable ColumnScope.() -> Unit) {
    Box(if (inline) modifier.fillMaxWidth() else modifier.floatingBottomPadding()) {
        GlassSurface(shape = MaterialTheme.shapes.extraLarge, blurred = !inline) {
            Column(Modifier.fillMaxWidth().padding(GlassTokens.PanelInside), verticalArrangement = Arrangement.spacedBy(GlassTokens.PanelGap), content = content)
        }
    }
}

/**
 * The dock's primary action: a `primaryContainer` pill inside the dock's glass whose corners tighten while it is
 * pressed (the Expressive press morph), and which morphs into the next screen's dock pill. With [singleLine] it gives up width before anything beside it, ellipsizing
 * its label; otherwise the label wraps.
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun DockPrimaryButton(icon: ImageVector, label: String, onClick: () -> Unit, modifier: Modifier = Modifier, singleLine: Boolean = false) {
    Button(
        onClick = onClick, shapes = ButtonDefaults.shapes(), modifier = modifier.padding(6.dp).morph(Morph.DockPrimary, layer = 1).heightIn(min = 48.dp),
        colors = ButtonDefaults.buttonColors(MaterialTheme.colorScheme.primaryContainer, MaterialTheme.colorScheme.onPrimaryContainer),
        contentPadding = PaddingValues(horizontal = 20.dp),
    ) {
        Row(Modifier.morphContent(Alignment.Center), verticalAlignment = Alignment.CenterVertically) {
            Icon(icon, null)
            Text(label, Modifier.padding(start = 8.dp), style = MaterialTheme.typography.labelLarge, maxLines = if (singleLine) 1 else Int.MAX_VALUE, overflow = TextOverflow.Ellipsis)
        }
    }
}


/** Search field as a glass capsule beside a back control (joined header shape). */
@Composable
fun FloatingSearchHeader(
    query: String,
    onQueryChange: (String) -> Unit,
    placeholder: String,
    backIcon: ImageVector,
    backLabel: String,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    focusRequester: FocusRequester? = null,
    clearLabel: String? = null,
    morph: Morph? = Morph.TopBar,
) {
    Row(modifier.floatingHeaderPadding()) {
        GlassSurface(Modifier.fillMaxWidth(), morph = morph) {
            Row(Modifier.heightIn(min = GlassTokens.HeaderHeight).padding(end = if (clearLabel != null && query.isNotEmpty()) 0.dp else 20.dp), verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onBack, shapes = IconButtonDefaults.shapes(), modifier = Modifier.size(GlassTokens.HeaderHeight)) { Icon(backIcon, backLabel) }
                // The field owns what is typed. [query] is pushed back into it only when it changes from outside
                // (cleared, say), never when it is just catching up with typing, or keystrokes would be lost.
                val field = rememberTextFieldState(query)
                val synced = remember { object { var text = query } }
                val latestOnChange by rememberUpdatedState(onQueryChange)
                LaunchedEffect(field) {
                    snapshotFlow { field.text.toString() }.collect { text ->
                        if (text != synced.text) { synced.text = text; latestOnChange(text) }
                    }
                }
                LaunchedEffect(query) { if (query != synced.text) { synced.text = query; field.setTextAndPlaceCursorAtEnd(query) } }
                Box(Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                    if (query.isEmpty()) Text(placeholder, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    BasicTextField(
                        field,
                        modifier = Modifier.fillMaxWidth().then(if (focusRequester != null) Modifier.focusRequester(focusRequester) else Modifier),
                        textStyle = MaterialTheme.typography.titleMedium.copy(color = MaterialTheme.colorScheme.onSurface),
                        lineLimits = TextFieldLineLimits.SingleLine,
                        cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    )
                }
                if (clearLabel != null && query.isNotEmpty()) IconButton(onClick = { onQueryChange(""); focusRequester?.requestFocus() }, shapes = IconButtonDefaults.shapes(), modifier = Modifier.size(GlassTokens.HeaderHeight)) {
                    Icon(Icons.Default.Close, clearLabel)
                }
            }
        }
    }
}
