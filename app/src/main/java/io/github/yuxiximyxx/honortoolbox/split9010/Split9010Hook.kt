package io.github.yuxiximyxx.honortoolbox.split9010

import android.app.Application
import android.content.Context
import android.graphics.Rect
import android.os.Process
import android.os.SystemClock
import android.util.Log
import android.util.SparseArray
import de.robv.android.xposed.IXposedHookLoadPackage
import de.robv.android.xposed.XC_MethodHook
import de.robv.android.xposed.XposedBridge
import de.robv.android.xposed.XposedHelpers
import de.robv.android.xposed.callbacks.XC_LoadPackage
import io.github.yuxiximyxx.honortoolbox.BuildConfig
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

/**
 * 90:10 分屏（HonorSplit9010 v0.3.0 合入魔方，v1.18.0）：
 * 解锁荣耀直板内置的 ExternalOffscreenRatios 引擎——
 * 总开关开启且未熔断时将 HnShellConfig
 * .isHnExternalOffscreenEnable() 与 StageCoordinatorEx
 * .isSupportExternalOffscreenRatios() 返回 true，并同步
 * 静态字段突破 AOT 内联；双侧 90% 对称尺寸、50:50 复位、
 * 露边图标门控、旋转保持四个修正 hook 与三重熔断
 * （[Split9010SafetyGuard]）逐字移植自独立版，探针期
 * 遥测 hook 与 Provider 上报不迁（合入报告迁移建议）。
 * 配置走 stamp 文件现读（[Split9010Config]，与锁屏岛同
 * 通道口径），总开关与诊断日志全关时启动期零 hook、
 * 运行期关总开关即刻透传原厂。作用域仅
 * com.android.systemui（魔方已有，不新增作用域项）。
 */
class Split9010Hook : IXposedHookLoadPackage {

    private val installed = AtomicBoolean(false)
    private val startupChecked = AtomicBoolean(false)

    private val ioExecutor = Executors.newSingleThreadExecutor { r ->
        Thread(r, "split9010-io").apply { isDaemon = true }
    }

    @Volatile
    private var split9010EnabledCached: Boolean = true

    @Volatile
    private var showPeekIconCached: Boolean = false

    @Volatile
    private var diagLogEnabledCached: Boolean = false

    @Volatile
    private var lastConfigRefreshUptime = 0L

    @Volatile
    private var originalExtOffscreenField: Boolean = false

    @Volatile
    private var lastAppliedExtOffscreenField: Boolean? = null

    @Volatile
    private var lastAppliedIconFlag: Boolean? = null

    @Volatile
    private var originalIconFlag: Boolean = false

