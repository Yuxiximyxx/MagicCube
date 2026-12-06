package io.github.yuxiximyxx.honortoolbox.xiaoxingauto

import android.content.Context
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper

/**
 * 独立版 XiaoxingAuto 的数据一次性迁移（v1.11.28 合入）：独立
 * 版的全部配置（账户清单、支出/收入分类清单、商户→分类记忆、
 * 各开关与默认账户）都在它自己的 ConfigProvider 供出的那一
 * 份 config JSON 里，魔方侧在「魔方侧尚无任何配置数据」时
 * 试着经 content://io.github.yuxiximyxx.xiaoxingauto.config
 * 的 call("get") 读一次，读到就原样存进魔方镜像偏好，此后
 * 与独立版再无关系。
 *
 * 口径：
 * - 只迁一次：尝试过（无论成败）即在魔方偏好里落
 *   [KEY_ATTEMPTED] 标记，不再重复敲独立版 Provider；
 * - 魔方侧已有数据（用户已在本页保存过任何配置）时直接
 *   标记完成、绝不覆盖；
 * - 独立版没装 / Provider 读不到时静默跳过，不报错、不弹
 *   提示（设置页说明文案里写明了这一条）；
 * - IPC 在后台线程做，写盘前再查一次魔方侧无数据防竞态；
 *   完成回调在主线程执行（设置页据此刷新首屏状态）。
 *
 * 触发点两个：设置子页首次打开、[XiaoxingConfigProvider]
 * 首次被 hook 侧 call("get")（用户没先开子页就付了款时，
 * 迁移也能赶在配置下发前完成一轮尝试）。
 */
object XiaoxingMigration {

    private const val STANDALONE_AUTHORITY = "io.github.yuxiximyxx.xiaoxingauto.config"
    private const val KEY_ATTEMPTED = "migration_attempted"

    @Volatile
    private var inFlight = false

    fun maybeMigrate(context: Context, onDone: (() -> Unit)? = null) {
        val appCtx = context.applicationContext ?: context
        val prefs = appCtx.getSharedPreferences(ConfigStore.PREFS_NAME, Context.MODE_PRIVATE)
        if (prefs.getBoolean(KEY_ATTEMPTED, false)) {
            onDone?.invoke()
            return
        }
        if (ConfigStore.hasOwnData(appCtx)) {
            prefs.edit().putBoolean(KEY_ATTEMPTED, true).apply()
            onDone?.invoke()
            return
        }
        if (inFlight) return
        inFlight = true
        Thread {
            try {
                val text = readStandaloneConfig(appCtx)
                if (text != null && !ConfigStore.hasOwnData(appCtx)) {
                    // 校验能解出有效配置才落盘，坏数据不迁
                    val parsed = ConfigStore.fromJson(text)
                    ConfigStore.saveRaw(appCtx, ConfigStore.toJson(parsed))
                    LogStore.append(appCtx, "[migration] 已从独立版 XiaoxingAuto 导入一份配置")
                }
            } catch (t: Throwable) {
                // 读不到就跳过（独立版未装/Provider 不可用），不报错
            } finally {
                try {
                    appCtx.getSharedPreferences(ConfigStore.PREFS_NAME, Context.MODE_PRIVATE)
                        .edit().putBoolean(KEY_ATTEMPTED, true).apply()
                } catch (t: Throwable) {
                    // 标记都写不进时算了，下次再试一轮也无妨
                }
                inFlight = false
                if (onDone != null) {
                    Handler(Looper.getMainLooper()).post { onDone() }
                }
            }
        }.apply { isDaemon = true; name = "xiaoxing-migration" }.start()
    }

    /** 经独立版自己的 ConfigProvider 读它的 config JSON；读不到返回 null。 */
    private fun readStandaloneConfig(context: Context): String? {
        val uri = Uri.parse("content://$STANDALONE_AUTHORITY")
        val bundle: Bundle? = context.contentResolver.call(
            uri, ConfigStore.PROVIDER_METHOD_GET, null, null,
        )
        return bundle?.getString(ConfigStore.PROVIDER_EXTRA_CONFIG)
            ?.takeIf { it.isNotBlank() }
    }
}
