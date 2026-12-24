package com.leanbitlab.leantype.gif.providers

import android.os.SystemClock
import com.leanbitlab.leantype.gif.net.Downloader
import com.leanbitlab.leantype.gif.net.UrlFilter
import com.leanbitlab.leantype.gif.sha256Hex
import com.leanbitlab.leantype.gif.storage.ThumbRegistry
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import java.io.File
import java.io.FileInputStream

object ThumbPrefetcher {
    const val MAX_THUMB_BYTES = 512 * 1024L // 512 KB
    const val THUMB_TIMEOUT_MS = 4_000L
    private const val PAGE_TIMEOUT_MS = 10_000L // less than the limit of the whole request
    private val semaphore = Semaphore(3) // Bounded concurrency of 3

    /** When a page whose request starts now must be done; previews not loaded by then are left out. */
    fun pageDeadline(): Long = SystemClock.elapsedRealtime() + PAGE_TIMEOUT_MS

    fun isOver(deadline: Long): Boolean = SystemClock.elapsedRealtime() >= deadline

    suspend fun prefetchAndRegister(
        registry: ThumbRegistry,
        providerId: String,
        previewRawUrl: String,
        deadline: Long
    ): String? {
        val httpUrl = UrlFilter.validateUrl(previewRawUrl) ?: return null
        val hash = sha256Hex(previewRawUrl).take(16)
        val ext = when {
            previewRawUrl.contains(".gif", ignoreCase = true) -> "gif"
            previewRawUrl.contains(".webp", ignoreCase = true) -> "webp"
            previewRawUrl.contains(".png", ignoreCase = true) -> "png"
            previewRawUrl.contains(".jpg", ignoreCase = true) || previewRawUrl.contains(".jpeg", ignoreCase = true) -> "jpg"
            else -> "webp"
        }
        val fileName = "${providerId}_${hash}.$ext"
        val targetFile = registry.getFile(fileName)

        if (!targetFile.exists() || targetFile.length() < 32) {
            val ok = semaphore.withPermit {
                val timeout = minOf(THUMB_TIMEOUT_MS, deadline - SystemClock.elapsedRealtime())
                timeout > 0 && Downloader.downloadToFile(httpUrl, targetFile, MAX_THUMB_BYTES, timeout)
            }
            if (!ok || !targetFile.exists() || targetFile.length() < 32) {
                targetFile.delete()
                return null
            }
        }

        if (!isValidMagic(targetFile)) {
            targetFile.delete()
            return null
        }

        registry.pin(fileName)
        registry.register(fileName, previewRawUrl, providerId)
        return "content://${ThumbRegistry.AUTHORITY}/$fileName"
    }

    private fun isValidMagic(file: File): Boolean {
        return try {
            val header = ByteArray(12)
            FileInputStream(file).use { it.read(header) }
            when {
                // GIF87a or GIF89a
                header[0] == 'G'.code.toByte() && header[1] == 'I'.code.toByte() && header[2] == 'F'.code.toByte() -> true
                // PNG
                header[0] == 0x89.toByte() && header[1] == 'P'.code.toByte() && header[2] == 'N'.code.toByte() && header[3] == 'G'.code.toByte() -> true
                // JPEG
                header[0] == 0xFF.toByte() && header[1] == 0xD8.toByte() && header[2] == 0xFF.toByte() -> true
                // WebP (RIFF....WEBP)
                header[0] == 'R'.code.toByte() && header[1] == 'I'.code.toByte() && header[2] == 'F'.code.toByte() && header[3] == 'F'.code.toByte() &&
                    header[8] == 'W'.code.toByte() && header[9] == 'E'.code.toByte() && header[10] == 'B'.code.toByte() && header[11] == 'P'.code.toByte() -> true
                else -> false
            }
        } catch (_: Exception) {
            false
        }
    }
}
