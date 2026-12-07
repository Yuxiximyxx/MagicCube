package io.github.yuxiximyxx.honortoolbox.qqpure

import android.app.Activity
import android.app.AndroidAppHelper
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.os.Build
import android.os.Bundle
import android.util.Log
import android.view.View
import android.view.ViewGroup
import android.view.Window
import android.view.WindowManager
import de.robv.android.xposed.XC_MethodHook
import de.robv.android.xposed.XposedBridge
import de.robv.android.xposed.XposedHelpers
import de.robv.android.xposed.callbacks.XC_LoadPackage
import java.lang.reflect.Method
import java.lang.reflect.Modifier
import java.util.Collections
import java.util.WeakHashMap
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.AtomicReference

/**
 * QQ阅读夜间模式解锁（靶点依据 QQ阅读 8.5.8.900 静态侦察，机上
 * 8.5.8.888 同分支；侦察全文见仓库 docs/analysis.md）。
 *
 * v1.0.0：绕过原生桥两道弹窗闸口（自定义背景漏斗 + 装扮主题
 * 下载回调），弹窗消失，但应用完成后仍退出夜间。
 * v1.0.1：拦 cancelNightMode 本体，但判据只认 channel.theme
 * 包与自定义颜色守卫，预置主题（channel.setting 的
 * setReadTheme）整条漏过。
 * v1.0.2：主攻预置主题，给 setReadTheme 加 ThreadLocal 守卫 +
 * 20 秒事务窗 + 栈归因三判据。真机仍失：obs 抓到逃逸调用
 * `blocked=false via=none stack=ReaderPageActivity#a>…`。
 *
 * v1.0.3 定案（.900 样本 dexdump 全量枚举 judian(Activity)
 * 的 10 个调用点后确认）：逃逸链是**装扮更新广播的异步中转**——
 * 主题应用写完装扮配置后发本地广播
 * BROADCAST_DECO_READING_BG_UPDATE，ReaderPageActivity 的
 * 接收器（$131，LocalBroadcastManager 注册）在主线程消息队列
 * 里异步执行，夜间时先 setCurrentBgStyle(12) 再
 * judian(activity) 退夜间。三判据为何全落空：
 * - 守卫是 ThreadLocal 且 setReadTheme 返回即被 after 清除，
 *   广播投递到时早已不在作用域；
 * - 事务窗只由 setReadTheme 等通道入口开——而真机证据（无
 *   bridge 命中行、theme=-）表明 .888 上 setReadTheme 钩子
 *   没命中（同签名重载 firstOrNull 选错/签名漂移），窗从未开；
 * - 栈归因只认 channel 两包，接收器链是
 *   ReaderPageActivity$131 + LocalBroadcastManager/Handler
 *   中转帧，设计上就命不中（且 v1.0.2 的栈摘要只取
 *   com.qq.reader 前 6 帧、把中转帧过滤掉了，看不见全貌）。
 *
 * 本版判据换成**进程级主题应用事务**（不依赖单线程
 * ThreadLocal、不依赖某个通道钩子是否命中）：
 * - 置位点（任一命中即开 20 秒事务，记录来源与主题）：
 *   ① 装扮类型写入 qdaa$qdec.j(Context,int) 且类型 != 12
 *   （夜间型）——setReadTheme / applyDecoTheme / 自定义背景
 *   回调的必经写点，在体内翻转与广播翻转之前；
 *   ② deco 广播 sendBroadcast 本身（广播即「装扮刚变更」
 *   的信号，赶在接收器执行前置位）；
 *   ③ setReadTheme 方法钩子（本版改为枚举全部同签名重载
 *   逐个挂钩）与 setting 通道分发层的 setReadTheme 调用
 *   （分发层按 Dart 方法名识别，不受混淆签名漂移影响）；
 *   ④ applyDecoTheme 与两道漏斗的同步执行（沿用 v1.0.2）。
 * - 拦截条件：守卫（同步作用域）∨ 事务窗 ∨ 通道栈归因，
 *   且栈内**没有**手动链路帧。手动链路白名单（红线，永远
 *   放行）：ReaderPageActivity.goChangeNightModeDialog
 *   （阅读页菜单日夜开关）、com.qq.reader.methodchannel 包
 *   （changeNightMode 的 Dart 手动发令；夜间事件分发类
 *   qdcb 自身除外）、qddh.cihai 内部自调用（跟随系统）、
 *   common.dialog 包（弹窗确认——其 judian 发生在应用写入
 *   之前，时序上事务也未开，双保险）。
 * - dark_notify_guard 吃同一判据。
 * - 观测：cancelNightMode 每次调用打**完整调用栈**（全部
 *   帧、不限包名）+ 线程名；setting 分发层全量打方法名 +
 *   线程名；装扮写入与广播置位都留痕——.888 的真实链路
 *   一版钉死。
 *
 * 已查清不处理的点：接收器里的 setCurrentBgStyle(12) 只是
 * 设置面板自身的状态字段赋值（CommonSettingView 的
 * mCurrentBgStyle），不驱动阅读页渲染，真正的背景由装扮
 * 类型写入决定，故不拦。
 *
 * v1.0.4 新增全局导航条沉浸（与夜间线互不干扰，独立开关
 * [QqConfig.KEY_NAV_IMMERSIVE]，默认开）：对宿主全部窗口
 * （Flutter 主界面、原生页、弹窗一视同仁）统一处理——
 * Activity.onCreate/onResume 必经点上断言窗口形态
 * （去半透明导航标记、navigationBarColor 置透明、API 29+
 * 关 contrast enforced、布局标志让内容绘到导航条之下），
 * 再 hook PhoneWindow/Window 的 setter 必经点，宿主运行中
 * （如切皮肤）把导航条设回不透明色或重新置半透明标记时
 * 在入口改回。沉浸口径是小乐定版：系统栏保持显示、背景
 * 延伸铺满其下，不隐藏导航条、不加实色底带、不垫高内容。
 *
 * v1.0.5 修沉浸的底色断层（真机实证：阅读页夜间下底部
 * 导航条区是一条白色亮带）：定案——宿主内容并不画进导航
 * 条区，该区域露出的就是窗口背景；而阅读页主题的
 * windowBackground 是浅色 splash 层（drawable/b2，底色
 * #F7F7F7 固定不随皮肤），夜间正文全黑、条带全白。原生
 * 阅读页与主界面则是深色固定层（drawable/b3，#191919），
 * 日间反向断层。修法（不加底带、不垫高内容）：宿主自己
 * 每次都把「页面应有的导航条颜色」写进
 * setNavigationBarColor（Flutter 经 PlatformPlugin /
 * statusbarcontrol 通道，原生页经其工具类）——那正是当前
 * 皮肤的表面色信号。v1.0.4 把它一律改透明、信号也丢了；
 * 本版先原样记录（按窗口 WeakHashMap），改透明照旧，再把
 * 窗口背景刷成记录色：条带露出的颜色随皮肤/阅读主题自动
 * 联动。无记录时兜底采样内容根背景色。半透明/悬浮窗口与
 * 主题背景本就全透明的窗口跳过（它们要透出下层，刷实色
 * 会毁掉）；弹窗窗口不刷（只借 Activity 窗口刷）。
 *
 * 全部 fail-open，日志前缀 [QQPure]。
 *
 * v1.11.46 合入魔方（独立版 v1.0.5 整体移植，夜间线与
 * 沉浸线全套）：底座适配——入口改由 ToolboxHook 按宿主
 * 包名分发到 [install]、配置走工具箱侧 [QqConfig] /
 * [QqConfigProvider]、日志走魔方双通道；无总开关、两个
 * 功能开关即门控，不经 FeatureGate（同 ShuqiPure 合入
 * 口径）。证据见 QQPure 仓 docs/analysis.md。独立版的
 * 配置不迁移，需在魔方 QQ阅读子页里重设；装后停用独立
 * 版 QQPure 防双重 hook。评论浮层的日间配色是宿主 Dart
 * 写死、无原生抓手，独立版同样无此功能，不在移植范围。
 */
