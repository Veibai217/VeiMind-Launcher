package io.github.veibai.vml.core.util

/**
 * Fuzzy matching engine shared by version search and mod search.
 *
 * Matching strategy (pure Kotlin, no Android dependencies so it is unit-testable on JVM):
 * - Case-insensitive, normalizes separators so "1609" also matches "160.9" and "v160.9".
 * - Multi-token queries ("a b c") require EVERY token to match somewhere.
 * - Exact substring match gets highest score; in-order subsequence match is also accepted
 *   with a score penalized by gaps, word boundaries and start offset.
 */
object Fuzzy {

    private fun normalize(s: String): String =
        s.lowercase().replace(Regex("[\\s_\\-./:()\\[\\]]"), "")

    /**
     * Scores [query] against [target]. Higher score = better match.
     * Returns `null` if [query] does not fuzzy-match [target].
     * Blank query matches everything with score 0.
     */
    fun score(query: String, target: String): Int? {
        val q = query.trim().lowercase()
        if (q.isEmpty()) return 0
        val t = target.lowercase()
        if (t.isEmpty()) return null

        val tokens = q.split(Regex("\\s+")).filter { it.isNotBlank() }
        var total = 0
        for (token in tokens) {
            val s = scoreSingle(token, t) ?: return null
            total += s
        }
        // Slight bonus for shorter targets (closer match, avoids burying exact hits)
        return total - (t.length / 40)
    }

    private fun scoreSingle(token: String, target: String): Int? {
        // 1. Direct substring match
        val directIdx = target.indexOf(token)
        if (directIdx >= 0) {
            var score = 1000 - directIdx * 3
            if (directIdx == 0) score += 120
            val beforeOk = directIdx == 0 || !target[directIdx - 1].isLetterOrDigit()
            val afterEnd = directIdx + token.length
            val afterOk = afterEnd >= target.length || !target[afterEnd].isLetterOrDigit()
            if (beforeOk) score += 50
            if (afterOk) score += 60
            return score - token.length.coerceAtMost(20) + token.length * 4
        }

        // 2. Digit-only compact match ("1609" -> "160.9")
        if (token.all { it.isDigit() }) {
            val tNorm = normalize(target)
            val tDigits = tNorm.filter { it.isDigit() }
            if (tDigits.contains(token)) {
                return 760 - tDigits.indexOf(token) * 4
            }
        }

        // 3. Subsequence match with gap penalty
        var searchFrom = 0
        var firstIdx = -1
        var lastIdx = -1
        var gaps = 0
        for (ch in token) {
            val idx = target.indexOf(ch, searchFrom)
            if (idx < 0) return null
            if (firstIdx == -1) firstIdx = idx
            if (lastIdx != -1) gaps += (idx - lastIdx - 1)
            lastIdx = idx
            searchFrom = idx + 1
        }
        val spanPenalty = (lastIdx - firstIdx) * 2
        return (680 - gaps * 14 - spanPenalty - firstIdx * 2).coerceAtLeast(50)
    }

    fun matches(query: String, target: String): Boolean = score(query, target) != null

    /**
     * Filters and sorts [items] by descending fuzzy score against [selector(query)].
     */
    fun <T> filterAndRank(query: String, items: List<T>, selector: (T) -> String): List<T> {
        if (query.isBlank()) return items
        return items.mapNotNull { item ->
            val s = score(query, selector(item))
            if (s != null) Pair(s, item) else null
        }.sortedByDescending { it.first }.map { it.second }
    }

    /**
     * Filters where each item has multiple searchable fields (name, author, repo, description).
     * The best matching field score is used for ranking.
     */
    fun <T> filterMultiField(query: String, items: List<T>, fields: (T) -> List<String>): List<T> {
        if (query.isBlank()) return items
        return items.mapNotNull { item ->
            val texts = fields(item)
            var best: Int? = null
            for (text in texts) {
                val s = score(query, text)
                if (s != null && (best == null || s > best)) best = s
            }
            if (best != null) Pair(best, item) else null
        }.sortedByDescending { it.first }.map { it.second }
    }
}
