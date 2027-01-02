package com.theprotector.mt5.overlay

import android.content.Context
import android.content.Intent
import android.content.pm.ActivityInfo
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.util.TypedValue
import android.view.Gravity
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.Button
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import com.theprotector.mt5.MainActivity
import com.theprotector.mt5.R
import com.theprotector.mt5.accessibility.ProtectorAccessibilityService
import com.theprotector.mt5.data.model.AccountMode
import com.theprotector.mt5.data.model.AppLockMethod
import com.theprotector.mt5.data.model.MultiAccountOverlaySpec
import com.theprotector.mt5.data.model.MultiAccountVerifyState
import com.theprotector.mt5.data.model.OverlayDecision
import com.theprotector.mt5.data.model.OverlayType
import com.theprotector.mt5.data.model.TouchHoleRect
import com.theprotector.mt5.domain.SessionClock
import com.theprotector.mt5.security.AppLockCrypto
import kotlin.math.hypot

/**
 * Custom FrameLayout that intercepts hardware and gesture Back presses on lock overlays
 * and routes straight to the Android Home Screen without ever revealing MT5/MT4 underneath.
 */
private class LockOverlayFrameLayout(
    context: Context,
    private val onBackIntercept: () -> Unit
) : FrameLayout(context) {

    init {
        isFocusable = true
        isFocusableInTouchMode = true
        isClickable = true
    }

    override fun onTouchEvent(event: android.view.MotionEvent?): Boolean {
        return true
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (event.keyCode == KeyEvent.KEYCODE_BACK) {
            if (event.action == KeyEvent.ACTION_UP) {
                onBackIntercept()
            }
            return true
        }
        return super.dispatchKeyEvent(event)
    }
}

data class AppLockOverlayConfig(
    val method: AppLockMethod = AppLockMethod.BOTH,
    val hasPin: Boolean = false,
    val hasPattern: Boolean = false,
    val lockoutRemainingSec: Long = 0L
)

/**
 * Renders native WindowManager TYPE_APPLICATION_OVERLAY views over MT5/MT4.
 * - Full-screen lock overlays display the lion shield background, dark scrim, live HH:MM:SS countdown,
 *   and intercept Back to go straight to Home Screen.
 * - -$20 countdown banner and Monitor Lock banner are compact top overlays so user can still manage SL or close trades.
 */
