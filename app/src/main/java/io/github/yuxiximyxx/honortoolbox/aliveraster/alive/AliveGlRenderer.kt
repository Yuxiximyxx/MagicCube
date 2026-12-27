package io.github.yuxiximyxx.honortoolbox.aliveraster.alive

import android.graphics.Bitmap
import android.opengl.EGL14
import android.opengl.EGLConfig
import android.opengl.EGLContext
import android.opengl.EGLDisplay
import android.opengl.EGLExt
import android.opengl.EGLSurface
import android.opengl.GLES30
import android.opengl.GLUtils
import android.util.Log
import android.view.Surface
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * 纯 Kotlin + OpenGL ES 3.0 自研 Alive + 光栅 + 自绘时钟一体化 GPU 渲染器（100% 原创 MIT 着色器，零外部资产）。
 *
 * 性能优化亮点（120Hz 零卡顿）：
 * 1. Dual-Kawase 模糊 FBO 缓存：仅在底图/槽位/混合权重或模糊半径变化时重算 2-Pass FBO；
 *    在 AOD ↔ 锁屏 ↔ 桌面 120Hz 过渡动画全程 0 次额外 FBO 渲染，单 Pass 稳锁满帧；
 * 2. 7 套纯数学程序化 SDF 息屏/开屏样式：
 *    0=启航(圆形透镜), 1=留光(倾角相框), 2=星月(弯月星芒),
 *    3=轻启(柔幕轻展), 4=山脉(层峦光幕), 5=银河(星河斜带), 6=柔光(全屏息屏)；
 * 3. 自绘 Alive 时钟纹理同 Pass 帧级联动合成：随 AOD ↔ 锁屏 ↔ 桌面 120Hz 同步缩放、上浮淡出。
 */
class AliveGlRenderer {

    data class RenderInput(
        val slotIndexA: Int,
        val slotIndexB: Int,
        val mixAlpha: Float,
        val frame: AliveStateMachine.FrameParams,
        val maskStyle: Int,
        val focusX: Float,
        val focusY: Float,
        val apertureScale: Float,
        val aodBrightness: Float,
        val darkFollow: Boolean,
        val darkStrength: Float,
        val desktopBlur: Boolean,
        val desktopBlurRadius: Float,
        val clockEnabled: Boolean,
        val clockOffsetY: Float,
        val clockAspect: Float,
        val clockAlphaBoost: Float = 1f,
        val depthEnabled: Boolean = false,
        val depthParallaxStrength: Float = 0.58f,
        val depthBgBlurStrength: Float = 0.28f,
        val tiltNorm: Float = 0f,
        val slotFgEnabledA: Boolean = true,
        val slotFgEnabledB: Boolean = true,
        val accentR: Float = 0.86f,
        val accentG: Float = 0.92f,
        val accentB: Float = 1.00f,
    )

    private var eglDisplay: EGLDisplay = EGL14.EGL_NO_DISPLAY
    private var eglConfig: EGLConfig? = null
    private var eglContext: EGLContext = EGL14.EGL_NO_CONTEXT
    private var eglSurface: EGLSurface = EGL14.EGL_NO_SURFACE

    private var viewWidth: Int = 0
    private var viewHeight: Int = 0

    private var mainProgram: Int = 0
    private var blurProgram: Int = 0
    private var quadBuffer: FloatBuffer? = null

    // 主着色器 uniform 句柄
    private var uMainTexA = -1
    private var uMainTexB = -1
    private var uMainTexBlur = -1
    private var uMainTexClock = -1
    private var uMainMixAlpha = -1
    private var uMainViewAspect = -1
    private var uMainTexAspectA = -1
    private var uMainTexAspectB = -1
    private var uMainScale = -1
    private var uMainParallaxX = -1
    private var uMainAodAmount = -1
    private var uMainDesktopAmount = -1
    private var uMainAodBrightness = -1
    private var uMainMaskStyle = -1
    private var uMainFocus = -1
    private var uMainApertureScale = -1
    private var uMainTimeSec = -1
    private var uMainDarkAmount = -1
    private var uMainDesktopBlurMix = -1
    private var uMainHasTextures = -1
    private var uMainHasBlur = -1
    private var uMainClockEnabled = -1
    private var uMainClockOffsetY = -1
    private var uMainClockAspect = -1
    private var uMainClockAlpha = -1
    private var uMainTexFgA = -1
    private var uMainTexFgB = -1
    private var uMainTexFgAspectA = -1
    private var uMainTexFgAspectB = -1
    private var uMainDepthEnabled = -1
    private var uMainHasFgA = -1
    private var uMainHasFgB = -1
    private var uMainDepthParallax = -1
    private var uMainDepthBgBlur = -1
    private var uMainTiltNorm = -1
    private var uMainFgScale = -1
    private var uMainFocusPanWeight = -1
    private var uMainOpticalPulse = -1
    private var uMainAccentColor = -1

    // 模糊着色器 uniform 句柄
    private var uBlurTexA = -1
    private var uBlurTexB = -1
    private var uBlurMixAlpha = -1
    private var uBlurTexelSize = -1
    private var uBlurOffset = -1
    private var uBlurSingleSource = -1
    private var uBlurViewAspect = -1
    private var uBlurTexAspectA = -1
    private var uBlurTexAspectB = -1

    // 最多 4 槽位壁纸纹理 + 4 槽位修补背景纹理 + 4 槽位前景主体抠图纹理 + 1 张自绘时钟纹理
    private val slotTextures = IntArray(4) { 0 }
    private val slotAspects = FloatArray(4) { 9f / 19.5f }
    private val slotBgTextures = IntArray(4) { 0 }
    private val slotBgAspects = FloatArray(4) { 9f / 19.5f }
    private val slotBgReady = BooleanArray(4) { false }
    private val slotFgTextures = IntArray(4) { 0 }
    private val slotFgAspects = FloatArray(4) { 9f / 19.5f }
    private val slotFgReady = BooleanArray(4) { false }
    private var slotCount: Int = 0
    private var slotUploadVersion: Int = 0

    private var clockTexture: Int = 0
    private var hasClockTexture: Boolean = false

    // 四分之一分辨率 Ping-Pong Blur FBO + 缓存键（避免 120Hz 过渡帧重复跑模糊）
    private val blurFbos = IntArray(2) { 0 }
    private val blurTexs = IntArray(2) { 0 }
    private var blurW: Int = 0
    private var blurH: Int = 0
    private var cachedBlurKey: Long = Long.MIN_VALUE

    val isReady: Boolean
        get() = eglDisplay != EGL14.EGL_NO_DISPLAY &&
            eglContext != EGL14.EGL_NO_CONTEXT &&
            eglSurface != EGL14.EGL_NO_SURFACE &&
            mainProgram != 0

