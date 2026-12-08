package io.github.yuxiximyxx.honortoolbox.xiaoxingauto

import android.app.Notification
import android.content.Context
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import androidx.core.app.NotificationManagerCompat

/**
 * 建设银行来源的进程外抓账通道（v1.11.48，小乐点名止血后
 * 换路线）：本服务跑在**魔方自身进程**里，经系统「通知
 * 读取」权限读系统通知，只处理发件包为
 * [CCB_PACKAGE] 的通知——建行进程内不留任何 hook 足迹。
 *
 * 为什么撤进程内路线：v1.11.47 把建行列进 Xposed 作用域
 * 后，建行（9.8.2）启动约 2 秒即 SIGSEGV 自毁、反复重启
 * （dropbox tombstone 实证：pc/lr/sp 全清、回溯只剩 2 帧
 * 未知地址——加固 SDK 检测到进程内 hook 后的故意自毁，
 * 不是解析代码的 bug），桌面图标点不进去。本版起建行从
 * xposedscope 与全部分发撤下，stealth 方向不尝试。
 *
 * 链路：通知文本喂给既有的 [CcbParser.parseNotification]
 * （v1.11.47 的银行句式解析，原在建行进程内用，现只准在
 * 模块自身进程里用），命中后走与微信/支付宝完全相同的一
 * 条入账链——[ConfirmLauncher] 确认窗（同一 120 秒去重、
 * 同一落盘去重权威）、[RouteHint] 按线索预选「建设银行
 * 储蓄卡」、小星官方 Scheme 入账。开关仍是
 * [Config.ccbEnabled]，语义改为本通道的开关。
 *
 * 不确定性（如实）：建行 App 是否发系统通知、通知文案是
 * 否符合 [CcbParser] 的句式，都没有样本——若它根本不发
 * 通知，本通道就是空转。为此连接事件与每一笔建行通知
 * （计数 + 原文摘录 + 解析结论）都经 [LogStore] 落进诊断
 * 日志（notify-hit 行注明来源 ccb-listener），真机导出
 * 即可定案，不靠猜。
 */
class CcbNotificationListener : NotificationListenerService() {

    override fun onListenerConnected() {
        super.onListenerConnected()
        val count = prefs().getLong(KEY_COUNT, 0)
        LogStore.append(
            applicationContext,
            "[ccb-listener] 通知监听已连接（建行进程外通道生效）；" +
                "此前累计收到建行通知 $count 条",
        )
    }

    override fun onListenerDisconnected() {
        super.onListenerDisconnected()
        LogStore.append(applicationContext, "[ccb-listener] 通知监听已断开")
    }

    override fun onNotificationPosted(sbn: StatusBarNotification) {
        val n = sbn
        if (n.packageName != CCB_PACKAGE) return
        val ctx = applicationContext
        val count = prefs().getLong(KEY_COUNT, 0) + 1
        prefs().edit()
            .putLong(KEY_COUNT, count)
            .putLong(KEY_LAST_POST, n.postTime)
            .apply()

        val extras = n.notification?.extras
        val title = extras?.getCharSequence(Notification.EXTRA_TITLE)?.toString().orEmpty()
        val text = extras?.getCharSequence(Notification.EXTRA_TEXT)?.toString().orEmpty()
        val bigText = extras?.getCharSequence(Notification.EXTRA_BIG_TEXT)?.toString().orEmpty()
        val subText = extras?.getCharSequence(Notification.EXTRA_SUB_TEXT)?.toString().orEmpty()
        LogStore.append(
            ctx,
            "[ccb-listener] 收到建行通知 #$count：$title / $text" +
                if (bigText.isNotBlank() && bigText != text) " / $bigText" else "",
        )

        val config = ConfigStore.read(ctx)
        if (!config.enabled || !config.ccbEnabled) {
            LogStore.append(ctx, "[ccb-listener] #$count 被开关拦下（总开关/建行开关未开）")
            return
        }
        val parsed = CcbParser.parseNotification(
            title, text, listOf(bigText, subText).joinToString(" "),
        )
        if (parsed == null) {
            LogStore.append(ctx, "[ccb-listener] #$count 未认出动账（见上一行原文）")
            return
        }
        LogStore.append(
            ctx,
            "[notify-hit] ${parsed.type} ¥${parsed.amount} 商户=${parsed.merchant} " +
                "方式=${parsed.payMethod}（来源 ccb-listener；$title / $text）",
        )
        ConfirmLauncher.launch(
            ctx = ctx,
            source = Config.SOURCE_CCB,
            type = parsed.type,
            amount = parsed.amount,
            merchant = parsed.merchant,
            timeMillis = if (n.postTime > 0) n.postTime else System.currentTimeMillis(),
            channel = ConfirmActivity.CHANNEL_NOTIFY,
            payMethod = parsed.payMethod,
        )
    }

    private fun prefs() =
        applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    companion object {
        const val CCB_PACKAGE = "com.chinamworld.main"

        private const val PREFS_NAME = "xiaoxingauto_ccb_listener"
        private const val KEY_COUNT = "count"
        private const val KEY_LAST_POST = "lastPostMillis"

        /** 系统「通知读取」是否已授予本应用（设置页状态行与跳转入口用）。 */
        fun isEnabled(context: Context): Boolean =
            NotificationManagerCompat.getEnabledListenerPackages(context)
                .contains(context.packageName)

        /** 累计收到过的建行通知数（设置页/日志核对用；0 且监听已连接 = 建行没发过系统通知）。 */
        fun receivedCount(context: Context): Long =
            context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .getLong(KEY_COUNT, 0)
    }
}
