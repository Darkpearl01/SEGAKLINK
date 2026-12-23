package dev.caraalink.video

import android.app.Presentation
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.LayerDrawable
import android.graphics.drawable.RippleDrawable
import android.os.BatteryManager
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.TextUtils
import android.util.TypedValue
import android.view.Display
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextClock
import android.widget.TextView
import dev.caraalink.R
import dev.caraalink.settings.AppSettings
import dev.caraalink.widgets.NowPlayingInfo
import java.io.File

/**
 * The screen the car shows when nothing is being mirrored: a big clock in
 * the middle and large Apple-glass squircle tiles for a 7-inch touchscreen.
 */
class CarHomePresentation(
    context: Context,
    display: Display,
    private val tiles: List<Tile>,
    private val onExit: (() -> Unit)? = null,
    private val onSwipeLeft: (() -> Unit)? = null,
) : Presentation(context, display) {

    data class Tile(val label: String, val iconRes: Int, val color: Int, val onTap: () -> Unit)

    private lateinit var statusView: TextView
    private lateinit var infoView: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val frame = FrameLayout(context).apply { setBackgroundColor(Color.parseColor("#150C08")) }
        val built = buildHomeContent(context, tiles, onSwipeLeft)
        statusView = built.statusView
        infoView = built.infoView
        frame.addView(
            built.root,
            FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        )

        if (onExit != null) {
            fun dp(v: Int) = TypedValue.applyDimension(
                TypedValue.COMPLEX_UNIT_DIP, v.toFloat(), context.resources.displayMetrics
            ).toInt()

            frame.addView(
                TextView(context).apply {
                    text = "‹"
                    gravity = Gravity.CENTER
                    setTextColor(if (AppSettings.darkMode(context)) Color.WHITE else Color.parseColor("#2B2D42"))
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 30f)
                    typeface = Typeface.DEFAULT_BOLD
                    background = GradientDrawable().apply {
                        shape = GradientDrawable.OVAL
                        setColor(Color.argb(170, 255, 255, 255))
                    }
                    isClickable = true
                    setOnClickListener { onExit.invoke() }
                },
                FrameLayout.LayoutParams(dp(52), dp(52), Gravity.TOP or Gravity.CENTER_HORIZONTAL).apply {
                    setMargins(dp(12), dp(12), 0, 0)
                },
            )
        }

        // Keep frames flowing for hardware encoders on static screens.
        val ticker = View(context)
        frame.addView(ticker, FrameLayout.LayoutParams(1, 1))
        android.animation.ValueAnimator.ofInt(0, 1).apply {
            duration = 1000L
            repeatCount = android.animation.ValueAnimator.INFINITE
            addUpdateListener {
                ticker.setBackgroundColor(if (it.animatedValue == 0) 0xFF150C08.toInt() else 0xFF150C09.toInt())
            }
            start()
        }
        setContentView(frame)
    }

    fun setStatus(text: String) {
        if (::statusView.isInitialized) statusView.text = text
    }

    fun setInfo(text: String) {
        if (::infoView.isInitialized) infoView.text = text
    }

    companion object {
        fun backgroundFile(context: Context) = File(context.applicationContext.filesDir, "car_background.jpg")
        fun carImageFile(context: Context) = File(context.applicationContext.filesDir, "car_image.png")
    }
}

data class CarHomeContent(val root: View, val statusView: TextView, val infoView: TextView)

