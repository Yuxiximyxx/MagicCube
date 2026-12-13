package io.github.yuxiximyxx.honortoolbox.xiaoxingauto

import androidx.compose.foundation.lazy.rememberLazyListState

import androidx.compose.foundation.layout.fillMaxSize

import androidx.compose.foundation.layout.Box

import io.github.yuxiximyxx.honortoolbox.LazyCapsuleRow

import io.github.yuxiximyxx.honortoolbox.GlassToast

import io.github.yuxiximyxx.honortoolbox.HelpRow
import io.github.yuxiximyxx.honortoolbox.HelpSwitchRow

import io.github.yuxiximyxx.honortoolbox.SectionTitle

import android.Manifest
import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import io.github.yuxiximyxx.honortoolbox.RestartScopeAction
import io.github.yuxiximyxx.honortoolbox.libraryplus.ui.LocalLpBottomInset
import io.github.yuxiximyxx.honortoolbox.libraryplus.ui.MiuixPage
import top.yukonga.miuix.kmp.basic.Button
import top.yukonga.miuix.kmp.basic.ButtonColors
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.basic.TextField
import top.yukonga.miuix.kmp.theme.MiuixTheme
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * 「小星自动记账」设置子页（v1.11.28 随 XiaoxingAuto 独立版
 * v1.0.8 合入魔方；v1.11.44 与独立版 v1.0.15 对齐）：独立版设置页全量搬——总开关/微信/支付
 * 宝分开关/账单页识别开关、账户清单与双默认账户、分类清单
 * （支出/收入两组编辑 + 恢复小星默认分类）、商户分类记忆、
 * Scheme 自检、通知状态、诊断日志（导出文件/复制/清空）、
 * 使用说明。配置存魔方镜像偏好 [ConfigStore.PREFS_NAME]
 * （键名带 xiaoxingauto 前缀、与魔方其他模块隔离），hook 侧
 * 经 [XiaoxingConfigProvider] 直供 + 进程内缓存异步刷新，
 * 落盘语义与独立版一致。
 *
 * 排版（小乐 v1.11.28 点名）：分类清单与商户记忆两块默认
 * **收起**，做成可折叠区块——标题行只有名称、条数摘要与
 * 展开箭头，点了才展开编辑/列表，免得一进页面满屏清单；
 * 其余各项（开关、账户、通知、日志入口等）保持一级平铺。
 * 折叠状态不落盘，进页面永远默认收起。
 *
 * 首次打开本页会触发一次独立版数据迁移尝试（见
 * [XiaoxingMigration]：魔方侧无数据且独立版还装着时，把它
 * 的账户/分类/商户记忆导进来；读不到就跳过用默认清单）。
 */
