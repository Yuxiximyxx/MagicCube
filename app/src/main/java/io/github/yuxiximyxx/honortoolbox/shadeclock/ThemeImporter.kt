package io.github.yuxiximyxx.honortoolbox.shadeclock

import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.content.SharedPreferences
import android.net.Uri
import android.provider.MediaStore
import android.provider.OpenableColumns
import android.util.Log
import io.github.yuxiximyxx.honortoolbox.shadeclock.theme.ThemePackage
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.text.SimpleDateFormat
import java.util.Collections
import java.util.Date
import java.util.Locale
import java.util.concurrent.atomic.AtomicBoolean
import java.util.zip.ZipFile

/** 已导入主题的一条登记。 */
data class ThemeEntry(val id: String, val name: String)

/**
 * 同步通道的日志标签（魔方 v1.12.1）：此前 PublicStore /
 * ThemeStore 的写入链每个 catch 都静默吞异常，「设置同步
 * 到系统界面失败」到底卡在哪一步、底层是什么异常无从查
 * 起。本版起写入失败一律带步骤与异常打到 logcat（标签
 * ShadeClockSync），下次再犯抓 logcat 即可定案。v1.12.2 起
 * 日志改经 SyncLog 出口：logcat 之外再镜像一份到同目录的
 * sync.log 落文件（见 SyncLog），失败摘要另记 SyncDiagnostics
 * 供设置页上屏——v1.12.1 的失败在真机复现后，用户捞不出
 * logcat，证据链断在最后一公里。
 */
internal const val SYNC_LOG_TAG = "ShadeClockSync"

/**
 * 最近一次同步失败的结构化摘要（魔方 v1.12.2）：writeVerifiedFile
 * 三轮全败时把文件名/最后卡住的步骤/最近底层异常记在这里，
 * 设置页报错时直接显示在报错文案下方，用户不用捞 logcat
 * 就能把失败点说清；同步成功时清掉，不留过期信息误导。
 */
internal object SyncDiagnostics {
    @Volatile
    var lastFailureDetail: String? = null
}

/**
 * 同步链日志出口（魔方 v1.12.2）：ShadeClockSync 的每行日志除
 * 照旧打 logcat 外，再镜像一份到同目录的 sync.log（带时间戳、
 * 追加写），用户用文件管理器就能把日志发回来定案——v1.12.1
 * 只打 logcat、用户捞不出来，等于没留证据。
 * 镜像写 sync.log 走本对象自己的裸 MediaStore 操作（不经
 * PublicStore，避免日志里套日志的递归），失败只落 logcat、
 * 绝不反过来影响同步链本体。sync.log 只是戳记目录里一个普
 * 通文件，文件名不匹配 stamp/restart/style 任何一家的候选
 * 正则，两侧的候选扫描都不会误认它。调用方都在 IO 线程。
 */
internal object SyncLog {

    private val FILES_URI: Uri = MediaStore.Files.getContentUri("external")
    private const val FILE_NAME = "sync.log"
    private val LOG_NAME = Regex("""sync( \(\d+\))?\.log""")
    private const val MAX_BYTES = 192 * 1024
    private val mirrorLock = Any()
    private val mirroring = AtomicBoolean(false)

    /** 最近一次带异常的日志摘要（类名+消息），供失败详情引用。 */
    @Volatile
    var lastErrorSummary: String? = null
        private set

    fun i(context: Context, msg: String) {
        Log.i(SYNC_LOG_TAG, msg)
        mirror(context, "I", msg, null)
    }

    fun w(context: Context, msg: String, t: Throwable? = null) {
        Log.w(SYNC_LOG_TAG, msg, t)
        noteError(t)
        mirror(context, "W", msg, t)
    }

    fun e(context: Context, msg: String, t: Throwable? = null) {
        Log.e(SYNC_LOG_TAG, msg, t)
        noteError(t)
        mirror(context, "E", msg, t)
    }

    private fun noteError(t: Throwable?) {
        if (t != null) {
            lastErrorSummary =
                "${t.javaClass.simpleName}: ${t.message ?: ""}".take(200)
        }
    }

    private fun mirror(context: Context, level: String, msg: String, t: Throwable?) {
        if (!mirroring.compareAndSet(false, true)) return
        try {
            synchronized(mirrorLock) {
                val ts = SimpleDateFormat(
                    "yyyy-MM-dd HH:mm:ss.SSS", Locale.US,
                ).format(Date())
                val line = buildString {
                    append(ts).append(' ').append(level).append(' ').append(msg)
                    if (t != null) {
                        append(" | ").append(t.javaClass.simpleName)
                            .append(": ").append(t.message ?: "")
                    }
                    append('\n')
                }
                appendLine(context, line.toByteArray(Charsets.UTF_8))
            }
        } catch (th: Throwable) {
            // 镜像失败只落 logcat，不许影响同步链本体
            Log.w(SYNC_LOG_TAG, "sync.log 镜像写入失败", th)
        } finally {
            mirroring.set(false)
        }
    }

    /** 读回自有 sync.log 旧内容、拼上新行、整体写回（超限留尾部）。 */
    private fun appendLine(context: Context, line: ByteArray) {
        val cr = context.contentResolver
        val rel = StampStore.STAMP_REL_DIR + "/"
        var uri: Uri? = null
        cr.query(
            FILES_URI,
            arrayOf(
                MediaStore.MediaColumns._ID,
                MediaStore.MediaColumns.DISPLAY_NAME,
            ),
            "${MediaStore.MediaColumns.RELATIVE_PATH}=?",
            arrayOf(rel),
            null,
        )?.use { cursor ->
            val idIdx = cursor.getColumnIndex(MediaStore.MediaColumns._ID)
            val nameIdx = cursor.getColumnIndex(MediaStore.MediaColumns.DISPLAY_NAME)
            while (cursor.moveToNext()) {
                val name = cursor.getString(nameIdx) ?: continue
                if (LOG_NAME.matches(name)) {
                    uri = ContentUris.withAppendedId(FILES_URI, cursor.getLong(idIdx))
                    break
                }
            }
        }
        var existing = ByteArray(0)
        val found = uri
        if (found != null) {
            existing = try {
                cr.openInputStream(found)?.use { it.readBytes() } ?: ByteArray(0)
            } catch (th: Throwable) {
                ByteArray(0)
            }
        }
        var merged = existing + line
        if (merged.size > MAX_BYTES) {
            merged = merged.copyOfRange(merged.size - MAX_BYTES / 2, merged.size)
        }
        val target = found ?: cr.insert(
            FILES_URI,
            ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, FILE_NAME)
                put(MediaStore.MediaColumns.RELATIVE_PATH, rel)
                put(MediaStore.MediaColumns.MIME_TYPE, "text/plain")
            },
        ) ?: return
        cr.openOutputStream(target, "wt")?.use { it.write(merged) }
    }
}

