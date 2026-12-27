package io.github.yuxiximyxx.honortoolbox.aliveraster

import android.app.Activity
import android.app.WallpaperManager
import android.content.ComponentName
import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Paint
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.view.WindowManager
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.concurrent.TimeUnit
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * App 侧配置、预处理图片写入与探针日志读取。
 *
 * - 选图后立即在后台按设备物理分辨率（如 1280×2800）做采样解码 + CenterCrop + WebP 压缩，
 *   同步保存两份：一份在应用私有目录（用于 App 内秒开预览），一份经 MediaStore 写入
 *   Download/HonorAliveRaster/slot_i.raster（供 SystemUI 跨进程零权限障碍读取，且无图后缀防入相册）。
 * - 原图绝不驻留内存或磁盘。
 */
object RasterStore {
    private const val PREFS_NAME = "raster_config_mirror"
    private const val KEY_JSON = "config_json"

    private fun localCacheDir(context: Context): File =
        File(context.filesDir, "raster_slots").apply { mkdirs() }

    fun localSlotFile(context: Context, index: Int): File =
        File(localCacheDir(context), RasterConfig.slotFileName(index))

    fun localSlotFgFile(context: Context, index: Int): File =
        File(localCacheDir(context), RasterConfig.slotFgFileName(index))

    fun localSlotBgFile(context: Context, index: Int): File =
        File(localCacheDir(context), RasterConfig.slotBgFileName(index))

    fun loadConfig(context: Context): RasterConfig.Config {
        val sp = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val raw = sp.getString(KEY_JSON, null)
        if (!raw.isNullOrBlank()) {
            RasterConfig.Config.fromJson(raw)?.let { return it }
        }
        return RasterConfig.readLatestFromDisk()
    }

    fun saveConfig(context: Context, config: RasterConfig.Config): RasterConfig.Config {
        val updated = config.copy(stamp = System.currentTimeMillis())
        val json = updated.toJson()
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit().putString(KEY_JSON, json).apply()
        writeMediaStoreBytes(
            context = context,
            displayName = RasterConfig.STAMP_NAME,
            mimeType = "application/octet-stream",
            bytes = json.toByteArray(Charsets.UTF_8),
        )
        runCatching {
            context.sendBroadcast(
                Intent(RasterWallpaperService.ACTION_CONFIG_CHANGED).setPackage(context.packageName),
            )
        }
        return updated
    }

    fun saveActiveSlot(context: Context, slot: RasterConfig.ActiveSlot) {
        val updated = slot.copy(updatedAt = System.currentTimeMillis())
        writeMediaStoreBytes(
            context = context,
            displayName = RasterConfig.ACTIVE_SLOT_NAME,
            mimeType = "application/octet-stream",
            bytes = updated.toJson().toByteArray(Charsets.UTF_8),
        )
    }

    data class WallpaperBindState(
        val homeActive: Boolean,
        val lockActive: Boolean,
    ) {
        val fullyActive: Boolean get() = homeActive && lockActive
    }

    fun getWallpaperBindState(context: Context): WallpaperBindState = runCatching {
        val wm = WallpaperManager.getInstance(context)
        val sysInfo = wm.getWallpaperInfo(WallpaperManager.FLAG_SYSTEM)
        val homeOk = sysInfo?.packageName == context.packageName &&
            sysInfo.serviceName == RasterWallpaperService::class.java.name
        val lockInfo = wm.getWallpaperInfo(WallpaperManager.FLAG_LOCK)
        val lockExplicit = lockInfo?.packageName == context.packageName &&
            lockInfo.serviceName == RasterWallpaperService::class.java.name
        val lockUnified = homeOk && wm.getWallpaperId(WallpaperManager.FLAG_LOCK) < 0
        WallpaperBindState(homeActive = homeOk, lockActive = lockExplicit || lockUnified)
    }.getOrDefault(WallpaperBindState(false, false))

    /** 清除独立锁屏槽（FLAG_LOCK），让主屏动态壁纸同步接管锁屏（标准 Android 14+ API）。 */
    fun bindLockscreenFromHome(context: Context): Result<WallpaperBindState> = runCatching {
        val wm = WallpaperManager.getInstance(context)
        wm.clear(WallpaperManager.FLAG_LOCK)
        getWallpaperBindState(context)
    }

