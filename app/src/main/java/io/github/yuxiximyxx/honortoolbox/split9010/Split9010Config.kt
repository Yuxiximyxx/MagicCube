package io.github.yuxiximyxx.honortoolbox.split9010

import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.provider.MediaStore
import java.io.File

/**
 * 90:10 分屏跨进程配置（v1.18.0 随独立版 HonorSplit9010
 * v0.3.0 合入魔方）：独立版走 Provider 直供，魔方内改走
 * 与锁屏岛同款的 stamp 文件通道（设置侧经 MediaStore 写
 * Download/HonorToolbox/split9010_stamp.txt、SystemUI 侧
 * 文件 IO 现读 + 3 秒节流），避免再加一个 Provider。
 * 格式逐行：0: enabled / 1: showPeekIcon / 2: diagLog /
 * 3: stamp。默认值与独立版一致（总开关开、露边图标关），
 * 诊断日志按合入建议默认关（独立版默认开是探针期口径）。
 * 设置侧镜像偏好 split9010_settings，系统页总开关与计数
 * 读镜像、改开关同步重写 stamp。
 */
object Split9010Config {
    const val TAG = "HonorSplit9010"
    const val TARGET_PACKAGE = "com.android.systemui"

    /** 第三重熔断：该文件存在时立即禁用全部功能并回退原厂分屏，无需重启掉临时 root */
    const val KILL_FILE_PATH = "/data/local/tmp/split9010_disable"

    val BASE_DIR = File("/sdcard/Download/HonorToolbox")
    val STAMP_FILE = File(BASE_DIR, "split9010_stamp.txt")
    const val REL_DIR = "Download/HonorToolbox"
    const val STAMP_NAME = "split9010_stamp.txt"
    const val PREFS_NAME = "split9010_settings"

    data class Cfg(
        val enabled: Boolean = true,
        val showPeekIcon: Boolean = false,
        val diagLog: Boolean = false,
    )

    fun format(c: Cfg, stamp: Long): String =
        "${if (c.enabled) 1 else 0}\n${if (c.showPeekIcon) 1 else 0}\n" +
            "${if (c.diagLog) 1 else 0}\n$stamp\n"

    /** hook 侧现读；正本与「split9010_stamp (n).txt」副本取 stamp 最大的一份。 */
    fun read(): Cfg {
        return try {
            val files = BASE_DIR.listFiles()?.filter {
                it.isFile && Regex("""split9010_stamp( \(\d+\))?\.txt""").matches(it.name)
            } ?: return Cfg()
            var best: Cfg? = null; var bestStamp = -1L
            for (f in files) {
                val lines = f.readText().split('\n').map { it.trim() }
                if (lines.size < 3) continue
                val s = lines.getOrNull(3)?.toLongOrNull() ?: 0L
                if (s >= bestStamp) {
                    bestStamp = s
                    best = Cfg(
                        enabled = lines[0] != "0",
                        showPeekIcon = lines[1] != "0",
                        diagLog = lines[2] != "0",
                    )
                }
            }
            best ?: Cfg()
        } catch (t: Throwable) { Cfg() }
    }

    /** 设置侧读镜像偏好（缺省与独立版一致）。 */
    fun readMirror(context: Context): Cfg {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        return Cfg(
            enabled = prefs.getBoolean("enabled", true),
            showPeekIcon = prefs.getBoolean("showPeekIcon", false),
            diagLog = prefs.getBoolean("diagLog", false),
        )
    }

    /** 设置侧写镜像 + stamp 下发；返回 stamp 是否写成。 */
    fun writeMirror(context: Context, cfg: Cfg): Boolean {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).edit()
            .putBoolean("enabled", cfg.enabled)
            .putBoolean("showPeekIcon", cfg.showPeekIcon)
            .putBoolean("diagLog", cfg.diagLog)
            .apply()
        return writeStamp(context, cfg)
    }

    private fun writeStamp(context: Context, cfg: Cfg): Boolean {
        val payload = format(cfg, System.currentTimeMillis()).toByteArray()
        try {
            val resolver = context.contentResolver
            val collection = MediaStore.Downloads.EXTERNAL_CONTENT_URI
            val values = ContentValues().apply {
                put(MediaStore.Downloads.DISPLAY_NAME, STAMP_NAME)
                put(MediaStore.Downloads.RELATIVE_PATH, REL_DIR)
                put(MediaStore.Downloads.MIME_TYPE, "text/plain")
            }
            var uri: Uri? = null
            resolver.query(
                collection, arrayOf(MediaStore.Downloads._ID),
                "${MediaStore.Downloads.DISPLAY_NAME}=? AND ${MediaStore.Downloads.RELATIVE_PATH}=?",
                arrayOf(STAMP_NAME, "$REL_DIR/"), null
            )?.use { c ->
                if (c.moveToFirst()) {
                    uri = Uri.withAppendedPath(collection, c.getLong(0).toString())
                }
            }
            if (uri == null) uri = resolver.insert(collection, values)
            if (uri != null) {
                resolver.openOutputStream(uri, "wt")?.use { out -> out.write(payload) }
                return true
            }
        } catch (_: Throwable) {}
        // 回落直写（兼容已授存储权限场景）
        return try {
            BASE_DIR.mkdirs()
            STAMP_FILE.writeBytes(payload)
            true
        } catch (_: Throwable) { false }
    }
}
