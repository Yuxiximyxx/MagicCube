package io.github.yuxiximyxx.honortoolbox

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.kyant.backdrop.backdrops.LayerBackdrop
import com.kyant.backdrop.backdrops.layerBackdrop
import com.kyant.backdrop.drawBackdrop
import com.kyant.backdrop.effects.blur
import com.kyant.backdrop.effects.colorControls
import com.kyant.backdrop.effects.lens
import com.kyant.backdrop.highlight.Highlight
import kotlin.math.min
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.IconButton
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.extended.Back
import top.yukonga.miuix.kmp.theme.MiuixTheme

/**
 * 液态玻璃共享件（v1.11.30，规范第 9 节落地）：
 *
 * - 材质全应用一套：与悬浮底栏外壳逐参数相同的 LIQUID 链
 *   （饱和 1.5 → 模糊 8dp → 透镜 24/24 带色散 → 高光 0.85
 *   → LIQUID 叠纱），不许另开配方（[liquidGlass]）。
 * - 采样红线（规范 9.1）：玻璃件的采样源只能是不透明的
 *   实色内容。[LocalPageBackdrop] 供的是一层只录了页面
 *   底色的采样层——首页状态大卡与顶栏玻璃钮采样它，源里
 *   永远不含任何玻璃层本身，杜绝 Marea 隐私页那种玻璃
 *   自引用采样。页面内容采样（底栏、确认弹窗用）由宿主
 *   另行录制、且采样者必须在录制子树之外，不走本 Local。
 * - [LocalPageBackdrop] 为 null（玻璃关或宿主未供给）时，
 *   玻璃件一律回退实色/原组件，行为与旧版一致。
 */
val LocalPageBackdrop = compositionLocalOf<LayerBackdrop?> { null }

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

/** LIQUID 档效果链（与悬浮底栏外壳逐参数一致），[tint] 画在采样纹理之上、内容之下。 */
fun Modifier.liquidGlass(
    backdrop: LayerBackdrop,
    shape: Shape,
    tint: Color,
): Modifier = drawBackdrop(
    backdrop = backdrop,
    shape = { shape },
    effects = {
        colorControls(saturation = 1.5f)
        blur(8.dp.toPx())
        lens(
            refractionHeight = min(24.dp.toPx(), size.minDimension / 2f),
            refractionAmount = min(24.dp.toPx(), size.minDimension),
            chromaticAberration = true,
        )
    },
    highlight = { Highlight(alpha = 0.85f) },
    shadow = { null },
    onDrawSurface = { drawRect(tint) },
)

/**
 * 单独的悬浮玻璃圆钮（规范 9.2 顶栏动作按钮）：48dp 触控、
 * 玻璃材质与底栏同一套；[backdrop] 为 null 时回退 miuix
 * 原生 IconButton（玻璃关/无采样供给时与旧版一致）。
 * 只做按钮本身，绝不带横贯顶栏。
 *
 * 按压反馈（规范 9.7，v1.11.38）：本钮是固定钮、不可拖
 * 动，不做拖拽形变；只补轻量按压反馈——按下整体微缩到
 * 0.88、松手弹簧回弹，与拖拽形变分开。缩放走
 * graphicsLayer 只作用于渲染层，48dp 占位尺寸不变；采
 * 样源仍是页面底色层，缩放不影响采样（红线照旧）。回
 * 退路径的原生 IconButton 自带按压态，不另加。
 */
@Composable
fun GlassActionButton(
    backdrop: LayerBackdrop?,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    if (backdrop == null) {
        IconButton(onClick = onClick, modifier = modifier) { content() }
        return
    }
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()
    val pressScale by animateFloatAsState(
        targetValue = if (pressed) 0.88f else 1f,
        animationSpec = spring(dampingRatio = 0.55f, stiffness = 600f),
        label = "glassActionPressScale",
    )
    Box(
        modifier = modifier
            .size(48.dp)
            .graphicsLayer {
                scaleX = pressScale
                scaleY = pressScale
            }
            .liquidGlass(backdrop, CircleShape, liquidGlassTint())
            .clip(CircleShape)
            .clickable(
                interactionSource = interactionSource,
                indication = LocalIndication.current,
                onClick = onClick,
            ),
        contentAlignment = Alignment.Center,
    ) {
        content()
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
    AnimatedVisibility(
        visible = show,
        enter = fadeIn() + scaleIn(initialScale = 0.92f),
        exit = fadeOut() + scaleOut(targetScale = 0.92f),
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
                            Modifier.liquidGlass(backdrop, shape, liquidGlassTint())
                        } else {
                            Modifier.background(MiuixTheme.colorScheme.surfaceContainer, shape)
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
                        TextButton(
                            text = cancelText,
                            onClick = onDismiss,
                            modifier = Modifier.weight(1f),
                        )
                        Spacer(Modifier.width(12.dp))
                        TextButton(
                            text = confirmText,
                            onClick = onConfirm,
                            colors = ButtonDefaults.textButtonColorsPrimary(),
                            modifier = Modifier.weight(1f),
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
 * 致的水平 28dp/垂直 8dp），调用点平替、上下节奏不变。
 * 折叠卡的标题行（带条数摘要那种）不是分组小标题，不走
 * 本组件。
 */
@Composable
fun SectionTitle(
    text: String,
    modifier: Modifier = Modifier,
    textColor: Color = MiuixTheme.colorScheme.onBackground,
    insideMargin: PaddingValues = PaddingValues(horizontal = 28.dp, vertical = 8.dp),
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
 * 回退原生 IconButton，与重启钮的回退行为一致。
 */
@Composable
fun GlassBackButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val layoutDirection = LocalLayoutDirection.current
    GlassActionButton(
        backdrop = LocalPageBackdrop.current,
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
                    .padding(start = 6.dp),
            )
        }
        Row(
            modifier = Modifier
                .align(Alignment.CenterEnd)
                .padding(end = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            content = actions,
        )
    }
}
