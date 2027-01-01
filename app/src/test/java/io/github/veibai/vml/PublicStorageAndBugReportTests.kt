package io.github.veibai.vml

import io.github.veibai.vml.core.prefs.AppSettings
import io.github.veibai.vml.core.prefs.VisualStyleRules
import io.github.veibai.vml.core.util.BugReportBuilder
import io.github.veibai.vml.data.repo.PublicStorageMigrationRules
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.util.zip.ZipFile

class PublicStorageAndBugReportTests {

    @get:Rule
    val tmp = TemporaryFolder()

    @Test
    fun migration_copiesAllFilesIncludingNestedAndPreservesData() {
        val src = tmp.newFolder("private_data")
        File(src, "mods").mkdirs()
        File(src, "saves").mkdirs()
        File(src, "settings.bin").writeText("bin-data")
        File(src, "mods/test-mod.jar").writeText("mod-jar-bytes")
        File(src, "saves/slot1.msav").writeText("save-data-1")
        File(src, ".local/share/Mindustry").mkdirs()
        File(src, ".local/share/Mindustry/last_log.txt").writeText("game log line")

        val dst = File(tmp.root, "public_data")
        val (copied, failed) = PublicStorageMigrationRules.copyTreeIfNeeded(src, dst)

        assertTrue(failed == 0)
        assertTrue(copied >= 4)
        assertEquals("bin-data", File(dst, "settings.bin").readText())
        assertEquals("mod-jar-bytes", File(dst, "mods/test-mod.jar").readText())
        assertEquals("save-data-1", File(dst, "saves/slot1.msav").readText())
        assertEquals("game log line", File(dst, ".local/share/Mindustry/last_log.txt").readText())
    }

    @Test
    fun migration_doesNotOverwriteNewerTargetFiles() {
        val src = tmp.newFolder("src")
        val dst = tmp.newFolder("dst")
        val sf = File(src, "settings.txt").apply { writeText("old-version") }
        val df = File(dst, "settings.txt").apply { writeText("newer-user-edit") }
        sf.setLastModified(System.currentTimeMillis() - 100_000L)
        df.setLastModified(System.currentTimeMillis())

        PublicStorageMigrationRules.copyTreeIfNeeded(src, dst)
        assertEquals("newer-user-edit", df.readText())
    }

    @Test
    fun bugReportZip_containsDescriptionDeviceInfoAndSelectedLogs() {
        val log1 = tmp.newFile("vm_stdout.log").apply { writeText("line1\nline2 crash\n") }
        val log2 = tmp.newFile("hs_err_pid123.log").apply { writeText("fatal error log\n") }
        val out = File(tmp.root, "report.zip")

        val entries = BugReportBuilder.buildReportZip(
            outZip = out,
            userDescription = "启动时闪退，选择模组后发生",
            deviceInfo = "Device: Xiaomi\nAndroid: 13",
            files = listOf("v160.9/vm_stdout.log" to log1, "hs_err/hs_err_pid123.log" to log2)
        )

        assertEquals(2, entries.size)
        assertTrue(out.isFile && out.length() > 0)

        val zip = ZipFile(out)
        try {
            val descEntry = zip.getEntry("00-report-description.txt")
            assertTrue("Must contain description file", descEntry != null)
            val descText = zip.getInputStream(descEntry).readBytes().toString(Charsets.UTF_8)
            assertTrue(descText.contains("启动时闪退"))
            assertTrue(descText.contains("Xiaomi"))

            for (name in entries) {
                assertTrue("No path traversal allowed in entry name: $name", !name.contains("/") && !name.contains("\\"))
            }
            val logText = zip.getInputStream(zip.getEntry(entries[0])).readBytes().toString(Charsets.UTF_8)
            assertTrue(logText.contains("crash"))
        } finally {
            zip.close()
        }
    }

    @Test
    fun bugReportBuilder_sanitizesDangerousPathsAndBuildsValidIssueUrl() {
        val name = BugReportBuilder.safeEntryName("../../etc/passwd", 0)
        assertFalse(name.contains("/"))
        assertFalse(name.contains(".."))

        val url = BugReportBuilder.buildIssueUrl("启动 v160.9 闪退 & 日志")
        assertTrue(url.startsWith(BugReportBuilder.GITHUB_ISSUES_NEW_URL))
        assertTrue(url.contains("body="))
        assertFalse("Spaces in query must be percent-encoded", url.contains(" "))
    }

    @Test
    fun customBackgroundParametersAreClampedByVisualRules() {
        val s = VisualStyleRules.sanitize(
            AppSettings(customBgDimAlpha = -1f, customBgBlurDp = 999f)
        )
        assertEquals(VisualStyleRules.CUSTOM_BG_DIM_MIN, s.customBgDimAlpha)
        assertEquals(VisualStyleRules.CUSTOM_BG_BLUR_MAX, s.customBgBlurDp)

        val def = VisualStyleRules.sanitize(AppSettings())
        assertEquals(VisualStyleRules.CUSTOM_BG_DIM_DEFAULT, def.customBgDimAlpha)
        assertEquals(0f, def.customBgBlurDp)
    }
}
