package io.github.yuxiximyxx.honortoolbox

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.statusBars
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.kyant.backdrop.backdrops.layerBackdrop
import com.kyant.backdrop.backdrops.rememberLayerBackdrop
import dev.chrisbanes.haze.HazeInput
import dev.chrisbanes.haze.HazeProgressive
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.blur.HazeBlurStyle
import dev.chrisbanes.haze.blur.HazeColorEffect
import dev.chrisbanes.haze.blur.hazeBlur
import dev.chrisbanes.haze.hazeSource
import top.yukonga.miuix.kmp.basic.Scaffold
import top.yukonga.miuix.kmp.theme.MiuixTheme

/**
 * 顶栏渐进模糊（规范 9.8，v1.11.40）：页面内容可滚到顶栏
 * （状态栏 + 标题区）之下，顶栏区域不衬实色带、不做整条
 * 玻璃，而是对下层内容做渐进模糊——强度自上而下由最强
 * 衰减到零（垂直渐变），叠页面表面色 tint 保文字可读。
 * 实现照参考实现 legado-with-MD3 的 Haze 做法（同版
 * Haze 2.0.1）：内容层经 hazeSource 登记为采样源，顶栏下
 * 垫一条 hazeBlur 带，HazeProgressive.verticalGradient
 * (1f → 0f) 做强度衰减，样式（半径 + tint）与 legado 的
 * HazeLegado 同式。
 *
 * 采样红线（规范 9.1/9.8）：模糊带采样源只有内容层——
 * 顶栏本体（标题与玻璃圆钮）渲染在带的上层、不进采样。
 * 渐进模糊带不是玻璃层：没有折射、不计入「同时最多两
 * 层玻璃」。
 *
 * 顶栏钮采样模糊带输出（v1.11.43）：钮在画面上坐在模糊
 * 带之上，只采平底色会渲染成与带脱节的实色盘（真机实
 * 证）。本宿主把模糊带的绘制输出另录进一只 Kyant
 * LayerBackdrop、经 LocalTopBarBackdrop 下发，顶栏玻璃
 * 钮优先采它（见 GlassUi 的 topBarGlassBackdrop）。可录
 * 制的依据：本应用的 hazeBlur 走 HazeInput.Sources 路
 * 径，其绘制是 GraphicsLayer 录制 + RenderEffect +
 * drawLayer 的显示列表操作（Haze 2.0.1 源码实证），能
 * 被 Kyant 的 recordLayer 完整录下；只有 HazeInput.
 * Backdrop 才走系统 backdrop 滤镜、不可录制，本应用不
 * 用。模糊带不是玻璃层、输出完全由内容层决定，采它等
 * 于采内容层，不违反 9.1。
 */

/** 渐进模糊半径（规范 9.8：24dp 量级，与 legado 默认同值）。 */
private val TOP_BAR_BLUR_RADIUS = 24.dp

/** 表面色 tint 不透明度（legado 默认 0.73，本应用取 0.7）。 */
private const val TOP_BAR_TINT_ALPHA = 0.7f

/** 状态栏顶部 inset：顶栏总高 = 本值 + 栏体高度。 */
@Composable
fun statusBarTopInset(): Dp =
    WindowInsets.statusBars.asPaddingValues().calculateTopPadding()

/** 渐进模糊样式：半径 + 表面色 tint（legado HazeLegado 同式构建）。 */
private fun topBarBlurStyle(surface: Color): HazeBlurStyle = HazeBlurStyle {
    blurRadius(TOP_BAR_BLUR_RADIUS)
    backgroundColor(surface)
    colorEffects(
        listOf(HazeColorEffect.tint(surface.copy(alpha = TOP_BAR_TINT_ALPHA))),
    )
}