    fun launchLiveWallpaperPicker(context: Context): Result<Unit> {
        val component = ComponentName(context, RasterWallpaperService::class.java)
        val primary = runCatching {
            val intent = Intent(WallpaperManager.ACTION_CHANGE_LIVE_WALLPAPER).apply {
                putExtra(WallpaperManager.EXTRA_LIVE_WALLPAPER_COMPONENT, component)
                if (context !is Activity) {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
            }
            context.startActivity(intent)
        }
        if (primary.isSuccess) return primary

        val fallback = runCatching {
            val chooser = Intent(WallpaperManager.ACTION_LIVE_WALLPAPER_CHOOSER).apply {
                if (context !is Activity) {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
            }
            context.startActivity(chooser)
        }
        return if (fallback.isSuccess) fallback else primary
    }

    /**
     * 获取当前设备物理竖屏分辨率（w < h），用于预裁剪光栅图集，防 OOM。
     */
    fun targetScreenSize(context: Context): Pair<Int, Int> {
        val wm = context.getSystemService(Context.WINDOW_SERVICE) as? WindowManager
        val bounds = wm?.maximumWindowMetrics?.bounds
        val rawW = bounds?.width() ?: context.resources.displayMetrics.widthPixels
        val rawH = bounds?.height() ?: context.resources.displayMetrics.heightPixels
        val w = minOf(rawW, rawH).coerceIn(720, 1440)
        val h = maxOf(rawW, rawH).coerceIn(1280, 3200)
        return w to h
    }

    /**
     * 导入一张图片到指定槽位（0..3）：采样解码 → CenterCrop 到屏幕尺寸 → WebP 落盘（私有缓存 + MediaStore 共享）。
     */
    fun importSlotImage(context: Context, slotIndex: Int, uri: Uri): Result<Long> = runCatching {
        val (targetW, targetH) = targetScreenSize(context)
        val decoded = decodeSampledBitmap(context, uri, targetW, targetH)
            ?: error("无法解码所选图片")
        val cropped = try {
            centerCropToSize(decoded, targetW, targetH)
        } finally {
            if (!decoded.isRecycled) decoded.recycle()
        }
        val bytes = try {
            ByteArrayOutputStream().use { baos ->
                val format = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                    Bitmap.CompressFormat.WEBP_LOSSY
                } else {
                    @Suppress("DEPRECATION")
                    Bitmap.CompressFormat.WEBP
                }
                check(cropped.compress(format, 86, baos)) { "WebP 压缩失败" }
                baos.toByteArray()
            }
        } finally {
            if (!cropped.isRecycled) cropped.recycle()
        }

        // 1. 写 App 私有缓存（预览秒开、重排直接复写）
        localSlotFile(context, slotIndex).writeBytes(bytes)
        // 2. 写共享 MediaStore 目录（供 SystemUI 读取）
        writeMediaStoreBytes(
            context = context,
            displayName = RasterConfig.slotFileName(slotIndex),
            mimeType = "application/octet-stream",
            bytes = bytes,
        )
        // 导入新图后清除该槽位旧的前景抠图，等待重新抠图
        clearSlotForeground(context, slotIndex)
        System.currentTimeMillis()
    }

    /** 保存某槽位带透明通道的前景抠图（slot_i.fg）与可选无痕修补背景图（slot_i.bg）。 */
    fun saveSlotDepthLayers(
        context: Context,
        slotIndex: Int,
        fgBitmap: Bitmap,
        healedBgBitmap: Bitmap?,
    ): Result<Long> = runCatching {
        val format = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            Bitmap.CompressFormat.WEBP_LOSSY
        } else {
            @Suppress("DEPRECATION")
            Bitmap.CompressFormat.WEBP
        }
        val fgBytes = ByteArrayOutputStream().use { baos ->
            check(fgBitmap.compress(format, 92, baos)) { "前景 WebP 压缩失败" }
            baos.toByteArray()
        }
        localSlotFgFile(context, slotIndex).writeBytes(fgBytes)
        writeMediaStoreBytes(
            context = context,
            displayName = RasterConfig.slotFgFileName(slotIndex),
            mimeType = "application/octet-stream",
            bytes = fgBytes,
        )

        if (healedBgBitmap != null && !healedBgBitmap.isRecycled) {
            val bgBytes = ByteArrayOutputStream().use { baos ->
                check(healedBgBitmap.compress(format, 88, baos)) { "修补背景 WebP 压缩失败" }
                baos.toByteArray()
            }
            localSlotBgFile(context, slotIndex).writeBytes(bgBytes)
            writeMediaStoreBytes(
                context = context,
                displayName = RasterConfig.slotBgFileName(slotIndex),
                mimeType = "application/octet-stream",
                bytes = bgBytes,
            )
        } else {
            runCatching { localSlotBgFile(context, slotIndex).delete() }
            runCatching { deleteMediaStoreFile(context, RasterConfig.slotBgFileName(slotIndex)) }
        }
        System.currentTimeMillis()
    }

