package io.github.veibai.vml

import io.github.veibai.vml.runtime.ExitAnalyzer
import io.github.veibai.vml.runtime.HeapSafety
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class HeapAndExitAnalysisTests {

    @get:Rule
    val temp = TemporaryFolder()

    @Test
    fun heapSafety_capsExcessive3GHeap_onTypical6To8GbPhone() {
        // 6 GB phone with 2.6 GB free RAM: user asked for 3072MB
        val plan = HeapSafety.plan(requestedMaxMb = 3072, requestedMinMb = 768, availMemMb = 2600, totalMemMb = 6144)
        assertTrue(plan.wasCapped)
        assertTrue("Expected cap well below 3072, got ${plan.maxHeapMb}", plan.maxHeapMb <= 1536)
        assertTrue(plan.maxHeapMb >= 512)
        assertTrue(plan.minHeapMb < plan.maxHeapMb)
        assertTrue(plan.maxDirectMb in 128..256)
    }

    @Test
    fun heapSafety_keepsReasonable1GHeapUnchanged() {
        val plan = HeapSafety.plan(requestedMaxMb = 1024, requestedMinMb = 340, availMemMb = 4200, totalMemMb = 8192)
        assertFalse(plan.wasCapped)
        assertEquals(1024, plan.maxHeapMb)
        assertEquals(340, plan.minHeapMb)
        assertEquals(256, plan.maxDirectMb)
    }

    @Test
    fun heapSafety_alwaysProducesValidXmsLessThanXmx_andSafeCapUnderTinyFreeRam() {
        for (req in listOf(256, 512, 1024, 3072, 8192, 100)) {
            for (avail in listOf(300L, 800L, 1500L, 6000L)) {
                for (total in listOf(0L, 2048L, 4096L, 16384L)) {
                    val p = HeapSafety.plan(req, requestedMinMb = 1500, availMemMb = avail, totalMemMb = total)
                    assertTrue("Xms must be < Xmx for $p", p.minHeapMb < p.maxHeapMb)
                    assertTrue("Xms >= 128 for $p", p.minHeapMb >= 128)
                    assertTrue("Xmx >= 256 for $p", p.maxHeapMb >= 256)
                    assertTrue("Guard must never raise requested Xmx for $p", p.maxHeapMb <= p.requestedMaxMb)
                    assertTrue(p.maxDirectMb <= 256)
                }
            }
        }
    }

    @Test
    fun exitAnalyzer_classifiesLowMemoryKillWithActionableHint() {
        val c = ExitAnalyzer.classify(
            osExit = ExitAnalyzer.OsExitRecord(reason = ExitAnalyzer.REASON_LOW_MEMORY, status = 9, rssMb = 1980),
            jvmExitCode = null, jvmExitText = null, hasShutdownHook = false,
            mindustryCrashText = null, requestedHeapMb = 3072, effectiveHeapMb = 3072, availRamMb = 1200
        )
        assertEquals(ExitAnalyzer.Kind.LOW_MEMORY_KILL, c.kind)
        assertFalse(c.isNormalExit)
        assertTrue(c.headline.contains("LMK") || c.details.contains("LMK"))
        assertTrue(c.details.contains("1024~1536"))
    }

    @Test
    fun exitAnalyzer_signal9WithoutLmkReason_stillClassifiedAsLowMemory() {
        val c = ExitAnalyzer.classify(
            osExit = ExitAnalyzer.OsExitRecord(reason = ExitAnalyzer.REASON_SIGNALED, status = 9),
            jvmExitCode = null, jvmExitText = null, hasShutdownHook = false, mindustryCrashText = null
        )
        assertEquals(ExitAnalyzer.Kind.LOW_MEMORY_KILL, c.kind)
    }

    @Test
    fun exitAnalyzer_normalExitZero_isNotReportedAsCrash() {
        val byJvm = ExitAnalyzer.classify(
            osExit = ExitAnalyzer.OsExitRecord(reason = ExitAnalyzer.REASON_SIGNALED, status = 0),
            jvmExitCode = 0, jvmExitText = "VeiMind intercepted System.exit(0)",
            hasShutdownHook = true, mindustryCrashText = null
        )
        assertTrue(byJvm.isNormalExit)
        assertEquals(ExitAnalyzer.Kind.NORMAL_EXIT, byJvm.kind)

        val byOs = ExitAnalyzer.classify(
            osExit = ExitAnalyzer.OsExitRecord(reason = ExitAnalyzer.REASON_EXIT_SELF, status = 0),
            jvmExitCode = null, jvmExitText = null, hasShutdownHook = true, mindustryCrashText = null
        )
        assertTrue(byOs.isNormalExit)
    }

    @Test
    fun exitAnalyzer_javaCrashBeatsGenericSignalReason_andExtractsExceptionLine() {
        val mindCrash = """
            Mindustry has crashed. How unfortunate.
            Version: release build 160.9
            java.lang.NullPointerException: Cannot invoke method on null object
            	at mindustry.ui.MenuUI.<init>(MenuUI.java:120)
            	at mindustry.ClientLauncher.init(ClientLauncher.java:300)
        """.trimIndent()
        val c = ExitAnalyzer.classify(
            osExit = ExitAnalyzer.OsExitRecord(reason = ExitAnalyzer.REASON_SIGNALED, status = 1),
            jvmExitCode = 1,
            jvmExitText = "VeiMind intercepted System.exit(1)\n  at mindustry.net.CrashHandler.handle(CrashHandler.java:120)",
            hasShutdownHook = true,
            mindustryCrashText = mindCrash
        )
        assertEquals(ExitAnalyzer.Kind.JAVA_EXCEPTION, c.kind)
        assertFalse(c.isNormalExit)
        assertTrue(c.headline.contains("NullPointerException"))
        assertTrue(c.details.contains("MenuUI.java:120"))
        assertTrue(c.details.contains("CrashHandler.handle"))
    }

    @Test
    fun exitAnalyzer_nativeSignalIncludesTombstoneTrace() {
        val c = ExitAnalyzer.classify(
            osExit = ExitAnalyzer.OsExitRecord(
                reason = ExitAnalyzer.REASON_CRASH_NATIVE, status = 11,
                description = "SIGSEGV", traceText = "#00 pc 0x1234 libGLES_mali.so\n#01 pc 0x5678 libsdl-arc.so"
            ),
            jvmExitCode = null, jvmExitText = null, hasShutdownHook = false, mindustryCrashText = null
        )
        assertEquals(ExitAnalyzer.Kind.NATIVE_SIGNAL, c.kind)
        assertFalse(c.isNormalExit)
        assertTrue(c.headline.contains("SIGSEGV"))
        assertTrue(c.details.contains("libGLES_mali.so"))
    }

    @Test
    fun mindustryCrashFileDiscovery_findsXdgLocalShareCrashFiles_andIgnoresOldOnes() {
        val dataDir = temp.newFolder("instance-data")
        val mindDir = File(dataDir, ".local/share/Mindustry").apply { mkdirs() }
        val oldCrash = File(mindDir, "crash_01_01_2026_00_00_00.txt")
        oldCrash.writeText("old crash")
        oldCrash.setLastModified(System.currentTimeMillis() - 3600_000L)

        assertNull(ExitAnalyzer.findLatestMindustryCrashFile(dataDir, System.currentTimeMillis()))

        val newCrash = File(mindDir, "crash_12_31_2026_23_35_00.txt")
        newCrash.writeText("java.lang.IllegalStateException: fresh")
        assertEquals(newCrash.absolutePath, ExitAnalyzer.findLatestMindustryCrashFile(dataDir, System.currentTimeMillis())?.absolutePath)

        // Own vml-* diagnostic files in crashes/ must never be mistaken for Mindustry reports
        val ownFile = File(dataDir, "crashes/vml-jvm-exit.txt").apply { parentFile?.mkdirs(); writeText("our file") }
        ownFile.setLastModified(newCrash.lastModified() + 60_000L)
        assertEquals(newCrash.absolutePath, ExitAnalyzer.findLatestMindustryCrashFile(dataDir, System.currentTimeMillis())?.absolutePath)
    }

    @Test
    fun artCrash_withReason4ClassifiesAsJavaExceptionWithExactStackAndHeadline() {
        val artStack = """
            ART uncaught exception on thread: main
            java.lang.IllegalArgumentException: Software rendering doesn't support drawRenderNode
            	at android.graphics.Canvas.drawRenderNode(Canvas.java:2343)
            	at androidx.compose.foundation.DrawGlowOverscrollModifier.draw(AndroidEdgeEffectOverscroll.kt:100)
        """.trimIndent()
        val c = ExitAnalyzer.classify(
            osExit = ExitAnalyzer.OsExitRecord(reason = ExitAnalyzer.REASON_CRASH, status = 0, description = "crash"),
            jvmExitCode = null, jvmExitText = null, hasShutdownHook = false, mindustryCrashText = null,
            artCrashText = artStack
        )
        assertEquals(ExitAnalyzer.Kind.JAVA_EXCEPTION, c.kind)
        assertFalse(c.isNormalExit)
        assertTrue(c.headline.contains("drawRenderNode"))
        assertTrue(c.details.contains("Canvas.drawRenderNode"))
    }

    @Test
    fun overlayRenderPolicy_softwareCanvasGuardsNeverReEnabled() {
        assertEquals(0f, io.github.veibai.vml.runtime.OverlayRenderPolicy.SHADOW_ELEVATION_DP)
        assertEquals(0f, io.github.veibai.vml.runtime.OverlayRenderPolicy.TONAL_ELEVATION_DP)
        assertEquals(0f, io.github.veibai.vml.runtime.OverlayRenderPolicy.BUTTON_SHADOW_ELEVATION_DP)
        assertFalse(io.github.veibai.vml.runtime.OverlayRenderPolicy.ALLOW_OVERSCROLL)
        assertFalse(io.github.veibai.vml.runtime.OverlayRenderPolicy.ALLOW_SELECTION_MAGNIFIER)
        assertFalse(io.github.veibai.vml.runtime.OverlayRenderPolicy.USE_SEPARATE_DIALOG_WINDOW)
    }
}
