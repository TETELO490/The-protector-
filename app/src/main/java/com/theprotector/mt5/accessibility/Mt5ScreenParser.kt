package com.theprotector.mt5.accessibility

import android.graphics.Rect
import android.view.accessibility.AccessibilityNodeInfo
import com.theprotector.mt5.data.model.Mt5Position
import com.theprotector.mt5.data.model.Mt5Snapshot
import com.theprotector.mt5.data.model.TouchHoleRect
import java.util.Locale

/**
 * Extracts ONLY real, visible text from MetaTrader 5 (net.metaquotes.metatrader5) AccessibilityNodeInfo trees.
 * Never invents or simulates values. Unreadable fields remain null so UI shows "UNKNOWN - Open MT5 Trade tab".
 */
object Mt5ScreenParser {

    private val numberRegex = Regex("""[-+]?\s*\d[\d\s,]*\.?\d*""")
    private val symbolSideLotsRegex = Regex(
        """^([A-Za-z0-9._#\-\s()]{2,32}?)\s*,?\s*\b(buy|sell)\s+(?:limit\s+|stop\s+)?(\d+(?:[.,]\d+)?)\b""",
        RegexOption.IGNORE_CASE
    )
    private val sideLotsOnlyRegex = Regex(
        """\b(buy|sell)\s+(?:limit\s+|stop\s+)?(\d+(?:[.,]\d+)?)\b""",
        RegexOption.IGNORE_CASE
    )
    private val slRegex = Regex("""\bS\s*/\s*L\s*:?\s*([\d\s.,]+)""", RegexOption.IGNORE_CASE)
    private val tpRegex = Regex("""\bT\s*/\s*P\s*:?\s*([\d\s.,]+)""", RegexOption.IGNORE_CASE)
    private val pureMoneyRegex = Regex(
        """^(?:[-+]\s*)?(?:[$€£¥R]\s*)?\d[\d\s,]*(?:[.,]\d{1,2})?(?:\s*[$€£¥R]|\s*[A-Z]{2,5})?$|^(?:[$€£¥R]\s*)?[-+]\s*\d[\d\s,]*(?:[.,]\d{1,2})?(?:\s*[A-Z]{2,5})?$|^[A-Z]{2,5}\s*[-+]\s*\d[\d\s,]*(?:[.,]\d{1,2})?$|^\((?:[$€£¥R]\s*)?\d[\d\s,]*(?:[.,]\d{1,2})?(?:\s*[A-Z]{2,5})?\)$"""
    )
    private val signedMoneyWithDecimalRegex = Regex(
        """^[-+]\s*(?:[$€£¥R]\s*)?\d[\d\s,]*(?:[.,]\d{1,2})?(?:\s*[$€£¥R]|\s*[A-Z]{2,5})?$|^(?:[$€£¥R]\s*)?[-+]\s*\d[\d\s,]*(?:[.,]\d{1,2})?(?:\s*[A-Z]{2,5})?$|^[A-Z]{2,5}\s*[-+]\s*\d[\d\s,]*(?:[.,]\d{1,2})?$|^[-+]?\s*(?:[$€£¥R]\s*)?\d[\d\s,]*[.,]\d{2}\s*[A-Z]{2,5}$|^\(\s*\d[\d\s,]*[.,]\d{1,2}\s*\)$"""
    )
    private val explicitSignedMoneyRegex = Regex(
        """^(?:[-+]\s*(?:[$€£¥R]\s*)?\d[\d\s,]*(?:[.,]\d{1,2})?(?:\s*[$€£¥R]|\s*[A-Z]{2,5})?|(?:[$€£¥R]\s*)?[-+]\s*\d[\d\s,]*(?:[.,]\d{1,2})?(?:\s*[A-Z]{2,5})?|[A-Z]{2,5}\s*[-+]\s*\d[\d\s,]*(?:[.,]\d{1,2})?|\(\s*(?:[$€£¥R]\s*)?\d[\d\s,]*(?:[.,]\d{1,2})?(?:\s*[A-Z]{2,5})?\s*\))$"""
    )

    private data class NodeEntry(
        val text: String,
        val desc: String,
        val className: String,
        val rect: TouchHoleRect,
        val isSelected: Boolean = false
    )