    fun clearSlotForeground(context: Context, slotIndex: Int) {
        runCatching { localSlotFgFile(context, slotIndex).delete() }
        runCatching { deleteMediaStoreFile(context, RasterConfig.slotFgFileName(slotIndex)) }
        runCatching { localSlotBgFile(context, slotIndex).delete() }
        runCatching { deleteMediaStoreFile(context, RasterConfig.slotBgFileName(slotIndex)) }
    }

    fun hasSlotForeground(context: Context, slotIndex: Int): Boolean {
        val local = localSlotFgFile(context, slotIndex)
        if (local.isFile && local.length() > 0L) return true
        return RasterConfig.resolveLatestSlotFgFile(slotIndex) != null
    }

    /** 加载某槽位带 Alpha 通道的前景抠图（供壁纸服务与 UI 预览使用）。 */
    fun loadSlotForegroundBitmap(context: Context, slotIndex: Int, maxEdgePx: Int = 1440): Bitmap? {
        val local = localSlotFgFile(context, slotIndex)
        val source = when {
            local.isFile && local.length() > 0L -> local
            else -> RasterConfig.resolveLatestSlotFgFile(slotIndex)
        } ?: return null
        return runCatching {
            val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(source.absolutePath, opts)
            var sample = 1
            val longest = max(opts.outWidth, opts.outHeight)
            while (longest / sample > maxEdgePx * 2) sample *= 2
            BitmapFactory.decodeFile(
                source.absolutePath,
                BitmapFactory.Options().apply {
                    inSampleSize = sample
                    inPreferredConfig = Bitmap.Config.ARGB_8888
                },
            )
        }.getOrNull()
    }

    /** 加载某槽位修补去前景后的干净背景图（供 3D 视差零重影底层使用）。 */
    fun loadSlotHealedBgBitmap(context: Context, slotIndex: Int, maxEdgePx: Int = 1440): Bitmap? {
        val local = localSlotBgFile(context, slotIndex)
        val source = when {
            local.isFile && local.length() > 0L -> local
            else -> RasterConfig.resolveLatestSlotBgFile(slotIndex)
        } ?: return null
        return runCatching {
            val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(source.absolutePath, opts)
            var sample = 1
            val longest = max(opts.outWidth, opts.outHeight)
            while (longest / sample > maxEdgePx * 2) sample *= 2
            BitmapFactory.decodeFile(
                source.absolutePath,
                BitmapFactory.Options().apply {
                    inSampleSize = sample
                    inPreferredConfig = Bitmap.Config.RGB_565
                },
            )
        }.getOrNull()
    }

