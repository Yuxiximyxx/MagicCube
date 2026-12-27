package io.github.yuxiximyxx.honortoolbox.aliveraster.alive

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * 旗舰级 Alive 三态一镜到底物理弹簧状态机（v0.7.0，纯 Kotlin，壁纸服务与 UI 预览共用）。
 *
 * 核心升级：
 * 1. 连续二阶物理弹簧（保留真实动量 x, v）：快速打断息屏/亮屏/指纹直解绝不归零掉速，
 *    亮屏舒展与解锁落定自带微幅自然阻尼回弹；
 * 2. 真实镜头推拉与 3D Dolly-Zoom 景深差速：
 *    - AOD（1.34x 聚焦焦点）→ 锁屏（1.10x 饱满居中）→ 桌面（1.00x 全景沉稳）；
 *    - 解锁瞬间前景层以 Dolly-Zoom 差速轻盈“破屏而出”并丝滑落定；
 * 3. 静止收束后 [step] 返回 false，外层立刻停止 Vsync 与释放 LTPO 高刷（0% 常驻 GPU/CPU）。
 */
class AliveStateMachine {

    enum class Scene {
        AOD,
        LOCKSCREEN,
        DESKTOP,
    }

    data class FrameParams(
        val aodAmount: Float,
        val desktopAmount: Float,
        val darkFactor: Float,
        val parallaxX: Float,
        val zoomOut: Float,
        val revealProgress: Float,
        val timeSec: Float,
        /** 背景层主缩放（兼容预览与外部查询） */
        val scale: Float,
        /** 前景主体层 3D Dolly-Zoom 独立缩放 */
        val fgScale: Float,
        /** 相机焦点偏移权重（1.0=聚焦焦点 uFocus，0.0=全屏居中） */
        val focusPanWeight: Float,
        /** 亮屏/解锁瞬间的柔和光学呼吸脉动 (0..1) */
        val opticalPulse: Float,
    )

    var aodAmount: Float = 0f
        private set
    private var aodVel: Float = 0f

    var desktopAmount: Float = 0f
        private set
    private var desktopVel: Float = 0f

    var darkFactor: Float = 0f
        private set
    var parallaxX: Float = 0f
        private set
    var zoomOut: Float = 0f
        private set

    private var targetAod: Float = 0f
    private var targetDesktop: Float = 0f
    private var targetDark: Float = 0f
    private var targetParallaxX: Float = 0f
    private var targetZoomOut: Float = 0f

    // AOD → 锁屏极短稳帧预热（45ms）：配合系统框架 PowerGroup 前馈让 LTPO 稳锁 120Hz 再起跑
    private var wakeSettleRemain: Float = 0f

    private var clockSec: Float = 0f
    var speedMultiplier: Float = 1.0f

    fun snapTo(scene: Scene, darkMode: Boolean) {
        val a = if (scene == Scene.AOD) 1f else 0f
        val d = if (scene == Scene.DESKTOP) 1f else 0f
        val dk = if (darkMode) 1f else 0f
        aodAmount = a; targetAod = a; aodVel = 0f
        desktopAmount = d; targetDesktop = d; desktopVel = 0f
        darkFactor = dk; targetDark = dk
        wakeSettleRemain = 0f
        if (scene != Scene.DESKTOP) {
            parallaxX = 0f; targetParallaxX = 0f
            zoomOut = 0f; targetZoomOut = 0f
        }
    }

