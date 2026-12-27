package io.github.yuxiximyxx.honortoolbox.aliveraster

import android.content.Context
import android.content.Intent
import android.os.Handler
import android.os.HandlerThread
import android.os.Process
import android.os.UserHandle
import de.robv.android.xposed.XC_MethodHook
import de.robv.android.xposed.XposedBridge
import de.robv.android.xposed.XposedHelpers
import de.robv.android.xposed.callbacks.XC_LoadPackage
import io.github.yuxiximyxx.honortoolbox.BuildConfig
import java.util.concurrent.atomic.AtomicBoolean

/**
 * 系统框架（android / system_server）极简只读电源前馈 Hook（参考 HyperAlive 零延迟架构）：
 *
 * - 绝不修改系统电源/亮灭屏状态，仅监听主屏 PowerGroup（groupId == 0）的 wakefulness 变更；
 * - 所有广播均投递到独立异步 HandlerThread 发送，绝不在 PowerManagerService.mLock 持锁期间做任何 IPC，
 *   从根源杜绝死锁与 ANR；
 * - 比 SystemUI / ACTION_SCREEN_ON 提前 50~150ms 通知 RasterWallpaperService 预热 120Hz LTPO 与准备转场。
 */
object SystemServerPowerHook {
    private const val TAG = "[AliveRaster-Sys]"
    private const val POWER_GROUP_CLASS = "com.android.server.power.PowerGroup"
    private const val PMS_CLASS = "com.android.server.power.PowerManagerService"

    private const val WAKEFULNESS_ASLEEP = 0
    private const val WAKEFULNESS_AWAKE = 1
    private const val WAKEFULNESS_DREAMING = 2
    private const val WAKEFULNESS_DOZING = 3

    private val initialized = AtomicBoolean(false)
    @Volatile private var systemContext: Context? = null
    @Volatile private var lastWakefulness: Int = -1

    private val asyncHandler: Handler by lazy {
        val t = HandlerThread("AliveRaster-PowerFF", Process.THREAD_PRIORITY_DISPLAY).apply { start() }
        Handler(t.looper)
    }

    fun init(lpparam: XC_LoadPackage.LoadPackageParam) {
        if (!initialized.compareAndSet(false, true)) return
        val cl = lpparam.classLoader

        // 1. 捕获 system_server Context（只读引用）
        runCatching {
            val pmsCls = XposedHelpers.findClass(PMS_CLASS, cl)
            XposedBridge.hookAllConstructors(pmsCls, object : XC_MethodHook() {
                override fun afterHookedMethod(param: MethodHookParam) {
                    if (systemContext == null) {
                        val ctx = runCatching {
                            XposedHelpers.getObjectField(param.thisObject, "mContext") as? Context
                        }.getOrNull()
                        if (ctx != null) systemContext = ctx
                    }
                }
            })
        }.onFailure { XposedBridge.log("$TAG PMS context hook skipped: ${it.message}") }

        // 2. 监听主屏 PowerGroup.setWakefulnessLocked（AOSP Android 12-17 标准核心入口）
        runCatching {
            val pgCls = XposedHelpers.findClass(POWER_GROUP_CLASS, cl)
            if (pgCls.declaredMethods.any { it.name == "setWakefulnessLocked" }) {
                XposedBridge.hookAllMethods(pgCls, "setWakefulnessLocked", object : XC_MethodHook() {
                    override fun beforeHookedMethod(param: MethodHookParam) {
                        val pg = param.thisObject ?: return
                        val groupId = runCatching {
                            XposedHelpers.callMethod(pg, "getGroupId") as? Int
                        }.getOrNull() ?: 0
                        if (groupId != 0) return

                        val newWakefulness = param.args.firstOrNull() as? Int ?: return
                        if (newWakefulness == lastWakefulness) return
                        val prev = lastWakefulness
                        lastWakefulness = newWakefulness

                        val event = when (newWakefulness) {
                            WAKEFULNESS_AWAKE -> "wake"
                            WAKEFULNESS_DOZING, WAKEFULNESS_ASLEEP -> "sleep"
                            WAKEFULNESS_DREAMING -> "dream"
                            else -> return
                        }
                        val ts = System.currentTimeMillis()
                        asyncHandler.post {
                            dispatchPowerFeedforward(event, newWakefulness, prev, ts)
                        }
                    }
                })
                XposedBridge.log("$TAG Hooked $POWER_GROUP_CLASS.setWakefulnessLocked (read-only feedforward)")
            }
        }.onFailure { XposedBridge.log("$TAG PowerGroup hook skipped: ${it.message}") }
    }

    private fun dispatchPowerFeedforward(event: String, wakefulness: Int, prevWakefulness: Int, ts: Long) {
        val ctx = systemContext ?: resolveFallbackSystemContext() ?: return
        runCatching {
            val intent = Intent(RasterWallpaperService.ACTION_POWER_FEEDFORWARD).apply {
                setPackage(BuildConfig.APPLICATION_ID)
                addFlags(Intent.FLAG_RECEIVER_FOREGROUND or Intent.FLAG_RECEIVER_REGISTERED_ONLY)
                putExtra(RasterWallpaperService.EXTRA_POWER_EVENT, event)
                putExtra(RasterWallpaperService.EXTRA_WAKEFULNESS, wakefulness)
                putExtra(RasterWallpaperService.EXTRA_PREV_WAKEFULNESS, prevWakefulness)
                putExtra(RasterWallpaperService.EXTRA_TS, ts)
            }
            val userAll = runCatching {
                XposedHelpers.getStaticObjectField(UserHandle::class.java, "ALL") as? UserHandle
            }.getOrNull()
            if (userAll != null) {
                XposedHelpers.callMethod(ctx, "sendBroadcastAsUser", intent, userAll)
            } else {
                ctx.sendBroadcast(intent)
            }
        }
    }

    private fun resolveFallbackSystemContext(): Context? = runCatching {
        val atCls = Class.forName("android.app.ActivityThread")
        val current = XposedHelpers.callStaticMethod(atCls, "currentActivityThread") ?: return@runCatching null
        (XposedHelpers.callMethod(current, "getSystemContext") as? Context)?.also {
            systemContext = it
        }
    }.getOrNull()
}
