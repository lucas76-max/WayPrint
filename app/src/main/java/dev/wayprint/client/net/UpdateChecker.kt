package dev.wayprint.client.net

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

data class ReleaseInfo(
    val version: String,
    val downloadUrl: String,
    val notes: String?,
    val size: Long,
)

/** Reads the latest GitHub release of the project. */
object UpdateChecker {

    private const val API = "https://api.github.com/repos/lucas76-max/WayPrint/releases/latest"

    suspend fun check(currentVersion: String): ReleaseInfo? = withContext(Dispatchers.IO) {
        runCatching {
            val connection = (URL(API).openConnection() as HttpURLConnection).apply {
                connectTimeout = 8000
                readTimeout = 8000
                setRequestProperty("Accept", "application/vnd.github+json")
                setRequestProperty("User-Agent", "WayPrint-Android")
            }
            try {
                if (connection.responseCode != 200) return@runCatching null
                val body = connection.inputStream.bufferedReader().use { it.readText() }
                val json = JSONObject(body)
                val tag = json.optString("tag_name").removePrefix("v").removePrefix("V")
                if (tag.isBlank() || !isNewer(tag, currentVersion)) return@runCatching null

                val assets = json.optJSONArray("assets") ?: return@runCatching null
                var url: String? = null
                var size = 0L
                for (i in 0 until assets.length()) {
                    val asset = assets.getJSONObject(i)
                    val name = asset.optString("name")
                    if (name.endsWith(".apk", ignoreCase = true)) {
                        url = asset.optString("browser_download_url")
                        size = asset.optLong("size", 0L)
                        break
                    }
                }
                if (url.isNullOrBlank()) return@runCatching null

                ReleaseInfo(
                    version = tag,
                    downloadUrl = url,
                    notes = json.optString("body").takeIf { it.isNotBlank() },
                    size = size,
                )
            } finally {
                connection.disconnect()
            }
        }.getOrNull()
    }

    suspend fun download(url: String, target: File, onProgress: (Int) -> Unit): File =
        withContext(Dispatchers.IO) {
            val connection = (URL(url).openConnection() as HttpURLConnection).apply {
                connectTimeout = 10_000
                readTimeout = 30_000
                instanceFollowRedirects = true
                setRequestProperty("User-Agent", "WayPrint-Android")
            }
            try {
                if (connection.responseCode !in 200..299) {
                    throw IOException("Download failed (${connection.responseCode})")
                }
                val total = connection.contentLengthLong
                var copied = 0L
                connection.inputStream.use { input ->
                    target.outputStream().use { output ->
                        val buffer = ByteArray(16 * 1024)
                        while (true) {
                            val read = input.read(buffer)
                            if (read < 0) break
                            output.write(buffer, 0, read)
                            copied += read
                            if (total > 0) onProgress(((copied * 100) / total).toInt())
                        }
                    }
                }
                target
            } finally {
                connection.disconnect()
            }
        }

    fun isNewer(remote: String, local: String): Boolean {
        val remoteParts = remote.split('.', '-').mapNotNull { it.toIntOrNull() }
        val localParts = local.split('.', '-').mapNotNull { it.toIntOrNull() }
        for (i in 0 until maxOf(remoteParts.size, localParts.size)) {
            val r = remoteParts.getOrElse(i) { 0 }
            val l = localParts.getOrElse(i) { 0 }
            if (r != l) return r > l
        }
        return false
    }
}
