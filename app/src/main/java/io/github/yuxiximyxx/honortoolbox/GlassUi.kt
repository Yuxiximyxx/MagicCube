package io.github.yuxiximyxx.honortoolbox

import androidx.compose.foundation.ScrollState

import android.content.Context
import android.os.PowerManager
import android.provider.Settings
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.VectorConverter
import androidx.compose.animation.core.VisibilityThreshold
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.GraphicsLayerScope
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.input.pointer.PointerInputChange
import androidx.compose.ui.input.pointer.changedToUpIgnoreConsumed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.util.fastCoerceAtMost
import androidx.compose.ui.util.fastFirstOrNull
import androidx.compose.ui.util.lerp
import com.kyant.backdrop.backdrops.LayerBackdrop
import com.kyant.backdrop.backdrops.layerBackdrop
import com.kyant.backdrop.drawBackdrop
import com.kyant.backdrop.effects.blur
import com.kyant.backdrop.effects.colorControls
import com.kyant.backdrop.effects.lens
import com.kyant.backdrop.highlight.Highlight
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.roundToInt
import kotlin.math.tanh
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.IconButton
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.Switch
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.extended.Back
import top.yukonga.miuix.kmp.icon.extended.Search
import top.yukonga.miuix.kmp.theme.MiuixTheme

/**
 * 液态玻璃共享件（v1.11.30，规范第 9 节落地）：
 *
 * - 材质全应用一套：与悬浮底栏外壳逐参数相同的 LIQUID 链
 *   （饱和 1.5 → 模糊 8dp → 透镜 24/24 带色散 → 高光 0.85
 *   → LIQUID 叠纱），不许另开配方（[liquidGlass]）。
 * - 采样红线（规范 9.1）：玻璃件的采样源只能是不透明的
 *   实色内容。[LocalPageBackdrop] 供的是一层只录了页面
 *   底色的采样层——首页状态大卡采样它，源里永远不含任何
 *   玻璃层本身，杜绝 Marea 隐私页那种玻璃自引用采样。
 *   页面内容采样（底栏、确认弹窗用）由宿主另行录制、且
 *   采样者必须在录制子树之外，不走本 Local。
 * - 顶栏玻璃钮的采样（v1.11.43 修正）：§9.8 渐进模糊落
 *   地后，钮在画面上是坐在模糊带之上的，继续只采平底色
 *   会渲染成与模糊带脱节的实色盘（真机实证）。改采模糊
 *   带的输出（[LocalTopBarBackdrop]，由 TopBarBlurHost
 *   录制下发）：模糊带按 §9.8 不是玻璃层、只是内容层的
 *   模糊呈现，采它等于采内容层，不违反 9.1；钮自身的
 *   液态档参数不变。无模糊带宿主时回落 [LocalPageBackdrop]。
 * - [LocalPageBackdrop] 为 null（玻璃关或宿主未供给）时，
 *   玻璃件一律回退实色/原组件，行为与旧版一致。
 */
val LocalPageBackdrop = compositionLocalOf<LayerBackdrop?> { null }

/**
 * 全局降级状态（v1.13.0，规范 §6.9）：省电模式与减弱动态
 * 两条自动降级路径的唯一开关源。宿主在 ON_RESUME 时调
 * [refresh] 重读（系统开关多半在设置里改、切回来即生效，
 * 不注册广播监听）。玻璃开关关的回退不走这里——那条由
 * 宿主对采样层的供给（[LocalPageBackdrop] 是否为 null）
 * 门控，各玻璃件已有实色回退。
 *
 * - [powerSave]：省电模式下 [liquidGlass] 与底栏药丸关
 *   色散、高光降档，保留模糊与折射（LIQUID 档正常参数
 *   值不动，只在省电时换档）。
 * - [reduceMotion]：系统动画时长缩放为 0（移除动画）时，
 *   玻璃钮拖拽形变停用、浮层进出只走淡入淡出。
 */
object GlassDegrade {
    var powerSave by mutableStateOf(false)
        private set
    var reduceMotion by mutableStateOf(false)
        private set

    fun refresh(context: Context) {
        powerSave = runCatching {
            val pm = context.getSystemService(Context.POWER_SERVICE) as? PowerManager
            pm?.isPowerSaveMode == true
        }.getOrDefault(false)
        reduceMotion = runCatching {
            Settings.Global.getFloat(
                context.contentResolver,
                Settings.Global.ANIMATOR_DURATION_SCALE,
                1f,
            ) == 0f
        }.getOrDefault(false)
    }
}

/**
 * 顶栏渐进模糊带的采样层（v1.11.43）：TopBarBlurHost 把
 * 模糊带的绘制输出录进这只 backdrop 下发给顶栏本体子树，
 * 顶栏玻璃钮经 [topBarGlassBackdrop] 优先采样它。模糊带
 * 不是玻璃层（规范 9.8），其输出完全由内容层决定，采它
 * 不构成玻璃自引用（规范 9.1）。
 */
val LocalTopBarBackdrop = compositionLocalOf<LayerBackdrop?> { null }

/**
 * 顶栏玻璃钮的取样口径（v1.11.43）：玻璃开（[LocalPageBackdrop]
 * 非空）时优先采模糊带输出、让钮融进 §9.8 模糊带；没有
 * 模糊带宿主时回落页面底色层（旧口径）。玻璃关时返回
 * null，钮回退原生形态——玻璃开关的门控仍由宿主对
 * [LocalPageBackdrop] 的供给决定，本函数不绕过它。
 */
@Composable
fun topBarGlassBackdrop(): LayerBackdrop? {
    val pageBackdrop = LocalPageBackdrop.current ?: return null
    return LocalTopBarBackdrop.current ?: pageBackdrop
}

/**
 * 独立 Activity 的玻璃采样供给（v1.11.30）：在内容根部铺
 * 一层只录不透明底色的采样层，并经 [LocalPageBackdrop]
 * 下发给页内玻璃件（顶栏重启钮等）。[backdrop] 为 null
 * （玻璃关）时不录制、下发 null，玻璃件回退原生形态。
 * 采样源只有底色，符合规范 9.1 采样红线。
 */
@Composable
fun GlassBackdropHost(
    backdrop: LayerBackdrop?,
    background: Color,
    content: @Composable () -> Unit,
) {
    Box(modifier = Modifier.fillMaxSize()) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .then(
                    if (backdrop != null) {
                        Modifier.layerBackdrop(backdrop)
                    } else {
                        Modifier
                    },
                )
                .background(background),
        )
        CompositionLocalProvider(LocalPageBackdrop provides backdrop) {
            content()
        }
    }
}

/** LIQUID 档叠纱（与悬浮底栏外壳同值：深 #121212 α0.32 / 浅 #FAFAFA α0.32）。 */
@Composable
fun liquidGlassTint(): Color {
    val dark = MiuixTheme.colorScheme.surfaceContainer.luminance() < 0.5f
    return if (dark) {
        Color(0xFF121212).copy(alpha = 0.32f)
    } else {
        Color(0xFFFAFAFA).copy(alpha = 0.32f)
    }
}

/**
 * LIQUID 档效果链（与悬浮底栏外壳逐参数一致），[tint] 画在
 * 采样纹理之上、内容之下。[layerBlock] 可选地图层变换
 * （玻璃圆钮的拖拽形变用，见 [GlassActionButton]）：作用在
 * 玻璃的绘制图层上，采样源仍是页面底色层、不受影响。
 */