/**
 * 顶栏渐进模糊宿主：三层叠放——内容层（采样源）→ 渐进
 * 模糊带 → 顶栏本体。内容顶部留白经 [content] 的
 * topPadding 回传：取顶栏实测高度的最大值（可折叠大标题
 * 栏展开高），调用方须把它放进自己的滚动容器内侧
 * （Column 在 verticalScroll 之后加 top padding、
 * LazyColumn 走 contentPadding），首项初始位置与旧
 * Scaffold 预留顶栏时一致，滚动时内容滑入顶栏之下被
 * 渐进模糊。顶栏实测高度同时驱动模糊带高度：固定栏恒
 * 定，可折叠栏折叠时带跟着变矮。
 *
 * [initialTopBarHeight] 是首帧实测回来前的估算高：
 * SubpageTopBar 页给状态栏 inset + 56dp（与其自身几何
 * 逐值一致、估算即实测）；大标题 TopAppBar 页给近似值，
 * 首帧布局后即被实测覆盖。
 */
@Composable
fun TopBarBlurHost(
    backgroundColor: Color,
    initialTopBarHeight: Dp,
    topBar: @Composable () -> Unit,
    content: @Composable (topPadding: Dp) -> Unit,
) {
    val hazeState = remember { HazeState() }
    // 模糊带输出的录制层（v1.11.43）：供顶栏玻璃钮采样，
    // 经 LocalTopBarBackdrop 下发给顶栏本体子树。
    val bandBackdrop = rememberLayerBackdrop()
    val density = LocalDensity.current
    var barHeightPx by remember { mutableIntStateOf(0) }
    var maxBarHeightPx by remember { mutableIntStateOf(0) }
    val barHeight = if (barHeightPx > 0) {
        with(density) { barHeightPx.toDp() }
    } else {
        initialTopBarHeight
    }
    val contentTopPadding = if (maxBarHeightPx > 0) {
        with(density) { maxBarHeightPx.toDp() }
    } else {
        initialTopBarHeight
    }
    CompositionLocalProvider(LocalTopBarBackdrop provides bandBackdrop) {
    Box(modifier = Modifier.fillMaxSize()) {
        // 内容层：整层经 hazeSource 登记为模糊采样源。先
        // 铺一层不透明页面底色再叠内容——采样纹理里没画
        // 内容的区域也是完整页面底色（与宿主 Kyant 录制
        // 的 recordedPageBackground 同理），模糊带不会把
        // 透明区糊成黑。
        Box(
            modifier = Modifier
                .fillMaxSize()
                .hazeSource(hazeState),
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(backgroundColor),
            )
            content(contentTopPadding)
        }
        // 渐进模糊带：只盖顶栏区域。layerBackdrop 挂在
        // hazeBlur 外侧（链上更靠前 = 更外层），录制的是
        // 模糊带的完整输出（模糊内容 + tint），供顶栏钮
        // 采样；录制层只含带本身、不含顶栏本体，无自引用。
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(barHeight)
                .layerBackdrop(bandBackdrop)
                .hazeBlur(
                    input = HazeInput.Sources(hazeState),
                    style = topBarBlurStyle(backgroundColor).then {
                        progressive(
                            HazeProgressive.verticalGradient(
                                startIntensity = 1f,
                                endIntensity = 0f,
                            ),
                        )
                    },
                ),
        )
        // 顶栏本体：高度实测回传（见类注释）。
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .onSizeChanged { size ->
                    barHeightPx = size.height
                    if (size.height > maxBarHeightPx) {
                        maxBarHeightPx = size.height
                    }
                },
        ) {
            topBar()
        }
    }
    }
}

/**
 * 带渐进模糊顶栏的页面骨架：miuix Scaffold 只做容器底色
 * 与弹层宿主（SuperDialog 等仍渲染在内容槽内），顶栏改走
 * [TopBarBlurHost] 覆盖式。供顶栏本体不是 SubpageTopBar
 * 的页面用（一级页 SmallTopAppBar、大标题 TopAppBar 页）；
 * SubpageTopBar 页走 GlassUi.kt 的 SubpageScaffold。
 */
@Composable
fun BlurTopBarScaffold(
    topBar: @Composable () -> Unit,
    initialTopBarHeight: Dp,
    backgroundColor: Color = MiuixTheme.colorScheme.surface,
    content: @Composable (topPadding: Dp) -> Unit,
) {
    Scaffold(
        containerColor = backgroundColor,
        contentWindowInsets = WindowInsets(0.dp),
    ) { _ ->
        TopBarBlurHost(
            backgroundColor = backgroundColor,
            initialTopBarHeight = initialTopBarHeight,
            topBar = topBar,
            content = content,
        )
    }
}