    fun init(surface: Surface, width: Int, height: Int): Boolean {
        releaseSurfaceOnly()
        viewWidth = max(1, width)
        viewHeight = max(1, height)

        if (eglDisplay == EGL14.EGL_NO_DISPLAY) {
            eglDisplay = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY)
            if (eglDisplay == EGL14.EGL_NO_DISPLAY) return false
            val version = IntArray(2)
            if (!EGL14.eglInitialize(eglDisplay, version, 0, version, 1)) return false

            val configAttribs3 = intArrayOf(
                EGL14.EGL_RED_SIZE, 8,
                EGL14.EGL_GREEN_SIZE, 8,
                EGL14.EGL_BLUE_SIZE, 8,
                EGL14.EGL_ALPHA_SIZE, 8,
                EGL14.EGL_RENDERABLE_TYPE, EGLExt.EGL_OPENGL_ES3_BIT_KHR,
                EGL14.EGL_SURFACE_TYPE, EGL14.EGL_WINDOW_BIT,
                EGL14.EGL_NONE,
            )
            val configAttribs2 = intArrayOf(
                EGL14.EGL_RED_SIZE, 8,
                EGL14.EGL_GREEN_SIZE, 8,
                EGL14.EGL_BLUE_SIZE, 8,
                EGL14.EGL_ALPHA_SIZE, 8,
                EGL14.EGL_RENDERABLE_TYPE, EGL14.EGL_OPENGL_ES2_BIT,
                EGL14.EGL_SURFACE_TYPE, EGL14.EGL_WINDOW_BIT,
                EGL14.EGL_NONE,
            )
            val configs = arrayOfNulls<EGLConfig>(1)
            val numConfigs = IntArray(1)
            val chosen = (EGL14.eglChooseConfig(eglDisplay, configAttribs3, 0, configs, 0, 1, numConfigs, 0) &&
                numConfigs[0] > 0 && configs[0] != null) ||
                (EGL14.eglChooseConfig(eglDisplay, configAttribs2, 0, configs, 0, 1, numConfigs, 0) &&
                    numConfigs[0] > 0 && configs[0] != null)
            if (!chosen) {
                Log.e(TAG, "eglChooseConfig failed: 0x${Integer.toHexString(EGL14.eglGetError())}")
                return false
            }
            eglConfig = configs[0]

            val ctx3 = intArrayOf(EGL14.EGL_CONTEXT_CLIENT_VERSION, 3, EGL14.EGL_NONE)
            eglContext = EGL14.eglCreateContext(eglDisplay, eglConfig, EGL14.EGL_NO_CONTEXT, ctx3, 0)
            if (eglContext == EGL14.EGL_NO_CONTEXT) {
                Log.e(TAG, "eglCreateContext(ES3) failed: 0x${Integer.toHexString(EGL14.eglGetError())}")
                return false
            }
        }

        val surfAttribs = intArrayOf(EGL14.EGL_NONE)
        eglSurface = EGL14.eglCreateWindowSurface(eglDisplay, eglConfig, surface, surfAttribs, 0)
        if (eglSurface == EGL14.EGL_NO_SURFACE) {
            Log.e(TAG, "eglCreateWindowSurface failed: 0x${Integer.toHexString(EGL14.eglGetError())}")
            return false
        }
        if (!EGL14.eglMakeCurrent(eglDisplay, eglSurface, eglSurface, eglContext)) {
            Log.e(TAG, "eglMakeCurrent failed: 0x${Integer.toHexString(EGL14.eglGetError())}")
            releaseSurfaceOnly()
            return false
        }