@Composable
internal fun XiaoxingScreen(
    onBack: () -> Unit,
    bottomInset: Dp = 0.dp,
) {
    val context = LocalContext.current
    var config by remember { mutableStateOf(ConfigStore.read(context)) }

    fun persist(next: Config) {
        config = next
        ConfigStore.save(context, next)
    }

    // 首次打开触发迁移尝试；迁到数据后回调里重读配置刷新首屏
    LaunchedEffect(Unit) {
        XiaoxingMigration.maybeMigrate(context) {
            config = ConfigStore.read(context)
        }
    }

    val listState = rememberLazyListState()
    CompositionLocalProvider(LocalLpBottomInset provides bottomInset + 48.dp) {
        MiuixPage(
            title = "小星自动记账",
            onBack = onBack,
            listState = listState,
            extras = {
                Box(Modifier.fillMaxSize()) {
                    LazyCapsuleRow(
                        listState = listState,
                        anchors = listOf(
                            "识别开关" to 1, "账户" to 3, "分类" to 5,
                            "商户记忆" to 6, "Scheme" to 7, "通知" to 9,
                            "诊断" to 11, "使用说明" to 13,
                        ),
                        bottomInset = bottomInset,
                        modifier = Modifier.align(Alignment.BottomCenter),
                    )
                }
            },
            actions = {
                RestartScopeAction(
                    hosts = listOf(
                        "com.tencent.mm",
                        "com.eg.android.AlipayGphone",
                        "com.cxincx.xxjz",
                    ),
                    label = "微信 / 支付宝 / 小星记账",
                )
            },
        ) {
            item {
                Card(Modifier.padding(horizontal = 16.dp).fillMaxWidth()) {
                    HelpRow(
                        title = "功能说明",
                        help = "识别微信/支付宝的付款通知与账单详情页、建设银行的动账通知（经系统「通知读取」在魔方进程内读，魔方不进建行进程——v1.11.48 起的口径，建行加固会顶掉进程内 hook），弹确认窗选好分类账户后，经小星记账官方 URL Scheme 入账（不往小星里写任何数据）。" +
                            "v1.11.39 起会只读同步小星记账的账户清单到本页（打开小星一次即同步，读不到就用手动清单）。" +
                            "装好本版后请停用独立版 XiaoxingAuto，避免双重 hook；独立版的账户、分类与商户记忆会在首次打开本页时尝试自动导入一次（独立版还装着才读得到）。",
                    )
                }
            }

            item { SectionTitle("识别开关") }
            item {
                Card(Modifier.padding(horizontal = 16.dp).fillMaxWidth()) {
                    Column {
                        HelpSwitchRow(
                            title = "自动记账总开关",
                            help = "关掉后各来源的支付通知与账单页都不再识别（首页模块计数看它）",
                            checked = config.enabled,
                            onCheckedChange = { persist(config.copy(enabled = it)) },
                        )
                        HelpSwitchRow(
                            title = "微信支付",
                            help = "识别微信里的付款/收款成功通知",
                            checked = config.wechatEnabled,
                            onCheckedChange = { persist(config.copy(wechatEnabled = it)) },
                        )
                        HelpSwitchRow(
                            title = "支付宝",
                            help = "识别支付宝里的付款/收款成功通知",
                            checked = config.alipayEnabled,
                            onCheckedChange = { persist(config.copy(alipayEnabled = it)) },
                        )
                        HelpSwitchRow(
                            title = "建设银行",
                            help = "经系统「通知读取」识别建行 App 的动账通知（魔方不进建行进程、无需给建行勾作用域），按卡尾号预选账户；需先在下面一行把通知读取权限开好",
                            checked = config.ccbEnabled,
                            onCheckedChange = { persist(config.copy(ccbEnabled = it)) },
                        )
                        CcbListenerPermissionContent()
                        HelpSwitchRow(
                            title = "账单页识别",
                            help = "打开微信/支付宝的账单详情页会自动弹出记账窗（补记旧账单用这个）；与上面的通知识别共用各来源分开关（建行无账单页识别，只走通知）。主动触发：在微信/支付宝账单页下拉控制中心，点「账单识别」磁贴可立即识别当前页；磁贴要先在控制中心编辑界面里把「账单识别」加进去才看得见。",
                            checked = config.billPageEnabled,
                            onCheckedChange = { persist(config.copy(billPageEnabled = it)) },
                        )
                    }
                }
            }

            item { SectionTitle("账户清单") }
            item {
                Card(Modifier.padding(horizontal = 16.dp).fillMaxWidth()) {
                    AccountSectionContent(config) { persist(it) }
                }
            }

            item {
                CollapsibleCard(
                    title = "分类清单",
                    summary = "支出 ${config.categories.size} 条 · 收入 ${config.incomeCategories.size} 条",
                ) {
                    CategorySectionContent(config) { persist(it) }
                }
            }

            item {
                CollapsibleCard(
                    title = "商户分类记忆",
                    summary = if (config.merchantMemory.isEmpty()) {
                        "还没有记忆"
                    } else {
                        "共 ${config.merchantMemory.size} 条"
                    },
                ) {
                    MerchantMemoryContent(config) { persist(it) }
                }
            }

            item { SectionTitle("Scheme 自检") }
            item {
                Card(Modifier.padding(horizontal = 16.dp).fillMaxWidth()) {
                    SelfCheckContent(config)
                }
            }

            item { SectionTitle("通知权限") }
            item {
                Card(Modifier.padding(horizontal = 16.dp).fillMaxWidth()) {
                    NotificationPermissionContent()
                }
            }

            item { SectionTitle("诊断日志") }
            item {
                Card(Modifier.padding(horizontal = 16.dp).fillMaxWidth()) {
                    DiagLogContent()
                }
            }

            item { SectionTitle("使用说明") }
            item {
                Card(Modifier.padding(horizontal = 16.dp).fillMaxWidth()) {
                    HelpRow(
                        title = "操作步骤与注意事项",
                        help = "1. 在 LSPosed 里给魔方勾选作用域「微信」「支付宝」和「小星记账」（小星记账是 v1.11.39 新增，只为只读同步它的账户清单），然后强停一次这三个应用（或用本页右上角按钮重启作用域）；建设银行不要勾作用域（v1.11.48 起撤下：建行加固检测到进程内 hook 会启动自毁闪退），它走下面第 5 条的通知读取；\n" +
                            "2. 在小星记账「设置 → 扩展功能」里开启 URL Scheme（入账走小星官方接口，不开记不进去）；\n" +
                            "3. 分类已按小星默认分类预置；账户优先用打开小星后自动同步回来的清单，同步不到时靠本页手动清单对齐。账户名和分类名要与小星里一模一样——小类和账户名必须在小星里已存在，对不上小星会拒绝入账，不符的在本页改；\n" +
                            "4. 付款后会弹确认窗（直接浮在宿主页面上，宿主在后台时才跳模块页面），选好分类账户点「记账」才入账，不会自动静默记；记完会有一条「已记账」通知（开了实况通知时按实况形式发出，短时展示后收进通知栏；没看到通知就看本页「通知权限」一栏的状态）；\n" +
                            "5. 除了付款当时的通知，打开微信/支付宝的账单详情页也会弹记账窗（账单页识别），可以补记以前漏掉的账，入账时间用账单上的交易时间；建设银行只有通知一条路：先在本页「建设银行」开关下面给魔方开系统「通知读取」权限（未授权时那一行会明说未生效），建行 App 里也要开着动账通知——它若根本不发系统通知，这条路就是空转，诊断日志里有监听连接与建行通知计数可核；\n" +
                            "6. 防重复：通知里同一笔 2 分钟内只弹一次；同一笔账单记过后 24 小时内不再弹，弹窗取消后 1 小时内不再弹；退款和红包不自动记；\n" +
                            "7. 主动识别：账单页停留太久或自动识别没赶上时，下拉控制中心点「账单识别」磁贴可立即对当前页识别一次（磁贴需先在控制中心编辑界面里添加；与自动识别共用防重复，同一笔不会弹两次）。\n" +
                            "注：入账只走小星官方 xxjz://api/create 接口、不往小星里写任何东西；对小星的 hook 只有只读账户同步一件事，读不到就静默回退手动清单。小星没有回执，「已记账」通知表示入账请求已发出，最终以小星里的账目为准。",
                    )
                }
            }
        }
    }
}

/**
 * 可折叠区块（v1.11.28 小乐点名）：标题行 = 名称 + 条数摘要
 * + 展开箭头，整行可点切换展开；默认收起，状态只在内存里、
 * 不落盘。内容由调用方在展开时才组装。
 *
 * 卡片自带 top=12 间隙（v1.11.29）：本页账户卡→分类清单→
 * 商户记忆三张卡相邻、中间没有 SmallTitle 分隔，不补间隙
 * 就贴脸（布局规范 §3 卡片间隙 12dp；与 SearchAlias
 * 「添加别名」卡同款写法）。
 */