    /** 交换两个槽位的图片文件（含前景抠图）并同步到共享目录。 */
    fun swapSlots(context: Context, indexA: Int, indexB: Int, current: RasterConfig.Config): RasterConfig.Config {
        if (indexA == indexB || indexA !in 0 until RasterConfig.MAX_SLOTS || indexB !in 0 until RasterConfig.MAX_SLOTS) {
            return current
        }
        val fileA = localSlotFile(context, indexA)
        val fileB = localSlotFile(context, indexB)
        val bytesA = if (fileA.isFile) fileA.readBytes() else null
        val bytesB = if (fileB.isFile) fileB.readBytes() else null

        if (bytesB != null) {
            fileA.writeBytes(bytesB)
            writeMediaStoreBytes(context, RasterConfig.slotFileName(indexA), "application/octet-stream", bytesB)
        } else {
            fileA.delete()
            deleteMediaStoreFile(context, RasterConfig.slotFileName(indexA))
        }
        if (bytesA != null) {
            fileB.writeBytes(bytesA)
            writeMediaStoreBytes(context, RasterConfig.slotFileName(indexB), "application/octet-stream", bytesA)
        } else {
            fileB.delete()
            deleteMediaStoreFile(context, RasterConfig.slotFileName(indexB))
        }

        val fgA = localSlotFgFile(context, indexA)
        val fgB = localSlotFgFile(context, indexB)
        val fgBytesA = if (fgA.isFile) fgA.readBytes() else null
        val fgBytesB = if (fgB.isFile) fgB.readBytes() else null
        if (fgBytesB != null) {
            fgA.writeBytes(fgBytesB)
            writeMediaStoreBytes(context, RasterConfig.slotFgFileName(indexA), "application/octet-stream", fgBytesB)
        } else {
            clearSlotForeground(context, indexA)
        }
        if (fgBytesA != null) {
            fgB.writeBytes(fgBytesA)
            writeMediaStoreBytes(context, RasterConfig.slotFgFileName(indexB), "application/octet-stream", fgBytesA)
        } else {
            clearSlotForeground(context, indexB)
        }

        val now = System.currentTimeMillis()
        val newStamps = current.slotStamps.toMutableList()
        newStamps[indexA] = if (bytesB != null) now else 0L
        newStamps[indexB] = if (bytesA != null) now else 0L

        val newDepthStamps = current.depthStamps.toMutableList()
        newDepthStamps[indexA] = if (fgBytesB != null) now else 0L
        newDepthStamps[indexB] = if (fgBytesA != null) now else 0L

        val newDepthEnabled = current.depthSlotEnabled.toMutableList()
        val tmpEn = newDepthEnabled[indexA]
        newDepthEnabled[indexA] = newDepthEnabled[indexB]
        newDepthEnabled[indexB] = tmpEn

        return saveConfig(
            context,
            current.copy(
                slotStamps = newStamps,
                depthStamps = newDepthStamps,
                depthSlotEnabled = newDepthEnabled,
            ),
        )
    }

    /** 删除指定槽位并将后续槽位前移补齐（同步移动前景抠图），确保有效图片始终紧凑在 0..slotCount-1。 */
    fun removeSlotAndCompact(context: Context, removeIndex: Int, current: RasterConfig.Config): RasterConfig.Config {
        data class SlotBundle(val img: ByteArray, val fg: ByteArray?, val depthEnabled: Boolean)
        val existing = (0 until current.slotCount).mapNotNull { idx ->
            if (idx == removeIndex) null
            else localSlotFile(context, idx).takeIf { it.isFile }?.readBytes()?.let { img ->
                val fg = localSlotFgFile(context, idx).takeIf { it.isFile }?.readBytes()
                SlotBundle(img, fg, current.depthSlotEnabled.getOrElse(idx) { true })
            }
        }
        val now = System.currentTimeMillis()
        val newStamps = MutableList(RasterConfig.MAX_SLOTS) { 0L }
        val newDepthStamps = MutableList(RasterConfig.MAX_SLOTS) { 0L }
        val newDepthEnabled = MutableList(RasterConfig.MAX_SLOTS) { true }
        for (i in 0 until RasterConfig.MAX_SLOTS) {
            val f = localSlotFile(context, i)
            val bundle = existing.getOrNull(i)
            if (bundle != null) {
                f.writeBytes(bundle.img)
                writeMediaStoreBytes(context, RasterConfig.slotFileName(i), "application/octet-stream", bundle.img)
                newStamps[i] = now
                newDepthEnabled[i] = bundle.depthEnabled
                if (bundle.fg != null) {
                    localSlotFgFile(context, i).writeBytes(bundle.fg)
                    writeMediaStoreBytes(context, RasterConfig.slotFgFileName(i), "application/octet-stream", bundle.fg)
                    newDepthStamps[i] = now
                } else {
                    clearSlotForeground(context, i)
                    newDepthStamps[i] = 0L
                }
            } else {
                f.delete()
                deleteMediaStoreFile(context, RasterConfig.slotFileName(i))
                clearSlotForeground(context, i)
                newStamps[i] = 0L
                newDepthStamps[i] = 0L
                newDepthEnabled[i] = true
            }
        }
        return saveConfig(
            context,
            current.copy(
                slotCount = existing.size,
                slotStamps = newStamps,
                depthStamps = newDepthStamps,
                depthSlotEnabled = newDepthEnabled,
            ),
        )
    }