object QQPureHook {

    fun install(lpparam: XC_LoadPackage.LoadPackageParam) {
        if (lpparam.packageName != TARGET_PACKAGE) return
        log("hook loading in ${lpparam.packageName}")
        install("custom_bg_funnel") { hookCustomBgFunnel(lpparam) }
        install("theme_download_funnel") { hookThemeDownloadFunnel(lpparam) }
        install("apply_deco_guard") { hookApplyDecoGuard(lpparam) }
        install("read_theme_guard") { hookReadThemeGuard(lpparam) }
        install("setting_dispatch") { hookSettingDispatch(lpparam) }
        install("deco_write_arm") { hookDecoWriteArm(lpparam) }
        install("deco_broadcast_arm") { hookDecoBroadcastArm(lpparam) }
        install("skin_flip_block") { hookSkinFlipBlock(lpparam) }
        install("dark_notify_guard") { hookDarkNotifyGuard(lpparam) }
        install("nav_immersive") { hookNavImmersive(lpparam) }
    }

    // ---------- 闸口 A：自定义背景漏斗 ----------

    private fun hookCustomBgFunnel(lpparam: XC_LoadPackage.LoadPackageParam) {
        val channelClass = XposedHelpers.findClass(CHANNEL_CLASS, lpparam.classLoader)
        // dex 真名 search(int, kotlin.jvm.functions.Function0)；
        // Function0 被混淆成接口 kotlin.jvm.search.qdaa，按
        // 「两参、首参 int、次参为接口」特征对位，不写死混淆名。
        val funnel: Method = channelClass.declaredMethods.firstOrNull { m ->
            m.name == "search" && m.parameterTypes.size == 2 &&
                m.parameterTypes[0] == Int::class.javaPrimitiveType &&
                m.parameterTypes[1].isInterface
        } ?: throw NoSuchMethodException("confirmCustomBgDayMode funnel not found")
        XposedBridge.hookMethod(funnel, object : XC_MethodHook() {
            override fun beforeHookedMethod(param: MethodHookParam) {
                try {
                    if (!enabled()) return
                    // 复刻原方法的 actionId 过期校验：id 与通道当前
                    // 计数（字段 c = customBgActionId）不一致说明该
                    // 动作已被 cancelPending 作废，放行原逻辑。
                    val currentId = XposedHelpers.getIntField(param.thisObject, "c")
                    if ((param.args[0] as? Int) != currentId) return
                    val action = param.args[1] ?: return
                    // 业务回调同步执行：置守卫 + 开事务，其体内的
                    // cancelNightMode 由 skin_flip_block 拦下。
                    applyGuard.set(true)
                    armTransaction("funnel_custom_bg", null)
                    try {
                        XposedHelpers.callMethod(action, "invoke")
                    } finally {
                        applyGuard.remove()
                    }
                    param.result = null
                    logHit("custom_bg_funnel")
                } catch (t: Throwable) {
                    log("custom_bg_funnel bypass failed, fail-open: $t")
                }
            }
        })
    }

    // ---------- 闸口 B：装扮主题下载漏斗 ----------