/**
 * 公共 Download 目录的合规读写（MediaStore）：普通应用对
 * /sdcard/Download 无直接文件写权限，经 MediaStore.Files 创建的
 * 自有文件可免权限写入/覆写/删除；SystemUI 侧用普通文件 IO 读。
 */
object PublicStore {

    private val FILES_URI: Uri = MediaStore.Files.getContentUri("external")

    /**
     * 最近一次 insert 的底层异常（魔方 v1.12.3）：writeFile 的
     * 失败有多种成因，writeVerifiedFile 据此判断是否进孤儿行
     * 恢复分支——只有 insert 撞 _data 唯一约束（孤儿行占位）
     * 才走恢复，其余失败维持原重试节奏。writeFile 入口清零。
     */
    @Volatile
    var lastInsertError: Throwable? = null
        private set

    /** relDir 形如 "Download/HonorToolbox/shadeclock/themes/<id>"（无首尾斜杠）。 */
    fun writeFile(context: Context, relDir: String, name: String, data: ByteArray): Boolean {
        val cr = context.contentResolver
        val rel = relDir.trim('/') + "/"
        lastInsertError = null
        return try {
            val uri = queryUri(cr, rel, name) ?: insertFile(context, cr, rel, name)
            if (uri == null) {
                SyncLog.w(context, "writeFile: 查不到且插入失败 $rel$name")
                return false
            }
            val out = cr.openOutputStream(uri, "wt")
            if (out == null) {
                SyncLog.w(context, "writeFile: openOutputStream 返回空 $rel$name")
                return false
            }
            out.use { it.write(data) }
            true
        } catch (t: Throwable) {
            SyncLog.w(context, "writeFile 失败 $rel$name", t)
            false
        }
    }

    /** 流式写入（主题包本体可达几十 MB，不整读进内存）。 */
    fun writeStream(
        context: Context,
        relDir: String,
        name: String,
        input: java.io.InputStream,
    ): Boolean = writeStreamUri(context, relDir, name, input) != null

    /** 流式写入并返回落盘条目的 Uri（迁移校验回读要用）；失败返回 null。 */
    fun writeStreamUri(
        context: Context,
        relDir: String,
        name: String,
        input: java.io.InputStream,
    ): Uri? {
        val cr = context.contentResolver
        val rel = relDir.trim('/') + "/"
        return try {
            val uri = queryUri(cr, rel, name) ?: insertFile(context, cr, rel, name)
            if (uri == null) {
                SyncLog.w(context, "writeStream: 查不到且插入失败 $rel$name")
                return null
            }
            val out = cr.openOutputStream(uri, "wt")
            if (out == null) {
                SyncLog.w(context, "writeStream: openOutputStream 返回空 $rel$name")
                return null
            }
            out.use { input.copyTo(it) }
            uri
        } catch (t: Throwable) {
            SyncLog.w(context, "writeStream 失败 $rel$name", t)
            null
        }
    }

    /** 一条已登记文件的句柄：uri + 完整相对路径（形如 Download/HonorToolbox/shadeclock/themes/<id>/time/time_0.png）。 */
    class StoredFile(val uri: Uri, val fullPath: String)

    /** 枚举 relDir 前缀下的全部自有文件（含子目录）。 */
    fun listFiles(context: Context, relDir: String): List<StoredFile> {
        val cr = context.contentResolver
        val prefix = relDir.trim('/') + "/"
        val out = ArrayList<StoredFile>()
        try {
            cr.query(
                FILES_URI,
                arrayOf(
                    MediaStore.MediaColumns._ID,
                    MediaStore.MediaColumns.RELATIVE_PATH,
                    MediaStore.MediaColumns.DISPLAY_NAME,
                ),
                "${MediaStore.MediaColumns.RELATIVE_PATH} LIKE ?",
                arrayOf("$prefix%"),
                null,
            )?.use { cursor ->
                val idIdx = cursor.getColumnIndex(MediaStore.MediaColumns._ID)
                val relIdx = cursor.getColumnIndex(MediaStore.MediaColumns.RELATIVE_PATH)
                val nameIdx = cursor.getColumnIndex(MediaStore.MediaColumns.DISPLAY_NAME)
                while (cursor.moveToNext()) {
                    val rel = cursor.getString(relIdx) ?: continue
                    val name = cursor.getString(nameIdx) ?: continue
                    out.add(
                        StoredFile(
                            ContentUris.withAppendedId(FILES_URI, cursor.getLong(idIdx)),
                            rel + name,
                        )
                    )
                }
            }
        } catch (t: Throwable) {
            // 尽力而为
        }
        return out
    }

    /**
     * 枚举 relDir 直属（不含子目录）的自有文件，文件名需整名
     * 匹配 nameRegex。戳记/重启标记的副本清理用：listFiles 的
     * 前缀查询会连 themes/ 子目录的文件一并带回，这里按完整
     * 路径的父目录严格过滤，只认直属文件。
     */
    fun listOwnFiles(
        context: Context,
        relDir: String,
        nameRegex: Regex,
    ): List<StoredFile> {
        val dir = relDir.trim('/')
        return listFiles(context, relDir).filter { f ->
            f.fullPath.substringBeforeLast('/', "") == dir &&
                nameRegex.matches(f.fullPath.substringAfterLast('/'))
        }
    }

    /** 读回一条自有文件的内容（写后回读校验用）；读不出返回 null。 */
    fun readOwnFile(context: Context, uri: Uri): ByteArray? {
        return try {
            context.contentResolver.openInputStream(uri)?.use { it.readBytes() }
        } catch (t: Throwable) {
            null
        }
    }

    /** 删除一条已登记文件（文件本体与 MediaStore 条目一并消失）。 */
    fun deleteFile(context: Context, uri: Uri): Boolean {
        return try {
            context.contentResolver.delete(uri, null, null) > 0
        } catch (t: Throwable) {
            false
        }
    }