    /** 读取缩略图用于设置页卡片与首页预览（按最大边缩放，绝不解码全尺寸原图到 UI 内存）。 */
    fun loadPreviewBitmap(context: Context, slotIndex: Int, maxEdgePx: Int = 720): Bitmap? {
        val local = localSlotFile(context, slotIndex)
        val source = when {
            local.isFile && local.length() > 0 -> local
            else -> RasterConfig.resolveLatestSlotFile(slotIndex)
        } ?: return null
        return runCatching {
            val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(source.absolutePath, opts)
            var sample = 1
            val longest = max(opts.outWidth, opts.outHeight)
            while (longest / sample > maxEdgePx * 2) sample *= 2
            BitmapFactory.decodeFile(
                source.absolutePath,
                BitmapFactory.Options().apply {
                    inSampleSize = sample
                    inPreferredConfig = Bitmap.Config.RGB_565
                },
            )
        }.getOrNull()
    }

    /** 读取探针日志尾部若干行用于 App 内展示（兼容直接读取与 MediaStore）。 */
    fun readProbeLogTail(context: Context, maxLines: Int = 120): Pair<Int, String> {
        val direct = runCatching {
            val f = RasterConfig.PROBE_LOG_FILE
            if (f.isFile && f.canRead()) f.readLines() else null
        }.getOrNull()
        val lines = direct ?: readMediaStoreText(context, RasterConfig.PROBE_LOG_NAME)?.lines()
            ?: return 0 to ""
        val tail = if (lines.size > maxLines) lines.takeLast(maxLines) else lines
        return lines.size to tail.joinToString("\n")
    }

    fun clearProbeLog(context: Context): Boolean {
        val a = runCatching {
            if (RasterConfig.PROBE_LOG_FILE.exists()) RasterConfig.PROBE_LOG_FILE.delete() else true
        }.getOrDefault(false)
        val b = deleteMediaStoreFile(context, RasterConfig.PROBE_LOG_NAME)
        return a || b
    }

    /** 自动选择最优方式重启 SystemUI（有 root 用 root 强停，无 root 写 restartStamp 令牌，不给手动开关）。 */
    fun restartSystemUiAuto(context: Context, current: RasterConfig.Config): Pair<Boolean, String> {
        val rootOk = runCatching {
            val p = ProcessBuilder("su", "-c", "kill \$(pidof com.android.systemui)")
                .redirectErrorStream(true).start()
            p.waitFor(8, TimeUnit.SECONDS) && p.exitValue() == 0
        }.getOrDefault(false)
        if (rootOk) return true to "已通过 Root 重启系统界面"
        saveConfig(context, current.copy(restartStamp = System.currentTimeMillis()))
        return true to "已发送重启令牌，等待系统界面响应"
    }

