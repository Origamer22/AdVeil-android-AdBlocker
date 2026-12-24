package com.adveil.app.detection

import java.util.Locale

/**
 * Pure-Kotlin analyzer inspecting flattened [UiNodeSnapshot] trees to detect active countdowns,
 * reward completion, premature-close warning dialogs, fullscreen WebViews, and scored
 * ad dismissal buttons while strictly filtering CTAs, mute/info/AdChoices controls, and click-traps.
 */
class AdNodeAnalyzer {

    fun analyze(
        nodes: List<UiNodeSnapshot>,
        screenWidth: Int,
        screenHeight: Int
    ): AdAnalysisResult {
        if (nodes.isEmpty() || screenWidth <= 0 || screenHeight <= 0) {
            return AdAnalysisResult()
        }

        val hasFullscreenWebView = detectFullscreenWebView(nodes, screenWidth, screenHeight)
        val rewardGranted = detectRewardGranted(nodes)
        val parsedCountdown = if (rewardGranted) {
            null
        } else {
            detectCountdownSeconds(nodes, screenWidth, screenHeight)
        }
        val hasActiveCountdown = !rewardGranted && parsedCountdown != null
        val remainingSeconds = if (hasActiveCountdown) parsedCountdown else null

        val hasLoseRewardDialog = detectLoseRewardDialog(nodes)
        val resumeDialogButton = if (hasLoseRewardDialog) {
            findBestResumeDialogButton(nodes)
        } else {
            null
        }

        val bestCloseCandidate = if (hasLoseRewardDialog) {
            null
        } else {
            findBestCloseCandidate(nodes, screenWidth, screenHeight, hasActiveCountdown)
        }

        return AdAnalysisResult(
            hasActiveCountdown = hasActiveCountdown,
            remainingSeconds = remainingSeconds,
            rewardGranted = rewardGranted,
            resumeDialogButton = resumeDialogButton,
            bestCloseCandidate = bestCloseCandidate,
            hasFullscreenWebView = hasFullscreenWebView
        )
    }

    // region Fullscreen WebView Detection

    private fun detectFullscreenWebView(
        nodes: List<UiNodeSnapshot>,
        screenWidth: Int,
        screenHeight: Int
    ): Boolean {
        val minWidthX100 = screenWidth.toLong() * 70L
        val minHeightX100 = screenHeight.toLong() * 70L

        return nodes.any { node ->
            if (!node.isVisibleToUser || !node.bounds.isValid) return@any false
            val cls = node.className?.lowercase(Locale.ROOT) ?: return@any false
            if (!cls.contains("webview")) return@any false

            val visibleW = (node.bounds.right.coerceIn(0, screenWidth) -
                node.bounds.left.coerceIn(0, screenWidth)).coerceAtLeast(0)
            val visibleH = (node.bounds.bottom.coerceIn(0, screenHeight) -
                node.bounds.top.coerceIn(0, screenHeight)).coerceAtLeast(0)

            visibleW.toLong() * 100L >= minWidthX100 && visibleH.toLong() * 100L >= minHeightX100
        }
    }

    // endregion

    // region Reward Granted Detection

    private fun detectRewardGranted(nodes: List<UiNodeSnapshot>): Boolean {
        return nodes.any { node ->
            if (!node.isVisibleToUser) return@any false
            matchesRewardGranted(node.text) || matchesRewardGranted(node.contentDescription)
        }
    }

    private fun matchesRewardGranted(raw: String?): Boolean {
        val text = normalizeText(raw)
        if (text.isEmpty()) return false
        return REWARD_GRANTED_REGEX.containsMatchIn(text) &&
            !REWARD_NEGATION_REGEX.containsMatchIn(text)
    }

    // endregion

    // region Countdown Detection

    private fun detectCountdownSeconds(
        nodes: List<UiNodeSnapshot>,
        screenWidth: Int,
        screenHeight: Int
    ): Int? {
        var bestTier = Int.MAX_VALUE
        var bestSeconds: Int? = null

        for (node in nodes) {
            if (!node.isVisibleToUser) continue
            val rawText = node.text?.takeIf { it.isNotBlank() } ?: node.contentDescription ?: continue
            val normalized = normalizeText(rawText)
            if (normalized.isEmpty() || normalized.length > MAX_COUNTDOWN_TEXT_LENGTH) continue

            if (hasGlobalCountdownExclusion(normalized, node.viewIdResourceName)) continue

            val match = parseNodeCountdown(normalized, node, screenWidth, screenHeight) ?: continue
            val (tier, seconds) = match
            if (tier < bestTier || (tier == bestTier && (bestSeconds == null || seconds > bestSeconds))) {
                bestTier = tier
                bestSeconds = seconds
            }
        }

        return bestSeconds
    }

