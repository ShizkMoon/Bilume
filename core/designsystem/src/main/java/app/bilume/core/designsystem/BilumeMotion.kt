package app.bilume.core.designsystem

import android.content.ContentResolver
import android.database.ContentObserver
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedContentScope
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.interaction.InteractionSource
import androidx.compose.foundation.lazy.LazyItemScope
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MotionScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.IntOffset

/**
 * Optional explicit Reduce Motion override.
 *
 * `null` (the default) follows the system animator duration scale. Set `true` to force reduced
 * motion in previews/tests or when the app exposes its own motion switch.
 */
val LocalReduceMotion = compositionLocalOf<Boolean?> { null }

/**
 * System Reduce Motion value provided once by [BilumeTheme], which registers the single
 * [ContentObserver] for [Settings.Global.ANIMATOR_DURATION_SCALE].
 *
 * Outside [BilumeTheme] the default is `false`, so previews and isolated components stay usable.
 */
internal val LocalSystemReduceMotion = compositionLocalOf { false }

/**
 * Returns whether motion should be reduced.
 *
 * Prefers [LocalReduceMotion] when set; otherwise reads the system value provided by
 * [BilumeTheme]. Changes to the system setting update the value without registering a new
 * observer per caller.
 */
@Composable
fun rememberReduceMotion(): Boolean =
    LocalReduceMotion.current ?: LocalSystemReduceMotion.current

/**
 * Observes the system animator duration scale through one [ContentObserver] per [BilumeTheme].
 *
 * Treats scale 0 ("Remove animations") as reduced motion.
 */
@Composable
internal fun rememberSystemReduceMotion(): Boolean {
    val resolver = LocalContext.current.contentResolver
    val reduced = remember(resolver) { mutableStateOf(isSystemReduceMotion(resolver)) }
    DisposableEffect(resolver) {
        val observer = object : ContentObserver(Handler(Looper.getMainLooper())) {
            override fun onChange(selfChange: Boolean) {
                reduced.value = isSystemReduceMotion(resolver)
            }
        }
        val registered = runCatching {
            resolver.registerContentObserver(
                Settings.Global.getUriFor(Settings.Global.ANIMATOR_DURATION_SCALE),
                false,
                observer,
            )
        }.isSuccess
        onDispose {
            if (registered) {
                try {
                    resolver.unregisterContentObserver(observer)
                } catch (_: RuntimeException) {
                    // The resolver may already be torn down; there is nothing left to unregister.
                }
            }
        }
    }
    return reduced.value
}

