package com.example.autoreply

import android.accessibilityservice.AccessibilityService
import android.content.Intent
import android.os.Bundle
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo

class ReplyAccessibility : AccessibilityService() {
    companion object {
        @Volatile var instance: ReplyAccessibility? = null
        const val IG = "com.instagram.android"
    }

    private lateinit var store: Store

    override fun onServiceConnected() {
        instance = this
        store = Store(this)
        store.log("accessibility connected")
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {}
    override fun onInterrupt() {}

    override fun onUnbind(intent: Intent?): Boolean {
        instance = null
        return super.onUnbind(intent)
    }

    override fun onDestroy() {
        instance = null
        super.onDestroy()
    }

    fun goHome() {
        performGlobalAction(GLOBAL_ACTION_HOME)
    }

    /** Waits for the Instagram chat, types the text and taps Send. Runs on a background thread. */
    fun typeAndSend(text: String): Boolean {
        var edit: AccessibilityNodeInfo? = null
        for (i in 1..15) {
            Thread.sleep(1000)
            val root = rootInActiveWindow ?: continue
            if (root.packageName?.toString() != IG) continue
            edit = findEdit(root, 0)
            if (edit != null) break
        }
        if (edit == null) {
            store.log("step failed: message box not found (is Instagram open? is 'Display over other apps' on?)")
            return false
        }
        edit.performAction(AccessibilityNodeInfo.ACTION_FOCUS)
        val args = Bundle()
        args.putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, text)
        if (!edit.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)) {
            store.log("step failed: could not type the text")
            return false
        }
        store.log("typed the text")

        for (i in 1..6) {
            Thread.sleep(700)
            val root = rootInActiveWindow ?: continue
            val send = findSend(root, 0)
            if (send != null && clickNode(send)) {
                store.log("tapped Send")
                Thread.sleep(1500)
                return true
            }
        }
        val items = mutableListOf<String>()
        rootInActiveWindow?.let { dump(it, 0, items) }
        store.log("step failed: Send button not found. Visible items: " + items.take(25).joinToString(" | "))
        return false
    }

    private fun findEdit(n: AccessibilityNodeInfo, depth: Int): AccessibilityNodeInfo? {
        if (depth > 40) return null
        if (n.className?.toString()?.contains("EditText") == true && n.isVisibleToUser) return n
        for (i in 0 until n.childCount) {
            val c = n.getChild(i) ?: continue
            val r = findEdit(c, depth + 1)
            if (r != null) return r
        }
        return null
    }

    private fun findSend(n: AccessibilityNodeInfo, depth: Int): AccessibilityNodeInfo? {
        if (depth > 40) return null
        val label = (n.contentDescription?.toString() ?: n.text?.toString() ?: "").trim().lowercase()
        if (n.isVisibleToUser && (label == "send" || label == "send message")) return n
        for (i in 0 until n.childCount) {
            val c = n.getChild(i) ?: continue
            val r = findSend(c, depth + 1)
            if (r != null) return r
        }
        return null
    }

    private fun clickNode(start: AccessibilityNodeInfo): Boolean {
        var n: AccessibilityNodeInfo? = start
        var steps = 0
        while (n != null && steps < 6) {
            if (n.isClickable) return n.performAction(AccessibilityNodeInfo.ACTION_CLICK)
            n = n.parent
            steps++
        }
        return false
    }

    private fun dump(n: AccessibilityNodeInfo, depth: Int, out: MutableList<String>) {
        if (depth > 40 || out.size > 40) return
        val label = (n.contentDescription?.toString() ?: n.text?.toString() ?: "").trim()
        if (label.isNotEmpty() && n.isClickable) out.add(label.take(30))
        for (i in 0 until n.childCount) {
            val c = n.getChild(i) ?: continue
            dump(c, depth + 1, out)
        }
    }
}
