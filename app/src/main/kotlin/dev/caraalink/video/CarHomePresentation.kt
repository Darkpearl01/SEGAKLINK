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
                FrameLayout.LayoutParams(dp(52), dp(52), Gravity.TOP or Gravity.START).apply {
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
    fun dp(v: Int) = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v.toFloat(), context.resources.displayMetrics).toInt()
    val compact = context.resources.displayMetrics.heightPixels / context.resources.displayMetrics.density < 480

    // Material You: colours follow the phone's wallpaper on Android 12+.
    fun tone(dynamic: Int, fallback: String) =
        if (Build.VERSION.SDK_INT >= 31) context.getColor(dynamic) else Color.parseColor(fallback)
    val surface = tone(android.R.color.system_neutral1_900, "#1C1B1F")
    val surfaceHigh = tone(android.R.color.system_neutral2_800, "#312F36")
    val onSurface = tone(android.R.color.system_neutral1_50, "#F4EFF4")
    val muted = tone(android.R.color.system_neutral2_200, "#CAC4D0")
    val accent = tone(android.R.color.system_accent1_200, "#D0BCFF")
    val onAccent = tone(android.R.color.system_accent1_800, "#381E72")

    fun shape(color: Int, radius: Int) = GradientDrawable().apply {
        setColor(color)
        cornerRadius = dp(radius).toFloat()
    }
    fun label(value: String, size: Float, color: Int) = TextView(context).apply {
        text = value
        textSize = size
        setTextColor(color)
    }

    val frame = FrameLayout(context).apply { setBackgroundColor(surface) }
    CarHomePresentation.backgroundFile(context).takeIf { it.exists() }?.let { file ->
        BitmapFactory.decodeFile(file.path)?.let { bmp ->
            frame.addView(ImageView(context).apply {
                scaleType = ImageView.ScaleType.CENTER_CROP
                setImageBitmap(bmp)
                setColorFilter(Color.argb(165, 0, 0, 0))
            }, FrameLayout.LayoutParams(-1, -1))
        }
    }

    val root = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(dp(24), dp(12), dp(24), dp(16))
    }

    val statusView = label("Ready", 12f, muted).apply {
        gravity = Gravity.END
        maxLines = 2
        setPadding(dp(64), 0, 0, 0)
    }
    root.addView(statusView, LinearLayout.LayoutParams(-1, -2))

    val center = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        gravity = Gravity.CENTER
    }
    center.addView(TextClock(context).apply {
        format12Hour = "h:mm"
        format24Hour = "HH:mm"
        gravity = Gravity.CENTER
        setTextColor(accent)
        textSize = if (compact) 56f else 84f
        typeface = Typeface.create("sans-serif-light", Typeface.NORMAL)
    })
    center.addView(TextClock(context).apply {
        format12Hour = "EEEE, d MMMM"
        format24Hour = "EEEE, d MMMM"
        gravity = Gravity.CENTER
        setTextColor(onSurface)
        textSize = 15f
    })
    val infoView = label("", 13f, muted).apply { gravity = Gravity.CENTER }
    center.addView(infoView)
    val widgetsView = label("", 12f, muted).apply {
        gravity = Gravity.CENTER
        maxLines = 1
        ellipsize = android.text.TextUtils.TruncateAt.END
    }
    center.addView(widgetsView)
    root.addView(center, LinearLayout.LayoutParams(-1, 0, 1f))

    val widgetHandler = Handler(Looper.getMainLooper())
    val widgetTick = object : Runnable {
        override fun run() {
            val battery = context.getSystemService(BatteryManager::class.java)
                ?.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY)?.takeIf { it in 0..100 }
            widgetsView.text = listOfNotNull(battery?.let { "Phone $it%" }, NowPlayingInfo.summary()).joinToString("  ·  ")
            widgetHandler.postDelayed(this, 3000)
        }
    }
    widgetsView.addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener {
        override fun onViewAttachedToWindow(v: View) { widgetTick.run() }
        override fun onViewDetachedFromWindow(v: View) { widgetHandler.removeCallbacks(widgetTick) }
    })

    // Two rows of pills, so longer names are not cut off.
    tiles.chunked(3).forEach { rowTiles ->
        val row = LinearLayout(context)
        rowTiles.forEach { tile ->
            val highlight = tile.label == "Metrolist"
            val fill = if (highlight) accent else surfaceHigh
            val ink = if (highlight) onAccent else onSurface
            val pill = LinearLayout(context).apply {
                gravity = Gravity.CENTER
                background = RippleDrawable(ColorStateList.valueOf(0x33FFFFFF), shape(fill, 32), null)
                setOnClickListener { tile.onTap() }
                addView(ImageView(context).apply {
                    setImageResource(tile.iconRes)
                    setColorFilter(ink)
                }, LinearLayout.LayoutParams(dp(24), dp(24)))
                addView(label(tile.label, 14f, ink).apply {
                    maxLines = 2
                    setPadding(dp(8), 0, 0, 0)
                })
            }
            row.addView(pill, LinearLayout.LayoutParams(0, dp(if (compact) 56 else 72), 1f).apply { setMargins(dp(4), dp(4), dp(4), dp(4)) })
        }
        root.addView(row, LinearLayout.LayoutParams(-1, -2))
    }
    frame.addView(root, FrameLayout.LayoutParams(-1, -1))

    if (onSwipeLeft != null) {
        frame.addView(
            label("›", 30f, onSurface).apply {
                gravity = Gravity.CENTER
                background = shape(surfaceHigh, 26)
                setOnClickListener { onSwipeLeft.invoke() }
            },
            FrameLayout.LayoutParams(dp(52), dp(52), Gravity.END or Gravity.CENTER_VERTICAL).apply { marginEnd = dp(12) },
        )
    }
    attachSwipe(frame, onSwipeLeft, null)
    return CarHomeContent(frame, statusView, infoView)
}
