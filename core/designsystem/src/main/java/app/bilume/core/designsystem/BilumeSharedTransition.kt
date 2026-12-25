package app.bilume.core.designsystem

import androidx.compose.animation.AnimatedVisibilityScope
import androidx.compose.animation.BoundsTransform
import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.animation.SharedTransitionLayout
import androidx.compose.animation.SharedTransitionScope
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect

/** Shared-element scope provided by [BilumeSharedTransitionLayout]. */
@OptIn(ExperimentalSharedTransitionApi::class)
val LocalSharedTransitionScope = compositionLocalOf<SharedTransitionScope?> { null }

/** Visibility scope of the currently visible navigation entry. */
val LocalSharedElementVisibilityScope = compositionLocalOf<AnimatedVisibilityScope?> { null }

/**
 * Hosts shared bounds/element transitions across navigation entries. Layout wrapper only;
 * consumers opt in per element through [bilumeSharedBounds].
 */
@OptIn(ExperimentalSharedTransitionApi::class)
@Composable
fun BilumeSharedTransitionLayout(
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    SharedTransitionLayout(modifier = modifier) {
        CompositionLocalProvider(LocalSharedTransitionScope provides this, content = content)
    }
}

/**
 * Shared bounds transition for an element identified by [key].
 *
 * Pass [animatedVisibilityScope] when the caller already owns an [AnimatedVisibilityScope] (for
 * example a navigation pill inside its own visibility transition); otherwise the enclosing
 * navigation entry's scope is used. Falls back to the existing transition when no shared scope
 * is active or when Reduce Motion is on.
 */
@OptIn(ExperimentalSharedTransitionApi::class)
@Composable
fun Modifier.bilumeSharedBounds(
    key: Any,
    animatedVisibilityScope: AnimatedVisibilityScope? = null,
): Modifier {
    if (rememberReduceMotion()) return this
    val sharedScope = LocalSharedTransitionScope.current ?: return this
    val visibilityScope = animatedVisibilityScope ?: LocalSharedElementVisibilityScope.current ?: return this
    val motionScheme = MaterialTheme.motionScheme
    val boundsSpec = remember(motionScheme) { motionScheme.defaultSpatialSpec<Rect>() }
    val effectsSpec = remember(motionScheme) { motionScheme.fastEffectsSpec<Float>() }
    val sharedContentState = with(sharedScope) { rememberSharedContentState(key) }
    return remember(sharedScope, visibilityScope, sharedContentState, boundsSpec, effectsSpec) {
        with(sharedScope) {
            this@bilumeSharedBounds.sharedBounds(
                sharedContentState = sharedContentState,
                animatedVisibilityScope = visibilityScope,
                enter = fadeIn(effectsSpec),
                exit = fadeOut(effectsSpec),
                boundsTransform = BoundsTransform { _, _ -> boundsSpec },
            )
        }
    }
}