fun Modifier.liquidGlass(
    backdrop: LayerBackdrop,
    shape: Shape,
    tint: Color,
    layerBlock: (GraphicsLayerScope.() -> Unit)? = null,
): Modifier {
    // 省电降档（规范 §6.9）：在组合期读状态订阅变化，省电
    // 时关色散、高光降档，模糊与折射保留；正常档参数不变。
    val powerSave = GlassDegrade.powerSave
    return drawBackdrop(
        backdrop = backdrop,
        shape = { shape },
        effects = {
            colorControls(saturation = 1.5f)
            blur(8.dp.toPx())
            lens(
                refractionHeight = min(24.dp.toPx(), size.minDimension / 2f),
                refractionAmount = min(24.dp.toPx(), size.minDimension),
                chromaticAberration = !powerSave,
            )
        },
        highlight = { Highlight(alpha = if (powerSave) 0.45f else 0.85f) },
        shadow = { null },
        layerBlock = layerBlock,
        onDrawSurface = { drawRect(tint) },
    )
}

/**
 * 拖拽形变状态（v1.11.39）：移植 Marea（Kyant catalog 的
 * InteractiveHighlight 同款参数）——按下时 pressProgress
 * 以 spring(0.5, 300) 涨到 1，拖动时记录指针相对按下点
 * 的偏移 [offset]（位置动画直接 snap 跟手），松手后偏移
 * 以同一弹簧回到按下点、pressProgress 落回 0，形变随之
 * 回弹。只管动画值，手势与图层数学在 [GlassActionButton]。
 */
private class DragDeformState(private val animationScope: CoroutineScope) {
    private val pressSpec = spring<Float>(0.5f, 300f, 0.001f)
    private val positionSpec = spring(0.5f, 300f, Offset.VisibilityThreshold)
    private val pressAnim = Animatable(0f, 0.001f)
    private val positionAnim =
        Animatable(Offset.Zero, Offset.VectorConverter, Offset.VisibilityThreshold)
    private var startPosition = Offset.Zero

    val pressProgress: Float get() = pressAnim.value
    val offset: Offset get() = positionAnim.value - startPosition

    fun press(position: Offset) {
        startPosition = position
        animationScope.launch {
            launch { pressAnim.animateTo(1f, pressSpec) }
            launch { positionAnim.snapTo(startPosition) }
        }
    }

    fun dragTo(position: Offset) {
        animationScope.launch { positionAnim.snapTo(position) }
    }

    fun release() {
        animationScope.launch {
            launch { pressAnim.animateTo(0f, pressSpec) }
            launch { positionAnim.animateTo(startPosition, positionSpec) }
        }
    }
}

/**
 * 单独的悬浮玻璃圆钮（规范 9.2 顶栏动作按钮）：48dp 触控、
 * 玻璃材质与底栏同一套；[backdrop] 为 null 时回退 miuix
 * 原生 IconButton（玻璃关/无采样供给时与旧版一致）。
 * 只做按钮本身，绝不带横贯顶栏。
 *
 * 原地拖拽形变（规范 9.7，v1.11.39 换掉 v1.11.38 的均匀
 * 缩放按压反馈，配方照 Marea 历史页悬浮钮 /
 * LiquidGlassSurface）：钮的布局占位不动，手指在钮上按住
 * 拖动时——按下进度先把钮整体放大（1 + 4dp/高 × 进度），
 * 拖动偏移经 tanh 阻尼换算成微位移（导数 0.05、封顶钮
 * 尺寸，肉眼是「被手指黏住」而非跟着跑），再按偏移方向
 * 做方向性拉伸：沿拖动轴的那一维额外放大
 * （4dp/高 × |cos/sin(方向角) × 该轴偏移/最大边|，另一维
 * 不动），松手弹簧回弹。同一套图层变换同时喂给玻璃底板
 * 的 drawBackdrop layerBlock 与图标层，透镜折射跟着一起
 * 形变。点击在手势里手动判定：总位移超过 touchSlop 视
 * 为拖拽、不触发点击；普通点按照常触发。采样源仍是页面
 * 底色层，形变只作用于绘制图层（红线照旧）。回退路径
 * 的原生 IconButton 自带按压态，不另加。
 */
@Composable
fun GlassActionButton(
    backdrop: LayerBackdrop?,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    // 可选细描边（v1.13.1）：默认关、不波及顶栏钮；回到
    // 顶部钮这类浮在纯黑/纯白底上的玻璃圆钮传入，让轮
    // 廓可辨。描边跟随形变层一起拉伸回弹。
    borderColor: Color? = null,
    content: @Composable () -> Unit,
) {
    if (backdrop == null) {
        IconButton(
            onClick = onClick,
            modifier = modifier.then(
                if (borderColor != null) {
                    Modifier.border(1.dp, borderColor, CircleShape)
                } else {
                    Modifier
                },
            ),
        ) { content() }
        return
    }
    val animationScope = rememberCoroutineScope()
    val deform = remember(animationScope) { DragDeformState(animationScope) }
    // 减弱动态（规范 §6.9）：形变层恒等，按下不放大拉伸，
    // 点击判定照常走下面的手势。
    val reduceMotion = GlassDegrade.reduceMotion
    val deformLayer: GraphicsLayerScope.() -> Unit = deformLayer@{
        if (reduceMotion) return@deformLayer
        val width = size.width
        val height = size.height
        val progress = deform.pressProgress
        val scale = lerp(1f, 1f + 4.dp.toPx() / height, progress)
        val maxOffset = size.minDimension
        val initialDerivative = 0.05f
        val offset = deform.offset
        translationX = maxOffset * tanh(initialDerivative * offset.x / maxOffset)
        translationY = maxOffset * tanh(initialDerivative * offset.y / maxOffset)
        val maxDragScale = 4.dp.toPx() / height
        val offsetAngle = atan2(offset.y, offset.x)
        scaleX = scale +
            maxDragScale * abs(cos(offsetAngle) * offset.x / size.maxDimension) *
            (width / height).fastCoerceAtMost(1f)
        scaleY = scale +
            maxDragScale * abs(sin(offsetAngle) * offset.y / size.maxDimension) *
            (height / width).fastCoerceAtMost(1f)
    }
    Box(
        modifier = modifier
            .size(48.dp)
            .semantics(mergeDescendants = true) {
                role = Role.Button
                onClick { onClick(); true }
            }
            .pointerInput(onClick) {
                awaitEachGesture {
                    val down = awaitFirstDown()
                    down.consume()
                    deform.press(down.position)
                    var dragged = false
                    var lastChange: PointerInputChange? = null
                    while (true) {
                        val event = awaitPointerEvent()
                        val change = event.changes.fastFirstOrNull { it.id == down.id }
                        if (change == null) break
                        lastChange = change
                        if (!change.pressed) break
                        change.consume()
                        deform.dragTo(change.position)
                        if ((change.position - down.position).getDistance() >
                            viewConfiguration.touchSlop
                        ) {
                            dragged = true
                        }
                    }
                    deform.release()
                    if (lastChange?.changedToUpIgnoreConsumed() == true && !dragged) {
                        onClick()
                    }
                }
            },
        contentAlignment = Alignment.Center,
    ) {
        Box(
            modifier = Modifier
                .matchParentSize()
                .liquidGlass(backdrop, CircleShape, liquidGlassTint(), deformLayer)
                .clip(CircleShape),
        )
        if (borderColor != null) {
            Box(
                modifier = Modifier
                    .matchParentSize()
                    .graphicsLayer(deformLayer)
                    .border(1.dp, borderColor, CircleShape),
            )
        }
        Box(
            modifier = Modifier
                .matchParentSize()
                .graphicsLayer(deformLayer),
            contentAlignment = Alignment.Center,
        ) {
            content()
        }
    }
}

