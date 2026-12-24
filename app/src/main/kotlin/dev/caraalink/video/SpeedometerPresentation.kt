package dev.caraalink.video

import android.Manifest
import android.app.Presentation
import android.content.Context
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.Display
import android.view.Gravity
import android.widget.LinearLayout

/** Page 2: GPS speed, trip distance and top speed. */
class SpeedometerPresentation(
    context: Context,
    display: Display,
    private val onBack: () -> Unit,
) : Presentation(context, display) {
    // Kept while the app runs, so leaving the page does not clear the trip.
    private companion object {
        var tripMetres = 0f
        var topSpeed = 0
    }

    private val ui by lazy { CarUi(context) }
    private val speed by lazy { ui.text("--", 240, ui.primary, ui.display) }
    private val note by lazy { ui.text("Waiting for GPS", 18, ui.variant, ui.body) }
    private val trip by lazy { ui.text("", 28, ui.onSurface, ui.headline) }
    private val manager by lazy { context.getSystemService(LocationManager::class.java) }
    private val handler = Handler(Looper.getMainLooper())
    private var last: Location? = null

    // No fresh fix for 5 seconds: do not leave an old speed on screen.
    private val stale = Runnable {
        speed.text = "--"
        note.text = "GPS signal lost"
        last = null
    }

    private val listener = object : LocationListener {
        override fun onLocationChanged(location: Location) {
            if (!location.hasSpeed()) return
            val kmh = (location.speed * 3.6f).toInt()
            speed.text = kmh.toString()
            note.text = "km/h"
            // Count distance only while moving with a good fix.
            if (location.accuracy <= 30f && location.speed > 1f) {
                last?.let { tripMetres += it.distanceTo(location) }
                topSpeed = maxOf(topSpeed, kmh)
            }
            last = location
            showTrip()
            handler.removeCallbacks(stale)
            handler.postDelayed(stale, 5000)
        }

        override fun onStatusChanged(provider: String?, status: Int, extras: Bundle?) {}
        override fun onProviderEnabled(provider: String) {}
        override fun onProviderDisabled(provider: String) {
            note.text = "Turn on Location on the phone"
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        fun chip(label: String, onTap: () -> Unit) = ui.text(label, 18, ui.onSurface, ui.strong).apply {
            background = ui.ripple(ui.high, 999)
            setPadding(ui.px(28), ui.px(16), ui.px(28), ui.px(16))
            setOnClickListener { onTap() }
        }
        setContentView(LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setBackgroundColor(ui.surface)
            setPadding(ui.px(28), ui.px(28), ui.px(28), ui.px(28))
            addView(LinearLayout(context).apply {
                addView(chip("Home") { onBack() })
                addView(android.view.View(context), LinearLayout.LayoutParams(0, 1, 1f))
                addView(chip("Reset trip") {
                    tripMetres = 0f
                    topSpeed = 0
                    showTrip()
                })
            }, LinearLayout.LayoutParams(-1, -2))
            addView(LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER
                addView(speed.apply { gravity = Gravity.CENTER })
                addView(note.apply { gravity = Gravity.CENTER })
            }, LinearLayout.LayoutParams(-1, 0, 1f))
            addView(trip)
        })
        showTrip()
    }

    override fun onStart() {
        super.onStart()
        if (context.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) != PackageManager.PERMISSION_GRANTED) {
            note.text = "Allow Location for SEGAKLINK in phone settings"
            return
        }
        manager.requestLocationUpdates(LocationManager.GPS_PROVIDER, 1000L, 0f, listener, Looper.getMainLooper())
    }

    override fun onStop() {
        manager.removeUpdates(listener)
        handler.removeCallbacks(stale)
        last = null
        super.onStop()
    }

    private fun showTrip() {
        trip.text = "Trip %.1f km   ·   Top %d km/h".format(tripMetres / 1000f, topSpeed)
    }
}