    private fun decodeSampledBitmap(context: Context, uri: Uri, reqW: Int, reqH: Int): Bitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        context.contentResolver.openInputStream(uri)?.use {
            BitmapFactory.decodeStream(it, null, bounds)
        }
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
        var sample = 1
        while (bounds.outWidth / (sample * 2) >= reqW && bounds.outHeight / (sample * 2) >= reqH) {
            sample *= 2
        }
        val decodeOpts = BitmapFactory.Options().apply {
            inSampleSize = sample
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }
        return context.contentResolver.openInputStream(uri)?.use {
            BitmapFactory.decodeStream(it, null, decodeOpts)
        }
    }

    private fun centerCropToSize(src: Bitmap, dstW: Int, dstH: Int): Bitmap {
        val out = Bitmap.createBitmap(dstW, dstH, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(out)
        val scale = max(dstW.toFloat() / src.width, dstH.toFloat() / src.height)
        val scaledW = src.width * scale
        val scaledH = src.height * scale
        val dx = (dstW - scaledW) * 0.5f
        val dy = (dstH - scaledH) * 0.5f
        val matrix = Matrix().apply {
            postScale(scale, scale)
            postTranslate(dx, dy)
        }
        val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        canvas.drawBitmap(src, matrix, paint)
        return out
    }

    private fun writeMediaStoreBytes(
        context: Context,
        displayName: String,
        mimeType: String,
        bytes: ByteArray,
    ): Boolean = runCatching {
        deleteMediaStoreFile(context, displayName)
        val values = ContentValues().apply {
            put(MediaStore.Downloads.DISPLAY_NAME, displayName)
            put(MediaStore.Downloads.MIME_TYPE, mimeType)
            put(MediaStore.Downloads.RELATIVE_PATH, RasterConfig.REL_DIR)
            put(MediaStore.Downloads.IS_PENDING, 1)
        }
        val resolver = context.contentResolver
        val uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values) ?: return false
        resolver.openOutputStream(uri, "wt")?.use { it.write(bytes) }
        val done = ContentValues().apply { put(MediaStore.Downloads.IS_PENDING, 0) }
        resolver.update(uri, done, null, null)
        true
    }.getOrDefault(false)

    private fun deleteMediaStoreFile(context: Context, displayName: String): Boolean = runCatching {
        val resolver = context.contentResolver
        val relWithSlash = "${RasterConfig.REL_DIR}/"
        val projection = arrayOf(MediaStore.Downloads._ID, MediaStore.Downloads.DISPLAY_NAME)
        val selection = "${MediaStore.Downloads.RELATIVE_PATH} IN (?, ?) AND ${MediaStore.Downloads.DISPLAY_NAME} = ?"
        val args = arrayOf(RasterConfig.REL_DIR, relWithSlash, displayName)
        var deleted = false
        resolver.query(MediaStore.Downloads.EXTERNAL_CONTENT_URI, projection, selection, args, null)?.use { cursor ->
            val idCol = cursor.getColumnIndexOrThrow(MediaStore.Downloads._ID)
            while (cursor.moveToNext()) {
                val id = cursor.getLong(idCol)
                val uri = ContentUris.withAppendedId(MediaStore.Downloads.EXTERNAL_CONTENT_URI, id)
                if (resolver.delete(uri, null, null) > 0) deleted = true
            }
        }
        // 也顺手清理同目录残留的同名文件（如果有权限）
        val direct = File(RasterConfig.BASE_DIR, displayName)
        if (direct.exists()) direct.delete()
        deleted
    }.getOrDefault(false)

    private fun readMediaStoreText(context: Context, displayName: String): String? = runCatching {
        val resolver = context.contentResolver
        val relWithSlash = "${RasterConfig.REL_DIR}/"
        val projection = arrayOf(MediaStore.Downloads._ID)
        val selection = "${MediaStore.Downloads.RELATIVE_PATH} IN (?, ?) AND ${MediaStore.Downloads.DISPLAY_NAME} = ?"
        val args = arrayOf(RasterConfig.REL_DIR, relWithSlash, displayName)
        resolver.query(
            MediaStore.Downloads.EXTERNAL_CONTENT_URI,
            projection,
            selection,
            args,
            "${MediaStore.Downloads.DATE_MODIFIED} DESC",
        )?.use { cursor ->
            if (!cursor.moveToFirst()) return null
            val id = cursor.getLong(cursor.getColumnIndexOrThrow(MediaStore.Downloads._ID))
            val uri = ContentUris.withAppendedId(MediaStore.Downloads.EXTERNAL_CONTENT_URI, id)
            resolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() }
        }
    }.getOrNull()

    fun formatSizeKb(bytes: Long): String {
        val kb = (bytes / 1024f).roundToInt()
        return if (kb >= 1024) String.format("%.1f MB", kb / 1024f) else "$kb KB"
    }
}