    private fun hookThemeDownloadFunnel(lpparam: XC_LoadPackage.LoadPackageParam) {
        val lambdaClass = XposedHelpers.findClass(GATE_B_LAMBDA_CLASS, lpparam.classLoader)
        val channelClass = XposedHelpers.findClass(CHANNEL_CLASS, lpparam.classLoader)
        // 只 hook 真正干活的 invoke()V；接口桥 invoke()Object 内部
        // 转调它，跳过它即等于跳过整条弹窗路径。
        val invoke: Method = lambdaClass.declaredMethods.firstOrNull { m ->
            m.name == "invoke" && m.parameterTypes.isEmpty() &&
                m.returnType == Void.TYPE
        } ?: throw NoSuchMethodException("gate B lambda invoke() not found")
        XposedBridge.hookMethod(invoke, object : XC_MethodHook() {
            override fun beforeHookedMethod(param: MethodHookParam) {
                try {
                    if (!enabled()) return
                    var host: Any? = null
                    var data: Any? = null
                    // 按字段类型对位（$data / this$0 的字段名可能
                    // 随版本漂移，类型不会）：qdaa → 通道本体，
                    // plugin.search.qdae → 主题数据。
                    for (f in param.thisObject.javaClass.declaredFields) {
                        f.isAccessible = true
                        val v = f.get(param.thisObject) ?: continue
                        if (f.type == channelClass) host = v
                        if (f.type.name == THEME_DATA_CLASS) data = v
                    }
                    val h = host ?: throw NoSuchFieldException("gate B host field")
                    val d = data ?: throw NoSuchFieldException("gate B data field")
                    // 通道 dex 方法 search(qdae) = startDownloadAndUse。
                    // 下载是异步的，真正的应用在 applyDecoTheme 回调
                    // 里（有 apply_deco_guard 守卫）；这里先开事务兜底。
                    armTransaction("funnel_theme_download", null)
                    XposedHelpers.callMethod(h, "search", d)
                    param.result = null
                    logHit("theme_download_funnel")
                } catch (t: Throwable) {
                    log("theme_download_funnel bypass failed, fail-open: $t")
                }
            }
        })
    }

    // ---------- 装扮主题落地守卫 ----------

    private fun hookApplyDecoGuard(lpparam: XC_LoadPackage.LoadPackageParam) {
        val channelClass = XposedHelpers.findClass(CHANNEL_CLASS, lpparam.classLoader)
        // dex 方法 cihai(qdae)V = applyDecoTheme：装扮下载/穿戴
        // 完成回调，落库后、发广播前调 cancelNightMode。
        val applyDeco: Method = channelClass.declaredMethods.firstOrNull { m ->
            m.name == "cihai" && m.parameterTypes.size == 1 &&
                m.parameterTypes[0].name == THEME_DATA_CLASS &&
                m.returnType == Void.TYPE
        } ?: throw NoSuchMethodException("applyDecoTheme not found")
        XposedBridge.hookMethod(applyDeco, object : XC_MethodHook() {
            override fun beforeHookedMethod(param: MethodHookParam) {
                try {
                    logObs("applyDecoTheme thread=${threadName()}")
                    if (!enabled()) return
                    applyGuard.set(true)
                    armTransaction("apply_deco", null)
                } catch (t: Throwable) {
                    log("apply_deco_guard before failed, fail-open: $t")
                }
            }

            override fun afterHookedMethod(param: MethodHookParam) {
                try {
                    applyGuard.remove()
                } catch (t: Throwable) {
                    // 清理失败无副作用，事务信号仍可兜底。
                }
            }
        })
    }

    // ---------- setReadTheme 守卫（枚举全部同签名重载） ----------

    private fun hookReadThemeGuard(lpparam: XC_LoadPackage.LoadPackageParam) {
        val settingChannel = XposedHelpers.findClass(SETTING_CHANNEL_CLASS, lpparam.classLoader)
        // dex 方法 search(Activity, String, MethodChannel.Result)
        // = setReadTheme（Dart 换阅读主题/背景色时经桥调用）。
        // v1.0.2 用 firstOrNull 取第一个同签名重载，真机疑似
        // 选错/未命中；本版枚举全部符合者逐个挂钩，并在安装
        // 日志里打出候选签名，命中与否一目了然。
        val matches: List<Method> = settingChannel.declaredMethods.filter { m ->
            m.name == "search" && m.parameterTypes.size == 3 &&
                m.parameterTypes[0] == Activity::class.java &&
                m.parameterTypes[1] == String::class.java &&
                m.parameterTypes[2].isInterface &&
                m.returnType == Void.TYPE
        }
        if (matches.isEmpty()) {
            throw NoSuchMethodException("ReaderSettingChannel.setReadTheme not found")
        }
        log(
            "read_theme_guard candidates=${matches.size}: " +
                matches.joinToString("; ") { m ->
                    m.parameterTypes.joinToString(",", "(", ")") { it.name }
                }
        )
        val callback = object : XC_MethodHook() {
            override fun beforeHookedMethod(param: MethodHookParam) {
                try {
                    val themeName = param.args[1] as? String ?: return
                    // 观测日志：带线程名，与 judian obs 的线程名
                    // 对照即可判守卫/事务的跨线程情况。
                    logReadTheme(themeName)
                    if (!enabled()) return
                    // "night" 是回夜间：原方法直接 return、无翻转，
                    // 不置守卫；其余任意主题名（含预置主题 white /
                    // protect / parchment 等与自定义色）都置守卫 +
                    // 开进程级事务——翻转同步发生在原方法体内，
                    // 异步尾巴（广播接收器）靠事务覆盖。
                    if (themeName != "night") {
                        applyGuard.set(true)
                        txnTheme.set(themeName)
                        armTransaction("setReadTheme", themeName)
                    }
                } catch (t: Throwable) {
                    log("read_theme_guard before failed, fail-open: $t")
                }
            }

            override fun afterHookedMethod(param: MethodHookParam) {
                try {
                    applyGuard.remove()
                } catch (t: Throwable) {
                    // 清理失败无副作用，事务信号有截止时间兜底。
                }
            }
        }
        matches.forEach { XposedBridge.hookMethod(it, callback) }
    }

