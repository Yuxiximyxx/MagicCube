package io.github.yuxiximyxx.honortoolbox.xiaoxingauto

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
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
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
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.basic.TextField
import top.yukonga.miuix.kmp.extra.SuperSwitch
import top.yukonga.miuix.kmp.theme.MiuixTheme
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * 「小星自动记账」设置子页（v1.11.28 随 XiaoxingAuto 独立版
 * v1.0.8 合入魔方）：独立版设置页全量搬——总开关/微信/支付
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

    CompositionLocalProvider(LocalLpBottomInset provides bottomInset) {
        MiuixPage(
            title = "小星自动记账",
            onBack = onBack,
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
                Card(Modifier.padding(horizontal = 12.dp).fillMaxWidth()) {
                    Text(
                        "识别微信/支付宝的付款通知与账单详情页，弹确认窗选好分类账户后，经小星记账官方 URL Scheme 入账（不往小星里写任何数据）。" +
                            "v1.11.39 起会只读同步小星记账的账户清单到本页（打开小星一次即同步，读不到就用手动清单）。" +
                            "装好本版后请停用独立版 XiaoxingAuto，避免双重 hook；独立版的账户、分类与商户记忆会在首次打开本页时尝试自动导入一次（独立版还装着才读得到）。",
                        modifier = Modifier.padding(16.dp),
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                        style = MiuixTheme.textStyles.body2,
                    )
                }
            }

            item { SectionTitle("识别开关") }
            item {
                Card(Modifier.padding(horizontal = 12.dp).fillMaxWidth()) {
                    Column {
                        SuperSwitch(
                            title = "自动记账总开关",
                            summary = "关掉后微信/支付宝的支付通知与账单页都不再识别（首页模块计数看它）",
                            checked = config.enabled,
                            onCheckedChange = { persist(config.copy(enabled = it)) },
                        )
                        SuperSwitch(
                            title = "微信支付",
                            summary = "识别微信里的付款/收款成功通知",
                            checked = config.wechatEnabled,
                            onCheckedChange = { persist(config.copy(wechatEnabled = it)) },
                        )
                        SuperSwitch(
                            title = "支付宝",
                            summary = "识别支付宝里的付款/收款成功通知",
                            checked = config.alipayEnabled,
                            onCheckedChange = { persist(config.copy(alipayEnabled = it)) },
                        )
                        SuperSwitch(
                            title = "账单页识别",
                            summary = "打开微信/支付宝的账单详情页会自动弹出记账窗（补记旧账单用这个）；与上面的通知识别共用微信/支付宝分开关",
                            checked = config.billPageEnabled,
                            onCheckedChange = { persist(config.copy(billPageEnabled = it)) },
                        )
                        Text(
                            text = "主动触发：在微信/支付宝账单页下拉控制中心，点「账单识别」磁贴可立即识别当前页；" +
                                "磁贴要先在控制中心编辑界面里把「账单识别」加进去才看得见。",
                            fontSize = 13.sp,
                            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
                        )
                    }
                }
            }

            item { SectionTitle("账户清单") }
            item {
                Card(Modifier.padding(horizontal = 12.dp).fillMaxWidth()) {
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
                Card(Modifier.padding(horizontal = 12.dp).fillMaxWidth()) {
                    SelfCheckContent(config)
                }
            }

            item { SectionTitle("通知权限") }
            item {
                Card(Modifier.padding(horizontal = 12.dp).fillMaxWidth()) {
                    NotificationPermissionContent()
                }
            }

            item { SectionTitle("诊断日志") }
            item {
                Card(Modifier.padding(horizontal = 12.dp).fillMaxWidth()) {
                    DiagLogContent()
                }
            }

            item { SectionTitle("使用说明") }
            item {
                Card(Modifier.padding(horizontal = 12.dp).fillMaxWidth()) {
                    Text(
                        text = "1. 在 LSPosed 里给魔方勾选作用域「微信」「支付宝」和「小星记账」（小星记账是 v1.11.39 新增，只为只读同步它的账户清单），然后强停一次这三个应用（或用本页右上角按钮重启作用域）；\n" +
                            "2. 在小星记账「设置 → 扩展功能」里开启 URL Scheme（入账走小星官方接口，不开记不进去）；\n" +
                            "3. 分类已按小星默认分类预置；账户优先用打开小星后自动同步回来的清单，同步不到时靠本页手动清单对齐。账户名和分类名要与小星里一模一样——小类和账户名必须在小星里已存在，对不上小星会拒绝入账，不符的在本页改；\n" +
                            "4. 付款后会弹确认窗（直接浮在微信/支付宝页面上，宿主在后台时才跳模块页面），选好分类账户点「记账」才入账，不会自动静默记；记完会有一条「已记账」通知（开了实况通知时按实况形式发出，短时展示后收进通知栏；没看到通知就看本页「通知权限」一栏的状态）；\n" +
                            "5. 除了付款当时的通知，打开微信/支付宝的账单详情页也会弹记账窗（账单页识别），可以补记以前漏掉的账，入账时间用账单上的交易时间；\n" +
                            "6. 防重复：通知里同一笔 2 分钟内只弹一次；同一笔账单记过后 24 小时内不再弹，弹窗取消后 1 小时内不再弹；退款和红包不自动记；\n" +
                            "7. 主动识别：账单页停留太久或自动识别没赶上时，下拉控制中心点「账单识别」磁贴可立即对当前页识别一次（磁贴需先在控制中心编辑界面里添加；与自动识别共用防重复，同一笔不会弹两次）。\n" +
                            "注：入账只走小星官方 xxjz://api/create 接口、不往小星里写任何东西；对小星的 hook 只有只读账户同步一件事，读不到就静默回退手动清单。小星没有回执，「已记账」通知表示入账请求已发出，最终以小星里的账目为准。",
                        modifier = Modifier.padding(16.dp),
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                        style = MiuixTheme.textStyles.body2,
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
    Card(Modifier.padding(horizontal = 12.dp).padding(top = 12.dp).fillMaxWidth()) {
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
        }
        persist(c)
    }

    Column(modifier = Modifier.padding(vertical = 4.dp)) {
        // 同步状态行（v1.11.39）：读 Config 的同步三字段
        Text(
            text = when {
                config.syncCount > 0 && config.syncMillis > 0 ->
                    "账户同步：已同步 ${config.syncCount} 个账户 · " +
                        SimpleDateFormat("MM-dd HH:mm", Locale.US).format(Date(config.syncMillis)) +
                        "。打开小星记账后自动刷新；标「小星同步」的分组以小星为准、不可改。"
                config.syncStage.isNotEmpty() ->
                    "账户同步：未成功（卡在「${config.syncStage}」环节），先用下面的手动清单；" +
                        "卡点详情看诊断日志的 [sync] 行。"
                else ->
                    "账户同步：打开小星记账后，会自动把它的账户清单同步到这里。"
            },
            fontSize = 13.sp,
            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
        )
        Text(
            text = "说明：同步读不到小星内部数据时，账户只能靠下面的种子与手动清单对齐；" +
                "账户名必须与小星里一模一样，对不上小星会拒绝入账。",
            fontSize = 12.sp,
            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 2.dp),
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
                        Toast.makeText(context, "至少保留一个账户", Toast.LENGTH_SHORT).show()
                    } else {
                        replaceGroups(
                            config.accountGroups.toMutableList().also { it.removeAt(gi) },
                        )
                    }
                },
            )
        }

        // 新增分组（手动组）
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
            Button(onClick = {
                val name = newGroupName.trim()
                if (name.isNotEmpty() &&
                    config.accountGroups.none { it.name == name }
                ) {
                    replaceGroups(config.accountGroups + AccountGroup(name, emptyList()))
                    newGroupName = ""
                }
            }) { Text(text = "加分组") }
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
    }
}

