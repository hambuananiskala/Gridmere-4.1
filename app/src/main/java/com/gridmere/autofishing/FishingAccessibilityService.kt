package com.gridmere.autofishing

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.graphics.Path
import android.os.Handler
import android.os.Looper
import android.util.DisplayMetrics
import android.view.WindowManager
import android.view.accessibility.AccessibilityEvent
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.roundToInt

class FishingAccessibilityService : AccessibilityService() {
    companion object {
        @Volatile var instance: FishingAccessibilityService? = null
            private set
    }

    private val handler = Handler(Looper.getMainLooper())
    private val gestureBusy = AtomicBoolean(false)
    private var floating: FloatingPanel? = null
    private val overlayLoop = object : Runnable {
        override fun run() {
            floating?.update(gameForeground)
            handler.postDelayed(this, 350L)
        }
    }
    @Volatile private var direction: String? = null
    @Volatile private var gameForeground = false
    fun isGameForeground(): Boolean = gameForeground

    override fun onServiceConnected() {
        super.onServiceConnected()
        instance = this
        floating = FloatingPanel(this)
        handler.removeCallbacks(overlayLoop)
        handler.post(overlayLoop)
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        val e = event ?: return
        if (e.eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) {
            gameForeground = e.packageName?.toString() == "com.mokkigames.gridmere"
            if (!gameForeground) setDirection(null)
        }
    }
    override fun onInterrupt() = setDirection(null)

    override fun onDestroy() {
        handler.removeCallbacks(overlayLoop)
        floating?.hide()
        floating = null
        setDirection(null)
        if (instance === this) instance = null
        super.onDestroy()
    }

    fun tapPull(finishing: Boolean = false): Boolean {
        val prefs = getSharedPreferences(MainActivity.PREFS, MODE_PRIVATE)
        val key = if (finishing) "finish" else "strike"
        return tapPercent(
            prefs.getFloat("${key}_x", prefs.getFloat("pull_x", 50f)),
            prefs.getFloat("${key}_y", prefs.getFloat("pull_y", 90f)),
            90L
        )
    }

    fun setDirection(next: String?) {
        getSharedPreferences(MainActivity.PREFS, MODE_PRIVATE).edit().putString("direction", next).apply()
        if (next != "left" && next != "right") {
            direction = null
            handler.removeCallbacks(directionLoop)
            return
        }
        if (direction != next) {
            direction = next
            handler.removeCallbacks(directionLoop)
            handler.post(directionLoop)
        }
    }

    private val directionLoop = object : Runnable {
        override fun run() {
            val current = direction ?: return
            val prefs = getSharedPreferences(MainActivity.PREFS, MODE_PRIVATE)
            val x = if (current == "left") prefs.getFloat("left_x", 25f)
                    else prefs.getFloat("right_x", 75f)
            val y = if (current == "left") prefs.getFloat("left_y", 47f)
                    else prefs.getFloat("right_y", 47f)
            holdPercent(x, y, 150L)
            if (direction != null) handler.postDelayed(this, 155L)
        }
    }

    fun tapPercent(xPercent: Float, yPercent: Float, durationMs: Long = 90L): Boolean {
        val (width, height) = screenSize()
        val x = (width * (xPercent.coerceIn(0f, 100f) / 100f)).coerceIn(1f, (width - 1).toFloat())
        val y = (height * (yPercent.coerceIn(0f, 100f) / 100f)).coerceIn(1f, (height - 1).toFloat())
        return dispatchPoint(x, y, durationMs)
    }

    private fun holdPercent(xPercent: Float, yPercent: Float, durationMs: Long) {
        val (width, height) = screenSize()
        val x = (width * (xPercent.coerceIn(0f, 100f) / 100f)).coerceIn(1f, (width - 1).toFloat())
        val y = (height * (yPercent.coerceIn(0f, 100f) / 100f)).coerceIn(1f, (height - 1).toFloat())
        dispatchPoint(x, y, durationMs)
    }

    private fun dispatchPoint(x: Float, y: Float, durationMs: Long): Boolean {
        val prefs = getSharedPreferences(MainActivity.PREFS, MODE_PRIVATE)
        if (!gameForeground || !prefs.getBoolean("auto_enabled", false) ||
            !prefs.getBoolean("capture_active", false)) return false
        if (floating?.isCalibrating() == true || floating?.covers(x, y) == true) return false
        if (!gestureBusy.compareAndSet(false, true)) return false
        val path = Path().apply { moveTo(x, y) }
        val gesture = GestureDescription.Builder()
            .addStroke(GestureDescription.StrokeDescription(path, 0L, durationMs.coerceAtLeast(60L)))
            .build()
        val accepted = dispatchGesture(gesture, object : GestureResultCallback() {
            override fun onCompleted(gestureDescription: GestureDescription?) {
                gestureBusy.set(false)
            }
            override fun onCancelled(gestureDescription: GestureDescription?) {
                gestureBusy.set(false)
            }
        }, handler)
        if (!accepted) gestureBusy.set(false)
        return accepted
    }

    @Suppress("DEPRECATION")
    internal fun screenSize(): Pair<Int, Int> {
        return if (android.os.Build.VERSION.SDK_INT >= 30) {
            val bounds = (getSystemService(WINDOW_SERVICE) as WindowManager).currentWindowMetrics.bounds
            bounds.width() to bounds.height()
        } else {
            val metrics = DisplayMetrics()
            (getSystemService(WINDOW_SERVICE) as WindowManager).defaultDisplay.getRealMetrics(metrics)
            metrics.widthPixels to metrics.heightPixels
        }
    }
}
