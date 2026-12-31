package io.github.veibai.vml

import io.github.veibai.vml.runtime.RunningGameTracker
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class CrashReportTest {
    @get:Rule
    val temp = TemporaryFolder()

    @Test
    fun buildCrashReport_readsHsErrAndVmStdoutTail() {
        val dir = temp.newFolder("data")
        File(dir, "hs_err_pid1234.log").writeText(buildString {
            appendLine("#")
            appendLine("# A fatal error has been detected by the Java Runtime Environment:")
            appendLine("#  SIGSEGV (0xb) at pc=0x1234, pid=1234, tid=0x5678")
            appendLine("# Problematic frame:")
            appendLine("# C  [libjvm.so+0x12345]  JVM_handle_linux_signal+0x10")
            repeat(200) { appendLine("filler line $it") }
        })
        File(dir, "vm_stdout.log").writeText((1..200).joinToString("\n") { "stdout line $it" })

        val report = RunningGameTracker.buildCrashReportFromDisk(dir.absolutePath)
        assertTrue(report.contains("SIGSEGV"))
        assertTrue(report.contains("libjvm.so"))
        assertTrue(report.contains("vm_stdout.log"))
        assertTrue(report.contains("stdout line 200"))
    }
}
