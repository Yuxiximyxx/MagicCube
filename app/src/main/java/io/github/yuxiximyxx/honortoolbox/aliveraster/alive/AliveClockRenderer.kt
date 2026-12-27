package io.github.yuxiximyxx.honortoolbox.aliveraster.alive

import io.github.yuxiximyxx.honortoolbox.aliveraster.RasterConfig
import io.github.yuxiximyxx.honortoolbox.aliveraster.RasterStore

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.RectF
import android.graphics.Typeface
import android.icu.util.ChineseCalendar
import java.util.Calendar
import java.util.Locale

/**
 * 纯 Canvas 原创 MIT 自绘 Alive 魅族风时钟渲染器（零外部专有字体/素材）：
 *
 * - 支持 3 套经典极简排版：
 *   0 = 双行堆叠（Stacked：HH / MM 垂直大字堆叠）
 *   1 = 纵向拉伸（Tall：修长艺术排版）
 *   2 = 极简单行（Minimal：干净宽距 HH:MM）
 * - 自动格式化公历日期、星期、标准 ICU 农历与极简电量胶囊；
 * - 仅在每分钟跳变 / 电量变化 / 配置变化时重绘一次离屏 ARGB 位图并上传为 GL 纹理，
 *   由 AliveGlRenderer 在同一 120Hz Pass 内与息屏光圈同步缩放、淡入淡出（0% 常驻 CPU 消耗）。
 */
object AliveClockRenderer {

    private val LUNAR_MONTHS = arrayOf(
        "正月", "二月", "三月", "四月", "五月", "六月",
        "七月", "八月", "九月", "十月", "冬月", "腊月",
    )
    private val LUNAR_DAYS = arrayOf(
        "初一", "初二", "初三", "初四", "初五", "初六", "初七", "初八", "初九", "初十",
        "十一", "十二", "十三", "十四", "十五", "十六", "十七", "十八", "十九", "二十",
        "廿一", "廿二", "廿三", "廿四", "廿五", "廿六", "廿七", "廿八", "廿九", "三十",
    )
    private val WEEKDAYS = arrayOf("", "周日", "周一", "周二", "周三", "周四", "周五", "周六")

    fun renderClockBitmap(
        widthPx: Int,
        heightPx: Int,
        config: RasterConfig.Config,
        batteryPct: Int,
        isCharging: Boolean,
        nowMillis: Long = System.currentTimeMillis(),
    ): Bitmap {
        val w = widthPx.coerceIn(480, 1280)
        val h = heightPx.coerceIn(360, 1100)
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        canvas.drawColor(Color.TRANSPARENT, PorterDuff.Mode.CLEAR)
        drawClockOnCanvas(canvas, w.toFloat(), h.toFloat(), config, batteryPct, isCharging, nowMillis)
        return bmp
    }

