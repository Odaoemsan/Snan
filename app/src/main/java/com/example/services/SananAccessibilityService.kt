package com.example.services

import android.accessibilityservice.AccessibilityService
import android.os.Build
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo

/**
 * User-authorized AccessibilityService providing full on-demand screen interaction:
 * reading visible text, clicking buttons by visible label, scrolling, global navigation,
 * opening notification shade / quick settings, taking screenshots (API 30+), and locking screen (API 28+).
 */
class SananAccessibilityService : AccessibilityService() {

    override fun onServiceConnected() {
        super.onServiceConnected()
        AccessibilityBridge.attach(this)
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        val pkg = event?.packageName?.toString().orEmpty()
        if (pkg.isNotBlank() && pkg != packageName) {
            AccessibilityBridge.updateForegroundPackage(pkg)
        }
    }

    override fun onInterrupt() {}

    override fun onDestroy() {
        AccessibilityBridge.detach()
        super.onDestroy()
    }

    fun readVisibleTextSummary(maxItems: Int = 15): String {
        val root = rootInActiveWindow ?: return "ما قدرت أوصل لمحتوى الشاشة الحالية."
        val collected = mutableListOf<String>()
        collectTextNodes(root, collected, maxItems)
        return if (collected.isEmpty()) {
            "الشاشة الحالية ما فيها نص ظاهر قابل للقراءة."
        } else {
            collected.joinToString(separator = " • ")
        }
    }

    fun clickNodeByText(target: String): Boolean {
        val clean = target.trim().lowercase()
        if (clean.isBlank()) return false
        val root = rootInActiveWindow ?: return false
        return findAndClickNode(root, clean)
    }

    fun scrollScreen(forward: Boolean): Boolean {
        val root = rootInActiveWindow ?: return false
        val action = if (forward) {
            AccessibilityNodeInfo.ACTION_SCROLL_FORWARD
        } else {
            AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD
        }
        return findAndScrollNode(root, action)
    }

    fun lockScreenNow(): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            performGlobalAction(GLOBAL_ACTION_LOCK_SCREEN)
        } else {
            false
        }
    }

    fun takeScreenshotNow(): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            performGlobalAction(GLOBAL_ACTION_TAKE_SCREENSHOT)
        } else {
            false
        }
    }

    private fun findAndClickNode(node: AccessibilityNodeInfo?, query: String): Boolean {
        if (node == null) return false
        val text = (node.text ?: node.contentDescription)?.toString()?.trim()?.lowercase().orEmpty()
        if (text.isNotBlank() && (text == query || text.contains(query))) {
            var current: AccessibilityNodeInfo? = node
            repeat(5) {
                if (current != null && current!!.isClickable) {
                    return current!!.performAction(AccessibilityNodeInfo.ACTION_CLICK)
                }
                current = current?.parent
            }
        }
        for (i in 0 until node.childCount) {
            if (findAndClickNode(node.getChild(i), query)) return true
        }
        return false
    }

    private fun findAndScrollNode(node: AccessibilityNodeInfo?, scrollAction: Int): Boolean {
        if (node == null) return false
        if (node.isScrollable) {
            return node.performAction(scrollAction)
        }
        for (i in 0 until node.childCount) {
            if (findAndScrollNode(node.getChild(i), scrollAction)) return true
        }
        return false
    }

    private fun collectTextNodes(
        node: AccessibilityNodeInfo?,
        output: MutableList<String>,
        maxItems: Int
    ) {
        if (node == null || output.size >= maxItems) return
        val candidate = (node.text ?: node.contentDescription)?.toString()?.trim().orEmpty()
        if (candidate.length in 2..120 && candidate !in output) {
            output.add(candidate)
        }
        for (i in 0 until node.childCount) {
            if (output.size >= maxItems) break
            collectTextNodes(node.getChild(i), output, maxItems)
        }
    }
}
