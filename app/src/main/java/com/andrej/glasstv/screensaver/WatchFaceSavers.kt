package com.andrej.glasstv.screensaver

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.PixelFormat
import android.opengl.GLES20
import android.opengl.GLSurfaceView
import android.text.format.DateFormat
import android.util.Log
import android.view.Choreographer
import androidx.compose.animation.Crossfade
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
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
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.andrej.glasstv.BuildConfig
import com.andrej.glasstv.ui.AppFonts
import com.andrej.glasstv.ui.LocalStrings
import com.andrej.glasstv.ui.Motion
import com.andrej.glasstv.ui.rememberMinute
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import java.util.Calendar
import javax.microedition.khronos.egl.EGLConfig
import javax.microedition.khronos.opengles.GL10
import kotlin.math.exp
import kotlin.math.pow
import kotlin.math.sin
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.launch

// region Shared Colorway Cycle Caption

@Composable
private fun ColorwayCaption(text: String?) {
    Box(Modifier.fillMaxSize()) {
        Crossfade(
            text,
            modifier = Modifier.align(Alignment.BottomStart).padding(start = 48.dp, bottom = 36.dp),
            animationSpec = tween(260, easing = Motion.StrongEaseOut),
            label = "watchFaceCaption",
        ) { line ->
            if (line != null) BasicText(line, style = PoiStyle, maxLines = 1)
        }
    }
}

// endregion

// region Flow — Full-Screen 1:1 watchOS 26 SDF Liquid Glass Refraction (OpenGL ES 2.0)

enum class FlowPalette(
    val id: String,
    val core: Int,
    val corona: Int,
    val halo: Int,
) {
    Chartreuse("chartreuse", core = 0xD8DCE0, corona = 0xC3EB45, halo = 0x4E6E14),
    Cyan("cyan", core = 0xE0ECF2, corona = 0x44DBFF, halo = 0x0C566E),
    Coral("coral", core = 0xF0E2DE, corona = 0xFF7C56, halo = 0x6A2218),
    Violet("violet", core = 0xE6E0F2, corona = 0xAA78FF, halo = 0x361C6A);

    companion object {
        val IDS = entries.map { it.id }
        fun of(pref: String) = entries.firstOrNull { it.id == pref } ?: Chartreuse
    }
}

/**
 * Full-screen 1:1 Apple Watch Flow (watchOS 26) screensaver: pure black canvas with a slowly
 * drifting pearl-silver and chartreuse-lime orb refracting live through the sculpted 2x2 glass
 * numerals via an OpenGL ES 2.0 Snell's Law + chromatic dispersion SDF shader.
 */
@Composable
fun FlowSaver(color: String, skips: Flow<Int>, showCaption: Boolean = true, onColorChange: (String) -> Unit) {
    val context = LocalContext.current
    val strings = LocalStrings.current
    val reduced = remember(context) { Motion.isReducedMotion(context) }
    val now by rememberMinute()
    val (hours, minutes) = remember(now) { splitTimeDigits(DateFormat.is24HourFormat(context), now) }
    var paletteIndex by remember { mutableIntStateOf(FlowPalette.of(color).ordinal) }
    var caption by remember { mutableStateOf<String?>(null) }
    var changes by remember { mutableIntStateOf(0) }
    LaunchedEffect(color) { paletteIndex = FlowPalette.of(color).ordinal }
    val palette = FlowPalette.entries[paletteIndex]

    LaunchedEffect(skips) {
        skips.collect { step ->
            val next = (paletteIndex + step).mod(FlowPalette.entries.size)
            paletteIndex = next
            onColorChange(FlowPalette.entries[next].id)
            changes++
        }
    }
    LaunchedEffect(changes) {
        if (changes == 0) return@LaunchedEffect
        caption = strings.flowPalettes[palette.id] ?: palette.id
        delay(3_500)
        caption = null
    }

    Box(Modifier.fillMaxSize().background(Color.Black)) {
        AndroidView(
            factory = { FlowGlView(it, palette, hours, minutes, reduced) },
            update = { it.updateState(palette, hours, minutes) },
            modifier = Modifier.fillMaxSize(),
        )
        if (showCaption) ColorwayCaption(caption)
    }
}