    private fun hasGlobalCountdownExclusion(
        normalizedText: String,
        viewIdResourceName: String?
    ): Boolean {
        if (hasTextCountdownExclusion(normalizedText)) return true
        val idEntry = extractIdEntry(viewIdResourceName)
        if (idEntry.isNotEmpty() && COUNTDOWN_EXCLUDED_ID_TOKENS.any { idEntry.contains(it) }) {
            return true
        }
        return false
    }

    private fun hasTextCountdownExclusion(normalizedText: String): Boolean {
        if (normalizedText.contains('%')) return true
        if (CURRENCY_REGEX.containsMatchIn(normalizedText)) return true
        if (DATE_REGEX.containsMatchIn(normalizedText)) return true
        if (ID_NUMBER_REGEX.containsMatchIn(normalizedText)) return true
        if (CLOCK_AM_PM_REGEX.containsMatchIn(normalizedText)) return true
        if (HUD_NOUN_REGEX.containsMatchIn(normalizedText)) return true
        return false
    }

    private fun parseNodeCountdown(
        normalized: String,
        node: UiNodeSnapshot,
        screenWidth: Int,
        screenHeight: Int
    ): Pair<Int, Int>? {
        // Tier 1C: Explicit ad phrase + MM:SS (0:XX / 1:XX)
        COUNTDOWN_TIER_1C_REGEX.find(normalized)?.let { m ->
            val sec = parseMinSecInRange(m.groupValues[1], m.groupValues[2])
            if (sec != null) return 1 to sec
        }

        // Tier 1D: MM:SS + left/remaining
        COUNTDOWN_TIER_1D_REGEX.find(normalized)?.let { m ->
            val sec = parseMinSecInRange(m.groupValues[1], m.groupValues[2])
            if (sec != null) return 1 to sec
        }

        // Tier 1A: Explicit ad phrase + seconds
        COUNTDOWN_TIER_1A_REGEX.find(normalized)?.let { m ->
            val sec = m.groupValues[1].toIntOrNull()
            if (sec != null && sec in 1..MAX_COUNTDOWN_SECONDS) return 1 to sec
        }

        // Tier 1B: Seconds + left/remaining
        COUNTDOWN_TIER_1B_REGEX.find(normalized)?.let { m ->
            val sec = m.groupValues[1].toIntOrNull()
            if (sec != null && sec in 1..MAX_COUNTDOWN_SECONDS) return 1 to sec
        }

        // Tier 2: Standalone 0:XX / 1:XX
        COUNTDOWN_TIER_2_REGEX.matchEntire(normalized)?.let { m ->
            val sec = parseMinSecInRange(m.groupValues[1], m.groupValues[2])
            if (sec != null) return 2 to sec
        }

        // Tier 3: Standalone explicit seconds suffix ("15s", "15 sec", "15 seconds")
        COUNTDOWN_TIER_3_REGEX.matchEntire(normalized)?.let { m ->
            val sec = m.groupValues[1].toIntOrNull()
            if (sec != null && sec in 1..MAX_COUNTDOWN_SECONDS) return 3 to sec
        }

        // Tier 4: Bare 1..60 integer in compact top-18% badge
        COUNTDOWN_TIER_4_REGEX.matchEntire(normalized)?.let { m ->
            val sec = m.groupValues[1].toIntOrNull()
            if (sec != null && sec in 1..MAX_BARE_COUNTDOWN_SECONDS) {
                val bounds = node.bounds
                val fitsTopBadge = bounds.isValid &&
                    bounds.top >= 0 &&
                    bounds.top < screenHeight * 0.18f &&
                    bounds.width <= screenWidth * 0.25f &&
                    bounds.height <= screenHeight * 0.12f
                if (fitsTopBadge) {
                    val desc = normalizeText(node.contentDescription)
                    if (desc.isEmpty() || !hasTextCountdownExclusion(desc)) {
                        return 4 to sec
                    }
                }
            }
        }

        return null
    }