@Composable
private fun CollapsibleCard(
    title: String,
    summary: String,
    content: @Composable () -> Unit,
) {
    var expanded by remember { mutableStateOf(false) }
    Card(Modifier.padding(horizontal = 16.dp).padding(top = 12.dp).fillMaxWidth()) {
        Column {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { expanded = !expanded }
                    .padding(horizontal = 16.dp, vertical = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = title,
                    fontSize = 15.sp,
                    color = MiuixTheme.colorScheme.onSurface,
                    modifier = Modifier.weight(1f),
                )
                Text(
                    text = summary,
                    fontSize = 13.sp,
                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = if (expanded) "▲" else "▼",
                    fontSize = 13.sp,
                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                )
            }
            if (expanded) content()
        }
    }
}

@Composable
private fun AccountSectionContent(config: Config, persist: (Config) -> Unit) {
    val context = LocalContext.current
    var pickFor by remember { mutableStateOf<String?>(null) }
    var newGroupName by remember { mutableStateOf("") }

    // 分组清单整体替换的统一出口：默认账户被删掉时自动改指
    // 摊平清单的第一个（与旧扁平版同口径）。
    fun replaceGroups(groups: List<AccountGroup>) {
        var c = config.copy(accountGroups = groups)
        val flat = c.accounts
        if (flat.isNotEmpty()) {
            if (c.wechatAccount !in flat) c = c.copy(wechatAccount = flat[0])
            if (c.alipayAccount !in flat) c = c.copy(alipayAccount = flat[0])
            if (c.ccbAccount !in flat) c = c.copy(ccbAccount = flat[0])
        }
        persist(c)
    }

    Column(modifier = Modifier.padding(vertical = 4.dp)) {
        // 同步状态行（v1.0.9）：读 Config 的同步四字段——成功/
        // 卡在哪一环/探针跑没跑起来，三种状态必须分得清。
        Text(
            text = when {
                config.syncCount > 0 && config.syncMillis > 0 ->
                    "账户同步：已同步 ${config.syncCount} 个账户" +
                        if (config.syncIncomeCategoryCount > 0 ||
                            config.syncExpenseCategoryCount > 0
                        ) {
                            "、收入分类 ${config.syncIncomeCategoryCount} 对、" +
                                "支出分类 ${config.syncExpenseCategoryCount} 对"
                        } else {
                            "（分类还没同步到）"
                        } +
                        " · " +
                        SimpleDateFormat("MM-dd HH:mm", Locale.US).format(Date(config.syncMillis)) +
                        "。打开小星记账后自动刷新；标「小星同步」的分组以小星为准、不可改，" +
                        "同步回来的分类与现有分类取并集、不会删手改的。"
                config.syncStage.isNotEmpty() ->
                    "账户同步：未成功（卡在「${config.syncStage}」环节" +
                        if (config.syncAttemptMillis > 0) {
                            "，最近尝试 " +
                                SimpleDateFormat("MM-dd HH:mm", Locale.US)
                                    .format(Date(config.syncAttemptMillis))
                        } else {
                            ""
                        } +
                        "），先用下面的手动清单；卡点详情看诊断日志的 [sync] 行。"
                config.syncAttemptMillis > 0 ->
                    "账户同步：探针已在小星进程里运行（最近尝试 " +
                        SimpleDateFormat("MM-dd HH:mm", Locale.US)
                            .format(Date(config.syncAttemptMillis)) +
                        "），还没读到清单；进展看诊断日志的 [sync] 行。"
                else ->
                    "账户同步：还没收到小星进程探针的任何记录——先在 LSPosed 作用域里勾上「小星记账」，" +
                        "强停小星再打开一次；打开后仍没有，就导出诊断日志看 [sync] 行。"
            },
            fontSize = 13.sp,
            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
        )
        // 探针心跳原始事实（v1.0.10）：不看上面的状态文案，
        // 这一行只报「最近一次收到小星进程探针心跳」的原始
        // 记录——有就是探针在小星里跑过，无就是从未收到，
        // 不许再出现「日志里什么都看不到」。
        Text(
            text = if (config.syncAttemptMillis > 0) {
                "探针心跳：有 · 最近 " +
                    SimpleDateFormat("MM-dd HH:mm:ss", Locale.US)
                        .format(Date(config.syncAttemptMillis))
            } else {
                "探针心跳：无（从未收到）"
            },
            fontSize = 12.sp,
            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 2.dp),
        )
        // 上次同步来源（v1.0.14）：同步成功后补一行小字——
        // 经由哪个通道（Provider 直连/活动桥/广播兜底）送
        // 回的 + 时刻，真机对账一眼看清走通的是哪条路；旧
        // 存档没有通道记录时只报时刻。
        if (config.syncMillis > 0) {
            Text(
                text = "上次同步来源：" +
                    (if (config.syncChannel.isNotBlank()) {
                        "经由${config.syncChannel} · "
                    } else {
                        ""
                    }) +
                    SimpleDateFormat("MM-dd HH:mm", Locale.US).format(Date(config.syncMillis)),
                fontSize = 12.sp,
                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 2.dp),
            )
        }
        HelpRow(
            title = "账户名说明",
            help = "账户名必须与小星里一模一样，分组名（如「储蓄卡」）不是账户、要选组里的具体卡；对不上小星落不了账。",
        )

        config.accountGroups.forEachIndexed { gi, group ->
            AccountGroupEditor(
                group = group,
                config = config,
                onReplaceGroup = { next ->
                    replaceGroups(
                        config.accountGroups.toMutableList().also { it[gi] = next },
                    )
                },
                onRemoveGroup = {
                    if (config.accounts.size - group.accounts.size < 1) {
                        GlassToast.show("至少保留一个账户", fallback = context)
                    } else {
                        replaceGroups(
                            config.accountGroups.toMutableList().also { it.removeAt(gi) },
                        )
                    }
                },
            )
        }

        // 新增分组（手动组）。按钮走统一规格（v1.0.14）在
        // 行内垂直居中，不再 fillMaxHeight 随输入框撑大。
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            TextField(
                value = newGroupName,
                onValueChange = { newGroupName = it },
                label = "新分组名",
                modifier = Modifier.weight(1f),
                singleLine = true,
            )
            Spacer(modifier = Modifier.width(8.dp))
            InputRowButton(text = "加分组") {
                val name = newGroupName.trim()
                if (name.isNotEmpty() &&
                    config.accountGroups.none { it.name == name }
                ) {
                    replaceGroups(config.accountGroups + AccountGroup(name, emptyList()))
                    newGroupName = ""
                }
            }
        }

        DefaultAccountRow("微信默认账户", config.wechatAccount, pickFor == "wx") {
            pickFor = if (pickFor == "wx") null else "wx"
        }
        if (pickFor == "wx") {
            config.accounts.forEach { acc ->
                OptionLine(acc, acc == config.wechatAccount) {
                    persist(config.copy(wechatAccount = acc))
                    pickFor = null
                }
            }
        }
        DefaultAccountRow("支付宝默认账户", config.alipayAccount, pickFor == "ali") {
            pickFor = if (pickFor == "ali") null else "ali"
        }
        if (pickFor == "ali") {
            config.accounts.forEach { acc ->
                OptionLine(acc, acc == config.alipayAccount) {
                    persist(config.copy(alipayAccount = acc))
                    pickFor = null
                }
            }
        }
        DefaultAccountRow("建行默认账户", config.ccbAccount, pickFor == "ccb") {
            pickFor = if (pickFor == "ccb") null else "ccb"
        }
        if (pickFor == "ccb") {
            config.accounts.forEach { acc ->
                OptionLine(acc, acc == config.ccbAccount) {
                    persist(config.copy(ccbAccount = acc))
                    pickFor = null
                }
            }
        }
    }
}

