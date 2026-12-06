package io.github.yuxiximyxx.honortoolbox

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.text.font.FontWeight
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
import top.yukonga.miuix.kmp.basic.IconButton
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextButton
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
    Box(
        modifier = modifier
            .size(48.dp)
            .liquidGlass(backdrop, CircleShape, liquidGlassTint())
            .clip(CircleShape)
            .clickable(onClick = onClick),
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
