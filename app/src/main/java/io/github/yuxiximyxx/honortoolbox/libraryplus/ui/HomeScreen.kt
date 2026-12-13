package io.github.yuxiximyxx.honortoolbox.libraryplus.ui

import io.github.yuxiximyxx.honortoolbox.HelpRow
import io.github.yuxiximyxx.honortoolbox.HelpSwitchRow

import io.github.yuxiximyxx.honortoolbox.SectionTitle

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import io.github.yuxiximyxx.honortoolbox.libraryplus.LpConfig
import io.github.yuxiximyxx.honortoolbox.libraryplus.ScopeControl
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.extra.SuperArrow
import top.yukonga.miuix.kmp.theme.MiuixTheme

@Composable
fun HomeScreen(
    cfg: LpConfig,
    moduleActive: Boolean,
    update: ((LpConfig) -> LpConfig) -> Unit,
    open: (String) -> Unit,
    onBack: (() -> Unit)? = null,
) {
    val ctx = LocalContext.current
    val statusVersion = rememberStatusVersion()
    val summary = remember(statusVersion) { ScopeControl.summary(ctx) }

    // 功能去重（v1.11.37，规范 §5）：本页原有页内大按钮
    // 「重启作用域」+ 确认弹窗与右上角玻璃钮是同一个动作，
    // 已删；重启作用域只剩右上角钮一个入口（共享通道内部
    // 按宿主自动选方式：桌面 root 强停→令牌兜底、资源库
    // root 强停）。原「使用 root 强制停止」开关卡一并删除，
    // LpConfig.useRoot 字段随之退役。
    MiuixPage(
        title = "资源库增强",
        onBack = onBack,
        actions = { LibraryRestartAction() },
    ) {
        if (!moduleActive) {
            item {
                Card(Modifier.padding(horizontal = 16.dp).padding(bottom = 6.dp).fillMaxWidth()) {
                    Text(
                        "模块似乎未在 LSPosed 中激活（作用域：系统桌面、资源库、荣耀搜索）。激活后请重启作用域。",
                        modifier = Modifier.padding(16.dp),
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                        style = MiuixTheme.textStyles.body2,
                    )
                }
            }
        }
        item { SectionTitle("资源库") }
        item {
            Card(Modifier.padding(horizontal = 16.dp).fillMaxWidth()) {
                SuperArrow(
                    title = "隐藏应用",
                    summary = if (cfg.hidden.isEmpty()) "未隐藏任何应用" else "已隐藏 ${cfg.hidden.size} 个应用",
                    onClick = { open("hidden") },
                )
                SuperArrow(
                    title = "文件夹改名",
                    summary = if (cfg.folderNames.isEmpty()) "使用默认名称" else "已自定义 ${cfg.folderNames.count { it.value.isNotBlank() }} 个文件夹",
                    onClick = { open("rename") },
                )
                HelpRow(
                    title = "新建分类",
                    help = "在系统分类之外新建自己的分类",
                    summary = if (cfg.customFolders.isEmpty()) null
                    else "已创建 ${cfg.customFolders.size} 个：" + cfg.customFolders.joinToString("、") { it.name },
                    onClick = { open("folders") },
                ) {
                    Text(text = "›", color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
                }
                SuperArrow(
                    title = "自定义分类",
                    summary = if (cfg.mapping.isEmpty()) "全部按系统分类" else "已调整 ${cfg.mapping.size} 个应用",
                    onClick = { open("mapping") },
                )
                HelpRow(
                    title = "文件夹排序",
                    help = "调整文件夹与夹内应用的顺序",
                    summary = if (cfg.folderOrder.isEmpty() && cfg.folderAppOrder.isEmpty()) null
                    else "已自定义顺序 · ${cfg.folderAppOrder.size} 个文件夹排了夹内应用",
                    onClick = { open("sort") },
                ) {
                    Text(text = "›", color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
                }
            }
        }
        item { SectionTitle("资源库手势") }
        item {
            Card(Modifier.padding(horizontal = 16.dp).fillMaxWidth()) {
                HelpSwitchRow(
                    title = "顶部下滑打开面板",
                    help = "内容在最上面时下滑：左半打开通知中心、右半打开控制中心，不再回桌面",
                    checked = cfg.topPullPanel,
                    onCheckedChange = { v -> update { it.copy(topPullPanel = v) } },
                )
            }
        }
        item { SectionTitle("桌面手势") }
        item {
            Card(Modifier.padding(horizontal = 16.dp).fillMaxWidth()) {
                HelpSwitchRow(
                    title = "最后一页左滑打开资源库",
                    help = "资源库像一个新页面放在桌面最右边",
                    checked = cfg.rightEntry,
                    onCheckedChange = { v -> update { it.copy(rightEntry = v) } },
                )
                HelpSwitchRow(
                    title = "上滑打开荣耀搜索",
                    help = "原来上滑进入资源库的位置改为打开荣耀搜索",
                    summary = if (cfg.rightEntry) null else "需先开启左滑打开资源库",
                    checked = cfg.swipeUpSearchActive,
                    enabled = cfg.rightEntry,
                    onCheckedChange = { v -> update { it.copy(swipeUpSearch = v) } },
                )
                HelpSwitchRow(
                    title = "从右侧滑入动画",
                    help = "资源库从右边滑入，而不是从底部升起",
                    checked = cfg.slideFromRight,
                    onCheckedChange = { v -> update { it.copy(slideFromRight = v) } },
                )
            }
        }
        item {
            Text(
                if (summary.total == 0) "已生效 0/0 · ${summary.detail}" else "已生效 ${summary.ok}/${summary.total} · ${summary.detail}",
                modifier = Modifier.padding(horizontal = 32.dp, vertical = 8.dp).padding(top = 18.dp),
                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                style = MiuixTheme.textStyles.footnote1,
            )
        }
        item {
            Card(
                Modifier.padding(horizontal = 16.dp).padding(top = 12.dp).fillMaxWidth(),
            ) {
                HelpRow(
                    title = "说明",
                    help = "修改会自动保存并通知桌面和资源库；手势在下一次滑动时生效。",
                )
            }
        }
    }
}
