package com.example.autoreply

object Brain {
    private fun clean(s: String): String {
        var t = s.trim().trim('"', '“', '”').trim()
        if (t.length > 300) t = t.take(300)
        if (t.isBlank()) throw RuntimeException("empty reply")
        return t
    }

    private val declineWords = listOf(
        "no thanks", "no thank you", "not interested", "nahi chahiye", "nahi chaiye", "nako",
        "mat bhejo", "don't send", "dont send", "please stop", "stop messaging", "rehne do",
        "nahi karna", "i don't want", "i dont want", "nahi lena", "interested nahi"
    )

    fun isDecline(t: String): Boolean {
        val l = t.lowercase()
        return declineWords.any { l.contains(it) }
    }

    private fun byeFor(t: String): String {
        val l = t.lowercase()
        val english = listOf("no thanks", "no thank you", "not interested", "please stop", "stop messaging", "don't send", "dont send", "i don't want", "i dont want")
        val marathi = listOf(
            "Ho ji, kahi harkat nahi. Tumcha khup khup dhanyavaad 😊",
            "Thik aahe ji, tumhi kalji ghya. Dhanyavaad 🙏"
        )
        val en = listOf(
            "No problem at all, thank you for telling me! 😊",
            "That's completely fine, thank you so much! Take care 🙏"
        )
        val hi = listOf(
            "Koi baat nahi ji, bilkul theek hai. Aapka bahut dhanyavaad 😊",
            "Theek hai ji, aapne bata diya accha laga. Dhanyavaad, apna khayal rakhiye 🙏",
            "Bilkul theek hai ji, koi pressure nahi. Shukriya 😊"
        )
        return when {
            l.contains("nako") -> marathi.random()
            english.any { l.contains(it) } -> en.random()
            else -> hi.random()
        }
    }

    private fun tryTwice(s: Store, name: String, f: () -> String): String? {
        for (i in 1..2) {
            try { return clean(f()) } catch (e: Exception) { s.log("$name failed (try $i): ${e.message}") }
        }
        return null
    }

    fun makeReply(s: Store, acct: Int, incoming: String, history: String = "", senderKey: String = ""): String {
        if (s.get("dm_msg").isNotBlank() && isDecline(incoming)) {
            if (senderKey.isNotEmpty()) s.put("optout", (s.get("optout") + "\n" + senderKey).trim())
            s.log("said no: sending a polite goodbye, no more auto-replies for this person")
            return byeFor(incoming)
        }
        val about = s.get("a${acct}_about")
        val samples = s.get("a${acct}_samples")
        val opener = s.get("dm_msg").trim()
        var extra = ""
        if (opener.isNotEmpty()) extra += "\nCONTEXT: I recently sent my friends a polite note about my app, so some of them may reply to it. NEVER repeat, resend or paraphrase that note. If they only say hi, hello or how are you, reply with a short friendly greeting and a simple question, and do not mention the app. Talk about the app only if they ask about it or show interest.\n"
        if (opener.isNotEmpty()) {
            val appInfo = s.get("app_info").trim()
            extra += "\nABOUT MY APP (use only these facts; never invent features, prices or links): " +
                (if (appInfo.isEmpty()) "(nothing given, so say you will share details later)" else appInfo) + "\n" +
                "I only mention my app because I hope it helps them. Never push and never repeat the request. If they show interest, answer their questions honestly and kindly. If they decline or seem unsure, thank them warmly and drop the subject.\n"
        }
        if (history.isNotBlank()) extra += "\nCONVERSATION SO FAR with this person (oldest first):\n$history\nContinue naturally and do not repeat what I already said.\n"
        val system = """
You are replying to Instagram DMs as the real person described below. Write exactly what that person would text back.
Rules:
- Reply in the same language and spelling style as the sender (English, Hinglish, or Hindi in Roman letters).
- Keep it short: usually one line, at most two. Casual texting style. Vary emojis; do not use one in every reply.
- Do not announce that you are an AI. But if someone sincerely asks whether you are a bot, an AI or an app, answer honestly that an assistant app helps you reply.
- Use only facts from the ABOUT ME note. If you do not know something about the person, give a vague reply like "baad me batata hu". Never invent facts.
- Most replies are one short message. Sometimes, when it feels natural in a casual chat, you may split the reply into 2 or 3 short separate messages, like a person sending several texts in a row. Separate the messages with ||| and never write more than 3. Never split a one-word reply, an answer about my app, or anything with a link. Use 3 messages only occasionally, for example a short answer, then a second thought, then a question or a little hesitation.
- Output only the reply text, nothing else.

ABOUT ME:
$about

HOW I TEXT (sample replies):
$samples
$extra
""".trim()

        val g = s.get("groqKey").trim()
        val m = s.get("geminiKey").trim()
        if (g.isNotEmpty()) {
            val r = tryTwice(s, "groq") { Ai.groq(g, s.get("groqModel", "llama-3.3-70b-versatile"), system, incoming) }
            if (r != null) return r
        }
        if (m.isNotEmpty()) {
            val r = tryTwice(s, "gemini") { Ai.gemini(m, s.get("geminiModel", "gemini-3.5-flash-lite"), system, incoming) }
            if (r != null) return r
        }

        val backup = s.get("a${acct}_backup").lines().map { it.trim() }.filter { it.isNotEmpty() }
        if (backup.isEmpty()) throw RuntimeException("no AI reply and no backup replies set")
        s.log("using backup reply list")
        return backup.random()
    }
}