    override fun handleLoadPackage(lpparam: XC_LoadPackage.LoadPackageParam) {
        if (lpparam.packageName != Split9010Config.TARGET_PACKAGE) return
        if (lpparam.processName != Split9010Config.TARGET_PACKAGE) return
        if (!installed.compareAndSet(false, true)) return

        val pid = Process.myPid()
        XposedBridge.log("[${Split9010Config.TAG}] ENTRY LOADED v${BuildConfig.VERSION_NAME} pid=$pid")
        Log.i(Split9010Config.TAG, "ENTRY LOADED v${BuildConfig.VERSION_NAME} pid=$pid")

        // 第三重熔断预检：应急禁用文件存在时直接零 hook 返回
        if (Split9010SafetyGuard.isKillFilePresent(force = true)) {
            XposedBridge.log("[${Split9010Config.TAG}] Kill-file active at loadPackage; zero hooks installed.")
            return
        }

        Split9010SafetyGuard.setTripReporter {
            restoreStaticFlagsSafe(lpparam.classLoader)
        }

        val earlyCtx = resolveAppContext()
        if (earlyCtx != null) {
            if (startupChecked.compareAndSet(false, true) && !Split9010SafetyGuard.checkAndRecordStartup(earlyCtx)) {
                XposedBridge.log("[${Split9010Config.TAG}] Startup guard tripped; zero hooks installed.")
                return
            }
            refreshConfig(force = true)
            if (!split9010EnabledCached && !diagLogEnabledCached) {
                XposedBridge.log("[${Split9010Config.TAG}] All switches OFF; zero hooks installed.")
                return
            }
        }

        // 记录原始静态字段值以便熔断/关闭时无痕恢复
        originalExtOffscreenField = runCatching {
            val cfgCls = XposedHelpers.findClass("com.android.wm.shell.HnShellConfig", lpparam.classLoader)
            XposedHelpers.getStaticBooleanField(cfgCls, "IS_HN_EXTERNAL_OFFSCREEN_ENABLED")
        }.getOrDefault(false)
        originalIconFlag = runCatching {
            val atmCls = XposedHelpers.findClass("com.hihonor.android.app.HwActivityTaskManager", lpparam.classLoader)
            XposedHelpers.getStaticBooleanField(atmCls, "IS_SUPPORT_OFFSCREEN_ICON_SHOW")
        }.getOrDefault(false)

        // 同步静态字段（突破 SystemUI.odex AOT 内联读取 sget-boolean）+ 安装方法 hook
        syncStaticFlags(lpparam.classLoader)
        installRouteAHooks(lpparam.classLoader)
        installGuardHooks(lpparam.classLoader)

        // 延迟 3s 待 SystemUI/WMShell 初始化后同步配置与静态字段
        ioExecutor.execute {
            try {
                Thread.sleep(3000L)
                val ctx = resolveAppContext()
                if (ctx != null && startupChecked.compareAndSet(false, true)) {
                    if (!Split9010SafetyGuard.checkAndRecordStartup(ctx)) return@execute
                }
                refreshConfig(force = true)
                syncStaticFlags(lpparam.classLoader)
                if (diagLogEnabledCached) {
                    val snapshot = dumpRuntimeGates(lpparam.classLoader)
                    emitLog("[INIT] v${BuildConfig.VERSION_NAME} pid=$pid split9010=$split9010EnabledCached peekIcon=$showPeekIconCached gates=$snapshot")
                }
            } catch (t: Throwable) {
                XposedBridge.log("[${Split9010Config.TAG}] delayed init error: $t")
            }
        }
    }

