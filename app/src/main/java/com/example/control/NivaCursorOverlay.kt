package com.example.control

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.view.animation.AccelerateDecelerateInterpolator
import android.widget.LinearLayout
import android.widget.TextView
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume

/**
 * Renders NIVA's live glowing AI cursor and a compact floating status/stop pill
 * above all apps using TYPE_ACCESSIBILITY_OVERLAY (requires no extra SYSTEM_ALERT_WINDOW permission).
 */
class NivaCursorOverlay(
    private val context: Context,
    private val windowManager: WindowManager,
    private val onStopRequested: () -> Unit
) {
    private val mainHandler = Handler(Looper.getMainLooper())
    private var cursorCanvasView: CursorCanvasView? = null
    private var statusBannerView: LinearLayout? = null
    private var statusTextView: TextView? = null
    private var isShown = false

    private var currentX = 540f
    private var currentY = 960f

    private val autoHideRunnable = Runnable { hideInternal() }

    fun show(statusText: String) {
        mainHandler.post {
            mainHandler.removeCallbacks(autoHideRunnable)
            ensureViewsAttached()
            statusTextView?.text = statusText
            cursorCanvasView?.visibility = View.VISIBLE
            statusBannerView?.visibility = View.VISIBLE
            isShown = true
        }
    }

    fun updateStatus(statusText: String) {
        mainHandler.post {
            if (!isShown) {
                ensureViewsAttached()
                isShown = true
            }
            statusTextView?.text = statusText
        }
    }

    fun scheduleHide(delayMs: Long = 1_600L) {
        mainHandler.post {
            mainHandler.removeCallbacks(autoHideRunnable)
            mainHandler.postDelayed(autoHideRunnable, delayMs)
        }
    }

    fun hideNow() {
        mainHandler.post {
            mainHandler.removeCallbacks(autoHideRunnable)
            hideInternal()
        }
    }

    suspend fun animateMoveAndClick(targetX: Float, targetY: Float, statusText: String? = null) {
        animateMoveTo(targetX, targetY, statusText, durationMs = 340L)
        triggerClickPulse()
    }

    suspend fun animateMoveTo(
        targetX: Float,
        targetY: Float,
        statusText: String? = null,
        durationMs: Long = 340L
    ) = suspendCancellableCoroutine { cont ->
        mainHandler.post {
            mainHandler.removeCallbacks(autoHideRunnable)
            ensureViewsAttached()
            isShown = true
            cursorCanvasView?.visibility = View.VISIBLE
            statusBannerView?.visibility = View.VISIBLE
            if (!statusText.isNullOrBlank()) {
                statusTextView?.text = statusText
            }

            val startX = currentX
            val startY = currentY
            val animator = ValueAnimator.ofFloat(0f, 1f).apply {
                duration = durationMs
                interpolator = AccelerateDecelerateInterpolator()
                addUpdateListener { anim ->
                    val f = anim.animatedValue as Float
                    currentX = startX + (targetX - startX) * f
                    currentY = startY + (targetY - startY) * f
                    cursorCanvasView?.updatePointer(currentX, currentY)
                }
            }
            animator.addListener(object : android.animation.AnimatorListenerAdapter() {
                override fun onAnimationEnd(animation: android.animation.Animator) {
                    if (cont.isActive) cont.resume(Unit)
                }

                override fun onAnimationCancel(animation: android.animation.Animator) {
                    if (cont.isActive) cont.resume(Unit)
                }
            })
            cont.invokeOnCancellation {
                mainHandler.post { animator.cancel() }
            }
            animator.start()
        }
    }

    suspend fun triggerClickPulse() = suspendCancellableCoroutine { cont ->
        mainHandler.post {
            val view = cursorCanvasView
            if (view == null) {
                if (cont.isActive) cont.resume(Unit)
                return@post
            }
            val pulseAnim = ValueAnimator.ofFloat(0f, 1f).apply {
                duration = 260L
                addUpdateListener { anim ->
                    view.updateRipple(anim.animatedValue as Float)
                }
            }
            pulseAnim.addListener(object : android.animation.AnimatorListenerAdapter() {
                override fun onAnimationEnd(animation: android.animation.Animator) {
                    view.updateRipple(0f)
                    if (cont.isActive) cont.resume(Unit)
                }

                override fun onAnimationCancel(animation: android.animation.Animator) {
                    view.updateRipple(0f)
                    if (cont.isActive) cont.resume(Unit)
                }
            })
            cont.invokeOnCancellation {
                mainHandler.post { pulseAnim.cancel() }
            }
            pulseAnim.start()
        }
    }

    private fun ensureViewsAttached() {
        if (cursorCanvasView == null) {
            val dm = context.resources.displayMetrics
            currentX = dm.widthPixels * 0.5f
            currentY = dm.heightPixels * 0.5f

            val canvasView = CursorCanvasView(context).apply {
                updatePointer(currentX, currentY)
            }
            val cursorParams = WindowManager.LayoutParams(
                WindowManager.LayoutParams.MATCH_PARENT,
                WindowManager.LayoutParams.MATCH_PARENT,
                WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                    WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                    WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                    WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
                PixelFormat.TRANSLUCENT
            )
            runCatching {
                windowManager.addView(canvasView, cursorParams)
                cursorCanvasView = canvasView
            }.onFailure {
                Log.e(TAG, "Failed to attach cursor overlay canvas", it)
            }
        }

        if (statusBannerView == null) {
            val banner = buildStatusBanner()
            val bannerParams = WindowManager.LayoutParams(
                WindowManager.LayoutParams.WRAP_CONTENT,
                WindowManager.LayoutParams.WRAP_CONTENT,
                WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                    WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
                PixelFormat.TRANSLUCENT
            ).apply {
                gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
                y = dp(42)
            }
            runCatching {
                windowManager.addView(banner, bannerParams)
                statusBannerView = banner
            }.onFailure {
                Log.e(TAG, "Failed to attach cursor status pill", it)
            }
        }
    }

    private fun buildStatusBanner(): LinearLayout {
        val bg = GradientDrawable().apply {
            setColor(Color.parseColor("#E6131024"))
            cornerRadius = dp(24).toFloat()
            setStroke(dp(1), Color.parseColor("#AA38F2FF"))
        }

        val container = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = bg
            setPadding(dp(14), dp(8), dp(10), dp(8))
        }

        val dot = View(context).apply {
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(Color.parseColor("#38F2FF"))
            }
        }
        container.addView(dot, LinearLayout.LayoutParams(dp(9), dp(9)).apply {
            marginEnd = dp(8)
        })

        val label = TextView(context).apply {
            text = "NIVA कर्सर सक्रिय"
            setTextColor(Color.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f)
            maxLines = 1
        }
        statusTextView = label
        container.addView(label, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.WRAP_CONTENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply {
            marginEnd = dp(10)
        })

        val stopBg = GradientDrawable().apply {
            setColor(Color.parseColor("#33FF5CA8"))
            cornerRadius = dp(14).toFloat()
            setStroke(dp(1), Color.parseColor("#FFFF5CA8"))
        }
        val stopButton = TextView(context).apply {
            text = "रोकें"
            setTextColor(Color.parseColor("#FFFF9CC8"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            background = stopBg
            setPadding(dp(10), dp(5), dp(10), dp(5))
            contentDescription = "Stop NIVA cursor control"
            setOnClickListener {
                onStopRequested()
                hideNow()
            }
        }
        container.addView(stopButton)

        return container
    }

    private fun hideInternal() {
        isShown = false
        cursorCanvasView?.let { v ->
            runCatching { windowManager.removeView(v) }
            cursorCanvasView = null
        }
        statusBannerView?.let { v ->
            runCatching { windowManager.removeView(v) }
            statusBannerView = null
            statusTextView = null
        }
    }

    private fun dp(value: Int): Int = (value * context.resources.displayMetrics.density).toInt()

    private class CursorCanvasView(context: Context) : View(context) {
        private val density = context.resources.displayMetrics.density
        private var px = 400f
        private var py = 700f
        private var rippleProgress = 0f

        private val haloPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#5538F2FF")
            style = Paint.Style.FILL
        }
        private val pointerFillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#FF38F2FF")
            style = Paint.Style.FILL
        }
        private val pointerStrokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            style = Paint.Style.STROKE
            strokeWidth = 2.2f * density
            strokeJoin = Paint.Join.ROUND
        }
        private val ripplePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#FFFF5CA8")
            style = Paint.Style.STROKE
            strokeWidth = 3f * density
        }

        private val pointerPath = Path()

        fun updatePointer(x: Float, y: Float) {
            px = x
            py = y
            invalidate()
        }

        fun updateRipple(progress: Float) {
            rippleProgress = progress
            invalidate()
        }

        override fun onDraw(canvas: Canvas) {
            super.onDraw(canvas)

            // Soft cyan ambient glow at cursor tip
            canvas.drawCircle(px, py, 16f * density, haloPaint)

            // Click ripple animation
            if (rippleProgress > 0f) {
                val radius = (10f + 34f * rippleProgress) * density
                ripplePaint.alpha = ((1f - rippleProgress) * 230).toInt().coerceIn(0, 255)
                canvas.drawCircle(px, py, radius, ripplePaint)
            }

            // Crisp glowing AI arrow cursor pointing at (px, py)
            val s = density
            pointerPath.reset()
            pointerPath.moveTo(px, py)
            pointerPath.lineTo(px + 20f * s, py + 15f * s)
            pointerPath.lineTo(px + 10.5f * s, py + 16.5f * s)
            pointerPath.lineTo(px + 14.5f * s, py + 26.5f * s)
            pointerPath.lineTo(px + 9.5f * s, py + 28.5f * s)
            pointerPath.lineTo(px + 5.5f * s, py + 18.5f * s)
            pointerPath.lineTo(px + 0f, py + 24f * s)
            pointerPath.close()

            canvas.drawPath(pointerPath, pointerFillPaint)
            canvas.drawPath(pointerPath, pointerStrokePaint)
        }
    }

    private companion object {
        const val TAG = "NivaCursorOverlay"
    }
}
