package io.github.yuxiximyxx.honortoolbox.aliveraster

import android.app.WallpaperManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.drawable.BitmapDrawable
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.os.Process
import android.view.View
import android.view.ViewGroup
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

    @Volatile private var currentState: Int = -1
    @Volatile private var currentDozing: Boolean = false
    @Volatile private var currentDozeAmount: Float = 0f
    @Volatile private var currentDozeTarget: Float = 0f
    @Volatile private var musicKeyguardActive: Boolean = false
    @Volatile private var screenInteractive: Boolean = true
    @Volatile private var screenTurningOff: Boolean = false
    @Volatile private var lastObstructed: Boolean = false

    @Volatile private var receiversRegistered: Boolean = false
    @Volatile private var processStartMs: Long = 0L
    @Volatile private var initialRestartStamp: Long = 0L
    @Volatile private var lastProbeRequestStamp: Long = 0L
    @Volatile private var lastBroadcastKey: String = ""

    // 全槽位轻量缓存（最多 4 张 ~360px 约 4MB，零延迟秒切密码盘与锁屏取色，不主动 recycle 防并发绘制崩）
    @Volatile private var activeSlot: RasterConfig.ActiveSlot = RasterConfig.ActiveSlot()
    private val slotSharpBitmaps = arrayOfNulls<Bitmap>(RasterConfig.MAX_SLOTS)
    private val slotBlurBitmaps = arrayOfNulls<Bitmap>(RasterConfig.MAX_SLOTS)
    private val slotSharpDrawables = arrayOfNulls<BitmapDrawable>(RasterConfig.MAX_SLOTS)
    private val slotFileMtimes = LongArray(RasterConfig.MAX_SLOTS) { -1L }
    @Volatile private var loadingCache: Boolean = false
    private val loggedHits = java.util.Collections.synchronizedSet(HashSet<String>())

    fun init(lpparam: XC_LoadPackage.LoadPackageParam) {
        sysUiClassLoader = lpparam.classLoader
        processStartMs = System.currentTimeMillis()
        val initCfg = RasterConfig.readLatestFromDisk()
        initialRestartStamp = initCfg.restartStamp
        lastProbeRequestStamp = initCfg.probeRequestStamp
        RasterConfig.readLatestActiveSlotFromDisk()?.let { activeSlot = it }

        // 异步预热全槽位缓存，绝不在 handleLoadPackage 同步阻塞 SystemUI 启动或 LSPosed 注入
        refreshAllSlotsCacheAsync(triggerHonorColorPick = false)

        writeActivation("bridge_v${BuildConfig.VERSION_NAME}_ready")
        log(
            "=== HonorAliveRaster Bridge v${BuildConfig.VERSION_NAME} loaded in com.android.systemui " +
                "(device=${Build.MODEL}, display=${Build.DISPLAY}, sdk=${Build.VERSION.SDK_INT}) ===",
        )

        hookStateController(lpparam.classLoader)
        hookMusicKeyguard(lpparam.classLoader)
        hookKeyguardWallpaper(lpparam.classLoader)
        hookBottomToolIconContrast(lpparam.classLoader)
        hookShadeWindow(lpparam.classLoader)
        scheduleConfigPoller()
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
            val info = wm.getWallpaperInfo(WallpaperManager.FLAG_SYSTEM) ?: return false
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
                    val file = RasterConfig.resolveLatestSlotFile(i) ?: continue
                    val mtime = file.lastModified()
                    if (slotFileMtimes[i] == mtime && slotSharpBitmaps[i] != null && slotBlurBitmaps[i] != null) {
                        continue
                    }
                    val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                    BitmapFactory.decodeFile(file.absolutePath, opts)
                    if (opts.outWidth <= 0 || opts.outHeight <= 0) continue
                    var sample = 1
                    while (opts.outWidth / (sample * 2) >= 360) sample *= 2
                    val sharp = BitmapFactory.decodeFile(
                        file.absolutePath,
                        BitmapFactory.Options().apply {
                            inSampleSize = sample
                            inPreferredConfig = Bitmap.Config.ARGB_8888
                        },
                    ) ?: continue
                    val blur = fastBoxBlur(sharp, radius = 14, passes = 3)
                    slotSharpBitmaps[i] = sharp
                    slotBlurBitmaps[i] = blur
                    slotSharpDrawables[i] = null
                    slotFileMtimes[i] = mtime
                    updatedAny = true
                    log("Cached slot=$i (${sharp.width}x${sharp.height})")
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
                        currentDozeAmount = amt
                        refreshDozeFromController(param.thisObject)
                        if ((prevAmt < 0.05f) != (amt < 0.05f)) {
                            pushBridgeState("dozeAmt", force = true)
                        }
                    }
                })
            }
            log("Hooked $STATE_CLASS")
        }.onFailure { log("ERROR hooking $STATE_CLASS: ${it.message}") }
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
                                pushBridgeState("SCREEN_OFF", force = true)
                            }
                            Intent.ACTION_SCREEN_ON -> {
                                screenInteractive = true
                                screenTurningOff = false
                                pushBridgeState("SCREEN_ON", force = true)
                                refreshAllSlotsCacheAsync(triggerHonorColorPick = false)
                            }
                            Intent.ACTION_USER_PRESENT -> {
                                musicKeyguardActive = false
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

        val key = "$currentState|$currentDozing|${currentDozeAmount < 0.05f}|${currentDozeTarget < 0.05f}|$musicKeyguardActive|$obs|$interactive|$screenTurningOff"
        if (!force && key == lastBroadcastKey) return
        lastBroadcastKey = key

        runCatching {
            val intent = Intent(RasterWallpaperService.ACTION_SYSUI_STATE).apply {
                setPackage(BuildConfig.APPLICATION_ID)
                putExtra(RasterWallpaperService.EXTRA_STATE, currentState)
                putExtra(RasterWallpaperService.EXTRA_DOZING, currentDozing)
                putExtra(RasterWallpaperService.EXTRA_DOZE_AMT, currentDozeAmount)
                putExtra(RasterWallpaperService.EXTRA_DOZE_TARGET, currentDozeTarget)
                putExtra(RasterWallpaperService.EXTRA_MUSIC_KEYGUARD, musicKeyguardActive)
                putExtra(RasterWallpaperService.EXTRA_OBSTRUCTED, obs)
                putExtra(RasterWallpaperService.EXTRA_INTERACTIVE, interactive)
                putExtra(RasterWallpaperService.EXTRA_TURNING_OFF, screenTurningOff)
                putExtra(RasterWallpaperService.EXTRA_TS, System.currentTimeMillis())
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
                }
                mainHandler.postDelayed(this, 2_000L)
            }
        }
        mainHandler.postDelayed(task, 2_000L)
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
