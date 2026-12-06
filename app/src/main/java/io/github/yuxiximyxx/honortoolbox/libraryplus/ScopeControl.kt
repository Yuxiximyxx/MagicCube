package io.github.yuxiximyxx.honortoolbox.libraryplus

import android.content.Context
import io.github.yuxiximyxx.honortoolbox.BuildConfig

/**
 * 生效状态汇总（模块 App 侧）。原自带的 restart()（三宿主
 * root/免 root 双通道）随资源库增强页页内「重启作用域」
 * 大按钮在 v1.11.37 功能去重时一并退役——重启作用域统一
 * 走各子页右上角钮的共享通道（ScopeRestart.kt），本类
 * 只剩状态汇总。
 */
object ScopeControl {
    val LABELS = mapOf(
        Const.LAUNCHER_PKG to "桌面",
        Const.HIBOARD_PKG to "资源库",
        Const.SEARCH_PKG to "荣耀搜索",
    )

    data class Summary(val ok: Int, val total: Int, val detail: String)

    fun summary(ctx: Context): Summary {
        var ok = 0
        var total = 0
        val parts = Const.SCOPE_PKGS.map { pkg ->
            val label = LABELS[pkg] ?: pkg
            val st = StatusStore.status(ctx, pkg)
            if (st == null || st.version != BuildConfig.VERSION_NAME) {
                "$label 未加载"
            } else {
                ok += st.ok.size
                total += st.ok.size + st.failed.size
                "$label ${st.ok.size}/${st.ok.size + st.failed.size}"
            }
        }
        return Summary(ok, total, parts.joinToString(" · "))
    }

    /** 未生效的 hook 名称（用于提示） */
    fun failed(ctx: Context): List<String> = Const.SCOPE_PKGS.flatMap { pkg ->
        val st = StatusStore.status(ctx, pkg)
        if (st == null || st.version != BuildConfig.VERSION_NAME) emptyList() else st.failed.map { "${LABELS[pkg]}：$it" }
    }
}