/**
 * 账户区按钮的统一规格（v1.0.14，规范 §11）：内容定宽——
 * 高 40dp、横 padding 16dp、minWidth 0、圆角 16dp，文字
 * 单行不换行（maxLines=1、softWrap=false）。组头按钮行、
 * 账户行、添加输入行三处共用，只差填充与否（编辑类低强
 * 调走 [EditTextButton]、输入行主按钮走 [InputRowButton]）。
 *
 * 为什么不用 miuix TextButton 本体、也不写死宽度：v1.0.12
 * 给 TextButton 写死 64dp 宽，miuix 默认 insideMargin 横向
 * 16dp×2 吃掉 32dp，剩 32dp 装不下两个汉字（按钮字号约
 * 17sp），文字被挤成竖排、按钮随之膨胀成巨块（小乐真机
 * 截图实证）。本版改用 miuix Button 本体自带 Text：颜色
 * 映射与 TextButton 内部实现完全一致（textButtonColors
 * 的四色原样搬进 ButtonColors），只把宽度交还给内容、
 * 并给文字钉死单行。
 */
@Composable
private fun AccountSpecButton(
    text: String,
    filled: Boolean,
    onClick: () -> Unit,
) {
    val colors = if (filled) {
        ButtonDefaults.buttonColors()
    } else {
        val tc = ButtonDefaults.textButtonColors()
        ButtonColors(
            color = tc.color,
            disabledColor = tc.disabledColor,
            contentColor = tc.textColor,
            disabledContentColor = tc.disabledTextColor,
        )
    }
    Button(
        onClick = onClick,
        cornerRadius = 16.dp,
        minWidth = 0.dp,
        minHeight = 40.dp,
        insideMargin = PaddingValues(horizontal = 16.dp, vertical = 0.dp),
        colors = colors,
    ) {
        Text(
            text = text,
            maxLines = 1,
            softWrap = false,
            style = MiuixTheme.textStyles.button,
        )
    }
}

/** 行内编辑钮（改名/删组/删除）：低强调文本钮形态，规格见 [AccountSpecButton]。 */
@Composable
private fun EditTextButton(text: String, onClick: () -> Unit) {
    AccountSpecButton(text = text, filled = false, onClick = onClick)
}

/** 输入行主按钮（添加/保存/加分组）：填充形态，与编辑钮同高同规格，在输入行内垂直居中、不再随输入框高度撑大。 */
@Composable
private fun InputRowButton(text: String, onClick: () -> Unit) {
    AccountSpecButton(text = text, filled = true, onClick = onClick)
}

/**
 * 单个账户分组的编辑块（v1.0.12 改默认折叠，规范 §5）：
 * 组头一行 = 组名 + 账户数摘要 +（同步标）+ 展开箭头，
 * 整行可点；默认收起，点开才显示组内账户行与全部编辑钮
 * （推翻 v1.0.9「账户区高频查看、一级平铺」的旧决定——
 * 小乐真机点名：一大串平铺太乱）。展开状态只在内存里、
 * 按组名记，同步整组替换后不串位。
 *
 * 同步组（[AccountGroup.synced]）整组只读——内容以小星
 * 为准，下次同步整组替换；手动组可改组名、删组、组内增
 * 删账户。账户名全局唯一（确认窗与默认账户都按名字指
 * 认），添加时跨组查重。
 */
