package io.github.veibai.vml

import io.github.veibai.vml.runtime.LogTextSanitizer
import io.github.veibai.vml.runtime.OverlayGeometry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class GameOverlayLogicTests {

    @Test
    fun ansi_fullSequences_areStrippedLeavingCleanMindustryTags() {
        val raw = "\u001b[94m\u001b[1m[I]\u001b[0m [JAVA] Version: 21.0.13.1-internal\n" +
            "\u001b[94m\u001b[1m[I]\u001b[0m [RAM] Available: 3.2 GB"
        assertEquals(
            "[I] [JAVA] Version: 21.0.13.1-internal\n[I] [RAM] Available: 3.2 GB",
            LogTextSanitizer.clean(raw)
        )
    }

    @Test
    fun ansi_orphanBracketCodesAsSeenInScreenshot_areStrippedWithoutTouchingLogTags() {
        val raw = "[94m [1m[I] [0m [JAVA] Version: 21.0.13.1-internal\n" +
            "[94m [1m[I] [0m Total time to load: 9840ms"
        assertEquals(
            "[I] [JAVA] Version: 21.0.13.1-internal\n[I] Total time to load: 9840ms",
            LogTextSanitizer.clean(raw)
        )
        assertEquals(
            "[I] [Mindustry] Version: 160.9",
            LogTextSanitizer.clean("[I] [Mindustry] Version: 160.9")
        )
        assertEquals(
            "[W] index array[0] = 5, value [10]",
            LogTextSanitizer.clean("[W] index array[0] = 5, value [10]")
        )
    }

    @Test
    fun ansi_oscAndControlCharacters_areRemovedWhileNewlinesAndTabsStay() {
        val raw = "\u001b]0;Mindustry\u0007\u001b[32mOK\u001b[0m\u0007\tline1\r\nline2\u0000end"
        assertEquals("OK\tline1\nline2end", LogTextSanitizer.clean(raw))
    }

    @Test
    fun loadCompleteSignals_matchMindustryEndOfLoadButNotEarlyVersionLogs() {
        assertTrue(LogTextSanitizer.isLoadCompleteSignal("\u001b[94m[I]\u001b[0m Total time to load: 9840ms"))
        assertTrue(LogTextSanitizer.isLoadCompleteSignal("Fetched 287 community servers."))
        assertFalse(LogTextSanitizer.isLoadCompleteSignal("[I] [Mindustry] Version: 160.9"))
        assertFalse(LogTextSanitizer.isLoadCompleteSignal("Using OpenGL 3 API"))
        assertFalse(LogTextSanitizer.isLoadCompleteSignal("Initialized SDL v2.32.8"))
    }

    @Test
    fun bottomDropZone_andFling_velocityRulesBehaveAsExpected() {
        val h = 1000f
        // 28% bottom zone starts at y = 720
        assertTrue(OverlayGeometry.isInBottomCollapseZone(720f, h))
        assertFalse(OverlayGeometry.isInBottomCollapseZone(719f, h))

        assertTrue(OverlayGeometry.shouldCollapseOnRelease(800f, h, velocityY = 0f))
        assertFalse(OverlayGeometry.shouldCollapseOnRelease(500f, h, velocityY = 0f))
        // Fast downward fling below mid-screen dismisses even above the 28% zone
        assertTrue(OverlayGeometry.shouldCollapseOnRelease(600f, h, velocityY = 2200f))
        // Slow release in middle keeps card open
        assertFalse(OverlayGeometry.shouldCollapseOnRelease(600f, h, velocityY = 300f))
        // Upward fling never dismisses
        assertFalse(OverlayGeometry.shouldCollapseOnRelease(600f, h, velocityY = -3000f))
    }

    @Test
    fun clampAndInitialCardPosition_stayInsideSafeBoundsAndOutOfDropZone() {
        val (cx, cy) = OverlayGeometry.clampCardPosition(
            x = -500f, y = 5000f,
            containerW = 2000f, containerH = 1000f, cardW = 900f, cardH = 500f,
            safeLeft = 0f, safeTop = 0f, safeRight = 0f, safeBottom = 0f
        )
        assertEquals(0f, cx, 0.01f)
        assertEquals(500f, cy, 0.01f)

        val (ix, iy) = OverlayGeometry.initialCardPosition(
            containerW = 2000f, containerH = 1000f, cardW = 900f, cardH = 400f
        )
        assertEquals(550f, ix, 0.01f) // horizontally centered
        assertTrue(iy >= 0f)
        assertFalse(OverlayGeometry.isInBottomCollapseZone(iy + 200f, 1000f))
    }

    @Test
    fun bubbleSnapping_sticksToNearestSideRespectingCutoutInsets() {
        // Landscape phone with left camera punch-hole safeLeft = 120
        val left = OverlayGeometry.snapBubblePosition(
            x = 140f, y = 300f, bubbleW = 150f, bubbleH = 60f,
            containerW = 2400f, containerH = 1080f, safeLeft = 120f, edgeMargin = 20f
        )
        assertEquals(140f, left.first, 0.01f) // safeLeft 120 + margin 20
        assertEquals(300f, left.second, 0.01f)

        val right = OverlayGeometry.snapBubblePosition(
            x = 1900f, y = 1050f, bubbleW = 150f, bubbleH = 60f,
            containerW = 2400f, containerH = 1080f, safeLeft = 120f, safeRight = 40f, edgeMargin = 20f
        )
        assertEquals(2400f - 40f - 150f - 20f, right.first, 0.01f)
        assertEquals(1080f - 60f - 20f, right.second, 0.01f) // clamped above bottom margin
    }
}
