package com.example.autoreply

import android.app.Activity
import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Bundle
import android.os.PowerManager
import android.provider.Settings
import android.text.InputType
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.style.ForegroundColorSpan
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Switch
import android.widget.TextView
import android.widget.Toast

class MainActivity : Activity() {
    private val BG = 0xFFF5F6FA.toInt()
    private val PRIMARY = 0xFF6C47FF.toInt()
    private val PRIMARY_DARK = 0xFF4A2FD6.toInt()
    private val TEXT = 0xFF1F2430.toInt()
    private val MUTED = 0xFF6B7280.toInt()
    private val LINE = 0xFFE5E7EB.toInt()
    private val GOOD = 0xFF16A34A.toInt()
    private val BAD = 0xFFDC2626.toInt()
    private val WARN = 0xFFB45309.toInt()
    private val MATCH = ViewGroup.LayoutParams.MATCH_PARENT
    private val WRAP = ViewGroup.LayoutParams.WRAP_CONTENT

    private val names = listOf("Home", "Accounts", "Rules", "AI", "Log")
    private lateinit var store: Store
    private val fields = LinkedHashMap<String, EditText>()
    private val checks = LinkedHashMap<String, Switch>()
    private val tabs = ArrayList<View>()
    private val chips = ArrayList<TextView>()
    private val statusRows = ArrayList<Pair<TextView, (() -> Boolean)?>>()
    private lateinit var logView: TextView

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        store = Store(this)

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(BG)
        }
        root.addView(buildHeader())

        tabs.add(buildHome())
        tabs.add(buildAccounts())
        tabs.add(buildRules())
        tabs.add(buildAi())
        tabs.add(buildLog())

        root.addView(buildChips())

        val content = FrameLayout(this)
        tabs.forEach { content.addView(it, FrameLayout.LayoutParams(MATCH, WRAP)) }
        val scroll = ScrollView(this)
        scroll.addView(content, FrameLayout.LayoutParams(MATCH, WRAP))
        root.addView(scroll, LinearLayout.LayoutParams(MATCH, 0, 1f))
        root.addView(buildSaveBar())

        setContentView(root)
        showTab(0)
    }

    override fun onResume() {
        super.onResume()
        refreshStatus()
        refreshLog()
    }

    // ---------- small helpers ----------

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    private fun rounded(color: Int, radius: Int, stroke: Int? = null): GradientDrawable =
        GradientDrawable().apply {
            setColor(color)
            cornerRadius = dp(radius).toFloat()
            if (stroke != null) setStroke(dp(1), stroke)
        }

    private fun tv(t: String, size: Float, color: Int, bold: Boolean = false): TextView =
        TextView(this).apply {
            text = t
            textSize = size
            setTextColor(color)
            if (bold) setTypeface(null, Typeface.BOLD)
        }

    private fun page(): LinearLayout = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(dp(16), dp(4), dp(16), dp(28))
    }

    private fun card(): LinearLayout = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        background = rounded(Color.WHITE, 18, LINE)
        setPadding(dp(16), dp(14), dp(16), dp(16))
        layoutParams = LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = dp(12) }
    }

    private fun primaryButton(label: String, onClick: () -> Unit): TextView =
        TextView(this).apply {
            text = label
            gravity = Gravity.CENTER
            textSize = 16f
            setTextColor(Color.WHITE)
            setTypeface(null, Typeface.BOLD)
            background = GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT, intArrayOf(PRIMARY, PRIMARY_DARK))
                .apply { cornerRadius = dp(14).toFloat() }
            setPadding(0, dp(14), 0, dp(14))
            setOnClickListener { onClick() }
        }

    private fun outlineButton(label: String, onClick: () -> Unit): TextView =
        tv(label, 13f, PRIMARY, true).apply {
            gravity = Gravity.CENTER
            background = rounded(Color.WHITE, 18, PRIMARY)
            setPadding(dp(14), dp(8), dp(14), dp(8))
            setOnClickListener { onClick() }
        }

    private fun launch(i: Intent) {
        try { startActivity(i) } catch (e: Exception) {
            Toast.makeText(this, "Could not open this screen", Toast.LENGTH_SHORT).show()
        }
    }

    private fun field(
        parent: LinearLayout, label: String, key: String,
        lines: Int = 1, def: String = "", hintText: String = "", number: Boolean = false
    ) {
        parent.addView(tv(label, 13f, MUTED).apply { setPadding(0, dp(12), 0, dp(4)) })
        val e = EditText(this).apply {
            setText(store.get(key, def))
            hint = hintText
            textSize = 15f
            setTextColor(TEXT)
            setHintTextColor(0xFF9CA3AF.toInt())
            background = rounded(0xFFF3F4F8.toInt(), 12)
            setPadding(dp(12), dp(10), dp(12), dp(10))
            if (number) {
                inputType = InputType.TYPE_CLASS_NUMBER
            } else if (lines > 1) {
                inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE
                minLines = lines
                gravity = Gravity.TOP or Gravity.START
            }
        }
        fields[key] = e
        parent.addView(e, LinearLayout.LayoutParams(MATCH, WRAP))
    }

    // ---------- header and tabs ----------

    private fun buildHeader(): View {
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = GradientDrawable(GradientDrawable.Orientation.TL_BR, intArrayOf(PRIMARY, 0xFFB44CFF.toInt()))
                .apply {
                    val r = dp(24).toFloat()
                    cornerRadii = floatArrayOf(0f, 0f, 0f, 0f, r, r, r, r)
                }
            setPadding(dp(20), dp(16), dp(20), dp(18))
        }
        box.addView(tv("Auto Reply", 26f, Color.WHITE, true))
        box.addView(tv("Polite replies for your Instagram messages", 13f, 0xFFE9E3FF.toInt()))

        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(14), 0, 0)
        }
        val label = tv("", 15f, Color.WHITE, true)
        val sw = Switch(this).apply { isChecked = store.get("master", "1") == "1" }
        label.text = if (sw.isChecked) "Auto-reply is ON" else "Auto-reply is OFF"
        sw.setOnCheckedChangeListener { _, on ->
            store.put("master", if (on) "1" else "0")
            label.text = if (on) "Auto-reply is ON" else "Auto-reply is OFF"
        }
        row.addView(label, LinearLayout.LayoutParams(0, WRAP, 1f))
        row.addView(sw)
        box.addView(row)
        return box
    }

    private fun buildChips(): View {
        val hs = HorizontalScrollView(this).apply { isHorizontalScrollBarEnabled = false }
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(dp(12), dp(12), dp(12), dp(4))
        }
        names.forEachIndexed { i, n ->
            val c = tv(n, 14f, MUTED, true).apply {
                setPadding(dp(18), dp(8), dp(18), dp(8))
                setOnClickListener { showTab(i) }
            }
            chips.add(c)
            row.addView(c, LinearLayout.LayoutParams(WRAP, WRAP).apply { marginEnd = dp(8) })
        }
        hs.addView(row)
        return hs
    }

    private fun showTab(i: Int) {
        tabs.forEachIndexed { k, v -> v.visibility = if (k == i) View.VISIBLE else View.GONE }
        chips.forEachIndexed { k, c ->
            if (k == i) {
                c.background = rounded(PRIMARY, 20)
                c.setTextColor(Color.WHITE)
            } else {
                c.background = rounded(Color.WHITE, 20, LINE)
                c.setTextColor(MUTED)
            }
        }
        if (i == 0) refreshStatus()
        if (i == 4) refreshLog()
    }

    private fun buildSaveBar(): View {
        val bar = LinearLayout(this).apply {
            setBackgroundColor(Color.WHITE)
            setPadding(dp(16), dp(10), dp(16), dp(10))
            elevation = dp(8).toFloat()
        }
        bar.addView(primaryButton("Save settings") { saveAll() }, LinearLayout.LayoutParams(MATCH, WRAP))
        return bar
    }

    private fun saveAll() {
        fields.forEach { (k, e) -> store.put(k, e.text.toString()) }
        checks.forEach { (k, s) -> store.put(k, if (s.isChecked) "1" else "0") }
        refreshStatus()
        Toast.makeText(this, "Saved ✓", Toast.LENGTH_SHORT).show()
    }

    // ---------- Home ----------

    private fun listenerOn() =
        (Settings.Secure.getString(contentResolver, "enabled_notification_listeners") ?: "").contains(packageName)

    private fun a11yOn() =
        (Settings.Secure.getString(contentResolver, "enabled_accessibility_services") ?: "").contains(packageName)

    private fun batteryOk() =
        getSystemService(PowerManager::class.java).isIgnoringBatteryOptimizations(packageName)

    private fun overlayOk() = Settings.canDrawOverlays(this)

    private fun keyOk() = store.get("groqKey").isNotBlank() || store.get("geminiKey").isNotBlank()

    private fun row(parent: LinearLayout, title: String, sub: String, ok: (() -> Boolean)?, action: () -> Unit) {
        val r = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(12), 0, 0)
        }
        val dot = tv("●", 18f, MUTED).apply { setPadding(0, 0, dp(10), 0) }
        val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        col.addView(tv(title, 15f, TEXT, true))
        col.addView(tv(sub, 12f, MUTED))
        r.addView(dot)
        r.addView(col, LinearLayout.LayoutParams(0, WRAP, 1f))
        r.addView(outlineButton("Open", action))
        parent.addView(r)
        statusRows.add(Pair(dot, ok))
    }

    private fun refreshStatus() {
        statusRows.forEach { (dot, ok) ->
            val v = try { ok?.invoke() } catch (e: Exception) { null }
            dot.setTextColor(when (v) { true -> GOOD; false -> BAD; else -> MUTED })
        }
    }

    private fun buildHome(): LinearLayout {
        val p = page()
        val c = card()
        p.addView(c)
        c.addView(tv("Setup checklist", 17f, TEXT, true))
        c.addView(tv("Turn every dot green so replies can be sent.", 12f, MUTED))
        row(c, "1. Allow restricted settings", "App info, then ⋮ menu, then Allow restricted settings", null) {
            launch(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$packageName")))
        }
        row(c, "2. Notification access", "Lets the app read Instagram messages", { listenerOn() }) {
            launch(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
        }
        row(c, "3. Battery: no restrictions", "Keeps the app alive with the screen off", { batteryOk() }) {
            launch(Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:$packageName")))
        }
        row(c, "4. Display over other apps", "Needed to open the chat from the background", { overlayOk() }) {
            launch(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName")))
        }
        row(c, "5. Accessibility", "Types the reply when Instagram has no Reply button", { a11yOn() }) {
            launch(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
        }
        row(c, "6. AI key saved", "Add a Groq or Gemini key in the AI tab", { keyOk() }) { showTab(3) }

        val how = card()
        p.addView(how)
        how.addView(tv("How it works", 17f, TEXT, true))
        how.addView(tv(
            "1. A message arrives on Instagram.\n" +
            "2. The app waits a random time (set in Rules).\n" +
            "3. The AI writes a polite reply in your style.\n" +
            "4. The reply is sent for you. Calls are ignored.\n\n" +
            "If Instagram shows no Reply button, keep the phone unlocked with the screen on.",
            13f, MUTED
        ).apply { setPadding(0, dp(8), 0, 0); setLineSpacing(0f, 1.15f) })
        return p
    }

    // ---------- Accounts ----------

    private fun buildAccounts(): LinearLayout {
        val p = page()
        for (i in 1..2) {
            val c = card()
            p.addView(c)
            val h = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
            }
            h.addView(tv("Account $i", 17f, TEXT, true), LinearLayout.LayoutParams(0, WRAP, 1f))
            val sw = Switch(this).apply { isChecked = store.get("a${i}_on", if (i == 1) "1" else "0") == "1" }
            checks["a${i}_on"] = sw
            h.addView(sw)
            c.addView(h)
            field(c, "Instagram username (as shown on the notification, no @)", "a${i}_user", hintText = "e.g. myaccount")
            field(c, "About me", "a${i}_about", 5,
                hintText = "Name, city, college. Example: I am a girl. Always speak politely using aap.")
            field(c, "Sample replies (one per line)", "a${i}_samples", 8, hintText = "Namaste! Aap kaise hain? 🙂")
            field(c, "Backup replies if AI fails (one per line)", "a${i}_backup", 4)
        }
        return p
    }

    // ---------- Rules ----------

    private fun buildRules(): LinearLayout {
        val p = page()
        val a = card()
        p.addView(a)
        a.addView(tv("Who to skip", 17f, TEXT, true))
        field(a, "Block list: never reply to these (one name per line)", "blocked", 4,
            hintText = "Write the sender's name as shown on the notification")
        field(a, "Do not auto-reply if the message contains (comma separated)", "keywords", 4, Store.DEFAULT_KW)
        val b = card()
        p.addView(b)
        b.addView(tv("Reply timing", 17f, TEXT, true))
        field(b, "Shortest wait (seconds)", "minDelay", def = "10", number = true)
        field(b, "Longest wait (seconds)", "maxDelay", def = "600", number = true)
        return p
    }

    // ---------- AI ----------

    private fun buildAi(): LinearLayout {
        val p = page()
        val c = card()
        p.addView(c)
        c.addView(tv("AI keys (free tiers)", 17f, TEXT, true))
        c.addView(tv("Groq is tried first, Gemini is the backup. Keys stay on this phone.", 12f, MUTED))
        field(c, "Groq API key (main)", "groqKey")
        field(c, "Gemini API key (backup)", "geminiKey")
        field(c, "Groq model", "groqModel", def = "llama-3.3-70b-versatile")
        field(c, "Gemini model", "geminiModel", def = "gemini-3.5-flash-lite")
        val links = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, dp(16), 0, 0)
        }
        links.addView(outlineButton("Get Groq key") {
            launch(Intent(Intent.ACTION_VIEW, Uri.parse("https://console.groq.com/keys")))
        }, LinearLayout.LayoutParams(WRAP, WRAP).apply { marginEnd = dp(8) })
        links.addView(outlineButton("Get Gemini key") {
            launch(Intent(Intent.ACTION_VIEW, Uri.parse("https://aistudio.google.com/apikey")))
        })
        c.addView(links)
        return p
    }

    // ---------- Log ----------

    private fun buildLog(): LinearLayout {
        val p = page()
        val c = card()
        p.addView(c)
        c.addView(tv("Activity log", 17f, TEXT, true))
        c.addView(tv("Newest first. Green = sent, orange = skipped, red = problem.", 12f, MUTED))
        val btns = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, dp(12), 0, dp(8))
        }
        btns.addView(outlineButton("Refresh") { refreshLog() },
            LinearLayout.LayoutParams(WRAP, WRAP).apply { marginEnd = dp(8) })
        btns.addView(outlineButton("Clear") { store.put("log", ""); refreshLog() })
        c.addView(btns)
        logView = tv("", 12f, TEXT).apply {
            setTextIsSelectable(true)
            setLineSpacing(0f, 1.1f)
        }
        c.addView(logView)
        return p
    }

    private fun refreshLog() {
        if (!::logView.isInitialized) return
        val sb = SpannableStringBuilder()
        store.get("log").lines().filter { it.isNotBlank() }.reversed().forEach { l ->
            val start = sb.length
            sb.append(l).append("\n\n")
            val color = when {
                l.contains("sent to") || l.contains("tapped Send") -> GOOD
                l.contains("failed") || l.contains("error") || l.contains("gave up") -> BAD
                l.contains("skip") || l.contains("retry") -> WARN
                else -> TEXT
            }
            sb.setSpan(ForegroundColorSpan(color), start, start + l.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        }
        if (sb.isEmpty()) logView.text = "No activity yet. Messages you receive will appear here."
        else logView.text = sb
    }
}