    /** 删除 relDir 前缀下的全部自有文件，返回删除条数。 */
    fun deleteTree(context: Context, relDir: String): Int {
        val cr = context.contentResolver
        val prefix = relDir.trim('/') + "/"
        var deleted = 0
        try {
            cr.query(
                FILES_URI,
                arrayOf(MediaStore.MediaColumns._ID),
                "${MediaStore.MediaColumns.RELATIVE_PATH} LIKE ?",
                arrayOf("$prefix%"),
                null,
            )?.use { cursor ->
                val idIdx = cursor.getColumnIndex(MediaStore.MediaColumns._ID)
                val ids = ArrayList<Long>()
                while (cursor.moveToNext()) ids.add(cursor.getLong(idIdx))
                for (id in ids) {
                    deleted += cr.delete(ContentUris.withAppendedId(FILES_URI, id), null, null)
                }
            }
        } catch (t: Throwable) {
            // 尽力而为
        }
        return deleted
    }

    private fun queryUri(
        cr: android.content.ContentResolver,
        rel: String,
        name: String,
    ): Uri? {
        return try {
            cr.query(
                FILES_URI,
                arrayOf(MediaStore.MediaColumns._ID),
                "${MediaStore.MediaColumns.RELATIVE_PATH}=? AND ${MediaStore.MediaColumns.DISPLAY_NAME}=?",
                arrayOf(rel, name),
                null,
            )?.use { cursor ->
                if (cursor.moveToFirst()) {
                    ContentUris.withAppendedId(FILES_URI, cursor.getLong(0))
                } else {
                    null
                }
            }
        } catch (t: Throwable) {
            null
        }
    }

    private fun insertFile(
        context: Context,
        cr: android.content.ContentResolver,
        rel: String,
        name: String,
    ): Uri? {
        return try {
            val values = ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, name)
                put(MediaStore.MediaColumns.RELATIVE_PATH, rel)
                put(MediaStore.MediaColumns.MIME_TYPE, mimeFor(name))
            }
            cr.insert(FILES_URI, values)
        } catch (t: Throwable) {
            lastInsertError = t
            SyncLog.w(context, "insertFile 失败 $rel$name", t)
            null
        }
    }

    /**
     * 孤儿行恢复写入（魔方 v1.12.3）：MediaStore 的 files 表里
     * 留着目标路径的孤儿行时——系统界面侧用裸文件 IO 删/建戳
     * 记文件，媒体库索引没跟上，行还在、文件没了——设置侧
     * insert 该路径撞 _data 唯一约束恒定失败（真机证据：
     * SQLiteConstraintException: UNIQUE constraint failed:
     * files._data，附 OS error - 2: No such file or
     * directory），三轮重试救不回来。恢复三步：
     * a. 按路径查现有行（不预设归本安装所有），查到且可写就
     *    经该行 Uri 更新内容并回读比对；
     * b. 查不到或更新被所有权拒，转裸文件 IO 直写同一路径
     *    （系统界面侧本来就是裸 IO 读戳，产物等价），回读走
     *    裸 IO 比对；
     * c. 对该路径调一次 MediaScannerConnection.scanFile 让媒
     *    体库对账：文件在则刷新行、文件不在则清掉孤儿行，
     *    下一轮/下次回归正常 MediaStore 路径。
     * 恢复走哪条、成败如何一律打日志（ShadeClockSync +
     * sync.log）；设置侧若连裸 IO 都写不进（无全部文件访
     * 问），这个事实也明确记下，不许静默吞。调用方在 IO 线
     * 程；scanFile 回调等待有上限，不许拖死同步链。
     */
    fun recoverWrite(
        context: Context,
        relDir: String,
        name: String,
        data: ByteArray,
    ): Boolean {
        val cr = context.contentResolver
        val rel = relDir.trim('/') + "/"
        val absPath = "/sdcard/" + relDir.trim('/') + "/" + name
        var recovered = false
        // a. 经现有行 Uri 更新
        val existing = queryUri(cr, rel, name)
        if (existing != null) {
            try {
                val out = cr.openOutputStream(existing, "wt")
                    ?: throw java.io.IOException("openOutputStream 返回空")
                out.use { it.write(data) }
                val back = readOwnFile(context, existing)
                if (back != null && back.contentEquals(data)) {
                    SyncLog.i(
                        context,
                        "recoverWrite $rel$name：恢复分支 a 经现有行 Uri 更新成功",
                    )
                    recovered = true
                } else {
                    SyncLog.w(
                        context,
                        "recoverWrite $rel$name：恢复分支 a 写入后回读不一致",
                    )
                }
            } catch (t: Throwable) {
                SyncLog.w(
                    context,
                    "recoverWrite $rel$name：恢复分支 a 更新被拒，转裸 IO",
                    t,
                )
            }
        } else {
            SyncLog.i(
                context,
                "recoverWrite $rel$name：按路径查不到现有行" +
                    "（孤儿行对本安装不可见），转裸 IO",
            )
        }
        // b. 裸文件 IO 直写
        if (!recovered) {
            try {
                val file = File(absPath)
                file.parentFile?.mkdirs()
                file.writeBytes(data)
                if (file.readBytes().contentEquals(data)) {
                    SyncLog.i(
                        context,
                        "recoverWrite $rel$name：恢复分支 b 裸 IO 直写成功",
                    )
                    recovered = true
                } else {
                    SyncLog.w(
                        context,
                        "recoverWrite $rel$name：恢复分支 b 写入后回读不一致",
                    )
                }
            } catch (t: Throwable) {
                SyncLog.w(
                    context,
                    "recoverWrite $rel$name：恢复分支 b 裸 IO 直写失败",
                    t,
                )
                val msg = t.message ?: ""
                if (msg.contains("Permission denied") || msg.contains("EACCES")) {
                    SyncLog.e(
                        context,
                        "recoverWrite $rel$name：设置侧无全部文件访问，" +
                            "裸 IO 直写该目录被系统拒绝",
                    )
                }
            }
        }
        // c. 媒体库对账：清/刷新孤儿行，等回调但有上限
        try {
            val latch = java.util.concurrent.CountDownLatch(1)
            android.media.MediaScannerConnection.scanFile(
                context, arrayOf(absPath), null,
            ) { _, _ -> latch.countDown() }
            latch.await(1500, java.util.concurrent.TimeUnit.MILLISECONDS)
            SyncLog.i(context, "recoverWrite $rel$name：已调 scanFile 对账该路径")
        } catch (t: Throwable) {
            SyncLog.w(context, "recoverWrite $rel$name：scanFile 对账失败", t)
        }
        return recovered
    }

    private fun mimeFor(name: String): String = when (name.substringAfterLast('.', "").lowercase()) {
        "png" -> "image/png"
        "jpg", "jpeg" -> "image/jpeg"
        "webp" -> "image/webp"
        "xml" -> "text/xml"
        "ttf" -> "font/ttf"
        "otf" -> "font/otf"
        "txt" -> "text/plain"
        else -> "application/octet-stream"
    }
}

