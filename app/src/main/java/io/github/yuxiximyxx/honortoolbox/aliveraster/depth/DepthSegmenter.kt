package io.github.yuxiximyxx.honortoolbox.aliveraster.depth

import io.github.yuxiximyxx.honortoolbox.aliveraster.RasterConfig
import io.github.yuxiximyxx.honortoolbox.aliveraster.RasterStore

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.nio.FloatBuffer
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * 100% 本地纯离线高精度主体抠图 + 背景修补引擎（ONNX Runtime arm64 + U²-NetP 精修管线）：
 *
 * 1. 两阶段粗到精 1:1 智能聚焦（Coarse-to-Fine ROI Zoom）：
 *    - Pass 1 保持原始纵横比边缘延展 Letterbox（零 9:20 压扁畸变）定位主体包围盒；
 *    - Pass 2 按 1:1 正方形紧密裁切主体区域再跑一次 320×320 推理，等效分辨率提升 2.5~3.5 倍；
 * 2. O(N) 快速引导滤波（He et al. Fast Guided Filter）：
 *    - 用全分辨率原图 RGB 亮度/色彩引导概率蒙版，将边缘精准吸附到单像素级树叶、枝干、发丝与云边；
 * 3. 同构图共享清晰主蒙版（可选）：
 *    - 适合日/夜/色调变化等同一构图光栅组，自动选取对比度最清晰帧作为主蒙版并按各帧自身 RGB 精修；
 * 4. 多尺度 Push-Pull 背景无痕修补（slot_i.bg）：
 *    - 将原图主体区域平滑填补为周围天空/背景色彩，彻底消除 3D 视差摇晃时的双主体重影与虚化溢色。
 */
object DepthSegmenter {

    private const val MODEL_ASSET_NAME = "u2netp.onnx"
    private const val INPUT_SIZE = 320
    private val MEAN = floatArrayOf(0.485f, 0.456f, 0.406f)
    private val STD = floatArrayOf(0.229f, 0.224f, 0.225f)

    data class SlotSegmentOutcome(
        val slotIndex: Int,
        val success: Boolean,
        val stamp: Long = 0L,
        val coverageRatio: Float = 0f,
        val topRatio: Float = 1f,
        val message: String = "",
    )

    private data class RawMaskData(
        val width: Int,
        val height: Int,
        val prob: FloatArray,
        val qualityScore: Float,
    )

    private fun openSession(context: Context): Pair<OrtEnvironment, OrtSession> {
        val env = OrtEnvironment.getEnvironment()
        val modelFile = ensureModelExtracted(context)
        val opts = OrtSession.SessionOptions().apply {
            setIntraOpNumThreads(4)
            setOptimizationLevel(OrtSession.SessionOptions.OptLevel.ALL_OPT)
        }
        val session = env.createSession(modelFile.absolutePath, opts)
        return env to session
    }

    private fun ensureModelExtracted(context: Context): File {
        val outFile = File(context.noBackupFilesDir, MODEL_ASSET_NAME)
        if (outFile.isFile && outFile.length() > 4_000_000L) {
            return outFile
        }
        val tmp = File(context.noBackupFilesDir, "$MODEL_ASSET_NAME.tmp")
        context.assets.open(MODEL_ASSET_NAME).use { input ->
            tmp.outputStream().use { output ->
                input.copyTo(output, bufferSize = 64 * 1024)
            }
        }
        if (outFile.exists()) outFile.delete()
        check(tmp.renameTo(outFile)) { "解压离线抠图模型失败" }
        return outFile
    }