    private fun parseMinSecInRange(minStr: String, secStr: String): Int? {
        val min = minStr.toIntOrNull() ?: return null
        val sec = secStr.toIntOrNull() ?: return null
        val total = min * 60 + sec
        return total.takeIf { it in 1..MAX_COUNTDOWN_SECONDS }
    }

    // endregion

    // region Premature-Close "Lose Reward?" Dialog Guard

    private fun detectLoseRewardDialog(nodes: List<UiNodeSnapshot>): Boolean {
        return nodes.any { node ->
            if (!node.isVisibleToUser) return@any false
            matchesLoseRewardWarning(node.text) || matchesLoseRewardWarning(node.contentDescription)
        }
    }

    private fun matchesLoseRewardWarning(raw: String?): Boolean {
        val lower = normalizeText(raw).lowercase(Locale.ROOT)
        if (lower.isEmpty()) return false
        if (LOSE_REWARD_WARNING_PHRASES.any { lower.contains(it) }) return true
        return INCOMPLETE_WORD_REGEX.containsMatchIn(lower)
    }

    private fun findBestResumeDialogButton(nodes: List<UiNodeSnapshot>): UiNodeSnapshot? {
        var bestNode: UiNodeSnapshot? = null
        var bestScore = Int.MIN_VALUE

        for (node in nodes) {
            if (!node.isVisibleToUser || !node.isEnabled || !node.isClickable) continue
            // Reject inverted bounds; allow zero bounds for shorthand tests while preferring valid bounds
            if (node.bounds.right < node.bounds.left || node.bounds.bottom < node.bounds.top) continue
            if (isCtaNode(node)) continue

            val label = normalizeText(
                node.text?.takeIf { it.isNotBlank() } ?: node.contentDescription
            ).lowercase(Locale.ROOT)
            if (label.isEmpty() || label.length > MAX_RESUME_LABEL_LENGTH) continue

            val score = scoreResumeLabel(label) ?: continue
            val currentBest = bestNode
            if (currentBest == null ||
                score > bestScore ||
                (score == bestScore && isBetterResumeTieBreak(node, currentBest))
            ) {
                bestNode = node
                bestScore = score
            }
        }

        return bestNode
    }

    private fun scoreResumeLabel(label: String): Int? {
        // Check explicit "don't close" / "do not close" BEFORE negative "close" word rejection
        if (label == "don't close" || label == "do not close") return 80

        if (RESUME_NEGATIVE_EXIT_REGEX.containsMatchIn(label)) return null

        return when {
            label in RESUME_EXACT_100 -> 100
            label in RESUME_EXACT_95 -> 95
            label in RESUME_EXACT_90 -> 90
            label in RESUME_EXACT_85 -> 85
            label in RESUME_EXACT_80 -> 80
            label.contains("resume") ||
                label.contains("keep watching") ||
                label.contains("continue watching") -> 70
            label.contains("continue") ||
                label.contains("stay") ||
                label.contains("cancel") -> 60
            else -> null
        }
    }

    private fun isBetterResumeTieBreak(candidate: UiNodeSnapshot, current: UiNodeSnapshot): Boolean {
        if (candidate.bounds.isValid != current.bounds.isValid) {
            return candidate.bounds.isValid
        }
        return candidate.nodeId < current.nodeId
    }

    // endregion

    // region Close / Skip / Forward / Corner Scoring & Negative Filters

    private fun findBestCloseCandidate(
        nodes: List<UiNodeSnapshot>,
        screenWidth: Int,
        screenHeight: Int,
        hasActiveCountdown: Boolean
    ): CloseCandidate? {
        val candidates = mutableListOf<CloseCandidate>()

        for (node in nodes) {
            if (!passesClosePreFilters(node, screenWidth, screenHeight)) continue

            val scored = scoreCloseCandidate(node, screenWidth, screenHeight, hasActiveCountdown)
            if (scored != null) {
                candidates.add(scored)
            }
        }

        return candidates.minWithOrNull(CLOSE_CANDIDATE_COMPARATOR)
    }

