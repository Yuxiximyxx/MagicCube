package io.github.yuxiximyxx.honortoolbox.aliveraster

import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * 跨进程配置与共享目录协议（沿用 HonorLockIsland 已实证通道）：
 * - App 经 MediaStore 写入 Download/HonorAliveRaster/
 * - SystemUI 侧直接文件 IO 读取 /sdcard/Download/HonorAliveRaster/
 * - 图片采用无图后缀 slot_0.raster..slot_3.raster（内容为屏幕分辨率 WebP），避免被系统相册扫描。
 */
object RasterConfig {
    const val REL_DIR = "Download/HonorAliveRaster"
    val BASE_DIR = File("/sdcard/Download/HonorAliveRaster")
    const val STAMP_NAME = "stamp.json"
    const val ACTIVE_SLOT_NAME = "active_slot.json"
    const val PROBE_LOG_NAME = "probe.log"
    const val ACTIVATION_NAME = "activation.txt"
    const val BREAKER_NAME = "breaker.txt"
    const val MAX_SLOTS = 4

    val PROBE_LOG_FILE = File(BASE_DIR, PROBE_LOG_NAME)
    val ACTIVATION_FILE = File(BASE_DIR, ACTIVATION_NAME)
    val BREAKER_FILE = File(BASE_DIR, BREAKER_NAME)

    fun slotFileName(index: Int): String = "slot_${index.coerceIn(0, MAX_SLOTS - 1)}.raster"

    fun slotFile(index: Int): File = File(BASE_DIR, slotFileName(index))

    data class Config(
        val enabled: Boolean = true,
        val probeMode: Boolean = true,
        /** 左右摆动满程单侧角度（度），默认 ±14° 适配手持轻微摇晃 */
        val sensitivityDeg: Float = 14f,
        /** 低通滤波系数（越大越跟手、越小越顺滑） */
        val smoothing: Float = 0.22f,
        /** 静止死区（度）：变化小于此值零重绘 */
        val deadzoneDeg: Float = 0.10f,
        /** 已配置的有效槽位数量（0..4），一期双图原型使用前 2 张 */
        val slotCount: Int = 0,
        /** 各槽位写入版本号（用于 SystemUI 精准判断是否需要重载 Bitmap） */
        val slotStamps: List<Long> = listOf(0L, 0L, 0L, 0L),
        /** 主动请求 SystemUI 执行一次锁屏视图树探针快照的时间戳 */
        val probeRequestStamp: Long = 0L,
        /** 重置异常熔断的时间戳 */
        val resetBreakerStamp: Long = 0L,
        /** 无 root 时触发 SystemUI 自重启的时间戳 */
        val restartStamp: Long = 0L,
        /** 配置写入版本号 */
        val stamp: Long = 0L,
    ) {
        fun toJson(): String {
            val arr = JSONArray()
            for (i in 0 until MAX_SLOTS) {
                arr.put(slotStamps.getOrElse(i) { 0L })
            }
            return JSONObject()
                .put("enabled", enabled)
                .put("probeMode", probeMode)
                .put("sensitivityDeg", sensitivityDeg.toDouble())
                .put("smoothing", smoothing.toDouble())
                .put("deadzoneDeg", deadzoneDeg.toDouble())
                .put("slotCount", slotCount.coerceIn(0, MAX_SLOTS))
                .put("slotStamps", arr)
                .put("probeRequestStamp", probeRequestStamp)
                .put("resetBreakerStamp", resetBreakerStamp)
                .put("restartStamp", restartStamp)
                .put("stamp", stamp)
                .toString()
        }

        companion object {
            fun fromJson(raw: String): Config? = runCatching {
                val obj = JSONObject(raw)
                val arr = obj.optJSONArray("slotStamps")
                val stamps = List(MAX_SLOTS) { idx -> arr?.optLong(idx, 0L) ?: 0L }
                Config(
                    enabled = obj.optBoolean("enabled", true),
                    probeMode = obj.optBoolean("probeMode", true),
                    sensitivityDeg = obj.optDouble("sensitivityDeg", 14.0).toFloat().coerceIn(6f, 40f),
                    smoothing = obj.optDouble("smoothing", 0.22).toFloat().coerceIn(0.05f, 0.45f),
                    deadzoneDeg = obj.optDouble("deadzoneDeg", 0.10).toFloat().coerceIn(0.05f, 1.0f),
                    slotCount = obj.optInt("slotCount", 0).coerceIn(0, MAX_SLOTS),
                    slotStamps = stamps,
                    probeRequestStamp = obj.optLong("probeRequestStamp", 0L),
                    resetBreakerStamp = obj.optLong("resetBreakerStamp", 0L),
                    restartStamp = obj.optLong("restartStamp", 0L),
                    stamp = obj.optLong("stamp", 0L),
                )
            }.getOrNull()
        }
    }