/**
 * 液态玻璃确认弹窗（规范 9.2）：宿主层原地浮出的浮层
 * （不走 miuix SuperDialog——0.8.8 的 SuperDialog 只有
 * backgroundColor、没有可注入的采样面，且它渲染在页面
 * Scaffold 的弹层宿主里、落在内容采样子树内，采样页面
 * backdrop 会构成玻璃自引用）。本组件由宿主渲染在录制
 * 子树之外（与悬浮底栏同级），采样宿主录好的页面内容
 * backdrop；[backdrop] 为 null 时回退实色面板。
 *
 * 几何：水平距边 24dp（≥16）、居中浮出（下缘天然在悬浮
 * 底栏之上 ≥16dp）、底下不垫实色带；出现/消失走淡入 +
 * 微缩放过渡（规范 10.3）。弹窗在场时其下方玻璃层由宿主
 * 负责压暗/转实色（见 MainActivity 软重启弹窗的联动）。
 */
@Composable
fun GlassConfirmDialog(
    show: Boolean,
    backdrop: LayerBackdrop?,
    title: String,
    summary: String,
    cancelText: String,
    confirmText: String,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit,
) {
    if (show) {
        BackHandler(onBack = onDismiss)
    }
    // 减弱动态（规范 §6.9）：进出只走淡入淡出，不缩放。
    val reduceMotion = GlassDegrade.reduceMotion
    AnimatedVisibility(
        visible = show,
        enter = if (reduceMotion) fadeIn() else fadeIn() + scaleIn(initialScale = 0.92f),
        exit = if (reduceMotion) fadeOut() else fadeOut() + scaleOut(targetScale = 0.92f),
    ) {
        Box(modifier = Modifier.fillMaxSize()) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = 0.36f))
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = onDismiss,
                    ),
            )
            val shape = RoundedCornerShape(28.dp)
            val dark = MiuixTheme.colorScheme.surfaceContainer.luminance() < 0.5f
            val shadowColor = Color.Black.copy(alpha = if (dark) 0.22f else 0.10f)
            Box(
                modifier = Modifier
                    .align(Alignment.Center)
                    .padding(horizontal = 24.dp)
                    .fillMaxWidth()
                    .shadow(
                        elevation = 10.dp,
                        shape = shape,
                        clip = false,
                        ambientColor = shadowColor,
                        spotColor = shadowColor,
                    )
                    .then(
                        if (backdrop != null) {
                            Modifier
                                .liquidGlass(backdrop, shape, liquidGlassTint())
                                .border(
                                    1.dp,
                                    if (dark) {
                                        Color.White.copy(alpha = 0.10f)
                                    } else {
                                        Color.Black.copy(alpha = 0.07f)
                                    },
                                    shape,
                                )
                        } else {
                            Modifier
                                .background(MiuixTheme.colorScheme.surfaceContainer, shape)
                                .border(
                                    1.dp,
                                    if (dark) {
                                        Color.White.copy(alpha = 0.10f)
                                    } else {
                                        Color.Black.copy(alpha = 0.07f)
                                    },
                                    shape,
                                )
                        },
                    )
                    .clip(shape),
            ) {
                Column(modifier = Modifier.padding(24.dp)) {
                    Text(
                        text = title,
                        fontSize = 20.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = MiuixTheme.colorScheme.onSurface,
                    )
                    Text(
                        text = summary,
                        fontSize = 14.sp,
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                        modifier = Modifier.padding(top = 8.dp),
                    )
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 20.dp),
                    ) {
                        // 规范 11.5：对话框双钮高 48dp、圆角 24dp
                        // 全胶囊、等宽、间距 12dp（不许被 miuix 库
                        // 默认的 40dp 高 / 16dp 圆角带着走）。
                        TextButton(
                            text = cancelText,
                            onClick = onDismiss,
                            modifier = Modifier.weight(1f),
                            cornerRadius = 24.dp,
                            minHeight = 48.dp,
                        )
                        Spacer(Modifier.width(12.dp))
                        TextButton(
                            text = confirmText,
                            onClick = onConfirm,
                            colors = ButtonDefaults.textButtonColorsPrimary(),
                            modifier = Modifier.weight(1f),
                            cornerRadius = 24.dp,
                            minHeight = 48.dp,
                        )
                    }
                }
            }
        }
    }
}
/**
 * 分组小标题·竖条款（v1.11.31，小乐拍板，全应用统一）：取代
 * miuix SmallTitle 的形态——左侧一条 4dp 宽、与字高齐的圆
 * 角竖条（主题 accent 色）落在原 SmallTitle 的左缩进位置，
 * 文字跟在竖条后、间隔 6dp；字色比 SmallTitle 的
 * onBackgroundVariant 提亮一档（onBackground），字重加到
 * Medium。签名与 SmallTitle 对齐（text/modifier/textColor/
 * insideMargin，默认 insideMargin 与 SmallTitleDefaults 一
 * 致的水平 32dp/垂直 8dp，v1.15.1 子页卡边距 12→16dp
 * 同步 +4 与卡内文字对齐），调用点平替、上下节奏不变。
 * 折叠卡的标题行（带条数摘要那种）不是分组小标题，不走
 * 本组件。
 */
@Composable
fun SectionTitle(
    text: String,
    modifier: Modifier = Modifier,
    textColor: Color = MiuixTheme.colorScheme.onBackground,
    insideMargin: PaddingValues = PaddingValues(horizontal = 32.dp, vertical = 8.dp),
) {
    Row(
        modifier = modifier.padding(insideMargin),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier
                .width(4.dp)
                .height(14.dp)
                .clip(RoundedCornerShape(2.dp))
                .background(MiuixTheme.colorScheme.primary),
        )
        Spacer(Modifier.width(6.dp))
        Text(
            text = text,
            fontSize = 14.sp,
            fontWeight = FontWeight.Medium,
            color = textColor,
        )
    }
}

/**
 * 子页返回玻璃钮（v1.11.31）：与顶栏重启钮同款的单独玻璃
 * 圆钮（[GlassActionButton]），图标用 miuix Back（RTL 自
 * 动镜像，与原 BackNavigationIcon 同口径）；无玻璃供给时
 * 回退原生 IconButton，与重启钮的回退行为一致。采样走
 * [topBarGlassBackdrop]：优先采顶栏模糊带输出（v1.11.43）。
 */
@Composable
fun GlassBackButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val layoutDirection = LocalLayoutDirection.current
    GlassActionButton(
        backdrop = topBarGlassBackdrop(),
        onClick = onClick,
        modifier = modifier,
    ) {
        Icon(
            imageVector = MiuixIcons.Back,
            contentDescription = "返回",
            modifier = Modifier
                .size(24.dp)
                .graphicsLayer {
                    if (layoutDirection == LayoutDirection.Rtl) scaleX = -1f
                },
        )
    }
}

/**
 * miuix TopAppBar 槽位专用的返回钮（规范 11.5）：钮体外缘
 * 距屏幕边缘 16dp，与下方卡片的内容边距对齐。miuix 0.8.8
 * 的 TopAppBar / SmallTopAppBar 槽位**没有内置距边**
 * （navigationIconPadding 是 0.9.0 才加的新参数，0.8.8 的
 * 槽位把钮直接放在 x=0）——距边必须由钮自带，不许指望库
 * 槽位（v1.11.41 误按 0.9.x 的 vendored 源码以为库自带
 * 16dp、只动了 SubpageTopBar，真机实证 MiuixPage 系钮体
 * 贴边）。自建顶栏 SubpageTopBar 的距边在其内部，不走
 * 本组件。
 */
@Composable
fun TopBarBackButton(onClick: () -> Unit) {
    Box(modifier = Modifier.padding(start = 16.dp)) {
        GlassBackButton(onClick = onClick)
    }
}

/**
 * miuix TopAppBar 动作区包装（规范 11.5）：右缘距屏幕边缘
 * 16dp、同排动作钮间距 8dp。理由同 [TopBarBackButton]：
 * 0.8.8 的 actions 槽位同样没有内置距边。
 */
