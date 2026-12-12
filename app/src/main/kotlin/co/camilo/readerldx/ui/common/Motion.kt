package co.camilo.readerldx.ui.common

import androidx.compose.animation.AnimatedContentTransitionScope
import androidx.compose.animation.ContentTransform
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.lazy.LazyItemScope
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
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
