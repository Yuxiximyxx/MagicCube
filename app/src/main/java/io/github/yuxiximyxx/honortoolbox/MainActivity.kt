package io.github.yuxiximyxx.honortoolbox

import androidx.compose.foundation.lazy.rememberLazyListState

import io.github.yuxiximyxx.honortoolbox.HelpRow

import android.app.Activity
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.drawable.ColorDrawable
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.enableEdgeToEdge
import androidx.activity.compose.setContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.core.EaseOut
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.input.pointer.changedToUpIgnoreConsumed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.util.fastFirstOrNull
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat
import com.kyant.backdrop.backdrops.LayerBackdrop
import com.kyant.backdrop.backdrops.layerBackdrop
import com.kyant.backdrop.backdrops.rememberLayerBackdrop
import com.kyant.backdrop.drawBackdrop
import com.kyant.backdrop.effects.blur
import com.kyant.backdrop.effects.colorControls
import com.kyant.backdrop.effects.lens
import com.kyant.backdrop.highlight.Highlight
import com.kyant.backdrop.shadow.InnerShadow
import com.kyant.backdrop.shadow.Shadow
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.navigationevent.compose.LocalNavigationEventDispatcherOwner
import com.better.heybox.App
import com.superboyyy.mosinputglass.Config
import io.github.yuxiximyxx.honortoolbox.libraryplus.ConfigStore as LpConfigStore
import io.github.yuxiximyxx.honortoolbox.libraryplus.HonorSearchScreen
import io.github.yuxiximyxx.honortoolbox.libraryplus.LibraryPlusScreen
import io.github.yuxiximyxx.honortoolbox.betterheybox.HeyboxSettingsStore
import io.github.yuxiximyxx.honortoolbox.betterheybox.HeyboxAdsScreen
import io.github.yuxiximyxx.honortoolbox.betterheybox.HeyboxBrowseScreen
import io.github.yuxiximyxx.honortoolbox.betterheybox.HeyboxCleanScreen
import io.github.yuxiximyxx.honortoolbox.betterheybox.HeyboxMediaScreen
import io.github.yuxiximyxx.honortoolbox.shuqipure.ShuqiAdsScreen
import io.github.yuxiximyxx.honortoolbox.shuqipure.ShuqiCleanScreen
import io.github.yuxiximyxx.honortoolbox.shuqipure.ShuqiConfig
import io.github.yuxiximyxx.honortoolbox.qqpure.QqConfig
import io.github.yuxiximyxx.honortoolbox.qqpure.QqImmersiveScreen
import io.github.yuxiximyxx.honortoolbox.qqpure.QqNightScreen
import io.github.yuxiximyxx.honortoolbox.xiaoxingauto.ConfigStore as XiaoxingConfigStore
import io.github.yuxiximyxx.honortoolbox.xiaoxingauto.XiaoxingScreen
import io.github.yuxiximyxx.honortoolbox.inlinefill.InlineFillScreen
import io.github.yuxiximyxx.honortoolbox.inlinefill.InlineFillStore
import io.github.yuxiximyxx.honortoolbox.wetypeglass.WetypeGlassScreen
import io.github.yuxiximyxx.honortoolbox.wetypeglass.WgSettingsStore
import io.github.yuxiximyxx.honortoolbox.lockpanel.Cfg
import io.github.yuxiximyxx.honortoolbox.palmpurify.ModulePrefs
import io.github.yuxiximyxx.honortoolbox.palmpurify.PalmImmersiveScreen
import io.github.yuxiximyxx.honortoolbox.palmpurify.PalmPrefs
import io.github.yuxiximyxx.honortoolbox.palmpurify.PalmPurifyScreen
import io.github.yuxiximyxx.honortoolbox.magicpods.EarphoneDetailActivity
import io.github.yuxiximyxx.honortoolbox.magicxm4.EarphoneDetailActivity as Xm4EarphoneDetailActivity
import io.github.yuxiximyxx.honortoolbox.navwake.NavWakeScreen
import io.github.yuxiximyxx.honortoolbox.navwake.NavWakeStore
import io.github.yuxiximyxx.honortoolbox.navwake.config.NavConfig
import io.github.yuxiximyxx.honortoolbox.nighticon.Keys
import io.github.yuxiximyxx.honortoolbox.nighticon.NightIconConfig
import io.github.yuxiximyxx.honortoolbox.nighticon.NightIconController
import io.github.yuxiximyxx.honortoolbox.nighticon.NightIconScreen
import io.github.yuxiximyxx.honortoolbox.nighticon.NightIconStore
import io.github.yuxiximyxx.honortoolbox.quickgesture.ConfigWriter
import io.github.yuxiximyxx.honortoolbox.quickgesture.ConfigStore
import io.github.yuxiximyxx.honortoolbox.quickgesture.GestureConfig
import io.github.yuxiximyxx.honortoolbox.quickgesture.GestureTarget
import io.github.yuxiximyxx.honortoolbox.lockisland.LockIslandConfig
import io.github.yuxiximyxx.honortoolbox.lockisland.LockIslandScreen
import io.github.yuxiximyxx.honortoolbox.split9010.Split9010Config
import io.github.yuxiximyxx.honortoolbox.split9010.Split9010Screen
import io.github.yuxiximyxx.honortoolbox.aliveraster.RasterConfig
import io.github.yuxiximyxx.honortoolbox.aliveraster.AliveWallpaperScreen
import io.github.yuxiximyxx.honortoolbox.aliveraster.RasterScreen
import io.github.yuxiximyxx.honortoolbox.aliveraster.RasterStore
import io.github.yuxiximyxx.honortoolbox.lockpanel.LockPanelScreen
import io.github.yuxiximyxx.honortoolbox.quickgesture.QuickGestureScreen
import io.github.yuxiximyxx.honortoolbox.shadeclock.ShadeSettingsScreen
import io.github.yuxiximyxx.honortoolbox.shadeclock.ThemeStore
import io.github.yuxiximyxx.honortoolbox.shadeclock.makePrefsReadable
import java.io.File
import java.util.concurrent.TimeUnit
import kotlin.math.abs
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sign
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import top.yukonga.miuix.kmp.basic.BasicComponent
import top.yukonga.miuix.kmp.basic.Button
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.Checkbox
import top.yukonga.miuix.kmp.basic.HorizontalDivider
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.IconButton
import top.yukonga.miuix.kmp.basic.NavigationBar
import top.yukonga.miuix.kmp.basic.NavigationBarDisplayMode
import top.yukonga.miuix.kmp.basic.NavigationBarItem
import top.yukonga.miuix.kmp.basic.Scaffold
import top.yukonga.miuix.kmp.basic.SmallTopAppBar
import top.yukonga.miuix.kmp.basic.Switch
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.basic.TextField
import top.yukonga.miuix.kmp.basic.TopAppBar
import top.yukonga.miuix.kmp.extra.SuperArrow
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.extended.All
import top.yukonga.miuix.kmp.icon.extended.Back
import top.yukonga.miuix.kmp.icon.extended.GridView
import top.yukonga.miuix.kmp.icon.extended.Ok
import top.yukonga.miuix.kmp.icon.extended.Refresh
import top.yukonga.miuix.kmp.icon.extended.Settings
import top.yukonga.miuix.kmp.icon.extended.Tune
import top.yukonga.miuix.kmp.theme.ColorSchemeMode
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.theme.ThemeController
import top.yukonga.miuix.kmp.utils.overScrollVertical
import top.yukonga.miuix.kmp.utils.scrollEndHaptic

/**
 * 魔方单一宿主。v1.2.0 按小乐拍板的信息架构重排：
 * 底栏四栏「首页 / 系统 / 应用 / 设置」。
 *
 * - 首页：纯状态总览（已启用模块数、机型、系统、版本，全部
 *   是真能读到的数据）+「重启作用域」三行直接列在页内点行
 *   （v1.7.3 按目标去重：原「重启长按导航条唤醒」与「重启
 *   系统界面」是同一个动作、独立行已删并入其副文案）
 *   执行——v1.0.1 起放在右上角按钮/底部弹窗里的重启集合
 *   本版起只剩首页这一处入口，全应用再无第二个。
 * - 系统：现有全部荣耀功能只在这里出现一次，按组排（手势
 *   与唤醒 / 通知中心 / 桌面含资源库占位 / 耳机占位），每
 *   个功能带总开关、点行进各自完整设置子页（子页内容与
 *   v1.1.0 逐项一致）；首页不再重复列功能。
 * - 应用：占位页，留给以后合入的非荣耀系统应用模块。
 * - 设置：软件主题（跟随系统/浅色/深色）、悬浮底栏开关、
 *   玻璃质感开关（只影响设置应用自身呈现，落盘在应用私有
 *   偏好 [AppSettings]，不碰任何功能配置通道）+ 关于入口。
 *
 * 底栏：悬浮开时是压在滚动内容之上的胶囊，内容可从栏下
 * 滚过；玻璃开时栏体是 Kyant backdrop 真采样液态玻璃。
 * v1.2.3 按泥坛现行实现逐参数对齐（详见 FloatingGlassBar
 * 注释）：LIQUID 档整表（叠纱 α0.32、饱和 1.5、模糊
 * 8dp、透镜 24/24 带色散、高光 0.85）+ aligned surround
 * 对齐边缘；几何改泥坛公式（72dp 槽宽 + 6dp 内边距、
 * 封顶 380dp、栏底间隙 10dp）。（v1.11.30 起几何按规范
 * 第 4 节新表：4 栏宽 320dp、栏底间隙 16dp，材质整表
 * 不变，见 dockBarWidth。）v1.2.2 的磨砂档在真机
 * 上被批「折射、通透、模糊、色散一个都没有」：磨砂档本
 * 就是三档里最弱的（叠纱 α0.55、透镜仅 20/6、无色散），
 * 且当时窗口未沉浸、栏正下方恰是各页留白的纯色区，均匀
 * 场采样后仍是均匀色——本版连窗口沉浸一起改（见
 * onCreate），内容真铺到栏下，录制节点内再按泥坛
 * recordedPageBackground 定式先铺一层页面背景，保证采
 * 样纹理处处不透明（泥坛 v1.7.8 踩过：纹理缺背景层、
 * 透明像素被采样压黑，栏会变成熏黑胶囊）。玻璃关时同
 * 一胶囊变实色，悬浮关时改用库的贴底 NavigationBar。
 *
 * 激活判定（v1.2.3）：首页大卡改双信号取或——自检标记
 * （需 LSPosed 勾自身作用域）或激活状态文件（任一宿主
 * 进程的 hook 加载时写，见 ActivationStatus）；文件版
 * 本落后于本版时是「旧版 hook 还在跑」的中间态，不再
 * 误报未激活。
 *
 * 页面底色口径（v1.2.1）：各页 Scaffold 底色统一用
 * colorScheme.surface（浅色 #F7F7F7、夜间纯黑），卡片用
 * surfaceContainer（浅色白、夜间 #242424）——miuix 浅色
 * 方案的 background 与 surfaceContainer 同为纯白，早先各
 * 页显式写 background 时白卡压白底、卡片完全看不见，这
 * 是 v1.2.0 首页「没有卡片」的根因。
 *
 * 配置绑定（原各设置页 onCreate 的事，v1.1.0 起统一在宿主
 * onCreate 做，与逐页打开等价，本版保持）：长按唤醒
 * NavConfig.bind + onChanged 落盘回调；通知中心主题
 * makePrefsReadable；图标日夜切换 NightIconController
 * 初始化（选文件结果由 onActivityResult 转交）；快服务无
 * onCreate 绑定、维持原样。LSPosed 入口不变：MODULE_
 * SETTINGS 与桌面 LAUNCHER 仍都指向本 Activity。
 */
class MainActivity : ComponentActivity() {

    private val nightIconController by lazy { NightIconController(this) }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // 全应用沉浸（v1.2.3，泥坛 MainActivity 同款断言）：
        // 状态栏与系统导航条全透明、内容铺到屏幕物理底边，
        // 悬浮底栏浮在内容之上采样真内容，不再有实色黑带。
        // 顶部避让由各页 TopAppBar 自身承担（miuix 的
        // TopAppBar 内部自带 systemBars 顶部 windowInsets
        // Padding，不会顶进状态栏）；各页 Scaffold 的
        // contentWindowInsets 一律清零（v1.7.3）——其默认
        // 含 systemBars 时 innerPadding 会把整个内容视口
        // 抬到导航条上方，屏幕底部留一条只有 containerColor
        // 的死带、内容永远滚不到物理底边，正是此前连着三轮
        // 「一级页没沉浸」的那条（窗口层透明与根部铺色都
        // 治不到它）。列表内部的 bottomInset 滚动留白与此
        // 无关、保留不动。
        enableEdgeToEdge()
        WindowCompat.setDecorFitsSystemWindows(window, false)
        @Suppress("DEPRECATION")
        run {
            window.statusBarColor = 0x00000000
            window.navigationBarColor = 0x00000000
        }
        // 对比度强制必须关（v1.6.3 补）：导航条颜色设了透明
        // 还不够——强制开着时系统会按「对比度不足」在手势条
        // 区域压一条不透明黑带，首页与全部子页底部中招的
        // 就是它（掌盟沉浸控制器对宿主窗口同款关法）。
        window.isNavigationBarContrastEnforced = false
        window.isStatusBarContrastEnforced = false
        // 配置绑定（见类注释）：长按唤醒绑定 + 通知中心偏好可读
        NavConfig.bind(getSharedPreferences(NavConfig.PREFS_NAME, MODE_PRIVATE))
        NavConfig.onChanged = { NavWakeStore.syncFromPrefs(this) }
        makePrefsReadable(this)
        // 图标日夜切换控制器初始化（lazy 首次访问即完成原 onCreate 的状态推算）
        nightIconController
        setContent {
            // 设置应用自身的两项通用偏好（悬浮底栏/玻璃质感）：
            // 状态在宿主持有，改动即落盘、即生效。深浅色一律
            // 跟随系统（规范 §4.1，v1.15.0 删应用内主题选择）。
            var floatingBar by remember { mutableStateOf(AppSettings.floatingBar(this@MainActivity)) }
            var glassBar by remember { mutableStateOf(AppSettings.glassBar(this@MainActivity)) }

            val dark = isSystemInDarkTheme()
            val view = LocalView.current
            SideEffect {
                runCatching {
                    val act = view.context as? Activity
                    val w = act?.window ?: return@runCatching
                    val ctl = WindowCompat.getInsetsController(w, view)
                    ctl.isAppearanceLightStatusBars = !dark
                    ctl.isAppearanceLightNavigationBars = !dark
                    // 沉浸收敛（v1.6.6）：窗口背景按当前生效深浅
                    // 对齐页面 surface——上方 controller 用的就是
                    // miuix 0.8.8 默认方案（ThemeController 未传
                    // 自定义色板），其 surface 经库源码核实为浅色
                    // #F7F7F7、深色纯黑，与主题 XML 的静态底色
                    // （values / values-night 的 windowBackground）
                    // 同值；这里再按运行时 dark 设一遍，系统
                    // 深浅切换时窗口底色跟上，内容没画到的手
                    // 势条区域不露出异色窗口底。
                    val surfaceArgb = (if (dark) Color.Black else Color(0xFFF7F7F7)).toArgb()
                    w.setBackgroundDrawable(ColorDrawable(surfaceArgb))
                }
            }
            val controller = remember(dark) {
                ThemeController(if (dark) ColorSchemeMode.Dark else ColorSchemeMode.Light)
            }
            MiuixTheme(controller = controller) {
                // miuix 弹层组件（通知中心页内部仍在用）内部的
                // NavigationBackHandler 需要宿主提供
                // NavigationEventDispatcherOwner：activity 1.12.4
                // 起 ComponentActivity 本身即实现该接口，这里再
                // 在组合根部显式提供一份作双保险（v1.1.0 起）。
                CompositionLocalProvider(
                    LocalNavigationEventDispatcherOwner provides this@MainActivity,
                ) {
                    ToolboxHost(
                        nightIconController = nightIconController,
                        floatingBar = floatingBar,
                        onFloatingBarChange = {
                            floatingBar = it
                            AppSettings.saveFloatingBar(this@MainActivity, it)
                        },
                        glassBar = glassBar,
                        onGlassBarChange = {
                            glassBar = it
                            AppSettings.saveGlassBar(this@MainActivity, it)
                        },
                    )
                }
            }
        }
    }

    @Deprecated("图标日夜切换选主题文件沿用 startActivityForResult，转交控制器处理")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        nightIconController.onActivityResult(requestCode, resultCode, data)
    }
}

/** 底栏四栏（v1.2.0）。 */
private enum class ToolboxTab { Home, System, Apps, Settings }

/** 「系统」页内部页：分组总览 / 各功能的完整设置子页。 */
private enum class SystemPage { Root, QuickGesture, NavWake, Shade, LockPanel, LockIsland, Split9010, AliveRaster, Alive, NightIcon, LibraryPlus, HonorSearch }

/**
 * 「应用」页内部页（v1.11.21 按用途重排后）：总览 / 掌盟净化 /
 * 掌盟沉浸 / 小黑盒四子页（去广告与过滤、界面精简、浏览增强、
 * 媒体与自动化）/ 书旗两子页（去广告、界面精简）/ QQ阅读两
 * 子页（夜间解锁、沉浸，v1.11.46 合入）/ 输入法玻璃 /
 * 内联填充 / 小星自动记账（v1.11.28 合入）。
 */
private enum class AppsPage {
    Root, PalmPurify, PalmImmersive,
    HeyboxAds, HeyboxClean, HeyboxBrowse, HeyboxMedia,
    ShuqiAds, ShuqiClean,
    QqNight, QqImmersive,
    WetypeGlass, InlineFill, XiaoxingAuto,
}

/** 首页内部页：总览 / 按功能分组的重启作用域页（v1.6.2）。 */
private enum class HomePage { Root, ScopeRestart }

/** 首页大卡的激活三态（v1.2.3）：已激活 / 旧版 hook 还在跑 / 未激活。 */
private enum class ActivationUiState { Active, ActiveOld, Inactive }