private fun isSystemReduceMotion(resolver: ContentResolver): Boolean = runCatching {
    Settings.Global.getFloat(resolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f
}.getOrDefault(false)

/**
 * Motion helpers shared by Bilume screens.
 *
 * All tokens come from [MaterialTheme.motionScheme], so switching the theme between
 * [MotionScheme.expressive] and [MotionScheme.standard] changes every consumer. With Reduce
 * Motion active, spatial specs degrade to [snap], transitions keep only a 150ms fade, and press
 * scale is disabled.
 */
object BilumeMotion {
    /** Duration of the fade used when Reduce Motion is active. */
    const val ReducedMotionFadeMillis: Int = 150

    /** 150ms opacity/color fade used for every transition when Reduce Motion is active. */
    fun <T> reducedFade(): FiniteAnimationSpec<T> = tween(ReducedMotionFadeMillis)

    /** Fast spatial spec for small movements, or snap under Reduce Motion. */
    @Composable
    fun <T> spatialFast(): FiniteAnimationSpec<T> =
        if (rememberReduceMotion()) snap() else MaterialTheme.motionScheme.fastSpatialSpec()

    /** Default spatial spec, or snap under Reduce Motion. */
    @Composable
    fun <T> spatialDefault(): FiniteAnimationSpec<T> =
        if (rememberReduceMotion()) snap() else MaterialTheme.motionScheme.defaultSpatialSpec()

    /** Slow spatial spec for large movements, or snap under Reduce Motion. */
    @Composable
    fun <T> spatialSlow(): FiniteAnimationSpec<T> =
        if (rememberReduceMotion()) snap() else MaterialTheme.motionScheme.slowSpatialSpec()

    /** Fast effects spec for opacity and color, or a 150ms fade under Reduce Motion. */
    @Composable
    fun <T> effectsFast(): FiniteAnimationSpec<T> =
        if (rememberReduceMotion()) reducedFade() else MaterialTheme.motionScheme.fastEffectsSpec()

    /** Default effects spec for opacity and color, or a 150ms fade under Reduce Motion. */
    @Composable
    fun <T> effectsDefault(): FiniteAnimationSpec<T> =
        if (rememberReduceMotion()) reducedFade() else MaterialTheme.motionScheme.defaultEffectsSpec()

    /** Slow effects spec for opacity and color, or a 150ms fade under Reduce Motion. */
    @Composable
    fun <T> effectsSlow(): FiniteAnimationSpec<T> =
        if (rememberReduceMotion()) reducedFade() else MaterialTheme.motionScheme.slowEffectsSpec()

    /**
     * Fade-through content transition for bottom navigation and similar lateral switches.
     * Uses effects specs only; it never slides.
     */
    @Composable
    fun <T> fadeThrough(
        targetState: T,
        modifier: Modifier = Modifier,
        contentKey: (T) -> Any? = { it },
        content: @Composable AnimatedContentScope.(T) -> Unit,
    ) {
        val reduce = rememberReduceMotion()
        val motion = MaterialTheme.motionScheme
        AnimatedContent(
            targetState = targetState,
            modifier = modifier,
            transitionSpec = {
                if (reduce) {
                    fadeIn(reducedFade()) togetherWith
                        fadeOut(reducedFade())
                } else {
                    fadeIn(motion.defaultEffectsSpec()) togetherWith
                        fadeOut(motion.fastEffectsSpec())
                } using SizeTransform(clip = false)
            },
            contentKey = contentKey,
            label = "BilumeFadeThrough",
            content = content,
        )
    }

    /**
     * Shared-axis X transition for list-to-detail navigation.
     * The old content fades out before the new content fades in while moving along X.
     *
     * @param forward true for forward navigation, false for back navigation.
     */
    @Composable
    fun <T> sharedAxisX(
        targetState: T,
        modifier: Modifier = Modifier,
        forward: Boolean = true,
        contentKey: (T) -> Any? = { it },
        content: @Composable AnimatedContentScope.(T) -> Unit,
    ) {
        val reduce = rememberReduceMotion()
        val motion = MaterialTheme.motionScheme
        AnimatedContent(
            targetState = targetState,
            modifier = modifier,
            transitionSpec = {
                if (reduce) {
                    fadeIn(reducedFade()) togetherWith
                        fadeOut(reducedFade())
                } else {
                    val enter = slideInHorizontally(motion.defaultSpatialSpec()) { width ->
                        if (forward) width / 4 else -width / 4
                    } + fadeIn(motion.fastEffectsSpec())
                    val exit = slideOutHorizontally(motion.defaultSpatialSpec()) { width ->
                        if (forward) -width / 4 else width / 4
                    } + fadeOut(motion.fastEffectsSpec())
                    enter togetherWith exit
                } using SizeTransform(clip = false)
            },
            contentKey = contentKey,
            label = "BilumeSharedAxisX",
            content = content,
        )
    }

    /**
     * Press scale for cards and other pressed containers: 0.985 with the fast spatial spec.
     * Returns 1f under Reduce Motion.
     */
    @Composable
    fun pressScale(
        interactionSource: InteractionSource,
        pressedScale: Float = 0.985f,
    ): Float = rememberPressScaleState(interactionSource, pressedScale).value

    /**
     * Returns a modifier that applies the press scale in the graphics layer, so press feedback
     * does not recompose content. Add it to the container that receives [interactionSource].
     */
    @Composable
    fun pressScaleLayer(
        interactionSource: InteractionSource,
        pressedScale: Float = 0.985f,
    ): Modifier {
        val scale = rememberPressScaleState(interactionSource, pressedScale)
        return remember(scale) {
            Modifier.graphicsLayer {
                scaleX = scale.value
                scaleY = scale.value
            }
        }
    }
}

/**
 * Animates a dynamic/comment list row in, out and across reorders with MotionScheme springs.
 * Under Reduce Motion placement snaps and only the 150ms fade remains.
 */
@Composable
fun LazyItemScope.bilumeAnimateItem(): Modifier {
    val reduceMotion = rememberReduceMotion()
    val motionScheme = MaterialTheme.motionScheme
    return remember(reduceMotion, motionScheme) {
        if (reduceMotion) {
            Modifier.animateItem(
                fadeInSpec = BilumeMotion.reducedFade(),
                placementSpec = snap(),
                fadeOutSpec = BilumeMotion.reducedFade(),
            )
        } else {
            Modifier.animateItem(
                fadeInSpec = motionScheme.fastEffectsSpec(),
                placementSpec = motionScheme.fastSpatialSpec<IntOffset>(),
                fadeOutSpec = motionScheme.fastEffectsSpec(),
            )
        }
    }
}

@Composable
private fun rememberPressScaleState(
    interactionSource: InteractionSource,
    pressedScale: Float,
): State<Float> {
    val pressed by interactionSource.collectIsPressedAsState()
    val reduce = rememberReduceMotion()
    return animateFloatAsState(
        targetValue = if (pressed && !reduce) pressedScale else 1f,
        animationSpec = if (reduce) snap() else MaterialTheme.motionScheme.fastSpatialSpec(),
        label = "BilumePressScale",
    )
}