    private fun installRouteAHooks(cl: ClassLoader) {
        try {
            val configCls = XposedHelpers.findClass("com.android.wm.shell.HnShellConfig", cl)
            XposedHelpers.findAndHookMethod(
                configCls,
                "isHnExternalOffscreenEnable",
                object : XC_MethodHook() {
                    override fun afterHookedMethod(param: MethodHookParam) {
                        if (Split9010SafetyGuard.isTripped()) {
                            restoreStaticFlagsSafe(cl)
                            return
                        }
                        refreshConfig(force = false)
                        syncStaticFlags(cl)
                        if (split9010EnabledCached) {
                            param.result = true
                        }
                    }
                },
            )

            // 同时 hook StageCoordinatorEx.isSupportExternalOffscreenRatios() 防止 AOT 内联绕过
            val stageCoordExCls = XposedHelpers.findClass("com.android.wm.shell.splitscreen.StageCoordinatorEx", cl)
            XposedHelpers.findAndHookMethod(
                stageCoordExCls,
                "isSupportExternalOffscreenRatios",
                object : XC_MethodHook() {
                    override fun afterHookedMethod(param: MethodHookParam) {
                        if (Split9010SafetyGuard.isTripped()) {
                            restoreStaticFlagsSafe(cl)
                            return
                        }
                        refreshConfig(force = false)
                        syncStaticFlags(cl)
                        if (split9010EnabledCached) {
                            param.result = true
                        }
                    }
                },
            )
            emitLog("[ROUTE_A] Hooked HnShellConfig.isHnExternalOffscreenEnable + StageCoordinatorEx.isSupportExternalOffscreenRatios")

            // 同步双侧逻辑尺寸：
            // 1) 进入 90:10 (snap=3) 或 10:90 (snap=4) 时，将双侧同步为 [size90, size90]，
            //    点击 10% 露边即可零重排直接 90:10 ↔ 10:90 互换主次；
            // 2) 拖回 50:50 (snap=1) 时，原厂 updateStageSize 00cc 分支仅在 stage < size90 时才缩回，
            //    会残留另一侧 2520 高度与 OffscreenTouchZone 导致点半屏误跳 10:90；
            //    此处显式将双侧重置为屏内真实尺寸 [pos, rootDim - pos - divSize - pinned]，彻底清除离屏热区。
            val splitLayoutExCls = XposedHelpers.findClass("com.android.wm.shell.common.split.SplitLayoutEx", cl)
            XposedHelpers.findAndHookMethod(
                splitLayoutExCls,
                "updateStageSize",
                Int::class.javaPrimitiveType,
                Int::class.javaPrimitiveType,
                Boolean::class.javaPrimitiveType,
                object : XC_MethodHook() {
                    override fun afterHookedMethod(param: MethodHookParam) {
                        if (Split9010SafetyGuard.isTripped() || !split9010EnabledCached) return
                        Split9010SafetyGuard.safeRun("SplitLayoutEx.updateStageSize") {
                            val pos = param.args[0] as? Int ?: return@safeRun
                            val snapTarget = param.args[1] as? Int ?: return@safeRun
                            val layoutEx = param.thisObject

                            if (snapTarget == 3 || snapTarget == 4) {
                                val sizeList = XposedHelpers.getObjectField(layoutEx, "mStageSizeList") as? android.util.SparseArray<*>
                                    ?: return@safeRun
                                val s0 = (sizeList.get(0) as? Int) ?: return@safeRun
                                val s1 = (sizeList.get(1) as? Int) ?: return@safeRun
                                val size90 = maxOf(s0, s1)
                                if (size90 > 0 && (s0 != size90 || s1 != size90)) {
                                    XposedHelpers.callMethod(layoutEx, "setStageSizeList", size90, size90)
                                    if (diagLogEnabledCached) {
                                        emitLog("[SWAP_SYNC] updateStageSize(pos=$pos, snap=$snapTarget) [$s0,$s1] -> [$size90,$size90]")
                                    }
                                }
                            } else if (snapTarget == 1) {
                                val splitLayout = XposedHelpers.getStaticObjectField(splitLayoutExCls, "mSplitLayout")
                                    ?: return@safeRun
                                val rootBounds = XposedHelpers.callMethod(splitLayout, "getRootBounds") as? android.graphics.Rect
                                    ?: return@safeRun
                                val isLR = XposedHelpers.callMethod(splitLayout, "isLeftRightSplit") as? Boolean ?: false
                                val rootDim = if (isLR) rootBounds.width() else rootBounds.height()
                                val divSize = XposedHelpers.callMethod(splitLayout, "getDividerSize") as? Int ?: 0
                                val pinned = if (isLR) {
                                    0
                                } else {
                                    runCatching { XposedHelpers.callMethod(layoutEx, "getTaskbarPinnedSize") as Int }.getOrDefault(0)
                                }
                                val s0 = pos.coerceAtLeast(1)
                                val s1 = (rootDim - pos - divSize - pinned).coerceAtLeast(1)
                                XposedHelpers.callMethod(layoutEx, "setStageSizeList", s0, s1)
                                if (diagLogEnabledCached) {
                                    emitLog("[RESET_50] updateStageSize(pos=$pos, snap=1) -> [$s0,$s1]")
                                }
                            }
                        }
                    }
                },
            )
            emitLog("[ROUTE_A] Hooked SplitLayoutEx.updateStageSize for symmetrical 90:10 tap-to-swap")

            // 露边应用图标真实门控：
            // 原厂 SplitLayoutEx.isDrawAppIcon() 硬编码了 && !StageCoordinatorEx.isSupportExternalOffscreenRatios()，
            // 导致仅开 HwActivityTaskManager.IS_SUPPORT_OFFSCREEN_ICON_SHOW 时依然传入 false。
            // 此处按用户开关控制 isDrawAppIcon() 返回值，使 10% 露边原生应用图标+底衬可真实启停。
            XposedHelpers.findAndHookMethod(
                splitLayoutExCls,
                "isDrawAppIcon",
                object : XC_MethodHook() {
                    override fun afterHookedMethod(param: MethodHookParam) {
                        if (Split9010SafetyGuard.isTripped()) return
                        refreshConfig(force = false)
                        syncStaticFlags(cl)
                        if (!split9010EnabledCached) return
                        if (!showPeekIconCached) {
                            param.result = false
                            return
                        }
                        Split9010SafetyGuard.safeRun("SplitLayoutEx.isDrawAppIcon") {
                            val splitLayout = XposedHelpers.getStaticObjectField(splitLayoutExCls, "mSplitLayout")
                                ?: return@safeRun
                            val algo = XposedHelpers.getObjectField(splitLayout, "mDividerSnapAlgorithm")
                                ?: return@safeRun
                            val divPos = XposedHelpers.callMethod(splitLayout, "getDividerPosition") as? Int
                                ?: return@safeRun
                            val target = XposedHelpers.callMethod(algo, "snap", divPos, false)
                                ?: return@safeRun
                            val snapPos = XposedHelpers.getIntField(target, "snapPosition")
                            param.result = (snapPos == 3 || snapPos == 4)
                        }
                    }
                },
            )
            emitLog("[ROUTE_A] Hooked SplitLayoutEx.isDrawAppIcon for peek-edge app icon toggle")

            // 旋转保持 90:10 / 10:90：
            // 原厂 SplitLayoutEx.initDividerPosition(Rect, boolean, int, int) 在 00f6-011b 分支中，
            // 当 isSupportExternalOffscreenRatios() && oldIsLeftRight != newIsLeftRight && ratioSum > 1.0f 时
            // 会强制退回 50:50（getMiddleTarget）。此处在横竖屏切换时保留旋转前的 90:10 / 10:90 档位与双 90% 逻辑尺寸。
            XposedHelpers.findAndHookMethod(
                splitLayoutExCls,
                "initDividerPosition",
                Rect::class.java,
                Boolean::class.javaPrimitiveType,
                Int::class.javaPrimitiveType,
                Int::class.javaPrimitiveType,
                object : XC_MethodHook() {
                    override fun beforeHookedMethod(param: MethodHookParam) {
                        if (Split9010SafetyGuard.isTripped() || !split9010EnabledCached) return
                        Split9010SafetyGuard.safeRun("SplitLayoutEx.initDividerPosition.before") {
                            val oldBounds = param.args[0] as? Rect ?: return@safeRun
                            val oldIsLR = param.args[1] as? Boolean ?: return@safeRun
                            val oldPos = param.args[2] as? Int ?: return@safeRun
                            val layoutEx = param.thisObject
                            val splitLayout = XposedHelpers.getStaticObjectField(splitLayoutExCls, "mSplitLayout")
                                ?: return@safeRun
                            val newIsLR = XposedHelpers.callMethod(splitLayout, "isLeftRightSplit") as? Boolean
                                ?: return@safeRun
                            if (oldIsLR == newIsLR) return@safeRun

                            val oldDim = if (oldIsLR) oldBounds.width() else oldBounds.height()
                            if (oldDim <= 0) return@safeRun

                            val sizeList = XposedHelpers.getObjectField(layoutEx, "mStageSizeList") as? SparseArray<*>
                            val oldS0 = (sizeList?.get(0) as? Int) ?: 0
                            val oldS1 = (sizeList?.get(1) as? Int) ?: 0
                            if (oldS0 + oldS1 <= oldDim) return@safeRun

                            val targetSnap = if (oldPos < oldDim / 2) 4 else 3
                            param.setObjectExtra("preserveSnap", targetSnap)
                        }
                    }

                    override fun afterHookedMethod(param: MethodHookParam) {
                        val th = param.throwable
                        if (th != null) {
                            if (split9010EnabledCached && !Split9010SafetyGuard.isTripped()) {
                                Split9010SafetyGuard.trip("host_throwable_at_SplitLayoutEx.initDividerPosition_${th.javaClass.simpleName}")
                            }
                            return
                        }
                        val targetSnap = param.getObjectExtra("preserveSnap") as? Int ?: return
                        if (Split9010SafetyGuard.isTripped() || !split9010EnabledCached) return
                        Split9010SafetyGuard.safeRun("SplitLayoutEx.initDividerPosition.after") {
                            val layoutEx = param.thisObject
                            val dividerSize = param.args[3] as? Int ?: return@safeRun
                            val splitLayout = XposedHelpers.getStaticObjectField(splitLayoutExCls, "mSplitLayout")
                                ?: return@safeRun
                            val algo = XposedHelpers.getObjectField(splitLayout, "mDividerSnapAlgorithm")
                                ?: return@safeRun
                            val targets = XposedHelpers.getObjectField(algo, "mTargets") as? List<*>
                                ?: return@safeRun
                            val matched = targets.firstOrNull { t ->
                                t != null && XposedHelpers.getIntField(t, "snapPosition") == targetSnap
                            } ?: return@safeRun

                            val targetPos = XposedHelpers.getIntField(matched, "position")
                            val rootBounds = XposedHelpers.callMethod(splitLayout, "getRootBounds") as? Rect
                                ?: return@safeRun
                            val newIsLR = XposedHelpers.callMethod(splitLayout, "isLeftRightSplit") as? Boolean
                                ?: return@safeRun
                            val newDim = if (newIsLR) rootBounds.width() else rootBounds.height()
                            val pinned = if (newIsLR) {
                                0
                            } else {
                                runCatching { XposedHelpers.callMethod(layoutEx, "getTaskbarPinnedSize") as Int }.getOrDefault(0)
                            }
                            val size90 = if (targetSnap == 4) {
                                newDim - targetPos - dividerSize - pinned
                            } else {
                                targetPos
                            }
                            if (size90 <= newDim / 2 || targetPos <= 0 || targetPos >= newDim) return@safeRun

                            XposedHelpers.callMethod(layoutEx, "setStageSizeList", size90, size90)
                            XposedHelpers.setBooleanField(layoutEx, "mIsNearOffscreen", false)
                            XposedHelpers.callMethod(splitLayout, "setDividerPos", targetPos)
                            XposedHelpers.callMethod(splitLayout, "updateSplitBounds", targetPos)
                            XposedHelpers.callMethod(layoutEx, "updateScaleValue")
                            if (diagLogEnabledCached) {
                                emitLog("[ROTATE_KEEP] orientFlip snap=$targetSnap pos=$targetPos size90=$size90 isLR=$newIsLR root=$rootBounds")
                            }
                        }
                    }
                },
            )
            emitLog("[ROUTE_A] Hooked SplitLayoutEx.initDividerPosition to preserve 90:10 across rotation")
        } catch (t: Throwable) {
            Split9010SafetyGuard.trip("hook_install_failed_${t.javaClass.simpleName}")
        }
    }

