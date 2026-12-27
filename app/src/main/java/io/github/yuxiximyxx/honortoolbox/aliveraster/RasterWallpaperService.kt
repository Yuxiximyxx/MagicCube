package io.github.yuxiximyxx.honortoolbox.aliveraster

import android.app.KeyguardManager
import android.app.WallpaperColors
import android.content.BroadcastReceiver
import android.content.ComponentCallbacks2
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.Shader
import android.os.BatteryManager
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.os.Looper
import android.os.Message
import android.os.Messenger
import android.os.PowerManager
import android.os.Process
import android.service.wallpaper.WallpaperService
import android.util.Log
import android.view.Choreographer
import android.view.Surface
import android.view.SurfaceHolder
import io.github.yuxiximyxx.honortoolbox.aliveraster.alive.AliveClockRenderer
import io.github.yuxiximyxx.honortoolbox.aliveraster.alive.AliveGlRenderer
import io.github.yuxiximyxx.honortoolbox.aliveraster.alive.AliveStateMachine
import java.io.File
import java.util.concurrent.CopyOnWriteArraySet
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.roundToInt

/**
 * 一期光栅 + 二期 Alive 一体化动态壁纸渲染服务（v0.4.0）：
 *
 * - 统一 OpenGL ES 3.0 GPU 管线（AliveGlRenderer，纯 Kotlin 原创 MIT 着色器，零外部资产）：
 *   1. 支持 1–4 张照片：单图即享完整 Alive 三态一镜到底；2–4 张叠加锁屏手持轻摇光栅交叉淡化；
 *   2. 三态一镜到底（AOD ↔ 锁屏 ↔ 桌面）：聚焦缩放、4 套纯数学程序化开屏光影遮罩、
 *      OLED 全屏息屏柔暗暗角、深色模式感知压暗曲线、桌面滑屏视差 + 应用打开微缩放、
 *      可选 2-Pass GPU Dual-Kawase 桌面景深柔化；
 *   3. 严格按需 Vsync 停帧：过渡动画与倾角静止后立即停止 Choreographer 回调（0% GPU/CPU）；
 *   4. 锁屏末态延续到桌面、AOD 与密码输入界面（毫秒级广播直推 SystemUI）。
 */
class RasterWallpaperService : WallpaperService() {

    companion object {
        const val ACTION_SYSUI_STATE = "io.github.yuxiximyxx.honortoolbox.aliveraster.ACTION_SYSUI_STATE"
        const val ACTION_POWER_FEEDFORWARD = "io.github.yuxiximyxx.honortoolbox.aliveraster.ACTION_POWER_FEEDFORWARD"
        const val ACTION_CONFIG_CHANGED = "io.github.yuxiximyxx.honortoolbox.aliveraster.ACTION_CONFIG_CHANGED"
        const val ACTION_ACTIVE_SLOT_CHANGED = "io.github.yuxiximyxx.honortoolbox.aliveraster.ACTION_ACTIVE_SLOT_CHANGED"

        const val EXTRA_POWER_EVENT = "power_event"
        const val EXTRA_WAKEFULNESS = "wakefulness"
        const val EXTRA_PREV_WAKEFULNESS = "prev_wakefulness"

        const val EXTRA_STATE = "state"
        const val EXTRA_DOZING = "dozing"
        const val EXTRA_DOZE_AMT = "doze_amt"
        const val EXTRA_DOZE_TARGET = "doze_target"
        const val EXTRA_MUSIC_KEYGUARD = "music_kg"
        const val EXTRA_OBSTRUCTED = "obstructed"
        const val EXTRA_INTERACTIVE = "interactive"
        const val EXTRA_TURNING_OFF = "turning_off"
        const val EXTRA_TS = "ts"
        const val EXTRA_DEPTH_MESSENGER = "depth_messenger"

        /** SystemUI 景深前景实时同步消息（零 Bundle 分配，120Hz 直通） */
        const val MSG_DEPTH_FRAME = 1001
        const val MSG_DEPTH_HIDE = 1002

        const val EXTRA_SLOT_INDEX = "slot_index"
        const val EXTRA_SLOT_STAMP = "slot_stamp"
        const val EXTRA_BOTTOM_LUMA = "bottom_luma"
        const val EXTRA_TOP_LUMA = "top_luma"

        private const val PREF_STATE = "raster_wallpaper_state"
        private const val KEY_RESTING_INDEX = "resting_index"
    }

    private val activeEngines = CopyOnWriteArraySet<RasterEngine>()

    override fun onCreateEngine(): Engine = RasterEngine()

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        val isNight = (newConfig.uiMode and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES
        activeEngines.forEach { it.onNightModeChanged(isNight) }
    }

