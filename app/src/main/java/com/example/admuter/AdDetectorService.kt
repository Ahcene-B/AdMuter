package com.example.admuter

import android.accessibilityservice.AccessibilityService
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import java.text.DateFormat
import java.util.Date

class AdDetectorService : AccessibilityService() {

    private val handler = Handler(Looper.getMainLooper())
    private lateinit var prefs: Prefs
    private var connected = false
    private var inAd = false
    private var lastAdSeenAt = 0L
    private var lastCheckAt = 0L
    private var lastDumpAt = 0L
    private var skipShown = false
    private var lastBeepAt = 0L

    private class ScanResult(var adReason: String? = null, var skipVisible: Boolean = false)

    private val poller = object : Runnable {
        override fun run() {
            check()
            handler.postDelayed(this, if (inAd) FAST_POLL_MS else IDLE_POLL_MS)
        }
    }

    override fun onServiceConnected() {
        prefs = Prefs(this)
        connected = true
        AdAudioController.recoverIfNeeded(this)
        ToggleTileService.requestUpdate(this)
        handler.post(poller)
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (!connected || event?.packageName?.toString() != YOUTUBE) return
        if (SystemClock.elapsedRealtime() - lastCheckAt >= MIN_EVENT_CHECK_GAP_MS) check()
    }

    override fun onInterrupt() {}

    override fun onDestroy() {
        connected = false
        handler.removeCallbacks(poller)
        if (inAd) AdAudioController.onAdEnded(this)
        ToggleTileService.requestUpdate(this)
        super.onDestroy()
    }

    private fun check() {
        val now = SystemClock.elapsedRealtime()
        lastCheckAt = now

        if (!prefs.enabled) {
            if (inAd) {
                inAd = false
                AdAudioController.onAdEnded(this)
            }
            return
        }

        val result = runCatching { scanYouTube() }.getOrNull() ?: ScanResult()
        val reason = result.adReason

        if (reason != null) {
            lastAdSeenAt = now
            if (!inAd) {
                inAd = true
                skipShown = false
                prefs.lastDetection = "$reason at ${DateFormat.getTimeInstance().format(Date())}"
                Log.d(TAG, "Ad started ($reason)")
                AdAudioController.onAdStarted(this)
                handler.removeCallbacks(poller)
                handler.postDelayed(poller, FAST_POLL_MS)
            }
            if (result.skipVisible && !skipShown) {
                skipShown = true
                if (prefs.beepOnSkip && now - lastBeepAt >= BEEP_COOLDOWN_MS) {
                    lastBeepAt = now
                    Log.d(TAG, "Skip button appeared")
                    AdAudioController.beep()
                }
            } else if (!result.skipVisible) {
                skipShown = false
            }
        } else if (inAd && now - lastAdSeenAt >= prefs.restoreDelayMs) {
            inAd = false
            skipShown = false
            Log.d(TAG, "Ad ended")
            AdAudioController.onAdEnded(this)
        }
    }

    private fun scanYouTube(): ScanResult {
        val keywords = splitWords(prefs.extraKeywords)
        val skipWords = splitWords(prefs.skipKeywords)

        val now = SystemClock.elapsedRealtime()
        val dump = prefs.debug && now - lastDumpAt >= DUMP_INTERVAL_MS
        if (dump) {
            lastDumpAt = now
            Log.d(TAG, "===== YouTube screen dump =====")
        }

        val result = ScanResult()
        for (root in youTubeRoots()) {
            scan(root, keywords, skipWords, dump, result)
            if (result.adReason != null && result.skipVisible && !dump) break
        }
        return result
    }

    private fun splitWords(s: String) = s.split(',').map { it.trim().lowercase() }.filter { it.isNotEmpty() }

    private fun youTubeRoots(): List<AccessibilityNodeInfo> {
        val roots = windows.mapNotNull { it.root }
            .filter { it.packageName?.toString() == YOUTUBE }
            .toMutableList()
        if (roots.isEmpty()) {
            rootInActiveWindow?.takeIf { it.packageName?.toString() == YOUTUBE }?.let { roots.add(it) }
        }
        return roots
    }

