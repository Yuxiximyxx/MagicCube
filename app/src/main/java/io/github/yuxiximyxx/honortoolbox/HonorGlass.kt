package io.github.yuxiximyxx.honortoolbox

import android.content.Context
import android.os.Build
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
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
 */
object HonorGlass {
    @Volatile
    private var cached: Boolean? = null

    fun isSupported(context: Context): Boolean {
        cached?.let { return it }
        val brand = (Build.BRAND + " " + Build.MANUFACTURER).lowercase()
        val honor = "honor" in brand || "hihonor" in brand
        val supported = honor && runCatching {
            TransparencyCompat.isSupportTransparencyView() || transparencyModeResource(context) == 3
        }.getOrDefault(false)
        cached = supported
        return supported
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
}

/** 系统原生液态玻璃壳：跟随系统通透设置，交互动效开。 */
@Composable
fun HonorGlassShell(modifier: Modifier = Modifier, cornerRadius: Dp) {
    val context = LocalContext.current
    val radiusPx = with(LocalDensity.current) { cornerRadius.roundToPx() }
    val effect = remember {
        HnGlassEffect(HnMaterialType.LIQUID_GLASS, HnSceneType.GENERAL).apply {
            setFollowSystemSettings(true)
            setInteractive(true)
            setWidgetSize(HnWidgetSize.BIG)
        }
    }
    AndroidView(
        modifier = modifier,
        factory = { ctx ->
            HnVisualEffectLayout(ctx).apply {
                setVisualEffect(effect)
                setRadius(radiusPx)
            }
        },
        update = { it.setRadius(radiusPx) },
    )
}

@Composable
fun rememberHonorGlassSupported(): Boolean {
    val context = LocalContext.current
    return remember(context) { HonorGlass.isSupported(context) }
}