    /**
     * 批量为所有已导入槽位执行高精度纯离线抠图与背景修补，并写回 Config.depthStamps。
     */
    suspend fun segmentAllSlots(
        context: Context,
        config: RasterConfig.Config,
        forceAll: Boolean = true,
        onStatus: (String) -> Unit = {},
    ): Pair<RasterConfig.Config, List<SlotSegmentOutcome>> = withContext(Dispatchers.IO) {
        val count = config.slotCount.coerceIn(0, RasterConfig.MAX_SLOTS)
        if (count == 0) {
            return@withContext config to emptyList()
        }

        val stamps = config.depthStamps.toMutableList()
        while (stamps.size < RasterConfig.MAX_SLOTS) stamps.add(0L)
        val outcomes = mutableListOf<SlotSegmentOutcome>()

        var session: OrtSession? = null
        try {
            onStatus("正在加载本地离线 AI 精修引擎…")
            val (env, sess) = openSession(context)
            session = sess

            if (config.depthSharedMask && count >= 2) {
                // 同构图共享主蒙版模式：先找出对比度与清晰度最高的一帧作为主蒙版，再逐帧做各自 RGB 引导滤波 + 背景修补
                var bestIdx = -1
                var bestRaw: RawMaskData? = null
                for (i in 0 until count) {
                    onStatus("分析主构图蒙版（${i + 1}/$count）…")
                    val srcFile = resolveSlotSource(context, i) ?: continue
                    val bmp = decodeForSegmentation(srcFile, maxHeightPx = 1560) ?: continue
                    val raw = try {
                        inferCoarseToFine(env, sess, bmp)
                    } finally {
                        if (!bmp.isRecycled) bmp.recycle()
                    }
                    if (bestRaw == null || raw.qualityScore > bestRaw.qualityScore) {
                        bestRaw = raw
                        bestIdx = i
                    }
                }
                if (bestRaw == null) {
                    outcomes.add(SlotSegmentOutcome(-1, false, message = "未检测到可共享的前景主体"))
                } else {
                    for (i in 0 until count) {
                        onStatus("精修前景与修补背景（${i + 1}/$count · 主蒙版来自图 ${bestIdx + 1}）…")
                        val out = finalizeSlotFromRawMask(
                            context = context,
                            slotIndex = i,
                            overrideRawMask = bestRaw,
                            edgeFeather = config.depthEdgeFeather,
                        )
                        outcomes.add(out)
                        stamps[i] = if (out.success) out.stamp else 0L
                    }
                }
            } else {
                for (i in 0 until count) {
                    if (!forceAll && stamps[i] > 0L && RasterStore.hasSlotForeground(context, i) &&
                        RasterStore.localSlotBgFile(context, i).isFile
                    ) {
                        outcomes.add(SlotSegmentOutcome(i, true, stamp = stamps[i], message = "图 ${i + 1} 已缓存"))
                        continue
                    }
                    onStatus("两阶段精抠与背景修补中（${i + 1}/$count）…")
                    val out = segmentSingleSlot(context, env, sess, i, config.depthEdgeFeather)
                    outcomes.add(out)
                    stamps[i] = if (out.success) out.stamp else 0L
                }
            }
        } catch (t: Throwable) {
            outcomes.add(
                SlotSegmentOutcome(
                    slotIndex = -1,
                    success = false,
                    message = "本地 AI 引擎失败：${t.localizedMessage ?: t.javaClass.simpleName}",
                ),
            )
        } finally {
            runCatching { session?.close() }
        }

        val saved = RasterStore.saveConfig(context, config.copy(depthStamps = stamps))
        saved to outcomes
    }

    private fun segmentSingleSlot(
        context: Context,
        env: OrtEnvironment,
        session: OrtSession,
        slotIndex: Int,
        edgeFeather: Float,
    ): SlotSegmentOutcome {
        val sourceFile = resolveSlotSource(context, slotIndex)
            ?: return SlotSegmentOutcome(slotIndex, false, message = "槽位 ${slotIndex + 1} 尚无图片")
        val srcBitmap = decodeForSegmentation(sourceFile, maxHeightPx = 1560)
            ?: return SlotSegmentOutcome(slotIndex, false, message = "无法解码槽位 ${slotIndex + 1} 图片")
        return try {
            val raw = inferCoarseToFine(env, session, srcBitmap)
            buildAndSaveOutputs(context, slotIndex, srcBitmap, raw, edgeFeather)
        } finally {
            if (!srcBitmap.isRecycled) srcBitmap.recycle()
        }
    }

    private fun finalizeSlotFromRawMask(
        context: Context,
        slotIndex: Int,
        overrideRawMask: RawMaskData,
        edgeFeather: Float,
    ): SlotSegmentOutcome {
        val sourceFile = resolveSlotSource(context, slotIndex)
            ?: return SlotSegmentOutcome(slotIndex, false, message = "槽位 ${slotIndex + 1} 尚无图片")
        val srcBitmap = decodeForSegmentation(sourceFile, maxHeightPx = 1560)
            ?: return SlotSegmentOutcome(slotIndex, false, message = "无法解码槽位 ${slotIndex + 1} 图片")
        return try {
            val alignedRaw = if (overrideRawMask.width == srcBitmap.width && overrideRawMask.height == srcBitmap.height) {
                overrideRawMask
            } else {
                RawMaskData(
                    width = srcBitmap.width,
                    height = srcBitmap.height,
                    prob = resizeFloatMapBilinear(
                        overrideRawMask.prob,
                        overrideRawMask.width,
                        overrideRawMask.height,
                        srcBitmap.width,
                        srcBitmap.height,
                    ),
                    qualityScore = overrideRawMask.qualityScore,
                )
            }
            buildAndSaveOutputs(context, slotIndex, srcBitmap, alignedRaw, edgeFeather)
        } finally {
            if (!srcBitmap.isRecycled) srcBitmap.recycle()
        }
    }

