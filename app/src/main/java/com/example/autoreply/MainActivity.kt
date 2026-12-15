package com.example.autoreply

import android.app.Activity
import android.content.Intent
import android.graphics.Typeface
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import android.text.InputType
import android.view.Gravity
import android.widget.Button
import android.widget.CheckBox
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast

class MainActivity : Activity() {
    private lateinit var store: Store
    private val fields = LinkedHashMap<String, EditText>()
    private val checks = LinkedHashMap<String, CheckBox>()
    private lateinit var logView: TextView

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        store = Store(this)
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(32, 32, 32, 64)
        }
        setContentView(ScrollView(this).apply { addView(root) })

        fun title(t: String) {
            root.addView(TextView(this).apply {
                text = t; textSize = 18f; setTypeface(null, Typeface.BOLD); setPadding(0, 40, 0, 8)
            })
        }
        fun note(t: String) { root.addView(TextView(this).apply { text = t }) }
        fun field(label: String, key: String, lines: Int = 1, def: String = "") {
            root.addView(TextView(this).apply { text = label; setPadding(0, 16, 0, 0) })
            val e = EditText(this).apply {
                setText(store.get(key, def))
                if (lines > 1) {
                    inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE
                    minLines = lines
                    gravity = Gravity.TOP
                }
            }
            fields[key] = e
            root.addView(e)
        }
        fun check(label: String, key: String, def: String) {
            val c = CheckBox(this).apply { text = label; isChecked = store.get(key, def) == "1" }
            checks[key] = c
            root.addView(c)
        }
        fun button(label: String, onClick: () -> Unit) {
            root.addView(Button(this).apply { text = label; setOnClickListener { onClick() } })
        }

        title("Setup (do in this order)")
        button("1. App info > Allow restricted settings") {
            startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$packageName")))
        }
        button("2. Turn on Notification access") {
            startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
        }
        button("3. Turn off battery optimization") {
            startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
        }
        button("4. Allow display over other apps") {
            startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName")))
        }
        button("5. Turn on Accessibility (Auto Reply)") {
            startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
        }
        note("Steps 4 and 5 are used when Instagram shows no Reply button: the app opens the chat and types the reply. The phone must be unlocked and the screen on.")

        title("AI keys (free)")
        field("Groq API key (main)", "groqKey")
        field("Gemini API key (backup)", "geminiKey")
        field("Groq model", "groqModel", def = "llama-3.3-70b-versatile")
        field("Gemini model", "geminiModel", def = "gemini-3.5-flash-lite")

        title("Rules")
        field("Block list: never reply to these (one name/username per line)", "blocked", 3)
        field("Never auto-reply if message contains (comma separated)", "keywords", 3, Store.DEFAULT_KW)
        field("Min delay (seconds)", "minDelay", def = "10")
        field("Max delay (seconds)", "maxDelay", def = "600")

        for (i in 1..2) {
            title("Account$i")
            check("Account$i on", "a${i}_on", if (i == 1) "1" else "0")
            field("Account$i Instagram username (used to detect which account got the message)", "a${i}_user")
            field("About me (name, city, college, things never to say)", "a${i}_about", 4)
            field("Sample replies you really send (one per line)", "a${i}_samples", 5)
            field("Backup replies if AI fails (one per line)", "a${i}_backup", 3)
        }

        button("SAVE") {
            fields.forEach { (k, e) -> store.put(k, e.text.toString()) }
            checks.forEach { (k, c) -> store.put(k, if (c.isChecked) "1" else "0") }
            Toast.makeText(this, "Saved", Toast.LENGTH_SHORT).show()
        }

        title("Activity log (newest first)")
        note("Shows every Instagram notification the app sees. Use it to test.")
        logView = TextView(this).apply { setTextIsSelectable(true) }
        root.addView(logView)
        button("Refresh log") { refreshLog() }
        button("Clear log") { store.put("log", ""); refreshLog() }
    }

    override fun onResume() {
        super.onResume()
        refreshLog()
    }

    private fun refreshLog() {
        logView.text = store.get("log").lines().filter { it.isNotBlank() }.reversed().joinToString("\n\n")
    }
}
