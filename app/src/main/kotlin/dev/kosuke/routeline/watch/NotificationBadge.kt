package dev.kosuke.routeline.watch

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Typeface
import androidx.core.graphics.createBitmap
import androidx.core.graphics.withClip
import dev.kosuke.routeline.support.RouteColors

/**
 * Pure-JVM geometry and color rules for route-watch notification large-icon badges
 * (`120x120px`, route color top with high-contrast label, red/blue late/early bottom band).
 */
object NotificationBadgeSpec {
    const val SIDE_PX: Int = 120
    val LATE_RED_ARGB: Int = 0xFFE5352B.toInt()
    val EARLY_BLUE_ARGB: Int = 0xFF2F6FDB.toInt()

    fun bandColorArgb(minutes: Int): Int =
        if (minutes >= 0) LATE_RED_ARGB else EARLY_BLUE_ARGB

    fun minutesText(minutes: Int): String =
        if (minutes >= 0) "+$minutes" else "\u2212${-(minutes.toLong())}"

    fun topFillArgb(fillHex: String): Int =
        RouteColors.parseHex(fillHex)

    fun topTextArgb(fillHex: String): Int =
        RouteColors.textOn(topFillArgb(fillHex))
}

/**
 * Renders crisp `120x120px` rounded-rectangle [Bitmap] route-watch badges for
 * `NotificationCompat.Builder.setLargeIcon`.
 */
object NotificationBadgeRenderer {
    fun render(routeLabel: String, fillHex: String, minutes: Int): Bitmap {
        val side = NotificationBadgeSpec.SIDE_PX
        val bmp = createBitmap(side, side)
        val canvas = Canvas(bmp)
        val bounds = RectF(0f, 0f, side.toFloat(), side.toFloat())
        val cornerRadius = 24f

        val clipPath = Path().apply {
            addRoundRect(bounds, cornerRadius, cornerRadius, Path.Direction.CW)
        }
        val splitY = side * 0.62f
        canvas.withClip(clipPath) {
            val topPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = NotificationBadgeSpec.topFillArgb(fillHex)
                style = Paint.Style.FILL
            }
            drawRect(0f, 0f, side.toFloat(), splitY, topPaint)

            val bottomPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = NotificationBadgeSpec.bandColorArgb(minutes)
                style = Paint.Style.FILL
            }
            drawRect(0f, splitY, side.toFloat(), side.toFloat(), bottomPaint)

            val dividerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = 0xFFFFFFFF.toInt()
                style = Paint.Style.FILL
            }
            drawRect(0f, splitY - 1.5f, side.toFloat(), splitY + 1.5f, dividerPaint)

            val displayRoute = routeLabel.ifBlank { "!" }
            val routeTextSize = when {
                displayRoute.length <= 2 -> 42f
                displayRoute.length == 3 -> 34f
                else -> 26f
            }
            val topTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = NotificationBadgeSpec.topTextArgb(fillHex)
                textAlign = Paint.Align.CENTER
                typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
                textSize = routeTextSize
            }
            val topMetrics = topTextPaint.fontMetrics
            val topBaseline = splitY * 0.5f - (topMetrics.ascent + topMetrics.descent) * 0.5f
            drawText(displayRoute, side * 0.5f, topBaseline, topTextPaint)

            val delayText = NotificationBadgeSpec.minutesText(minutes)
            val bottomTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = 0xFFFFFFFF.toInt()
                textAlign = Paint.Align.CENTER
                typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
                textSize = if (delayText.length <= 3) 28f else 23f
            }
            val bottomMetrics = bottomTextPaint.fontMetrics
            val bottomCenterY = splitY + (side - splitY) * 0.5f
            val bottomBaseline = bottomCenterY - (bottomMetrics.ascent + bottomMetrics.descent) * 0.5f
            drawText(delayText, side * 0.5f, bottomBaseline, bottomTextPaint)
        }
        return bmp
    }
}
