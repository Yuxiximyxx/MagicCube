package io.github.yuxiximyxx.honortoolbox

import android.content.ContentProvider
import android.content.ContentValues
import android.database.Cursor
import android.net.Uri
import android.os.Bundle

/**
 * 激活状态上报 Provider（v1.11.32）：宿主进程的 hook 在
 * Application.onCreate 时经 call("report") 把「哪份版本
 * 的 hook 在哪个宿主里活着」报回魔方进程，落魔方私有
 * 偏好（[ActivationStatus.PREFS_NAME]），首页判定合并
 * 这份记录与原状态文件双路，取 versionCode 最高者。
 *
 * 为什么加这条通道：原状态文件读法（直路 File +
 * MediaStore 自有候选）双路都以「Download/HonorToolbox
 * 下的文件归魔方所有」为前提——targetSdk 35 且无存储
 * 权限时，分区存储下直路只能读自有文件、MediaStore 只
 * 查得到自有文件。文件一旦被宿主进程抢先直写重建（所
 * 有权易主），ensurePlaceholder 的同名 insert 又与既有
 * 文件冲突失败且被静默吞掉，读取侧从此永久读不到、首
 * 页误报「未激活」（v1.11.31 真机实证：文件内容新鲜
 * vc66、首页仍报未激活）。Provider 通道不经公共目录，
 * 与本仓各 ConfigProvider 同款跨进程口径。
 *
 * 只存展示用的三元组（versionCode/host/time），被伪造
 * 上报最坏只是状态卡误显，无安全后果；exported 口径与
 * 既有各配置 Provider 一致。
 */
class ActivationProvider : ContentProvider() {

    override fun onCreate(): Boolean = true

    override fun call(method: String, arg: String?, extras: Bundle?): Bundle? {
        val ctx = context ?: return null
        if (method != ActivationStatus.PROVIDER_METHOD_REPORT) return null
        val vc = extras?.getInt(ActivationStatus.EXTRA_VERSION_CODE, -1) ?: -1
        if (vc < 0) return null
        val host = arg?.takeIf { it.isNotEmpty() }
            ?: extras?.getString(ActivationStatus.EXTRA_HOST)
        val time = extras?.getLong(ActivationStatus.EXTRA_TIME, 0L) ?: 0L
        val prefs = ctx.getSharedPreferences(
            ActivationStatus.PREFS_NAME, android.content.Context.MODE_PRIVATE,
        )
        // 只前进不后退：旧版 hook 的迟到上报不许盖掉新版记录
        if (vc >= prefs.getInt(ActivationStatus.KEY_VERSION_CODE, -1)) {
            prefs.edit()
                .putInt(ActivationStatus.KEY_VERSION_CODE, vc)
                .putString(ActivationStatus.KEY_HOST, host)
                .putLong(ActivationStatus.KEY_TIME, if (time > 0) time else System.currentTimeMillis())
                .apply()
        }
        return Bundle()
    }

    override fun query(
        uri: Uri, p: Array<out String>?, s: String?, a: Array<out String>?, o: String?,
    ): Cursor? = null

    override fun getType(uri: Uri): String? = null
    override fun insert(uri: Uri, values: ContentValues?): Uri? = null
    override fun delete(uri: Uri, s: String?, a: Array<out String>?): Int = 0
    override fun update(uri: Uri, v: ContentValues?, s: String?, a: Array<out String>?): Int = 0
}
