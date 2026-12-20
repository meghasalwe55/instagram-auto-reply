package com.example.autoreply

import android.app.Activity
import android.app.AlertDialog
import android.app.KeyguardManager
import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.provider.Settings
import android.text.InputType
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.style.ForegroundColorSpan
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.view.animation.AlphaAnimation
import android.view.animation.Animation
import android.view.animation.AnimationSet
import android.view.animation.ScaleAnimation
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Switch
import android.widget.TextView
import android.widget.Toast
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.random.Random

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

    private val names = listOf("Home", "Accounts", "Daily", "Rules", "AI", "Log")
    private lateinit var store: Store
    private val fields = LinkedHashMap<String, EditText>()
    private val checks = LinkedHashMap<String, Switch>()
    private val tabs = ArrayList<View>()
    private val chips = ArrayList<TextView>()
    private val statusRows = ArrayList<Pair<TextView, (() -> Boolean)?>>()
    private lateinit var logView: TextView
    private var dmStatus: TextView? = null
    private var poolStatus: TextView? = null
    private var runDot: View? = null
    private var runHalo: View? = null
    private var runText: TextView? = null
    private var pulsing = false
    private val ui = Handler(Looper.getMainLooper())
    private val tick = object : Runnable {
        override fun run() {
            refreshRunning()
            ui.postDelayed(this, 3000)
        }
    }
    @Volatile private var dmStop = false
    @Volatile private var dmRunning = false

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
        tabs.add(buildDaily())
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
        showTab(store.get("last_tab", "0").toIntOrNull() ?: 0)
        store.put("last_tab", "0")
    }

    override fun onResume() {
        super.onResume()
        refreshStatus()
        refreshLog()
        refreshDaily()
        ui.post(tick)
    }

    override fun onPause() {
        super.onPause()
        ui.removeCallbacks(tick)
        runHalo?.clearAnimation()
        pulsing = false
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

    // ---------- running indicator ----------

    private fun circle(color: Int): GradientDrawable = GradientDrawable().apply {
        shape = GradientDrawable.OVAL
        setColor(color)
    }

    private fun buildRunning(): View {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            clipChildren = false
            setPadding(0, dp(10), 0, 0)
        }
        val frame = FrameLayout(this).apply { clipChildren = false }
        val halo = View(this).apply {
            background = circle(0x8822C55E.toInt())
            visibility = View.INVISIBLE
        }
        val dot = View(this).apply { background = circle(0xFF9CA3AF.toInt()) }
        frame.addView(halo, FrameLayout.LayoutParams(dp(14), dp(14), Gravity.CENTER))
        frame.addView(dot, FrameLayout.LayoutParams(dp(14), dp(14), Gravity.CENTER))
        row.addView(frame, LinearLayout.LayoutParams(dp(28), dp(28)))
        val t = tv("Checking...", 14f, Color.WHITE, true).apply { setPadding(dp(6), 0, 0, 0) }
        row.addView(t)
        runDot = dot
        runHalo = halo
        runText = t
        return row
    }

    private fun startPulse(v: View) {
        v.visibility = View.VISIBLE
        val scale = ScaleAnimation(1f, 2f, 1f, 2f,
            Animation.RELATIVE_TO_SELF, 0.5f, Animation.RELATIVE_TO_SELF, 0.5f).apply {
            duration = 1400
            repeatCount = Animation.INFINITE
        }
        val fade = AlphaAnimation(0.8f, 0f).apply {
            duration = 1400
            repeatCount = Animation.INFINITE
        }
        val set = AnimationSet(true)
        set.addAnimation(scale)
        set.addAnimation(fade)
        v.startAnimation(set)
    }

    private fun refreshRunning() {
        val dot = runDot ?: return
        val halo = runHalo ?: return
        val master = store.get("master", "1") == "1"
        val green = 0xFF22C55E.toInt()
        val amber = 0xFFF59E0B.toInt()
        val red = 0xFFEF4444.toInt()
        val color: Int
        val label: String
        val running: Boolean
        when {
            !listenerOn() -> { color = red; label = "Not running: turn on Notification access"; running = false }
            !master -> { color = amber; label = "Paused: auto-reply is OFF"; running = false }
            !ReplyListener.connected -> { color = amber; label = "Starting... please wait"; running = false }
            Busy.daily -> { color = green; label = "Running: sending today's messages"; running = true }
            else -> { color = green; label = "Running"; running = true }
        }
        dot.background = circle(color)
        runText?.text = label
        if (running && !pulsing) { startPulse(halo); pulsing = true }
        if (!running && pulsing) { halo.clearAnimation(); halo.visibility = View.INVISIBLE; pulsing = false }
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
        box.addView(buildRunning())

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
        if (i == 2) refreshDaily()
        if (i == 5) refreshLog()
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
        row(c, "6. AI key saved", "Add a Groq or Gemini key in the AI tab", { keyOk() }) { showTab(4) }

        val how = card()
        p.addView(how)
        how.addView(tv("How it works", 17f, TEXT, true))
        how.addView(tv(
            "1. A message arrives on Instagram.\n" +
            "2. The app waits a random time (set in Rules).\n" +
            "3. The AI writes a polite reply in your style.\n" +
            "4. The reply is sent for you. Calls are ignored.\n\n" +
            "Daily tab: sends your opening message to up to 10 people you pick each day.\n\n" +
            "If Instagram shows no Reply button, keep the phone unlocked with the screen on.",
            13f, MUTED
        ).apply { setPadding(0, dp(8), 0, 0); setLineSpacing(0f, 1.15f) })
        p.addView(tv("Created by Guruling Gaidhankar (9822268544)", 12f, MUTED).apply {
            gravity = Gravity.CENTER
            setPadding(0, dp(24), 0, 0)
        }, LinearLayout.LayoutParams(MATCH, WRAP))
        return p
    }

    // ---------- Accounts ----------

    private fun nAcct(): Int = (store.get("acct_n", "2").toIntOrNull() ?: 2).coerceIn(1, 10)
    private fun selAcct(): Int = (store.get("dm_acct", "1").toIntOrNull() ?: 1).coerceIn(1, nAcct())

    private fun poolOf(a: Int): List<String> {
        var raw = store.get("dm_pool_$a")
        if (raw.isEmpty() && a == 1) raw = store.get("dm_pool")
        return raw.lines().map { it.trim() }.filter { it.isNotEmpty() }
    }

    private fun whoSends(): String =
        store.get("a${selAcct()}_user").trim().ifEmpty { "Account ${selAcct()}" }

    private fun changeAccounts(newN: Int) {
        if (newN < 1 || newN > 10) { toast("You can have 1 to 10 accounts"); return }
        saveAll()
        store.put("acct_n", newN.toString())
        store.put("last_tab", "1")
        recreate()
    }

    private fun buildAccounts(): LinearLayout {
        val p = page()
        val n = nAcct()
        for (i in 1..n) {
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
            field(c, "Instagram username (required, as shown on the notification, no @)", "a${i}_user", hintText = "e.g. myaccount")
            field(c, "About me", "a${i}_about", 5,
                hintText = "Name, city, college. Example: I am a girl. Always speak politely using aap.")
            field(c, "Sample replies (one per line)", "a${i}_samples", 8, hintText = "Namaste! Aap kaise hain? 🙂")
            field(c, "Backup replies if AI fails (one per line)", "a${i}_backup", 4)
            field(c, "Chat time per friend: shortest (minutes, 0 = no limit)", "a${i}_chat_min", def = "0", number = true)
            field(c, "Chat time per friend: longest (minutes)", "a${i}_chat_max", def = "0", number = true)
            field(c, "After the chat ends, pause auto-replies for (hours)", "a${i}_pause_h", def = "12", number = true)
            c.addView(tv("Each friend's chat lasts a random time between the shortest and longest. While chatting, replies come in 5 to 30 seconds. When the time is up, the app simply stops replying (no message) and pauses for that friend.", 12f, MUTED).apply { setPadding(0, dp(8), 0, 0) })
        }
        val c = card()
        p.addView(c)
        c.addView(tv("Add or remove accounts", 17f, TEXT, true))
        c.addView(tv("You have $n account(s). Each one has its own notes, replies and followers file. Removing the last one keeps its notes in case you add it again.", 12f, MUTED))
        val r = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; setPadding(0, dp(12), 0, 0) }
        r.addView(outlineButton("Add account") { changeAccounts(n + 1) },
            LinearLayout.LayoutParams(WRAP, WRAP).apply { marginEnd = dp(8) })
        if (n > 1) r.addView(outlineButton("Remove last") { changeAccounts(n - 1) })
        c.addView(r)
        return p
    }

    // ---------- Daily messages ----------

    private fun toast(t: String) = Toast.makeText(this, t, Toast.LENGTH_LONG).show()

    private fun screenReady(): Boolean {
        val pm = getSystemService(PowerManager::class.java)
        val km = getSystemService(KeyguardManager::class.java)
        return pm.isInteractive && !km.isKeyguardLocked
    }

    private fun buildDaily(): LinearLayout {
        val p = page()
        val pc = card()
        p.addView(pc)
        pc.addView(tv("Your close friends list", 17f, TEXT, true))
        pc.addView(tv("Choose the sending account, then import that account's followers file once. The app remembers everyone who was messaged by any of your accounts, so nobody gets the opening message twice.", 12f, MUTED))
        val selScroll = HorizontalScrollView(this).apply { isHorizontalScrollBarEnabled = false }
        val selBox = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; setPadding(0, dp(10), 0, 0) }
        val selChips = ArrayList<TextView>()
        fun paintSel() {
            selChips.forEachIndexed { k, ch ->
                val on = (k + 1) == selAcct()
                ch.background = if (on) rounded(PRIMARY, 18) else rounded(Color.WHITE, 18, LINE)
                ch.setTextColor(if (on) Color.WHITE else MUTED)
            }
        }
        for (a in 1..nAcct()) {
            val ch = tv("Account $a", 13f, MUTED, true).apply {
                setPadding(dp(14), dp(7), dp(14), dp(7))
                setOnClickListener { store.put("dm_acct", a.toString()); paintSel(); refreshPool() }
            }
            selChips.add(ch)
            selBox.addView(ch, LinearLayout.LayoutParams(WRAP, WRAP).apply { marginEnd = dp(8) })
        }
        paintSel()
        selScroll.addView(selBox)
        pc.addView(selScroll)
        pc.addView(tv("Before you tap Send, switch Instagram to the account you chose here.", 12f, WARN).apply { setPadding(0, dp(8), 0, 0) })
        val ps = tv("", 13f, MUTED).apply { setPadding(0, dp(12), 0, dp(4)) }
        poolStatus = ps
        pc.addView(ps)
        pc.addView(outlineButton("Import file") { pickPool() },
            LinearLayout.LayoutParams(WRAP, WRAP).apply { topMargin = dp(8) })

        val c = card()
        p.addView(c)
        c.addView(tv("Daily messages", 17f, TEXT, true))
        c.addView(tv("Type how many people today (1 to 10). The app fills in the usernames from your list. One opening message each. When they reply, the AI chats with them.", 12f, MUTED))
        field(c, "How many people today? (1 to 10)", "dm_want", def = "5", number = true)
        c.addView(outlineButton("Fill today's people") { pickNext() },
            LinearLayout.LayoutParams(WRAP, WRAP).apply { topMargin = dp(10) })
        field(c, "Today's people (filled automatically, you can still edit)", "dm_list", 6,
            hintText = "rahul_123|Rahul\nneha.k|Neha")
        field(c, "Your opening message (the file has usernames only, so write it without a name, or add |Name after a username)", "dm_msg", 5,
            hintText = "Hi! I built a small app called ___ ... If you like, here is the link. No pressure at all 🙂")
        field(c, "About my app (the AI uses only this when friends ask)", "app_info", 4,
            hintText = "App name, what it does, price, link, how to install")
        field(c, "Shortest gap between people (minutes)", "dm_gap_min", def = "2", number = true)
        field(c, "Longest gap between people (minutes)", "dm_gap_max", def = "5", number = true)
        val asw = Switch(this).apply {
            text = "Switch Instagram to the sending account automatically"
            isChecked = store.get("auto_switch", "1") == "1"
            setPadding(0, dp(14), 0, 0)
        }
        checks["auto_switch"] = asw
        c.addView(asw)
        c.addView(outlineButton("Test account switch") { testSwitch() },
            LinearLayout.LayoutParams(WRAP, WRAP).apply { topMargin = dp(10) })
        val status = tv("", 13f, MUTED).apply { setPadding(0, dp(14), 0, dp(4)) }
        dmStatus = status
        c.addView(status)
        c.addView(tv("The screen stays on while sending. Keep the phone unlocked and do not use it until it finishes.", 12f, WARN))
        val b1 = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(0, dp(14), 0, 0) }
        b1.addView(primaryButton("Send today's messages") { startDaily(10) }, LinearLayout.LayoutParams(MATCH, WRAP))
        val b2 = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; setPadding(0, dp(10), 0, 0) }
        b2.addView(outlineButton("Test with first person") { startDaily(1) },
            LinearLayout.LayoutParams(WRAP, WRAP).apply { marginEnd = dp(8) })
        b2.addView(outlineButton("Stop") { dmStop = true; toast("Stopping after the current person") },
            LinearLayout.LayoutParams(WRAP, WRAP).apply { marginEnd = dp(8) })
        b2.addView(outlineButton("Clear list") {
            fields["dm_list"]?.setText("")
            store.put("dm_list", "")
        })
        b1.addView(b2)
        c.addView(b1)
        return p
    }

    private fun testSwitch() {
        val svc = ReplyAccessibility.instance
        if (svc == null) { toast("Turn on Accessibility first (Home tab)"); return }
        saveAll()
        val me = store.get("a${selAcct()}_user").trim()
        if (me.isEmpty()) { toast("Type the username for Account ${selAcct()} in the Accounts tab first"); return }
        toast("Testing the switch to @$me. Do not touch the phone.")
        val app = applicationContext
        Thread {
            UiLock.lock.lock()
            val ok = try { svc.switchTo(me) } catch (e: Exception) { store.log("switch error: ${e.message}"); false } finally { UiLock.lock.unlock() }
            app.startActivity(Intent(app, MainActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_REORDER_TO_FRONT))
            runOnUiThread { toast(if (ok) "Switched to @$me" else "Could not switch. See the Log tab") }
        }.start()
    }

    private fun refreshPool() {
        val lines = poolOf(selAcct())
        val done = store.get("dm_done").lines().map { it.trim().lowercase() }.filter { it.isNotEmpty() }.toSet()
        val left = lines.count { it !in done }
        poolStatus?.text = if (lines.isEmpty()) "No file imported yet"
            else "In your list: ${lines.size}  |  Not messaged yet: $left"
    }

    private fun pickPool() {
        val i = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "*/*"
        }
        try { startActivityForResult(i, 1001) } catch (e: Exception) { toast("No file picker found") }
    }

    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode != 1001 || resultCode != RESULT_OK) return
        val uri = data?.data ?: return
        try {
            val text = contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() } ?: ""
            val lines = text.replace("\uFEFF", "").lines().filter { it.isNotBlank() }
            if (lines.isEmpty()) { toast("The file is empty"); return }
            val header = lines[0].split(",").map { it.trim().trim('"').lowercase() }
            var col = header.indexOf("username")
            val start = if (col >= 0) 1 else 0
            if (col < 0) col = 0
            val ok = Regex("^[A-Za-z0-9._]{1,30}$")
            val seen = LinkedHashSet<String>()
            for (k in start until lines.size) {
                val parts = lines[k].split(",")
                val u = parts.getOrNull(col)?.trim()?.trim('"')?.removePrefix("@")?.lowercase() ?: continue
                if (ok.matches(u)) seen.add(u)
            }
            store.put("dm_pool_${selAcct()}", seen.joinToString("\n"))
            toast("Imported ${seen.size} usernames for Account ${selAcct()}")
            refreshDaily()
        } catch (e: Exception) {
            toast("Could not read the file: ${e.message}")
        }
    }

    private fun pickNext() {
        val pool = poolOf(selAcct())
        if (pool.isEmpty()) { toast("Import the followers file for Account ${selAcct()} first"); return }
        val today = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())
        if (store.get("dm_day") != today) { store.put("dm_day", today); store.put("dm_count", "0") }
        val room = 10 - (store.get("dm_count", "0").toIntOrNull() ?: 0)
        if (room <= 0) { toast("Today's limit of 10 is already used"); return }
        val want = (fields["dm_want"]?.text?.toString() ?: store.get("dm_want", "5")).trim().toIntOrNull() ?: 5
        val n = minOf(want.coerceIn(1, 10), room)
        val done = store.get("dm_done").lines().map { it.trim().lowercase() }.filter { it.isNotEmpty() }.toSet()
        val next = pool.filter { it !in done }.take(n)
        if (next.isEmpty()) { toast("Everyone in the list has been messaged"); return }
        val text = next.joinToString("\n")
        fields["dm_list"]?.setText(text)
        store.put("dm_list", text)
        toast("Picked ${next.size}. Check the list, then tap Send")
    }

    private fun refreshDaily() {
        refreshPool()
        if (dmRunning) return
        val today = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())
        val used = if (store.get("dm_day") == today) (store.get("dm_count", "0").toIntOrNull() ?: 0) else 0
        val done = store.get("dm_done").lines().count { it.isNotBlank() }
        dmStatus?.text = "Today: $used of 10 sent  |  Messaged so far: $done people"
    }

    private fun setStatus(t: String) = runOnUiThread { dmStatus?.text = t }

    private fun startDaily(limit: Int) {
        if (dmRunning) { toast("Already running"); return }
        saveAll()
        if (store.get("dm_list").isBlank()) pickNext()
        val svc = ReplyAccessibility.instance
        if (svc == null) { toast("Turn on Accessibility first (Home tab)"); return }
        if (!overlayOk()) { toast("Allow Display over other apps first (Home tab)"); return }
        val msg = store.get("dm_msg").trim()
        if (msg.isEmpty()) { toast("Write your opening message first"); return }

        val today = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())
        if (store.get("dm_day") != today) { store.put("dm_day", today); store.put("dm_count", "0") }
        val used = store.get("dm_count", "0").toIntOrNull() ?: 0
        val room = 10 - used
        if (room <= 0) { toast("Today's limit of 10 is used. Try again tomorrow."); return }

        val done = store.get("dm_done").lines().map { it.trim().lowercase() }.filter { it.isNotEmpty() }.toSet()
        val people = store.get("dm_list").lines().map { it.trim() }.filter { it.isNotEmpty() }.map { l ->
            val parts = l.split("|")
            Pair(parts[0].trim().removePrefix("@").lowercase(), parts.getOrNull(1)?.trim() ?: "")
        }.filter { it.first.isNotEmpty() && it.first !in done }.distinctBy { it.first }
        if (people.isEmpty()) { toast("No new people in the list (already messaged ones are skipped)"); return }

        val batch = people.take(minOf(limit, room))
        val minG = store.get("dm_gap_min", "2").toIntOrNull() ?: 2
        val maxG = maxOf(minG, store.get("dm_gap_max", "5").toIntOrNull() ?: 5)
        AlertDialog.Builder(this)
            .setTitle("Send now?")
            .setMessage((if (store.get("auto_switch", "1") == "1") "The app will switch Instagram to ${whoSends()} first. " else "Make sure Instagram is switched to ${whoSends()} first. ") + "This messages ${batch.size} person(s) one by one, with ${minG} to ${maxG} minutes between them. Keep the phone unlocked and do not use it until it finishes.")
            .setPositiveButton("Send") { _, _ -> runDaily(batch, msg, minG, maxG) }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun runDaily(batch: List<Pair<String, String>>, msg: String, minG: Int, maxG: Int) {
        val svc = ReplyAccessibility.instance ?: return
        val acctNo = selAcct()
        val autoSwitch = store.get("auto_switch", "1") == "1"
        dmRunning = true
        Busy.daily = true
        dmStop = false
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        val app = applicationContext
        Thread {
            var sent = 0
            try {
                for ((idx, person) in batch.withIndex()) {
                    if (dmStop) break
                    if (!screenReady()) { store.log("daily: phone locked or screen off, stopped"); break }
                    val user = person.first
                    val name = if (person.second.isNotEmpty()) person.second else user
                    setStatus("Sending ${idx + 1} of ${batch.size}: $user")
                    UiLock.lock.lock()
                    try {
                    if (autoSwitch) {
                        val me = store.get("a${acctNo}_user").trim()
                        if (me.isEmpty()) { store.log("daily: type the username for Account $acctNo first, stopped"); break }
                        if (!svc.switchTo(me)) { store.log("daily: could not switch to @$me, stopped"); break }
                    }
                    store.log("daily: opening chat with $user")
                    val i = Intent(Intent.ACTION_VIEW, Uri.parse("https://ig.me/m/$user"))
                        .setPackage("com.instagram.android")
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    app.startActivity(i)
                    val text = if (person.second.isNotEmpty()) msg.replace("{name}", person.second)
                        else msg.replace(" {name}", "").replace("{name}", "")
                    val ok = svc.typeAndSend(text)
                    if (ok) {
                        sent++
                        store.put("dm_done", (store.get("dm_done") + "\n" + user).trim())
                        store.put("dm_count", ((store.get("dm_count", "0").toIntOrNull() ?: 0) + 1).toString())
                        store.log("daily: sent to $user (from ${whoSends()})")
                    } else {
                        store.log("daily: failed for $user (see the step above)")
                    }
                    app.startActivity(Intent(app, MainActivity::class.java)
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_REORDER_TO_FRONT))
                    } finally { UiLock.lock.unlock() }
                    if (idx < batch.size - 1) {
                        val gap = Random.nextInt(minG * 60, maxOf(minG * 60, maxG * 60) + 1)
                        var w = 0
                        while (w < gap && !dmStop) {
                            Thread.sleep(1000)
                            w++
                            if (w % 5 == 0) setStatus("Sent $sent. Next person in ${gap - w}s")
                        }
                    }
                }
            } catch (e: Exception) {
                store.log("daily error: ${e.message}")
            } finally {
                dmRunning = false
                Busy.daily = false
                runOnUiThread {
                    window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                    refreshDaily()
                    toast("Daily messages finished: $sent sent")
                }
            }
        }.start()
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
        b.addView(tv("Fast replies: used while a friend is chatting with you, and while the Daily tab is sending.", 12f, MUTED).apply { setPadding(0, dp(16), 0, 0) })
        field(b, "Fast reply: shortest (seconds)", "fastMin", def = "4", number = true)
        field(b, "Fast reply: longest (seconds)", "fastMax", def = "15", number = true)
        b.addView(tv("When the AI splits a reply into 2 or 3 messages, it waits this long between them.", 12f, MUTED).apply { setPadding(0, dp(16), 0, 0) })
        field(b, "Gap between split messages: shortest (seconds)", "splitMin", def = "2", number = true)
        field(b, "Gap between split messages: longest (seconds)", "splitMax", def = "6", number = true)
        field(b, "Typing speed: milliseconds per character (a longer message stays longer in the box)", "typeMs", def = "120", number = true)
        b.addView(tv("Example: 120 means a 50-letter message shows \"typing...\" for about 6 seconds before it is sent. Maximum 15 seconds.", 12f, MUTED).apply { setPadding(0, dp(8), 0, 0) })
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