fun buildHomeContent(
    context: Context,
    tiles: List<CarHomePresentation.Tile>,
    onSwipeLeft: (() -> Unit)? = null,
): CarHomeContent {
    val ui = CarUi(context)

    fun image(res: Int, tint: Int) = ImageView(context).apply {
        setImageResource(res)
        setColorFilter(tint)
    }

    fun glassDrawable(
        radiusDp: Int,
        colors: IntArray,
        strokeColor: Int = Color.argb(102, 165, 139, 128), // #A58B80 @ 40%
        bevelColor: Int = Color.argb(36, 242, 222, 214),   // #F2DED6 @ 14%
    ): LayerDrawable {
        val base = GradientDrawable(GradientDrawable.Orientation.TL_BR, colors).apply {
            cornerRadius = ui.px(radiusDp).toFloat()
            setStroke(ui.px(1), strokeColor)
        }
        val bevel = GradientDrawable().apply {
            cornerRadius = ui.px((radiusDp - 1).coerceAtLeast(0)).toFloat()
            setColor(Color.TRANSPARENT)
            setStroke(ui.px(1), bevelColor)
        }
        return LayerDrawable(arrayOf(base, bevel)).apply {
            val inset = ui.px(1)
            setLayerInset(1, inset, inset, inset, inset)
        }
    }

    val frame = FrameLayout(context).apply {
        background = GradientDrawable(
            GradientDrawable.Orientation.TR_BL,
            intArrayOf(
                Color.parseColor("#3E322D"),
                Color.parseColor("#1B110D"),
                ui.surface
            )
        )
    }

    CarHomePresentation.backgroundFile(context).takeIf { it.exists() }?.let { file ->
        BitmapFactory.decodeFile(file.path)?.let { bmp ->
            frame.addView(ImageView(context).apply {
                scaleType = ImageView.ScaleType.CENTER_CROP
                setImageBitmap(bmp)
                setColorFilter(Color.argb(190, 0, 0, 0))
            }, FrameLayout.LayoutParams(-1, -1))
        }
    }

    val root = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(ui.px(28), ui.px(24), ui.px(28), ui.px(24))
    }

    // Top bar: frosted glass status pill left, Page 2 glass pill right.
    val statusView = ui.text("Ready", 12, ui.variant, ui.mono).apply { maxLines = 2 }
    val top = LinearLayout(context).apply { gravity = Gravity.CENTER_VERTICAL }
    top.addView(LinearLayout(context).apply {
        gravity = Gravity.CENTER_VERTICAL
        background = glassDrawable(
            radiusDp = 999,
            colors = intArrayOf(Color.argb(180, 35, 25, 21), Color.argb(200, 27, 17, 13))
        )
        setPadding(ui.px(16), ui.px(10), ui.px(16), ui.px(10))
        addView(image(R.drawable.ic_ui_car, ui.tertiary), LinearLayout.LayoutParams(ui.px(20), ui.px(20)).apply { marginEnd = ui.px(8) })
        addView(statusView)
    })
    top.addView(View(context), LinearLayout.LayoutParams(0, 1, 1f))
    if (onSwipeLeft != null) {
        val page2Bg = glassDrawable(
            radiusDp = 999,
            colors = intArrayOf(Color.argb(180, 51, 40, 34), Color.argb(200, 35, 25, 21))
        )
        top.addView(LinearLayout(context).apply {
            gravity = Gravity.CENTER_VERTICAL
            background = RippleDrawable(ColorStateList.valueOf(0x33FFFFFF), page2Bg, null)
            setPadding(ui.px(18), ui.px(10), ui.px(12), ui.px(10))
            addView(ui.text("Page 2", 15, ui.onSurface, ui.strong))
            addView(image(R.drawable.ic_ui_next_page, ui.onSurface), LinearLayout.LayoutParams(ui.px(22), ui.px(22)))
            setOnClickListener { onSwipeLeft.invoke() }
        })
    }
    root.addView(top, LinearLayout.LayoutParams(-1, -2))

    // Clock, date, and phone telemetry in the middle.
    val center = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        gravity = Gravity.CENTER
    }
    fun clock(pattern: String, size: Int, color: Int, face: CarUi.Face) = TextClock(context).apply {
        format12Hour = pattern
        format24Hour = pattern
        gravity = Gravity.CENTER
        setTextColor(color)
        setTextSize(TypedValue.COMPLEX_UNIT_PX, ui.px(size).toFloat())
        ui.style(this, face)
    }
    center.addView(clock("HH:mm", 84, ui.primary, ui.display))
    center.addView(clock("EEEE, d MMMM", 18, ui.onSurface, ui.strong))
    val widgetsView = ui.text("", 12, ui.variant, ui.mono).apply {
        gravity = Gravity.CENTER
        maxLines = 1
        ellipsize = TextUtils.TruncateAt.END
        setPadding(0, ui.px(8), 0, 0)
    }
    center.addView(widgetsView)
    val infoView = ui.text("", 12, ui.variant, ui.mono).apply { gravity = Gravity.CENTER }
    center.addView(infoView)
    root.addView(center, LinearLayout.LayoutParams(-1, 0, 1f))

    val handler = Handler(Looper.getMainLooper())
    val tick = object : Runnable {
        override fun run() {
            val battery = context.getSystemService(BatteryManager::class.java)
                ?.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY)?.takeIf { it in 0..100 }
            widgetsView.text = listOfNotNull(
                battery?.let { "Phone $it%" },
                NowPlayingInfo.summary()
            ).joinToString("  ·  ")
            handler.postDelayed(this, 3000)
        }
    }
    widgetsView.addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener {
        override fun onViewAttachedToWindow(v: View) { tick.run() }
        override fun onViewDetachedFromWindow(v: View) { handler.removeCallbacks(tick) }
    })

    // 3x2 Apple Liquid Glass squircle launcher for 7-inch touchscreens.
    tiles.chunked(3).forEach { group ->
        val row = LinearLayout(context)
        group.forEach { tile ->
            val primaryTile = tile.label == "Metrolist"
            val ink = if (primaryTile) ui.onAccent else ui.onSurface
            val iconInk = when (tile.label) {
                "Metrolist" -> ui.onAccent
                "Android Auto", "Waze" -> ui.tertiary
                "YouTube" -> ui.error
                else -> ui.onSurface
            }
            val fillColors = if (primaryTile) {
                intArrayOf(Color.argb(230, 255, 138, 76), Color.argb(215, 255, 182, 147))
            } else {
                intArrayOf(Color.argb(166, 51, 40, 34), Color.argb(204, 27, 17, 13))
            }
            val strokeColor = if (primaryTile) {
                Color.argb(204, 255, 182, 147)
            } else {
                Color.argb(102, 165, 139, 128)
            }

            val squircleBg = glassDrawable(28, fillColors, strokeColor)
            val squircle = LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER
                background = RippleDrawable(ColorStateList.valueOf(0x33FFFFFF), squircleBg, null)
                setPadding(ui.px(12), ui.px(14), ui.px(12), ui.px(14))
                setOnClickListener { tile.onTap() }

                addView(
                    image(tile.iconRes, iconInk).apply { scaleType = ImageView.ScaleType.FIT_CENTER },
                    LinearLayout.LayoutParams(ui.px(48), ui.px(48))
                )
                addView(ui.text(tile.label, 16, ink, ui.strong).apply {
                    gravity = Gravity.CENTER
                    maxLines = 1
                    ellipsize = TextUtils.TruncateAt.END
                    setPadding(0, ui.px(10), 0, 0)
                })
            }
            row.addView(
                squircle,
                LinearLayout.LayoutParams(0, ui.px(132), 1f).apply {
                    setMargins(ui.px(8), ui.px(8), ui.px(8), ui.px(8))
                }
            )
        }
        root.addView(row, LinearLayout.LayoutParams(-1, -2))
    }

    frame.addView(root, FrameLayout.LayoutParams(-1, -1))
    attachSwipe(frame, onSwipeLeft, null)
    return CarHomeContent(frame, statusView, infoView)
}
