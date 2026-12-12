package ca.barrate.easycall

/** Matches what she said ("call daniel") to the saved people. */
object NameMatch {
    private val stop = setOf(
        "call", "phone", "ring", "dial", "video", "messenger", "facebook", "on", "with", "to", "please",
        "the", "a", "use", "text", "voice", "by", "through", "over", "via", "regular", "cell", "my",
        "hey", "can", "you", "i", "want", "like", "calling", "audio", "chat",
        "open", "social", "media", "message", "messages", "messaging", "send", "go", "yes", "ali"
    )

    private fun words(s: String) = s.lowercase().replace(Regex("[^a-z0-9' ]"), " ")
        .split(" ").filter { it.isNotBlank() }

    private fun lev(a: String, b: String): Int {
        val dp = IntArray(b.length + 1) { it }
        for (i in 1..a.length) {
            var prev = dp[0]
            dp[0] = i
            for (j in 1..b.length) {
                val tmp = dp[j]
                dp[j] = minOf(dp[j] + 1, dp[j - 1] + 1, prev + if (a[i - 1] == b[j - 1]) 0 else 1)
                prev = tmp
            }
        }
        return dp[b.length]
    }

    /** Lower is better. Large number = no match. */
    private fun score(q: String, name: String): Int {
        val n = words(name).joinToString(" ")
        if (n.isEmpty() || q.isEmpty()) return 99
        if (q == n) return 0
        if (q.length >= 2 && (n.contains(q) || q.contains(n))) return 1
        val tokens = words(name)
        val best = (tokens.map { lev(q, it) + 1 } + lev(q, n)).minOrNull() ?: 99
        return if (best <= maxOf(2, n.length / 3)) best + 1 else 99
    }

    /** All people tied for the best match (empty if nothing close). */
    fun find(heard: List<String>, people: List<Pair<String, String>>): List<Pair<String, String>> {
        var best = 99
        var result = emptyList<Pair<String, String>>()
        for (h in heard) {
            val q = words(h).filter { it !in stop }.joinToString(" ")
            if (q.isEmpty()) continue
            for (p in people) {
                val s = score(q, p.first)
                if (s < best) { best = s; result = listOf(p) }
                else if (s == best && s < 99 && p !in result) result = result + p
            }
        }
        return if (best < 99) result else emptyList()
    }

    fun saysCancel(heard: List<String>) = heard.any {
        val w = words(it)
        w.any { x -> x in setOf("cancel", "stop", "nevermind", "never") } || it.contains("never mind", true)
    }

    enum class Method { PHONE, MESSENGER, VIDEO }

    fun method(heard: List<String>): Method? {
        val all = heard.joinToString(" ").lowercase()
        return when {
            all.contains("video") -> Method.VIDEO
            all.contains("messenger") || all.contains("facebook") || all.contains("messager") -> Method.MESSENGER
            all.contains("phone") || all.contains("cell") || all.contains("regular") || all.contains("normal") -> Method.PHONE
            else -> null
        }
    }
}
