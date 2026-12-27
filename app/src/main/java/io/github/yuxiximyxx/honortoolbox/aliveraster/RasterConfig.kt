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

    fun slotFgFileName(index: Int): String = "slot_${index.coerceIn(0, MAX_SLOTS - 1)}.fg"

    fun slotFgFile(index: Int): File = File(BASE_DIR, slotFgFileName(index))

    fun slotBgFileName(index: Int): String = "slot_${index.coerceIn(0, MAX_SLOTS - 1)}.bg"

    fun slotBgFile(index: Int): File = File(BASE_DIR, slotBgFileName(index))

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
        // === 二期 Alive 三态一镜到底配置 ===
        /** Alive 三态一镜到底总开关 */
        val aliveEnabled: Boolean = true,
        /**
         * 息屏/开屏视觉样式（纯原创 MIT GLSL 程序化着色器）：
         * 0=启航(圆形透镜), 1=留光(倾角相框), 2=星月(弯月星芒),
         * 3=轻启(柔幕轻展), 4=山脉(层峦光幕), 5=银河(星河斜带), 6=柔光(全屏息屏)
         */
        val aliveMaskStyle: Int = 0,
        /** 息屏光圈水平焦点 (0.15..0.85) */
        val aliveFocusX: Float = 0.50f,
        /** 息屏光圈垂直焦点 (0.22..0.82) */
        val aliveFocusY: Float = 0.56f,
        /** 息屏光圈尺寸倍率 (0.65..1.45) */
        val aliveApertureScale: Float = 1.00f,
        /** 全屏息屏（AOD）亮度（0.08..0.50，默认 0.22 柔和息屏） */
        val aliveAodBrightness: Float = 0.22f,
        /** 深色模式智能随动开关 */
        val aliveDarkFollow: Boolean = true,
        /** 深色模式压暗强度（0.10..0.65） */
        val aliveDarkStrength: Float = 0.35f,
        /** 桌面滑屏视差与打开应用缩放微动开关 */
        val aliveDesktopParallax: Boolean = true,
        /** 桌面轻度柔化/虚化开关 */
        val aliveDesktopBlur: Boolean = false,
        /** 桌面轻度柔化强度（0.10..1.0） */
        val aliveDesktopBlurRadius: Float = 0.35f,
        /** 过渡动画节奏倍率（0.70 舒缓 / 1.0 均衡 / 1.35 灵动） */
        val aliveSpeed: Float = 1.0f,
        // === 自绘 Alive 魅族风时钟配置（开关可控接管模式） ===
        /** 是否启用自绘 Alive 时钟（开启时 SystemUI 自动隐藏原生时钟防重影） */
        val aliveClockEnabled: Boolean = false,
        /** 时钟排版风格：0=双行堆叠, 1=纵向拉伸, 2=极简单行 */
        val aliveClockStyle: Int = 0,
        /** 时钟颜色 ARGB */
        val aliveClockColor: Int = 0xFFFFFFFF.toInt(),
        /** 时钟缩放 (0.75..1.35) */
        val aliveClockScale: Float = 1.00f,
        /** 时钟字重 (300..700) */
        val aliveClockWeight: Int = 500,
        /** 时钟顶部垂直位置比例 (0.10..0.44) */
        val aliveClockOffsetY: Float = 0.17f,
        /** 是否显示极简电量胶囊 */
        val aliveClockShowBattery: Boolean = true,
        /** 是否显示农历日期 */
        val aliveClockShowLunar: Boolean = true,
        // === 光栅景深效果配置（3D 视差分层 + 背景浅景深虚化 + 前景压住荣耀原生锁屏时钟） ===
        /** 光栅景深总开关 */
        val depthEnabled: Boolean = false,
        /** 是否开启前景主体压住荣耀原生锁屏时钟 */
        val depthClockOcclude: Boolean = true,
        /** 摇晃切图时前景/背景 3D 视差分层强度 (0.0..1.0) */
        val depthParallaxStrength: Float = 0.58f,
        /** 可选背景浅景深柔焦虚化强度 (0.0..1.0) */
        val depthBgBlurStrength: Float = 0.28f,
        /** 前景抠图边缘羽化强度 (0.0..1.0) */
        val depthEdgeFeather: Float = 0.35f,
        /** 同构图光栅组共享最清晰一帧的主前景蒙版（适合日/夜/色调变化组图，防暗帧丢细枝） */
        val depthSharedMask: Boolean = false,
        /** 各槽位独立景深开关 */
        val depthSlotEnabled: List<Boolean> = listOf(true, true, true, true),
        /** 各槽位前景抠图写入时间戳（0 表示未生成前景抠图） */
        val depthStamps: List<Long> = listOf(0L, 0L, 0L, 0L),
    ) {
        fun toJson(): String {
            val arr = JSONArray()
            val depthEnArr = JSONArray()
            val depthStArr = JSONArray()
            for (i in 0 until MAX_SLOTS) {
                arr.put(slotStamps.getOrElse(i) { 0L })
                depthEnArr.put(depthSlotEnabled.getOrElse(i) { true })
                depthStArr.put(depthStamps.getOrElse(i) { 0L })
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
                .put("aliveEnabled", aliveEnabled)
                .put("aliveMaskStyle", aliveMaskStyle.coerceIn(0, STYLE_MAX))
                .put("aliveFocusX", aliveFocusX.toDouble())
                .put("aliveFocusY", aliveFocusY.toDouble())
                .put("aliveApertureScale", aliveApertureScale.toDouble())
                .put("aliveAodBrightness", aliveAodBrightness.toDouble())
                .put("aliveDarkFollow", aliveDarkFollow)
                .put("aliveDarkStrength", aliveDarkStrength.toDouble())
                .put("aliveDesktopParallax", aliveDesktopParallax)
                .put("aliveDesktopBlur", aliveDesktopBlur)
                .put("aliveDesktopBlurRadius", aliveDesktopBlurRadius.toDouble())
                .put("aliveSpeed", aliveSpeed.toDouble())
                .put("aliveClockEnabled", aliveClockEnabled)
                .put("aliveClockStyle", aliveClockStyle.coerceIn(0, 2))
                .put("aliveClockColor", aliveClockColor)
                .put("aliveClockScale", aliveClockScale.toDouble())
                .put("aliveClockWeight", aliveClockWeight.coerceIn(300, 700))
                .put("aliveClockOffsetY", aliveClockOffsetY.toDouble())
                .put("aliveClockShowBattery", aliveClockShowBattery)
                .put("aliveClockShowLunar", aliveClockShowLunar)
                .put("depthEnabled", depthEnabled)
                .put("depthClockOcclude", depthClockOcclude)
                .put("depthParallaxStrength", depthParallaxStrength.toDouble())
                .put("depthBgBlurStrength", depthBgBlurStrength.toDouble())
                .put("depthEdgeFeather", depthEdgeFeather.toDouble())
                .put("depthSharedMask", depthSharedMask)
                .put("depthSlotEnabled", depthEnArr)
                .put("depthStamps", depthStArr)
                .toString()
        }

        companion object {
            const val STYLE_VOYAGE = 0
            const val STYLE_LIGHT_FRAME = 1
            const val STYLE_CRESCENT = 2
            const val STYLE_SOFT_RISE = 3
            const val STYLE_MOUNTAIN = 4
            const val STYLE_GALAXY = 5
            const val STYLE_FULL_DIM = 6
            const val STYLE_MAX = 6

            const val CLOCK_STACKED = 0
            const val CLOCK_TALL = 1
            const val CLOCK_MINIMAL = 2

            fun fromJson(raw: String): Config? = runCatching {
                val obj = JSONObject(raw)
                val arr = obj.optJSONArray("slotStamps")
                val stamps = List(MAX_SLOTS) { idx -> arr?.optLong(idx, 0L) ?: 0L }
                val depthEnArr = obj.optJSONArray("depthSlotEnabled")
                val depthEnabledList = List(MAX_SLOTS) { idx -> depthEnArr?.optBoolean(idx, true) ?: true }
                val depthStArr = obj.optJSONArray("depthStamps")
                val depthStampsList = List(MAX_SLOTS) { idx -> depthStArr?.optLong(idx, 0L) ?: 0L }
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
                    aliveEnabled = obj.optBoolean("aliveEnabled", true),
                    aliveMaskStyle = obj.optInt("aliveMaskStyle", 0).coerceIn(0, STYLE_MAX),
                    aliveFocusX = obj.optDouble("aliveFocusX", 0.50).toFloat().coerceIn(0.15f, 0.85f),
                    aliveFocusY = obj.optDouble("aliveFocusY", 0.56).toFloat().coerceIn(0.22f, 0.82f),
                    aliveApertureScale = obj.optDouble("aliveApertureScale", 1.00).toFloat().coerceIn(0.65f, 1.45f),
                    aliveAodBrightness = obj.optDouble("aliveAodBrightness", 0.22).toFloat().coerceIn(0.08f, 0.50f),
                    aliveDarkFollow = obj.optBoolean("aliveDarkFollow", true),
                    aliveDarkStrength = obj.optDouble("aliveDarkStrength", 0.35).toFloat().coerceIn(0.10f, 0.65f),
                    aliveDesktopParallax = obj.optBoolean("aliveDesktopParallax", true),
                    aliveDesktopBlur = obj.optBoolean("aliveDesktopBlur", false),
                    aliveDesktopBlurRadius = obj.optDouble("aliveDesktopBlurRadius", 0.35).toFloat().coerceIn(0.10f, 1.0f),
                    aliveSpeed = obj.optDouble("aliveSpeed", 1.0).toFloat().coerceIn(0.65f, 1.50f),
                    aliveClockEnabled = obj.optBoolean("aliveClockEnabled", false),
                    aliveClockStyle = obj.optInt("aliveClockStyle", 0).coerceIn(0, 2),
                    aliveClockColor = obj.optInt("aliveClockColor", 0xFFFFFFFF.toInt()),
                    aliveClockScale = obj.optDouble("aliveClockScale", 1.00).toFloat().coerceIn(0.75f, 1.35f),
                    aliveClockWeight = obj.optInt("aliveClockWeight", 500).coerceIn(300, 700),
                    aliveClockOffsetY = obj.optDouble("aliveClockOffsetY", 0.17).toFloat().coerceIn(0.10f, 0.44f),
                    aliveClockShowBattery = obj.optBoolean("aliveClockShowBattery", true),
                    aliveClockShowLunar = obj.optBoolean("aliveClockShowLunar", true),
                    depthEnabled = obj.optBoolean("depthEnabled", false),
                    depthClockOcclude = obj.optBoolean("depthClockOcclude", true),
                    depthParallaxStrength = obj.optDouble("depthParallaxStrength", 0.58).toFloat().coerceIn(0f, 1f),
                    depthBgBlurStrength = obj.optDouble("depthBgBlurStrength", 0.28).toFloat().coerceIn(0f, 1f),
                    depthEdgeFeather = obj.optDouble("depthEdgeFeather", 0.35).toFloat().coerceIn(0f, 1f),
                    depthSharedMask = obj.optBoolean("depthSharedMask", false),
                    depthSlotEnabled = depthEnabledList,
                    depthStamps = depthStampsList,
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

    /** 查找某槽位最新的前景主体抠图 .fg 文件（带透明通道 WebP，兼容 MediaStore 重名副本）。 */
    fun resolveLatestSlotFgFile(index: Int): File? {
        return try {
            val pattern = Regex("""slot_${index}( \(\d+\))?\.fg( \(\d+\))?""")
            BASE_DIR.listFiles()
                ?.filter { it.isFile && it.length() > 0 && pattern.matches(it.name) }
                ?.maxByOrNull { it.lastModified() }
        } catch (_: Throwable) {
            null
        }
    }

    /** 查找某槽位最新的修补背景图 .bg 文件（消除前景重影，供 3D 视差底层使用）。 */
    fun resolveLatestSlotBgFile(index: Int): File? {
        return try {
            val pattern = Regex("""slot_${index}( \(\d+\))?\.bg( \(\d+\))?""")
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
