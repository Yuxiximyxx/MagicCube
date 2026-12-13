package io.github.yuxiximyxx.honortoolbox.navwake

import androidx.compose.ui.Alignment

import androidx.compose.foundation.lazy.rememberLazyListState

import androidx.compose.foundation.layout.Box

import io.github.yuxiximyxx.honortoolbox.LazyCapsuleRow

import io.github.yuxiximyxx.honortoolbox.GlassToast

import io.github.yuxiximyxx.honortoolbox.HelpRow

import io.github.yuxiximyxx.honortoolbox.HelpSwitchRow

import io.github.yuxiximyxx.honortoolbox.BlurTopBarScaffold
import io.github.yuxiximyxx.honortoolbox.TopBarActions
import io.github.yuxiximyxx.honortoolbox.TopBarBackButton
import io.github.yuxiximyxx.honortoolbox.statusBarTopInset

import io.github.yuxiximyxx.honortoolbox.SectionTitle

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import io.github.yuxiximyxx.honortoolbox.RestartScopeAction
import io.github.yuxiximyxx.honortoolbox.navwake.config.AppTargets
import io.github.yuxiximyxx.honortoolbox.navwake.config.NavConfig
import io.github.yuxiximyxx.honortoolbox.navwake.config.Packages
import top.yukonga.miuix.kmp.basic.BasicComponent
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.Checkbox
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.IconButton
import top.yukonga.miuix.kmp.basic.Scaffold
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.basic.TopAppBar
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.extended.Back
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.utils.overScrollVertical
import top.yukonga.miuix.kmp.utils.scrollEndHaptic

/**
 * 「手势与唤醒 → 长按导航条唤醒」设置页（魔方统一 MIUIX 呈现）。
 *
 * 设置项与原 NavWake 设置页逐项一致（功能/默认值/落盘语义不变）：
 * 启用重定向（默认开）、单击导航条返回（默认关）、可唤起的应用（多选）、
 * 默认目标（点选/清除）、拦截说明、诊断（探针模式/作用域/日志路径/复制）。
 * 写入路径与原版同构：本地镜像 prefs + 同步落盘 navwake.txt（原版是远程 prefs）。
 *
 * v1.1.0：原独立 Activity 已并入魔方单 Activity 宿主，本页
 * 是「系统」页内的子页（[NavWakeScreen]，选应用页仍是
 * 页内子页）；原 onCreate 里的 NavConfig.bind(镜像偏好) +
 * onChanged 落盘回调已迁移到宿主 MainActivity.onCreate，
 * 宿主启动时即绑定、与逐页打开等价。主题由宿主统一提供。
 */
