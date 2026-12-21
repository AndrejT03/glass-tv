package com.andrej.glasstv.screensaver

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.PixelFormat
import android.opengl.GLES20
import android.opengl.GLSurfaceView
import android.util.Log
import android.view.Choreographer
import androidx.compose.animation.Crossfade
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.andrej.glasstv.BuildConfig
import com.andrej.glasstv.ui.LocalStrings
import com.andrej.glasstv.ui.Motion
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import javax.microedition.khronos.egl.EGLConfig
import javax.microedition.khronos.opengles.GL10
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.pow
import kotlin.math.sin
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow

/** Curated luminous glass colorways for the Prism fluted-glass screen saver; default is [Solstice]. */
enum class PrismFinish(
    val id: String,
    val cool: Int,
    val core: Int,
    val warm: Int,
    val ember: Int,
    val deep: Int,
    val handTint: Int,
) {
    Solstice("solstice", cool = 0x4468E0, core = 0xE4E2DC, warm = 0xE8A230, ember = 0x9E4B0C, deep = 0x020305, handTint = 0xEAE4D8),
    Aurora("aurora", cool = 0x2F46C8, core = 0xCFECE4, warm = 0x2CE0A4, ember = 0x0B5E52, deep = 0x020507, handTint = 0xC6EDE0),
    Sunset("sunset", cool = 0x7A32B8, core = 0xEFE0DC, warm = 0xFF6B42, ember = 0x8F1D2C, deep = 0x050204, handTint = 0xF5D2C6),
    Ocean("ocean", cool = 0x1D3B9E, core = 0xD2E8F4, warm = 0x38C6F4, ember = 0x0B4B75, deep = 0x010408, handTint = 0xC4E2F5),
    RoseGold("rose_gold", cool = 0x8C4B6E, core = 0xF2E3DD, warm = 0xE8907C, ember = 0x7D302E, deep = 0x060203, handTint = 0xF4CFC4),
    Nebula("nebula", cool = 0x2C78E8, core = 0xE6DCF2, warm = 0xD94CE0, ember = 0x6A1682, deep = 0x040207, handTint = 0xE2CBF2),
    Emerald("emerald", cool = 0x1A6B5C, core = 0xE2ECD8, warm = 0x9CD638, ember = 0x2F6616, deep = 0x020503, handTint = 0xD4EAC4),
    Crimson("crimson", cool = 0x5E2048, core = 0xF0DFD8, warm = 0xE63946, ember = 0x780F18, deep = 0x060102, handTint = 0xF2C2C6),
    Titanium("titanium", cool = 0x627084, core = 0xE4E8EE, warm = 0xC8BFA8, ember = 0x4E4A42, deep = 0x030406, handTint = 0xE8ECF2),
    Gold("gold", cool = 0x785626, core = 0xF4E8C8, warm = 0xE8B442, ember = 0x7A480A, deep = 0x060401, handTint = 0xF5E3B6);

    companion object {
        val IDS = entries.map { it.id }
        fun of(pref: String) = entries.firstOrNull { it.id == pref } ?: Solstice
    }
}

/**
 * Full-screen native 1080p "Prism" screen saver: architectural vertical fluted glass refracting
 * a sweeping ~32° diagonal radiant crescent arc on obsidian black, supporting every screen saver
 * clock face (`tvOS 26`, `Flow`, `Typograph`, `Nike Digital`, `Analog`) as well as `Small` corner
 * clock and `Off`. Left/Right step through 10 colorways.
 */