    fun parseRoot(rootNode: AccessibilityNodeInfo?, nowEpochMs: Long): Mt5Snapshot {
        if (rootNode == null) {
            return Mt5Snapshot(isMt5Foreground = true, lastUpdatedEpochMs = nowEpochMs, source = "EMPTY_ROOT")
        }

        val rootRect = Rect()
        rootNode.getBoundsInScreen(rootRect)
        val screenW = rootRect.width().takeIf { it > 0 } ?: 1080
        val screenH = rootRect.height().takeIf { it > 0 } ?: 2400
        val isLandscape = rootRect.width() > 0 && rootRect.height() > 0 && rootRect.width() > rootRect.height()

        val tokens = mutableListOf<String>()
        val contentDescs = mutableListOf<String>()
        val entries = mutableListOf<NodeEntry>()
        collectText(rootNode, tokens, contentDescs, entries, depth = 0, screenH = screenH)

        val allLower = (tokens + contentDescs).map { it.lowercase() }
        val isManageAccountsScreen = detectManageAccountsScreen(allLower)
        val manageAccountsVisibleBounds = findManageAccountsBounds(entries, screenW)
        val isDrawerOpen = !isManageAccountsScreen && detectDrawerOpen(allLower) && manageAccountsVisibleBounds != null
        val hamburgerBounds = findHamburgerBounds(entries, screenW, screenH)
        val manageAccountsBounds = if (isDrawerOpen) manageAccountsVisibleBounds else null
        val isCloseOrModifyScreen = detectCloseOrModifyPositionScreen(allLower)
        val isNewOrderScreen = detectNewOrderScreen(allLower, entries, screenH, isCloseOrModifyScreen)
        val isTradeTab = detectTradeTab(allLower, entries, screenH, isNewOrderScreen, isCloseOrModifyScreen, tokens)
        val drawerAccountNumber = if (isDrawerOpen) extractDrawerAccountNumber(tokens, contentDescs) else null

        if (!isTradeTab) {
            val bottomNavPnl = extractBottomNavFloatingPnl(tokens, contentDescs, entries, screenW, screenH)
            val monitorLayout = extractMonitorLayout(
                allLower = allLower,
                entries = entries,
                hamburgerBounds = hamburgerBounds,
                isTradeTab = false,
                isNewOrderScreen = isNewOrderScreen,
                isCloseOrModifyScreen = isCloseOrModifyScreen,
                isDrawerOpen = isDrawerOpen,
                isManageAccountsScreen = isManageAccountsScreen,
                hasBottomNavPnl = bottomNavPnl != null,
                screenW = screenW,
                screenH = screenH
            )
            return Mt5Snapshot(
                isMt5Foreground = true,
                isTradeTabDetected = false,
                isNewOrderScreenDetected = isNewOrderScreen,
                isChartOrOtherTab = true,
                floatingPnl = bottomNavPnl?.first,
                floatingPnlText = bottomNavPnl?.second,
                detectedPositionCount = if (bottomNavPnl != null) 1 else null,
                rawNodeCount = tokens.size,
                lastUpdatedEpochMs = nowEpochMs,
                source = when {
                    isManageAccountsScreen -> "ACCESSIBILITY_MANAGE_ACCOUNTS"
                    isDrawerOpen -> "ACCESSIBILITY_DRAWER"
                    isNewOrderScreen -> "ACCESSIBILITY_NEW_ORDER"
                    bottomNavPnl != null -> "ACCESSIBILITY_BOTTOM_NAV_PNL"
                    else -> "ACCESSIBILITY_NON_TRADE_TAB"
                },
                detectedDrawerOpen = isDrawerOpen,
                detectedAccountNumber = drawerAccountNumber,
                detectedManageAccountsScreen = isManageAccountsScreen,
                hamburgerBounds = hamburgerBounds,
                manageAccountsBounds = manageAccountsBounds,
                quotesNavHole = monitorLayout.quotesNavHole,
                isQuotesTab = monitorLayout.isQuotesTab,
                monitorBlockRects = monitorLayout.blockRects,
                isLandscape = isLandscape
            )
        }

        val balancePair = extractLabeledMoney(tokens, listOf("balance"))
        val equityPair = extractLabeledMoney(tokens, listOf("equity"))
        val marginPair = extractLabeledMoney(tokens, listOf("margin"), excludeContains = listOf("free", "level"))
        val freeMarginPair = extractLabeledMoney(tokens, listOf("free margin"))

        val positions = extractPositions(tokens)
        val headerFloatingPnl = extractHeaderFloatingPnl(tokens, entries, positions, screenH)
        val positionProfits = positions.mapNotNull { it.profit }
        val computedFloatingPnl = headerFloatingPnl?.first ?: run {
            if (positionProfits.isNotEmpty()) positionProfits.sum() else null
        }
        val floatingPnlText = headerFloatingPnl?.second ?: computedFloatingPnl?.let {
            String.format(Locale.US, "%.2f", it)
        }

        val explicitEmptyPositions = detectNoPositionsText(allLower)
        val equityBalanceDiff = if (equityPair.first != null && balancePair.first != null) {
            equityPair.first!! - balancePair.first!!
        } else {
            null
        }
        val likelyHasOpenTrade = positions.isNotEmpty() ||
            (!explicitEmptyPositions && (
                hasPositionsHeader(allLower) ||
                    (marginPair.first != null && marginPair.first!! > 0.0)
                ))

        // If Equity and Balance are both visible and an open trade exists, equity - balance is real MT5 floating PnL.
        val finalFloatingPnl = computedFloatingPnl ?: if (equityBalanceDiff != null && likelyHasOpenTrade) {
            equityBalanceDiff
        } else {
            null
        }

        val finalFloatingPnlText = floatingPnlText ?: finalFloatingPnl?.let { String.format(Locale.US, "%.2f", it) }

        val detectedCount = when {
            positions.isNotEmpty() -> positions.size
            explicitEmptyPositions -> 0
            likelyHasOpenTrade -> 1
            balancePair.first != null && equityPair.first != null &&
                !hasPositionsHeader(allLower) &&
                (marginPair.first == null || marginPair.first!! <= 0.01) -> 0
            else -> null
        }

        val monitorLayout = extractMonitorLayout(
            allLower = allLower,
            entries = entries,
            hamburgerBounds = hamburgerBounds,
            isTradeTab = true,
            isNewOrderScreen = isNewOrderScreen,
            isCloseOrModifyScreen = isCloseOrModifyScreen,
            isDrawerOpen = isDrawerOpen,
            isManageAccountsScreen = isManageAccountsScreen,
            hasBottomNavPnl = false,
            screenW = screenW,
            screenH = screenH
        )

        return Mt5Snapshot(
            isMt5Foreground = true,
            isTradeTabDetected = true,
            isNewOrderScreenDetected = isNewOrderScreen,
            isChartOrOtherTab = false,
            balance = balancePair.first,
            equity = equityPair.first,
            margin = marginPair.first,
            freeMargin = freeMarginPair.first,
            floatingPnl = finalFloatingPnl,
            balanceText = balancePair.second,
            equityText = equityPair.second,
            marginText = marginPair.second,
            freeMarginText = freeMarginPair.second,
            floatingPnlText = finalFloatingPnlText,
            positions = positions,
            detectedPositionCount = detectedCount,
            rawNodeCount = tokens.size,
            lastUpdatedEpochMs = nowEpochMs,
            source = "ACCESSIBILITY_TRADE_TAB",
            detectedDrawerOpen = isDrawerOpen,
            detectedAccountNumber = drawerAccountNumber,
            detectedManageAccountsScreen = isManageAccountsScreen,
            hamburgerBounds = hamburgerBounds,
            manageAccountsBounds = manageAccountsBounds,
            quotesNavHole = monitorLayout.quotesNavHole,
            isQuotesTab = false,
            monitorBlockRects = monitorLayout.blockRects,
            isLandscape = isLandscape
        )
    }

