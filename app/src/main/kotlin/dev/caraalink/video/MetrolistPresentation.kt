package dev.caraalink.video

import android.app.Presentation
import android.content.ComponentName
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.LayerDrawable
import android.media.MediaMetadata
import android.media.browse.MediaBrowser
import android.media.session.MediaController
import android.media.session.PlaybackState
import android.os.Bundle
import android.os.SystemClock
import android.text.TextUtils
import android.view.Display
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.View.MeasureSpec
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import dev.caraalink.R

/**
 * Car-screen Metrolist Glass Player (7-inch landscape layout).
 * Talks to the installed Metrolist app via MediaBrowser / MediaController.
 */
class MetrolistPresentation(
    context: Context,
    display: Display,
    private val onBack: () -> Unit,
) : Presentation(context, display) {

    private var browser: MediaBrowser? = null
    private var controller: MediaController? = null
    private var parentId: String? = null
    private val path = ArrayList<String>()

    private lateinit var art: ImageView
    private lateinit var song: TextView
    private lateinit var artist: TextView
    private lateinit var playButton: ImageView
    private lateinit var waveform: WaveformView
    private lateinit var timeStart: TextView
    private lateinit var timeEnd: TextView
    private lateinit var screen: LinearLayout
    private lateinit var dockRow: LinearLayout
    private lateinit var dockCount: TextView
    private val ui by lazy { CarUi(context) }

    // Luxury glass palette tokens
    private val glassSurface = Color.parseColor("#150C08")
    private val glassLow = Color.parseColor("#BF1B110D")
    private val glassBorder = Color.argb(102, 165, 139, 128)     // #A58B80 @ 40%
    private val glassBevel = Color.argb(26, 242, 222, 214)       // #F2DED6 @ 10%
    private val glassDot = Color.parseColor("#FF8A4C")
    private val glassPrimary = Color.parseColor("#FFB693")
    private val glassOnSurface = Color.parseColor("#F2DED6")
    private val glassMuted = Color.parseColor("#DDC1B5")
    private val glassCardActive = Color.argb(230, 62, 50, 45)    // #3E322D @ 90%
    private val glassCardIdle = Color.argb(128, 51, 40, 34)      // #332822 @ 50%

    private val tick = object : Runnable {
        override fun run() {
            val state = controller?.playbackState
            val total = controller?.metadata?.getLong(MediaMetadata.METADATA_KEY_DURATION) ?: 0L
            if (state != null && total > 0 && !waveform.isScrubbing) {
                var now = state.position
                if (state.state == PlaybackState.STATE_PLAYING) {
                    now += ((SystemClock.elapsedRealtime() - state.lastPositionUpdateTime) * state.playbackSpeed).toLong()
                }
                now = now.coerceIn(0L, total)
                waveform.fraction = now.toFloat() / total.toFloat()
                timeStart.text = clock(now)
                timeEnd.text = "-${clock((total - now).coerceAtLeast(0L))}"
            }
            waveform.postDelayed(this, 1000)
        }
    }

    private fun clock(ms: Long) = "%d:%02d".format(ms / 60000, ms / 1000 % 60)

    private val callback = object : MediaController.Callback() {
        override fun onMetadataChanged(metadata: MediaMetadata?) = render()
        override fun onPlaybackStateChanged(state: PlaybackState?) = render()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        // 1. Top Bar: ‹ Home pill left | Now playing status pill center
        val homeBtn = LinearLayout(context).apply {
            gravity = Gravity.CENTER_VERTICAL
            background = glassDrawable(
                radiusDp = 999,
                colors = intArrayOf(Color.argb(179, 51, 40, 34), Color.argb(179, 35, 25, 21))
            )
            setPadding(ui.px(16), ui.px(8), ui.px(20), ui.px(8))
            addView(
                image(R.drawable.ic_ui_back, glassOnSurface),
                LinearLayout.LayoutParams(ui.px(20), ui.px(20)).apply { marginEnd = ui.px(6) }
            )
            addView(ui.text("Home", 15, glassOnSurface, ui.strong))
            setOnClickListener { onBack() }
        }

        val statusPill = LinearLayout(context).apply {
            gravity = Gravity.CENTER_VERTICAL
            background = glassDrawable(
                radiusDp = 999,
                colors = intArrayOf(Color.argb(179, 27, 17, 13), Color.argb(179, 27, 17, 13)),
                strokeColor = Color.argb(153, 86, 66, 57),
                bevelColor = Color.TRANSPARENT
            )
            setPadding(ui.px(16), ui.px(6), ui.px(16), ui.px(6))
            addView(View(context).apply {
                background = GradientDrawable().apply {
                    shape = GradientDrawable.OVAL
                    setColor(glassDot)
                }
            }, LinearLayout.LayoutParams(ui.px(8), ui.px(8)).apply { marginEnd = ui.px(8) })
            addView(ui.text("Now playing · Metrolist", 12, glassMuted, ui.strong))
        }

        val topBar = FrameLayout(context).apply {
            addView(homeBtn, FrameLayout.LayoutParams(-2, -2, Gravity.START or Gravity.CENTER_VERTICAL))
            addView(statusPill, FrameLayout.LayoutParams(-2, -2, Gravity.CENTER))
        }

        // 2. Left Album Art (1:1 square with specular glass border)
        art = ImageView(context).apply {
            scaleType = ImageView.ScaleType.CENTER_CROP
            background = glassDrawable(
                radiusDp = 20,
                colors = intArrayOf(Color.parseColor("#231915"), Color.parseColor("#150C08")),
                bevelColor = Color.argb(38, 242, 222, 214)
            )
            clipToOutline = true
        }

        val artBox = object : FrameLayout(context) {
            override fun onMeasure(w: Int, h: Int) {
                super.onMeasure(w, h)
                val side = minOf(measuredWidth, measuredHeight, ui.px(420))
                val exact = MeasureSpec.makeMeasureSpec(side, MeasureSpec.EXACTLY)
                art.measure(exact, exact)
            }
        }.apply {
            addView(art, FrameLayout.LayoutParams(-1, -1, Gravity.CENTER))
        }

        // 3. Right Column: Track Info, 42-Bar Waveform Scrubber & Tight Transport Pill
        song = ui.text("Connecting...", 32, glassOnSurface, ui.headline).apply {
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
        }

        artist = ui.text("", 18, glassMuted, ui.strong).apply {
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
        }

        waveform = WaveformView(context).apply {
            onSeek = { frac ->
                val total = controller?.metadata?.getLong(MediaMetadata.METADATA_KEY_DURATION) ?: 0L
                if (total > 0) {
                    controller?.transportControls?.seekTo((total * frac).toLong())
                }
            }
        }

        timeStart = ui.text("0:00", 12, glassMuted, ui.mono)
        timeEnd = ui.text("-0:00", 12, glassMuted, ui.mono)

        playButton = ImageView(context).apply {
            setImageResource(R.drawable.ic_player_play)
            setColorFilter(glassSurface)
            setPadding(ui.px(22), ui.px(22), ui.px(22), ui.px(22))
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(glassOnSurface)
                setStroke(ui.px(2), Color.argb(102, 255, 182, 147))
            }
            setOnClickListener {
                val c = controller ?: return@setOnClickListener
                if (c.playbackState?.state == PlaybackState.STATE_PLAYING) {
                    c.transportControls.pause()
                } else {
                    c.transportControls.play()
                }
            }
        }

        val prevButton = circle(R.drawable.ic_player_prev, Color.argb(179, 51, 40, 34), glassOnSurface) {
            controller?.transportControls?.skipToPrevious()
        }
        val nextButton = circle(R.drawable.ic_player_next, Color.argb(179, 51, 40, 34), glassOnSurface) {
            controller?.transportControls?.skipToNext()
        }

        val transportPill = LinearLayout(context).apply {
            gravity = Gravity.CENTER_VERTICAL
            background = glassDrawable(999, intArrayOf(glassLow, glassLow))
            setPadding(ui.px(24), ui.px(8), ui.px(24), ui.px(8))

            addView(prevButton, LinearLayout.LayoutParams(ui.px(56), ui.px(56)))
            addView(playButton, LinearLayout.LayoutParams(ui.px(80), ui.px(80)).apply {
                marginStart = ui.px(16)
                marginEnd = ui.px(16)
            })
            addView(nextButton, LinearLayout.LayoutParams(ui.px(56), ui.px(56)))
        }

        val transportWrapper = FrameLayout(context).apply {
            addView(transportPill, FrameLayout.LayoutParams(-2, -2, Gravity.CENTER))
        }

        val details = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_VERTICAL

            addView(song)
            addView(artist, LinearLayout.LayoutParams(-1, -2).apply { topMargin = ui.px(4) })
            addView(waveform, LinearLayout.LayoutParams(-1, ui.px(56)).apply { topMargin = ui.px(20) })
            addView(LinearLayout(context).apply {
                addView(timeStart, LinearLayout.LayoutParams(0, -2, 1f))
                addView(timeEnd)
            }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = ui.px(6) })
            addView(transportWrapper, LinearLayout.LayoutParams(-1, -2).apply { topMargin = ui.px(20) })
        }

        val middleStage = LinearLayout(context).apply {
            gravity = Gravity.CENTER_VERTICAL
            addView(artBox, LinearLayout.LayoutParams(0, -1, 5f))
            addView(details, LinearLayout.LayoutParams(0, -2, 7f).apply { marginStart = ui.px(32) })
        }

        // 4. Bottom Row: 5-Card Up Next / Library Dock
        dockCount = ui.text("Library", 12, glassMuted, ui.mono)
        val dockHeader = LinearLayout(context).apply {
            addView(ui.text("Up next", 12, glassMuted, ui.strong), LinearLayout.LayoutParams(0, -2, 1f))
            addView(dockCount)
        }

        dockRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }

        val dockContainer = HorizontalScrollView(context).apply {
            isHorizontalScrollBarEnabled = false
            isFillViewport = true
            background = glassDrawable(24, intArrayOf(glassLow, glassLow), Color.argb(77, 165, 139, 128))
            setPadding(ui.px(8), ui.px(8), ui.px(8), ui.px(8))
            addView(dockRow)
        }

        val dockSection = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            addView(dockHeader, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = ui.px(8) })
            addView(dockContainer, LinearLayout.LayoutParams(-1, -2))
        }

        // 5. Main Frosted Glass Card
        val glassCard = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            background = glassDrawable(
                radiusDp = 24,
                colors = intArrayOf(
                    Color.argb(166, 51, 40, 34),   // #332822 @ 65%
                    Color.argb(204, 35, 25, 21),   // #231915 @ 80%
                    Color.argb(230, 21, 12, 8)     // #150C08 @ 90%
                )
            )
            setPadding(ui.px(24), ui.px(24), ui.px(24), ui.px(24))

            addView(topBar, LinearLayout.LayoutParams(-1, -2))
            addView(middleStage, LinearLayout.LayoutParams(-1, 0, 1f).apply {
                topMargin = ui.px(20)
                bottomMargin = ui.px(20)
            })
            addView(dockSection, LinearLayout.LayoutParams(-1, -2))
        }

        screen = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            background = ambient(Color.parseColor("#3E322D"))
            setPadding(ui.px(24), ui.px(24), ui.px(24), ui.px(24))
            addView(glassCard, LinearLayout.LayoutParams(-1, -1))
        }

        setContentView(screen)
    }

    override fun onStart() {
        super.onStart()
        waveform.post(tick)
        val app = context.applicationContext
        val service = ComponentName("com.metrolist.music", "com.metrolist.android.playback.MusicService")
        browser = MediaBrowser(app, service, object : MediaBrowser.ConnectionCallback() {
            override fun onConnected() {
                val b = browser ?: return
                controller = MediaController(app, b.sessionToken).also { it.registerCallback(callback) }
                render()
                open(b.root)
            }

            override fun onConnectionFailed() {
                song.text = "Could not connect to Metrolist"
                artist.text = "Turn on Notification access for SEGAKLINK, then reopen"
            }
        }, Bundle().apply {
            putInt("androidx.media.MediaBrowserCompat.Extras.KEY_ROOT_CHILDREN_LIMIT", 5)
        }).also { it.connect() }
    }

    override fun onStop() {
        waveform.removeCallbacks(tick)
        controller?.unregisterCallback(callback)
        controller = null
        browser?.disconnect()
        browser = null
        super.onStop()
    }

    private fun open(id: String) {
        val b = browser ?: return
        parentId?.let { b.unsubscribe(it) }
        parentId = id
        b.subscribe(id, object : MediaBrowser.SubscriptionCallback() {
            override fun onChildrenLoaded(loaded: String, children: MutableList<MediaBrowser.MediaItem>) {
                if (loaded != parentId) return
                dockRow.removeAllViews()

                val cards = ArrayList<View>()
                if (path.isNotEmpty()) {
                    cards.add(dockCard("Back", "Folder", R.drawable.ic_ui_back, false) {
                        open(path.removeAt(path.lastIndex))
                    })
                }

                val currentTitle = controller?.metadata?.getString(MediaMetadata.METADATA_KEY_TITLE)
                for (item in children) {
                    val title = item.description.title?.toString() ?: "Untitled"
                    val sub = item.description.subtitle?.toString()
                        ?: if (item.isBrowsable) "Browse" else "Track"
                    val glyph = if (item.isBrowsable) R.drawable.ic_ui_folder else R.drawable.ic_ui_note
                    val isPlaying = !item.isBrowsable && title == currentTitle
                    cards.add(dockCard(title, if (isPlaying) "Playing" else sub, glyph, isPlaying) {
                        val mediaId = item.mediaId ?: return@dockCard
                        if (item.isBrowsable) {
                            path.add(id)
                            open(mediaId)
                        } else {
                            controller?.transportControls?.playFromMediaId(mediaId, null)
                        }
                    })
                }

                dockCount.text = "${children.size} items"
                val useWeights = cards.size <= 5
                cards.forEachIndexed { index, card ->
                    val lp = if (useWeights) {
                        LinearLayout.LayoutParams(0, -2, 1f)
                    } else {
                        LinearLayout.LayoutParams(ui.px(220), -2)
                    }
                    if (index < cards.lastIndex) lp.marginEnd = ui.px(12)
                    dockRow.addView(card, lp)
                }

                if (children.isEmpty()) {
                    dockRow.addView(ui.text("Nothing here. Check notification access.", 14, glassMuted, ui.body))
                }
            }
        })
    }

    private fun render() {
        val data = controller?.metadata
        val state = controller?.playbackState
        song.text = data?.getString(MediaMetadata.METADATA_KEY_TITLE) ?: "Pick a song"
        artist.text = if (state?.state == PlaybackState.STATE_ERROR) {
            state.errorMessage ?: "Metrolist could not play this"
        } else {
            data?.getString(MediaMetadata.METADATA_KEY_ARTIST).orEmpty()
        }
        val cover = data?.getBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART)
            ?: data?.getBitmap(MediaMetadata.METADATA_KEY_ART)
        art.setImageBitmap(cover)
        if (cover != null) {
            screen.background = ambient(Bitmap.createScaledBitmap(cover, 1, 1, true).getPixel(0, 0))
        }
        playButton.setImageResource(
            if (state?.state == PlaybackState.STATE_PLAYING) R.drawable.ic_player_pause else R.drawable.ic_player_play
        )
    }

    private fun dockCard(
        title: String,
        subtitle: String,
        glyph: Int,
        active: Boolean,
        onTap: () -> Unit,
    ) = LinearLayout(context).apply {
        gravity = Gravity.CENTER_VERTICAL
        background = glassDrawable(
            radiusDp = 16,
            colors = if (active) intArrayOf(glassCardActive, glassCardActive) else intArrayOf(glassCardIdle, glassCardIdle),
            strokeColor = if (active) Color.argb(179, 255, 182, 147) else Color.argb(153, 86, 66, 57),
            bevelColor = Color.TRANSPARENT
        )
        setPadding(ui.px(6), ui.px(6), ui.px(10), ui.px(6))

        val thumb = FrameLayout(context).apply {
            background = GradientDrawable().apply {
                cornerRadius = ui.px(8).toFloat()
                setColor(Color.parseColor("#231915"))
            }
            addView(image(glyph, if (active) glassPrimary else glassOnSurface), FrameLayout.LayoutParams(ui.px(26), ui.px(26), Gravity.CENTER))
        }
        addView(thumb, LinearLayout.LayoutParams(ui.px(56), ui.px(56)).apply { marginEnd = ui.px(10) })

        val labels = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            addView(ui.text(title, 15, if (active) glassPrimary else glassOnSurface, ui.strong).apply {
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
            })
            addView(ui.text(subtitle, 12, glassMuted, ui.body).apply {
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
            })
        }
        addView(labels, LinearLayout.LayoutParams(0, -2, 1f))
        setOnClickListener { onTap() }
    }

    private fun glassDrawable(
        radiusDp: Int,
        colors: IntArray,
        strokeColor: Int = glassBorder,
        bevelColor: Int = glassBevel,
    ): LayerDrawable {
        val base = GradientDrawable(GradientDrawable.Orientation.TL_BR, colors).apply {
            cornerRadius = ui.px(radiusDp).toFloat()
            setStroke(ui.px(1), strokeColor)
        }
        if (bevelColor == Color.TRANSPARENT) return LayerDrawable(arrayOf(base))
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

    private fun ambient(color: Int) = GradientDrawable(
        GradientDrawable.Orientation.TR_BL,
        intArrayOf(
            Color.rgb((Color.red(color) + 42) / 3, (Color.green(color) + 24) / 3, (Color.blue(color) + 16) / 3) or 0xFF000000.toInt(),
            glassSurface,
            glassSurface
        )
    )

    private fun image(res: Int, tint: Int) = ImageView(context).apply {
        setImageResource(res)
        setColorFilter(tint)
    }

    private fun circle(res: Int, fill: Int, tint: Int, onTap: () -> Unit) = image(res, tint).apply {
        setPadding(ui.px(14), ui.px(14), ui.px(14), ui.px(14))
        background = ui.ripple(fill, 999)
        setOnClickListener { onTap() }
    }

    private inner class WaveformView(context: Context) : View(context) {
        private val heights = floatArrayOf(
            0.55f, 0.82f, 0.40f, 0.65f, 0.98f, 0.48f, 0.75f, 0.32f, 0.58f, 0.90f,
            0.42f, 0.68f, 0.25f, 0.82f, 0.98f, 0.50f, 0.75f, 0.34f, 0.90f, 0.58f,
            0.42f, 0.82f, 0.98f, 0.50f, 0.68f, 0.34f, 0.82f, 0.58f, 0.42f, 0.75f,
            0.50f, 0.90f, 0.34f, 0.68f, 0.42f, 0.75f, 0.50f, 0.82f, 0.34f, 0.58f,
            0.42f, 0.68f
        )
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        var fraction = 0f
            set(v) { field = v.coerceIn(0f, 1f); invalidate() }
        var isScrubbing = false
        var onSeek: ((Float) -> Unit)? = null

        override fun onDraw(canvas: Canvas) {
            val barW = ui.px(4).toFloat()
            val gap = (width - barW * heights.size) / (heights.size - 1).coerceAtLeast(1)
            val activeCount = (heights.size * fraction).toInt()
            heights.forEachIndexed { i, h ->
                paint.color = if (i <= activeCount) glassDot else Color.argb(90, 221, 193, 181)
                val bh = (height * h).coerceAtLeast(ui.px(8).toFloat())
                val left = i * (barW + gap)
                val top = (height - bh) / 2f
                canvas.drawRoundRect(left, top, left + barW, top + bh, barW / 2f, barW / 2f, paint)
            }
        }

        override fun onTouchEvent(e: MotionEvent): Boolean {
            when (e.action) {
                MotionEvent.ACTION_DOWN -> isScrubbing = true
                MotionEvent.ACTION_MOVE -> fraction = e.x / width.coerceAtLeast(1)
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    isScrubbing = false
                    fraction = e.x / width.coerceAtLeast(1)
                    onSeek?.invoke(fraction)
                }
            }
            return true
        }
    }
}
