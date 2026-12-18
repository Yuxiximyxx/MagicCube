package io.github.yuxiximyxx.honortoolbox.split9010

import android.content.Context
import android.os.SystemClock
import android.util.Log
import java.io.File
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

/**
 * 90:10 分屏三重安全熔断器（v1.18.0 随独立版
 * HonorSplit9010 v0.3.0 合入魔方，逻辑逐字移植）：
 * 1. 总开关门控（关闭时零 hook 安装，与原厂分屏完全一致）
 * 2. 运行期异常计数 + SystemUI 短时连续重启检测自动熔断
 * 3. /data/local/tmp/split9010_disable 应急禁用文件（一条 adb 命令秒退，无需重启）
 */
object Split9010SafetyGuard {
    private const val MAX_ERRORS = 3
    private const val RAPID_RESTART_WINDOW_MS = 30_000L
    private const val RAPID_RESTART_LIMIT = 3
    private const val KILL_FILE_CHECK_INTERVAL_MS = 2_000L

    private val tripped = AtomicBoolean(false)
    private val errorCount = AtomicInteger(0)

    @Volatile
    private var lastKillCheckUptime = 0L

    @Volatile
    private var cachedKillFileExists = false

    @Volatile
    private var tripReporter: ((String) -> Unit)? = null

    fun setTripReporter(reporter: (String) -> Unit) {
        tripReporter = reporter
    }

    fun isKillFilePresent(force: Boolean = false): Boolean {
        val now = SystemClock.uptimeMillis()
        if (!force && now - lastKillCheckUptime < KILL_FILE_CHECK_INTERVAL_MS) {
            return cachedKillFileExists
        }
        lastKillCheckUptime = now
        val exists = runCatching { File(Split9010Config.KILL_FILE_PATH).exists() }.getOrDefault(false)
        cachedKillFileExists = exists
        if (exists && tripped.compareAndSet(false, true)) {
            Log.w(Split9010Config.TAG, "Emergency kill-file detected: ${Split9010Config.KILL_FILE_PATH}")
            runCatching { tripReporter?.invoke("kill_file_present") }
        }
        return exists
    }

    /**
     * 在安装任何 hook 前检查 SystemUI 30 秒内是否连续重启过多次；
     * 若命中则直接熔断并返回 false，绝不阻塞或卡死 SystemUI。
     */
    fun checkAndRecordStartup(context: Context): Boolean {
        if (isKillFilePresent(force = true)) {
            return false
        }
        val guardFile = runCatching { File(context.cacheDir, "split9010_boot_guard.txt") }.getOrNull()
            ?: return true
        val now = System.currentTimeMillis()
        val recent = runCatching {
            if (guardFile.exists()) {
                guardFile.readLines()
                    .mapNotNull { it.trim().toLongOrNull() }
                    .filter { now - it in 0..RAPID_RESTART_WINDOW_MS }
            } else {
                emptyList()
            }
        }.getOrDefault(emptyList())

        val updated = recent + now
        runCatching { guardFile.writeText(updated.joinToString("\n")) }

        if (updated.size >= RAPID_RESTART_LIMIT) {
            trip("rapid_systemui_restart_${updated.size}_in_30s")
            return false
        }
        return true
    }

    fun isTripped(): Boolean = tripped.get() || isKillFilePresent(force = false)

    fun trip(reason: String) {
        if (tripped.compareAndSet(false, true)) {
            Log.e(Split9010Config.TAG, "SafetyGuard TRIPPED: $reason (fallback to stock split-screen)")
            runCatching { tripReporter?.invoke(reason) }
        }
    }

    fun safeRun(tag: String, block: () -> Unit) {
        if (isTripped()) return
        try {
            block()
        } catch (t: Throwable) {
            val count = errorCount.incrementAndGet()
            Log.e(Split9010Config.TAG, "Hook exception #$count in $tag: ${t.javaClass.simpleName}: ${t.message}")
            if (count >= MAX_ERRORS) {
                trip("runtime_errors_${count}_at_$tag")
            }
        }
    }
}