class OverlayController(
    private val context: Context,
    private val onModeChosen: (AccountMode) -> Unit,
    private val onUserDismissedOverlay: () -> Unit = {},
    private val appLockVerifyPin: (String) -> Pair<Boolean, String> = { false to "PIN not configured." },
    private val appLockVerifyPattern: (List<Int>) -> Pair<Boolean, String> = { false to "Pattern not configured." },
    private val appLockStatusProvider: () -> AppLockOverlayConfig = { AppLockOverlayConfig() },
    private val onMt5AppLockUnlocked: () -> Unit = {}
) {

    private val windowManager = context.getSystemService(Context.WINDOW_SERVICE) as WindowManager
    private val mainHandler = Handler(Looper.getMainLooper())
    private var currentView: View? = null
    private var currentType: OverlayType = OverlayType.NONE
    private val multiHoleViews = mutableListOf<View>()
    private var lastMultiHoleKey: String = ""
    private val monitorViews = mutableListOf<View>()
    private var lastMonitorRenderKey: String = ""
    private var countdownTimerView: TextView? = null
    private var bannerTitleView: TextView? = null
    private var bannerMessageView: TextView? = null
    private var bannerSecondaryView: TextView? = null

    fun update(decision: OverlayDecision) {
        if (!Settings.canDrawOverlays(context)) {
            removeOverlay()
            return
        }

        if (decision.type == OverlayType.NONE) {
            removeOverlay()
            return
        }

        // Update existing view in place when same overlay type is active to prevent flicker
        if (currentView != null && monitorViews.isEmpty() && currentType == decision.type) {
            if (bannerTitleView?.text?.toString() != decision.title) {
                bannerTitleView?.text = decision.title
            }
            if (bannerMessageView?.text?.toString() != decision.message) {
                bannerMessageView?.text = decision.message
            }
            if (bannerSecondaryView?.text?.toString() != decision.secondaryText) {
                bannerSecondaryView?.text = decision.secondaryText
            }
            updateCountdownView(decision)
            return
        }

        removeOverlay()

        val (view, params) = when (decision.type) {
            OverlayType.ACCESSIBILITY_OFF_LOCK,
            OverlayType.SETTINGS_PROTECT_BLOCK,
            OverlayType.TIME_TAMPER_LOCK,
            OverlayType.OUTSIDE_SESSION_LOCK,
            OverlayType.SESSION_FULL_LOCK -> buildFullLockOverlay(decision) to fullScreenParams()

            OverlayType.MODE_PROMPT -> buildModePromptOverlay(decision) to fullScreenParams()

            OverlayType.COUNTDOWN_BANNER -> buildCountdownBanner(decision) to nonBlockingTopBannerParams()

            OverlayType.MONITOR_LOCK_BANNER -> buildMonitorBanner(decision) to nonBlockingTopBannerParams()

            OverlayType.MONITOR_NEW_ORDER_BLOCK,
            OverlayType.PROP_SECOND_SETUP_BLOCK -> buildNewOrderBlockOverlay(decision) to fullScreenParams()

            OverlayType.APP_LOCK_MT5 -> buildAppLockMt5Overlay(decision) to fullScreenParams()

            OverlayType.MULTI_ACCOUNT_VERIFY,
            OverlayType.MULTI_ACCOUNT_LOCKED_SWITCH,
            OverlayType.MULTI_ACCOUNT_UNREGISTERED -> buildFullLockOverlay(decision) to fullScreenParams()

            OverlayType.PORTRAIT_ONLY_LOCK -> buildFullLockOverlay(decision) to fullScreenParams(lockPortrait = false)

            OverlayType.NONE -> return
        }

        try {
            windowManager.addView(view, params)
            view.requestFocus()
            currentView = view
            currentType = decision.type
        } catch (_: Exception) {
            currentView = null
            currentType = OverlayType.NONE
        }
    }

    /**
     * Renders tiled touch-blocking overlay windows covering 100% of MT5 EXCEPT exact hole(s):
     * - VERIFY: ONLY the top-left ☰ hamburger button is clickable.
     * - LOCKED / UNREGISTERED (drawer open): ONLY ☰ and the "Manage accounts" row are clickable.
     * Every other pixel on screen (+, pencil, chart, bottom nav, trading buttons) is strictly blocked.
     */
    fun updateMultiAccountOverlay(decision: OverlayDecision, spec: MultiAccountOverlaySpec) {
        if (!Settings.canDrawOverlays(context)) {
            removeOverlay()
            return
        }

        val (screenW, screenH) = getRealScreenSize()
        val statusBarH = getStatusBarHeightPx()

        // Clamp hamburger hole tightly to top-left button area — NEVER the whole top bar
        val defaultBtnW = dp(56)
        val defaultBtnH = dp(56)
        val h1 = spec.hamburgerHole?.takeIf { it.isValid }?.let { raw ->
            val left = (raw.left - dp(2)).coerceIn(0, dp(24))
            val top = (raw.top - dp(2)).coerceIn(0, (statusBarH + dp(24)).coerceAtLeast(dp(48)))
            val right = (raw.right + dp(2)).coerceIn(left + dp(44), (left + dp(76)).coerceAtMost(screenW / 4))
            val bottom = (raw.bottom + dp(2)).coerceIn(top + dp(44), (top + dp(76)).coerceAtMost(screenH / 5))
            TouchHoleRect(left, top, right, bottom)
        } ?: TouchHoleRect(0, statusBarH, defaultBtnW, statusBarH + defaultBtnH)

        val allowManageHole = spec.state == MultiAccountVerifyState.LOCKED ||
            spec.state == MultiAccountVerifyState.UNREGISTERED ||
            decision.type == OverlayType.MONITOR_LOCK_BANNER
        val h2 = if (allowManageHole && !spec.showQuotesSwitchOnly) {
            spec.manageAccountsHole?.takeIf { it.isValid }?.let { raw ->
                val top = raw.top.coerceIn(h1.bottom + dp(4), screenH - dp(40))
                val bottom = raw.bottom.coerceIn(top + dp(40), (top + dp(80)).coerceAtMost(screenH))
                val left = 0
                val right = maxOf(raw.right + dp(24), (screenW * 0.78f).toInt()).coerceAtMost((screenW * 0.85f).toInt())
                TouchHoleRect(left, top, right, bottom)
            }
        } else {
            null
        }

        val qHole = if (spec.showQuotesSwitchOnly && h2 == null) {
            spec.quotesNavHole?.takeIf { it.isValid }
                ?: TouchHoleRect(0, (screenH * 0.875f).toInt(), (screenW * 0.205f).toInt(), screenH)
        } else {
            null
        }

        val renderKey = "${decision.type}|${spec.state}|${spec.accountNumber}|${spec.message}|" +
            "${spec.showQuotesSwitchOnly}|${spec.highlightHamburgerCircle}|" +
            "${h1.left},${h1.top},${h1.right},${h1.bottom}|" +
            "${h2?.left},${h2?.top},${h2?.right},${h2?.bottom}|" +
            "${qHole?.left},${qHole?.top},${qHole?.right},${qHole?.bottom}"
        if (multiHoleViews.isNotEmpty() && lastMultiHoleKey == renderKey) {
            bannerTitleView?.text = decision.title
            bannerMessageView?.text = decision.message
            bannerSecondaryView?.text = decision.secondaryText
            return
        }

        removeOverlay()

        val tintColor = Color.parseColor("#D9050608")
        val holeBorderColor = when {
            spec.highlightHamburgerCircle || qHole != null -> Color.parseColor("#38BDF8")
            spec.state == MultiAccountVerifyState.VERIFY -> Color.parseColor("#FFAB40")
            else -> Color.parseColor("#FF5252")
        }

        fun addBlockerRect(left: Int, top: Int, right: Int, bottom: Int, content: View? = null) {
            val w = right - left
            val h = bottom - top
            if (w <= 0 || h <= 0) return
            val panel = FrameLayout(context).apply {
                setBackgroundColor(tintColor)
                isClickable = true
                setOnTouchListener { _, _ -> true }
            }
            if (content != null) {
                panel.addView(
                    content,
                    FrameLayout.LayoutParams(
                        FrameLayout.LayoutParams.MATCH_PARENT,
                        FrameLayout.LayoutParams.MATCH_PARENT
                    )
                )
            }
            val params = blockerRectParams(left, top, w, h)
            try {
                windowManager.addView(panel, params)
                multiHoleViews.add(panel)
            } catch (_: Exception) {
            }
        }

        fun addTargetHighlightRing(hole: TouchHoleRect, oval: Boolean) {
            val w = (hole.right - hole.left).coerceAtLeast(1)
            val h = (hole.bottom - hole.top).coerceAtLeast(1)
            val ring = View(context).apply {
                background = GradientDrawable().apply {
                    shape = if (oval) GradientDrawable.OVAL else GradientDrawable.RECTANGLE
                    if (!oval) cornerRadius = dp(10).toFloat()
                    setColor(Color.TRANSPARENT)
                    setStroke(dp(3), holeBorderColor)
                }
            }
            try {
                windowManager.addView(ring, nonTouchableOverlayParams(hole.left, hole.top, w, h))
                multiHoleViews.add(ring)
            } catch (_: Exception) {
            }
        }

        fun buildInstructionCard(compact: Boolean): View {
            val wrap = LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                gravity = if (compact) Gravity.TOP or Gravity.CENTER_HORIZONTAL else Gravity.CENTER
                setPadding(dp(20), dp(18), dp(20), dp(24))
            }
            val card = LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER_HORIZONTAL
                setPadding(dp(18), dp(16), dp(18), dp(16))
                background = GradientDrawable().apply {
                    setColor(Color.parseColor("#F512161E"))
                    cornerRadius = dp(14).toFloat()
                    setStroke(dp(1), holeBorderColor)
                }
            }
            val badge = TextView(context).apply {
                text = when {
                    decision.type == OverlayType.MONITOR_LOCK_BANNER -> "MONITOR LOCK — QUOTES PAGE"
                    spec.state == MultiAccountVerifyState.LOCKED -> "ACCOUNT LOCKED"
                    spec.state == MultiAccountVerifyState.UNREGISTERED -> "UNREGISTERED ACCOUNT"
                    else -> "MULTI-ACCOUNT VERIFY"
                }
                setTextColor(holeBorderColor)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
                typeface = Typeface.DEFAULT_BOLD
                gravity = Gravity.CENTER
            }
            val title = TextView(context).apply {
                text = decision.title.ifBlank { "The Protector 🔥" }
                setTextColor(Color.parseColor("#F1F5F9"))
                setTextSize(TypedValue.COMPLEX_UNIT_SP, if (compact) 16f else 19f)
                typeface = Typeface.DEFAULT_BOLD
                gravity = Gravity.CENTER
                setPadding(0, dp(4), 0, dp(6))
            }.also { bannerTitleView = it }

            val msg = TextView(context).apply {
                text = decision.message.ifBlank { spec.message }
                setTextColor(Color.parseColor("#E5E9F0"))
                setTextSize(TypedValue.COMPLEX_UNIT_SP, if (compact) 13f else 15f)
                gravity = Gravity.CENTER
                setPadding(0, 0, 0, dp(6))
            }.also { bannerMessageView = it }

            val sec = TextView(context).apply {
                text = decision.secondaryText.ifBlank {
                    when {
                        qHole != null -> "Only the bottom-left Quotes tab is unlocked."
                        h2 != null -> "Only ☰ and Manage accounts are unlocked."
                        else -> "Only the top-left ☰ circle is unlocked on Quotes."
                    }
                }
                setTextColor(Color.parseColor("#94A3B8"))
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
                gravity = Gravity.CENTER
                setPadding(0, 0, 0, dp(12))
            }.also { bannerSecondaryView = it }

            val exitBtn = styledButton("EXIT TO HOME SCREEN", "#1B202B", "#E5E9F0") {
                exitToHomeWithoutRevealingTradingApp()
            }

            card.addView(badge)
            card.addView(title)
            card.addView(msg)
            card.addView(sec)
            card.addView(exitBtn, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(42)))
            wrap.addView(card, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))
            return wrap
        }

        if (qHole != null) {
            // Non-Quotes screen while account is locked: ONLY bottom-left Quotes tab is clickable
            addBlockerRect(0, 0, screenW, qHole.top, buildInstructionCard(compact = false))
            addBlockerRect(0, qHole.top, qHole.left, qHole.bottom)
            addBlockerRect(qHole.right, qHole.top, screenW, qHole.bottom)
            addBlockerRect(0, qHole.bottom, screenW, screenH)
            addTargetHighlightRing(qHole, oval = false)
        } else {
            // Top strip above ☰
            addBlockerRect(0, 0, screenW, h1.top)
            // Left strip next to ☰ (if offset)
            addBlockerRect(0, h1.top, h1.left, h1.bottom)
            // Right strip blocking +, pencil/edit, title, right toolbar icons
            addBlockerRect(h1.right, h1.top, screenW, h1.bottom)

            if (h2 == null) {
                // 1-hole mode: entire screen below ☰ row blocked (chart, prices, positions, bottom nav, trading buttons)
                addBlockerRect(0, h1.bottom, screenW, screenH, buildInstructionCard(compact = false))
                if (spec.highlightHamburgerCircle) {
                    addTargetHighlightRing(h1, oval = true)
                }
            } else {
                // 2-hole mode: block between ☰ and Manage accounts, beside Manage accounts, and everything below Manage accounts
                val midSpace = h2.top - h1.bottom
                val placeAbove = midSpace > (screenH - h2.bottom) && midSpace >= dp(240)
                addBlockerRect(0, h1.bottom, screenW, h2.top, if (placeAbove) buildInstructionCard(compact = true) else null)
                addBlockerRect(0, h2.top, h2.left, h2.bottom)
                addBlockerRect(h2.right, h2.top, screenW, h2.bottom)
                addBlockerRect(0, h2.bottom, screenW, screenH, if (!placeAbove) buildInstructionCard(compact = true) else null)
            }
        }

        currentType = decision.type
        lastMultiHoleKey = renderKey
    }

    private fun nonTouchableOverlayParams(xPx: Int, yPx: Int, widthPx: Int, heightPx: Int): WindowManager.LayoutParams {
        return WindowManager.LayoutParams(
            widthPx,
            heightPx,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = xPx
            y = yPx
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
            }
        }
    }

    private fun blockerRectParams(xPx: Int, yPx: Int, widthPx: Int, heightPx: Int): WindowManager.LayoutParams {
        return WindowManager.LayoutParams(
            widthPx,
            heightPx,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS or
                WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = xPx
            y = yPx
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
            }
        }
    }

    private fun getRealScreenSize(): Pair<Int, Int> {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val bounds = windowManager.currentWindowMetrics.bounds
            bounds.width() to bounds.height()
        } else {
            val dm = context.resources.displayMetrics
            dm.widthPixels to dm.heightPixels
        }
    }

    private fun getStatusBarHeightPx(): Int {
        val resId = context.resources.getIdentifier("status_bar_height", "dimen", "android")
        return if (resId > 0) context.resources.getDimensionPixelSize(resId) else dp(28)
    }

    fun isDeviceLandscape(): Boolean {
        val (w, h) = getRealScreenSize()
        return w > h
    }

    /**
     * Renders Monitor Lock touch-blocker shields directly over the exact top header/One-Click bar,
     * bottom-left Quotes tab, and any "New order" popup buttons while leaving Charts, Trade positions,
     * Modify SL/TP, and Close position open below.
     */
    fun updateMonitorLockOverlay(decision: OverlayDecision, blockRects: List<TouchHoleRect>) {
        if (!Settings.canDrawOverlays(context)) {
            removeOverlay()
            return
        }
        if (decision.type == OverlayType.NONE) {
            removeOverlay()
            return
        }
        if (blockRects.isEmpty()) {
            update(decision)
            return
        }

        val renderKey = "${decision.type}|${decision.title}|" +
            blockRects.joinToString(";") { "${it.left},${it.top},${it.right},${it.bottom}" }
        if (monitorViews.isNotEmpty() && lastMonitorRenderKey == renderKey) {
            bannerTitleView?.text = decision.title
            bannerMessageView?.text = decision.message
            return
        }

        removeOverlay()

        val (screenW, screenH) = getRealScreenSize()
        var hasTopBlocker = false

        for (r in blockRects) {
            val w = (r.right - r.left).coerceAtLeast(1)
            val h = (r.bottom - r.top).coerceAtLeast(1)
            val isWide = w >= (screenW * 0.55f).toInt()
            val isBottomNavTab = r.top >= (screenH * 0.78f).toInt()
            if (isWide && r.top <= dp(24)) hasTopBlocker = true

            val panel = FrameLayout(context).apply {
                background = GradientDrawable().apply {
                    setColor(Color.parseColor(if (isWide) "#C2090C14" else "#D9090C14"))
                    cornerRadius = dp(if (isWide) 6 else 8).toFloat()
                    setStroke(dp(2), Color.parseColor("#FF5252"))
                }
                isClickable = true
                setOnTouchListener { _, _ -> true }
            }

            if (isWide) {
                val topPad = if (r.top <= getStatusBarHeightPx()) getStatusBarHeightPx() + dp(4) else dp(8)
                val col = LinearLayout(context).apply {
                    orientation = LinearLayout.VERTICAL
                    gravity = Gravity.CENTER
                    setPadding(dp(14), topPad, dp(14), dp(8))
                }
                val title = TextView(context).apply {
                    text = "🔒 MONITOR LOCK — NEW TRADES BLOCKED"
                    setTextColor(Color.parseColor("#FFFF5252"))
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
                    typeface = Typeface.DEFAULT_BOLD
                    gravity = Gravity.CENTER
                }
                val sub = TextView(context).apply {
                    text = "Watch chart or close / adjust SL on open trade below"
                    setTextColor(Color.parseColor("#FFE2E8F0"))
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
                    gravity = Gravity.CENTER
                }
                col.addView(title)
                col.addView(sub)
                panel.addView(
                    col,
                    FrameLayout.LayoutParams(
                        FrameLayout.LayoutParams.MATCH_PARENT,
                        FrameLayout.LayoutParams.MATCH_PARENT
                    )
                )
            } else {
                val lockLabel = TextView(context).apply {
                    text = when {
                        isBottomNavTab -> "🔒\nBLOCKED"
                        w >= dp(120) -> "🔒 NO NEW TRADE"
                        else -> "🔒"
                    }
                    setTextColor(Color.parseColor("#FFFF5252"))
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, if (isBottomNavTab) 10f else if (w >= dp(120)) 11f else 13f)
                    typeface = Typeface.DEFAULT_BOLD
                    gravity = Gravity.CENTER
                }
                panel.addView(
                    lockLabel,
                    FrameLayout.LayoutParams(
                        FrameLayout.LayoutParams.MATCH_PARENT,
                        FrameLayout.LayoutParams.MATCH_PARENT
                    )
                )
            }

            try {
                windowManager.addView(panel, blockerRectParams(r.left, r.top, w, h))
                monitorViews.add(panel)
            } catch (_: Exception) {
            }
        }

        if (!hasTopBlocker) {
            val banner = buildMonitorBanner(decision)
            val params = nonBlockingTopBannerParams().apply {
                y = dp(6)
            }
            try {
                windowManager.addView(banner, params)
                currentView = banner
            } catch (_: Exception) {
                currentView = null
            }
        }

        currentType = decision.type
        lastMonitorRenderKey = renderKey
    }

    fun removeOverlay() {
        val view = currentView
        if (view != null) {
            try {
                windowManager.removeView(view)
            } catch (_: Exception) {
            }
        }
        if (multiHoleViews.isNotEmpty()) {
            for (v in multiHoleViews) {
                try {
                    windowManager.removeView(v)
                } catch (_: Exception) {
                }
            }
            multiHoleViews.clear()
        }
        if (monitorViews.isNotEmpty()) {
            for (v in monitorViews) {
                try {
                    windowManager.removeView(v)
                } catch (_: Exception) {
                }
            }
            monitorViews.clear()
        }
        lastMultiHoleKey = ""
        lastMonitorRenderKey = ""
        currentView = null
        currentType = OverlayType.NONE
        countdownTimerView = null
        bannerTitleView = null
        bannerMessageView = null
        bannerSecondaryView = null
    }

    private fun updateCountdownView(decision: OverlayDecision) {
        val timerView = countdownTimerView ?: return
        if (decision.type == OverlayType.COUNTDOWN_BANNER) {
            timerView.visibility = View.VISIBLE
            timerView.text = SessionClock.formatCountdown(decision.countdownRemainingSeconds)
        } else if (decision.countdownRemainingSeconds > 0L) {
            timerView.visibility = View.VISIBLE
            timerView.text = formatHms(decision.countdownRemainingSeconds)
        } else {
            timerView.visibility = View.GONE
        }
    }

    private fun formatHms(totalSeconds: Long): String {
        val safe = totalSeconds.coerceAtLeast(0L)
        val hours = safe / 3600L
        val mins = (safe % 3600L) / 60L
        val secs = safe % 60L
        return String.format("%02d:%02d:%02d", hours, mins, secs)
    }

    private fun exitToHomeWithoutRevealingTradingApp() {
        // Trigger Home FIRST while overlay remains drawn so MT5/MT4 never flashes underneath
        val service = ProtectorAccessibilityService.instance
        if (service != null) {
            service.goHomeScreen()
        } else {
            runCatching {
                context.startActivity(
                    Intent(Intent.ACTION_MAIN).apply {
                        addCategory(Intent.CATEGORY_HOME)
                        flags = Intent.FLAG_ACTIVITY_NEW_TASK
                    }
                )
            }
        }
        mainHandler.postDelayed({
            removeOverlay()
            onUserDismissedOverlay()
        }, 250L)
    }

    private fun fullScreenParams(lockPortrait: Boolean = true): WindowManager.LayoutParams {
        return WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.CENTER
            if (lockPortrait) {
                screenOrientation = ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
            }
        }
    }

    private fun nonBlockingTopBannerParams(): WindowManager.LayoutParams {
        return WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
            y = dp(32)
        }
    }

    private fun buildFullLockOverlay(decision: OverlayDecision): View {
        val frame = LockOverlayFrameLayout(context) {
            exitToHomeWithoutRevealingTradingApp()
        }
        frame.setOnKeyListener { _, keyCode, event ->
            if (keyCode == KeyEvent.KEYCODE_BACK) {
                if (event.action == KeyEvent.ACTION_UP) {
                    exitToHomeWithoutRevealingTradingApp()
                }
                true
            } else {
                false
            }
        }

        frame.setBackgroundColor(Color.BLACK)
        // Exact user-provided lion shield emblem background (not regenerated)
        val bgImage = ImageView(context).apply {
            setImageResource(R.drawable.protector_logo)
            scaleType = ImageView.ScaleType.FIT_CENTER
        }
        frame.addView(
            bgImage,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
        )

        // Dark contrast scrim so text stays sharp while the lion emblem remains visible
        val scrim = View(context).apply {
            setBackgroundColor(Color.parseColor("#99050608"))
            isClickable = true
            setOnTouchListener { _, _ -> true }
        }
        frame.addView(
            scrim,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
        )

        val content = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(dp(28), dp(28), dp(28), dp(28))
        }

        val badge = TextView(context).apply {
            text = "LOCKED"
            setTextColor(Color.parseColor("#FF5722"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            typeface = Typeface.DEFAULT_BOLD
            letterSpacing = 0.2f
            gravity = Gravity.CENTER
        }

        val title = TextView(context).apply {
            text = decision.title
            setTextColor(Color.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 24f)
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
            setPadding(0, dp(12), 0, dp(8))
            setShadowLayer(6f, 0f, 2f, Color.BLACK)
        }.also { bannerTitleView = it }

        val countdown = TextView(context).apply {
            text = if (decision.countdownRemainingSeconds > 0L) {
                formatHms(decision.countdownRemainingSeconds)
            } else {
                ""
            }
            visibility = if (decision.countdownRemainingSeconds > 0L) View.VISIBLE else View.GONE
            setTextColor(Color.parseColor("#FFFFAB40"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 38f)
            typeface = Typeface.MONOSPACE
            gravity = Gravity.CENTER
            setPadding(0, dp(8), 0, dp(8))
            setShadowLayer(8f, 0f, 2f, Color.BLACK)
        }.also { countdownTimerView = it }

        val message = TextView(context).apply {
            text = decision.message
            setTextColor(Color.parseColor("#FFAB40"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 17f)
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
            setPadding(0, dp(4), 0, dp(10))
            setShadowLayer(6f, 0f, 2f, Color.BLACK)
        }.also { bannerMessageView = it }

        val secondary = TextView(context).apply {
            text = decision.secondaryText
            setTextColor(Color.parseColor("#E2E8F0"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
            gravity = Gravity.CENTER
            setPadding(0, 0, 0, dp(28))
            setShadowLayer(5f, 0f, 1f, Color.BLACK)
        }.also { bannerSecondaryView = it }

        val exitButton = styledButton(
            label = if (decision.type == OverlayType.ACCESSIBILITY_OFF_LOCK) {
                "OPEN ACCESSIBILITY SETTINGS"
            } else {
                "EXIT TO HOME SCREEN"
            },
            bgHex = "#FF5722",
            textHex = "#FFFFFF"
        ) {
            if (decision.type == OverlayType.ACCESSIBILITY_OFF_LOCK) {
                removeOverlay()
                val intent = Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS).apply {
                    flags = Intent.FLAG_ACTIVITY_NEW_TASK
                }
                runCatching { context.startActivity(intent) }
            } else {
                exitToHomeWithoutRevealingTradingApp()
            }
        }

        val openProtectorBtn = styledButton(
            label = "OPEN THE PROTECTOR",
            bgHex = "#CC1B202B",
            textHex = "#F1F5F9"
        ) {
            context.startActivity(
                Intent(context, MainActivity::class.java).apply {
                    flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP
                }
            )
            mainHandler.postDelayed({
                removeOverlay()
                onUserDismissedOverlay()
            }, 250L)
        }

        content.addView(badge)
        content.addView(title)
        content.addView(countdown)
        content.addView(message)
        content.addView(secondary)
        content.addView(
            exitButton,
            LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(52)).apply {
                bottomMargin = dp(12)
            }
        )
        content.addView(
            openProtectorBtn,
            LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(48))
        )

        frame.addView(
            content,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
        )
        return frame
    }

    private fun buildModePromptOverlay(decision: OverlayDecision): View {
        val root = LockOverlayFrameLayout(context) {
            exitToHomeWithoutRevealingTradingApp()
        }
        root.setBackgroundColor(Color.BLACK)
        val bgImage = ImageView(context).apply {
            setImageResource(R.drawable.protector_logo)
            scaleType = ImageView.ScaleType.FIT_CENTER
        }
        root.addView(bgImage, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))
        val scrim = View(context).apply {
            setBackgroundColor(Color.parseColor("#B0050608"))
            isClickable = true
            setOnTouchListener { _, _ -> true }
        }
        root.addView(scrim, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))

        val content = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(dp(28), dp(28), dp(28), dp(28))
        }

        val title = TextView(context).apply {
            text = decision.title
            setTextColor(Color.parseColor("#FF5722"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 22f)
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
        }.also { bannerTitleView = it }

        val question = TextView(context).apply {
            text = decision.message
            setTextColor(Color.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 24f)
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
            setPadding(0, dp(16), 0, dp(8))
        }.also { bannerMessageView = it }

        val note = TextView(context).apply {
            text = decision.secondaryText
            setTextColor(Color.parseColor("#CBD5E1"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
            gravity = Gravity.CENTER
            setPadding(0, 0, 0, dp(28))
        }.also { bannerSecondaryView = it }

        val propBtn = styledButton("PROP FIRM", "#FF5722", "#FFFFFF") {
            onModeChosen(AccountMode.PROP_FIRM)
        }

        val liveBtn = styledButton("LIVE ACCOUNT", "#1E88E5", "#FFFFFF") {
            onModeChosen(AccountMode.LIVE_ACCOUNT)
        }

        val propDesc = TextView(context).apply {
            text = "1 setup per session • Locks on trade close"
            setTextColor(Color.parseColor("#CBD5E1"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            gravity = Gravity.CENTER
            setPadding(0, dp(4), 0, dp(18))
        }

        val liveDesc = TextView(context).apply {
            text = "1 deposit per session • Locks on 2nd deposit or blown"
            setTextColor(Color.parseColor("#CBD5E1"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            gravity = Gravity.CENTER
            setPadding(0, dp(4), 0, dp(22))
        }

        val cancelBtn = styledButton("LEAVE MT5/MT4", "#CC1F2430", "#E2E8F0") {
            exitToHomeWithoutRevealingTradingApp()
        }

        content.addView(title)
        content.addView(question)
        content.addView(note)
        content.addView(propBtn, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(56)))
        content.addView(propDesc)
        content.addView(liveBtn, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(56)))
        content.addView(liveDesc)
        content.addView(cancelBtn, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(46)))

        root.addView(content, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))
        return root
    }

    private fun buildCountdownBanner(decision: OverlayDecision): View {
        val wrapper = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(12), 0, dp(12), 0)
        }

        val card = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(dp(16), dp(12), dp(16), dp(12))
            background = GradientDrawable().apply {
                setColor(Color.parseColor("#F0B71C1C"))
                cornerRadius = dp(12).toFloat()
                setStroke(dp(2), Color.parseColor("#FFFFAB40"))
            }
        }

        val title = TextView(context).apply {
            text = decision.title
            setTextColor(Color.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
        }.also { bannerTitleView = it }

        val timer = TextView(context).apply {
            text = SessionClock.formatCountdown(decision.countdownRemainingSeconds)
            setTextColor(Color.parseColor("#FFFFEB3B"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 30f)
            typeface = Typeface.MONOSPACE
            gravity = Gravity.CENTER
            setPadding(0, dp(4), 0, dp(2))
        }.also { countdownTimerView = it }

        val sub = TextView(context).apply {
            text = decision.message
            setTextColor(Color.parseColor("#FFECEFF1"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            gravity = Gravity.CENTER
        }.also { bannerMessageView = it }

        card.addView(title)
        card.addView(timer)
        card.addView(sub)
        wrapper.addView(card)
        return wrapper
    }

    private fun buildMonitorBanner(decision: OverlayDecision): View {
        val wrapper = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), 0, dp(16), 0)
        }

        val pill = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            setPadding(dp(14), dp(8), dp(14), dp(8))
            background = GradientDrawable().apply {
                setColor(Color.parseColor("#E6161A22"))
                cornerRadius = dp(10).toFloat()
                setStroke(dp(1), Color.parseColor("#FFFFAB40"))
            }
        }

        val title = TextView(context).apply {
            text = decision.title
            setTextColor(Color.parseColor("#FFFFAB40"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            typeface = Typeface.DEFAULT_BOLD
        }.also { bannerTitleView = it }

        pill.addView(title)
        wrapper.addView(pill)
        return wrapper
    }

    private fun buildNewOrderBlockOverlay(decision: OverlayDecision): View {
        val root = LockOverlayFrameLayout(context) {
            removeOverlay()
            ProtectorAccessibilityService.instance?.navigateBackInsideMt5()
        }
        root.setBackgroundColor(Color.BLACK)
        val bgImage = ImageView(context).apply {
            setImageResource(R.drawable.protector_logo)
            scaleType = ImageView.ScaleType.FIT_CENTER
        }
        root.addView(bgImage, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))
        val scrim = View(context).apply {
            setBackgroundColor(Color.parseColor("#AD050608"))
        }
        root.addView(scrim, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))

        val content = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(dp(28), dp(28), dp(28), dp(28))
        }

        val tag = TextView(context).apply {
            text = decision.secondaryText
            setTextColor(Color.parseColor("#FFFFAB40"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
        }.also { bannerSecondaryView = it }

        val title = TextView(context).apply {
            text = decision.title
            setTextColor(Color.parseColor("#FFFF5252"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 23f)
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
            setPadding(0, dp(12), 0, dp(10))
        }.also { bannerTitleView = it }

        val message = TextView(context).apply {
            text = decision.message
            setTextColor(Color.parseColor("#E5E9F0"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
            gravity = Gravity.CENTER
            setPadding(0, 0, 0, dp(28))
        }.also { bannerMessageView = it }

        val backBtn = styledButton("GO BACK TO TRADE TAB", "#FF5722", "#FFFFFF") {
            removeOverlay()
            ProtectorAccessibilityService.instance?.navigateBackInsideMt5()
        }

        content.addView(tag)
        content.addView(title)
        content.addView(message)
        content.addView(backBtn, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(52)))

        root.addView(content, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))
        return root
    }

    private fun buildAppLockMt5Overlay(decision: OverlayDecision): View {
        val frame = LockOverlayFrameLayout(context) {
            exitToHomeWithoutRevealingTradingApp()
        }
        frame.setBackgroundColor(Color.BLACK)

        val bgImage = ImageView(context).apply {
            setImageResource(R.drawable.protector_logo)
            scaleType = ImageView.ScaleType.FIT_CENTER
        }
        frame.addView(
            bgImage,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
        )

        val scrim = View(context).apply {
            setBackgroundColor(Color.parseColor("#D9050608"))
            isClickable = true
            setOnTouchListener { _, _ -> true }
        }
        frame.addView(
            scrim,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
        )

        val cfg = appLockStatusProvider()
        val effectiveMethod = when {
            cfg.method == AppLockMethod.BOTH && cfg.hasPin && cfg.hasPattern -> AppLockMethod.BOTH
            cfg.method == AppLockMethod.EITHER && cfg.hasPin && cfg.hasPattern -> AppLockMethod.EITHER
            cfg.method == AppLockMethod.PIN_ONLY && cfg.hasPin -> AppLockMethod.PIN_ONLY
            cfg.method == AppLockMethod.PATTERN_ONLY && cfg.hasPattern -> AppLockMethod.PATTERN_ONLY
            cfg.hasPin -> AppLockMethod.PIN_ONLY
            else -> AppLockMethod.PATTERN_ONLY
        }

        var pinPassed = false
        var activeMode = if (effectiveMethod == AppLockMethod.PATTERN_ONLY) "PATTERN" else "PIN"
        var enteredPin = ""

        val scroll = ScrollView(context).apply {
            isFillViewport = true
        }
        val outer = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(dp(20), dp(42), dp(20), dp(32))
        }

        val card = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(dp(18), dp(20), dp(18), dp(20))
            background = GradientDrawable().apply {
                setColor(Color.parseColor("#F012161E"))
                cornerRadius = dp(16).toFloat()
                setStroke(dp(1), Color.parseColor("#283040"))
            }
        }

        val titleView = TextView(context).apply {
            text = decision.title.ifBlank { "Unlock MT5/MT4" }
            setTextColor(Color.parseColor("#F1F5F9"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 20f)
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
        }.also { bannerTitleView = it }

        val subtitleView = TextView(context).apply {
            setTextColor(Color.parseColor("#94A3B8"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            gravity = Gravity.CENTER
            setPadding(0, dp(4), 0, dp(10))
        }.also { bannerMessageView = it }

        val feedbackView = TextView(context).apply {
            setTextColor(Color.parseColor("#FF5252"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
            setPadding(0, 0, 0, dp(8))
        }

        val modeSwitchRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            setPadding(0, 0, 0, dp(10))
            visibility = if (effectiveMethod == AppLockMethod.EITHER) View.VISIBLE else View.GONE
        }

        val pinContainer = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
        }

        val patternContainer = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
        }

        val dotViews = ArrayList<View>(AppLockCrypto.MAX_PIN_LENGTH)
        val dotsRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            setPadding(0, dp(4), 0, dp(12))
        }
        repeat(AppLockCrypto.MAX_PIN_LENGTH) {
            val dot = View(context).apply {
                background = GradientDrawable().apply {
                    shape = GradientDrawable.OVAL
                    setColor(Color.parseColor("#1B202B"))
                    setStroke(dp(1), Color.parseColor("#283040"))
                }
            }
            dotViews.add(dot)
            dotsRow.addView(
                dot,
                LinearLayout.LayoutParams(dp(13), dp(13)).apply {
                    setMargins(dp(5), 0, dp(5), 0)
                }
            )
        }

        fun updatePinDots() {
            dotViews.forEachIndexed { idx, v ->
                val filled = idx < enteredPin.length
                v.background = GradientDrawable().apply {
                    shape = GradientDrawable.OVAL
                    setColor(Color.parseColor(if (filled) "#FF5722" else "#1B202B"))
                    setStroke(dp(1), Color.parseColor(if (filled) "#FF5722" else "#283040"))
                }
            }
        }

        fun refreshModeUi() {
            val showMode = when (effectiveMethod) {
                AppLockMethod.BOTH -> if (!pinPassed) "PIN" else "PATTERN"
                AppLockMethod.PIN_ONLY -> "PIN"
                AppLockMethod.PATTERN_ONLY -> "PATTERN"
                AppLockMethod.EITHER -> activeMode
            }
            pinContainer.visibility = if (showMode == "PIN") View.VISIBLE else View.GONE
            patternContainer.visibility = if (showMode == "PATTERN") View.VISIBLE else View.GONE
            subtitleView.text = when (effectiveMethod) {
                AppLockMethod.BOTH -> if (!pinPassed) "Step 1 of 2 — Enter your PIN" else "Step 2 of 2 — Draw your Pattern"
                AppLockMethod.EITHER -> "Enter your PIN or draw your Pattern"
                AppLockMethod.PIN_ONLY -> "Enter your PIN to unlock MT5/MT4"
                AppLockMethod.PATTERN_ONLY -> "Draw your Pattern to unlock MT5/MT4"
            }
            subtitleView.setTextColor(
                Color.parseColor(if (effectiveMethod == AppLockMethod.BOTH && pinPassed) "#2ECC71" else "#94A3B8")
            )
        }

        if (effectiveMethod == AppLockMethod.EITHER) {
            val pinTabBtn = styledButton("PIN", "#FF5722", "#FFFFFF") {
                activeMode = "PIN"
                feedbackView.text = ""
                refreshModeUi()
            }
            val patTabBtn = styledButton("PATTERN", "#1B202B", "#CBD5E1") {
                activeMode = "PATTERN"
                feedbackView.text = ""
                refreshModeUi()
            }
            modeSwitchRow.addView(pinTabBtn, LinearLayout.LayoutParams(0, dp(38), 1f).apply { marginEnd = dp(6) })
            modeSwitchRow.addView(patTabBtn, LinearLayout.LayoutParams(0, dp(38), 1f).apply { marginStart = dp(6) })
        }

        pinContainer.addView(dotsRow)

        val keypadRows = listOf(
            listOf("1", "2", "3"),
            listOf("4", "5", "6"),
            listOf("7", "8", "9"),
            listOf("C", "0", "DEL")
        )
        keypadRows.forEach { row ->
            val rLayout = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER
            }
            row.forEach { key ->
                val btn = Button(context).apply {
                    text = key
                    isAllCaps = false
                    setTextColor(Color.parseColor(if (key == "C" || key == "DEL") "#94A3B8" else "#F1F5F9"))
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, if (key.length > 1) 12f else 18f)
                    typeface = Typeface.DEFAULT_BOLD
                    background = GradientDrawable().apply {
                        setColor(Color.parseColor("#0C0E12"))
                        cornerRadius = dp(10).toFloat()
                        setStroke(dp(1), Color.parseColor("#283040"))
                    }
                    setOnClickListener {
                        when (key) {
                            "C" -> enteredPin = ""
                            "DEL" -> if (enteredPin.isNotEmpty()) enteredPin = enteredPin.dropLast(1)
                            else -> if (enteredPin.length < AppLockCrypto.MAX_PIN_LENGTH) enteredPin += key
                        }
                        updatePinDots()
                    }
                }
                rLayout.addView(
                    btn,
                    LinearLayout.LayoutParams(0, dp(48), 1f).apply {
                        setMargins(dp(4), dp(4), dp(4), dp(4))
                    }
                )
            }
            pinContainer.addView(rLayout, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))
        }

        val unlockPinBtn = styledButton("UNLOCK", "#FF5722", "#FFFFFF") {
            if (enteredPin.length < AppLockCrypto.MIN_PIN_LENGTH) {
                feedbackView.setTextColor(Color.parseColor("#FF5252"))
                feedbackView.text = "Enter ${AppLockCrypto.MIN_PIN_LENGTH}–${AppLockCrypto.MAX_PIN_LENGTH} digits."
                return@styledButton
            }
            val (ok, msg) = appLockVerifyPin(enteredPin)
            enteredPin = ""
            updatePinDots()
            if (ok) {
                if (effectiveMethod == AppLockMethod.BOTH) {
                    pinPassed = true
                    feedbackView.setTextColor(Color.parseColor("#2ECC71"))
                    feedbackView.text = "PIN accepted. Now draw your Pattern."
                    refreshModeUi()
                } else {
                    removeOverlay()
                    onMt5AppLockUnlocked()
                }
            } else {
                feedbackView.setTextColor(Color.parseColor("#FF5252"))
                feedbackView.text = msg
            }
        }
        pinContainer.addView(
            unlockPinBtn,
            LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(46)).apply { topMargin = dp(10) }
        )

        val patternCanvas = PatternLockCanvasView(context) { dots ->
            val (ok, msg) = appLockVerifyPattern(dots)
            if (ok) {
                removeOverlay()
                onMt5AppLockUnlocked()
            } else {
                feedbackView.setTextColor(Color.parseColor("#FF5252"))
                feedbackView.text = msg
            }
        }
        patternContainer.addView(
            patternCanvas,
            LinearLayout.LayoutParams(dp(248), dp(248)).apply { bottomMargin = dp(8) }
        )
        val patHint = TextView(context).apply {
            text = "Drag across at least 4 dots"
            setTextColor(Color.parseColor("#94A3B8"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
            gravity = Gravity.CENTER
        }
        patternContainer.addView(patHint)

        val noteView = TextView(context).apply {
            text = decision.secondaryText.ifBlank { "Unlocks access only — active trading rules still apply." }
            setTextColor(Color.parseColor("#64748B"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
            gravity = Gravity.CENTER
            setPadding(0, dp(12), 0, dp(12))
        }.also { bannerSecondaryView = it }

        val exitBtn = styledButton("EXIT TO HOME SCREEN", "#1B202B", "#E5E9F0") {
            exitToHomeWithoutRevealingTradingApp()
        }

        card.addView(titleView)
        card.addView(subtitleView)
        card.addView(modeSwitchRow, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))
        card.addView(feedbackView)
        card.addView(pinContainer, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))
        card.addView(patternContainer, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))
        card.addView(noteView)
        card.addView(exitBtn, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(44)))

        outer.addView(card, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))
        scroll.addView(outer)
        frame.addView(scroll, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))

        refreshModeUi()
        return frame
    }

    private fun styledButton(
        label: String,
        bgHex: String,
        textHex: String,
        onClick: () -> Unit
    ): Button {
        return Button(context).apply {
            text = label
            setTextColor(Color.parseColor(textHex))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
            typeface = Typeface.DEFAULT_BOLD
            isAllCaps = false
            background = GradientDrawable().apply {
                setColor(Color.parseColor(bgHex))
                cornerRadius = dp(10).toFloat()
            }
            setOnClickListener { onClick() }
        }
    }

    private fun dp(value: Int): Int {
        return TypedValue.applyDimension(
            TypedValue.COMPLEX_UNIT_DIP,
            value.toFloat(),
            context.resources.displayMetrics
        ).toInt()
    }
}