    private fun scan(
        root: AccessibilityNodeInfo,
        keywords: List<String>,
        skipWords: List<String>,
        dump: Boolean,
        result: ScanResult,
    ) {
        val stack = ArrayDeque<Pair<AccessibilityNodeInfo, Int>>()
        stack.addLast(root to 0)
        var visited = 0
        while (stack.isNotEmpty() && visited < MAX_NODES) {
            val (node, depth) = stack.removeLast()
            visited++
            if (dump) Log.d(TAG, "  ".repeat(depth) + describe(node))
            if (node.isVisibleToUser) {
                if (result.adReason == null) result.adReason = matchNode(node, keywords)
                if (!result.skipVisible) result.skipVisible = isSkipAvailable(node, skipWords)
            }
            if (result.adReason != null && result.skipVisible && !dump) return
            for (i in node.childCount - 1 downTo 0) {
                node.getChild(i)?.let { stack.addLast(it to depth + 1) }
            }
        }
    }

    private fun isSkipAvailable(node: AccessibilityNodeInfo, skipWords: List<String>): Boolean {
        for (cs in listOf(node.text, node.contentDescription)) {
            val s = cs?.toString()?.trim() ?: continue
            if (s.isEmpty() || s.length > 40 || s.any { it.isDigit() }) continue
            if (SKIP_READY_REGEX.matches(s)) return true
            val lower = s.lowercase()
            if (skipWords.any { lower.contains(it) }) return true
        }
        return false
    }

    private fun matchNode(node: AccessibilityNodeInfo, keywords: List<String>): String? {
        val id = node.viewIdResourceName?.substringAfter(":id/")
        if (id != null && id in AD_VIEW_IDS) return "view id '$id'"

        for (cs in listOf(node.text, node.contentDescription)) {
            val s = cs?.toString()?.trim() ?: continue
            if (s.isEmpty() || s.length > 80) continue
            if (SKIP_REGEX.containsMatchIn(s)) return "text '$s'"
            if (COUNTDOWN_REGEX.containsMatchIn(s)) return "text '$s'"
            val lower = s.lowercase()
            val kw = keywords.firstOrNull { lower.contains(it) }
            if (kw != null) return "keyword '$kw' in '$s'"
        }
        return null
    }

    private fun describe(n: AccessibilityNodeInfo): String {
        val id = n.viewIdResourceName?.substringAfter(":id/") ?: "-"
        val cls = n.className?.toString()?.substringAfterLast('.') ?: "?"
        return "$id [$cls] text='${n.text ?: ""}' desc='${n.contentDescription ?: ""}' visible=${n.isVisibleToUser}"
    }

    companion object {
        const val YOUTUBE = "com.google.android.youtube"
        private const val TAG = "AdMuter"
        private const val IDLE_POLL_MS = 500L
        private const val FAST_POLL_MS = 100L
        private const val MIN_EVENT_CHECK_GAP_MS = 80L
        private const val DUMP_INTERVAL_MS = 3000L
        private const val MAX_NODES = 2000
        private const val BEEP_COOLDOWN_MS = 3000L

        private val AD_VIEW_IDS = setOf(
            "skip_ad_button",
            "skip_ad_button_text",
            "skip_ad_text",
            "modern_skip_ad_text",
            "ad_progress_text",
            "ad_countdown",
            "ad_time_remaining",
            "player_learn_more_button",
        )

        private val SKIP_REGEX = Regex("""(?i)\bskip\s+ads?\b""")
        private val SKIP_READY_REGEX = Regex("""(?i)\s*skip(\s+ads?)?\W*""")
        private val COUNTDOWN_REGEX = Regex("""(?i)\b(ad|ads|sponsored)\b.{0,40}?\b\d{1,2}:\d{2}\b""")
    }
}
