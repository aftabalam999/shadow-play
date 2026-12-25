package org.navgurukul.shadowplay

import android.content.Context
import android.content.Intent
import androidx.core.content.FileProvider
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

object UpdateCheck {
    /** The version number in the release's version.txt, if it is newer than the one installed. */
    fun newer(versionText: String?, installed: Int): Int? =
        versionText?.trim()?.toIntOrNull()?.takeIf { it > installed }
}

/**
 * Keeps the app up to date without a store: every build on GitHub is published as a release, and the
 * app looks at the newest one when it opens. Android checks that the download is signed with the same
 * key as the installed app before it installs it, and always asks the person first.
 */
class Updater(private val context: Context, private val base: String = BuildConfig.UPDATE_URL) {
    private val dir = File(context.cacheDir, "updates")
    private val apk = File(dir, "ShadowPlay.apk")

    /** The newer version's number, or null when the app is current or there is no internet. Call off the main thread. */
    fun check(): Int? {
        dir.deleteRecursively() // an update file from last time is no longer needed
        val text = runCatching {
            open("version.txt").run {
                try { if (responseCode == 200) inputStream.bufferedReader().use { it.readText().take(20) } else null }
                finally { disconnect() }
            }
        }.getOrNull()
        return UpdateCheck.newer(text, BuildConfig.VERSION_CODE)
    }

    /** Downloads the newest app file. [onProgress] gets 0 to 100. Returns false if it could not. Call off the main thread. */
    fun download(onProgress: (Int) -> Unit): Boolean = runCatching {
        dir.mkdirs()
        val c = open("ShadowPlay.apk")
        try {
            if (c.responseCode != 200) return false
            val total = c.contentLengthLong
            var done = 0L
            c.inputStream.use { input ->
                apk.outputStream().use { out ->
                    val buf = ByteArray(64 * 1024)
                    while (true) {
                        val n = input.read(buf)
                        if (n < 0) break
                        out.write(buf, 0, n)
                        done += n
                        if (done > MAX_BYTES) return false
                        if (total > 0) onProgress((done * 100 / total).toInt())
                    }
                }
            }
            done > 0
        } finally {
            c.disconnect()
        }
    }.getOrDefault(false)

    /** Hands the downloaded file to Android's installer, which asks the person to confirm. */
    fun install() {
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.files", apk)
        context.startActivity(
            Intent(Intent.ACTION_VIEW)
                .setDataAndType(uri, "application/vnd.android.package-archive")
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_GRANT_READ_URI_PERMISSION)
        )
    }

    private fun open(name: String): HttpURLConnection =
        (URL(base + name).openConnection() as HttpURLConnection).apply {
            connectTimeout = 10_000
            readTimeout = 20_000
            instanceFollowRedirects = true
        }

    private companion object {
        const val MAX_BYTES = 200L * 1024 * 1024
    }
}
