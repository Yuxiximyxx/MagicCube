package io.github.yuxiximyxx.honortoolbox

import android.content.Context
import android.content.res.Configuration
import android.graphics.Canvas
import android.os.Build
import android.view.MotionEvent
import android.view.View
import android.widget.FrameLayout
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.viewinterop.AndroidView
import com.hihonor.uikit.hnmagicsystem.compatibility.TransparencyCompat
import com.hihonor.uikit.transparency.api.HnGlassEffect
import com.hihonor.uikit.transparency.api.HnMaterialType
import com.hihonor.uikit.transparency.api.HnSceneType
import com.hihonor.uikit.transparency.api.HnVisualEffectLayout
import com.hihonor.uikit.transparency.api.HnWidgetSize

/**
 * 荣耀通透控件 SDK（Translucent Component Kit 11.0.0.134）试接。
 * 仅荣耀设备且系统支持通透模式时启用；其余回落 Kyant/实色。
 *
 * v1.16.1 启动崩溃修复：v1.16.0 在荣耀真机启动即退。SDK 的
 * setVisualEffect -> applyTo -> applyStyle 会反射系统侧材质类
 * （SDK 11.0.0.134 高于系统 11.0.0.125，系统方法/类可能对不上，
 * 抛 NoSuchMethodError/NoClassDefFoundError 这类 Error），而旧代码
 * 构造 HnGlassEffect 与 AndroidView factory 全程无保护，首次组合
 * 底栏就崩。现在三层防线，任一层失败都回落 Kyant、绝不崩：
 * 1. 启用前探针：离屏构造容器+效果并 apply/measure/layout，
 *    全程 runCatching（吃 Throwable，含 Error），失败即禁用；
 * 2. factory 内 runCatching，失败给普通 FrameLayout 并标记禁用，
 *    状态变化触发重组切回 Kyant 分支；
 * 3. 容器子类守卫 dispatchDraw/onLayout/onConfigurationChanged，
 *    绘制期 SDK 抛错时自摘效果并标记禁用，应用照常运行。
 *
 * 触摸：SDK applyInteractive 会把容器 setClickable(true)，而
 * AndroidView 子 View 在 ViewGroup 分发里先于 Compose 手势层拿到
 * 触摸，会吞掉底栏点按/拖拽。子类 dispatchTouchEvent 只把事件
 * 转发给效果做交互光感、恒不消费，触摸穿透回 Compose 手势层。
 */
object HonorGlass {
    /** null=未判定；状态化以便运行时禁用能触发重组回落。 */
    var supported by mutableStateOf<Boolean?>(null)
        private set

    fun markUnsupported() {
        supported = false
    }

    fun isSupported(context: Context): Boolean {
        supported?.let { return it }
        val brand = (Build.BRAND + " " + Build.MANUFACTURER).lowercase()
        val honor = "honor" in brand || "hihonor" in brand
        val result = honor && runCatching {
            (TransparencyCompat.isSupportTransparencyView() ||
                transparencyModeResource(context) == 3) && probe(context)
        }.getOrDefault(false)
        supported = result
        return result
    }

    private fun transparencyModeResource(context: Context): Int {
        val resId = context.resources.getIdentifier(
            "launcher_transparency_mode", "integer", "androidhnext",
        )
        return if (resId > 0) {
            runCatching { context.resources.getInteger(resId) }.getOrDefault(0)
        } else {
            0
        }
    }

    fun createEffect(): HnGlassEffect =
        HnGlassEffect(HnMaterialType.LIQUID_GLASS, HnSceneType.GENERAL).apply {
            setFollowSystemSettings(true)
            setInteractive(true)
            setWidgetSize(HnWidgetSize.BIG)
        }

    /**
     * 离屏探针：用未守卫的原容器完整走一遍构造+apply+布局，
     * SDK 与系统对不上时在这里抛错被吃掉，判定不支持。
     * 不做 draw 探针（未 attach 时绘制可能假阴性），绘制期
     * 崩溃由守卫子类兜底。
     */
    private fun probe(context: Context): Boolean = runCatching {
        val density = context.resources.displayMetrics.density
        val width = (320 * density).toInt()
        val height = (68 * density).toInt()
        val layout = HnVisualEffectLayout(context)
        layout.setVisualEffect(createEffect())
        layout.setRadius(height / 2)
        layout.measure(
            View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY),
        )
        layout.layout(0, 0, width, height)
        layout.setVisualEffect(null)
        true
    }.getOrDefault(false)
}

/** 守卫容器：触摸穿透 + SDK 绘制/布局抛错自摘效果不崩。 */
private class GuardedHonorGlassLayout(context: Context) :
    HnVisualEffectLayout(context) {

    override fun dispatchTouchEvent(ev: MotionEvent): Boolean {
        // 只转发给效果做交互反馈，恒不消费：触摸穿透回
        // Compose 手势层，tab 点按与药丸拖拽照常。
        runCatching { visualEffect?.onTouchEvent(false, ev) }
        return false
    }

    override fun dispatchDraw(canvas: Canvas) {
        try {
            super.dispatchDraw(canvas)
        } catch (t: Throwable) {
            disableEffect()
        }
    }

    override fun onLayout(changed: Boolean, left: Int, top: Int, right: Int, bottom: Int) {
        try {
            super.onLayout(changed, left, top, right, bottom)
        } catch (t: Throwable) {
            disableEffect()
        }
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        try {
            super.onConfigurationChanged(newConfig)
        } catch (t: Throwable) {
            disableEffect()
        }
    }

    private fun disableEffect() {
        HonorGlass.markUnsupported()
        runCatching { setVisualEffect(null) }
    }
}

/** 系统原生液态玻璃壳：跟随系统通透设置，交互动效开。 */
@Composable
fun HonorGlassShell(modifier: Modifier = Modifier, cornerRadius: Dp) {
    val radiusPx = with(LocalDensity.current) { cornerRadius.roundToPx() }
    AndroidView(
        modifier = modifier,
        factory = { ctx ->
            runCatching {
                GuardedHonorGlassLayout(ctx).apply {
                    setVisualEffect(HonorGlass.createEffect())
                    setRadius(radiusPx)
                    // applyInteractive 已 setClickable(true)，必须关掉，
                    // 否则子 View 吞触摸、Compose 手势层收不到。
                    isClickable = false
                    isFocusable = false
                    isFocusableInTouchMode = false
                }
            }.getOrElse {
                HonorGlass.markUnsupported()
                FrameLayout(ctx)
            }
        },
        update = { view ->
            if (view is HnVisualEffectLayout) {
                runCatching {
                    view.setRadius(radiusPx)
                    view.isClickable = false
                }
            }
        },
    )
}

@Composable
fun rememberHonorGlassSupported(): Boolean {
    val context = LocalContext.current
    // 读状态订阅：运行时被标记禁用时重组切回 Kyant 分支。
    val state = HonorGlass.supported
    return remember(context, state) { HonorGlass.isSupported(context) }
}
