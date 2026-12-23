package dev.caraalink.video

import android.app.Presentation
import android.content.ComponentName
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.media.MediaMetadata
import android.media.browse.MediaBrowser
import android.media.session.MediaController
import android.media.session.PlaybackState
import android.os.Bundle
import android.os.SystemClock
import android.view.Display
import android.view.Gravity
import android.view.View
import android.view.View.MeasureSpec
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.TextView
import dev.caraalink.R

/**
 * Car-screen Metrolist player. Talks to the installed Metrolist app via
 * MediaBrowser / MediaController — no screen capture.
 *
 * Layout inspired by a dark glassmorphic “now playing” card:
 * album art left, title / artist / seek / transport right,
 * library grid underneath in two rows of three.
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
    private lateinit var progress: SeekBar
    private lateinit var timeStart: TextView
    private lateinit var timeEnd: TextView
    private lateinit var screen: LinearLayout
    private lateinit var list: LinearLayout
    private lateinit var nowPlayingLabel: TextView
    private val ui by lazy { CarUi(context) }

    private val tick = object : Runnable {
        override fun run() {
            val state = controller?.playbackState
            val total = controller?.metadata?.getLong(MediaMetadata.METADATA_KEY_DURATION) ?: 0L
            if (state != null && total > 0 && !progress.isPressed) {
                var now = state.position
                if (state.state == PlaybackState.STATE_PLAYING) {
                    now += ((SystemClock.elapsedRealtime() - state.lastPositionUpdateTime) * state.playbackSpeed).toLong()
                }
                now = now.coerceIn(0L, total)
                progress.max = (total / 1000).toInt().coerceAtLeast(1)
                progress.progress = (now / 1000).toInt()
                timeStart.text = clock(now)
                timeEnd.text = clock(total)
            }
            progress.postDelayed(this, 1000)
        }
    }

    private fun clock(ms: Long) = "%d:%02d".format(ms / 60000, ms / 1000 % 60)

    private val callback = object : MediaController.Callback() {
        override fun onMetadataChanged(metadata: MediaMetadata?) = render()
        override fun onPlaybackStateChanged(state: PlaybackState?) = render()
    }

  
override fun onCreate(savedInstanceState: Bundle?) {
    super.onCreate(savedInstanceState)

    // Top bar.
    val top = LinearLayout(context).apply {
        gravity = Gravity.CENTER_VERTICAL

        addView(
            image(R.drawable.ic_ui_note, ui.primary),
            LinearLayout.LayoutParams(ui.px(22), ui.px(22))
        )

        addView(
            ui.text("Metrolist", 18, ui.onSurface, ui.headline).apply {
                setPadding(ui.px(8), 0, ui.px(8), 0)
            }
        )

        addView(
            ui.text("· Media Session", 12, ui.variant, ui.mono),
            LinearLayout.LayoutParams(0, -2, 1f)
        )

        addView(LinearLayout(context).apply {
            gravity = Gravity.CENTER_VERTICAL
            background = ui.ripple(ui.high, 999)
            setPadding(ui.px(12), ui.px(10), ui.px(20), ui.px(10))

            addView(
                image(R.drawable.ic_ui_back, ui.onSurface),
                LinearLayout.LayoutParams(ui.px(22), ui.px(22))
            )

            addView(ui.text("Home", 15, ui.onSurface, ui.strong))
            setOnClickListener { onBack() }
        })
    }

    // Now playing album artwork.
    art = ImageView(context).apply {
        scaleType = ImageView.ScaleType.CENTER_CROP
        background = ui.shape(ui.high, 20, true)
        clipToOutline = true
    }

    val artBox = object : FrameLayout(context) {
        override fun onMeasure(w: Int, h: Int) {
            super.onMeasure(w, h)
            val side = minOf(measuredWidth, measuredHeight, ui.px(320))
            val exact = MeasureSpec.makeMeasureSpec(side, MeasureSpec.EXACTLY)
            art.measure(exact, exact)
        }
    }.apply {
        addView(art, FrameLayout.LayoutParams(-1, -1, Gravity.CENTER))
    }

    // Song information.
    song = ui.text("Connecting...", 28, ui.onSurface, ui.headline).apply {
        maxLines = 1
        ellipsize = android.text.TextUtils.TruncateAt.END
    }

    artist = ui.text("", 15, ui.variant, ui.body).apply {
        maxLines = 2
    }

    // Playback progress.
    progress = SeekBar(context).apply {
        progressTintList = ColorStateList.valueOf(ui.accent)
        progressBackgroundTintList = ColorStateList.valueOf(ui.highest)
        thumbTintList = ColorStateList.valueOf(ui.accent)
        setPadding(ui.px(8), ui.px(8), ui.px(8), ui.px(8))

        setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(
                bar: SeekBar,
                value: Int,
                fromUser: Boolean
            ) {}

            override fun onStartTrackingTouch(bar: SeekBar) {}

            override fun onStopTrackingTouch(bar: SeekBar) {
                controller?.transportControls?.seekTo(
                    bar.progress * 1000L
                )
            }
        })
    }

    timeStart = ui.text("0:00", 12, ui.variant, ui.mono)
    timeEnd = ui.text("0:00", 12, ui.variant, ui.mono)

    // Play / Pause button.
    playButton = circle(
        R.drawable.ic_player_play,
        ui.accent,
        ui.onAccent
    ) {
        val c = controller ?: return@circle

        if (c.playbackState?.state == PlaybackState.STATE_PLAYING) {
            c.transportControls.pause()
        } else {
            c.transportControls.play()
        }
    }

    fun round(size: Int) = LinearLayout.LayoutParams(
        ui.px(size),
        ui.px(size)
    ).apply {
        marginEnd = ui.px(16)
    }

    // Now playing details.
    val details = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        gravity = Gravity.CENTER_VERTICAL

        // This is the existing label.
        addView(
            ui.text("NOW PLAYING", 12, ui.primary, ui.mono)
        )

        addView(
            song,
            LinearLayout.LayoutParams(-1, -2).apply {
                topMargin = ui.px(6)
            }
        )

        addView(
            artist,
            LinearLayout.LayoutParams(-1, -2).apply {
                topMargin = ui.px(4)
            }
        )

        addView(
            progress,
            LinearLayout.LayoutParams(-1, -2).apply {
                topMargin = ui.px(12)
            }
        )

        addView(LinearLayout(context).apply {
            addView(timeStart, LinearLayout.LayoutParams(0, -2, 1f))
            addView(timeEnd)
        })

        addView(LinearLayout(context).apply {
            gravity = Gravity.CENTER_VERTICAL

            addView(
                circle(
                    R.drawable.ic_player_prev,
                    ui.high,
                    ui.onSurface
                ) {
                    controller?.transportControls?.skipToPrevious()
                },
                round(56)
            )

            addView(playButton, round(64))

            addView(
                circle(
                    R.drawable.ic_player_next,
                    ui.high,
                    ui.onSurface
                ) {
                    controller?.transportControls?.skipToNext()
                },
                round(56)
            )
        }, LinearLayout.LayoutParams(-1, -2).apply {
            topMargin = ui.px(16)
        })
    }

    // Main glass player card.
    val card = LinearLayout(context).apply {
        background = ui.shape(ui.card, 24, true)
        setPadding(
            ui.px(32),
            ui.px(24),
            ui.px(32),
            ui.px(24)
        )

        addView(
            artBox,
            LinearLayout.LayoutParams(0, -1, 4f)
        )

        addView(
            details,
            LinearLayout.LayoutParams(0, -1, 8f).apply {
                marginStart = ui.px(32)
            }
        )
    }

    // Library grid.
    list = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
    }

    // Main screen.
    screen = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        background = ambient(ui.highest)

        setPadding(
            ui.px(28),
            ui.px(20),
            ui.px(28),
            ui.px(20)
        )

        addView(top)

        addView(
            card,
            LinearLayout.LayoutParams(-1, 0, 1f).apply {
                setMargins(0, ui.px(16), 0, ui.px(8))
            }
        )

        // Two rows of three; longer folders scroll.
        addView(
            ScrollView(context).apply {
                isVerticalScrollBarEnabled = false
                addView(list)
            },
            LinearLayout.LayoutParams(-1, ui.px(160))
        )
    }

    setContentView(screen)
}


    override fun onStart() {
        super.onStart()
        progress.post(tick)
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
                artist.text = "Check that Metrolist is installed and running"
            }
        }, Bundle().apply {
            // Prefer six top-level items (Home, History, Liked, Downloads, Top 100, Library).
            putInt("androidx.media.MediaBrowserCompat.Extras.KEY_ROOT_CHILDREN_LIMIT", 6)
        }).also { it.connect() }
    }

    override fun onStop() {
        progress.removeCallbacks(tick)
        controller?.unregisterCallback(callback)
        controller = null
        browser?.disconnect()
        browser = null
        super.onStop()
    }

    /** Lists one folder of Metrolist's library (playlists, songs, ...). */
    private fun open(id: String) {
        val b = browser ?: return
        parentId?.let { b.unsubscribe(it) }
        parentId = id
        b.subscribe(id, object : MediaBrowser.SubscriptionCallback() {
            override fun onChildrenLoaded(loaded: String, children: MutableList<MediaBrowser.MediaItem>) {
                if (loaded != parentId) return
                list.removeAllViews()
                val buttons = ArrayList<android.view.View>()
                if (path.isNotEmpty()) {
                    buttons.add(entry("Back", R.drawable.ic_ui_back) { open(path.removeAt(path.lastIndex)) })
                }
                for (item in children) {
                    val glyph = if (item.isBrowsable) R.drawable.ic_ui_folder else R.drawable.ic_ui_note
                    buttons.add(entry(item.description.title?.toString() ?: "Untitled", glyph) {
                        val mediaId = item.mediaId ?: return@entry
                        if (item.isBrowsable) {
                            path.add(id)
                            open(mediaId)
                        } else {
                            controller?.transportControls?.playFromMediaId(mediaId, null)
                        }
                    })
                }
                buttons.chunked(3).forEach { group ->
                    val row = LinearLayout(context)
                    for (i in 0 until 3) {
                        row.addView(group.getOrNull(i) ?: android.view.View(context),
                            LinearLayout.LayoutParams(0, ui.px(64), 1f).apply { setMargins(ui.px(8), ui.px(8), ui.px(8), ui.px(8)) })
                    }
                    list.addView(row)
                }
                if (children.isEmpty()) {
                    list.addView(ui.text("Nothing here. Check that SEGAKLINK has notification access.", 15, ui.variant, ui.body))
                }
            }
        })
    }

    private fun render() {
        val data = controller?.metadata
        val state = controller?.playbackState
        song.text = data?.getString(MediaMetadata.METADATA_KEY_TITLE) ?: "Pick a song"
        // Show Metrolist's own error, if it reports one.
        artist.text = if (state?.state == PlaybackState.STATE_ERROR) state.errorMessage ?: "Metrolist could not play this"
            else data?.getString(MediaMetadata.METADATA_KEY_ARTIST).orEmpty()
        val cover = data?.getBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART) ?: data?.getBitmap(MediaMetadata.METADATA_KEY_ART)
        art.setImageBitmap(cover)
        if (cover != null) screen.background = ambient(Bitmap.createScaledBitmap(cover, 1, 1, true).getPixel(0, 0))
        playButton.setImageResource(
            if (state?.state == PlaybackState.STATE_PLAYING) R.drawable.ic_player_pause else R.drawable.ic_player_play
        )
    }

    /** Soft tint from the top right, fading into the dark surface. */
    private fun ambient(color: Int) = GradientDrawable(
        GradientDrawable.Orientation.TR_BL,
        intArrayOf(Color.rgb((Color.red(color) + 42) / 3, (Color.green(color) + 24) / 3, (Color.blue(color) + 16) / 3) or 0xFF000000.toInt(), ui.surface, ui.surface),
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

    private fun entry(label: String, glyph: Int, onTap: () -> Unit) = LinearLayout(context).apply {
        gravity = Gravity.CENTER_VERTICAL
        background = ui.ripple(ui.high, 16, true)
        setPadding(ui.px(16), 0, ui.px(16), 0)
        addView(image(glyph, ui.primary), LinearLayout.LayoutParams(ui.px(22), ui.px(22)).apply { marginEnd = ui.px(8) })
        addView(ui.text(label, 15, ui.onSurface, ui.strong).apply {
            maxLines = 1
            ellipsize = android.text.TextUtils.TruncateAt.END
        })
        setOnClickListener { onTap() }
    }
}