    private fun collectText(
        node: AccessibilityNodeInfo,
        tokens: MutableList<String>,
        contentDescs: MutableList<String>,
        entries: MutableList<NodeEntry>,
        depth: Int,
        screenH: Int
    ) {
        if (depth > 35 || tokens.size > 1200) return

        val text = node.text?.toString()?.trim()?.let { normalizeText(it) }.orEmpty()
        val desc = node.contentDescription?.toString()?.trim()?.let { normalizeText(it) }.orEmpty()
        val cls = node.className?.toString().orEmpty()
        val rect = Rect()
        node.getBoundsInScreen(rect)
        val inBottomNav = rect.top >= (screenH * 0.80f).toInt() && rect.width() > 0 && rect.height() > 0

        if (text.isNotEmpty()) {
            tokens.add(text)
        } else if (desc.isNotEmpty()) {
            val dLower = desc.lowercase()
            if (pureMoneyRegex.matches(desc) ||
                inBottomNav ||
                dLower.startsWith("balance") ||
                dLower.startsWith("equity") ||
                dLower.startsWith("margin") ||
                dLower.startsWith("free margin") ||
                dLower.startsWith("trade") ||
                dLower.startsWith("positions") ||
                dLower.startsWith("profit") ||
                dLower.startsWith("p/l") ||
                dLower == "quotes" ||
                dLower == "charts" ||
                dLower == "history" ||
                dLower == "messages" ||
                dLower.contains("manage accounts") ||
                sideLotsOnlyRegex.containsMatchIn(desc)
            ) {
                tokens.add(desc)
            }
        }
        if (desc.isNotEmpty()) {
            contentDescs.add(desc)
        }
        if (rect.width() > 0 && rect.height() > 0 && (text.isNotEmpty() || desc.isNotEmpty() || cls.endsWith("ImageButton") || cls.endsWith("ImageView") || cls.endsWith("Button"))) {
            entries.add(
                NodeEntry(
                    text = text,
                    desc = desc,
                    className = cls,
                    rect = TouchHoleRect(rect.left, rect.top, rect.right, rect.bottom),
                    isSelected = node.isSelected
                )
            )
        }

        val count = node.childCount
        for (i in 0 until count) {
            val child = node.getChild(i) ?: continue
            try {
                collectText(child, tokens, contentDescs, entries, depth + 1, screenH)
            } finally {
                @Suppress("DEPRECATION")
                child.recycle()
            }
        }
    }

    private fun detectManageAccountsScreen(allLower: List<String>): Boolean {
        val hasDrawerOnlyItems = allLower.any {
            it == "mailbox" || it == "economic calendar" || it == "journal" || it == "traders community"
        }
        val hasSwitcherMarkers = allLower.any {
            it.contains("add account") ||
                it.contains("find broker") ||
                it.contains("login to an existing") ||
                it.contains("open a demo account") ||
                it.contains("change password") ||
                it.contains("certificates") ||
                it.contains("delete account")
        }
        if (hasSwitcherMarkers && !hasDrawerOnlyItems) return true

        val hasAccountsTitle = allLower.any { it == "accounts" || it == "manage accounts" }
        if (!hasAccountsTitle) return false
        return !hasDrawerOnlyItems
    }

    private fun detectDrawerOpen(allLower: List<String>): Boolean {
        val hasManage = allLower.any { it == "manage accounts" || it.contains("manage accounts") }
        val hasDrawerItems = allLower.any {
            it == "mailbox" ||
                it == "journal" ||
                it == "news" ||
                it == "economic calendar" ||
                it == "messages" ||
                it == "settings" ||
                it == "about" ||
                it == "traders community" ||
                it == "otp" ||
                it == "vps"
        }
        return hasManage && hasDrawerItems
    }

    private fun findHamburgerBounds(entries: List<NodeEntry>, screenW: Int, screenH: Int): TouchHoleRect? {
        val maxLeft = screenW / 4
        val maxTop = screenH / 5
        val maxSize = (screenW * 0.24f).toInt().coerceAtLeast(160)

        // 1. Prefer explicit contentDescription/text matching drawer/menu button
        val explicit = entries.firstOrNull { e ->
            val d = e.desc.lowercase()
            val t = e.text.lowercase()
            val matchText = d.contains("open navigation drawer") ||
                d.contains("navigation drawer") ||
                d.contains("open drawer") ||
                d == "menu" ||
                d == "navigate up" ||
                t == "☰"
            matchText &&
                e.rect.left <= maxLeft &&
                e.rect.top <= maxTop &&
                (e.rect.right - e.rect.left) <= maxSize &&
                (e.rect.bottom - e.rect.top) <= maxSize
        }
        if (explicit != null) return explicit.rect

        // 2. Fallback to tight top-left ImageButton in toolbar
        val toolbarBtn = entries.firstOrNull { e ->
            e.className.endsWith("ImageButton") &&
                e.rect.left <= (screenW * 0.08f).toInt() &&
                e.rect.top <= maxTop &&
                (e.rect.right - e.rect.left) in 40..maxSize &&
                (e.rect.bottom - e.rect.top) in 40..maxSize
        }
        return toolbarBtn?.rect
    }

    private fun findManageAccountsBounds(entries: List<NodeEntry>, screenW: Int): TouchHoleRect? {
        val match = entries.firstOrNull { e ->
            (e.text.equals("manage accounts", ignoreCase = true) ||
                e.desc.equals("manage accounts", ignoreCase = true) ||
                e.text.lowercase().contains("manage accounts")) &&
                e.rect.right > 20 &&
                e.rect.left < screenW - 20
        } ?: return null
        val r = match.rect
        // Full row height & width padding inside the drawer so tapping anywhere on the row works
        return TouchHoleRect(
            left = 0,
            top = (r.top - 18).coerceAtLeast(0),
            right = r.right,
            bottom = r.bottom + 18
        )
    }

