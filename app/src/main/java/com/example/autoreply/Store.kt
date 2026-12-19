package com.example.autoreply

import android.content.Context
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class Store(ctx: Context) {
    private val p = ctx.getSharedPreferences("cfg", Context.MODE_PRIVATE)

    fun get(k: String, d: String = ""): String = p.getString(k, d) ?: d
    fun put(k: String, v: String) { p.edit().putString(k, v).apply() }

    fun log(line: String) {
        synchronized(Store::class.java) {
            val old = get("log").lines().filter { it.isNotBlank() }.takeLast(60)
            val t = SimpleDateFormat("HH:mm:ss", Locale.US).format(Date())
            put("log", (old + "$t $line").joinToString("\n"))
        }
    }

    companion object {
        const val DEFAULT_KW = "http,www.,upi,paisa,paise,money,rupee,₹,loan,otp,password,address,phone number,call me,where are you,kaha ho,kahan ho"
    }
}

/** True while the Daily tab is sending opening messages. */
object Busy {
    @Volatile var daily = false
}

/** Only one job at a time may type into Instagram. */
object UiLock {
    val lock = java.util.concurrent.locks.ReentrantLock(true)
}
