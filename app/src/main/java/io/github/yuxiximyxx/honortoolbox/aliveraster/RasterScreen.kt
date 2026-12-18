package io.github.yuxiximyxx.honortoolbox.aliveraster

import android.graphics.Bitmap
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import top.yukonga.miuix.kmp.basic.Button
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.HorizontalDivider
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.Switch
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.extended.Add
import top.yukonga.miuix.kmp.theme.MiuixTheme
import io.github.yuxiximyxx.honortoolbox.BlurTopBarScaffold
import io.github.yuxiximyxx.honortoolbox.GlassActionButton
import io.github.yuxiximyxx.honortoolbox.GlassToast
import io.github.yuxiximyxx.honortoolbox.HelpIcon
import io.github.yuxiximyxx.honortoolbox.SectionTitle
import io.github.yuxiximyxx.honortoolbox.TopBarBackButton
import io.github.yuxiximyxx.honortoolbox.statusBarTopInset
import io.github.yuxiximyxx.honortoolbox.topBarGlassBackdrop
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntOffset
import java.util.Locale
import kotlin.math.roundToInt

/** 魔方内「光栅壁纸」子页（v1.19.0 随 HonorAliveRaster
 * v0.3.13 合入）：自管配置状态，选图/开关/灵敏度与独立
 * 版同源，落盘 Download/HonorAliveRaster/ 不变，旧图集
 * 直接沿用；壁纸服务改为魔方包内服务，装后停用独立版
 * 并在子页重新设为锁屏壁纸。 */