/** 主题登记表（存 settings 偏好）与 stamp.txt 的写入。 */
object ThemeStore {

    const val KEY_THEMES_JSON = "themes_json"
    const val KEY_SELECTED_THEME = "selected_theme_id"
    const val KEY_TOP_STYLE = "top_style"
    const val KEY_HEIGHT_MODE = "height_mode"
    const val KEY_SHOW_BACKGROUND = "show_background"
    const val KEY_SHOW_WIDGETS = "show_widgets"
    const val KEY_OFFSET_DP = "offset_dp"
    const val KEY_OFFSETS_JSON = "offsets_by_theme_json"
    const val KEY_OFFSETS_X_JSON = "offsets_x_by_theme_json"
    const val KEY_WEEKDAY_JSON = "weekday_by_theme_json"
    const val KEY_HIDE_CARRIER = "hide_carrier"
    // 头部卡片（v2.0.32）：模式开关与选中 provider 都是全局
    // 一份（试验功能，不按主题记）；写戳记时下发到第 11/12 行。
    const val KEY_CARD_MODE = "card_mode"
    const val KEY_CARD_PROVIDER = "card_provider"
    // 设备中心退出返回控制中心（独立版 v2.0.39 立项、v1.11.19
    // 随功能合入）：全局一份、默认开；写戳记时下发到第 13 行。
    const val KEY_DEVICE_CENTER_BACK = "device_center_back"

    // ---- 垂直偏移按主题记（v2.0.21）----
    // v2.0.20 及以前偏移是全局一个值（KEY_OFFSET_DP），但各
    // 主题的时钟簇位置/留白不同，一个值套不住所有主题。改
    // 为按 themeId 存一张映射（KEY_OFFSETS_JSON）；戳记格式
    // 不变——写戳记时取「当前选中主题」的那一份下发，hook
    // 侧无感。存量迁移：旧的全局值作为「当前选中主题」的初
    // 始值搬进映射（只搬一次，搬完删旧键），不丢用户已调好
    // 的值；其余主题从 0 开始各自调。

    fun loadOffsetMap(prefs: SharedPreferences): MutableMap<String, Int> {
        val out = mutableMapOf<String, Int>()
        val raw = prefs.getString(KEY_OFFSETS_JSON, null) ?: return out
        return try {
            val obj = JSONObject(raw)
            val keys = obj.keys()
            while (keys.hasNext()) {
                val k = keys.next()
                out[k] = obj.optInt(k, 0)
                    .coerceIn(StampStore.OFFSET_DP_MIN, StampStore.OFFSET_DP_MAX)
            }
            out
        } catch (t: Throwable) {
            out
        }
    }

    fun saveOffsetMap(prefs: SharedPreferences, map: Map<String, Int>) {
        val obj = JSONObject()
        for ((k, v) in map) obj.put(k, v)
        prefs.edit().putString(KEY_OFFSETS_JSON, obj.toString()).apply()
    }

    /** 存量迁移（幂等）：旧全局偏移 → 当前选中主题的初始偏移，搬完删旧键。 */
    fun migrateLegacyOffset(prefs: SharedPreferences) {
        if (!prefs.contains(KEY_OFFSET_DP)) return
        val legacy = prefs.getInt(KEY_OFFSET_DP, 0)
            .coerceIn(StampStore.OFFSET_DP_MIN, StampStore.OFFSET_DP_MAX)
        val selected = prefs.getString(KEY_SELECTED_THEME, "") ?: ""
        val map = loadOffsetMap(prefs)
        if (!map.containsKey(selected)) {
            map[selected] = legacy
            saveOffsetMap(prefs, map)
        }
        prefs.edit().remove(KEY_OFFSET_DP).apply()
    }

    /** 某主题的偏移（dp）；没调过返回 0。调用前应已跑过 migrateLegacyOffset。 */
    fun offsetForTheme(prefs: SharedPreferences, themeId: String): Int =
        loadOffsetMap(prefs)[themeId] ?: 0

    fun setOffsetForTheme(prefs: SharedPreferences, themeId: String, value: Int) {
        val map = loadOffsetMap(prefs)
        map[themeId] = value.coerceIn(StampStore.OFFSET_DP_MIN, StampStore.OFFSET_DP_MAX)
        saveOffsetMap(prefs, map)
    }

    // ---- 水平偏移按主题记（v2.0.23）----
    // 与垂直偏移并列：另一张按 themeId 的映射（独立键，值域
    // 对称 -120～+120dp），写戳记时一并取当前主题的那一份
    // 下发到戳记第 9 行；旧版没有这张映射、缺省 0。

    fun loadOffsetXMap(prefs: SharedPreferences): MutableMap<String, Int> {
        val out = mutableMapOf<String, Int>()
        val raw = prefs.getString(KEY_OFFSETS_X_JSON, null) ?: return out
        return try {
            val obj = JSONObject(raw)
            val keys = obj.keys()
            while (keys.hasNext()) {
                val k = keys.next()
                out[k] = obj.optInt(k, 0)
                    .coerceIn(StampStore.OFFSET_X_DP_MIN, StampStore.OFFSET_X_DP_MAX)
            }
            out
        } catch (t: Throwable) {
            out
        }
    }

    fun saveOffsetXMap(prefs: SharedPreferences, map: Map<String, Int>) {
        val obj = JSONObject()
        for ((k, v) in map) obj.put(k, v)
        prefs.edit().putString(KEY_OFFSETS_X_JSON, obj.toString()).apply()
    }

    /** 某主题的水平偏移（dp）；没调过返回 0。 */
    fun offsetXForTheme(prefs: SharedPreferences, themeId: String): Int =
        loadOffsetXMap(prefs)[themeId] ?: 0