@Composable
private fun AccountGroupEditor(
    group: AccountGroup,
    config: Config,
    onReplaceGroup: (AccountGroup) -> Unit,
    onRemoveGroup: () -> Unit,
) {
    val context = LocalContext.current
    var expanded by remember(group.name) { mutableStateOf(false) }
    var renaming by remember { mutableStateOf(false) }
    var renameText by remember { mutableStateOf(group.name) }
    var newAccount by remember { mutableStateOf("") }

    // 组头（折叠态只见这一行）
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { expanded = !expanded }
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = group.name,
            fontSize = 14.sp,
            color = MiuixTheme.colorScheme.onSurface,
            modifier = Modifier.weight(1f),
        )
        if (group.synced) {
            Text(
                text = "小星同步",
                fontSize = 12.sp,
                color = MiuixTheme.colorScheme.primary,
            )
            Spacer(modifier = Modifier.width(8.dp))
        }
        Text(
            text = "${group.accounts.size} 个账户",
            fontSize = 13.sp,
            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
        )
        Spacer(modifier = Modifier.width(8.dp))
        Text(
            text = if (expanded) "▲" else "▼",
            fontSize = 13.sp,
            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
        )
    }
    if (!expanded) return

    // 组级编辑钮（仅手动组）：改名 / 删组，统一规格、间距 8dp
    if (!group.synced) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Spacer(modifier = Modifier.weight(1f))
            EditTextButton(text = if (renaming) "收起" else "改名") {
                renameText = group.name
                renaming = !renaming
            }
            Spacer(modifier = Modifier.width(8.dp))
            EditTextButton(text = "删组", onClick = onRemoveGroup)
        }
    }
    if (renaming && !group.synced) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            TextField(
                value = renameText,
                onValueChange = { renameText = it },
                label = "分组名",
                modifier = Modifier.weight(1f),
                singleLine = true,
            )
            Spacer(modifier = Modifier.width(8.dp))
            InputRowButton(text = "保存") {
                val name = renameText.trim()
                if (name.isNotEmpty() &&
                    (name == group.name || config.accountGroups.none { it.name == name })
                ) {
                    onReplaceGroup(group.copy(name = name))
                    renaming = false
                }
            }
        }
    }
    if (group.accounts.isEmpty()) {
        Text(
            text = "（空分组）",
            fontSize = 13.sp,
            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
            modifier = Modifier.padding(horizontal = 28.dp, vertical = 4.dp),
        )
    }
    group.accounts.forEach { acc ->
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 28.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(text = acc, fontSize = 15.sp, color = MiuixTheme.colorScheme.onSurface)
                val tags = ArrayList<String>()
                if (acc == config.wechatAccount) tags.add("微信默认")
                if (acc == config.alipayAccount) tags.add("支付宝默认")
                if (acc == config.ccbAccount) tags.add("建行默认")
                if (tags.isNotEmpty()) {
                    Text(
                        text = tags.joinToString(" · "),
                        fontSize = 12.sp,
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                    )
                }
            }
            if (!group.synced) {
                EditTextButton(text = "删除") {
                    if (config.accounts.size <= 1) {
                        GlassToast.show("至少保留一个账户", fallback = context)
                    } else {
                        onReplaceGroup(
                            group.copy(accounts = group.accounts - acc),
                        )
                    }
                }
            }
        }
    }
    if (!group.synced) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 28.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            TextField(
                value = newAccount,
                onValueChange = { newAccount = it },
                label = "新账户名（与小星里一致）",
                modifier = Modifier.weight(1f),
                singleLine = true,
            )
            Spacer(modifier = Modifier.width(8.dp))
            InputRowButton(text = "添加") {
                val name = newAccount.trim()
                if (name.isNotEmpty() && name !in config.accounts) {
                    onReplaceGroup(group.copy(accounts = group.accounts + name))
                    newAccount = ""
                }
            }
        }
    }
}

@Composable
private fun DefaultAccountRow(label: String, value: String, expanded: Boolean, onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onClick() }
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(text = label, fontSize = 15.sp, color = MiuixTheme.colorScheme.onSurface, modifier = Modifier.weight(1f))
        Text(
            text = if (expanded) "$value ▲" else "$value ▼",
            fontSize = 14.sp,
            color = MiuixTheme.colorScheme.primary,
        )
    }
}

@Composable
private fun OptionLine(text: String, selected: Boolean, onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onClick() }
            .padding(horizontal = 28.dp, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = text,
            fontSize = 14.sp,
            color = if (selected) MiuixTheme.colorScheme.primary else MiuixTheme.colorScheme.onSurface,
            modifier = Modifier.weight(1f),
        )
        if (selected) Text(text = "✓", fontSize = 14.sp, color = MiuixTheme.colorScheme.primary)
    }
}

@Composable
private fun CategorySectionContent(config: Config, persist: (Config) -> Unit) {
    val context = LocalContext.current
    var restoreArmed by remember { mutableStateOf(false) }

    Column(modifier = Modifier.padding(vertical = 4.dp)) {
        CategoryListEditor(
            title = "支出分类",
            categories = config.categories,
            onAdd = { pair -> persist(config.copy(categories = config.categories + pair)) },
            onDelete = { idx ->
                val next = config.categories.toMutableList()
                next.removeAt(idx)
                // 商户记忆存的是支出清单下标，删一条后整体重算：清掉失效与错位项
                val mm = config.merchantMemory.filterValues { it != idx }
                    .mapValues { (_, v) -> if (v > idx) v - 1 else v }
                persist(config.copy(categories = next, merchantMemory = mm))
            },
        )
        CategoryListEditor(
            title = "收入分类",
            categories = config.incomeCategories,
            onAdd = { pair ->
                persist(config.copy(incomeCategories = config.incomeCategories + pair))
            },
            onDelete = { idx ->
                val next = config.incomeCategories.toMutableList()
                next.removeAt(idx)
                persist(config.copy(incomeCategories = next))
            },
        )
        TextButton(
            text = if (restoreArmed) {
                "再点一次：恢复小星默认分类（覆盖当前两份清单）"
            } else {
                "恢复小星默认分类"
            },
            onClick = {
                if (restoreArmed) {
                    persist(
                        config.copy(
                            categories = Config.DEFAULT_CATEGORIES,
                            incomeCategories = Config.DEFAULT_INCOME_CATEGORIES,
                        ),
                    )
                    restoreArmed = false
                    GlassToast.show("已恢复小星默认分类（商户记忆未动）", fallback = context)
                } else {
                    restoreArmed = true
                }
            },
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
        )
        HelpRow(
            title = "分类说明",
            help = "默认已按小星记账的默认分类树预置。分类名（尤其小类）必须与小星里一模一样、" +
                "小类必须在小星里已存在，对不上小星会拒绝入账；与你的小星不符的在这里增删改。" +
                "「恢复小星默认分类」只重置这两份清单，商户记忆不动。",
        )
    }
}