    private fun passesClosePreFilters(
        node: UiNodeSnapshot,
        screenWidth: Int,
        screenHeight: Int
    ): Boolean {
        if (!node.isVisibleToUser || !node.isEnabled || !node.bounds.isValid) return false

        val bounds = node.bounds
        // Must intersect visible screen area
        if (bounds.right <= 0 || bounds.bottom <= 0 ||
            bounds.left >= screenWidth || bounds.top >= screenHeight
        ) {
            return false
        }

        // Reject oversized click-trap overlays (> 35% screen width OR > 20% screen height)
        if (bounds.width.toLong() * 100L > screenWidth.toLong() * 35L ||
            bounds.height.toLong() * 100L > screenHeight.toLong() * 20L
        ) {
            return false
        }

        if (isCtaNode(node)) return false
        if (isNonCloseUtilityControl(node)) return false

        return true
    }

    private fun isCtaNode(node: UiNodeSnapshot): Boolean {
        val normText = normalizeText(node.text).lowercase(Locale.ROOT)
        val normDesc = normalizeText(node.contentDescription).lowercase(Locale.ROOT)

        if (matchesCtaText(normText) || matchesCtaText(normDesc)) return true

        val idEntry = extractIdEntry(node.viewIdResourceName)
        if (idEntry.isNotEmpty()) {
            if (CTA_ID_SUBSTRINGS.any { idEntry.contains(it) }) return true
            val idTokens = idEntry.split(NON_ALNUM_REGEX)
            if (idTokens.any { it in CTA_ID_EXACT_TOKENS }) return true
        }

        return false
    }

    private fun matchesCtaText(lowerText: String): Boolean {
        if (lowerText.isEmpty()) return false
        if (CTA_TEXT_PHRASES.any { lowerText.contains(it) }) return true
        return CTA_WORD_REGEX.containsMatchIn(lowerText)
    }

    private fun isNonCloseUtilityControl(node: UiNodeSnapshot): Boolean {
        val idEntry = extractIdEntry(node.viewIdResourceName)
        if (idEntry.isNotEmpty() && UTILITY_ID_SUBSTRINGS.any { idEntry.contains(it) }) {
            return true
        }

        val normText = normalizeText(node.text).lowercase(Locale.ROOT)
        val normDesc = normalizeText(node.contentDescription).lowercase(Locale.ROOT)
        return matchesUtilityLabel(normText) || matchesUtilityLabel(normDesc)
    }

    private fun matchesUtilityLabel(lowerText: String): Boolean {
        if (lowerText.isEmpty()) return false
        if (lowerText in UTILITY_EXACT_ICONS) return true
        if (UTILITY_LABEL_SUBSTRINGS.any { lowerText.contains(it) }) return true
        return INFO_WORD_REGEX.containsMatchIn(lowerText)
    }

    private fun scoreCloseCandidate(
        node: UiNodeSnapshot,
        screenWidth: Int,
        screenHeight: Int,
        hasActiveCountdown: Boolean
    ): CloseCandidate? {
        val idEntry = extractIdEntry(node.viewIdResourceName)
        val clickableBonus = if (node.isClickable) 5 else 0

        // Tier 1: Known Ad SDK Close / Skip / Forward Resource IDs (score 100..115)
        val sdkKind = matchSdkResourceId(idEntry)
        if (sdkKind != null) {
            val labelBonus = if (matchLabelCandidate(node) != null) 10 else 0
            return CloseCandidate(
                node = node,
                score = 100 + labelBonus + clickableBonus,
                kind = sdkKind,
                reason = "sdk_id:$idEntry"
            )
        }

        // Tier 2: Accessible Labels (exact 85..90, phrase 70..75)
        val labelMatch = matchLabelCandidate(node)
        if (labelMatch != null) {
            return CloseCandidate(
                node = node,
                score = labelMatch.baseScore + clickableBonus,
                kind = labelMatch.kind,
                reason = labelMatch.reason
            )
        }

        // Tier 3: Top-Corner Geometry Heuristic (55 or 65; suppressed during active countdown)
        if (!hasActiveCountdown) {
            return matchHeuristicCornerCandidate(node, screenWidth, screenHeight)
        }

        return null
    }

    private fun matchSdkResourceId(idEntry: String): CloseKind? {
        if (idEntry.isEmpty()) return null
        if (idEntry in SDK_CLOSE_IDS || SDK_CLOSE_ID_SUFFIXES.any { idEntry.endsWith(it) }) {
            return CloseKind.CLOSE
        }
        if (idEntry in SDK_SKIP_IDS || SDK_SKIP_ID_SUFFIXES.any { idEntry.endsWith(it) }) {
            return CloseKind.SKIP
        }
        if (idEntry in SDK_FORWARD_IDS || SDK_FORWARD_ID_SUFFIXES.any { idEntry.endsWith(it) }) {
            return CloseKind.FORWARD
        }
        return null
    }

