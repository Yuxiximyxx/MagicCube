package io.github.yuxiximyxx.honortoolbox

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.net.Uri
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.kyant.backdrop.backdrops.rememberLayerBackdrop
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import top.yukonga.miuix.kmp.basic.Button
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme
import java.net.HttpURLConnection
import java.net.URL

/**
 * 关于页：版本与来源致谢。魔方由小乐自己的几个单功能
 * 模块合并而来，来源模块名只在这里出现。
 *
 * v1.1.0：原独立 Activity 已并入魔方单 Activity 宿主，本页
 * 是从首页底部入口进的栏外页（不进底栏），内容不变。
 *
 * v1.11.22：版本卡下方加一行可点的「GitHub 仓库」条目，
 * 点击用浏览器打开魔方仓库，其余内容不动。
 *
 * v1.11.23：「来源」名单逐条改成独立行，有仓库的条目可点，
 * 点击用浏览器打开对应仓库；LockPanel 原项目无公开仓库
 * （见 NOTICE），保持不可点并在行内注明。
 *
 * v1.11.39：按 Marea 关于页范式重做结构——头部 = 玻璃面板
 * 托应用图标 + 应用名 + 版本号 + 「检查更新」主按钮（只查
 * 自仓 Releases、直连 api.github.com，有新版就开 Release
 * 页，不接第三方镜像、不在应用内下载）；其后是「简介」卡、
 * 「项目」卡（项目地址 → 魔方仓库）、原「来源」卡，页脚
 * 一行简介 + 版权行。不带任何他人项目的交流群/频道。
 * 本页在主 Activity 里是栏外页、宿主没给它下发采样层，
 * 故自带一层底色采样（[GlassBackdropHost]，跟随全应用
 * 玻璃开关），玻璃关时头部面板回退实色。
 */
/**
 * 来源名单一行（v1.11.23）：[url] 非空时整行可点，用浏览器
 * 打开对应仓库；为空（如 LockPanel 无公开仓库）只展示。
 */
@Composable
private fun SourceRow(
    context: android.content.Context,
    name: String,
    desc: String,
    url: String?,
) {
    val rowModifier = if (url != null) {
        Modifier
            .fillMaxWidth()
            .clickable {
                try {
                    context.startActivity(
                        Intent(Intent.ACTION_VIEW, Uri.parse(url))
                            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                    )
                } catch (t: Throwable) {
                    // 无可用浏览器时静默，不影响本页其余内容
                }
            }
    } else {
        Modifier.fillMaxWidth()
    }
    Column(
        modifier = rowModifier.padding(horizontal = 16.dp, vertical = 8.dp),
    ) {
        Text(name, fontSize = 14.sp)
        Text(
            desc,
            fontSize = 13.sp,
            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
            modifier = Modifier.padding(top = 2.dp),
        )
    }
}

