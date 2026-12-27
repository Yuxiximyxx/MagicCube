package io.github.yuxiximyxx.honortoolbox.aliveraster

import android.animation.Animator
import android.app.WallpaperManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.drawable.BitmapDrawable
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.Message
import android.os.Messenger
import android.os.PowerManager
import android.os.Process
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.RelativeLayout
import de.robv.android.xposed.XC_MethodHook
import de.robv.android.xposed.XposedBridge
import de.robv.android.xposed.XposedHelpers
import de.robv.android.xposed.callbacks.XC_LoadPackage
import io.github.yuxiximyxx.honortoolbox.BuildConfig
import java.io.File
import java.lang.ref.WeakReference
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

/**
 * 荣耀光栅锁屏 SystemUI 精准门控桥 + 密码盘/锁屏展开通知壁纸同步 + 底部图标反色修正（v0.3.12）：
 *
 * 全部 Hook 点均已通过 Magic7 Pro (PTP-AN10 11.0.0.125, API 37) SystemUI.apk 字节码与真机实证：
 * 1. StatusBarStateControllerImpl + MusicKeyguardController + NotificationShadeWindowView：
 *    毫秒级向 RasterWallpaperService 推送锁屏状态门控，零注入视图；
 * 2. HwMagazineView.setDrawableInner(Drawable)：
 *    仅在参数非空（密码盘 inBouncer=true 或待机遮罩）且非音乐锁屏时替换为当前停靠光栅图，
 *    常规锁屏传入 null 时完全放行以保持实时玻璃折射，由原生 HwBackDropView.setRenderEffectInBouncer 完成密码盘 GPU 模糊；
 * 3. ShotBlurView.getKeyguardBitmap$1() + HnViewBlurControllerImpl 仅锁屏路径（getKeyguardBitmap /
 *    getKeyguardBluredBitmap / getWallpaperBitmap$2 / blurWallpaperBitmap）：
 *    彻底不触碰未锁屏面板路径（getPanelBitmap / setForPanelTwiceBlur / setForViewTwiceBlur / updateBluredBackground），
 *    保证解锁后的通知中心与控制中心始终模糊当前屏幕实时画面，仅锁屏展开通知与密码盘同步当前停靠光栅图；
 * 4. BottomToolIconDataProvider.onColorUpdated(PairColor, reason)：
 *    非音乐锁屏封面（reason != 100）时按当前停靠光栅图底部实测亮度精准写入深/浅前景色。
 */
object SystemUiProbeHook {
    private const val TAG = "[AliveRaster]"
    private const val WINDOW_CLASS = "com.android.systemui.statusbar.phone.NotificationShadeWindowView"
    private const val STATE_CLASS = "com.android.systemui.statusbar.StatusBarStateControllerImpl"
    private const val MUSIC_KEYGUARD_CLASS = "com.hihonor.keyguard.MusicKeyguardController"
    private const val KEYGUARD_HOST_CLASS = "com.hihonor.keyguard.KeyguardHostView"
    private const val KEYGUARD_WALLPAPER_CLASS = "com.hihonor.keyguard.wallpaper.KeyguardWallpaper"
    private const val KEYGUARD_BLUR_UTILS_CLASS = "com.hihonor.keyguard.util.KeyguardBlurUtils"
    private const val MAGAZINE_VIEW_CLASS = "com.hihonor.keyguard.view.HwMagazineView"
    private const val SHOT_BLUR_VIEW_CLASS = "com.android.magic.blur.ShotBlurView"
    private const val VIEW_BLUR_CTRL_CLASS = "com.android.magic.blur.HnViewBlurControllerImpl"
    private const val BLUR_DECISION_ENGINE_CLASS = "com.android.magic.blur.BlurDecisionEngine"
    private const val ICON_PROVIDER_CLASS = "com.hihonor.keyguard.colorpick.viewdataprovider.BottomToolIconDataProvider"
    private const val FULLSCREEN_AOD_CTRL_CLASS = "com.hihonor.keyguard.view.fullscreenaod.FullScreenAodAnimationController"
    private const val KEYGUARD_MEDIATOR_CLASS = "com.android.systemui.keyguard.KeyguardViewMediator"
    private const val BOTTOM_AREA_CLASS = "com.android.keyguard.hwlockscreen.HwKeyguardBottomArea"
    private const val KG_VIEW_UTILS_CLASS = "com.hihonor.keyguard.view.KgViewUtils"
    private const val KG_INFO_CONTAINER_CLASS = "com.hihonor.keyguard.view.widget.KgInfoViewContainer"
    private const val CLOCK_VIEW_LAYOUT_CLASS = "com.hihonor.keyguard.view.widget.ClockViewLayout"
    private const val DEPTH_OVERLAY_TAG = "aliveraster_depth_fg_overlay"
    private const val MAX_LOG_BYTES = 512 * 1024L

    private const val DARK_FG_COLOR = 0xCC000000.toInt()
    private const val LIGHT_FG_COLOR = 0xB3FFFFFF.toInt()

    private val mainHandler = Handler(Looper.getMainLooper())
    private val ioExecutor = Executors.newSingleThreadExecutor { r ->
        Thread(r, "AliveRaster-BridgeIO").apply { isDaemon = true }
    }
    private val timeFmt = SimpleDateFormat("HH:mm:ss.SSS", Locale.US)

    @Volatile private var sysUiClassLoader: ClassLoader? = null
    @Volatile private var appContext: Context? = null
    @Volatile private var powerManager: PowerManager? = null
    @Volatile private var stateCtrlRef: WeakReference<Any>? = null
    @Volatile private var hnViewBlurCtrlRef: WeakReference<Any>? = null
    @Volatile private var magazineViewRef: WeakReference<View>? = null
    @Volatile private var windowRef: WeakReference<ViewGroup>? = null
    @Volatile private var fsaCtrlRef: WeakReference<Any>? = null
    @Volatile private var bottomAreaRef: WeakReference<ViewGroup>? = null
    @Volatile private var depthOverlayRef: WeakReference<DepthForegroundOverlayView>? = null

    @Volatile private var currentState: Int = -1
    @Volatile private var currentDozing: Boolean = false
    @Volatile private var inFullScreenAod: Boolean = false
    @Volatile private var aliveEnabled: Boolean = true
    @Volatile private var aliveClockTakeover: Boolean = false
    @Volatile private var depthEnabled: Boolean = false
    @Volatile private var depthClockOcclude: Boolean = true
    @Volatile private var depthParallaxStrength: Float = 0.58f
    @Volatile private var depthSlotEnabled: BooleanArray = booleanArrayOf(true, true, true, true)
    @Volatile private var currentDozeAmount: Float = 0f
    @Volatile private var currentDozeTarget: Float = 0f
    @Volatile private var musicKeyguardActive: Boolean = false
    @Volatile private var screenInteractive: Boolean = true
    @Volatile private var screenTurningOff: Boolean = false
    @Volatile private var lastObstructed: Boolean = false

    @Volatile private var receiversRegistered: Boolean = false
    private val initialized = AtomicBoolean(false)
    @Volatile private var processStartMs: Long = 0L
    @Volatile private var initialRestartStamp: Long = 0L
    @Volatile private var lastProbeRequestStamp: Long = 0L
    @Volatile private var lastBroadcastKey: String = ""

    // 全槽位轻量缓存（背景 ~360px 约 4MB + 前景抠图 ~720px ARGB，按需加载不主动 recycle 防并发绘制崩）
    @Volatile private var activeSlot: RasterConfig.ActiveSlot = RasterConfig.ActiveSlot()
    private val slotSharpBitmaps = arrayOfNulls<Bitmap>(RasterConfig.MAX_SLOTS)
    private val slotBlurBitmaps = arrayOfNulls<Bitmap>(RasterConfig.MAX_SLOTS)
    private val slotFgBitmaps = arrayOfNulls<Bitmap>(RasterConfig.MAX_SLOTS)
    private val slotSharpDrawables = arrayOfNulls<BitmapDrawable>(RasterConfig.MAX_SLOTS)
    private val slotFileMtimes = LongArray(RasterConfig.MAX_SLOTS) { -1L }
    private val slotFgFileMtimes = LongArray(RasterConfig.MAX_SLOTS) { -1L }
    @Volatile private var loadingCache: Boolean = false
    private val loggedHits = java.util.Collections.synchronizedSet(HashSet<String>())

    // 120Hz 实时景深前景直通 Messenger（挂在 SystemUI 主线程 Handler，零 Bundle 分配）
    private val depthSyncHandler = Handler(Looper.getMainLooper()) { msg ->
        when (msg.what) {
            RasterWallpaperService.MSG_DEPTH_FRAME -> {
                handleDepthFrameMessage(msg.arg1, msg.arg2)
                true
            }
            RasterWallpaperService.MSG_DEPTH_HIDE -> {
                hideDepthOverlay()
                true
            }
            else -> false
        }
    }
    private val depthSyncMessenger = Messenger(depthSyncHandler)

    fun init(lpparam: XC_LoadPackage.LoadPackageParam) {
        if (!initialized.compareAndSet(false, true)) return
        sysUiClassLoader = lpparam.classLoader
        processStartMs = System.currentTimeMillis()
        val initCfg = RasterConfig.readLatestFromDisk()
        initialRestartStamp = initCfg.restartStamp
        lastProbeRequestStamp = initCfg.probeRequestStamp
        syncConfigFlags(initCfg)
        RasterConfig.readLatestActiveSlotFromDisk()?.let { activeSlot = it }

        // 异步预热全槽位缓存，绝不在 handleLoadPackage 同步阻塞 SystemUI 启动或 LSPosed 注入
        refreshAllSlotsCacheAsync(triggerHonorColorPick = false)

        writeActivation("bridge_v${BuildConfig.VERSION_NAME}_ready")
        log(
            "=== HonorAliveRaster Bridge v${BuildConfig.VERSION_NAME} loaded in com.android.systemui " +
                "(device=${Build.MODEL}, display=${Build.DISPLAY}, sdk=${Build.VERSION.SDK_INT}) ===",
        )

        hookStateController(lpparam.classLoader)
        hookKeyguardViewMediator(lpparam.classLoader)
        hookFullScreenAodController(lpparam.classLoader)
        hookHwKeyguardBottomArea(lpparam.classLoader)
        hookClockVisibilityGuard(lpparam.classLoader)
        hookMusicKeyguard(lpparam.classLoader)
        hookKeyguardWallpaper(lpparam.classLoader)
        hookBottomToolIconContrast(lpparam.classLoader)
        hookShadeWindow(lpparam.classLoader)
        scheduleConfigPoller()
    }

