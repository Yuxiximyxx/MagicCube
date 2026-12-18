package io.github.yuxiximyxx.honortoolbox.aliveraster

import android.app.KeyguardManager
import android.app.WallpaperColors
import android.content.BroadcastReceiver
import android.content.ComponentCallbacks2
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.Shader
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.service.wallpaper.WallpaperService
import android.view.SurfaceHolder
import java.io.File
import java.util.concurrent.Executors
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.roundToInt

/**
 * 混合路线壁纸渲染载体（v0.3.2）：
 *
 * - 支持 2–4 张多图连续角度交叉淡化；
 * - 锁屏末态延续到桌面与 AOD：解锁/息屏时不再弹回图 1，而是吸附定格在锁屏最后停靠的那张整图
 *   并持久化，下次唤醒从该图零跳变接续左右摇晃；
 * - 分区亮度感知反色：为每张图按顶部时钟区 + 底部快捷钮/锁屏岛区实测相对亮度生成带精准
 *   HINT_SUPPORTS_DARK_TEXT / HINT_SUPPORTS_DARK_THEME 的 WallpaperColors，切图定格时同步
 *   notifyColorsChanged()，解决亮底白字/暗底黑字反色错乱问题。
 */
class RasterWallpaperService : WallpaperService() {

    companion object {
        const val ACTION_SYSUI_STATE = "io.github.yuxiximyxx.honortoolbox.aliveraster.ACTION_SYSUI_STATE"
        const val ACTION_CONFIG_CHANGED = "io.github.yuxiximyxx.honortoolbox.aliveraster.ACTION_CONFIG_CHANGED"
        const val ACTION_ACTIVE_SLOT_CHANGED = "io.github.yuxiximyxx.honortoolbox.aliveraster.ACTION_ACTIVE_SLOT_CHANGED"

        const val EXTRA_STATE = "state"
        const val EXTRA_DOZING = "dozing"
        const val EXTRA_DOZE_AMT = "doze_amt"
        const val EXTRA_DOZE_TARGET = "doze_target"
        const val EXTRA_MUSIC_KEYGUARD = "music_kg"
        const val EXTRA_OBSTRUCTED = "obstructed"
        const val EXTRA_INTERACTIVE = "interactive"
        const val EXTRA_TURNING_OFF = "turning_off"
        const val EXTRA_TS = "ts"

        const val EXTRA_SLOT_INDEX = "slot_index"
        const val EXTRA_SLOT_STAMP = "slot_stamp"
        const val EXTRA_BOTTOM_LUMA = "bottom_luma"
        const val EXTRA_TOP_LUMA = "top_luma"

        private const val PREF_STATE = "raster_wallpaper_state"
        private const val KEY_RESTING_INDEX = "resting_index"
    }

    override fun onCreateEngine(): Engine = RasterEngine()