@SuppressLint("ViewConstructor")
private class FlowGlView(
    context: Context,
    initialPalette: FlowPalette,
    initialHours: String,
    initialMinutes: String,
    reducedMotion: Boolean,
) : GLSurfaceView(context), Choreographer.FrameCallback {
    private val renderer = FlowRenderer(initialPalette, initialHours, initialMinutes, reducedMotion)
    private var frame = 0
    private var running = false

    init {
        setEGLContextClientVersion(2)
        setEGLConfigChooser(8, 8, 8, 8, 0, 0)
        holder.setFormat(PixelFormat.RGBX_8888)
        holder.setFixedSize(960, 540)
        setRenderer(renderer)
        renderMode = RENDERMODE_WHEN_DIRTY
    }

    fun updateState(palette: FlowPalette, hours: String, minutes: String) {
        renderer.targetPalette = palette.ordinal
        renderer.setTime(hours, minutes)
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

private class FlowRenderer(
    initialPalette: FlowPalette,
    initialHours: String,
    initialMinutes: String,
    private val reducedMotion: Boolean,
) : GLSurfaceView.Renderer {
    @Volatile var targetPalette: Int = initialPalette.ordinal
    @Volatile private var pendingTime: Pair<String, String>? = initialHours to initialMinutes
    @Volatile private var pendingSdf: ByteBuffer? = null
    private var lastTimeKey: String = ""

    private val quad: FloatBuffer = ByteBuffer.allocateDirect(8 * 4).order(ByteOrder.nativeOrder()).asFloatBuffer()
        .apply { put(floatArrayOf(-1f, -1f, 1f, -1f, -1f, 1f, 1f, 1f)); position(0) }

    private val startNs = System.nanoTime()
    private var lastNs = startNs
    private var started = false
    private var revealElapsed = 0f
    private var program = 0
    private var sdfTex = 0
    private var width = 960f
    private var height = 540f

    private val curCore = FloatArray(3)
    private val curCorona = FloatArray(3)
    private val curHalo = FloatArray(3)

    private var uResLoc = -1
    private var uTimeLoc = -1
    private var uRectLoc = -1
    private var uSdfLoc = -1
    private var uCoreLoc = -1
    private var uCoronaLoc = -1
    private var uHaloLoc = -1
    private var uOrbRevealLoc = -1
    private var uNumAlphaLoc = -1
    private var uNumMotionLoc = -1
    private var aPosLoc = -1

    init {
        writeLinear(initialPalette.core, curCore)
        writeLinear(initialPalette.corona, curCorona)
        writeLinear(initialPalette.halo, curHalo)
    }

    fun setTime(hours: String, minutes: String) {
        val key = "$hours:$minutes"
        if (key == lastTimeKey) return
        lastTimeKey = key
        pendingTime = hours to minutes
        // Build SDF off the GL thread so minute transitions never stutter.
        Thread {
            val buf = buildFlowSdf(hours, minutes)
            pendingSdf = buf
        }.start()
    }

    private fun buildFlowSdf(hours: String, minutes: String): ByteBuffer {
        val cw = SDF_W * (CELL_W_DP / TOTAL_W_DP)
        val ch = SDF_H * (CELL_H_DP / TOTAL_H_DP)
        val hg = SDF_W * (H_GAP_DP / TOTAL_W_DP)
        val vg = SDF_H * (V_GAP_DP / TOTAL_H_DP)
        val px = SDF_W * (PAD_DP / TOTAL_W_DP)
        val py = SDF_H * (PAD_DP / TOTAL_H_DP)
        val blockW = cw * 2f + hg
        val pieces = ArrayList<FlowPiece>(12)
        val topW = hours.length * cw + (hours.length - 1).coerceAtLeast(0) * hg
        val topX = px + (blockW - topW) * 0.5f
        hours.forEachIndexed { i, digit ->
            val x = topX + i * (cw + hg)
            pieces += flowDigitPieces(digit, Rect(x, py, x + cw, py + ch))
        }
        val botW = minutes.length * cw + (minutes.length - 1).coerceAtLeast(0) * hg
        val botX = px + (blockW - botW) * 0.5f
        val botY = py + ch + vg
        minutes.forEachIndexed { i, digit ->
            val x = botX + i * (cw + hg)
            pieces += flowDigitPieces(digit, Rect(x, botY, x + cw, botY + ch))
        }
        return ClockGlass.buildSdfRgba(combinePiecesPath(pieces), SDF_W, SDF_H, bevelPx = 30f)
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
        uResLoc = GLES20.glGetUniformLocation(program, "uRes")
        uTimeLoc = GLES20.glGetUniformLocation(program, "uTime")
        uRectLoc = GLES20.glGetUniformLocation(program, "uRect")
        uSdfLoc = GLES20.glGetUniformLocation(program, "uSdf")
        uCoreLoc = GLES20.glGetUniformLocation(program, "uCore")
        uCoronaLoc = GLES20.glGetUniformLocation(program, "uCorona")
        uHaloLoc = GLES20.glGetUniformLocation(program, "uHalo")
        uOrbRevealLoc = GLES20.glGetUniformLocation(program, "uOrbReveal")
        uNumAlphaLoc = GLES20.glGetUniformLocation(program, "uNumAlpha")
        uNumMotionLoc = GLES20.glGetUniformLocation(program, "uNumMotion")
        aPosLoc = GLES20.glGetAttribLocation(program, "aPos")

        val ids = IntArray(1)
        GLES20.glGenTextures(1, ids, 0)
        sdfTex = ids[0]
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, sdfTex)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE)

        // Upload initial SDF immediately so the very first frame shows crisp glass numerals.
        val initBuf = pendingSdf ?: pendingTime?.let { buildFlowSdf(it.first, it.second) }
        pendingSdf = null
        if (initBuf != null) uploadSdf(initBuf)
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
        } else {
            dt = ((nowNs - lastNs) / 1e9f).coerceIn(0f, 0.1f)
            lastNs = nowNs
            revealElapsed = (revealElapsed + dt).coerceAtMost(NUM_DELAY_SEC + NUM_DUR_SEC)
        }

        pendingSdf?.let {
            pendingSdf = null
            uploadSdf(it)
        }

        val target = FlowPalette.entries[targetPalette.coerceIn(0, FlowPalette.entries.lastIndex)]
        val k = (1f - exp(-dt * 4.4f)).coerceIn(0f, 1f)
        lerpLinear(curCore, target.core, k)
        lerpLinear(curCorona, target.corona, k)
        lerpLinear(curHalo, target.halo, k)

        val uOrbReveal: Float
        val uNumAlpha: Float
        val uNumMotion: Float
        if (reducedMotion) {
            val f = Motion.StrongEaseOut.transform((revealElapsed / 0.18f).coerceIn(0f, 1f))
            uOrbReveal = f
            uNumAlpha = f
            uNumMotion = 1f
        } else {
            uOrbReveal = Motion.StrongEaseOut.transform((revealElapsed / ORB_REVEAL_SEC).coerceIn(0f, 1f))
            val numEased = Motion.StrongEaseOut.transform(((revealElapsed - NUM_DELAY_SEC) / NUM_DUR_SEC).coerceIn(0f, 1f))
            uNumAlpha = numEased
            uNumMotion = numEased
        }

        val t = ((nowNs - startNs) / 1e9).toFloat() % 3600f
        val rectW = TOTAL_W_DP / 960f
        val rectH = TOTAL_H_DP / 540f
        val x0 = 0.5f - rectW * 0.5f
        val y0 = 0.5f - rectH * 0.5f

        GLES20.glUseProgram(program)
        GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, sdfTex)
        GLES20.glUniform1i(uSdfLoc, 0)
        GLES20.glUniform2f(uResLoc, width, height)
        GLES20.glUniform1f(uTimeLoc, t)
        GLES20.glUniform4f(uRectLoc, x0, y0, x0 + rectW, y0 + rectH)
        GLES20.glUniform3fv(uCoreLoc, 1, curCore, 0)
        GLES20.glUniform3fv(uCoronaLoc, 1, curCorona, 0)
        GLES20.glUniform3fv(uHaloLoc, 1, curHalo, 0)
        GLES20.glUniform1f(uOrbRevealLoc, uOrbReveal)
        GLES20.glUniform1f(uNumAlphaLoc, uNumAlpha)
        GLES20.glUniform1f(uNumMotionLoc, uNumMotion)
        GLES20.glEnableVertexAttribArray(aPosLoc)
        GLES20.glVertexAttribPointer(aPosLoc, 2, GLES20.GL_FLOAT, false, 0, quad)
        GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)
    }

    private fun uploadSdf(buf: ByteBuffer) {
        buf.position(0)
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, sdfTex)
        GLES20.glPixelStorei(GLES20.GL_UNPACK_ALIGNMENT, 1)
        GLES20.glTexImage2D(GLES20.GL_TEXTURE_2D, 0, GLES20.GL_RGBA, SDF_W, SDF_H, 0, GLES20.GL_RGBA, GLES20.GL_UNSIGNED_BYTE, buf)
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
        const val TAG = "FlowGlView"
        const val ORB_REVEAL_SEC = 0.34f
        const val NUM_DELAY_SEC = 0.045f
        const val NUM_DUR_SEC = 0.36f
        const val SDF_W = 320
        const val SDF_H = 400
        const val CELL_H_DP = 188f
        const val CELL_W_DP = CELL_H_DP * FLOW_CELL_ASPECT
        const val H_GAP_DP = 10f
        const val V_GAP_DP = 12f
        const val PAD_DP = 22f
        const val TOTAL_W_DP = CELL_W_DP * 2f + H_GAP_DP + PAD_DP * 2f
        const val TOTAL_H_DP = CELL_H_DP * 2f + V_GAP_DP + PAD_DP * 2f

        const val VERTEX = """
            attribute vec2 aPos;
            void main() { gl_Position = vec4(aPos, 0.0, 1.0); }
        """

        // 1:1 watchOS 26 Flow shader: luminous pearl-silver core + chartreuse-lime corona orb
        // on pure OLED black, bent and dispersed live via SDF Snell's Law refraction through the
        // sculpted 2x2 glass numerals. All pow() bases guarded against 0.0 for PowerVR ES 2.0.
        const val FRAGMENT = """
            precision mediump float;

            uniform highp vec2 uRes;
            uniform highp float uTime;
            uniform highp vec4 uRect;
            uniform sampler2D uSdf;
            uniform mediump vec3 uCore;
            uniform mediump vec3 uCorona;
            uniform mediump vec3 uHalo;
            uniform mediump float uOrbReveal;
            uniform mediump float uNumAlpha;
            uniform mediump float uNumMotion;

            vec3 toSrgbDither(vec3 linearCol, highp float t) {
                vec3 c = max(vec3(0.0), pow(clamp(linearCol, 0.0, 1.0) + vec3(0.0001), vec3(0.454545)) - vec3(0.01518)) * 1.0154;
                highp float ign = fract(52.9829189 * fract(dot(gl_FragCoord.xy + vec2(t * 13.7, 0.0), vec2(0.06711056, 0.00583715))));
                return c + (ign - 0.5) / 180.0;
            }

            vec3 orbColor(highp vec2 uv, highp float t) {
                float aspect = uRes.x / uRes.y;
                highp vec2 center = vec2(
                    0.50 + 0.028 * sin(t * 0.21),
                    0.35 + 0.022 * cos(t * 0.17)
                );
                highp vec2 d = (uv - center) * vec2(aspect, 1.0);
                float dist = length(d);

                float breath = 1.0 + 0.035 * sin(t * 0.29);
                float coreR = 0.225 * breath;
                float ringR = 0.265 * breath;

                float coreMask = smoothstep(coreR + 0.03, coreR - 0.075, dist);
                float ringD = (dist - ringR) / 0.095;
                float ring = exp(-(ringD * ringD));
                float haloD = dist / 0.44;
                float halo = exp(-(haloD * haloD)) * 0.48;

                // Soft organic luminous swell around the orb rim.
                float ang = atan(d.y, d.x);
                float lobe = 0.88 + 0.14 * sin(ang * 2.0 - t * 0.18 + 0.9);
                vec3 col = uHalo * halo * lobe;
                col = mix(col, uCorona * 1.15, clamp(ring * 0.92 * lobe, 0.0, 1.0));
                col = mix(col, uCore, clamp(coreMask, 0.0, 1.0));
                return col * uOrbReveal;
            }

            void main() {
                highp vec2 uv = vec2(gl_FragCoord.x / uRes.x, 1.0 - gl_FragCoord.y / uRes.y);
                highp float t = uTime;
                vec3 bg = orbColor(uv, t);

                float invM = 1.0 - uNumMotion;
                float sc = mix(0.94, 1.0, uNumMotion);
                highp vec2 rawUv = (uv - uRect.xy) / (uRect.zw - uRect.xy);
                highp vec2 sUv = (rawUv - vec2(0.5)) / sc + vec2(0.5) + vec2(0.0, -invM * 0.025);
                if (sUv.x < 0.0 || sUv.x > 1.0 || sUv.y < 0.0 || sUv.y > 1.0) {
                    gl_FragColor = vec4(toSrgbDither(bg, t), 1.0);
                    return;
                }

                vec4 sdf = texture2D(uSdf, sUv);
                float mask = sdf.a;
                if (mask <= 0.004) {
                    gl_FragColor = vec4(toSrgbDither(bg, t), 1.0);
                    return;
                }

                vec2 N = sdf.rg * 2.0 - 1.0;
                float nLen = length(N);
                if (nLen > 0.001) N /= nLen;
                float depth = sdf.b;

                // Smooth domed bevel bending + subtle convex interior magnification.
                float invDepth = clamp(1.0 - depth, 0.0, 1.0);
                float bend = pow(max(invDepth, 0.0001), 1.85);
                float aspect = uRes.x / uRes.y;
                vec2 nUv = vec2(N.x / aspect, N.y);

                highp vec2 magUv = 0.5 + (uv - 0.5) * 0.965;
                float refractAmt = bend * 0.072;

                // Chromatic RGB refraction pulling the bright corona into curved glass bevels.
                vec3 rSample = orbColor(magUv + nUv * refractAmt * 0.90, t);
                vec3 gSample = orbColor(magUv + nUv * refractAmt * 1.00, t);
                vec3 bSample = orbColor(magUv + nUv * refractAmt * 1.12, t);
                vec3 refracted = vec3(rSample.r, gSample.g, bSample.b);

                // Smooth secondary inner caustic bounce so thick glass rims glow organically.
                vec3 causticSample = orbColor(magUv + nUv * refractAmt * 1.48, t);
                refracted = mix(refracted, max(refracted, causticSample * 1.18), bend * 0.48);

                // Subtle smoked dark glass base where backdrop is pure black.
                vec3 smokedFloor = vec3(0.022, 0.024, 0.027);
                vec3 glassCol = max(refracted * 1.06, smokedFloor);

                // Top-left studio light & razor-thin directional Fresnel specular rim.
                vec2 L = normalize(vec2(-0.46, -0.89));
                float lit = max(0.0, dot(N, L));
                float away = max(0.0, dot(N, -L));
                float rim = smoothstep(0.056, 0.0, depth);
                float innerSheen = bend * pow(max(lit, 0.0001), 2.4) * 0.16;
                float glint = uNumMotion * invM * 2.2;
                float edgeSpec = rim * (0.09 + 0.56 * pow(max(lit, 0.0001), 1.45) + 0.28 * pow(max(away, 0.0001), 2.0) + glint * (0.18 + 0.45 * lit));

                glassCol += vec3(0.96, 0.99, 0.98) * (innerSheen + edgeSpec);
                float crest = smoothstep(0.032, 0.006, abs(depth - 0.032)) * (0.08 + 0.34 * lit);
                glassCol += mix(vec3(1.0), uCorona, 0.32) * crest * 0.38;

                vec3 col = mix(bg, glassCol, mask * uNumAlpha);
                gl_FragColor = vec4(toSrgbDither(col, t), 1.0);
            }
        """
    }
}