    /**
     * Reads the exact MT5/MT4 account number shown in the left navigation drawer header (before "Manage accounts").
     * NEVER guesses: ignores balances/equity/margin/phone numbers and returns null if no valid account login appears.
     */
    private fun extractDrawerAccountNumber(tokens: List<String>, contentDescs: List<String>): String? {
        val manageIdx = tokens.indexOfFirst { it.lowercase().contains("manage accounts") }
        val headerTokens = if (manageIdx > 0) {
            tokens.subList((manageIdx - 16).coerceAtLeast(0), manageIdx).asReversed()
        } else {
            tokens.take(16)
        }
        val candidates = headerTokens + contentDescs.take(10)

        fun isForbiddenNumericLine(raw: String): Boolean {
            val lower = raw.lowercase()
            if (lower.contains("margin") ||
                lower.contains("equity") ||
                lower.contains("balance") ||
                lower.contains("version") ||
                lower.contains("build")
            ) return true
            val trimmed = raw.trim()
            if (trimmed.startsWith("+")) return true
            if (Regex("""\d+[.,]\d{2}\b""").containsMatchIn(trimmed)) return true
            return false
        }

        // Pass 1: Lines with account/server separator ("1049856080 - Broker", "1049856080-Broker", "1049856080, Broker", "Login: 1049856080")
        for (raw in candidates) {
            if (isForbiddenNumericLine(raw)) continue
            val lower = raw.lowercase()
            val hasAccountContext = lower.contains("-") ||
                lower.contains("|") ||
                lower.contains(",") ||
                lower.contains("account") ||
                lower.contains("login") ||
                lower.contains("id:") ||
                lower.contains("real") ||
                lower.contains("demo") ||
                lower.contains("live") ||
                lower.contains("server") ||
                lower.contains("trial")
            if (hasAccountContext) {
                val match = Regex("""(?<![.\d+])(\d{5,14})(?![.\d])""").find(raw)
                if (match != null) return match.groupValues[1]
            }
        }

        // Pass 2: Standalone 5-14 digit token or multi-line token containing a standalone account ID line
        for (raw in candidates) {
            if (isForbiddenNumericLine(raw)) continue
            for (part in raw.split('\n', '\r')) {
                val trimmed = part.trim()
                if (trimmed.startsWith("+") || trimmed.contains(".")) continue
                if (Regex("""^\d{5,14}$""").matches(trimmed)) {
                    return trimmed
                }
            }
        }

        return null
    }

    private fun normalizeText(input: String): String {
        return input
            .replace(Regex("[\u200B-\u200F\u202A-\u202E\u2066-\u2069\uFEFF]"), "")
            .replace('\u2212', '-') // Unicode minus
            .replace('\u2013', '-') // En dash
            .replace('\u2014', '-') // Em dash
            .replace('\u2012', '-') // Figure dash
            .replace('\u00A0', ' ') // Non-breaking space
            .replace('\u202F', ' ') // Narrow no-break space
            .trim()
    }

    private fun detectCloseOrModifyPositionScreen(allLower: List<String>): Boolean {
        if (allLower.any {
                it.contains("close position") ||
                    it.startsWith("close #") ||
                    it.contains("close with loss") ||
                    it.contains("close with profit") ||
                    it.contains("close by") ||
                    it.contains("modify position") ||
                    it.startsWith("modify #") ||
                    it.contains("modify order")
            }
        ) {
            return true
        }
        val hasModifyBtn = allLower.any { it == "modify" }
        val hasNewOrderWords = allLower.any {
            it == "new order" ||
                it == "buy" ||
                it == "sell" ||
                it.startsWith("buy ") ||
                it.startsWith("sell ") ||
                it.contains("market execution") ||
                it.contains("instant execution") ||
                it.contains("buy by market") ||
                it.contains("sell by market") ||
                it.contains("buy limit") ||
                it.contains("sell limit") ||
                it.contains("buy stop") ||
                it.contains("sell stop")
        }
        return hasModifyBtn && !hasNewOrderWords
    }

    private fun detectNewOrderScreen(
        allLower: List<String>,
        entries: List<NodeEntry>,
        screenH: Int,
        isCloseOrModifyScreen: Boolean
    ): Boolean {
        if (isCloseOrModifyScreen) return false

        val isQuotesActionPopup = allLower.any { it == "chart" } &&
            allLower.any { it.contains("properties") || it.contains("market depth") || it.contains("view mode") }

        val hasTitle = allLower.any {
            it == "new order" ||
                it.contains("market execution") ||
                it.contains("instant execution") ||
                it.contains("exchange execution") ||
                it.contains("request execution") ||
                it.contains("sell by market") ||
                it.contains("buy by market") ||
                it.contains("place order") ||
                it.contains("fill policy")
        }
        if (hasTitle && !isQuotesActionPopup) return true

        val hasPendingOrderType = allLower.any {
            it == "buy limit" || it == "sell limit" ||
                it == "buy stop" || it == "sell stop" ||
                it == "buy stop limit" || it == "sell stop limit"
        }
        val hasOrderFields = allLower.any {
            it == "stop loss" || it == "sl" ||
                it == "take profit" || it == "tp" ||
                it == "volume" || it == "deviation" ||
                it == "price" || it == "place" || it == "expiration"
        }
        if (hasPendingOrderType && hasOrderFields) return true

        val buyBtnRegex = Regex("""^buy(?:\s|$)""", RegexOption.IGNORE_CASE)
        val sellBtnRegex = Regex("""^sell(?:\s|$)""", RegexOption.IGNORE_CASE)
        // New Order execution buttons sit in the lower half of the screen; top-bar One-Click BUY/SELL on Charts must NOT trigger New Order screen
        val buyNodes = entries.filter { buyBtnRegex.containsMatchIn(it.text.ifBlank { it.desc }) && it.rect.bottom >= (screenH * 0.50f).toInt() }
        val sellNodes = entries.filter { sellBtnRegex.containsMatchIn(it.text.ifBlank { it.desc }) && it.rect.bottom >= (screenH * 0.50f).toInt() }
        if (buyNodes.isNotEmpty() && sellNodes.isNotEmpty()) {
            val inBottomArea = buyNodes.any { it.rect.bottom >= (screenH * 0.60f).toInt() } &&
                sellNodes.any { it.rect.bottom >= (screenH * 0.60f).toInt() }
            if (inBottomArea || hasOrderFields) return true
        }
        return false
    }

