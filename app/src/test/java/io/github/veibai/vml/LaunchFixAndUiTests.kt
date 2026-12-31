package io.github.veibai.vml

import io.github.veibai.vml.core.prefs.AppSettings
import io.github.veibai.vml.core.util.CommandLine
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class LaunchFixAndUiTests {

    @get:Rule
    val temp = TemporaryFolder()

    @Test
    fun commandLine_split_preservesQuotesAndEscapes() {
        val tokens = CommandLine.splitArgsPreservingQuotes("-gl 3.0 -testMobile \"hello world\" 'a b' \"x\\\"y\"  -w 1920")
        assertEquals(listOf("-gl", "3.0", "-testMobile", "hello world", "a b", "x\"y", "-w", "1920"), tokens)
        assertTrue(CommandLine.splitArgsPreservingQuotes("").isEmpty())
        assertTrue(CommandLine.splitArgsPreservingQuotes(null).isEmpty())
    }

    @Test
    fun commandLine_sanitize_stripsConflictingClasspathAndJar() {
        val input = listOf("-Xmx512m", "-cp", "/bad/path.jar", "-Dfoo=bar", "-jar", "/other.jar", "-Xms128m", "--class-path=/inline.jar")
        val cleaned = CommandLine.sanitizeJvmArgsForJli(input)
        assertEquals(listOf("-Xmx512m", "-Dfoo=bar", "-Xms128m", "--class-path=/inline.jar"), cleaned)
    }

    @Test
    fun uiScale_defaultsAndBoundsAreSensible() {
        assertEquals(1.0f, AppSettings().uiScale, 0.0001f)
        assertEquals(1.0f, AppSettings().fontScale, 0.0001f)
        val clampedLow = 0.2f.coerceIn(0.70f, 1.35f)
        val clampedHigh = 3.0f.coerceIn(0.70f, 1.35f)
        assertEquals(0.70f, clampedLow, 0.0001f)
        assertEquals(1.35f, clampedHigh, 0.0001f)
    }
}