// endregion

// region Typograph Classic — Full-Screen 1:1 Poster Didone Dial (Real Font)

enum class TypographPalette(
    val id: String,
    val dial: Int,
    val numeral: Int,
) {
    Abyss("abyss", dial = 0x0E4761, numeral = 0xE8DFCE),
    Noir("noir", dial = 0x090B0E, numeral = 0xF0ECE2),
    Forest("forest", dial = 0x13392C, numeral = 0xE8DFCE),
    Burgundy("burgundy", dial = 0x4C1522, numeral = 0xEDDFCC);

    companion object {
        val IDS = entries.map { it.id }
        fun of(pref: String) = entries.firstOrNull { it.id == pref } ?: Abyss
    }
}

/**
 * Full-screen 1:1 Apple Watch Typograph (Classic) screensaver: deep abyss-blue full-screen dial
 * with massive interlocking warm cream Bodoni Moda poster Didone `12, 9, 6, 3`, black-outlined
 * cream baton hands, and sweeping Apple Watch Red seconds hand.
 */
@Composable
fun TypographSaver(color: String, skips: Flow<Int>, showCaption: Boolean = true, onColorChange: (String) -> Unit) {
    val context = LocalContext.current
    val strings = LocalStrings.current
    val reduced = remember(context) { Motion.isReducedMotion(context) }
    val typeface = remember(context) { AppFonts.typographTypeface(context) }
    val minuteNow by rememberMinute()
    val secNow = rememberWatchMillis(stepMs = 33L)
    val dialAnim = remember { Animatable(0f) }
    val numAnim = remember { Animatable(0f) }
    val handsAnim = remember { Animatable(0f) }
    val secAnim = remember { Animatable(0f) }
    LaunchedEffect(Unit) {
        if (reduced) {
            coroutineScope {
                launch { dialAnim.animateTo(1f, tween(180, easing = Motion.StrongEaseOut)) }
                launch { numAnim.animateTo(1f, tween(180, easing = Motion.StrongEaseOut)) }
                launch { handsAnim.animateTo(1f, tween(180, easing = Motion.StrongEaseOut)) }
                launch { secAnim.animateTo(1f, tween(180, easing = Motion.StrongEaseOut)) }
            }
        } else {
            coroutineScope {
                launch { dialAnim.animateTo(1f, tween(240, easing = Motion.StrongEaseOut)) }
                launch {
                    delay(30L)
                    numAnim.animateTo(1f, tween(320, easing = Motion.StrongEaseOut))
                }
                launch {
                    delay(75L)
                    handsAnim.animateTo(1f, tween(340, easing = Motion.StrongEaseOut))
                }
                launch {
                    delay(120L)
                    secAnim.animateTo(1f, tween(260, easing = Motion.StrongEaseOut))
                }
            }
        }
    }
    var paletteIndex by remember { mutableIntStateOf(TypographPalette.of(color).ordinal) }
    var caption by remember { mutableStateOf<String?>(null) }
    var changes by remember { mutableIntStateOf(0) }
    LaunchedEffect(color) { paletteIndex = TypographPalette.of(color).ordinal }
    val palette = TypographPalette.entries[paletteIndex]
    val dialColor by animateColorAsState(Color(0xFF000000.toInt() or palette.dial), tween(420, easing = Motion.StrongEaseOut), label = "typoDial")
    val numColor by animateColorAsState(Color(0xFF000000.toInt() or palette.numeral), tween(420, easing = Motion.StrongEaseOut), label = "typoNum")
    val cal = remember { Calendar.getInstance() }

    LaunchedEffect(skips) {
        skips.collect { step ->
            val next = (paletteIndex + step).mod(TypographPalette.entries.size)
            paletteIndex = next
            onColorChange(TypographPalette.entries[next].id)
            changes++
        }
    }
    LaunchedEffect(changes) {
        if (changes == 0) return@LaunchedEffect
        caption = strings.typographPalettes[palette.id] ?: palette.id
        delay(3_500)
        caption = null
    }

    val dialW = 388.dp
    val dialH = 454.dp
    val pivotFracY = 0.50f

    Box(
        Modifier
            .fillMaxSize()
            .background(Color.Black)
            .drawBehind { if (dialAnim.value > 0.002f) drawRect(dialColor.copy(alpha = dialAnim.value)) },
        contentAlignment = Alignment.Center,
    ) {
        Box(Modifier.size(dialW, dialH)) {
            // 1) Crisp solid cream poster Didone numerals without offscreen buffer flush.
            Spacer(
                Modifier
                    .matchParentSize()
                    .graphicsLayer {
                        compositingStrategy = CompositingStrategy.ModulateAlpha
                        val p = numAnim.value
                        alpha = p
                        if (!reduced) {
                            val s = 0.95f + 0.05f * p
                            scaleX = s
                            scaleY = s
                            translationY = (1f - p) * 10.dp.toPx()
                        }
                    }
                    .drawWithCache {
                        val pieces = typographDialNumerals(Rect(0f, 0f, size.width, size.height), typeface)
                        onDrawBehind {
                            for (piece in pieces) drawPath(piece.path, numColor)
                        }
                    },
            )
            // 2) Authentic opaque cream baton hands with crisp black outline & thin black neck.
            Canvas(
                Modifier
                    .matchParentSize()
                    .graphicsLayer {
                        val p = handsAnim.value
                        alpha = if (reduced) p else (p * 1.5f).coerceIn(0f, 1f)
                        if (!reduced) {
                            val s = 0.94f + 0.06f * p
                            scaleX = s
                            scaleY = s
                        }
                        compositingStrategy = CompositingStrategy.ModulateAlpha
                    },
            ) {
                cal.timeInMillis = minuteNow
                val minute = cal.get(Calendar.MINUTE)
                val hour = cal.get(Calendar.HOUR)
                val pivot = Offset(size.width * 0.5f, size.height * pivotFracY)
                val border = 2.0.dp.toPx()
                val sweep = if (reduced) 0f else 1f - handsAnim.value
                drawTypographBaton(
                    pivot = pivot,
                    degrees = (hour + minute / 60f) * 30f - 12f * sweep,
                    tip = size.width * 0.41f,
                    width = size.width * 0.046f,
                    border = border,
                    fillColor = numColor,
                    outlineColor = Color(0xFF0A0E12),
                )
                drawTypographBaton(
                    pivot = pivot,
                    degrees = minute * 6f - 22f * sweep,
                    tip = size.width * 0.63f,
                    width = size.width * 0.038f,
                    border = border,
                    fillColor = numColor,
                    outlineColor = Color(0xFF0A0E12),
                )
            }
            // 3) Sweeping Apple Watch Red seconds hand isolated in damageBounds.
            TypographSecondsHand(
                dialW,
                dialH,
                pivotFracY,
                secondWidth = 1.8.dp,
                secNow = secNow,
                tipFactor = 0.68f,
                enter = { secAnim.value },
                reducedMotion = reduced,
            )
        }
        if (showCaption) ColorwayCaption(caption)
    }
}