    private fun syncStaticFlags(cl: ClassLoader) {
        val wantExt = if (!Split9010SafetyGuard.isTripped() && split9010EnabledCached) true else originalExtOffscreenField
        if (lastAppliedExtOffscreenField != wantExt) {
            runCatching {
                val cfgCls = XposedHelpers.findClass("com.android.wm.shell.HnShellConfig", cl)
                XposedHelpers.setStaticBooleanField(cfgCls, "IS_HN_EXTERNAL_OFFSCREEN_ENABLED", wantExt)
                lastAppliedExtOffscreenField = wantExt
            }.onFailure { t ->
                XposedBridge.log("[${Split9010Config.TAG}] setStaticBooleanField(IS_HN_EXTERNAL_OFFSCREEN_ENABLED) err=$t")
            }
        }

        val wantIcon = if (!Split9010SafetyGuard.isTripped() && split9010EnabledCached && showPeekIconCached) {
            true
        } else {
            originalIconFlag
        }
        if (lastAppliedIconFlag != wantIcon) {
            runCatching {
                val atmCls = XposedHelpers.findClass("com.hihonor.android.app.HwActivityTaskManager", cl)
                XposedHelpers.setStaticBooleanField(atmCls, "IS_SUPPORT_OFFSCREEN_ICON_SHOW", wantIcon)
                lastAppliedIconFlag = wantIcon
            }
        }
    }

