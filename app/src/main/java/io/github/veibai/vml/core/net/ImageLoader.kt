package io.github.veibai.vml.core.net

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.LruCache
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.produceState
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.security.MessageDigest

/**
 * Minimal memory+disk cached image loader (avoids pulling a heavy external image library).
 */
class ImageLoader private constructor(private val cacheDir: File) {

    private val memory = object : LruCache<String, Bitmap>(48) {
        override fun sizeOf(key: String, value: Bitmap): Int = value.byteCount
    }

    private fun diskFile(url: String): File {
        val hex = MessageDigest.getInstance("MD5").digest(url.toByteArray()).joinToString("") { "%02x".format(it) }
        return File(cacheDir, "$hex.img")
    }

    suspend fun loadBitmap(urls: List<String>): Bitmap? = withContext(Dispatchers.IO) {
        val key = urls.firstOrNull().orEmpty()
        if (key.isBlank()) return@withContext null

        val memHit = memory.get(key)
        if (memHit != null && !memHit.isRecycled) return@withContext memHit

        val df = diskFile(key)
        if (df.isFile && df.length() > 0) {
            val bmp = BitmapFactory.decodeFile(df.absolutePath)
            if (bmp != null) {
                memory.put(key, bmp)
                return@withContext bmp
            }
        }

        val bytes = runCatching { Http.fetchBytes(urls, maxBytes = 6 * 1024 * 1024) }.getOrNull()
            ?: return@withContext null
        val bmp = BitmapFactory.decodeByteArray(bytes, 0, bytes.size) ?: return@withContext null
        runCatching { df.writeBytes(bytes) }
        memory.put(key, bmp)
        bmp
    }

    fun clearCache() {
        memory.evictAll()
        cacheDir.listFiles()?.forEach { runCatching { it.delete() } }
    }

    @Composable
    fun rememberBitmap(urls: List<String>): State<ImageBitmap?> {
        val key = urls.joinToString("|")
        return produceState<ImageBitmap?>(initialValue = null, key1 = key) {
            val bmp = loadBitmap(urls)
            value = bmp?.asImageBitmap()
        }
    }

    companion object {
        @Volatile private var instance: ImageLoader? = null
        fun get(context: android.content.Context): ImageLoader =
            instance ?: synchronized(this) {
                instance ?: ImageLoader(File(context.applicationContext.cacheDir, "net_icons").apply { mkdirs() })
                    .also { instance = it }
            }
    }
}