@Composable
private fun ToolboxHost(
    nightIconController: NightIconController,
    floatingBar: Boolean,
    onFloatingBarChange: (Boolean) -> Unit,
    glassBar: Boolean,
    onGlassBarChange: (Boolean) -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    // 首页状态大卡的真值：激活状态走双信号（自检标记或
    // 激活状态文件，见下方 activationFile），作用域个数
    // 读模块声明的作用域数组。
    // 标记在 ON_RESUME 时随 refresh 一并重读：用户刚在
    // LSPosed 里启用完切回来（进程已被注入）能立刻翻状态。
    var moduleActive by remember { mutableStateOf(ModuleActivation.isActive()) }
    // 激活状态文件（任一宿主进程的 hook 加载时写，见
    // ActivationStatus）：与自检标记双信号取或。标记要
    // LSPosed 勾魔方自身作用域才命中，用户只勾「推荐
    // 应用」时命不中——文件信号兜底；文件 versionCode
    // 落后于本版说明宿主里跑的还是旧版 hook（中间态）。
    var activationFile by remember { mutableStateOf<ActivationStatus.FileInfo?>(null) }
    val activationState = when {
        moduleActive -> ActivationUiState.Active
        activationFile == null -> ActivationUiState.Inactive
        activationFile!!.versionCode >= BuildConfig.VERSION_CODE -> ActivationUiState.Active
        else -> ActivationUiState.ActiveOld
    }
    // 作用域宿主数（v1.11.25 口径修正）：声明数组去重后
    // 去掉魔方自身——自身包名只是激活自检标记、不是任何
    // 功能的 hook 宿主，不算「宿主」。数组 32 项 = 31 个
    // 不同宿主包 + 自身 1 项（v1.19.2 起含录音机/高德/百度），
    // 故此处显示 31。
    val scopeCount = remember {
        context.resources.getStringArray(R.array.xposedscope)
            .distinct()
            .count { it != context.packageName }
    }
    var tab by remember { mutableStateOf(ToolboxTab.Home) }
    var systemPage by remember { mutableStateOf(SystemPage.Root) }
    var appsPage by remember { mutableStateOf(AppsPage.Root) }
    var homePage by remember { mutableStateOf(HomePage.Root) }
    var showAbout by remember { mutableStateOf(false) }
    // 系统/应用两页的滚动状态与分组锚点提升到宿主持有
    // （v1.13.0）：悬浮筛选胶囊/回到顶部/功能搜索是宿主层
    // 浮层（渲染在内容采样子树之外采样 contentBackdrop，
    // 与悬浮底栏同级，采样红线），要读滚动位置、驱动滚动
    // 跳转；锚点由各组 SectionTitle 经 onGloballyPositioned
    // 上报 positionInParent().y（即目标 scroll 值：标题内容
    // Y = topPadding + positionInParent.y，滚到该值时标题正
    // 好落在顶栏下）。
    val systemScroll = rememberScrollState()
    val appsScroll = rememberScrollState()
    val systemAnchors = remember { mutableStateMapOf<String, Int>() }
    val appsAnchors = remember { mutableStateMapOf<String, Int>() }
    var showFeatureSearch by remember { mutableStateOf(false) }
    // 软重启确认弹窗（v1.11.30）：状态提到宿主层，弹窗由宿
    // 主渲染在内容采样子树之外（与悬浮底栏同级），采样页
    // 面内容 backdrop 做液态玻璃；弹窗在场时首页大卡与电
    // 源钮转实色（glassSuppressed），保证弹窗的采样源里不
    // 含玻璃层（规范 9.1 采样红线）。
    var showSoftReboot by remember { mutableStateOf(false) }

    // ── 各功能总开关快照（首页计数与系统页开关共用一份）──
    var state by remember { mutableStateOf(HomeState()) }
    var syncHint by remember { mutableStateOf<String?>(null) }

    fun refresh() {
        // 降级状态随回前台重读（规范 §6.9）：省电/减弱动态
        // 多半在系统设置里改，切回来即生效。
        GlassDegrade.refresh(context)
        moduleActive = ModuleActivation.isActive()
        scope.launch {
            state = withContext(Dispatchers.IO) { loadHomeState(context) }
            activationFile = withContext(Dispatchers.IO) {
                // 先占位建文件（已有则不动），保证宿主进程之后
                // 覆盖写的是设置应用自有文件、读得回来
                ActivationStatus.ensurePlaceholder(context)
                ActivationStatus.read(context)
            }
        }
    }
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) refresh()
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    fun setShadeclock(enabled: Boolean) {
        state = state.copy(shadeclockEnabled = enabled)
        scope.launch {
            val ok = withContext(Dispatchers.IO) {
                ToolboxStore.writeFeatureEnabled(context, FeatureGate.SHADE_CLOCK, enabled)
            }
            syncHint = if (ok) null else "配置同步失败，请再操作一次"
            if (!ok) refresh()
        }
    }

    fun setNavwake(enabled: Boolean) {
        state = state.copy(navwakeEnabled = enabled)
        scope.launch {
            val ok = withContext(Dispatchers.IO) { NavWakeStore.setEnabled(context, enabled) }
            syncHint = if (ok) null else "配置同步失败，请再操作一次"
            if (!ok) refresh()
        }
    }

    fun setQuickgesture(enabled: Boolean) {
        state = state.copy(quickgestureEnabled = enabled)
        scope.launch {
            val ok = withContext(Dispatchers.IO) { writeQuickgestureEnabled(context, enabled) }
            syncHint = if (ok) null else "配置同步失败，请再操作一次"
            if (!ok) refresh()
        }
    }

    fun setNighticon(enabled: Boolean) {
        state = state.copy(nighticonEnabled = enabled)
        scope.launch {
            val ok = withContext(Dispatchers.IO) {
                val mirror = context.getSharedPreferences("nighticon_settings", Context.MODE_PRIVATE)
                mirror.edit().putBoolean("enabled", enabled).apply()
                val cur = NightIconStore.readState(context) ?: NightIconConfig.State()
                NightIconStore.writeConfig(context, cur.copy(enabled = enabled))
            }
            syncHint = if (ok) null else "配置同步失败，请再操作一次"
            if (!ok) refresh()
        }
    }

    fun setLockisland(enabled: Boolean) {
        state = state.copy(lockislandEnabled = enabled)
        scope.launch {
            val ok = withContext(Dispatchers.IO) {
                // 与锁屏岛子页同源：改镜像偏好 enabled 后重写
                // lockisland_stamp 下发，其余三项保持镜像原值
                val cur = LockIslandConfig.readMirror(context)
                LockIslandConfig.writeMirror(context, cur.copy(enabled = enabled))
            }
            syncHint = if (ok) null else "配置同步失败，请再操作一次"
            if (!ok) refresh()
        }
    }

    fun setSplit9010(enabled: Boolean) {
        state = state.copy(split9010Enabled = enabled)
        scope.launch {
            val ok = withContext(Dispatchers.IO) {
                // 与 90:10 分屏子页同源：改镜像偏好 enabled 后
                // 重写 split9010_stamp 下发，其余两项保持镜像原值
                val cur = Split9010Config.readMirror(context)
                Split9010Config.writeMirror(context, cur.copy(enabled = enabled))
            }
            syncHint = if (ok) null else "配置同步失败，请再操作一次"
            if (!ok) refresh()
        }
    }

    fun setAliveRaster(enabled: Boolean) {
        state = state.copy(aliverasterEnabled = enabled)
        scope.launch {
            val ok = withContext(Dispatchers.IO) {
                // 与光栅壁纸子页同源：改 RasterConfig.enabled
                // 落盘 stamp.json，壁纸服务现读停/启倾斜切换
                val cur = RasterStore.loadConfig(context)
                RasterStore.saveConfig(context, cur.copy(enabled = enabled))
                true
            }
            syncHint = if (ok) null else "配置同步失败，请再操作一次"
            if (!ok) refresh()
        }
    }

    fun setAlive(enabled: Boolean) {
        state = state.copy(aliveEnabled = enabled)
        scope.launch {
            val ok = withContext(Dispatchers.IO) {
                // 与 Alive 壁纸子页同源：改 RasterConfig.aliveEnabled
                // 落盘 stamp.json（与光栅共用同一份配置、互不覆盖）
                val cur = RasterStore.loadConfig(context)
                RasterStore.saveConfig(context, cur.copy(aliveEnabled = enabled))
                true
            }
            syncHint = if (ok) null else "配置同步失败，请再操作一次"
            if (!ok) refresh()
        }
    }

    fun setDeviceCenterBack(enabled: Boolean) {
        state = state.copy(deviceCenterBackEnabled = enabled)
        scope.launch {
            val ok = withContext(Dispatchers.IO) {
                // 与通知中心主题设置页同源：键 device_center_back
                // 落 shadeclock 的 settings 偏好，再重写 stamp
                //（第 13 行）下发，落盘语义与子页里改完全一致。
                val prefs = context.getSharedPreferences("settings", Context.MODE_PRIVATE)
                prefs.edit().putBoolean(ThemeStore.KEY_DEVICE_CENTER_BACK, enabled).apply()
                ThemeStore.writeStamp(context, prefs)
            }
            syncHint = if (ok) null else "配置同步失败，请再操作一次"
            if (!ok) refresh()
        }
    }

    fun selectTab(next: ToolboxTab) {
        // 已在系统页子页时再点「系统」栏：回系统页总览
        if (next == ToolboxTab.System && tab == ToolboxTab.System) {
            systemPage = SystemPage.Root
        }
        // 已在应用页子页时再点「应用」栏：回应用页总览
        if (next == ToolboxTab.Apps && tab == ToolboxTab.Apps) {
            appsPage = AppsPage.Root
        }
        tab = next
    }

    // 关于：从「设置」页进入的栏外页（自带顶栏与返回），内容不变。
    if (showAbout) {
        BackHandler { showAbout = false }
        AboutScreen(onBack = { showAbout = false })
        return
    }

    // 系统页子页的返回：各子页自己的返回处理优先（快服务页内
    // 二级页、通知中心页内二级页都有自己的 BackHandler，注册
    // 更晚者先响应）；落到这里时回系统页总览。
    BackHandler(enabled = tab == ToolboxTab.Home && homePage != HomePage.Root) {
        homePage = HomePage.Root
    }
    BackHandler(enabled = tab == ToolboxTab.System && systemPage != SystemPage.Root) {
        systemPage = SystemPage.Root
    }
    BackHandler(enabled = tab == ToolboxTab.Apps && appsPage != AppsPage.Root) {
        appsPage = AppsPage.Root
    }

    // 悬浮栏下的滚动留白（泥坛 tabDockContentBottomPadding
    // 定版）：栏高 + 栏底间隙 + 呼吸 16dp + 本机导航条
    // inset。窗口已沉浸、页面背景本身铺到物理底边，这段
    // 留白只是滚动余量——保证最后一项能滚出栏的遮挡，
    // 不是实色底带。
    val navBottomPadding = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    // 键盘弹起隐藏底部浮层（规范 §6.10）：底栏/胶囊行/回
    // 顶钮一律隐藏，不随 IME inset 上移悬在屏幕中部。功能
    // 搜索面板自带 imePadding，不受影响。
    val imeDensity = LocalDensity.current
    val imeVisible = WindowInsets.ime.getBottom(imeDensity) > 0
    val bottomInset = if (floatingBar) {
        DOCK_HEIGHT + DOCK_BOTTOM_GAP + 16.dp + navBottomPadding
    } else {
        0.dp
    }

    @Composable
    fun TabContent() {
        when (tab) {
            ToolboxTab.Home -> when (homePage) {
                HomePage.Root -> HomeScreen(
                    state = state,
                    syncHint = syncHint,
                    activationState = activationState,
                    activationFileVersion = activationFile?.versionCode,
                    scopeCount = scopeCount,
                    bottomInset = bottomInset,
                    onPowerClick = { showSoftReboot = true },
                    glassSuppressed = showSoftReboot,
                    onOpenLsposed = { openLsposedManager(context) },
                    onRestartSystemUi = { restartSystemUi(context, scope) },
                    onRestartLauncher = { restartLauncher(context, scope) },
                    onForceStopServiceCenter = { forceStopServiceCenter(context, scope) },
                    onOpenScopeRestart = { homePage = HomePage.ScopeRestart },
                )
                HomePage.ScopeRestart -> ScopeRestartScreen(
                    onBack = { homePage = HomePage.Root },
                    bottomInset = bottomInset,
                )
            }
            ToolboxTab.System -> when (systemPage) {
                SystemPage.Root -> SystemScreen(
                    state = state,
                    syncHint = syncHint,
                    // +48：给底部悬浮筛选胶囊行（36+间距12）让位，
                    // 最后一组能滚出胶囊行遮挡。
                    bottomInset = bottomInset + 48.dp,
                    scrollState = systemScroll,
                    onAnchor = { label, y -> systemAnchors[label] = y },
                    onToggleQuickGesture = { setQuickgesture(it) },
                    onToggleNavWake = { setNavwake(it) },
                    onToggleShade = { setShadeclock(it) },
                    onToggleNightIcon = { setNighticon(it) },
                    onToggleDeviceCenterBack = { setDeviceCenterBack(it) },
                    onOpenQuickGesture = { systemPage = SystemPage.QuickGesture },
                    onOpenNavWake = { systemPage = SystemPage.NavWake },
                    onOpenShade = { systemPage = SystemPage.Shade },
                    onToggleLockIsland = { setLockisland(it) },
                    onOpenLockPanel = { systemPage = SystemPage.LockPanel },
                    onOpenLockIsland = { systemPage = SystemPage.LockIsland },
                    onToggleSplit9010 = { setSplit9010(it) },
                    onOpenSplit9010 = { systemPage = SystemPage.Split9010 },
                    onToggleAliveRaster = { setAliveRaster(it) },
                    onOpenAliveRaster = { systemPage = SystemPage.AliveRaster },
                    onToggleAlive = { setAlive(it) },
                    onOpenAlive = { systemPage = SystemPage.Alive },
                    onOpenNightIcon = { systemPage = SystemPage.NightIcon },
                    onOpenLibraryPlus = { systemPage = SystemPage.LibraryPlus },
                    onOpenHonorSearch = { systemPage = SystemPage.HonorSearch },
                    onOpenEarphone = {
                        context.startActivity(
                            Intent(context, EarphoneDetailActivity::class.java),
                        )
                    },
                    onOpenXm4 = {
                        context.startActivity(
                            Intent(context, Xm4EarphoneDetailActivity::class.java),
                        )
                    },
                )
                SystemPage.QuickGesture -> QuickGestureScreen(
                    onExit = { systemPage = SystemPage.Root },
                    bottomInset = bottomInset,
                )
                SystemPage.NavWake -> NavWakeScreen(
                    onBack = { systemPage = SystemPage.Root },
                    bottomInset = bottomInset,
                )
                SystemPage.Shade -> ShadeSettingsScreen(
                    onExit = { systemPage = SystemPage.Root },
                    bottomInset = bottomInset,
                    // 胶囊行位置与总览页同口径（底栏上方
                    // 12dp），宿主按底栏形态算好传入。
                    chipRowBottom = if (floatingBar) {
                        navBottomPadding + DOCK_BOTTOM_GAP + DOCK_HEIGHT + 12.dp
                    } else {
                        navBottomPadding + 64.dp + 12.dp
                    },
                )
                SystemPage.LockPanel -> LockPanelScreen(
                    onBack = { systemPage = SystemPage.Root },
                    bottomInset = bottomInset,
                )
                SystemPage.LockIsland -> LockIslandScreen(
                    onBack = { systemPage = SystemPage.Root },
                    bottomInset = bottomInset,
                )
                SystemPage.Split9010 -> Split9010Screen(
                    onBack = { systemPage = SystemPage.Root },
                    bottomInset = bottomInset,
                )
                SystemPage.AliveRaster -> RasterScreen(
                    onBack = { systemPage = SystemPage.Root },
                    bottomInset = bottomInset,
                )
                SystemPage.Alive -> AliveWallpaperScreen(
                    onBack = { systemPage = SystemPage.Root },
                    bottomInset = bottomInset,
                )
                SystemPage.LibraryPlus -> LibraryPlusScreen(
                    onBack = { systemPage = SystemPage.Root },
                    bottomInset = bottomInset,
                )
                SystemPage.HonorSearch -> HonorSearchScreen(
                    onBack = { systemPage = SystemPage.Root },
                    bottomInset = bottomInset,
                )
                SystemPage.NightIcon -> NightIconScreen(
                    state = nightIconController.uiState,
                    onBack = { systemPage = SystemPage.Root },
                    onEnabledChange = { nightIconController.onEnabledChange(it) },
                    onPickLight = { nightIconController.pick(Keys.Slot.LIGHT) },
                    onPickDark = { nightIconController.pick(Keys.Slot.DARK) },
                    onApply = { nightIconController.applyNow() },
                    bottomInset = bottomInset,
                )
            }
            ToolboxTab.Apps -> when (appsPage) {
                AppsPage.Root -> AppsScreen(
                    bottomInset = bottomInset + 48.dp,
                    scrollState = appsScroll,
                    onAnchor = { label, y -> appsAnchors[label] = y },
                    onOpenPalmPurify = { appsPage = AppsPage.PalmPurify },
                    onOpenPalmImmersive = { appsPage = AppsPage.PalmImmersive },
                    onOpenHeyboxAds = { appsPage = AppsPage.HeyboxAds },
                    onOpenHeyboxClean = { appsPage = AppsPage.HeyboxClean },
                    onOpenHeyboxBrowse = { appsPage = AppsPage.HeyboxBrowse },
                    onOpenHeyboxMedia = { appsPage = AppsPage.HeyboxMedia },
                    onOpenShuqiAds = { appsPage = AppsPage.ShuqiAds },
                    onOpenShuqiClean = { appsPage = AppsPage.ShuqiClean },
                    onOpenQqNight = { appsPage = AppsPage.QqNight },
                    onOpenQqImmersive = { appsPage = AppsPage.QqImmersive },
                    onOpenWetypeGlass = { appsPage = AppsPage.WetypeGlass },
                    onOpenInlineFill = { appsPage = AppsPage.InlineFill },
                    onOpenXiaoxing = { appsPage = AppsPage.XiaoxingAuto },
                )
                AppsPage.PalmPurify -> PalmPurifyScreen(
                    onBack = { appsPage = AppsPage.Root },
                    bottomInset = bottomInset,
                )
                AppsPage.PalmImmersive -> PalmImmersiveScreen(
                    onBack = { appsPage = AppsPage.Root },
                    bottomInset = bottomInset,
                )
                AppsPage.HeyboxAds -> HeyboxAdsScreen(
                    onBack = { appsPage = AppsPage.Root },
                    bottomInset = bottomInset,
                )
                AppsPage.HeyboxClean -> HeyboxCleanScreen(
                    onBack = { appsPage = AppsPage.Root },
                    bottomInset = bottomInset,
                )
                AppsPage.HeyboxBrowse -> HeyboxBrowseScreen(
                    onBack = { appsPage = AppsPage.Root },
                    bottomInset = bottomInset,
                )
                AppsPage.HeyboxMedia -> HeyboxMediaScreen(
                    onBack = { appsPage = AppsPage.Root },
                    bottomInset = bottomInset,
                )
                AppsPage.ShuqiAds -> ShuqiAdsScreen(
                    onBack = { appsPage = AppsPage.Root },
                    bottomInset = bottomInset,
                )
                AppsPage.ShuqiClean -> ShuqiCleanScreen(
                    onBack = { appsPage = AppsPage.Root },
                    bottomInset = bottomInset,
                )
                AppsPage.QqNight -> QqNightScreen(
                    onBack = { appsPage = AppsPage.Root },
                    bottomInset = bottomInset,
                )
                AppsPage.QqImmersive -> QqImmersiveScreen(
                    onBack = { appsPage = AppsPage.Root },
                    bottomInset = bottomInset,
                )
                AppsPage.WetypeGlass -> WetypeGlassScreen(
                    onBack = { appsPage = AppsPage.Root },
                    bottomInset = bottomInset,
                )
                AppsPage.InlineFill -> InlineFillScreen(
                    onBack = { appsPage = AppsPage.Root },
                    bottomInset = bottomInset,
                )
                AppsPage.XiaoxingAuto -> XiaoxingScreen(
                    onBack = { appsPage = AppsPage.Root },
                    bottomInset = bottomInset,
                )
            }
            ToolboxTab.Settings -> SettingsScreen(
                floatingBar = floatingBar,
                onFloatingBarChange = onFloatingBarChange,
                glassBar = glassBar,
                onGlassBarChange = onGlassBarChange,
                onOpenAbout = { showAbout = true },
                bottomInset = bottomInset,
            )
        }
    }

    // v1.6.5：一级页面导航条沉浸补根——四栏页此前没有
    // 一层画到屏幕物理底边：采样层与各页内容都止于内容
    // 区，手势条区域露出的是与页面异色的窗口底（夜间
    // #121212 对页面纯黑 surface，见 v1.6.6 的主题与窗口
    // 背景对齐；二级详情页没这问题，是其根部把 surface
    // 画满了整个窗口）。这里与详情页
    // 同款：宿主最外层先铺一层 fillMaxSize 的主题 surface
    // 画满整个窗口（含导航条区域），再叠内容与悬浮 Dock；
    // 铺色层在采样层之下，采样层与 Dock 的位置/尺寸/手势
    // 逻辑一律不动。
    //
    // 采样分工（v1.11.30，规范 9.1 采样红线）：两路采样——
    // contentBackdrop 录页面内容，供悬浮底栏与软重启确认
    // 弹窗采样（两者都渲染在录制子树之外，不自采样）；
    // pageBackdrop 只录紧贴其后的一层不透明页面底色，供首
    // 页状态大卡采样（经 LocalPageBackdrop 下发），源里永
    // 远不含任何玻璃层；顶栏玻璃钮 v1.11.43 起改采顶栏模
    // 糊带输出（TopBarBlurHost 下发），本层只作无带时的回
    // 落与玻璃开关门控。玻璃关时两路都不录。
    val contentBackdrop = rememberLayerBackdrop()
    val pageBackdrop = rememberLayerBackdrop()
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(MiuixTheme.colorScheme.surface),
    ) {
    // 页面底色采样层：只录一层不透明 surface（见上方分
    // 工），本层自身不消费任何采样。
    Box(
        modifier = Modifier
            .fillMaxSize()
            .then(if (glassBar) Modifier.layerBackdrop(pageBackdrop) else Modifier)
            .background(MiuixTheme.colorScheme.surface),
    )
    if (floatingBar) {
        // 玻璃采样：内容整层经 Kyant 的 layerBackdrop 录制成
        // 采样源（contentBackdrop，宿主层持有），悬浮栏（内
        // 容 Box 的兄弟节点、不在录制子树内，不会自采样）
        // 在自己的绘制里消费它做液态玻璃。玻璃关时不录制、
        // 栏体走实色。
        Box(modifier = Modifier.fillMaxSize()) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .then(if (glassBar) Modifier.layerBackdrop(contentBackdrop) else Modifier)
                    // 录制节点内先铺一层页面背景（泥坛
                    // recordedPageBackground 定式）：Kyant 只
                    // 录本节点画出的东西，纹理没画到的区域是
                    // 透明的、采样时会被压成近黑——背景先进
                    // 纹理，采样到的处处是完整页面。屏幕上无
                    // 变化，各页 Scaffold 本来就画这个颜色。
                    .background(MiuixTheme.colorScheme.surface),
            ) {
                CompositionLocalProvider(
                    LocalPageBackdrop provides if (glassBar) pageBackdrop else null,
                ) {
                    TabContent()
                }
            }
            if (!imeVisible) {
                FloatingGlassBar(
                    backdrop = contentBackdrop,
                    glass = glassBar,
                    tab = tab,
                    onSelect = { selectTab(it) },
                    modifier = Modifier.align(Alignment.BottomCenter),
                )
            }
        }
    } else {
        Column(modifier = Modifier.fillMaxSize()) {
            // 贴底栏形态下同样录制内容采样：玻璃大卡/玻璃钮/
            // 确认弹窗不因底栏形态缺席（v1.11.30）。
            Box(
                modifier = Modifier
                    .weight(1f)
                    .then(if (glassBar) Modifier.layerBackdrop(contentBackdrop) else Modifier)
                    .background(MiuixTheme.colorScheme.surface),
            ) {
                CompositionLocalProvider(
                    LocalPageBackdrop provides if (glassBar) pageBackdrop else null,
                ) {
                    TabContent()
                }
            }
            if (!imeVisible) NavigationBar(mode = NavigationBarDisplayMode.IconAndText) {
                NavigationBarItem(
                    selected = tab == ToolboxTab.Home,
                    onClick = { selectTab(ToolboxTab.Home) },
                    icon = MiuixIcons.All,
                    label = "首页",
                )
                NavigationBarItem(
                    selected = tab == ToolboxTab.System,
                    onClick = { selectTab(ToolboxTab.System) },
                    icon = MiuixIcons.Tune,
                    label = "系统",
                )
                NavigationBarItem(
                    selected = tab == ToolboxTab.Apps,
                    onClick = { selectTab(ToolboxTab.Apps) },
                    icon = MiuixIcons.GridView,
                    label = "应用",
                )
                NavigationBarItem(
                    selected = tab == ToolboxTab.Settings,
                    onClick = { selectTab(ToolboxTab.Settings) },
                    icon = MiuixIcons.Settings,
                    label = "设置",
                )
            }
        }
    }
    // 软重启确认弹窗（v1.11.30）：宿主层浮层，渲染在内容采
    // 样子树之外、层级在悬浮底栏之上（规范 9.4）；玻璃开
    // 时采样页面内容 backdrop 做液态玻璃，关时 GlassConfirm-
    // Dialog 内部回退实色面板。弹窗在场时首页大卡/电源钮
    // 已转实色（glassSuppressed），采样源不含玻璃层。
    GlassConfirmDialog(
        show = showSoftReboot,
        backdrop = if (glassBar) contentBackdrop else null,
        title = "软重启",
        summary = "重启安卓框架：系统界面与全部应用进程都会重启，LSPosed 模块重新加载；内核不重启，临时 root 不受影响。",
        cancelText = "取消",
        confirmText = "重启",
        onDismiss = { showSoftReboot = false },
        onConfirm = {
            showSoftReboot = false
            softRebootFramework(context, scope)
        },
    )
    // 问号说明弹窗宿主（规范第 5 节）：与确认弹窗同级、
    // 同采样口径；弹窗在场时胶囊行/回顶钮隐藏（chipsVisible）。
    GlassHelpHost(backdrop = if (glassBar) contentBackdrop else null)
    // 通用玻璃对话框宿主（规范第 5 节）：子页弹窗注册到此
    // 渲染，采 contentBackdrop 背后内容、不含底栏。
    GlassDialogHost(backdrop = if (glassBar) contentBackdrop else null)
    // ── 宿主层浮层组（v1.13.0，规范 §6.1 第 6/8/10/12 项）──
    // 筛选胶囊行 + 回到顶部 + 功能搜索面板 + 玻璃 Toast：
    // 全部渲染在本 Box 内、内容采样子树之外，与悬浮底栏/
    // 确认弹窗同级平级共享 contentBackdrop 采样（采样源只
    // 含实色内容，不含任何玻璃层，红线照旧）；玻璃关时
    // backdrop 传 null，各件回退实色（规范 §6.9）。同屏玻
    // 璃层数：底栏一层 + 本浮层组一层（胶囊行/回到顶部/
    // Toast 同属一组），弹窗或搜索面板在场时胶囊行与回到
    // 顶部隐藏，不叠第三层。
    val overlayBackdrop = if (glassBar) contentBackdrop else null
    val rootListTab = (tab == ToolboxTab.System && systemPage == SystemPage.Root) ||
        (tab == ToolboxTab.Apps && appsPage == AppsPage.Root)
    val chipsVisible = rootListTab && !showSoftReboot && !showFeatureSearch &&
        !imeVisible && GlassHelp.current == null &&
        GlassDialogRegistry.current == null
    // 胶囊行下缘距屏底：悬浮底栏形态 = 导航 inset + 距底
    // 16 + 栏高 68 + 间距 12；贴底栏形态 = 导航 inset +
    // NavigationBar 条目高 64 + 间距 12。
    val chipRowBottom = if (floatingBar) {
        navBottomPadding + DOCK_BOTTOM_GAP + DOCK_HEIGHT + 12.dp
    } else {
        navBottomPadding + 64.dp + 12.dp
    }
    val listScroll = if (tab == ToolboxTab.Apps) appsScroll else systemScroll
    val listAnchors = if (tab == ToolboxTab.Apps) appsAnchors else systemAnchors
    val listLabels = if (tab == ToolboxTab.Apps) APPS_GROUP_LABELS else SYSTEM_GROUP_LABELS
    val density = LocalDensity.current
    val backToTopThreshold = with(density) { 600.dp.roundToPx() }
    val selectedLabel by remember(tab, systemPage, appsPage) {
        derivedStateOf {
            val scroll = listScroll.value
            // 滚到底时最后一组锚点可能够不着（maxScroll 不
            // 足），直接选中最后一组。
            if (listScroll.maxValue in 1..(scroll + 8)) {
                listLabels.last()
            } else {
                listLabels.lastOrNull { label ->
                    (listAnchors[label] ?: Int.MAX_VALUE) <= scroll + 8
                } ?: listLabels.first()
            }
        }
    }
    val showBackToTop by remember(tab, systemPage, appsPage) {
        derivedStateOf { listScroll.value > backToTopThreshold }
    }
    fun scrollListTo(target: Int) {
        scope.launch {
            // 减弱动态（规范 §6.9）：直达不动画。
            if (GlassDegrade.reduceMotion) {
                listScroll.scrollTo(target)
            } else {
                listScroll.animateScrollTo(target)
            }
        }
    }
    AnimatedVisibility(
        visible = chipsVisible,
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
        modifier = Modifier
            .align(Alignment.BottomCenter)
            .fillMaxWidth()
            // 行内上下各 6dp 给胶囊阴影留呼吸，扣回后胶囊
            // 本体与底栏的间距正好 12dp。
            .padding(bottom = chipRowBottom - 6.dp),
    ) {
        FloatingFilterChips(
            backdrop = overlayBackdrop,
            labels = listLabels,
            selectedLabel = selectedLabel,
            onSelect = { label -> listAnchors[label]?.let { scrollListTo(it) } },
            onSearch = { showFeatureSearch = true },
        )
    }
    AnimatedVisibility(
        visible = chipsVisible && showBackToTop,
        enter = if (GlassDegrade.reduceMotion) {
            fadeIn()
        } else {
            fadeIn() + scaleIn(initialScale = 0.8f)
        },
        exit = if (GlassDegrade.reduceMotion) {
            fadeOut()
        } else {
            fadeOut() + scaleOut(targetScale = 0.8f)
        },
        modifier = Modifier
            .align(Alignment.BottomEnd)
            .padding(end = 16.dp, bottom = chipRowBottom + 36.dp + 12.dp),
    ) {
        // v1.13.1 真机反馈修黑盘：图标此前未指定 tint（默
        // 认黑），深色下玻璃采样纯黑底叠深色 tint 成黑圆
        // 盘、箭头看不见。tint 改 onSurface，钮体加一圈细
        // 描边让轮廓在纯黑/纯白底上可辨（只此一处，顶栏
        // 钮不波及）。
        val backToTopDark =
            MiuixTheme.colorScheme.surfaceContainer.luminance() < 0.5f
        GlassActionButton(
            backdrop = overlayBackdrop,
            onClick = { scrollListTo(0) },
            // 规范第 7 节原型表：回到顶部钮 44dp、图标 22dp。
            modifier = Modifier.size(44.dp),
            borderColor = if (backToTopDark) {
                Color.White.copy(alpha = 0.12f)
            } else {
                Color.Black.copy(alpha = 0.08f)
            },
        ) {
            Icon(
                imageVector = MiuixIcons.Back,
                contentDescription = "回到顶部",
                tint = MiuixTheme.colorScheme.onSurface,
                modifier = Modifier
                    .size(22.dp)
                    // Back 是左向箭头，顺时针转 90° 即向上。
                    .graphicsLayer { rotationZ = 90f },
            )
        }
    }
    if (showFeatureSearch) {
        FeatureSearchPanel(
            backdrop = overlayBackdrop,
            entries = featureSearchEntries(
                onSystemPage = { page ->
                    tab = ToolboxTab.System
                    systemPage = page
                },
                onAppsPage = { page ->
                    tab = ToolboxTab.Apps
                    appsPage = page
                },
                onEarphone = {
                    context.startActivity(
                        Intent(context, EarphoneDetailActivity::class.java),
                    )
                },
                onXm4 = {
                    context.startActivity(
                        Intent(context, Xm4EarphoneDetailActivity::class.java),
                    )
                },
            ),
            onDismiss = { showFeatureSearch = false },
        )
    }
    // 玻璃 Toast 宿主：胶囊行在场时抬到胶囊行上方 12dp，
    // 否则停在底栏上方 12dp（与胶囊行同口径）。
    GlassToastHost(
        backdrop = overlayBackdrop,
        modifier = Modifier
            .align(Alignment.BottomCenter)
            .padding(
                bottom = chipRowBottom + when {
                    chipsVisible && showBackToTop -> 36.dp + 12.dp + 60.dp
                    chipsVisible -> 36.dp + 12.dp
                    // 通知中心页自带胶囊行（v1.14.0），Toast
                    // 同样抬到其上方避让。
                    tab == ToolboxTab.System &&
                        systemPage == SystemPage.Shade -> 36.dp + 12.dp
                    else -> 0.dp
                },
            ),
    )
    }
}