@Composable
fun PrismSaver(color: String, clock: SaverClock, skips: Flow<Int>, showCaption: Boolean = true, onColorChange: (String) -> Unit) {
    val context = LocalContext.current
    val strings = LocalStrings.current
    val face = LocalSaverClockFace.current
    val reduced = remember(context) { Motion.isReducedMotion(context) }
    val dialReady = remember { mutableStateOf(false) }
    var finishIndex by remember { mutableIntStateOf(PrismFinish.of(color).ordinal) }
    var caption by remember { mutableStateOf<String?>(null) }
    var changeCount by remember { mutableIntStateOf(0) }
    LaunchedEffect(color) { finishIndex = PrismFinish.of(color).ordinal }
    val finish = PrismFinish.entries[finishIndex]
    val handTint by animateColorAsState(Color(0xFF000000.toInt() or finish.handTint), tween(420, easing = Motion.StrongEaseOut), label = "prismHandTint")

    LaunchedEffect(skips) {
        skips.collect { step ->
            val next = (finishIndex + step).mod(PrismFinish.entries.size)
            finishIndex = next
            val selected = PrismFinish.entries[next]
            onColorChange(selected.id)
            changeCount++
        }
    }
    LaunchedEffect(changeCount) {
        if (changeCount == 0) return@LaunchedEffect
        caption = strings.prismColors[finish.id] ?: finish.id
        delay(3_500)
        caption = null
    }

    Box(Modifier.fillMaxSize().background(Color.Black)) {
        AndroidView(
            factory = { PrismGlView(it, finish, reducedMotion = reduced, onFirstFrame = { dialReady.value = true }) },
            update = { it.setFinish(finish) },
            modifier = Modifier.fillMaxSize(),
        )
        when (clock) {
            SaverClock.Big -> when (face) {
                SaverClockFace.Analog -> ReflectionsHands(handTint, dialReady, reduced)
                else -> FadingClock(ClockLayout.Center, entering = true, animateMount = true, mountDelayMs = 45L) { 1f }
            }
            SaverClock.Small -> SmallClockOnTimer()
            SaverClock.Off -> Unit
        }
        if (showCaption) {
            Crossfade(
                caption,
                modifier = Modifier.align(Alignment.BottomStart).padding(start = 48.dp, bottom = 36.dp),
                animationSpec = tween(260, easing = Motion.StrongEaseOut),
                label = "prismCaption",
            ) { text ->
                if (text != null) BasicText(text, style = PoiStyle, maxLines = 1)
            }
        }
    }
}

/** Native 1080p Prism fluted-glass diagonal radiant arc rendered at 30 fps in OpenGL ES 2.0. */
@SuppressLint("ViewConstructor")
class PrismGlView(
    context: Context,
    initialFinish: PrismFinish,
    reducedMotion: Boolean = false,
    onFirstFrame: (() -> Unit)? = null,
) : GLSurfaceView(context), Choreographer.FrameCallback {
    private val renderer = PrismRenderer(
        initialFinish = initialFinish,
        reducedMotion = reducedMotion,
        firstFrameCallback = onFirstFrame?.let { cb -> { post { cb() } } },
    )
    private var frame = 0
    private var running = false

    init {
        setEGLContextClientVersion(2)
        setEGLConfigChooser(8, 8, 8, 8, 0, 0) // Zero depth & stencil buffers (saves ~4 MB + PowerVR TBDR tile bandwidth)
        holder.setFormat(PixelFormat.RGBX_8888) // Mark surface opaque to SurfaceFlinger
        val dm = context.resources.displayMetrics
        val w = maxOf(dm.widthPixels, dm.heightPixels).coerceIn(1280, 1920)
        val h = minOf(dm.widthPixels, dm.heightPixels).coerceIn(720, 1080)
        holder.setFixedSize(w, h)
        setRenderer(renderer)
        renderMode = RENDERMODE_WHEN_DIRTY
    }

    fun setFinish(finish: PrismFinish) {
        renderer.targetIndex = finish.ordinal
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        running = true
        Choreographer.getInstance().postFrameCallback(this)
    }

    override fun onDetachedFromWindow() {
        running = false
        Choreographer.getInstance().removeFrameCallback(this)
        super.onDetachedFromWindow()
    }

    override fun doFrame(frameTimeNanos: Long) {
        if (!running) return
        if (frame++ % 2 == 0) requestRender()
        Choreographer.getInstance().postFrameCallback(this)
    }
}

