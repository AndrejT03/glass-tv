package com.andrej.glasstv.screensaver

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.view.KeyEvent
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.lifecycle.lifecycleScope
import com.andrej.glasstv.BuildConfig
import com.andrej.glasstv.GlassApp
import com.andrej.glasstv.R
import com.andrej.glasstv.ui.DesignScale
import com.andrej.glasstv.ui.unscaledRecomposer
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Screen saver started by the launcher (idle timer, Back on the top row, or the sparkles button),
 * or as the picker in Settings, where Left/Right step through the savers and OK chooses the one on
 * screen: the caption confirms it and the picker returns to Settings, which now shows the choice.
 */
class ScreensaverActivity : ComponentActivity() {
    private val prefs get() = GlassApp.instance.prefs
    private val preview by lazy { intent.getBooleanExtra(EXTRA_PREVIEW, false) }
    private val colorPicker by lazy { intent.getBooleanExtra(EXTRA_COLOR_PICKER, false) }
    private val clockPreview by lazy { intent.getBooleanExtra(EXTRA_CLOCK_PREVIEW, false) }
    private lateinit var state: SaverState

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        val requestedSaver = intent.getStringExtra(EXTRA_SAVER)?.takeIf { BuildConfig.DEBUG && it in SAVERS }
        val startMode = when {
            requestedSaver != null -> requestedSaver
            clockPreview -> prefs.saver.takeIf { it in CLOCK_COMPATIBLE_SAVERS } ?: "aerial"
            else -> prefs.saver
        }
        state = SaverState(this, startMode)
        state.colorPicker = colorPicker
        state.clockPreview = clockPreview
        if (clockPreview) {
            state.clockOverride = if (prefs.saverClock == "off") "big" else prefs.saverClock
            state.liveFace = prefs.saverClockFace
        }
        if (BuildConfig.DEBUG) {
            state.fast = intent.getBooleanExtra(EXTRA_FAST, false)
            intent.getStringExtra(EXTRA_CLOCK)?.takeIf { it in setOf("big", "small", "off") }?.let { state.clockOverride = it }
            state.faceOverride = intent.getStringExtra(EXTRA_FACE)?.takeIf { it in SaverClockFace.IDS }
            state.materialOverride = intent.getStringExtra(EXTRA_MATERIAL)?.takeIf { it in SaverClockMaterial.IDS }
            state.textOverride = intent.getStringExtra(EXTRA_TEXT)?.takeIf { it.isNotEmpty() }
            val validColors = SaverColors.ids(state.mode)
            state.colorOverride = intent.getStringExtra(EXTRA_COLOR)?.takeIf { it in validColors }
        }
        state.color = state.colorOverride ?: SaverColors.current(prefs, state.mode)
        setContent(parent = unscaledRecomposer(this, lifecycle)) {
            DesignScale { ScreensaverHost(state, preview) }
        }
    }

    // Left/Right move to the next or previous shot/photo/color, Up/Down step colorways in the
    // saver preview; OK confirms in either picker; any other button wakes the saver.
    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (event.action != KeyEvent.ACTION_DOWN || event.repeatCount != 0) return true
        val step = when (event.keyCode) {
            KeyEvent.KEYCODE_DPAD_LEFT -> -1
            KeyEvent.KEYCODE_DPAD_RIGHT -> 1
            else -> 0
        }
        val vStep = when (event.keyCode) {
            KeyEvent.KEYCODE_DPAD_UP -> -1
            KeyEvent.KEYCODE_DPAD_DOWN -> 1
            else -> 0
        }
        val ok = event.keyCode == KeyEvent.KEYCODE_DPAD_CENTER || event.keyCode == KeyEvent.KEYCODE_ENTER ||
            event.keyCode == KeyEvent.KEYCODE_NUMPAD_ENTER
        when {
            // Already chosen and on its way back to Settings: any button just gets there sooner.
            state.chosen -> finish()
            clockPreview && step != 0 -> state.skips.tryEmit(step)
            clockPreview && vStep != 0 -> {
                val ids = SaverClockFace.IDS
                val idx = ids.indexOf(state.liveFace ?: prefs.saverClockFace).coerceAtLeast(0)
                state.liveFace = ids[(idx + vStep).mod(ids.size)]
            }
            clockPreview && ok -> {
                prefs.saverClockFace = state.liveFace ?: prefs.saverClockFace
                if (prefs.saverClock == "off") prefs.saverClock = "big"
                state.chosen = true
                lifecycleScope.launch {
                    delay(CONFIRM_MS)
                    finish()
                }
            }
            colorPicker && step != 0 -> {
                val ids = SaverColors.ids(state.mode)
                if (ids.isNotEmpty()) {
                    val idx = ids.indexOf(state.color).coerceAtLeast(0)
                    state.color = ids[(idx + step).mod(ids.size)]
                }
            }
            colorPicker && ok -> {
                if (SaverColors.hasColors(state.mode)) SaverColors.save(prefs, state.mode, state.color)
                state.chosen = true
                lifecycleScope.launch {
                    delay(CONFIRM_MS)
                    finish()
                }
            }
            preview && step != 0 -> {
                state.mode = SAVERS[(SAVERS.indexOf(state.mode) + step + SAVERS.size) % SAVERS.size]
                state.color = SaverColors.current(prefs, state.mode)
            }
            preview && vStep != 0 && SaverColors.hasColors(state.mode) -> {
                val ids = SaverColors.ids(state.mode)
                val idx = ids.indexOf(state.color).coerceAtLeast(0)
                state.color = ids[(idx + vStep).mod(ids.size)]
            }
            preview && ok -> {
                prefs.saver = state.mode
                if (SaverColors.hasColors(state.mode)) SaverColors.save(prefs, state.mode, state.color)
                state.chosen = true
                lifecycleScope.launch {
                    delay(CONFIRM_MS)
                    finish()
                }
            }
            !preview && !colorPicker && !clockPreview && step != 0 -> state.skips.tryEmit(step)
            else -> finish()
        }
        return true
    }

    // The iPhone app's next, previous and stop reach a running saver (not the pickers).
    override fun onResume() {
        super.onResume()
        if (!preview && !colorPicker && !clockPreview) ShowingSaver.shown(state) { finish() }
    }

    // Anything coming up over the screen saver (an app, the TV's own panels) ends it: its aerial
    // gave the decoder up the moment it was paused, so there is nothing to come back to.
    override fun onPause() {
        super.onPause()
        ShowingSaver.gone(state)
        if (!isFinishing) finish()
    }

    override fun finish() {
        super.finish()
        @Suppress("DEPRECATION")
        overridePendingTransition(R.anim.saver_enter, R.anim.saver_exit)
    }

    companion object {
        private const val EXTRA_PREVIEW = "preview"
        private const val EXTRA_COLOR_PICKER = "color_picker"
        private const val EXTRA_CLOCK_PREVIEW = "clock_preview"

        private val CLOCK_COMPATIBLE_SAVERS = setOf("aerial", "landscapes", "portraits", "dynamic", "liquid", "prism")

        /** How long the picker shows "Chosen" before returning to Settings. */
        private const val CONFIRM_MS = 1_100L

        // Debug builds only, for trying the savers from adb (README, "Testing the screen savers"):
        // which saver to show, and photos and clock layouts changing every few seconds.
        private const val EXTRA_SAVER = "saver"
        private const val EXTRA_FAST = "fast"
        private const val EXTRA_CLOCK = "clock"
        private const val EXTRA_FACE = "face"
        private const val EXTRA_MATERIAL = "material"
        private const val EXTRA_COLOR = "color"
        private const val EXTRA_TEXT = "text"

        fun intent(context: Context, preview: Boolean, colorPicker: Boolean = false, clockPreview: Boolean = false) =
            Intent(context, ScreensaverActivity::class.java)
                .putExtra(EXTRA_PREVIEW, preview)
                .putExtra(EXTRA_COLOR_PICKER, colorPicker)
                .putExtra(EXTRA_CLOCK_PREVIEW, clockPreview)
    }
}
