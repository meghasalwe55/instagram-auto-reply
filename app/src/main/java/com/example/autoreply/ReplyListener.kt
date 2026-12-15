package com.example.autoreply

import android.app.Notification
import android.app.RemoteInput
import android.content.Intent
import android.os.Bundle
import android.os.PowerManager
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledFuture
import java.util.concurrent.TimeUnit
import kotlin.random.Random

class ReplyListener : NotificationListenerService() {
    private val IG = "com.instagram.android"
    private val pool = Executors.newScheduledThreadPool(2)
    private val pending = ConcurrentHashMap<String, ScheduledFuture<*>>()
    private val msgs = ConcurrentHashMap<String, MutableList<String>>()
    private val lastSeen = ConcurrentHashMap<String, String>()
    private val myReplies = ArrayDeque<String>()
    private lateinit var store: Store

    override fun onCreate() {
        super.onCreate()
        store = Store(this)
    }

    override fun onListenerConnected() {
        store.log("listener connected")
    }

    override fun onNotificationPosted(sbn: StatusBarNotification) {
        try { handle(sbn) } catch (e: Exception) { store.log("error: ${e.message}") }
    }

    override fun onNotificationRemoved(sbn: StatusBarNotification) {
        if (sbn.packageName != IG) return
        val f = pending.remove(sbn.key) ?: return
        f.cancel(false)
        msgs.remove(sbn.key)
        store.log("cancelled: notification removed (you may have replied yourself)")
    }

    private fun handle(sbn: StatusBarNotification) {
        if (sbn.packageName != IG) return
        val n = sbn.notification
        if (n.flags and Notification.FLAG_GROUP_SUMMARY != 0) return
        val ex = n.extras
        fun s(k: String) = ex.getCharSequence(k)?.toString() ?: ""
        val title = s(Notification.EXTRA_TITLE)
        val text = s(Notification.EXTRA_TEXT)
        val sub = s(Notification.EXTRA_SUB_TEXT)
        val summary = s(Notification.EXTRA_SUMMARY_TEXT)
        val convo = s(Notification.EXTRA_CONVERSATION_TITLE)
        val big = s(Notification.EXTRA_BIG_TEXT)

        var msg = text
        @Suppress("DEPRECATION")
        val arr = ex.getParcelableArray(Notification.EXTRA_MESSAGES)
        if (arr != null && arr.isNotEmpty()) {
            val last = Notification.MessagingStyle.Message.getMessagesFromBundleArray(arr).lastOrNull()
            val t = last?.text?.toString()
            if (!t.isNullOrBlank()) msg = t
        }
        store.log("seen title='$title' text='${text.take(60)}' sub='$sub' summary='$summary' convo='$convo'")

        val all = listOf(title, text, sub, summary, convo, big, msg).joinToString(" | ").lowercase()
        val callWords = listOf("incoming call", "video call", "audio call", "voice call",
            "is calling", "calling you", "missed call", "missed video", "missed audio")
        if (n.category == Notification.CATEGORY_CALL || callWords.any { all.contains(it) }) {
            store.log("skip: call"); return
        }

        val action = n.actions?.firstOrNull { it.remoteInputs?.isNotEmpty() == true }
        if (action == null) { store.log("skip: no reply button"); return }

        val m = msg.trim()
        if (m.isEmpty() || m.startsWith("You:")) return
        val isMine = synchronized(myReplies) { myReplies.contains(m) }
        if (isMine) return
        if (lastSeen[sbn.key] == m) return
        lastSeen[sbn.key] = m

        if (m.none { it.isLetterOrDigit() } || m.lowercase() in setOf("ok", "okk", "k", "hmm", "hm", "oh", "ohh")) {
            store.log("skip: too short ('$m')"); return
        }

        val tl = title.trim().lowercase()
        val blocked = store.get("blocked").lines().map { it.trim().lowercase().removePrefix("@") }.filter { it.isNotEmpty() }
        if (blocked.any { tl.contains(it) }) { store.log("skip: '$title' is on block list"); return }

        val ml = m.lowercase()
        val kws = store.get("keywords", Store.DEFAULT_KW).split(",").map { it.trim().lowercase() }.filter { it.isNotEmpty() }
        val hit = kws.firstOrNull { ml.contains(it) }
        if (hit != null) { store.log("skip: message has '$hit' (needs your reply)"); return }

        val on = (1..2).filter { store.get("a${it}_on", if (it == 1) "1" else "0") == "1" }
        val named = on.filter {
            val u = store.get("a${it}_user").trim().lowercase().removePrefix("@")
            u.isNotEmpty() && all.contains(u)
        }
        val acct: Int? = when {
            named.size == 1 -> named[0]
            named.isEmpty() && on.size == 1 && store.get("a${on[0]}_user").isBlank() -> on[0]
            else -> null
        }
        if (acct == null) { store.log("skip: could not tell which account got this message"); return }

        val key = sbn.key
        val list = msgs.getOrPut(key) { mutableListOf() }
        synchronized(list) { list.add(m); while (list.size > 5) list.removeAt(0) }

        val minD = store.get("minDelay", "10").toIntOrNull() ?: 10
        val maxD = maxOf(minD, store.get("maxDelay", "600").toIntOrNull() ?: 600)
        val delay = Random.nextInt(minD, maxD + 1)

        val lock = getSystemService(PowerManager::class.java)
            .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "autoreply:wait")
        lock.acquire((delay + 120) * 1000L)

        val f = pool.schedule({
            try {
                pending.remove(key)
                val incoming = synchronized(list) { list.joinToString("\n") }
                msgs.remove(key)
                send(acct, title, incoming, action)
            } catch (e: Exception) {
                store.log("error sending: ${e.message}")
            } finally {
                if (lock.isHeld) lock.release()
            }
        }, delay.toLong(), TimeUnit.SECONDS)
        pending.put(key, f)?.cancel(false)
        store.log("account $acct: will reply to '$title' in ${delay}s")
    }

    private fun send(acct: Int, sender: String, incoming: String, action: Notification.Action) {
        val reply = Brain.makeReply(store, acct, incoming)
        synchronized(myReplies) {
            myReplies.addLast(reply.trim())
            while (myReplies.size > 30) myReplies.removeFirst()
        }
        val ri = action.remoteInputs
        val b = Bundle()
        b.putCharSequence(ri[0].resultKey, reply)
        val i = Intent()
        RemoteInput.addResultsToIntent(ri, i, b)
        action.actionIntent.send(this, 0, i)
        store.log("sent to '$sender': $reply")
    }
}