    private fun syncConfigFlags(cfg: RasterConfig.Config) {
        aliveEnabled = cfg.aliveEnabled
        aliveClockTakeover = cfg.aliveClockEnabled
        depthEnabled = cfg.depthEnabled
        depthClockOcclude = cfg.depthClockOcclude
        depthParallaxStrength = cfg.depthParallaxStrength.coerceIn(0f, 1f)
        val arr = BooleanArray(RasterConfig.MAX_SLOTS) { i -> cfg.depthSlotEnabled.getOrElse(i) { true } }
        depthSlotEnabled = arr
    }

    private fun currentSharpBitmap(): Bitmap? {
        val idx = activeSlot.index.coerceIn(0, RasterConfig.MAX_SLOTS - 1)
        slotSharpBitmaps[idx]?.takeIf { !it.isRecycled }?.let { return it }
        return slotSharpBitmaps.firstOrNull { it != null && !it.isRecycled }
    }

    private fun currentBlurBitmap(): Bitmap? {
        val idx = activeSlot.index.coerceIn(0, RasterConfig.MAX_SLOTS - 1)
        slotBlurBitmaps[idx]?.takeIf { !it.isRecycled }?.let { return it }
        return slotBlurBitmaps.firstOrNull { it != null && !it.isRecycled }
    }

    private fun getOrCreateSharpDrawable(ctx: Context): BitmapDrawable? {
        val idx = activeSlot.index.coerceIn(0, RasterConfig.MAX_SLOTS - 1)
        val sharp = slotSharpBitmaps[idx]?.takeIf { !it.isRecycled }
            ?: slotSharpBitmaps.firstOrNull { it != null && !it.isRecycled }
            ?: return null
        val targetIdx = if (slotSharpBitmaps[idx] === sharp) idx else slotSharpBitmaps.indexOfFirst { it === sharp }
        if (targetIdx < 0) return BitmapDrawable(ctx.resources, sharp)
        val existing = slotSharpDrawables[targetIdx]
        if (existing != null && existing.bitmap === sharp) {
            return existing
        }
        val created = BitmapDrawable(ctx.resources, sharp)
        slotSharpDrawables[targetIdx] = created
        return created
    }

    private fun isOurLiveWallpaperActive(ctx: Context?): Boolean {
        val c = ctx ?: appContext ?: return false
        val wm = runCatching { WallpaperManager.getInstance(c) }.getOrNull() ?: return false
        return runCatching {
            // MagicOS 11 支持主屏/锁屏双动态壁纸（mWhich=1 vs mWhich=2），
            // 锁屏侧必须按实际锁屏槽判定，避免仅主屏为本模块而锁屏为魔方或其他壁纸时发生双钩子冲突。
            val lockId = wm.getWallpaperId(WallpaperManager.FLAG_LOCK)
            val info = if (lockId > 0) {
                wm.getWallpaperInfo(WallpaperManager.FLAG_LOCK)
            } else {
                wm.getWallpaperInfo(WallpaperManager.FLAG_SYSTEM)
            } ?: return false
            info.packageName == BuildConfig.APPLICATION_ID &&
                info.serviceName == RasterWallpaperService::class.java.name
        }.getOrDefault(false)
    }

    private fun logHitOnce(tag: String) {
        if (loggedHits.add(tag)) {
            log("BLUR_HIT $tag (slot=${activeSlot.index})")
        }
    }

    private fun hookKeyguardWallpaper(cl: ClassLoader) {
        runCatching {
            val kwCls = XposedHelpers.findClass(KEYGUARD_WALLPAPER_CLASS, cl)

            XposedBridge.hookAllMethods(kwCls, "getCurrentBlurBitmapForBg", object : XC_MethodHook() {
                override fun afterHookedMethod(param: MethodHookParam) {
                    if (musicKeyguardActive || !isOurLiveWallpaperActive(appContext)) return
                    val blur = currentBlurBitmap()
                    if (blur != null && !blur.isRecycled) {
                        param.result = blur
                    }
                }
            })

            XposedBridge.hookAllMethods(kwCls, "getCurrentColorPickAndBlurWallpaper", object : XC_MethodHook() {
                override fun afterHookedMethod(param: MethodHookParam) {
                    if (musicKeyguardActive) return
                    val ctx = appContext ?: return
                    if (!isOurLiveWallpaperActive(ctx)) return
                    val sharp = currentSharpBitmap()
                    if (sharp != null && !sharp.isRecycled) {
                        param.result = BitmapDrawable(ctx.resources, sharp)
                    }
                }
            })

            log("Hooked $KEYGUARD_WALLPAPER_CLASS (blur/colorpick with music guard)")
        }.onFailure { log("KeyguardWallpaper hook skipped: ${it.message}") }

        // 拦截 KeyguardBlurUtils.blurBackground(Bitmap, Context, View, int)：
        // 非音乐锁屏且本模块为活动壁纸时，用当前停靠光栅图替换传入的旧壁纸 Bitmap，供荣耀原生模糊引擎给密码盘/通知虚化
        runCatching {
            val blurCls = XposedHelpers.findClass(KEYGUARD_BLUR_UTILS_CLASS, cl)
            XposedBridge.hookAllMethods(blurCls, "blurBackground", object : XC_MethodHook() {
                override fun beforeHookedMethod(param: MethodHookParam) {
                    if (musicKeyguardActive || !isOurLiveWallpaperActive(appContext)) return
                    if (param.args.isNotEmpty() && (param.args[0] == null || param.args[0] is Bitmap)) {
                        val sharp = currentSharpBitmap()
                        if (sharp != null && !sharp.isRecycled) {
                            param.args[0] = sharp
                        }
                    }
                }
            })
            log("Hooked $KEYGUARD_BLUR_UTILS_CLASS.blurBackground (music-guarded)")
        }.onFailure { log("KeyguardBlurUtils hook skipped: ${it.message}") }

        // 1. 密码输入界面（Bouncer）真根因：HwBackDropView -> HwMagazineView.updateWallpaperAndVisibility(inKeyguard, inBouncer=true)
        //    会取出旧静态壁纸 BokehDrawable 传入 setDrawableInner(Drawable)，再由 HwBackDropView.setRenderEffectInBouncer 做 GPU 模糊。
        //    常规锁屏（inBouncer=false）传入 null 时完全放行，绝不干扰实时液态玻璃折射！
        runCatching {
            val mgzCls = XposedHelpers.findClass(MAGAZINE_VIEW_CLASS, cl)
            XposedBridge.hookAllMethods(mgzCls, "setDrawableInner", object : XC_MethodHook() {
                override fun beforeHookedMethod(param: MethodHookParam) {
                    val view = param.thisObject as? View
                    if (view != null) magazineViewRef = WeakReference(view)
                    if (param.args.isEmpty() || param.args[0] == null) return
                    val ctx = view?.context ?: appContext ?: return
                    if (musicKeyguardActive || !isOurLiveWallpaperActive(ctx)) return
                    val replacement = getOrCreateSharpDrawable(ctx) ?: return
                    param.args[0] = replacement
                    log("BLUR_HIT HwMagazineView.setDrawableInner (slot=${activeSlot.index})")
                }
            })
            log("Hooked $MAGAZINE_VIEW_CLASS.setDrawableInner (non-null bouncer/standby only)")
        }.onFailure { log("HwMagazineView hook skipped: ${it.message}") }

        // 2. 锁屏展开通知全屏模糊背景：ShotBlurView.onShotBlurFinish() -> getKeyguardBitmap$1() -> getAppropriateBitmap()
        //    字节码已实证：仅在 state==1(KEYGUARD)/2(SHADE_LOCKED) 时采用 mKeyguardBitmap，解锁态 100% 不受干扰。
        runCatching {
            val shotCls = XposedHelpers.findClass(SHOT_BLUR_VIEW_CLASS, cl)
            if (shotCls.declaredMethods.any { it.name == "getKeyguardBitmap\$1" }) {
                XposedBridge.hookAllMethods(shotCls, "getKeyguardBitmap\$1", object : XC_MethodHook() {
                    override fun afterHookedMethod(param: MethodHookParam) {
                        val ctx = (param.thisObject as? View)?.context ?: appContext
                        if (musicKeyguardActive || !isOurLiveWallpaperActive(ctx)) return
                        val blur = currentBlurBitmap()
                        if (blur != null && !blur.isRecycled) {
                            param.result = blur
                            logHitOnce("ShotBlurView.getKeyguardBitmap$1")
                        }
                    }
                })
                log("Hooked $SHOT_BLUR_VIEW_CLASS.getKeyguardBitmap$1 (keyguard/shade_locked only)")
            }
        }.onFailure { log("ShotBlurView hook skipped: ${it.message}") }

        // 3. HnViewBlurControllerImpl 仅锁屏路径 + 锁屏通知实时液态玻璃折射解锁（v0.3.13）：
        //    - isSupportRealTimeBlurOnKeyguard()：真机 dumpsys + 字节码实证，第三方动态壁纸下此方法因
        //      isDynamicLockscreenWallpaper()==false 返回 false，导致锁屏通知卡片 mIsWindowBlur=false 回落旧壁纸；
        //      仅在非音乐锁屏且本模块激活时返回 true，让锁屏展开通知卡片与时钟/锁屏岛一样开启原生 GPU 实时折射！
        //      （解锁后的通知中心与控制中心走 BackgroundStateProvider，完全不调用此方法，100% 不受影响。）
        runCatching {
            val ctrlCls = XposedHelpers.findClass(VIEW_BLUR_CTRL_CLASS, cl)
            if (ctrlCls.declaredMethods.any { it.name == "isSupportRealTimeBlurOnKeyguard" }) {
                XposedBridge.hookAllMethods(ctrlCls, "isSupportRealTimeBlurOnKeyguard", object : XC_MethodHook() {
                    override fun afterHookedMethod(param: MethodHookParam) {
                        hnViewBlurCtrlRef = WeakReference(param.thisObject)
                        if (musicKeyguardActive || !isOurLiveWallpaperActive(appContext)) return
                        param.result = true
                        logHitOnce("HnViewBlur.isSupportRealTimeBlurOnKeyguard=true")
                    }
                })
            }
            val blurGetters = listOf("getKeyguardBluredBitmap", "getWallpaperBitmap\$2")
            for (mName in blurGetters) {
                if (ctrlCls.declaredMethods.any { it.name == mName }) {
                    XposedBridge.hookAllMethods(ctrlCls, mName, object : XC_MethodHook() {
                        override fun afterHookedMethod(param: MethodHookParam) {
                            hnViewBlurCtrlRef = WeakReference(param.thisObject)
                            if (musicKeyguardActive || !isOurLiveWallpaperActive(appContext)) return
                            val blur = currentBlurBitmap()
                            if (blur != null && !blur.isRecycled) {
                                param.result = blur
                                logHitOnce("HnViewBlur.$mName")
                            }
                        }
                    })
                }
            }
            if (ctrlCls.declaredMethods.any { it.name == "getKeyguardBitmap" }) {
                XposedBridge.hookAllMethods(ctrlCls, "getKeyguardBitmap", object : XC_MethodHook() {
                    override fun afterHookedMethod(param: MethodHookParam) {
                        hnViewBlurCtrlRef = WeakReference(param.thisObject)
                        if (musicKeyguardActive || !isOurLiveWallpaperActive(appContext)) return
                        val sharp = currentSharpBitmap()
                        if (sharp != null && !sharp.isRecycled) {
                            param.result = sharp
                            logHitOnce("HnViewBlur.getKeyguardBitmap")
                        }
                    }
                })
            }
            if (ctrlCls.declaredMethods.any { it.name == "blurWallpaperBitmap" }) {
                XposedBridge.hookAllMethods(ctrlCls, "blurWallpaperBitmap", object : XC_MethodHook() {
                    override fun beforeHookedMethod(param: MethodHookParam) {
                        hnViewBlurCtrlRef = WeakReference(param.thisObject)
                        if (musicKeyguardActive || !isOurLiveWallpaperActive(appContext)) return
                        val sharp = currentSharpBitmap()
                        if (sharp == null || sharp.isRecycled) return
                        for (i in param.args.indices) {
                            if (param.args[i] is Bitmap) {
                                param.args[i] = sharp
                                logHitOnce("HnViewBlur.blurWallpaperBitmap")
                                break
                            }
                        }
                    }
                })
            }
            log("Hooked $VIEW_BLUR_CTRL_CLASS (keyguard realtime blur + keyguard-only getters)")
        }.onFailure { log("HnViewBlurControllerImpl hook skipped: ${it.message}") }
    }

