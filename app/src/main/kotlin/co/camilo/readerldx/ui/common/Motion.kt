package co.camilo.readerldx.ui.common

import androidx.compose.animation.AnimatedContentTransitionScope
import androidx.compose.animation.AnimatedVisibilityScope
import androidx.compose.animation.EnterExitState
import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.animation.SharedTransitionScope
import androidx.compose.animation.ContentTransform
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.core.Transition
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.lazy.LazyItemScope
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.layout
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.constrainHeight
import androidx.compose.ui.unit.constrainWidth
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize

/** How far a screen slides while it fades across: an eighth of the width, enough to show direction. */
private const val ScreenShift = 8

/** List rows fade in and out as they come and go, and slide to their new place when the list changes around them. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun LazyItemScope.listItemMotion(): Modifier {
    val motion = MaterialTheme.motionScheme
    return Modifier.animateItem(fadeInSpec = motion.fastEffectsSpec(), placementSpec = motion.defaultSpatialSpec(), fadeOutSpec = motion.fastEffectsSpec())
}

/**
 * Screen-to-screen transition: the new screen fades in while sliding a short way in from the end (going
 * deeper) or the start (going back); the old one fades out the other way.
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun <S> screenTransition(forward: AnimatedContentTransitionScope<S>.() -> Boolean): AnimatedContentTransitionScope<S>.() -> ContentTransform {
    val spatial = MaterialTheme.motionScheme.defaultSpatialSpec<IntOffset>()
    val effects = MaterialTheme.motionScheme.fastEffectsSpec<Float>()
    return {
        val sign = if (forward()) 1 else -1
        (slideInHorizontally(spatial) { sign * it / ScreenShift } + fadeIn(effects)) togetherWith
            (slideOutHorizontally(spatial) { -sign * it / ScreenShift } + fadeOut(effects))
    }
}

/** Laid over a screen: once that one is on its way out it only shows, and touches are for the one coming in. */
@Composable
fun LeavingScreen(transition: Transition<EnterExitState>) {
    if (transition.targetState == EnterExitState.PostExit) Box(Modifier.fillMaxSize().pointerInput(Unit) {})
}

/**
 * Crossfade between two states of one element; its size follows with the spatial spec. The outgoing content is
 * clipped to the animating size, so a longer old header title never shows past its shrinking capsule.
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun <S> crossfadeTransition(): AnimatedContentTransitionScope<S>.() -> ContentTransform {
    val effects = MaterialTheme.motionScheme.fastEffectsSpec<Float>()
    val size = MaterialTheme.motionScheme.defaultSpatialSpec<IntSize>()
    return { fadeIn(effects) togetherWith fadeOut(effects) using SizeTransform { _, _ -> size } }
}

/** A line or notice unfolding into a column: height with the spatial spec, alpha with the effects spec. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun reveal(): EnterTransition = expandVertically(MaterialTheme.motionScheme.defaultSpatialSpec()) + fadeIn(MaterialTheme.motionScheme.fastEffectsSpec())

/** The reverse of [reveal]. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun conceal(): ExitTransition = shrinkVertically(MaterialTheme.motionScheme.defaultSpatialSpec()) + fadeOut(MaterialTheme.motionScheme.fastEffectsSpec())

/**
 * Controls that morph into their counterpart on the next screen, like toolbar buttons in iOS: the top bar capsule
 * (the shelf's icon capsule, every screen's joined header or search header) and the dock with its primary pill.
 */
enum class Morph { TopBar, Dock, DockPrimary }

/** The shared-transition scope around the screens (none in the reader, where nothing morphs). */
@OptIn(ExperimentalSharedTransitionApi::class)
val LocalSharedTransitionScope = compositionLocalOf<SharedTransitionScope?> { null }

/** The entering or leaving screen's visibility scope, which drives its controls' morphs. */
val LocalScreenScope = compositionLocalOf<AnimatedVisibilityScope?> { null }

/** True while a screen change is morphing controls. Glass draws solid then: the morph overlay has no blur source. */
@OptIn(ExperimentalSharedTransitionApi::class)
@Composable
fun isMorphing(): Boolean = LocalSharedTransitionScope.current?.isTransitionActive == true

/**
 * The container half of a morph: this element's bounds travel to the element with the same [key] on the next
 * screen, on the spatial spec, and the element clips to its own shape (a Surface does), so the shape changes with
 * them. The leaving control draws on top and fades out over the entering one, which stays opaque while
 * [morphContent] fades its content in, so the pair always reads as one solid shape. [layer] stacks nested morphs (the
 * dock's pill above the dock). Without a matching element, or outside the screens, it does nothing.
 */
@OptIn(ExperimentalSharedTransitionApi::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun Modifier.morph(key: Morph, layer: Int = 0): Modifier {
    val shared = LocalSharedTransitionScope.current ?: return this
    val screen = LocalScreenScope.current ?: return this
    val bounds = MaterialTheme.motionScheme.defaultSpatialSpec<Rect>()
    val effects = MaterialTheme.motionScheme.fastEffectsSpec<Float>()
    val entering = screen.transition.targetState == EnterExitState.Visible
    return with(shared) {
        sharedBounds(
            rememberSharedContentState(key), screen,
            enter = EnterTransition.None, exit = fadeOut(effects),
            boundsTransform = { _, _ -> bounds },
            resizeMode = SharedTransitionScope.ResizeMode.RemeasureToBounds,
            zIndexInOverlay = layer * 2f + if (entering) 0f else 1f,
        )
    }
}

/**
 * The content half of a morph: laid out at the size it has on its own screen (its lookahead size) while the
 * container's bounds animate around it, so text never reflows or squeezes mid-morph; placed by [alignment] and
 * clipped by the container. It fades in as its screen enters (the leaving control fades as a whole, see [morph]).
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun Modifier.morphContent(alignment: Alignment): Modifier {
    val screen = LocalScreenScope.current ?: return this
    val natural = remember { object { var width = -1; var height = -1 } }
    val effects = MaterialTheme.motionScheme.fastEffectsSpec<Float>()
    return with(screen) { animateEnterExit(fadeIn(effects), ExitTransition.None) }.layout { measurable, constraints ->
        if (isLookingAhead || natural.width < 0) {
            val placeable = measurable.measure(constraints)
            if (isLookingAhead) { natural.width = placeable.width; natural.height = placeable.height }
            layout(placeable.width, placeable.height) { placeable.place(0, 0) }
        } else {
            val placeable = measurable.measure(Constraints.fixed(natural.width, natural.height))
            val width = constraints.constrainWidth(placeable.width)
            val height = constraints.constrainHeight(placeable.height)
            layout(width, height) {
                placeable.place(alignment.align(IntSize(placeable.width, placeable.height), IntSize(width, height), layoutDirection))
            }
        }
    }
}
