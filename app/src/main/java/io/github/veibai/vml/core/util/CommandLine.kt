package io.github.veibai.vml.core.util

/**
 * Pure-JVM command line parsing and sanitization helpers.
 * Kept free of Android framework types so unit tests exercise the exact production logic.
 */
object CommandLine {

    /** Splits command-line argument strings preserving quoted segments ("..." or '...'). */
    fun splitArgsPreservingQuotes(raw: String?): List<String> {
        if (raw.isNullOrBlank()) return emptyList()
        val out = ArrayList<String>()
        val current = StringBuilder()
        var inSingle = false
        var inDouble = false
        var hasToken = false
        var i = 0
        while (i < raw.length) {
            val c = raw[i]
            when {
                c == '\\' && i + 1 < raw.length && (raw[i + 1] == '"' || raw[i + 1] == '\'' || raw[i + 1] == '\\') -> {
                    current.append(raw[i + 1]); i++; hasToken = true
                }
                c == '"' && !inSingle -> { inDouble = !inDouble; hasToken = true }
                c == '\'' && !inDouble -> { inSingle = !inSingle; hasToken = true }
                c.isWhitespace() && !inSingle && !inDouble -> {
                    if (current.isNotEmpty() || hasToken) {
                        out.add(current.toString()); current.setLength(0); hasToken = false
                    }
                }
                else -> { current.append(c); hasToken = true }
            }
            i++
        }
        if (current.isNotEmpty() || hasToken) out.add(current.toString())
        return out
    }

    /**
     * Removes options that would conflict with JLI_Launch main-class/classpath selection
     * (e.g. user-supplied -cp, -classpath, -jar with their following values).
     */
    fun sanitizeJvmArgsForJli(args: List<String>): List<String> {
        val out = ArrayList<String>(args.size)
        var skipNext = false
        for (a in args) {
            if (skipNext) { skipNext = false; continue }
            val trimmed = a.trim()
            if (trimmed.isEmpty()) continue
            val lower = trimmed.lowercase()
            if (lower == "-cp" || lower == "-classpath" || lower == "--class-path" || lower == "-jar") {
                skipNext = true
                continue
            }
            // Also handle inline forms like -Dsun.java.command=... are fine; inline -cp=foo is not a valid java flag.
            out.add(trimmed)
        }
        return out
    }
}