    fun setOffsetXForTheme(prefs: SharedPreferences, themeId: String, value: Int) {
        val map = loadOffsetXMap(prefs)
        map[themeId] = value.coerceIn(StampStore.OFFSET_X_DP_MIN, StampStore.OFFSET_X_DP_MAX)
        saveOffsetXMap(prefs, map)
    }

    // ---- 星期编号模式按主题记（v2.0.23）----
    // 主题的星期图集编号口径写在著者脑子里、XML 里不声明
    // （两边都只有 srcid="#day_of_week"）：.hwt 样本按周日=1
    // 编（w_1=SUN…w_5=THU，与荣耀引擎 #day_of_week 的
    // Calendar 原口径一致）、云镜按周一=1 编。渲染器无法自
    // 动分辨，只能按 themeId 存一份模式：true=周一起算、
    // false=周日起算（默认，与引擎口径一致，AAA 装上即
    // 对）；写戳记时取当前主题的那一份下发到戳记第 10 行。
    // 存量不迁移、不预置任何主题的特殊值——云镜需在设置里
    // 对该主题手动切一次「周一起算」，切完按主题记住。

    fun loadWeekdayMap(prefs: SharedPreferences): MutableMap<String, Boolean> {
        val out = mutableMapOf<String, Boolean>()
        val raw = prefs.getString(KEY_WEEKDAY_JSON, null) ?: return out
        return try {
            val obj = JSONObject(raw)
            val keys = obj.keys()
            while (keys.hasNext()) {
                val k = keys.next()
                out[k] = obj.optBoolean(k, false)
            }
            out
        } catch (t: Throwable) {
            out
        }
    }

    fun saveWeekdayMap(prefs: SharedPreferences, map: Map<String, Boolean>) {
        val obj = JSONObject()
        for ((k, v) in map) obj.put(k, v)
        prefs.edit().putString(KEY_WEEKDAY_JSON, obj.toString()).apply()
    }

    /** 某主题的星期编号是否按周一起算；没设过返回 false（周日起算）。 */
    fun weekdayMondayStartForTheme(prefs: SharedPreferences, themeId: String): Boolean =
        loadWeekdayMap(prefs)[themeId] ?: false

    fun setWeekdayMondayStartForTheme(
        prefs: SharedPreferences,
        themeId: String,
        mondayStart: Boolean,
    ) {
        val map = loadWeekdayMap(prefs)
        map[themeId] = mondayStart
        saveWeekdayMap(prefs, map)
    }

