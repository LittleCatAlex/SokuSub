package com.sokusub.app.overlay

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.hardware.input.InputManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.util.Log
import android.util.TypedValue
import android.view.Gravity
import android.view.LayoutInflater
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.LinearLayout
import android.widget.TextView
import com.sokusub.app.R
import com.sokusub.app.domain.OverlayUiState
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Lightweight XML + WindowManager floating subtitle overlay.
 *
 * Strictly complies with Android 12+ Untrusted Touch protection:
 * when click-through (FLAG_NOT_TOUCHABLE) is enabled, window-level
 * LayoutParams.alpha is capped to InputManager.maximumObscuringOpacityForTouch
 * coerced to <= 0.8f, and window dimensions stay WRAP_CONTENT.
 */
class SubtitleOverlayManager(
    private val context: Context,
    private val onSwitchToMicClicked: () -> Unit,
    private val onToggleClickThrough: () -> Unit,
    private val onPositionChanged: (x: Int, y: Int) -> Unit
) {
    private val windowManager = context.getSystemService(Context.WINDOW_SERVICE) as WindowManager
    private val inputManager = context.getSystemService(Context.INPUT_SERVICE) as? InputManager
    private val mainHandler = Handler(Looper.getMainLooper())

    private var rootView: View? = null
    private var params: WindowManager.LayoutParams? = null
    private var accentBar: View? = null
    private var dragHeader: View? = null
    private var finalTextView: TextView? = null
    private var partialTextView: TextView? = null
    private var blockedBanner: View? = null
    private var switchMicBtn: TextView? = null
    private var debugHudView: TextView? = null

    private var isShowing = false
    private var lastClickThrough = false
    private var lastBgAlpha = -1f
    private var lastTapMs = 0L

    fun show(initialX: Int, initialY: Int, state: OverlayUiState) {
        mainHandler.post {
            if (!Settings.canDrawOverlays(context)) {
                Log.w(TAG, "Cannot show overlay: SYSTEM_ALERT_WINDOW not granted")
                return@post
            }
            if (isShowing) {
                applyStateOnMain(state)
                return@post
            }

            val view = LayoutInflater.from(context).inflate(R.layout.overlay_subtitle, null)
            rootView = view
            accentBar = view.findViewById(R.id.overlay_accent_bar)
            dragHeader = view.findViewById(R.id.overlay_drag_header)
            finalTextView = view.findViewById(R.id.overlay_final_text)
            partialTextView = view.findViewById(R.id.overlay_partial_text)
            blockedBanner = view.findViewById(R.id.overlay_blocked_banner)
            switchMicBtn = view.findViewById(R.id.overlay_switch_mic_btn)
            debugHudView = view.findViewById(R.id.overlay_debug_hud)

            switchMicBtn?.setOnClickListener { onSwitchToMicClicked() }

            val lp = WindowManager.LayoutParams(
                WindowManager.LayoutParams.WRAP_CONTENT,
                WindowManager.LayoutParams.WRAP_CONTENT,
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                baseFlags(state.isClickThrough),
                PixelFormat.TRANSLUCENT
            ).apply {
                gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
                x = initialX
                y = initialY.coerceAtLeast(0)
                alpha = if (state.isClickThrough) maxTouchThroughAlpha() else 1.0f
            }
            params = lp
            lastClickThrough = state.isClickThrough

            attachDragListener(view, lp)

            runCatching {
                windowManager.addView(view, lp)
                isShowing = true
                applyStateOnMain(state)
            }.onFailure { e ->
                Log.e(TAG, "Failed to add overlay view", e)
                isShowing = false
                rootView = null
                params = null
            }
        }
    }

    fun update(state: OverlayUiState) {
        mainHandler.post {
            if (!isShowing) return@post
            applyStateOnMain(state)
        }
    }

    fun hide() {
        mainHandler.post {
            if (!isShowing) return@post
            val view = rootView
            if (view != null) {
                runCatching { windowManager.removeView(view) }
                    .onFailure { Log.w(TAG, "Error removing overlay view", it) }
            }
            rootView = null
            params = null
            isShowing = false
            lastBgAlpha = -1f
        }
    }

    private fun applyStateOnMain(state: OverlayUiState) {
        val view = rootView ?: return
        val lp = params ?: return

        // Update background drawable opacity only when changed
        if (abs(state.bgAlpha - lastBgAlpha) > 0.005f) {
            lastBgAlpha = state.bgAlpha
            val alphaInt = (state.bgAlpha.coerceIn(0.2f, 0.8f) * 255).roundToInt()
            val bg = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = dp(10f)
                setColor(Color.argb(alphaInt, 18, 28, 42)) // Deep BA Navy translucent glass
                setStroke(dp(1f).toInt(), Color.argb(110, 114, 218, 255))
            }
            view.background = bg
        }

        // Update click-through & Android 12+ Untrusted Touch alpha ceiling
        if (state.isClickThrough != lastClickThrough) {
            lastClickThrough = state.isClickThrough
            lp.flags = baseFlags(state.isClickThrough)
            lp.alpha = if (state.isClickThrough) maxTouchThroughAlpha() else 1.0f
            runCatching { windowManager.updateViewLayout(view, lp) }
        }

        dragHeader?.visibility = if (state.isClickThrough) View.GONE else View.VISIBLE

        accentBar?.setBackgroundColor(
            when {
                state.isPaused -> Color.parseColor("#FFD340")
                state.blockedBannerVisible -> Color.parseColor("#F59E0B")
                else -> Color.parseColor("#72DAFF")
            }
        )

        finalTextView?.apply {
            setTextSize(TypedValue.COMPLEX_UNIT_SP, state.fontSizeSp.coerceIn(12f, 32f))
            text = when {
                state.isPaused -> "⏸ 已暫停翻譯"
                state.finalizedLines.isNotEmpty() -> state.finalizedLines.joinToString("\n") { it.translated }
                state.partialText.isNotEmpty() -> ""
                else -> "SokuSub 聆聽中…"
            }
            visibility = if (text.isNullOrEmpty()) View.GONE else View.VISIBLE
        }

        partialTextView?.apply {
            val partialSize = (state.fontSizeSp - 3f).coerceAtLeast(11f)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, partialSize)
            if (!state.isPaused && state.partialText.isNotBlank()) {
                text = if (state.isPartialTranslated) state.partialText else "[原文] ${state.partialText}"
                visibility = View.VISIBLE
            } else {
                visibility = View.GONE
            }
        }

        blockedBanner?.visibility = if (state.blockedBannerVisible) View.VISIBLE else View.GONE

        debugHudView?.apply {
            if (state.showDebugHud) {
                val h = state.hud
                val warnSuffix = if (!h.thermalWarning.isNullOrBlank()) " | ${h.thermalWarning}" else ""
                text = String.format(
                    Locale.US,
                    "RTF %.2f | ML %dms | E2E %dms | %s | 溫控:%s | %s%s",
                    h.rtf,
                    h.mlKitMs,
                    h.totalLatencyMs,
                    h.audioHealth.label,
                    h.thermalLevel.label,
                    h.activeAsrMode.shortLabel,
                    warnSuffix
                )
                setTextColor(
                    if (h.thermalWarning != null || h.rtf > 0.75f) {
                        Color.parseColor("#FFD340")
                    } else {
                        Color.parseColor("#B3FFFFFF")
                    }
                )
                visibility = View.VISIBLE
            } else {
                visibility = View.GONE
            }
        }

        // Force parent layout refresh for WRAP_CONTENT accuracy
        (view as? LinearLayout)?.requestLayout()
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun attachDragListener(view: View, lp: WindowManager.LayoutParams) {
        var initialX = 0
        var initialY = 0
        var initialTouchX = 0f
        var initialTouchY = 0f
        var moved = false

        view.setOnTouchListener { _, event ->
            if (lastClickThrough) return@setOnTouchListener false
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    initialX = lp.x
                    initialY = lp.y
                    initialTouchX = event.rawX
                    initialTouchY = event.rawY
                    moved = false
                    true
                }

                MotionEvent.ACTION_MOVE -> {
                    val dx = (event.rawX - initialTouchX).roundToInt()
                    val dy = (event.rawY - initialTouchY).roundToInt()
                    if (abs(dx) > 6 || abs(dy) > 6) moved = true
                    lp.x = initialX + dx
                    lp.y = (initialY + dy).coerceAtLeast(0)
                    runCatching { windowManager.updateViewLayout(view, lp) }
                    true
                }

                MotionEvent.ACTION_UP -> {
                    if (moved) {
                        onPositionChanged(lp.x, lp.y)
                    } else {
                        val now = System.currentTimeMillis()
                        if (now - lastTapMs in 60L..320L) {
                            onToggleClickThrough()
                            lastTapMs = 0L
                        } else {
                            lastTapMs = now
                        }
                    }
                    true
                }

                else -> false
            }
        }
    }

    private fun baseFlags(clickThrough: Boolean): Int {
        var flags = WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
            WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
        if (clickThrough) {
            flags = flags or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
        }
        return flags
    }

    private fun maxTouchThroughAlpha(): Float {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val systemMax = inputManager?.maximumObscuringOpacityForTouch ?: 0.8f
            systemMax.coerceAtMost(0.8f).coerceAtLeast(0.1f)
        } else {
            0.8f
        }
    }

    private fun dp(value: Float): Float {
        return TypedValue.applyDimension(
            TypedValue.COMPLEX_UNIT_DIP,
            value,
            context.resources.displayMetrics
        )
    }

    companion object {
        private const val TAG = "SubtitleOverlayManager"
    }
}