private class PatternLockCanvasView(
    context: Context,
    private val onPatternCompleted: (List<Int>) -> Unit
) : View(context) {

    private val selected = mutableListOf<Int>()
    private var currentX: Float = 0f
    private var currentY: Float = 0f
    private var dragging: Boolean = false

    private val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#0C0E12")
        style = Paint.Style.FILL
    }
    private val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#283040")
        style = Paint.Style.STROKE
        strokeWidth = 3f
    }
    private val linePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#FF5722")
        style = Paint.Style.STROKE
        strokeWidth = 10f
        strokeCap = Paint.Cap.ROUND
    }
    private val previewLinePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#AAFFAB40")
        style = Paint.Style.STROKE
        strokeWidth = 7f
        strokeCap = Paint.Cap.ROUND
    }
    private val dotHaloPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
    }
    private val dotCenterPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
    }

    private fun dotCenter(index: Int): Pair<Float, Float> {
        val col = index % 3
        val row = index / 3
        val cw = width / 3f
        val ch = height / 3f
        return (cw * (col + 0.5f)) to (ch * (row + 0.5f))
    }

    private fun hitDot(x: Float, y: Float): Int? {
        val threshold = (width / 6f) * 0.78f
        for (i in 0..8) {
            val (cx, cy) = dotCenter(i)
            if (hypot(x - cx, y - cy) <= threshold) return i
        }
        return null
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val r = 24f
        canvas.drawRoundRect(2f, 2f, width - 2f, height - 2f, r, r, bgPaint)
        canvas.drawRoundRect(2f, 2f, width - 2f, height - 2f, r, r, borderPaint)

        for (i in 0 until selected.size - 1) {
            val (sx, sy) = dotCenter(selected[i])
            val (ex, ey) = dotCenter(selected[i + 1])
            canvas.drawLine(sx, sy, ex, ey, linePaint)
        }
        if (dragging && selected.isNotEmpty()) {
            val (sx, sy) = dotCenter(selected.last())
            canvas.drawLine(sx, sy, currentX, currentY, previewLinePaint)
        }

        for (i in 0..8) {
            val (cx, cy) = dotCenter(i)
            val active = i in selected
            dotHaloPaint.color = if (active) Color.parseColor("#44FF5722") else Color.parseColor("#FF1A202C")
            dotCenterPaint.color = if (active) Color.parseColor("#FFFFAB40") else Color.parseColor("#FF64748B")
            canvas.drawCircle(cx, cy, if (active) 32f else 24f, dotHaloPaint)
            canvas.drawCircle(cx, cy, if (active) 13f else 9f, dotCenterPaint)
        }
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                parent?.requestDisallowInterceptTouchEvent(true)
                selected.clear()
                dragging = true
                currentX = event.x
                currentY = event.y
                hitDot(event.x, event.y)?.let { selected.add(it) }
                invalidate()
                return true
            }
            MotionEvent.ACTION_MOVE -> {
                currentX = event.x
                currentY = event.y
                val hit = hitDot(event.x, event.y)
                if (hit != null && hit !in selected) {
                    selected.add(hit)
                }
                invalidate()
                return true
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                parent?.requestDisallowInterceptTouchEvent(false)
                dragging = false
                val result = selected.toList()
                selected.clear()
                invalidate()
                if (event.actionMasked == MotionEvent.ACTION_UP && result.isNotEmpty()) {
                    onPatternCompleted(result)
                }
                return true
            }
        }
        return super.onTouchEvent(event)
    }
}