    data class ActiveSlot(
        val index: Int = 0,
        val slotStamp: Long = 0L,
        val bottomLuma: Float = 0.35f,
        val topLuma: Float = 0.35f,
        val updatedAt: Long = 0L,
    ) {
        fun toJson(): String = JSONObject()
            .put("index", index)
            .put("slotStamp", slotStamp)
            .put("bottomLuma", bottomLuma.toDouble())
            .put("topLuma", topLuma.toDouble())
            .put("updatedAt", updatedAt)
            .toString()

        companion object {
            fun fromJson(raw: String): ActiveSlot? = runCatching {
                val obj = JSONObject(raw)
                ActiveSlot(
                    index = obj.optInt("index", 0).coerceIn(0, MAX_SLOTS - 1),
                    slotStamp = obj.optLong("slotStamp", 0L),
                    bottomLuma = obj.optDouble("bottomLuma", 0.35).toFloat().coerceIn(0f, 1f),
                    topLuma = obj.optDouble("topLuma", 0.35).toFloat().coerceIn(0f, 1f),
                    updatedAt = obj.optLong("updatedAt", 0L),
                )
            }.getOrNull()
        }
    }

    fun readLatestActiveSlotFromDisk(): ActiveSlot? {
        return try {
            val files = BASE_DIR.listFiles()?.filter {
                it.isFile && Regex("""active_slot( \(\d+\))?\.json( \(\d+\))?""").matches(it.name)
            } ?: return null
            var best: ActiveSlot? = null
            var bestTs = -1L
            for (f in files) {
                val item = ActiveSlot.fromJson(f.readText()) ?: continue
                if (item.updatedAt >= bestTs) {
                    bestTs = item.updatedAt
                    best = item
                }
            }
            best
        } catch (_: Throwable) {
            null
        }
    }

    data class ActivationInfo(
        val active: Boolean,
        val version: String,
        val timestampMs: Long,
        val note: String,
    )

    data class BreakerInfo(
        val tripped: Boolean,
        val errorCount: Int,
        val lastError: String,
        val timestampMs: Long,
    )

    /** SystemUI 侧读取最新配置：兼容 MediaStore 重名副本（stamp (1).json / stamp.json (1) 等），按 stamp 最大值取胜。 */
    fun readLatestFromDisk(): Config {
        return try {
            val files = BASE_DIR.listFiles()?.filter {
                it.isFile && Regex("""stamp( \(\d+\))?\.json( \(\d+\))?""").matches(it.name)
            } ?: return Config()
            var best: Config? = null
            var bestStamp = -1L
            for (f in files) {
                val cfg = Config.fromJson(f.readText()) ?: continue
                if (cfg.stamp >= bestStamp) {
                    bestStamp = cfg.stamp
                    best = cfg
                }
            }
            best ?: Config()
        } catch (_: Throwable) {
            Config()
        }
    }

    /** 查找某槽位最新的 .raster 文件（兼容 MediaStore 重名副本，按修改时间最新取胜）。 */
    fun resolveLatestSlotFile(index: Int): File? {
        return try {
            val pattern = Regex("""slot_${index}( \(\d+\))?\.raster( \(\d+\))?""")
            BASE_DIR.listFiles()
                ?.filter { it.isFile && it.length() > 0 && pattern.matches(it.name) }
                ?.maxByOrNull { it.lastModified() }
        } catch (_: Throwable) {
            null
        }
    }

    fun readActivation(): ActivationInfo {
        return try {
            if (!ACTIVATION_FILE.isFile) {
                return ActivationInfo(false, "", 0L, "未检测到 SystemUI 注入记录")
            }
            val lines = ACTIVATION_FILE.readLines()
            val ver = lines.getOrNull(0)?.trim().orEmpty()
            val ts = lines.getOrNull(1)?.trim()?.toLongOrNull() ?: 0L
            val note = lines.getOrNull(2)?.trim().orEmpty()
            ActivationInfo(ver.isNotEmpty(), ver, ts, note)
        } catch (_: Throwable) {
            ActivationInfo(false, "", 0L, "读取激活记录失败")
        }
    }

    fun readBreaker(): BreakerInfo {
        return try {
            if (!BREAKER_FILE.isFile) {
                return BreakerInfo(false, 0, "", 0L)
            }
            val lines = BREAKER_FILE.readLines()
            val tripped = lines.getOrNull(0)?.trim() == "1"
            val count = lines.getOrNull(1)?.trim()?.toIntOrNull() ?: 0
            val ts = lines.getOrNull(2)?.trim()?.toLongOrNull() ?: 0L
            val err = lines.getOrNull(3)?.trim().orEmpty()
            BreakerInfo(tripped, count, err, ts)
        } catch (_: Throwable) {
            BreakerInfo(false, 0, "", 0L)
        }
    }
}
