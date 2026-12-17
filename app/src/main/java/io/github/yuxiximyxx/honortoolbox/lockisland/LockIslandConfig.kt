package io.github.yuxiximyxx.honortoolbox.lockisland

import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.provider.MediaStore
import java.io.File

/**
 * 锁屏岛跨进程配置（v1.17.0 随独立版 v0.6.0 合入魔方）：
 * 通道与独立版同款（设置侧经 MediaStore 写 stamp 文件、
 * SystemUI / 主题编辑侧文件 IO 现读），只是落点从独立版的
 * Download/HonorLockIsland/stamp.txt 迁到魔方统一目录
 * Download/HonorToolbox/lockisland_stamp.txt，与 FeatureGate
 * 的 features.txt 同目录不同名、互不干扰。格式逐行不变：
 * 0: enabled / 1: hideOriginal / 2: musicPriority /
 * 3: shortcuts / 4: stamp / 5: disableFingerprintAvoidance。
 * 设置侧镜像偏好 lockisland_settings（与 lockpanel_settings
 * 同口径），首页总开关与计数读镜像、改开关同步重写 stamp。
 */
object LockIslandConfig {
    val BASE_DIR = File("/sdcard/Download/HonorToolbox")
    val STAMP_FILE = File(BASE_DIR, "lockisland_stamp.txt")
    const val REL_DIR = "Download/HonorToolbox"
    const val STAMP_NAME = "lockisland_stamp.txt"
    const val PREFS_NAME = "lockisland_settings"

    data class Cfg(
        val enabled: Boolean = true,
        val hideOriginal: Boolean = true,
        val musicPriority: Boolean = true,
        val shortcuts: Boolean = true,
        val disableFingerprintAvoidance: Boolean = true,
    )

    fun format(c: Cfg, stamp: Long): String =
        "${if (c.enabled) 1 else 0}\n${if (c.hideOriginal) 1 else 0}\n" +
            "${if (c.musicPriority) 1 else 0}\n${if (c.shortcuts) 1 else 0}\n" +
            "$stamp\n${if (c.disableFingerprintAvoidance) 1 else 0}\n"

    /** hook 侧现读；正本与「lockisland_stamp (n).txt」副本取 stamp 最大的一份。 */
    fun read(): Cfg {
        return try {
            val files = BASE_DIR.listFiles()?.filter {
                it.isFile && Regex("""lockisland_stamp( \(\d+\))?\.txt""").matches(it.name)
            } ?: return Cfg()
            var best: Cfg? = null; var bestStamp = -1L
            for (f in files) {
                val lines = f.readText().split('\n').map { it.trim() }
                if (lines.size < 4) continue
                val s = lines.getOrNull(4)?.toLongOrNull() ?: 0L
                if (s >= bestStamp) {
                    bestStamp = s
                    best = Cfg(
                        enabled = lines[0] != "0",
                        hideOriginal = lines[1] != "0",
                        musicPriority = lines[2] != "0",
                        shortcuts = lines[3] != "0",
                        disableFingerprintAvoidance = lines.getOrNull(5) != "0",
                    )
                }
            }
            best ?: Cfg()
        } catch (t: Throwable) { Cfg() }
    }

    /** 设置侧读镜像偏好（缺省与独立版一致：四项全开）。 */
    fun readMirror(context: Context): Cfg {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        return Cfg(
            enabled = prefs.getBoolean("enabled", true),
            hideOriginal = prefs.getBoolean("hideOriginal", true),
            musicPriority = prefs.getBoolean("musicPriority", true),
            shortcuts = false,
            disableFingerprintAvoidance = prefs.getBoolean("disableFingerprintAvoidance", true),
        )
    }

    /** 设置侧写镜像 + stamp 下发；返回 stamp 是否写成。 */
    fun writeMirror(context: Context, cfg: Cfg): Boolean {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).edit()
            .putBoolean("enabled", cfg.enabled)
            .putBoolean("hideOriginal", cfg.hideOriginal)
            .putBoolean("musicPriority", cfg.musicPriority)
            .putBoolean("disableFingerprintAvoidance", cfg.disableFingerprintAvoidance)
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
