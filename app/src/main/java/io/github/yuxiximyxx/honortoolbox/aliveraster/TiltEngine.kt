package io.github.yuxiximyxx.honortoolbox.aliveraster

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.sqrt

/**
 * 共享陀螺仪/方向传感器姿态引擎（App 实时预览与动态壁纸共用同一算法）：
 *
 * - 优先 TYPE_GAME_ROTATION_VECTOR（降级 TYPE_ROTATION_VECTOR）；
 * - 相对基线模型：每次进入亮屏锁屏（或校准）记录当前姿态为 0° 基准，并以 anchorProgress 为起点
 *   向左右平滑推进，彻底消除唤醒跳变；
 * - 支持 2–4 张多图跨度自适应：多图时按单段角度步长平滑覆盖全部照片区间；
 * - 低通滤波 + 静止死区：角度变化小于 deadzoneDeg 时零回调、零重绘。
 */
class TiltEngine(
    context: Context,
    private val onUpdate: (angleDeg: Float, progress: Float) -> Unit,
) : SensorEventListener {

    private val sensorManager = context.getSystemService(Context.SENSOR_SERVICE) as? SensorManager
    private val sensor: Sensor? =
        sensorManager?.getDefaultSensor(Sensor.TYPE_GAME_ROTATION_VECTOR)
            ?: sensorManager?.getDefaultSensor(Sensor.TYPE_ROTATION_VECTOR)

    @Volatile var sensitivityDeg: Float = 14f
    @Volatile var smoothing: Float = 0.22f
    @Volatile var deadzoneDeg: Float = 0.10f
    @Volatile var slotCount: Int = 2
    @Volatile var anchorProgress: Float = 0.5f

    private var registered = false
    private var hasBaseline = false
    private val refQuat = FloatArray(4)
    private val curQuat = FloatArray(4)
    private val relQuat = FloatArray(4)

    private var filteredDeg = 0f
    private var lastEmittedDeg = Float.NaN

    val isSensorAvailable: Boolean get() = sensor != null
    val sensorName: String get() = sensor?.name ?: "无可用旋转矢量传感器"

    fun start(
        anchor: Float = anchorProgress,
        samplingPeriodUs: Int = SensorManager.SENSOR_DELAY_GAME,
    ): Boolean {
        val sm = sensorManager ?: return false
        val s = sensor ?: return false
        anchorProgress = anchor.coerceIn(0f, 1f)
        if (registered) return true
        resetBaseline(anchorProgress)
        registered = sm.registerListener(this, s, samplingPeriodUs)
        return registered
    }

    fun stop() {
        if (!registered) return
        registered = false
        try {
            sensorManager?.unregisterListener(this)
        } catch (_: Throwable) {
        }
    }

    /** 锁定下一次采样为 0° 基准，保持当前停靠进度不跳变。 */
    fun resetBaseline(anchor: Float = anchorProgress) {
        anchorProgress = anchor.coerceIn(0f, 1f)
        hasBaseline = false
        filteredDeg = 0f
        lastEmittedDeg = Float.NaN
    }

    override fun onSensorChanged(event: SensorEvent) {
        if (event.values.size < 3) return
        SensorManager.getQuaternionFromVector(curQuat, event.values)
        normalize(curQuat)

        if (!hasBaseline) {
            System.arraycopy(curQuat, 0, refQuat, 0, 4)
            hasBaseline = true
            filteredDeg = 0f
            lastEmittedDeg = 0f
            onUpdate(0f, anchorProgress)
            return
        }

        val rw = refQuat[0]
        val rx = -refQuat[1]
        val ry = -refQuat[2]
        val rz = -refQuat[3]

        val cw = curQuat[0]
        val cx = curQuat[1]
        val cy = curQuat[2]
        val cz = curQuat[3]

        relQuat[0] = rw * cw - rx * cx - ry * cy - rz * cz
        relQuat[1] = rw * cx + rx * cw + ry * cz - rz * cy
        relQuat[2] = rw * cy - rx * cz + ry * cw + rz * cx
        relQuat[3] = rw * cz + rx * cy - ry * cx + rz * cw

        val qw = relQuat[0]
        val qx = relQuat[1]
        val qy = relQuat[2]
        val qz = relQuat[3]
        val sinY = 2f * (qw * qy + qx * qz)
        val cosY = 1f - 2f * (qx * qx + qy * qy)
        val rawDeg = Math.toDegrees(atan2(sinY.toDouble(), cosY.toDouble())).toFloat()
            .coerceIn(-85f, 85f)

        val alpha = smoothing.coerceIn(0.05f, 0.45f)
        filteredDeg += (rawDeg - filteredDeg) * alpha

        if (!lastEmittedDeg.isNaN() && abs(filteredDeg - lastEmittedDeg) < deadzoneDeg) {
            return
        }
        lastEmittedDeg = filteredDeg

        // 针对手持轻微摇晃调优：
        // 2 张图时总行程约为 sensitivityDeg * 1.4°（如默认 14° 下仅轻晃 ~19° 即完整切图）；
        // 3–4 张图按每段 sensitivityDeg * 0.75° 顺滑展开。
        val intervals = (slotCount - 1).coerceAtLeast(1)
        val sens = sensitivityDeg.coerceIn(6f, 40f)
        val fullRangeDeg = if (intervals == 1) {
            sens * 1.4f
        } else {
            sens * 0.75f * intervals
        }
        val progress = (anchorProgress + filteredDeg / fullRangeDeg).coerceIn(0f, 1f)
        onUpdate(filteredDeg, progress)
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit

    private fun normalize(q: FloatArray) {
        val len = sqrt(q[0] * q[0] + q[1] * q[1] + q[2] * q[2] + q[3] * q[3])
        if (len > 1e-6f) {
            q[0] /= len
            q[1] /= len
            q[2] /= len
            q[3] /= len
        }
    }
}