@Composable
private fun CategoryListEditor(
    title: String,
    categories: List<CategoryPair>,
    onAdd: (CategoryPair) -> Unit,
    onDelete: (Int) -> Unit,
) {
    var newParent by remember { mutableStateOf("") }
    var newChild by remember { mutableStateOf("") }

    Text(
        text = title,
        fontSize = 13.sp,
        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
        modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
    )
    if (categories.isEmpty()) {
        Text(
            text = "还没有分类。确认窗里这个方向没分类可选，先在下面添加（或恢复小星默认分类）。",
            fontSize = 14.sp,
            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
        )
    }
    categories.forEachIndexed { idx, pair ->
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = "${pair.parent} · ${pair.child}",
                fontSize = 15.sp,
                color = MiuixTheme.colorScheme.onSurface,
                modifier = Modifier.weight(1f),
            )
            TextButton(
                text = "删除",
                onClick = { onDelete(idx) },
            )
        }
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        TextField(
            value = newParent,
            onValueChange = { newParent = it },
            label = "大类",
            modifier = Modifier.weight(1f),
            singleLine = true,
        )
        Spacer(modifier = Modifier.width(8.dp))
        TextField(
            value = newChild,
            onValueChange = { newChild = it },
            label = "小类",
            modifier = Modifier.weight(1f),
            singleLine = true,
        )
        Spacer(modifier = Modifier.width(8.dp))
        Button(onClick = {
            val p = newParent.trim()
            val c = newChild.trim()
            if (p.isNotEmpty() && c.isNotEmpty() &&
                categories.none { it.parent == p && it.child == c }
            ) {
                onAdd(CategoryPair(p, c))
                newParent = ""
                newChild = ""
            }
        }) { Text(text = "添加") }
    }
}

@Composable
private fun MerchantMemoryContent(config: Config, persist: (Config) -> Unit) {
    Column(modifier = Modifier.padding(vertical = 4.dp)) {
        if (config.merchantMemory.isEmpty()) {
            Text(
                text = "还没有记忆。在确认窗里给某个商户选过分类并记账后，下次同一商户会自动预选那个分类。",
                fontSize = 14.sp,
                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                modifier = Modifier.padding(16.dp),
            )
        } else {
            val entries = config.merchantMemory.entries.sortedBy { it.key }
            entries.forEach { (merchant, idx) ->
                val pair = config.categories.getOrNull(idx)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(text = merchant, fontSize = 15.sp, color = MiuixTheme.colorScheme.onSurface)
                        Text(
                            text = pair?.let { "${it.parent} · ${it.child}" } ?: "（分类已删除，记忆失效）",
                            fontSize = 12.sp,
                            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                        )
                    }
                    TextButton(
                        text = "删除",
                        onClick = { persist(config.copy(merchantMemory = config.merchantMemory - merchant)) },
                    )
                }
            }
            TextButton(
                text = "清空全部记忆",
                onClick = { persist(config.copy(merchantMemory = emptyMap())) },
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
            )
        }
    }
}