    fun loadThemes(prefs: SharedPreferences): List<ThemeEntry> {
        val raw = prefs.getString(KEY_THEMES_JSON, null) ?: return emptyList()
        return try {
            val arr = JSONArray(raw)
            val out = ArrayList<ThemeEntry>()
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                val id = obj.optString("id")
                if (id.isNotEmpty()) out.add(ThemeEntry(id, obj.optString("name", id)))
            }
            out
        } catch (t: Throwable) {
            emptyList()
        }
    }

    fun saveThemes(prefs: SharedPreferences, themes: List<ThemeEntry>) {
        val arr = JSONArray()
        for (t in themes) {
            arr.put(JSONObject().put("id", t.id).put("name", t.name))
        }
        prefs.edit().putString(KEY_THEMES_JSON, arr.toString()).apply()
    }

    private val STAMP_FILE_NAME = Regex("""stamp( \(\d+\))?\.txt""")
    private val RESTART_FILE_NAME = Regex("""restart( \(\d+\))?\.txt""")

    /** 删除本安装在戳记目录直属拥有的全部同名候选（含正本，若归本安装所有）。 */
    private fun deleteOwnCandidates(context: Context, nameRegex: Regex) {
        for (f in PublicStore.listOwnFiles(context, StampStore.STAMP_REL_DIR, nameRegex)) {
            PublicStore.deleteFile(context, f.uri)
        }
    }

    /** 回读校验：自有候选里存在一份内容与 expect 完全一致的文件才算写成功。 */
    private fun verifyOwnContent(
        context: Context,
        nameRegex: Regex,
        expect: ByteArray,
    ): Boolean {
        for (f in PublicStore.listOwnFiles(context, StampStore.STAMP_REL_DIR, nameRegex)) {
            val data = PublicStore.readOwnFile(context, f.uri) ?: continue
            if (data.contentEquals(expect)) return true
        }
        return false
    }

    // ---- 校验写入的串行化与重试（魔方 v1.12.1）----
    // v1.12.0 真机出现「设置同步到系统界面失败」：回查代码，
    // writeStamp 本体自合入前未变，失败出在这条链的三个脆
    // 弱点叠加——① 全链无重试，MediaStore 任一步瞬时失败
    // （insert/open 与对端操作交错、provider 忙）就直接报
    // 错；② 无串行化：打开设置页会自动跑一轮 syncStamp，
    // 用户随即点选主题/切开关又触发一轮，两轮在 IO 线程池
    // 并发时，一轮的 deleteOwnCandidates 会删掉另一轮刚写
    // 好的文件，另一轮回读校验随之判失败（对端实际采纳的
    // 是较新那份、结果是对的，报错是假的）；③ 回读校验与
    // SystemUI 侧收敛的竞态：对端每秒 tick 的 readStamp 收
    // 敛会把胜出副本的内容回写正本后删掉副本本体，设置侧
    // 写完立刻回读时若收敛恰好在间隙跑完，副本已消失、校
    // 验假阴性——同步其实已被采纳。点击切换样式合入后
    // syncStamp 的触发点变密（样式节每点一次就触发一
    // 轮），三个脆弱点的暴露概率随之上升。
    // 修法（架构/戳记格式/对端读取逻辑全不动）：进程内一
    // 把锁串行化全部校验写入；每轮重新生成内容（新时间
    // 戳）后删候选→写→回读校验，最多 3 轮、轮间短退避；
    // 回读首查不中先短延迟复查一次（让过 MediaStore 可见
    // 性延迟与对端收敛的间隙），复查仍不中但自有候选已归
    // 零时——本轮写入明明成功过、文件却消失，在串行化之
    // 后能删掉它的只剩对端收敛、而收敛删副本前必已把内容
    // 回写正本，即同步已被采纳——按成功处理并记日志。
    // 每轮失败都带步骤打日志（标签 ShadeClockSync），不再
    // 静默。调用方都在后台线程，锁内短睡可接受。
    // v1.12.3 补：v1.12.2 的 sync.log 定案——三轮恒失败不是
    // 竞态，是 MediaStore 孤儿行占位（对端裸 IO 删文件、索
    // 引行没跟上），insert 撞 _data 唯一约束。故写入步撞此
    // 异常时在本轮内进 PublicStore.recoverWrite 恢复分支；
    // 恢复分支之外的语义（串行/三轮/退避/收敛判成功）不变。
    private val verifiedWriteLock = Any()

    private fun writeVerifiedFile(
        context: Context,
        nameRegex: Regex,
        fileName: String,
        content: () -> ByteArray,
    ): Boolean = synchronized(verifiedWriteLock) {
        var lastStep = "写入失败"
        for (attempt in 1..3) {
            val bytes = content()
            deleteOwnCandidates(context, nameRegex)
            val wrote = PublicStore.writeFile(
                context, StampStore.STAMP_REL_DIR, fileName, bytes,
            )
            if (!wrote && isOrphanRowCollision(PublicStore.lastInsertError)) {
                // 孤儿行占位（魔方 v1.12.3）：insert 撞 _data 唯
                // 一约束是恒定失败、不是竞态（v1.12.2 的
                // sync.log 实锤），本轮内直接进恢复分支（查行
                // 更新 / 裸 IO 直写 / scanFile 对账，见
                // PublicStore.recoverWrite）；恢复自带回读校
                // 验，成功即按本轮成功处理，失败才落到下面的
                // 判负与下一轮重试——下一轮 insert 面对的已是
                // 对账过的索引，可能直接回归正常路径。
                SyncLog.w(
                    context,
                    "writeVerifiedFile $fileName 第 $attempt 轮：" +
                        "insert 撞孤儿行，进恢复分支",
                    PublicStore.lastInsertError,
                )
                if (PublicStore.recoverWrite(
                        context, StampStore.STAMP_REL_DIR, fileName, bytes,
                    )
                ) {
                    SyncDiagnostics.lastFailureDetail = null
                    return@synchronized true
                }
            }
            if (!wrote) {
                lastStep = "写入失败"
                SyncLog.w(context, "writeVerifiedFile $fileName 第 $attempt 轮：写入失败")
            } else if (verifyWithRecheck(context, nameRegex, bytes)) {
                SyncDiagnostics.lastFailureDetail = null
                return@synchronized true
            } else {
                lastStep = "回读校验未过（候选仍在）"
                SyncLog.w(
                    context,
                    "writeVerifiedFile $fileName 第 $attempt 轮：回读校验未过且候选仍在",
                )
            }
            if (attempt < 3) {
                try {
                    Thread.sleep(if (attempt == 1) 200L else 500L)
                } catch (e: InterruptedException) {
                    Thread.currentThread().interrupt()
                    return@synchronized false
                }
            }
        }
        SyncLog.e(context, "writeVerifiedFile $fileName：3 轮均失败")
        // 失败细节上屏（v1.12.2）：步骤/轮次/底层异常摘要记进
        // SyncDiagnostics，设置页报错文案下方直接显示——此前
        // 只有 logcat 里有细节，用户捞不出来、报回来的只有
        // 一句「同步失败」，无从定案。
        SyncDiagnostics.lastFailureDetail = buildString {
            append(fileName).append(" 同步失败：共 3 轮，最后卡在「")
                .append(lastStep).append("」")
            SyncLog.lastErrorSummary?.let {
                append("；最近底层异常：").append(it)
            }
            append("（完整日志见 Download/HonorToolbox/shadeclock/sync.log）")
        }
        false
    }

    /** insert 失败是否为 MediaStore 孤儿行占位（_data 唯一约束撞车）。 */
    private fun isOrphanRowCollision(t: Throwable?): Boolean {
        var cur: Throwable? = t
        while (cur != null) {
            if (cur is android.database.sqlite.SQLiteConstraintException) return true
            val msg = cur.message ?: ""
            if (msg.contains("UNIQUE constraint failed") && msg.contains("_data")) {
                return true
            }
            cur = cur.cause
        }
        return false
    }

    /** 回读校验 + 一次短延迟复查 + 「候选归零即已被对端收敛采纳」的兜底判定。 */
    private fun verifyWithRecheck(
        context: Context,
        nameRegex: Regex,
        expect: ByteArray,
    ): Boolean {
        if (verifyOwnContent(context, nameRegex, expect)) return true
        try {
            Thread.sleep(300L)
        } catch (e: InterruptedException) {
            Thread.currentThread().interrupt()
            return false
        }
        if (verifyOwnContent(context, nameRegex, expect)) return true
        val vanished = PublicStore
            .listOwnFiles(context, StampStore.STAMP_REL_DIR, nameRegex).isEmpty()
        if (vanished) {
            SyncLog.i(
                context,
                "回读未见自有候选：刚写入的文件已被 SystemUI 侧收敛采纳，按成功处理",
            )
        }
        return vanished
    }

    /**
     * 按当前偏好重写 stamp.txt（调用方需在 IO 线程执行）；返回
     * 是否经回读校验确认落盘。
     *
     * v2.0.20 单一权威口径：旧写法是「MediaStore 查不到就
     * insert」——重装后正本不归本安装所有、查不到，insert 又
     * 被系统改名成「stamp (n).txt」副本，结果还被丢弃，
     * v2.0.19 真机出现过选了新主题、目录里却始终没有一份能
     * 被 hook 采纳的最新戳记。本版写前先删尽本安装拥有的
     * 全部戳记候选，再写一份（落盘名仍可能被改成副本，但
     * 自有候选只剩这一份），最后回读校验内容一致才算成功；
     * hook 侧采纳胜者后也会删旧副本收敛（见 StampStore），
     * 两侧合力保证目录里最新写入就是唯一权威。写入的串行
     * 化/重试/复查走 writeVerifiedFile（魔方 v1.12.1）。
     */
    fun writeStamp(context: Context, prefs: SharedPreferences): Boolean =
        writeVerifiedFile(context, STAMP_FILE_NAME, StampStore.STAMP_NAME) {
            val selected = prefs.getString(KEY_SELECTED_THEME, "") ?: ""
            val topStyle = prefs.getString(KEY_TOP_STYLE, StampStore.TOP_STYLE_THEME)
                ?: StampStore.TOP_STYLE_THEME
            val heightMode = prefs.getInt(KEY_HEIGHT_MODE, StampStore.HEIGHT_FOLLOW)
            val showBackground = prefs.getBoolean(KEY_SHOW_BACKGROUND, false)
            val showWidgets = prefs.getBoolean(KEY_SHOW_WIDGETS, false)
            // 偏移按主题下发（v2.0.21）：戳记第 7 行仍是单个值，
            // 取当前选中主题的那一份；先跑存量迁移保证旧全局值
            // 已搬进映射。
            migrateLegacyOffset(prefs)
            val offsetDp = offsetForTheme(prefs, selected)
            val offsetXDp = offsetXForTheme(prefs, selected)
            // 星期编号模式同样按主题下发（v2.0.23，戳记第 10 行）
            val weekdayMondayStart = weekdayMondayStartForTheme(prefs, selected)
            val hideCarrier = prefs.getBoolean(KEY_HIDE_CARRIER, true)
            // 头部卡片（v2.0.32）：全局一份，下发到戳记第 11/12 行
            val cardMode = prefs.getBoolean(KEY_CARD_MODE, true)
            val cardProvider = prefs.getString(KEY_CARD_PROVIDER, StampStore.DEFAULT_CARD_PROVIDER)
                ?: StampStore.DEFAULT_CARD_PROVIDER
            // 设备中心退出返回控制中心（v1.11.19 合入）：全局一份，下发到戳记第 13 行
            val deviceCenterBack = prefs.getBoolean(KEY_DEVICE_CENTER_BACK, true)
            StampStore.formatStamp(
                selected, System.currentTimeMillis(), heightMode, topStyle,
                showBackground, showWidgets, offsetDp, hideCarrier, offsetXDp,
                weekdayMondayStart, cardMode, cardProvider, deviceCenterBack,
            ).toByteArray(Charsets.UTF_8)
        }

    /**
     * 「重启系统界面」请求（v2.0.12 通道）：把请求时刻写入
     * restart.txt。与 writeStamp 同口径（v2.0.20）：先清本安
     * 装拥有的全部 restart 候选再写一份、回读校验；返回是否
     * 确认落盘。串行化/重试同走 writeVerifiedFile（v1.12.1）。
     */
    fun writeRestartRequest(context: Context): Boolean =
        writeVerifiedFile(context, RESTART_FILE_NAME, StampStore.RESTART_NAME) {
            System.currentTimeMillis().toString().toByteArray(Charsets.UTF_8)
        }

    /** 删除一个主题：清资产、摘登记、若是当前选中则清选中，最后重写 stamp。 */
    fun deleteTheme(context: Context, prefs: SharedPreferences, id: String) {
        PublicStore.deleteTree(context, "${StampStore.THEMES_REL_DIR}/$id")
        val themes = loadThemes(prefs).filter { it.id != id }
        saveThemes(prefs, themes)
        // 该主题的按主题记录一并清掉（偏移 v2.0.21、水平偏移
        // 与星期编号模式 v2.0.23），免得映射里留孤儿
        val offsets = loadOffsetMap(prefs)
        if (offsets.remove(id) != null) saveOffsetMap(prefs, offsets)
        val offsetsX = loadOffsetXMap(prefs)
        if (offsetsX.remove(id) != null) saveOffsetXMap(prefs, offsetsX)
        val weekday = loadWeekdayMap(prefs)
        if (weekday.remove(id) != null) saveWeekdayMap(prefs, weekday)
        // 点击切换样式索引（独立版 v2.0.43 立、本版合入）：sidecar 文件一并删
        StyleStore.deleteIndex(context, id)
        if (prefs.getString(KEY_SELECTED_THEME, "") == id) {
            prefs.edit().putString(KEY_SELECTED_THEME, "").apply()
        }
        writeStamp(context, prefs)
    }

    /**
     * 兜底（v2.0.18）：在 HonorShadeClock 目录根放 .nomedia，
     * 媒体扫描器跳过整棵子树——即便将来又落了图片文件也不进
     * 图库。写入失败尽力而为（本体按非媒体登记才是主防线）。
     */
    fun ensureNoMedia(context: Context) {
        PublicStore.writeFile(
            context, StampStore.STAMP_REL_DIR, StampStore.NOMEDIA_NAME, ByteArray(0),
        )
    }

    /**
     * 存量迁移（v2.0.18）：旧版导入把主题解压成一堆散图存在
     * themes/<id>/ 下、还以图片条目登记进 MediaStore，全被图库
     * 显示出来。迁移把每个登记主题的散文件就地打包回一个
     * theme.pkg（条目结构与新导入一致：锁屏资产在
     * unlock/lockscreen/ 下、字体保持包根 fonts/），再逐条删掉
     * 散文件——删 MediaStore 条目即删文件本体，图库条目随之
     * 消失。返回成功迁移的主题数；无散文件的主题跳过；打包
     * 后必须回读校验通过才删散文件（v2.0.19，防再现 2.0.18
     * 迁移把 103 图打成 2 图还删原件的数据丢失）。
     * 调用方在设置页打开时于 IO 线程跑一次，幂等；迁移后主题
     * id 不变、登记不变，不需要用户重新导入。
     */
    fun migrateLegacyThemes(context: Context, prefs: SharedPreferences): Int {
        ensureNoMedia(context)
        var migrated = 0
        for (entry in loadThemes(prefs)) {
            if (migrateOneTheme(context, entry.id)) migrated++
        }
        return migrated
    }

    private fun migrateOneTheme(context: Context, id: String): Boolean {
        val relDir = "${StampStore.THEMES_REL_DIR}/$id"
        val prefix = "$relDir/"
        val pkgPath = prefix + StampStore.THEME_PACKAGE_NAME
        val files = PublicStore.listFiles(context, relDir)
        val legacy = files.filter { it.fullPath != pkgPath }
        if (legacy.isEmpty()) return false
        // v2.0.19 安全性重写：v2.0.18 的迁移在真机上把一个
        // 103 图的主题打成了只剩 2 图的包、还把散图全删了，
        // 数据不可逆丢失（枚举/读流任一环静默少件都会如此）。
        // 本版口径：只要还有散文件就一律重新打包（不因「已有
        // 包」就跳过打包只删散文件——那会把坏包坐实）；任一
        // 散文件读不出来就整题放弃、散文件原样保留；包写完
        // 必须回读校验（manifest 可定位、条目数与图片数与打
        // 包计数一致）通过后才删散文件，校验不过删掉新包、
        // 散文件保留，渲染侧继续走解压目录兜底。
        val tmp = File(context.cacheDir, "theme_migrate_$id.zip")
        var packedEntries = 0
        var packedImages = 0
        try {
            java.util.zip.ZipOutputStream(tmp.outputStream().buffered()).use { zos ->
                for (f in legacy) {
                    val rel = f.fullPath.removePrefix(prefix)
                    // 旧解压布局：锁屏资产在 <id>/<rel>、字体在
                    // <id>/fonts/；回包时锁屏资产归位到
                    // unlock/lockscreen/ 下（渲染器缺省
                    // dynamicPath 即 lockscreen，与原包是否
                    // 写过 theme.xml 无关、自洽），字体保持
                    // 包根 fonts/。
                    val entryName = if (rel.startsWith("fonts/")) {
                        rel
                    } else {
                        "unlock/lockscreen/$rel"
                    }
                    val input = context.contentResolver.openInputStream(f.uri)
                        ?: return false
                    zos.putNextEntry(java.util.zip.ZipEntry(entryName))
                    input.use { it.copyTo(zos) }
                    zos.closeEntry()
                    packedEntries++
                    if (isImageName(entryName)) packedImages++
                }
            }
            val pkgUri = tmp.inputStream().buffered().use { ins ->
                PublicStore.writeStreamUri(
                    context, relDir, StampStore.THEME_PACKAGE_NAME, ins,
                )
            }
            if (pkgUri == null) {
                tmp.delete()
                return false
            }
            if (!verifyPackage(context, pkgUri, packedEntries, packedImages)) {
                PublicStore.deleteFile(context, pkgUri)
                tmp.delete()
                return false
            }
        } catch (t: Throwable) {
            tmp.delete()
            return false
        }
        tmp.delete()
        // 包已校验就位：删尽散文件（连同其 MediaStore 条目）
        for (f in legacy) {
            PublicStore.deleteFile(context, f.uri)
        }
        return true
    }

    private fun isImageName(name: String): Boolean =
        name.endsWith(".png", true) || name.endsWith(".jpg", true) ||
            name.endsWith(".jpeg", true) || name.endsWith(".webp", true)

    /** 回读刚写的主题包做完整性校验：manifest 可定位、条目数与锁屏图片数与打包计数一致。 */
    private fun verifyPackage(
        context: Context,
        uri: Uri,
        expectEntries: Int,
        expectImages: Int,
    ): Boolean {
        val tmp = File(context.cacheDir, "theme_verify_${System.currentTimeMillis()}.zip")
        return try {
            val input = context.contentResolver.openInputStream(uri) ?: return false
            input.use { ins -> tmp.outputStream().use { out -> ins.copyTo(out) } }
            ZipFile(tmp).use { zip ->
                val prefix = ThemePackage.lockscreenPrefix(zip) ?: return false
                val entries = Collections.list(zip.entries()).filter { !it.isDirectory }
                if (entries.size != expectEntries) return false
                val images = entries.count {
                    it.name.startsWith(prefix) && isImageName(it.name)
                }
                images == expectImages
            }
        } catch (t: Throwable) {
            false
        } finally {
            tmp.delete()
        }
    }
}