@Composable
fun TopBarActions(content: @Composable RowScope.() -> Unit) {
    Row(
        modifier = Modifier.padding(end = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
        content = content,
    )
}

/**
 * 子页统一顶栏（v1.11.31）：取代 miuix SmallTopAppBar。
 * 换掉的原因：0.8.8 的 SmallTopAppBar 把状态栏顶部
 * windowInsets 包进 56dp 的总高上限里扣（heightIn 上限
 * 含 inset padding），内容行只剩约 26dp——48dp 的玻璃
 * 圆钮必然被 clipToBounds 裁掉上沿、且与居中标题不在同
 * 一视觉中线（v1.11.30 真机截图实证：通知中心页重启钮
 * 圆被顶边切角、第一个分组标题被顶栏压住一半）。
 * 本组件几何显式可控：statusBarsPadding 在固定高 56dp
 * 的行之外先吃掉状态栏 inset，行内返回钮/居中标题/动
 * 作区全部垂直居中；Scaffold 量到的顶栏高度 = inset +
 * 56dp，内容顶距自然够。标题字样式与 SmallTopAppBar
 * 同为 textStyles.title3；背景透明（页面底色透出，与
 * 各子页原 color = Transparent 一致）；不带横贯玻璃带，
 * 只有返回/动作两个单独玻璃钮（规范 9.2）。
 */
@Composable
fun SubpageTopBar(
    title: String,
    onBack: (() -> Unit)? = null,
    actions: @Composable RowScope.() -> Unit = {},
) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .statusBarsPadding()
            .height(56.dp),
    ) {
        Text(
            text = title,
            style = MiuixTheme.textStyles.title3,
            color = MiuixTheme.colorScheme.onSurface,
            modifier = Modifier.align(Alignment.Center),
        )
        if (onBack != null) {
            GlassBackButton(
                onClick = onBack,
                modifier = Modifier
                    .align(Alignment.CenterStart)
                    // 规范 11.5：首钮钮体距屏幕边缘 16dp，与下方
                    // 卡片的内容边距对齐成一条线（v1.11.41 的
                    // 12dp 真机仍报太靠两边，小乐点名改 16dp）。
                    .padding(start = 16.dp),
            )
        }
        Row(
            modifier = Modifier
                .align(Alignment.CenterEnd)
                // 规范 11.5：右侧同口径 16dp，同排动作钮间距 8dp。
                .padding(end = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            content = actions,
        )
    }
}

/**
 * 子页统一骨架（v1.11.40，规范 9.8）：[SubpageTopBar] +
 * 顶栏渐进模糊（[BlurTopBarScaffold]）。顶栏总高 = 状态
 * 栏 inset + 56dp，与 SubpageTopBar 自身几何逐值一致
 * （估算即实测）。内容顶部留白经 [content] 的 topPadding
 * 回传，调用方把它放进自己的滚动容器内侧（Column 在
 * verticalScroll 之后加 top padding、LazyColumn 走
 * contentPadding、固定头部页加在根布局上），不许再用
 * Scaffold 的 innerPadding 把视口框在顶栏之下。顶栏里的
 * 玻璃圆钮（返回/重启）保持独立玻璃钮，采样改走宿主下
 * 发的模糊带输出（[topBarGlassBackdrop]，v1.11.43），
 * 钮本身不进渐进模糊的采样源（规范 9.1）。
 * [backgroundColor] 是页面底色（采样源底色与 tint 的基
 * 准色）：独立 Activity 的耳机页传自己的调色板 P.bg。
 */
@Composable
fun SubpageScaffold(
    title: String,
    onBack: (() -> Unit)? = null,
    actions: @Composable RowScope.() -> Unit = {},
    backgroundColor: Color = MiuixTheme.colorScheme.surface,
    content: @Composable (topPadding: Dp) -> Unit,
) {
    BlurTopBarScaffold(
        topBar = {
            SubpageTopBar(title = title, onBack = onBack, actions = actions)
        },
        initialTopBarHeight = statusBarTopInset() + 56.dp,
        backgroundColor = backgroundColor,
        content = content,
    )
}

/**
 * 玻璃胶囊提示（v1.13.0，规范 §6.1 第 8 项）：取代魔方
 * 自身界面进程内的系统黑框 Toast。全局单例状态，任意
 * 调用点 [show] 即可；渲染由宿主层的 [GlassToastHost]
 * 承担（渲染在内容采样子树之外、采样页面内容 backdrop，
 * 与悬浮底栏/确认弹窗同级，采样源不含玻璃层）。
 *
 * 没有渲染宿主在场时（耳机详情等独立 Activity 里复用的
 * 重启钮）[show] 回落系统 Toast，提示不丢失——独立
 * Activity 没有宿主层采样供给，硬上玻璃会违反采样红线。
 * 被 hook 的宿主进程里的 Toast 不走这里、不受影响。
 */
object GlassToast {
    data class Msg(val text: String, val long: Boolean, val seq: Int)

    var current by mutableStateOf<Msg?>(null)
        private set

    private var seq = 0
    private var hostCount = 0

    fun show(text: String, long: Boolean = false, fallback: Context? = null) {
        if (hostCount == 0 && fallback != null) {
            Toast.makeText(
                fallback,
                text,
                if (long) Toast.LENGTH_LONG else Toast.LENGTH_SHORT,
            ).show()
            return
        }
        // 新消息顶掉旧的：序号递增，宿主的自动消失计时按
        // 序号重置，旧计时到点不会误关新消息。
        current = Msg(text, long, ++seq)
    }

    internal fun dismiss(seq: Int) {
        if (current?.seq == seq) current = null
    }

    internal fun hostAttached() {
        hostCount++
    }

    internal fun hostDetached() {
        hostCount = (hostCount - 1).coerceAtLeast(0)
    }
}

/**
 * [GlassToast] 的宿主层渲染：底部居中悬浮胶囊（高约
 * 44dp、全圆角），位置由调用方经 [modifier] 对齐到悬浮
 * 底栏上方（本组件不占满屏、不拦截触摸）。[backdrop]
 * 非空走液态玻璃采样，为 null（玻璃关）回退实色
 * surfaceContainer + 1dp 低对比描边 + 阴影（规范 §6.9）。
 * 淡入 + 微缩放进出（减弱动态时纯淡入淡出），短提示
 * 2.5 秒、长提示 4 秒自动消失。
 */
@Composable
fun GlassToastHost(
    backdrop: LayerBackdrop?,
    modifier: Modifier = Modifier,
) {
    DisposableEffect(Unit) {
        GlassToast.hostAttached()
        onDispose { GlassToast.hostDetached() }
    }
    val msg = GlassToast.current
    // 退场动画期间保留上一条文案，不闪空胶囊。
    var lastMsg by remember { mutableStateOf<GlassToast.Msg?>(null) }
    LaunchedEffect(msg) {
        if (msg != null) lastMsg = msg
    }
    LaunchedEffect(msg?.seq) {
        val shown = msg ?: return@LaunchedEffect
        delay(if (shown.long) 4000L else 2500L)
        GlassToast.dismiss(shown.seq)
    }
    val reduceMotion = GlassDegrade.reduceMotion
    AnimatedVisibility(
        visible = msg != null,
        enter = if (reduceMotion) {
            fadeIn()
        } else {
            fadeIn() + scaleIn(initialScale = 0.92f)
        },
        exit = if (reduceMotion) {
            fadeOut()
        } else {
            fadeOut() + scaleOut(targetScale = 0.95f)
        },
        modifier = modifier,
    ) {
        val shape = RoundedCornerShape(22.dp)
        val dark = MiuixTheme.colorScheme.surfaceContainer.luminance() < 0.5f
        val shadowColor = Color.Black.copy(alpha = if (dark) 0.22f else 0.10f)
        Box(
            modifier = Modifier
                .padding(horizontal = 24.dp)
                .widthIn(max = 340.dp)
                .shadow(
                    elevation = 10.dp,
                    shape = shape,
                    clip = false,
                    ambientColor = shadowColor,
                    spotColor = shadowColor,
                )
                .then(
                    if (backdrop != null) {
                        Modifier.liquidGlass(backdrop, shape, liquidGlassTint())
                    } else {
                        Modifier
                            .background(MiuixTheme.colorScheme.surfaceContainer, shape)
                            .border(
                                1.dp,
                                if (dark) {
                                    Color.White.copy(alpha = 0.10f)
                                } else {
                                    Color.Black.copy(alpha = 0.07f)
                                },
                                shape,
                            )
                    },
                )
                .clip(shape)
                .padding(horizontal = 18.dp, vertical = 11.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = lastMsg?.text.orEmpty(),
                fontSize = 14.sp,
                color = MiuixTheme.colorScheme.onSurface,
            )
        }
    }
}