// endregion

// region Nike Digital — Full-Screen 1:1 Stacked Futura Oblique (Real Font)

enum class NikePalette(val id: String, val color: Int) {
    White("white", 0xEEEEEE),
    Volt("volt", 0xD6FF00),
    Crimson("crimson", 0xFF4E2A),
    Glacier("glacier", 0x6ED4FF);

    companion object {
        val IDS = entries.map { it.id }
        fun of(pref: String) = entries.firstOrNull { it.id == pref } ?: White
    }
}

/**
 * Full-screen 1:1 Apple Watch Nike Digital screensaver: pure black canvas with massive
 * right-aligned, tightly stacked Futura Condensed ExtraBold Oblique `HH` / `mm` (0 fps at rest,
 * gentle per-minute anti-burn-in drift matching [StandBySaver]).
 */
@Composable
fun NikeSaver(color: String, skips: Flow<Int>, showCaption: Boolean = true, onColorChange: (String) -> Unit) {
    val context = LocalContext.current
    val strings = LocalStrings.current
    val reduced = remember(context) { Motion.isReducedMotion(context) }
    val typeface = remember(context) { AppFonts.nikeTypeface(context) }
    val now by rememberMinute()
    val (hours, minutes) = remember(now) { splitTimeDigits(DateFormat.is24HourFormat(context), now) }
    val minute = now / 60_000
    val dx by animateFloatAsState((sin(minute * 1.7) * 8).toFloat(), tween(4000), label = "nikeDx")
    val dy by animateFloatAsState((sin(minute * 2.3 + 1) * 6).toFloat(), tween(4000), label = "nikeDy")
    val topAnim = remember { Animatable(0f) }
    val botAnim = remember { Animatable(0f) }
    LaunchedEffect(Unit) {
        if (reduced) {
            coroutineScope {
                launch { topAnim.animateTo(1f, tween(180, easing = Motion.StrongEaseOut)) }
                launch { botAnim.animateTo(1f, tween(180, easing = Motion.StrongEaseOut)) }
            }
        } else {
            coroutineScope {
                launch { topAnim.animateTo(1f, tween(280, easing = Motion.StrongEaseOut)) }
                launch {
                    delay(55L)
                    botAnim.animateTo(1f, tween(280, easing = Motion.StrongEaseOut))
                }
            }
        }
    }

    var paletteIndex by remember { mutableIntStateOf(NikePalette.of(color).ordinal) }
    var caption by remember { mutableStateOf<String?>(null) }
    var changes by remember { mutableIntStateOf(0) }
    LaunchedEffect(color) { paletteIndex = NikePalette.of(color).ordinal }
    val palette = NikePalette.entries[paletteIndex]
    val digitColor by animateColorAsState(Color(0xFF000000.toInt() or palette.color), tween(420, easing = Motion.StrongEaseOut), label = "nikeColor")

    LaunchedEffect(skips) {
        skips.collect { step ->
            val next = (paletteIndex + step).mod(NikePalette.entries.size)
            paletteIndex = next
            onColorChange(NikePalette.entries[next].id)
            changes++
        }
    }
    LaunchedEffect(changes) {
        if (changes == 0) return@LaunchedEffect
        caption = strings.nikePalettes[palette.id] ?: palette.id
        delay(3_500)
        caption = null
    }

    val digitH = 184.dp
    val vGap = 11.dp
    val blockW = 296.dp
    val blockH = digitH * 2 + vGap

    Box(Modifier.fillMaxSize().background(Color.Black), contentAlignment = Alignment.Center) {
        Box(Modifier.offset(dx.dp, dy.dp).size(blockW, blockH)) {
            Spacer(
                Modifier
                    .matchParentSize()
                    .graphicsLayer {
                        compositingStrategy = CompositingStrategy.ModulateAlpha
                        val p = topAnim.value
                        alpha = p
                        if (!reduced) {
                            val s = 0.95f + 0.05f * p
                            scaleX = s
                            scaleY = s
                            translationX = -(1f - p) * 8.dp.toPx()
                            translationY = (1f - p) * 6.dp.toPx()
                        }
                    }
                    .drawWithCache {
                        val top = nikeTimePieces(
                            hours = hours,
                            minutes = minutes,
                            typeface = typeface,
                            digitHeightPx = digitH.toPx(),
                            vGapPx = vGap.toPx(),
                            blockWidthPx = blockW.toPx(),
                            originX = 0f,
                            originY = 0f,
                            rightAlign = true,
                        ).getOrNull(0)
                        onDrawBehind {
                            if (top != null) drawPath(top.path, digitColor)
                        }
                    },
            )
            Spacer(
                Modifier
                    .matchParentSize()
                    .graphicsLayer {
                        compositingStrategy = CompositingStrategy.ModulateAlpha
                        val p = botAnim.value
                        alpha = p
                        if (!reduced) {
                            val s = 0.96f + 0.04f * p
                            scaleX = s
                            scaleY = s
                            translationX = -(1f - p) * 5.dp.toPx()
                            translationY = (1f - p) * 4.dp.toPx()
                        }
                    }
                    .drawWithCache {
                        val bot = nikeTimePieces(
                            hours = hours,
                            minutes = minutes,
                            typeface = typeface,
                            digitHeightPx = digitH.toPx(),
                            vGapPx = vGap.toPx(),
                            blockWidthPx = blockW.toPx(),
                            originX = 0f,
                            originY = 0f,
                            rightAlign = true,
                        ).getOrNull(1)
                        onDrawBehind {
                            if (bot != null) drawPath(bot.path, digitColor)
                        }
                    },
            )
        }
        if (showCaption) ColorwayCaption(caption)
    }
}

// endregion