/** 系统页分组（与 SystemScreen 内 SectionTitle 逐字一致，胶囊行与锚点共用）。 */
private val SYSTEM_GROUP_LABELS = listOf(
    "通知中心", "锁屏", "分屏", "桌面与资源库", "搜索", "手势与唤醒", "设备中心",
)

/** 应用页分组（与 AppsScreen 内 SectionTitle 逐字一致）。 */
private val APPS_GROUP_LABELS = listOf(
    "去广告与净化", "界面与沉浸", "输入增强", "工具",
)

/** 功能搜索索引一条：功能名 + 所属分组/页签 + 跳转动作。 */
private data class FeatureEntry(
    val name: String,
    val group: String,
    val tabLabel: String,
    val open: () -> Unit,
)

/**
 * 功能搜索索引（v1.13.0）：系统页 13 入口 + 应用页 13 入
 * 口，与两页总览条目一一对应（功能只出现一次的架构不
 * 变，搜索只是直达通道）；跳转复用宿主已有的 tab/子页
 * setter 与耳机 Activity Intent。
 */
private fun featureSearchEntries(
    onSystemPage: (SystemPage) -> Unit,
    onAppsPage: (AppsPage) -> Unit,
    onEarphone: () -> Unit,
    onXm4: () -> Unit,
): List<FeatureEntry> = listOf(
    FeatureEntry("通知中心主题", "通知中心", "系统") { onSystemPage(SystemPage.Shade) },
    FeatureEntry("锁屏快捷面板", "锁屏", "系统") { onSystemPage(SystemPage.LockPanel) },
    FeatureEntry("锁屏岛", "锁屏", "系统") { onSystemPage(SystemPage.LockIsland) },
    FeatureEntry("90:10 分屏", "分屏", "系统") { onSystemPage(SystemPage.Split9010) },
    FeatureEntry("光栅壁纸", "锁屏", "系统") { onSystemPage(SystemPage.AliveRaster) },
    FeatureEntry("Alive 壁纸", "锁屏", "系统") { onSystemPage(SystemPage.Alive) },
    FeatureEntry("图标日夜切换", "桌面与资源库", "系统") { onSystemPage(SystemPage.NightIcon) },
    FeatureEntry("资源库增强", "桌面与资源库", "系统") { onSystemPage(SystemPage.LibraryPlus) },
    FeatureEntry("荣耀搜索", "搜索", "系统") { onSystemPage(SystemPage.HonorSearch) },
    FeatureEntry("快服务手势改向", "手势与唤醒", "系统") { onSystemPage(SystemPage.QuickGesture) },
    FeatureEntry("长按导航条唤醒", "手势与唤醒", "系统") { onSystemPage(SystemPage.NavWake) },
    FeatureEntry("OPPO Enco Free4", "设备中心", "系统") { onEarphone() },
    FeatureEntry("索尼 WH-1000XM4", "设备中心", "系统") { onXm4() },
    FeatureEntry("掌盟净化", "去广告与净化", "应用") { onAppsPage(AppsPage.PalmPurify) },
    FeatureEntry("掌盟沉浸", "界面与沉浸", "应用") { onAppsPage(AppsPage.PalmImmersive) },
    FeatureEntry("小黑盒去广告与过滤", "去广告与净化", "应用") { onAppsPage(AppsPage.HeyboxAds) },
    FeatureEntry("小黑盒界面精简", "界面与沉浸", "应用") { onAppsPage(AppsPage.HeyboxClean) },
    FeatureEntry("小黑盒浏览增强", "工具", "应用") { onAppsPage(AppsPage.HeyboxBrowse) },
    FeatureEntry("小黑盒媒体与自动化", "工具", "应用") { onAppsPage(AppsPage.HeyboxMedia) },
    FeatureEntry("书旗去广告", "去广告与净化", "应用") { onAppsPage(AppsPage.ShuqiAds) },
    FeatureEntry("书旗界面精简", "界面与沉浸", "应用") { onAppsPage(AppsPage.ShuqiClean) },
    FeatureEntry("QQ阅读夜间解锁", "去广告与净化", "应用") { onAppsPage(AppsPage.QqNight) },
    FeatureEntry("QQ阅读沉浸", "界面与沉浸", "应用") { onAppsPage(AppsPage.QqImmersive) },
    FeatureEntry("输入法玻璃", "界面与沉浸", "应用") { onAppsPage(AppsPage.WetypeGlass) },
    FeatureEntry("内联填充", "输入增强", "应用") { onAppsPage(AppsPage.InlineFill) },
    FeatureEntry("小星自动记账", "工具", "应用") { onAppsPage(AppsPage.XiaoxingAuto) },
)

/**
 * 功能搜索面板（v1.13.0，规范 §6.1 第 12 项）：宿主层玻
 * 璃面板（采样 contentBackdrop、玻璃关回退实色），底部
 * 浮出、imePadding 随键盘上移不被遮；顶部搜索框自动聚
 * 焦，下方结果列表可滚，每行功能名 + 分组/页签，点行关
 * 面板并跳转。返回键先关面板（BackHandler 注册在本组
 * 件内、晚于宿主的子页返回处理，优先响应）。按名称+分
 * 组+页签包含匹配，空查询显示全部。
 */