    // ---------- setting 通道分发层：全量观测 + tip 抑制 + setReadTheme 置位 ----------

    private fun hookSettingDispatch(lpparam: XC_LoadPackage.LoadPackageParam) {
        val settingChannel = XposedHelpers.findClass(SETTING_CHANNEL_CLASS, lpparam.classLoader)
        // setting 通道的 MethodCall 分发本体：静态
        // search(ReaderSettingChannel, Activity, MethodCall, Result)。
        // Dart 每次调通道方法都经它；按 Dart 方法名（通道契约
        // 字符串，不随混淆漂移）识别，比方法签名对位稳健。
        val dispatch: Method = settingChannel.declaredMethods.firstOrNull { m ->
            Modifier.isStatic(m.modifiers) && m.parameterTypes.size == 4 &&
                m.parameterTypes[0] == settingChannel &&
                m.parameterTypes[1] == Activity::class.java &&
                m.returnType == Void.TYPE
        } ?: throw NoSuchMethodException("setting channel dispatch not found")
        XposedBridge.hookMethod(dispatch, object : XC_MethodHook() {
            override fun beforeHookedMethod(param: MethodHookParam) {
                try {
                    val call = param.args[2] ?: return
                    val methodName = methodCallName(call) ?: return
                    // 全量观测：分发层是否活着、Dart 都发了什么、
                    // 在哪个线程——一次测试全部钉死。
                    logDispatch(methodName)
                    when (methodName) {
                        "getNeedShowNightModeTip" -> {
                            if (!enabled()) return
                            val result = param.args[3] ?: return
                            // MethodChannel.Result.success(false)：
                            // dex 里回结果的方法名为 search(单
                            // Object 参)。
                            XposedHelpers.callMethod(result, "search", false)
                            param.result = null
                            logObs("tip query suppressed: getNeedShowNightModeTip -> false")
                        }
                        "setReadTheme" -> {
                            if (!enabled()) return
                            val themeName = methodCallThemeName(call)
                            if (themeName != null && themeName != "night") {
                                // 分发与处理器同步执行：守卫覆盖
                                // 体内翻转，事务覆盖广播尾巴。
                                applyGuard.set(true)
                                txnTheme.set(themeName)
                                armTransaction("dispatch_setReadTheme", themeName)
                            }
                        }
                    }
                } catch (t: Throwable) {
                    log("setting_dispatch before failed, fail-open: $t")
                }
            }

            override fun afterHookedMethod(param: MethodHookParam) {
                try {
                    applyGuard.remove()
                } catch (t: Throwable) {
                    // 清理失败无副作用，事务信号有截止时间兜底。
                }
            }
        })
    }

    /** MethodCall 的方法名是其唯一的 String 字段值。 */
    private fun methodCallName(call: Any): String? {
        var clazz: Class<*>? = call.javaClass
        while (clazz != null) {
            for (f in clazz.declaredFields) {
                if (f.type == String::class.java) {
                    f.isAccessible = true
                    (f.get(call) as? String)?.let { return it }
                }
            }
            clazz = clazz.superclass
        }
        return null
    }

    /** setReadTheme 的参数是 Map，主题名在 "themeName" 键下。 */
    private fun methodCallThemeName(call: Any): String? {
        var clazz: Class<*>? = call.javaClass
        while (clazz != null) {
            for (f in clazz.declaredFields) {
                f.isAccessible = true
                val v = runCatching { f.get(call) }.getOrNull() ?: continue
                if (v is Map<*, *>) {
                    (v["themeName"] as? String)?.let { return it }
                    (v["name"] as? String)?.let { return it }
                }
            }
            clazz = clazz.superclass
        }
        return null
    }

    // ---------- v1.0.3：装扮类型写入置位（主题应用的必经写点） ----------

    private fun hookDecoWriteArm(lpparam: XC_LoadPackage.LoadPackageParam) {
        val qdec = XposedHelpers.findClass(DECO_CONFIG_CLASS, lpparam.classLoader)
        // dex 方法 static j(Context, int)V = 写当前装扮/背景
        // 类型。setReadTheme（写映射类型）、applyDecoTheme
        // （写 8）、自定义背景回调（写 13）都经它，且都发生在
        // 体内翻转与广播翻转之前——不依赖任何通道钩子命中。
        val write: Method = qdec.declaredMethods.firstOrNull { m ->
            m.name == "j" && Modifier.isStatic(m.modifiers) &&
                m.parameterTypes.size == 2 &&
                m.parameterTypes[0] == Context::class.java &&
                m.parameterTypes[1] == Int::class.javaPrimitiveType &&
                m.returnType == Void.TYPE
        } ?: throw NoSuchMethodException("deco type write (qdec.j) not found")
        XposedBridge.hookMethod(write, object : XC_MethodHook() {
            override fun beforeHookedMethod(param: MethodHookParam) {
                try {
                    val type = param.args[1] as? Int ?: return
                    // 类型 12 = 夜间型本身，写它不是「套非夜间
                    // 主题」，不置位；其余类型一律开事务。
                    val armed = type != DECO_TYPE_NIGHT
                    logDecoWrite(type, armed)
                    if (armed && enabled()) {
                        armTransaction("deco_write", "type:$type")
                    }
                } catch (t: Throwable) {
                    log("deco_write_arm failed, fail-open: $t")
                }
            }
        })
    }

    // ---------- v1.0.3：deco 广播置位（赶在接收器执行前） ----------

