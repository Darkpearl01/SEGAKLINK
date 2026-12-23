package dev.caraalink.video

import android.app.Presentation
import android.os.Build
import android.graphics.drawable.RippleDrawable
import android.content.res.ColorStateList
import android.content.Context
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.GradientDrawable
import android.os.BatteryManager
import android.os.Bundle
import android.os.Handler
import android.os.Looper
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
import dev.caraalink.lyrics.buildLyricsContent
import dev.caraalink.lyrics.LyricsPresentation
import dev.caraalink.widgets.NowPlayingInfo
import java.io.File

/**
 * The screen the car shows when nothing is being mirrored: a big clock in
 * the middle and large tiles for a touchscreen in a moving car. Rendered on
 * our own private virtual display, so it needs no screen-capture permission
 * and Samsung DeX never sees it.
 */
class CarHomePresentation(
    context: Context,
    display: Display,
    private val tiles: List<Tile>,
    /**
     * Owner reported having no way to leave CarAALink from its own home
     * screen at all -- AA/Mirror both got a corner button for this (see
     * AaCarPresentation/MirrorPresentation), the home screen never did, on
     * the assumption that being on it already meant "home". Wired to the
     * same phone-back action as Mirror's button: it backs out on the phone
     * side rather than tearing down the whole USB session.
     */
    private val onExit: (() -> Unit)? = null,
    /** Swipe left on the home screen opens page 2 (lyrics). */
    private val onSwipeLeft: (() -> Unit)? = null,
) : Presentation(context, display) {

    data class Tile(val label: String, val iconRes: Int, val color: Int, val onTap: () -> Unit)

    private lateinit var statusView: TextView
    private lateinit var infoView: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val frame = FrameLayout(context).apply { setBackgroundColor(Color.parseColor("#0A0F12")) }
        val built = buildHomeContent(context, tiles, onSwipeLeft)
        statusView = built.statusView
        infoView = built.infoView
        frame.addView(built.root, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        if (onExit != null) {
            fun dp(v: Int) = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v.toFloat(), context.resources.displayMetrics).toInt()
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
        // Some hardware encoders emit nothing for an unchanged screen; the car
        // pulls frames continuously and gives up if they stop. A 1px view that
        // flickers between two near-identical colours keeps frames flowing.
        val ticker = android.view.View(context)
        frame.addView(ticker, FrameLayout.LayoutParams(1, 1))
        android.animation.ValueAnimator.ofInt(0, 1).apply {
            duration = 1000L
            repeatCount = android.animation.ValueAnimator.INFINITE
            addUpdateListener { ticker.setBackgroundColor(if (it.animatedValue == 0) 0xFF0A0F12.toInt() else 0xFF0A0F13.toInt()) }
            start()
        }
        setContentView(frame)
    }

    fun setStatus(text: String) {
        if (::statusView.isInitialized) statusView.text = text
    }

    /** Line under the date (weather, etc.). */
    fun setInfo(text: String) {
        if (::infoView.isInitialized) infoView.text = text
    }

    companion object {
        /** Image the owner picked on the phone (Settings tab in the app). */
        fun backgroundFile(context: Context) = File(context.applicationContext.filesDir, "car_background.jpg")

        /** Car picture for the right side of the home screen (PNG keeps transparency). */
        fun carImageFile(context: Context) = File(context.applicationContext.filesDir, "car_image.png")
    }
}

/** What [buildHomeContent] returns: the full view plus the two live-updatable pieces. */
data class CarHomeContent(val root: android.view.View, val statusView: TextView, val infoView: TextView)

/**
 * Builds the car home screen's content -- background, clock, car picture,
 * tiles -- as a plain [android.view.View] tree, decoupled from [Presentation]
 * so the exact same screen can be shown both on the car (via
 * [CarHomePresentation]) and in an on-phone preview
 * ([dev.caraalink.aa.AaPreviewActivity]) without two implementations drifting
 * apart.
 *
 * Style: frosted "glass" panels over a soft pastel gradient (light mode) or a
 * deep gradient (dark mode). Switched by the Dark mode setting on the phone.
 */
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

    val frame = FrameLayout(context).apply { setBackgroundColor(ui.surface) }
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
        setPadding(ui.px(28), ui.px(28), ui.px(28), ui.px(28))
    }

    // Top bar: status pill left, page 2 right.
    val statusView = ui.text("Ready", 12, ui.variant, ui.mono).apply { maxLines = 2 }
    val top = LinearLayout(context).apply { gravity = Gravity.CENTER_VERTICAL }
    top.addView(LinearLayout(context).apply {
        gravity = Gravity.CENTER_VERTICAL
        background = ui.shape(ui.card, 999, true)
        setPadding(ui.px(16), ui.px(10), ui.px(16), ui.px(10))
        addView(image(R.drawable.ic_ui_car, ui.tertiary), LinearLayout.LayoutParams(ui.px(20), ui.px(20)).apply { marginEnd = ui.px(8) })
        addView(statusView)
    })
    top.addView(View(context), LinearLayout.LayoutParams(0, 1, 1f))
    if (onSwipeLeft != null) {
        top.addView(LinearLayout(context).apply {
            gravity = Gravity.CENTER_VERTICAL
            background = ui.ripple(ui.high, 999)
            setPadding(ui.px(20), ui.px(12), ui.px(12), ui.px(12))
            addView(ui.text("Page 2", 15, ui.onSurface, ui.strong))
            addView(image(R.drawable.ic_ui_next_page, ui.onSurface), LinearLayout.LayoutParams(ui.px(22), ui.px(22)))
            setOnClickListener { onSwipeLeft.invoke() }
        })
    }
    root.addView(top, LinearLayout.LayoutParams(-1, -2))

    // Clock, date and phone status in the middle.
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
        ellipsize = android.text.TextUtils.TruncateAt.END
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
            widgetsView.text = listOfNotNull(battery?.let { "Phone $it%" }, NowPlayingInfo.summary()).joinToString("  ·  ")
            handler.postDelayed(this, 3000)
        }
    }
    widgetsView.addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener {
        override fun onViewAttachedToWindow(v: View) { tick.run() }
        override fun onViewDetachedFromWindow(v: View) { handler.removeCallbacks(tick) }
    })

    // 3-column launcher pills.
    tiles.chunked(3).forEach { group ->
        val row = LinearLayout(context)
        group.forEach { tile ->
            val primaryTile = tile.label == "Metrolist"
            val ink = if (primaryTile) ui.onAccent else ui.onSurface
            val iconInk = when (tile.label) {
                "Metrolist" -> ui.onAccent
                "Android Auto", "Waze" -> ui.tertiary
                "YouTube" -> ui.error
                else -> ui.variant
            }
            val pill = LinearLayout(context).apply {
                gravity = Gravity.CENTER
                background = ui.ripple(if (primaryTile) ui.accent else ui.high, 999)
                setOnClickListener { tile.onTap() }
                addView(image(tile.iconRes, iconInk), LinearLayout.LayoutParams(ui.px(32), ui.px(32)).apply { marginEnd = ui.px(8) })
                addView(ui.text(tile.label, 15, ink, ui.strong).apply { maxLines = 2 })
            }
            row.addView(pill, LinearLayout.LayoutParams(0, ui.px(80), 1f).apply { setMargins(ui.px(8), ui.px(8), ui.px(8), ui.px(8)) })
        }
        root.addView(row, LinearLayout.LayoutParams(-1, -2))
    }
    frame.addView(root, FrameLayout.LayoutParams(-1, -1))
    attachSwipe(frame, onSwipeLeft, null)
    return CarHomeContent(frame, statusView, infoView)
}
