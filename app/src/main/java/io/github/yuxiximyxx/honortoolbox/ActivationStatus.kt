package io.github.yuxiximyxx.honortoolbox

import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.provider.MediaStore
import java.io.File

/**
 * 模块激活状态文件 /sdcard/Download/HonorToolbox/
 * activation_status.txt —— 免勾自身作用域的激活检测
 * （v1.2.3）。
 *
 * 写入侧在宿主进程里：[ToolboxHook] 分发到任一功能宿主
 * 并跑完该分支的安装后，由正在运行的 hook 代码写一次
 * （进程加载时一次，不进热路径；写失败静默忽略，不影
 * 响 hook 本职）。ShadeClock 的 SystemUI hook 常年写同
 * 目录的 probe 日志，这条落盘路在本机是验过的。内容
 * 三行：versionCode（写文件的这份 hook 代码的版本）、
 * host（宿主包名）、time（毫秒时间戳）。
 *
 * 读取侧在设置应用里，双路：先按直路读文件（本应用自
 * 有文件与宽松 ROM 下可读），读不到再走 MediaStore 查
 * 自有候选。设置应用每次刷新会先经 MediaStore 占位建
 * 一份空文件（[ensurePlaceholder]）：宿主进程按直路覆
 * 盖写这份已存在的文件时，所有权仍归设置应用，设置
 * 侧经 MediaStore 读回不受 scoped storage 挡路。
 *
 * 判定（首页大卡，三态）：自检标记命中，或本文件
 * versionCode 不低于当前安装版本 → 已激活；文件在但
 * versionCode 落后 → 旧版 hook 还在宿主里跑（中间
 * 态）；两者皆无 → 未激活。
 *
 * v1.6.2：原先所有宿主共写一份 activation_status.txt、
 * 互相覆盖，只能看出「最后一个加载的宿主是谁」。改为
 * 每宿主一份 activation_status_<宿主包名>.txt 并存（旧
 * 的单文件继续写、兼容既有读取），哪个宿主的 hook 活着
 * 逐个可查——这是三条 hook 链真机不生效时下轮诊断的
 * 第一抓手。读取侧合并所有候选、取 versionCode 最高
 * 的一份做三态判定，口径与原来一致。
 *
 * v1.11.32：文件双路有个隐含前提——状态文件归魔方所
 * 有。targetSdk 35、无存储权限时分区存储只放行自有文
 * 件：文件被宿主抢先直写重建（所有权易主）后，直路与
 * MediaStore 双路皆空，ensurePlaceholder 的同名 insert
 * 又与既有文件冲突失败被静默吞掉，自愈失效、首页永久
 * 误报未激活（真机实证：文件内容新鲜 vc66 仍报未激
 * 活）。新增第三路：宿主 hook 经 [ActivationProvider]
 * 把三元组直报回魔方进程落私有偏好，读取侧三路合并取
 * 最高 versionCode，不再单系于公共目录文件的所有权。
 * 文件双路保留（人工查看与兜底口径不变）。
 */
object ActivationStatus {

    private const val REL_DIR = "Download/HonorToolbox"
    private const val FILE_NAME = "activation_status.txt"
    private val CANDIDATE_NAME = Regex("""activation_status( \(\d+\))?\.txt""")
    private val FILES_URI: Uri = MediaStore.Files.getContentUri("external")

    // Provider 直报通道（v1.11.32，见类注释）
    const val PROVIDER_AUTHORITY = "io.github.yuxiximyxx.honortoolbox.activation"
    const val PROVIDER_METHOD_REPORT = "report"
    const val EXTRA_VERSION_CODE = "versionCode"
    const val EXTRA_HOST = "host"
    const val EXTRA_TIME = "time"
    const val PREFS_NAME = "activation_report"
    const val KEY_VERSION_CODE = "versionCode"
    const val KEY_HOST = "host"
    const val KEY_TIME = "time"
    private val PROVIDER_URI: Uri = Uri.parse("content://$PROVIDER_AUTHORITY")

    data class FileInfo(val versionCode: Int, val host: String?, val timeMillis: Long?)

    /** 宿主进程侧写状态文件（hook 入口在各宿主分支调用）；失败静默。 */
    fun writeFromHook(hostPackage: String) {
        runCatching {
            val dir = File("/sdcard/Download/HonorToolbox")
            dir.mkdirs()
            val content = "versionCode=${BuildConfig.VERSION_CODE}\n" +
                "host=$hostPackage\n" +
                "time=${System.currentTimeMillis()}\n"
            // 旧单文件：继续写，兼容既有读取与人工查看习惯
            File(dir, FILE_NAME).writeText(content)
            // v1.6.2：每宿主一份，不再互相覆盖
            File(dir, perHostFileName(hostPackage)).writeText(content)
        }
    }

    /** 每宿主状态文件名（包名只含字母数字与点，直接拼安全）。 */
    private fun perHostFileName(hostPackage: String): String =
        "activation_status_$hostPackage.txt"

    /**
     * 宿主进程侧经 Provider 直报（v1.11.32）：在宿主
     * Application.onCreate 后调用（此时 Context 可用），
     * 把三元组送回魔方进程落私有偏好；失败静默（文件路
     * 仍在兜底），不影响 hook 本职。
     */
    fun reportFromHook(context: Context, hostPackage: String) {
        runCatching {
            val extras = android.os.Bundle().apply {
                putInt(EXTRA_VERSION_CODE, BuildConfig.VERSION_CODE)
                putString(EXTRA_HOST, hostPackage)
                putLong(EXTRA_TIME, System.currentTimeMillis())
            }
            context.contentResolver.call(PROVIDER_URI, PROVIDER_METHOD_REPORT, hostPackage, extras)
        }
    }