    fun setScene(scene: Scene) {
        val nextAod = if (scene == Scene.AOD) 1f else 0f
        val nextDesktop = if (scene == Scene.DESKTOP) 1f else 0f

        if (abs(nextAod - targetAod) > 0.001f) {
            val wakingToLockscreen = aodAmount > 0.72f && nextAod < 0.5f && nextDesktop < 0.5f
            targetAod = nextAod
            wakeSettleRemain = if (wakingToLockscreen) 0.045f else 0f
            // 保留当前物理速度 aodVel，实现打断无缝接力；若从完全静止起步给一记轻柔初速度避免起步发粘
            if (abs(aodVel) < 0.02f && wakingToLockscreen) {
                aodVel = -0.35f * speedMultiplier.coerceIn(0.65f, 1.50f)
            }
        }
        if (abs(nextDesktop - targetDesktop) > 0.001f) {
            if (nextDesktop > 0.5f) wakeSettleRemain = 0f
            targetDesktop = nextDesktop
            if (abs(desktopVel) < 0.02f && nextDesktop > 0.5f) {
                desktopVel = 0.45f * speedMultiplier.coerceIn(0.65f, 1.50f)
            }
        }
        if (scene != Scene.DESKTOP) {
            targetParallaxX = 0f
            targetZoomOut = 0f
        }
    }

    fun setDarkMode(isDark: Boolean) {
        targetDark = if (isDark) 1f else 0f
    }

    fun setLauncherOffset(xOffset01: Float) {
        targetParallaxX = ((xOffset01.coerceIn(0f, 1f) - 0.5f) * 2f).coerceIn(-1f, 1f)
    }

    fun setZoomOut(zoom: Float) {
        targetZoomOut = zoom.coerceIn(0f, 1f)
    }

    fun isSettled(): Boolean {
        return wakeSettleRemain <= 0f &&
            abs(aodAmount - targetAod) < EPS &&
            abs(aodVel) < VEL_EPS &&
            abs(desktopAmount - targetDesktop) < EPS &&
            abs(desktopVel) < VEL_EPS &&
            abs(darkFactor - targetDark) < EPS &&
            abs(parallaxX - targetParallaxX) < EPS &&
            abs(zoomOut - targetZoomOut) < EPS
    }

    /** 推进一步连续物理弹簧状态，返回 true 表示仍在动画中需继续 120Hz 渲染。 */
    fun step(dtSecRaw: Float): Boolean {
        val dt = dtSecRaw.coerceIn(0.0f, 0.018f)
        clockSec = (clockSec + dt) % 600f
        val sp = speedMultiplier.coerceIn(0.65f, 1.50f)
        val sp2 = sp * sp

        if (wakeSettleRemain > 0f) {
            wakeSettleRemain = (wakeSettleRemain - dt).coerceAtLeast(0f)
        } else if (dt > 0f) {
            // AOD 轴弹簧：亮屏舒展带电影感优雅减速（zeta=0.88）；息屏利落收束（zeta=0.96）
            val aodK = (if (targetAod < 0.5f) 115f else 145f) * sp2
            val aodZeta = if (targetAod < 0.5f) 0.88f else 0.96f
            val (nextA, nextAv) = stepSpringSubstepped(aodAmount, aodVel, targetAod, aodK, aodZeta, dt)
            aodAmount = nextA.coerceIn(-0.04f, 1.03f)
            aodVel = nextAv
            if (abs(aodAmount - targetAod) < EPS && abs(aodVel) < VEL_EPS) {
                aodAmount = targetAod
                aodVel = 0f
            }
        }

        if (dt > 0f) {
            // 锁屏 ↔ 桌面轴弹簧：解锁带细微物理回弹阻尼（zeta=0.82），锁屏归位干脆（zeta=0.94）
            val deskK = (if (targetDesktop > 0.5f) 150f else 185f) * sp2
            val deskZeta = if (targetDesktop > 0.5f) 0.82f else 0.94f
            val (nextD, nextDv) = stepSpringSubstepped(desktopAmount, desktopVel, targetDesktop, deskK, deskZeta, dt)
            desktopAmount = nextD.coerceIn(-0.04f, 1.06f)
            desktopVel = nextDv
            if (abs(desktopAmount - targetDesktop) < EPS && abs(desktopVel) < VEL_EPS) {
                desktopAmount = targetDesktop
                desktopVel = 0f
            }
        }

        darkFactor = damp(darkFactor, targetDark, 8.5f, dt)
        parallaxX = damp(parallaxX, targetParallaxX, 12.5f, dt)
        zoomOut = damp(zoomOut, targetZoomOut, 14.5f, dt)

        return !isSettled()
    }

