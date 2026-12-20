package com.example.autoreply

import android.accessibilityservice.AccessibilityService
import android.content.Intent
import android.graphics.Rect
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
    fun typeAndSend(text: String, holdMs: Long = 0L): Boolean {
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
        if (holdMs > 0) Thread.sleep(holdMs)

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

    // ---------- switch Instagram to another account ----------

    private fun collect(n: AccessibilityNodeInfo, depth: Int, out: MutableList<AccessibilityNodeInfo>) {
        if (depth > 40 || out.size > 500) return
        out.add(n)
        for (i in 0 until n.childCount) {
            val c = n.getChild(i) ?: continue
            collect(c, depth + 1, out)
        }
    }

    private fun label(n: AccessibilityNodeInfo): String =
        (n.text?.toString() ?: n.contentDescription?.toString() ?: "").trim()

    private fun hasUser(text: String, user: String): Boolean {
        val re = Regex("(^|[^a-z0-9._])" + Regex.escape(user.lowercase()) + "($|[^a-z0-9._])")
        return re.containsMatchIn(text.lowercase())
    }

    private fun waitInstagram(seconds: Int): Boolean {
        for (i in 1..seconds * 2) {
            val r = rootInActiveWindow
            if (r != null && r.packageName?.toString() == IG) return true
            Thread.sleep(500)
        }
        return false
    }

    private fun profileTab(root: AccessibilityNodeInfo): AccessibilityNodeInfo? {
        val all = ArrayList<AccessibilityNodeInfo>()
        collect(root, 0, all)
        val sh = resources.displayMetrics.heightPixels
        val sw = resources.displayMetrics.widthPixels
        val r = Rect()
        for (n in all) {
            val d = (n.contentDescription?.toString() ?: "").trim().lowercase()
            if (d == "profile" || d.startsWith("profile,")) {
                n.getBoundsInScreen(r)
                if (r.top > sh * 0.75) return n
            }
        }
        var best: AccessibilityNodeInfo? = null
        var bestX = -1
        for (n in all) {
            if (!n.isVisibleToUser || !(n.isClickable || n.isLongClickable)) continue
            n.getBoundsInScreen(r)
            if (r.top > sh * 0.85 && r.width() < sw * 0.4 && r.centerX() > bestX) {
                best = n
                bestX = r.centerX()
            }
        }
        return best
    }

    private fun longClickNode(start: AccessibilityNodeInfo): Boolean {
        var n: AccessibilityNodeInfo? = start
        var steps = 0
        while (n != null && steps < 6) {
            if (n.isLongClickable) return n.performAction(AccessibilityNodeInfo.ACTION_LONG_CLICK)
            n = n.parent
            steps++
        }
        return false
    }

    private fun openProfileTab(): Boolean {
        for (attempt in 1..3) {
            val root = rootInActiveWindow
            if (root == null || root.packageName?.toString() != IG) { Thread.sleep(1000); continue }
            val tab = profileTab(root)
            if (tab != null && clickNode(tab)) {
                Thread.sleep(2500)
                return true
            }
            Thread.sleep(1000)
        }
        return false
    }

    private fun pickAccount(target: String): Boolean {
        val root = rootInActiveWindow ?: return false
        val all = ArrayList<AccessibilityNodeInfo>()
        collect(root, 0, all)
        val sh = resources.displayMetrics.heightPixels
        val r = Rect()
        for (n in all) {
            val t = label(n)
            if (t.isEmpty() || !n.isVisibleToUser || !hasUser(t, target)) continue
            n.getBoundsInScreen(r)
            if (r.top > sh * 0.30 && clickNode(n)) return true
        }
        return false
    }

    private fun headerNode(root: AccessibilityNodeInfo): AccessibilityNodeInfo? {
        val all = ArrayList<AccessibilityNodeInfo>()
        collect(root, 0, all)
        val limit = resources.displayMetrics.heightPixels * 0.22
        val ok = Regex("^[A-Za-z0-9._]{1,30}$")
        val r = Rect()
        var best: AccessibilityNodeInfo? = null
        var bestTop = Int.MAX_VALUE
        for (n in all) {
            val t = n.text?.toString()?.trim() ?: continue
            if (!ok.matches(t) || !n.isVisibleToUser) continue
            n.getBoundsInScreen(r)
            if (r.top < limit && r.top < bestTop) { best = n; bestTop = r.top }
        }
        return best
    }

    private fun readHeader(): AccessibilityNodeInfo? {
        for (i in 1..4) {
            val root = rootInActiveWindow
            if (root != null && root.packageName?.toString() == IG) {
                val h = headerNode(root)
                if (h != null) return h
            }
            Thread.sleep(1000)
        }
        return null
    }

    /** Opens Instagram, reads the active account on the Profile tab and switches if needed. */
    fun switchTo(user: String): Boolean {
        val target = user.trim().removePrefix("@").lowercase()
        if (target.isEmpty()) return false
        store.log("switch: opening Instagram to check the active account")
        val li = packageManager.getLaunchIntentForPackage(IG)
        if (li == null) { store.log("switch failed: Instagram is not installed"); return false }
        li.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        startActivity(li)
        if (!waitInstagram(12)) { store.log("switch failed: Instagram did not open"); return false }
        Thread.sleep(1500)
        if (!openProfileTab()) { store.log("switch failed: could not find the Profile tab"); return false }
        val header = readHeader()
        if (header == null) { store.log("switch failed: could not read the account name on the profile screen"); return false }
        val current = header.text?.toString()?.trim() ?: ""
        store.log("switch: active account is '$current'")
        if (hasUser(current, target)) { store.log("switch: already on @$target"); return true }

        // way 1: long-press the Profile photo, Instagram lists all your accounts
        var picked = false
        val tab = rootInActiveWindow?.let { profileTab(it) }
        if (tab != null && longClickNode(tab)) {
            Thread.sleep(2000)
            picked = pickAccount(target)
            if (picked) store.log("switch: picked @$target from the account list")
        }
        // way 2: tap the username at the top of the profile
        if (!picked) {
            performGlobalAction(GLOBAL_ACTION_BACK)
            Thread.sleep(1200)
            if (openProfileTab()) {
                val h2 = readHeader()
                if (h2 != null && clickNode(h2)) {
                    Thread.sleep(2000)
                    picked = pickAccount(target)
                }
            }
        }
        if (!picked) {
            val items = mutableListOf<String>()
            rootInActiveWindow?.let { dump(it, 0, items) }
            store.log("switch failed: @$target not found in the account list. Visible items: " + items.take(20).joinToString(" | "))
            performGlobalAction(GLOBAL_ACTION_BACK)
            return false
        }

        Thread.sleep(4000)
        if (!waitInstagram(10) || !openProfileTab()) { store.log("switch failed: could not confirm the new account"); return false }
        val now = readHeader()?.text?.toString()?.trim() ?: ""
        if (hasUser(now, target)) { store.log("switch: now on @$target"); return true }
        store.log("switch failed: active account is '$now', not @$target")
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