    private fun restoreStaticFlagsSafe(cl: ClassLoader) {
        runCatching {
            val cfgCls = XposedHelpers.findClass("com.android.wm.shell.HnShellConfig", cl)
            XposedHelpers.setStaticBooleanField(cfgCls, "IS_HN_EXTERNAL_OFFSCREEN_ENABLED", originalExtOffscreenField)
            lastAppliedExtOffscreenField = originalExtOffscreenField
        }
        runCatching {
            val atmCls = XposedHelpers.findClass("com.hihonor.android.app.HwActivityTaskManager", cl)
            XposedHelpers.setStaticBooleanField(atmCls, "IS_SUPPORT_OFFSCREEN_ICON_SHOW", originalIconFlag)
            lastAppliedIconFlag = originalIconFlag
        }
    }

    private fun installGuardHooks(cl: ClassLoader) {
        val hooked = mutableListOf<String>()

        fun hookAll(className: String, methodName: String, cb: XC_MethodHook) {
            try {
                val cls = XposedHelpers.findClass(className, cl)
                val unhooks = XposedBridge.hookAllMethods(cls, methodName, cb)
                hooked += "${cls.simpleName}.$methodName(${unhooks.size})"
            } catch (t: Throwable) {
                emitLog("[HOOK_MISS] $className.$methodName err=${t.javaClass.simpleName}:${t.message}")
            }
        }

        // 异常守卫辅助：一旦被解锁的 90:10 原厂分支抛出未捕获异常，立即熔断回退原厂分屏
        fun checkHostThrowable(tag: String, param: XC_MethodHook.MethodHookParam): Boolean {
            val th = param.throwable ?: return false
            if (split9010EnabledCached && !Split9010SafetyGuard.isTripped()) {
                val msg = "host_throwable_at_${tag}_${th.javaClass.simpleName}:${th.message}"
                emitLog("[GUARD_CATCH] $msg")
                Split9010SafetyGuard.trip(msg)
            }
            return true
        }

        val splitLayoutCls = "com.android.wm.shell.common.split.SplitLayout"
        hookAll(splitLayoutCls, "updateLayouts", object : XC_MethodHook() {
            override fun afterHookedMethod(param: MethodHookParam) {
                if (checkHostThrowable("SplitLayout.updateLayouts", param)) return
                Split9010SafetyGuard.safeRun("SplitLayout.updateLayouts") {
                    syncStaticFlags(cl)
                }
            }
        })

        hookAll(splitLayoutCls, "updateBounds", object : XC_MethodHook() {
            override fun afterHookedMethod(param: MethodHookParam) {
                checkHostThrowable("SplitLayout.updateBounds", param)
            }
        })



        hookAll("com.android.wm.shell.common.split.SplitLayoutEx", "populateTouchZones", object : XC_MethodHook() {
            override fun afterHookedMethod(param: MethodHookParam) {
                checkHostThrowable("SplitLayoutEx.populateTouchZones", param)
            }
        })


        val stageCoordCls = "com.android.wm.shell.splitscreen.StageCoordinator"
        hookAll(stageCoordCls, "onTappedOffScreenStage", object : XC_MethodHook() {
            override fun afterHookedMethod(param: MethodHookParam) {
                checkHostThrowable("StageCoordinator.onTappedOffScreenStage", param)
            }
        })

        hookAll(stageCoordCls, "onLayoutSizeChanged", object : XC_MethodHook() {
            override fun afterHookedMethod(param: MethodHookParam) {
                checkHostThrowable("StageCoordinator.onLayoutSizeChanged", param)
            }
        })



        emitLog("[HOOKS_READY] ${hooked.joinToString(", ")}")
    }