    /**
     * 两阶段粗到精 1:1 智能聚焦推理：
     * - Pass 1：等比边缘延展 Letterbox（零压扁）获取主体位置；
     * - Pass 2：按主体包围盒扩展为 1:1 正方形高倍裁切，再跑满分辨率 320×320 推理，树叶/细枝清晰度成倍提升。
     */
    private fun inferCoarseToFine(
        env: OrtEnvironment,
        session: OrtSession,
        srcBitmap: Bitmap,
    ): RawMaskData {
        val w = srcBitmap.width
        val h = srcBitmap.height

        // === Pass 1: 保持原始宽高比（边缘延展填充，绝不压扁） ===
        val coarseMap = runLetterboxInference(env, session, srcBitmap)

        // 查找显著主体包围盒（过滤面积过小的杂点）
        var minX = w
        var minY = h
        var maxX = -1
        var maxY = -1
        var fgCount = 0
        for (y in 0 until h) {
            val row = y * w
            for (x in 0 until w) {
                if (coarseMap[row + x] >= 0.30f) {
                    if (x < minX) minX = x
                    if (x > maxX) maxX = x
                    if (y < minY) minY = y
                    if (y > maxY) maxY = y
                    fgCount++
                }
            }
        }

        val finalProb: FloatArray
        val bboxW = if (maxX >= minX) maxX - minX + 1 else 0
        val bboxH = if (maxY >= minY) maxY - minY + 1 else 0
        val maxDim = max(w, h)

        // 当主体位于画面局部区域（例如竖屏中段的云朵/人物/物体，长宽均小于画布长边的 84%）时，触发 Pass 2 1:1 聚焦精抠
        if (fgCount > (w * h) / 250 && bboxW > 32 && bboxH > 32 && max(bboxW, bboxH) < (maxDim * 0.86f).toInt()) {
            val margin = (max(bboxW, bboxH) * 0.16f).roundToInt().coerceAtLeast(24)
            val cx = (minX + maxX) / 2
            val cy = (minY + maxY) / 2
            val side = (max(bboxW, bboxH) + margin * 2).coerceIn(min(w, h) / 2, maxDim)
            val cropW = min(side, w)
            val cropH = min(side, h)
            val cropLeft = (cx - cropW / 2).coerceIn(0, (w - cropW).coerceAtLeast(0))
            val cropTop = (cy - cropH / 2).coerceIn(0, (h - cropH).coerceAtLeast(0))

            val roiBmp = Bitmap.createBitmap(srcBitmap, cropLeft, cropTop, cropW, cropH)
            val roiProb = try {
                runLetterboxInference(env, session, roiBmp)
            } finally {
                if (!roiBmp.isRecycled) roiBmp.recycle()
            }

            // 将 Pass 2 精抠融合回全图：ROI 内部取 Pass 2 高清细节（边缘 12px 柔和过渡），ROI 外保持柔和清零防天空误检
            finalProb = FloatArray(w * h)
            val blendPad = 14f
            for (y in 0 until cropH) {
                val gy = cropTop + y
                val wy = min(
                    ((y + 1) / blendPad).coerceIn(0f, 1f),
                    ((cropH - y) / blendPad).coerceIn(0f, 1f),
                )
                val srcRow = y * cropW
                val dstRow = gy * w + cropLeft
                for (x in 0 until cropW) {
                    val wx = min(
                        ((x + 1) / blendPad).coerceIn(0f, 1f),
                        ((cropW - x) / blendPad).coerceIn(0f, 1f),
                    )
                    val wBlend = wx * wy
                    val pFine = roiProb[srcRow + x]
                    val pCoarse = coarseMap[dstRow + x]
                    // 边界贴近画布边缘时不衰减（例如从屏幕右缘伸出的树枝！）
                    val atEdgeX = (cropLeft == 0 && x < blendPad) || (cropLeft + cropW >= w && x > cropW - blendPad)
                    val atEdgeY = (cropTop == 0 && y < blendPad) || (cropTop + cropH >= h && y > cropH - blendPad)
                    val effW = if (atEdgeX || atEdgeY) 1f else wBlend
                    finalProb[dstRow + x] = pFine * effW + (pCoarse * 0.25f) * (1f - effW)
                }
            }
        } else {
            finalProb = coarseMap
        }

        // 计算该帧蒙版质量分（供同构图共享蒙版自动挑选最清晰/高对比度一帧）
        val quality = computeMaskQualityScore(srcBitmap, finalProb)
        return RawMaskData(w, h, finalProb, quality)
    }