    private fun detectTradeTab(
        allLower: List<String>,
        entries: List<NodeEntry>,
        screenH: Int,
        isNewOrder: Boolean,
        isCloseOrModifyScreen: Boolean,
        tokens: List<String>
    ): Boolean {
        if (isNewOrder || isCloseOrModifyScreen) return false
        val hasEquity = allLower.any { it.startsWith("equity") }
        val hasFreeMargin = allLower.any { it.contains("free margin") }
        val navTopThreshold = (screenH * 0.80f).toInt()
        val nonTradeNavSelected = entries.any { e ->
            e.rect.top >= navTopThreshold &&
                e.isSelected &&
                (e.text.lowercase() in setOf("quotes", "charts", "history", "messages") ||
                    e.desc.lowercase() in setOf("quotes", "charts", "history", "messages"))
        }
        if (nonTradeNavSelected) return false

        // Explicitly reject MT5 History tab ("History", "Deals", "Deposit:", "Swap:", "Commission:", "Profit:")
        val isHistoryTab = !hasEquity && !hasFreeMargin && (
            allLower.any {
                it == "deals" ||
                    it.startsWith("deposit") ||
                    it.startsWith("swap") ||
                    it.startsWith("commission") ||
                    it == "all symbols"
            } ||
                (allLower.any { it == "history" } && allLower.any { it == "orders" }) ||
                (allLower.any { it.startsWith("profit") } && allLower.any { it.startsWith("balance") })
            )
        if (isHistoryTab) return false

        val hasBalance = allLower.any { it.startsWith("balance") }
        val hasMargin = allLower.any { it.startsWith("margin") && !it.contains("free") && !it.contains("level") }
        val hasPositions = hasPositionsHeader(allLower)
        if ((hasBalance && hasEquity) || (hasEquity && hasFreeMargin) || (hasBalance && hasMargin && hasPositions)) {
            return true
        }
        // If user scrolled slightly down in Positions on the Trade tab (and not on History), Positions + order rows remain visible
        return hasPositions &&
            tokens.any { sideLotsOnlyRegex.containsMatchIn(it) } &&
            allLower.none { it == "history" || it == "deals" || it == "orders" || it.startsWith("deposit") }
    }

    private data class MonitorLayoutAnalysis(
        val isQuotesTab: Boolean,
        val quotesNavHole: TouchHoleRect?,
        val blockRects: List<TouchHoleRect>
    )

    /**
     * Computes exact touch-blocker rectangles matching the requested Monitor Mode zones,
     * plus bottom-left Quotes navigation hole & Quotes-tab flag for Multi-Account switching.
     */
    private fun extractMonitorLayout(
        allLower: List<String>,
        entries: List<NodeEntry>,
        hamburgerBounds: TouchHoleRect?,
        isTradeTab: Boolean,
        isNewOrderScreen: Boolean,
        isCloseOrModifyScreen: Boolean,
        isDrawerOpen: Boolean,
        isManageAccountsScreen: Boolean,
        hasBottomNavPnl: Boolean,
        screenW: Int,
        screenH: Int
    ): MonitorLayoutAnalysis {
        val navTopThreshold = (screenH * 0.80f).toInt()
        val toolbarBottom = hamburgerBounds?.bottom?.coerceIn(
            (screenH * 0.05f).toInt(),
            (screenH * 0.14f).toInt()
        ) ?: (screenH * 0.095f).toInt()

        val isHistoryTab = !isTradeTab && (
            allLower.any { it == "deals" || it.startsWith("deposit") } ||
                (allLower.any { it == "history" } && allLower.any { it == "orders" })
            )
        val quotesNavNode = entries.lastOrNull { e ->
            e.rect.top >= navTopThreshold &&
                (e.text.equals("quotes", ignoreCase = true) || e.desc.equals("quotes", ignoreCase = true))
        }
        val chartsNavNode = entries.lastOrNull { e ->
            e.rect.top >= navTopThreshold &&
                (e.text.equals("charts", ignoreCase = true) || e.desc.equals("charts", ignoreCase = true))
        }
        val quotesSelected = quotesNavNode?.isSelected == true
        val chartsSelected = chartsNavNode?.isSelected == true
        val historySelected = entries.any { e ->
            e.rect.top >= navTopThreshold &&
                (e.text.equals("history", ignoreCase = true) || e.desc.equals("history", ignoreCase = true)) &&
                e.isSelected
        }
        val messagesSelected = entries.any { e ->
            e.rect.top >= navTopThreshold &&
                (e.text.equals("messages", ignoreCase = true) || e.desc.equals("messages", ignoreCase = true)) &&
                e.isSelected
        }
        val hasTimeframe = entries.any { e ->
            e.rect.top in 0..(toolbarBottom + 80) &&
                e.text.uppercase() in setOf("M1", "M5", "M15", "M30", "H1", "H4", "D1", "W1", "MN")
        }

        val isQuotesTab = !isTradeTab &&
            !isHistoryTab &&
            !isNewOrderScreen &&
            !isCloseOrModifyScreen &&
            !isDrawerOpen &&
            !isManageAccountsScreen && (
                quotesSelected ||
                    entries.any { e ->
                        e.rect.top < toolbarBottom + 40 &&
                            e.text.equals("quotes", ignoreCase = true)
                    } ||
                    allLower.any { it.startsWith("spread:") || it == "simple view mode" || it == "advanced view mode" }
                )

        val isChartsTab = !isTradeTab &&
            !isHistoryTab &&
            !isQuotesTab &&
            !quotesSelected &&
            !historySelected &&
            !messagesSelected &&
            (chartsSelected || hasTimeframe || hasBottomNavPnl)

        val hasBottomNav = quotesNavNode != null || chartsNavNode != null || entries.any { e ->
            e.rect.top >= navTopThreshold &&
                e.text.lowercase() in setOf("trade", "history", "messages")
        }
        val quotesNavHole = if (hasBottomNav || isTradeTab || isChartsTab || isHistoryTab || isQuotesTab) {
            val quotesRight = (chartsNavNode?.rect?.left?.minus(16) ?: (screenW * 0.20f).toInt())
                .coerceIn((screenW * 0.185f).toInt(), (screenW * 0.208f).toInt())
            val quotesTop = (
                listOfNotNull(quotesNavNode?.rect?.top, chartsNavNode?.rect?.top).minOrNull()
                    ?.minus((screenH * 0.055f).toInt())
                    ?: (screenH * 0.875f).toInt()
                ).coerceIn((screenH * 0.84f).toInt(), (screenH * 0.92f).toInt())
            TouchHoleRect(0, quotesTop, quotesRight, screenH)
        } else {
            null
        }

        if (isNewOrderScreen || isCloseOrModifyScreen || isDrawerOpen || isManageAccountsScreen) {
            return MonitorLayoutAnalysis(
                isQuotesTab = isQuotesTab,
                quotesNavHole = quotesNavHole,
                blockRects = emptyList()
            )
        }

        val rects = mutableListOf<TouchHoleRect>()

        val oneClickRegex = Regex("""^(?:sell|buy)(?:\s+[-+\d.,]+|\s*$)""", RegexOption.IGNORE_CASE)
        val oneClickNodes = if (!isTradeTab && !isHistoryTab) {
            entries.filter { e ->
                val label = e.text.ifBlank { e.desc }
                e.rect.top < (screenH * 0.50f).toInt() &&
                    e.rect.bottom > (screenH * 0.04f).toInt() &&
                    oneClickRegex.matches(label)
            }
        } else {
            emptyList()
        }

        when {
            isTradeTab -> {
                val positionsHeaderTop = entries.firstOrNull { e ->
                    val l = e.text.ifBlank { e.desc }.lowercase()
                    e.rect.top > toolbarBottom &&
                        (l == "positions" || l.startsWith("positions:") || l.startsWith("positions("))
                }?.rect?.top
                val accountRowsBottom = entries.filter { e ->
                    val l = e.text.ifBlank { e.desc }.lowercase()
                    e.rect.top in toolbarBottom..(screenH * 0.36f).toInt() && (
                        l.startsWith("balance") ||
                            l.startsWith("equity") ||
                            l.startsWith("margin") ||
                            l.startsWith("free margin") ||
                            l.startsWith("margin level")
                        )
                }.maxOfOrNull { it.rect.bottom }
                val tradeHeaderBottom = when {
                    positionsHeaderTop != null -> (positionsHeaderTop - 10).coerceAtLeast(toolbarBottom + 12)
                    accountRowsBottom != null -> (accountRowsBottom + 24).coerceAtLeast(toolbarBottom + 12)
                    else -> (screenH * 0.21f).toInt()
                }.coerceIn(toolbarBottom + 12, (screenH * 0.34f).toInt())

                rects.add(TouchHoleRect(0, 0, screenW, tradeHeaderBottom))
            }

            isChartsTab || oneClickNodes.isNotEmpty() -> {
                val oneClickBot = oneClickNodes.maxOfOrNull { it.rect.bottom }
                val chartsHeaderBottom = maxOf(
                    (screenH * 0.22f).toInt(),
                    oneClickBot?.plus((screenH * 0.065f).toInt()) ?: 0,
                    toolbarBottom + (screenH * 0.125f).toInt()
                ).coerceIn((screenH * 0.19f).toInt(), (screenH * 0.26f).toInt())

                rects.add(TouchHoleRect(0, 0, screenW, chartsHeaderBottom))
            }

            isQuotesTab -> {
                val navTop = quotesNavHole?.top ?: (screenH * 0.87f).toInt()
                rects.add(TouchHoleRect(0, 0, screenW, toolbarBottom + 8))
                rects.add(TouchHoleRect(0, toolbarBottom + 8, screenW, navTop))
            }
        }

        if (quotesNavHole != null) {
            rects.add(quotesNavHole)
        }

        for (e in entries) {
            if (e.rect.top >= navTopThreshold) continue
            val label = e.text.ifBlank { e.desc }.lowercase()
            if (label == "new order" ||
                label == "place order" ||
                label == "buy by market" ||
                label == "sell by market"
            ) {
                val r = e.rect
                rects.add(
                    TouchHoleRect(
                        left = (r.left - 10).coerceAtLeast(0),
                        top = (r.top - 10).coerceAtLeast(0),
                        right = (r.right + 10).coerceAtMost(screenW),
                        bottom = (r.bottom + 10).coerceAtMost(screenH)
                    )
                )
            }
        }

        return MonitorLayoutAnalysis(
            isQuotesTab = isQuotesTab,
            quotesNavHole = quotesNavHole,
            blockRects = rects
        )
    }