    /** 设置侧读 Provider 直报记录（魔方进程私有偏好）；无有效记录返回 null。 */
    private fun readLocalReport(context: Context): FileInfo? = runCatching {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val vc = prefs.getInt(KEY_VERSION_CODE, -1)
        if (vc < 0) null
        else FileInfo(vc, prefs.getString(KEY_HOST, null), prefs.getLong(KEY_TIME, 0L).takeIf { it > 0 })
    }.getOrNull()

    /** 设置侧：没有自有候选时经 MediaStore 占位建一份（已有则不动）。 */
    fun ensurePlaceholder(context: Context) {
        runCatching {
            if (ownCandidates(context).isNotEmpty()) return
            val values = ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, FILE_NAME)
                put(MediaStore.MediaColumns.RELATIVE_PATH, "$REL_DIR/")
                put(MediaStore.MediaColumns.MIME_TYPE, "text/plain")
            }
            val uri = context.contentResolver.insert(FILES_URI, values) ?: return
            context.contentResolver.openOutputStream(uri, "wt")?.use { out ->
                out.write("# activation status placeholder\n".toByteArray(Charsets.UTF_8))
            }
        }
    }

    /** 设置侧读激活状态；三路（Provider 直报 / 直路文件 / MediaStore 自有候选）合并，无有效 versionCode 返回 null。 */
    fun read(context: Context): FileInfo? {
        val found = ArrayList<FileInfo>()
        // Provider 直报（v1.11.32）：不依赖公共目录文件所有权
        readLocalReport(context)?.let { found += it }
        // 直路：旧单文件 + v1.6.2 起的每宿主文件，自有文件与
        // 宽松 ROM 下可读；全部收齐后取 versionCode 最高的一份
        runCatching {
            val dir = File("/sdcard/Download/HonorToolbox")
            val files = dir.listFiles()?.filter { f ->
                f.isFile && f.name.startsWith("activation_status") && f.name.endsWith(".txt")
            } ?: emptyList()
            for (f in files) {
                runCatching { parse(f.readText()) }.getOrNull()?.let { found += it }
            }
        }
        if (found.isNotEmpty()) {
            return found.maxWithOrNull(
                compareBy<FileInfo> { it.versionCode }.thenBy { it.timeMillis ?: 0L }
            )
        }
        // MediaStore 自有候选，新的优先，取第一份能解析的
        for (own in ownCandidates(context)) {
            val parsed = runCatching {
                val text = context.contentResolver.openInputStream(own.uri)
                    ?.use { it.readBytes().toString(Charsets.UTF_8) } ?: return@runCatching null
                parse(text)
            }.getOrNull()
            if (parsed != null) return parsed
        }
        return null
    }

    private fun parse(text: String): FileInfo? {
        var vc: Int? = null
        var host: String? = null
        var time: Long? = null
        for (line in text.lineSequence()) {
            val idx = line.indexOf('=')
            if (idx <= 0) continue
            val key = line.substring(0, idx).trim()
            val value = line.substring(idx + 1).trim()
            when (key) {
                "versionCode" -> vc = value.toIntOrNull()
                "host" -> host = value.takeIf { it.isNotEmpty() }
                "time" -> time = value.toLongOrNull()
            }
        }
        return vc?.let { FileInfo(it, host, time) }
    }

    private data class OwnFile(val uri: Uri, val modifiedSec: Long)

    /** 本应用在 Download/HonorToolbox 下拥有的同名候选（按修改时间新→旧）。 */
    private fun ownCandidates(context: Context): List<OwnFile> {
        val cr = context.contentResolver
        val out = ArrayList<OwnFile>()
        try {
            cr.query(
                FILES_URI,
                arrayOf(
                    MediaStore.MediaColumns._ID,
                    MediaStore.MediaColumns.RELATIVE_PATH,
                    MediaStore.MediaColumns.DISPLAY_NAME,
                    MediaStore.MediaColumns.DATE_MODIFIED,
                ),
                "${MediaStore.MediaColumns.RELATIVE_PATH} LIKE ?",
                arrayOf("$REL_DIR/%"),
                null,
            )?.use { cursor ->
                val idIdx = cursor.getColumnIndex(MediaStore.MediaColumns._ID)
                val relIdx = cursor.getColumnIndex(MediaStore.MediaColumns.RELATIVE_PATH)
                val nameIdx = cursor.getColumnIndex(MediaStore.MediaColumns.DISPLAY_NAME)
                val modIdx = cursor.getColumnIndex(MediaStore.MediaColumns.DATE_MODIFIED)
                while (cursor.moveToNext()) {
                    val rel = cursor.getString(relIdx) ?: continue
                    val name = cursor.getString(nameIdx) ?: continue
                    if (rel.trim('/') != REL_DIR) continue
                    if (!CANDIDATE_NAME.matches(name)) continue
                    out.add(
                        OwnFile(
                            ContentUris.withAppendedId(FILES_URI, cursor.getLong(idIdx)),
                            if (modIdx >= 0) cursor.getLong(modIdx) else 0L,
                        ),
                    )
                }
            }
        } catch (t: Throwable) {
            // 尽力而为
        }
        return out.sortedByDescending { it.modifiedSec }
    }
}
