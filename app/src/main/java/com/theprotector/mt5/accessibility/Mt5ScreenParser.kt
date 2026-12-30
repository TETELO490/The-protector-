package com.theprotector.mt5.accessibility

import android.view.accessibility.AccessibilityNodeInfo
import com.theprotector.mt5.data.model.Mt5Position
import com.theprotector.mt5.data.model.Mt5Snapshot
import java.util.Locale

/**
 * Extracts ONLY real, visible text from MetaTrader 5 (net.metaquotes.metatrader5) AccessibilityNodeInfo trees.
 * Never invents or simulates values. Unreadable fields remain null so UI shows "UNKNOWN - Open MT5 Trade tab".
 */
object Mt5ScreenParser {

    private val numberRegex = Regex("""[-+]?\d[\d\s,]*\.?\d*""")
    private val symbolSideLotsRegex = Regex(
        """\b([A-Za-z0-9._#\-]{3,16})\s*,?\s*(buy|sell)\s+(?:limit\s+|stop\s+)?(\d+(?:[.,]\d+)?)""",
        RegexOption.IGNORE_CASE
    )
    private val sideLotsOnlyRegex = Regex(
        """\b(buy|sell)\s+(?:limit\s+|stop\s+)?(\d+(?:[.,]\d+)?)\b""",
        RegexOption.IGNORE_CASE
    )
    private val slRegex = Regex("""\bS\s*/\s*L\s*:?\s*([\d\s.,]+)""", RegexOption.IGNORE_CASE)
    private val tpRegex = Regex("""\bT\s*/\s*P\s*:?\s*([\d\s.,]+)""", RegexOption.IGNORE_CASE)
    private val pureMoneyRegex = Regex("""^[-+]?\d[\d\s,]*\.\d{2}(?:\s*[A-Z]{3})?$""")
    private val currencySymbolRegex = Regex("""^[A-Z]{3,10}(?:[._#][A-Za-z0-9]+)?$""")