@Composable
private fun FeatureSearchPanel(
    backdrop: LayerBackdrop?,
    entries: List<FeatureEntry>,
    onDismiss: () -> Unit,
) {
    BackHandler(onBack = onDismiss)
    val context = LocalContext.current
    var query by remember { mutableStateOf("") }
    // 常用置顶（v1.14.0）：空查询按最近打开（经本面板
    // 打开的，见 AppSettings.recentFeatures）倒序在前、
    // 其余按原索引序；有查询时匹配项同样最近打开的排前。
    val recentRank = remember {
        AppSettings.recentFeatures(context)
            .withIndex()
            .associate { it.value to it.index }
    }
    val results = remember(query, entries, recentRank) {
        val q = query.trim()
        val matched = if (q.isEmpty()) {
            entries
        } else {
            entries.filter {
                it.name.contains(q, ignoreCase = true) ||
                    it.group.contains(q, ignoreCase = true) ||
                    it.tabLabel.contains(q, ignoreCase = true)
            }
        }
        // sortedBy 稳定排序：最近打开的按名次在前，未记
        // 录的保持原索引相对序。
        matched.sortedBy { recentRank[it.name] ?: Int.MAX_VALUE }
    }
    val focusRequester = remember { FocusRequester() }
    val keyboard = LocalSoftwareKeyboardController.current
    var shown by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        shown = true
        focusRequester.requestFocus()
        keyboard?.show()
    }
    val reduceMotion = GlassDegrade.reduceMotion
    Box(modifier = Modifier.fillMaxSize()) {
        // 压暗幕无动画直接出现（v1.15.2 与星际口径统一），
        // 只有面板本体走淡入 + 微缩放。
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
        AnimatedVisibility(
            visible = shown,
            modifier = Modifier.align(Alignment.BottomCenter),
            enter = if (reduceMotion) {
                fadeIn()
            } else {
                fadeIn() + scaleIn(initialScale = 0.96f)
            },
            exit = fadeOut(),
        ) {
            val shape = RoundedCornerShape(28.dp)
            val dark = MiuixTheme.colorScheme.surfaceContainer.luminance() < 0.5f
            val shadowColor = Color.Black.copy(alpha = if (dark) 0.22f else 0.10f)
            Column(
                modifier = Modifier
                    .imePadding()
                    .padding(horizontal = 16.dp)
                    .padding(bottom = 16.dp)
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
                    .padding(16.dp),
            ) {
                TextField(
                    value = query,
                    onValueChange = { query = it.replace("\n", "") },
                    label = "搜索功能",
                    useLabelAsPlaceholder = true,
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .focusRequester(focusRequester),
                )
                Spacer(Modifier.height(8.dp))
                if (results.isEmpty()) {
                    Text(
                        text = "没有匹配的功能",
                        fontSize = 14.sp,
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 16.dp),
                    )
                } else {
                    LazyColumn(modifier = Modifier.heightIn(max = 340.dp)) {
                        items(results, key = { it.name }) { entry ->
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(12.dp))
                                    .clickable {
                                        AppSettings.recordFeatureOpened(
                                            context,
                                            entry.name,
                                        )
                                        onDismiss()
                                        entry.open()
                                    }
                                    .padding(horizontal = 8.dp, vertical = 10.dp),
                            ) {
                                Text(
                                    text = entry.name,
                                    fontSize = 16.sp,
                                    color = MiuixTheme.colorScheme.onSurface,
                                )
                                Text(
                                    text = "${entry.tabLabel} · ${entry.group}",
                                    fontSize = 12.sp,
                                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                                    modifier = Modifier.padding(top = 2.dp),
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

/** 悬浮 Dock 内边距：槽行与胶囊边缘之间（泥坛定版 6dp）。 */
private val DOCK_INNER_PADDING = 6.dp

/** 悬浮 Dock 高度（规范第 4 节定版 68dp）。 */
private val DOCK_HEIGHT = 68.dp

/**
 * 悬浮 Dock 栏宽（规范第 4 节新表，v1.11.30 起取代旧的
 * 72dp 槽宽公式）：按栏数定宽——2 栏 224 / 3 栏 288 /
 * 4 栏 320；5 栏起总宽 = 屏宽 − 32dp 五等分。最终宽度
 * 一律封顶屏宽 − 32dp（规范红线，两侧至少留 16dp）。
 */
private fun dockBarWidth(tabCount: Int, screenWidth: Dp): Dp = when (tabCount) {
    2 -> 224.dp
    3 -> 288.dp
    4 -> 320.dp
    else -> screenWidth - 32.dp
}

/** Dock 底边与系统导航区之间的间隙（规范第 4 节定版 16dp）。 */
private val DOCK_BOTTOM_GAP = 16.dp

/**
 * 泥坛 LIQUID（液态）档外壳的对齐边缘模型（aligned
 * surround）：双峰边缘——上弧最亮、下弧次之——以两道
 * border 呈现（宽而弱的内发光带 + 窄的边缘线），外加
 * 向外的多层光晕与定色投影。数值逐项照泥坛 MainTabDock
 * 的 dockAlignedSurround / DockHaloLayers（源自贴吧
 * FloatingDock 的定版表）。
 */
private data class DockSurround(
    val rimTop: Color,
    val rimBottom: Color,
    val haloBase: Color,
    val shadowColor: Color,
)

private fun dockSurround(dark: Boolean): DockSurround = if (dark) {
    DockSurround(
        rimTop = Color.White.copy(alpha = 0.22f),
        rimBottom = Color.White.copy(alpha = 0.10f),
        haloBase = Color.White.copy(alpha = 0.05f),
        shadowColor = Color.Black.copy(alpha = 0.22f),
    )
} else {
    DockSurround(
        rimTop = Color.White.copy(alpha = 0.90f),
        rimBottom = Color.Black.copy(alpha = 0.10f),
        haloBase = Color.Black.copy(alpha = 0.045f),
        shadowColor = Color.Black.copy(alpha = 0.10f),
    )
}

/** 对齐边缘的光晕层表：描边宽 dp → alpha 系数（泥坛定版）。 */
private val DOCK_HALO_LAYERS: List<Pair<Float, Float>> = listOf(
    0.75f to 0.30f, 1.5f to 0.22f, 2.25f to 0.16f, 3f to 0.117f,
    3.75f to 0.085f, 4.5f to 0.062f, 5.25f to 0.045f, 6f to 0.033f,
)

/** 双峰边缘的四段垂直渐变刷（泥坛 dockRimBrush；魔方无高光微调，系数恒 1）。 */
private fun dockRimBrush(surround: DockSurround, factor: Float): Brush {
    val top = surround.rimTop.copy(
        alpha = (surround.rimTop.alpha * factor).coerceAtMost(1f),
    )
    val bottom = surround.rimBottom.copy(
        alpha = (surround.rimBottom.alpha * factor).coerceAtMost(1f),
    )
    return Brush.verticalGradient(
        0f to top,
        0.35f to top.copy(alpha = 0f),
        0.65f to bottom.copy(alpha = 0f),
        1f to bottom,
    )
}

/** 光晕：多层同心描边逐层向外扩、alpha 递减（泥坛 drawDockHalo）。 */
private fun DrawScope.drawDockHalo(haloBase: Color) {
    DOCK_HALO_LAYERS.forEach { (widthDp, factor) ->
        val wPx = widthDp.dp.toPx()
        val half = wPx / 2f
        drawRoundRect(
            color = haloBase.copy(alpha = haloBase.alpha * factor),
            topLeft = Offset(-half, -half),
            size = Size(size.width + wPx, size.height + wPx),
            cornerRadius = CornerRadius(size.height / 2f + half, size.height / 2f + half),
            style = Stroke(width = wPx),
        )
    }
}

/**
 * 悬浮胶囊底栏（v1.2.3 按泥坛现行实现逐参数对齐，v1.3.0 补齐
 * 药丸拖动移植）：
 *
 * - 几何：高 68dp；宽按规范第 4 节新表（v1.11.30 起：
 *   4 栏 320dp，见 [dockBarWidth]），封顶屏宽 −32dp；
 *   两侧 6dp 内边距不变，槽宽由栏宽均分得出；放置是居
 *   中 + 先吃导航条 inset 再留 16dp 间隙（规范第 4 节，
 *   v1.11.30 前为泥坛摆法的 10dp），窗口已沉浸、栏下
 *   就是真内容。
 * - 玻璃开·栏体：相对安静的磨砂基底（v1.11.31 起按小
 *   乐口径与药丸分工，此前的 LIQUID 全表上栏体、药丸只
 *   剩薄膜的搞法是反的）——叠纱深 #121212 α0.32 / 浅
 *   #FAFAFA α0.32，效果链只留饱和 1.5 → 模糊 8dp，不
 *   上透镜/色散，高光压到 0.35；外壳边缘仍走 aligned
 *   surround（双峰边缘 + 八层光晕 + 定色 10dp 投影）。
 * - 选中药丸：液态玻璃主角（v1.11.31）——深色调玻璃
 *   （近黑叠色深 α0.30 / 浅 α0.16）+ 常驻 LIQUID 透
 *   镜 24/24 带色散 + 高光 0.85，拖动时形变与折射跟
 *   着走（Kyant LiquidBottomTabs 指示器的路子；规范第
 *   4 节「深色药丸 + 浅字」指药丸的色调——深色调玻璃、
 *   浅色字，不是实色填充）。拖动系统是 v1.3.0 移植的
 *   泥坛 MainTabDock 同款：[DampedDragAnimation]
 *   目录弹簧组原样（value ζ1.0/k1000、press ζ1.0/k1000、
 *   scaleX ζ0.6/k250、scaleY ζ0.7/k250、velocity
 *   ζ0.5/k300、pressedScale 78/56），手势决策走纯手势机
 *   [DockGestureMachine]（点按 = 零位移拖动、松手吸附最近
 *   栏并导航）；按压时药丸透镜在常驻 24/24 之上再放大
 *   （+10/14 × pressProgress，色散开），胶囊整体橡皮筋平移（4dp
 *   EaseOut 上限）并绽放（上限 +5%）。
 * - 与泥坛的取舍（魔方标签常显口径优先）：泥坛的可见行
 *   标签随药丸接近才长出/淡入，且药丸采样的是页面 +
 *   tabsBackdrop 强调色副本的组合纹理——被药丸盖住的选中
 *   字形只能经药丸纹理到达屏幕。魔方四栏标签必须常显，
 *   若照搬组合采样，可见行字形与副本字形会在药丸滑动时
 *   错位重影。故本版舍弃 tabsBackdrop 副本：药丸只采样
 *   页面 backdrop 做透镜，可见行（图标 + 文字常显、字形色
 *   随药丸位置在未选色与强调色之间 lerp）画在药丸之上，
 *   字形永远清晰不重影；代价是按压时被药丸盖住的字形不
 *   随透镜变形（页面内容仍被透镜放大）。
 * - 玻璃关：同一胶囊变实色，药丸退化为同色薄膜块（拖动、
 *   吸附、按压缩放照常）；悬浮关走库的贴底 NavigationBar
 *   （宿主侧处理，不在这里）。
 */
@Composable
private fun FloatingGlassBar(
    backdrop: LayerBackdrop,
    glass: Boolean,
    tab: ToolboxTab,
    onSelect: (ToolboxTab) -> Unit,
    modifier: Modifier = Modifier,
) {
    val tabs = listOf(
        Triple(ToolboxTab.Home, MiuixIcons.All, "首页"),
        Triple(ToolboxTab.System, MiuixIcons.Tune, "系统"),
        Triple(ToolboxTab.Apps, MiuixIcons.GridView, "应用"),
        Triple(ToolboxTab.Settings, MiuixIcons.Settings, "设置"),
    )
    val shape = RoundedCornerShape(percent = 50)
    // v1.16.0 荣耀通透 SDK 试接：荣耀且支持通透时栏体走系统原生玻璃
    val honorGlass = glass && rememberHonorGlassSupported()
    val scheme = MiuixTheme.colorScheme
    val darkBar = scheme.surfaceContainer.luminance() < 0.5f
    val surround = dockSurround(darkBar)
    // LIQUID 档叠纱（深 #121212 α0.32 / 浅 #FAFAFA α0.32）
    val glassTint = if (darkBar) {
        Color(0xFF121212).copy(alpha = 0.32f)
    } else {
        Color(0xFFFAFAFA).copy(alpha = 0.32f)
    }
    // 选中药丸的深色调玻璃叠色（v1.11.31）：近黑深
    // α0.30 / 浅 α0.16——比栏体叠纱明显更深，药丸以深色
    // 调玻璃的形态浮在磨砂栏体之上。
    val pillColor = Color.Black.copy(alpha = if (darkBar) 0.30f else 0.16f)
    val idleContent = if (darkBar) Color(0xFFF2F2F7) else Color(0xFF3A3A3C)
    val accent = scheme.primary
    val screenWidth = LocalConfiguration.current.screenWidthDp.dp
    val dockWidth = minOf(
        dockBarWidth(tabs.size, screenWidth),
        (screenWidth - 32.dp).coerceAtLeast(0.dp),
    )
    val slotWidth = (dockWidth - DOCK_INNER_PADDING * 2) / tabs.size
    val density = LocalDensity.current
    val slotWidthPx = with(density) { slotWidth.toPx() }
    val dockWidthPx = with(density) { dockWidth.toPx() }
    val isLtr = LocalLayoutDirection.current == LayoutDirection.Ltr
    val selectedIndex = tabs.indexOfFirst { it.first == tab }.coerceAtLeast(0)

    // ── 拖动系统（泥坛 MainTabDock 同构，弹簧参数见类注释）──
    val animationScope = rememberCoroutineScope()
    var currentIndex by remember { mutableIntStateOf(selectedIndex) }
    val offsetAnimation = remember { Animatable(0f) }
    val panelOffset by remember(density, dockWidthPx) {
        derivedStateOf {
            val fraction = (offsetAnimation.value / dockWidthPx).coerceIn(-1f, 1f)
            with(density) {
                4.dp.toPx() * fraction.sign * EaseOut.transform(abs(fraction))
            }
        }
    }
    val onSelectState = rememberUpdatedState(onSelect)
    val tabsState = rememberUpdatedState(tabs)
    val dampedDragAnimation = remember(animationScope) {
        DampedDragAnimation(
            animationScope = animationScope,
            initialValue = selectedIndex.toFloat(),
            valueRange = 0f..(tabs.size - 1).toFloat(),
            visibilityThreshold = 0.001f,
            initialScale = 1f,
            pressedScale = 78f / 56f,
        )
    }
    // 手势决策只在纯手势机里做（泥坛 v1.7.5 的教训：释放时的
    // 导航目标必须来自手势本身的位置，不能读动画的异步状态，
    // 否则快速点按会导航不到）。这里只把指针流翻译成机器
    // 事件、把机器意图执行到动画引擎上。
    val gestureMachine = remember(slotWidthPx, tabs.size, isLtr) {
        DockGestureMachine(
            slotWidthPx = slotWidthPx,
            tabCount = tabs.size,
            isLtr = isLtr,
        )
    }
    fun executeDockIntent(intent: DockGestureIntent) {
        when (intent) {
            is DockGestureIntent.PressStarted -> {
                if (intent.index != dampedDragAnimation.targetValue.roundToInt()) {
                    dampedDragAnimation.updateValue(intent.index.toFloat())
                }
                dampedDragAnimation.press()
            }
            is DockGestureIntent.DragTo -> {
                dampedDragAnimation.updateValue(intent.value)
                animationScope.launch {
                    offsetAnimation.snapTo(offsetAnimation.value + intent.deltaPx)
                }
            }
            is DockGestureIntent.ReleaseSelect -> {
                val wasCurrent = intent.index == currentIndex
                currentIndex = intent.index
                dampedDragAnimation.animateToValue(intent.index.toFloat())
                animationScope.launch {
                    offsetAnimation.animateTo(0f, spring(1f, 300f, 0.5f))
                }
                dampedDragAnimation.release()
                if (wasCurrent) {
                    // 点按已选中栏：currentIndex 不变、下方收集器
                    // 不会触发，直接走宿主选择——「系统页子页时
                    // 再点系统栏回总览」的既有行为靠这条保留。
                    tabsState.value.getOrNull(intent.index)?.let {
                        onSelectState.value(it.first)
                    }
                }
            }
            DockGestureIntent.ReleaseCancel -> {
                dampedDragAnimation.animateToValue(currentIndex.toFloat())
                animationScope.launch {
                    offsetAnimation.animateTo(0f, spring(1f, 300f, 0.5f))
                }
                dampedDragAnimation.release()
            }
        }
    }
    val dockGestureModifier = Modifier.pointerInput(gestureMachine) {
        awaitEachGesture {
            awaitFirstDown(false, PointerEventPass.Initial)
            val down = awaitFirstDown(false)
            gestureMachine.onEvent(
                DockGestureEvent.Down(down.position.x, currentIndex),
            ).forEach(::executeDockIntent)
            val pointerId = down.id
            var finished = false
            while (!finished) {
                val event = awaitPointerEvent()
                val change = event.changes.fastFirstOrNull { it.id == pointerId }
                when {
                    change == null -> {
                        gestureMachine.onEvent(DockGestureEvent.Cancel)
                            .forEach(::executeDockIntent)
                        finished = true
                    }
                    change.changedToUpIgnoreConsumed() -> {
                        gestureMachine.onEvent(DockGestureEvent.Up)
                            .forEach(::executeDockIntent)
                        finished = true
                    }
                    change.position != change.previousPosition -> {
                        gestureMachine.onEvent(
                            DockGestureEvent.Move(change.position.x),
                        ).forEach(::executeDockIntent)
                    }
                }
            }
        }
    }
    // 外部选中变化（宿主切页）只同步药丸位置；导航由下面的
    // 收集器在 currentIndex 变化时统一发出（宿主回调有守卫，
    // 落到当前栏时是空操作）。
    LaunchedEffect(selectedIndex) {
        currentIndex = selectedIndex
    }
    LaunchedEffect(dampedDragAnimation) {
        snapshotFlow { currentIndex }
            .drop(1)
            .collectLatest { index ->
                dampedDragAnimation.animateToValue(index.toFloat())
                tabsState.value.getOrNull(index)?.let {
                    onSelectState.value(it.first)
                }
            }
    }

    Box(
        modifier = modifier
            .navigationBarsPadding()
            .padding(bottom = DOCK_BOTTOM_GAP),
        contentAlignment = Alignment.Center,
    ) {
        Box(
            modifier = Modifier
                .width(dockWidth)
                .height(DOCK_HEIGHT)
                .graphicsLayer {
                    // 胶囊橡皮筋平移 + 按压绽放（泥坛同款上限）
                    translationX = panelOffset
                    val bloom = 1f + 0.05f * dampedDragAnimation.pressProgress
                    scaleX = bloom
                    scaleY = bloom
                },
        ) {
            // ── 外壳：荣耀通透 SDK 原生玻璃优先；否则玻璃开走
            // LIQUID 链 + 对齐边缘；关走实色。药丸/手势不变。──
            if (honorGlass) {
                HonorGlassShell(
                    modifier = Modifier
                        .fillMaxSize()
                        .shadow(
                            elevation = 10.dp,
                            shape = shape,
                            clip = false,
                            ambientColor = surround.shadowColor,
                            spotColor = surround.shadowColor,
                        )
                        .clip(shape)
                        .border(1.5.dp, dockRimBrush(surround, 1f), shape),
                    cornerRadius = DOCK_HEIGHT / 2,
                )
            } else Box(
                modifier = Modifier
                    .fillMaxSize()
                    .shadow(
                        elevation = 10.dp,
                        shape = shape,
                        clip = false,
                        ambientColor = surround.shadowColor,
                        spotColor = surround.shadowColor,
                    )
                    .then(
                        if (glass) {
                            Modifier
                                .drawBackdrop(
                                    backdrop = backdrop,
                                    shape = { shape },
                                    effects = {
                                        // 磨砂基底（v1.11.31）：只
                                        // 留饱和 + 模糊，不上透镜/
                                        // 色散，液态表现让给药丸。
                                        colorControls(saturation = 1.5f)
                                        blur(8.dp.toPx())
                                    },
                                    highlight = { Highlight(alpha = 0.35f) },
                                    shadow = { null },
                                    onDrawSurface = { drawRect(glassTint) },
                                )
                                // 光晕贴在轮廓外侧：必须在 clip 之前画，
                                // 否则被裁掉（泥坛同款顺序）
                                .drawBehind { drawDockHalo(surround.haloBase) }
                        } else {
                            Modifier.background(scheme.surfaceContainer, shape)
                        },
                    )
                    .clip(shape)
                    .then(
                        if (glass) {
                            Modifier
                                .border(3.dp, dockRimBrush(surround, 0.25f), shape)
                                .border(1.5.dp, dockRimBrush(surround, 1f), shape)
                        } else {
                            Modifier.border(
                                1.dp,
                                if (darkBar) {
                                    Color.White.copy(alpha = 0.10f)
                                } else {
                                    Color.Black.copy(alpha = 0.07f)
                                },
                                shape,
                            )
                        },
                    ),
            )
            // ── 内层条：药丸（透镜）+ 可见行（常显）+ 手势层 ──
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(DOCK_INNER_PADDING),
            ) {
                // 药丸：只采样页面 backdrop（取舍见函数头注释）。
                // 液态玻璃主角（v1.11.31）：透镜常驻 24/24
                // 带色散（不再是旧版静止时透镜为零、只剩近
                // 黑薄膜的扁平色块），按压时在常驻值之上再
                // 放大；高光常驻，拖动的 layerBlock 形变
                // （速度拉伸）继续作用于透镜。
                // 省电降档（规范 §6.9）：关色散、高光降档，
                // 折射与形变保留；正常档参数不变。
                val pillPowerSave = GlassDegrade.powerSave
                val pillModifier = if (glass) {
                    Modifier.drawBackdrop(
                        backdrop = backdrop,
                        shape = { shape },
                        effects = {
                            val p = dampedDragAnimation.pressProgress
                            lens(
                                refractionHeight = min(
                                    24.dp.toPx() + 10.dp.toPx() * p,
                                    size.minDimension / 2f,
                                ),
                                refractionAmount = min(
                                    24.dp.toPx() + 14.dp.toPx() * p,
                                    size.minDimension,
                                ),
                                chromaticAberration = !pillPowerSave,
                            )
                        },
                        highlight = {
                            Highlight(alpha = if (pillPowerSave) 0.45f else 0.85f)
                        },
                        shadow = {
                            Shadow(
                                alpha = 0.25f +
                                    0.75f * dampedDragAnimation.pressProgress,
                            )
                        },
                        innerShadow = {
                            val p = dampedDragAnimation.pressProgress
                            InnerShadow(
                                radius = 8.dp * (0.5f + 0.5f * p),
                                alpha = 0.5f + 0.5f * p,
                            )
                        },
                        layerBlock = {
                            scaleX = dampedDragAnimation.scaleX
                            scaleY = dampedDragAnimation.scaleY
                            val velocity = dampedDragAnimation.velocity / 10f
                            scaleX /= 1f - (velocity * 0.75f).coerceIn(-0.2f, 0.2f)
                            scaleY *= 1f - (velocity * 0.25f).coerceIn(-0.2f, 0.2f)
                        },
                        onDrawSurface = {
                            val p = dampedDragAnimation.pressProgress
                            // 深色调叠色常驻（按压时只略减，
                            // 不再像旧版那样淡到为零）
                            drawRect(pillColor, alpha = 1f - 0.3f * p)
                            drawRect(Color.Black.copy(alpha = 0.03f * p))
                        },
                    )
                } else {
                    Modifier.background(pillColor, shape)
                }
                Box(
                    Modifier
                        .width(slotWidth)
                        .fillMaxHeight()
                        .graphicsLayer {
                            translationX =
                                if (isLtr) {
                                    dampedDragAnimation.value * slotWidthPx
                                } else {
                                    -dampedDragAnimation.value * slotWidthPx
                                }
                            if (!glass) {
                                scaleX = dampedDragAnimation.scaleX
                                scaleY = dampedDragAnimation.scaleY
                            }
                        }
                        .then(pillModifier),
                )
                // 可见行：图标 + 文字常显（魔方既有口径），画在
                // 药丸之上保证字形不被透镜/薄膜压沉；条目只带
                // 语义（无指针输入），点按与拖动都由手势层经
                // 手势机统一处理（泥坛 DockItem 同款分工）。
                Row(Modifier.fillMaxSize()) {
                    tabs.forEachIndexed { index, (value, icon, label) ->
                        val progress = (1f - abs(index.toFloat() - dampedDragAnimation.value))
                            .coerceIn(0f, 1f)
                        val contentColor = lerp(idleContent, accent, progress)
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxHeight()
                                .clip(shape)
                                .semantics(mergeDescendants = true) {
                                    role = Role.Tab
                                    selected = tab == value
                                    onClick { currentIndex = index; true }
                                },
                            contentAlignment = Alignment.Center,
                        ) {
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                Icon(
                                    imageVector = icon,
                                    contentDescription = label,
                                    tint = contentColor,
                                    modifier = Modifier
                                        .size(22.dp)
                                        .graphicsLayer {
                                            val s = 1f +
                                                0.2f * progress * dampedDragAnimation.pressProgress
                                            scaleX = s
                                            scaleY = s
                                        },
                                )
                                Text(
                                    text = label,
                                    fontSize = 11.sp,
                                    lineHeight = 13.sp,
                                    color = contentColor,
                                    fontWeight = FontWeight.Medium,
                                )
                            }
                        }
                    }
                }
                // 手势层：盖满内层条，按下即入机（无 touch slop，
                // 点按是零位移拖动），与泥坛的姿势一致。
                Box(
                    Modifier
                        .fillMaxSize()
                        .then(dockGestureModifier),
                )
            }
        }
    }
}

/**
 * 首页：状态总览 + 本机信息 + 重启区（v1.11.24 按小乐给的
 * SukiSU 管理器首页参考图改版，版式逐项对位）：
 * - 顶行右上角电源图标按钮 = 软重启快捷入口：点击弹确认，
 *   确认后走真·框架级软重启（root 执行 setprop
 *   ctl.restart zygote，v1.11.31 起，见
 *   [frameworkSoftRebootViaRoot]），与页内「重启系统界面」
 *   （只重启 SystemUI 的令牌通道）是两个不同的动作；页内
 *   重启三行仍是完整入口、两者并存。
 * - 大标题「魔方」粗黑大字（参考图 SukiSU 的排法）。
 * - 状态大卡改浅色柔和色调（参考图浅绿「工作中」卡）：
 *   激活三态真值不变（自检标记或激活状态文件双信号，见
 *   [ActivationStatus]），配色按三态分——运行中绿、旧版
 *   hook 在跑琥珀、未激活红；日夜两主题都取柔和色（夜间
 *   用深色调同系底）。卡内顶部 chips 行（版本号 / LSPosed /
 *   作用域数）、大号状态字、右侧出血的大号状态图形（对
 *   勾 / 感叹 / 叉，按三态换形）；整卡仍可点开 LSPosed
 *   管理器（v1.2.1 点名口径不变）。
 * - 双列数据瓦片（参考图「12 超级用户 / 5 模块」排法：
 *   大数字在上、小标签在下）：左 = 已启用模块数（v1.11.26
 *   大开关口径：按功能模块计的已启用/总数，见
 *   [countFeatureSwitches]），右 = 作用域宿主数（与大卡副
 *   文案同一 scopeCount 口径：声明作用域去重并去掉魔方
 *   自身后的不同宿主包数）。
 * - 「本机信息」整卡沿用行式列表（机型/系统版本/Android
 *   版本/内核版本，全是真读的系统值）；「重启作用域」卡
 *   三行 + 全部作用域入口、底部停用旧模块提示卡均不动。
 */
@Composable
private fun HomeScreen(
    state: HomeState,
    syncHint: String?,
    activationState: ActivationUiState,
    activationFileVersion: Int?,
    scopeCount: Int,
    bottomInset: Dp,
    onPowerClick: () -> Unit,
    glassSuppressed: Boolean,
    onOpenLsposed: () -> Unit,
    onRestartSystemUi: () -> Unit,
    onRestartLauncher: () -> Unit,
    onForceStopServiceCenter: () -> Unit,
    onOpenScopeRestart: () -> Unit,
) {
    // 生效主题的深浅：跟 Dock 同口径按 surface 亮度判
    //（应用内可强制深浅，不能只看系统）。
    val darkTheme = MiuixTheme.colorScheme.surface.luminance() < 0.5f
    // 玻璃供给（v1.11.30）：宿主经 LocalPageBackdrop 下发
    // 的页面底色采样；为 null（玻璃关）或弹窗在场被宿主
    // 压制（glassSuppressed）时，大卡与电源钮走实色旧形态。
    val pageBackdrop = LocalPageBackdrop.current
    val heroGlass = pageBackdrop != null && !glassSuppressed
    Scaffold(
        containerColor = MiuixTheme.colorScheme.surface,
        contentWindowInsets = WindowInsets(0.dp),
    ) { _ ->
        // 顶栏渐进模糊（规范 9.8，v1.11.40）：大标题行从滚动
        // 内容里提出来钉在顶栏区（状态栏 inset + 12dp 呼吸 +
        // 标题行 48dp = 顶栏总高，与宿主估算高逐值一致），
        // 内容滚到其下被渐进模糊。电源钮仍是单独的悬浮玻璃
        // 圆钮、在模糊带上层，钮本身不进模糊采样源；采样改
        // 采模糊带输出（v1.11.43，宿主经 LocalTopBarBackdrop
        // 下发），不再只采平底色变实色盘。状态大卡与其余内
        // 容层零改动。
        TopBarBlurHost(
            backgroundColor = MiuixTheme.colorScheme.surface,
            initialTopBarHeight = statusBarTopInset() + 60.dp,
            topBar = {
                // 模糊带采样层由 TopBarBlurHost 在顶栏子树内
                // 下发，必须在 topBar lambda 里读（宿主外读到
                // 的是上层的值）。
                val bandBackdrop = LocalTopBarBackdrop.current
                Column(
                    modifier = Modifier
                        .statusBarsPadding()
                    // 标题行顶部留白（v1.11.31）：此前只有
                    // statusBarsPadding、其后零留白，大标题
                    // 与电源玻璃钮几乎贴着状态栏下沿（真机
                    // 截图实证）；状态栏 inset 之下再留 12dp
                    // 呼吸，玻璃钮距 inset ≥8dp（规范 9.2）。
                    .padding(top = 12.dp, start = 16.dp, end = 16.dp),
            ) {
                // ── 标题行：大标题 + 右端电源钮（软重启快捷
                // 入口，v1.11.25 起与标题同行居中对齐：48dp
                // 触控区、图标 24dp、线条加粗到与参考图
                // SukiSU 电源键一致的 2.8dp）──
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "魔方",
                        fontSize = 40.sp,
                        // 字重（v1.11.27）：ExtraBold 在真机上
                        // 笔画发胀，小乐点名降到 Bold。
                        fontWeight = FontWeight.Bold,
                        color = MiuixTheme.colorScheme.onSurface,
                    )
                    Spacer(Modifier.weight(1f))
                    // 电源钮（v1.11.30，规范 9.2）：单独的悬
                    // 浮玻璃圆钮（采样口径 v1.11.43 改为优先
                    // 采模糊带输出、无带时回落页面底色，做法
                    // 见 GlassActionButton）；玻璃关/弹窗在场
                    // 时回退原生 IconButton。点击只通知宿主
                    // 弹确认（弹窗状态在宿主层）。
                    GlassActionButton(
                        backdrop = if (heroGlass) {
                            bandBackdrop ?: pageBackdrop
                        } else {
                            null
                        },
                        onClick = onPowerClick,
                        modifier = Modifier.size(48.dp),
                    ) {
                        PowerIcon(
                            tint = MiuixTheme.colorScheme.onSurface,
                            modifier = Modifier.size(24.dp),
                        )
                    }
                }
                }
            },
        ) { topPadding ->
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    // 内容顶部留白 = 顶栏总高（宿主回传）+ 旧
                    // 标题行底距 16dp，大卡与标题行的初始间距
                    // 与旧版逐值一致。
                    .padding(top = topPadding + 16.dp),
            ) {
                Column(
                    modifier = Modifier
                        .padding(horizontal = 16.dp)
                        // 底部留白（v1.11.27）：bottomInset 的公式
                        // （栏高 68 + 栏底间隙 16（v1.11.30 前为
                        // 10）+ 呼吸 16 + 导航条 inset）静态核算滚
                        // 到底净空本有 48dp，但
                        // v1.11.25 真机截图里「重启作用域」组仍沉在
                        // 悬浮栏后、副文案被玻璃折射扭糊——真机侧
                        // insets 报告值与 Dock 实际占位存在公式外
                        // 差额，固定量从 32dp 提到 96dp 兜底：滚到
                        // 最底时整组停在栏上沿之上、净空 ≥16dp。
                        // 只加内容侧留白，不动底栏、不垫实色带。
                        .padding(bottom = 96.dp + bottomInset),
                ) {

                // ── 状态大卡（浅色柔和底 + chips + 大状态字 +
                // 右侧出血大图形；三态换色：绿/琥珀/红）──
                val heroBg = when (activationState) {
                    ActivationUiState.Active ->
                        if (darkTheme) Color(0xFF17351D) else Color(0xFFE2F4E1)
                    ActivationUiState.ActiveOld ->
                        if (darkTheme) Color(0xFF3A2A10) else Color(0xFFFBEED3)
                    ActivationUiState.Inactive ->
                        if (darkTheme) Color(0xFF3A1D1D) else Color(0xFFF9E3E3)
                }
                val heroAccent = when (activationState) {
                    ActivationUiState.Active ->
                        if (darkTheme) Color(0xFF6CC46F) else Color(0xFF43A047)
                    ActivationUiState.ActiveOld ->
                        if (darkTheme) Color(0xFFF0A13C) else Color(0xFFDD7E06)
                    ActivationUiState.Inactive ->
                        if (darkTheme) Color(0xFFE57373) else Color(0xFFD64545)
                }
                val heroChipBg = when (activationState) {
                    ActivationUiState.Active ->
                        if (darkTheme) Color(0xFF27512D) else Color(0xFFC6E8C1)
                    ActivationUiState.ActiveOld ->
                        if (darkTheme) Color(0xFF54401C) else Color(0xFFF6DFB2)
                    ActivationUiState.Inactive ->
                        if (darkTheme) Color(0xFF542A2A) else Color(0xFFF3C8C8)
                }
                // 大卡本体（v1.11.30，规范 9.2）：玻璃开时是
                // 悬浮液态玻璃卡——材质与底栏同一套 LIQUID
                // 链，采样源只有页面底色（pageBackdrop，见宿
                // 主采样分工），三态色改作玻璃叠色（α0.72）
                // 保留状态识别；结构（chips/大状态字/右侧图
                // 形/点击开 LSPosed）与文字清晰层一律不动。
                // 玻璃关/弹窗在场时回退原来的实色柔和底。
                val heroShape = RoundedCornerShape(24.dp)
                val heroShadowColor = Color.Black.copy(
                    alpha = if (darkTheme) 0.22f else 0.10f,
                )
                // 按压反馈（规范 9.7，v1.11.38）：大卡是静态
                // 玻璃卡、不可拖动，不做拖拽形变；只补轻量
                // 按压反馈——按下整卡微缩到 0.98、松手弹簧
                // 回弹。缩放走 graphicsLayer 只作用于渲染
                // 层，占位尺寸不变；采样源仍只有页面底色，
                // 缩放不影响采样（红线照旧）。玻璃关（实色
                // 底）时同一反馈照常生效，它是按压反馈、不
                // 是玻璃形变。
                val heroInteraction = remember { MutableInteractionSource() }
                val heroPressed by heroInteraction.collectIsPressedAsState()
                val heroPressScale by animateFloatAsState(
                    targetValue = if (heroPressed) 0.98f else 1f,
                    animationSpec = spring(dampingRatio = 0.6f, stiffness = 500f),
                    label = "heroPressScale",
                )
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .graphicsLayer {
                            scaleX = heroPressScale
                            scaleY = heroPressScale
                        }
                        .then(
                            if (heroGlass) {
                                Modifier.shadow(
                                    elevation = 10.dp,
                                    shape = heroShape,
                                    clip = false,
                                    ambientColor = heroShadowColor,
                                    spotColor = heroShadowColor,
                                )
                            } else {
                                Modifier
                            },
                        )
                        .then(
                            if (heroGlass) {
                                Modifier.liquidGlass(
                                    backdrop = pageBackdrop!!,
                                    shape = heroShape,
                                    tint = heroBg.copy(alpha = 0.72f),
                                )
                            } else {
                                Modifier.background(heroBg)
                            },
                        )
                        .clip(heroShape)
                        .clickable(
                            interactionSource = heroInteraction,
                            indication = LocalIndication.current,
                        ) { onOpenLsposed() },
                ) {
                    // 右侧出血的大号状态图形（参考图大对勾的
                    // 位置与出血量：圆心压出卡片右下角外）。
                    // v1.11.25 缩小并降不透明度：可见侵入宽度
                    // 160-46=114dp，小于文字区 128dp 的右界，
                    // 图形绝不压到副文案（真机截图实证旧版
                    // 196dp 图形侵入 138dp、文字只留 104dp，
                    // 副文案一截钻到图形下面）。
                    Canvas(
                        modifier = Modifier
                            .align(Alignment.BottomEnd)
                            .graphicsLayer {
                                translationX = 46.dp.toPx()
                                translationY = 42.dp.toPx()
                                alpha = 0.9f
                            }
                            .size(160.dp),
                    ) {
                        val sw = 25.dp.toPx()
                        val r = size.minDimension / 2f - sw / 2f
                        drawCircle(
                            color = heroAccent,
                            radius = r,
                            center = center,
                            style = Stroke(width = sw),
                        )
                        val cap = StrokeCap.Round
                        when (activationState) {
                            ActivationUiState.Active -> {
                                // 对勾：两段折线，圆帽收尾
                                drawLine(
                                    color = heroAccent,
                                    start = Offset(center.x - r * 0.42f, center.y + r * 0.02f),
                                    end = Offset(center.x - r * 0.13f, center.y + r * 0.32f),
                                    strokeWidth = sw,
                                    cap = cap,
                                )
                                drawLine(
                                    color = heroAccent,
                                    start = Offset(center.x - r * 0.13f, center.y + r * 0.32f),
                                    end = Offset(center.x + r * 0.46f, center.y - r * 0.34f),
                                    strokeWidth = sw,
                                    cap = cap,
                                )
                            }
                            ActivationUiState.ActiveOld -> {
                                // 感叹号：竖线 + 圆点
                                drawLine(
                                    color = heroAccent,
                                    start = Offset(center.x, center.y - r * 0.44f),
                                    end = Offset(center.x, center.y + r * 0.14f),
                                    strokeWidth = sw,
                                    cap = cap,
                                )
                                drawCircle(
                                    color = heroAccent,
                                    radius = sw * 0.52f,
                                    center = Offset(center.x, center.y + r * 0.46f),
                                )
                            }
                            ActivationUiState.Inactive -> {
                                // 叉：两段斜线
                                drawLine(
                                    color = heroAccent,
                                    start = Offset(center.x - r * 0.34f, center.y - r * 0.34f),
                                    end = Offset(center.x + r * 0.34f, center.y + r * 0.34f),
                                    strokeWidth = sw,
                                    cap = cap,
                                )
                                drawLine(
                                    color = heroAccent,
                                    start = Offset(center.x + r * 0.34f, center.y - r * 0.34f),
                                    end = Offset(center.x - r * 0.34f, center.y + r * 0.34f),
                                    strokeWidth = sw,
                                    cap = cap,
                                )
                            }
                        }
                    }
                    Column(modifier = Modifier.padding(horizontal = 20.dp, vertical = 18.dp)) {
                        // chips 行：版本号（实心强调色）+ 框架 + 作用域数
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            HeroChip(
                                text = "v${BuildConfig.VERSION_NAME}",
                                bg = heroAccent,
                                fg = Color.White,
                            )
                            HeroChip(
                                text = "LSPosed",
                                bg = heroChipBg,
                                fg = MiuixTheme.colorScheme.onSurface,
                            )
                            HeroChip(
                                text = "作用域 $scopeCount",
                                bg = heroChipBg,
                                fg = MiuixTheme.colorScheme.onSurface,
                            )
                        }
                        Column(modifier = Modifier.padding(top = 20.dp, end = 128.dp)) {
                            Text(
                                text = when (activationState) {
                                    ActivationUiState.Active -> "运行中"
                                    ActivationUiState.ActiveOld -> "旧版运行中"
                                    ActivationUiState.Inactive -> "未激活"
                                },
                                fontSize = 34.sp,
                                // 字重同大标题口径（v1.11.27）：
                                // ExtraBold 发胀，降到 Bold。
                                fontWeight = FontWeight.Bold,
                                color = MiuixTheme.colorScheme.onSurface,
                            )
                            Text(
                                text = when (activationState) {
                                    ActivationUiState.Active ->
                                        "LSPosed 已激活 · 作用域 $scopeCount 个进程"
                                    ActivationUiState.ActiveOld ->
                                        "作用域里跑的还是 versionCode ${activationFileVersion ?: "?"}" +
                                            " 的 hook · 重启作用域后更新至本版"
                                    ActivationUiState.Inactive ->
                                        "请在 LSPosed 里启用本模块 · 作用域 $scopeCount 个进程"
                                },
                                fontSize = 13.sp,
                                color = MiuixTheme.colorScheme.onSurface.copy(alpha = 0.62f),
                                modifier = Modifier.padding(top = 5.dp),
                            )
                        }
                    }
                }

                Spacer(Modifier.height(12.dp))

                // ── 双列数据瓦片（大数字在上、小标签在下）──
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(IntrinsicSize.Max),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Card(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight(),
                    ) {
                        Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp)) {
                            Row(verticalAlignment = Alignment.Bottom) {
                                Text(
                                    text = "${state.featureEnabled}",
                                    fontSize = 34.sp,
                                    fontWeight = FontWeight.ExtraBold,
                                )
                                Text(
                                    text = " / ${state.featureTotal}",
                                    fontSize = 14.sp,
                                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                                    modifier = Modifier.padding(bottom = 4.dp),
                                )
                            }
                            Text(
                                text = "已启用模块",
                                fontSize = 13.5.sp,
                                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                                modifier = Modifier.padding(top = 4.dp),
                            )
                        }
                    }
                    Card(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight(),
                    ) {
                        Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp)) {
                            Text(
                                text = "$scopeCount",
                                fontSize = 34.sp,
                                fontWeight = FontWeight.ExtraBold,
                            )
                            Text(
                                text = "作用域宿主",
                                fontSize = 13.5.sp,
                                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                                modifier = Modifier.padding(top = 4.dp),
                            )
                        }
                    }
                }

                // ── 本机信息卡（机型/系统版本/Android/内核，全真值）──
                SectionTitle(
                    text = "本机信息",
                    insideMargin = PaddingValues(start = 4.dp, top = 16.dp),
                )
                Card(modifier = Modifier.fillMaxWidth()) {
                    DeviceInfoRow("机型", deviceModelLabel())
                    HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp))
                    DeviceInfoRow("系统版本", fullSystemVersion())
                    HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp))
                    DeviceInfoRow(
                        "Android 版本",
                        "${Build.VERSION.RELEASE} · API ${Build.VERSION.SDK_INT}",
                    )
                    HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp))
                    DeviceInfoRow("内核版本", kernelVersion())
                }

                if (syncHint != null) {
                    Spacer(Modifier.height(12.dp))
                    Text(
                        syncHint,
                        fontSize = 13.sp,
                        color = Color(0xFFE5484D),
                    )
                }

                SectionTitle(
                    text = "重启作用域",
                    insideMargin = PaddingValues(start = 4.dp, top = 16.dp),
                )
                Card(modifier = Modifier.fillMaxWidth()) {
                    RestartRow(
                        title = "重启系统界面",
                        summary = "通知中心主题、长按唤醒的改动靠它生效",
                        onClick = onRestartSystemUi,
                    )
                    HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp))
                    RestartRow(
                        title = "重启桌面",
                        summary = "图标日夜切换、资源库桌面部分的改动靠它生效",
                        onClick = onRestartLauncher,
                    )
                    HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp))
                    RestartRow(
                        title = "强停快服务",
                        summary = "快服务改向的改动靠它生效",
                        onClick = onForceStopServiceCenter,
                    )
                    HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp))
                    HelpRow(
                        title = "全部作用域",
                        help = "按功能分组勾选宿主、批量重启（v1.6.2）",
                        onClick = onOpenScopeRestart,
                    ) {
                        Text(text = "›", color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
                    }
                }

                Spacer(Modifier.height(20.dp))
                Card(modifier = Modifier.fillMaxWidth()) {
                    HelpRow(
                        title = "从旧模块换过来？",
                        help = "装上魔方后，请在 LSPosed 里停用或卸载原来的同名模块，" +
                            "避免同一功能被挂两遍。",
                    )
                }
            }
        }
        }
        // 软重启确认弹窗已提至宿主层（v1.11.30）：由
        // ToolboxHost 以 GlassConfirmDialog 渲染（液态玻璃，
        // 见宿主采样分工），本页只经 onPowerClick 触发、
        // onRestartSystemUi 保留给页内「重启系统界面」行。
    }
}