/**
 * .hnt/.hwt 主题包导入（v2.0.18 改存包本体）：校验包里有锁屏
 * manifest 后，只把主题文件原样复制一份存进 themes/<id>/（文件
 * 名 theme.pkg，按 application/octet-stream 登记、不是图片条
 * 目，图库索引不到），渲染器运行时直接读这份 zip。不再解压
 * 散图——旧版解压出的散图全进了图库，就是这版要改掉的。
 */
object ThemeImporter {

    sealed interface Result {
        class Ok(val entry: ThemeEntry) : Result
        class Err(val message: String) : Result
    }

    fun importTheme(context: Context, uri: Uri): Result {
        val cacheZip = File(context.cacheDir, "theme_import_${System.currentTimeMillis()}.zip")
        try {
            val input = context.contentResolver.openInputStream(uri)
                ?: return Result.Err("读不到所选文件")
            input.use { ins -> cacheZip.outputStream().use { out -> ins.copyTo(out) } }

            val title = ZipFile(cacheZip).use { zip ->
                if (ThemePackage.lockscreenPrefix(zip) == null) {
                    return Result.Err("包里找不到锁屏 manifest.xml，不是可用的锁屏主题")
                }
                val entries = Collections.list(zip.entries())
                readTitle(zip, entries)
                    ?: displayName(context, uri)?.substringBeforeLast('.')
                    ?: "未命名主题"
            }

            val id = "t" + System.currentTimeMillis().toString(36)
            val ok = cacheZip.inputStream().buffered().use { ins ->
                PublicStore.writeStream(
                    context,
                    "${StampStore.THEMES_REL_DIR}/$id",
                    StampStore.THEME_PACKAGE_NAME,
                    ins,
                )
            }
            if (!ok) {
                return Result.Err("主题文件写入失败（公共存储不可写）")
            }
            ThemeStore.ensureNoMedia(context)
            return Result.Ok(ThemeEntry(id, title))
        } catch (t: Throwable) {
            return Result.Err("解析失败：${t.javaClass.simpleName}: ${t.message}")
        } finally {
            cacheZip.delete()
        }
    }

    private fun readTitle(zip: ZipFile, entries: List<java.util.zip.ZipEntry>): String? {
        val desc = entries.firstOrNull { it.name == "description.xml" } ?: return null
        return try {
            val text = zip.getInputStream(desc).readBytes().toString(Charsets.UTF_8)
            Regex("""<title>(.*?)</title>""", RegexOption.DOT_MATCHES_ALL)
                .find(text)?.groupValues?.get(1)?.trim()?.takeIf { it.isNotEmpty() }
        } catch (t: Throwable) {
            null
        }
    }

    private fun displayName(context: Context, uri: Uri): String? {
        return try {
            context.contentResolver.query(
                uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null,
            )?.use { cursor ->
                if (cursor.moveToFirst()) cursor.getString(0) else null
            }
        } catch (t: Throwable) {
            null
        }
    }
}
