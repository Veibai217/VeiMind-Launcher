package io.github.veibai.vml.data.repo

import android.content.Context
import android.content.SharedPreferences
import android.os.Environment
import java.io.File

/**
 * Pure JVM file-copy rules for migrating instance data directories without data loss.
 */
object PublicStorageMigrationRules {
    /**
     * Copy files from [sourceDir] into [targetDir].
     * Never overwrites a target file that is identical in size and at least as new as source.
     * Returns Pair(copiedCount, failedCount).
     */
    fun copyTreeIfNeeded(sourceDir: File, targetDir: File): Pair<Int, Int> {
        if (!sourceDir.exists()) return 0 to 0
        if (!sourceDir.isDirectory) return 0 to 0
        targetDir.mkdirs()
        var copied = 0
        var failed = 0

        val entries = sourceDir.listFiles() ?: return 0 to 0
        for (entry in entries) {
            val dest = File(targetDir, entry.name)
            if (entry.isDirectory) {
                val sub = copyTreeIfNeeded(entry, dest)
                copied += sub.first
                failed += sub.second
            } else if (entry.isFile) {
                try {
                    val needCopy = !dest.isFile || sourceIsNewer(entry, dest)
                    if (needCopy) {
                        dest.parentFile?.mkdirs()
                        val tmp = File(targetDir, ".migrating_${entry.name}.tmp")
                        entry.inputStream().use { ins -> tmp.outputStream().use { out -> ins.copyTo(out) } }
                        if (tmp.length() != entry.length()) {
                            tmp.delete()
                            failed++
                            continue
                        }
                        if (dest.exists() && !dest.delete()) {
                            // try overwrite copy directly if delete failed
                            tmp.copyTo(dest, overwrite = true)
                            tmp.delete()
                        } else {
                            if (!tmp.renameTo(dest)) {
                                tmp.copyTo(dest, overwrite = true)
                                tmp.delete()
                            }
                        }
                        dest.setLastModified(entry.lastModified())
                        copied++
                    }
                } catch (_: Throwable) {
                    failed++
                }
            }
        }
        return copied to failed
    }

    fun sourceIsNewer(source: File, target: File): Boolean {
        if (!target.exists()) return true
        // Never overwrite a target file that was modified more recently than the source
        if (target.lastModified() > source.lastModified()) return false
        return source.length() != target.length()
    }
}

/**
 * Resolves launcher game-data directories under the app-specific public external storage:
 *   /storage/emulated/0/Android/data/<packageName>/instances/...
 *
 * This directory does NOT require MANAGE_EXTERNAL_STORAGE ("All files access") permission,
 * and users can browse mods/saves/logs directly with a file manager.
 * Executable runtimes (JRE .so files) and game JARs intentionally remain on internal storage
 * so the dynamic linker can load native libraries without noexec failures.
 */
object PublicDataStorage {
    const val MIGRATION_PREFS = "public_storage_migration"

    private fun prefs(context: Context): SharedPreferences =
        context.applicationContext.getSharedPreferences(MIGRATION_PREFS, Context.MODE_PRIVATE)

    /** Returns /storage/emulated/0/Android/data/<packageName> when external storage is mounted. */
    fun publicAppRoot(context: Context): File? {
        val ctx = context.applicationContext
        val extFiles = ctx.getExternalFilesDir(null)
        val root = extFiles?.parentFile
            ?: File(Environment.getExternalStorageDirectory(), "Android/data/${ctx.packageName}")
        // Validate path is the app's external data folder and external storage is mounted
        if (!Environment.getExternalStorageState().equals(Environment.MEDIA_MOUNTED)) return null
        return if (root.absolutePath.contains("/Android/data/")) root else null
    }

    fun publicDataRootPathString(context: Context): String {
        return publicAppRoot(context)?.absolutePath ?: File(context.filesDir, "instances").absolutePath
    }

    fun instanceDataDir(context: Context, instanceId: String): File {
        val root = publicAppRoot(context)
        return if (root != null) File(root, "instances/$instanceId/data") else File(context.filesDir, "instances/$instanceId/data")
    }

    fun globalDataDir(context: Context): File {
        val root = publicAppRoot(context)
        return if (root != null) File(root, "global-data") else File(context.filesDir, "global-data")
    }

    fun isExternalPublicDir(dir: File, context: Context): Boolean {
        val root = publicAppRoot(context)?.absolutePath ?: return false
        return dir.absolutePath.startsWith(root)
    }

    /** Migrates old private instance data dir -> public app external dir idempotently. */
    fun migrateInstanceIfNeeded(context: Context, instanceId: String, legacyDir: File, targetDir: File) {
        try {
            val p = prefs(context)
            val key = "migrated_$instanceId"
            if (p.getBoolean(key, false)) return
            if (legacyDir.absolutePath == targetDir.absolutePath) {
                p.edit().putBoolean(key, true).apply()
                return
            }
            if (!legacyDir.isDirectory || (legacyDir.list()?.isEmpty() != false)) {
                targetDir.mkdirs()
                p.edit().putBoolean(key, true).apply()
                return
            }
            val (copied, failed) = PublicStorageMigrationRules.copyTreeIfNeeded(legacyDir, targetDir)
            if (failed == 0) {
                p.edit().putBoolean(key, true).apply()
                // Remove old migrated files cleanly after verified copy so storage isn't doubled
                runCatching { legacyDir.deleteRecursively() }
                android.util.Log.i("PublicDataStorage", "Migrated $copied files for $instanceId to ${targetDir.absolutePath}")
            } else {
                targetDir.mkdirs()
                android.util.Log.w("PublicDataStorage", "Partial migration for $instanceId ($copied copied, $failed failed); will retry next launch")
            }
        } catch (t: Throwable) {
            android.util.Log.w("PublicDataStorage", "Migration error for $instanceId: ${t.message}")
        }
    }

    fun clearMigrationFlag(context: Context, instanceId: String) {
        prefs(context).edit().remove("migrated_$instanceId").apply()
    }
}
