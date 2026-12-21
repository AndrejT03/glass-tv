package com.andrej.glasstv.ui

import android.content.Context
import android.os.Build
import android.os.Trace
import android.provider.Settings
import android.hardware.display.DisplayManager
import android.view.Display
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.runtime.MonotonicFrameClock
import androidx.compose.runtime.PausableMonotonicFrameClock
import androidx.compose.runtime.Recomposer
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.platform.AndroidUiDispatcher
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

/** tvOS motion vocabulary. */
object Motion {
    val Focus = spring<Float>(dampingRatio = 0.78f, stiffness = 500f, visibilityThreshold = 0.002f)
    val Press = spring<Float>(dampingRatio = 0.85f, stiffness = 900f, visibilityThreshold = 0.002f)
    // Degrees. Settled once within a twentieth of one: the default (a hundredth) kept an icon's layer
    // redrawing for another fifth of a second of turning nobody can see.
    val Tilt = spring(dampingRatio = 0.54f, stiffness = 300f, visibilityThreshold = androidx.compose.ui.geometry.Offset(0.05f, 0.05f))
    val Scroll = spring<Float>(dampingRatio = 0.96f, stiffness = 300f, visibilityThreshold = 0.1f)
    val Reorder = spring<Float>(dampingRatio = 0.84f, stiffness = 360f, visibilityThreshold = 0.1f)
    val Menu = spring<Float>(dampingRatio = 0.78f, stiffness = 500f, visibilityThreshold = 0.002f)
    val Panel = spring<Float>(dampingRatio = 0.88f, stiffness = 380f, visibilityThreshold = 0.002f)
    val Rise = spring<Float>(dampingRatio = 0.80f, stiffness = 440f, visibilityThreshold = 0.002f)
    val Highlight = spring<Float>(dampingRatio = 0.82f, stiffness = 760f, visibilityThreshold = 0.002f)
    val EaseOut = CubicBezierEasing(0.2f, 0.8f, 0.2f, 1f)
    val StrongEaseOut = CubicBezierEasing(0.23f, 1f, 0.32f, 1f)
    val EaseInOut = CubicBezierEasing(0.77f, 0f, 0.175f, 1f)
    val Drawer = CubicBezierEasing(0.32f, 0.72f, 0f, 1f)

    /** Non-uniform decaying stagger: starts immediately at 0 ms and tightens like a wave. */
    fun staggerMs(step: Int, baseStepMs: Int = 19, maxMs: Int = 80): Long =
        ((step * baseStepMs) - step * step).coerceIn(0, maxMs).toLong()

    fun isReducedMotion(context: Context): Boolean =
        Settings.Global.getFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f
}

/**
 * TV makers often ship with animator scale 0.5, which would double the speed of every spring.
 * This recomposer runs Compose animations at the designed speed (still honouring "animations off"),
 * and pauses its frame clock while the screen is stopped so nothing animates in the background.
 */
fun unscaledRecomposer(context: Context, lifecycle: Lifecycle): Recomposer {
    val systemScale = Settings.Global.getFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f)
    val scale = object : MotionDurationScale {
        override val scaleFactor = if (systemScale == 0f) 0f else 1f
    }
    val ui = AndroidUiDispatcher.CurrentThread
    val refresh = context.getSystemService(DisplayManager::class.java)?.getDisplay(Display.DEFAULT_DISPLAY)?.refreshRate?.takeIf { it >= 24f } ?: 60f
    val clock = PausableMonotonicFrameClock(PacedFrameClock(ui[MonotonicFrameClock]!!, (1e9 / refresh).toLong()))
    val coroutineContext = ui + clock + scale
    val recomposer = Recomposer(coroutineContext)
    val scope = CoroutineScope(coroutineContext)
    lifecycle.addObserver(LifecycleEventObserver { _, event ->
        when (event) {
            Lifecycle.Event.ON_START -> clock.resume()
            Lifecycle.Event.ON_STOP -> clock.pause()
            Lifecycle.Event.ON_DESTROY -> {
                recomposer.cancel()
                scope.cancel()
            }
            else -> Unit
        }
    })
    scope.launch(start = CoroutineStart.UNDISPATCHED) { recomposer.runRecomposeAndApplyChanges() }
    return recomposer
}

/**
 * Hands animations frame times that advance as evenly as the frames reach the screen.
 *
 * Android times every frame on the display's nominal refresh rate, but the TV's panel doesn't always
 * run at it: after its HDMI input has shown a 50 Hz broadcast the panel stays at 50 Hz for a while,
 * and Android goes on counting 60. Frames then queue for the screen, and once the queue is full (half
 * a second into an animation) the home screen shows a new frame every 20 ms, but drawn for moments
 * 16.7 ms apart with every sixth moment left out: four frames move too little, the fifth twice as
 * far, and whatever is still gliding stutters ten times a second however fast the frames are drawn.
 * The same happens, less evenly, while the GPU can't keep up with an animation.
 *
 * Frames in a full queue reach the screen one after another, evenly, so their times should be even
 * too. [FramePacer] sees the queue fill by the moments Android leaves out, and from then until it
 * empties spaces the times by how often frames really come. While Android's moments come one after
 * another (a screen that keeps up) the times are Android's own, untouched.
 */