/** 状态大卡 chips 行的一枚小标签（参考图 LKM / 自定义 / 超级模式的排法）。 */
@Composable
private fun HeroChip(text: String, bg: Color, fg: Color) {
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(50))
            .background(bg)
            .padding(horizontal = 9.dp, vertical = 3.dp),
    ) {
        Text(
            text = text,
            fontSize = 11.sp,
            fontWeight = FontWeight.SemiBold,
            color = fg,
        )
    }
}

/**
 * 电源符号（参考图右上角同款字形：顶部开口圆弧 + 竖线）。
 * miuix 0.8.8 图标库没有电源图标，用 Canvas 按字形原样描：
 * 圆弧自顶端缺口两侧起止（-50° 起顺时针 280°），竖线从
 * 缺口上方压进圆心方向。
 */
@Composable
private fun PowerIcon(tint: Color, modifier: Modifier = Modifier) {
    Canvas(modifier = modifier) {
        // 线条粗细与参考图 SukiSU 电源键一致（24dp 字形
        // 配 2.8dp 描边；旧版 2.3dp 在 26dp 上偏细偏飘，
        // 小乐点名，v1.11.25 改）。
        val stroke = 2.8.dp.toPx()
        val r = size.minDimension / 2f - stroke
        drawArc(
            color = tint,
            startAngle = -50f,
            sweepAngle = 280f,
            useCenter = false,
            topLeft = Offset(center.x - r, center.y - r),
            size = Size(r * 2f, r * 2f),
            style = Stroke(width = stroke, cap = StrokeCap.Round),
        )
        drawLine(
            color = tint,
            start = Offset(center.x, center.y - r - stroke * 0.7f),
            end = Offset(center.x, center.y - r * 0.28f),
            strokeWidth = stroke,
            cap = StrokeCap.Round,
        )
    }
}