@Composable
private fun SelfCheckContent(config: Config) {
    val context = LocalContext.current
    // 自检结果走卡内行内文字（v1.0.10）：旧版用 LENGTH_LONG
    // 的 Toast 报结果，真机上那条浮窗会长时间压住下一节
    // 「诊断日志」标题——反馈留在卡里，不浮出页面。
    var resultMsg by remember { mutableStateOf<String?>(null) }
    // v1.0.11 自检改诚实口径：旧版拿清单第一个账户（同步没
    // 成功时就是种子名，如「储蓄卡」——分组名不是账户）发
    // 0.01 投递，名字对不上、小星弹「请选择账户」，自检形同
    // 虚设。本版：只有同步回来的真实账户才能发自检；从未
    // 同步成功（没有任何 synced 分组）时按钮不投递、直接在
    // 卡内说明白。
    val syncedAccount = config.accountGroups.asSequence()
        .filter { it.synced }
        .flatMap { it.accounts.asSequence() }
        .firstOrNull()
    Column {
        HelpRow(
            title = "自检说明",
            help = if (syncedAccount != null) {
                "用同步回来的真实账户「$syncedAccount」拉起一笔 0.01 元的测试账。先确认已在小星「设置 → 扩展功能」开启 URL Scheme；自检后去小星里找到这笔备注为【自检】的账（小星是预填页，要点保存才落账），确认无误后删掉它。"
            } else {
                "自检要用小星同步回来的真实账户发一笔 0.01 元测试账——账户还没同步成功，自检发不了（拿种子名发过去，小星只会弹「请选择账户」）。先打开小星一次让同步跑通，回来看账户区出现小星的分组后再自检。"
            },
            summary = if (syncedAccount != null) {
                "同步账户：$syncedAccount"
            } else {
                "账户未同步，自检暂时发不了"
            },
        )
        Column(modifier = Modifier.padding(horizontal = 16.dp).padding(bottom = 16.dp)) {
            Button(
                onClick = {
                    if (syncedAccount == null) {
                        resultMsg = "账户未同步，自检无法进行——先让同步跑通。"
                        return@Button
                    }
                    val pair = config.categories.firstOrNull()
                    if (pair == null) {
                        resultMsg = "先添加至少一个分类再自检。"
                        return@Button
                    }
                    val account = syncedAccount
                    val timeText = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(Date())
                    val uri = Uri.Builder()
                        .scheme("xxjz")
                        .authority("api")
                        .appendPath("create")
                        .appendQueryParameter("type", "支出")
                        .appendQueryParameter("parent", pair.parent)
                        .appendQueryParameter("child", pair.child)
                        .appendQueryParameter("amount", "0.01")
                        .appendQueryParameter("account", account)
                        .appendQueryParameter("time", timeText)
                        .appendQueryParameter("remark", "【自检】小星自动记账测试账，确认后请删除")
                        .build()
                    resultMsg = try {
                        context.startActivity(Intent(Intent.ACTION_VIEW, uri))
                        "已用同步账户「$account」发出自检请求，去小星里确认这笔 0.01 元账是否存在（预填页应已预选上这个账户）。"
                    } catch (t: Throwable) {
                        "拉起失败：未装小星记账，或小星的 URL Scheme 开关没开。"
                    }
                },
                modifier = Modifier.fillMaxWidth(),
            ) { Text(text = "发起 0.01 元自检") }
            resultMsg?.let { msg ->
                Spacer(modifier = Modifier.height(10.dp))
                Text(
                    text = msg,
                    fontSize = 13.sp,
                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                )
            }
        }
    }
}

/**
 * 建行通知读取权限行（v1.11.48）：建行来源改走系统「通知
 * 读取」后，授权与否决定这条通道是否生效——未授权必须在
 * 本行明说「未生效」，不许静默装作在工作。状态随页面
 * ON_RESUME 重算（与 [NotificationPermissionContent] 同
 * 节奏），从系统设置页开完切回来立刻刷新。
 */
@Composable
private fun CcbListenerPermissionContent() {
    val context = LocalContext.current
    val activity = context as? ComponentActivity
    var resumeTick by remember { mutableIntStateOf(0) }
    DisposableEffect(activity) {
        val lifecycle = activity?.lifecycle
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) resumeTick++
        }
        lifecycle?.addObserver(observer)
        onDispose { lifecycle?.removeObserver(observer) }
    }
    val granted = remember(resumeTick) { CcbNotificationListener.isEnabled(context) }
    val received = remember(resumeTick) { CcbNotificationListener.receivedCount(context) }
    Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp)) {
        Text(
            text = if (granted) {
                "通知读取：已授权，建行通知由魔方在自己进程里读（累计收到 $received 条）。" +
                    "建行若一笔都没进来，先确认建行 App 里动账通知是开着的。"
            } else {
                "通知读取：未授权——建设银行识别尚未生效。去系统设置给魔方开启「通知读取」后才会开始读建行通知。"
            },
            fontSize = 13.sp,
            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
        )
        if (!granted) {
            Spacer(modifier = Modifier.height(10.dp))
            Button(
                onClick = {
                    val opened = try {
                        context.startActivity(
                            Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS),
                        )
                        true
                    } catch (t: Throwable) {
                        false
                    }
                    if (!opened) {
                        try {
                            context.startActivity(
                                Intent(
                                    Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                                    Uri.parse("package:${context.packageName}"),
                                ),
                            )
                        } catch (ignored: Throwable) {
                            // 系统设置也拉不起来时算了，不崩
                        }
                    }
                },
                modifier = Modifier.fillMaxWidth(),
            ) { Text(text = "去开启通知读取") }
        }
    }
}

