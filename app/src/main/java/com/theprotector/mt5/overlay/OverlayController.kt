package com.theprotector.mt5.overlay

import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.util.TypedValue
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.WindowManager
import android.widget.Button
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import com.theprotector.mt5.MainActivity
import com.theprotector.mt5.R
import com.theprotector.mt5.accessibility.ProtectorAccessibilityService
import com.theprotector.mt5.data.model.AccountMode
import com.theprotector.mt5.data.model.OverlayDecision
import com.theprotector.mt5.data.model.OverlayType
import com.theprotector.mt5.domain.SessionClock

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

/**
 * Renders native WindowManager TYPE_APPLICATION_OVERLAY views over MT5/MT4.
 * - Full-screen lock overlays display the lion shield background, dark scrim, live HH:MM:SS countdown,
 *   and intercept Back to go straight to Home Screen.
 * - -$20 countdown banner and Monitor Lock banner are compact top overlays so user can still manage SL or close trades.
 */
class OverlayController(
    private val context: Context,
    private val onModeChosen: (AccountMode) -> Unit,
    private val onUserDismissedOverlay: () -> Unit = {}
) {

    private val windowManager = context.getSystemService(Context.WINDOW_SERVICE) as WindowManager
    private val mainHandler = Handler(Looper.getMainLooper())
    private var currentView: View? = null
    private var currentType: OverlayType = OverlayType.NONE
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
        if (currentView != null && currentType == decision.type) {
            bannerTitleView?.text = decision.title
            bannerMessageView?.text = decision.message
            bannerSecondaryView?.text = decision.secondaryText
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

    fun removeOverlay() {
        val view = currentView ?: return
        try {
            windowManager.removeView(view)
        } catch (_: Exception) {
        }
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

    private fun fullScreenParams(): WindowManager.LayoutParams {
        return WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.CENTER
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
