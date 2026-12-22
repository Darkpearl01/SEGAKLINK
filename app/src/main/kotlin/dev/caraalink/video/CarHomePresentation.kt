package dev.caraalink.video

import android.app.Presentation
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
    val heightDp = context.resources.displayMetrics.heightPixels / context.resources.displayMetrics.density
    val compact = heightDp < 480
    val pad = dp(if (compact) 18 else 28)
    val primary = Color.parseColor("#F5F7FA")
    val secondary = Color.parseColor("#9AA7B6")
    val red = Color.parseColor("#E53935")
    val panelFill = Color.argb(190, 18, 24, 33)
    val panelStroke = Color.argb(105, 210, 220, 235)

    fun glass(radius: Int) = GradientDrawable().apply {
        cornerRadius = dp(radius).toFloat()
        setColor(panelFill)
        setStroke(dp(1), panelStroke)
    }
    fun label(text: String, size: Float, color: Int, bold: Boolean = false) = TextView(context).apply {
        this.text = text
        setTextColor(color)
        setTextSize(TypedValue.COMPLEX_UNIT_SP, size)
        if (bold) typeface = Typeface.create("sans-serif", Typeface.BOLD)
    }

    val frame = FrameLayout(context).apply {
        background = GradientDrawable(GradientDrawable.Orientation.TL_BR,
            intArrayOf(Color.parseColor("#080B10"), Color.parseColor("#141B26"), Color.parseColor("#090D13")))
    }
    CarHomePresentation.backgroundFile(context).takeIf { it.exists() }?.let { file ->
        BitmapFactory.decodeFile(file.path)?.let { bmp ->
            frame.addView(ImageView(context).apply {
                scaleType = ImageView.ScaleType.CENTER_CROP
                setImageDrawable(BitmapDrawable(context.resources, bmp))
                setColorFilter(Color.argb(165, 3, 6, 11))
            }, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        }
    }

    val root = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(pad, dp(if (compact) 15 else 22), pad, dp(14))
    }

    // Top status / brand bar.
    val top = LinearLayout(context).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
    }
    val brand = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
    brand.addView(label("SEGAKLINK", if (compact) 17f else 21f, primary, true).apply {
        letterSpacing = 0.14f
    })
    brand.addView(label("PERFORMANCE COCKPIT", 9f, secondary).apply { letterSpacing = 0.18f })
    top.addView(brand, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
    val statusView = label("●  READY", 11f, Color.parseColor("#FF6A62"), true).apply {
        gravity = Gravity.CENTER
        setPadding(dp(13), dp(8), dp(13), dp(8))
        background = glass(30)
    }
    top.addView(statusView)
    root.addView(top)

    // Main clock and optional vehicle artwork.
    val middle = LinearLayout(context).apply {
        orientation = LinearLayout.HORIZONTAL
        layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f).apply {
            topMargin = dp(if (compact) 12 else 18)
            bottomMargin = dp(if (compact) 12 else 18)
        }
    }
    val center = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        gravity = Gravity.CENTER_VERTICAL
        background = glass(26)
        setPadding(dp(if (compact) 18 else 26), dp(14), dp(18), dp(14))
        layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1.15f)
    }
    center.addView(label("GOOD TO SEE YOU", 9f, Color.parseColor("#FF625B"), true).apply { letterSpacing = 0.2f })
    center.addView(TextClock(context).apply {
        format12Hour = "h:mm"
        format24Hour = "HH:mm"
        gravity = Gravity.START
        setTextColor(primary)
        setTextSize(TypedValue.COMPLEX_UNIT_SP, if (compact) 54f else 76f)
        typeface = Typeface.create("sans-serif-condensed-light", Typeface.NORMAL)
        setPadding(0, dp(2), 0, 0)
    })
    center.addView(TextClock(context).apply {
        format12Hour = "EEEE  •  MMMM d"
        format24Hour = "EEEE  •  d MMMM"
        gravity = Gravity.START
        setTextColor(secondary)
        setTextSize(TypedValue.COMPLEX_UNIT_SP, if (compact) 12f else 16f)
    })
    val infoView = label("", if (compact) 12f else 15f, secondary).apply {
        setPadding(0, dp(8), 0, 0)
    }
    center.addView(infoView)

    val widgetsView = label("", 11f, Color.parseColor("#C0CAD6")).apply {
        setPadding(0, dp(12), 0, 0)
    }
    center.addView(widgetsView)
    val widgetHandler = Handler(Looper.getMainLooper())
    val widgetTick = object : Runnable {
        override fun run() {
            val battery = context.getSystemService(BatteryManager::class.java)
                ?.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY)?.takeIf { it in 0..100 }
            val parts = mutableListOf<String>()
            if (battery != null) parts += "PHONE  $battery%"
            NowPlayingInfo.summary()?.let { parts += (if (NowPlayingInfo.isPlaying) "PLAYING  " else "PAUSED  ") + it }
            widgetsView.text = parts.joinToString("     •     ")
            widgetHandler.postDelayed(this, 3000)
        }
    }
    widgetsView.addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener {
        override fun onViewAttachedToWindow(v: View) { widgetTick.run() }
        override fun onViewDetachedFromWindow(v: View) { widgetHandler.removeCallbacks(widgetTick) }
    })
    middle.addView(center)

    // Car picture: the owner's own PNG if one was picked, otherwise the bundled default.
    val carBitmap = CarHomePresentation.carImageFile(context).takeIf { it.exists() }
        ?.let { BitmapFactory.decodeFile(it.path) }
        ?: BitmapFactory.decodeResource(context.resources, dev.caraalink.R.drawable.default_car)
    carBitmap?.let { car ->
        // Rounded frame: the picture is clipped to a rounded card, so its
        // edges look soft instead of a hard rectangle on the car screen.
        val card = FrameLayout(context).apply {
            background = GradientDrawable().apply {
                cornerRadius = dp(28).toFloat()
                setColor(Color.argb(60, 255, 255, 255))
                setStroke(dp(2), Color.argb(120, 255, 255, 255))
            }
            clipToOutline = true
            outlineProvider = android.view.ViewOutlineProvider.BACKGROUND
            setPadding(dp(14), dp(10), dp(14), dp(10))
            addView(ImageView(context).apply {
                setLayerType(View.LAYER_TYPE_SOFTWARE, null)
                setImageBitmap(car)
                scaleType = ImageView.ScaleType.FIT_CENTER
            }, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        }
        middle.addView(card, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 0.85f).apply {
            marginStart = dp(16)
        })
    }
    root.addView(middle)

    // App launcher section. Keep the original tile callbacks and destinations intact.
    val section = LinearLayout(context).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        setPadding(0, 0, 0, dp(9))
    }
    section.addView(label("QUICK ACCESS", if (compact) 11f else 13f, primary, true).apply { letterSpacing = 0.14f },
        LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
    section.addView(label("SELECT A FUNCTION  ›", 9f, secondary).apply { letterSpacing = 0.1f })
    root.addView(section)

    val row = LinearLayout(context).apply {
        orientation = LinearLayout.HORIZONTAL
        layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(if (compact) 94 else 128))
    }
    tiles.forEachIndexed { index, tile ->
        val card = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            background = glass(20)
            isClickable = true
            isFocusable = true
            setOnClickListener { tile.onTap() }
            val iconSize = dp(if (compact) 27 else 34)
            addView(FrameLayout(context).apply {
                background = GradientDrawable().apply {
                    shape = GradientDrawable.OVAL
                    setColor(Color.argb(45, 229, 57, 53))
                    setStroke(dp(1), Color.argb(130, 229, 57, 53))
                }
                addView(ImageView(context).apply {
                    setImageResource(tile.iconRes)
                    setColorFilter(primary)
                    scaleType = ImageView.ScaleType.FIT_CENTER
                }, FrameLayout.LayoutParams(iconSize, iconSize, Gravity.CENTER))
            }, LinearLayout.LayoutParams(dp(if (compact) 44 else 54), dp(if (compact) 44 else 54)))
            addView(label(tile.label.uppercase(), if (compact) 10f else 12f, primary, true).apply {
                gravity = Gravity.CENTER
                maxLines = 1
                ellipsize = android.text.TextUtils.TruncateAt.END
                setPadding(dp(4), dp(7), dp(4), 0)
            })
        }
        row.addView(card, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f).apply {
            if (index > 0) marginStart = dp(12)
        })
    }
    root.addView(row)
    frame.addView(root, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))

    // Signature red motorsport pinstripe.
    frame.addView(View(context).apply {
        background = GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT,
            intArrayOf(Color.parseColor("#A80F18"), red, Color.parseColor("#FF786D"), Color.TRANSPARENT))
    }, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(5), Gravity.TOP))
    frame.addView(View(context).apply {
        background = GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT,
            intArrayOf(Color.TRANSPARENT, red, Color.parseColor("#FF786D"), Color.TRANSPARENT))
    }, FrameLayout.LayoutParams(dp(150), dp(2), Gravity.BOTTOM or Gravity.END).apply {
        rightMargin = pad
        bottomMargin = dp(5)
    })
    // Visible button to open page 2 (swipe alone is unreliable: it only sees touches
    // that no tile or card consumed first).
    if (onSwipeLeft != null) {
        frame.addView(
            TextView(context).apply {
                text = "›"
                gravity = Gravity.CENTER
                setTextColor(Color.parseColor("#2B2D42"))
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 34f)
                typeface = Typeface.DEFAULT_BOLD
                background = GradientDrawable().apply {
                    shape = GradientDrawable.OVAL
                    setColor(Color.argb(140, 255, 255, 255))
                    setStroke(dp(2), Color.argb(220, 255, 255, 255))
                }
                isClickable = true
                setOnClickListener { onSwipeLeft.invoke() }
            },
            FrameLayout.LayoutParams(dp(52), dp(52), Gravity.END or Gravity.CENTER_VERTICAL).apply {
                setMargins(0, 0, dp(4), 0)
            },
        )
    }
    attachSwipe(frame, onSwipeLeft, null)
    return CarHomeContent(frame, statusView, infoView)
}