    inner class RasterEngine : Engine() {
        private val mainHandler = Handler(Looper.getMainLooper())
        private val ioExecutor = Executors.newSingleThreadExecutor { r ->
            Thread(r, "RasterWallpaper-IO").apply { isDaemon = true }
        }

        private val basePaint = Paint(Paint.FILTER_BITMAP_FLAG)
        private val topPaint = Paint(Paint.FILTER_BITMAP_FLAG)
        private val dstRect = Rect()
        private val srcRectA = Rect()
        private val srcRectB = Rect()

        @Volatile private var config: RasterConfig.Config = RasterConfig.Config()
        @Volatile private var slotBitmaps: List<Bitmap> = emptyList()
        @Volatile private var slotColors: List<WallpaperColors?> = emptyList()
        @Volatile private var slotBottomLumas: List<Float> = emptyList()
        @Volatile private var slotTopLumas: List<Float> = emptyList()
        @Volatile private var loadedStamps: List<Long> = emptyList()
        @Volatile private var loadingBitmaps: Boolean = false

        private var surfaceReady = false
        private var engineVisible = false
        private var surfaceW = 0
        private var surfaceH = 0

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
        private var restingIndex = 0
        private var activeColorIndex = 0
        private var lastBroadcastSlotIndex = -1
        private var lastColorNotifyMs = 0L
        private var currentProgress = 0f
        private var lastDrawKey: Long = Long.MIN_VALUE
        private var sensorRunning = false

        private val powerManager by lazy { getSystemService(Context.POWER_SERVICE) as? PowerManager }
        private val keyguardManager by lazy { getSystemService(Context.KEYGUARD_SERVICE) as? KeyguardManager }

        private val tiltEngine by lazy {
            TiltEngine(this@RasterWallpaperService) { _, progress ->
                mainHandler.post {
                    if (sensorRunning && surfaceReady && engineVisible) {
                        currentProgress = progress
                        drawIfNeeded(force = false)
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

        private val stateReceiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context?, intent: Intent?) {
                when (intent?.action) {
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
                        mainHandler.post { evaluateTiltGate() }
                    }
                    ACTION_CONFIG_CHANGED -> {
                        mainHandler.post {
                            reloadConfigAndBitmaps(forceReload = true)
                            evaluateTiltGate()
                        }
                    }
                    Intent.ACTION_SCREEN_OFF -> {
                        bridgeInteractive = false
                        bridgeTurningOff = true
                        mainHandler.post {
                            stopSensor()
                            // 熄屏进 AOD：吸附到锁屏最后停靠的整图，保持 AOD 与锁屏末态一致
                            settleToNearestPhoto()
                            mainHandler.removeCallbacks(screenOffReleaseRunnable)
                            mainHandler.postDelayed(screenOffReleaseRunnable, 60_000L)
                        }
                    }
                    Intent.ACTION_SCREEN_ON -> {
                        bridgeInteractive = true
                        bridgeTurningOff = false
                        mainHandler.removeCallbacks(screenOffReleaseRunnable)
                        mainHandler.post {
                            reloadConfigAndBitmaps(forceReload = false)
                            evaluateTiltGate()
                        }
                    }
                    Intent.ACTION_USER_PRESENT -> {
                        bridgeState = 0
                        bridgeMusicKg = false
                        mainHandler.post {
                            stopSensor()
                            // 解锁进桌面：吸附到锁屏最后停靠的整图，保持桌面与锁屏末态一致
                            settleToNearestPhoto()
                        }
                    }
                }
            }
        }

        override fun onCreate(surfaceHolder: SurfaceHolder) {
            super.onCreate(surfaceHolder)
            setOffsetNotificationsEnabled(false)
            restingIndex = getSharedPreferences(PREF_STATE, Context.MODE_PRIVATE)
                .getInt(KEY_RESTING_INDEX, 0).coerceIn(0, RasterConfig.MAX_SLOTS - 1)
            activeColorIndex = restingIndex

            val filter = IntentFilter().apply {
                addAction(ACTION_SYSUI_STATE)
                addAction(ACTION_CONFIG_CHANGED)
                addAction(Intent.ACTION_SCREEN_OFF)
                addAction(Intent.ACTION_SCREEN_ON)
                addAction(Intent.ACTION_USER_PRESENT)
            }
            registerReceiver(stateReceiver, filter, Context.RECEIVER_EXPORTED)
            reloadConfigAndBitmaps(forceReload = true)
        }

        override fun onDestroy() {
            super.onDestroy()
            mainHandler.removeCallbacksAndMessages(null)
            stopSensor()
            runCatching { unregisterReceiver(stateReceiver) }
            releaseBitmaps()
            ioExecutor.shutdownNow()
        }

        override fun onSurfaceCreated(holder: SurfaceHolder) {
            super.onSurfaceCreated(holder)
            surfaceReady = true
            val frame = holder.surfaceFrame
            surfaceW = frame.width()
            surfaceH = frame.height()
            dstRect.set(0, 0, surfaceW, surfaceH)
            reloadConfigAndBitmaps(forceReload = false)
            drawIfNeeded(force = true)
        }

        override fun onSurfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) {
            super.onSurfaceChanged(holder, format, width, height)
            surfaceW = width
            surfaceH = height
            dstRect.set(0, 0, width, height)
            drawIfNeeded(force = true)
        }

        override fun onSurfaceDestroyed(holder: SurfaceHolder) {
            super.onSurfaceDestroyed(holder)
            surfaceReady = false
            stopSensor()
        }

        override fun onVisibilityChanged(visible: Boolean) {
            super.onVisibilityChanged(visible)
            engineVisible = visible
            if (visible) {
                mainHandler.removeCallbacks(screenOffReleaseRunnable)
                reloadConfigAndBitmaps(forceReload = false)
                drawIfNeeded(force = true)
                evaluateTiltGate()
            } else {
                stopSensor()
            }
        }

        override fun onComputeColors(): WallpaperColors? {
            val list = slotColors
            if (list.isEmpty()) return null
            val idx = activeColorIndex.coerceIn(0, list.lastIndex)
            return list[idx] ?: list.firstOrNull { it != null }
        }

        private fun isInteractiveNow(): Boolean =
            runCatching { powerManager?.isInteractive ?: bridgeInteractive }.getOrDefault(bridgeInteractive)

        private fun evaluateTiltGate() {
            val interactive = isInteractiveNow()
            val cfg = config
            val count = slotBitmaps.size

            val shouldTilt = if (isPreview) {
                engineVisible && surfaceReady && interactive && count >= 2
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
                    cfg.enabled &&
                    count >= 2 &&
                    inPureKeyguard
            }

            if (shouldTilt) {
                startSensor(cfg, count)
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
                // 从当前停靠进度接续启动，唤醒不跳图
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

        /** 吸附定格到锁屏最后停靠的最近整图（并同步桌面/AOD 状态与取色）。 */
        private fun settleToNearestPhoto() {
            val count = slotBitmaps.size
            if (count < 2) return
            val intervals = count - 1
            val nearestIdx = (currentProgress.coerceIn(0f, 1f) * intervals).roundToInt().coerceIn(0, intervals)
            val targetProgress = nearestIdx.toFloat() / intervals.toFloat()
            val changedIndex = nearestIdx != restingIndex
            restingIndex = nearestIdx
            if (changedIndex) {
                getSharedPreferences(PREF_STATE, Context.MODE_PRIVATE)
                    .edit().putInt(KEY_RESTING_INDEX, restingIndex).apply()
                publishActiveSlotAsync(restingIndex)
            }
            if (abs(currentProgress - targetProgress) > 0.002f) {
                currentProgress = targetProgress
                drawIfNeeded(force = true)
            }
            maybeSyncColorsForCurrentProgress(force = changedIndex)
        }

        private fun publishActiveSlotAsync(index: Int, writeDisk: Boolean = true) {
            val stamp = loadedStamps.getOrElse(index) { 0L }
            val bLuma = slotBottomLumas.getOrElse(index) { 0.35f }
            val tLuma = slotTopLumas.getOrElse(index) { 0.35f }
            lastBroadcastSlotIndex = index
            // 毫秒级直推 SystemUI（确保上滑密码盘与底部反色即时跟随当前锁屏所停图，不等磁盘轮询）
            runCatching {
                val intent = Intent(ACTION_ACTIVE_SLOT_CHANGED).apply {
                    setPackage("com.android.systemui")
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
            val domIdx = (currentProgress.coerceIn(0f, 1f) * intervals).roundToInt().coerceIn(0, count - 1)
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
            if (!forceReload && slotBitmaps.size == desiredCount && desiredStamps == loadedStamps && desiredCount > 0) {
                return
            }
            if (loadingBitmaps) return
            loadingBitmaps = true

            val (reqW, reqH) = RasterStore.targetScreenSize(this@RasterWallpaperService)
            ioExecutor.execute {
                var posted = false
                try {
                    val decoded = mutableListOf<Bitmap>()
                    val colors = mutableListOf<WallpaperColors?>()
                    val bLumas = mutableListOf<Float>()
                    val tLumas = mutableListOf<Float>()
                    for (i in 0 until desiredCount) {
                        val file = resolveSlotFile(i) ?: continue
                        val bmp = decodeRgb565(file, reqW, reqH) ?: continue
                        val topL = sampleRegionLuminance(bmp, 0.06f, 0.42f)
                        val botL = sampleRegionLuminance(bmp, 0.78f, 0.96f)
                        decoded.add(bmp)
                        bLumas.add(botL)
                        tLumas.add(topL)
                        colors.add(computeContrastAwareColors(bmp, topL, botL))
                    }
                    posted = true
                    mainHandler.post {
                        try {
                            val oldList = slotBitmaps
                            slotBitmaps = decoded
                            slotColors = colors
                            slotBottomLumas = bLumas
                            slotTopLumas = tLumas
                            loadedStamps = desiredStamps
                            tiltEngine.slotCount = decoded.size.coerceAtLeast(2)

                            if (decoded.isNotEmpty()) {
                                restingIndex = restingIndex.coerceIn(0, decoded.lastIndex)
                                activeColorIndex = restingIndex
                                currentProgress = if (decoded.size >= 2) {
                                    restingIndex.toFloat() / (decoded.size - 1).toFloat()
                                } else 0f
                                publishActiveSlotAsync(restingIndex)
                            } else {
                                restingIndex = 0
                                activeColorIndex = 0
                                currentProgress = 0f
                            }

                            oldList.forEach { old ->
                                if (decoded.none { it === old } && !old.isRecycled) old.recycle()
                            }
                            lastColorNotifyMs = System.currentTimeMillis()
                            runCatching { notifyColorsChanged() }
                            drawIfNeeded(force = true)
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

        /**
         * 分区亮度感知 WallpaperColors：
         * 保留原生 WallpaperColors.fromBitmap 的主/副色提取（保障底部取色自然），
         * 同时按顶部时钟区（6%–42%）与底部锁屏岛/快捷钮区（78%–96%）实测相对亮度修正
         * HINT_SUPPORTS_DARK_TEXT / HINT_SUPPORTS_DARK_THEME，解决亮底白字或暗底黑字反色错误。
         */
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
            slotBitmaps = emptyList()
            loadedStamps = emptyList()
            old.forEach { if (!it.isRecycled) it.recycle() }
        }

        private fun drawIfNeeded(force: Boolean) {
            if (!surfaceReady || surfaceW <= 0 || surfaceH <= 0) return
            val list = slotBitmaps
            val count = list.size
            val lowIdx: Int
            val highIdx: Int
            val localAlpha: Int
            if (count >= 2) {
                val scaled = currentProgress.coerceIn(0f, 1f) * (count - 1).toFloat()
                lowIdx = floor(scaled).toInt().coerceIn(0, count - 2)
                highIdx = lowIdx + 1
                // Smoothstep S 形光栅曲线：两端更干脆无重影，中段切换更有光栅卡片流动感
                val rawT = (scaled - lowIdx).coerceIn(0f, 1f)
                val smoothT = rawT * rawT * (3f - 2f * rawT)
                localAlpha = (smoothT * 255f + 0.5f).toInt().coerceIn(0, 255)
            } else {
                lowIdx = 0
                highIdx = 0
                localAlpha = 0
            }

            val drawKey = (count.toLong() shl 24) or (lowIdx.toLong() shl 16) or (highIdx.toLong() shl 8) or localAlpha.toLong()
            if (!force && drawKey == lastDrawKey) return

            val holder = surfaceHolder
            var canvas: Canvas? = null
            try {
                canvas = runCatching { holder.lockHardwareCanvas() }.getOrNull() ?: holder.lockCanvas()
                if (canvas == null) return
                when {
                    count >= 2 -> {
                        val b0 = list[lowIdx]
                        val b1 = list[highIdx]
                        if (!b0.isRecycled && !b1.isRecycled) {
                            srcRectA.set(0, 0, b0.width, b0.height)
                            srcRectB.set(0, 0, b1.width, b1.height)
                            when (localAlpha) {
                                0 -> canvas.drawBitmap(b0, srcRectA, dstRect, basePaint)
                                255 -> canvas.drawBitmap(b1, srcRectB, dstRect, basePaint)
                                else -> {
                                    canvas.drawBitmap(b0, srcRectA, dstRect, basePaint)
                                    topPaint.alpha = localAlpha
                                    canvas.drawBitmap(b1, srcRectB, dstRect, topPaint)
                                }
                            }
                        }
                    }
                    count == 1 && !list[0].isRecycled -> {
                        val b0 = list[0]
                        srcRectA.set(0, 0, b0.width, b0.height)
                        canvas.drawBitmap(b0, srcRectA, dstRect, basePaint)
                    }
                    else -> {
                        val p = Paint().apply {
                            shader = LinearGradient(
                                0f, 0f, surfaceW.toFloat(), surfaceH.toFloat(),
                                intArrayOf(Color.parseColor("#1D4ED8"), Color.parseColor("#06B6D4")),
                                null,
                                Shader.TileMode.CLAMP,
                            )
                        }
                        canvas.drawRect(dstRect, p)
                    }
                }
                lastDrawKey = drawKey
            } catch (_: Throwable) {
            } finally {
                if (canvas != null) {
                    runCatching { holder.unlockCanvasAndPost(canvas) }
                }
            }
        }
    }

    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        if (level >= ComponentCallbacks2.TRIM_MEMORY_BACKGROUND) {
            // Engine 息屏 60s 后释放位图，保持轻量
        }
    }
}