    /**
     * Extracts live floating PnL from MT5's bottom navigation bar (the 3rd tab pill between Charts and History),
     * visible even when user is trading on Charts, Quotes, History, or Messages tabs.
     */
    private fun extractBottomNavFloatingPnl(
        tokens: List<String>,
        contentDescs: List<String>,
        entries: List<NodeEntry>,
        screenW: Int,
        screenH: Int
    ): Pair<Double, String>? {
        val navTopThreshold = (screenH * 0.80f).toInt()
        val chartsNode = entries.lastOrNull {
            val l = it.text.ifBlank { it.desc }.lowercase()
            l == "charts" && it.rect.top >= navTopThreshold
        }
        val historyNode = entries.lastOrNull {
            val l = it.text.ifBlank { it.desc }.lowercase()
            l == "history" && it.rect.top >= navTopThreshold
        }
        val minCenterX = chartsNode?.rect?.right ?: (screenW * 0.36f).toInt()
        val maxCenterX = historyNode?.rect?.left ?: (screenW * 0.66f).toInt()

        // 1. Positional scan inside the Trade bottom-nav pill bounds
        for (entry in entries) {
            if (entry.rect.top < navTopThreshold) continue
            val centerX = (entry.rect.left + entry.rect.right) / 2
            if (centerX !in minCenterX..maxCenterX) continue
            val raw = entry.text.ifBlank { entry.desc }.trim()
            if (raw.isEmpty() || raw.equals("trade", ignoreCase = true)) continue
            val afterTrade = if (raw.lowercase().startsWith("trade")) {
                substringAfterIgnoreCase(raw, "trade").trim()
            } else {
                raw
            }
            // STRICT: Only explicit signed floating PnL (+ or -) represents live open-trade PnL on the bottom-nav pill.
            // Unsigned balance (e.g. "13808.11") shown when NO trades are open must NEVER count as an open trade!
            if (afterTrade.isNotEmpty() && explicitSignedMoneyRegex.matches(afterTrade)) {
                val parsed = parseMoney(afterTrade)
                if (parsed != null) return parsed to afterTrade
            }
        }

        // 2. Fallback scan between "Charts" and "History" tokens/descriptions
        val combined = tokens + contentDescs
        val chartsIdx = combined.indexOfLast { it.equals("charts", ignoreCase = true) }
        val historyIdx = combined.indexOfLast { it.equals("history", ignoreCase = true) }
        if (chartsIdx >= 0 && historyIdx > chartsIdx + 1 && historyIdx - chartsIdx <= 5) {
            for (k in chartsIdx + 1 until historyIdx) {
                val cand = combined[k].trim()
                if (cand.equals("trade", ignoreCase = true)) continue
                val afterTrade = if (cand.lowercase().startsWith("trade")) {
                    substringAfterIgnoreCase(cand, "trade").trim()
                } else {
                    cand
                }
                if (afterTrade.isNotEmpty() && explicitSignedMoneyRegex.matches(afterTrade)) {
                    val parsed = parseMoney(afterTrade)
                    if (parsed != null) return parsed to afterTrade
                }
            }
        }
        return null
    }

