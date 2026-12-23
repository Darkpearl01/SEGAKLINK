package dev.caraalink.video

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.util.TypedValue
import android.widget.TextView
import dev.caraalink.R

/** CarLink UI design tokens. Sizes are pixels on the 1280x720 reference screen, scaled to the car. */
class CarUi(val context: Context) {
    val primary = 0xFFFFB693.toInt()
    val accent = 0xFFFF8A4C.toInt()
    val onAccent = 0xFF351000.toInt()
    val tertiary = 0xFF46D8F2.toInt()
    val surface = 0xFF150C08.toInt()
    val card = 0xFF231915.toInt()
    val high = 0xFF332822.toInt()
    val highest = 0xFF3E322D.toInt()
    val onSurface = 0xFFF2DED6.toInt()
    val variant = 0xFFDDC1B5.toInt()
    val outline = 0xFF564239.toInt()
    val error = 0xFFFFB4AB.toInt()

    private val scale = context.resources.displayMetrics.let { minOf(it.widthPixels / 1280f, it.heightPixels / 720f) }

    fun px(value: Int) = (value * scale).toInt()

    /** A variable font file plus the weight to draw it at. */
    class Face(val font: Int, val weight: Int)

    val display = Face(R.font.wix_display, 400)
    val headline = Face(R.font.wix_display, 600)
    val body = Face(R.font.instrument_sans, 400)
    val strong = Face(R.font.instrument_sans, 600)
    val mono = Face(R.font.spline_mono, 500)

    fun style(view: TextView, face: Face) {
        view.typeface = context.resources.getFont(face.font)
        view.fontVariationSettings = "'wght' ${face.weight}"
    }

    fun text(value: String, size: Int, color: Int, face: Face) = TextView(context).apply {
        text = value
        // Small text keeps a readable minimum on low-resolution screens.
        setTextSize(TypedValue.COMPLEX_UNIT_PX, size * maxOf(scale, 0.8f))
        setTextColor(color)
        style(this, face)
        includeFontPadding = false
    }

    fun shape(fill: Int, radius: Int, stroke: Boolean = false) = GradientDrawable().apply {
        setColor(fill)
        cornerRadius = px(radius).toFloat()
        if (stroke) setStroke(maxOf(px(1), 1), outline)
    }

    fun ripple(fill: Int, radius: Int, stroke: Boolean = false) =
        RippleDrawable(ColorStateList.valueOf(0x33FFFFFF), shape(fill, radius, stroke), null)
}