@Composable
internal fun AboutScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val glass = remember { AppSettings.glassBar(context) }
    val headerBackdrop = rememberLayerBackdrop()
    GlassBackdropHost(
        backdrop = if (glass) headerBackdrop else null,
        background = MiuixTheme.colorScheme.surface,
    ) {
        // 玻璃 Toast 挂在本页宿主层（v1.13.0）：关于页是栏
        // 外页、宿主的 GlassToastHost 此时已卸载，这里自挂
        // 一份。采样口径：采本页自带的底色采样层
        // headerBackdrop——源里只有一层不透明 surface、
        // Toast 本身不在录制子树内，不违反采样红线；代价
        // 是折射背后是平底色（与头部玻璃面板同口径），玻
        // 璃关时传 null 回退实色。
        Box(modifier = Modifier.fillMaxSize()) {
        SubpageScaffold(
            title = "关于",
            onBack = onBack,
        ) { topPadding ->
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(top = topPadding),
            ) {
                AboutHeader(context)
                Column(
                    modifier = Modifier
                        .padding(horizontal = 16.dp)
                        .padding(bottom = 24.dp),
                ) {
                    SectionTitle(
                        text = "简介",
                        insideMargin = PaddingValues(start = 4.dp, top = 4.dp),
                    )
                    Card(modifier = Modifier.fillMaxWidth()) {
                        Text(
                            "为荣耀 MagicOS 做的功能合集，设置按使用场景分组，功能之间互不影响、可以单独开关。",
                            fontSize = 13.sp,
                            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                        )
                    }
                    SectionTitle(
                        text = "项目",
                        insideMargin = PaddingValues(start = 4.dp, top = 16.dp),
                    )
                    Card(modifier = Modifier.fillMaxWidth()) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    try {
                                        context.startActivity(
                                            Intent(
                                                Intent.ACTION_VIEW,
                                                Uri.parse("https://github.com/Yuxiximyxx/MagicCube"),
                                            ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                                        )
                                    } catch (t: Throwable) {
                                        // 无可用浏览器时静默，不影响本页其余内容
                                    }
                                }
                                .padding(horizontal = 16.dp, vertical = 12.dp),
                        ) {
                            Text("项目地址", fontSize = 16.sp)
                            Text(
                                "https://github.com/Yuxiximyxx/MagicCube",
                                fontSize = 12.sp,
                                color = MiuixTheme.colorScheme.primary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.padding(top = 4.dp),
                            )
                        }
                    }
                    SectionTitle(
                    text = "来源",
                    insideMargin = PaddingValues(start = 4.dp, top = 16.dp),
                )
                Card(modifier = Modifier.fillMaxWidth()) {
                    Column(modifier = Modifier.padding(vertical = 4.dp)) {
                        Text(
                            "本应用由以下模块合并而来（原仓库保持不变），点条目可打开对应仓库：",
                            fontSize = 13.sp,
                            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                        )
                        SourceRow(
                            context, "HonorShadeClock", "通知中心主题",
                            "https://github.com/Yuxiximyxx/HonorShadeClock",
                        )
                        SourceRow(
                            context, "QuickGesture", "快服务手势改向",
                            "https://github.com/Yuxiximyxx/QuickGesture",
                        )
                        SourceRow(
                            context, "NavWake", "长按导航条唤醒",
                            "https://github.com/Yuxiximyxx/NavWake",
                        )
                        SourceRow(
                            context, "NightIcon", "图标日夜切换",
                            "https://github.com/Yuxiximyxx/NightIcon",
                        )
                        SourceRow(
                            context, "LibraryPlus", "资源库增强",
                            "https://github.com/Yuxiximyxx/LibraryPlus",
                        )
                        SourceRow(
                            context, "MagicPods", "OPPO Enco Free4 设备中心",
                            "https://github.com/Yuxiximyxx/MagicPods",
                        )
                        SourceRow(
                            context, "MagicXM4", "索尼 WH-1000XM4 设备中心",
                            "https://github.com/Yuxiximyxx/MagicXM4",
                        )
                        SourceRow(
                            context, "PalmPurify", "掌盟净化",
                            "https://github.com/Yuxiximyxx/PalmPurify",
                        )
                        SourceRow(
                            context, "BetterHeybox", "小黑盒增强",
                            "https://github.com/Mrmiaomrzh/BetterHeybox",
                        )
                        SourceRow(
                            context, "ShuqiPure", "书旗净化",
                            "https://github.com/Yuxiximyxx/ShuqiPure",
                        )
                        SourceRow(
                            context, "QQPure", "QQ阅读净化",
                            "https://github.com/Yuxiximyxx/QQPure",
                        )
                        SourceRow(
                            context, "XiaoxingAuto", "小星自动记账（思路参考 Ankio 自动记账）",
                            "https://github.com/Yuxiximyxx/XiaoxingAuto",
                        )
                        SourceRow(
                            context, "MOS液态输入",
                            "输入法玻璃（作者 熠寻，Apache-2.0）",
                            "https://github.com/superboyyy/mos-input-glass",
                        )
                        SourceRow(
                            context, "LockPanel",
                            "锁屏快捷面板（作者 chaosz，由 APK 反编译移植；原项目无公开仓库）",
                            null,
                        )
                        SourceRow(
                            context, "KeyFill",
                            "内联填充（作者 木瓜_，Apache-2.0）",
                            "https://github.com/zrmugua/keyfill",
                        )
                        SourceRow(
                            context, "HonorLockIsland", "锁屏岛",
                            "https://github.com/Yuxiximyxx/HonorLockIsland",
                        )
                        SourceRow(
                            context, "HonorSplit9010", "90:10 分屏",
                            "https://github.com/Yuxiximyxx/HonorSplit9010",
                        )
                        SourceRow(
                            context, "HonorAliveRaster", "光栅壁纸 · Alive 壁纸",
                            "https://github.com/Yuxiximyxx/HonorAliveRaster",
                        )
                        SourceRow(
                            context, "WeTypeInline",
                            "内联填充 · 渲染服务层（自有模块）",
                            "https://github.com/Yuxiximyxx/WeTypeInline",
                        )
                    }
                }
                    Spacer(Modifier.height(18.dp))
                    Column(
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Text(
                            text = "魔方 MagicCube · 为荣耀 MagicOS 做的功能合集",
                            fontSize = 12.sp,
                            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                            textAlign = TextAlign.Center,
                        )
                        Spacer(Modifier.height(6.dp))
                        Text(
                            text = "Copyright © 2026 Yuxiximyxx. All rights reserved.",
                            fontSize = 11.sp,
                            color = MiuixTheme.colorScheme.onSurfaceVariantSummary.copy(alpha = 0.8f),
                            textAlign = TextAlign.Center,
                        )
                    }
                }
            }
        }
        GlassToastHost(
            backdrop = if (glass) headerBackdrop else null,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(
                    bottom = WindowInsets.navigationBars
                        .asPaddingValues()
                        .calculateBottomPadding() + 16.dp,
                ),
        )
        }
    }
}

/**
 * 关于页头部（v1.11.39，Marea 关于页范式）：玻璃面板托应用
 * 图标（面板采样本页自带的底色层，玻璃关时回退实色）+
 * 应用名 + 版本号 + 「检查更新」主按钮。检查更新只查自仓
 * Releases（直连 api.github.com，不走任何镜像）：有新版
 * Toast 提示并打开对应 Release 页，没有就提示已是最新，
 * 失败提示稍后再试；不在应用内下载安装。
 */
