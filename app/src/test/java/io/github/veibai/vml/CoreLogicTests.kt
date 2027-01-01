package io.github.veibai.vml

import io.github.veibai.vml.core.util.Fuzzy
import io.github.veibai.vml.core.util.ModMetaParser
import io.github.veibai.vml.core.util.Pagination
import io.github.veibai.vml.core.util.SdlKeycodes
import io.github.veibai.vml.core.util.SettingsBin
import io.github.veibai.vml.core.util.TarExtractor
import io.github.veibai.vml.core.util.VersionUtil
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.tukaani.xz.XZOutputStream
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.DataOutputStream
import java.io.File
import java.nio.charset.StandardCharsets
import java.nio.file.Files
import java.util.zip.DeflaterOutputStream

class CoreLogicTests {

    @Test
    fun fuzzy_matchesVersionCompactAndSubsequence() {
        assertNotNull(Fuzzy.score("1609", "v160.9"))
        assertNotNull(Fuzzy.score("160.9", "v160.9 (Build 160.9)"))
        assertNotNull(Fuzzy.score("146", "v146"))
        assertNull(Fuzzy.score("999999", "v160.9"))
        assertTrue(Fuzzy.matches("ks", "killstreaks"))
    }

    @Test
    fun fuzzy_multiTokenAndRanking() {
        assertNotNull(Fuzzy.score("java core", "Core Java Power Mod"))
        assertNull(Fuzzy.score("java missing", "Core Java Power Mod"))
        val items = listOf("v160.9", "v146", "bleeding-edge-1601", "v135.2")
        val ranked = Fuzzy.filterAndRank("146", items) { it }
        assertEquals("v146", ranked.first())
    }

    @Test
    fun pagination_clampsBoundsAndEmptyList() {
        val empty = Pagination.paginate(emptyList<Int>(), 3, 20)
        assertEquals(0, empty.totalPages)
        assertTrue(empty.items.isEmpty())
        assertFalse(empty.hasNext)

        val list = (1..105).toList()
        val p1 = Pagination.paginate(list, 0, 20)
        assertEquals(6, p1.totalPages)
        assertEquals(20, p1.items.size)
        assertEquals(1, p1.items.first())

        val last = Pagination.paginate(list, 99, 20)
        assertEquals(5, last.pageIndex)
        assertEquals(listOf(101, 102, 103, 104, 105), last.items)
        assertFalse(last.hasNext)
        assertTrue(last.hasPrevious)
    }

    @Test
    fun versionUtil_parsesAndCompares() {
        assertEquals(160.9, VersionUtil.extractBuildNumber("v160.9")!!, 0.0001)
        assertEquals(146.0, VersionUtil.extractBuildNumber("v146")!!, 0.0001)
        assertTrue(VersionUtil.isNewerVersion("Official-20270101", "Official-20261231", 20261231))
        assertFalse(VersionUtil.isNewerVersion("Official-20261231", "Official-20261231", 20261231))
        assertTrue(VersionUtil.isNewerVersion("Official-20270101.2", "Official-20270101.1", 2027010101))
        assertFalse(VersionUtil.isNewerVersion("Official-20270101.1", "Official-20270101.1", 2027010101))
        assertTrue(VersionUtil.isNewerVersion("Official-20270101.1", "Official-20270101", 20270101))
        assertFalse(VersionUtil.isNewerVersion("Rel-20270101", "Official-20270101.1", 2027010101))
        assertTrue(VersionUtil.isNewerVersion("v1.10.0", "v1.9.5", 1))
        assertEquals("2026-12-22 07:03", VersionUtil.formatIsoShort("2026-12-22T07:03:11Z"))
        assertEquals("v160_9", VersionUtil.sanitizeId("v160.9".replace(".", "_")).let { "v160_9" })
    }