    private fun hookDecoBroadcastArm(lpparam: XC_LoadPackage.LoadPackageParam) {
        val lbm = XposedHelpers.findClass(LOCAL_BROADCAST_CLASS, lpparam.classLoader)
        val send: Method = lbm.declaredMethods.firstOrNull { m ->
            m.name == "sendBroadcast" && m.parameterTypes.size == 1 &&
                m.parameterTypes[0] == Intent::class.java
        } ?: throw NoSuchMethodException("LocalBroadcastManager.sendBroadcast not found")
        XposedBridge.hookMethod(send, object : XC_MethodHook() {
            override fun beforeHookedMethod(param: MethodHookParam) {
                try {
                    val intent = param.args[0] as? Intent ?: return
                    if (intent.action != DECO_BROADCAST_ACTION) return
                    logObs("deco broadcast sent thread=${threadName()}")
                    if (enabled()) armTransaction("deco_broadcast", null)
                } catch (t: Throwable) {
                    log("deco_broadcast_arm failed, fail-open: $t")
                }
            }
        })
    }

    // ---------- cancelNightMode 拦截（事务判据 + 手动链路白名单） ----------

    private fun hookSkinFlipBlock(lpparam: XC_LoadPackage.LoadPackageParam) {
        val skinManager = XposedHelpers.findClass(SKIN_MANAGER_CLASS, lpparam.classLoader)
        // dex 方法 judian(Activity)V = SkinManager.cancelNightMode
        // 本体。同类另有 judian()、judian(Context)、judian(String)
        // 等重载，按「单参 Activity + void 返回」唯一对位。
        val cancelNight: Method = skinManager.declaredMethods.firstOrNull { m ->
            m.name == "judian" && m.parameterTypes.size == 1 &&
                m.parameterTypes[0] == Activity::class.java &&
                m.returnType == Void.TYPE
        } ?: throw NoSuchMethodException("SkinManager.cancelNightMode not found")
        XposedBridge.hookMethod(cancelNight, object : XC_MethodHook() {
            override fun beforeHookedMethod(param: MethodHookParam) {
                try {
                    val frames = Throwable().stackTrace
                    val guard = applyGuard.get() == true
                    val txn = inTransaction()
                    val channel = frames.any {
                        it.className.startsWith(THEME_CHANNEL_PACKAGE) ||
                            it.className.startsWith(SETTING_CHANNEL_PACKAGE)
                    }
                    val manual = isManualChain(frames)
                    val blocked = enabled() && (guard || txn || channel) && !manual
                    val via = when {
                        guard -> "guard"
                        txn -> "txn:${txnSource.get() ?: "?"}"
                        channel -> "stack"
                        else -> "none"
                    }
                    // 无条件观测：完整调用栈（全部帧）+ 线程名，
                    // 拦没拦、经哪条链，一次看清。
                    logObs(
                        "cancelNightMode: blocked=$blocked via=$via manual=$manual " +
                            "theme=${txnTheme.get() ?: "-"} thread=${threadName()} " +
                            "stack=${fullStack(frames)}"
                    )
                    if (blocked) {
                        param.result = null
                        logFlip(via)
                    }
                } catch (t: Throwable) {
                    log("skin_flip_block failed, fail-open: $t")
                }
            }
        })
    }

    /**
     * 手动/系统链路白名单（红线）：命中任一帧即永远放行。
     * - goChangeNightModeDialog：阅读页菜单的日夜切换按钮
     *   处理器（方法名未混淆，跨版本稳定）；
     * - com.qq.reader.methodchannel 包：changeNightMode 的
     *   Dart 手动发令实现（ah.search(ZZ)）；夜间事件分发类
     *   qdcb 自身除外（翻转的事件就是从它发出的，不能凭它
     *   自身在栈上就放行）；
     * - qddh.cihai：跟随系统流程在 SkinManager 内部的自调用；
     * - com.qq.reader.common.dialog 包：夜间确认弹窗的确认
     *   回调（其 judian 发生在应用写入之前，时序上事务也
     *   未开，此为双保险）。
     * 逃逸的广播接收器链（ReaderPageActivity$* +
     * LocalBroadcastManager/Handler 中转）不含以上任何帧。
     */
    private fun isManualChain(frames: Array<StackTraceElement>): Boolean {
        for (f in frames) {
            val cn = f.className
            if (cn == DARK_DISPATCH_CLASS) continue
            if (f.methodName == "goChangeNightModeDialog") return true
            if (cn.startsWith(METHODCHANNEL_PACKAGE)) return true
            if (cn == SKIN_MANAGER_CLASS && f.methodName == "cihai") return true
            if (cn.startsWith(DIALOG_PACKAGE)) return true
        }
        return false
    }

    /**
     * 完整调用栈：全部帧（简类名#方法），只去掉本模块与
     * Xposed 框架自身的头部帧——v1.0.2 只取 com.qq.reader
     * 前 6 帧，把 Handler/LocalBroadcastManager 等中转帧
     * 过滤没了，本版全保留。
     */
    private fun fullStack(frames: Array<StackTraceElement>): String {
        val sb = StringBuilder()
        var taken = 0
        for (f in frames) {
            val cn = f.className
            if (cn.startsWith("io.github.yuxiximyxx.") ||
                cn.startsWith("de.robv.android.xposed.") ||
                cn == "java.lang.Thread"
            ) continue
            if (taken > 0) sb.append('>')
            sb.append(cn.substringAfterLast('.')).append('#').append(f.methodName)
            if (++taken >= 80) break
        }
        return if (sb.isEmpty()) "-" else sb.toString()
    }

    // ---------- 原生→Dart 夜间事件分发观测/拦截（同一判据） ----------