@Composable
internal fun NavWakeScreen(onBack: () -> Unit, bottomInset: Dp = 0.dp) {
    val context = LocalContext.current
        var rev by remember { mutableStateOf(0) }
        var picking by remember { mutableStateOf(false) }
        if (picking) {
            AppPickerScreen(
                onDone = { picking = false; rev++ },
                bottomInset = bottomInset,
            )
            return
        }
        BlurTopBarScaffold(
            topBar = {
                TopAppBar(
                    title = "长按导航条唤醒",
                    // 顶栏渐进模糊（规范 9.8）：栏体透明，内容
                    // 滚到其下由模糊带处理；返回钮仍是独立
                    // 玻璃圆钮（v1.11.31 不变）。
                    color = Color.Transparent,
                    // 距边（规范 11.5）：返回钮/动作区自带 16dp
                    // （miuix 0.8.8 槽位无内置距边，见 GlassUi
                    // TopBarBackButton 注释）。
                    navigationIcon = {
                        TopBarBackButton(onClick = onBack)
                    },
                    actions = {
                        TopBarActions {
                            RestartScopeAction(
                                hosts = listOf("com.android.systemui", "com.hihonor.systemui"),
                                label = "系统界面",
                            )
                        }
                    }
                )
            },
            initialTopBarHeight = statusBarTopInset() + 104.dp,
        ) { topPadding ->
            @Suppress("UNUSED_EXPRESSION") rev // 读一次以便状态变更后重组
            val configured = AppTargets.all(context)
            val installed = AppTargets.installed(context)
            val currentDefault = NavConfig.defaultTarget()
            val listState = rememberLazyListState()
            val shift = if (NavWakeStore.lastSyncOk == false) 1 else 0
            Box(Modifier.fillMaxSize()) {
            LazyColumn(
                state = listState,
                modifier = Modifier
                    .fillMaxSize()
                    .overScrollVertical()
                    .scrollEndHaptic(),
                contentPadding = PaddingValues(
                    top = topPadding,
                    bottom = 24.dp + bottomInset + 48.dp,
                ),
            ) {
                item {
                    SectionTitle(text = "长按重定向")
                    Card(modifier = Modifier.padding(horizontal = 16.dp)) {
                        Column {
                            HelpSwitchRow(
                                title = "启用重定向",
                                help = "长按导航条改为唤起自选应用。关闭后完全恢复原 YOYO 行为，可随时打开。" +
                                    "改完这个开关，要回魔方首页，在「重启作用域」里点「重启系统界面」才会生效。",
                                checked = NavConfig.enabled(),
                                onCheckedChange = { v ->
                                    NavConfig.setEnabled(v); rev++
                                },
                            )
                        }
                    }
                }
                if (NavWakeStore.lastSyncOk == false) {
                    item {
                        // 紧贴上方「长按重定向」卡出现时补 top=12 间隙防贴脸（v1.11.29，布局规范 §3）
                        Card(modifier = Modifier.padding(horizontal = 16.dp).padding(top = 12.dp)) {
                            BasicComponent(
                                summary = "配置同步落盘失败：开关与目标是靠落盘文件传给系统界面进程的，" +
                                    "这次没写成功，请再操作一次（v1.6.2 起明示，原先是静默失败）"
                            )
                        }
                    }
                }
                item {
                    SectionTitle(text = "单击返回")
                    Card(modifier = Modifier.padding(horizontal = 16.dp)) {
                        Column {
                            HelpSwitchRow(
                                title = "单击导航条返回",
                                help = "点一下底部导航条小白条 = 返回一次。" +
                                    "和长按唤醒、上滑回桌面/多任务互不影响；改完立即生效，默认关。",
                                checked = NavConfig.tapBackEnabled(),
                                onCheckedChange = { v ->
                                    NavConfig.setTapBackEnabled(v); rev++
                                },
                            )
                        }
                    }
                }
                item {
                    SectionTitle(text = "可唤起的应用")
                    Card(modifier = Modifier.padding(horizontal = 16.dp)) {
                        Column {
                            BasicComponent(
                                summary = if (configured.isEmpty()) {
                                    "还没选应用"
                                } else {
                                    "已选 ${configured.size} 个：" +
                                        configured.joinToString("、") { it.displayName } +
                                        if (configured.size > installed.size) "（其中部分未安装）" else ""
                                }
                            )
                            HelpRow(
                                title = "选择应用",
                                help = "勾选允许被长按唤起的应用",
                                onClick = { picking = true },
                            ) {
                                Text(text = "›", color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
                            }
                        }
                    }
                }
                item {
                    SectionTitle(text = "默认目标")
                    Card(modifier = Modifier.padding(horizontal = 16.dp)) {
                        Column {
                            BasicComponent(
                                summary = if (currentDefault.isEmpty()) {
                                    "当前：每次长按都弹选择框"
                                } else {
                                    "当前：直接打开 ${AppTargets.labelOf(context, currentDefault)}"
                                }
                            )
                            installed.forEach { target ->
                                val isDefault = target.pkg == currentDefault
                                BasicComponent(
                                    title = target.displayName,
                                    summary = if (isDefault) "当前默认" else "点按设为默认",
                                    onClick = {
                                        NavConfig.setDefaultTarget(target.pkg); rev++
                                    }
                                )
                            }
                            BasicComponent(
                                title = "清除默认（回到每次都弹框）",
                                enabled = currentDefault.isNotEmpty(),
                                onClick = {
                                    NavConfig.clearDefaultTarget(); rev++
                                }
                            )
                        }
                    }
                }
                item {
                    SectionTitle(text = "拦截的是什么")
                    Card(modifier = Modifier.padding(horizontal = 16.dp)) {
                        HelpRow(
                            title = "拦截的是什么",
                            help = "真机实测：长按导航条时，SystemUI 会调 com.hihonor.magicvoice 的 " +
                                "StartAssistantService 拉起 YOYO 的悬浮窗。本功能只在 SystemUI 进程里拦这一条调用，" +
                                "命中后改为打开你选的应用。任何异常（目标被卸载、选择框起不来、hook 失败）都会放行原行为，" +
                                "长按绝不会变成死键。锁屏状态下不拦截。",
                        )
                    }
                }
                item {
                    SectionTitle(text = "诊断")
                    Card(modifier = Modifier.padding(horizontal = 16.dp)) {
                        Column {
                            HelpSwitchRow(
                                title = "探针模式",
                                help = "阶段 0 日志，平时不用开",
                                checked = NavConfig.probeMode(),
                                onCheckedChange = { v ->
                                    NavConfig.setProbeMode(v); rev++
                                },
                            )
                            BasicComponent(
                                title = "作用域",
                                summary = Packages.ALL.joinToString("\n")
                            )
                            HelpRow(
                                title = "日志",
                                help = "日志：Download/HonorToolbox/navwake.log" +
                                    "（v1.6.2 起 hook 安装与每次拦截判定都落这份文件）；" +
                                    "另有 LSPosed 日志 /data/adb/lspd/log/modules_*.log",
                            )
                            BasicComponent(
                                title = "复制日志路径",
                                onClick = {
                                    val clipboard =
                                        context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                                    clipboard.setPrimaryClip(
                                        ClipData.newPlainText("log path", "/data/adb/lspd/log/")
                                    )
                                    GlassToast.show("已复制", fallback = context)
                                }
                            )
                        }
                    }
                }
            }
            LazyCapsuleRow(
                listState = listState,
                anchors = listOf(
                    "长按重定向" to 0,
                    "单击返回" to 1 + shift,
                    "可唤起的应用" to 2 + shift,
                    "默认目标" to 3 + shift,
                    "拦截说明" to 4 + shift,
                    "诊断" to 5 + shift,
                ),
                bottomInset = bottomInset,
                modifier = Modifier.align(Alignment.BottomCenter),
            )
            }
        }
    }

    @Composable
    private fun AppPickerScreen(onDone: () -> Unit, bottomInset: Dp = 0.dp) {
        val context = LocalContext.current
        val apps = remember { AppTargets.launchableApps(context, context.packageName) }
        var checked by remember {
            mutableStateOf(AppTargets.selectedPackages().toSet())
        }
        // v1.6.2：保存动作移到顶栏右上角，底部固定区整个取消、
        // 列表占满整页（v1.6.1 的底部固定按钮区要在页脚留出一
        // 大条黑边，小乐点名难看）。保存逻辑与原按钮完全一致：
        // 保持列表展示顺序（按应用名排序后的顺序）落盘。
        fun save() {
            val ordered = apps.filter { it.pkg in checked }.map { it.pkg }
            AppTargets.saveSelectedPackages(context, ordered)
            onDone()
        }
        BlurTopBarScaffold(
            topBar = {
                TopAppBar(
                    title = "选择可唤起的应用",
                    color = Color.Transparent,
                    // 距边同主页口径（规范 11.5）：两侧自带 16dp。
                    navigationIcon = {
                        TopBarBackButton(onClick = onDone)
                    },
                    actions = {
                        TopBarActions {
                            TextButton(
                                text = "保存",
                                onClick = { save() },
                                colors = ButtonDefaults.textButtonColorsPrimary(),
                            )
                        }
                    }
                )
            },
            initialTopBarHeight = statusBarTopInset() + 104.dp,
        ) { topPadding ->
            LazyColumn(
                modifier = Modifier
                    .fillMaxSize()
                    .overScrollVertical()
                    .scrollEndHaptic(),
                // 只留滚动到底时的防遮挡余量（与其它页同口径），
                // 不再有为固定按钮留的整条底区。
                contentPadding = PaddingValues(top = topPadding, bottom = 24.dp + bottomInset),
            ) {
                items(apps) { app ->
                    val isChecked = app.pkg in checked
                    BasicComponent(
                        title = app.label,
                        summary = app.pkg,
                        endActions = {
                            Checkbox(
                                checked = isChecked,
                                onCheckedChange = { v ->
                                    checked = if (v) checked + app.pkg else checked - app.pkg
                                }
                            )
                        },
                        onClick = {
                            checked = if (isChecked) checked - app.pkg else checked + app.pkg
                        }
                    )
                }
            }
        }
    }