/** 读系统属性（反射 SystemProperties.get），读不到返回 null。 */
private fun systemProp(key: String): String? = runCatching {
    val cls = Class.forName("android.os.SystemProperties")
    cls.getMethod("get", String::class.java).invoke(null, key) as? String
}.getOrNull()?.takeIf { it.isNotBlank() }

/**
 * 机型文案：营销名优先（ro.product.marketname 等，荣耀机
 * 上能读到如 Magic7 Pro），读不到回退 Build.MODEL；两者
 * 不同时并排给出，避免只剩一串型号代码。
 */
private fun deviceModelLabel(): String {
    val market = systemProp("ro.product.marketname")
        ?: systemProp("ro.product.odm.marketname")
        ?: systemProp("ro.config.marketing_name")
    val model = Build.MODEL
    return when {
        market == null || market == model -> model
        else -> "$market（$model）"
    }
}

/**
 * 系统版本完整串：ro.build.display.id 优先（真机形如
 * 11.0.0.117(SP2C00E117R102P1H1)，与系统「关于手机」的
 * 版本号一行同源），读不到回退 Build.DISPLAY 原值。
 */
private fun fullSystemVersion(): String =
    systemProp("ro.build.display.id") ?: Build.DISPLAY

/**
 * 内核版本完整串：/proc/version 首行优先（整串，与系统
 * 「关于手机」的内核版本一行同源），读不到回退
 * os.version 系统属性（短串）。内容只截取不改写。
 */
private fun kernelVersion(): String {
    runCatching { File("/proc/version").readText().trim() }
        .getOrNull()
        ?.takeIf { it.isNotBlank() }
        ?.let { return it }
    return System.getProperty("os.version")?.takeIf { it.isNotBlank() } ?: "未知"
}

/** 本机信息卡的一行：项名在上、真值在下（值串普遍较长，不挤一行）。 */
@Composable
private fun DeviceInfoRow(label: String, value: String) {
    Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp)) {
        Text(
            text = label,
            fontSize = 12.sp,
            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
        )
        Text(
            text = value,
            fontSize = 13.5.sp,
            modifier = Modifier.padding(top = 2.dp),
        )
    }
}

/**
 * 打开 LSPosed 管理器：优先走它的桌面启动 Intent，取不
 * 到就直指其主界面组件，再取不到退到它的应用详情页，
 * 全失败给 Toast。三段都失败的典型原因是管理器被隐藏
 * 或寄生在别的宿主里，此时提示去 LSPosed 寄主里找。
 */
private fun openLsposedManager(context: Context) {
    val pkg = "org.lsposed.manager"
    val launched = runCatching {
        val intent = context.packageManager.getLaunchIntentForPackage(pkg)
            ?: Intent().apply {
                component = ComponentName(pkg, "org.lsposed.manager.ui.activity.MainActivity")
            }
        context.startActivity(intent)
    }.isSuccess
    if (launched) return
    val detailOpened = runCatching {
        context.startActivity(
            Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
                data = Uri.parse("package:$pkg")
            },
        )
    }.isSuccess
    if (!detailOpened) {
        GlassToast.show("没找到 LSPosed 管理器", fallback = context)
    }
}

/**
 * 首页重启区的一行：点行直接执行，行尾一个重启图标示意
 * 可点；解释说明无条件收进标题旁 ?（规范第 5 节，不再
 * 按长度阈值决定）。
 */
@Composable
private fun RestartRow(
    title: String,
    summary: String,
    onClick: () -> Unit,
) {
    HelpRow(title = title, help = summary, onClick = onClick) {
        Icon(
            imageVector = MiuixIcons.Refresh,
            contentDescription = null,
            tint = MiuixTheme.colorScheme.primary,
        )
    }
}

// ── 重启作用域页（v1.6.2，小乐按药师·荣耀高级设置的同名页点名） ──

/** 一个宿主条目：包名 + 它在本组里被哪个功能引用（行内小字）。 */
private data class ScopeHost(
    val pkg: String,
    val refNote: String,
    /** 仅探针模式才装 hook 的宿主：页面直接不显示（v1.6.3）。 */
    val probeOnly: Boolean = false,
)

/** 一个功能分组（与 ToolboxHook 的宿主分发逐项核对，见下）。 */
private data class ScopeGroup(val title: String, val hosts: List<ScopeHost>)

/**
 * 分组与宿主全清单。数据源 = 清单里的 xposedscope 全量
 * 32 项去掉魔方自身（自身包名只是激活自检标记、不是任何
 * 功能的 hook 宿主，不列），其余 31 个宿主按功能分组；同一
 * 宿主被多个功能用时在各组里都列（药师同款做法）：
 * - 通知中心主题：systemui 本体 + launcher 只读探针
 *   （ShadeClockHook 的两个分发分支）+ 控制中心进程的
 *   设备中心退出信号发送侧（v1.11.19 合入；该宿主本身
 *   早在 v1.4.0 随耳机功能进作用域清单，计数不变）；
 * - 锁屏：锁屏快捷面板（LockPanel，v1.9.0 合入）的
 *   systemui 本体 + 锁屏岛（v1.17.0 合入）的 systemui 本体
 *   与主题编辑（指纹避让解除）+ 光栅壁纸（v1.19.0 合入）的 systemui 本体；
 * - 分屏：90:10 分屏（v1.18.0 合入）的 systemui 本体
 *   （与锁屏等共用同一宿主，不新增作用域项）；
 * - 手势与唤醒：快服务改向的 servicecenter + AI 侧边栏
 *   调出的 hndockbar（v1.11.10）+ 长按唤醒的 systemui
 *   两个包名候选与 magicvoice/brain（后两者只在探针模式
 *   下装 hook、probeOnly 标记，页面不显示）；
 * - 桌面：launcher（日夜图标 + 资源库增强 + 通知中心主题
 *   探针共用）+ 资源库的 hiboard/search；
 * - 耳机：Free4/XM4 的五个宿主（systemui 内的状态栏图标/
 *   控制中心卡 + 蓝牙/耳机服务/SWS/控制中心四进程，与
 *   ToolboxHook 分发一致）；
 * - 应用增强：掌盟净化的 com.tencent.qt.qtl + 小黑盒增强的
 *   com.max.xiaoheihe（v1.7.0 起同组并列）+ 书旗净化的
 *   com.shuqi.controller（v1.11.20 起同组并列）+ QQ阅读净化
 *   的 com.qq.reader（v1.11.46 起同组并列）+ 输入法玻璃的
 *   两个输入法（v1.8.0 起同组）+ 内联填充的系统框架与
 *   六个输入法（v1.11.0 起同组，微信/豆包与输入法玻璃共用
 *   一行、注记合并）+ 小星自动记账的微信与支付宝
 *   （v1.11.28 起同组并列）+ 小星记账本体（v1.11.39 起
 *   同组并列，只读同步账户清单、不写入）。
 */
private val SCOPE_GROUPS: List<ScopeGroup> = listOf(
    ScopeGroup(
        "通知中心主题",
        listOf(
            ScopeHost("com.android.systemui", "通知中心主题"),
            ScopeHost("com.hihonor.android.launcher", "通知中心主题 · 桌面只读探针"),
            ScopeHost("com.hihonor.controlcenter", "通知中心主题 · 设备中心退出信号"),
        ),
    ),
    ScopeGroup(
        "锁屏",
        listOf(
            ScopeHost("com.android.systemui", "锁屏快捷面板"),
            ScopeHost("com.android.systemui", "锁屏岛"),
            ScopeHost("com.hihonor.wallpapereditor", "锁屏岛 · 主题编辑指纹避让"),
            ScopeHost("com.hihonor.soundrecorder", "锁屏岛 · 录音波形"),
            ScopeHost("com.autonavi.minimap", "锁屏岛 · 沉浸导航（默认关）"),
            ScopeHost("com.baidu.BaiduMap", "锁屏岛 · 沉浸导航（默认关）"),
            ScopeHost("com.android.systemui", "光栅壁纸 · 锁屏模糊同步"),
        ),
    ),
    ScopeGroup(
        "分屏",
        listOf(
            ScopeHost("com.android.systemui", "90:10 分屏"),
        ),
    ),
    ScopeGroup(
        "手势与唤醒",
        listOf(
            ScopeHost("com.hihonor.servicecenter", "快服务手势改向"),
            ScopeHost("com.hihonor.hndockbar", "快服务手势改向 · AI 侧边栏"),
            ScopeHost("com.android.systemui", "长按导航条唤醒"),
            ScopeHost("com.hihonor.systemui", "长按导航条唤醒"),
            ScopeHost("com.hihonor.magicvoice", "长按导航条唤醒 · 仅探针模式", probeOnly = true),
            ScopeHost("com.hihonor.brain", "长按导航条唤醒 · 仅探针模式", probeOnly = true),
        ),
    ),
    ScopeGroup(
        "桌面",
        listOf(
            ScopeHost("com.hihonor.android.launcher", "日夜图标 / 资源库增强"),
            ScopeHost("com.hihonor.hiboard", "资源库增强"),
            ScopeHost("com.hihonor.search", "资源库增强 / 应用别名"),
        ),
    ),
    ScopeGroup(
        "耳机",
        listOf(
            ScopeHost("com.android.systemui", "耳机状态栏图标 / 控制中心卡"),
            ScopeHost("com.android.bluetooth", "Free4 / XM4 蓝牙协议"),
            ScopeHost("com.hihonor.audioaccessorymanager", "Free4 / XM4 设备面板"),
            ScopeHost("com.hihonor.imedia.sws", "Free4 / XM4 媒体输出"),
            ScopeHost("com.hihonor.controlcenter", "Free4 / XM4 设备中心卡"),
        ),
    ),
    ScopeGroup(
        "应用增强",
        listOf(
            ScopeHost("com.tencent.qt.qtl", "掌盟净化"),
            ScopeHost("com.max.xiaoheihe", "小黑盒增强"),
            ScopeHost("com.shuqi.controller", "书旗净化"),
            ScopeHost("com.qq.reader", "QQ阅读净化"),
            ScopeHost("com.tencent.wetype", "输入法玻璃 / 内联填充"),
            ScopeHost("com.bytedance.android.doubaoime", "输入法玻璃 / 内联填充"),
            ScopeHost("android", "内联填充 · 系统框架"),
            ScopeHost("com.xiaomi.type", "内联填充"),
            ScopeHost("com.sohu.inputmethod.sogou", "内联填充"),
            ScopeHost("com.baidu.input", "内联填充"),
            ScopeHost("com.iflytek.inputmethod", "内联填充"),
            ScopeHost("com.tencent.mm", "小星自动记账"),
            ScopeHost("com.eg.android.AlipayGphone", "小星自动记账"),
            ScopeHost("com.cxincx.xxjz", "小星自动记账 · 账户同步（只读）"),
        ),
    ),
)

/** 宿主在本机的应用名；没装返回 null（页面据此直接不显示该行，v1.6.3）。 */
private fun scopeHostLabel(context: Context, pkg: String): String? = runCatching {
    val pm = context.packageManager
    pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)).toString()
}.getOrNull()

/**
 * 「全部作用域」页：按功能分组列全部 hook 宿主（应用名 +
 * 包名 + 引用注记），逐行勾选、每组可整组勾/清，页尾
 * 全选/取消全选 + 「重启选中」统一执行，执行后逐行回显
 * 结果并给汇总。未安装的宿主行与仅探针模式的宿主行直接
 * 不显示、分组计数也不含它们，整组无行则整组不显示
 * （v1.6.3）。入口只在首页重启卡（全应用唯一重启入口
 * 的定版不变）；页尾操作区随列表同滚、不做固定底栏——
 * 固定底区刚在选应用页被点名难看，这里不重蹈。
 */
@Composable
private fun ScopeRestartScreen(onBack: () -> Unit, bottomInset: Dp = 0.dp) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    // 勾选键 = 「组序:包名」：同一宿主在多组出现时各算一行，
    // 执行时按包名去重只重启一次、结果按包名回显到每一行。
    val labels = remember {
        SCOPE_GROUPS.flatMap { it.hosts }.map { it.pkg }.distinct()
            .associateWith { scopeHostLabel(context, it) }
    }
    // 实际展示的分组：滤掉未安装与仅探针模式的宿主行，
    // 整组无行则整组不显示；勾选键的组序以此清单为准。
    val visibleGroups = remember(labels) {
        SCOPE_GROUPS.mapNotNull { group ->
            val hosts = group.hosts.filter { !it.probeOnly && labels[it.pkg] != null }
            if (hosts.isEmpty()) null else ScopeGroup(group.title, hosts)
        }
    }
    var checked by remember { mutableStateOf<Set<String>>(emptySet()) }
    var running by remember { mutableStateOf(false) }
    var results by remember { mutableStateOf<Map<String, Boolean>>(emptyMap()) }

    fun key(groupIndex: Int, pkg: String) = "$groupIndex:$pkg"
    fun groupKeys(groupIndex: Int): List<String> =
        visibleGroups[groupIndex].hosts
            .map { key(groupIndex, it.pkg) }
    val selectedPkgs = checked.map { it.substringAfter(':') }.distinct()

    BlurTopBarScaffold(
        topBar = {
            TopAppBar(
                title = "重启作用域",
                // 顶栏渐进模糊（规范 9.8）：栏体透明，内容滚到
                // 其下由模糊带处理；返回钮仍是独立玻璃圆钮。
                // 距边由 TopBarBackButton 自带 16dp（规范 11.5；
                // miuix 0.8.8 槽位无内置距边，见 GlassUi 注释）。
                color = Color.Transparent,
                navigationIcon = {
                    TopBarBackButton(onClick = onBack)
                },
            )
        },
        initialTopBarHeight = statusBarTopInset() + 104.dp,
    ) { topPadding ->
        val listState = rememberLazyListState()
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
                Card(modifier = Modifier.padding(horizontal = 16.dp)) {
                    HelpRow(
                        title = "重启说明",
                        help = "勾选要重启的宿主进程，改完设置的功能靠重启对应宿主生效。" +
                            "系统界面走令牌重启、桌面有令牌兜底，其余宿主走 root 强停；" +
                            "没有 root 的宿主会执行失败，请到系统设置里手动强停。",
                    )
                }
            }
            visibleGroups.forEachIndexed { groupIndex, group ->
                item(key = "group-$groupIndex") {
                    Column {
                        SectionTitle(
                            text = group.title,
                            insideMargin = PaddingValues(start = 4.dp, top = 16.dp),
                        )
                        Card(modifier = Modifier.padding(horizontal = 16.dp)) {
                            Column {
                                val gKeys = groupKeys(groupIndex)
                                val groupAll = gKeys.isNotEmpty() && gKeys.all { it in checked }
                                BasicComponent(
                                    title = "全选本组",
                                    summary = "${gKeys.size} 个可重启宿主",
                                    endActions = {
                                        Checkbox(
                                            checked = groupAll,
                                            onCheckedChange = { v ->
                                                checked = if (v) {
                                                    checked + gKeys
                                                } else {
                                                    checked - gKeys.toSet()
                                                }
                                                results = emptyMap()
                                            },
                                        )
                                    },
                                    onClick = {
                                        checked = if (groupAll) {
                                            checked - gKeys.toSet()
                                        } else {
                                            checked + gKeys
                                        }
                                        results = emptyMap()
                                    },
                                )
                                group.hosts.forEach { host ->
                                    HorizontalDivider(
                                        modifier = Modifier.padding(horizontal = 16.dp)
                                    )
                                    // 能进 visibleGroups 的行必然已安装，label 必有值。
                                    val label = labels[host.pkg] ?: host.pkg
                                    val k = key(groupIndex, host.pkg)
                                    val result = results[host.pkg]
                                    BasicComponent(
                                        title = label,
                                        summary = buildString {
                                            if (label != host.pkg) {
                                                append(host.pkg).append(" · ")
                                            }
                                            append(host.refNote)
                                            if (result != null) {
                                                append(if (result) " · 已重启" else " · 重启失败")
                                            }
                                        },
                                        endActions = {
                                            Checkbox(
                                                checked = k in checked,
                                                onCheckedChange = { v ->
                                                    checked = if (v) {
                                                        checked + k
                                                    } else {
                                                        checked - k
                                                    }
                                                    results = emptyMap()
                                                },
                                            )
                                        },
                                        onClick = {
                                            checked = if (k in checked) {
                                                checked - k
                                            } else {
                                                checked + k
                                            }
                                            results = emptyMap()
                                        },
                                    )
                                }
                            }
                        }
                    }
                }
            }
            item(key = "actions") {
                Column(modifier = Modifier.padding(horizontal = 16.dp)) {
                    Spacer(Modifier.height(20.dp))
                    Row(modifier = Modifier.fillMaxWidth()) {
                        TextButton(
                            text = "全选",
                            onClick = {
                                checked = visibleGroups.indices
                                    .flatMap { groupKeys(it) }.toSet()
                                results = emptyMap()
                            },
                            modifier = Modifier.weight(1f),
                        )
                        Spacer(Modifier.width(12.dp))
                        TextButton(
                            text = "取消全选",
                            onClick = {
                                checked = emptySet()
                                results = emptyMap()
                            },
                            modifier = Modifier.weight(1f),
                        )
                    }
                    Spacer(Modifier.height(12.dp))
                    Button(
                        onClick = {
                            val targets = selectedPkgs
                            if (targets.isEmpty() || running) return@Button
                            running = true
                            scope.launch {
                                val out = LinkedHashMap<String, Boolean>()
                                for (pkg in targets) {
                                    out[pkg] = withContext(Dispatchers.IO) {
                                        restartScopeHost(context, pkg)
                                    }
                                }
                                results = out
                                running = false
                                val okCount = out.values.count { it }
                                GlassToast.show(
                                    "已重启 $okCount 个宿主" +
                                        if (okCount < out.size) {
                                            "，${out.size - okCount} 个失败（无 root 时请到系统设置手动强停）"
                                        } else {
                                            ""
                                        },
                                    long = true,
                                    fallback = context,
                                )
                            }
                        },
                        enabled = selectedPkgs.isNotEmpty() && !running,
                        modifier = Modifier.fillMaxWidth().height(52.dp),
                        cornerRadius = 16.dp,
                        minHeight = 52.dp,
                        colors = ButtonDefaults.buttonColorsPrimary(),
                    ) {
                        Text(
                            text = when {
                                running -> "正在重启…"
                                selectedPkgs.isEmpty() -> "重启选中"
                                else -> "重启选中（${selectedPkgs.size}）"
                            },
                            color = Color.White,
                            fontSize = 16.sp,
                        )
                    }
                    if (results.isNotEmpty()) {
                        val okCount = results.values.count { it }
                        Text(
                            "上次执行：成功 $okCount / ${results.size}" +
                                if (okCount < results.size) {
                                    "；失败的宿主多半是本机没有 root，请到系统设置里手动强停"
                                } else {
                                    ""
                                },
                            fontSize = 13.sp,
                            color = if (okCount == results.size) {
                                MiuixTheme.colorScheme.onSurfaceVariantSummary
                            } else {
                                Color(0xFFE5484D)
                            },
                            modifier = Modifier.padding(start = 4.dp, top = 12.dp, end = 4.dp),
                        )
                    }
                }
            }
        }
        LazyCapsuleRow(
            listState = listState,
            anchors = visibleGroups.mapIndexed { index, group ->
                group.title to index + 1
            },
            bottomInset = bottomInset,
            modifier = Modifier.align(Alignment.BottomCenter),
        )
        }
    }
}