/**
 * 带问号说明的开关行（规范第 5 节，v1.15.0）：标题旁 ?
 * 图标收解释说明，[summary] 只留状态值（可空）。几何与
 * miuix 开关行同口径：左右 16dp、最小高 56dp、标题
 * 16sp、副标题 13sp 次级色；整行点按与拨开关同效，
 * ? 点按只开说明不拨开关。
 */
@Composable
fun HelpSwitchRow(
    title: String,
    help: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    summary: String? = null,
    enabled: Boolean = true,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 56.dp)
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                enabled = enabled,
            ) { onCheckedChange(!checked) }
            .padding(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = title,
                    fontSize = 16.sp,
                    color = MiuixTheme.colorScheme.onSurface,
                )
                HelpIcon(title = title, body = help)
            }
            if (summary != null) {
                Text(
                    text = summary,
                    fontSize = 13.sp,
                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                )
            }
        }
        Switch(
            checked = checked,
            onCheckedChange = { if (enabled) onCheckedChange(it) },
        )
    }
}

/**
 * 带问号说明的导航/动作行（规范第 5 节）：同
 * [HelpSwitchRow] 几何，行尾由 [endContent] 放箭头/值/
 * 动作钮；[onClick] 为空时整行不可点（? 仍可点）。
 */
@Composable
fun HelpRow(
    title: String,
    help: String,
    summary: String? = null,
    onClick: (() -> Unit)? = null,
    endContent: @Composable () -> Unit = {},
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 56.dp)
            .then(
                if (onClick != null) {
                    Modifier.clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = onClick,
                    )
                } else {
                    Modifier
                },
            )
            .padding(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = title,
                    fontSize = 16.sp,
                    color = MiuixTheme.colorScheme.onSurface,
                )
                HelpIcon(title = title, body = help)
            }
            if (summary != null) {
                Text(
                    text = summary,
                    fontSize = 13.sp,
                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                )
            }
        }
        endContent()
    }
}

/**
 * 通用玻璃对话框注册表（规范第 5 节，v1.15.0）：主界面内
 * 子页弹窗经此注册到宿主层 [GlassDialogHost] 渲染（与
 * [GlassToast]/[GlassHelp] 同模式），采样 contentBackdrop
 * 背后内容、源只含内容层不含底栏、不自引用；无宿主时
 * [GlassDialog] 本地浮出、退采底色层。
 */
object GlassDialogRegistry {
    class Req(
        val seq: Int,
        val title: String?,
        val dismissOnClickOutside: Boolean,
        val onDismiss: () -> Unit,
        val content: @Composable () -> Unit,
    )

    var current by mutableStateOf<Req?>(null)
        private set

    private var seq = 0
    private var hostCount = 0

    val hostPresent: Boolean get() = hostCount > 0

    internal fun register(
        title: String?,
        dismissOnClickOutside: Boolean,
        onDismiss: () -> Unit,
        content: @Composable () -> Unit,
    ): Int {
        val id = ++seq
        current = Req(id, title, dismissOnClickOutside, onDismiss, content)
        return id
    }

    internal fun update(
        id: Int,
        title: String?,
        dismissOnClickOutside: Boolean,
        onDismiss: () -> Unit,
        content: @Composable () -> Unit,
    ) {
        if (current?.seq == id) {
            current = Req(id, title, dismissOnClickOutside, onDismiss, content)
        }
    }

    internal fun unregister(id: Int) {
        if (current?.seq == id) current = null
    }

    internal fun hostAttached() {
        hostCount++
    }

    internal fun hostDetached() {
        hostCount = (hostCount - 1).coerceAtLeast(0)
    }
}

/**
 * 通用玻璃对话框（规范第 5 节，v1.15.0）：替代 miuix
 * SuperDialog / WindowDialog 的实色面。原地浮出、居中、
 * 四周悬浮距边 24dp、圆角 28 与确认弹窗同款，材质真
 * 液态玻璃 + 1dp 细描边；宿主在场时注册到宿主层采
 * contentBackdrop 背后内容，无宿主（独立 Activity）时
 * 本地浮出退采 [LocalPageBackdrop] 底色层；玻璃关回退
 * 实色 + 描边（§6.9）。弹窗内输入框/按钮落在清晰层
 * 上。点外/返回关闭，[dismissOnClickOutside] 为 false
 * 时只走返回与内容按钮。
 */
@Composable
fun GlassDialog(
    show: Boolean,
    title: String? = null,
    onDismiss: () -> Unit,
    dismissOnClickOutside: Boolean = true,
    content: @Composable () -> Unit,
) {
    if (GlassDialogRegistry.hostPresent) {
        var reqId by remember { mutableStateOf<Int?>(null) }
        SideEffect {
            if (show) {
                val id = reqId
                if (id == null) {
                    reqId = GlassDialogRegistry.register(
                        title, dismissOnClickOutside, onDismiss, content,
                    )
                } else {
                    GlassDialogRegistry.update(
                        id, title, dismissOnClickOutside, onDismiss, content,
                    )
                }
            } else {
                reqId?.let { GlassDialogRegistry.unregister(it) }
                reqId = null
            }
        }
        DisposableEffect(Unit) {
            onDispose { reqId?.let { GlassDialogRegistry.unregister(it) } }
        }
        return
    }
    GlassDialogSurface(
        show = show,
        title = title,
        backdrop = LocalPageBackdrop.current,
        onDismiss = onDismiss,
        dismissOnClickOutside = dismissOnClickOutside,
        content = content,
    )
}

/** [GlassDialog] 的宿主层渲染（与确认弹窗/底栏同级）。 */
@Composable
fun GlassDialogHost(backdrop: LayerBackdrop?) {
    DisposableEffect(Unit) {
        GlassDialogRegistry.hostAttached()
        onDispose { GlassDialogRegistry.hostDetached() }
    }
    val req = GlassDialogRegistry.current
    var lastReq by remember { mutableStateOf<GlassDialogRegistry.Req?>(null) }
    LaunchedEffect(req) {
        if (req != null) lastReq = req
    }
    val shown = req ?: lastReq
    GlassDialogSurface(
        show = req != null,
        title = shown?.title,
        backdrop = backdrop,
        onDismiss = { shown?.onDismiss?.invoke() },
        dismissOnClickOutside = shown?.dismissOnClickOutside ?: true,
    ) {
        shown?.content?.invoke()
    }
}

