package com.example.autoreply

object Brain {
    private fun clean(s: String): String {
        var t = s.trim().trim('"', '“', '”').trim()
        if (t.length > 300) t = t.take(300)
        if (t.isBlank()) throw RuntimeException("empty reply")
        return t
    }

    fun makeReply(s: Store, acct: Int, incoming: String): String {
        val about = s.get("a${acct}_about")
        val samples = s.get("a${acct}_samples")
        val system = """
You are replying to Instagram DMs as the real person described below. Write exactly what that person would text back.
Rules:
- Reply in the same language and spelling style as the sender (English, Hinglish, or Hindi in Roman letters).
- Keep it short: usually one line, at most two. Casual texting style. Vary emojis; do not use one in every reply.
- Never say you are an AI or an assistant.
- Use only facts from the ABOUT ME note. If you do not know something about the person, give a vague reply like "baad me batata hu". Never invent facts.
- Output only the reply text, nothing else.

ABOUT ME:
$about

HOW I TEXT (sample replies):
$samples
""".trim()

        val g = s.get("groqKey").trim()
        val m = s.get("geminiKey").trim()
        if (g.isNotEmpty()) try {
            return clean(Ai.groq(g, s.get("groqModel", "llama-3.3-70b-versatile"), system, incoming))
        } catch (e: Exception) { s.log("groq failed: ${e.message}") }
        if (m.isNotEmpty()) try {
            return clean(Ai.gemini(m, s.get("geminiModel", "gemini-2.5-flash"), system, incoming))
        } catch (e: Exception) { s.log("gemini failed: ${e.message}") }

        val backup = s.get("a${acct}_backup").lines().map { it.trim() }.filter { it.isNotEmpty() }
        if (backup.isEmpty()) throw RuntimeException("no AI reply and no backup replies set")
        s.log("using backup reply list")
        return backup.random()
    }
}