    private fun hasPositionsHeader(allLower: List<String>): Boolean {
        return allLower.any {
            it == "positions" ||
                it.startsWith("positions:") ||
                it.startsWith("positions ") ||
                it.startsWith("positions(")
        }
    }

    private fun detectNoPositionsText(allLower: List<String>): Boolean {
        return allLower.any {
            it.contains("no positions") ||
                it.contains("no open positions") ||
                it == "no orders"
        }
    }

    private fun extractLabeledMoney(
        tokens: List<String>,
        labels: List<String>,
        excludeContains: List<String> = emptyList()
    ): Pair<Double?, String?> {
        for (i in tokens.indices) {
            val lower = tokens[i].lowercase()
            if (excludeContains.any { lower.contains(it) }) continue

            val matchedLabel = labels.firstOrNull {
                lower == it ||
                    lower == "$it:" ||
                    lower.startsWith("$it:") ||
                    lower.startsWith("$it ") ||
                    lower.startsWith("$it\n") ||
                    lower.startsWith("$it\r")
            } ?: continue

            // Case-insensitive remainder extraction when label & amount share one TextView (e.g. "Balance: 1 250.00")
            val remainder = substringAfterIgnoreCase(tokens[i], matchedLabel)
                .removePrefix(":")
                .trim()
            if (remainder.isNotEmpty()) {
                val parsed = parseMoney(remainder)
                if (parsed != null) return parsed to remainder
            }

            // Otherwise check next 1..3 sibling tokens, stopping if another known field label appears
            for (offset in 1..3) {
                if (i + offset < tokens.size) {
                    val candidate = tokens[i + offset]
                    val cLower = candidate.lowercase()
                    if (cLower.startsWith("balance") ||
                        cLower.startsWith("equity") ||
                        cLower.startsWith("margin") ||
                        cLower.startsWith("free margin") ||
                        cLower == "positions"
                    ) {
                        break
                    }
                    val parsed = parseMoney(candidate)
                    if (parsed != null) return parsed to candidate
                }
            }
        }
        return null to null
    }

    private fun extractHeaderFloatingPnl(
        tokens: List<String>,
        entries: List<NodeEntry>,
        positions: List<Mt5Position>,
        screenH: Int
    ): Pair<Double, String>? {
        // 1. Scan toolbar / top section before "Balance", "Equity", "Margin", or "Positions"
        for (i in tokens.indices) {
            val t = tokens[i]
            val lower = t.lowercase()
            if (lower.startsWith("balance") || lower.startsWith("equity") || lower.startsWith("margin") || lower == "positions") {
                break
            }
            // Combined "Trade -21.40 USD" node (must be explicitly signed so Trade + Balance never misreads)
            if (lower.contains("trade")) {
                val afterTrade = substringAfterIgnoreCase(t, "trade").trim()
                if (afterTrade.isNotEmpty() && explicitSignedMoneyRegex.matches(afterTrade)) {
                    val parsed = parseMoney(afterTrade)
                    if (parsed != null) return parsed to afterTrade
                }
                for (offset in 1..3) {
                    if (i + offset < tokens.size) {
                        val cand = tokens[i + offset]
                        if (explicitSignedMoneyRegex.matches(cand)) {
                            val parsed = parseMoney(cand)
                            if (parsed != null) return parsed to cand
                        }
                    }
                }
            }
            // Any explicitly signed money value sitting in the top toolbar above Balance
            if (explicitSignedMoneyRegex.matches(t)) {
                val parsed = parseMoney(t)
                if (parsed != null) return parsed to t
            }
        }

        // 2. Fallback check in entries top toolbar area (upper 10% of screen — strictly toolbar above Balance/Equity/Swap)
        val maxToolbarBottom = (screenH * 0.10f).toInt().coerceIn(120, 260)
        for (entry in entries) {
            val candidate = entry.text.ifBlank { entry.desc }
            if (candidate.isBlank()) continue
            if (explicitSignedMoneyRegex.matches(candidate) && entry.rect.top in 0..maxToolbarBottom) {
                val parsed = parseMoney(candidate)
                if (parsed != null) return parsed to candidate
            }
        }

        // 3. Positions header row floating PnL (some MT5/MT4 builds display total PnL right on the "Positions" section row)
        for (i in tokens.indices) {
            val lower = tokens[i].lowercase()
            if (lower == "positions" || lower.startsWith("positions:") || lower.startsWith("positions(")) {
                val afterPos = substringAfterIgnoreCase(tokens[i], "positions").removePrefix(":").trim()
                if (afterPos.isNotEmpty() && explicitSignedMoneyRegex.matches(afterPos)) {
                    val parsed = parseMoney(afterPos)
                    if (parsed != null) return parsed to afterPos
                }
                if (i + 1 < tokens.size && explicitSignedMoneyRegex.matches(tokens[i + 1])) {
                    val parsed = parseMoney(tokens[i + 1])
                    if (parsed != null) return parsed to tokens[i + 1]
                }
            }
        }

        // 4. Explicit Profit / P/L / Floating label ONLY when open positions were parsed on Trade tab
        if (positions.isNotEmpty()) {
            val explicit = extractLabeledMoney(tokens, listOf("profit", "p/l", "floating"))
            if (explicit.first != null && explicit.second != null) {
                return explicit.first!! to explicit.second!!
            }
        }
        return null
    }

    private fun isLikelyTradingSymbol(raw: String): Boolean {
        val clean = raw.trim().trimEnd(',')
        if (clean.length !in 2..32) return false
        if (!clean.any { it.isLetter() }) return false
        val lower = clean.lowercase()
        val forbidden = listOf(
            "balance", "equity", "margin", "free margin", "margin level",
            "positions", "orders", "profit", "swap", "commission", "trade", "quotes", "charts", "history", "messages"
        )
        if (forbidden.any { lower == it || lower.startsWith("$it:") }) return false
        if (pureMoneyRegex.matches(clean)) return false
        if (clean.contains("→") || clean.contains("->")) return false
        return true
    }

