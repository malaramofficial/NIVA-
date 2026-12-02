package com.example.control

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.WindowInsets
import android.view.WindowManager
import android.view.animation.AccelerateDecelerateInterpolator
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.graphics.toColorInt
import com.example.R
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume
import kotlin.math.abs

/**
 * Renders NIVA's live glowing AI cursor and a compact floating status/stop pill
 * above all apps using TYPE_ACCESSIBILITY_OVERLAY (requires no extra SYSTEM_ALERT_WINDOW permission).
 * Reuses attached overlay windows via View.GONE/VISIBLE to avoid mid-frame surface teardown errors.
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
    private var activeMoveAnimator: ValueAnimator? = null
    private var activePulseAnimator: ValueAnimator? = null
    private var isShown = false
    private var isDestroyed = false

    private var currentX = 540f
    private var currentY = 960f

    private val autoHideRunnable = Runnable { hideInternal() }

    fun show(statusText: String) {
        mainHandler.post {
            if (isDestroyed) return@post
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
            if (isDestroyed) return@post
            mainHandler.removeCallbacks(autoHideRunnable)
            ensureViewsAttached()
            cursorCanvasView?.visibility = View.VISIBLE
            statusBannerView?.visibility = View.VISIBLE
            isShown = true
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

    fun destroy() {
        mainHandler.post {
            isDestroyed = true
            mainHandler.removeCallbacks(autoHideRunnable)
            cancelActiveAnimators()
            isShown = false
            cursorCanvasView?.let { v ->
                if (v.isAttachedToWindow) {
                    runCatching { windowManager.removeViewImmediate(v) }
                }
                cursorCanvasView = null
            }
            statusBannerView?.let { v ->
                if (v.isAttachedToWindow) {
                    runCatching { windowManager.removeViewImmediate(v) }
                }
                statusBannerView = null
                statusTextView = null
            }
        }
    }

    suspend fun animateMoveAndClick(targetX: Float, targetY: Float, statusText: String? = null) {
        animateMoveTo(targetX, targetY, statusText, durationMs = 280L)
        triggerClickPulse()
    }

    suspend fun animateMoveTo(
        targetX: Float,
        targetY: Float,
        statusText: String? = null,
        durationMs: Long = 280L
    ) = suspendCancellableCoroutine { cont ->
        mainHandler.post {
            if (isDestroyed) {
                if (cont.isActive) cont.resume(Unit)
                return@post
            }
            mainHandler.removeCallbacks(autoHideRunnable)
            ensureViewsAttached()
            isShown = true
            cursorCanvasView?.visibility = View.VISIBLE
            statusBannerView?.visibility = View.VISIBLE
            if (!statusText.isNullOrBlank()) {
                statusTextView?.text = statusText
            }

            activeMoveAnimator?.cancel()

            val dm = context.resources.displayMetrics
            val clampedX = targetX.coerceIn(0f, dm.widthPixels.toFloat().coerceAtLeast(1f))
            val clampedY = targetY.coerceIn(0f, dm.heightPixels.toFloat().coerceAtLeast(1f))

            val startX = currentX
            val startY = currentY
            if (abs(clampedX - startX) < 1f && abs(clampedY - startY) < 1f) {
                currentX = clampedX
                currentY = clampedY
                cursorCanvasView?.updatePointer(currentX, currentY)
                if (cont.isActive) cont.resume(Unit)
                return@post
            }

            val animator = ValueAnimator.ofFloat(0f, 1f).apply {
                duration = durationMs
                interpolator = AccelerateDecelerateInterpolator()
                addUpdateListener { anim ->
                    val f = anim.animatedValue as Float
                    currentX = startX + (clampedX - startX) * f
                    currentY = startY + (clampedY - startY) * f
                    cursorCanvasView?.updatePointer(currentX, currentY)
                }
            }
            activeMoveAnimator = animator
            animator.addListener(object : android.animation.AnimatorListenerAdapter() {
                override fun onAnimationEnd(animation: android.animation.Animator) {
                    if (activeMoveAnimator === animator) activeMoveAnimator = null
                    if (cont.isActive) cont.resume(Unit)
                }

                override fun onAnimationCancel(animation: android.animation.Animator) {
                    if (activeMoveAnimator === animator) activeMoveAnimator = null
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
            if (view == null || isDestroyed) {
                if (cont.isActive) cont.resume(Unit)
                return@post
            }
            activePulseAnimator?.cancel()
            val pulseAnim = ValueAnimator.ofFloat(0f, 1f).apply {
                duration = 220L
                addUpdateListener { anim ->
                    view.updateRipple(anim.animatedValue as Float)
                }
            }
            activePulseAnimator = pulseAnim
            pulseAnim.addListener(object : android.animation.AnimatorListenerAdapter() {
                override fun onAnimationEnd(animation: android.animation.Animator) {
                    if (activePulseAnimator === pulseAnim) activePulseAnimator = null
                    view.updateRipple(0f)
                    if (cont.isActive) cont.resume(Unit)
                }

                override fun onAnimationCancel(animation: android.animation.Animator) {
                    if (activePulseAnimator === pulseAnim) activePulseAnimator = null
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
        if (isDestroyed) return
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
                y = getSafeTopMargin()
            }
            runCatching {
                windowManager.addView(banner, bannerParams)
                statusBannerView = banner
            }.onFailure {
                Log.e(TAG, "Failed to attach cursor status pill", it)
            }
        }
    }

    private fun getSafeTopMargin(): Int {
        val statusBarPx = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            runCatching {
                windowManager.currentWindowMetrics.windowInsets
                    .getInsets(WindowInsets.Type.statusBars()).top
            }.getOrDefault(dp(34))
        } else {
            dp(34)
        }.coerceAtLeast(dp(24))
        return statusBarPx + dp(8)
    }

    private fun buildStatusBanner(): LinearLayout {
        val bg = GradientDrawable().apply {
            setColor("#E6131024".toColorInt())
            cornerRadius = dp(24).toFloat()
            setStroke(dp(1), "#AA38F2FF".toColorInt())
        }

        val container = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = bg
            setPadding(dp(14), dp(6), dp(8), dp(6))
        }

        val dot = View(context).apply {
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor("#38F2FF".toColorInt())
            }
        }
        container.addView(dot, LinearLayout.LayoutParams(dp(9), dp(9)).apply {
            marginEnd = dp(8)
        })

        val label = TextView(context).apply {
            text = context.getString(R.string.cursor_overlay_active)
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
            setColor("#33FF5CA8".toColorInt())
            cornerRadius = dp(18).toFloat()
            setStroke(dp(1), "#FFFF5CA8".toColorInt())
        }
        val stopButton = TextView(context).apply {
            text = context.getString(R.string.cursor_overlay_stop)
            setTextColor("#FFFF9CC8".toColorInt())
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f)
            gravity = Gravity.CENTER
            minimumWidth = dp(52)
            minimumHeight = dp(48)
            background = stopBg
            setPadding(dp(14), dp(10), dp(14), dp(10))
            contentDescription = context.getString(R.string.cursor_overlay_stop_cd)
            setOnClickListener {
                onStopRequested()
                hideNow()
            }
        }
        container.addView(stopButton)

        return container
    }

    private fun cancelActiveAnimators() {
        activeMoveAnimator?.cancel()
        activeMoveAnimator = null
        activePulseAnimator?.cancel()
        activePulseAnimator = null
    }

    private fun hideInternal() {
        cancelActiveAnimators()
        isShown = false
        cursorCanvasView?.visibility = View.GONE
        statusBannerView?.visibility = View.GONE
    }

    private fun dp(value: Int): Int = (value * context.resources.displayMetrics.density).toInt()

    private class CursorCanvasView(context: Context) : View(context) {
        private val density = context.resources.displayMetrics.density
        private var px = 400f
        private var py = 700f
        private var rippleProgress = 0f

        private val haloPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = "#5538F2FF".toColorInt()
            style = Paint.Style.FILL
        }
        private val pointerFillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = "#FF38F2FF".toColorInt()
            style = Paint.Style.FILL
        }
        private val pointerStrokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            style = Paint.Style.STROKE
            strokeWidth = 2.2f * density
            strokeJoin = Paint.Join.ROUND
        }
        private val ripplePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = "#FFFF5CA8".toColorInt()
            style = Paint.Style.STROKE
            strokeWidth = 3f * density
        }

        private val pointerPath = Path()

        fun updatePointer(x: Float, y: Float) {
            if (px == x && py == y) return
            px = x
            py = y
            invalidate()
        }

        fun updateRipple(progress: Float) {
            if (rippleProgress == progress) return
            rippleProgress = progress
            invalidate()
        }

        override fun onDraw(canvas: Canvas) {
            super.onDraw(canvas)

            canvas.drawCircle(px, py, 16f * density, haloPaint)

            if (rippleProgress > 0f) {
                val radius = (10f + 34f * rippleProgress) * density
                ripplePaint.alpha = ((1f - rippleProgress) * 230).toInt().coerceIn(0, 255)
                canvas.drawCircle(px, py, radius, ripplePaint)
            }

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
