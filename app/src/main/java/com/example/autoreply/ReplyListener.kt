package com.example.autoreply

import android.app.ActivityOptions
import android.app.KeyguardManager
import android.app.Notification
import android.app.PendingIntent
import android.app.RemoteInput
import android.content.Intent
import android.os.Build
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

    companion object {
        @Volatile var connected = false
    }

    override fun onListenerConnected() {
        connected = true
        store.log("listener connected")
    }

    override fun onListenerDisconnected() {
        connected = false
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
        if (store.get("master", "1") != "1") return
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
        val cIntent = n.contentIntent
        if (action == null && cIntent == null) {
            store.log("skip: no reply button and no way to open the chat"); return
        }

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
        if (store.get("optout").lines().any { it.trim() == tl }) {
            store.log("skip: '$title' said no earlier, left to you"); return
        }

        val ml = m.lowercase()
        val kws = store.get("keywords", Store.DEFAULT_KW).split(",").map { it.trim().lowercase() }.filter { it.isNotEmpty() }
        val hit = kws.firstOrNull { ml.contains(it) }
        if (hit != null) { store.log("skip: message has '$hit' (needs your reply)"); return }

        val on = (1..(store.get("acct_n", "2").toIntOrNull() ?: 2).coerceIn(1, 10)).filter { store.get("a${it}_on", if (it == 1) "1" else "0") == "1" }
        val named = on.filter {
            val u = store.get("a${it}_user").trim().lowercase().removePrefix("@")
            u.isNotEmpty() && all.contains(u)
        }
        val acct: Int? = when {
            named.isNotEmpty() -> named.maxByOrNull { store.get("a${it}_user").trim().length } ?: named[0]
            else -> null
        }
        if (acct == null) { store.log("skip: this message is for an account that is not added, or is switched off"); return }

        val chatMin = store.get("a${acct}_chat_min").trim().toIntOrNull() ?: 0
        val sk = "${acct}_$tl"
        var live = false
        if (chatMin > 0) {
            val now = System.currentTimeMillis()
            val pauseH = store.get("a${acct}_pause_h", "12").toIntOrNull() ?: 12
            val endedAt = store.get("end_$sk").toLongOrNull() ?: 0L
            if (endedAt > 0 && now < endedAt + pauseH * 3600_000L) {
                store.log("skip: chat time with '$title' is over, paused for $pauseH hours"); return
            }
            if (endedAt > 0) { store.put("end_$sk", ""); store.put("sess_$sk", "") }
            val lastAct = store.get("last_$sk").toLongOrNull() ?: 0L
            if (lastAct > 0 && now - lastAct > 15 * 60_000L) {
                store.put("sess_$sk", "")
                store.put("dur_$sk", "")
                store.log("new chat with '$title' after a long break")
            }
            store.put("last_$sk", now.toString())
            val start = store.get("sess_$sk").toLongOrNull() ?: 0L
            if (start > 0) {
                val dur = store.get("dur_$sk").toLongOrNull() ?: (chatMin * 60_000L)
                if (now > start + dur) {
                    store.put("end_$sk", now.toString())
                    store.put("sess_$sk", "")
                    store.log("skip: chat time with '$title' is over, not replying (paused for $pauseH hours)")
                    return
                }
                live = true
            }
        }

        val key = sbn.key
        val list = msgs.getOrPut(key) { mutableListOf() }
        synchronized(list) { list.add(m); while (list.size > 5) list.removeAt(0) }

        val minD = store.get("minDelay", "10").toIntOrNull() ?: 10
        val maxD = maxOf(minD, store.get("maxDelay", "600").toIntOrNull() ?: 600)
        val fMin = (store.get("fastMin", "4").toIntOrNull() ?: 4).coerceAtLeast(1)
        val fMax = maxOf(fMin, store.get("fastMax", "15").toIntOrNull() ?: 15)
        val fast = live || Busy.daily
        val delay = if (fast) Random.nextInt(fMin, fMax + 1) else Random.nextInt(minD, maxD + 1)

        val lock = getSystemService(PowerManager::class.java)
            .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "autoreply:wait")
        lock.acquire((delay + 900) * 1000L)

        schedule(key, acct, title, list, action, cIntent, delay.toLong(), 0, lock)
        val how = if (action != null) "via Reply button" else "by opening the chat"
        store.log("account $acct: will reply to '$title' in ${delay}s ($how)")
    }

    private fun schedule(
        key: String, acct: Int, title: String, list: MutableList<String>,
        action: Notification.Action?, cIntent: PendingIntent?,
        delaySec: Long, attempt: Int, lock: PowerManager.WakeLock
    ) {
        val f = pool.schedule({
            var keepLock = false
            try {
                pending.remove(key)
                if (action == null && !screenReady()) {
                    if (attempt < 3) {
                        store.log("phone locked or screen off, will retry in 2 min ('$title')")
                        keepLock = true
                        schedule(key, acct, title, list, null, cIntent, 120, attempt + 1, lock)
                    } else {
                        msgs.remove(key)
                        store.log("gave up: phone stayed locked, needs your reply ('$title')")
                    }
                } else {
                    val incoming = synchronized(list) { list.joinToString("\n") }
                    msgs.remove(key)
                    if (action != null) sendViaAction(acct, title, incoming, action)
                    else sendViaScreen(acct, title, incoming, cIntent!!)
                }
            } catch (e: Exception) {
                store.log("error sending: ${e.message}")
            } finally {
                if (!keepLock && lock.isHeld) lock.release()
            }
        }, delaySec, TimeUnit.SECONDS)
        pending.put(key, f)?.cancel(false)
    }

    private fun screenReady(): Boolean {
        val pm = getSystemService(PowerManager::class.java)
        val km = getSystemService(KeyguardManager::class.java)
        return pm.isInteractive && !km.isKeyguardLocked
    }

    private fun composeReply(acct: Int, sender: String, incoming: String): String {
        val tl = sender.trim().lowercase()
        val sk = "${acct}_$tl"
        val hk = "hist_$tl"
        val reply = Brain.makeReply(store, acct, incoming, store.get(hk), tl)
        saveHist(hk, incoming, reply.replace("|||", " / "))
        val mn = store.get("a${acct}_chat_min").trim().toIntOrNull() ?: 0
        if (mn > 0 && store.get("sess_$sk").isEmpty()) {
            val mx = maxOf(mn, store.get("a${acct}_chat_max").trim().toIntOrNull() ?: mn)
            val minutes = Random.nextInt(mn, mx + 1)
            store.put("sess_$sk", System.currentTimeMillis().toString())
            store.put("dur_$sk", (minutes * 60_000L).toString())
            store.log("chat with '$sender' will last about $minutes minutes")
        }
        return reply
    }

    private fun saveHist(key: String, incoming: String, reply: String) {
        val lines = store.get(key).lines().filter { it.isNotBlank() }.toMutableList()
        lines.add("Them: " + incoming.replace("\n", " / "))
        lines.add("Me: $reply")
        store.put(key, lines.takeLast(12).joinToString("\n").takeLast(1800))
    }

    private fun remember(reply: String) {
        synchronized(myReplies) {
            myReplies.addLast(reply.trim())
            while (myReplies.size > 30) myReplies.removeFirst()
        }
    }

    private fun sendViaAction(acct: Int, sender: String, incoming: String, action: Notification.Action) {
        val reply = composeReply(acct, sender, incoming).replace("|||", " ")
        remember(reply)
        val ri = action.remoteInputs
        val b = Bundle()
        b.putCharSequence(ri[0].resultKey, reply)
        val i = Intent()
        RemoteInput.addResultsToIntent(ri, i, b)
        action.actionIntent.send(this, 0, i)
        store.log("sent to '$sender': $reply")
    }

    private fun sendViaScreen(acct: Int, sender: String, incoming: String, cIntent: PendingIntent) {
        val svc = ReplyAccessibility.instance
        if (svc == null) {
            store.log("accessibility is off: turn on step 5 in the app, then message again")
            return
        }
        if (!UiLock.lock.tryLock(180, TimeUnit.SECONDS)) {
            store.log("busy with another chat, skipped '$sender'")
            return
        }
        try {
            val reply = composeReply(acct, sender, incoming)
            val parts = reply.split("|||").map { it.trim() }.filter { it.isNotEmpty() }.take(3)
            parts.forEach { remember(it) }
            store.log("opening chat with '$sender'")
            openChat(cIntent)
            val gMin = (store.get("splitMin", "2").toIntOrNull() ?: 2).coerceAtLeast(1)
            val gMax = maxOf(gMin, store.get("splitMax", "6").toIntOrNull() ?: 6)
            var allOk = true
            for ((k, part) in parts.withIndex()) {
                if (k > 0) Thread.sleep(Random.nextInt(gMin, gMax + 1) * 1000L)
                val speed = (store.get("typeMs", "120").toLongOrNull() ?: 120L).coerceIn(20L, 600L)
                val hold = minOf(15000L, maxOf(800L, part.length * speed))
                if (!svc.typeAndSend(part, hold)) { allOk = false; break }
            }
            if (allOk) store.log("sent to '$sender' (typed in Instagram): " + parts.joinToString(" | "))
            else store.log("could not send to '$sender'; see the step above")
            leaveChat(svc)
        } finally {
            UiLock.lock.unlock()
        }
    }

    private fun leaveChat(svc: ReplyAccessibility) {
        if (Busy.daily) {
            startActivity(Intent(this, MainActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_REORDER_TO_FRONT))
        } else {
            svc.goHome()
        }
    }

    private fun openChat(pi: PendingIntent) {
        if (Build.VERSION.SDK_INT >= 34) {
            val o = ActivityOptions.makeBasic()
            o.setPendingIntentBackgroundActivityStartMode(ActivityOptions.MODE_BACKGROUND_ACTIVITY_START_ALLOWED)
            pi.send(this, 0, null, null, null, null, o.toBundle())
        } else {
            pi.send()
        }
    }
}
