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
    private lateinit var nowPlayingLabel: TextView
    private lateinit var song: TextView
    private lateinit var artist: TextView
    private lateinit var playButton: ImageView
    private lateinit var progress: SeekBar
    private lateinit var timeStart: TextView
    private lateinit var timeEnd: TextView
    private lateinit var screen: FrameLayout
    private lateinit var card: LinearLayout
    private lateinit var list: LinearLayout

    // Deep charcoal + warm accent, matching the reference mood.
    private val surface = Color.parseColor("#0C0C0E")
    private val cardFill = Color.parseColor("#1A1A1E")
    private val onSurface = Color.parseColor("#F5F3F0")
    private val muted = Color.parseColor("#9A9590")
    private val accent = Color.parseColor("#FF8A4C")
    private val glassStroke = Color.argb(40, 255, 255, 255)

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

        art = ImageView(context).apply {
            scaleType = ImageView.ScaleType.CENTER_CROP
            background = shape(0x22FFFFFF, 20)
            clipToOutline = true
            outlineProvider = android.view.ViewOutlineProvider.BACKGROUND
        }

        nowPlayingLabel = text("Now playing", 11f, muted).apply {
            letterSpacing = 0.04f
        }
        song = text("Connecting to Metrolist…", 22f, onSurface).apply {
            maxLines = 2
            typeface = android.graphics.Typeface.create("sans-serif-medium", android.graphics.Typeface.NORMAL)
        }
        artist = text("", 14f, muted)

        playButton = circleIcon(R.drawable.ic_player_play, accent, onSurface) {
            val c = controller ?: return@circleIcon
            if (c.playbackState?.state == PlaybackState.STATE_PLAYING) c.transportControls.pause()
            else c.transportControls.play()
        }

        timeStart = text("0:00", 11f, muted)
        timeEnd = text("0:00", 11f, muted)

        progress = SeekBar(context).apply {
            progressTintList = ColorStateList.valueOf(accent)
            progressBackgroundTintList = ColorStateList.valueOf(Color.argb(60, 255, 255, 255))
            thumbTintList = ColorStateList.valueOf(onSurface)
            splitTrack = false
            setPadding(0, 0, 0, 0)
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(bar: SeekBar, value: Int, fromUser: Boolean) {}
                override fun onStartTrackingTouch(bar: SeekBar) {}
                override fun onStopTrackingTouch(bar: SeekBar) {
                    controller?.transportControls?.seekTo(bar.progress * 1000L)
                }
            })
        }

        // Transport: prev · play · next
        val controls = LinearLayout(context).apply {
            gravity = Gravity.CENTER_VERTICAL
            orientation = LinearLayout.HORIZONTAL
            addView(icon(R.drawable.ic_player_prev, onSurface) {
                controller?.transportControls?.skipToPrevious()
            }, size(48, 48))
            addView(playButton, size(58, 58).apply { setMargins(dp(14), 0, dp(14), 0) })
            addView(icon(R.drawable.ic_player_next, onSurface) {
                controller?.transportControls?.skipToNext()
            }, size(48, 48))
        }

        // Right-hand column: labels + seek + transport
        val details = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_VERTICAL
            addView(nowPlayingLabel)
            addView(song, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(2) })
            addView(artist, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(2) })

            val seekRow = LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                addView(progress, LinearLayout.LayoutParams(-1, dp(28)))
                addView(LinearLayout(context).apply {
                    orientation = LinearLayout.HORIZONTAL
                    addView(timeStart, LinearLayout.LayoutParams(0, -2, 1f))
                    addView(timeEnd)
                })
            }
            addView(seekRow, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(10) })
            addView(controls, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(8) })
        }

        // Top player card: art | details
        val playerRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(16), dp(14), dp(16), dp(14))
            background = glassCard(cardFill, 24)

            addView(object : FrameLayout(context) {
                override fun onMeasure(w: Int, h: Int) {
                    val side = minOf(
                        MeasureSpec.getSize(h).takeIf { it > 0 } ?: dp(140),
                        (context.resources.displayMetrics.widthPixels * 0.32f).toInt()
                    ).coerceAtLeast(dp(100))
                    val exact = MeasureSpec.makeMeasureSpec(side, MeasureSpec.EXACTLY)
                    super.onMeasure(exact, exact)
                }
            }.apply {
                addView(art, FrameLayout.LayoutParams(-1, -1))
            })

            addView(details, LinearLayout.LayoutParams(0, -1, 1f).apply {
                marginStart = dp(18)
            })
        }

        list = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }

        // Back / Home chip in the corner
        val backChip = text("‹  Home", 13f, onSurface).apply {
            setPadding(dp(14), dp(8), dp(14), dp(8))
            background = ripple(0x22FFFFFF, 20)
            setOnClickListener { onBack() }
        }

        card = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(10), dp(16), dp(12))
            addView(LinearLayout(context).apply {
                gravity = Gravity.END
                addView(backChip)
            })
            addView(playerRow, LinearLayout.LayoutParams(-1, 0, 1.6f).apply {
                topMargin = dp(6)
            })
            addView(ScrollView(context).apply {
                isVerticalScrollBarEnabled = false
                overScrollMode = View.OVER_SCROLL_NEVER
                addView(list)
            }, LinearLayout.LayoutParams(-1, 0, 1f).apply { topMargin = dp(12) })
        }

        screen = FrameLayout(context).apply {
            setBackgroundColor(surface)
            addView(card, FrameLayout.LayoutParams(-1, -1))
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
                nowPlayingLabel.text = "Error"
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

    /** Lists one folder of Metrolist’s library. */
    private fun open(id: String) {
        val b = browser ?: return
        parentId?.let { b.unsubscribe(it) }
        parentId = id
        b.subscribe(id, object : MediaBrowser.SubscriptionCallback() {
            override fun onChildrenLoaded(loaded: String, children: MutableList<MediaBrowser.MediaItem>) {
                if (loaded != parentId) return
                list.removeAllViews()
                val buttons = ArrayList<TextView>()
                if (path.isNotEmpty()) {
                    buttons.add(menuButton("‹ Back") { open(path.removeAt(path.lastIndex)) })
                }
                for (item in children) {
                    buttons.add(menuButton(item.description.title?.toString() ?: "Untitled") {
                        val mediaId = item.mediaId ?: return@menuButton
                        if (item.isBrowsable) {
                            path.add(id)
                            open(mediaId)
                        } else {
                            controller?.transportControls?.playFromMediaId(mediaId, null)
                        }
                    })
                }
                buttons.chunked(3).forEach { group ->
                    val line = LinearLayout(context)
                    group.forEach {
                        line.addView(it, LinearLayout.LayoutParams(0, dp(52), 1f).apply {
                            setMargins(dp(4), dp(4), dp(4), dp(4))
                        })
                    }
                    // Pad incomplete last row so columns stay aligned.
                    repeat(3 - group.size) {
                        line.addView(View(context), LinearLayout.LayoutParams(0, dp(52), 1f).apply {
                            setMargins(dp(4), dp(4), dp(4), dp(4))
                        })
                    }
                    list.addView(line)
                }
                if (children.isEmpty()) {
                    list.addView(text(
                        "Nothing here. Grant SEGAKLINK notification access so it can browse Metrolist.",
                        14f, muted
                    ).apply { gravity = Gravity.CENTER; setPadding(dp(8), dp(16), dp(8), dp(8)) })
                }
            }
        })
    }

    private fun render() {
        val data = controller?.metadata
        val title = data?.getString(MediaMetadata.METADATA_KEY_TITLE) ?: "Pick a song"
        song.text = title
        artist.text = data?.getString(MediaMetadata.METADATA_KEY_ARTIST).orEmpty()
        nowPlayingLabel.text = if (data != null) "Now playing" else "Metrolist"

        val cover = data?.getBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART)
            ?: data?.getBitmap(MediaMetadata.METADATA_KEY_ART)
        art.setImageBitmap(cover)

        // Warm ambient glow from the cover’s average colour.
        if (cover != null) {
            val avg = Bitmap.createScaledBitmap(cover, 1, 1, true).getPixel(0, 0)
            screen.background = glow(avg)
        }

        val playing = controller?.playbackState?.state == PlaybackState.STATE_PLAYING
        playButton.setImageResource(
            if (playing) R.drawable.ic_player_pause else R.drawable.ic_player_play
        )
    }

    // ── visual helpers ──────────────────────────────────────────────────────

    private fun glow(color: Int) = GradientDrawable(
        GradientDrawable.Orientation.TR_BL,
        intArrayOf(
            Color.rgb(Color.red(color) / 2, Color.green(color) / 2, Color.blue(color) / 2),
            surface,
            surface
        )
    )

    private fun glassCard(fill: Int, radiusDp: Int) = GradientDrawable().apply {
        setColor(fill)
        cornerRadius = dp(radiusDp).toFloat()
        setStroke(dp(1), glassStroke)
    }

    private fun dp(value: Int) = (value * context.resources.displayMetrics.density).toInt()

    private fun size(w: Int, h: Int) = LinearLayout.LayoutParams(dp(w), dp(h))

    private fun shape(color: Int, radius: Int) = GradientDrawable().apply {
        setColor(color)
        cornerRadius = dp(radius).toFloat()
    }

    private fun ripple(fill: Int, radius: Int) =
        RippleDrawable(ColorStateList.valueOf(0x33FFFFFF), shape(fill, radius), null)

    private fun text(value: String, sizeSp: Float, color: Int) = TextView(context).apply {
        text = value
        textSize = sizeSp
        setTextColor(color)
        maxLines = 1
        ellipsize = android.text.TextUtils.TruncateAt.END
    }

    /** Rounded menu pill used in the library grid. */
    private fun menuButton(label: String, onTap: () -> Unit) = TextView(context).apply {
        text = label
        textSize = 14f
        setTextColor(onSurface)
        gravity = Gravity.CENTER
        maxLines = 1
        ellipsize = android.text.TextUtils.TruncateAt.END
        setPadding(dp(8), 0, dp(8), 0)
        background = RippleDrawable(
            ColorStateList.valueOf(0x33FFFFFF),
            shape(Color.argb(28, 255, 255, 255), 16),
            null
        )
        setOnClickListener { onTap() }
    }

    private fun icon(res: Int, tint: Int, onTap: () -> Unit) = ImageView(context).apply {
        setImageResource(res)
        setColorFilter(tint)
        setPadding(dp(10), dp(10), dp(10), dp(10))
        background = ripple(0x00000000, 28)
        setOnClickListener { onTap() }
        isClickable = true
    }

    /** Filled circular play/pause button. */
    private fun circleIcon(res: Int, fill: Int, tint: Int, onTap: () -> Unit) = ImageView(context).apply {
        setImageResource(res)
        setColorFilter(tint)
        setPadding(dp(14), dp(14), dp(14), dp(14))
        background = RippleDrawable(
            ColorStateList.valueOf(0x44FFFFFF),
            shape(fill, 29),
            null
        )
        setOnClickListener { onTap() }
        isClickable = true
    }
}
