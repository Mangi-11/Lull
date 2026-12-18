package io.github.mangi.lull.hook.share

import android.content.Context
import android.content.res.Configuration
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.RectF
import android.graphics.drawable.Drawable

/** 与 X 分享面板原生圆形单色图标风格一致的「分享图片」Drawable。 */
internal class ShareSheetIconDrawable(context: Context?) : Drawable() {
    private val darkMode: Boolean = run {
        val uiMode = context?.resources?.configuration?.uiMode ?: 0
        (uiMode and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES
    }

    private val backgroundPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = if (darkMode) Color.parseColor("#EFF3F4") else Color.parseColor("#0F1419")
    }

    private val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
        color = if (darkMode) Color.parseColor("#0F1419") else Color.parseColor("#FFFFFF")
    }

    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = strokePaint.color
    }

    override fun draw(canvas: Canvas) {
        val b = bounds
        val w = b.width().toFloat()
        val h = b.height().toFloat()
        if (w <= 0f || h <= 0f) return

        val cx = b.exactCenterX()
        val cy = b.exactCenterY()
        val radius = minOf(w, h) / 2f
        canvas.drawCircle(cx, cy, radius, backgroundPaint)

        val iconSize = radius * 0.88f
        val left = cx - iconSize / 2f
        val top = cy - iconSize / 2f
        val rect = RectF(left, top, left + iconSize, top + iconSize)

        strokePaint.strokeWidth = iconSize * 0.095f
        val corner = iconSize * 0.18f
        canvas.drawRoundRect(rect, corner, corner, strokePaint)

        // 左上角太阳圆点
        canvas.drawCircle(
            left + iconSize * 0.32f,
            top + iconSize * 0.34f,
            iconSize * 0.08f,
            fillPaint,
        )

        // 山形折线
        val mountain = Path().apply {
            moveTo(left + iconSize * 0.14f, top + iconSize * 0.78f)
            lineTo(left + iconSize * 0.42f, top + iconSize * 0.50f)
            lineTo(left + iconSize * 0.60f, top + iconSize * 0.67f)
            lineTo(left + iconSize * 0.74f, top + iconSize * 0.53f)
            lineTo(left + iconSize * 0.88f, top + iconSize * 0.72f)
        }
        canvas.drawPath(mountain, strokePaint)
    }

    override fun setAlpha(alpha: Int) {
        backgroundPaint.alpha = alpha
        strokePaint.alpha = alpha
        fillPaint.alpha = alpha
    }

    override fun setColorFilter(colorFilter: ColorFilter?) {
        backgroundPaint.colorFilter = colorFilter
        strokePaint.colorFilter = colorFilter
        fillPaint.colorFilter = colorFilter
    }

    @Deprecated("Deprecated in Java")
    override fun getOpacity(): Int = PixelFormat.TRANSLUCENT

    override fun getIntrinsicWidth(): Int = 144
    override fun getIntrinsicHeight(): Int = 144
}
