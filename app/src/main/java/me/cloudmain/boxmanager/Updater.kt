package me.cloudmain.boxmanager

import android.net.Uri
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import org.json.JSONObject

internal data class ReleaseInfo(
    val version: String,
    val tagName: String,
    val title: String,
    val notes: String,
    val htmlUrl: String,
    val apkUrl: String,
    val apkName: String,
    val sizeBytes: Long,
    val sha256: String
)

internal object Updater {
    private const val RELEASE_URL = "https://api.github.com/repos/xyzxiaoma/instabox-mobile/releases/latest"
    private const val MAX_JSON_BYTES = 1024 * 1024
    private const val MAX_APK_BYTES = 100L * 1024 * 1024

    fun isNewer(remoteVersion: String, currentVersion: String): Boolean {
        val remote = parseVersion(remoteVersion)
        val current = parseVersion(currentVersion)
        if (remote.isEmpty() || current.isEmpty()) return false
        val len = maxOf(remote.size, current.size)
        for (i in 0 until len) {
            val r = remote.getOrElse(i) { 0 }
            val c = current.getOrElse(i) { 0 }
            if (r != c) return r > c
        }
        return false
    }

    private fun parseVersion(raw: String): List<Int> {
        val clean = raw.trim().removePrefix("v").removePrefix("V").substringBefore("-")
        if (clean.isEmpty()) return emptyList()
        return clean.split(".").map { part -> part.toIntOrNull() ?: return emptyList() }
    }

    private fun isAllowedDownloadUrl(rawUrl: String): Boolean {
        val uri = Uri.parse(rawUrl)
        val host = uri.host?.lowercase() ?: return false
        if (RELEASE_URL.startsWith("http://127.0.0.1:")) {
            return uri.scheme == "http" && host == "127.0.0.1"
        }
        if (uri.scheme != "https") return false
        return host == "github.com" ||
            host == "api.github.com" ||
            host.endsWith(".githubusercontent.com")
    }

    fun checkLatest(currentVersion: String = BuildConfig.VERSION_NAME): ReleaseInfo? {
        val conn = (URL(RELEASE_URL).openConnection() as HttpURLConnection).apply {
            instanceFollowRedirects = false
            useCaches = false
            connectTimeout = 10_000
            readTimeout = 12_000
            requestMethod = "GET"
            setRequestProperty("Accept", "application/vnd.github+json")
            setRequestProperty("User-Agent", "BoxManager-Android/${BuildConfig.VERSION_NAME}")
        }
        try {
            val status = conn.responseCode
            if (status == 404) return null
            if (status !in 200..299) throw IOException("GitHub API HTTP $status")
            val out = ByteArrayOutputStream()
            conn.inputStream.use { input ->
                val buf = ByteArray(8192)
                while (true) {
                    val n = input.read(buf)
                    if (n == -1) break
                    if (out.size() + n > MAX_JSON_BYTES) throw IOException("Response too large")
                    out.write(buf, 0, n)
                }
            }
            val json = JSONObject(out.toString("UTF-8"))
            if (json.optBoolean("draft") || json.optBoolean("prerelease")) return null
            val tag = json.optString("tag_name").trim()
            if (tag.isEmpty() || !isNewer(tag, currentVersion)) return null

            val assets = json.optJSONArray("assets") ?: return null
            var apkAsset: JSONObject? = null
            for (i in 0 until assets.length()) {
                val item = assets.optJSONObject(i) ?: continue
                val name = item.optString("name")
                if (name.endsWith(".apk", ignoreCase = true)) {
                    apkAsset = item
                    break
                }
            }
            if (apkAsset == null) return null

            val downloadUrl = apkAsset.optString("browser_download_url").trim()
            if (!isAllowedDownloadUrl(downloadUrl)) return null
            val digest = apkAsset.optString("digest", "").trim()
            val sha256 = if (digest.startsWith("sha256:", ignoreCase = true)) {
                digest.substringAfter(":").lowercase()
            } else {
                ""
            }
            val version = tag.removePrefix("v").removePrefix("V")
            return ReleaseInfo(
                version = version,
                tagName = tag,
                title = json.optString("name").trim().ifEmpty { "云盒管理 $version" },
                notes = json.optString("body").trim(),
                htmlUrl = json.optString("html_url").trim(),
                apkUrl = downloadUrl,
                apkName = apkAsset.optString("name", "BoxManager-$version.apk"),
                sizeBytes = apkAsset.optLong("size", 0L),
                sha256 = sha256
            )
        } finally {
            conn.disconnect()
        }
    }