    fun drawClockOnCanvas(
        canvas: Canvas,
        width: Float,
        height: Float,
        config: RasterConfig.Config,
        batteryPct: Int,
        isCharging: Boolean,
        nowMillis: Long = System.currentTimeMillis(),
    ) {
        val cal = Calendar.getInstance().apply { timeInMillis = nowMillis }
        val hh = String.format(Locale.US, "%02d", cal.get(Calendar.HOUR_OF_DAY))
        val mm = String.format(Locale.US, "%02d", cal.get(Calendar.MINUTE))
        val month = cal.get(Calendar.MONTH) + 1
        val day = cal.get(Calendar.DAY_OF_MONTH)
        val weekday = WEEKDAYS.getOrElse(cal.get(Calendar.DAY_OF_WEEK)) { "" }
        val lunar = if (config.aliveClockShowLunar) formatLunarDate(nowMillis) else ""
        val dateText = buildString {
            append("${month}月${day}日 $weekday")
            if (lunar.isNotEmpty()) append(" · $lunar")
        }

        val scale = config.aliveClockScale.coerceIn(0.75f, 1.35f)
        val weight = config.aliveClockWeight.coerceIn(300, 700)
        val baseColor = config.aliveClockColor
        val r = Color.red(baseColor)
        val g = Color.green(baseColor)
        val b = Color.blue(baseColor)

        val numTypeface = Typeface.create(Typeface.SANS_SERIF, weight, false)
        val subTypeface = Typeface.create(Typeface.SANS_SERIF, (weight - 80).coerceIn(300, 600), false)

        val numPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply {
            color = Color.argb(248, r, g, b)
            textAlign = Paint.Align.CENTER
            typeface = numTypeface
            setShadowLayer(width * 0.018f, 0f, width * 0.006f, Color.argb(115, 0, 0, 0))
        }

        val subPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply {
            color = Color.argb(220, r, g, b)
            textAlign = Paint.Align.CENTER
            typeface = subTypeface
            textSize = width * 0.036f * (0.88f + scale * 0.12f)
            letterSpacing = 0.04f
            setShadowLayer(width * 0.010f, 0f, width * 0.003f, Color.argb(105, 0, 0, 0))
        }

        val cx = width * 0.5f
        var bottomY: Float

        when (config.aliveClockStyle) {
            RasterConfig.Config.CLOCK_STACKED -> {
                // 0: 双行堆叠（经典魅族 Alive 风格）
                val digitSize = width * 0.255f * scale
                numPaint.textSize = digitSize
                numPaint.letterSpacing = -0.02f
                val fm = numPaint.fontMetrics
                val lineH = (fm.descent - fm.ascent) * 0.78f
                val topY = height * 0.10f - fm.ascent * 0.85f
                canvas.drawText(hh, cx, topY, numPaint)
                // 第二行略淡一点营造层次感
                numPaint.color = Color.argb(228, r, g, b)
                canvas.drawText(mm, cx, topY + lineH, numPaint)
                bottomY = topY + lineH + digitSize * 0.22f
            }

            RasterConfig.Config.CLOCK_TALL -> {
                // 1: 纵向修长艺术字体
                val digitSize = width * 0.235f * scale
                numPaint.textSize = digitSize
                numPaint.textScaleX = 0.72f
                numPaint.letterSpacing = 0.01f
                val fm = numPaint.fontMetrics
                val baseY = height * 0.16f - fm.ascent * 0.9f
                canvas.save()
                canvas.scale(1f, 1.18f, cx, baseY - digitSize * 0.35f)
                canvas.drawText("$hh:$mm", cx, baseY, numPaint)
                canvas.restore()
                bottomY = baseY + digitSize * 0.26f
            }

            else -> {
                // 2: 极简单行宽距排版
                val digitSize = width * 0.215f * scale
                numPaint.textSize = digitSize
                numPaint.letterSpacing = 0.03f
                val fm = numPaint.fontMetrics
                val baseY = height * 0.18f - fm.ascent * 0.9f
                canvas.drawText("$hh:$mm", cx, baseY, numPaint)
                bottomY = baseY + digitSize * 0.22f
            }
        }

        // 日期 + 农历行
        val dateY = bottomY + subPaint.textSize * 0.75f
        canvas.drawText(dateText, cx, dateY, subPaint)

        // 极简电量胶囊
        if (config.aliveClockShowBattery && batteryPct in 0..100) {
            val pillTop = dateY + subPaint.textSize * 0.55f
            val pillH = width * 0.056f
            val label = if (isCharging) "⚡ $batteryPct%" else "$batteryPct%"
            val capPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.argb(232, r, g, b)
                textSize = pillH * 0.56f
                typeface = subTypeface
                textAlign = Paint.Align.CENTER
            }
            val textW = capPaint.measureText(label)
            val iconW = pillH * 0.62f
            val padX = pillH * 0.42f
            val pillW = textW + iconW + padX * 2.4f
            val rect = RectF(cx - pillW * 0.5f, pillTop, cx + pillW * 0.5f, pillTop + pillH)

            val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.argb(66, 0, 0, 0)
                style = Paint.Style.FILL
            }
            val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.argb(85, r, g, b)
                style = Paint.Style.STROKE
                strokeWidth = (width * 0.0022f).coerceAtLeast(1.5f)
            }
            canvas.drawRoundRect(rect, pillH * 0.5f, pillH * 0.5f, bgPaint)
            canvas.drawRoundRect(rect, pillH * 0.5f, pillH * 0.5f, borderPaint)

            // 迷你电池图标
            val bx = rect.left + padX
            val by = rect.centerY() - pillH * 0.20f
            val bw = iconW * 0.85f
            val bh = pillH * 0.40f
            val batStroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.argb(215, r, g, b)
                style = Paint.Style.STROKE
                strokeWidth = (width * 0.0026f).coerceAtLeast(1.6f)
            }
            val batRect = RectF(bx, by, bx + bw, by + bh)
            canvas.drawRoundRect(batRect, bh * 0.22f, bh * 0.22f, batStroke)
            val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = when {
                    isCharging -> Color.rgb(74, 222, 128)
                    batteryPct <= 20 -> Color.rgb(248, 113, 113)
                    else -> Color.argb(230, r, g, b)
                }
                style = Paint.Style.FILL
            }
            val padIn = bh * 0.16f
            val fillW = ((bw - padIn * 2f) * (batteryPct / 100f)).coerceAtLeast(2f)
            canvas.drawRoundRect(
                RectF(bx + padIn, by + padIn, bx + padIn + fillW, by + bh - padIn),
                bh * 0.12f,
                bh * 0.12f,
                fillPaint,
            )

            val capFm = capPaint.fontMetrics
            val capY = rect.centerY() - (capFm.ascent + capFm.descent) * 0.5f
            canvas.drawText(label, rect.left + padX + iconW + textW * 0.5f + padX * 0.2f, capY, capPaint)
        }
    }

    private fun formatLunarDate(millis: Long): String = runCatching {
        val cc = ChineseCalendar()
        cc.timeInMillis = millis
        val isLeap = cc.get(ChineseCalendar.IS_LEAP_MONTH) == 1
        val m = cc.get(ChineseCalendar.MONTH).coerceIn(0, 11)
        val d = (cc.get(ChineseCalendar.DAY_OF_MONTH) - 1).coerceIn(0, 29)
        (if (isLeap) "闰" else "") + LUNAR_MONTHS[m] + LUNAR_DAYS[d]
    }.getOrDefault("")
}