@Composable
fun RasterScreen(onBack: () -> Unit, bottomInset: Dp) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var config by remember { mutableStateOf(RasterStore.loadConfig(context)) }
    val bottomPadding = bottomInset + 24.dp
    fun onConfigUpdated(next: RasterConfig.Config) { config = next }
    fun onRequestProbe() {
        scope.launch {
            val saved = withContext(Dispatchers.IO) {
                RasterStore.saveConfig(
                    context,
                    config.copy(probeMode = true, probeRequestStamp = System.currentTimeMillis()),
                )
            }
            config = saved
            GlassToast.show("已发送探针快照请求（约 2 秒内写入日志）")
        }
    }
    var importing by remember { mutableStateOf(false) }

    var thumbs by remember { mutableStateOf<List<Bitmap?>>(List(RasterConfig.MAX_SLOTS) { null }) }
    var sizes by remember { mutableStateOf<List<Long>>(List(RasterConfig.MAX_SLOTS) { 0L }) }

    LaunchedEffect(config.slotCount, config.slotStamps) {
        val loaded = withContext(Dispatchers.IO) {
            val bms = List(RasterConfig.MAX_SLOTS) { idx ->
                if (idx < config.slotCount) RasterStore.loadPreviewBitmap(context, idx, 240) else null
            }
            val lens = List(RasterConfig.MAX_SLOTS) { idx ->
                RasterStore.localSlotFile(context, idx).takeIf { it.isFile }?.length()
                    ?: RasterConfig.resolveLatestSlotFile(idx)?.length() ?: 0L
            }
            bms to lens
        }
        thumbs = loaded.first
        sizes = loaded.second
    }

    val photoPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia(),
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        if (config.slotCount >= RasterConfig.MAX_SLOTS) {
            GlassToast.show("最多支持 ${RasterConfig.MAX_SLOTS} 张光栅照片")
            return@rememberLauncherForActivityResult
        }
        importing = true
        scope.launch {
            val slot = config.slotCount
            val res = withContext(Dispatchers.IO) { RasterStore.importSlotImage(context, slot, uri) }
            importing = false
            res.onSuccess { stamp ->
                val newStamps = config.slotStamps.toMutableList()
                newStamps[slot] = stamp
                val saved = withContext(Dispatchers.IO) {
                    RasterStore.saveConfig(
                        context,
                        config.copy(slotCount = slot + 1, slotStamps = newStamps),
                    )
                }
                onConfigUpdated(saved)
                GlassToast.show("已预处理并写入图 ${slot + 1}")
            }.onFailure { err ->
                GlassToast.show("导入失败：${err.message ?: "未知错误"}", long = true)
            }
        }
    }

    var sensitivityDraft by remember(config.sensitivityDeg) { mutableFloatStateOf(config.sensitivityDeg) }
    var smoothingDraft by remember(config.smoothing) { mutableFloatStateOf(config.smoothing) }

    // 规范第 4 节：长清单/日志类默认折叠收起
    var probeExpanded by remember { mutableStateOf(false) }
    var probeLineCount by remember { mutableIntStateOf(0) }
    var probeTail by remember { mutableStateOf("") }

    fun reloadProbeLog() {
        scope.launch {
            val (cnt, text) = withContext(Dispatchers.IO) { RasterStore.readProbeLogTail(context, 100) }
            probeLineCount = cnt
            probeTail = text
        }
    }
    LaunchedEffect(Unit) { reloadProbeLog() }

    BlurTopBarScaffold(
        initialTopBarHeight = statusBarTopInset() + 72.dp,
        backgroundColor = MiuixTheme.colorScheme.surface,
        topBar = {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .statusBarsPadding()
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    TopBarBackButton(onClick = onBack)
                    Spacer(Modifier.width(8.dp))
                    Text(
                    text = "光栅壁纸",
                    fontSize = 28.sp,
                    fontWeight = FontWeight.Bold,
                    color = MiuixTheme.colorScheme.onSurface,
                    )
                }
                GlassActionButton(
                    backdrop = topBarGlassBackdrop(),
                    onClick = {
                        if (importing) return@GlassActionButton
                        if (config.slotCount >= RasterConfig.MAX_SLOTS) {
                            GlassToast.show("已达 ${RasterConfig.MAX_SLOTS} 张上限")
                        } else {
                            photoPicker.launch(
                                PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly),
                            )
                        }
                    },
                ) {
                    Icon(
                        imageVector = MiuixIcons.Add,
                        contentDescription = "添加光栅照片",
                        tint = MiuixTheme.colorScheme.onSurface,
                        modifier = Modifier.size(24.dp),
                    )
                }
            }
        },
    ) { topPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState()),
            contentAlignment = Alignment.TopCenter,
        ) {
            Column(
                modifier = Modifier
                    .widthIn(max = 640.dp)
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp)
                    .padding(top = topPadding + 8.dp, bottom = bottomPadding),
            ) {
                // 壁纸绑定（合入魔方后服务在魔方包内，需重新
                // 设为动态壁纸；旧图集在共享目录直接沿用）
                var bindState by remember { mutableStateOf(RasterStore.getWallpaperBindState(context)) }
                LaunchedEffect(Unit) { bindState = RasterStore.getWallpaperBindState(context) }
                RasterSectionTitle(
                    title = "壁纸绑定",
                    helpTitle = "设为锁屏壁纸",
                    helpBody = "光栅以动态壁纸形式运行。合入魔方后壁纸服务在魔方包内，请停用独立版 HonorAliveRaster 并在此重新设为动态壁纸，锁屏与主屏同步接管；已选图集保存在共享目录，无需重选。",
                )
                Card(modifier = Modifier.fillMaxWidth(), cornerRadius = 16.dp) {
                    Column(Modifier.fillMaxWidth().padding(16.dp)) {
                        Text(
                            text = when {
                                bindState.fullyActive -> "已设为光栅动态壁纸（主屏+锁屏）"
                                bindState.homeActive -> "仅主屏已设，需同步到锁屏"
                                else -> "尚未设为动态壁纸"
                            },
                            fontSize = 15.sp,
                            fontWeight = FontWeight.Medium,
                            color = MiuixTheme.colorScheme.onSurface,
                        )
                        Spacer(Modifier.height(12.dp))
                        Button(
                            onClick = {
                                if (bindState.homeActive && !bindState.lockActive) {
                                    scope.launch {
                                        val res = withContext(Dispatchers.IO) {
                                            RasterStore.bindLockscreenFromHome(context)
                                        }
                                        res.onSuccess { bindState = it; GlassToast.show("已同步到锁屏") }
                                            .onFailure { GlassToast.show("同步失败：${it.message}", long = true) }
                                    }
                                } else if (!RasterStore.launchLiveWallpaperPicker(context)) {
                                    GlassToast.show("无法打开动态壁纸选择器", long = true)
                                }
                            },
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text(
                                text = if (bindState.homeActive && !bindState.lockActive) "同步到锁屏" else "设为光栅动态壁纸",
                                fontSize = 15.sp,
                            )
                        }
                    }
                }

                RasterSectionTitle(
                    title = "光栅图集",
                    helpTitle = "图片预处理与防 OOM",
                    helpBody = "选图后立即在本地按设备物理分辨率（如 1280×2800）做中心裁剪与 WebP 压缩，并以 .raster 后缀写入共享目录（不污染系统相册）。原图绝不驻留内存。一期双图原型使用前 2 张，已预留 4 张排序位。",
                )

                Card(
                    modifier = Modifier.fillMaxWidth(),
                    cornerRadius = 16.dp,
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(16.dp),
                    ) {
                        if (config.slotCount == 0) {
                            Text(
                                text = "尚未选择照片",
                                fontSize = 15.sp,
                                fontWeight = FontWeight.Medium,
                                color = MiuixTheme.colorScheme.onSurface,
                            )
                            Spacer(Modifier.height(4.dp))
                            Text(
                                text = "请添加 2–4 张照片，锁屏左右摆动即可在照片间平滑流动切换。",
                                fontSize = 13.sp,
                                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                            )
                        } else {
                            for (i in 0 until config.slotCount) {
                                if (i > 0) {
                                    HorizontalDivider(modifier = Modifier.padding(vertical = 10.dp))
                                }
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    // 内层缩略图同心圆角（16dp - 8dp = 8dp）
                                    val thumbShape = RoundedCornerShape(8.dp)
                                    Box(
                                        modifier = Modifier
                                            .size(56.dp)
                                            .clip(thumbShape)
                                            .background(MiuixTheme.colorScheme.surface),
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        val bm = thumbs.getOrNull(i)
                                        if (bm != null) {
                                            Image(
                                                bitmap = bm.asImageBitmap(),
                                                contentDescription = "图 ${i + 1}",
                                                contentScale = ContentScale.Crop,
                                                modifier = Modifier.fillMaxSize(),
                                            )
                                        } else {
                                            Text(
                                                text = "${i + 1}",
                                                fontSize = 14.sp,
                                                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                                            )
                                        }
                                    }
                                    Spacer(Modifier.width(12.dp))
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = "图 ${i + 1} · 光栅序列",
                                            fontSize = 15.sp,
                                            fontWeight = FontWeight.Medium,
                                            color = MiuixTheme.colorScheme.onSurface,
                                        )
                                        Spacer(Modifier.height(2.dp))
                                        Text(
                                            text = if (sizes[i] > 0L) RasterStore.formatSizeKb(sizes[i]) else "已登记",
                                            fontSize = 12.sp,
                                            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                                        )
                                    }
                                    if (i > 0) {
                                        InlineTextAction("上移", MiuixTheme.colorScheme.primary) {
                                            scope.launch {
                                                val updated = withContext(Dispatchers.IO) {
                                                    RasterStore.swapSlots(context, i, i - 1, config)
                                                }
                                                onConfigUpdated(updated)
                                            }
                                        }
                                    }
                                    // 规范 §6.1 & §7.3：危险/删除动作走实色红字，不做玻璃
                                    InlineTextAction("删除", Color(0xFFDC2626)) {
                                        scope.launch {
                                            val updated = withContext(Dispatchers.IO) {
                                                RasterStore.removeSlotAndCompact(context, i, config)
                                            }
                                            onConfigUpdated(updated)
                                            GlassToast.show("已移除图 ${i + 1}")
                                        }
                                    }
                                }
                            }
                        }

                        Text(
                            text = "推荐选择 2 张照片，手持轻微左右摇晃手感最佳（最多支持 4 张）",
                            fontSize = 12.sp,
                            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                        )
                        Spacer(Modifier.height(10.dp))

                        Button(
                            onClick = {
                                if (!importing && config.slotCount < RasterConfig.MAX_SLOTS) {
                                    photoPicker.launch(
                                        PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly),
                                    )
                                }
                            },
                            enabled = !importing && config.slotCount < RasterConfig.MAX_SLOTS,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(48.dp),
                            cornerRadius = 24.dp,
                            colors = ButtonDefaults.buttonColorsPrimary(),
                        ) {
                            Text(
                                text = when {
                                    importing -> "正在按屏幕分辨率预处理..."
                                    config.slotCount >= RasterConfig.MAX_SLOTS -> "已选满 ${RasterConfig.MAX_SLOTS} 张照片"
                                    else -> "添加照片（${config.slotCount}/${RasterConfig.MAX_SLOTS}）"
                                },
                                fontSize = 15.sp,
                                color = Color.White,
                            )
                        }
                    }
                }

                RasterSectionTitle(
                    title = "开关与手感",
                    helpTitle = "角度映射与省电策略",
                    helpBody = "灵敏度决定从图 1 完整过渡到图 2 需要左右摆动的单侧角度（角度越小越灵敏）。平滑滤波用于抑抖，变化小于 0.15° 时完全停止重绘。息屏、AOD 与桌面状态传感器零注册。",
                )

                Card(
                    modifier = Modifier.fillMaxWidth(),
                    cornerRadius = 16.dp,
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(16.dp),
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    scope.launch {
                                        val saved = withContext(Dispatchers.IO) {
                                            RasterStore.saveConfig(context, config.copy(enabled = !config.enabled))
                                        }
                                        onConfigUpdated(saved)
                                    }
                                },
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "启用光栅锁屏",
                                    fontSize = 15.sp,
                                    fontWeight = FontWeight.Medium,
                                    color = MiuixTheme.colorScheme.onSurface,
                                )
                                Spacer(Modifier.height(2.dp))
                                Text(
                                    text = if (config.enabled) "已开启" else "已暂停",
                                    fontSize = 12.sp,
                                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                                )
                            }
                            Switch(
                                checked = config.enabled,
                                onCheckedChange = { checked ->
                                    scope.launch {
                                        val saved = withContext(Dispatchers.IO) {
                                            RasterStore.saveConfig(context, config.copy(enabled = checked))
                                        }
                                        onConfigUpdated(saved)
                                    }
                                },
                            )
                        }

                        HorizontalDivider(modifier = Modifier.padding(vertical = 12.dp))

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Text("灵敏度角度", fontSize = 14.sp, color = MiuixTheme.colorScheme.onSurface)
                            Text(
                                text = "±${sensitivityDraft.roundToInt()}°",
                                fontSize = 14.sp,
                                fontWeight = FontWeight.Medium,
                                color = MiuixTheme.colorScheme.primary,
                            )
                        }
                        InstantGlassSlider(
                            value = sensitivityDraft.coerceIn(6f, 35f),
                            valueRange = 6f..35f,
                            onValueChange = { sensitivityDraft = it },
                            onValueChangeFinished = {
                                scope.launch {
                                    val saved = withContext(Dispatchers.IO) {
                                        RasterStore.saveConfig(
                                            context,
                                            config.copy(sensitivityDeg = sensitivityDraft.roundToInt().toFloat()),
                                        )
                                    }
                                    onConfigUpdated(saved)
                                }
                            },
                        )

                        Spacer(Modifier.height(8.dp))

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Text("平滑滤波", fontSize = 14.sp, color = MiuixTheme.colorScheme.onSurface)
                            Text(
                                text = String.format(Locale.US, "%.2f", smoothingDraft),
                                fontSize = 14.sp,
                                fontWeight = FontWeight.Medium,
                                color = MiuixTheme.colorScheme.primary,
                            )
                        }
                        InstantGlassSlider(
                            value = smoothingDraft,
                            valueRange = 0.06f..0.35f,
                            onValueChange = { smoothingDraft = it },
                            onValueChangeFinished = {
                                scope.launch {
                                    val saved = withContext(Dispatchers.IO) {
                                        RasterStore.saveConfig(context, config.copy(smoothing = smoothingDraft))
                                    }
                                    onConfigUpdated(saved)
                                }
                            },
                        )
                    }
                }

                RasterSectionTitle(
                    title = "探针日志",
                    helpTitle = "防跳步锁屏视图树实证",
                    helpBody = "探针运行于 com.android.systemui，实录 NotificationShadeWindowView 真实子视图类名、ID、可见性与 Z 序，用于确认叠层锚点并避免猜测类名。",
                )

                // 规范第 4 节：长清单/日志默认折叠收起
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    cornerRadius = 16.dp,
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(16.dp),
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    probeExpanded = !probeExpanded
                                    if (probeExpanded) reloadProbeLog()
                                },
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "锁屏视图树实证记录",
                                    fontSize = 15.sp,
                                    fontWeight = FontWeight.Medium,
                                    color = MiuixTheme.colorScheme.onSurface,
                                )
                                Spacer(Modifier.height(2.dp))
                                Text(
                                    text = if (probeLineCount > 0) "共 $probeLineCount 行 · 点击${if (probeExpanded) "收起" else "展开"}" else "暂无日志 · 请先启用模块并锁屏亮屏",
                                    fontSize = 12.sp,
                                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                                )
                            }
                            Text(
                                text = if (probeExpanded) "收起" else "展开",
                                fontSize = 13.sp,
                                color = MiuixTheme.colorScheme.primary,
                            )
                        }

                        AnimatedVisibility(visible = probeExpanded) {
                            Column(modifier = Modifier.fillMaxWidth()) {
                                Spacer(Modifier.height(12.dp))
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(10.dp))
                                        .background(MiuixTheme.colorScheme.surface)
                                        .padding(10.dp),
                                ) {
                                    Text(
                                        text = probeTail.ifBlank { "日志为空" },
                                        fontSize = 11.sp,
                                        lineHeight = 15.sp,
                                        fontFamily = FontFamily.Monospace,
                                        color = MiuixTheme.colorScheme.onSurface.copy(alpha = 0.86f),
                                    )
                                }
                                Spacer(Modifier.height(12.dp))
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                                ) {
                                    Button(
                                        onClick = {
                                            onRequestProbe()
                                            reloadProbeLog()
                                        },
                                        modifier = Modifier
                                            .weight(1f)
                                            .height(48.dp),
                                        cornerRadius = 24.dp,
                                        colors = ButtonDefaults.buttonColorsPrimary(),
                                    ) {
                                        Text("抓取快照", fontSize = 15.sp, color = Color.White)
                                    }
                                    Button(
                                        onClick = {
                                            scope.launch {
                                                withContext(Dispatchers.IO) { RasterStore.clearProbeLog(context) }
                                                reloadProbeLog()
                                                GlassToast.show("已清空探针日志")
                                            }
                                        },
                                        modifier = Modifier
                                            .weight(1f)
                                            .height(48.dp),
                                        cornerRadius = 24.dp,
                                    ) {
                                        Text("清空日志", fontSize = 15.sp, color = Color(0xFFDC2626))
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun InlineTextAction(label: String, color: Color, onClick: () -> Unit) {
    Box(
        modifier = Modifier
            .height(40.dp)
            .clip(RoundedCornerShape(8.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(text = label, fontSize = 14.sp, fontWeight = FontWeight.Medium, color = color)
    }
}


/** 分组小标题 + ? 说明（规范第 5 节，? 跟标题后）。 */
@Composable
private fun RasterSectionTitle(title: String, helpTitle: String? = null, helpBody: String? = null) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(top = 18.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        SectionTitle(text = title, insideMargin = PaddingValues(start = 4.dp))
        if (helpTitle != null && helpBody != null) {
            HelpIcon(title = helpTitle, body = helpBody)
        }
    }
}

/** 灵敏度/平滑滑杆（随独立版移植，拇指实色圆钮）。 */
@Composable
private fun InstantGlassSlider(
    value: Float,
    valueRange: ClosedFloatingPointRange<Float>,
    onValueChange: (Float) -> Unit,
    onValueChangeFinished: () -> Unit = {},
    modifier: Modifier = Modifier,
) {
    val primary = MiuixTheme.colorScheme.primary
    val trackBg = MiuixTheme.colorScheme.onSurface.copy(alpha = 0.12f)
    var trackWidthPx by remember { mutableFloatStateOf(1f) }
    var dragging by remember { mutableStateOf(false) }
    val density = LocalDensity.current
    val fraction = ((value - valueRange.start) / (valueRange.endInclusive - valueRange.start))
        .coerceIn(0f, 1f)
    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(48.dp)
            .onSizeChanged {
                trackWidthPx = it.width.toFloat().coerceAtLeast(1f)
            }
            .pointerInput(valueRange) {
                awaitEachGesture {
                    val down = awaitFirstDown()
                    down.consume()
                    dragging = true
                    fun emitAt(x: Float) {
                        val f = (x / trackWidthPx).coerceIn(0f, 1f)
                        onValueChange(valueRange.start + f * (valueRange.endInclusive - valueRange.start))
                    }
                    emitAt(down.position.x)
                    while (true) {
                        val event = awaitPointerEvent()
                        val change = event.changes.firstOrNull { it.id == down.id } ?: break
                        if (!change.pressed) {
                            change.consume()
                            break
                        }
                        change.consume()
                        emitAt(change.position.x)
                    }
                    dragging = false
                    onValueChangeFinished()
                }
            },
        contentAlignment = Alignment.CenterStart,
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(6.dp)
                .clip(CircleShape)
                .background(trackBg),
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth(fraction)
                    .height(6.dp)
                    .clip(CircleShape)
                    .background(primary),
            )
        }
        val thumbSize = if (dragging) 30.dp else 22.dp
        val thumbSizePx = with(density) { thumbSize.toPx() }
        val offsetX = ((trackWidthPx - thumbSizePx) * fraction).roundToInt().coerceAtLeast(0)
        Box(
            modifier = Modifier
                .offset {
                    IntOffset(offsetX, 0)
                }
                .size(thumbSize)
                .background(Color.White, CircleShape)
                .border(
                    1.5.dp, primary, CircleShape,
                ),
        )
    }
}