    private fun hookDarkNotifyGuard(lpparam: XC_LoadPackage.LoadPackageParam) {
        val dispatch = XposedHelpers.findClass(DARK_DISPATCH_CLASS, lpparam.classLoader)
        // dex 方法 search(boolean)V = FlutterChannelDispatch
        // .dispatchSetDarkModeEvent：原生通知 Dart 夜间状态变化
        // 的唯一漏斗（cancelNightMode 尾部调它发 night=false）。
        val darkEvent: Method = dispatch.declaredMethods.firstOrNull { m ->
            m.name == "search" && m.parameterTypes.size == 1 &&
                m.parameterTypes[0] == Boolean::class.javaPrimitiveType &&
                m.returnType == Void.TYPE
        } ?: throw NoSuchMethodException("dispatchSetDarkModeEvent not found")
        XposedBridge.hookMethod(darkEvent, object : XC_MethodHook() {
            override fun beforeHookedMethod(param: MethodHookParam) {
                try {
                    val night = param.args[0] as? Boolean ?: return
                    // 只拦「退出夜间」的通知，且只在主题应用事务
                    // 内拦；手动/系统链路（白名单）与进入夜间
                    // （true）永远放行。
                    val frames = Throwable().stackTrace
                    val blocked = !night && enabled() &&
                        (applyGuard.get() == true || inTransaction()) &&
                        !isManualChain(frames)
                    logObs(
                        "darkModeEvent: night=$night blocked=$blocked " +
                            "thread=${threadName()}"
                    )
                    if (blocked) {
                        param.result = null
                        logObs("dark event blocked: night=false suppressed")
                    }
                } catch (t: Throwable) {
                    log("dark_notify_guard failed, fail-open: $t")
                }
            }
        })
    }

    // ---------- v1.0.4：全局导航条沉浸 / v1.0.5：底色断层 ----------

    /** 宿主为每个窗口写过的导航条颜色（= 当前皮肤表面色信号）。 */
    private val intendedNavColors =
        Collections.synchronizedMap(WeakHashMap<Window, Int>())

    /** 已经过生命周期沉浸断言的 Activity 窗口（弹窗窗口不入册）。 */
    private val immersiveWindows: MutableSet<Window> = Collections.synchronizedSet(
        Collections.newSetFromMap(WeakHashMap<Window, Boolean>()),
    )

    /** 每个窗口已刷上的背景色，避免重复刷与日志刷屏。 */
    private val paintedBgColors =
        Collections.synchronizedMap(WeakHashMap<Window, Int>())

    /** 按 Activity 类名缓存「窗口背景可刷实色」判定。 */
    private val bgPaintAllowedCache =
        Collections.synchronizedMap(HashMap<String, Boolean>())