    fun downloadApk(
        cacheDir: File,
        release: ReleaseInfo,
        isCancelled: () -> Boolean,
        onProgress: (downloaded: Long, total: Long) -> Unit
    ): File {
        val dir = File(cacheDir, "updates").apply { mkdirs() }
        dir.listFiles()?.forEach { old -> old.delete() }

        val safeName = release.apkName.replace(Regex("[^a-zA-Z0-9._-]"), "_")
        val partFile = File(dir, "$safeName.part")
        val targetFile = File(dir, safeName)

        var currentUrl = release.apkUrl
        var redirects = 0
        var conn: HttpURLConnection? = null
        try {
            while (true) {
                if (!isAllowedDownloadUrl(currentUrl)) {
                    throw IOException("Untrusted download host")
                }
                val c = (URL(currentUrl).openConnection() as HttpURLConnection).apply {
                    instanceFollowRedirects = false
                    useCaches = false
                    connectTimeout = 15_000
                    readTimeout = 30_000
                    requestMethod = "GET"
                    setRequestProperty("Accept", "application/octet-stream")
                    setRequestProperty("User-Agent", "BoxManager-Android/${BuildConfig.VERSION_NAME}")
                }
                val code = c.responseCode
                if (code in listOf(301, 302, 303, 307, 308)) {
                    val loc = c.getHeaderField("Location") ?: throw IOException("Missing redirect")
                    c.disconnect()
                    if (++redirects > 5) throw IOException("Too many redirects")
                    currentUrl = URL(URL(currentUrl), loc).toString()
                    continue
                }
                if (code !in 200..299) {
                    c.disconnect()
                    throw IOException("Download HTTP $code")
                }
                conn = c
                break
            }

            val activeConn = conn!!
            val total = activeConn.contentLengthLong.takeIf { it > 0 } ?: release.sizeBytes
            if (total > MAX_APK_BYTES) throw IOException("APK exceeds size limit")

            val digest = MessageDigest.getInstance("SHA-256")
            var downloaded = 0L
            onProgress(0L, total)

            activeConn.inputStream.use { input ->
                FileOutputStream(partFile).use { output ->
                    val buf = ByteArray(16 * 1024)
                    while (true) {
                        if (isCancelled()) {
                            partFile.delete()
                            throw IOException("Cancelled")
                        }
                        val n = input.read(buf)
                        if (n == -1) break
                        downloaded += n
                        if (downloaded > MAX_APK_BYTES) {
                            partFile.delete()
                            throw IOException("APK exceeds size limit")
                        }
                        output.write(buf, 0, n)
                        digest.update(buf, 0, n)
                        onProgress(downloaded, total)
                    }
                    output.flush()
                }
            }

            if (release.sha256.isNotEmpty()) {
                val actual = digest.digest().joinToString("") { "%02x".format(it) }
                if (!actual.equals(release.sha256, ignoreCase = true)) {
                    partFile.delete()
                    throw IOException("安装包校验失败（SHA-256 不匹配）")
                }
            }

            if (targetFile.exists()) targetFile.delete()
            if (!partFile.renameTo(targetFile)) {
                partFile.copyTo(targetFile, overwrite = true)
                partFile.delete()
            }
            return targetFile
        } catch (e: Exception) {
            partFile.delete()
            throw e
        } finally {
            conn?.disconnect()
        }
    }
}