    inner class RasterEngine : Engine() {
        private val mainHandler = Handler(Looper.getMainLooper())
        private val ioExecutor = Executors.newSingleThreadExecutor { r ->
            Thread(r, "RasterWallpaper-IO").apply { isDaemon = true }
        }

        // 专用高优先级 GL 渲染线程与 Vsync 节拍器（THREAD_PRIORITY_DISPLAY 防解锁期掉帧）
        private val glThread = HandlerThread("AliveRaster-GL", Process.THREAD_PRIORITY_DISPLAY).apply { start() }
        private val glHandler = Handler(glThread.looper)
        private val glRenderer = AliveGlRenderer()
        private val aliveState = AliveStateMachine()
        private var glChoreographer: Choreographer? = null
        @Volatile private var glReady = false
        private var frameScheduled = false
        private var lastFrameNanos = 0L
        private var lastPostedScene: AliveStateMachine.Scene? = null
        private var highFpsRequested = false
        private val releaseHighFpsRunnable = Runnable { setSurfaceHighRefresh(false) }

        // 自绘时钟状态（仅每分钟/电量/配置变更时刷新离屏纹理，0% 常驻 CPU 开销）
        @Volatile private var batteryPct = 100
        @Volatile private var batteryCharging = false
        @Volatile private var lastClockMinuteKey = -1L
        private val clockAspect = 960f / 680f

        // Canvas 安全降级绘制工具（仅当极端情况 EGL 初始化失败时兜底）
        private val basePaint = Paint(Paint.FILTER_BITMAP_FLAG)
        private val topPaint = Paint(Paint.FILTER_BITMAP_FLAG)
        private val dstRect = Rect()
        private val srcRectA = Rect()
        private val srcRectB = Rect()

        @Volatile private var config: RasterConfig.Config = RasterConfig.Config()
        @Volatile private var slotBitmaps: List<Bitmap> = emptyList()
        @Volatile private var slotFgBitmaps: List<Bitmap?> = emptyList()
        @Volatile private var slotBgBitmaps: List<Bitmap?> = emptyList()
        @Volatile private var slotColors: List<WallpaperColors?> = emptyList()
        @Volatile private var slotAccentRgb: List<FloatArray> = emptyList()
        @Volatile private var slotBottomLumas: List<Float> = emptyList()
        @Volatile private var slotTopLumas: List<Float> = emptyList()
        @Volatile private var loadedStamps: List<Long> = emptyList()
        @Volatile private var loadedDepthStamps: List<Long> = emptyList()
        @Volatile private var loadingBitmaps: Boolean = false

        // SystemUI 景深前景实时直通 Messenger（<0.2ms 延迟，零 AMS 排队）
        @Volatile private var depthMessenger: Messenger? = null
        @Volatile private var currentTiltNorm: Float = 0f
        private var lastSentDepthArg1 = Int.MIN_VALUE
        private var lastSentDepthArg2 = Int.MIN_VALUE
        private var lastDepthVisibleSent = false

        @Volatile private var surfaceReady = false
        @Volatile private var engineVisible = false
        @Volatile private var surfaceW = 0
        @Volatile private var surfaceH = 0

        // SystemUI 桥接状态
        private var hasSysUiBridge = false
        private var bridgeState = -1
        private var bridgeDozing = false
        private var bridgeDozeAmt = 0f
        private var bridgeDozeTarget = 0f
        private var bridgeMusicKg = false
        private var bridgeObstructed = false
        private var bridgeInteractive = true
        private var bridgeTurningOff = false
        private var lastBridgeTs = 0L

        // 当前光栅进度与持久停靠槽位（保证锁屏 → 桌面 / AOD / 密码盘一致）
        @Volatile private var restingIndex = 0
        private var activeColorIndex = 0
        private var lastBroadcastSlotIndex = -1
        private var lastColorNotifyMs = 0L
        @Volatile private var currentProgress = 0f
        private var sensorRunning = false

        private val powerManager by lazy { getSystemService(Context.POWER_SERVICE) as? PowerManager }
        private val keyguardManager by lazy { getSystemService(Context.KEYGUARD_SERVICE) as? KeyguardManager }

        private val tiltEngine by lazy {
            TiltEngine(this@RasterWallpaperService) { angleDeg, progress ->
                mainHandler.post {
                    if (sensorRunning && surfaceReady && engineVisible) {
                        val cfg = config
                        if (slotBitmaps.size >= 2 && cfg.enabled) {
                            currentProgress = progress
                        }
                        val sens = cfg.sensitivityDeg.coerceIn(6f, 40f)
                        currentTiltNorm = (angleDeg / (sens * 1.15f)).coerceIn(-1f, 1f)
                        requestRenderFrame()
                        maybeSyncColorsForCurrentProgress(force = false)
                    }
                }
            }
        }

        private val screenOffReleaseRunnable = Runnable {
            if (!isInteractiveNow() && !engineVisible) {
                releaseBitmaps()
            }
        }

        private val frameCallback = Choreographer.FrameCallback { frameTimeNanos ->
            frameScheduled = false
            if (!surfaceReady) {
                setSurfaceHighRefresh(false)
                return@FrameCallback
            }

            // 首帧以 dt=0 建立精确 Vsync 基线，避免唤醒首帧跳变
            val dtSec = if (lastFrameNanos == 0L) 0f
            else ((frameTimeNanos - lastFrameNanos) / 1_000_000_000f).coerceIn(0.001f, 0.018f)
            lastFrameNanos = frameTimeNanos

            // 停止晃动后平滑将 3D 视差倾角回中至 0，避免锁屏静态偏移
            var tiltStillDecaying = false
            if (!sensorRunning && abs(currentTiltNorm) > 0.002f) {
                currentTiltNorm *= (1f - (dtSec * 10f).coerceIn(0f, 0.45f))
                if (abs(currentTiltNorm) <= 0.002f) currentTiltNorm = 0f
                else tiltStillDecaying = true
            }

            val cfg = config
            aliveState.speedMultiplier = cfg.aliveSpeed
            val stillMoving = (if (cfg.aliveEnabled) aliveState.step(dtSec) else false) || tiltStillDecaying
            renderCurrentFrameOnGlThread(cfg)

            if (stillMoving && surfaceReady) {
                scheduleNextGlFrame()
            } else {
                lastFrameNanos = 0L
                // 延迟 240ms 释放 120Hz，避免陀螺仪摇晃期间单帧抖动反复切帧率
                glHandler.removeCallbacks(releaseHighFpsRunnable)
                glHandler.postDelayed(releaseHighFpsRunnable, 240L)
            }
        }

        private val stateReceiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context?, intent: Intent?) {
                when (intent?.action) {
                    ACTION_POWER_FEEDFORWARD -> {
                        val ev = intent.getStringExtra(EXTRA_POWER_EVENT).orEmpty()
                        when (ev) {
                            "wake" -> {
                                bridgeInteractive = true
                                bridgeTurningOff = false
                                mainHandler.removeCallbacks(screenOffReleaseRunnable)
                                // 系统框架零延迟唤醒前馈：立即拉升 120Hz LTPO 并启动物理弹簧展开！
                                glHandler.post { setSurfaceHighRefresh(true) }
                                mainHandler.post {
                                    if (slotBitmaps.isEmpty() && config.slotCount > 0) {
                                        reloadConfigAndBitmaps(forceReload = false)
                                    }
                                    evaluateAliveScene()
                                    evaluateTiltGate()
                                }
                            }
                            "sleep" -> {
                                bridgeInteractive = false
                                bridgeTurningOff = true
                                mainHandler.post {
                                    stopSensor()
                                    settleToNearestPhoto()
                                    postAliveScene(AliveStateMachine.Scene.AOD)
                                }
                            }
                        }
                    }
                    ACTION_SYSUI_STATE -> {
                        hasSysUiBridge = true
                        bridgeState = intent.getIntExtra(EXTRA_STATE, -1)
                        bridgeDozing = intent.getBooleanExtra(EXTRA_DOZING, false)
                        bridgeDozeAmt = intent.getFloatExtra(EXTRA_DOZE_AMT, 0f)
                        bridgeDozeTarget = intent.getFloatExtra(EXTRA_DOZE_TARGET, 0f)
                        bridgeMusicKg = intent.getBooleanExtra(EXTRA_MUSIC_KEYGUARD, false)
                        bridgeObstructed = intent.getBooleanExtra(EXTRA_OBSTRUCTED, false)
                        bridgeInteractive = intent.getBooleanExtra(EXTRA_INTERACTIVE, true)
                        bridgeTurningOff = intent.getBooleanExtra(EXTRA_TURNING_OFF, false)
                        lastBridgeTs = intent.getLongExtra(EXTRA_TS, System.currentTimeMillis())
                        val incomingMessenger = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                            intent.getParcelableExtra(EXTRA_DEPTH_MESSENGER, Messenger::class.java)
                        } else {
                            @Suppress("DEPRECATION")
                            intent.getParcelableExtra(EXTRA_DEPTH_MESSENGER)
                        }
                        if (incomingMessenger != null) {
                            depthMessenger = incomingMessenger
                        }
                        mainHandler.post {
                            evaluateAliveScene()
                            evaluateTiltGate()
                        }
                    }
                    ACTION_CONFIG_CHANGED -> {
                        mainHandler.post {
                            reloadConfigAndBitmaps(forceReload = true)
                            refreshClockTextureAsync(force = true)
                            evaluateAliveScene()
                            evaluateTiltGate()
                        }
                    }
                    Intent.ACTION_TIME_TICK,
                    Intent.ACTION_TIME_CHANGED,
                    Intent.ACTION_TIMEZONE_CHANGED -> {
                        if (config.aliveClockEnabled) {
                            refreshClockTextureAsync(force = false)
                        }
                    }
                    Intent.ACTION_BATTERY_CHANGED -> {
                        val level = intent.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
                        val scale = intent.getIntExtra(BatteryManager.EXTRA_SCALE, 100).coerceAtLeast(1)
                        val status = intent.getIntExtra(BatteryManager.EXTRA_STATUS, -1)
                        val newPct = if (level >= 0) ((level * 100f) / scale).roundToInt().coerceIn(0, 100) else batteryPct
                        val newChg = status == BatteryManager.BATTERY_STATUS_CHARGING ||
                            status == BatteryManager.BATTERY_STATUS_FULL
                        if (newPct != batteryPct || newChg != batteryCharging) {
                            batteryPct = newPct
                            batteryCharging = newChg
                            if (config.aliveClockEnabled) {
                                refreshClockTextureAsync(force = true)
                            }
                        }
                    }
                    Intent.ACTION_SCREEN_OFF -> {
                        bridgeInteractive = false
                        bridgeTurningOff = true
                        mainHandler.post {
                            stopSensor()
                            settleToNearestPhoto()
                            postAliveScene(AliveStateMachine.Scene.AOD)
                            mainHandler.removeCallbacks(screenOffReleaseRunnable)
                            mainHandler.postDelayed(screenOffReleaseRunnable, 60_000L)
                        }
                    }
                    Intent.ACTION_SCREEN_ON -> {
                        bridgeInteractive = true
                        bridgeTurningOff = false
                        mainHandler.removeCallbacks(screenOffReleaseRunnable)
                        mainHandler.post {
                            // 唤醒热路径零磁盘/JSON IO：仅当长时间息屏释放了图集才重载
                            if (slotBitmaps.isEmpty() && config.slotCount > 0) {
                                reloadConfigAndBitmaps(forceReload = false)
                            }
                            if (config.aliveClockEnabled) {
                                refreshClockTextureAsync(force = false)
                            }
                            evaluateAliveScene()
                            evaluateTiltGate()
                        }
                    }
                    Intent.ACTION_USER_PRESENT -> {
                        bridgeState = 0
                        bridgeMusicKg = false
                        bridgeDozing = false
                        bridgeDozeTarget = 0f
                        mainHandler.post {
                            stopSensor()
                            settleToNearestPhoto()
                            postAliveScene(AliveStateMachine.Scene.DESKTOP)
                        }
                    }
                }
            }
        }

        override fun onCreate(surfaceHolder: SurfaceHolder) {
            super.onCreate(surfaceHolder)
            activeEngines.add(this)
            setOffsetNotificationsEnabled(true)

            restingIndex = getSharedPreferences(PREF_STATE, Context.MODE_PRIVATE)
                .getInt(KEY_RESTING_INDEX, 0).coerceIn(0, RasterConfig.MAX_SLOTS - 1)
            activeColorIndex = restingIndex

            val initialDark = isNightModeNow()
            val initialScene = when {
                isPreview -> AliveStateMachine.Scene.LOCKSCREEN
                !isInteractiveNow() -> AliveStateMachine.Scene.AOD
                runCatching { keyguardManager?.isKeyguardLocked == true }.getOrDefault(false) -> AliveStateMachine.Scene.LOCKSCREEN
                else -> AliveStateMachine.Scene.DESKTOP
            }
            glHandler.post {
                glChoreographer = runCatching { Choreographer.getInstance() }.getOrNull()
                aliveState.snapTo(initialScene, initialDark)
            }

            val filter = IntentFilter().apply {
                addAction(ACTION_POWER_FEEDFORWARD)
                addAction(ACTION_SYSUI_STATE)
                addAction(ACTION_CONFIG_CHANGED)
                addAction(Intent.ACTION_SCREEN_OFF)
                addAction(Intent.ACTION_SCREEN_ON)
                addAction(Intent.ACTION_USER_PRESENT)
                addAction(Intent.ACTION_TIME_TICK)
                addAction(Intent.ACTION_TIME_CHANGED)
                addAction(Intent.ACTION_TIMEZONE_CHANGED)
                addAction(Intent.ACTION_BATTERY_CHANGED)
            }
            registerReceiver(stateReceiver, filter, Context.RECEIVER_EXPORTED)
            reloadConfigAndBitmaps(forceReload = true)
            refreshClockTextureAsync(force = true)
        }

        override fun onDestroy() {
            super.onDestroy()
            activeEngines.remove(this)
            mainHandler.removeCallbacksAndMessages(null)
            stopSensor()
            runCatching { unregisterReceiver(stateReceiver) }

            val latch = CountDownLatch(1)
            glHandler.post {
                cancelGlFrame()
                glReady = false
                glRenderer.release()
                latch.countDown()
            }
            runCatching { latch.await(400, TimeUnit.MILLISECONDS) }
            glThread.quitSafely()

            releaseBitmaps()
            ioExecutor.shutdownNow()
        }

        override fun onSurfaceCreated(holder: SurfaceHolder) {
            super.onSurfaceCreated(holder)
            surfaceReady = true
            val frame = holder.surfaceFrame
            surfaceW = frame.width().coerceAtLeast(1)
            surfaceH = frame.height().coerceAtLeast(1)
            dstRect.set(0, 0, surfaceW, surfaceH)

            val surf = holder.surface
            val w = surfaceW
            val h = surfaceH
            val currentList = slotBitmaps
            val currentFgList = slotFgBitmaps
            val currentBgList = slotBgBitmaps
            glHandler.post {
                glReady = glRenderer.init(surf, w, h)
                Log.i("AliveRasterSvc", "onSurfaceCreated preview=$isPreview size=${w}x${h} glReady=$glReady slots=${currentList.size}")
                if (glReady && currentList.isNotEmpty()) {
                    glRenderer.uploadSlots(currentList)
                    glRenderer.uploadForegroundSlots(currentFgList)
                    glRenderer.uploadHealedBgSlots(currentBgList)
                }
                // 立即渲染首帧，避免 LiveWallpaperPreview 等待引擎首帧超时/卡加载圈
                renderCurrentFrameOnGlThread(config)
                scheduleNextGlFrame()
            }
            if (slotBitmaps.isEmpty()) {
                reloadConfigAndBitmaps(forceReload = false)
            }
            if (config.aliveClockEnabled) {
                refreshClockTextureAsync(force = true)
            }
        }

        override fun onSurfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) {
            super.onSurfaceChanged(holder, format, width, height)
            surfaceW = width.coerceAtLeast(1)
            surfaceH = height.coerceAtLeast(1)
            dstRect.set(0, 0, surfaceW, surfaceH)
            glHandler.post {
                if (glReady) {
                    glRenderer.resize(surfaceW, surfaceH)
                }
                scheduleNextGlFrame()
            }
        }

        override fun onSurfaceDestroyed(holder: SurfaceHolder) {
            super.onSurfaceDestroyed(holder)
            surfaceReady = false
            stopSensor()
            val latch = CountDownLatch(1)
            glHandler.post {
                cancelGlFrame()
                glReady = false
                glRenderer.releaseSurfaceOnly()
                latch.countDown()
            }
            runCatching { latch.await(300, TimeUnit.MILLISECONDS) }
        }

        override fun onVisibilityChanged(visible: Boolean) {
            super.onVisibilityChanged(visible)
            engineVisible = visible
            if (visible) {
                mainHandler.removeCallbacks(screenOffReleaseRunnable)
                if (slotBitmaps.isEmpty() && config.slotCount > 0) {
                    reloadConfigAndBitmaps(forceReload = false)
                }
                if (config.aliveClockEnabled) {
                    refreshClockTextureAsync(force = false)
                }
                evaluateAliveScene()
                requestRenderFrame()
                evaluateTiltGate()
            } else {
                stopSensor()
                setSurfaceHighRefresh(false)
            }
        }

        override fun onOffsetsChanged(
            xOffset: Float,
            yOffset: Float,
            xOffsetStep: Float,
            yOffsetStep: Float,
            xPixelOffset: Int,
            yPixelOffset: Int,
        ) {
            super.onOffsetsChanged(xOffset, yOffset, xOffsetStep, yOffsetStep, xPixelOffset, yPixelOffset)
            if (isPreview || !config.aliveEnabled || !config.aliveDesktopParallax) return
            glHandler.post {
                aliveState.setLauncherOffset(xOffset)
                scheduleNextGlFrame()
            }
        }

        override fun onZoomChanged(zoom: Float) {
            super.onZoomChanged(zoom)
            if (isPreview || !config.aliveEnabled || !config.aliveDesktopParallax) return
            glHandler.post {
                aliveState.setZoomOut(zoom)
                scheduleNextGlFrame()
            }
        }

        fun onNightModeChanged(isNight: Boolean) {
            glHandler.post {
                aliveState.setDarkMode(isNight)
                scheduleNextGlFrame()
            }
        }

        override fun onComputeColors(): WallpaperColors? {
            val list = slotColors
            if (list.isEmpty()) return null
            val idx = activeColorIndex.coerceIn(0, list.lastIndex)
            return list[idx] ?: list.firstOrNull { it != null }
        }

        private fun isNightModeNow(): Boolean =
            (resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES

        private fun isInteractiveNow(): Boolean =
            runCatching { powerManager?.isInteractive ?: bridgeInteractive }.getOrDefault(bridgeInteractive)

        private fun postAliveScene(scene: AliveStateMachine.Scene) {
            val isDark = isNightModeNow()
            glHandler.post {
                val sceneChanged = lastPostedScene != scene
                lastPostedScene = scene
                aliveState.speedMultiplier = config.aliveSpeed
                aliveState.setDarkMode(isDark)
                if (sceneChanged) {
                    aliveState.setScene(scene)
                }
                if (!aliveState.isSettled() || sceneChanged) {
                    scheduleNextGlFrame()
                }
            }
        }

        private fun setSurfaceHighRefresh(high: Boolean) {
            if (highFpsRequested == high) return
            highFpsRequested = high
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                runCatching {
                    val surf = surfaceHolder?.surface ?: return
                    if (!surf.isValid) return
                    if (high) {
                        // 强制唤醒荣耀 LTPO 立即升频至 120Hz（避免 DOZE→ON 期停留在 10/30Hz 掉帧）
                        surf.setFrameRate(
                            120f,
                            Surface.FRAME_RATE_COMPATIBILITY_FIXED_SOURCE,
                            Surface.CHANGE_FRAME_RATE_ALWAYS,
                        )
                    } else {
                        surf.setFrameRate(
                            0f,
                            Surface.FRAME_RATE_COMPATIBILITY_DEFAULT,
                            Surface.CHANGE_FRAME_RATE_ONLY_IF_SEAMLESS,
                        )
                    }
                }
            } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                runCatching {
                    val surf = surfaceHolder?.surface ?: return
                    if (!surf.isValid) return
                    val rate = if (high) 120f else 0f
                    surf.setFrameRate(
                        rate,
                        Surface.FRAME_RATE_COMPATIBILITY_DEFAULT,
                        Surface.CHANGE_FRAME_RATE_ONLY_IF_SEAMLESS,
                    )
                }
            }
        }

        private fun refreshClockTextureAsync(force: Boolean) {
            val cfg = config
            if (!cfg.aliveClockEnabled) {
                glHandler.post {
                    glRenderer.uploadClockBitmap(null)
                    scheduleNextGlFrame()
                }
                return
            }
            val now = System.currentTimeMillis()
            val minuteKey = now / 60_000L
            if (!force && minuteKey == lastClockMinuteKey) return
            lastClockMinuteKey = minuteKey
            val pct = batteryPct
            val chg = batteryCharging
            ioExecutor.execute {
                val bmp = runCatching {
                    AliveClockRenderer.renderClockBitmap(
                        widthPx = 960,
                        heightPx = 680,
                        config = cfg,
                        batteryPct = pct,
                        isCharging = chg,
                        nowMillis = now,
                    )
                }.getOrNull() ?: return@execute
                glHandler.post {
                    if (glReady) {
                        glRenderer.uploadClockBitmap(bmp)
                        scheduleNextGlFrame()
                    }
                    if (!bmp.isRecycled) bmp.recycle()
                }
            }
        }

        private fun evaluateAliveScene() {
            if (isPreview) {
                postAliveScene(AliveStateMachine.Scene.LOCKSCREEN)
                return
            }
            val interactive = isInteractiveNow()
            val bridgeFresh = hasSysUiBridge && (System.currentTimeMillis() - lastBridgeTs < 120_000L)
            val scene = when {
                !interactive || bridgeTurningOff -> AliveStateMachine.Scene.AOD
                bridgeFresh && (bridgeDozing || bridgeDozeTarget >= 0.5f || bridgeDozeAmt >= 0.5f) ->
                    AliveStateMachine.Scene.AOD
                bridgeFresh && bridgeState == 1 -> AliveStateMachine.Scene.LOCKSCREEN
                bridgeFresh && bridgeState == 0 -> AliveStateMachine.Scene.DESKTOP
                runCatching { keyguardManager?.isKeyguardLocked == true }.getOrDefault(false) ->
                    AliveStateMachine.Scene.LOCKSCREEN
                else -> AliveStateMachine.Scene.DESKTOP
            }
            postAliveScene(scene)
        }

        private fun requestRenderFrame() {
            glHandler.post { scheduleNextGlFrame() }
        }

        private fun scheduleNextGlFrame() {
            if (!surfaceReady || frameScheduled) return
            glHandler.removeCallbacks(releaseHighFpsRunnable)
            setSurfaceHighRefresh(true)
            val ch = glChoreographer
            if (ch != null) {
                frameScheduled = true
                ch.postFrameCallback(frameCallback)
            } else {
                // 极端兜底
                renderCurrentFrameOnGlThread(config)
            }
        }

        private fun cancelGlFrame() {
            glHandler.removeCallbacks(releaseHighFpsRunnable)
            if (frameScheduled) {
                glChoreographer?.removeFrameCallback(frameCallback)
                frameScheduled = false
            }
            lastFrameNanos = 0L
            setSurfaceHighRefresh(false)
        }

        private fun renderCurrentFrameOnGlThread(cfg: RasterConfig.Config) {
            if (!surfaceReady || surfaceW <= 0 || surfaceH <= 0) return
            val list = slotBitmaps
            val count = list.size
            val lowIdx: Int
            val highIdx: Int
            val smoothAlpha: Float
            if (count >= 2 && cfg.enabled) {
                val scaled = currentProgress.coerceIn(0f, 1f) * (count - 1).toFloat()
                lowIdx = floor(scaled).toInt().coerceIn(0, count - 2)
                highIdx = lowIdx + 1
                val rawT = (scaled - lowIdx).coerceIn(0f, 1f)
                smoothAlpha = rawT * rawT * (3f - 2f * rawT)
            } else {
                val idx = restingIndex.coerceIn(0, (count - 1).coerceAtLeast(0))
                lowIdx = idx
                highIdx = idx
                smoothAlpha = 0f
            }

            if (glReady && glRenderer.isReady) {
                val frame = aliveState.snapshot(
                    aliveEnabled = cfg.aliveEnabled,
                    desktopParallaxEnabled = cfg.aliveDesktopParallax,
                )
                val clockVisible = cfg.aliveClockEnabled && !bridgeMusicKg && !bridgeObstructed
                val fgEnA = cfg.depthSlotEnabled.getOrElse(lowIdx) { true }
                val fgEnB = cfg.depthSlotEnabled.getOrElse(highIdx) { true }
                val tiltN = if (cfg.depthEnabled) currentTiltNorm else 0f
                val accA = slotAccentRgb.getOrElse(lowIdx) { floatArrayOf(0.86f, 0.92f, 1.0f) }
                val accB = slotAccentRgb.getOrElse(highIdx) { accA }
                val accR = accA[0] + (accB[0] - accA[0]) * smoothAlpha
                val accG = accA[1] + (accB[1] - accA[1]) * smoothAlpha
                val accBVal = accA[2] + (accB[2] - accA[2]) * smoothAlpha
                val ok = glRenderer.render(
                    AliveGlRenderer.RenderInput(
                        slotIndexA = lowIdx,
                        slotIndexB = highIdx,
                        mixAlpha = smoothAlpha,
                        frame = frame,
                        maskStyle = cfg.aliveMaskStyle,
                        focusX = cfg.aliveFocusX,
                        focusY = cfg.aliveFocusY,
                        apertureScale = cfg.aliveApertureScale,
                        aodBrightness = cfg.aliveAodBrightness,
                        darkFollow = cfg.aliveDarkFollow,
                        darkStrength = cfg.aliveDarkStrength,
                        desktopBlur = cfg.aliveDesktopBlur,
                        desktopBlurRadius = cfg.aliveDesktopBlurRadius,
                        clockEnabled = clockVisible,
                        clockOffsetY = cfg.aliveClockOffsetY,
                        clockAspect = clockAspect,
                        clockAlphaBoost = if (clockVisible) 1f else 0f,
                        depthEnabled = cfg.depthEnabled,
                        depthParallaxStrength = cfg.depthParallaxStrength,
                        depthBgBlurStrength = cfg.depthBgBlurStrength,
                        tiltNorm = tiltN,
                        slotFgEnabledA = fgEnA,
                        slotFgEnabledB = fgEnB,
                        accentR = accR,
                        accentG = accG,
                        accentB = accBVal,
                    ),
                )
                pushDepthSyncFrameIfNeeded(cfg, frame, count, tiltN)
                if (ok) return
            }

            // EGL 不可用时的 Canvas 安全兜底
            drawCanvasFallback(list, lowIdx, highIdx, (smoothAlpha * 255f + 0.5f).toInt().coerceIn(0, 255))
        }

        private fun drawCanvasFallback(list: List<Bitmap>, lowIdx: Int, highIdx: Int, localAlpha: Int) {
            val holder = surfaceHolder
            var canvas: Canvas? = null
            try {
                canvas = runCatching { holder.lockHardwareCanvas() }.getOrNull() ?: holder.lockCanvas()
                if (canvas == null) return
                when {
                    list.size >= 2 -> {
                        val b0 = list[lowIdx]
                        val b1 = list[highIdx]
                        if (!b0.isRecycled && !b1.isRecycled) {
                            srcRectA.set(0, 0, b0.width, b0.height)
                            srcRectB.set(0, 0, b1.width, b1.height)
                            canvas.drawBitmap(b0, srcRectA, dstRect, basePaint)
                            if (localAlpha > 0) {
                                topPaint.alpha = localAlpha
                                canvas.drawBitmap(b1, srcRectB, dstRect, topPaint)
                            }
                        }
                    }
                    list.size == 1 && !list[0].isRecycled -> {
                        val b0 = list[0]
                        srcRectA.set(0, 0, b0.width, b0.height)
                        canvas.drawBitmap(b0, srcRectA, dstRect, basePaint)
                    }
                    else -> {
                        val p = Paint().apply {
                            shader = LinearGradient(
                                0f, 0f, surfaceW.toFloat(), surfaceH.toFloat(),
                                intArrayOf(Color.parseColor("#1D4ED8"), Color.parseColor("#06B6D4")),
                                null, Shader.TileMode.CLAMP,
                            )
                        }
                        canvas.drawRect(0f, 0f, surfaceW.toFloat(), surfaceH.toFloat(), p)
                    }
                }
            } catch (_: Throwable) {
            } finally {
                if (canvas != null) {
                    runCatching { holder.unlockCanvasAndPost(canvas) }
                }
            }
        }

        private fun pushDepthSyncFrameIfNeeded(
            cfg: RasterConfig.Config,
            frame: AliveStateMachine.FrameParams,
            slotCountNow: Int,
            tiltNorm: Float,
        ) {
            if (isPreview) return
            val msgr = depthMessenger ?: return
            // AOD 态淡出前景保时钟清晰，亮屏后同步浮现；解锁/音乐锁屏/遮挡时立刻淡出
            val aodFade = (1f - (frame.aodAmount / 0.45f).coerceIn(0f, 1f))
            val deskFade = (1f - (frame.desktopAmount / 0.25f).coerceIn(0f, 1f))
            val visAlpha = (aodFade * deskFade).coerceIn(0f, 1f)
            val shouldShow = cfg.depthEnabled &&
                cfg.depthClockOcclude &&
                !cfg.aliveClockEnabled &&
                slotCountNow > 0 &&
                !bridgeMusicKg &&
                !bridgeObstructed &&
                bridgeInteractive &&
                !bridgeTurningOff &&
                visAlpha > 0.01f

            if (!shouldShow) {
                if (lastDepthVisibleSent) {
                    lastDepthVisibleSent = false
                    lastSentDepthArg1 = Int.MIN_VALUE
                    lastSentDepthArg2 = Int.MIN_VALUE
                    runCatching { msgr.send(Message.obtain(null, MSG_DEPTH_HIDE)) }
                }
                return
            }

            val prog01 = if (slotCountNow >= 2 && cfg.enabled) {
                currentProgress.coerceIn(0f, 1f)
            } else {
                val idx = restingIndex.coerceIn(0, (slotCountNow - 1).coerceAtLeast(0))
                if (slotCountNow >= 2) idx.toFloat() / (slotCountNow - 1).toFloat() else 0f
            }
            val progInt = (prog01 * 10000f).roundToInt().coerceIn(0, 10000)
            val tiltInt = ((tiltNorm.coerceIn(-1f, 1f) * 10000f).roundToInt() + 10000).coerceIn(0, 20000)
            val scaleInt = (frame.fgScale.coerceIn(0.85f, 1.65f) * 10000f).roundToInt().coerceIn(8500, 16500)
            val alphaInt = (visAlpha * 1000f).roundToInt().coerceIn(0, 1000)
            val countBits = slotCountNow.coerceIn(0, 4)

            val arg1 = (progInt and 0xFFFF) or ((tiltInt and 0xFFFF) shl 16)
            val arg2 = (scaleInt and 0xFFFF) or ((alphaInt and 0x3FF) shl 16) or ((countBits and 0x7) shl 26)
            if (lastDepthVisibleSent && arg1 == lastSentDepthArg1 && arg2 == lastSentDepthArg2) return
            lastDepthVisibleSent = true
            lastSentDepthArg1 = arg1
            lastSentDepthArg2 = arg2
            runCatching { msgr.send(Message.obtain(null, MSG_DEPTH_FRAME, arg1, arg2)) }
        }

        private fun evaluateTiltGate() {
            val interactive = isInteractiveNow()
            val cfg = config
            val count = slotBitmaps.size
            val needSensor = (cfg.enabled && count >= 2) || (cfg.depthEnabled && count >= 1)

            val shouldTilt = if (isPreview) {
                engineVisible && surfaceReady && interactive && needSensor
            } else {
                val bridgeFresh = hasSysUiBridge && (System.currentTimeMillis() - lastBridgeTs < 120_000L)
                val inPureKeyguard = if (bridgeFresh) {
                    bridgeState == 1 &&
                        !bridgeDozing &&
                        bridgeDozeAmt < 0.05f &&
                        bridgeDozeTarget < 0.05f &&
                        !bridgeMusicKg &&
                        !bridgeObstructed &&
                        !bridgeTurningOff &&
                        bridgeInteractive
                } else {
                    runCatching { keyguardManager?.isKeyguardLocked == true }.getOrDefault(false) &&
                        !bridgeTurningOff
                }
                engineVisible &&
                    surfaceReady &&
                    interactive &&
                    needSensor &&
                    inPureKeyguard
            }

            if (shouldTilt) {
                startSensor(cfg, count.coerceAtLeast(2))
            } else {
                val wasRunning = sensorRunning
                stopSensor()
                if (!isPreview && (wasRunning || !interactive || (hasSysUiBridge && bridgeState == 0))) {
                    settleToNearestPhoto()
                }
            }
        }

        private fun startSensor(cfg: RasterConfig.Config, count: Int) {
            tiltEngine.sensitivityDeg = cfg.sensitivityDeg
            tiltEngine.smoothing = cfg.smoothing
            tiltEngine.deadzoneDeg = cfg.deadzoneDeg
            tiltEngine.slotCount = count
            if (!sensorRunning) {
                val anchor = if (isPreview) 0.5f else currentProgress.coerceIn(0f, 1f)
                sensorRunning = tiltEngine.start(anchor = anchor)
            }
        }

        private fun stopSensor() {
            if (sensorRunning) {
                tiltEngine.stop()
                sensorRunning = false
            }
        }

        /** 吸附定格到锁屏最后停靠的最近整图（并同步桌面/AOD/密码盘状态与取色）。 */
        private fun settleToNearestPhoto() {
            val count = slotBitmaps.size
            if (count == 0) return
            if (count == 1) {
                restingIndex = 0
                currentProgress = 0f
                requestRenderFrame()
                return
            }
            val intervals = count - 1
            val nearestIdx = (currentProgress.coerceIn(0f, 1f) * intervals).roundToInt().coerceIn(0, intervals)
            val targetProgress = nearestIdx.toFloat() / intervals.toFloat()
            val changedIndex = nearestIdx != restingIndex
            restingIndex = nearestIdx
            if (changedIndex) {
                getSharedPreferences(PREF_STATE, Context.MODE_PRIVATE)
                    .edit().putInt(KEY_RESTING_INDEX, restingIndex).apply()
                publishActiveSlotAsync(restingIndex, writeDisk = true)
            }
            if (abs(currentProgress - targetProgress) > 0.002f) {
                currentProgress = targetProgress
                requestRenderFrame()
            }
            maybeSyncColorsForCurrentProgress(force = changedIndex)
        }

        private fun publishActiveSlotAsync(index: Int, writeDisk: Boolean = true) {
            val stamp = loadedStamps.getOrElse(index) { 0L }
            val bLuma = slotBottomLumas.getOrElse(index) { 0.35f }
            val tLuma = slotTopLumas.getOrElse(index) { 0.35f }
            lastBroadcastSlotIndex = index
            runCatching {
                val intent = Intent(ACTION_ACTIVE_SLOT_CHANGED).apply {
                    setPackage("com.android.systemui")
                    addFlags(Intent.FLAG_RECEIVER_FOREGROUND)
                    putExtra(EXTRA_SLOT_INDEX, index)
                    putExtra(EXTRA_SLOT_STAMP, stamp)
                    putExtra(EXTRA_BOTTOM_LUMA, bLuma)
                    putExtra(EXTRA_TOP_LUMA, tLuma)
                    putExtra(EXTRA_TS, System.currentTimeMillis())
                }
                sendBroadcast(intent)
            }
            if (!writeDisk) return
            ioExecutor.execute {
                RasterStore.saveActiveSlot(
                    this@RasterWallpaperService,
                    RasterConfig.ActiveSlot(
                        index = index,
                        slotStamp = stamp,
                        bottomLuma = bLuma,
                        topLuma = tLuma,
                    ),
                )
            }
        }

        private fun maybeSyncColorsForCurrentProgress(force: Boolean) {
            val count = slotBitmaps.size
            if (count == 0) return
            val intervals = (count - 1).coerceAtLeast(1)
            val domIdx = if (count >= 2 && config.enabled) {
                (currentProgress.coerceIn(0f, 1f) * intervals).roundToInt().coerceIn(0, count - 1)
            } else {
                restingIndex.coerceIn(0, count - 1)
            }
            if (domIdx != lastBroadcastSlotIndex) {
                publishActiveSlotAsync(domIdx, writeDisk = false)
            }
            val now = System.currentTimeMillis()
            if (domIdx != activeColorIndex && (force || now - lastColorNotifyMs > 900L)) {
                activeColorIndex = domIdx
                lastColorNotifyMs = now
                runCatching { notifyColorsChanged() }
            }
        }

        private fun reloadConfigAndBitmaps(forceReload: Boolean) {
            val latest = RasterStore.loadConfig(this@RasterWallpaperService)
            config = latest
            tiltEngine.sensitivityDeg = latest.sensitivityDeg
            tiltEngine.smoothing = latest.smoothing
            tiltEngine.deadzoneDeg = latest.deadzoneDeg

            val desiredCount = latest.slotCount.coerceIn(0, RasterConfig.MAX_SLOTS)
            val desiredStamps = latest.slotStamps.take(desiredCount)
            val desiredDepthStamps = latest.depthStamps.take(desiredCount)
            if (!forceReload &&
                slotBitmaps.size == desiredCount &&
                desiredStamps == loadedStamps &&
                desiredDepthStamps == loadedDepthStamps &&
                desiredCount > 0
            ) {
                requestRenderFrame()
                return
            }
            if (loadingBitmaps) return
            loadingBitmaps = true

            val (reqW, reqH) = RasterStore.targetScreenSize(this@RasterWallpaperService)
            ioExecutor.execute {
                var posted = false
                try {
                    val decoded = mutableListOf<Bitmap>()
                    val decodedFg = mutableListOf<Bitmap?>()
                    val decodedBg = mutableListOf<Bitmap?>()
                    val colors = mutableListOf<WallpaperColors?>()
                    val accents = mutableListOf<FloatArray>()
                    val bLumas = mutableListOf<Float>()
                    val tLumas = mutableListOf<Float>()
                    for (i in 0 until desiredCount) {
                        val file = resolveSlotFile(i) ?: continue
                        val bmp = decodeRgb565(file, reqW, reqH) ?: continue
                        val topL = sampleRegionLuminance(bmp, 0.06f, 0.42f)
                        val botL = sampleRegionLuminance(bmp, 0.78f, 0.96f)
                        decoded.add(bmp)
                        decodedFg.add(RasterStore.loadSlotForegroundBitmap(this@RasterWallpaperService, i, maxEdgePx = 1440))
                        decodedBg.add(RasterStore.loadSlotHealedBgBitmap(this@RasterWallpaperService, i, maxEdgePx = 1440))
                        bLumas.add(botL)
                        tLumas.add(topL)
                        val wc = computeContrastAwareColors(bmp, topL, botL)
                        colors.add(wc)
                        accents.add(extractLuminousAccentRgb(wc))
                    }
                    posted = true
                    mainHandler.post {
                        try {
                            val oldList = slotBitmaps
                            val oldFgList = slotFgBitmaps
                            val oldBgList = slotBgBitmaps
                            slotBitmaps = decoded
                            slotFgBitmaps = decodedFg
                            slotBgBitmaps = decodedBg
                            slotColors = colors
                            slotAccentRgb = accents
                            slotBottomLumas = bLumas
                            slotTopLumas = tLumas
                            loadedStamps = desiredStamps
                            loadedDepthStamps = desiredDepthStamps
                            tiltEngine.slotCount = decoded.size.coerceAtLeast(2)

                            if (decoded.isNotEmpty()) {
                                restingIndex = restingIndex.coerceIn(0, decoded.lastIndex)
                                activeColorIndex = restingIndex
                                currentProgress = if (decoded.size >= 2) {
                                    restingIndex.toFloat() / (decoded.size - 1).toFloat()
                                } else 0f
                                publishActiveSlotAsync(restingIndex, writeDisk = true)
                            } else {
                                restingIndex = 0
                                activeColorIndex = 0
                                currentProgress = 0f
                            }

                            // 上传到 GL 纹理后再回收旧 Bitmap，避免并发读取已回收位图
                            glHandler.post {
                                if (glReady) {
                                    glRenderer.uploadSlots(decoded)
                                    glRenderer.uploadForegroundSlots(decodedFg)
                                    glRenderer.uploadHealedBgSlots(decodedBg)
                                }
                                scheduleNextGlFrame()
                                mainHandler.post {
                                    oldList.forEach { old ->
                                        if (decoded.none { it === old } && !old.isRecycled) old.recycle()
                                    }
                                    oldFgList.forEach { old ->
                                        if (old != null && decodedFg.none { it === old } && !old.isRecycled) old.recycle()
                                    }
                                    oldBgList.forEach { old ->
                                        if (old != null && decodedBg.none { it === old } && !old.isRecycled) old.recycle()
                                    }
                                }
                            }
                            lastColorNotifyMs = System.currentTimeMillis()
                            runCatching { notifyColorsChanged() }
                            evaluateAliveScene()
                            evaluateTiltGate()
                        } finally {
                            loadingBitmaps = false
                        }
                    }
                } catch (_: Throwable) {
                } finally {
                    if (!posted) loadingBitmaps = false
                }
            }
        }

        private fun extractLuminousAccentRgb(wc: WallpaperColors): FloatArray {
            val c = wc.secondaryColor ?: wc.primaryColor
            val hsv = FloatArray(3)
            Color.colorToHSV(c.toArgb(), hsv)
            // 提亮为适合 OLED 镜圈与外围柔光晕的通透高光色（防发暗/过饱和）
            hsv[1] = hsv[1].coerceIn(0.18f, 0.65f)
            hsv[2] = hsv[2].coerceIn(0.84f, 1.0f)
            val argb = Color.HSVToColor(hsv)
            return floatArrayOf(
                Color.red(argb) / 255f,
                Color.green(argb) / 255f,
                Color.blue(argb) / 255f,
            )
        }

        private fun computeContrastAwareColors(bmp: Bitmap, topLuma: Float, bottomLuma: Float): WallpaperColors {
            val base = WallpaperColors.fromBitmap(bmp)
            val weighted = bottomLuma * 0.6f + topLuma * 0.4f

            val hints = when {
                bottomLuma >= 0.58f || weighted >= 0.56f ->
                    (base.colorHints and WallpaperColors.HINT_SUPPORTS_DARK_THEME.inv()) or
                        WallpaperColors.HINT_SUPPORTS_DARK_TEXT
                bottomLuma <= 0.40f && weighted <= 0.44f ->
                    (base.colorHints and WallpaperColors.HINT_SUPPORTS_DARK_TEXT.inv()) or
                        WallpaperColors.HINT_SUPPORTS_DARK_THEME
                else -> base.colorHints
            }
            return WallpaperColors(base.primaryColor, base.secondaryColor, base.tertiaryColor, hints)
        }

        private fun sampleRegionLuminance(bmp: Bitmap, yStartFrac: Float, yEndFrac: Float): Float {
            val w = bmp.width
            val h = bmp.height
            if (w <= 0 || h <= 0) return 0.5f
            val y0 = (h * yStartFrac).toInt().coerceIn(0, h - 1)
            val y1 = (h * yEndFrac).toInt().coerceIn(y0 + 1, h)
            val cols = 16
            val rows = 10
            var sum = 0.0
            var count = 0
            for (r in 0 until rows) {
                val y = (y0 + (y1 - y0) * (r + 0.5f) / rows).toInt().coerceIn(0, h - 1)
                for (c in 0 until cols) {
                    val x = (w * (c + 0.5f) / cols).toInt().coerceIn(0, w - 1)
                    val px = bmp.getPixel(x, y)
                    val rf = Color.red(px) / 255.0
                    val gf = Color.green(px) / 255.0
                    val bf = Color.blue(px) / 255.0
                    sum += 0.2126 * rf + 0.7152 * gf + 0.0722 * bf
                    count++
                }
            }
            return if (count > 0) (sum / count).toFloat() else 0.5f
        }

        private fun resolveSlotFile(index: Int): File? {
            val local = RasterStore.localSlotFile(this@RasterWallpaperService, index)
            if (local.isFile && local.length() > 0) return local
            return RasterConfig.resolveLatestSlotFile(index)
        }

        private fun decodeRgb565(file: File, reqW: Int, reqH: Int): Bitmap? {
            val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(file.absolutePath, opts)
            if (opts.outWidth <= 0 || opts.outHeight <= 0) return null
            var sample = 1
            while (opts.outWidth / (sample * 2) >= reqW && opts.outHeight / (sample * 2) >= reqH) {
                sample *= 2
            }
            return BitmapFactory.decodeFile(
                file.absolutePath,
                BitmapFactory.Options().apply {
                    inSampleSize = sample
                    inPreferredConfig = Bitmap.Config.RGB_565
                },
            )
        }

        private fun releaseBitmaps() {
            val old = slotBitmaps
            val oldFg = slotFgBitmaps
            val oldBg = slotBgBitmaps
            slotBitmaps = emptyList()
            slotFgBitmaps = emptyList()
            slotBgBitmaps = emptyList()
            loadedStamps = emptyList()
            loadedDepthStamps = emptyList()
            old.forEach { if (!it.isRecycled) it.recycle() }
            oldFg.forEach { if (it != null && !it.isRecycled) it.recycle() }
            oldBg.forEach { if (it != null && !it.isRecycled) it.recycle() }
        }
    }

    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        if (level >= ComponentCallbacks2.TRIM_MEMORY_RUNNING_CRITICAL) {
            System.gc()
        }
    }
}
