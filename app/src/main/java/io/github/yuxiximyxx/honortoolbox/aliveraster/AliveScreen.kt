package io.github.yuxiximyxx.honortoolbox.aliveraster

import android.graphics.Bitmap
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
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
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.yuxiximyxx.honortoolbox.aliveraster.alive.AliveClockRenderer
import io.github.yuxiximyxx.honortoolbox.aliveraster.alive.AliveStateMachine
import io.github.yuxiximyxx.honortoolbox.RestartScopeAction
import io.github.yuxiximyxx.honortoolbox.SubpageScaffold
import io.github.yuxiximyxx.honortoolbox.GlassToast
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import top.yukonga.miuix.kmp.basic.Button
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.HorizontalDivider
import top.yukonga.miuix.kmp.basic.Switch
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.roundToInt
import kotlin.math.sin

private data class StyleOption(val id: Int, val title: String)
private data class SpeedOption(val speed: Float, val label: String)
private data class AodPreset(val brightness: Float, val label: String)
private data class ClockStyleOption(val id: Int, val title: String)
private data class ClockColorSwatch(val argb: Int, val label: String)

private val STYLE_OPTIONS = listOf(
    StyleOption(RasterConfig.Config.STYLE_VOYAGE, "启航 · 圆镜"),
    StyleOption(RasterConfig.Config.STYLE_LIGHT_FRAME, "留光 · 相框"),
    StyleOption(RasterConfig.Config.STYLE_CRESCENT, "星月 · 弯月"),
    StyleOption(RasterConfig.Config.STYLE_SOFT_RISE, "轻启 · 柔幕"),
    StyleOption(RasterConfig.Config.STYLE_MOUNTAIN, "山脉 · 层峦"),
    StyleOption(RasterConfig.Config.STYLE_GALAXY, "银河 · 斜带"),
    StyleOption(RasterConfig.Config.STYLE_FULL_DIM, "柔光 · 全屏"),
)

private val SPEED_OPTIONS = listOf(
    SpeedOption(0.72f, "舒缓"),
    SpeedOption(1.00f, "均衡"),
    SpeedOption(1.35f, "灵动"),
)

private val AOD_PRESETS = listOf(
    AodPreset(0.12f, "极省电 12%"),
    AodPreset(0.22f, "柔和 22%"),
    AodPreset(0.38f, "明亮 38%"),
)

private val CLOCK_STYLE_OPTIONS = listOf(
    ClockStyleOption(RasterConfig.Config.CLOCK_STACKED, "双行堆叠"),
    ClockStyleOption(RasterConfig.Config.CLOCK_TALL, "纵向拉伸"),
    ClockStyleOption(RasterConfig.Config.CLOCK_MINIMAL, "极简单行"),
)

private val CLOCK_SWATCHES = listOf(
    ClockColorSwatch(0xFFFFFFFF.toInt(), "纯白"),
    ClockColorSwatch(0xFFFFE4B5.toInt(), "暖金"),
    ClockColorSwatch(0xFFBAE6FD.toInt(), "冰蓝"),
    ClockColorSwatch(0xFFFBCFE8.toInt(), "霞粉"),
    ClockColorSwatch(0xFFA7F3D0.toInt(), "薄荷"),
    ClockColorSwatch(0xFF1F2937.toInt(), "墨黑"),
)

@Composable
internal fun glassHairlineBorderColor(): Color {
    val dark = MiuixTheme.colorScheme.surfaceContainer.luminance() < 0.5f
    return if (dark) Color.White.copy(alpha = 0.12f) else Color.Black.copy(alpha = 0.08f)
}


/**
 * 魔方内「Alive 壁纸」子页（v1.20.1 起与光栅壁纸平级，
 * 不再挂在光栅子页下）：自管配置状态，与光栅共用同一份
 * RasterConfig 与图集（Download/HonorAliveRaster/ 不变），
 * 两边改各自字段、落盘同一 stamp.json 互不覆盖。
 */
@Composable
fun AliveWallpaperScreen(onBack: () -> Unit, bottomInset: Dp) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var config by remember { mutableStateOf(RasterStore.loadConfig(context)) }
    AliveScreen(
        config = config,
        bindState = RasterStore.getWallpaperBindState(context),
        bottomPadding = bottomInset + 24.dp,
        onConfigUpdated = { config = it },
        onApplyWallpaper = { RasterStore.launchLiveWallpaperPicker(context) },
        onSyncLockscreen = {
            scope.launch { withContext(Dispatchers.IO) { RasterStore.bindLockscreenFromHome(context) } }
        },
        onBack = onBack,
    )
}

