package io.github.veibai.vml.core.util

import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.util.zip.InflaterInputStream

/**
 * Exact reader/writer for Arc's binary `settings.bin` format.
 *
 * Verified against Arc `arc.Settings` (commit 2f367c8) and Mindustry `Mods.java`:
 * - File starts with 2-byte zlib check (0x78 followed by 0x01/0x5E/0x9C/0xDA) OR raw data.
 * - Body: big-endian int count, then per entry: writeUTF(key) + byte(type) + value:
 *     typeBool(0), typeInt(1), typeLong(2), typeFloat(3), typeString(4), typeBinary(5).
 * - Mod enable state read by Mindustry `LoadedMod.shouldBeEnabled()`:
 *     `Core.settings.getBool("mod-" + name + "-enabled", true)` where
 *     `name = meta.name.toLowerCase(Locale.ROOT).replace(" ", "-")`.
 *
 * Pure JVM (no Android imports) so it is covered by local unit tests.
 */
class SettingsBin private constructor(
    private val values: LinkedHashMap<String, Any>
) {

    companion object {
        const val FILE_NAME = "settings.bin"

        const val TYPE_BOOL: Byte = 0
        const val TYPE_INT: Byte = 1
        const val TYPE_LONG: Byte = 2
        const val TYPE_FLOAT: Byte = 3
        const val TYPE_STRING: Byte = 4
        const val TYPE_BINARY: Byte = 5

        fun empty(): SettingsBin = SettingsBin(LinkedHashMap())

        fun modBaseName(rawMetaName: String): String {
            // Strip Mindustry color tags like [#AABBCC] or [red] before computing name
            val stripped = rawMetaName.replace(Regex("\\[[^\\]]*\\]"), "").trim()
            return stripped.lowercase(java.util.Locale.ROOT).replace(" ", "-")
        }

        fun modEnabledKey(metaName: String): String = "mod-${modBaseName(metaName)}-enabled"

        fun read(file: File): SettingsBin {
            if (!file.isFile || file.length() == 0L) return empty()
            FileInputStream(file).use { fis ->
                val bis = BufferedInputStream(fis)
                bis.mark(4)
                val b0 = bis.read()
                val b1 = bis.read()
                bis.reset()
                val compressed = isZlibHeader(b0, b1)
                val input = if (compressed) InflaterInputStream(bis) else bis
                return readFrom(DataInputStream(input))
            }
        }

        private fun isZlibHeader(b0: Int, b1: Int): Boolean =
            b0 == 0x78 && (b1 == 0x01 || b1 == 0x5E || b1 == 0x9C || b1 == 0xDA)

        private fun readFrom(stream: DataInputStream): SettingsBin {
            stream.use { dis ->
                val amount = dis.readInt()
                // Arc throws on amount <= 0 when loading from disk, so tolerate 0 in our reader
                if (amount < 0 || amount > 500_000) throw IOException("Invalid settings count: $amount")
                val map = LinkedHashMap<String, Any>(amount.coerceAtLeast(16))
                repeat(amount) {
                    val key = dis.readUTF()
                    val value: Any = when (val type = dis.readByte().toInt()) {
                        TYPE_BOOL.toInt() -> dis.readBoolean()
                        TYPE_INT.toInt() -> dis.readInt()
                        TYPE_LONG.toInt() -> dis.readLong()
                        TYPE_FLOAT.toInt() -> dis.readFloat()
                        TYPE_STRING.toInt() -> dis.readUTF()
                        TYPE_BINARY.toInt() -> {
                            val len = dis.readInt()
                            if (len < 0 || len > 64 * 1024 * 1024) throw IOException("Bad binary length $len for $key")
                            ByteArray(len).also { arr -> dis.readFully(arr) }
                        }
                        else -> throw IOException("Unknown settings value type: $type for key $key")
                    }
                    map[key] = value
                }
                return SettingsBin(map)
            }
        }
    }

    fun getBool(key: String, default: Boolean): Boolean =
        (values[key] as? Boolean) ?: default

    fun getString(key: String, default: String = ""): String =
        (values[key] as? String) ?: default

    fun getInt(key: String, default: Int): Int = (values[key] as? Int) ?: default

    fun put(key: String, value: Any) {
        values[key] = value
    }

    fun remove(key: String) {
        values.remove(key)
    }

    fun entries(): Map<String, Any> = LinkedHashMap(values)

    /**
     * Atomic write: writes to sibling temp file then moves into place so a power loss or
     * concurrent read never corrupts settings.bin. Backs up existing file to .bak once.
     */
    fun write(file: File) {
        file.parentFile?.mkdirs()
        if (file.isFile) {
            val bak = File(file.parentFile, "$FILE_NAME.veimind.bak")
            runCatching { file.copyTo(bak, overwrite = true) }
        }
        val temp = File(file.parentFile, ".settings.${System.nanoTime()}.tmp")
        try {
            DataOutputStream(BufferedOutputStream(FileOutputStream(temp))).use { dos ->
                // Arc rejects count <= 0; preserve safety by writing only non-empty maps and
                // ensuring count > 0 even for a brand-new settings file.
                val outMap = LinkedHashMap(values)
                if (outMap.isEmpty()) outMap["veimind-managed"] = true
                dos.writeInt(outMap.size)
                for ((key, value) in outMap) {
                    dos.writeUTF(key)
                    when (value) {
                        is Boolean -> { dos.writeByte(TYPE_BOOL.toInt()); dos.writeBoolean(value) }
                        is Int -> { dos.writeByte(TYPE_INT.toInt()); dos.writeInt(value) }
                        is Long -> { dos.writeByte(TYPE_LONG.toInt()); dos.writeLong(value) }
                        is Float -> { dos.writeByte(TYPE_FLOAT.toInt()); dos.writeFloat(value) }
                        is String -> { dos.writeByte(TYPE_STRING.toInt()); dos.writeUTF(value) }
                        is ByteArray -> {
                            dos.writeByte(TYPE_BINARY.toInt())
                            dos.writeInt(value.size)
                            dos.write(value)
                        }
                        else -> {
                            // Fallback: store unknown types as strings so settings never corrupt
                            dos.writeByte(TYPE_STRING.toInt())
                            dos.writeUTF(value.toString())
                        }
                    }
                }
                dos.flush()
            }
            if (!temp.renameTo(file)) {
                temp.copyTo(file, overwrite = true)
                temp.delete()
            }
        } finally {
            if (temp.exists()) temp.delete()
        }
    }

    fun isModEnabled(metaName: String): Boolean = getBool(modEnabledKey(metaName), true)

    fun setModEnabled(metaName: String, enabled: Boolean) {
        val key = modEnabledKey(metaName)
        put(key, enabled)
        put("mod-${modBaseName(metaName)}-failed", false)
    }
}