@Composable
private fun NotificationPermissionContent() {
    val context = LocalContext.current
    val activity = context as? ComponentActivity
    // 实时状态：从系统设置页改完开关切回来（ON_RESUME）立即重算，
    // 不用杀进程重进设置页才看得到变化
    var resumeTick by remember { mutableIntStateOf(0) }
    DisposableEffect(activity) {
        val lifecycle = activity?.lifecycle
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) resumeTick++
        }
        lifecycle?.addObserver(observer)
        onDispose { lifecycle?.removeObserver(observer) }
    }
    val status = remember(resumeTick) { notificationStatus(context) }
    // 实况（Live Updates）可用状态：跟通知状态同节奏，ON_RESUME 重算
    val liveStatus = remember(resumeTick) { BookNotifier.liveStatus(context) }

    Column(modifier = Modifier.padding(16.dp)) {
        Text(
            text = when {
                status.allOn ->
                    "已开启：记完账的「已记账」通知会正常弹出。"
                !status.runtimeGranted ->
                    "未开启：魔方的通知权限还没给，「已记账」通知不会出现。记账本身不受影响，" +
                        "确认窗提交后有 Toast 提示已记账。"
                else ->
                    "未开启：魔方的通知总开关被关掉了，「已记账」通知不会出现。" +
                        "记账本身不受影响，确认窗提交后有 Toast 提示已记账。"
            },
            fontSize = 14.sp,
            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
        )
        Spacer(modifier = Modifier.height(10.dp))
        Text(
            text = when (liveStatus) {
                BookNotifier.LiveStatus.READY ->
                    "实况通知：已开启。记账成功会按实况形式发出（短时展示后收进通知栏）；" +
                        "是否升上灵动胶囊/实况窗由 MagicOS 决定——荣耀官方口径灵动胶囊主要支持预置功能，第三方应用保证不了。"
                BookNotifier.LiveStatus.DISABLED ->
                    "实况通知：未开启。记账成功只有普通通知、没有实况呈现；" +
                        "去系统设置给魔方打开实况通知（promoted 通知）后再记账才会按实况形式发出。"
                BookNotifier.LiveStatus.UNSUPPORTED ->
                    "实况通知：当前系统版本没有 Android 实况更新通道（需 Android 16 以上），记账成功按普通通知发送。"
            },
            fontSize = 14.sp,
            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
        )
        if (liveStatus == BookNotifier.LiveStatus.DISABLED) {
            Spacer(modifier = Modifier.height(10.dp))
            Button(
                onClick = {
                    // Settings.ACTION_MANAGE_APP_PROMOTED_NOTIFICATIONS 是
                    // API 36.1 的常量，compileSdk 36 桩里没有，用字面量；
                    // 拉不起来就退回应用通知设置页。
                    val opened = try {
                        context.startActivity(
                            Intent("android.settings.MANAGE_APP_PROMOTED_NOTIFICATIONS")
                                .putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName),
                        )
                        true
                    } catch (t: Throwable) {
                        false
                    }
                    if (!opened) {
                        try {
                            context.startActivity(
                                Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                                    .putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName),
                            )
                        } catch (ignored: Throwable) {
                            // 系统设置也拉不起来时算了，不崩
                        }
                    }
                },
                modifier = Modifier.fillMaxWidth(),
            ) { Text(text = "去开启实况通知") }
        }
        if (!status.allOn) {
            Spacer(modifier = Modifier.height(10.dp))
            Button(
                onClick = {
                    try {
                        context.startActivity(
                            Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                                .putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName),
                        )
                    } catch (t: Throwable) {
                        try {
                            context.startActivity(
                                Intent(
                                    Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                                    Uri.parse("package:${context.packageName}"),
                                ),
                            )
                        } catch (ignored: Throwable) {
                            // 系统设置也拉不起来时算了，不崩
                        }
                    }
                },
                modifier = Modifier.fillMaxWidth(),
            ) { Text(text = "去系统设置开启通知") }
        }
    }
}

private data class NotificationStatus(val runtimeGranted: Boolean, val switchOn: Boolean) {
    val allOn: Boolean get() = runtimeGranted && switchOn
}

/** 通知可用状态：运行时权限（Android 13+）与应用通知总开关两项都得过。 */
private fun notificationStatus(context: Context): NotificationStatus {
    val runtime = Build.VERSION.SDK_INT < 33 ||
        ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) ==
        PackageManager.PERMISSION_GRANTED
    val switchOn = NotificationManagerCompat.from(context).areNotificationsEnabled()
    return NotificationStatus(runtime, switchOn)
}

@Composable
private fun DiagLogContent() {
    val context = LocalContext.current
    var lineCount by remember { mutableStateOf(LogStore.readRecent(context).first) }

    Column {
        HelpRow(
            title = "日志说明",
            help = "记录识别命中/未命中的页面类名与原文摘录。" +
                "哪个页面没弹、或金额商户抠错了，导出日志文件发给开发者对着修规则；" +
                "日志太长剪贴板装不下，优先用导出文件，别用复制。",
            summary = "共 $lineCount 行",
        )
        Column(modifier = Modifier.padding(horizontal = 16.dp).padding(bottom = 16.dp)) {
            Row {
                Button(
                    onClick = {
                        val full = LogStore.readAll(context)
                        lineCount = LogStore.readRecent(context).first
                        if (full.isBlank()) {
                            GlassToast.show("还没有日志：先去微信/支付宝里付一笔、或打开一张建行交易详情页", long = true, fallback = context)
                        } else {
                            val name = LogExport.newFileName()
                            val shareFile = LogExport.writeShareCopy(context, name, full)
                            if (shareFile == null) {
                                GlassToast.show("导出失败：日志文件写不出来", fallback = context)
                            } else {
                                val alsoInDownloads = LogExport.saveToDownloads(context, name, full)
                                val uri = FileProvider.getUriForFile(
                                    context,
                                    "${context.packageName}.fileprovider",
                                    shareFile,
                                )
                                val send = Intent(Intent.ACTION_SEND).apply {
                                    type = "text/plain"
                                    putExtra(Intent.EXTRA_STREAM, uri)
                                    putExtra(Intent.EXTRA_SUBJECT, name)
                                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                }
                                context.startActivity(Intent.createChooser(send, "导出诊断日志"))
                                if (alsoInDownloads) {
                                    GlassToast.show("已另存一份到「下载」目录", fallback = context)
                                }
                            }
                        }
                    },
                    modifier = Modifier.weight(1f),
                ) { Text(text = "导出日志文件") }
                Spacer(modifier = Modifier.width(10.dp))
                TextButton(
                    text = "清空",
                    onClick = {
                        LogStore.clear(context)
                        lineCount = 0
                        GlassToast.show("日志已清空", fallback = context)
                    },
                )
            }
            Spacer(modifier = Modifier.height(6.dp))
            TextButton(
                text = "复制最后 50 行",
                onClick = {
                    val (count, text) = LogStore.readLastLines(context, 50)
                    lineCount = count
                    if (text.isBlank()) {
                        GlassToast.show("还没有日志：先去微信/支付宝里付一笔、或打开一张建行交易详情页", long = true, fallback = context)
                    } else {
                        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE)
                            as? ClipboardManager
                        cm?.setPrimaryClip(ClipData.newPlainText("小星自动记账 日志", text))
                        val copied = text.split('\n').size
                        GlassToast.show("已复制最后 $copied 行（共 $count 行）", fallback = context)
                    }
                },
            )
        }
    }
}