        if (mainProgram == 0) {
            if (!initShadersAndGeometry()) {
                Log.e(TAG, "initShadersAndGeometry failed")
                releaseSurfaceOnly()
                return false
            }
        }
        ensureBlurFbos(viewWidth, viewHeight)
        Log.i(TAG, "EGL/GLES3 ready (${viewWidth}x${viewHeight})")
        return true
    }

    fun resize(width: Int, height: Int) {
        viewWidth = max(1, width)
        viewHeight = max(1, height)
        if (isReady && EGL14.eglMakeCurrent(eglDisplay, eglSurface, eglSurface, eglContext)) {
            ensureBlurFbos(viewWidth, viewHeight)
        }
    }

    fun uploadSlots(bitmaps: List<Bitmap>) {
        if (!isReady) return
        if (!EGL14.eglMakeCurrent(eglDisplay, eglSurface, eglSurface, eglContext)) return

        val count = bitmaps.size.coerceAtMost(slotTextures.size)
        for (i in 0 until count) {
            val bmp = bitmaps[i]
            if (bmp.isRecycled || bmp.width <= 0 || bmp.height <= 0) continue
            if (slotTextures[i] == 0) {
                val ids = IntArray(1)
                GLES30.glGenTextures(1, ids, 0)
                slotTextures[i] = ids[0]
            }
            GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, slotTextures[i])
            GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MIN_FILTER, GLES30.GL_LINEAR)
            GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MAG_FILTER, GLES30.GL_LINEAR)
            GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_S, GLES30.GL_CLAMP_TO_EDGE)
            GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_T, GLES30.GL_CLAMP_TO_EDGE)
            GLUtils.texImage2D(GLES30.GL_TEXTURE_2D, 0, bmp, 0)
            slotAspects[i] = bmp.width.toFloat() / bmp.height.toFloat()
        }
        slotCount = count
        slotUploadVersion++
        cachedBlurKey = Long.MIN_VALUE
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, 0)
    }

    fun uploadForegroundSlots(bitmaps: List<Bitmap?>) {
        if (!isReady) return
        if (!EGL14.eglMakeCurrent(eglDisplay, eglSurface, eglSurface, eglContext)) return
        for (i in 0 until slotFgTextures.size) {
            val bmp = bitmaps.getOrNull(i)
            if (bmp == null || bmp.isRecycled || bmp.width <= 0 || bmp.height <= 0) {
                slotFgReady[i] = false
                continue
            }
            if (slotFgTextures[i] == 0) {
                val ids = IntArray(1)
                GLES30.glGenTextures(1, ids, 0)
                slotFgTextures[i] = ids[0]
            }
            GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, slotFgTextures[i])
            GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MIN_FILTER, GLES30.GL_LINEAR)
            GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MAG_FILTER, GLES30.GL_LINEAR)
            GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_S, GLES30.GL_CLAMP_TO_EDGE)
            GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_T, GLES30.GL_CLAMP_TO_EDGE)
            GLUtils.texImage2D(GLES30.GL_TEXTURE_2D, 0, bmp, 0)
            slotFgAspects[i] = bmp.width.toFloat() / bmp.height.toFloat()
            slotFgReady[i] = true
        }
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, 0)
    }

    fun uploadHealedBgSlots(bitmaps: List<Bitmap?>) {
        if (!isReady) return
        if (!EGL14.eglMakeCurrent(eglDisplay, eglSurface, eglSurface, eglContext)) return
        for (i in 0 until slotBgTextures.size) {
            val bmp = bitmaps.getOrNull(i)
            if (bmp == null || bmp.isRecycled || bmp.width <= 0 || bmp.height <= 0) {
                slotBgReady[i] = false
                continue
            }
            if (slotBgTextures[i] == 0) {
                val ids = IntArray(1)
                GLES30.glGenTextures(1, ids, 0)
                slotBgTextures[i] = ids[0]
            }
            GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, slotBgTextures[i])
            GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MIN_FILTER, GLES30.GL_LINEAR)
            GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MAG_FILTER, GLES30.GL_LINEAR)
            GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_S, GLES30.GL_CLAMP_TO_EDGE)
            GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_T, GLES30.GL_CLAMP_TO_EDGE)
            GLUtils.texImage2D(GLES30.GL_TEXTURE_2D, 0, bmp, 0)
            slotBgAspects[i] = bmp.width.toFloat() / bmp.height.toFloat()
            slotBgReady[i] = true
        }
        cachedBlurKey = Long.MIN_VALUE
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, 0)
    }

    fun uploadClockBitmap(bitmap: Bitmap?) {
        if (!isReady) return
        if (!EGL14.eglMakeCurrent(eglDisplay, eglSurface, eglSurface, eglContext)) return
        if (bitmap == null || bitmap.isRecycled) {
            hasClockTexture = false
            return
        }
        if (clockTexture == 0) {
            val ids = IntArray(1)
            GLES30.glGenTextures(1, ids, 0)
            clockTexture = ids[0]
        }
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, clockTexture)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MIN_FILTER, GLES30.GL_LINEAR)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MAG_FILTER, GLES30.GL_LINEAR)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_S, GLES30.GL_CLAMP_TO_EDGE)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_T, GLES30.GL_CLAMP_TO_EDGE)
        GLUtils.texImage2D(GLES30.GL_TEXTURE_2D, 0, bitmap, 0)
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, 0)
        hasClockTexture = true
    }

    fun render(input: RenderInput): Boolean {
        if (!isReady) return false
        if (!EGL14.eglMakeCurrent(eglDisplay, eglSurface, eglSurface, eglContext)) return false

        val hasTex = slotCount > 0 &&
            slotTextures[input.slotIndexA.coerceIn(0, slotCount - 1)] != 0 &&
            slotTextures[input.slotIndexB.coerceIn(0, slotCount - 1)] != 0

        val idxA = if (hasTex) input.slotIndexA.coerceIn(0, slotCount - 1) else 0
        val idxB = if (hasTex) input.slotIndexB.coerceIn(0, slotCount - 1) else 0
        val texA = if (hasTex) slotTextures[idxA] else 0
        val texB = if (hasTex) slotTextures[idxB] else 0

        val hasFgA = hasTex && input.depthEnabled && input.slotFgEnabledA && slotFgReady[idxA] && slotFgTextures[idxA] != 0
        val hasFgB = hasTex && input.depthEnabled && input.slotFgEnabledB && slotFgReady[idxB] && slotFgTextures[idxB] != 0
        val depthActive = hasTex && input.depthEnabled && (hasFgA || hasFgB)
        val lockWeight = ((1f - input.frame.aodAmount) * (1f - input.frame.desktopAmount)).coerceIn(0f, 1f)

        // 锁屏/三态景深激活时，底图自动切换为已无痕修补去主体的 slot_i.bg，
        // 彻底消除 3D 视差重影、破框 AOD 叠影与解锁 Dolly-Zoom 重影
        val depthLayerActive = depthActive && (input.frame.desktopAmount < 0.99f || input.frame.opticalPulse > 0.01f)
        val useHealedA = hasFgA && depthLayerActive && slotBgReady[idxA] && slotBgTextures[idxA] != 0
        val useHealedB = hasFgB && depthLayerActive && slotBgReady[idxB] && slotBgTextures[idxB] != 0
        val effTexA = if (useHealedA) slotBgTextures[idxA] else texA
        val effTexB = if (useHealedB) slotBgTextures[idxB] else texB

        val depthBgBlurMix = if (depthActive) {
            (input.depthBgBlurStrength.coerceIn(0f, 1f) * lockWeight).coerceIn(0f, 0.92f)
        } else 0f

        val desktopBlurMix = if (hasTex && input.desktopBlur) {
            (input.frame.desktopAmount * input.desktopBlurRadius.coerceIn(0.05f, 1.0f)).coerceIn(0f, 1f)
        } else 0f
        // AOD 光学柔焦拉清（Rack Focus）+ 桌面虚化 + 景深背景柔焦：全部复用同一份缓存 Dual-Kawase FBO
        val needAodSoftFocus = hasTex && input.frame.aodAmount > 0.01f
        val needBlur = hasTex && (desktopBlurMix > 0.008f || depthBgBlurMix > 0.008f || needAodSoftFocus)
        val effBlurRadius = when {
            desktopBlurMix > 0.008f -> input.desktopBlurRadius
            depthBgBlurMix > 0.008f -> (0.26f + input.depthBgBlurStrength * 0.56f).coerceIn(0.20f, 0.85f)
            else -> 0.52f
        }

        val viewAspect = viewWidth.toFloat() / max(1, viewHeight).toFloat()
        val texAspectA = if (useHealedA) slotBgAspects[idxA] else if (hasTex) slotAspects[idxA] else viewAspect
        val texAspectB = if (useHealedB) slotBgAspects[idxB] else if (hasTex) slotAspects[idxB] else viewAspect

        var hasValidBlur = false
        var blurTexToBind = effTexA
        if (needBlur && blurProgram != 0 && blurFbos[0] != 0 && blurFbos[1] != 0) {
            val mixBucket = (input.mixAlpha.coerceIn(0f, 1f) * 32f).roundToInt().toLong()
            val radBucket = (effBlurRadius.coerceIn(0.05f, 1f) * 20f).roundToInt().toLong()
            val healBits = ((if (useHealedA) 1L else 0L) shl 1) or (if (useHealedB) 1L else 0L)
            val key = (slotUploadVersion.toLong() shl 34) or
                (healBits shl 32) or
                (idxA.toLong() shl 24) or
                (idxB.toLong() shl 16) or
                (mixBucket shl 8) or
                radBucket
            if (key != cachedBlurKey) {
                renderKawaseBlur(effTexA, effTexB, input.mixAlpha, effBlurRadius, viewAspect, texAspectA, texAspectB)
                cachedBlurKey = key
            }
            blurTexToBind = blurTexs[1]
            hasValidBlur = true
        }

        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, 0)
        GLES30.glViewport(0, 0, viewWidth, viewHeight)
        GLES30.glUseProgram(mainProgram)

        GLES30.glActiveTexture(GLES30.GL_TEXTURE0)
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, effTexA)
        GLES30.glUniform1i(uMainTexA, 0)

        GLES30.glActiveTexture(GLES30.GL_TEXTURE1)
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, effTexB)
        GLES30.glUniform1i(uMainTexB, 1)

        GLES30.glActiveTexture(GLES30.GL_TEXTURE2)
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, blurTexToBind)
        GLES30.glUniform1i(uMainTexBlur, 2)

        GLES30.glActiveTexture(GLES30.GL_TEXTURE3)
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, if (hasClockTexture) clockTexture else 0)
        GLES30.glUniform1i(uMainTexClock, 3)

        GLES30.glActiveTexture(GLES30.GL_TEXTURE4)
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, if (hasFgA) slotFgTextures[idxA] else 0)
        GLES30.glUniform1i(uMainTexFgA, 4)

        GLES30.glActiveTexture(GLES30.GL_TEXTURE5)
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, if (hasFgB) slotFgTextures[idxB] else 0)
        GLES30.glUniform1i(uMainTexFgB, 5)

        val darkAmt = if (input.darkFollow) {
            (input.frame.darkFactor * input.darkStrength).coerceIn(0f, 0.70f)
        } else 0f

        GLES30.glUniform1i(uMainHasTextures, if (hasTex) 1 else 0)
        GLES30.glUniform1i(uMainHasBlur, if (hasValidBlur) 1 else 0)
        GLES30.glUniform1f(uMainMixAlpha, input.mixAlpha.coerceIn(0f, 1f))
        GLES30.glUniform1f(uMainViewAspect, viewAspect)
        GLES30.glUniform1f(uMainTexAspectA, texAspectA)
        GLES30.glUniform1f(uMainTexAspectB, texAspectB)
        GLES30.glUniform1f(uMainScale, input.frame.scale)
        GLES30.glUniform1f(uMainParallaxX, input.frame.parallaxX)
        GLES30.glUniform1f(uMainAodAmount, input.frame.aodAmount.coerceIn(0f, 1f))
        GLES30.glUniform1f(uMainDesktopAmount, input.frame.desktopAmount.coerceIn(0f, 1f))
        GLES30.glUniform1f(uMainAodBrightness, input.aodBrightness.coerceIn(0.08f, 0.55f))
        GLES30.glUniform1i(uMainMaskStyle, input.maskStyle.coerceIn(0, 6))
        GLES30.glUniform2f(uMainFocus, input.focusX.coerceIn(0.15f, 0.85f), input.focusY.coerceIn(0.22f, 0.82f))
        GLES30.glUniform1f(uMainApertureScale, input.apertureScale.coerceIn(0.65f, 1.45f))
        GLES30.glUniform1f(uMainTimeSec, input.frame.timeSec)
        GLES30.glUniform1f(uMainDarkAmount, darkAmt)
        GLES30.glUniform1f(uMainDesktopBlurMix, desktopBlurMix)

        val clockOn = input.clockEnabled && hasClockTexture && input.clockAlphaBoost > 0.01f
        GLES30.glUniform1i(uMainClockEnabled, if (clockOn) 1 else 0)
        GLES30.glUniform1f(uMainClockOffsetY, input.clockOffsetY.coerceIn(0.08f, 0.46f))
        GLES30.glUniform1f(uMainClockAspect, input.clockAspect.coerceIn(0.8f, 2.5f))
        GLES30.glUniform1f(uMainClockAlpha, input.clockAlphaBoost.coerceIn(0f, 1f))
        GLES30.glUniform1i(uMainDepthEnabled, if (depthActive) 1 else 0)
        GLES30.glUniform1i(uMainHasFgA, if (hasFgA) 1 else 0)
        GLES30.glUniform1i(uMainHasFgB, if (hasFgB) 1 else 0)
        GLES30.glUniform1f(uMainTexFgAspectA, if (hasFgA) slotFgAspects[idxA] else texAspectA)
        GLES30.glUniform1f(uMainTexFgAspectB, if (hasFgB) slotFgAspects[idxB] else texAspectB)
        GLES30.glUniform1f(uMainDepthParallax, input.depthParallaxStrength.coerceIn(0f, 1f))
        GLES30.glUniform1f(uMainDepthBgBlur, depthBgBlurMix)
        GLES30.glUniform1f(uMainTiltNorm, input.tiltNorm.coerceIn(-1f, 1f))
        GLES30.glUniform1f(uMainFgScale, input.frame.fgScale)
        GLES30.glUniform1f(uMainFocusPanWeight, input.frame.focusPanWeight.coerceIn(0f, 1f))
        GLES30.glUniform1f(uMainOpticalPulse, input.frame.opticalPulse.coerceIn(0f, 1f))
        GLES30.glUniform3f(
            uMainAccentColor,
            input.accentR.coerceIn(0.25f, 1f),
            input.accentG.coerceIn(0.25f, 1f),
            input.accentB.coerceIn(0.25f, 1f),
        )

        drawFullScreenQuad()
        return EGL14.eglSwapBuffers(eglDisplay, eglSurface)
    }

    private fun renderKawaseBlur(
        texA: Int,
        texB: Int,
        mixAlpha: Float,
        radiusNorm: Float,
        viewAspect: Float,
        texAspectA: Float,
        texAspectB: Float,
    ) {
        GLES30.glUseProgram(blurProgram)
        GLES30.glViewport(0, 0, blurW, blurH)
        val texelX = 1f / blurW.toFloat()
        val texelY = 1f / blurH.toFloat()
        val step1 = 1.2f + radiusNorm * 2.4f
        val step2 = 2.4f + radiusNorm * 4.2f

        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, blurFbos[0])
        GLES30.glActiveTexture(GLES30.GL_TEXTURE0)
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, texA)
        GLES30.glUniform1i(uBlurTexA, 0)
        GLES30.glActiveTexture(GLES30.GL_TEXTURE1)
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, texB)
        GLES30.glUniform1i(uBlurTexB, 1)
        GLES30.glUniform1f(uBlurMixAlpha, mixAlpha)
        GLES30.glUniform2f(uBlurTexelSize, texelX, texelY)
        GLES30.glUniform1f(uBlurOffset, step1)
        GLES30.glUniform1i(uBlurSingleSource, 0)
        GLES30.glUniform1f(uBlurViewAspect, viewAspect)
        GLES30.glUniform1f(uBlurTexAspectA, texAspectA)
        GLES30.glUniform1f(uBlurTexAspectB, texAspectB)
        drawFullScreenQuad()

        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, blurFbos[1])
        GLES30.glActiveTexture(GLES30.GL_TEXTURE0)
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, blurTexs[0])
        GLES30.glUniform1i(uBlurTexA, 0)
        GLES30.glUniform1f(uBlurOffset, step2)
        GLES30.glUniform1i(uBlurSingleSource, 1)
        drawFullScreenQuad()
    }

    private fun drawFullScreenQuad() {
        val buf = quadBuffer ?: return
        buf.position(0)
        GLES30.glEnableVertexAttribArray(0)
        GLES30.glVertexAttribPointer(0, 2, GLES30.GL_FLOAT, false, 16, buf)
        buf.position(2)
        GLES30.glEnableVertexAttribArray(1)
        GLES30.glVertexAttribPointer(1, 2, GLES30.GL_FLOAT, false, 16, buf)
        GLES30.glDrawArrays(GLES30.GL_TRIANGLE_STRIP, 0, 4)
        GLES30.glDisableVertexAttribArray(0)
        GLES30.glDisableVertexAttribArray(1)
    }

    private fun initShadersAndGeometry(): Boolean {
        val verts = floatArrayOf(
            -1f, -1f, 0f, 1f,
            1f, -1f, 1f, 1f,
            -1f, 1f, 0f, 0f,
            1f, 1f, 1f, 0f,
        )
        quadBuffer = ByteBuffer.allocateDirect(verts.size * 4)
            .order(ByteOrder.nativeOrder())
            .asFloatBuffer()
            .apply { put(verts); position(0) }

        mainProgram = linkProgram(VERTEX_SHADER, MAIN_FRAGMENT_SHADER)
        blurProgram = linkProgram(VERTEX_SHADER, KAWASE_FRAGMENT_SHADER)
        if (mainProgram == 0) return false

        uMainTexA = GLES30.glGetUniformLocation(mainProgram, "uTexA")
        uMainTexB = GLES30.glGetUniformLocation(mainProgram, "uTexB")
        uMainTexBlur = GLES30.glGetUniformLocation(mainProgram, "uTexBlur")
        uMainTexClock = GLES30.glGetUniformLocation(mainProgram, "uTexClock")
        uMainMixAlpha = GLES30.glGetUniformLocation(mainProgram, "uMixAlpha")
        uMainViewAspect = GLES30.glGetUniformLocation(mainProgram, "uViewAspect")
        uMainTexAspectA = GLES30.glGetUniformLocation(mainProgram, "uTexAspectA")
        uMainTexAspectB = GLES30.glGetUniformLocation(mainProgram, "uTexAspectB")
        uMainScale = GLES30.glGetUniformLocation(mainProgram, "uScale")
        uMainParallaxX = GLES30.glGetUniformLocation(mainProgram, "uParallaxX")
        uMainAodAmount = GLES30.glGetUniformLocation(mainProgram, "uAodAmount")
        uMainDesktopAmount = GLES30.glGetUniformLocation(mainProgram, "uDesktopAmount")
        uMainAodBrightness = GLES30.glGetUniformLocation(mainProgram, "uAodBrightness")
        uMainMaskStyle = GLES30.glGetUniformLocation(mainProgram, "uMaskStyle")
        uMainFocus = GLES30.glGetUniformLocation(mainProgram, "uFocus")
        uMainApertureScale = GLES30.glGetUniformLocation(mainProgram, "uApertureScale")
        uMainTimeSec = GLES30.glGetUniformLocation(mainProgram, "uTimeSec")
        uMainDarkAmount = GLES30.glGetUniformLocation(mainProgram, "uDarkAmount")
        uMainDesktopBlurMix = GLES30.glGetUniformLocation(mainProgram, "uDesktopBlurMix")
        uMainHasTextures = GLES30.glGetUniformLocation(mainProgram, "uHasTextures")
        uMainHasBlur = GLES30.glGetUniformLocation(mainProgram, "uHasBlur")
        uMainClockEnabled = GLES30.glGetUniformLocation(mainProgram, "uClockEnabled")
        uMainClockOffsetY = GLES30.glGetUniformLocation(mainProgram, "uClockOffsetY")
        uMainClockAspect = GLES30.glGetUniformLocation(mainProgram, "uClockAspect")
        uMainClockAlpha = GLES30.glGetUniformLocation(mainProgram, "uClockAlpha")
        uMainTexFgA = GLES30.glGetUniformLocation(mainProgram, "uTexFgA")
        uMainTexFgB = GLES30.glGetUniformLocation(mainProgram, "uTexFgB")
        uMainTexFgAspectA = GLES30.glGetUniformLocation(mainProgram, "uTexFgAspectA")
        uMainTexFgAspectB = GLES30.glGetUniformLocation(mainProgram, "uTexFgAspectB")
        uMainDepthEnabled = GLES30.glGetUniformLocation(mainProgram, "uDepthEnabled")
        uMainHasFgA = GLES30.glGetUniformLocation(mainProgram, "uHasFgA")
        uMainHasFgB = GLES30.glGetUniformLocation(mainProgram, "uHasFgB")
        uMainDepthParallax = GLES30.glGetUniformLocation(mainProgram, "uDepthParallax")
        uMainDepthBgBlur = GLES30.glGetUniformLocation(mainProgram, "uDepthBgBlur")
        uMainTiltNorm = GLES30.glGetUniformLocation(mainProgram, "uTiltNorm")
        uMainFgScale = GLES30.glGetUniformLocation(mainProgram, "uFgScale")
        uMainFocusPanWeight = GLES30.glGetUniformLocation(mainProgram, "uFocusPanWeight")
        uMainOpticalPulse = GLES30.glGetUniformLocation(mainProgram, "uOpticalPulse")
        uMainAccentColor = GLES30.glGetUniformLocation(mainProgram, "uAccentColor")

        if (blurProgram != 0) {
            uBlurTexA = GLES30.glGetUniformLocation(blurProgram, "uTexA")
            uBlurTexB = GLES30.glGetUniformLocation(blurProgram, "uTexB")
            uBlurMixAlpha = GLES30.glGetUniformLocation(blurProgram, "uMixAlpha")
            uBlurTexelSize = GLES30.glGetUniformLocation(blurProgram, "uTexelSize")
            uBlurOffset = GLES30.glGetUniformLocation(blurProgram, "uOffset")
            uBlurSingleSource = GLES30.glGetUniformLocation(blurProgram, "uSingleSource")
            uBlurViewAspect = GLES30.glGetUniformLocation(blurProgram, "uViewAspect")
            uBlurTexAspectA = GLES30.glGetUniformLocation(blurProgram, "uTexAspectA")
            uBlurTexAspectB = GLES30.glGetUniformLocation(blurProgram, "uTexAspectB")
        }
        return true
    }

    private fun ensureBlurFbos(w: Int, h: Int) {
        val targetW = (w / 4).coerceAtLeast(64)
        val targetH = (h / 4).coerceAtLeast(64)
        if (targetW == blurW && targetH == blurH && blurFbos[0] != 0) return
        deleteBlurFbos()
        blurW = targetW
        blurH = targetH
        cachedBlurKey = Long.MIN_VALUE

        GLES30.glGenFramebuffers(2, blurFbos, 0)
        GLES30.glGenTextures(2, blurTexs, 0)
        for (i in 0..1) {
            GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, blurTexs[i])
            GLES30.glTexImage2D(
                GLES30.GL_TEXTURE_2D, 0, GLES30.GL_RGBA, blurW, blurH, 0,
                GLES30.GL_RGBA, GLES30.GL_UNSIGNED_BYTE, null,
            )
            GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MIN_FILTER, GLES30.GL_LINEAR)
            GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MAG_FILTER, GLES30.GL_LINEAR)
            GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_S, GLES30.GL_CLAMP_TO_EDGE)
            GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_T, GLES30.GL_CLAMP_TO_EDGE)
            GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, blurFbos[i])
            GLES30.glFramebufferTexture2D(
                GLES30.GL_FRAMEBUFFER, GLES30.GL_COLOR_ATTACHMENT0,
                GLES30.GL_TEXTURE_2D, blurTexs[i], 0,
            )
        }
        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, 0)
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, 0)
    }

    private fun deleteBlurFbos() {
        if (blurFbos[0] != 0 || blurFbos[1] != 0) {
            GLES30.glDeleteFramebuffers(2, blurFbos, 0)
            blurFbos[0] = 0; blurFbos[1] = 0
        }
        if (blurTexs[0] != 0 || blurTexs[1] != 0) {
            GLES30.glDeleteTextures(2, blurTexs, 0)
            blurTexs[0] = 0; blurTexs[1] = 0
        }
        cachedBlurKey = Long.MIN_VALUE
    }

    fun releaseSurfaceOnly() {
        if (eglDisplay != EGL14.EGL_NO_DISPLAY && eglSurface != EGL14.EGL_NO_SURFACE) {
            EGL14.eglMakeCurrent(eglDisplay, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_CONTEXT)
            EGL14.eglDestroySurface(eglDisplay, eglSurface)
        }
        eglSurface = EGL14.EGL_NO_SURFACE
    }

    fun release() {
        if (eglDisplay != EGL14.EGL_NO_DISPLAY && eglContext != EGL14.EGL_NO_CONTEXT) {
            if (eglSurface != EGL14.EGL_NO_SURFACE) {
                EGL14.eglMakeCurrent(eglDisplay, eglSurface, eglSurface, eglContext)
            }
            deleteBlurFbos()
            for (i in slotTextures.indices) {
                if (slotTextures[i] != 0) {
                    GLES30.glDeleteTextures(1, slotTextures, i)
                    slotTextures[i] = 0
                }
            }
            for (i in slotFgTextures.indices) {
                if (slotFgTextures[i] != 0) {
                    GLES30.glDeleteTextures(1, slotFgTextures, i)
                    slotFgTextures[i] = 0
                }
                slotFgReady[i] = false
            }
            for (i in slotBgTextures.indices) {
                if (slotBgTextures[i] != 0) {
                    GLES30.glDeleteTextures(1, slotBgTextures, i)
                    slotBgTextures[i] = 0
                }
                slotBgReady[i] = false
            }
            if (clockTexture != 0) {
                val ids = intArrayOf(clockTexture)
                GLES30.glDeleteTextures(1, ids, 0)
                clockTexture = 0
                hasClockTexture = false
            }
            if (mainProgram != 0) {
                GLES30.glDeleteProgram(mainProgram)
                mainProgram = 0
            }
            if (blurProgram != 0) {
                GLES30.glDeleteProgram(blurProgram)
                blurProgram = 0
            }
        }
        releaseSurfaceOnly()
        if (eglDisplay != EGL14.EGL_NO_DISPLAY) {
            if (eglContext != EGL14.EGL_NO_CONTEXT) {
                EGL14.eglDestroyContext(eglDisplay, eglContext)
                eglContext = EGL14.EGL_NO_CONTEXT
            }
            EGL14.eglTerminate(eglDisplay)
            eglDisplay = EGL14.EGL_NO_DISPLAY
        }
        slotCount = 0
    }

    private fun linkProgram(vertSrc: String, fragSrc: String): Int {
        val vs = compileShader(GLES30.GL_VERTEX_SHADER, vertSrc)
        if (vs == 0) return 0
        val fs = compileShader(GLES30.GL_FRAGMENT_SHADER, fragSrc)
        if (fs == 0) {
            GLES30.glDeleteShader(vs)
            return 0
        }
        val prog = GLES30.glCreateProgram()
        GLES30.glAttachShader(prog, vs)
        GLES30.glAttachShader(prog, fs)
        GLES30.glLinkProgram(prog)
        GLES30.glDeleteShader(vs)
        GLES30.glDeleteShader(fs)
        val status = IntArray(1)
        GLES30.glGetProgramiv(prog, GLES30.GL_LINK_STATUS, status, 0)
        if (status[0] == 0) {
            Log.e(TAG, "Program link error: ${GLES30.glGetProgramInfoLog(prog)}")
            GLES30.glDeleteProgram(prog)
            return 0
        }
        return prog
    }

    private fun compileShader(type: Int, src: String): Int {
        val shader = GLES30.glCreateShader(type)
        GLES30.glShaderSource(shader, src)
        GLES30.glCompileShader(shader)
        val status = IntArray(1)
        GLES30.glGetShaderiv(shader, GLES30.GL_COMPILE_STATUS, status, 0)
        if (status[0] == 0) {
            Log.e(TAG, "Shader compile error ($type): ${GLES30.glGetShaderInfoLog(shader)}")
            GLES30.glDeleteShader(shader)
            return 0
        }
        return shader
    }

    companion object {
        private const val TAG = "AliveGlRenderer"

        private const val VERTEX_SHADER = """#version 300 es
layout(location = 0) in vec2 aPos;
layout(location = 1) in vec2 aUv;
out vec2 vUv;
void main() {
    vUv = aUv;
    gl_Position = vec4(aPos, 0.0, 1.0);
}
"""

        // 100% 原创 Dual-Kawase 5-Tap 柔化着色器
        private const val KAWASE_FRAGMENT_SHADER = """#version 300 es
precision mediump float;
in vec2 vUv;
out vec4 fragColor;

uniform sampler2D uTexA;
uniform sampler2D uTexB;
uniform float uMixAlpha;
uniform vec2 uTexelSize;
uniform float uOffset;
uniform int uSingleSource;
uniform float uViewAspect;
uniform float uTexAspectA;
uniform float uTexAspectB;

vec2 cropBlurUv(vec2 uv, float texAspect, float viewAspect) {
    vec2 outUv = uv;
    if (texAspect > viewAspect) {
        float ratio = viewAspect / max(texAspect, 0.001);
        outUv.x = (uv.x - 0.5) * ratio + 0.5;
    } else {
        float ratio = texAspect / max(viewAspect, 0.001);
        outUv.y = (uv.y - 0.5) * ratio + 0.5;
    }
    return clamp(outUv, vec2(0.002), vec2(0.998));
}

vec3 sampleSrc(vec2 uv) {
    vec2 c = clamp(uv, vec2(0.002), vec2(0.998));
    if (uSingleSource == 1) {
        return texture(uTexA, c).rgb;
    }
    vec3 ca = texture(uTexA, cropBlurUv(c, uTexAspectA, uViewAspect)).rgb;
    if (uMixAlpha <= 0.002) return ca;
    vec3 cb = texture(uTexB, cropBlurUv(c, uTexAspectB, uViewAspect)).rgb;
    return mix(ca, cb, uMixAlpha);
}

void main() {
    vec2 d = uTexelSize * uOffset;
    vec3 sum = sampleSrc(vUv) * 4.0;
    sum += sampleSrc(vUv + vec2(-d.x, -d.y));
    sum += sampleSrc(vUv + vec2( d.x, -d.y));
    sum += sampleSrc(vUv + vec2(-d.x,  d.y));
    sum += sampleSrc(vUv + vec2( d.x,  d.y));
    fragColor = vec4(sum / 8.0, 1.0);
}
"""

        // 100% 原创 MIT 旗舰级 Alive 电影感三态一镜到底 + 主体破框 AOD + 3D Dolly-Zoom 单 Pass 合成着色器
        private const val MAIN_FRAGMENT_SHADER = """#version 300 es
precision highp float;
in vec2 vUv;
out vec4 fragColor;

uniform sampler2D uTexA;
uniform sampler2D uTexB;
uniform sampler2D uTexBlur;
uniform sampler2D uTexClock;
uniform sampler2D uTexFgA;
uniform sampler2D uTexFgB;
uniform float uMixAlpha;
uniform float uViewAspect;
uniform float uTexAspectA;
uniform float uTexAspectB;
uniform float uTexFgAspectA;
uniform float uTexFgAspectB;
uniform float uScale;
uniform float uFgScale;
uniform float uFocusPanWeight;
uniform float uOpticalPulse;
uniform vec3 uAccentColor;
uniform float uParallaxX;
uniform float uAodAmount;
uniform float uDesktopAmount;
uniform float uAodBrightness;
uniform int uMaskStyle;
uniform vec2 uFocus;
uniform float uApertureScale;
uniform float uTimeSec;
uniform float uDarkAmount;
uniform float uDesktopBlurMix;
uniform int uHasTextures;
uniform int uHasBlur;
uniform int uClockEnabled;
uniform float uClockOffsetY;
uniform float uClockAspect;
uniform float uClockAlpha;
uniform int uDepthEnabled;
uniform int uHasFgA;
uniform int uHasFgB;
uniform float uDepthParallax;
uniform float uDepthBgBlur;
uniform float uTiltNorm;

vec2 cropUv(vec2 uv, float texAspect, float viewAspect) {
    vec2 centered = uv - 0.5;
    if (texAspect > viewAspect) {
        centered.x *= (viewAspect / texAspect);
    } else {
        centered.y *= (texAspect / viewAspect);
    }
    return centered + 0.5;
}

vec2 rotateUvAroundFocus(vec2 uv, vec2 focus, float angleRad, float viewAspect) {
    vec2 p = uv - focus;
    p.x *= viewAspect;
    float c = cos(angleRad);
    float s = sin(angleRad);
    vec2 rp = vec2(c * p.x - s * p.y, s * p.x + c * p.y);
    rp.x /= max(viewAspect, 0.001);
    return rp + focus;
}

float sdRoundBox(vec2 p, vec2 b, float r) {
    vec2 q = abs(p) - b + vec2(r);
    return min(max(q.x, q.y), 0.0) + length(max(q, vec2(0.0))) - r;
}

vec3 applyDarkCurve(vec3 c, float darkAmt) {
    if (darkAmt <= 0.004) return c;
    float luma = dot(c, vec3(0.2126, 0.7152, 0.0722));
    float gain = 1.0 - darkAmt * (0.46 + 0.30 * luma);
    vec3 dimmed = pow(max(c, vec3(0.0001)), vec3(1.0 + darkAmt * 0.22)) * gain;
    float dimLuma = dot(dimmed, vec3(0.2126, 0.7152, 0.0722));
    return mix(vec3(dimLuma), dimmed, 1.0 + darkAmt * 0.14);
}

// 计算 6 套旗舰光圈/相框光学样式
// 返回 vec4(内部可见度 inside, 流光描边 rim, 光学柔焦权重 softBlur, 有符号距离 d)
vec4 computeApertureStyle(vec2 uv, float awake, int style) {
    vec2 p = uv - uFocus;
    p.x *= uViewAspect;
    float s = uApertureScale;
    float aod = 1.0 - awake;
    float burst = awake * awake * (3.0 - 2.0 * awake);
    float burstFast = 1.0 - (1.0 - awake) * (1.0 - awake) * (1.0 - awake);
    float wakeWave = sin(awake * 3.14159265);

    if (style == 0) {
        // 0: 启航 · 玻璃透镜（双环光学镜圈 + 旋转高光弧 + 唤醒虹膜爆发拉焦）
        float r0 = 0.215 * s;
        float r = mix(r0, 1.52, burst * 0.68 + awake * 0.32);
        float d = length(p) - r;
        float feather = mix(0.012, 0.14, awake);
        float inside = 1.0 - smoothstep(-feather, feather, d);

        float ang = atan(p.y, p.x);
        float specArc1 = 0.55 + 0.45 * cos(ang - uTimeSec * 0.75 + 0.6);
        float specArc2 = 0.65 + 0.35 * cos(ang * 2.0 + uTimeSec * 0.45);
        float outerRatio = d / mix(0.014, 0.075, awake);
        float innerRatio = (d + 0.014 * s) / 0.0055;
        float outerRim = exp(-(outerRatio * outerRatio)) * specArc1;
        float innerBezel = exp(-(innerRatio * innerRatio)) * specArc2 * aod * 0.55;
        float rim = (outerRim * 0.85 + innerBezel) * (0.55 * aod + 0.78 * wakeWave);
        float softBlur = aod * 0.26 + wakeWave * 0.10;
        return vec4(inside, rim, softBlur, d);
    } else if (style == 1) {
        // 1: 留光 · 立体拍立得玻璃相框（画面随相框同步旋正 + 双层玻璃边 + 对角流光）
        float tilt = -0.26 * (1.0 - burstFast);
        float c = cos(tilt);
        float sn = sin(tilt);
        vec2 rp = vec2(c * p.x - sn * p.y, sn * p.x + c * p.y);
        vec2 halfBox = mix(vec2(0.172, 0.235) * s, vec2(1.42, 1.42), burst);
        float corner = mix(0.030 * s, 0.0, awake);
        float dOuter = sdRoundBox(rp, halfBox, corner);
        float feather = mix(0.006, 0.095, awake);
        float inside = 1.0 - smoothstep(-feather, feather, dOuter);

        float rimRatio = dOuter / mix(0.009, 0.055, awake);
        float innerBox = sdRoundBox(rp, max(halfBox - vec2(0.015 * s), vec2(0.01)), max(corner - 0.009, 0.0));
        float innerRatio = innerBox / 0.005;
        float diagShimmer = 0.58 + 0.42 * sin((rp.x - rp.y) * 8.5 - uTimeSec * 1.15);
        float glassFrost = smoothstep(0.020 * s, 0.0, abs(dOuter + 0.007 * s)) * aod * 0.22;
        float rim = (exp(-(rimRatio * rimRatio)) * 0.82 + exp(-(innerRatio * innerRatio)) * 0.48 * aod + glassFrost) *
            diagShimmer * (0.62 * aod + 0.72 * wakeWave);
        float softBlur = aod * 0.20 + wakeWave * 0.08;
        return vec4(inside, rim, softBlur, dOuter);
    } else if (style == 2) {
        // 2: 星月 · 弯月星芒（柔雾月牙光幕 + 双四芒星呼吸粒子 + 梦境拉焦）
        float rOuter = mix(0.235 * s, 1.54, burst);
        float dOuter = length(p) - rOuter;
        vec2 cutOffset = vec2(0.118, -0.078) * s * (1.0 + awake * 2.9);
        float rCut = 0.190 * s * (1.0 - smoothstep(0.0, 0.52, awake));
        float dCut = -(length(p - cutOffset) - rCut);
        float dCrescent = mix(max(dOuter, dCut), dOuter, smoothstep(0.10, 0.56, awake));
        float feather = mix(0.020, 0.16, awake);
        float inside = 1.0 - smoothstep(-feather, feather, dCrescent);

        // 主四芒星 + 伴星微光
        vec2 sp1 = p - vec2(0.080, -0.058) * s;
        float star1 = (exp(-abs(sp1.x) * 44.0 - abs(sp1.y) * 9.0) + exp(-abs(sp1.y) * 44.0 - abs(sp1.x) * 9.0) +
            exp(-dot(sp1, sp1) * 260.0) * 0.9) * (0.65 + 0.35 * sin(uTimeSec * 2.0));
        vec2 sp2 = p - vec2(0.155, -0.135) * s;
        float star2 = (exp(-abs(sp2.x) * 65.0 - abs(sp2.y) * 14.0) + exp(-abs(sp2.y) * 65.0 - abs(sp2.x) * 14.0)) *
            (0.55 + 0.45 * cos(uTimeSec * 2.4 + 1.2));
        float stars = (star1 * 0.65 + star2 * 0.42) * (0.62 * aod + 0.32 * wakeWave);

        float rimRatio = dCrescent / mix(0.022, 0.095, awake);
        float rim = exp(-(rimRatio * rimRatio)) * (0.58 * aod + 0.72 * wakeWave) + stars;
        float softBlur = aod * 0.42 + wakeWave * 0.14;
        return vec4(inside, rim, softBlur, dCrescent);
    } else if (style == 3) {
        // 3: 轻启 · 晨光柔幕（底部弧形柔光幕轻盈升腾铺满全屏）
        float arch = cos(clamp(p.x * 2.1, -1.57, 1.57)) * 0.088 * s * aod;
        float halfH = mix(0.175 * s, 1.38, burst);
        float d = abs(p.y + arch) - halfH;
        float feather = mix(0.050, 0.17, awake);
        float inside = 1.0 - smoothstep(-feather, feather, d);
        float rimRatio = d / mix(0.028, 0.085, awake);
        float rim = exp(-(rimRatio * rimRatio)) * (0.48 * aod + 0.68 * wakeWave);
        return vec4(inside, rim, aod * 0.28 + wakeWave * 0.10, d);
    } else if (style == 4) {
        // 4: 山脉 · 层峦光幕（双层视差山脊轮廓与晨雾开合）
        float x = p.x * 4.4;
        float ridge1 = sin(x + 0.6) * 0.046 + sin(x * 2.3 - 0.8) * 0.021;
        float ridge2 = cos(x * 1.4 - 1.1) * 0.039 + sin(x * 3.1) * 0.015;
        float gap = mix(0.160 * s, 1.38, burst);
        float dTop = -(p.y - (-gap + ridge1 * aod));
        float dBot = (p.y - (gap + ridge2 * aod));
        float d = max(dTop, dBot);
        float feather = mix(0.024, 0.14, awake);
        float inside = 1.0 - smoothstep(-feather, feather, d);
        float rimRatio = d / mix(0.020, 0.075, awake);
        float rim = exp(-(rimRatio * rimRatio)) * (0.58 * aod + 0.66 * wakeWave);
        return vec4(inside, rim, aod * 0.26 + wakeWave * 0.10, d);
    } else {
        // 5: 银河 · 星河斜带（流光斜带自焦点向全屏舒展 + 微光流动）
        vec2 rp = vec2(0.7071 * p.x - 0.7071 * p.y, 0.7071 * p.x + 0.7071 * p.y);
        float wave = sin(rp.x * 5.2 + uTimeSec * 0.9) * 0.032 * aod;
        float halfW = mix(0.140 * s, 1.48, burst);
        float d = abs(rp.y + wave) - halfW;
        float feather = mix(0.038, 0.16, awake);
        float inside = 1.0 - smoothstep(-feather, feather, d);
        float flow = 0.70 + 0.30 * sin(rp.x * 9.0 - uTimeSec * 1.4);
        float rimRatio = d / mix(0.026, 0.088, awake);
        float rim = exp(-(rimRatio * rimRatio)) * flow * (0.60 * aod + 0.72 * wakeWave);
        return vec4(inside, rim, aod * 0.30 + wakeWave * 0.12, d);
    }
}

void main() {
    float aodAmt = clamp(uAodAmount, 0.0, 1.0);
    float awake = 1.0 - aodAmt;
    float burstFast = 1.0 - aodAmt * aodAmt * aodAmt;
    float lockWeight = clamp(awake * (1.0 - uDesktopAmount), 0.0, 1.0);
    float depthP = (uDepthEnabled == 1) ? (uDepthParallax * lockWeight) : 0.0;

    // 留光相框同步画面旋正：AOD 态照片本身随玻璃相框微倾 -15°，亮屏瞬间与相框一体旋正铺满全屏
    float frameImgTilt = (uMaskStyle == 1 && aodAmt > 0.002) ? (-0.26 * (1.0 - burstFast)) : 0.0;
    vec2 baseUv = (abs(frameImgTilt) > 0.001)
        ? rotateUvAroundFocus(vUv, uFocus, frameImgTilt, uViewAspect)
        : vUv;

    // 真实镜头焦点推拉：AOD 态镜头聚焦于 uFocus，亮屏/解锁丝滑拉回全屏中心 (0.5, 0.5)
    vec2 camPivot = mix(vec2(0.5), uFocus, clamp(uFocusPanWeight, 0.0, 1.0) * 0.68);
    float safeOverscan = 1.0 + abs(uParallaxX) * 0.055 + depthP * 0.052;
    float effBgScale = max(0.85, uScale) * safeOverscan;
    float effFgScale = max(0.85, uFgScale) * safeOverscan;

    vec2 bgMotionUv = (baseUv - camPivot) / effBgScale + camPivot;
    bgMotionUv.x += uParallaxX * 0.024;
    vec2 bgUv = clamp(bgMotionUv + vec2(-uTiltNorm * 0.020 * depthP, 0.0), vec2(0.001), vec2(0.999));

    vec3 sharpBg;
    vec3 blurBg;
    if (uHasTextures == 1) {
        vec2 uvA = cropUv(bgUv, uTexAspectA, uViewAspect);
        vec3 colA = texture(uTexA, uvA).rgb;
        sharpBg = colA;
        if (uMixAlpha > 0.002) {
            vec2 uvB = cropUv(bgUv, uTexAspectB, uViewAspect);
            vec3 colB = texture(uTexB, uvB).rgb;
            sharpBg = mix(colA, colB, uMixAlpha);
        }
        blurBg = (uHasBlur == 1) ? texture(uTexBlur, bgUv).rgb : sharpBg;
    } else {
        vec3 c1 = vec3(0.11, 0.24, 0.58);
        vec3 c2 = vec3(0.04, 0.65, 0.88);
        vec3 c3 = vec3(0.92, 0.30, 0.60);
        float diag = clamp(bgUv.x * 0.55 + bgUv.y * 0.65, 0.0, 1.0);
        sharpBg = mix(mix(c1, c2, smoothstep(0.0, 0.6, diag)), c3, smoothstep(0.45, 1.0, diag));
        float glow = exp(-dot(bgUv - vec2(0.5, 0.38), bgUv - vec2(0.5, 0.38)) * 5.0);
        sharpBg += vec3(0.18, 0.22, 0.30) * glow;
        blurBg = sharpBg;
    }

    // 桌面景深柔化 + 锁屏背景浅景深虚化（复用缓存 Dual-Kawase FBO，120Hz 零额外渲染开销）
    float combinedBgBlur = max(uDesktopBlurMix, uDepthBgBlur);
    vec3 bgCol = (combinedBgBlur > 0.005) ? mix(sharpBg, blurBg, combinedBgBlur) : sharpBg;
    bgCol = applyDarkCurve(bgCol, uDarkAmount);
    vec3 blurDark = applyDarkCurve(blurBg, uDarkAmount);

    // 采样前景主体层（用于：1. AOD 主体破框而出；2. 锁屏 3D 视差；3. 解锁 3D Dolly-Zoom 破屏而出）
    vec4 fgLayer = vec4(0.0);
    bool hasFgLayer = (uDepthEnabled == 1 && uHasTextures == 1 && (uHasFgA == 1 || uHasFgB == 1) &&
        (uDesktopAmount < 0.99 || uOpticalPulse > 0.01));
    if (hasFgLayer) {
        vec2 fgMotionUv = (baseUv - camPivot) / effFgScale + camPivot;
        fgMotionUv.x += uParallaxX * 0.032;
        fgMotionUv += vec2(uTiltNorm * 0.032 * depthP, -abs(uTiltNorm) * 0.006 * depthP);
        if (fgMotionUv.x >= 0.0 && fgMotionUv.x <= 1.0 && fgMotionUv.y >= 0.0 && fgMotionUv.y <= 1.0) {
            vec4 fgA = (uHasFgA == 1) ? texture(uTexFgA, cropUv(fgMotionUv, uTexFgAspectA, uViewAspect)) : vec4(0.0);
            vec4 fgB = (uHasFgB == 1) ? texture(uTexFgB, cropUv(fgMotionUv, uTexFgAspectB, uViewAspect)) : vec4(0.0);
            fgLayer = (uMixAlpha > 0.002) ? mix(fgA, fgB, uMixAlpha) : fgA;
            if (fgLayer.a > 0.004 && uDarkAmount > 0.004) {
                vec3 unpremul = fgLayer.rgb / max(fgLayer.a, 0.001);
                fgLayer.rgb = applyDarkCurve(unpremul, uDarkAmount) * fgLayer.a;
            }
        }
    }

    // 壁纸自适应氛围流光色（将壁纸主色调提亮为高级光学镜圈/柔光晕色）
    vec3 ambientTint = mix(vec3(0.92, 0.96, 1.0), uAccentColor, 0.58);

    vec3 col;
    if (aodAmt > 0.002) {
        if (uMaskStyle == 6) {
            // 6: 柔光 · 全屏息屏（保留全屏柔和构图 + 焦点柔焦拉清 + OLED 暗角）
            vec3 merged = hasFgLayer ? (bgCol * (1.0 - clamp(fgLayer.a, 0.0, 1.0)) + fgLayer.rgb) : bgCol;
            vec3 softMerged = mix(merged, blurDark, aodAmt * 0.30);
            vec2 vp = (vUv - uFocus) * vec2(uViewAspect, 1.0);
            float vig = 1.0 - smoothstep(0.18, 0.92, length(vp));
            float aodGain = uAodBrightness * (0.52 + 0.48 * vig);
            float luma = dot(softMerged, vec3(0.2126, 0.7152, 0.0722));
            vec3 aodCol = mix(vec3(luma), softMerged, 0.85) * aodGain;
            col = mix(aodCol, merged, smoothstep(0.0, 1.0, awake));
        } else {
            vec4 ap = computeApertureStyle(vUv, awake, uMaskStyle);
            float inside = ap.x;
            float rim = ap.y;
            float softBlur = ap.z;
            float signedD = ap.w;

            // Layer 1: 光圈/相框内的背景层（带光学柔焦拉清 Rack Focus + 护屏亮度曲线）
            vec3 portalBg = mix(bgCol, blurDark, clamp(softBlur, 0.0, 0.75));
            float bgGain = mix(clamp(uAodBrightness * 2.25 + 0.22, 0.38, 0.90), 1.0, awake);
            portalBg *= bgGain;

            // 壁纸自适应外围氛围柔光晕（贴近镜圈外的极柔和 OLED 环境光晕，非硬黑切边）
            float outerGlow = exp(-max(signedD, 0.0) * 15.0) * (1.0 - inside) * (0.16 * aodAmt + 0.14 * sin(awake * 3.14159265));
            vec3 frameLayer = portalBg * inside + ambientTint * (rim * 0.44 + outerGlow);

            // Layer 2: 若存在景深前景主体，执行「主体破框而出」——主体悬浮于发光镜框之前并微越出边框！
            if (hasFgLayer) {
                // 允许前景在镜框外延 0.13 范围内优雅破框而出（远离边框处柔和渐隐防孤立亮斑）
                float popOutMask = 1.0 - smoothstep(-0.015, 0.135, signedD);
                float fgVis = mix(popOutMask, 1.0, smoothstep(0.15, 0.75, awake));
                float fgGain = mix(clamp(uAodBrightness * 2.60 + 0.32, 0.50, 0.96), 1.0, awake);
                float fa = clamp(fgLayer.a * fgVis, 0.0, 1.0);
                // 破框处投下极微弱的立体阴影在镜圈上，瞬间拉出 3D 前后层次
                float shadowBehind = clamp(fgLayer.a * (1.0 - inside * 0.3) * aodAmt * 0.35, 0.0, 0.45);
                frameLayer *= (1.0 - shadowBehind);
                col = frameLayer * (1.0 - fa) + (fgLayer.rgb * fgVis * fgGain);
            } else {
                col = frameLayer;
            }
        }
    } else {
        // 亮屏态（锁屏 & 解锁 3D Dolly-Zoom 破屏 & 桌面）
        if (hasFgLayer) {
            // 桌面彻底落定后前景无缝融入全景底图，解锁中段保留完整 3D 差速破屏层次
            float fgAlpha = clamp(fgLayer.a, 0.0, 1.0);
            col = bgCol * (1.0 - fgAlpha) + fgLayer.rgb;
        } else {
            col = bgCol;
        }
    }

    // 亮屏展开 / 解锁破屏瞬间的柔和光学呼吸提亮（极克制，增强丝滑通透感）
    if (uOpticalPulse > 0.005) {
        vec2 dp = (vUv - camPivot) * vec2(uViewAspect, 1.0);
        float centerBloom = exp(-dot(dp, dp) * 2.4);
        col += ambientTint * centerBloom * uOpticalPulse * 0.055;
    }

    // === 自绘 Alive 魅族风时钟层（同 Pass 120Hz 帧级联动，自动随解锁上浮淡出） ===
    if (uClockEnabled == 1) {
        float deskFade = 1.0 - smoothstep(0.0, 0.70, uDesktopAmount);
        float vis = deskFade * uClockAlpha;
        if (vis > 0.004) {
            float cScale = mix(1.0, 0.94, aodAmt) * (1.0 + uDesktopAmount * 0.04);
            float boxW = 0.88 * cScale;
            float boxH = (boxW * uViewAspect) / uClockAspect;
            float topY = uClockOffsetY + aodAmt * 0.015 - uDesktopAmount * 0.032;
            vec2 cUv = vec2(
                (vUv.x - (0.5 - boxW * 0.5)) / boxW,
                (vUv.y - topY) / boxH
            );
            if (cUv.x >= 0.0 && cUv.x <= 1.0 && cUv.y >= 0.0 && cUv.y <= 1.0) {
                vec4 clk = texture(uTexClock, cUv);
                float aodClockDim = mix(1.0, 0.84, aodAmt);
                float a = clamp(clk.a * vis, 0.0, 1.0);
                col = col * (1.0 - a) + clk.rgb * (vis * aodClockDim);
            }
        }
    }

    fragColor = vec4(clamp(col, 0.0, 1.0), 1.0);
}
"""
    }
}
