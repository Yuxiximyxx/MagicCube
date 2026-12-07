package io.github.yuxiximyxx.honortoolbox.qqpure

import android.content.Context
import android.net.Uri
import android.os.Bundle

/**
 * 开关表与跨进程通道（v1.11.46 随 QQPure 合入魔方，独立版
 * v1.0.5 的配置水平整体移植；独立版 PureConfig 的移植，
 * 仅包名与 Provider authority 换到工具箱名下，通道范式与
 * ShuqiPure / SearchAlias 同款已验范式）：
 *
 * - 设置 App 侧：开关存本应用 SharedPreferences（镜像）；
 * - [QqConfigProvider] 在本应用进程内读同一份镜像，经
 *   call("get") 把全部开关以 boolean 供出；
 * - hook 侧（QQ阅读进程）：[fetch] 现读并带 3 秒缓存——改完开关
 *   不用强停 QQ阅读，下个决策点即生效。
 *
 * 开关清单（key / 默认值）：[KEY_NIGHT_CUSTOM_UNLOCK]
 * （夜间自定义背景/主题直通，默认开；预置主题套配色留夜间
 * 是其核心场景）、[KEY_NAV_IMMERSIVE]（全局导航条沉浸，
 * v1.0.4 随独立版新增，默认开）。
 */
object QqConfig {

    const val PREFS_NAME = "qqpure_settings"

    const val KEY_NIGHT_CUSTOM_UNLOCK = "night_custom_unlock"

    const val KEY_NAV_IMMERSIVE = "nav_immersive"

    /** 全部开关与默认值（顺序即设置页展示顺序）。 */
    val DEFAULTS: Map<String, Boolean> = linkedMapOf(
        KEY_NIGHT_CUSTOM_UNLOCK to true,
        KEY_NAV_IMMERSIVE to true,
    )

    const val PROVIDER_AUTHORITY = "io.github.yuxiximyxx.honortoolbox.qqpure"
    const val PROVIDER_METHOD_GET = "get"
    private val PROVIDER_URI: Uri = Uri.parse("content://$PROVIDER_AUTHORITY")

    private const val CACHE_TTL_MS = 3000L

    // ---------- 设置 App 侧（镜像偏好） ----------

    fun readAll(context: Context): Map<String, Boolean> {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val out = LinkedHashMap<String, Boolean>(DEFAULTS.size)
        for ((key, def) in DEFAULTS) out[key] = prefs.getBoolean(key, def)
        return out
    }

    fun write(context: Context, key: String, value: Boolean) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit().putBoolean(key, value).apply()
    }

    // ---------- hook 侧（Provider 现读 + 缓存） ----------

    @Volatile
    private var cache: Map<String, Boolean>? = null

    @Volatile
    private var cacheAtMs: Long = 0L

    /** 取当前开关表；Provider 读不到时用默认值（与设置页首屏一致）。 */
    fun fetch(context: Context): Map<String, Boolean> {
        val now = System.currentTimeMillis()
        val hit = cache
        if (hit != null && now - cacheAtMs < CACHE_TTL_MS) return hit
        val fresh = readFromProvider(context) ?: DEFAULTS
        cache = fresh
        cacheAtMs = now
        return fresh
    }

    fun bool(context: Context, key: String): Boolean =
        fetch(context)[key] ?: DEFAULTS[key] ?: false

    private fun readFromProvider(context: Context): Map<String, Boolean>? {
        return try {
            val bundle: Bundle? = context.contentResolver.call(
                PROVIDER_URI, PROVIDER_METHOD_GET, null, null,
            )
            if (bundle == null) null else {
                val out = LinkedHashMap<String, Boolean>(DEFAULTS.size)
                for ((key, def) in DEFAULTS) out[key] = bundle.getBoolean(key, def)
                out
            }
        } catch (t: Throwable) {
            null
        }
    }
}
