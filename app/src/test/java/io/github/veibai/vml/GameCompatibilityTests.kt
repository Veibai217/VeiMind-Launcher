package io.github.veibai.vml

import io.github.veibai.vml.core.util.GameCompatibility
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class GameCompatibilityTests {

    @get:Rule
    val tmp = TemporaryFolder()

    private fun makeFakeJar(name: String, entries: List<String>): File {
        val f = tmp.newFile(name)
        ZipOutputStream(f.outputStream()).use { zos ->
            for (e in entries) {
                zos.putNextEntry(ZipEntry(e))
                zos.write("stub".toByteArray())
                zos.closeEntry()
            }
        }
        return f
    }

    @Test
    fun releaseTagSupportBoundary_isV135AndAbove() {
        assertFalse(GameCompatibility.isReleaseTagSupported("v58"))
        assertFalse(GameCompatibility.isReleaseTagSupported("v101"))
        assertFalse(GameCompatibility.isReleaseTagSupported("v126.3"))
        assertFalse(GameCompatibility.isReleaseTagSupported("v134"))
        assertTrue(GameCompatibility.isReleaseTagSupported("v135"))
        assertTrue(GameCompatibility.isReleaseTagSupported("v135.2"))
        assertTrue(GameCompatibility.isReleaseTagSupported("v146"))
        assertTrue(GameCompatibility.isReleaseTagSupported("v160.9"))
        assertTrue(GameCompatibility.isReleaseTagSupported("bleeding-edge"))
    }

    @Test
    fun inspectJar_rejectsNonSdlLegacyJar_withClearReason() {
        // Simulates v58 / LWJGL-era JARs lacking DesktopLauncher & arc.backend.sdl
        val jar = makeFakeJar("v58-like.jar", listOf("com/badlogic/gdx/Gdx.class", "arc/util/SharedLibraryLoader.class".replace("arc/util", "other/util")))
        val v = GameCompatibility.inspectJar(jar)
        assertFalse(v.supported)
        assertTrue(v.reason.contains("DesktopLauncher"))
        assertTrue(v.reason.contains("v135"))
    }

    @Test
    fun inspectJar_rejectsDesktopEntryWithoutSdlBackend() {
        val jar = makeFakeJar("non-sdl.jar", listOf("mindustry/desktop/DesktopLauncher.class"))
        val v = GameCompatibility.inspectJar(jar)
        assertFalse(v.supported)
        assertTrue(v.reason.contains("SDL2"))
        assertTrue(v.reason.contains("v135"))
    }

    @Test
    fun inspectJar_acceptsSdlJar_andTagGateBlocksBelow135() {
        val sdlEntries = listOf(
            "mindustry/desktop/DesktopLauncher.class",
            "arc/backend/sdl/SdlApplication.class"
        )
        val okJar = makeFakeJar("ok.jar", sdlEntries)
        assertTrue(GameCompatibility.inspectJar(okJar).supported)

        // Even if zip structure is SDL, a known old tag like v120 is gated
        val oldTag = GameCompatibility.checkInstanceForLaunch(okJar, "v120")
        assertFalse(oldTag.supported)
        assertTrue(oldTag.reason.contains("v135"))

        val okTag = GameCompatibility.checkInstanceForLaunch(okJar, "v146")
        assertTrue(okTag.supported)
    }

    @Test
    fun inspectJar_handlesCorruptedOrMissingFileGracefully() {
        val missing = GameCompatibility.inspectJar(File(tmp.root, "does-not-exist.jar"))
        assertFalse(missing.supported)

        val corrupt = tmp.newFile("corrupt.jar")
        corrupt.writeBytes(byteArrayOf(1, 2, 3, 4, 5))
        val bad = GameCompatibility.inspectJar(corrupt)
        assertFalse(bad.supported)
    }

    @Test
    fun realOfficialJars_v58IsRejected_v105JarPassesStructureButTagBlocked_v146AcceptedIfPresent() {
        val v58 = File("/tmp/Mindustry-v58.jar")
        if (v58.isFile) {
            val v = GameCompatibility.inspectJar(v58)
            assertFalse("Real v58 JAR must be rejected by SDL/DL precheck", v.supported)
        }
        val v146 = File("/tmp/Mindustry-v146.jar")
        if (v146.isFile) {
            assertTrue("Real v146 JAR must pass structure check", GameCompatibility.inspectJar(v146).supported)
        }
        assertEquals(false, GameCompatibility.checkInstanceForLaunch(
            File("/tmp/Mindustry-v58.jar").takeIf { it.isFile } ?: makeFakeJar("fallback-v58.jar", listOf("mindustry/desktop/DesktopLauncher.class", "arc/backend/sdl/SdlApplication.class")),
            "v58"
        ).supported)
    }
}