    /**
     * 修正第三方动态壁纸下底部图标（手电筒/相机）与 HonorLockIsland 的深浅反色：
     * 仅在非音乐锁屏（reason != 100 且 !musicKeyguardActive）且本模块为活动壁纸时，
     * 按当前停靠光栅图底部区域实测亮度精准覆写 PairColor.textColor.textColor。
     */
    private fun hookBottomToolIconContrast(cl: ClassLoader) {
        runCatching {
            val iconCls = XposedHelpers.findClass(ICON_PROVIDER_CLASS, cl)
            XposedBridge.hookAllMethods(iconCls, "onColorUpdated", object : XC_MethodHook() {
                override fun beforeHookedMethod(param: MethodHookParam) {
                    val reason = param.args.getOrNull(1) as? Int ?: 0
                    if (reason == 100 || musicKeyguardActive) return
                    if (!isOurLiveWallpaperActive(appContext)) return
                    val pairColor = param.args.firstOrNull() ?: return

                    val bottomLuma = activeSlot.bottomLuma
                    val desiredColor = if (bottomLuma >= 0.54f) DARK_FG_COLOR else LIGHT_FG_COLOR
                    runCatching {
                        val textColorObj = XposedHelpers.getObjectField(pairColor, "textColor")
                        if (textColorObj != null) {
                            XposedHelpers.setIntField(textColorObj, "textColor", desiredColor)
                        }
                        val fgField = runCatching { XposedHelpers.getIntField(pairColor, "foregroundColor") }.getOrNull()
                        if (fgField != null && fgField != -1) {
                            XposedHelpers.setIntField(pairColor, "foregroundColor", desiredColor)
                        }
                    }
                }
            })
            log("Hooked $ICON_PROVIDER_CLASS.onColorUpdated (contrast-aware foreground)")
        }.onFailure { log("BottomToolIconDataProvider hook skipped: ${it.message}") }
    }

    private fun refreshAllSlotsCacheAsync(triggerHonorColorPick: Boolean) {
        RasterConfig.readLatestActiveSlotFromDisk()?.let { latest ->
            if (latest.updatedAt > activeSlot.updatedAt) {
                activeSlot = latest
            }
        }
        if (loadingCache) return
        loadingCache = true

        ioExecutor.execute {
            try {
                var updatedAny = false
                for (i in 0 until RasterConfig.MAX_SLOTS) {
                    val file = RasterConfig.resolveLatestSlotFile(i)
                    if (file != null) {
                        val mtime = file.lastModified()
                        if (slotFileMtimes[i] != mtime || slotSharpBitmaps[i] == null || slotBlurBitmaps[i] == null) {
                            val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                            BitmapFactory.decodeFile(file.absolutePath, opts)
                            if (opts.outWidth > 0 && opts.outHeight > 0) {
                                var sample = 1
                                while (opts.outWidth / (sample * 2) >= 360) sample *= 2
                                val sharp = BitmapFactory.decodeFile(
                                    file.absolutePath,
                                    BitmapFactory.Options().apply {
                                        inSampleSize = sample
                                        inPreferredConfig = Bitmap.Config.ARGB_8888
                                    },
                                )
                                if (sharp != null) {
                                    val blur = fastBoxBlur(sharp, radius = 14, passes = 3)
                                    slotSharpBitmaps[i] = sharp
                                    slotBlurBitmaps[i] = blur
                                    slotSharpDrawables[i] = null
                                    slotFileMtimes[i] = mtime
                                    updatedAny = true
                                    log("Cached slot=$i (${sharp.width}x${sharp.height})")
                                }
                            }
                        }
                    }

                    // 同步加载前景主体抠图（slot_i.fg，ARGB_8888 约 720px 宽，供时钟上方景深层零延迟使用）
                    val fgFile = RasterConfig.resolveLatestSlotFgFile(i)
                    if (fgFile != null) {
                        val fgMtime = fgFile.lastModified()
                        if (slotFgFileMtimes[i] != fgMtime || slotFgBitmaps[i] == null) {
                            val fgOpts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                            BitmapFactory.decodeFile(fgFile.absolutePath, fgOpts)
                            if (fgOpts.outWidth > 0 && fgOpts.outHeight > 0) {
                                var fgSample = 1
                                while (fgOpts.outWidth / (fgSample * 2) >= 720) fgSample *= 2
                                val fgBmp = BitmapFactory.decodeFile(
                                    fgFile.absolutePath,
                                    BitmapFactory.Options().apply {
                                        inSampleSize = fgSample
                                        inPreferredConfig = Bitmap.Config.ARGB_8888
                                    },
                                )
                                if (fgBmp != null) {
                                    slotFgBitmaps[i] = fgBmp
                                    slotFgFileMtimes[i] = fgMtime
                                    log("Cached fg=$i (${fgBmp.width}x${fgBmp.height})")
                                    mainHandler.post { depthOverlayRef?.get()?.invalidate() }
                                }
                            }
                        }
                    } else if (slotFgBitmaps[i] != null) {
                        slotFgBitmaps[i] = null
                        slotFgFileMtimes[i] = -1L
                        mainHandler.post { depthOverlayRef?.get()?.invalidate() }
                    }
                }
                if (updatedAny && triggerHonorColorPick) {
                    mainHandler.post {
                        triggerHonorColorPickRefresh()
                        triggerBlurDecisionRefresh()
                    }
                }
            } catch (t: Throwable) {
                log("refreshAllSlotsCacheAsync err: ${t.message}")
            } finally {
                loadingCache = false
            }
        }
    }

    private fun refreshLiveMagazineViewIfVisible() {
        val mgz = magazineViewRef?.get() ?: return
        val ctx = mgz.context ?: appContext ?: return
        if (musicKeyguardActive || !isOurLiveWallpaperActive(ctx)) return
        runCatching {
            val imgView = XposedHelpers.getObjectField(mgz, "mImageView") as? View ?: return
            if (imgView.visibility == View.VISIBLE) {
                val drawable = getOrCreateSharpDrawable(ctx) ?: return
                XposedHelpers.callMethod(imgView, "setImageDrawable", drawable)
            }
        }
    }

    private fun triggerBlurDecisionRefresh() {
        val ctx = appContext ?: return
        val cl = sysUiClassLoader ?: return
        if (!isOurLiveWallpaperActive(ctx)) return
        runCatching {
            val engineCls = XposedHelpers.findClass(BLUR_DECISION_ENGINE_CLASS, cl)
            val inst = XposedHelpers.callStaticMethod(engineCls, "getInstance", ctx) ?: return
            XposedHelpers.callMethod(inst, "onStateChange")
        }
    }

    private fun triggerHonorColorPickRefresh() {
        val ctx = appContext ?: return
        val cl = sysUiClassLoader ?: return
        if (musicKeyguardActive || !isOurLiveWallpaperActive(ctx)) return
        runCatching {
            val kwCls = XposedHelpers.findClass(KEYGUARD_WALLPAPER_CLASS, cl)
            val inst = XposedHelpers.callStaticMethod(kwCls, "getInst", ctx) ?: return
            XposedHelpers.callMethod(inst, "fixColorPickAndBlurWallpaper")
            log("Triggered KeyguardWallpaper.fixColorPickAndBlurWallpaper()")
        }.onFailure {
            log("fixColorPickAndBlurWallpaper skipped: ${it.message}")
        }
        // 同步刷新 HnViewBlurControllerImpl.mWallpaperBitmap（仅锁屏壁纸模糊缓存，不碰解锁面板）
        val sharp = currentSharpBitmap()
        val blurCtrl = hnViewBlurCtrlRef?.get()
        if (sharp != null && !sharp.isRecycled && blurCtrl != null) {
            runCatching {
                XposedHelpers.callMethod(blurCtrl, "blurWallpaperBitmap", ctx, sharp)
            }
        }
    }