    private data class LabelMatch(
        val baseScore: Int,
        val kind: CloseKind,
        val reason: String
    )

    private fun matchLabelCandidate(node: UiNodeSnapshot): LabelMatch? {
        val textMatch = matchSingleLabel(normalizeText(node.text).lowercase(Locale.ROOT))
        val descMatch = matchSingleLabel(normalizeText(node.contentDescription).lowercase(Locale.ROOT))

        return when {
            textMatch == null -> descMatch
            descMatch == null -> textMatch
            descMatch.baseScore > textMatch.baseScore -> descMatch
            textMatch.baseScore > descMatch.baseScore -> textMatch
            descMatch.kind.ordinal < textMatch.kind.ordinal -> descMatch
            else -> textMatch
        }
    }

    private fun matchSingleLabel(lower: String): LabelMatch? {
        if (lower.isEmpty()) return null

        // Exact matches (base 85)
        if (lower in EXACT_CLOSE_LABELS) {
            return LabelMatch(85, CloseKind.CLOSE, "label_exact:$lower")
        }
        if (lower in EXACT_SKIP_LABELS) {
            return LabelMatch(85, CloseKind.SKIP, "label_exact:$lower")
        }
        if (lower in EXACT_FORWARD_LABELS) {
            return LabelMatch(85, CloseKind.FORWARD, "label_exact:$lower")
        }

        // Phrase matches (base 70, bounded length)
        if (lower.length <= MAX_CLOSE_PHRASE_LENGTH) {
            PHRASE_CLOSE_REGEX.find(lower)?.let {
                return LabelMatch(70, CloseKind.CLOSE, "label_phrase:${it.value}")
            }
            PHRASE_SKIP_REGEX.find(lower)?.let {
                return LabelMatch(70, CloseKind.SKIP, "label_phrase:${it.value}")
            }
            PHRASE_FORWARD_REGEX.find(lower)?.let {
                return LabelMatch(70, CloseKind.FORWARD, "label_phrase:${it.value}")
            }
        }

        return null
    }

    private fun matchHeuristicCornerCandidate(
        node: UiNodeSnapshot,
        screenWidth: Int,
        screenHeight: Int
    ): CloseCandidate? {
        if (!node.isClickable) return null

        val simpleClass = node.className
            ?.substringAfterLast('.')
            ?.substringAfterLast('$')
            ?.lowercase(Locale.ROOT)
        if (!simpleClass.isNullOrEmpty() && simpleClass in HEURISTIC_EXCLUDED_CLASSES) {
            return null
        }

        val normText = normalizeText(node.text)
        if (normText.isNotEmpty()) {
            if (normText.length > 3 ||
                normText.contains('%') ||
                BARE_OR_SEC_NUMBER_REGEX.matches(normText) ||
                COLON_NUMBER_REGEX.matches(normText)
            ) {
                return null
            }
        }

        val normDesc = normalizeText(node.contentDescription)
        if (normDesc.length > 16) {
            return null
        }

        val bounds = node.bounds
        if (bounds.top < 0) return null
        if (bounds.bottom > screenHeight * 0.16f) return null
        if (bounds.centerY > screenHeight * 0.14f) return null

        val isTopLeft = bounds.centerX <= screenWidth * 0.20f
        val isTopRight = bounds.centerX >= screenWidth * 0.80f
        if (!isTopLeft && !isTopRight) return null

        val maxW = minOf(screenWidth * 0.18f, 220f)
        val maxH = minOf(screenHeight * 0.12f, 220f)
        if (bounds.width < 16 || bounds.width > maxW) return null
        if (bounds.height < 16 || bounds.height > maxH) return null

        val aspectRatio = bounds.width.toFloat() / bounds.height.toFloat()
        if (aspectRatio < 0.4f || aspectRatio > 2.5f) return null

        return if (isTopRight) {
            CloseCandidate(
                node = node,
                score = 65,
                kind = CloseKind.HEURISTIC_CORNER,
                reason = "heuristic_top_right"
            )
        } else {
            CloseCandidate(
                node = node,
                score = 55,
                kind = CloseKind.HEURISTIC_CORNER,
                reason = "heuristic_top_left"
            )
        }
    }

    // endregion

    // region Normalization Helpers