@Composable
fun AliveScreen(
    config: RasterConfig.Config,
    bindState: RasterStore.WallpaperBindState,
    bottomPadding: Dp,
    onConfigUpdated: (RasterConfig.Config) -> Unit,
    onApplyWallpaper: () -> Unit,
    onSyncLockscreen: () -> Unit,
    onBack: (() -> Unit)? = null,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val systemDark = isSystemInDarkTheme()
    val primary = MiuixTheme.colorScheme.primary

    var previewBitmap by remember { mutableStateOf<Bitmap?>(null) }
    LaunchedEffect(config.slotCount, config.slotStamps) {
        previewBitmap = withContext(Dispatchers.IO) {
            if (config.slotCount > 0) RasterStore.loadPreviewBitmap(context, 0, 720) else null
        }
    }

    var focusXDraft by remember(config.aliveFocusX) { mutableFloatStateOf(config.aliveFocusX) }
    var focusYDraft by remember(config.aliveFocusY) { mutableFloatStateOf(config.aliveFocusY) }
    var apertureScaleDraft by remember(config.aliveApertureScale) { mutableFloatStateOf(config.aliveApertureScale) }
    var aodBrightnessDraft by remember(config.aliveAodBrightness) { mutableFloatStateOf(config.aliveAodBrightness) }
    var darkStrengthDraft by remember(config.aliveDarkStrength) { mutableFloatStateOf(config.aliveDarkStrength) }
    var blurRadiusDraft by remember(config.aliveDesktopBlurRadius) { mutableFloatStateOf(config.aliveDesktopBlurRadius) }
    var clockScaleDraft by remember(config.aliveClockScale) { mutableFloatStateOf(config.aliveClockScale) }
    var clockWeightDraft by remember(config.aliveClockWeight) { mutableFloatStateOf(config.aliveClockWeight.toFloat()) }
    var clockOffsetYDraft by remember(config.aliveClockOffsetY) { mutableFloatStateOf(config.aliveClockOffsetY) }
    var draggingFocus by remember { mutableStateOf(false) }

    // 实时自绘时钟位图预览（与壁纸服务共用同一套 AliveClockRenderer）
    var clockPreviewBmp by remember { mutableStateOf<Bitmap?>(null) }
    LaunchedEffect(
        config.aliveClockEnabled,
        config.aliveClockStyle,
        config.aliveClockColor,
        clockScaleDraft,
        clockWeightDraft,
        config.aliveClockShowBattery,
        config.aliveClockShowLunar,
    ) {
        if (!config.aliveClockEnabled) {
            clockPreviewBmp = null
            return@LaunchedEffect
        }
        val draftCfg = config.copy(
            aliveClockScale = clockScaleDraft,
            aliveClockWeight = clockWeightDraft.roundToInt(),
        )
        clockPreviewBmp = withContext(Dispatchers.IO) {
            AliveClockRenderer.renderClockBitmap(
                widthPx = 720,
                heightPx = 510,
                config = draftCfg,
                batteryPct = 86,
                isCharging = false,
            )
        }
    }

    val previewMachine = remember {
        AliveStateMachine().apply {
            snapTo(AliveStateMachine.Scene.AOD, systemDark)
        }
    }
    var previewScene by remember { mutableStateOf(AliveStateMachine.Scene.AOD) }
    var previewFrame by remember {
        mutableStateOf(previewMachine.snapshot(config.aliveEnabled, config.aliveDesktopParallax))
    }
    var animTick by remember { mutableIntStateOf(0) }
    var playingDemo by remember { mutableStateOf(false) }

    LaunchedEffect(systemDark, config.aliveSpeed) {
        previewMachine.speedMultiplier = config.aliveSpeed
        previewMachine.setDarkMode(systemDark)
        animTick++
    }

    LaunchedEffect(animTick, config.aliveEnabled, config.aliveDesktopParallax) {
        var lastNs = 0L
        while (true) {
            var stillRunning = false
            withFrameNanos { now ->
                val dt = if (lastNs == 0L) 0f else ((now - lastNs) / 1_000_000_000f).coerceIn(0.001f, 0.025f)
                lastNs = now
                stillRunning = previewMachine.step(dt)
                previewFrame = previewMachine.snapshot(config.aliveEnabled, config.aliveDesktopParallax)
            }
            if (!stillRunning) break
        }
    }

    fun selectPreviewScene(scene: AliveStateMachine.Scene) {
        previewScene = scene
        previewMachine.speedMultiplier = config.aliveSpeed
        previewMachine.setScene(scene)
        animTick++
    }

    fun saveAndNotify(next: RasterConfig.Config, toast: String? = null) {
        scope.launch {
            val saved = withContext(Dispatchers.IO) { RasterStore.saveConfig(context, next) }
            onConfigUpdated(saved)
            toast?.let { GlassToast.show(it) }
        }
    }

    // 顶栏走子页统一骨架（v1.20.1 平级后与光栅子页同款：
    // 返回钮距边 16dp、标题居中、右上角系统界面重启钮）
    SubpageScaffold(
        title = "Alive 壁纸",
        onBack = onBack,
        actions = {
            RestartScopeAction(
                hosts = listOf("com.android.systemui"),
                label = "系统界面",
            )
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
                if (!bindState.fullyActive || config.slotCount == 0) {
                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        cornerRadius = 16.dp,
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(16.dp),
                        ) {
                            Text(
                                text = when {
                                    !bindState.homeActive -> "尚未设为本模块动态壁纸"
                                    !bindState.lockActive -> "仅主屏生效，锁屏仍为旧壁纸（如魔方）"
                                    else -> "尚未在本模块选择照片"
                                },
                                fontSize = 15.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = MiuixTheme.colorScheme.onSurface,
                            )
                            Spacer(Modifier.height(4.dp))
                            Text(
                                text = when {
                                    !bindState.homeActive ->
                                        "点击下方按钮进入系统预览页，底部点「设置壁纸」并务必选择「主屏幕和锁屏」。"
                                    !bindState.lockActive ->
                                        "当前锁屏仍运行旧动态壁纸，请点下方按钮重新选择「主屏幕和锁屏」。"
                                    else ->
                                        "请先到「光栅壁纸」页添加 1–4 张照片（与 Alive 共用图集，单图即享完整 Alive）。"
                                },
                                fontSize = 12.sp,
                                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                            )
                            if (!bindState.fullyActive) {
                                Spacer(Modifier.height(12.dp))
                                Button(
                                    onClick = onApplyWallpaper,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(44.dp),
                                    cornerRadius = 22.dp,
                                    colors = ButtonDefaults.buttonColorsPrimary(),
                                ) {
                                    Text(
                                        text = if (!bindState.homeActive) "设为「主屏幕和锁屏」动态壁纸" else "重新设为「主屏幕和锁屏」",
                                        fontSize = 14.sp,
                                        color = Color.White,
                                    )
                                }
                                if (bindState.homeActive && !bindState.lockActive) {
                                    Spacer(Modifier.height(8.dp))
                                    Button(
                                        onClick = onSyncLockscreen,
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .height(40.dp),
                                        cornerRadius = 20.dp,
                                    ) {
                                        Text("尝试清除独立锁屏槽", fontSize = 13.sp)
                                    }
                                }
                            }
                        }
                    }
                    Spacer(Modifier.height(4.dp))
                }

                // === 竖屏三态预览与光圈取景工作室 ===
                RasterSectionTitle(
                    title = "三态一镜到底预览",
                    helpTitle = "120Hz 原创 SDF 光圈与拖动取景",
                    helpBody = "全部 7 套样式均由纯 Kotlin + OpenGL ES 3.0 原创数学 SDF 着色器实时生成（零外部专有资产），并缓存 Dual-Kawase 虚化 FBO 与 KeyguardViewMediator 前馈信号实现 120Hz 顺滑转场。在下方竖屏预览窗内可直接手指拖动调整息屏光圈焦点位置。",
                )

                Card(
                    modifier = Modifier.fillMaxWidth(),
                    cornerRadius = 16.dp,
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(16.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        var previewSize by remember { mutableStateOf(IntSize(1, 1)) }
                        val innerShape = RoundedCornerShape(20.dp)
                        val blurDp = when {
                            !config.aliveEnabled -> 0.dp
                            config.aliveDesktopBlur && previewFrame.desktopAmount > 0.02f ->
                                (previewFrame.desktopAmount * blurRadiusDraft * 14f).dp
                            previewFrame.aodAmount > 0.05f && config.aliveMaskStyle <= 5 ->
                                (previewFrame.aodAmount * 3.5f).dp
                            else -> 0.dp
                        }
                        val darkDim = if (config.aliveEnabled && config.aliveDarkFollow) {
                            (previewFrame.darkFactor * darkStrengthDraft).coerceIn(0f, 0.65f)
                        } else 0f
                        val gain = (1f - darkDim * 0.58f).coerceIn(0.45f, 1f)
                        val colorFilter = remember(gain) {
                            ColorFilter.colorMatrix(
                                ColorMatrix(
                                    floatArrayOf(
                                        gain, 0f, 0f, 0f, 0f,
                                        0f, gain, 0f, 0f, 0f,
                                        0f, 0f, gain, 0f, 0f,
                                        0f, 0f, 0f, 1f, 0f,
                                    ),
                                ),
                            )
                        }

                        Box(
                            modifier = Modifier
                                .widthIn(max = 248.dp)
                                .fillMaxWidth(0.74f)
                                .aspectRatio(0.56f)
                                .clip(innerShape)
                                .background(Color.Black)
                                .border(1.dp, glassHairlineBorderColor(), innerShape)
                                .onSizeChanged { previewSize = it }
                                .pointerInput(config.aliveEnabled) {
                                    detectDragGestures(
                                        onDragStart = { draggingFocus = true },
                                        onDragEnd = {
                                            draggingFocus = false
                                            saveAndNotify(
                                                config.copy(
                                                    aliveFocusX = focusXDraft,
                                                    aliveFocusY = focusYDraft,
                                                ),
                                            )
                                        },
                                        onDragCancel = { draggingFocus = false },
                                        onDrag = { change, dragAmount ->
                                            change.consume()
                                            val w = previewSize.width.coerceAtLeast(1).toFloat()
                                            val h = previewSize.height.coerceAtLeast(1).toFloat()
                                            focusXDraft = (focusXDraft + dragAmount.x / w).coerceIn(0.15f, 0.85f)
                                            focusYDraft = (focusYDraft + dragAmount.y / h).coerceIn(0.22f, 0.82f)
                                        },
                                    )
                                },
                        ) {
                            // 底层壁纸 + 焦点推拉缩放 + 留光相框同步旋正 + 模糊（与 GLSL 1:1 视觉一致）
                            val aodPrev = previewFrame.aodAmount.coerceIn(0f, 1f)
                            val burstFastPrev = 1f - aodPrev * aodPrev * aodPrev
                            val frameRotDeg = if (config.aliveEnabled && config.aliveMaskStyle == RasterConfig.Config.STYLE_LIGHT_FRAME && aodPrev > 0.002f) {
                                -15f * (1f - burstFastPrev)
                            } else 0f
                            val pivotX = 0.5f + (focusXDraft - 0.5f) * previewFrame.focusPanWeight * 0.68f
                            val pivotY = 0.5f + (focusYDraft - 0.5f) * previewFrame.focusPanWeight * 0.68f
                            val bmp = previewBitmap
                            if (bmp != null && !bmp.isRecycled) {
                                Image(
                                    bitmap = bmp.asImageBitmap(),
                                    contentDescription = "Alive 预览壁纸",
                                    contentScale = ContentScale.Crop,
                                    colorFilter = colorFilter,
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .graphicsLayer {
                                            transformOrigin = TransformOrigin(pivotX, pivotY)
                                            scaleX = previewFrame.scale
                                            scaleY = previewFrame.scale
                                            rotationZ = frameRotDeg
                                        }
                                        .then(if (blurDp > 0.2.dp) Modifier.blur(blurDp) else Modifier),
                                )
                            } else {
                                Canvas(
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .graphicsLayer {
                                            transformOrigin = TransformOrigin(pivotX, pivotY)
                                            scaleX = previewFrame.scale
                                            scaleY = previewFrame.scale
                                            rotationZ = frameRotDeg
                                        }
                                        .then(if (blurDp > 0.2.dp) Modifier.blur(blurDp) else Modifier),
                                ) {
                                    drawRect(
                                        brush = Brush.linearGradient(
                                            colors = listOf(
                                                Color(0xFF1E3A8A),
                                                Color(0xFF0EA5E9),
                                                Color(0xFFEC4899),
                                            ),
                                            start = Offset.Zero,
                                            end = Offset(size.width, size.height),
                                        ),
                                    )
                                }
                            }

                            // 7 套 AOD 程序化光圈遮罩实时 1:1 视觉预览（离屏合成精准挖空 OLED 纯黑外围）
                            if (config.aliveEnabled && previewFrame.aodAmount > 0.004f) {
                                val aodAmt = previewFrame.aodAmount.coerceIn(0f, 1f)
                                val awake = 1f - aodAmt
                                val style = config.aliveMaskStyle
                                Canvas(
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen },
                                ) {
                                    val w = size.width
                                    val h = size.height
                                    val cx = w * focusXDraft
                                    val cy = h * focusYDraft
                                    val s = apertureScaleDraft
                                    val burst = awake * awake * (3f - 2f * awake)
                                    val burstFast = 1f - (1f - awake) * (1f - awake) * (1f - awake)

                                    if (style == RasterConfig.Config.STYLE_FULL_DIM) {
                                        val dimAlpha = ((1f - aodBrightnessDraft) * aodAmt).coerceIn(0f, 0.94f)
                                        drawRect(Color.Black.copy(alpha = dimAlpha * 0.85f))
                                        drawRect(
                                            brush = Brush.radialGradient(
                                                colors = listOf(
                                                    Color.Transparent,
                                                    Color.Black.copy(alpha = dimAlpha * 0.55f),
                                                ),
                                                center = Offset(cx, cy),
                                                radius = max(w, h) * 0.72f,
                                            ),
                                        )
                                    } else {
                                        // 先铺满纯黑 OLED 幕，再用 BlendMode.Clear 挖出光圈并描流光边
                                        val maskAlpha = (1f - burst * 0.92f).coerceIn(0f, 1f)
                                        drawRect(Color.Black.copy(alpha = maskAlpha))
                                        val rimAlpha = (0.48f * aodAmt + 0.55f * sin(awake * PI).toFloat()).coerceIn(0f, 0.85f)
                                        val rimColor = when (style) {
                                            RasterConfig.Config.STYLE_CRESCENT,
                                            RasterConfig.Config.STYLE_GALAXY -> Color(0xFFC2E0FF)
                                            RasterConfig.Config.STYLE_LIGHT_FRAME,
                                            RasterConfig.Config.STYLE_MOUNTAIN -> Color(0xFFFFF0D8)
                                            else -> Color(0xFFF2F8FF)
                                        }

                                        when (style) {
                                            RasterConfig.Config.STYLE_VOYAGE -> {
                                                val r = (h * 0.205f * s) + (max(w, h) * 1.15f - h * 0.205f * s) * burst
                                                drawCircle(
                                                    color = Color.Transparent,
                                                    radius = r,
                                                    center = Offset(cx, cy),
                                                    blendMode = BlendMode.Clear,
                                                )
                                                drawCircle(
                                                    color = rimColor.copy(alpha = rimAlpha * 0.85f),
                                                    radius = r,
                                                    center = Offset(cx, cy),
                                                    style = Stroke(width = 3.5f + awake * 5f),
                                                )
                                            }

                                            RasterConfig.Config.STYLE_LIGHT_FRAME -> {
                                                val tiltDeg = -17.5f * (1f - burstFast)
                                                val bw = (h * 0.33f * s) + (w * 2.2f - h * 0.33f * s) * burst
                                                val bh = (h * 0.45f * s) + (h * 2.2f - h * 0.45f * s) * burst
                                                val cr = (h * 0.028f * s) * (1f - awake)
                                                rotate(degrees = tiltDeg, pivot = Offset(cx, cy)) {
                                                    drawRoundRect(
                                                        color = Color.Transparent,
                                                        topLeft = Offset(cx - bw * 0.5f, cy - bh * 0.5f),
                                                        size = Size(bw, bh),
                                                        cornerRadius = CornerRadius(cr, cr),
                                                        blendMode = BlendMode.Clear,
                                                    )
                                                    drawRoundRect(
                                                        color = rimColor.copy(alpha = rimAlpha * 0.88f),
                                                        topLeft = Offset(cx - bw * 0.5f, cy - bh * 0.5f),
                                                        size = Size(bw, bh),
                                                        cornerRadius = CornerRadius(cr, cr),
                                                        style = Stroke(width = 3.5f),
                                                    )
                                                    if (aodAmt > 0.2f) {
                                                        val pad = h * 0.014f * s
                                                        drawRoundRect(
                                                            color = rimColor.copy(alpha = rimAlpha * 0.42f * aodAmt),
                                                            topLeft = Offset(cx - bw * 0.5f + pad, cy - bh * 0.5f + pad),
                                                            size = Size((bw - pad * 2f).coerceAtLeast(1f), (bh - pad * 2f).coerceAtLeast(1f)),
                                                            cornerRadius = CornerRadius((cr - 4f).coerceAtLeast(0f), (cr - 4f).coerceAtLeast(0f)),
                                                            style = Stroke(width = 1.8f),
                                                        )
                                                    }
                                                }
                                            }

                                            RasterConfig.Config.STYLE_CRESCENT -> {
                                                val rOuter = (h * 0.225f * s) + (max(w, h) * 1.15f - h * 0.225f * s) * burst
                                                drawCircle(
                                                    color = Color.Transparent,
                                                    radius = rOuter,
                                                    center = Offset(cx, cy),
                                                    blendMode = BlendMode.Clear,
                                                )
                                                if (awake < 0.55f) {
                                                    val cutFade = 1f - (awake / 0.55f)
                                                    val cutCenter = Offset(
                                                        cx + h * 0.115f * s * (1f + awake * 2.6f),
                                                        cy - h * 0.075f * s * (1f + awake * 2.6f),
                                                    )
                                                    drawCircle(
                                                        color = Color.Black.copy(alpha = cutFade * maskAlpha),
                                                        radius = h * 0.185f * s * cutFade,
                                                        center = cutCenter,
                                                    )
                                                }
                                                drawCircle(
                                                    color = rimColor.copy(alpha = rimAlpha * 0.72f),
                                                    radius = rOuter,
                                                    center = Offset(cx, cy),
                                                    style = Stroke(width = 3.5f),
                                                )
                                            }

                                            RasterConfig.Config.STYLE_SOFT_RISE -> {
                                                val halfH = (h * 0.18f * s) + (h * 1.1f - h * 0.18f * s) * burst
                                                drawOval(
                                                    color = Color.Transparent,
                                                    topLeft = Offset(-w * 0.25f, cy - halfH),
                                                    size = Size(w * 1.5f, halfH * 2f),
                                                    blendMode = BlendMode.Clear,
                                                )
                                                drawOval(
                                                    color = rimColor.copy(alpha = rimAlpha * 0.65f),
                                                    topLeft = Offset(-w * 0.25f, cy - halfH),
                                                    size = Size(w * 1.5f, halfH * 2f),
                                                    style = Stroke(width = 3.5f),
                                                )
                                            }

                                            RasterConfig.Config.STYLE_MOUNTAIN -> {
                                                val gap = (h * 0.155f * s) + (h * 1.1f - h * 0.155f * s) * burst
                                                val path = Path().apply {
                                                    val steps = 28
                                                    for (i in 0..steps) {
                                                        val fx = i.toFloat() / steps
                                                        val x = fx * w
                                                        val ridgeTop = cy - gap + sin(fx * 6.5f + 0.6f) * h * 0.032f * aodAmt
                                                        if (i == 0) moveTo(x, ridgeTop) else lineTo(x, ridgeTop)
                                                    }
                                                    for (i in steps downTo 0) {
                                                        val fx = i.toFloat() / steps
                                                        val x = fx * w
                                                        val ridgeBot = cy + gap + sin(fx * 5.2f - 1.1f) * h * 0.028f * aodAmt
                                                        lineTo(x, ridgeBot)
                                                    }
                                                    close()
                                                }
                                                drawPath(path, Color.Transparent, blendMode = BlendMode.Clear)
                                                drawPath(path, rimColor.copy(alpha = rimAlpha * 0.72f), style = Stroke(width = 3f))
                                            }

                                            else -> {
                                                // 5: 银河 · 斜带
                                                val halfW = (h * 0.135f * s) + (max(w, h) * 1.2f - h * 0.135f * s) * burst
                                                rotate(degrees = -42f, pivot = Offset(cx, cy)) {
                                                    drawRect(
                                                        color = Color.Transparent,
                                                        topLeft = Offset(cx - max(w, h), cy - halfW),
                                                        size = Size(max(w, h) * 2f, halfW * 2f),
                                                        blendMode = BlendMode.Clear,
                                                    )
                                                    drawRect(
                                                        color = rimColor.copy(alpha = rimAlpha * 0.72f),
                                                        topLeft = Offset(cx - max(w, h), cy - halfW),
                                                        size = Size(max(w, h) * 2f, halfW * 2f),
                                                        style = Stroke(width = 3.5f),
                                                    )
                                                }
                                            }
                                        }
                                    }
                                }
                            }

                            // 叠加自绘 Alive 时钟预览（随解锁平滑上浮淡出）
                            val clkBmp = clockPreviewBmp
                            if (config.aliveClockEnabled && clkBmp != null && !clkBmp.isRecycled) {
                                val deskFade = (1f - (previewFrame.desktopAmount / 0.70f).coerceIn(0f, 1f))
                                if (deskFade > 0.01f) {
                                    val density = LocalDensity.current
                                    val topPadDp = with(density) {
                                        (previewSize.height * clockOffsetYDraft).toDp()
                                    }
                                    val aodAmt = previewFrame.aodAmount.coerceIn(0f, 1f)
                                    val cScale = (1f - 0.06f * aodAmt) * (1f + previewFrame.desktopAmount * 0.04f)
                                    Box(
                                        modifier = Modifier
                                            .fillMaxWidth(0.88f)
                                            .align(Alignment.TopCenter)
                                            .padding(top = topPadDp)
                                            .graphicsLayer {
                                                scaleX = cScale
                                                scaleY = cScale
                                                translationY = (aodAmt * 10f) - (previewFrame.desktopAmount * 22f)
                                                alpha = deskFade * (1f - 0.15f * aodAmt)
                                            },
                                    ) {
                                        Image(
                                            bitmap = clkBmp.asImageBitmap(),
                                            contentDescription = "自绘时钟预览",
                                            contentScale = ContentScale.Fit,
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .aspectRatio(720f / 510f),
                                        )
                                    }
                                }
                            }

                            // 拖动焦点时显示十字参考线（参考 HyperAlive 取景交互）
                            if (draggingFocus) {
                                Canvas(modifier = Modifier.fillMaxSize()) {
                                    val cx = size.width * focusXDraft
                                    val cy = size.height * focusYDraft
                                    val dash = PathEffect.dashPathEffect(floatArrayOf(10f, 8f), 0f)
                                    val guide = Color.White.copy(alpha = 0.65f)
                                    drawLine(guide, Offset(cx, 0f), Offset(cx, size.height), strokeWidth = 1.5f, pathEffect = dash)
                                    drawLine(guide, Offset(0f, cy), Offset(size.width, cy), strokeWidth = 1.5f, pathEffect = dash)
                                    drawCircle(guide, radius = 8f, center = Offset(cx, cy), style = Stroke(width = 2f))
                                }
                            }

                            val stateTag = when {
                                !config.aliveEnabled -> "已关闭 Alive"
                                previewFrame.aodAmount > 0.5f -> "息屏 AOD"
                                previewFrame.desktopAmount > 0.5f -> "桌面态"
                                else -> "锁屏态"
                            }
                            Box(
                                modifier = Modifier
                                    .align(Alignment.BottomCenter)
                                    .padding(bottom = 10.dp)
                                    .clip(RoundedCornerShape(50))
                                    .background(Color.Black.copy(alpha = 0.55f))
                                    .padding(horizontal = 10.dp, vertical = 4.dp),
                            ) {
                                Text(
                                    text = if (draggingFocus) "焦点 ${(focusXDraft * 100).roundToInt()}%, ${(focusYDraft * 100).roundToInt()}%"
                                    else "$stateTag · ${"%.2f".format(previewFrame.scale)}x",
                                    fontSize = 11.sp,
                                    color = Color.White,
                                )
                            }
                        }

                        Spacer(Modifier.height(8.dp))
                        Text(
                            text = "在预览框内拖动可调整息屏光圈焦点位置",
                            fontSize = 11.sp,
                            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                        )
                        Spacer(Modifier.height(10.dp))

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            listOf(
                                AliveStateMachine.Scene.AOD to "息屏 AOD",
                                AliveStateMachine.Scene.LOCKSCREEN to "锁屏",
                                AliveStateMachine.Scene.DESKTOP to "桌面",
                            ).forEach { (scene, label) ->
                                SelectableChip(
                                    label = label,
                                    selected = previewScene == scene,
                                    accent = primary,
                                    modifier = Modifier.weight(1f),
                                    onClick = {
                                        playingDemo = false
                                        selectPreviewScene(scene)
                                    },
                                )
                            }
                        }

                        Spacer(Modifier.height(10.dp))

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Button(
                                onClick = {
                                    if (playingDemo) return@Button
                                    playingDemo = true
                                    scope.launch {
                                        try {
                                            selectPreviewScene(AliveStateMachine.Scene.AOD)
                                            delay(950L)
                                            selectPreviewScene(AliveStateMachine.Scene.LOCKSCREEN)
                                            delay(1100L)
                                            selectPreviewScene(AliveStateMachine.Scene.DESKTOP)
                                        } finally {
                                            playingDemo = false
                                        }
                                    }
                                },
                                modifier = Modifier
                                    .weight(1f)
                                    .height(44.dp),
                                cornerRadius = 22.dp,
                                colors = ButtonDefaults.buttonColorsPrimary(),
                            ) {
                                Text(
                                    text = if (playingDemo) "演示息屏 → 锁屏 → 桌面..." else "一键试播三态转场",
                                    fontSize = 14.sp,
                                    color = Color.White,
                                )
                            }
                            Button(
                                onClick = {
                                    focusXDraft = 0.50f
                                    focusYDraft = 0.56f
                                    apertureScaleDraft = 1.00f
                                    saveAndNotify(
                                        config.copy(
                                            aliveFocusX = 0.50f,
                                            aliveFocusY = 0.56f,
                                            aliveApertureScale = 1.00f,
                                        ),
                                        toast = "已重置光圈焦点与大小",
                                    )
                                },
                                modifier = Modifier.height(44.dp),
                                cornerRadius = 22.dp,
                            ) {
                                Text("重置", fontSize = 13.sp)
                            }
                        }
                    }
                }

                // === 组 1：息屏与开屏视觉样式（7 套纯原创 GLSL SDF） ===
                RasterSectionTitle(
                    title = "息屏与开屏样式",
                    helpTitle = "7 套原创程序化 SDF 样式",
                    helpBody = "启航（圆形透镜）、留光（倾角相框）、星月（弯月星芒）、轻启（柔幕轻展）、山脉（层峦光幕）、银河（星河斜带）在息屏时外围为纯正 OLED 黑，亮屏时以 120Hz 爆发铺满全屏并拉焦变清晰；也可随时切回「柔光 · 全屏」。",
                )

                Card(
                    modifier = Modifier.fillMaxWidth(),
                    cornerRadius = 16.dp,
                ) {
                    Column(modifier = Modifier.fillMaxWidth()) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 14.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "启用 Alive 三态一镜到底",
                                    fontSize = 15.sp,
                                    fontWeight = FontWeight.Medium,
                                    color = MiuixTheme.colorScheme.onSurface,
                                )
                                Text(
                                    text = "120Hz 息屏 AOD ↔ 锁屏 ↔ 桌面无缝形变（可与光栅叠加）",
                                    fontSize = 12.sp,
                                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                                )
                            }
                            Switch(
                                checked = config.aliveEnabled,
                                onCheckedChange = { saveAndNotify(config.copy(aliveEnabled = it)) },
                            )
                        }

                        HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp))

                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(16.dp),
                        ) {
                            Text(
                                text = "视觉样式",
                                fontSize = 15.sp,
                                fontWeight = FontWeight.Medium,
                                color = MiuixTheme.colorScheme.onSurface,
                            )
                            Spacer(Modifier.height(10.dp))
                            STYLE_OPTIONS.chunked(2).forEachIndexed { rowIdx, pair ->
                                if (rowIdx > 0) Spacer(Modifier.height(8.dp))
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    pair.forEach { opt ->
                                        SelectableChip(
                                            label = opt.title,
                                            selected = config.aliveMaskStyle == opt.id,
                                            accent = primary,
                                            modifier = Modifier.weight(1f),
                                            onClick = {
                                                saveAndNotify(config.copy(aliveMaskStyle = opt.id))
                                                selectPreviewScene(AliveStateMachine.Scene.AOD)
                                            },
                                        )
                                    }
                                    if (pair.size == 1) Spacer(Modifier.weight(1f))
                                }
                            }
                        }

                        HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp))

                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(16.dp),
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                            ) {
                                Text("光圈大小", fontSize = 14.sp, color = MiuixTheme.colorScheme.onSurface)
                                Text(
                                    "${(apertureScaleDraft * 100f).roundToInt()}%",
                                    fontSize = 13.sp,
                                    color = primary,
                                )
                            }
                            Spacer(Modifier.height(4.dp))
                            InstantGlassSlider(
                                value = apertureScaleDraft,
                                valueRange = 0.65f..1.45f,
                                onValueChange = { apertureScaleDraft = it },
                                onValueChangeFinished = {
                                    saveAndNotify(config.copy(aliveApertureScale = apertureScaleDraft))
                                },
                            )

                            Spacer(Modifier.height(10.dp))
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                            ) {
                                Text("息屏画面亮度", fontSize = 14.sp, color = MiuixTheme.colorScheme.onSurface)
                                Text(
                                    "${(aodBrightnessDraft * 100f).roundToInt()}%",
                                    fontSize = 13.sp,
                                    color = primary,
                                )
                            }
                            Spacer(Modifier.height(4.dp))
                            InstantGlassSlider(
                                value = aodBrightnessDraft,
                                valueRange = 0.08f..0.50f,
                                onValueChange = { aodBrightnessDraft = it },
                                onValueChangeFinished = {
                                    saveAndNotify(config.copy(aliveAodBrightness = aodBrightnessDraft))
                                },
                            )
                            Spacer(Modifier.height(8.dp))
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                AOD_PRESETS.forEach { preset ->
                                    SelectableChip(
                                        label = preset.label,
                                        selected = abs(aodBrightnessDraft - preset.brightness) < 0.025f,
                                        accent = primary,
                                        modifier = Modifier.weight(1f),
                                        onClick = {
                                            aodBrightnessDraft = preset.brightness
                                            saveAndNotify(config.copy(aliveAodBrightness = preset.brightness))
                                        },
                                    )
                                }
                            }

                            Spacer(Modifier.height(12.dp))
                            Text(
                                text = "过渡动画节奏",
                                fontSize = 14.sp,
                                color = MiuixTheme.colorScheme.onSurface,
                            )
                            Spacer(Modifier.height(8.dp))
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                SPEED_OPTIONS.forEach { opt ->
                                    SelectableChip(
                                        label = opt.label,
                                        selected = abs(config.aliveSpeed - opt.speed) < 0.1f,
                                        accent = primary,
                                        modifier = Modifier.weight(1f),
                                        onClick = { saveAndNotify(config.copy(aliveSpeed = opt.speed)) },
                                    )
                                }
                            }
                        }
                    }
                }

                // === 组 2：自绘 Alive 魅族风时钟（开关可控接管模式） ===
                RasterSectionTitle(
                    title = "自绘 Alive 时钟",
                    helpTitle = "开关可控原生时钟接管",
                    helpBody = "开启后 SystemUI 自动隐藏荣耀原生锁屏时钟避免重影，同时由壁纸 GPU 管线与息屏光圈 120Hz 同帧绘制极简魅族风时钟（支持双行堆叠 / 纵向拉伸 / 极简单行、农历与电量胶囊），天然位于锁屏通知、锁屏岛与密码盘下方，零崩溃风险；关闭开关随时恢复荣耀原生时钟。",
                )

                Card(
                    modifier = Modifier.fillMaxWidth(),
                    cornerRadius = 16.dp,
                ) {
                    Column(modifier = Modifier.fillMaxWidth()) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 14.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "启用自绘 Alive 时钟",
                                    fontSize = 15.sp,
                                    fontWeight = FontWeight.Medium,
                                    color = MiuixTheme.colorScheme.onSurface,
                                )
                                Text(
                                    text = "自动隐藏原生时钟防重影，与息屏光圈 120Hz 同步联动",
                                    fontSize = 12.sp,
                                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                                )
                            }
                            Switch(
                                checked = config.aliveClockEnabled,
                                onCheckedChange = { checked ->
                                    saveAndNotify(
                                        config.copy(aliveClockEnabled = checked),
                                        toast = if (checked) "已启用自绘 Alive 时钟（约 2 秒内接管原生时钟）" else "已关闭自绘时钟，恢复荣耀原生时钟",
                                    )
                                },
                            )
                        }

                        if (config.aliveClockEnabled) {
                            HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp))
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(16.dp),
                            ) {
                                Text("排版样式", fontSize = 14.sp, color = MiuixTheme.colorScheme.onSurface)
                                Spacer(Modifier.height(8.dp))
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    CLOCK_STYLE_OPTIONS.forEach { opt ->
                                        SelectableChip(
                                            label = opt.title,
                                            selected = config.aliveClockStyle == opt.id,
                                            accent = primary,
                                            modifier = Modifier.weight(1f),
                                            onClick = { saveAndNotify(config.copy(aliveClockStyle = opt.id)) },
                                        )
                                    }
                                }

                                Spacer(Modifier.height(14.dp))
                                Text("时钟色彩", fontSize = 14.sp, color = MiuixTheme.colorScheme.onSurface)
                                Spacer(Modifier.height(10.dp))
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    CLOCK_SWATCHES.forEach { sw ->
                                        val selected = config.aliveClockColor == sw.argb
                                        Column(
                                            horizontalAlignment = Alignment.CenterHorizontally,
                                            modifier = Modifier.clickable {
                                                saveAndNotify(config.copy(aliveClockColor = sw.argb))
                                            },
                                        ) {
                                            Box(
                                                modifier = Modifier
                                                    .size(34.dp)
                                                    .clip(CircleShape)
                                                    .background(Color(sw.argb))
                                                    .border(
                                                        width = if (selected) 2.5.dp else 1.dp,
                                                        color = if (selected) primary else glassHairlineBorderColor(),
                                                        shape = CircleShape,
                                                    ),
                                            )
                                            Spacer(Modifier.height(4.dp))
                                            Text(
                                                text = sw.label,
                                                fontSize = 11.sp,
                                                color = if (selected) primary else MiuixTheme.colorScheme.onSurfaceVariantSummary,
                                            )
                                        }
                                    }
                                }

                                Spacer(Modifier.height(14.dp))
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                ) {
                                    Text("时钟大小", fontSize = 14.sp, color = MiuixTheme.colorScheme.onSurface)
                                    Text("${(clockScaleDraft * 100f).roundToInt()}%", fontSize = 13.sp, color = primary)
                                }
                                InstantGlassSlider(
                                    value = clockScaleDraft,
                                    valueRange = 0.75f..1.35f,
                                    onValueChange = { clockScaleDraft = it },
                                    onValueChangeFinished = {
                                        saveAndNotify(config.copy(aliveClockScale = clockScaleDraft))
                                    },
                                )

                                Spacer(Modifier.height(8.dp))
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                ) {
                                    Text("字体粗细", fontSize = 14.sp, color = MiuixTheme.colorScheme.onSurface)
                                    Text("${clockWeightDraft.roundToInt()}", fontSize = 13.sp, color = primary)
                                }
                                InstantGlassSlider(
                                    value = clockWeightDraft,
                                    valueRange = 300f..700f,
                                    onValueChange = { clockWeightDraft = it },
                                    onValueChangeFinished = {
                                        saveAndNotify(config.copy(aliveClockWeight = clockWeightDraft.roundToInt()))
                                    },
                                )

                                Spacer(Modifier.height(8.dp))
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                ) {
                                    Text("垂直位置", fontSize = 14.sp, color = MiuixTheme.colorScheme.onSurface)
                                    Text("${(clockOffsetYDraft * 100f).roundToInt()}%", fontSize = 13.sp, color = primary)
                                }
                                InstantGlassSlider(
                                    value = clockOffsetYDraft,
                                    valueRange = 0.10f..0.44f,
                                    onValueChange = { clockOffsetYDraft = it },
                                    onValueChangeFinished = {
                                        saveAndNotify(config.copy(aliveClockOffsetY = clockOffsetYDraft))
                                    },
                                )

                                HorizontalDivider(modifier = Modifier.padding(vertical = 10.dp))

                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(vertical = 6.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Text(
                                        text = "显示农历日期",
                                        fontSize = 14.sp,
                                        color = MiuixTheme.colorScheme.onSurface,
                                        modifier = Modifier.weight(1f),
                                    )
                                    Switch(
                                        checked = config.aliveClockShowLunar,
                                        onCheckedChange = { saveAndNotify(config.copy(aliveClockShowLunar = it)) },
                                    )
                                }

                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(vertical = 6.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Text(
                                        text = "显示极简电量胶囊",
                                        fontSize = 14.sp,
                                        color = MiuixTheme.colorScheme.onSurface,
                                        modifier = Modifier.weight(1f),
                                    )
                                    Switch(
                                        checked = config.aliveClockShowBattery,
                                        onCheckedChange = { saveAndNotify(config.copy(aliveClockShowBattery = it)) },
                                    )
                                }
                            }
                        }
                    }
                }

                // === 组 3：深色随动与桌面体验 ===
                RasterSectionTitle(title = "深色随动与桌面体验")

                Card(
                    modifier = Modifier.fillMaxWidth(),
                    cornerRadius = 16.dp,
                ) {
                    Column(modifier = Modifier.fillMaxWidth()) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 14.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "深色模式智能随动",
                                    fontSize = 15.sp,
                                    fontWeight = FontWeight.Medium,
                                    color = MiuixTheme.colorScheme.onSurface,
                                )
                                Text(
                                    text = "系统切入深色模式时自动柔和压暗与收敛高光，保色不发灰",
                                    fontSize = 12.sp,
                                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                                )
                            }
                            Switch(
                                checked = config.aliveDarkFollow,
                                onCheckedChange = { saveAndNotify(config.copy(aliveDarkFollow = it)) },
                            )
                        }

                        if (config.aliveDarkFollow) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 16.dp)
                                    .padding(bottom = 14.dp),
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                ) {
                                    Text(
                                        text = "压暗强度",
                                        fontSize = 13.sp,
                                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                                    )
                                    Text(
                                        text = "${(darkStrengthDraft * 100f).roundToInt()}%",
                                        fontSize = 13.sp,
                                        color = primary,
                                    )
                                }
                                Spacer(Modifier.height(4.dp))
                                InstantGlassSlider(
                                    value = darkStrengthDraft,
                                    valueRange = 0.10f..0.65f,
                                    onValueChange = { darkStrengthDraft = it },
                                    onValueChangeFinished = {
                                        saveAndNotify(config.copy(aliveDarkStrength = darkStrengthDraft))
                                    },
                                )
                            }
                        }

                        HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp))

                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 14.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "桌面滑屏视差与缩放",
                                    fontSize = 15.sp,
                                    fontWeight = FontWeight.Medium,
                                    color = MiuixTheme.colorScheme.onSurface,
                                )
                                Text(
                                    text = "左右划动桌面与打开/退出应用时细腻跟随位移和景深缩放",
                                    fontSize = 12.sp,
                                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                                )
                            }
                            Switch(
                                checked = config.aliveDesktopParallax,
                                onCheckedChange = { saveAndNotify(config.copy(aliveDesktopParallax = it)) },
                            )
                        }

                        HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp))

                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 14.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "桌面轻度景深虚化",
                                    fontSize = 15.sp,
                                    fontWeight = FontWeight.Medium,
                                    color = MiuixTheme.colorScheme.onSurface,
                                )
                                Text(
                                    text = "GPU FBO 缓存级 Dual-Kawase 虚化，120Hz 解锁零掉帧（锁屏保持清晰）",
                                    fontSize = 12.sp,
                                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                                )
                            }
                            Switch(
                                checked = config.aliveDesktopBlur,
                                onCheckedChange = { saveAndNotify(config.copy(aliveDesktopBlur = it)) },
                            )
                        }

                        if (config.aliveDesktopBlur) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 16.dp)
                                    .padding(bottom = 14.dp),
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                ) {
                                    Text(
                                        text = "桌面柔化程度",
                                        fontSize = 13.sp,
                                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                                    )
                                    Text(
                                        text = "${(blurRadiusDraft * 100f).roundToInt()}%",
                                        fontSize = 13.sp,
                                        color = primary,
                                    )
                                }
                                Spacer(Modifier.height(4.dp))
                                InstantGlassSlider(
                                    value = blurRadiusDraft,
                                    valueRange = 0.10f..1.0f,
                                    onValueChange = { blurRadiusDraft = it },
                                    onValueChangeFinished = {
                                        saveAndNotify(config.copy(aliveDesktopBlurRadius = blurRadiusDraft))
                                    },
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SelectableChip(
    label: String,
    selected: Boolean,
    accent: Color,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    val shape = RoundedCornerShape(12.dp)
    val bg = if (selected) accent.copy(alpha = 0.18f) else MiuixTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f)
    val borderColor = if (selected) accent.copy(alpha = 0.72f) else glassHairlineBorderColor()
    val textColor = if (selected) accent else MiuixTheme.colorScheme.onSurface
    Box(
        modifier = modifier
            .height(38.dp)
            .clip(shape)
            .background(bg)
            .border(1.dp, borderColor, shape)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = label,
            fontSize = 13.sp,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
            color = textColor,
            maxLines = 1,
        )
    }
}