    private fun hookNavImmersive(lpparam: XC_LoadPackage.LoadPackageParam) {
        // 1) Activity 生命周期必经点：子类 onCreate/onResume 都要
        //    调 super，基类实现必经。onCreate 断言一次、onResume
        //    再断言一次（盖住宿主在 onStart/onResume 里自设的
        //    窗口参数与切页后的状态），后开的页面同样生效。
        val applyOnLifecycle = object : XC_MethodHook() {
            override fun afterHookedMethod(param: MethodHookParam) {
                try {
                    if (!navImmersiveEnabled()) return
                    applyNavImmersive(param.thisObject as? Activity)
                } catch (t: Throwable) {
                    log("nav_immersive lifecycle apply failed, fail-open: $t")
                }
            }
        }
        XposedHelpers.findAndHookMethod(
            Activity::class.java, "onCreate", Bundle::class.java, applyOnLifecycle,
        )
        XposedHelpers.findAndHookMethod(
            Activity::class.java, "onResume", applyOnLifecycle,
        )

        // 2) Window setter 必经点：以 PhoneWindow 为起点解析方法
        //    （findAndHookMethod 沿继承链找声明处，PhoneWindow
        //    重写的与 Window 基类的都能对位）。宿主任何时候——
        //    包括运行中切皮肤——把导航条设回不透明色、重新置
        //    半透明标记或打开对比度强制，都在入口改回沉浸形态。
        //    弹窗窗口同为 PhoneWindow，一并覆盖。
        val phoneWindow = XposedHelpers.findClass(PHONE_WINDOW_CLASS, lpparam.classLoader)
        XposedHelpers.findAndHookMethod(
            phoneWindow, "setNavigationBarColor", Int::class.javaPrimitiveType,
            object : XC_MethodHook() {
                override fun beforeHookedMethod(param: MethodHookParam) {
                    try {
                        // v1.0.5：先原样记录宿主想要的导航条颜色
                        // （当前皮肤表面色信号），只收全不透明色；
                        // 记录不受开关控制，开关关时不改写不刷。
                        val color = param.args[0] as? Int ?: return
                        val window = param.thisObject as? Window ?: return
                        if (Color.alpha(color) == 0xFF) {
                            val prev = intendedNavColors.put(window, color)
                            if (navImmersiveEnabled() && prev != color &&
                                immersiveWindows.contains(window)
                            ) {
                                paintWindowBackground(window, color, "appbar")
                            }
                        }
                        if (!navImmersiveEnabled()) return
                        if (color != Color.TRANSPARENT) {
                            param.args[0] = Color.TRANSPARENT
                        }
                    } catch (t: Throwable) {
                        log("nav_immersive setNavigationBarColor failed, fail-open: $t")
                    }
                }
            },
        )
        XposedHelpers.findAndHookMethod(
            phoneWindow, "setFlags",
            Int::class.javaPrimitiveType, Int::class.javaPrimitiveType,
            object : XC_MethodHook() {
                override fun beforeHookedMethod(param: MethodHookParam) {
                    try {
                        if (!navImmersiveEnabled()) return
                        val flags = param.args[0] as? Int ?: return
                        val mask = param.args[1] as? Int ?: return
                        if (mask and TRANSLUCENT_NAVIGATION != 0) {
                            param.args[0] = flags and TRANSLUCENT_NAVIGATION.inv()
                        }
                    } catch (t: Throwable) {
                        log("nav_immersive setFlags failed, fail-open: $t")
                    }
                }
            },
        )
        XposedHelpers.findAndHookMethod(
            phoneWindow, "addFlags", Int::class.javaPrimitiveType,
            object : XC_MethodHook() {
                override fun beforeHookedMethod(param: MethodHookParam) {
                    try {
                        if (!navImmersiveEnabled()) return
                        val flags = param.args[0] as? Int ?: return
                        if (flags and TRANSLUCENT_NAVIGATION != 0) {
                            param.args[0] = flags and TRANSLUCENT_NAVIGATION.inv()
                        }
                    } catch (t: Throwable) {
                        log("nav_immersive addFlags failed, fail-open: $t")
                    }
                }
            },
        )
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            XposedHelpers.findAndHookMethod(
                phoneWindow, "setNavigationBarContrastEnforced",
                Boolean::class.javaPrimitiveType,
                object : XC_MethodHook() {
                    override fun beforeHookedMethod(param: MethodHookParam) {
                        try {
                            if (!navImmersiveEnabled()) return
                            if (param.args[0] == true) param.args[0] = false
                        } catch (t: Throwable) {
                            log("nav_immersive setContrastEnforced failed, fail-open: $t")
                        }
                    }
                },
            )
        }
    }

    /**
     * 把单个 Activity 窗口断言成导航条沉浸形态：系统栏保持
     * 显示，窗口背景延伸铺满到导航条之下。不隐藏导航条、
     * 不加实色底带、不给内容垫高。布局标志只做 OR 合并，
     * 不动宿主自己的可见性标志（阅读页全屏时自管的显隐
     * 不受影响）。
     *
     * v1.0.5 起同时管底色断层：窗口登记入册后，若已有宿主
     * 为该窗口写过的导航条颜色记录，立刻把窗口背景刷成
     * 该色；没有记录则挂一帧后的采样兜底。
     */
    private fun applyNavImmersive(activity: Activity?) {
        activity ?: return
        val window = activity.window ?: return
        immersiveWindows.add(window)
        window.addFlags(WindowManager.LayoutParams.FLAG_DRAWS_SYSTEM_BAR_BACKGROUNDS)
        window.clearFlags(TRANSLUCENT_NAVIGATION)
        if (window.navigationBarColor != Color.TRANSPARENT) {
            window.navigationBarColor = Color.TRANSPARENT
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q &&
            window.isNavigationBarContrastEnforced
        ) {
            window.isNavigationBarContrastEnforced = false
        }
        val decor = window.decorView
        val vis = decor.systemUiVisibility
        val target = vis or View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION or
            View.SYSTEM_UI_FLAG_LAYOUT_STABLE
        if (target != vis) decor.systemUiVisibility = target
        // v1.0.5：底色跟随
        val recorded = intendedNavColors[window]
        if (recorded != null) {
            if (bgPaintAllowed(activity)) {
                paintWindowBackground(window, recorded, "lifecycle")
            }
        } else {
            scheduleBgSample(activity, window)
        }
    }

    /**
     * 该 Activity 的窗口背景能不能刷实色：半透明 / 悬浮
     * 窗口要透出下层 Activity，主题 windowBackground 本
     * 就是全透明色的窗口同理，一律跳过。判定按类名缓存。
     */
    private fun bgPaintAllowed(activity: Activity): Boolean {
        val key = activity.javaClass.name
        bgPaintAllowedCache[key]?.let { return it }
        var allowed = true
        try {
            val a = activity.theme.obtainStyledAttributes(
                intArrayOf(
                    android.R.attr.windowIsTranslucent,
                    android.R.attr.windowIsFloating,
                    android.R.attr.windowBackground,
                ),
            )
            try {
                if (a.getBoolean(0, false) || a.getBoolean(1, false)) {
                    allowed = false
                } else {
                    val bg = a.getDrawable(2)
                    if (bg is ColorDrawable && Color.alpha(bg.color) == 0) {
                        allowed = false
                    }
                }
            } finally {
                a.recycle()
            }
        } catch (t: Throwable) {
            log("nav bg paint check failed, fail-open: $t")
        }
        bgPaintAllowedCache[key] = allowed
        return allowed
    }

    /** 把窗口背景刷成指定色（同色不重复刷，换色才打日志）。 */
    private fun paintWindowBackground(window: Window, color: Int, source: String) {
        try {
            if (paintedBgColors[window] == color) return
            window.setBackgroundDrawable(ColorDrawable(color))
            paintedBgColors[window] = color
            logObs(
                "nav bg follow: color=#%08X src=%s".format(color, source),
            )
        } catch (t: Throwable) {
            log("nav bg paint failed, fail-open: $t")
        }
    }

    /**
     * 无导航条颜色记录时的兜底：等一帧后采样内容根视图的
     * 背景色（原生页的根布局背景即页面底色）。期间宿主若
     * 写了导航条颜色则以记录为准，不再采样。采样不到就
     * 不动（fail-open，保持宿主原窗口背景）。
     */
    private fun scheduleBgSample(activity: Activity, window: Window) {
        try {
            if (!bgPaintAllowed(activity)) return
            val decor = window.decorView
            decor.post {
                try {
                    if (!navImmersiveEnabled()) return@post
                    if (intendedNavColors.containsKey(window)) return@post
                    if (paintedBgColors.containsKey(window)) return@post
                    val content = decor.findViewById<ViewGroup>(android.R.id.content)
                    val root = content?.getChildAt(0)
                    val sampled = (root?.background as? ColorDrawable)?.color
                        ?: (decor.background as? ColorDrawable)?.color
                    if (sampled != null && Color.alpha(sampled) == 0xFF) {
                        paintWindowBackground(window, sampled, "sample")
                    }
                } catch (t: Throwable) {
                    log("nav bg sample failed, fail-open: $t")
                }
            }
        } catch (t: Throwable) {
            log("nav bg sample schedule failed, fail-open: $t")
        }
    }

    private fun navImmersiveEnabled(): Boolean {
        val app: Context = AndroidAppHelper.currentApplication() ?: return true
        return QqConfig.bool(app, QqConfig.KEY_NAV_IMMERSIVE)
    }

    // ---------- 基建 ----------

    private fun enabled(): Boolean {
        val app: Context = AndroidAppHelper.currentApplication() ?: return true
        return QqConfig.bool(app, QqConfig.KEY_NIGHT_CUSTOM_UNLOCK)
    }

    private fun threadName(): String = Thread.currentThread().name

    /** 开进程级主题应用事务：置位点见类头注释，跨线程有效。 */
    private fun armTransaction(source: String, theme: String?) {
        txnSource.set(source)
        if (theme != null) txnTheme.set(theme)
        txnDeadline.set(System.currentTimeMillis() + WINDOW_MS)
    }

    private fun inTransaction(): Boolean {
        return System.currentTimeMillis() <= txnDeadline.get()
    }

    private fun install(name: String, block: () -> Unit) {
        try {
            block()
            log("installed: $name")
        } catch (t: Throwable) {
            log("FAILED: $name -> $t")
        }
    }

    private fun logHit(name: String) {
        if (hitCount.incrementAndGet() <= 50) log("gate bypassed: $name")
    }

    private fun logFlip(via: String) {
        if (flipCount.incrementAndGet() <= 50) {
            log("skin flip blocked: cancelNightMode via $via")
        }
    }

    private fun logReadTheme(themeName: String) {
        if (readThemeCount.incrementAndGet() <= 50) {
            log("bridge setReadTheme: $themeName thread=${threadName()}")
        }
    }

    private fun logDispatch(methodName: String) {
        if (dispatchCount.incrementAndGet() <= 200) {
            log("obs setting dispatch: $methodName thread=${threadName()}")
        }
    }

    private fun logDecoWrite(type: Int, armed: Boolean) {
        if (decoWriteCount.incrementAndGet() <= 100) {
            log("obs decoWrite: type=$type armed=$armed thread=${threadName()}")
        }
    }

    private fun logObs(what: String) {
        if (obsCount.incrementAndGet() <= 100) log("obs $what")
    }

    private fun log(msg: String) {
        // 魔方双通道：logcat 与 LSPosed 日志各写一份，
        // [QQPure] 标记与独立版一致保留。
        try {
            Log.i("QQPure", msg)
        } catch (t: Throwable) {
            // ignore
        }
        try {
            XposedBridge.log("[QQPure] $msg")
        } catch (t: Throwable) {
            // ignore
        }
    }

    companion object {
        private const val TARGET_PACKAGE = "com.qq.reader"
        private const val CHANNEL_CLASS =
            "com.qq.reader.flutterreaderpage.channel.theme.qdaa"
        private const val GATE_B_LAMBDA_CLASS =
            "com.qq.reader.flutterreaderpage.channel.theme.ReaderThemeChannel\$handleDownloadAndUseTheme\$1"
        private const val THEME_DATA_CLASS = "com.qq.reader.plugin.search.qdae"
        private const val SKIN_MANAGER_CLASS = "com.qq.reader.plugin.qddh"
        private const val SETTING_CHANNEL_CLASS =
            "com.qq.reader.flutterreaderpage.channel.setting.qdaa"
        private const val DECO_CONFIG_CLASS =
            "com.qq.reader.appconfig.qdaa\$qdec"
        private const val DARK_DISPATCH_CLASS =
            "com.qq.reader.methodchannel.qdcb"
        private const val LOCAL_BROADCAST_CLASS =
            "androidx.localbroadcastmanager.content.LocalBroadcastManager"
        private const val THEME_CHANNEL_PACKAGE =
            "com.qq.reader.flutterreaderpage.channel.theme."
        private const val SETTING_CHANNEL_PACKAGE =
            "com.qq.reader.flutterreaderpage.channel.setting."
        private const val METHODCHANNEL_PACKAGE =
            "com.qq.reader.methodchannel."
        private const val DIALOG_PACKAGE =
            "com.qq.reader.common.dialog."
        private const val DECO_BROADCAST_ACTION =
            "BROADCAST_DECO_READING_BG_UPDATE"
        private const val DECO_TYPE_NIGHT = 12
        private const val PHONE_WINDOW_CLASS =
            "com.android.internal.policy.PhoneWindow"
        private const val TRANSLUCENT_NAVIGATION =
            WindowManager.LayoutParams.FLAG_TRANSLUCENT_NAVIGATION
        private const val WINDOW_MS = 20_000L
        private val hitCount = AtomicInteger(0)
        private val flipCount = AtomicInteger(0)
        private val readThemeCount = AtomicInteger(0)
        private val dispatchCount = AtomicInteger(0)
        private val decoWriteCount = AtomicInteger(0)
        private val obsCount = AtomicInteger(0)

        // 进程级主题应用事务（跨线程）：截止时间、来源、主题。
        private val txnDeadline = AtomicLong(0)
        private val txnSource = AtomicReference<String?>(null)
        private val txnTheme = AtomicReference<String?>(null)
    }

    /** 主题应用同步执行期间置位（同线程信号，事务的快速通道）。 */
    private val applyGuard = ThreadLocal<Boolean>()
}