    private fun resolveAppContext(): Context? = runCatching {
        val at = Class.forName("android.app.ActivityThread")
        (at.getMethod("currentApplication").invoke(null) as? Application)?.applicationContext
    }.getOrNull()

    /** 配置现读（stamp 文件，3 秒节流；与锁屏岛同通道口径）。 */
    private fun refreshConfig(force: Boolean = false) {
        val now = SystemClock.uptimeMillis()
        if (!force && now - lastConfigRefreshUptime < 3_000L) return
        lastConfigRefreshUptime = now
        val cfg = Split9010Config.read()
        split9010EnabledCached = cfg.enabled
        showPeekIconCached = cfg.showPeekIcon
        diagLogEnabledCached = cfg.diagLog
    }

    private fun dumpRuntimeGates(cl: ClassLoader): String {
        val parts = mutableListOf<String>()
        fun probe(label: String, block: () -> Any?) {
            val v = try {
                block()
            } catch (t: Throwable) {
                "ERR(${t.javaClass.simpleName})"
            }
            parts += "$label=$v"
        }

        probe("HnShellConfig.IS_HN_EXTERNAL_OFFSCREEN_ENABLED") {
            val c = XposedHelpers.findClass("com.android.wm.shell.HnShellConfig", cl)
            XposedHelpers.getStaticBooleanField(c, "IS_HN_EXTERNAL_OFFSCREEN_ENABLED")
        }
        probe("HnShellConfig.isHnExternalOffscreenEnable") {
            val c = XposedHelpers.findClass("com.android.wm.shell.HnShellConfig", cl)
            XposedHelpers.callStaticMethod(c, "isHnExternalOffscreenEnable")
        }
        probe("StageCoordinatorEx.isSupportExternalOffscreenRatios") {
            val c = XposedHelpers.findClass("com.android.wm.shell.splitscreen.StageCoordinatorEx", cl)
            XposedHelpers.callStaticMethod(c, "isSupportExternalOffscreenRatios")
        }
        probe("HwFoldScreenState.isFoldScreenDevice") {
            val c = XposedHelpers.findClass("android.hardware.display.HwFoldScreenState", cl)
            XposedHelpers.callStaticMethod(c, "isFoldScreenDevice")
        }
        probe("HwMultiWinConstants.IS_TABLET") {
            val c = XposedHelpers.findClass("com.android.wm.shell.hnmultiwindow.HwMultiWinConstants", cl)
            XposedHelpers.getStaticBooleanField(c, "IS_TABLET")
        }
        probe("HwATM.IS_SUPPORT_OFFSCREEN_ICON_SHOW") {
            val c = XposedHelpers.findClass("com.hihonor.android.app.HwActivityTaskManager", cl)
            XposedHelpers.getStaticBooleanField(c, "IS_SUPPORT_OFFSCREEN_ICON_SHOW")
        }
        return parts.joinToString("; ")
    }

    private fun emitLog(msg: String) {
        XposedBridge.log("[${Split9010Config.TAG}] $msg")
        Log.i(Split9010Config.TAG, msg)
    }

}