@Composable
private fun GlassDialogSurface(
    show: Boolean,
    title: String?,
    backdrop: LayerBackdrop?,
    onDismiss: () -> Unit,
    dismissOnClickOutside: Boolean,
    content: @Composable () -> Unit,
) {
    if (show) {
        BackHandler(onBack = onDismiss)
    }
    val reduceMotion = GlassDegrade.reduceMotion
    AnimatedVisibility(
        visible = show,
        enter = if (reduceMotion) fadeIn() else fadeIn() + scaleIn(initialScale = 0.92f),
        exit = if (reduceMotion) fadeOut() else fadeOut() + scaleOut(targetScale = 0.92f),
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .imePadding(),
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = 0.36f))
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                    ) {
                        if (dismissOnClickOutside) onDismiss()
                    },
            )
            val shape = RoundedCornerShape(28.dp)
            val dark = MiuixTheme.colorScheme.surfaceContainer.luminance() < 0.5f
            val shadowColor = Color.Black.copy(alpha = if (dark) 0.22f else 0.10f)
            Box(
                modifier = Modifier
                    .align(Alignment.Center)
                    .padding(horizontal = 24.dp, vertical = 24.dp)
                    .fillMaxWidth()
                    .heightIn(max = 560.dp)
                    .shadow(
                        elevation = 10.dp,
                        shape = shape,
                        clip = false,
                        ambientColor = shadowColor,
                        spotColor = shadowColor,
                    )
                    .then(
                        if (backdrop != null) {
                            Modifier
                                .liquidGlass(backdrop, shape, liquidGlassTint())
                                .border(
                                    1.dp,
                                    if (dark) {
                                        Color.White.copy(alpha = 0.10f)
                                    } else {
                                        Color.Black.copy(alpha = 0.07f)
                                    },
                                    shape,
                                )
                        } else {
                            Modifier
                                .background(MiuixTheme.colorScheme.surfaceContainer, shape)
                                .border(
                                    1.dp,
                                    if (dark) {
                                        Color.White.copy(alpha = 0.10f)
                                    } else {
                                        Color.Black.copy(alpha = 0.07f)
                                    },
                                    shape,
                                )
                        },
                    )
                    .clip(shape),
            ) {
                Column(
                    modifier = Modifier
                        .verticalScroll(rememberScrollState())
                        .padding(24.dp),
                ) {
                    if (title != null) {
                        Text(
                            text = title,
                            fontSize = 20.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = MiuixTheme.colorScheme.onSurface,
                            modifier = Modifier.padding(bottom = 12.dp),
                        )
                    }
                    content()
                }
            }
        }
    }
}

/**
 * 单选行（规范 §4.3/第 5 节，v1.15.0）：替代 miuix
 * SuperDropdown 的实色弹出列表——行尾显示当前值，点行
 * 浮出玻璃单选弹窗（竖排勾选行、选中行尾主色对勾）。
 * [help] 非空时解释说明收进标题旁 ?（规范第 5 节），
 * [summary] 只留状态值；[help] 默认空，旧调用不变。
 */
@Composable
fun GlassChoiceRow(
    title: String,
    items: List<String>,
    selectedIndex: Int,
    onSelectedIndexChange: (Int) -> Unit,
    summary: String? = null,
    help: String? = null,
    startContent: @Composable () -> Unit = {},
) {
    var show by remember { mutableStateOf(false) }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 56.dp)
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
            ) { show = true }
            .padding(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        startContent()
        Column(modifier = Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = title,
                    fontSize = 16.sp,
                    color = MiuixTheme.colorScheme.onSurface,
                )
                if (help != null) {
                    HelpIcon(title = title, body = help)
                }
            }
            if (summary != null) {
                Text(
                    text = summary,
                    fontSize = 13.sp,
                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                )
            }
        }
        Text(
            text = items.getOrNull(selectedIndex).orEmpty(),
            fontSize = 14.sp,
            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
        )
        Text(
            text = " ›",
            fontSize = 16.sp,
            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
        )
    }
    GlassDialog(
        show = show,
        title = title,
        onDismiss = { show = false },
    ) {
        Column {
            items.forEachIndexed { index, label ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                        ) {
                            onSelectedIndexChange(index)
                            show = false
                        }
                        .padding(vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = label,
                        fontSize = 16.sp,
                        color = MiuixTheme.colorScheme.onSurface,
                        modifier = Modifier.weight(1f),
                    )
                    if (index == selectedIndex) {
                        Text(
                            text = "✓",
                            fontSize = 16.sp,
                            color = MiuixTheme.colorScheme.primary,
                        )
                    }
                }
            }
        }
    }
}

/**
 * 问号说明（规范第 5 节，v1.15.0）：设置项的解释说明收进
 * 标题旁 ? 图标，副标题只留状态值；点 ? 由宿主层
 * [GlassHelpHost] 浮出说明弹窗（四周悬浮、左对齐、无
 * 「知道了」按钮、点外/返回关闭），材质与软重启确认弹窗
 * 同款真液态玻璃（采 contentBackdrop，源只含内容层）。
 * 调用点 [show] 即可，渲染在内容采样子树之外（与
 * [GlassToast] 同模式）；无宿主在场（独立 Activity）时
 * [HelpIcon] 回落本地同形态弹窗、采 [LocalPageBackdrop]
 * 底色层（无供给则实色），说明不丢失。
 */
object GlassHelp {
    data class Msg(val title: String, val body: String, val seq: Int)

    var current by mutableStateOf<Msg?>(null)
        private set

    private var seq = 0
    private var hostCount = 0

    val hostPresent: Boolean get() = hostCount > 0

    fun show(title: String, body: String) {
        current = Msg(title, body, ++seq)
    }

    internal fun dismiss() {
        current = null
    }

    internal fun hostAttached() {
        hostCount++
    }

    internal fun hostDetached() {
        hostCount = (hostCount - 1).coerceAtLeast(0)
    }
}

/** 说明弹窗本体：左对齐标题+正文，无按钮，点外关闭。 */
@Composable
private fun GlassHelpDialog(
    msg: GlassHelp.Msg?,
    backdrop: LayerBackdrop?,
    onDismiss: () -> Unit,
) {
    if (msg != null) {
        BackHandler(onBack = onDismiss)
    }
    var lastMsg by remember { mutableStateOf<GlassHelp.Msg?>(null) }
    LaunchedEffect(msg) {
        if (msg != null) lastMsg = msg
    }
    val reduceMotion = GlassDegrade.reduceMotion
    AnimatedVisibility(
        visible = msg != null,
        enter = if (reduceMotion) fadeIn() else fadeIn() + scaleIn(initialScale = 0.92f),
        exit = if (reduceMotion) fadeOut() else fadeOut() + scaleOut(targetScale = 0.92f),
    ) {
        Box(modifier = Modifier.fillMaxSize()) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = 0.36f))
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = onDismiss,
                    ),
            )
            val shape = RoundedCornerShape(28.dp)
            val dark = MiuixTheme.colorScheme.surfaceContainer.luminance() < 0.5f
            val shadowColor = Color.Black.copy(alpha = if (dark) 0.22f else 0.10f)
            Box(
                modifier = Modifier
                    .align(Alignment.Center)
                    .padding(horizontal = 24.dp)
                    .fillMaxWidth()
                    .shadow(
                        elevation = 10.dp,
                        shape = shape,
                        clip = false,
                        ambientColor = shadowColor,
                        spotColor = shadowColor,
                    )
                    .then(
                        if (backdrop != null) {
                            Modifier
                                .liquidGlass(backdrop, shape, liquidGlassTint())
                                .border(
                                    1.dp,
                                    if (dark) {
                                        Color.White.copy(alpha = 0.10f)
                                    } else {
                                        Color.Black.copy(alpha = 0.07f)
                                    },
                                    shape,
                                )
                        } else {
                            Modifier
                                .background(MiuixTheme.colorScheme.surfaceContainer, shape)
                                .border(
                                    1.dp,
                                    if (dark) {
                                        Color.White.copy(alpha = 0.10f)
                                    } else {
                                        Color.Black.copy(alpha = 0.07f)
                                    },
                                    shape,
                                )
                        },
                    )
                    .clip(shape),
            ) {
                Column(modifier = Modifier.padding(24.dp)) {
                    Text(
                        text = lastMsg?.title.orEmpty(),
                        fontSize = 20.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = MiuixTheme.colorScheme.onSurface,
                    )
                    Text(
                        text = lastMsg?.body.orEmpty(),
                        fontSize = 14.sp,
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                        modifier = Modifier.padding(top = 8.dp),
                    )
                }
            }
        }
    }
}