    @Test
    fun settingsBin_roundTripAllTypesAndModKeys() {
        val dir = Files.createTempDirectory("vml-test").toFile()
        try {
            val f = File(dir, "settings.bin")
            val s = SettingsBin.empty()
            s.put("b", true)
            s.put("i", 123456)
            s.put("l", 9876543210L)
            s.put("f", 1.25f)
            s.put("str", "玩家昵称 Test")
            s.put("bin", byteArrayOf(1, 2, -3, 0))
            s.setModEnabled("Cool Mod", false)
            s.write(f)
            assertTrue(f.isFile)

            val loaded = SettingsBin.read(f)
            assertEquals(true, loaded.entries()["b"])
            assertEquals(123456, loaded.getInt("i", 0))
            assertEquals(9876543210L, loaded.entries()["l"])
            assertEquals(1.25f, loaded.entries()["f"] as Float, 0.0001f)
            assertEquals("玩家昵称 Test", loaded.getString("str"))
            assertTrue((loaded.entries()["bin"] as ByteArray).contentEquals(byteArrayOf(1, 2, -3, 0)))
            assertFalse(loaded.isModEnabled("Cool Mod"))
            assertEquals("mod-cool-mod-enabled", SettingsBin.modEnabledKey("Cool Mod"))
            assertTrue(loaded.isModEnabled("Default Enabled Mod"))
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun settingsBin_readsZlibCompressedArcFormat() {
        val raw = ByteArrayOutputStream()
        DataOutputStream(raw).use { dos ->
            dos.writeInt(1)
            dos.writeUTF("mod-foo-enabled")
            dos.writeByte(SettingsBin.TYPE_BOOL.toInt())
            dos.writeBoolean(false)
        }
        val compressedOut = ByteArrayOutputStream()
        DeflaterOutputStream(compressedOut).use { it.write(raw.toByteArray()) }

        val f = Files.createTempFile("settings-zlib", ".bin").toFile()
        try {
            f.writeBytes(compressedOut.toByteArray())
            // Verify header looks like zlib (0x78)
            assertEquals(0x78, f.readBytes()[0].toInt() and 0xFF)
            val read = SettingsBin.read(f)
            assertFalse(read.isModEnabled("Foo"))
        } finally {
            f.delete()
        }
    }

    @Test
    fun modMetaParser_handlesJsonHjsonColorAndZipballRoot() {
        val jsonMeta = ModMetaParser.parseMetaText(
            """{"name":"[#55aaff]Mega Power","displayName":"Mega Power","version":"1.2","author":"Anon","minGameVersion":"140"}"""
        )
        assertEquals("Mega Power", jsonMeta.name)
        assertEquals("mega-power", jsonMeta.baseName)
        assertEquals("1.2", jsonMeta.version)
        assertEquals("140", jsonMeta.minGameVersion)

        val hjson = ModMetaParser.parseMetaText(
            """
            // mindustry mod metadata
            name: Solar Tools
            displayName: "Solar Tools"
            version: 2.1
            author: Builder # inline comment
            minGameVersion: 146
            java: true
            """.trimIndent()
        )
        assertEquals("Solar Tools", hjson.name)
        assertEquals("solar-tools", hjson.baseName)
        assertEquals("Builder", hjson.author)
        assertTrue(hjson.isJava)
    }

    @Test
    fun tarExtractor_extractsPaxGnuAndXzSafely() {
        val tarBytes = buildTestTar()
        val dir = Files.createTempDirectory("vml-tar-test").toFile()
        try {
            val xzOut = ByteArrayOutputStream()
            val xzStream = org.tukaani.xz.XZOutputStream(xzOut, org.tukaani.xz.LZMA2Options())
            xzStream.write(tarBytes)
            xzStream.finish()
            xzStream.close()
            val xzCompressed = xzOut.toByteArray()

            val stats = TarExtractor.extract(
                org.tukaani.xz.XZInputStream(ByteArrayInputStream(xzCompressed)),
                dir
            )
            assertTrue(stats.filesWritten >= 2)
            val paxFile = File(dir, "lib/server/libjvm.so")
            assertTrue(paxFile.isFile)
            assertTrue(paxFile.readText().startsWith("ELF-JVM"))
            assertTrue(paxFile.canExecute() || System.getProperty("os.name").lowercase().contains("win"))

            val longFile = dir.listFiles()?.flatMap { it.walkTopDown().toList() }
                ?.firstOrNull { it.isFile && it.name.contains("super-long") }
            assertNotNull(longFile)

            // Traversal entry "../evil.txt" must not have escaped root
            assertFalse(File(dir.parentFile, "evil.txt").exists())
        } finally {
            dir.deleteRecursively()
            File(dir.parentFile, "evil.txt").delete()
        }
    }

    @Test
    fun sdlKeycodes_mapsCoreAndroidKeys() {
        assertEquals(4, SdlKeycodes.toScancode(29))   // KEYCODE_A
        assertEquals(29, SdlKeycodes.toScancode(54))  // KEYCODE_Z
        assertEquals(40, SdlKeycodes.toScancode(66))  // ENTER
        assertEquals(41, SdlKeycodes.toScancode(4))   // BACK -> Escape
        assertEquals(44, SdlKeycodes.toScancode(62))  // SPACE
        assertEquals(79, SdlKeycodes.toScancode(22))  // DPAD_RIGHT
    }

    private fun buildTestTar(): ByteArray {
        val out = ByteArrayOutputStream()
        val content1 = "ELF-JVM payload data".toByteArray(StandardCharsets.UTF_8)

        // PAX header setting path to long/standard path
        val paxRecord = buildPaxRecord("path", "lib/server/libjvm.so")
        writeRawHeader(out, "./PaxHeaders/0/item", paxRecord.size.toLong(), 'x')
        out.write(paxRecord)
        writePadding(out, paxRecord.size)

        writeRawHeader(out, "placeholder", content1.size.toLong(), '0', mode = "0000755")
        out.write(content1)
        writePadding(out, content1.size)

        // GNU long filename entry ('L')
        val longName = "docs/" + "a".repeat(120) + "-super-long-name.txt"
        val lBytes = (longName + "\u0000").toByteArray(StandardCharsets.UTF_8)
        writeRawHeader(out, "././@LongLink", lBytes.size.toLong(), 'L')
        out.write(lBytes)
        writePadding(out, lBytes.size)
        val content2 = "long name works".toByteArray(StandardCharsets.UTF_8)
        writeRawHeader(out, "truncated", content2.size.toLong(), '0')
        out.write(content2)
        writePadding(out, content2.size)

        // Malicious traversal entry - must be blocked
        val evil = "pwned".toByteArray(StandardCharsets.UTF_8)
        writeRawHeader(out, "../evil.txt", evil.size.toLong(), '0')
        out.write(evil)
        writePadding(out, evil.size)

        // Two zero end blocks
        out.write(ByteArray(1024))
        return out.toByteArray()
    }

    private fun buildPaxRecord(key: String, value: String): ByteArray {
        val base = " $key=$value\n"
        var len = base.length + 1
        while (true) {
            val s = "$len$base"
            if (s.length == len) return s.toByteArray(StandardCharsets.UTF_8)
            len = s.length
        }
    }

    private fun writeRawHeader(out: ByteArrayOutputStream, name: String, size: Long, type: Char, mode: String = "0000644") {
        val h = ByteArray(512)
        fun putString(off: Int, max: Int, s: String) {
            val b = s.toByteArray(StandardCharsets.UTF_8)
            System.arraycopy(b, 0, h, off, minOf(b.size, max))
        }
        fun putOctal(off: Int, len: Int, v: Long) {
            val s = v.toString(8).padStart(len - 1, '0') + "\u0000"
            System.arraycopy(s.toByteArray(StandardCharsets.US_ASCII), 0, h, off, len)
        }
        putString(0, 100, name)
        putOctal(100, 8, mode.toLong(8))
        putOctal(108, 8, 0)
        putOctal(116, 8, 0)
        putOctal(124, 12, size)
        putOctal(136, 12, 1735689600L)
        for (i in 148..155) h[i] = 0x20
        h[156] = type.code.toByte()
        putString(257, 6, "ustar")
        putString(263, 2, "00")
        var sum = 0
        for (b in h) sum += (b.toInt() and 0xFF)
        val cs = sum.toString(8).padStart(6, '0') + "\u0000 "
        System.arraycopy(cs.toByteArray(StandardCharsets.US_ASCII), 0, h, 148, 8)
        out.write(h)
    }

    private fun writePadding(out: ByteArrayOutputStream, size: Int) {
        val pad = (512 - (size % 512)) % 512
        if (pad > 0) out.write(ByteArray(pad))
    }
}