@Composable
private fun AboutHeader(context: Context) {
    val backdrop = LocalPageBackdrop.current
    val scope = rememberCoroutineScope()
    var checking by remember { mutableStateOf(false) }
    val iconBitmap = remember(context) { appIconBitmap(context) }
    val iconShape = RoundedCornerShape(26.dp)
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 36.dp, bottom = 22.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            modifier = Modifier
                .size(92.dp)
                .then(
                    if (backdrop != null) {
                        Modifier
                            .liquidGlass(backdrop, iconShape, liquidGlassTint())
                            .clip(iconShape)
                    } else {
                        Modifier.background(
                            MiuixTheme.colorScheme.surfaceContainerHigh,
                            iconShape,
                        )
                    },
                ),
            contentAlignment = Alignment.Center,
        ) {
            if (iconBitmap != null) {
                Image(
                    bitmap = iconBitmap,
                    contentDescription = null,
                    modifier = Modifier.size(58.dp),
                )
            }
        }
        Spacer(Modifier.height(18.dp))
        Text(
            text = "魔方 MagicCube",
            fontSize = 30.sp,
            fontWeight = FontWeight.Bold,
            color = MiuixTheme.colorScheme.onSurface,
        )
        Spacer(Modifier.height(6.dp))
        Text(
            text = "版本 ${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})",
            fontSize = 13.sp,
            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
        )
        Spacer(Modifier.height(16.dp))
        Button(
            onClick = {
                if (checking) return@Button
                checking = true
                scope.launch {
                    val latest = withContext(Dispatchers.IO) { fetchLatestRelease() }
                    checking = false
                    when {
                        latest == null ->
                            GlassToast.show("检查失败，请稍后再试", fallback = context)
                        !isNewerVersion(latest.first, BuildConfig.VERSION_NAME) ->
                            GlassToast.show(
                                "已是最新版本 ${BuildConfig.VERSION_NAME}",
                                fallback = context,
                            )
                        else -> {
                            GlassToast.show(
                                "发现新版本 ${latest.first}，打开 Release 页",
                                long = true,
                                fallback = context,
                            )
                            try {
                                context.startActivity(
                                    Intent(Intent.ACTION_VIEW, Uri.parse(latest.second))
                                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                                )
                            } catch (t: Throwable) {
                                // 无可用浏览器时静默，提示已经给过
                            }
                        }
                    }
                }
            },
            colors = ButtonDefaults.buttonColorsPrimary(),
            modifier = Modifier.width(200.dp),
        ) {
            Text(text = if (checking) "检查中…" else "检查更新")
        }
    }
}

/** 应用图标位图（自适应图标经 PackageManager 取回后画到画布上）。 */
private fun appIconBitmap(context: Context): androidx.compose.ui.graphics.ImageBitmap? =
    runCatching {
        val drawable = context.packageManager.getApplicationIcon(context.packageName)
        val w = drawable.intrinsicWidth.takeIf { it > 0 } ?: 216
        val h = drawable.intrinsicHeight.takeIf { it > 0 } ?: 216
        val bitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        drawable.setBounds(0, 0, w, h)
        drawable.draw(canvas)
        bitmap.asImageBitmap()
    }.getOrNull()

/**
 * 查自仓最新 Release：返回（版本号, Release 页地址），失败
 * 返回 null。只直连 api.github.com 的 releases/latest（最
 * 新正式版），不接第三方镜像。
 */
private fun fetchLatestRelease(): Pair<String, String>? = runCatching {
    val connection = (URL(
        "https://api.github.com/repos/Yuxiximyxx/MagicCube/releases/latest",
    ).openConnection() as HttpURLConnection).apply {
        connectTimeout = 8000
        readTimeout = 8000
        instanceFollowRedirects = true
        setRequestProperty("User-Agent", "MagicCube")
        setRequestProperty("Accept", "application/vnd.github+json")
    }
    try {
        if (connection.responseCode !in 200..299) return@runCatching null
        val o = JSONObject(connection.inputStream.bufferedReader().readText())
        val tag = o.optString("tag_name", "")
        if (tag.isBlank()) return@runCatching null
        val pageUrl = o.optString("html_url", "")
            .ifBlank { "https://github.com/Yuxiximyxx/MagicCube/releases" }
        tag.removePrefix("v") to pageUrl
    } finally {
        connection.disconnect()
    }
}.getOrNull()

/** 点分版本号比较：[latest] 比 [current] 新才返回 true。 */
private fun isNewerVersion(latest: String, current: String): Boolean {
    val l = latest.split('.').map { it.toIntOrNull() ?: 0 }
    val c = current.split('.').map { it.toIntOrNull() ?: 0 }
    for (i in 0 until maxOf(l.size, c.size)) {
        val lv = l.getOrElse(i) { 0 }
        val cv = c.getOrElse(i) { 0 }
        if (lv != cv) return lv > cv
    }
    return false
}