    private fun extractPositions(tokens: List<String>): List<Mt5Position> {
        val result = mutableListOf<Mt5Position>()
        val startIndex = tokens.indexOfFirst {
            it.equals("positions", ignoreCase = true) || it.startsWith("positions:", ignoreCase = true)
        }.let { if (it >= 0) it + 1 else 0 }

        var i = startIndex
        while (i < tokens.size) {
            val line = tokens[i]
            val lower = line.lowercase()

            // Stop scanning positions when reaching Orders/History section or bottom nav
            if (lower == "orders" || lower == "quotes" || lower == "charts" || lower == "history" || lower == "messages") {
                if (result.isNotEmpty() || lower == "orders") break
            }

            var symbol: String? = null
            var side: String? = null
            var lots: String? = null

            val combinedMatch = symbolSideLotsRegex.find(line)
            if (combinedMatch != null && isLikelyTradingSymbol(combinedMatch.groupValues[1])) {
                symbol = combinedMatch.groupValues[1].trim().trimEnd(',').uppercase()
                side = combinedMatch.groupValues[2].uppercase()
                lots = combinedMatch.groupValues[3]
            } else {
                val sideMatch = sideLotsOnlyRegex.find(line)
                if (sideMatch != null && i > startIndex) {
                    val prevClean = tokens[i - 1].trim().trimEnd(',')
                    if (isLikelyTradingSymbol(prevClean)) {
                        symbol = prevClean.uppercase()
                        side = sideMatch.groupValues[1].uppercase()
                        lots = sideMatch.groupValues[2]
                    }
                }
            }

            if (symbol != null && side != null && lots != null) {
                var signedProfit: Double? = null
                var signedProfitText: String? = null
                var lastMoneyProfit: Double? = null
                var lastMoneyProfitText: String? = null
                var stopLoss: String? = null
                var takeProfit: String? = null

                val lookAheadEnd = minOf(tokens.size, i + 10)
                var skipNextValue = false
                for (j in i + 1 until lookAheadEnd) {
                    val next = tokens[j]
                    val nextLower = next.lowercase()
                    if (symbolSideLotsRegex.containsMatchIn(next) ||
                        sideLotsOnlyRegex.containsMatchIn(next) ||
                        nextLower == "orders"
                    ) {
                        break
                    }

                    slRegex.find(next)?.let { m ->
                        stopLoss = m.groupValues[1].trim()
                    }
                    tpRegex.find(next)?.let { m ->
                        takeProfit = m.groupValues[1].trim()
                    }

                    // Expanded position detail rows list Swap / Commission / S/L / T/P AFTER main PnL — never overwrite position profit with them
                    if (nextLower.startsWith("swap") ||
                        nextLower.startsWith("commission") ||
                        nextLower.startsWith("charges") ||
                        nextLower.startsWith("fee") ||
                        nextLower.startsWith("comment") ||
                        nextLower.startsWith("id:") ||
                        nextLower.startsWith("magic")
                    ) {
                        if (signedProfit != null || lastMoneyProfit != null) {
                            break
                        }
                        skipNextValue = !next.any { it.isDigit() }
                        continue
                    }

                    // Never confuse price arrows ("2650.45 → 2648.45") or S/L & T/P labels/values with floating profit
                    if (next.contains("→") || next.contains("->") || nextLower.startsWith("s/l") || nextLower.startsWith("s / l") ||
                        nextLower.startsWith("t/p") || nextLower.startsWith("t / p") || nextLower == "sl" || nextLower == "tp"
                    ) {
                        skipNextValue = !next.any { it.isDigit() } || next.endsWith(":")
                        continue
                    }
                    if (skipNextValue) {
                        skipNextValue = false
                        continue
                    }

                    if (signedMoneyWithDecimalRegex.matches(next)) {
                        if (signedProfit == null) {
                            val parsed = parseMoney(next)
                            if (parsed != null) {
                                signedProfit = parsed
                                signedProfitText = next
                            }
                        }
                    } else if (pureMoneyRegex.matches(next)) {
                        if (signedProfit == null && lastMoneyProfit == null) {
                            val parsed = parseMoney(next)
                            if (parsed != null) {
                                lastMoneyProfit = parsed
                                lastMoneyProfitText = next
                            }
                        }
                    }
                }

                val profit = signedProfit ?: lastMoneyProfit
                val profitText = signedProfitText ?: lastMoneyProfitText ?: "UNKNOWN"

                val signature = "${symbol}_${side}_${lots}"
                result.add(
                    Mt5Position(
                        signature = signature,
                        symbol = symbol,
                        side = side,
                        lots = lots,
                        profit = profit,
                        profitText = profitText,
                        stopLoss = stopLoss,
                        takeProfit = takeProfit
                    )
                )
            }
            i++
        }
        return result
    }

    private fun parseMoney(raw: String): Double? {
        val trimmedRaw = raw.trim()
        val isAccountingNeg = trimmedRaw.startsWith("(") && trimmedRaw.endsWith(")")
        val cleaned = trimmedRaw
            .removePrefix("(")
            .removeSuffix(")")
            .replace(Regex("[A-Za-z$€£¥]"), "")
            .replace(Regex("""([-+])\s+"""), "$1")
            .trim()
        val match = numberRegex.find(cleaned) ?: return null
        val compact = match.value.replace(Regex("\\s+"), "")
        // Handle comma as thousands separator vs decimal comma (including European "1.000,50")
        val normalized = when {
            compact.contains(',') && compact.contains('.') -> {
                if (compact.lastIndexOf(',') > compact.lastIndexOf('.')) {
                    compact.replace(".", "").replace(",", ".")
                } else {
                    compact.replace(",", "")
                }
            }
            compact.contains(',') && compact.substringAfterLast(',').length in 1..2 -> compact.replace(",", ".")
            else -> compact.replace(",", "")
        }
        val value = normalized.toDoubleOrNull() ?: return null
        return if (isAccountingNeg && value > 0.0) -value else value
    }

    private fun substringAfterIgnoreCase(source: String, delimiter: String): String {
        val idx = source.indexOf(delimiter, ignoreCase = true)
        return if (idx >= 0) source.substring(idx + delimiter.length) else ""
    }
}