/** [GlassHelp] 的宿主层渲染（与确认弹窗/底栏同级）。 */
@Composable
fun GlassHelpHost(backdrop: LayerBackdrop?) {
    DisposableEffect(Unit) {
        GlassHelp.hostAttached()
        onDispose { GlassHelp.hostDetached() }
    }
    GlassHelpDialog(
        msg = GlassHelp.current,
        backdrop = backdrop,
        onDismiss = { GlassHelp.dismiss() },
    )
}

/**
 * 标题旁 ? 图标（规范第 5 节）：次级色描边圆圈 + ?，
 * 触控区 40dp、视觉圆 18dp。宿主在场时走 [GlassHelp]
 * 宿主弹窗（真玻璃采内容层）；无宿主时本地浮出同形态
 * 弹窗（采底色层/实色回退）。
 */
@Composable
fun HelpIcon(title: String, body: String, modifier: Modifier = Modifier) {
    var localShow by remember { mutableStateOf(false) }
    Box(
        modifier = modifier
            .size(40.dp)
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
            ) {
                if (GlassHelp.hostPresent) {
                    GlassHelp.show(title, body)
                } else {
                    localShow = true
                }
            }
            .semantics {
                role = Role.Button
                onClick(label = "查看${title}说明") { true }
            },
        contentAlignment = Alignment.Center,
    ) {
        Box(
            modifier = Modifier
                .size(18.dp)
                .border(
                    1.dp,
                    MiuixTheme.colorScheme.onSurfaceVariantSummary,
                    CircleShape,
                ),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = "?",
                fontSize = 12.sp,
                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
            )
        }
    }
    if (localShow) {
        GlassHelpDialog(
            msg = GlassHelp.Msg(title, body, 0),
            backdrop = LocalPageBackdrop.current,
            onDismiss = { localShow = false },
        )
    }
}

/**
 * 悬浮筛选胶囊行（v1.13.0 立于宿主、v1.14.0 抽共享件）：
 * 横向可滚的一排胶囊，[onSearch] 非空时行首多一枚搜索
 * 胶囊（系统/应用总览页用），其余胶囊是分组/页面锚点
 * （点按跳转、选中态跟随）。玻璃采样由调用方供给
 * [backdrop]：宿主层浮层采 contentBackdrop，子页内浮层
 * 采 [LocalPageBackdrop] 底色层（与顶栏钮同口径，源里
 * 只有不透明底色、不含玻璃层，采样红线照旧）；为 null
 * （玻璃关）回退实色 surfaceContainer + 1dp 描边（规范
 * §6.9）。选中态主色填充白字，未选中玻璃/实色 +
 * onSurface 字 + 细描边（v1.13.1 黑盘修复同款）。
 *
 * 自动横滚（v1.14.0）：选中项变化时把选中胶囊滚进完整
 * 可见（靠边留 16dp 边距）；用户手指正在横滑本行、或
 * 刚松手 800ms 内不抢滚动（本次跳过，下次选中变化再
 * 滚）；减弱动态时直达不动画。行 scrollState 按
 * [labels] 记——切 tab 标签集变化即重置，不带旧偏移。
 */