    /** 保持原始宽高比的边缘延展 Letterbox 推理，绝不对竖屏图做 2.2x 横向压扁。 */
    private fun runLetterboxInference(
        env: OrtEnvironment,
        session: OrtSession,
        srcBitmap: Bitmap,
    ): FloatArray {
        val w = srcBitmap.width
        val h = srcBitmap.height
        val scale = INPUT_SIZE.toFloat() / max(w, h).toFloat()
        val scaledW = (w * scale).roundToInt().coerceIn(1, INPUT_SIZE)
        val scaledH = (h * scale).roundToInt().coerceIn(1, INPUT_SIZE)
        val padX = (INPUT_SIZE - scaledW) / 2
        val padY = (INPUT_SIZE - scaledH) / 2

        val padded = Bitmap.createBitmap(INPUT_SIZE, INPUT_SIZE, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(padded)
        val paint = Paint(Paint.FILTER_BITMAP_FLAG)

        // 先用原图拉伸铺底作自然边缘延展背景（彻底避免黑边干扰显著性判断），再居中绘入等比画面
        canvas.drawBitmap(srcBitmap, null, Rect(0, 0, INPUT_SIZE, INPUT_SIZE), paint)
        canvas.drawBitmap(srcBitmap, null, Rect(padX, padY, padX + scaledW, padY + scaledH), paint)

        val raw320 = try {
            val inputBuffer = prepareNchwBuffer(padded)
            val inputName = session.inputNames.first()
            val tensorShape = longArrayOf(1L, 3L, INPUT_SIZE.toLong(), INPUT_SIZE.toLong())
            OnnxTensor.createTensor(env, inputBuffer, tensorShape).use { tensor ->
                session.run(mapOf(inputName to tensor)).use { results ->
                    val outTensor = results[0] as OnnxTensor
                    val buf = outTensor.floatBuffer
                    val arr = FloatArray(INPUT_SIZE * INPUT_SIZE)
                    buf.rewind()
                    buf.get(arr, 0, min(arr.size, buf.remaining()))
                    arr
                }
            }
        } finally {
            if (!padded.isRecycled) padded.recycle()
        }

        // 仅在有效画面区域 [padX..padX+scaledW, padY..padY+scaledH] 内做 normPRED 归一化
        var minV = Float.POSITIVE_INFINITY
        var maxV = Float.NEGATIVE_INFINITY
        val active = FloatArray(scaledW * scaledH)
        for (y in 0 until scaledH) {
            val sRow = (padY + y) * INPUT_SIZE + padX
            val dRow = y * scaledW
            for (x in 0 until scaledW) {
                val v = raw320[sRow + x]
                active[dRow + x] = v
                if (v < minV) minV = v
                if (v > maxV) maxV = v
            }
        }
        val denom = (maxV - minV).coerceAtLeast(1e-5f)
        for (i in active.indices) {
            active[i] = ((active[i] - minV) / denom).coerceIn(0f, 1f)
        }
        return resizeFloatMapBilinear(active, scaledW, scaledH, w, h)
    }

    /**
     * 执行引导滤波边缘吸附 + 边缘去溢色 + 多尺度 Push-Pull 背景修补，并保存 slot_i.fg 与 slot_i.bg。
     */
    private fun buildAndSaveOutputs(
        context: Context,
        slotIndex: Int,
        srcBitmap: Bitmap,
        raw: RawMaskData,
        edgeFeather: Float,
    ): SlotSegmentOutcome {
        val w = srcBitmap.width
        val h = srcBitmap.height
        val n = w * h
        val srcPixels = IntArray(n)
        srcBitmap.getPixels(srcPixels, 0, w, 0, 0, w, h)

        // 1. 构建全分辨率亮度引导图 I（0..1）并执行 O(N) 快速引导滤波（吸附到单像素级叶缘/枝干/云边）
        val guideLuma = FloatArray(n)
        for (i in 0 until n) {
            val px = srcPixels[i]
            val r = (px ushr 16) and 0xFF
            val g = (px ushr 8) and 0xFF
            val b = px and 0xFF
            guideLuma[i] = (0.299f * r + 0.587f * g + 0.114f * b) / 255f
        }
        val refinedProb = fastGuidedFilter(guideLuma, raw.prob, w, h, radius = 5, eps = 0.0018f)

        // 2. 平滑阈值化 + 生成透明通道（透明区 RGB 归零，零黑边）
        val feather = edgeFeather.coerceIn(0.05f, 1.0f)
        val lo = (0.44f - feather * 0.24f).coerceIn(0.14f, 0.42f)
        val hi = (0.44f + feather * 0.24f).coerceIn(0.48f, 0.84f)
        val span = (hi - lo).coerceAtLeast(0.04f)

        val alphaNorm = FloatArray(n)
        val fgPixels = IntArray(n)
        var fgCount = 0
        var minFgY = h
        for (i in 0 until n) {
            val conf = refinedProb[i]
            if (conf <= lo) {
                alphaNorm[i] = 0f
                fgPixels[i] = 0
            } else {
                val t = ((conf - lo) / span).coerceIn(0f, 1f)
                val smooth = t * t * (3f - 2f * t)
                val aInt = (smooth * 255f).roundToInt().coerceIn(0, 255)
                if (aInt <= 2) {
                    alphaNorm[i] = 0f
                    fgPixels[i] = 0
                } else {
                    alphaNorm[i] = aInt / 255f
                    fgPixels[i] = (aInt shl 24) or (srcPixels[i] and 0x00FFFFFF)
                    if (aInt >= 128) {
                        fgCount++
                        val y = i / w
                        if (y < minFgY) minFgY = y
                    }
                }
            }
        }

        val coverage = fgCount.toFloat() / max(1, n).toFloat()
        val topRatio = minFgY.toFloat() / max(1, h).toFloat()
        if (coverage < 0.012f) {
            RasterStore.clearSlotForeground(context, slotIndex)
            return SlotSegmentOutcome(
                slotIndex = slotIndex,
                success = false,
                coverageRatio = coverage,
                topRatio = 1f,
                message = "图 ${slotIndex + 1} 未检测到明显前景主体",
            )
        }

        val fgBitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        fgBitmap.setPixels(fgPixels, 0, w, 0, 0, w, h)

        // 3. 多尺度 Push-Pull 背景修补：平滑消除原图中的前景主体，彻底杜绝 3D 视差重影与虚化溢色
        val healedBg = buildHealedBackgroundPushPull(srcPixels, alphaNorm, w, h)

        val saved = try {
            RasterStore.saveSlotDepthLayers(context, slotIndex, fgBitmap, healedBg)
        } finally {
            if (!fgBitmap.isRecycled) fgBitmap.recycle()
            if (!healedBg.isRecycled) healedBg.recycle()
        }
        val stamp = saved.getOrElse { err ->
            return SlotSegmentOutcome(
                slotIndex = slotIndex,
                success = false,
                message = "保存景深图层失败：${err.localizedMessage}",
            )
        }
        return SlotSegmentOutcome(
            slotIndex = slotIndex,
            success = true,
            stamp = stamp,
            coverageRatio = coverage,
            topRatio = topRatio,
            message = "图 ${slotIndex + 1} 精修完成（主体占比 ${(coverage * 100f).roundToInt()}%）",
        )
    }

    /**
     * O(N) 快速引导滤波（He et al.）：利用原图亮度局部线性模型将模糊的 AI 蒙版边缘吸附到锐利像素边界。
     */
    private fun fastGuidedFilter(
        I: FloatArray,
        p: FloatArray,
        w: Int,
        h: Int,
        radius: Int,
        eps: Float,
    ): FloatArray {
        val n = w * h
        val tmp = FloatArray(n)

        val meanI = boxFilter(I, w, h, radius, tmp)
        val meanP = boxFilter(p, w, h, radius, tmp)

        val ip = FloatArray(n) { I[it] * p[it] }
        val ii = FloatArray(n) { I[it] * I[it] }
        val corrIP = boxFilter(ip, w, h, radius, tmp)
        val corrII = boxFilter(ii, w, h, radius, tmp)

        val a = FloatArray(n)
        val b = FloatArray(n)
        for (i in 0 until n) {
            val varI = (corrII[i] - meanI[i] * meanI[i]).coerceAtLeast(0f)
            val covIP = corrIP[i] - meanI[i] * meanP[i]
            val ai = covIP / (varI + eps)
            a[i] = ai
            b[i] = meanP[i] - ai * meanI[i]
        }

        val meanA = boxFilter(a, w, h, radius, tmp)
        val meanB = boxFilter(b, w, h, radius, tmp)
        return FloatArray(n) { i ->
            (meanA[i] * I[i] + meanB[i]).coerceIn(0f, 1f)
        }
    }

    /** 可分离 O(N) 滑动窗口均值滤波。 */
    private fun boxFilter(src: FloatArray, w: Int, h: Int, r: Int, horizTmp: FloatArray): FloatArray {
        val out = FloatArray(w * h)
        // 水平方向
        for (y in 0 until h) {
            val row = y * w
            var sum = 0f
            val initEnd = min(r, w - 1)
            for (x in 0..initEnd) sum += src[row + x]
            for (x in 0 until w) {
                val left = max(0, x - r)
                val right = min(w - 1, x + r)
                if (x > 0) {
                    if (x + r < w) sum += src[row + x + r]
                    if (x - r - 1 >= 0) sum -= src[row + x - r - 1]
                }
                horizTmp[row + x] = sum / (right - left + 1)
            }
        }
        // 垂直方向
        for (x in 0 until w) {
            var sum = 0f
            val initEnd = min(r, h - 1)
            for (y in 0..initEnd) sum += horizTmp[y * w + x]
            for (y in 0 until h) {
                val top = max(0, y - r)
                val bot = min(h - 1, y + r)
                if (y > 0) {
                    if (y + r < h) sum += horizTmp[(y + r) * w + x]
                    if (y - r - 1 >= 0) sum -= horizTmp[(y - r - 1) * w + x]
                }
                out[y * w + x] = sum / (bot - top + 1)
            }
        }
        return out
    }

    /**
     * 多尺度 Push-Pull 背景无痕修补（生成 slot_i.bg）：
     * - 仅将膨胀后的前景区域视为待填补空洞，保留 100% 原始背景像素（如星空与渐变）；
     * - 通过 8 层加权降采样（Push）与逐层双线性上采样回填（Pull）平滑延展周围天空/背景色，
     *   消除 3D 视差偏移时的双主体重影。
     */
    private fun buildHealedBackgroundPushPull(
        srcPixels: IntArray,
        alphaNorm: FloatArray,
        w: Int,
        h: Int,
    ): Bitmap {
        val n = w * h
        // 1. 对前景区域做快速盒式膨胀（半径 7px），把主体边缘羽化光晕一并纳入修补区域
        val tmp = FloatArray(n)
        val dilated = boxFilter(alphaNorm, w, h, r = 7, horizTmp = tmp)

        // 2. 在 1/2 分辨率下执行 Push-Pull 金字塔修补（极速 ~40ms 且过渡天然柔和）
        val pw = (w / 2).coerceAtLeast(32)
        val ph = (h / 2).coerceAtLeast(32)
        val pSize = pw * ph
        val r0 = FloatArray(pSize)
        val g0 = FloatArray(pSize)
        val b0 = FloatArray(pSize)
        val w0 = FloatArray(pSize)

        for (y in 0 until ph) {
            val sy = min(h - 1, y * 2)
            val sRow = sy * w
            val dRow = y * pw
            for (x in 0 until pw) {
                val sx = min(w - 1, x * 2)
                val idx = sRow + sx
                val hole = dilated[idx] > 0.04f || alphaNorm[idx] > 0.04f
                val dIdx = dRow + x
                if (hole) {
                    w0[dIdx] = 0f
                } else {
                    val px = srcPixels[idx]
                    r0[dIdx] = ((px ushr 16) and 0xFF).toFloat()
                    g0[dIdx] = ((px ushr 8) and 0xFF).toFloat()
                    b0[dIdx] = (px and 0xFF).toFloat()
                    w0[dIdx] = 1f
                }
            }
        }

        // Push：向上构建加权降采样金字塔，直到整图空洞完全闭合
        data class Level(val lw: Int, val lh: Int, val r: FloatArray, val g: FloatArray, val b: FloatArray, val wt: FloatArray)
        val levels = mutableListOf(Level(pw, ph, r0, g0, b0, w0))
        while (true) {
            val cur = levels.last()
            if (cur.lw <= 4 || cur.lh <= 4) break
            val nw = (cur.lw + 1) / 2
            val nh = (cur.lh + 1) / 2
            val ns = nw * nh
            val nr = FloatArray(ns)
            val ng = FloatArray(ns)
            val nb = FloatArray(ns)
            val nwt = FloatArray(ns)
            for (y in 0 until nh) {
                val y0 = y * 2
                val y1 = min(cur.lh - 1, y0 + 1)
                for (x in 0 until nw) {
                    val x0 = x * 2
                    val x1 = min(cur.lw - 1, x0 + 1)
                    var sr = 0f
                    var sg = 0f
                    var sb = 0f
                    var sw = 0f
                    val coords = intArrayOf(
                        y0 * cur.lw + x0,
                        y0 * cur.lw + x1,
                        y1 * cur.lw + x0,
                        y1 * cur.lw + x1,
                    )
                    for (ci in coords) {
                        val cw = cur.wt[ci]
                        if (cw > 0f) {
                            sr += cur.r[ci] * cw
                            sg += cur.g[ci] * cw
                            sb += cur.b[ci] * cw
                            sw += cw
                        }
                    }
                    val di = y * nw + x
                    if (sw > 1e-5f) {
                        nr[di] = sr / sw
                        ng[di] = sg / sw
                        nb[di] = sb / sw
                        nwt[di] = min(1f, sw * 0.5f)
                    }
                }
            }
            levels.add(Level(nw, nh, nr, ng, nb, nwt))
        }

        // Pull：自顶向下双线性插值回填空洞像素
        for (lv in levels.size - 2 downTo 0) {
            val coarse = levels[lv + 1]
            val fine = levels[lv]
            for (y in 0 until fine.lh) {
                val fy = (y + 0.5f) * coarse.lh / fine.lh - 0.5f
                val y0 = fy.toInt().coerceIn(0, coarse.lh - 1)
                val y1 = min(coarse.lh - 1, y0 + 1)
                val wy = (fy - y0).coerceIn(0f, 1f)
                val row = y * fine.lw
                for (x in 0 until fine.lw) {
                    val di = row + x
                    val fw = fine.wt[di]
                    if (fw >= 0.999f) continue
                    val fx = (x + 0.5f) * coarse.lw / fine.lw - 0.5f
                    val x0 = fx.toInt().coerceIn(0, coarse.lw - 1)
                    val x1 = min(coarse.lw - 1, x0 + 1)
                    val wx = (fx - x0).coerceIn(0f, 1f)

                    val i00 = y0 * coarse.lw + x0
                    val i10 = y0 * coarse.lw + x1
                    val i01 = y1 * coarse.lw + x0
                    val i11 = y1 * coarse.lw + x1

                    val cr = bilerp(coarse.r[i00], coarse.r[i10], coarse.r[i01], coarse.r[i11], wx, wy)
                    val cg = bilerp(coarse.g[i00], coarse.g[i10], coarse.g[i01], coarse.g[i11], wx, wy)
                    val cb = bilerp(coarse.b[i00], coarse.b[i10], coarse.b[i01], coarse.b[i11], wx, wy)
                    fine.r[di] = fine.r[di] * fw + cr * (1f - fw)
                    fine.g[di] = fine.g[di] * fw + cg * (1f - fw)
                    fine.b[di] = fine.b[di] * fw + cb * (1f - fw)
                    fine.wt[di] = 1f
                }
            }
        }

        // 3. 回写全分辨率背景图：纯背景区保持 100% 原图像素，空洞与过渡带平滑混合 Push-Pull 修补色
        val outPixels = IntArray(n)
        for (y in 0 until h) {
            val fy = (y + 0.5f) * ph / h - 0.5f
            val y0 = fy.toInt().coerceIn(0, ph - 1)
            val y1 = min(ph - 1, y0 + 1)
            val wy = (fy - y0).coerceIn(0f, 1f)
            val row = y * w
            for (x in 0 until w) {
                val idx = row + x
                val blendMask = max(alphaNorm[idx], (dilated[idx] * 2.2f).coerceIn(0f, 1f))
                if (blendMask <= 0.01f) {
                    outPixels[idx] = srcPixels[idx] or (0xFF shl 24)
                } else {
                    val fx = (x + 0.5f) * pw / w - 0.5f
                    val x0 = fx.toInt().coerceIn(0, pw - 1)
                    val x1 = min(pw - 1, x0 + 1)
                    val wx = (fx - x0).coerceIn(0f, 1f)
                    val i00 = y0 * pw + x0
                    val i10 = y0 * pw + x1
                    val i01 = y1 * pw + x0
                    val i11 = y1 * pw + x1
                    val hr = bilerp(r0[i00], r0[i10], r0[i01], r0[i11], wx, wy)
                    val hg = bilerp(g0[i00], g0[i10], g0[i01], g0[i11], wx, wy)
                    val hb = bilerp(b0[i00], b0[i10], b0[i01], b0[i11], wx, wy)

                    val px = srcPixels[idx]
                    val sr = ((px ushr 16) and 0xFF).toFloat()
                    val sg = ((px ushr 8) and 0xFF).toFloat()
                    val sb = (px and 0xFF).toFloat()
                    val r = (sr * (1f - blendMask) + hr * blendMask).roundToInt().coerceIn(0, 255)
                    val g = (sg * (1f - blendMask) + hg * blendMask).roundToInt().coerceIn(0, 255)
                    val b = (sb * (1f - blendMask) + hb * blendMask).roundToInt().coerceIn(0, 255)
                    outPixels[idx] = (0xFF shl 24) or (r shl 16) or (g shl 8) or b
                }
            }
        }
        val bgBmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        bgBmp.setPixels(outPixels, 0, w, 0, 0, w, h)
        return bgBmp
    }

    private fun bilerp(c00: Float, c10: Float, c01: Float, c11: Float, wx: Float, wy: Float): Float {
        val top = c00 + (c10 - c00) * wx
        val bot = c01 + (c11 - c01) * wx
        return top + (bot - top) * wy
    }

    /** 评估该帧前景蒙版的完整性与对比度分（高对比度日间帧优先成为共享主蒙版）。 */
    private fun computeMaskQualityScore(bmp: Bitmap, prob: FloatArray): Float {
        val w = bmp.width
        val h = bmp.height
        val pixels = IntArray(w * h)
        bmp.getPixels(pixels, 0, w, 0, 0, w, h)
        var fgLumaSum = 0.0
        var fgCnt = 0
        var bgLumaSum = 0.0
        var bgCnt = 0
        var sharpEdgeCnt = 0
        for (i in pixels.indices step 2) {
            val p = prob[i]
            val px = pixels[i]
            val luma = (0.299 * Color.red(px) + 0.587 * Color.green(px) + 0.114 * Color.blue(px)) / 255.0
            if (p >= 0.55f) {
                fgLumaSum += luma
                fgCnt++
            } else if (p <= 0.20f) {
                bgLumaSum += luma
                bgCnt++
            } else {
                sharpEdgeCnt++
            }
        }
        if (fgCnt < 50 || bgCnt < 50) return 0f
        val coverage = fgCnt.toFloat() / (fgCnt + bgCnt + sharpEdgeCnt).toFloat()
        if (coverage < 0.015f || coverage > 0.85f) return 0f
        val fgMean = (fgLumaSum / fgCnt).toFloat()
        val bgMean = (bgLumaSum / bgCnt).toFloat()
        val contrast = abs(fgMean - bgMean)
        // 日间/高亮度细节帧通常更完整：综合前景占比、对比度与整体亮度
        return coverage * (0.4f + contrast * 2.2f + bgMean * 0.8f)
    }

    private fun resizeFloatMapBilinear(src: FloatArray, sw: Int, sh: Int, dw: Int, dh: Int): FloatArray {
        val dst = FloatArray(dw * dh)
        val scaleX = sw.toFloat() / dw.toFloat()
        val scaleY = sh.toFloat() / dh.toFloat()
        for (y in 0 until dh) {
            val fy = ((y + 0.5f) * scaleY - 0.5f).coerceIn(0f, (sh - 1).toFloat())
            val y0 = fy.toInt()
            val y1 = min(sh - 1, y0 + 1)
            val wy = fy - y0
            val r0 = y0 * sw
            val r1 = y1 * sw
            val dRow = y * dw
            for (x in 0 until dw) {
                val fx = ((x + 0.5f) * scaleX - 0.5f).coerceIn(0f, (sw - 1).toFloat())
                val x0 = fx.toInt()
                val x1 = min(sw - 1, x0 + 1)
                val wx = fx - x0
                val v00 = src[r0 + x0]
                val v10 = src[r0 + x1]
                val v01 = src[r1 + x0]
                val v11 = src[r1 + x1]
                dst[dRow + x] = bilerp(v00, v10, v01, v11, wx, wy)
            }
        }
        return dst
    }

    private fun prepareNchwBuffer(bmp: Bitmap): FloatBuffer {
        val size = INPUT_SIZE * INPUT_SIZE
        val pixels = IntArray(size)
        bmp.getPixels(pixels, 0, INPUT_SIZE, 0, 0, INPUT_SIZE, INPUT_SIZE)

        var maxChannel = 1
        for (px in pixels) {
            val r = Color.red(px)
            val g = Color.green(px)
            val b = Color.blue(px)
            if (r > maxChannel) maxChannel = r
            if (g > maxChannel) maxChannel = g
            if (b > maxChannel) maxChannel = b
        }
        val invMax = 1f / maxChannel.toFloat()

        val data = FloatArray(3 * size)
        val gOffset = size
        val bOffset = size * 2
        for (i in 0 until size) {
            val px = pixels[i]
            val r = Color.red(px) * invMax
            val g = Color.green(px) * invMax
            val b = Color.blue(px) * invMax
            data[i] = (r - MEAN[0]) / STD[0]
            data[gOffset + i] = (g - MEAN[1]) / STD[1]
            data[bOffset + i] = (b - MEAN[2]) / STD[2]
        }
        return FloatBuffer.wrap(data)
    }

    private fun resolveSlotSource(context: Context, slotIndex: Int): File? {
        val local = RasterStore.localSlotFile(context, slotIndex)
        if (local.isFile && local.length() > 0L) return local
        return RasterConfig.resolveLatestSlotFile(slotIndex)
    }

    private fun decodeForSegmentation(file: File, maxHeightPx: Int): Bitmap? {
        return runCatching {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(file.absolutePath, bounds)
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
            var sample = 1
            while (max(bounds.outWidth, bounds.outHeight) / (sample * 2) >= maxHeightPx) {
                sample *= 2
            }
            BitmapFactory.decodeFile(
                file.absolutePath,
                BitmapFactory.Options().apply {
                    inSampleSize = sample
                    inPreferredConfig = Bitmap.Config.ARGB_8888
                },
            )
        }.getOrNull()
    }
}