/**
 * 单个账户分组的编辑块（v1.11.39）：组标题行 + 组内账户行。
 * 同步组（[AccountGroup.synced]）整组只读——内容以小星为准，
 * 下次同步整组替换；手动组可改组名、删组、组内增删账户。
 * 账户名全局唯一（确认窗与默认账户都按名字指认），添加时
 * 跨组查重。
 */
@Composable
private fun AccountGroupEditor(
    group: AccountGroup,
    config: Config,
    onReplaceGroup: (AccountGroup) -> Unit,
    onRemoveGroup: () -> Unit,
) {
    val context = LocalContext.current
    var renaming by remember { mutableStateOf(false) }
    var renameText by remember { mutableStateOf(group.name) }
    var newAccount by remember { mutableStateOf("") }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 8.dp),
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
        } else {
            TextButton(
                text = if (renaming) "收起" else "改名",
                onClick = {
                    renameText = group.name
                    renaming = !renaming
                },
            )
            TextButton(text = "删组", onClick = onRemoveGroup)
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
            Button(onClick = {
                val name = renameText.trim()
                if (name.isNotEmpty() &&
                    (name == group.name || config.accountGroups.none { it.name == name })
                ) {
                    onReplaceGroup(group.copy(name = name))
                    renaming = false
                }
            }) { Text(text = "保存") }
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
                if (tags.isNotEmpty()) {
                    Text(
                        text = tags.joinToString(" · "),
                        fontSize = 12.sp,
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                    )
                }
            }
            if (!group.synced) {
                TextButton(
                    text = "删除",
                    onClick = {
                        if (config.accounts.size <= 1) {
                            Toast.makeText(context, "至少保留一个账户", Toast.LENGTH_SHORT).show()
                        } else {
                            onReplaceGroup(
                                group.copy(accounts = group.accounts - acc),
                            )
                        }
                    },
                )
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
            Button(onClick = {
                val name = newAccount.trim()
                if (name.isNotEmpty() && name !in config.accounts) {
                    onReplaceGroup(group.copy(accounts = group.accounts + name))
                    newAccount = ""
                }
            }) { Text(text = "添加") }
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
                    Toast.makeText(
                        context, "已恢复小星默认分类（商户记忆未动）", Toast.LENGTH_SHORT,
                    ).show()
                } else {
                    restoreArmed = true
                }
            },
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
        )
        Text(
            text = "默认已按小星记账的默认分类树预置。分类名（尤其小类）必须与小星里一模一样、" +
                "小类必须在小星里已存在，对不上小星会拒绝入账；与你的小星不符的在这里增删改。" +
                "「恢复小星默认分类」只重置这两份清单，商户记忆不动。",
            fontSize = 12.sp,
            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp),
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
    Column(modifier = Modifier.padding(16.dp)) {
        Text(
            text = "用清单里的第一个分类和第一个账户拉起一笔 0.01 元的测试账。先确认已在小星「设置 → 扩展功能」开启 URL Scheme；自检后去小星里找到这笔备注为【自检】的账，确认无误后删掉它。",
            fontSize = 14.sp,
            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
        )
        Spacer(modifier = Modifier.height(10.dp))
        Button(
            onClick = {
                val pair = config.categories.firstOrNull()
                val account = config.accounts.firstOrNull()
                if (pair == null || account == null) {
                    Toast.makeText(context, "先添加至少一个分类和一个账户再自检", Toast.LENGTH_LONG).show()
                    return@Button
                }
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
                try {
                    context.startActivity(Intent(Intent.ACTION_VIEW, uri))
                    Toast.makeText(context, "已发出自检请求，去小星里确认这笔 0.01 元账是否存在", Toast.LENGTH_LONG).show()
                } catch (t: Throwable) {
                    Toast.makeText(
                        context,
                        "拉起失败：未装小星记账，或小星的 URL Scheme 开关没开",
                        Toast.LENGTH_LONG,
                    ).show()
                }
            },
            modifier = Modifier.fillMaxWidth(),
        ) { Text(text = "发起 0.01 元自检") }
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

    Column(modifier = Modifier.padding(16.dp)) {
        Text(
            text = "记录识别命中/未命中的页面类名与原文摘录（共 $lineCount 行）。" +
                "哪个页面没弹、或金额商户抠错了，导出日志文件发给开发者对着修规则；" +
                "日志太长剪贴板装不下，优先用导出文件，别用复制。",
            fontSize = 14.sp,
            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
        )
        Spacer(modifier = Modifier.height(10.dp))
        Row {
            Button(
                onClick = {
                    val full = LogStore.readAll(context)
                    lineCount = LogStore.readRecent(context).first
                    if (full.isBlank()) {
                        Toast.makeText(context, "还没有日志：先去微信/支付宝里付一笔或打开一张账单页", Toast.LENGTH_LONG).show()
                    } else {
                        val name = LogExport.newFileName()
                        val shareFile = LogExport.writeShareCopy(context, name, full)
                        if (shareFile == null) {
                            Toast.makeText(context, "导出失败：日志文件写不出来", Toast.LENGTH_SHORT).show()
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
                                Toast.makeText(context, "已另存一份到「下载」目录", Toast.LENGTH_SHORT).show()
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
                    Toast.makeText(context, "日志已清空", Toast.LENGTH_SHORT).show()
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
                    Toast.makeText(context, "还没有日志：先去微信/支付宝里付一笔或打开一张账单页", Toast.LENGTH_LONG).show()
                } else {
                    val cm = context.getSystemService(Context.CLIPBOARD_SERVICE)
                        as? ClipboardManager
                    cm?.setPrimaryClip(ClipData.newPlainText("小星自动记账 日志", text))
                    val copied = text.split('\n').size
                    Toast.makeText(context, "已复制最后 $copied 行（共 $count 行）", Toast.LENGTH_SHORT).show()
                }
            },
        )
    }
}