    /** 轻量级纯 Java/Kotlin 盒式模糊（多次迭代逼近高斯模糊，在 360px 缩略图上耗时 < 15ms）。 */
    private fun fastBoxBlur(src: Bitmap, radius: Int, passes: Int): Bitmap {
        val w = src.width
        val h = src.height
        val pix = IntArray(w * h)
        src.getPixels(pix, 0, w, 0, 0, w, h)
        val tmp = IntArray(w * h)
        val div = radius * 2 + 1

        repeat(passes) {
            // Horizontal pass
            for (y in 0 until h) {
                val row = y * w
                var rSum = 0; var gSum = 0; var bSum = 0
                for (i in -radius..radius) {
                    val p = pix[row + i.coerceIn(0, w - 1)]
                    rSum += (p shr 16) and 0xFF
                    gSum += (p shr 8) and 0xFF
                    bSum += p and 0xFF
                }
                for (x in 0 until w) {
                    tmp[row + x] = (0xFF shl 24) or ((rSum / div) shl 16) or ((gSum / div) shl 8) or (bSum / div)
                    val outP = pix[row + (x - radius).coerceIn(0, w - 1)]
                    val inP = pix[row + (x + radius + 1).coerceIn(0, w - 1)]
                    rSum += ((inP shr 16) and 0xFF) - ((outP shr 16) and 0xFF)
                    gSum += ((inP shr 8) and 0xFF) - ((outP shr 8) and 0xFF)
                    bSum += (inP and 0xFF) - (outP and 0xFF)
                }
            }
            // Vertical pass
            for (x in 0 until w) {
                var rSum = 0; var gSum = 0; var bSum = 0
                for (i in -radius..radius) {
                    val p = tmp[i.coerceIn(0, h - 1) * w + x]
                    rSum += (p shr 16) and 0xFF
                    gSum += (p shr 8) and 0xFF
                    bSum += p and 0xFF
                }
                for (y in 0 until h) {
                    pix[y * w + x] = (0xFF shl 24) or ((rSum / div) shl 16) or ((gSum / div) shl 8) or (bSum / div)
                    val outP = tmp[(y - radius).coerceIn(0, h - 1) * w + x]
                    val inP = tmp[(y + radius + 1).coerceIn(0, h - 1) * w + x]
                    rSum += ((inP shr 16) and 0xFF) - ((outP shr 16) and 0xFF)
                    gSum += ((inP shr 8) and 0xFF) - ((outP shr 8) and 0xFF)
                    bSum += (inP and 0xFF) - (outP and 0xFF)
                }
            }
        }
        return Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).apply {
            setPixels(pix, 0, w, 0, 0, w, h)
        }
    }

    private fun hookStateController(cl: ClassLoader) {
        runCatching {
            val stateCls = XposedHelpers.findClass(STATE_CLASS, cl)
            XposedBridge.hookAllMethods(stateCls, "setState", object : XC_MethodHook() {
                override fun afterHookedMethod(param: MethodHookParam) {
                    stateCtrlRef = WeakReference(param.thisObject)
                    val newState = param.args.firstOrNull() as? Int ?: return
                    val prev = currentState
                    currentState = newState
                    refreshDozeFromController(param.thisObject)
                    if (newState != 1) musicKeyguardActive = false
                    if (prev != newState) {
                        log("Bridge state: $prev -> $newState (${stateName(newState)}), dozing=$currentDozing, dozeTarget=$currentDozeTarget")
                        pushBridgeState("setState_$newState", force = true)
                        if (newState == 1) {
                            refreshAllSlotsCacheAsync(triggerHonorColorPick = true)
                            mainHandler.postDelayed({ triggerBlurDecisionRefresh() }, 120L)
                            scheduleClockWidgetsWatchdog("setState_KEYGUARD")
                        }
                    }
                }
            })

            if (stateCls.declaredMethods.any { it.name == "setDozeAmountInternal" }) {
                XposedBridge.hookAllMethods(stateCls, "setDozeAmountInternal", object : XC_MethodHook() {
                    override fun afterHookedMethod(param: MethodHookParam) {
                        stateCtrlRef = WeakReference(param.thisObject)
                        val amt = param.args.firstOrNull() as? Float ?: return
                        val prevAmt = currentDozeAmount
                        val prevTarget = currentDozeTarget
                        val prevDozing = currentDozing
                        currentDozeAmount = amt
                        refreshDozeFromController(param.thisObject)
                        if ((prevAmt < 0.05f) != (amt < 0.05f) ||
                            (prevTarget < 0.5f) != (currentDozeTarget < 0.5f) ||
                            prevDozing != currentDozing
                        ) {
                            pushBridgeState("dozeAmt", force = true)
                        }
                    }
                })
            }
            log("Hooked $STATE_CLASS")
        }.onFailure { log("ERROR hooking $STATE_CLASS: ${it.message}") }
    }

    /**
     * Hook KeyguardViewMediator（SystemUI.apk 实证）：
     * 在解锁动画首帧（startKeyguardExitAnimation / handleKeyguardDone）毫秒级推送 DESKTOP 态，
     * 不再苦等延迟 200-300ms 的 ACTION_USER_PRESENT，彻底消除锁屏→桌面转场卡顿断层。
     */
    private fun hookKeyguardViewMediator(cl: ClassLoader) {
        runCatching {
            val kvmCls = XposedHelpers.findClass(KEYGUARD_MEDIATOR_CLASS, cl)

            if (kvmCls.declaredMethods.any { it.name == "startKeyguardExitAnimation" }) {
                XposedBridge.hookAllMethods(kvmCls, "startKeyguardExitAnimation", object : XC_MethodHook() {
                    override fun beforeHookedMethod(param: MethodHookParam) {
                        currentState = 0
                        inFullScreenAod = false
                        currentDozing = false
                        musicKeyguardActive = false
                        mainHandler.post { hideDepthOverlay() }
                        pushBridgeState("kvm_exit_anim", force = true)
                    }
                })
            }

            if (kvmCls.declaredMethods.any { it.name == "handleKeyguardDone" }) {
                XposedBridge.hookAllMethods(kvmCls, "handleKeyguardDone", object : XC_MethodHook() {
                    override fun beforeHookedMethod(param: MethodHookParam) {
                        currentState = 0
                        inFullScreenAod = false
                        currentDozing = false
                        musicKeyguardActive = false
                        mainHandler.post { hideDepthOverlay() }
                        pushBridgeState("kvm_done", force = true)
                    }
                })
            }

            if (kvmCls.declaredMethods.any { it.name == "onStartedWakingUp" }) {
                XposedBridge.hookAllMethods(kvmCls, "onStartedWakingUp", object : XC_MethodHook() {
                    override fun beforeHookedMethod(param: MethodHookParam) {
                        screenInteractive = true
                        screenTurningOff = false
                        inFullScreenAod = false
                        if (currentState != 0) {
                            mainHandler.post { suppressHonorAodScrimIfAlive(fsaCtrlRef?.get()) }
                            pushBridgeState("kvm_wake", force = true)
                            scheduleClockWidgetsWatchdog("kvm_wake")
                        }
                    }
                })
            }

            if (kvmCls.declaredMethods.any { it.name == "onFinishedGoingToSleep" }) {
                XposedBridge.hookAllMethods(kvmCls, "onFinishedGoingToSleep", object : XC_MethodHook() {
                    override fun beforeHookedMethod(param: MethodHookParam) {
                        screenInteractive = false
                        screenTurningOff = true
                        inFullScreenAod = true
                        mainHandler.post { hideDepthOverlay() }
                        pushBridgeState("kvm_sleep", force = true)
                    }
                })
            }

            log("Hooked $KEYGUARD_MEDIATOR_CLASS (zero-latency wake/unlock feedforward)")
        }.onFailure { log("KeyguardViewMediator hook skipped: ${it.message}") }
    }

    /**
     * Hook MagicOS 11 全屏息屏动画控制器（FullScreenAodAnimationController，字节码实证）：
     * 1. 精准感知全屏息屏 AOD ↔ 锁屏亮屏切换，驱动二期 Alive 三态一镜到底实时开屏光影；
     * 2. 修复解锁直进桌面后 enterLockScreenWithAnimator 延迟 60ms 触发导致状态被反拉的卡顿根因；
     * 3. 唤醒后运行看门狗防止时钟/小组件卡在透明态，并在启用自绘 Alive 时钟时精准隐藏原生时钟防重影。
     */
    private fun hookFullScreenAodController(cl: ClassLoader) {
        runCatching {
            val fsaCls = XposedHelpers.findClass(FULLSCREEN_AOD_CTRL_CLASS, cl)

            XposedBridge.hookAllMethods(fsaCls, "onKeyguardFinishInflate", object : XC_MethodHook() {
                override fun afterHookedMethod(param: MethodHookParam) {
                    fsaCtrlRef = WeakReference(param.thisObject)
                    val ba = param.args.firstOrNull() as? ViewGroup
                    if (ba != null) {
                        bottomAreaRef = WeakReference(ba)
                        mainHandler.post { ensureDepthOverlayAttached(ba) }
                    }
                    mainHandler.post { applyNativeClockTakeoverIfNeeded() }
                }
            })

            XposedBridge.hookAllMethods(fsaCls, "enterFullScreenAodWithAnimator", object : XC_MethodHook() {
                override fun afterHookedMethod(param: MethodHookParam) {
                    fsaCtrlRef = WeakReference(param.thisObject)
                    if (!inFullScreenAod) {
                        inFullScreenAod = true
                        log("Bridge FSA: enterFullScreenAodWithAnimator")
                        pushBridgeState("fsa_enter", force = true)
                    }
                    mainHandler.post {
                        hideDepthOverlay()
                        applyNativeClockTakeoverIfNeeded()
                    }
                }
            })

            XposedBridge.hookAllMethods(fsaCls, "onStartedGoingToSleep", object : XC_MethodHook() {
                override fun afterHookedMethod(param: MethodHookParam) {
                    fsaCtrlRef = WeakReference(param.thisObject)
                    if (!inFullScreenAod) {
                        inFullScreenAod = true
                        pushBridgeState("fsa_sleep", force = true)
                    }
                    mainHandler.post { hideDepthOverlay() }
                }
            })

            XposedBridge.hookAllMethods(fsaCls, "enterLockScreenWithAnimator", object : XC_MethodHook() {
                override fun afterHookedMethod(param: MethodHookParam) {
                    fsaCtrlRef = WeakReference(param.thisObject)
                    inFullScreenAod = false
                    screenTurningOff = false
                    suppressHonorAodScrimIfAlive(param.thisObject)
                    // 关键防卡顿：指纹直解到桌面（currentState == 0）时，荣耀会延迟 50-90ms 才回调此方法，
                    // 绝不能再反拉回锁屏态！
                    if (currentState != 0) {
                        log("Bridge FSA: enterLockScreenWithAnimator")
                        pushBridgeState("fsa_exit_ls", force = true)
                        scheduleClockWidgetsWatchdog("fsa_enter_ls")
                    }
                    mainHandler.post { applyNativeClockTakeoverIfNeeded() }
                }
            })

            XposedBridge.hookAllMethods(fsaCls, "doBrightenWallpaperAnimationIfNeeded", object : XC_MethodHook() {
                override fun afterHookedMethod(param: MethodHookParam) {
                    fsaCtrlRef = WeakReference(param.thisObject)
                    inFullScreenAod = false
                    screenTurningOff = false
                    suppressHonorAodScrimIfAlive(param.thisObject)
                    if (currentState != 0) {
                        pushBridgeState("fsa_brighten", force = true)
                        scheduleClockWidgetsWatchdog("fsa_brighten")
                    }
                    mainHandler.post { applyNativeClockTakeoverIfNeeded() }
                }
            })

            if (fsaCls.declaredMethods.any { it.name == "setScrimViewAlpha" }) {
                XposedBridge.hookAllMethods(fsaCls, "setScrimViewAlpha", object : XC_MethodHook() {
                    override fun afterHookedMethod(param: MethodHookParam) {
                        fsaCtrlRef = WeakReference(param.thisObject)
                        if (isInteractiveNow() && !inFullScreenAod) {
                            suppressHonorAodScrimIfAlive(param.thisObject)
                        }
                    }
                })
            }

            XposedBridge.hookAllMethods(fsaCls, "enterFsaOrLsNoAnimator", object : XC_MethodHook() {
                override fun afterHookedMethod(param: MethodHookParam) {
                    fsaCtrlRef = WeakReference(param.thisObject)
                    val toAod = param.args.firstOrNull() as? Boolean ?: return
                    inFullScreenAod = toAod
                    log("Bridge FSA: enterFsaOrLsNoAnimator(toAod=$toAod)")
                    if (toAod) {
                        mainHandler.post { hideDepthOverlay() }
                    } else {
                        suppressHonorAodScrimIfAlive(param.thisObject)
                    }
                    if (toAod || currentState != 0) {
                        pushBridgeState("fsa_noanim_$toAod", force = true)
                    }
                    if (!toAod && currentState != 0) {
                        scheduleClockWidgetsWatchdog("fsa_noanim_ls")
                    }
                    mainHandler.post { applyNativeClockTakeoverIfNeeded() }
                }
            })

            log("Hooked $FULLSCREEN_AOD_CTRL_CLASS (AOD 3-state bridge + scrim suppress + clock watchdog)")
        }.onFailure { log("FullScreenAodAnimationController hook skipped: ${it.message}") }
    }

    /**
     * Hook HwKeyguardBottomArea（荣耀原生锁屏时钟 + 小组件 + 景深前景容器）：
     * 1. 挂载与荣耀原生 foreground_viewpager 同 Z-order（时钟上方、小组件/通知/锁屏岛下方）的景深前景层；
     * 2. 在无动画/打断切回锁屏时触发深度时钟修复，杜绝“只有小组件没有时钟”。
     */
    private fun hookHwKeyguardBottomArea(cl: ClassLoader) {
        runCatching {
            val baCls = XposedHelpers.findClass(BOTTOM_AREA_CLASS, cl)
            val attachMethods = listOf("onFinishInflate", "onInfoViewInflated", "onAttachedToWindow")
            for (m in attachMethods) {
                if (baCls.declaredMethods.any { it.name == m }) {
                    XposedBridge.hookAllMethods(baCls, m, object : XC_MethodHook() {
                        override fun afterHookedMethod(param: MethodHookParam) {
                            val vg = param.thisObject as? ViewGroup ?: return
                            bottomAreaRef = WeakReference(vg)
                            mainHandler.post { ensureDepthOverlayAttached(vg) }
                        }
                    })
                }
            }
            if (baCls.declaredMethods.any { it.name == "enterFSAOrLSNoAnimator" }) {
                XposedBridge.hookAllMethods(baCls, "enterFSAOrLSNoAnimator", object : XC_MethodHook() {
                    override fun afterHookedMethod(param: MethodHookParam) {
                        val vg = param.thisObject as? ViewGroup ?: return
                        bottomAreaRef = WeakReference(vg)
                        val toAod = param.args.firstOrNull() as? Boolean ?: false
                        if (!toAod && currentState == 1) {
                            scheduleClockWidgetsWatchdog("ba_noanim_ls")
                        }
                    }
                })
            }
            log("Hooked $BOTTOM_AREA_CLASS (depth foreground layer + clock recovery)")
        }.onFailure { log("HwKeyguardBottomArea hook skipped: ${it.message}") }
    }

    /**
     * 锁屏时钟实时护航 Hook（根治“亮屏锁屏后只有小组件没有时钟”）：
     * 当处于正常亮屏锁屏（非 AOD、非密码盘、非音乐锁屏、未启用自绘时钟）且小组件容器已可见时，
     * 直接拦截荣耀残留 AOD 退场动画把 KgInfoViewContainer 或 ClockViewLayout 误设为透明/隐藏。
     */
    private fun hookClockVisibilityGuard(cl: ClassLoader) {
        val guardClasses = listOf(KG_INFO_CONTAINER_CLASS, CLOCK_VIEW_LAYOUT_CLASS)
        for (clsName in guardClasses) {
            runCatching {
                val cls = XposedHelpers.findClass(clsName, cl)
                val shortName = clsName.substringAfterLast('.')
                XposedBridge.hookAllMethods(cls, "setAlpha", object : XC_MethodHook() {
                    override fun beforeHookedMethod(param: MethodHookParam) {
                        val targetAlpha = param.args.firstOrNull() as? Float ?: return
                        if (targetAlpha >= 0.08f) return
                        if (!shouldGuardNativeClockNow()) return
                        param.args[0] = 1f
                        logHitOnce("CLOCK_GUARD_ALPHA_$shortName")
                    }
                })
                XposedBridge.hookAllMethods(cls, "setVisibility", object : XC_MethodHook() {
                    override fun beforeHookedMethod(param: MethodHookParam) {
                        val vis = param.args.firstOrNull() as? Int ?: return
                        if (vis == View.VISIBLE) return
                        if (!shouldGuardNativeClockNow()) return
                        param.args[0] = View.VISIBLE
                        logHitOnce("CLOCK_GUARD_VIS_$shortName")
                    }
                })
                log("Hooked $clsName (real-time lockscreen clock guard)")
            }.onFailure { log("$clsName clock guard skipped: ${it.message}") }
        }
    }

    /** 判定当前是否处于“小组件已展示但原生时钟绝不应被隐藏”的正常亮屏锁屏态。 */
    private fun shouldGuardNativeClockNow(): Boolean {
        val ctx = appContext ?: return false
        if (aliveClockTakeover || !isOurLiveWallpaperActive(ctx)) return false
        if (currentState != 1 || musicKeyguardActive || inFullScreenAod || currentDozing || screenTurningOff) return false
        if (!isInteractiveNow() || isBouncerShowingNow()) return false
        val ba = bottomAreaRef?.get() ?: return false
        val front = runCatching {
            XposedHelpers.getObjectField(ba, "mInfoViewContainerFront") as? View
        }.getOrNull() ?: return false
        return front.isAttachedToWindow && front.visibility == View.VISIBLE && front.alpha >= 0.25f
    }

    /**
     * 当 Alive 开启时，在 AOD → 锁屏唤醒期隐藏荣耀自带的重复渐亮黑幕（mScrimView / mLastScrimView），
     * 注意：绝不调用 brightenAlphaAnimator.cancel()，以免打断荣耀自身的动画结束回调导致锁屏时钟/容器卡在透明态！
     */
    private fun suppressHonorAodScrimIfAlive(ctrlObj: Any?) {
        if (!aliveEnabled || musicKeyguardActive) return
        val ctx = appContext ?: return
        if (!isOurLiveWallpaperActive(ctx)) return
        val ctrl = ctrlObj ?: fsaCtrlRef?.get() ?: return
        runCatching {
            for (f in listOf("mScrimView", "mLastScrimView")) {
                val scrim = runCatching { XposedHelpers.getObjectField(ctrl, f) as? View }.getOrNull() ?: continue
                if (scrim.alpha > 0.005f) scrim.alpha = 0f
                if (scrim.visibility == View.VISIBLE) scrim.visibility = View.INVISIBLE
            }
        }
    }

    private fun ensureDepthOverlayAttached(bottomArea: ViewGroup) {
        runCatching {
            val existing = bottomArea.findViewWithTag<View>(DEPTH_OVERLAY_TAG) as? DepthForegroundOverlayView
            if (existing != null) {
                depthOverlayRef = WeakReference(existing)
                return
            }
            val overlay = DepthForegroundOverlayView(bottomArea.context).apply {
                tag = DEPTH_OVERLAY_TAG
                visibility = View.GONE
            }
            val lp = RelativeLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT,
            )

            // 精准插在原生时钟（mInfoViewContainer / mClockViewLayout）正上方、锁屏小组件（mInfoViewContainerFront）下方
            val infoFront = runCatching {
                XposedHelpers.getObjectField(bottomArea, "mInfoViewContainerFront") as? View
            }.getOrNull()
            val infoMain = runCatching {
                XposedHelpers.getObjectField(bottomArea, "mInfoViewContainer") as? View
            }.getOrNull()
            val fgPager = bottomArea.findViewWithTag<View>("foreground_viewpager")

            val insertIdx = when {
                fgPager != null && fgPager.parent === bottomArea ->
                    (bottomArea.indexOfChild(fgPager) + 1).coerceIn(0, bottomArea.childCount)
                infoFront != null && infoFront.parent === bottomArea ->
                    bottomArea.indexOfChild(infoFront).coerceIn(0, bottomArea.childCount)
                infoMain != null && infoMain.parent === bottomArea ->
                    (bottomArea.indexOfChild(infoMain) + 1).coerceIn(0, bottomArea.childCount)
                else -> bottomArea.childCount
            }

            bottomArea.addView(overlay, insertIdx, lp)
            depthOverlayRef = WeakReference(overlay)
            log("Attached DepthForegroundOverlayView at zIndex=$insertIdx/${bottomArea.childCount} in HwKeyguardBottomArea")
        }.onFailure {
            log("ensureDepthOverlayAttached err: ${it.message}")
        }
    }

    private fun handleDepthFrameMessage(arg1: Int, arg2: Int) {
        val overlay = depthOverlayRef?.get() ?: run {
            bottomAreaRef?.get()?.let { ensureDepthOverlayAttached(it) }
            depthOverlayRef?.get()
        } ?: return

        val ctx = appContext
        val canShow = depthEnabled &&
            depthClockOcclude &&
            !aliveClockTakeover &&
            currentState == 1 &&
            !musicKeyguardActive &&
            !lastObstructed &&
            !inFullScreenAod &&
            !screenTurningOff &&
            isInteractiveNow() &&
            isOurLiveWallpaperActive(ctx)

        if (!canShow) {
            if (overlay.visibility != View.GONE) overlay.visibility = View.GONE
            return
        }

        val prog = (arg1 and 0xFFFF) / 10000f
        val tilt = (((arg1 ushr 16) and 0xFFFF) - 10000) / 10000f
        val scale = (arg2 and 0xFFFF) / 10000f
        val visAlpha = ((arg2 ushr 16) and 0x3FF) / 1000f
        val count = ((arg2 ushr 26) and 0x7).coerceIn(0, RasterConfig.MAX_SLOTS)

        overlay.updateFrame(
            progress = prog.coerceIn(0f, 1f),
            tiltNorm = tilt.coerceIn(-1f, 1f),
            aliveScale = scale.coerceIn(0.85f, 1.65f),
            visAlpha = visAlpha.coerceIn(0f, 1f),
            slotCount = count,
            parallaxStrength = depthParallaxStrength,
        )
    }

    private fun hideDepthOverlay() {
        depthOverlayRef?.get()?.let { v ->
            if (v.visibility != View.GONE) {
                v.visibility = View.GONE
            }
        }
    }

    private fun scheduleClockWidgetsWatchdog(reason: String) {
        val check = Runnable { recoverClockAndWidgetsIfStuck(reason) }
        mainHandler.postDelayed(check, 140L)
        mainHandler.postDelayed(check, 380L)
        mainHandler.postDelayed(check, 820L)
        mainHandler.postDelayed(check, 1300L)
    }

    private fun isBouncerShowingNow(): Boolean {
        val win = windowRef?.get() ?: return false
        for (i in 0 until win.childCount) {
            val child = win.getChildAt(i)
            if (child is ViewGroup && child.visibility == View.VISIBLE && child.childCount > 0) {
                val first = child.getChildAt(0)
                if (first.javaClass.name == KEYGUARD_HOST_CLASS && first.visibility == View.VISIBLE) return true
            }
        }
        return false
    }

    private fun recoverViewTreeVisibility(root: View, maxDepth: Int, label: String, notes: MutableList<String>): Boolean {
        if (!root.isAttachedToWindow) return false
        var changed = false
        val stuckHidden = root.visibility != View.VISIBLE
        val stuckAlpha = root.alpha < 0.25f
        val stuckScale = root.scaleX < 0.25f || root.scaleY < 0.25f
        val stuckOffset = kotlin.math.abs(root.translationY) > 700f || kotlin.math.abs(root.translationX) > 700f
        if (stuckHidden || stuckAlpha || stuckScale || stuckOffset) {
            root.animate().cancel()
            if (stuckHidden) root.visibility = View.VISIBLE
            if (stuckAlpha) root.alpha = 1f
            if (stuckScale) {
                root.scaleX = 1f
                root.scaleY = 1f
            }
            if (stuckOffset) {
                root.translationX = 0f
                root.translationY = 0f
            }
            notes.add("$label(vis=$stuckHidden,a=$stuckAlpha,s=$stuckScale,off=$stuckOffset)")
            changed = true
        }
        if (maxDepth > 0 && root is ViewGroup) {
            for (i in 0 until root.childCount) {
                val c = root.getChildAt(i) ?: continue
                // 只修复时钟容器内的有效展示子节点，跳过明确用于 AOD 占位/blur dummy 的空视图
                val clsName = c.javaClass.simpleName
                if (clsName.contains("Dummy", ignoreCase = true) || clsName.contains("Aod", ignoreCase = true)) continue
                if (recoverViewTreeVisibility(c, maxDepth - 1, "$label/$clsName", notes)) {
                    changed = true
                }
            }
        }
        return changed
    }

    private fun recoverClockAndWidgetsIfStuck(reason: String) {
        runCatching {
            val ctx = appContext ?: return
            if (!isOurLiveWallpaperActive(ctx)) return
            if (!isInteractiveNow() || screenTurningOff || currentDozing || inFullScreenAod) return
            if (currentState != 1 || musicKeyguardActive || isBouncerShowingNow()) return

            val ctrl = fsaCtrlRef?.get() ?: runCatching {
                val cls = XposedHelpers.findClass(FULLSCREEN_AOD_CTRL_CLASS, sysUiClassLoader)
                XposedHelpers.callStaticMethod(cls, "getInst")
            }.getOrNull()

            if (aliveClockTakeover) {
                applyNativeClockTakeoverIfNeeded()
            }
            if (aliveEnabled) {
                suppressHonorAodScrimIfAlive(ctrl)
            }

            val notes = mutableListOf<String>()
            var clockWasStuck = false

            // 1. 检查 FullScreenAodAnimationController 持有的容器与时钟
            if (ctrl != null) {
                val fsaFields = if (aliveClockTakeover) {
                    listOf("infoViewContainer", "infoViewContainerFront")
                } else {
                    listOf("infoViewContainer", "infoViewContainerFront", "mClockLayout")
                }
                for (fieldName in fsaFields) {
                    val v = runCatching { XposedHelpers.getObjectField(ctrl, fieldName) as? View }.getOrNull() ?: continue
                    val depth = if (fieldName == "mClockLayout") 2 else 0
                    if (recoverViewTreeVisibility(v, depth, "fsa.$fieldName", notes)) {
                        if (fieldName == "mClockLayout" || fieldName == "infoViewContainer") clockWasStuck = true
                    }
                }
                for (scrimField in listOf("mScrimView", "mLastScrimView")) {
                    val scrim = runCatching { XposedHelpers.getObjectField(ctrl, scrimField) as? View }.getOrNull() ?: continue
                    if (scrim.isAttachedToWindow && scrim.visibility == View.VISIBLE && scrim.alpha > 0.20f) {
                        scrim.animate().cancel()
                        scrim.alpha = 0f
                        scrim.visibility = View.INVISIBLE
                        notes.add("fsa.$scrimField")
                    }
                }
            }

            // 2. 检查 HwKeyguardBottomArea 持有的 mClockViewLayout / mClockViewLayoutFront 与残留 AOD 退场动画
            val ba = bottomAreaRef?.get()
            if (ba != null && ba.isAttachedToWindow) {
                // 若亮屏后仍有残留的“进入 AOD 淡出动画”在跑，立刻停止防反手把时钟拉透明
                for (aodAnimField in listOf("enterAODInfoViewContainerAnimation", "enterAODInfoViewContainerFrontAnimation")) {
                    val anim = runCatching { XposedHelpers.getObjectField(ba, aodAnimField) as? Animator }.getOrNull()
                    if (anim != null && anim.isRunning) {
                        anim.cancel()
                        notes.add("cancel.$aodAnimField")
                    }
                }
                if (ba.visibility != View.VISIBLE || ba.alpha < 0.25f) {
                    ba.animate().cancel()
                    ba.visibility = View.VISIBLE
                    ba.alpha = 1f
                    notes.add("ba.root")
                    clockWasStuck = true
                }
                val baFields = if (aliveClockTakeover) {
                    listOf("mInfoViewContainer", "mInfoViewContainerFront")
                } else {
                    listOf("mInfoViewContainer", "mInfoViewContainerFront", "mClockViewLayout", "mClockViewLayoutFront")
                }
                for (fieldName in baFields) {
                    val v = runCatching { XposedHelpers.getObjectField(ba, fieldName) as? View }.getOrNull() ?: continue
                    val depth = if (fieldName.contains("Clock")) 5 else 1
                    if (recoverViewTreeVisibility(v, depth, "ba.$fieldName", notes)) {
                        if (fieldName.contains("Clock") || fieldName == "mInfoViewContainer") clockWasStuck = true
                    }
                }
                // 同步检查 ClockViewLayout 内部的 mFrameLayout 及全部数字/日期子节点
                if (!aliveClockTakeover) {
                    val clockLayout = runCatching {
                        XposedHelpers.getObjectField(ba, "mClockViewLayout") as? View
                    }.getOrNull()
                    val innerFrame = if (clockLayout != null) {
                        runCatching { XposedHelpers.getObjectField(clockLayout, "mFrameLayout") as? View }.getOrNull()
                    } else null
                    if (innerFrame != null && recoverViewTreeVisibility(innerFrame, 5, "clock.mFrameLayout", notes)) {
                        clockWasStuck = true
                    }
                }
                if (clockWasStuck && !aliveClockTakeover) {
                    runCatching { XposedHelpers.callMethod(ba, "restoreClockLocationAndScale", false, false) }
                    runCatching {
                        val utilCls = XposedHelpers.findClass(KG_VIEW_UTILS_CLASS, sysUiClassLoader)
                        XposedHelpers.callStaticMethod(utilCls, "restoreViewState", ba)
                    }
                }
            }

            if (notes.isNotEmpty()) {
                log("AOD_WATCHDOG_RESTORED ($reason): ${notes.joinToString(", ")}")
            }
        }
    }

    private fun hookMusicKeyguard(cl: ClassLoader) {
        runCatching {
            val mkCls = XposedHelpers.findClass(MUSIC_KEYGUARD_CLASS, cl)
            XposedBridge.hookAllMethods(mkCls, "changeMode", object : XC_MethodHook() {
                override fun beforeHookedMethod(param: MethodHookParam) {
                    val modeName = param.args.firstOrNull()?.toString() ?: return
                    val enteringMusic = modeName.contains("MUSIC", ignoreCase = true)
                    if (musicKeyguardActive != enteringMusic) {
                        musicKeyguardActive = enteringMusic
                        log("Bridge musicKeyguard: $modeName (active=$enteringMusic)")
                        pushBridgeState("music_$modeName", force = true)
                        mainHandler.postDelayed({
                            triggerBlurDecisionRefresh()
                            if (!enteringMusic) triggerHonorColorPickRefresh()
                        }, 120L)
                    }
                }
            })
            log("Hooked $MUSIC_KEYGUARD_CLASS.changeMode")
        }.onFailure { log("MusicKeyguardController hook skipped: ${it.message}") }
    }

    private fun hookShadeWindow(cl: ClassLoader) {
        runCatching {
            val winCls = XposedHelpers.findClass(WINDOW_CLASS, cl)
            XposedBridge.hookAllMethods(winCls, "onAttachedToWindow", object : XC_MethodHook() {
                override fun afterHookedMethod(param: MethodHookParam) {
                    val view = param.thisObject as? ViewGroup ?: return
                    windowRef = WeakReference(view)
                    ensureSystemCallbacks(view.context.applicationContext)
                    refreshAllSlotsCacheAsync(triggerHonorColorPick = true)
                    pushBridgeState("window_attached", force = true)
                    mainHandler.postDelayed({ triggerBlurDecisionRefresh() }, 400L)
                }
            })
            XposedBridge.hookAllMethods(winCls, "onLayout", object : XC_MethodHook() {
                override fun afterHookedMethod(param: MethodHookParam) {
                    val view = param.thisObject as? ViewGroup ?: return
                    if (windowRef?.get() !== view) {
                        windowRef = WeakReference(view)
                        ensureSystemCallbacks(view.context.applicationContext)
                    }
                    if (currentState == 1 && isInteractiveNow()) {
                        val obs = computeObstructed(view)
                        if (obs != lastObstructed) {
                            lastObstructed = obs
                            if (obs) hideDepthOverlay()
                            pushBridgeState("obstructed_$obs", force = true)
                        }
                    }
                }
            })
            log("Hooked $WINDOW_CLASS (state observer only, zero injected views)")
        }.onFailure { log("ERROR hooking $WINDOW_CLASS: ${it.message}") }
    }

    private fun ensureSystemCallbacks(ctx: Context) {
        appContext = ctx
        if (receiversRegistered) return
        receiversRegistered = true
        runCatching {
            val pm = ctx.getSystemService(Context.POWER_SERVICE) as? PowerManager
            powerManager = pm
            screenInteractive = pm?.isInteractive ?: true

            val filter = IntentFilter().apply {
                addAction(Intent.ACTION_SCREEN_OFF)
                addAction(Intent.ACTION_SCREEN_ON)
                addAction(Intent.ACTION_USER_PRESENT)
            }
            ctx.registerReceiver(
                object : BroadcastReceiver() {
                    override fun onReceive(context: Context?, intent: Intent?) {
                        when (intent?.action) {
                            Intent.ACTION_SCREEN_OFF -> {
                                screenInteractive = false
                                screenTurningOff = true
                                inFullScreenAod = true
                                hideDepthOverlay()
                                pushBridgeState("SCREEN_OFF", force = true)
                            }
                            Intent.ACTION_SCREEN_ON -> {
                                screenInteractive = true
                                screenTurningOff = false
                                inFullScreenAod = false
                                suppressHonorAodScrimIfAlive(fsaCtrlRef?.get())
                                pushBridgeState("SCREEN_ON", force = true)
                                refreshAllSlotsCacheAsync(triggerHonorColorPick = false)
                                scheduleClockWidgetsWatchdog("SCREEN_ON")
                            }
                            Intent.ACTION_USER_PRESENT -> {
                                musicKeyguardActive = false
                                inFullScreenAod = false
                                hideDepthOverlay()
                                pushBridgeState("USER_PRESENT", force = true)
                            }
                        }
                    }
                },
                filter,
                Context.RECEIVER_NOT_EXPORTED,
            )

            // 接收来自 RasterWallpaperService 的毫秒级槽位切换广播（密码盘与反色即时跟随锁屏当前停靠图）
            val slotFilter = IntentFilter(RasterWallpaperService.ACTION_ACTIVE_SLOT_CHANGED)
            ctx.registerReceiver(
                object : BroadcastReceiver() {
                    override fun onReceive(context: Context?, intent: Intent?) {
                        if (intent?.action != RasterWallpaperService.ACTION_ACTIVE_SLOT_CHANGED) return
                        val idx = intent.getIntExtra(RasterWallpaperService.EXTRA_SLOT_INDEX, activeSlot.index)
                            .coerceIn(0, RasterConfig.MAX_SLOTS - 1)
                        val stamp = intent.getLongExtra(RasterWallpaperService.EXTRA_SLOT_STAMP, activeSlot.slotStamp)
                        val bLuma = intent.getFloatExtra(RasterWallpaperService.EXTRA_BOTTOM_LUMA, activeSlot.bottomLuma)
                        val tLuma = intent.getFloatExtra(RasterWallpaperService.EXTRA_TOP_LUMA, activeSlot.topLuma)
                        val ts = intent.getLongExtra(RasterWallpaperService.EXTRA_TS, System.currentTimeMillis())
                        val prevIdx = activeSlot.index
                        activeSlot = RasterConfig.ActiveSlot(
                            index = idx,
                            slotStamp = stamp,
                            bottomLuma = bLuma,
                            topLuma = tLuma,
                            updatedAt = ts,
                        )
                        if (prevIdx != idx) {
                            log("Active slot synced live: $prevIdx -> $idx (bottomLuma=${"%.2f".format(Locale.US, bLuma)})")
                            mainHandler.post {
                                refreshLiveMagazineViewIfVisible()
                                triggerHonorColorPickRefresh()
                            }
                        }
                    }
                },
                slotFilter,
                Context.RECEIVER_EXPORTED,
            )
            log("Bridge screen + active-slot receivers registered")
        }.onFailure { log("ERROR registering bridge receivers: ${it.message}") }
    }

    private fun pushBridgeState(reason: String, force: Boolean) {
        val ctx = appContext ?: return
        stateCtrlRef?.get()?.let { refreshDozeFromController(it) }
        val interactive = isInteractiveNow()
        val obs = windowRef?.get()?.let { computeObstructed(it) } ?: false
        lastObstructed = obs

        val effDozing = currentDozing || inFullScreenAod
        val effDozeAmt = if (inFullScreenAod) maxOf(currentDozeAmount, 1f) else currentDozeAmount
        val effDozeTarget = if (inFullScreenAod) 1f else currentDozeTarget

        val key = "$currentState|$effDozing|${effDozeAmt < 0.05f}|${effDozeTarget < 0.05f}|$musicKeyguardActive|$obs|$interactive|$screenTurningOff"
        if (!force && key == lastBroadcastKey) return
        lastBroadcastKey = key

        runCatching {
            val intent = Intent(RasterWallpaperService.ACTION_SYSUI_STATE).apply {
                setPackage(BuildConfig.APPLICATION_ID)
                // 使用前台高优先级广播队列，消除唤醒/解锁期 50-180ms 广播排队延迟
                addFlags(Intent.FLAG_RECEIVER_FOREGROUND)
                putExtra(RasterWallpaperService.EXTRA_STATE, currentState)
                putExtra(RasterWallpaperService.EXTRA_DOZING, effDozing)
                putExtra(RasterWallpaperService.EXTRA_DOZE_AMT, effDozeAmt)
                putExtra(RasterWallpaperService.EXTRA_DOZE_TARGET, effDozeTarget)
                putExtra(RasterWallpaperService.EXTRA_MUSIC_KEYGUARD, musicKeyguardActive)
                putExtra(RasterWallpaperService.EXTRA_OBSTRUCTED, obs)
                putExtra(RasterWallpaperService.EXTRA_INTERACTIVE, interactive)
                putExtra(RasterWallpaperService.EXTRA_TURNING_OFF, screenTurningOff)
                putExtra(RasterWallpaperService.EXTRA_TS, System.currentTimeMillis())
                putExtra(RasterWallpaperService.EXTRA_DEPTH_MESSENGER, depthSyncMessenger)
            }
            ctx.sendBroadcast(intent)
        }.onFailure {
            log("Bridge broadcast failed ($reason): ${it.message}")
        }
    }

    private fun computeObstructed(root: ViewGroup): Boolean {
        val ctx = root.context
        for (i in 0 until root.childCount) {
            val child = root.getChildAt(i)
            val idName = resolveIdName(ctx, child.id)
            if (idName == "blur" && child.visibility == View.VISIBLE && child.alpha > 0.05f) return true
            if (child is ViewGroup && child.visibility == View.VISIBLE && child.childCount > 0) {
                val first = child.getChildAt(0)
                if (first.javaClass.name == KEYGUARD_HOST_CLASS && first.visibility == View.VISIBLE) return true
            }
            if (idName == "notification_panel" && child is ViewGroup) {
                val aod = findDescendantByIdName(child, ctx, "aod_view_container", 3)
                if (aod != null && aod.visibility == View.VISIBLE && aod.alpha > 0.05f) return true
            }
        }
        return false
    }

    private fun findDescendantByIdName(group: ViewGroup, ctx: Context, targetId: String, maxDepth: Int): View? {
        if (maxDepth <= 0) return null
        for (i in 0 until group.childCount) {
            val c = group.getChildAt(i)
            if (resolveIdName(ctx, c.id) == targetId) return c
            if (c is ViewGroup && maxDepth > 1) {
                val found = findDescendantByIdName(c, ctx, targetId, maxDepth - 1)
                if (found != null) return found
            }
        }
        return null
    }

    private fun isInteractiveNow(): Boolean =
        runCatching { powerManager?.isInteractive ?: screenInteractive }.getOrDefault(screenInteractive)

    private fun refreshDozeFromController(ctrl: Any) {
        runCatching {
            currentDozing = XposedHelpers.getBooleanField(ctrl, "mIsDozing")
            currentDozeAmount = XposedHelpers.getFloatField(ctrl, "mDozeAmount")
            currentDozeTarget = XposedHelpers.getFloatField(ctrl, "mDozeAmountTarget")
        }
    }

    private fun scheduleConfigPoller() {
        val task = object : Runnable {
            override fun run() {
                runCatching {
                    val cfg = RasterConfig.readLatestFromDisk()
                    val now = System.currentTimeMillis()
                    val prevClockTakeover = aliveClockTakeover
                    syncConfigFlags(cfg)
                    if (cfg.aliveClockEnabled != prevClockTakeover) {
                        mainHandler.post { applyNativeClockTakeoverIfNeeded() }
                    }
                    if (!depthEnabled || !depthClockOcclude || aliveClockTakeover) {
                        mainHandler.post { hideDepthOverlay() }
                    }
                    if (cfg.restartStamp > initialRestartStamp &&
                        cfg.restartStamp > processStartMs - 2_000L &&
                        now - cfg.restartStamp in 0L..20_000L
                    ) {
                        log("Received fresh restartStamp=${cfg.restartStamp}, restarting SystemUI...")
                        Process.killProcess(Process.myPid())
                        return
                    }
                    if (cfg.probeRequestStamp > lastProbeRequestStamp && cfg.probeRequestStamp > 0L) {
                        lastProbeRequestStamp = cfg.probeRequestStamp
                        refreshAllSlotsCacheAsync(triggerHonorColorPick = true)
                        pushBridgeState("manual_probe", force = true)
                    }
                    // 检查磁盘照片文件或停靠图是否已更新（兜底补齐广播未覆盖的场景）
                    val latestSlot = RasterConfig.readLatestActiveSlotFromDisk()
                    if (latestSlot != null && latestSlot.updatedAt > activeSlot.updatedAt) {
                        val prevIdx = activeSlot.index
                        activeSlot = latestSlot
                        if (prevIdx != latestSlot.index) {
                            mainHandler.post {
                                refreshLiveMagazineViewIfVisible()
                                triggerHonorColorPickRefresh()
                            }
                        }
                    }
                    refreshAllSlotsCacheAsync(triggerHonorColorPick = false)
                    // 持续兜底：若处于正常亮屏锁屏态且原生时钟异常隐藏，巡检自动拉起
                    if (currentState == 1 && isInteractiveNow() && !inFullScreenAod && !screenTurningOff) {
                        recoverClockAndWidgetsIfStuck("poller")
                    }
                }
                mainHandler.postDelayed(this, 2_000L)
            }
        }
        mainHandler.postDelayed(task, 2_000L)
    }

    private fun applyNativeClockTakeoverIfNeeded() {
        runCatching {
            val ctx = appContext ?: return
            val ctrl = fsaCtrlRef?.get() ?: runCatching {
                val cls = XposedHelpers.findClass(FULLSCREEN_AOD_CTRL_CLASS, sysUiClassLoader)
                XposedHelpers.callStaticMethod(cls, "getInst")
            }.getOrNull() ?: return
            val clockLayout = runCatching { XposedHelpers.getObjectField(ctrl, "mClockLayout") as? View }.getOrNull()
                ?: return
            val shouldHideNative = aliveClockTakeover && isOurLiveWallpaperActive(ctx) && !musicKeyguardActive
            if (shouldHideNative) {
                if (clockLayout.alpha > 0.01f || clockLayout.visibility == View.VISIBLE) {
                    clockLayout.alpha = 0f
                    clockLayout.visibility = View.INVISIBLE
                }
            } else {
                if (clockLayout.visibility != View.VISIBLE && currentState == 1 && isInteractiveNow()) {
                    clockLayout.visibility = View.VISIBLE
                    clockLayout.alpha = 1f
                }
            }
        }
    }

    /**
     * 荣耀原生锁屏时钟上方的实时同步景深前景层：
     * - 仅绘制带透明通道的前景主体（slot_i.fg），严格不拦截任何触摸与焦点事件；
     * - 使用与 AliveGlRenderer.kt 完全一致的 CenterCrop + effScale + 3D 视差矩阵（按 rootView 全屏坐标对齐），
     *   确保压在荣耀原生时钟上的前景主体与底层壁纸亚像素级重合、摇晃切图全程跟手平滑交叉过渡。
     */
    private class DepthForegroundOverlayView(context: Context) : View(context) {
        private val paintA = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        private val paintB = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        private val drawMatrix = Matrix()
        private val locOnScreen = IntArray(2)
        private val rootLocOnScreen = IntArray(2)

        private var curProgress = 0f
        private var curTiltNorm = 0f
        private var curAliveScale = 1.06f
        private var curVisAlpha = 0f
        private var curSlotCount = 0
        private var curParallaxStrength = 0.58f

        init {
            isClickable = false
            isFocusable = false
            isFocusableInTouchMode = false
            importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
            setWillNotDraw(false)
            setLayerType(LAYER_TYPE_HARDWARE, null)
        }

        override fun onTouchEvent(event: MotionEvent?): Boolean = false

        fun updateFrame(
            progress: Float,
            tiltNorm: Float,
            aliveScale: Float,
            visAlpha: Float,
            slotCount: Int,
            parallaxStrength: Float,
        ) {
            curProgress = progress
            curTiltNorm = tiltNorm
            curAliveScale = aliveScale
            curVisAlpha = visAlpha
            curSlotCount = slotCount
            curParallaxStrength = parallaxStrength

            val hasAnyFg = (0 until slotCount.coerceAtMost(RasterConfig.MAX_SLOTS)).any { idx ->
                depthSlotEnabled.getOrElse(idx) { true } && slotFgBitmaps[idx]?.let { !it.isRecycled } == true
            }
            if (!hasAnyFg || visAlpha <= 0.01f) {
                if (visibility != GONE) visibility = GONE
                return
            }
            if (visibility != VISIBLE) visibility = VISIBLE
            alpha = visAlpha
            invalidate()
        }

        override fun onDraw(canvas: Canvas) {
            val count = curSlotCount.coerceIn(0, RasterConfig.MAX_SLOTS)
            if (count <= 0 || curVisAlpha <= 0.01f) return

            val root = rootView
            val fullW = (root?.width ?: width).coerceAtLeast(1).toFloat()
            val fullH = (root?.height ?: height).coerceAtLeast(1).toFloat()
            getLocationOnScreen(locOnScreen)
            if (root != null) {
                root.getLocationOnScreen(rootLocOnScreen)
            } else {
                rootLocOnScreen[0] = 0
                rootLocOnScreen[1] = 0
            }
            val offsetX = (rootLocOnScreen[0] - locOnScreen[0]).toFloat()
            val offsetY = (rootLocOnScreen[1] - locOnScreen[1]).toFloat()

            val lowIdx: Int
            val highIdx: Int
            val smoothAlpha: Float
            if (count >= 2) {
                val scaled = curProgress.coerceIn(0f, 1f) * (count - 1).toFloat()
                lowIdx = kotlin.math.floor(scaled).toInt().coerceIn(0, count - 2)
                highIdx = lowIdx + 1
                val rawT = (scaled - lowIdx).coerceIn(0f, 1f)
                smoothAlpha = rawT * rawT * (3f - 2f * rawT)
            } else {
                lowIdx = 0
                highIdx = 0
                smoothAlpha = 0f
            }

            val fgA = if (depthSlotEnabled.getOrElse(lowIdx) { true }) {
                slotFgBitmaps[lowIdx]?.takeIf { !it.isRecycled }
            } else null
            val fgB = if (highIdx != lowIdx && depthSlotEnabled.getOrElse(highIdx) { true }) {
                slotFgBitmaps[highIdx]?.takeIf { !it.isRecycled }
            } else null
            if (fgA == null && fgB == null) return

            val depthP = curParallaxStrength.coerceIn(0f, 1f)
            val safeOverscan = 1f + depthP * 0.052f
            val effScale = curAliveScale.coerceAtLeast(0.85f) * safeOverscan
            val shiftX = curTiltNorm * 0.032f * depthP
            val shiftY = -kotlin.math.abs(curTiltNorm) * 0.006f * depthP

            canvas.save()
            canvas.translate(offsetX, offsetY)

            if (fgA != null) {
                val aAlpha = ((1f - smoothAlpha) * 255f + 0.5f).toInt().coerceIn(0, 255)
                if (aAlpha > 1) {
                    buildAlignedMatrix(fgA, fullW, fullH, effScale, shiftX, shiftY)
                    paintA.alpha = if (highIdx == lowIdx) 255 else aAlpha
                    canvas.drawBitmap(fgA, drawMatrix, paintA)
                }
            }
            if (fgB != null && smoothAlpha > 0.004f) {
                val bAlpha = (smoothAlpha * 255f + 0.5f).toInt().coerceIn(0, 255)
                if (bAlpha > 1) {
                    buildAlignedMatrix(fgB, fullW, fullH, effScale, shiftX, shiftY)
                    paintB.alpha = bAlpha
                    canvas.drawBitmap(fgB, drawMatrix, paintB)
                }
            }

            canvas.restore()
        }

        private fun buildAlignedMatrix(
            bmp: Bitmap,
            fullW: Float,
            fullH: Float,
            effScale: Float,
            shiftX: Float,
            shiftY: Float,
        ) {
            val bw = bmp.width.coerceAtLeast(1).toFloat()
            val bh = bmp.height.coerceAtLeast(1).toFloat()
            val cropScale = maxOf(fullW / bw, fullH / bh)
            val totalScale = cropScale * effScale
            drawMatrix.reset()
            drawMatrix.postTranslate(-bw * 0.5f, -bh * 0.5f)
            drawMatrix.postScale(totalScale, totalScale)
            drawMatrix.postTranslate(
                fullW * 0.5f - shiftX * fullW * effScale,
                fullH * 0.5f - shiftY * fullH * effScale,
            )
        }
    }

    private fun resolveIdName(ctx: Context, id: Int): String {
        if (id == View.NO_ID || id == 0) return "none"
        return runCatching { ctx.resources.getResourceEntryName(id) }.getOrDefault("0x${id.toString(16)}")
    }

    private fun stateName(state: Int): String = when (state) {
        0 -> "SHADE"
        1 -> "KEYGUARD"
        2 -> "SHADE_LOCKED"
        else -> "UNKNOWN($state)"
    }

    private fun writeActivation(note: String) {
        runCatching {
            RasterConfig.BASE_DIR.mkdirs()
            RasterConfig.ACTIVATION_FILE.writeText(
                "${BuildConfig.VERSION_NAME}\n${System.currentTimeMillis()}\n$note\n",
            )
        }
    }

    private fun log(msg: String) {
        val line = "${timeFmt.format(Date())} $TAG $msg"
        runCatching { XposedBridge.log(line) }
        runCatching {
            val dir = RasterConfig.BASE_DIR
            if (!dir.exists()) dir.mkdirs()
            val file: File = RasterConfig.PROBE_LOG_FILE
            synchronized(this) {
                if (file.exists() && file.length() > MAX_LOG_BYTES) {
                    file.writeText(file.readText().takeLast((MAX_LOG_BYTES / 2).toInt()))
                }
                file.appendText("$line\n")
            }
        }
    }
}
