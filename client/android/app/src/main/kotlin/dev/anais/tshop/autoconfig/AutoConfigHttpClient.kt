package dev.anais.tshop.autoconfig

import android.util.Log
import java.io.File
import java.io.FileOutputStream
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL

private const val TAG = "AutoConfigHttpClient"
private const val DEFAULT_TIMEOUT_MS = 30_000
private const val MAX_REDIRECTS = 5
private const val DOWNLOAD_BUFFER_SIZE = 32 * 1024
private const val DEFAULT_USER_AGENT = "tShop/1.0 (Android)"

/**
 * Minimal HTTP download seam used by configurators that fetch upstream
 * runtime assets (such as RetroArch libretro cores).
 */
interface AutoConfigHttpClient {
    fun downloadToFile(
        url: String,
        destFile: File,
        timeoutMs: Int = DEFAULT_TIMEOUT_MS,
    ): Boolean
}

/**
 * Production [AutoConfigHttpClient] backed by [HttpURLConnection] with bounded
 * timeouts, redirect following, and atomic `.tmp` sibling replacement.
 */
class UrlConnectionAutoConfigHttpClient(
    private val userAgent: String = DEFAULT_USER_AGENT,
) : AutoConfigHttpClient {
    override fun downloadToFile(
        url: String,
        destFile: File,
        timeoutMs: Int,
    ): Boolean {
        val parentDir = destFile.parentFile
        if (parentDir != null && !parentDir.exists() && !parentDir.mkdirs() && !parentDir.isDirectory) {
            safeLogWarn("Could not create parent directory for ${destFile.absolutePath}")
            return false
        }

        val tempFile = File(parentDir ?: File("."), "${destFile.name}.${System.nanoTime()}.tmp")
        var moved = false
        try {
            val connection = openFollowingRedirects(url, timeoutMs) ?: return false
            try {
                val status = connection.responseCode
                if (status !in 200..299) {
                    safeLogWarn("HTTP $status downloading $url")
                    return false
                }
                connection.inputStream.use { input ->
                    FileOutputStream(tempFile).use { output ->
                        copyStream(input, output)
                    }
                }
            } finally {
                connection.disconnect()
            }

            if (destFile.exists() && !destFile.delete()) {
                safeLogWarn("Failed to replace existing file ${destFile.absolutePath}")
                return false
            }
            moved = tempFile.renameTo(destFile)
            if (!moved) {
                safeLogWarn("Failed to rename ${tempFile.absolutePath} to ${destFile.absolutePath}")
            }
            return moved
        } catch (t: Throwable) {
            safeLogWarn("Download failed for $url", t)
            return false
        } finally {
            if (!moved) {
                runCatching { tempFile.delete() }
            }
        }
    }

    private fun openFollowingRedirects(
        initialUrl: String,
        timeoutMs: Int,
    ): HttpURLConnection? {
        var currentUrl = initialUrl
        for (redirectCount in 0..MAX_REDIRECTS) {
            val connection = (URL(currentUrl).openConnection() as? HttpURLConnection) ?: return null
            connection.requestMethod = "GET"
            connection.connectTimeout = timeoutMs
            connection.readTimeout = timeoutMs
            connection.instanceFollowRedirects = false
            connection.setRequestProperty("User-Agent", userAgent)

            val code = connection.responseCode
            if (isRedirectStatus(code)) {
                val location = connection.getHeaderField("Location")
                connection.disconnect()
                if (location.isNullOrBlank() || redirectCount == MAX_REDIRECTS) {
                    safeLogWarn("Invalid or excessive redirect ($code) for $currentUrl")
                    return null
                }
                currentUrl = URL(URL(currentUrl), location).toString()
                continue
            }
            return connection
        }
        return null
    }
}

private fun isRedirectStatus(statusCode: Int): Boolean =
    statusCode == HttpURLConnection.HTTP_MOVED_PERM ||
        statusCode == HttpURLConnection.HTTP_MOVED_TEMP ||
        statusCode == HttpURLConnection.HTTP_SEE_OTHER ||
        statusCode == 307 ||
        statusCode == 308

private fun copyStream(input: InputStream, output: FileOutputStream) {
    val buffer = ByteArray(DOWNLOAD_BUFFER_SIZE)
    while (true) {
        val read = input.read(buffer)
        if (read <= 0) {
            break
        }
        output.write(buffer, 0, read)
    }
}

private fun safeLogWarn(message: String, throwable: Throwable? = null) {
    runCatching {
        if (throwable != null) {
            Log.w(TAG, message, throwable)
        } else {
            Log.w(TAG, message)
        }
    }
}