private class PacedFrameClock(private val source: MonotonicFrameClock, refreshNanos: Long) : MonotonicFrameClock {
    private val pacer = FramePacer(refreshNanos)

    override suspend fun <R> withFrameNanos(onFrame: (frameTimeNanos: Long) -> R): R =
        source.withFrameNanos { onFrame(pacer.frame(it)) }
}

/**
 * How far apart frames reached the screen the last time it held them back, and when that was. One
 * for the whole app (there is one screen), so every window starts from what any of them found.
 * Main thread only.
 */
private object ScreenPace {
    var period = 0.0
    var seen = Long.MIN_VALUE
}

/** The arithmetic of [PacedFrameClock], apart from the clock itself. Main thread only. */
internal class FramePacer(private val refresh: Long) {
    private var lastRaw = Long.MIN_VALUE
    private var last = 0L

    // The run of frames going on now (an animation from its first frame to its last).
    private var frames = 0
    private var lastSkip = NEVER
    private var pacing = false
    private var firstSkip = 0
    private var firstSkipRaw = 0L
    private var period = 0.0

    /** The time to animate the frame Android timed at [raw] for. The same for every caller within a frame. */
    fun frame(raw: Long): Long {
        if (raw == lastRaw) return last
        val delta = raw - lastRaw
        if (lastRaw == Long.MIN_VALUE || delta <= 0 || delta > GAP * refresh) {
            // The first frame after a rest starts from the real time.
            if (pacing) learn(lastRaw)
            frames = 0
            lastSkip = NEVER
            pacing = false
            last = maxOf(raw, last + 1)
            lastRaw = raw
            return last
        }
        frames++
        // Android left a moment out: this frame had to wait for the one before it.
        val skip = delta >= refresh * 3 / 2
        if (!pacing) {
            if (skip) {
                // Twice within a few frames, or once soon after the screen was last seen holding
                // frames back: the queue is full. A single late frame is only a late frame, and so
                // are an animation's first frames (no queue fills that fast).
                val again = frames - lastSkip in 3..CALM
                val lately = ScreenPace.seen != Long.MIN_VALUE && raw - ScreenPace.seen < FRESH
                if (frames > START && (again || lately)) {
                    pacing = true
                    firstSkip = frames
                    firstSkipRaw = raw
                    // Until this run shows its own pace: the last one found, or 50 Hz on a 60 Hz screen.
                    period = (if (ScreenPace.period > 0.0) ScreenPace.period else refresh * 1.2).coerceIn(refresh * 1.02, refresh * 1.6)
                }
                lastSkip = frames
            }
        } else if (skip) {
            lastSkip = frames
            // From one left-out moment to another the frames between took whole turns of the screen.
            val span = frames - firstSkip
            if (span >= SPAN) period = ((raw - firstSkipRaw).toDouble() / span).coerceIn(refresh * 1.02, refresh * 1.6)
        } else if (frames - lastSkip > CALM) {
            // Moment after moment again: the queue has emptied.
            learn(raw)
            pacing = false
        }
        // Never far from the real time, whatever was guessed.
        val next = (last + if (pacing) period else delta.toDouble()).coerceIn(raw - WALL * refresh.toDouble(), raw + WALL * refresh.toDouble())
        val paced = maxOf(next.toLong(), last + refresh / 4)
        if (Build.VERSION.SDK_INT >= 29 && Trace.isEnabled()) Trace.setCounter("paced_step_us", (paced - last) / 1000)
        last = paced
        lastRaw = raw
        return paced
    }

    private fun learn(now: Long) {
        if (lastSkip - firstSkip < SPAN) return
        ScreenPace.period = period
        ScreenPace.seen = now
    }

    private companion object {
        const val NEVER = -1000

        /** Refreshes without a frame after which the next frame starts a new run. */
        const val GAP = 6

        /** Frames at the start of a run in which a late one is the animation starting up. */
        const val START = 6

        /** Frames without a left-out moment after which the queue counts as empty again. */
        const val CALM = 8

        /** Frames between left-out moments from which a pace can be told. */
        const val SPAN = 10

        /** How long what the screen was last seen doing is taken to still hold: 10 s. */
        const val FRESH = 10_000_000_000L

        /** Refreshes the paced time may be from the real one. */
        const val WALL = 4
    }
}