    fun snapshot(aliveEnabled: Boolean, desktopParallaxEnabled: Boolean): FrameParams {
        if (!aliveEnabled) {
            return FrameParams(
                aodAmount = 0f,
                desktopAmount = 0f,
                darkFactor = 0f,
                parallaxX = 0f,
                zoomOut = 0f,
                revealProgress = 1f,
                timeSec = clockSec,
                scale = 1.0f,
                fgScale = 1.0f,
                focusPanWeight = 0f,
                opticalPulse = 0f,
            )
        }
        val aodClamped = aodAmount.coerceIn(0f, 1f)
        val deskClamped = desktopAmount.coerceIn(0f, 1f)
        val awakeDesktop = deskClamped * (1f - aodClamped)
        val effParallax = if (desktopParallaxEnabled) parallaxX * awakeDesktop else 0f
        val effZoom = if (desktopParallaxEnabled) zoomOut * awakeDesktop else 0f

        // 镜头推拉缩放（保留弹簧细微过冲的呼吸感，但严格 >= 1.0 绝不露黑边）：
        // AOD(1.34x 聚焦焦点) → 锁屏(1.10x 饱满舒展) → 桌面(1.00x 全景沉稳) + 应用打开微缩放
        val lockToDeskBg = 1.10f - 0.10f * desktopAmount
        val bgScale = (1.34f + (lockToDeskBg - 1.34f) * (1f - aodAmount) + effZoom * 0.065f)
            .coerceIn(1.00f, 1.55f)

        // 3D Dolly-Zoom 前景独立倍率：
        // - AOD 态前景比背景更贴近镜头（1.40x），破框立体感更强；
        // - 解锁瞬间产生柔和的“破屏而出”纵深波峰（+0.085x），随后优雅回落与背景合体为 1.00x
        val unlockWave = sin(deskClamped * PI.toFloat()).coerceIn(0f, 1f)
        val lockToDeskFg = 1.125f - 0.125f * desktopAmount + unlockWave * 0.085f
        val fgScale = (1.40f + (lockToDeskFg - 1.40f) * (1f - aodAmount) + effZoom * 0.095f)
            .coerceIn(1.00f, 1.65f)

        // 光学呼吸脉动（亮屏展开与解锁破屏中段达到峰值）
        val wakeWave = sin((1f - aodClamped) * PI.toFloat()).coerceIn(0f, 1f)
        val opticalPulse = (wakeWave * 0.85f + unlockWave * 0.55f).coerceIn(0f, 1f)

        return FrameParams(
            aodAmount = aodClamped,
            desktopAmount = awakeDesktop,
            darkFactor = darkFactor,
            parallaxX = effParallax,
            zoomOut = effZoom,
            revealProgress = (1f - aodClamped).coerceIn(0f, 1f),
            timeSec = clockSec,
            scale = bgScale,
            fgScale = fgScale,
            focusPanWeight = aodClamped,
            opticalPulse = opticalPulse,
        )
    }

    /** 双子步半隐式欧拉积分，确保 60Hz/90Hz/120Hz 下弹簧物理无条件稳定且轨迹一致。 */
    private fun stepSpringSubstepped(
        x0: Float,
        v0: Float,
        target: Float,
        stiffness: Float,
        dampingRatio: Float,
        dt: Float,
    ): Pair<Float, Float> {
        val damping = 2f * dampingRatio * sqrt(stiffness)
        val h = dt * 0.5f
        var x = x0
        var v = v0
        repeat(2) {
            val acc = stiffness * (target - x) - damping * v
            v += acc * h
            x += v * h
        }
        return x to v
    }

    private fun damp(curr: Float, target: Float, lambda: Float, dt: Float): Float {
        if (abs(curr - target) < EPS) return target
        if (dt <= 0f) return curr
        val alpha = 1f - exp(-lambda * dt)
        val next = curr + (target - curr) * alpha
        return if (abs(next - target) < EPS) target else next
    }

    companion object {
        private const val EPS = 0.0008f
        private const val VEL_EPS = 0.004f
    }
}