@Composable
fun FloatingFilterChips(
    backdrop: LayerBackdrop?,
    labels: List<String>,
    selectedLabel: String,
    onSelect: (String) -> Unit,
    onSearch: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    val scrollState = remember(labels) { androidx.compose.foundation.ScrollState(0) }
    // 每枚胶囊在行内容坐标里的起止 x（onGloballyPositioned
    // 的 positionInParent，含行首 16dp 内边距），自动横滚
    // 的目标计算用。
    val chipBounds = remember(labels) { mutableStateMapOf<String, IntRange>() }
    var viewportWidth by remember(labels) { mutableStateOf(0) }
    val density = LocalDensity.current
    // 用户横滑守卫：isScrollInProgress 且非程序滚动时记下
    // 最后交互时刻，自动横滚避开这段时间。
    var programmaticScroll by remember(labels) { mutableStateOf(false) }
    var lastUserScrollAt by remember(labels) { mutableStateOf(0L) }
    LaunchedEffect(scrollState) {
        snapshotFlow { scrollState.isScrollInProgress }.collect { scrolling ->
            if (scrolling && !programmaticScroll) {
                lastUserScrollAt = System.currentTimeMillis()
            }
        }
    }
    val selectedBounds = chipBounds[selectedLabel]
    LaunchedEffect(selectedLabel, selectedBounds, viewportWidth) {
        val bounds = selectedBounds ?: return@LaunchedEffect
        if (viewportWidth <= 0) return@LaunchedEffect
        if (System.currentTimeMillis() - lastUserScrollAt < 800L) {
            return@LaunchedEffect
        }
        val margin = with(density) { 16.dp.roundToPx() }
        val scroll = scrollState.value
        val target = when {
            bounds.first - margin < scroll -> bounds.first - margin
            bounds.last + margin > scroll + viewportWidth ->
                bounds.last + margin - viewportWidth
            else -> return@LaunchedEffect
        }.coerceIn(0, scrollState.maxValue)
        if (target == scroll) return@LaunchedEffect
        programmaticScroll = true
        try {
            if (GlassDegrade.reduceMotion) {
                scrollState.scrollTo(target)
            } else {
                scrollState.animateScrollTo(target)
            }
        } finally {
            programmaticScroll = false
        }
    }
    Row(
        modifier = modifier
            .fillMaxWidth()
            .onSizeChanged { viewportWidth = it.width }
            .horizontalScroll(scrollState)
            .padding(horizontal = 16.dp, vertical = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (onSearch != null) {
            FilterChip(
                backdrop = backdrop,
                selected = false,
                onClick = onSearch,
            ) {
                Icon(
                    imageVector = MiuixIcons.Search,
                    contentDescription = null,
                    tint = MiuixTheme.colorScheme.onSurface,
                    modifier = Modifier.size(18.dp),
                )
                Spacer(Modifier.width(6.dp))
                Text(
                    text = "搜索",
                    fontSize = 14.sp,
                    color = MiuixTheme.colorScheme.onSurface,
                )
            }
        }
        labels.forEach { label ->
            val selected = label == selectedLabel
            FilterChip(
                backdrop = backdrop,
                selected = selected,
                onClick = { onSelect(label) },
                modifier = Modifier.onGloballyPositioned { coords ->
                    val start = coords.positionInParent().x.roundToInt()
                    chipBounds[label] = start..(start + coords.size.width)
                },
            ) {
                Text(
                    text = label,
                    fontSize = 14.sp,
                    fontWeight = if (selected) FontWeight.Medium else FontWeight.Normal,
                    color = if (selected) {
                        Color.White
                    } else {
                        MiuixTheme.colorScheme.onSurface
                    },
                )
            }
        }
    }
}

/**
 * 长子页分组胶囊行（规范 §6.10，v1.15.0）：多分组长页的
 * 底部悬浮锚点导航，点按滚到对应分组标题，选中态跟随
 * 当前首个可见 item 所在的分组（滚到底选中最后一组）。
 * [anchors] 是「标签 to LazyColumn item index」；调用方
 * 负责让内容底部多留 48dp（胶囊高 36 + 间距 12），最后
 * 一组能滚出胶囊行遮挡。位置：悬浮底栏形态下
 * [bottomInset] 已含栏高 68 + 距底 16 + 呼吸 16 + 导航
 * inset，胶囊下缘落在底栏上方 12dp（= bottomInset - 4，
 * 再扣行内 6dp 阴影呼吸）；贴底栏形态 [bottomInset] 为
 * 0，按导航 inset + NavigationBar 64 + 12 兜底。键盘
 * 弹起、说明弹窗或通用对话框在场时隐藏（§6.10，不与
 * 弹窗叠第三层玻璃）。采样采 [LocalPageBackdrop] 底色
 * 层（子页在宿主内容录制子树内、采内容采样会自引用，
 * 与通知中心页胶囊同口径）；玻璃关回退实色 + 描边。
 * 滚动目标带负偏移，让分组标题停在顶栏模糊带下沿之
 * 下而不是钻进带里；减弱动态时直达不动画。
 */
@Composable
fun LazyCapsuleRow(
    listState: LazyListState,
    anchors: List<Pair<String, Int>>,
    bottomInset: Dp,
    modifier: Modifier = Modifier,
    visible: Boolean = true,
) {
    if (anchors.size < 2) return
    val density = LocalDensity.current
    val scope = rememberCoroutineScope()
    val imeVisible = WindowInsets.ime.getBottom(density) > 0
    val overlayVisible = visible && !imeVisible &&
        GlassHelp.current == null && GlassDialogRegistry.current == null
    val selectedLabel by remember(listState, anchors) {
        derivedStateOf {
            val first = listState.firstVisibleItemIndex
            val total = listState.layoutInfo.totalItemsCount
            if (total > 0 && !listState.canScrollForward && first > 0) {
                anchors.last().first
            } else {
                anchors.lastOrNull { it.second <= first }?.first
                    ?: anchors.first().first
            }
        }
    }
    val navBottom = WindowInsets.navigationBars
        .asPaddingValues().calculateBottomPadding()
    val chipRowBottom = if (bottomInset > 0.dp) {
        bottomInset - 4.dp
    } else {
        navBottom + 76.dp
    }
    AnimatedVisibility(
        visible = overlayVisible,
        enter = if (GlassDegrade.reduceMotion) {
            fadeIn()
        } else {
            fadeIn() + scaleIn(initialScale = 0.94f)
        },
        exit = if (GlassDegrade.reduceMotion) {
            fadeOut()
        } else {
            fadeOut() + scaleOut(targetScale = 0.94f)
        },
        modifier = modifier
            .fillMaxWidth()
            .padding(bottom = (chipRowBottom - 6.dp).coerceAtLeast(0.dp)),
    ) {
        FloatingFilterChips(
            backdrop = LocalPageBackdrop.current,
            labels = anchors.map { it.first },
            selectedLabel = selectedLabel,
            onSelect = { label ->
                val target = anchors.firstOrNull { it.first == label }?.second
                    ?: return@FloatingFilterChips
                scope.launch {
                    val offset = with(density) { -112.dp.roundToPx() }
                    if (GlassDegrade.reduceMotion) {
                        listState.scrollToItem(target, offset)
                    } else {
                        listState.animateScrollToItem(target, offset)
                    }
                }
            },
        )
    }
}

/**
 * 长子页分组胶囊行（Column + verticalScroll 版，规范
 * §6.10，v1.15.0）：与 [LazyCapsuleRow] 同口径，锚点是
 * 「标签 to 滚动内容坐标里的目标 y（px）」，由调用方按
 * 分组标题位置实测回填；选中态跟随滚动位置（滚到底选
 * 中最后一组），键盘/说明/对话框在场时隐藏，采样采
 * [LocalPageBackdrop] 底色层。调用方负责内容底部多留
 * 48dp 给胶囊行让位。
 */
@Composable
fun ScrollCapsuleRow(
    scrollState: ScrollState,
    anchors: List<Pair<String, Int>>,
    bottomInset: Dp,
    modifier: Modifier = Modifier,
    visible: Boolean = true,
) {
    if (anchors.size < 2) return
    val density = LocalDensity.current
    val scope = rememberCoroutineScope()
    val imeVisible = WindowInsets.ime.getBottom(density) > 0
    val overlayVisible = visible && !imeVisible &&
        GlassHelp.current == null && GlassDialogRegistry.current == null
    val selectedLabel by remember(scrollState, anchors) {
        derivedStateOf {
            val scroll = scrollState.value
            if (scrollState.maxValue in 1..(scroll + 8)) {
                anchors.last().first
            } else {
                anchors.lastOrNull { it.second <= scroll + 8 }?.first
                    ?: anchors.first().first
            }
        }
    }
    val navBottom = WindowInsets.navigationBars
        .asPaddingValues().calculateBottomPadding()
    val chipRowBottom = if (bottomInset > 0.dp) {
        bottomInset - 4.dp
    } else {
        navBottom + 76.dp
    }
    AnimatedVisibility(
        visible = overlayVisible,
        enter = if (GlassDegrade.reduceMotion) {
            fadeIn()
        } else {
            fadeIn() + scaleIn(initialScale = 0.94f)
        },
        exit = if (GlassDegrade.reduceMotion) {
            fadeOut()
        } else {
            fadeOut() + scaleOut(targetScale = 0.94f)
        },
        modifier = modifier
            .fillMaxWidth()
            .padding(bottom = (chipRowBottom - 6.dp).coerceAtLeast(0.dp)),
    ) {
        FloatingFilterChips(
            backdrop = LocalPageBackdrop.current,
            labels = anchors.map { it.first },
            selectedLabel = selectedLabel,
            onSelect = { label ->
                val target = anchors.firstOrNull { it.first == label }?.second
                    ?: return@FloatingFilterChips
                scope.launch {
                    if (GlassDegrade.reduceMotion) {
                        scrollState.scrollTo(target)
                    } else {
                        scrollState.animateScrollTo(target)
                    }
                }
            },
        )
    }
}

/** 单枚筛选胶囊：高 36dp、全圆角、内边距 14dp（规范 §6.1 第 6 项几何）。 */
@Composable
fun FilterChip(
    backdrop: LayerBackdrop?,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable RowScope.() -> Unit,
) {
    val shape = RoundedCornerShape(18.dp)
    val dark = MiuixTheme.colorScheme.surfaceContainer.luminance() < 0.5f
    val shadowColor = Color.Black.copy(alpha = if (dark) 0.22f else 0.10f)
    val borderColor = if (dark) {
        Color.White.copy(alpha = 0.12f)
    } else {
        Color.Black.copy(alpha = 0.08f)
    }
    Row(
        modifier = modifier
            .height(36.dp)
            .shadow(
                elevation = 6.dp,
                shape = shape,
                clip = false,
                ambientColor = shadowColor,
                spotColor = shadowColor,
            )
            .then(
                when {
                    selected -> Modifier.background(
                        MiuixTheme.colorScheme.primary,
                        shape,
                    )
                    // 未选中玻璃胶囊在纯黑底上轮廓弱，加与
                    // 回到顶部钮同款细描边（v1.13.1）；选中
                    // 态主色填充不加，实色回退同款描边。
                    backdrop != null -> Modifier
                        .liquidGlass(
                            backdrop,
                            shape,
                            liquidGlassTint(),
                        )
                        .border(1.dp, borderColor, shape)
                    else -> Modifier
                        .background(MiuixTheme.colorScheme.surfaceContainer, shape)
                        .border(1.dp, borderColor, shape)
                },
            )
            .clip(shape)
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = LocalIndication.current,
                onClick = onClick,
            )
            .padding(horizontal = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        content = content,
    )
}
