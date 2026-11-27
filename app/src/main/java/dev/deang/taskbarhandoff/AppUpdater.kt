package dev.deang.taskbarhandoff

import android.content.Context
import android.content.Intent
import androidx.core.content.FileProvider
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL

data class ReleaseInfo(
    val tag: String,
    val apkUrl: String,
    val notes: String,
)

object AppUpdater {
    private const val LATEST_RELEASE_API = "https://api.github.com/repos/Nessuno6/TaskbarHandoff/releases/latest"

    fun currentVersion(context: Context): String = runCatching {
        context.packageManager.getPackageInfo(context.packageName, 0).versionName.orEmpty()
    }.getOrDefault("0.0")

    /** Checks GitHub Releases for a newer version than the installed APK. Runs on a background thread. */
    fun checkForUpdate(
        context: Context,
        onResult: (ReleaseInfo?, String?) -> Unit,
    ) {
        val current = currentVersion(context)
        Thread {
            try {
                val conn = (URL(LATEST_RELEASE_API).openConnection() as HttpURLConnection).apply {
                    requestMethod = "GET"
                    setRequestProperty("Accept", "application/vnd.github+json")
                    setRequestProperty("User-Agent", "TaskbarHandoff/$current")
                    connectTimeout = 10_000
                    readTimeout = 10_000
                }
                if (conn.responseCode != 200) {
                    onResult(null, "GitHub API HTTP ${conn.responseCode}")
                    return@Thread
                }
                val json = JSONObject(conn.inputStream.bufferedReader().readText())
                val tag = json.optString("tag_name").trim()
                val notes = json.optString("body").trim()
                val assets = json.optJSONArray("assets")
                var apkUrl: String? = null
                if (assets != null) {
                    for (i in 0 until assets.length()) {
                        val a = assets.getJSONObject(i)
                        val name = a.optString("name")
                        if (name.endsWith(".apk", ignoreCase = true)) {
                            apkUrl = a.optString("browser_download_url")
                            break
                        }
                    }
                }
                if (tag.isBlank() || apkUrl.isNullOrBlank()) {
                    onResult(null, null)
                    return@Thread
                }
                if (isNewer(tag, current)) {
                    onResult(ReleaseInfo(tag = tag, apkUrl = apkUrl, notes = notes), null)
                } else {
                    onResult(null, null)
                }
            } catch (t: Throwable) {
                onResult(null, t.message ?: "Update check failed")
            }
        }.start()
    }

    /** Downloads the release APK to cacheDir/updates and launches Android's package installer. */
    fun downloadAndInstall(
        context: Context,
        release: ReleaseInfo,
        onStatus: (String) -> Unit,
    ) {
        Thread {
            try {
                onStatus("Downloading ${release.tag}…")
                val dir = File(context.cacheDir, "updates").apply { mkdirs() }
                val outFile = File(dir, "TaskbarHandoff-${release.tag}.apk")
                val conn = (URL(release.apkUrl).openConnection() as HttpURLConnection).apply {
                    instanceFollowRedirects = true
                    setRequestProperty("User-Agent", "TaskbarHandoff")
                    connectTimeout = 15_000
                    readTimeout = 30_000
                }
                conn.inputStream.use { input ->
                    FileOutputStream(outFile).use { output ->
                        input.copyTo(output)
                    }
                }
                val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", outFile)
                val install = Intent(Intent.ACTION_VIEW).apply {
                    setDataAndType(uri, "application/vnd.android.package-archive")
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                context.startActivity(install)
                onStatus("Installer opened for ${release.tag}")
            } catch (t: Throwable) {
                onStatus("Update failed: ${t.message}")
            }
        }.start()
    }

    private fun isNewer(remoteTag: String, localVersion: String): Boolean {
        val r = remoteTag.removePrefix("v").removePrefix("V").split(".").map { it.toIntOrNull() ?: 0 }
        val l = localVersion.removePrefix("v").removePrefix("V").split(".").map { it.toIntOrNull() ?: 0 }
        val len = maxOf(r.size, l.size)
        for (i in 0 until len) {
            val rv = r.getOrElse(i) { 0 }
            val lv = l.getOrElse(i) { 0 }
            if (rv != lv) return rv > lv
        }
        return false
    }
}
