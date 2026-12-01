package eu.darken.capod.main.ui.widget

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PorterDuff
import android.graphics.PorterDuffColorFilter
import android.graphics.RectF
import androidx.annotation.ColorInt
import androidx.annotation.DrawableRes
import androidx.core.content.ContextCompat
import eu.darken.capod.R
import eu.darken.capod.pods.core.apple.ble.isKnownBattery
import kotlin.math.roundToInt

/**
 * Renders crisp Apple iOS 18-style circular battery rings onto bitmaps for Jetpack Glance widgets.
 *
 * Features:
 * - Rounded-cap progress arc starting at 12 o'clock with semantic Apple battery colors
 *   (Green >20% or charging, Amber 11..20%, Red <=10%).
 * - Automatic horizontal mirroring for the right earbud when sharing `popup_pro_earbud`.
 * - Crisp charging lightning badge or subtle in-ear dot tucked into the ring rim.
 */
internal object AppleBatteryRingRenderer {

    private const val APPLE_GREEN = 0xFF34C759.toInt()
    private const val APPLE_GREEN_LIGHT = 0xFF4ADE80.toInt()
    private const val APPLE_AMBER = 0xFFFF9500.toInt()
    private const val APPLE_RED = 0xFFFF3B30.toInt()
    private const val APPLE_BLUE = 0xFF0A84FF.toInt()

    fun isPhotoArtwork(@DrawableRes resId: Int): Boolean =
        resId == R.drawable.popup_pro_earbud ||
            resId == R.drawable.popup_pro_case ||
            resId == R.drawable.popup_pro_hero

    @ColorInt
    fun ringArcColor(
        percent: Float,
        charging: Boolean,
        @ColorInt bgColor: Int,
    ): Int {
        val known = isKnownBattery(percent)
        val pctInt = if (known) (percent * 100f).roundToInt().coerceIn(0, 100) else -1
        val darkBg = isDarkSurface(bgColor)
        return when {
            !known -> if (darkBg) 0x55FFFFFF else 0x33000000
            charging -> if (darkBg) APPLE_GREEN_LIGHT else APPLE_GREEN
            pctInt <= 10 -> APPLE_RED
            pctInt <= 20 -> APPLE_AMBER
            else -> if (darkBg) APPLE_GREEN_LIGHT else APPLE_GREEN
        }
    }

    @ColorInt
    fun ringTrackColor(@ColorInt bgColor: Int, @ColorInt textColor: Int): Int {
        val alpha = if (isDarkSurface(bgColor)) 0x38 else 0x22
        return (textColor and 0x00FFFFFF) or (alpha shl 24)
    }

    fun isDarkSurface(@ColorInt bgColor: Int): Boolean {
        val alpha = (bgColor ushr 24) and 0xFF
        if (alpha < 40) return false
        val r = ((bgColor ushr 16) and 0xFF) / 255.0
        val g = ((bgColor ushr 8) and 0xFF) / 255.0
        val b = (bgColor and 0xFF) / 255.0
        val luminance = 0.2126 * r + 0.7152 * g + 0.0722 * b
        return luminance < 0.45
    }

    fun renderRingBitmap(
        context: Context,
        @DrawableRes iconRes: Int,
        percent: Float,
        charging: Boolean,
        inEar: Boolean,
        mirrorIcon: Boolean,
        @ColorInt bgColor: Int,
        @ColorInt textColor: Int,
        @ColorInt iconColor: Int,
        sizePx: Int = 144,
    ): Bitmap {
        val bitmap = Bitmap.createBitmap(sizePx, sizePx, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        val strokeWidth = sizePx * 0.105f
        val pad = strokeWidth * 0.72f
        val arcRect = RectF(pad, pad, sizePx - pad, sizePx - pad)

        val trackPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            this.strokeWidth = strokeWidth
            color = ringTrackColor(bgColor, textColor)
        }
        canvas.drawOval(arcRect, trackPaint)

        val known = isKnownBattery(percent)
        if (known) {
            val clamped = percent.coerceIn(0f, 1f)
            val sweep = (clamped * 360f).coerceAtLeast(if (clamped > 0f) 10f else 0f)
            val arcPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.STROKE
                this.strokeWidth = strokeWidth
                strokeCap = Paint.Cap.ROUND
                color = ringArcColor(percent, charging, bgColor)
            }
            canvas.drawArc(arcRect, -90f, sweep, false, arcPaint)
        }

        // Draw centered earbud/case/phone artwork inside the ring
        val drawable = runCatching { ContextCompat.getDrawable(context, iconRes)?.mutate() }.getOrNull()
        if (drawable != null) {
            val isPhoto = isPhotoArtwork(iconRes)
            if (!isPhoto) {
                drawable.colorFilter = PorterDuffColorFilter(iconColor, PorterDuff.Mode.SRC_IN)
            }
            val iconScale = if (isPhoto) 0.56f else 0.46f
            val targetSize = (sizePx * iconScale).roundToInt()
            val intrW = drawable.intrinsicWidth.takeIf { it > 0 } ?: targetSize
            val intrH = drawable.intrinsicHeight.takeIf { it > 0 } ?: targetSize
            val scale = minOf(targetSize.toFloat() / intrW, targetSize.toFloat() / intrH)
            val drawW = (intrW * scale).roundToInt().coerceAtLeast(1)
            val drawH = (intrH * scale).roundToInt().coerceAtLeast(1)
            val left = (sizePx - drawW) / 2
            val top = (sizePx - drawH) / 2

            canvas.save()
            if (mirrorIcon) {
                canvas.scale(-1f, 1f, sizePx / 2f, sizePx / 2f)
            }
            drawable.setBounds(left, top, left + drawW, top + drawH)
            drawable.draw(canvas)
            canvas.restore()
        }

        // Draw subtle charging lightning badge or in-ear indicator at bottom-right rim
        if (charging) {
            val badgeR = sizePx * 0.145f
            val bx = sizePx - badgeR - sizePx * 0.03f
            val by = sizePx - badgeR - sizePx * 0.03f
            val badgeBg = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.FILL
                color = APPLE_GREEN
            }
            canvas.drawCircle(bx, by, badgeR, badgeBg)

            val bolt = Path().apply {
                val s = badgeR * 0.62f
                moveTo(bx + s * 0.12f, by - s)
                lineTo(bx - s * 0.55f, by + s * 0.08f)
                lineTo(bx + s * 0.02f, by + s * 0.08f)
                lineTo(bx - s * 0.14f, by + s)
                lineTo(bx + s * 0.55f, by - s * 0.08f)
                lineTo(bx - s * 0.02f, by - s * 0.08f)
                close()
            }
            val boltPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.FILL
                color = Color.WHITE
            }
            canvas.drawPath(bolt, boltPaint)
        } else if (inEar) {
            val dotR = sizePx * 0.08f
            val dx = sizePx - dotR - sizePx * 0.08f
            val dy = sizePx - dotR - sizePx * 0.08f
            val haloPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.FILL
                color = if (isDarkSurface(bgColor)) 0xFF1C1C1E.toInt() else Color.WHITE
            }
            val dotPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.FILL
                color = APPLE_BLUE
            }
            canvas.drawCircle(dx, dy, dotR * 1.35f, haloPaint)
            canvas.drawCircle(dx, dy, dotR, dotPaint)
        }

        return bitmap
    }
}