    private fun normalizeText(raw: String?): String {
        if (raw.isNullOrBlank()) return ""
        return raw.replace('\u00A0', ' ').trim().replace(WHITESPACE_REGEX, " ")
    }

    private fun extractIdEntry(viewIdResourceName: String?): String {
        if (viewIdResourceName.isNullOrBlank()) return ""
        return viewIdResourceName.substringAfterLast('/').trim().lowercase(Locale.ROOT)
    }

    // endregion

    companion object {
        private const val MAX_COUNTDOWN_TEXT_LENGTH = 48
        private const val MAX_COUNTDOWN_SECONDS = 90
        private const val MAX_BARE_COUNTDOWN_SECONDS = 60
        private const val MAX_RESUME_LABEL_LENGTH = 36
        private const val MAX_CLOSE_PHRASE_LENGTH = 28

        private val WHITESPACE_REGEX = Regex("""\s+""")
        private val NON_ALNUM_REGEX = Regex("""[^a-z0-9]+""")

        // Countdown exclusion patterns
        private val CURRENCY_REGEX = Regex("""[\$€£¥]""")
        private val DATE_REGEX = Regex("""\b\d{1,4}[/-]\d{1,2}(?:[/-]\d{1,4})?\b""")
        private val ID_NUMBER_REGEX = Regex("""(?:#\d+|\bid\s*[:#]?\s*\d+)""", RegexOption.IGNORE_CASE)
        private val CLOCK_AM_PM_REGEX = Regex("""\b(?:am|pm|a\.m\.|p\.m\.)\b""", RegexOption.IGNORE_CASE)
        private val HUD_NOUN_REGEX = Regex(
            """\b(?:battery|score|coins?|gems?|gold|diamonds?|level|lvl|hp|health|fps|ping|rank|stage|wave|stars?|points?|pts)\b""",
            RegexOption.IGNORE_CASE
        )
        private val COUNTDOWN_EXCLUDED_ID_TOKENS = listOf(
            "battery", "clock", "system_time", "current_time", "status_bar",
            "score", "coin", "gem", "gold", "level", "lvl", "hp", "fps", "ping", "date", "percent"
        )

        // 4-Tier Countdown regexes
        private val COUNTDOWN_TIER_1C_REGEX = Regex(
            """\b(?:reward\s+(?:in|granted\s+in|after)|skip\s+(?:in|after)|(?:ad|video)\s+ends?\s+in|ends?\s+in|clos(?:e|es|ing)\s+in|next\s+in|remaining)\D{0,8}(?<!\d)0?([01]):([0-5]\d)(?!:\d|\d)\b""",
            RegexOption.IGNORE_CASE
        )
        private val COUNTDOWN_TIER_1D_REGEX = Regex(
            """^0?([01]):([0-5]\d)\s*(?:left|remaining)$""",
            RegexOption.IGNORE_CASE
        )
        private val COUNTDOWN_TIER_1A_REGEX = Regex(
            """\b(?:reward\s+(?:in|granted\s+in|after)|skip\s+(?:in|after)|(?:ad|video)\s+ends?\s+in|ends?\s+in|clos(?:e|es|ing)\s+in|next\s+in|remaining|seconds?\s+left)\D{0,6}(?<!\d)(\d+)(?!\d|\s*[:%/])\s*(?:s|sec|secs|seconds?)?(?:\b|$)""",
            RegexOption.IGNORE_CASE
        )
        private val COUNTDOWN_TIER_1B_REGEX = Regex(
            """(?<!\d)(\d+)(?!\d|\s*[:%/])\s*(?:s|sec|secs|seconds?)\s+(?:left|remaining)\b""",
            RegexOption.IGNORE_CASE
        )
        private val COUNTDOWN_TIER_2_REGEX = Regex("""^0?([01]):([0-5]\d)$""")
        private val COUNTDOWN_TIER_3_REGEX = Regex(
            """^(\d+)\s*(?:s|sec|secs|seconds?)$""",
            RegexOption.IGNORE_CASE
        )
        private val COUNTDOWN_TIER_4_REGEX = Regex("""^(\d{1,2})$""")

        // Reward granted patterns (negative lookahead prevents "Reward granted in 5s")
        private val REWARD_GRANTED_REGEX = Regex(
            """\b(?:reward\s+(?:granted|earned|unlocked|received|claimed)(?!\s+(?:in|after)\b)|you(?:'ve|\s+have)?\s+earned\s+(?:a\s+|your\s+)?reward|you\s+(?:can|may)\s+now\s+close|safe\s+to\s+close|(?:ad|video)\s+(?:complete|completed|finished)|thanks?\s+(?:you\s+)?for\s+watching)\b""",
            RegexOption.IGNORE_CASE
        )
        private val REWARD_NEGATION_REGEX = Regex(
            """\b(?:not|won't|will\s+not|no)\s+(?:be\s+)?(?:receive|received|earn|earned|get|grant|granted|unlocked|claimed)\b""",
            RegexOption.IGNORE_CASE
        )

        // Premature-close "Lose Reward?" dialog patterns
        private val LOSE_REWARD_WARNING_PHRASES = listOf(
            "lose your reward",
            "lose reward",
            "lose the reward",
            "forfeit",
            "won't receive",
            "will not receive",
            "won't get your reward",
            "will not get your reward",
            "no reward",
            "close video?",
            "close ad?",
            "skip video?",
            "skip ad?",
            "leave ad?",
            "exit ad?",
            "watch until the end",
            "watch till the end",
            "are you sure you want to close",
            "are you sure you want to leave",
            "are you sure you want to skip",
            "are you sure you want to exit"
        )
        private val INCOMPLETE_WORD_REGEX = Regex("""\bincomplete\b""")
        private val RESUME_NEGATIVE_EXIT_REGEX = Regex(
            """\b(?:close|leave|skip|exit|quit|yes|confirm|forfeit|dismiss|discard|lose|stop|end ad|give up)\b"""
        )
        private val RESUME_EXACT_100 = setOf("resume", "resume video", "resume ad", "resume watching")
        private val RESUME_EXACT_95 = setOf("keep watching", "continue watching")
        private val RESUME_EXACT_90 = setOf("continue", "continue ad", "continue video")
        private val RESUME_EXACT_85 = setOf("stay", "stay here", "watch", "watch video", "watch ad")
        private val RESUME_EXACT_80 = setOf(
            "cancel", "no", "no, keep watching", "don't close", "do not close",
            "go back", "back to ad", "return to ad"
        )

        // Strict CTA negative filter patterns
        private val CTA_TEXT_PHRASES = listOf(
            "install", "download", "get it", "get now", "get app", "get free", "get the app",
            "open app", "open in", "open store", "play now", "play free", "try now", "try free",
            "learn more", "shop now", "buy now", "order now", "sign up", "subscribe",
            "visit site", "visit website", "google play", "app store", "free download",
            "tap to install", "tap to play", "start playing", "claim offer",
            "see more", "view more", "more info"
        )
        private val CTA_WORD_REGEX = Regex(
            """\b(?:get|open|play|install|download|shop|buy|cta|store|website)\b"""
        )
        private val CTA_ID_SUBSTRINGS = listOf(
            "cta", "install", "download", "call_to_action", "store_badge", "store_btn",
            "app_store", "play_store", "shop", "buy", "learn_more", "visit", "landing",
            "click_area", "click_overlay", "open_browser", "open_store"
        )
        private val CTA_ID_EXACT_TOKENS = setOf(
            "cta", "install", "download", "get", "open", "store", "shop", "buy", "play"
        )

        // Mute / Info / AdChoices / Privacy / Report / Replay negative filter patterns
        private val UTILITY_ID_SUBSTRINGS = listOf(
            "mute", "unmute", "volume", "sound", "audio", "speaker",
            "info", "privacy", "adchoices", "ad_choices", "ad_choice", "why_this_ad", "about_ad",
            "report", "feedback", "dislike", "flag",
            "pause", "replay", "restart", "refresh", "share", "like",
            "more_options", "menu", "settings"
        )
        private val UTILITY_LABEL_SUBSTRINGS = listOf(
            "adchoices", "ad choices", "why this ad", "about this ad",
            "mute", "unmute", "volume", "sound", "audio",
            "privacy", "report", "feedback", "dislike",
            "replay", "restart", "pause", "share", "settings"
        )
        private val UTILITY_EXACT_ICONS = setOf("i", "ⓘ", "ℹ", "ℹ️", "?")
        private val INFO_WORD_REGEX = Regex("""\binfo\b""")

        // Tier 1 SDK close / skip / forward IDs
        private val SDK_CLOSE_IDS = setOf(
            "al_close", "applovin_close", "ia_tv_close_button", "ia_iv_close_button",
            "mraid_close", "mraid_close_indicator", "tt_video_ad_close", "tt_video_ad_close_layout",
            "pangle_close", "mbridge_iv_close", "mbridge_tv_close", "mbridge_windwv_close",
            "vungle_close", "close_button", "close_btn", "btn_close", "iv_close", "img_close",
            "ad_close", "ad_close_button", "close_ad", "close_ad_button", "exo_close",
            "cb_close", "inmobi_close", "tj_close", "moloco_close", "bigo_close",
            "sim_ad_close_btn", "btn_sim_close"
        )
        private val SDK_CLOSE_ID_SUFFIXES = listOf(
            "_close", "_close_btn", "_close_button", "_close_icon", "_close_layout"
        )
        private val SDK_SKIP_IDS = setOf(
            "al_skip", "applovin_skip", "ia_tv_skip", "ia_iv_skip", "vungle_skip",
            "skip_button", "skip_btn", "btn_skip", "ad_skip", "ad_skip_button",
            "tt_video_ad_skip"
        )
        private val SDK_SKIP_ID_SUFFIXES = listOf("_skip", "_skip_btn", "_skip_button")
        private val SDK_FORWARD_IDS = setOf(
            "sim_ad_forward_btn", "btn_sim_forward", "ad_forward",
            "forward_btn", "forward_button", "btn_forward", "next_btn", "btn_next"
        )
        private val SDK_FORWARD_ID_SUFFIXES = listOf("_forward_btn", "_forward_button")

        // Tier 2 Accessible labels
        private val EXACT_CLOSE_LABELS = setOf(
            "close", "close ad", "close button", "close video", "close interstitial",
            "close popup", "dismiss", "dismiss ad", "done", "exit", "exit ad",
            "x", "✕", "×", "✖", "╳", "⨯", "⨉", "ⓧ"
        )
        private val EXACT_SKIP_LABELS = setOf(
            "skip", "skip ad", "skip video", "skip >>", "skip >", "skip ›", "skip »"
        )
        private val EXACT_FORWARD_LABELS = setOf(
            ">>", "»", "››", "▶|", "⏭", "next", "forward", "continue to end card"
        )
        private val PHRASE_CLOSE_REGEX = Regex(
            """\b(?:close ad|close video|close button|close interstitial|close dialog|dismiss ad|dismiss video|exit ad|tap to close|click to close)\b"""
        )
        private val PHRASE_SKIP_REGEX = Regex(
            """\b(?:skip ad|skip video|skip intro|skip preview|skip this ad|tap to skip)\b"""
        )
        private val PHRASE_FORWARD_REGEX = Regex(
            """\b(?:continue to end card|next stage|fast forward|skip forward)\b"""
        )

        // Tier 3 Heuristic corner guards
        private val HEURISTIC_EXCLUDED_CLASSES = setOf(
            "webview", "videoview", "surfaceview", "textureview", "progressbar",
            "seekbar", "edittext", "checkbox", "switch", "recyclerview",
            "listview", "scrollview"
        )
        private val BARE_OR_SEC_NUMBER_REGEX = Regex("""^\d+s?$""", RegexOption.IGNORE_CASE)
        private val COLON_NUMBER_REGEX = Regex("""^\d+:\d+$""")

        // Deterministic tie-breaking comparator (best candidate sorts FIRST)
        private val CLOSE_CANDIDATE_COMPARATOR = Comparator<CloseCandidate> { a, b ->
            // 1. Highest score
            b.score.compareTo(a.score).takeIf { it != 0 }?.let { return@Comparator it }
            // 2. Kind priority: CLOSE < SKIP < FORWARD < HEURISTIC_CORNER
            a.kind.ordinal.compareTo(b.kind.ordinal).takeIf { it != 0 }?.let { return@Comparator it }
            // 3. Rightmost position
            b.node.bounds.right.compareTo(a.node.bounds.right).takeIf { it != 0 }?.let { return@Comparator it }
            // 4. Topmost position
            a.node.bounds.top.compareTo(b.node.bounds.top).takeIf { it != 0 }?.let { return@Comparator it }
            // 5. Clickable before non-clickable
            b.node.isClickable.compareTo(a.node.isClickable).takeIf { it != 0 }?.let { return@Comparator it }
            // 6. Lowest nodeId
            a.node.nodeId.compareTo(b.node.nodeId)
        }
    }
}