    fun parseRoot(rootNode: AccessibilityNodeInfo?, nowEpochMs: Long): Mt5Snapshot {
        if (rootNode == null) {
            return Mt5Snapshot(isMt5Foreground = true, lastUpdatedEpochMs = nowEpochMs, source = "EMPTY_ROOT")
        }

        val tokens = mutableListOf<String>()
        val contentDescs = mutableListOf<String>()
        collectText(rootNode, tokens, contentDescs, depth = 0)

        val allLower = (tokens + contentDescs).map { it.lowercase() }

        val isNewOrderScreen = detectNewOrderScreen(allLower)
        val isTradeTab = detectTradeTab(allLower, isNewOrderScreen)

        if (!isTradeTab) {
            return Mt5Snapshot(
                isMt5Foreground = true,
                isTradeTabDetected = false,
                isNewOrderScreenDetected = isNewOrderScreen,
                isChartOrOtherTab = true,
                rawNodeCount = tokens.size,
                lastUpdatedEpochMs = nowEpochMs,
                source = if (isNewOrderScreen) "ACCESSIBILITY_NEW_ORDER" else "ACCESSIBILITY_NON_TRADE_TAB"
            )
        }

        val balancePair = extractLabeledMoney(tokens, listOf("balance"))
        val equityPair = extractLabeledMoney(tokens, listOf("equity"))
        val marginPair = extractLabeledMoney(tokens, listOf("margin"), excludeContains = listOf("free", "level"))
        val freeMarginPair = extractLabeledMoney(tokens, listOf("free margin"))

        val positions = extractPositions(tokens)
        val headerFloatingPnl = extractHeaderFloatingPnl(tokens, positions)
        val computedFloatingPnl = headerFloatingPnl?.first ?: run {
            val posProfits = positions.mapNotNull { it.profit }
            if (posProfits.isNotEmpty()) posProfits.sum() else null
        }
        val floatingPnlText = headerFloatingPnl?.second ?: computedFloatingPnl?.let {
            String.format(Locale.US, "%.2f", it)
        }

        // If Equity and Balance are both visible and no explicit PnL node matched, equity - balance is exact MT5 floating PnL.
        val finalFloatingPnl = computedFloatingPnl ?: if (equityPair.first != null && balancePair.first != null && positions.isNotEmpty()) {
            equityPair.first!! - balancePair.first!!
        } else {
            null
        }

        val finalFloatingPnlText = floatingPnlText ?: finalFloatingPnl?.let { String.format(Locale.US, "%.2f", it) }

        val explicitEmptyPositions = detectNoPositionsText(allLower)
        val detectedCount = when {
            positions.isNotEmpty() -> positions.size
            explicitEmptyPositions -> 0
            // When Balance & Equity are both visible on Trade tab with no "Positions" rows and equal values
            balancePair.first != null && equityPair.first != null &&
                kotlin.math.abs(equityPair.first!! - balancePair.first!!) < 0.01 &&
                !hasPositionsHeader(allLower) -> 0
            else -> null
        }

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
            source = "ACCESSIBILITY_TRADE_TAB"
        )
    }

    private fun collectText(
        node: AccessibilityNodeInfo,
        tokens: MutableList<String>,
        contentDescs: MutableList<String>,
        depth: Int
    ) {
        if (depth > 35 || tokens.size > 600) return

        val text = node.text?.toString()?.trim()
        if (!text.isNullOrEmpty()) {
            tokens.add(normalizeText(text))
        }
        val desc = node.contentDescription?.toString()?.trim()
        if (!desc.isNullOrEmpty()) {
            contentDescs.add(normalizeText(desc))
        }

        val count = node.childCount
        for (i in 0 until count) {
            val child = node.getChild(i) ?: continue
            try {
                collectText(child, tokens, contentDescs, depth + 1)
            } finally {
                @Suppress("DEPRECATION")
                child.recycle()
            }
        }
    }

    private fun normalizeText(input: String): String {
        return input
            .replace('\u2212', '-') // Unicode minus
            .replace('\u00A0', ' ') // Non-breaking space
            .replace('\u202F', ' ') // Narrow no-break space
            .trim()
    }

    private fun detectNewOrderScreen(allLower: List<String>): Boolean {
        val hasTitle = allLower.any {
            it == "new order" ||
                it.contains("market execution") ||
                it.contains("instant execution") ||
                it.contains("sell by market") ||
                it.contains("buy by market") ||
                it.contains("place order")
        }
        if (hasTitle) return true

        val hasBuyButton = allLower.any { it == "buy" || it.startsWith("buy ") }
        val hasSellButton = allLower.any { it == "sell" || it.startsWith("sell ") }
        val hasSlTpInputs = allLower.any { it == "stop loss" || it == "sl" } &&
            allLower.any { it == "take profit" || it == "tp" }
        val hasVolume = allLower.any { it == "volume" || it == "deviation" }
        return hasBuyButton && hasSellButton && (hasSlTpInputs || hasVolume)
    }

    private fun detectTradeTab(allLower: List<String>, isNewOrder: Boolean): Boolean {
        if (isNewOrder) return false
        val hasBalance = allLower.any { it.startsWith("balance") }
        val hasEquity = allLower.any { it.startsWith("equity") }
        val hasFreeMargin = allLower.any { it.contains("free margin") }
        val hasPositions = allLower.any { it == "positions" || it.startsWith("positions:") }
        return (hasBalance && hasEquity) || (hasEquity && hasFreeMargin) || (hasBalance && hasPositions)
    }

    private fun hasPositionsHeader(allLower: List<String>): Boolean {
        return allLower.any { it == "positions" || it.startsWith("positions:") }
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

            val matchedLabel = labels.firstOrNull { lower == it || lower == "$it:" || lower.startsWith("$it:") || lower.startsWith("$it ") }
                ?: continue

            // Try extracting number from the same token first (e.g. "Balance: 1 250.00")
            val remainder = tokens[i].substringAfter(matchedLabel, "").removePrefix(":").trim()
            if (remainder.isNotEmpty()) {
                val parsed = parseMoney(remainder)
                if (parsed != null) return parsed to remainder
            }

            // Otherwise check next 1..2 sibling tokens
            for (offset in 1..2) {
                if (i + offset < tokens.size) {
                    val candidate = tokens[i + offset]
                    val parsed = parseMoney(candidate)
                    if (parsed != null) return parsed to candidate
                }
            }
        }
        return null to null
    }

    private fun extractHeaderFloatingPnl(
        tokens: List<String>,
        positions: List<Mt5Position>
    ): Pair<Double, String>? {
        // MT5 Trade tab top toolbar shows total floating PnL right next to "Trade" or currency e.g. "-21.40 USD"
        for (i in 0 until minOf(tokens.size, 15)) {
            val t = tokens[i]
            val lower = t.lowercase()
            if (lower == "balance" || lower == "equity" || lower == "margin") break
            if (lower.contains("trade")) {
                for (offset in 1..3) {
                    if (i + offset < tokens.size) {
                        val cand = tokens[i + offset]
                        if (pureMoneyRegex.matches(cand)) {
                            val parsed = parseMoney(cand)
                            if (parsed != null) return parsed to cand
                        }
                    }
                }
            }
        }
        // Also accept explicit Profit / P/L label
        val explicit = extractLabeledMoney(tokens, listOf("profit", "p/l", "floating"))
        if (explicit.first != null && explicit.second != null && positions.isNotEmpty()) {
            return explicit.first!! to explicit.second!!
        }
        return null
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
            if (combinedMatch != null) {
                symbol = combinedMatch.groupValues[1].uppercase()
                side = combinedMatch.groupValues[2].uppercase()
                lots = combinedMatch.groupValues[3]
            } else {
                val sideMatch = sideLotsOnlyRegex.find(line)
                if (sideMatch != null && i > startIndex) {
                    val prev = tokens[i - 1]
                    if (currencySymbolRegex.matches(prev.trim())) {
                        symbol = prev.trim().uppercase()
                        side = sideMatch.groupValues[1].uppercase()
                        lots = sideMatch.groupValues[2]
                    }
                }
            }

            if (symbol != null && side != null && lots != null) {
                var profit: Double? = null
                var profitText = "UNKNOWN"
                var stopLoss: String? = null
                var takeProfit: String? = null

                val lookAheadEnd = minOf(tokens.size, i + 8)
                for (j in i + 1 until lookAheadEnd) {
                    val next = tokens[j]
                    val nextLower = next.lowercase()
                    if (symbolSideLotsRegex.containsMatchIn(next) || nextLower == "orders") break

                    slRegex.find(next)?.let { m ->
                        stopLoss = m.groupValues[1].trim()
                    }
                    tpRegex.find(next)?.let { m ->
                        takeProfit = m.groupValues[1].trim()
                    }
                    if (profit == null && pureMoneyRegex.matches(next)) {
                        val parsed = parseMoney(next)
                        if (parsed != null) {
                            profit = parsed
                            profitText = next
                        }
                    }
                }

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
        val cleaned = raw
            .replace(Regex("[A-Za-z$€£¥]"), "")
            .trim()
        val match = numberRegex.find(cleaned) ?: return null
        val compact = match.value.replace(" ", "")
        // Handle comma as thousands separator vs decimal comma
        val normalized = when {
            compact.contains(',') && compact.contains('.') -> compact.replace(",", "")
            compact.contains(',') && compact.substringAfterLast(',').length == 2 -> compact.replace(",", ".")
            else -> compact.replace(",", "")
        }
        return normalized.toDoubleOrNull()
    }
}