private class PrismRenderer(
    initialFinish: PrismFinish,
    private val reducedMotion: Boolean,
    private var firstFrameCallback: (() -> Unit)?,
) : GLSurfaceView.Renderer {
    @Volatile var targetIndex: Int = initialFinish.ordinal

    private val quad: FloatBuffer = ByteBuffer.allocateDirect(8 * 4).order(ByteOrder.nativeOrder()).asFloatBuffer()
        .apply { put(floatArrayOf(-1f, -1f, 1f, -1f, -1f, 1f, 1f, 1f)); position(0) }

    private val startNs = System.nanoTime()
    private var lastNs = startNs
    private var started = false
    private var revealElapsed = 0f
    private var finishPulse = 0f
    private var lastTargetIndex = initialFinish.ordinal
    private var program = 0
    private var width = 1920f
    private var height = 1080f

    private val curCool = FloatArray(3)
    private val curCore = FloatArray(3)
    private val curWarm = FloatArray(3)
    private val curEmber = FloatArray(3)
    private val curDeep = FloatArray(3)

    private var uInvResLoc = -1
    private var uGeomLoc = -1
    private var uCentersLoc = -1
    private var uTrigLoc = -1
    private var uDitherPhaseLoc = -1
    private var uCoolLoc = -1
    private var uCoreLoc = -1
    private var uWarmLoc = -1
    private var uEmberLoc = -1
    private var uDeepLoc = -1
    private var uFadeLoc = -1
    private var uGlintLoc = -1
    private var aPosLoc = -1

    init {
        writeLinear(initialFinish.cool, curCool)
        writeLinear(initialFinish.core, curCore)
        writeLinear(initialFinish.warm, curWarm)
        writeLinear(initialFinish.ember, curEmber)
        writeLinear(initialFinish.deep, curDeep)
    }

    override fun onSurfaceCreated(gl: GL10?, config: EGLConfig?) {
        GLES20.glDisable(GLES20.GL_DEPTH_TEST)
        GLES20.glDisable(GLES20.GL_BLEND)
        GLES20.glDisable(GLES20.GL_DITHER)
        GLES20.glDisable(GLES20.GL_CULL_FACE)
        val vert = compile(GLES20.GL_VERTEX_SHADER, VERTEX)
        val frag = compile(GLES20.GL_FRAGMENT_SHADER, FRAGMENT)
        program = GLES20.glCreateProgram().also {
            GLES20.glAttachShader(it, vert)
            GLES20.glAttachShader(it, frag)
            GLES20.glLinkProgram(it)
            if (BuildConfig.DEBUG) {
                val status = IntArray(1)
                GLES20.glGetProgramiv(it, GLES20.GL_LINK_STATUS, status, 0)
                if (status[0] == 0) Log.e(TAG, "Program link failed: ${GLES20.glGetProgramInfoLog(it)}")
            }
        }
        uInvResLoc = GLES20.glGetUniformLocation(program, "uInvRes")
        uGeomLoc = GLES20.glGetUniformLocation(program, "uGeom")
        uCentersLoc = GLES20.glGetUniformLocation(program, "uCenters")
        uTrigLoc = GLES20.glGetUniformLocation(program, "uTrig")
        uDitherPhaseLoc = GLES20.glGetUniformLocation(program, "uDitherPhase")
        uCoolLoc = GLES20.glGetUniformLocation(program, "uCool")
        uCoreLoc = GLES20.glGetUniformLocation(program, "uCore")
        uWarmLoc = GLES20.glGetUniformLocation(program, "uWarm")
        uEmberLoc = GLES20.glGetUniformLocation(program, "uEmber")
        uDeepLoc = GLES20.glGetUniformLocation(program, "uDeep")
        uFadeLoc = GLES20.glGetUniformLocation(program, "uFade")
        uGlintLoc = GLES20.glGetUniformLocation(program, "uGlint")
        aPosLoc = GLES20.glGetAttribLocation(program, "aPos")
    }

    override fun onSurfaceChanged(gl: GL10?, w: Int, h: Int) {
        GLES20.glViewport(0, 0, w, h)
        width = w.toFloat()
        height = h.toFloat()
    }

    override fun onDrawFrame(gl: GL10?) {
        val nowNs = System.nanoTime()
        val dt: Float
        if (!started) {
            started = true
            lastNs = nowNs
            revealElapsed = 0f
            dt = 0f
            firstFrameCallback?.also {
                firstFrameCallback = null
                it()
            }
        } else {
            dt = ((nowNs - lastNs) / 1e9f).coerceIn(0f, 0.1f)
            lastNs = nowNs
            revealElapsed = (revealElapsed + dt).coerceAtMost(REVEAL_SEC)
        }

        val clampedTarget = targetIndex.coerceIn(0, PrismFinish.entries.lastIndex)
        if (clampedTarget != lastTargetIndex) {
            lastTargetIndex = clampedTarget
            if (!reducedMotion && revealElapsed >= REVEAL_SEC * 0.5f) finishPulse = 1f
        } else if (finishPulse > 0f) {
            finishPulse = (finishPulse - dt / 0.38f).coerceAtLeast(0f)
        }
        val target = PrismFinish.entries[clampedTarget]
        val k = (1f - exp(-dt * 4.4f)).coerceIn(0f, 1f)
        lerpLinear(curCool, target.cool, k)
        lerpLinear(curCore, target.core, k)
        lerpLinear(curWarm, target.warm, k)
        lerpLinear(curEmber, target.ember, k)
        lerpLinear(curDeep, target.deep, k)

        val uReveal: Float
        val uFade: Float
        val uGlint: Float
        val t: Float
        if (reducedMotion) {
            uReveal = 1f
            uFade = Motion.StrongEaseOut.transform((revealElapsed / 0.18f).coerceIn(0f, 1f))
            uGlint = 0f
            t = 0f
        } else {
            val raw = (revealElapsed / REVEAL_SEC).coerceIn(0f, 1f)
            val eased = Motion.StrongEaseOut.transform(raw)
            uReveal = eased
            uFade = (eased * 3.8f).coerceIn(0f, 1f)
            uGlint = (sin(raw * PI).toFloat().coerceAtLeast(0f) * (1f - raw * 0.35f) + finishPulse * 0.50f).coerceIn(0f, 1.2f)
            t = ((nowNs - startNs) / 1e9).toFloat() % 2800f
        }

        val aspect = width / height.coerceAtLeast(1f)
        val revealScale = 0.96f + 0.04f * uReveal
        val invRevealScale = 1f / revealScale
        val wipeFront = -2.6f + 5.4f * uReveal
        val wipeBlend = smoothstep(0.90f, 1.0f, uReveal)

        val phase = ((t / CYCLE_SEC + HERO_PHASE) % 1f + 1f) % 1f
        val s1 = START_S + phase * WAVE_SPAN
        val s2 = s1 + WAVE_SPAN
        val p1 = 0.12f * sin(s1 * 0.65f)
        val p2 = 0.12f * sin(s2 * 0.65f)
        val c1x = SWEEP_DIR_X * s1 + SWEEP_PERP_X * p1
        val c1y = SWEEP_DIR_Y * s1 + SWEEP_PERP_Y * p1
        val c2x = SWEEP_DIR_X * s2 + SWEEP_PERP_X * p2
        val c2y = SWEEP_DIR_Y * s2 + SWEEP_PERP_Y * p2

        val a14 = (t * OMEGA_14).toDouble()
        val a28 = (t * OMEGA_28 - 0.45f).toDouble()

        GLES20.glUseProgram(program)
        GLES20.glUniform2f(uInvResLoc, 1f / width.coerceAtLeast(1f), 1f / height.coerceAtLeast(1f))
        GLES20.glUniform4f(uGeomLoc, aspect, invRevealScale, wipeFront, wipeBlend)
        GLES20.glUniform4f(uCentersLoc, c1x, c1y, c2x, c2y)
        GLES20.glUniform4f(uTrigLoc, sin(a14).toFloat(), cos(a14).toFloat(), sin(a28).toFloat(), cos(a28).toFloat())
        GLES20.glUniform1f(uDitherPhaseLoc, (t % 64f) * 13.7f)
        GLES20.glUniform3fv(uCoolLoc, 1, curCool, 0)
        GLES20.glUniform3fv(uCoreLoc, 1, curCore, 0)
        GLES20.glUniform3fv(uWarmLoc, 1, curWarm, 0)
        GLES20.glUniform3fv(uEmberLoc, 1, curEmber, 0)
        GLES20.glUniform3fv(uDeepLoc, 1, curDeep, 0)
        GLES20.glUniform1f(uFadeLoc, uFade)
        GLES20.glUniform1f(uGlintLoc, uGlint)
        GLES20.glEnableVertexAttribArray(aPosLoc)
        GLES20.glVertexAttribPointer(aPosLoc, 2, GLES20.GL_FLOAT, false, 0, quad)
        GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)
    }

    private fun smoothstep(e0: Float, e1: Float, x: Float): Float {
        val u = ((x - e0) / (e1 - e0)).coerceIn(0f, 1f)
        return u * u * (3f - 2f * u)
    }

    private fun compile(type: Int, source: String): Int = GLES20.glCreateShader(type).also {
        GLES20.glShaderSource(it, source)
        GLES20.glCompileShader(it)
        if (BuildConfig.DEBUG) {
            val status = IntArray(1)
            GLES20.glGetShaderiv(it, GLES20.GL_COMPILE_STATUS, status, 0)
            if (status[0] == 0) Log.e(TAG, "Shader compile failed ($type): ${GLES20.glGetShaderInfoLog(it)}")
        }
    }

    private fun writeLinear(rgb: Int, out: FloatArray) {
        out[0] = linear((rgb shr 16) and 0xFF)
        out[1] = linear((rgb shr 8) and 0xFF)
        out[2] = linear(rgb and 0xFF)
    }

    private fun lerpLinear(cur: FloatArray, targetRgb: Int, k: Float) {
        cur[0] += (linear((targetRgb shr 16) and 0xFF) - cur[0]) * k
        cur[1] += (linear((targetRgb shr 8) and 0xFF) - cur[1]) * k
        cur[2] += (linear(targetRgb and 0xFF) - cur[2]) * k
    }

    private fun linear(c: Int): Float {
        val v = c / 255f
        return if (v <= 0.04045f) v / 12.92f else ((v + 0.055f) / 1.055f).pow(2.4f)
    }

    private companion object {
        const val TAG = "PrismGlView"
        const val REVEAL_SEC = 0.44f
        const val SWEEP_DIR_X = 0.8480481f
        const val SWEEP_DIR_Y = 0.5299193f
        const val SWEEP_PERP_X = -0.5299193f
        const val SWEEP_PERP_Y = 0.8480481f
        const val CYCLE_SEC = 14f
        const val WAVE_SPAN = 4.10f
        const val START_S = -4.05f
        const val HERO_PHASE = 0.749f
        const val OMEGA_14 = 0.4487990f
        const val OMEGA_28 = 0.2243995f

        const val VERTEX = """
            attribute vec2 aPos;
            void main() { gl_Position = vec4(aPos, 0.0, 1.0); }
        """

        // PowerVR BXE-4-32 optimized FP16 (mediump) trig-free single-pass shader:
        // zero atan/sin/cos per pixel, CPU-precomputed wave centers & trig, early dist2 reject,
        // single-pass analytic chromatic dispersion, FP16-normal-safe sRGB curve, IGN dither.
        const val FRAGMENT = """
            precision mediump float;

            uniform highp vec2 uInvRes;
            uniform highp vec4 uGeom;
            uniform mediump vec4 uCenters;
            uniform mediump vec4 uTrig;
            uniform highp float uDitherPhase;
            uniform mediump vec3 uCool;
            uniform mediump vec3 uCore;
            uniform mediump vec3 uWarm;
            uniform mediump vec3 uEmber;
            uniform mediump vec3 uDeep;
            uniform mediump float uFade;
            uniform mediump float uGlint;

            const highp float FLUTES = 44.0;
            const mediump vec2 SWEEP_DIR = vec2(0.8480481, 0.5299193);
            const mediump vec2 SWEEP_PERP = vec2(-0.5299193, 0.8480481);
            const mediump float ARC_RADIUS = 0.96;

            mediump vec3 evalWave(mediump vec2 pos, mediump vec2 center, mediump float disp) {
                mediump vec2 d = pos - center;
                mediump vec2 dLocal = vec2(dot(d, SWEEP_DIR), dot(d, SWEEP_PERP) * 0.96);
                mediump float dist2 = dot(dLocal, dLocal);
                if (dist2 > 4.35 || dist2 < 0.015) return vec3(0.0);

                mediump float invDist = inversesqrt(dist2);
                mediump float dist = dist2 * invDist;
                mediump vec2 dir = dLocal * invDist;

                mediump float crescent = smoothstep(-0.38, 0.52, dir.x);
                if (crescent <= 0.001) return vec3(0.0);

                mediump float cos2 = dir.x * dir.x - dir.y * dir.y;
                mediump float sin2 = 2.0 * dir.x * dir.y;
                mediump float breath = 1.0 + 0.03 * (uTrig.x * cos2 + uTrig.y * sin2);
                mediump float dr = dist - ARC_RADIUS * breath;
                mediump float outerFade = 1.0 - smoothstep(0.80, 1.08, dr);
                if (outerFade <= 0.001) return vec3(0.0);

                mediump float swell = 0.90 + 0.12 * (uTrig.z * dir.x + uTrig.w * dir.y);
                mediump float env = crescent * swell * outerFade;

                mediump float ddr = disp * (dir.x * SWEEP_DIR.x + dir.y * SWEEP_PERP.x * 0.96);
                mediump float cX = (dr + ddr + 0.22) * 4.166667;
                mediump float mX = (dr       - 0.02) * 3.703704;
                mediump float wX = (dr - ddr - 0.28) * 3.333333;
                mediump float eX = (dr - ddr - 0.52) * 2.631579;
                mediump float wCool  = exp(-cX * cX);
                mediump float wCore  = exp(-mX * mX);
                mediump float wWarm  = exp(-wX * wX);
                mediump float wEmber = exp(-eX * eX);

                mediump vec3 light = uEmber * (wEmber * 0.70)
                                   + uWarm  * (wWarm  * 0.82)
                                   + uCool  * (wCool  * 0.80);
                mediump float coreMix = clamp(wCore * 0.84, 0.0, 0.90);
                mediump vec3 coreDisp = uCore * vec3(1.0 - ddr * 0.9, 1.0, 1.0 + ddr * 0.9);
                light = mix(light, coreDisp * 0.72, coreMix) + coreDisp * (wCore * wCore * 0.16);
                return light * env;
            }

            void main() {
                highp vec2 uv = gl_FragCoord.xy * uInvRes;
                highp float aspect = uGeom.x;
                mediump vec2 p = vec2((uv.x - 0.5) * 2.0 * aspect, (0.5 - uv.y) * 2.0) * uGeom.y;

                highp float fluteCoord = uv.x * FLUTES + 0.5;
                highp float u = fract(fluteCoord) * 2.0 - 1.0;
                mediump float uM = clamp(u, -0.995, 0.995);
                mediump float du = (FLUTES * 2.0) * uInvRes.x;
                mediump float fluteW = (2.0 * aspect) / FLUTES;

                mediump float u2 = uM * uM;
                mediump float lensCurve = uM * (0.92 + 0.22 * u2);
                mediump vec2 pRef = p + vec2(-lensCurve * fluteW * 0.78, (u2 - 0.33) * fluteW * 0.14);
                mediump float disp = fluteW * 0.13 * uM * abs(uM);

                mediump vec3 refracted = evalWave(pRef, uCenters.xy, disp) + evalWave(pRef, uCenters.zw, disp);
                mediump float lum = dot(refracted, vec3(0.299, 0.587, 0.114));

                mediump float edgeDist = max(1.0 - abs(uM), 0.0);
                mediump float grooveAA = smoothstep(0.0, max(du * 1.45, 0.055), edgeDist);
                mediump float creaseFloor = mix(0.50, 0.78, clamp(lum * 1.4, 0.0, 1.0));
                mediump float creaseMask = mix(creaseFloor, 1.0, pow(max(edgeDist, 0.0001), 0.16) * grooveAA);

                mediump float lsX = uM + 0.38;
                mediump float leftShoulder = exp(-(lsX * lsX) * 2.941176);
                mediump float rightRoll = 1.0 - 0.15 * smoothstep(-0.15, 0.95, uM);
                mediump float reedVolume = (0.91 + 0.16 * leftShoulder) * rightRoll * creaseMask;

                mediump float rcX = uM + 0.76;
                mediump float rimCatch = exp(-(rcX * rcX) * 38.46154) * grooveAA;

                mediump float darkReed = (0.22 + 0.78 * leftShoulder) * grooveAA;
                mediump vec3 obsidianGlass = uDeep * (0.35 + 0.65 * darkReed)
                                           + vec3(0.00045, 0.00050, 0.00060) * darkReed;

                mediump vec3 col = obsidianGlass + refracted * reedVolume;
                mediump vec3 specTint = mix(vec3(0.95, 0.97, 1.0), uCore, 0.35);
                col += specTint * (rimCatch * (0.0004 + 0.11 * lum) + leftShoulder * uGlint * (0.02 + 0.05 * lum) * grooveAA);

                mediump vec2 vp = p * vec2(0.42, 0.72);
                mediump float vig = clamp(1.0 - 0.12 * dot(vp, vp), 0.80, 1.0);
                col *= vig;

                mediump float diagPos = dot(p, SWEEP_DIR);
                mediump float wipe = mix(1.0 - smoothstep(uGeom.z - 1.1, uGeom.z + 0.25, diagPos), 1.0, uGeom.w);
                col *= wipe * uFade;

                // Strictly normal FP16 pow base (>= 0.0001) avoiding PowerVR FTZ/pow(0) NaN, exact 0->0 and 1->1.
                mediump vec3 srgb = max(vec3(0.0), pow(clamp(col, 0.0, 1.0) + vec3(0.0001), vec3(0.454545)) - vec3(0.01518)) * 1.0154;
                highp float ign = fract(52.9829189 * fract(dot(gl_FragCoord.xy + vec2(uDitherPhase, 0.0), vec2(0.06711056, 0.00583715))));
                gl_FragColor = vec4(srgb + (ign - 0.5) / 180.0, 1.0);
            }
        """
    }
}