/**
 * 系统页：现有全部荣耀功能只在这里出现一次，按组排。每行
 * 带总开关（与 v1.1.0 首页行尾开关同一套读写通道），点行
 * 进各自的完整设置子页。资源库与耳机是第二阶段占位。
 */
@Composable
private fun SystemScreen(
    state: HomeState,
    syncHint: String?,
    bottomInset: Dp,
    scrollState: ScrollState,
    onAnchor: (String, Int) -> Unit,
    onToggleQuickGesture: (Boolean) -> Unit,
    onToggleNavWake: (Boolean) -> Unit,
    onToggleShade: (Boolean) -> Unit,
    onToggleNightIcon: (Boolean) -> Unit,
    onToggleDeviceCenterBack: (Boolean) -> Unit,
    onOpenQuickGesture: () -> Unit,
    onOpenNavWake: () -> Unit,
    onOpenShade: () -> Unit,
    onToggleLockIsland: (Boolean) -> Unit,
    onOpenLockPanel: () -> Unit,
    onOpenLockIsland: () -> Unit,
    onToggleSplit9010: (Boolean) -> Unit,
    onOpenSplit9010: () -> Unit,
    onToggleAliveRaster: (Boolean) -> Unit,
    onOpenAliveRaster: () -> Unit,
    onToggleAlive: (Boolean) -> Unit,
    onOpenAlive: () -> Unit,
    onOpenNightIcon: () -> Unit,
    onOpenLibraryPlus: () -> Unit,
    onOpenHonorSearch: () -> Unit,
    onOpenEarphone: () -> Unit,
    onOpenXm4: () -> Unit,
) {
    BlurTopBarScaffold(
        topBar = {
            SmallTopAppBar(
                title = "系统",
                color = Color.Transparent,
            )
        },
        initialTopBarHeight = statusBarTopInset() + 56.dp,
    ) { topPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(scrollState)
                .padding(top = topPadding),
        ) {
            Column(
                modifier = Modifier
                    .padding(horizontal = 16.dp)
                    .padding(bottom = 24.dp + bottomInset),
            ) {
                SectionTitle(
                    text = "通知中心",
                    modifier = Modifier.onGloballyPositioned {
                        onAnchor("通知中心", it.positionInParent().y.roundToInt())
                    },
                    insideMargin = PaddingValues(start = 4.dp),
                )
                Card(modifier = Modifier.fillMaxWidth()) {
                    FeatureRow(
                        title = "通知中心主题",
                        help = "在通知中心顶部渲染锁屏主题样式，也可隐藏运营商文字",
                        checked = state.shadeclockEnabled,
                        onCheckedChange = onToggleShade,
                        onClick = onOpenShade,
                    )
                }

                SectionTitle(
                    text = "锁屏",
                    modifier = Modifier.onGloballyPositioned {
                        onAnchor("锁屏", it.positionInParent().y.roundToInt())
                    },
                    insideMargin = PaddingValues(start = 4.dp, top = 16.dp),
                )
                Card(modifier = Modifier.fillMaxWidth()) {
                    HelpRow(
                        title = "锁屏快捷面板",
                        help = "锁屏底部快捷面板的呼出控制与 5 个快捷槽位自定义",
                        onClick = onOpenLockPanel,
                    ) {
                        Text(text = "›", color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
                    }
                    FeatureRow(
                        title = "锁屏岛",
                        help = "锁屏通知收纳到底部胶囊，音乐与实况优先占岛，点按展开原厂通知",
                        checked = state.lockislandEnabled,
                        onCheckedChange = onToggleLockIsland,
                        onClick = onOpenLockIsland,
                    )
                    FeatureRow(
                        title = "光栅壁纸",
                        help = "2-4 张图随倾斜角度淡化切换，密码盘与锁屏通知模糊同步当前图",
                        checked = state.aliverasterEnabled,
                        onCheckedChange = onToggleAliveRaster,
                        onClick = onOpenAliveRaster,
                    )
                    FeatureRow(
                        title = "Alive 壁纸",
                        help = "息屏、锁屏、桌面三态一镜到底转场，7 套光学样式与自绘时钟",
                        checked = state.aliveEnabled,
                        onCheckedChange = onToggleAlive,
                        onClick = onOpenAlive,
                    )
                }

                SectionTitle(
                    text = "分屏",
                    modifier = Modifier.onGloballyPositioned {
                        onAnchor("分屏", it.positionInParent().y.roundToInt())
                    },
                    insideMargin = PaddingValues(start = 4.dp, top = 16.dp),
                )
                Card(modifier = Modifier.fillMaxWidth()) {
                    FeatureRow(
                        title = "90:10 分屏",
                        help = "解锁 90:10 / 10:90 分屏档位，点按露边互换主次",
                        checked = state.split9010Enabled,
                        onCheckedChange = onToggleSplit9010,
                        onClick = onOpenSplit9010,
                    )
                }

                SectionTitle(
                    text = "桌面与资源库",
                    modifier = Modifier.onGloballyPositioned {
                        onAnchor("桌面与资源库", it.positionInParent().y.roundToInt())
                    },
                    insideMargin = PaddingValues(start = 4.dp, top = 16.dp),
                )
                Card(modifier = Modifier.fillMaxWidth()) {
                    FeatureRow(
                        title = "图标日夜切换",
                        help = "桌面图标随系统日夜模式在两套主题之间切换",
                        checked = state.nighticonEnabled,
                        onCheckedChange = onToggleNightIcon,
                        onClick = onOpenNightIcon,
                    )
                    HelpRow(
                        title = "资源库增强",
                        help = "隐藏应用、分类、排序与手势",
                        onClick = onOpenLibraryPlus,
                    ) {
                        Text(text = "›", color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
                    }
                }

                SectionTitle(
                    text = "搜索",
                    modifier = Modifier.onGloballyPositioned {
                        onAnchor("搜索", it.positionInParent().y.roundToInt())
                    },
                    insideMargin = PaddingValues(start = 4.dp, top = 16.dp),
                )
                Card(modifier = Modifier.fillMaxWidth()) {
                    HelpRow(
                        title = "荣耀搜索",
                        help = "净化、搜索范围、搜索引擎、应用别名",
                        onClick = onOpenHonorSearch,
                    ) {
                        Text(text = "›", color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
                    }
                }

                SectionTitle(
                    text = "手势与唤醒",
                    modifier = Modifier.onGloballyPositioned {
                        onAnchor("手势与唤醒", it.positionInParent().y.roundToInt())
                    },
                    insideMargin = PaddingValues(start = 4.dp, top = 16.dp),
                )
                Card(modifier = Modifier.fillMaxWidth()) {
                    FeatureRow(
                        title = "快服务手势改向",
                        help = "把底角斜滑手势改成打开自选应用",
                        summary = state.quickgestureStatus,
                        checked = state.quickgestureEnabled,
                        onCheckedChange = onToggleQuickGesture,
                        onClick = onOpenQuickGesture,
                    )
                    FeatureRow(
                        title = "长按导航条唤醒",
                        help = "把长按导航条唤醒 YOYO 改成打开自选应用",
                        checked = state.navwakeEnabled,
                        onCheckedChange = onToggleNavWake,
                        onClick = onOpenNavWake,
                    )
                }

                SectionTitle(
                    text = "设备中心",
                    modifier = Modifier.onGloballyPositioned {
                        onAnchor("设备中心", it.positionInParent().y.roundToInt())
                    },
                    insideMargin = PaddingValues(start = 4.dp, top = 16.dp),
                )
                Card(modifier = Modifier.fillMaxWidth()) {
                    // v1.11.21 自通知中心主题子页迁来：它管的是
                    // 控制中心↔设备中心往返，场景归本组；代码里
                    // 仍受通知中心主题总开关（FeatureGate）门控，
                    // 落盘仍走 stamp 第 13 行，摘要在此注明门控。
                    HelpSwitchRow(
                        title = "设备中心退出返回控制中心",
                        help = "退出设备中心直接回控制中心（随通知中心主题总开关一同生效）",
                        checked = state.deviceCenterBackEnabled,
                        onCheckedChange = onToggleDeviceCenterBack,
                    )
                    HelpRow(
                        title = "OPPO Enco Free4",
                        help = "电量、降噪、EQ、手势与固件",
                        onClick = onOpenEarphone,
                    ) {
                        Text(text = "›", color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
                    }
                    HelpRow(
                        title = "索尼 WH-1000XM4",
                        help = "电量、降噪、EQ 与固件",
                        onClick = onOpenXm4,
                    ) {
                        Text(text = "›", color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
                    }
                }

                if (syncHint != null) {
                    Spacer(Modifier.height(12.dp))
                    Text(
                        syncHint,
                        fontSize = 13.sp,
                        color = Color(0xFFE5484D),
                    )
                }
            }
        }
    }
}

/**
 * 应用页：给第三方应用做的增强放这里。v1.11.21 起按用途
 * 分组、条目是功能不是模块（4 组 12 条）：去广告与净化 /
 * 界面与沉浸 / 输入增强 / 工具。掌盟、书旗各拆净化与沉浸
 * （精简）两个入口，QQ阅读拆夜间解锁与沉浸两个入口
 * （v1.11.46 合入），小黑盒拆四个子页分流三组，小星自动
 * 记账（v1.11.28 合入）进工具组；每个子功能只出现一次。
 */
@Composable
private fun AppsScreen(
    bottomInset: Dp,
    scrollState: ScrollState,
    onAnchor: (String, Int) -> Unit,
    onOpenPalmPurify: () -> Unit,
    onOpenPalmImmersive: () -> Unit,
    onOpenHeyboxAds: () -> Unit,
    onOpenHeyboxClean: () -> Unit,
    onOpenHeyboxBrowse: () -> Unit,
    onOpenHeyboxMedia: () -> Unit,
    onOpenShuqiAds: () -> Unit,
    onOpenShuqiClean: () -> Unit,
    onOpenQqNight: () -> Unit,
    onOpenQqImmersive: () -> Unit,
    onOpenWetypeGlass: () -> Unit,
    onOpenInlineFill: () -> Unit,
    onOpenXiaoxing: () -> Unit,
) {
    BlurTopBarScaffold(
        topBar = {
            SmallTopAppBar(
                title = "应用",
                color = Color.Transparent,
            )
        },
        initialTopBarHeight = statusBarTopInset() + 56.dp,
    ) { topPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(scrollState)
                .padding(top = topPadding),
        ) {
            Column(
                modifier = Modifier
                    .padding(horizontal = 16.dp)
                    .padding(bottom = 24.dp + bottomInset),
            ) {
                SectionTitle(
                    text = "去广告与净化",
                    modifier = Modifier.onGloballyPositioned {
                        onAnchor("去广告与净化", it.positionInParent().y.roundToInt())
                    },
                    insideMargin = PaddingValues(start = 4.dp),
                )
                Card(modifier = Modifier.fillMaxWidth()) {
                    HelpRow(
                        title = "掌盟净化",
                        help = "掌上英雄联盟 · 开屏/弹窗/首页精简",
                        onClick = onOpenPalmPurify,
                    ) {
                        Text(text = "›", color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
                    }
                    HelpRow(
                        title = "小黑盒去广告与过滤",
                        help = "广告过滤、发帖/评论过滤、信息流",
                        onClick = onOpenHeyboxAds,
                    ) {
                        Text(text = "›", color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
                    }
                    HelpRow(
                        title = "书旗去广告",
                        help = "开屏、阅读插页/横幅、书架横幅",
                        onClick = onOpenShuqiAds,
                    ) {
                        Text(text = "›", color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
                    }
                    HelpRow(
                        title = "QQ阅读夜间解锁",
                        help = "夜间换预置主题/自定义背景/装扮主题不退出夜间",
                        onClick = onOpenQqNight,
                    ) {
                        Text(text = "›", color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
                    }
                }

                SectionTitle(
                    text = "界面与沉浸",
                    modifier = Modifier.onGloballyPositioned {
                        onAnchor("界面与沉浸", it.positionInParent().y.roundToInt())
                    },
                    insideMargin = PaddingValues(start = 4.dp, top = 16.dp),
                )
                Card(modifier = Modifier.fillMaxWidth()) {
                    HelpRow(
                        title = "掌盟沉浸",
                        help = "掌上英雄联盟 · 透明沉浸",
                        onClick = onOpenPalmImmersive,
                    ) {
                        Text(text = "›", color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
                    }
                    HelpRow(
                        title = "小黑盒界面精简",
                        help = "搜索页/帖子详情/游戏库精简、红点",
                        onClick = onOpenHeyboxClean,
                    ) {
                        Text(text = "›", color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
                    }
                    HelpRow(
                        title = "书旗界面精简",
                        help = "隐藏页签、跟随系统日夜、底栏页签",
                        onClick = onOpenShuqiClean,
                    ) {
                        Text(text = "›", color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
                    }
                    HelpRow(
                        title = "QQ阅读沉浸",
                        help = "QQ阅读 · 全局导航条透明沉浸",
                        onClick = onOpenQqImmersive,
                    ) {
                        Text(text = "›", color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
                    }
                    HelpRow(
                        title = "输入法玻璃",
                        help = "微信/豆包输入法 · 液态玻璃键盘",
                        onClick = onOpenWetypeGlass,
                    ) {
                        Text(text = "›", color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
                    }
                }

                SectionTitle(
                    text = "输入增强",
                    modifier = Modifier.onGloballyPositioned {
                        onAnchor("输入增强", it.positionInParent().y.roundToInt())
                    },
                    insideMargin = PaddingValues(start = 4.dp, top = 16.dp),
                )
                Card(modifier = Modifier.fillMaxWidth()) {
                    HelpRow(
                        title = "内联填充",
                        help = "密码建议进输入法候选栏",
                        onClick = onOpenInlineFill,
                    ) {
                        Text(text = "›", color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
                    }
                }

                SectionTitle(
                    text = "工具",
                    modifier = Modifier.onGloballyPositioned {
                        onAnchor("工具", it.positionInParent().y.roundToInt())
                    },
                    insideMargin = PaddingValues(start = 4.dp, top = 16.dp),
                )
                Card(modifier = Modifier.fillMaxWidth()) {
                    HelpRow(
                        title = "小黑盒浏览增强",
                        help = "解除复制、评论交互、网页重定向",
                        onClick = onOpenHeyboxBrowse,
                    ) {
                        Text(text = "›", color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
                    }
                    HelpRow(
                        title = "小黑盒媒体与自动化",
                        help = "截图、视频下载、每日任务、动态推送",
                        onClick = onOpenHeyboxMedia,
                    ) {
                        Text(text = "›", color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
                    }
                    HelpRow(
                        title = "小星自动记账",
                        help = "微信 / 支付宝：付款通知与账单页识别，经小星官方 Scheme 入账",
                        onClick = onOpenXiaoxing,
                    ) {
                        Text(text = "›", color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
                    }
                }
                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 12.dp),
                ) {
                    HelpRow(
                        title = "说明",
                        help = "这一页放的不是荣耀系统的应用——给某个第三方应用做的增强" +
                            "都收在这里，以后同类模块继续往这页加。",
                    )
                }
            }
        }
    }
}

/**
 * 设置页：全应用通用设置 + 关于（规范 §4.1 骨架：界面组
 * → 底栏组 → 关于收尾，深浅跟随系统不设外观卡）。玻璃质
 * 感是全局设置（底栏、弹窗、说明面板等全部玻璃层共用一
 * 个开关），归「界面」组、不归底栏组；「底栏」组只留悬
 * 浮底栏。两项偏好只影响设置应用自身呈现（落盘见
 * [AppSettings]），拨动即时生效。
 */
@Composable
private fun SettingsScreen(
    floatingBar: Boolean,
    onFloatingBarChange: (Boolean) -> Unit,
    glassBar: Boolean,
    onGlassBarChange: (Boolean) -> Unit,
    onOpenAbout: () -> Unit,
    bottomInset: Dp,
) {
    BlurTopBarScaffold(
        topBar = {
            SmallTopAppBar(
                title = "设置",
                color = Color.Transparent,
            )
        },
        initialTopBarHeight = statusBarTopInset() + 56.dp,
    ) { topPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(top = topPadding),
        ) {
            Column(
                modifier = Modifier
                    .padding(horizontal = 16.dp)
                    .padding(bottom = 24.dp + bottomInset),
            ) {
                SectionTitle(
                    text = "界面",
                    insideMargin = PaddingValues(start = 4.dp),
                )
                Card(modifier = Modifier.fillMaxWidth()) {
                    HelpSwitchRow(
                        title = "玻璃质感",
                        help = "全应用玻璃层（底栏、弹窗、说明面板等）透出毛玻璃；" +
                            "关掉后全部变实色不透明、无模糊",
                        checked = glassBar,
                        onCheckedChange = onGlassBarChange,
                    )
                }

                SectionTitle(
                    text = "底栏",
                    insideMargin = PaddingValues(start = 4.dp, top = 16.dp),
                )
                Card(modifier = Modifier.fillMaxWidth()) {
                    HelpSwitchRow(
                        title = "悬浮底栏",
                        help = "关掉后底栏贴在屏幕底部、不再悬浮",
                        checked = floatingBar,
                        onCheckedChange = onFloatingBarChange,
                    )
                }

                SectionTitle(
                    text = "关于",
                    insideMargin = PaddingValues(start = 4.dp, top = 16.dp),
                )
                Card(modifier = Modifier.fillMaxWidth()) {
                    SuperArrow(
                        title = "关于",
                        summary = "版本 ${BuildConfig.VERSION_NAME} · 来源与致谢",
                        onClick = onOpenAbout,
                    )
                }
            }
        }
    }
}

/**
 * 「重启系统界面」：沿用通知中心主题原按钮的实现——写 restart.txt
 * 请求标记，SystemUI 侧看守读到后结束自己进程被系统拉起（等同
 * 强停、不依赖 root）。长按唤醒的总开关改动也靠它生效。
 */
private fun restartSystemUi(context: Context, scope: CoroutineScope) {
    scope.launch {
        val ok = withContext(Dispatchers.IO) { ThemeStore.writeRestartRequest(context) }
        GlassToast.show(
            if (ok) "已发送重启请求，系统界面马上会重启" else "发送失败，请再试一次",
            fallback = context,
        )
    }
}

/**
 * 「软重启」（v1.11.31 起为真·框架级，SukiSU 同款）：确认
 * 后走 root 通道执行 `setprop ctl.restart zygote`（见
 * [frameworkSoftRebootViaRoot]）——系统界面与全部 App 进
 * 程重启、LSPosed 模块重新加载，内核不动、临时 root 不
 * 丢。与页内「重启系统界面」（只重启 SystemUI 的令牌通
 * 道）是两个不同的动作。命令被接受后框架立即重启、本进
 * 程随之被杀，不再弹提示；root 不可用/命令失败时明确报
 * 错，不退化成重启 SystemUI 冒充。
 */
private fun softRebootFramework(context: Context, scope: CoroutineScope) {
    scope.launch {
        val ok = withContext(Dispatchers.IO) { frameworkSoftRebootViaRoot() }
        if (!ok) {
            GlassToast.show(
                "软重启失败：root 不可用或命令被拒，请确认 SukiSU 已授权魔方",
                long = true,
                fallback = context,
            )
        }
    }
}

/**
 * 「重启桌面」：与图标日夜切换页原按钮同机制——首选 root
 * `am force-stop`，无 root 时兜底写落盘配置的 restart_token，
 * 由桌面进程复查到后结束自身。
 */
private fun restartLauncher(context: Context, scope: CoroutineScope) {
    scope.launch(Dispatchers.IO) {
        val rootOk = forceStopViaRoot("com.hihonor.android.launcher")
        val msg = when {
            rootOk -> "已重启桌面"
            writeLauncherRestartToken(context) -> "已发送重启桌面的请求"
            else -> "重启桌面失败，请到系统设置里强停桌面"
        }
        withContext(Dispatchers.Main) {
            GlassToast.show(msg, long = true, fallback = context)
        }
    }
}

/**
 * 「强停快服务」：快服务手势改向的宿主进程没有重启令牌
 * 通道，机制与「重启桌面」的 root 强停同款；root 不可用时
 * 只能提示去系统设置里手动强停。
 */
private fun forceStopServiceCenter(context: Context, scope: CoroutineScope) {
    scope.launch(Dispatchers.IO) {
        val rootOk = forceStopViaRoot("com.hihonor.servicecenter")
        withContext(Dispatchers.Main) {
            GlassToast.show(
                if (rootOk) "已强停快服务" else "强停失败，请到系统设置里手动强停快服务",
                long = true,
                fallback = context,
            )
        }
    }
}

/**
 * 功能行：点行进该功能的设置子页，行尾开关是总开关。
 * 解释说明无条件收进标题旁 ?（规范第 5 节，不再按长度
 * 阈值决定），[summary] 只留状态值（可空，如快服务改向
 * 已配置的左右目标）；? 点按只开说明、不进子页也不拨
 * 开关。
 */
@Composable
private fun FeatureRow(
    title: String,
    help: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    onClick: () -> Unit,
    summary: String? = null,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 56.dp)
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onClick,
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
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
        )
    }
}

/**
 * 第二阶段占位行：无开关、不可点；解释说明收进标题旁 ?
 * （规范第 5 节），整行降透明保留禁用态语义，? 仍可点。
 */
@Composable
private fun PlaceholderRow(
    title: String,
    summary: String,
) {
    Box(modifier = Modifier.alpha(0.5f)) {
        HelpRow(title = title, help = summary)
    }
}

/** 各功能开关的快照（从各自配置通道读，读不到按默认）。 */
private data class HomeState(
    val shadeclockEnabled: Boolean = true,
    val navwakeEnabled: Boolean = true,
    val quickgestureEnabled: Boolean = false,
    /** 快服务改向已配置的左右目标（状态值副标题）；未配置为 null，解释说明在行内 ? 里。 */
    val quickgestureStatus: String? = null,
    val nighticonEnabled: Boolean = false,
    /** 锁屏快捷面板总开关（v1.9.0 合入 LockPanel；镜像偏好 lockpanel_settings 的 master 键）。 */
    val lockpanelEnabled: Boolean = false,
    /** 锁屏岛总开关（v1.17.0 合入 HonorLockIsland；镜像偏好 lockisland_settings 的 enabled 键，默认开与独立版一致）。 */
    val lockislandEnabled: Boolean = true,
    /** 90:10 分屏总开关（v1.18.0 合入 HonorSplit9010；镜像偏好 split9010_settings 的 enabled 键，默认开与独立版一致）。 */
    val split9010Enabled: Boolean = true,
    /** 光栅壁纸总开关（v1.19.0 合入 HonorAliveRaster；RasterConfig.enabled，默认开与独立版一致）。 */
    val aliverasterEnabled: Boolean = true,
    /** Alive 壁纸总开关（v1.20.0 合入、v1.20.1 与光栅平级；RasterConfig.aliveEnabled，与光栅共用配置）。 */
    val aliveEnabled: Boolean = true,
    /**
     * 设备中心退出返回控制中心（v1.11.19 合入；开关自
     * v1.11.21 起在系统根页设备中心组，落盘仍是 shadeclock
     * 的 settings 偏好 device_center_back 键 + stamp 第 13 行）。
     */
    val deviceCenterBackEnabled: Boolean = true,
    /** 已启用模块数 / 模块总数（v1.11.26 大开关口径，见 [countFeatureSwitches]）。 */
    val featureEnabled: Int = 0,
    val featureTotal: Int = 0,
)

private fun loadHomeState(context: Context): HomeState {
    val features = ToolboxStore.readFeatureStates(context)
    // v1.11.10：目标左右分设后，摘要按两侧拼（与设置页同源读镜像配置）
    val qgConfig = ConfigStore.readMirrorConfig(context)
    val qgEnabled = qgConfig.enabled
    fun qgTargetText(t: GestureTarget): String = when {
        !t.isConfigured -> "未设置"
        t.mode == GestureConfig.MODE_SIDEBAR -> "AI 侧边栏"
        else -> try {
            val ai = context.packageManager.getApplicationInfo(t.pkg, 0)
            context.packageManager.getApplicationLabel(ai).toString()
        } catch (e: Throwable) {
            t.pkg
        }
    }
    val qgStatus = if (!qgConfig.isConfigured) {
        null
    } else {
        "左：${qgTargetText(qgConfig.left)} · 右：${qgTargetText(qgConfig.right)}"
    }
    val niPrefs = context.getSharedPreferences("nighticon_settings", Context.MODE_PRIVATE)
    val lpPrefs = context.getSharedPreferences("lockpanel_settings", Context.MODE_PRIVATE)
    // shadeclock 偏好文件名与 ShadeSettingsActivity 的 PREFS_NAME 同值（"settings"）
    val shadePrefs = context.getSharedPreferences("settings", Context.MODE_PRIVATE)
    val shadeEnabled = features[FeatureGate.SHADE_CLOCK] ?: true
    val niEnabled = niPrefs.getBoolean("enabled", false)
    val (featureEnabled, featureTotal) =
        countFeatureSwitches(context, shadeEnabled, qgEnabled, niEnabled)
    return HomeState(
        shadeclockEnabled = shadeEnabled,
        navwakeEnabled = NavWakeStore.readEnabled(context),
        quickgestureEnabled = qgEnabled,
        quickgestureStatus = qgStatus,
        nighticonEnabled = niEnabled,
        lockpanelEnabled = lpPrefs.getBoolean("master", false),
        lockislandEnabled = LockIslandConfig.readMirror(context).enabled,
        split9010Enabled = Split9010Config.readMirror(context).enabled,
        aliverasterEnabled = RasterStore.loadConfig(context).enabled,
        aliveEnabled = RasterStore.loadConfig(context).aliveEnabled,
        deviceCenterBackEnabled = shadePrefs.getBoolean(ThemeStore.KEY_DEVICE_CENTER_BACK, true),
        featureEnabled = featureEnabled,
        featureTotal = featureTotal,
    )
}

/** 小黑盒增强设置四子页全部开关行的键（与 BetterHeyboxSettings 的 HeySwitch 行逐项核对）。 */
private val HEYBOX_SWITCH_KEYS: List<String> = listOf(
    App.KEY_OPEN_SCREEN, App.KEY_FEED_AD, App.KEY_BUBBLE_AD, App.KEY_CORNER_AD,
    App.KEY_PROMOTE_AD, App.KEY_FLOW_DIAGNOSE, App.KEY_BLOCK_VIDEO_POST,
    App.KEY_POST_NO_LEVEL, App.KEY_POST_AI_ENABLED, App.KEY_FEED_REFRESH_UNDO,
    App.KEY_FEED_KEEP_PREVIOUS, App.KEY_HOST_HIDE_CY, App.KEY_CY_KEEP_FIRST,
    App.KEY_BLOCK_CY_COMMENT, App.KEY_BLOCK_GAME_RELAY, App.KEY_RELAY_IGNORE_EMOJI,
    App.KEY_SEARCH_HIDE_BANNER, App.KEY_SEARCH_HIDE_DISCOVER, App.KEY_SEARCH_HIDE_HOT_RANK,
    App.KEY_POST_DETAIL_CLEAN, App.KEY_POST_DETAIL_TOPIC_NO_CLICK,
    App.KEY_POST_DETAIL_TOPIC_HIDE, App.KEY_GAME_LIB_HIDE_BANNER,
    App.KEY_GAME_LIB_HIDE_MENU, App.KEY_GAME_LIB_HIDE_SECTIONS, App.KEY_COPY_POST,
    App.KEY_CUSTOM_TEXT_SELECT, App.KEY_COMMENT_FREE_COPY, App.KEY_COMMENT_REPLY_PANEL,
    App.KEY_COMMENT_AUTO_EXPAND, App.KEY_SYSTEM_SHARE, App.KEY_VIDEO_DOWNLOAD,
    App.KEY_VIDEO_TO_MP4, App.KEY_SINGLE_COLUMN_FEED, App.KEY_IMAGE_AUTO_ORIGINAL,
    App.KEY_IMAGE_SHARE_NO_SAVE, App.KEY_PURIFY_SHARE_LINK, App.KEY_BROWSER_REDIRECT,
    App.KEY_BROWSER_REDIRECT_KNOWN, App.KEY_SCREENSHOT_ENABLED,
    App.KEY_SCREENSHOT_HIDE_TAGS, App.KEY_SCREENSHOT_HIDE_TIMESTAMPS,
    App.KEY_SCREENSHOT_HIDE_ACTIONS, App.KEY_SCREENSHOT_ADD_WATERMARK,
    App.KEY_SCREENSHOT_HIDE_IRRELEVANT, App.KEY_SCREENSHOT_HIDE_CLOSE,
    App.KEY_SCREENSHOT_HIDE_FOLLOW, App.KEY_SCREENSHOT_HIDE_LIKE_COUNT,
    App.KEY_SCREENSHOT_HIDE_IMAGE_COUNT, App.KEY_SCREENSHOT_SHARE_NO_SAVE,
    App.KEY_DAILY_TASK_ENABLED, App.KEY_DAILY_TASK_BACK_HOME, App.KEY_DAILY_TASK_SILENT,
    App.KEY_MY_TASK_ENABLED, App.KEY_MY_TASK_AUTO_POST, App.KEY_MY_TASK_CLAIM,
    App.KEY_MY_TASK_DELETE_AFTER, App.KEY_MY_TASK_URGENT_ONLY, App.KEY_SCAN_SHORTCUT,
    App.KEY_FAKE_NOTIFICATION, App.KEY_FAKE_USAGE_ACCESS, App.KEY_FAKE_USAGE_EMPTY_DATA,
    App.KEY_FAVOUR_AUTO_CLEAN, App.KEY_HIDE_MSG_DOT, App.KEY_HIDE_MSG_BADGE,
    App.KEY_BLOCK_UPDATE, App.KEY_WATCH_ENABLED, App.KEY_WATCH_BANNER,
    App.KEY_WATCH_NOTIFY, App.KEY_WATCH_PUSH_ENABLED, App.KEY_WATCH_TITLE_ONLY,
    App.KEY_WATCH_STREAM_FETCH, App.KEY_LOG, App.KEY_VERBOSE_LOG,
    App.KEY_WEB_LOG, App.KEY_WEBVIEW_DEVTOOLS,
)

/**
 * 首页「已启用模块」计数（v1.11.26 大开关口径，小乐拍板，
 * 取代 v1.11.25 的逐开关 136 口径）：按功能模块计，总数
 * 16——有总开关的模块看总开关，没总开关的模块任一子开
 * 关开着即算启用。判定逐项走各功能自己的配置通道现读、
 * 缺省按各开关自己的默认值：
 * 有总开关（8）：
 * - 通知中心主题：总开关（FeatureGate，与 loadHomeState
 *   同源读的 shadeMaster）；
 * - 快服务改向：enabled（与 loadHomeState 同源读）；
 * - 长按唤醒：redirect_enabled（navwake_settings 镜像偏
 *   好，与子页 NavConfig 同源、默认值同 NavConfig）；
 * - 日夜图标：enabled（与 loadHomeState 同源读）；
 * - 锁屏快捷面板：master（Cfg 现读）；
 * - 输入法玻璃：总开关（WgSettingsStore 的 Config.ENABLE）；
 * - 内联填充：InlineFillStore.enabled。
 * 无总开关、任一子项开即算（5）：
 * - 资源库增强：LpConfig 四键（topPullPanel / rightEntry /
 *   swipeUpSearchActive / slideFromRight）任一（原 useRoot
 *   是重启方式偏好、不是功能开关，v1.11.37 已随字段退役）；
 * - 荣耀搜索：同一份 LpConfig 的 search 四键（reqNoAd /
 *   hideAi / onlyLocal / externalBrowser）任一；
 * - 掌盟净化：ModulePrefs 七键（PalmPrefs 现读）任一；
 * - 小黑盒增强：[HEYBOX_SWITCH_KEYS] 全表
 *   （HeyboxSettingsStore 现读）任一；
 * - 书旗净化：ShuqiConfig 全表（readAll 现读）任一。
 * - 小星自动记账（v1.11.28 起）：XiaoxingConfigStore 的
 *   enabled 总开关（有总开关组，计第 8 个）。
 * - QQ阅读净化（v1.11.46 起）：QqConfig 全表（readAll
 *   现读）任一（无总开关组，计第 6 个；总数随之 13→14）。
 * - 锁屏岛（v1.17.0 起）：enabled 总开关（有总开关组，
 *   计第 9 个；总数随之 14→15）。
 * - 90:10 分屏（v1.18.0 起）：enabled 总开关（有总开关
 *   组，计第 10 个；总数随之 15→16）。
 * - 光栅壁纸（v1.19.0 起）：enabled 总开关（有总开关
 *   组，计第 11 个；总数随之 16→17）。
 * - Alive 壁纸（v1.20.1 起与光栅平级）：aliveEnabled
 *   总开关（有总开关组，计第 12 个；总数随之 17→18）。
 * 耳机（Free4/XM4）模块侧没有功能开关（详情页开关行是
 * 耳机本体实时控制），不在这 18 个里。
 */
private fun countFeatureSwitches(
    context: Context,
    shadeMaster: Boolean,
    quickgestureEnabled: Boolean,
    nighticonEnabled: Boolean,
): Pair<Int, Int> {
    var enabled = 0
    fun module(on: Boolean) {
        if (on) enabled++
    }
    // 有总开关（12）：直接看总开关
    module(shadeMaster) // 通知中心主题
    module(quickgestureEnabled) // 快服务改向
    val navPrefs = context.getSharedPreferences("navwake_settings", Context.MODE_PRIVATE)
    module(navPrefs.getBoolean("redirect_enabled", true)) // 长按唤醒
    module(nighticonEnabled) // 日夜图标
    module(Cfg.read(context, Cfg.K_MASTER)) // 锁屏快捷面板
    module(WgSettingsStore.bool(context, Config.ENABLE)) // 输入法玻璃
    module(InlineFillStore.enabled(context)) // 内联填充
    module(XiaoxingConfigStore.read(context).enabled) // 小星自动记账
    module(LockIslandConfig.readMirror(context).enabled) // 锁屏岛
    module(Split9010Config.readMirror(context).enabled) // 90:10 分屏
    module(RasterStore.loadConfig(context).enabled) // 光栅壁纸
    module(RasterStore.loadConfig(context).aliveEnabled) // Alive 壁纸
    // 无总开关（6）：任一子开关开着即算启用
    val lp = LpConfigStore.load(context)
    module(
        lp.topPullPanel || lp.rightEntry || lp.swipeUpSearchActive ||
            lp.slideFromRight,
    ) // 资源库增强
    module(
        lp.search.reqNoAd || lp.search.hideAi || lp.search.onlyLocal ||
            lp.search.externalBrowser,
    ) // 荣耀搜索
    module(
        PalmPrefs.bool(ModulePrefs.KEY_BLOCK_SPLASH_AD, ModulePrefs.DEFAULT_BLOCK_SPLASH_AD) ||
            PalmPrefs.bool(ModulePrefs.KEY_SLIM_HOME_MODULES, ModulePrefs.DEFAULT_SLIM_HOME_MODULES) ||
            PalmPrefs.bool(ModulePrefs.KEY_BLOCK_PROMO_DIALOG, ModulePrefs.DEFAULT_BLOCK_PROMO_DIALOG) ||
            PalmPrefs.bool(ModulePrefs.KEY_BLOCK_UPDATE_DIALOG, ModulePrefs.DEFAULT_BLOCK_UPDATE_DIALOG) ||
            PalmPrefs.bool(ModulePrefs.KEY_BLOCK_SHAKE, ModulePrefs.DEFAULT_BLOCK_SHAKE) ||
            PalmPrefs.bool(ModulePrefs.KEY_DEBUG_LOG, ModulePrefs.DEFAULT_DEBUG_LOG) ||
            PalmPrefs.bool(ModulePrefs.KEY_IMMERSIVE, ModulePrefs.DEFAULT_IMMERSIVE),
    ) // 掌盟净化
    module(HEYBOX_SWITCH_KEYS.any { HeyboxSettingsStore.bool(context, it) }) // 小黑盒增强
    module(ShuqiConfig.readAll(context).values.any { it }) // 书旗净化
    module(QqConfig.readAll(context).values.any { it }) // QQ阅读净化
    return enabled to 18
}

/** 写手势改向开关：改镜像偏好 + 落盘文件（保留已选的左右目标）。 */
private fun writeQuickgestureEnabled(context: Context, enabled: Boolean): Boolean {
    val prefs = context.getSharedPreferences("quickgesture_settings", Context.MODE_PRIVATE)
    val current = ConfigStore.readMirrorConfig(context)
    val next = current.copy(enabled = enabled)
    prefs.edit().putBoolean("enabled", enabled).apply()
    return ConfigWriter.writeConfig(context, next)
}
