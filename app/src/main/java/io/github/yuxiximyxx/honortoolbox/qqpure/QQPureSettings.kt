package io.github.yuxiximyxx.honortoolbox.qqpure

import io.github.yuxiximyxx.honortoolbox.HelpSwitchRow

import io.github.yuxiximyxx.honortoolbox.SectionTitle

import android.content.Context
import android.content.pm.PackageManager
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import io.github.yuxiximyxx.honortoolbox.RestartScopeAction
import io.github.yuxiximyxx.honortoolbox.libraryplus.ui.LocalLpBottomInset
import io.github.yuxiximyxx.honortoolbox.libraryplus.ui.MiuixPage
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.extra.SuperSwitch
import top.yukonga.miuix.kmp.theme.MiuixTheme

/**
 * 「QQ阅读净化」设置子页（v1.11.46 随 QQPure 合入）：独立版
 * QQPure v1.0.5 设置页的两开关整体移植，按用途拆成两个
 * 子页——「QQ阅读夜间解锁」（应用页「去广告与净化」组：
 * 夜间直通开关＋状态/使用说明）与「QQ阅读沉浸」（应用页
 * 「界面与沉浸」组：全局导航条沉浸开关），同 ShuqiPure
 * 的拆页口径，键名、默认值、行为与独立版一致，功能只
 * 出现这一次。
 *
 * 数据改存工具箱侧：开关存工具箱镜像偏好
 * [QqConfig.PREFS_NAME]，hook 侧（QQ阅读进程）经
 * [QqConfigProvider] 直供现读 + 3 秒缓存，改完最迟 3 秒
 * 在 QQ阅读下个决策点生效，不用强停 QQ阅读。独立版
 * QQPure 的配置不迁移（包与偏好都是它自己的），需在
 * 这里重新设置。适配 QQ阅读 8.5.8.900（机上 8.5.8.888
 * 同分支）；本功能只做夜间模式解锁与导航条沉浸，不碰
 * 广告/会员，与希韩的 QQReaderHook 功能不重叠、可共存。
 */
private const val QQ_PACKAGE = "com.qq.reader"
private const val ADAPTED_VERSION = "8.5.8.900（机上 8.5.8.888 同分支）"

private data class SwitchItem(
    val key: String,
    val title: String,
    val summary: String,
)

private val NIGHT_ITEMS = listOf(
    SwitchItem(
        QqConfig.KEY_NIGHT_CUSTOM_UNLOCK, "夜间自定义背景/主题直通",
        "夜间在阅读页换预置主题（白/护眼/羊皮纸等）、自定义背景图、装扮主题时，" +
            "不再弹「切换至日间模式」确认、不再被切回日间，选的配色直接在夜间生效；" +
            "手动切日间与跟随系统不受影响",
    ),
)

private val IMMERSIVE_ITEMS = listOf(
    SwitchItem(
        QqConfig.KEY_NAV_IMMERSIVE, "全局导航条沉浸",
        "QQ阅读所有界面（含阅读页）的系统导航条保持显示、透明沉浸，内容延伸到" +
            "导航条之下，条带底色跟随当前皮肤；关闭后新打开的页面恢复 QQ阅读 原样",
    ),
)

private fun installedVersion(context: Context, pkg: String): String? {
    return try {
        @Suppress("DEPRECATION")
        context.packageManager.getPackageInfo(pkg, 0).versionName
    } catch (e: PackageManager.NameNotFoundException) {
        null
    }
}

/** QQ阅读子页分区（按用途拆页，同 ShuqiPure 口径）。 */
private enum class QqSection { Night, Immersive }

@Composable
internal fun QqNightScreen(
    onBack: () -> Unit,
    bottomInset: Dp = 0.dp,
) = QQPureScreen(QqSection.Night, "QQ阅读夜间解锁", onBack, bottomInset)

@Composable
internal fun QqImmersiveScreen(
    onBack: () -> Unit,
    bottomInset: Dp = 0.dp,
) = QQPureScreen(QqSection.Immersive, "QQ阅读沉浸", onBack, bottomInset)

@Composable
private fun QQPureScreen(
    section: QqSection,
    title: String,
    onBack: () -> Unit,
    bottomInset: Dp = 0.dp,
) {
    val context = LocalContext.current
    var tick by remember { mutableIntStateOf(0) }
    val bump: () -> Unit = { tick++ }
    val qqVersion = remember { installedVersion(context, QQ_PACKAGE) }

    CompositionLocalProvider(LocalLpBottomInset provides bottomInset) {
        MiuixPage(
            title = title,
            onBack = onBack,
            actions = {
                RestartScopeAction(
                    hosts = listOf(QQ_PACKAGE),
                    label = "QQ阅读",
                )
            },
        ) {
            @Suppress("UNUSED_EXPRESSION") tick
            if (section == QqSection.Night) {
            item {
                Card(Modifier.padding(horizontal = 12.dp).fillMaxWidth()) {
                    Text(
                        "给 QQ阅读解锁夜间模式：夜间换阅读主题/背景不再被逼回日间，外加全局导航条沉浸（在「QQ阅读沉浸」子页）。改开关经直供通道同步给 QQ阅读进程，最迟 3 秒生效、不用强停 QQ阅读。" +
                            "装好本版后请停用独立版 QQPure，避免双重 hook；独立版的开关设置不会迁移过来，需要在本页重设。",
                        modifier = Modifier.padding(16.dp),
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                        style = MiuixTheme.textStyles.body2,
                    )
                }
            }

            item { SectionTitle("夜间模式") }
            item {
                Card(Modifier.padding(horizontal = 12.dp).fillMaxWidth()) {
                    Column {
                        for (item in NIGHT_ITEMS) PureSwitch(item, bump)
                    }
                }
            }

            item { SectionTitle("状态") }
            item {
                Card(Modifier.padding(horizontal = 12.dp).fillMaxWidth()) {
                    Text(
                        "QQ阅读：" + (qqVersion?.let {
                            "$it（适配 $ADAPTED_VERSION）"
                        } ?: "未安装") +
                            "\n已知边界：阅读页评论浮层的配色是 QQ阅读内部写死的日间色，模块侧无抓手，本功能不覆盖；与 QQReaderHook（去广告）功能不重叠，可同时启用。",
                        modifier = Modifier.padding(16.dp),
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                        style = MiuixTheme.textStyles.body2,
                    )
                }
            }

            item { SectionTitle("使用说明") }
            item {
                Card(Modifier.padding(horizontal = 12.dp).fillMaxWidth()) {
                    Text(
                        "1. 在 LSPosed 里给魔方勾选作用域「QQ阅读」（本版新增）；\n" +
                            "2. 强停一次 QQ阅读，让 hook 进进程（或用本页右上角按钮重启 QQ阅读）；\n" +
                            "3. 之后改开关不用再强停，最迟 3 秒在下个决策点生效。\n" +
                            "QQ阅读升级新版后个别 hook 可能漂移失效，看 LSPosed 日志里 [QQPure] 哪条 FAILED 即知，不影响其他功能。",
                        modifier = Modifier.padding(16.dp),
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                        style = MiuixTheme.textStyles.body2,
                    )
                }
            }
            }

            if (section == QqSection.Immersive) {
            item {
                Card(Modifier.padding(horizontal = 12.dp).fillMaxWidth()) {
                    Text(
                        "让 QQ阅读全部界面的导航条透明沉浸，夜间解锁在「QQ阅读夜间解锁」子页。改开关经直供通道同步给 QQ阅读进程，最迟 3 秒生效；关闭后已经开着的页面要重进一次才恢复原样。",
                        modifier = Modifier.padding(16.dp),
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                        style = MiuixTheme.textStyles.body2,
                    )
                }
            }

            item { SectionTitle("界面") }
            item {
                Card(Modifier.padding(horizontal = 12.dp).fillMaxWidth()) {
                    Column {
                        for (item in IMMERSIVE_ITEMS) PureSwitch(item, bump)
                    }
                }
            }

            item { SectionTitle("状态") }
            item {
                Card(Modifier.padding(horizontal = 12.dp).fillMaxWidth()) {
                    Text(
                        "QQ阅读：" + (qqVersion?.let {
                            "$it（适配 $ADAPTED_VERSION）"
                        } ?: "未安装"),
                        modifier = Modifier.padding(16.dp),
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                        style = MiuixTheme.textStyles.body2,
                    )
                }
            }
            }
        }
    }
}

@Composable
private fun PureSwitch(item: SwitchItem, bump: () -> Unit) {
    val context = LocalContext.current
    val checked = QqConfig.readAll(context)[item.key]
        ?: QqConfig.DEFAULTS[item.key] ?: false
    val onChange: (Boolean) -> Unit = { value ->
        QqConfig.write(context, item.key, value)
        bump()
    }
    // 规范第 5 节：解释性长副标题收进标题旁 ?，副标题只留状态值。
    if (item.summary.length > 18) {
        HelpSwitchRow(
            title = item.title,
            help = item.summary,
            checked = checked,
            onCheckedChange = onChange,
        )
    } else {
        SuperSwitch(
            title = item.title,
            summary = item.summary,
            checked = checked,
            onCheckedChange = onChange,
        )
    }
}
