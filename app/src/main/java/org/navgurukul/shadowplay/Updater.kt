package org.navgurukul.shadowplay

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.os.Build
import androidx.compose.runtime.mutableStateOf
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
 * app looks at the newest one when it opens. The download goes straight into an Android install
 * session, so the system holds the file before it replaces the app. Android checks that it is signed
 * with the same key as the installed app, and asks the person to confirm when it needs to.
 */
class Updater(private val context: Context, private val base: String = BuildConfig.UPDATE_URL) {

    /** The newer version's number, or null when the app is current or there is no internet. Call off the main thread. */
    fun check(): Int? {
        File(context.cacheDir, "updates").deleteRecursively() // left by an older version of the app
        val text = runCatching {
            open("version.txt").run {
                try { if (responseCode == 200) inputStream.bufferedReader().use { it.readText().take(20) } else null }
                finally { disconnect() }
            }
        }.getOrNull()
        return UpdateCheck.newer(text, BuildConfig.VERSION_CODE)
    }

    /**
     * Downloads the newest app file into an install session and asks Android to install it.
     * [onProgress] gets 0 to 100. Returns false if the download failed. Call off the main thread.
     * What happens after that arrives at [InstallReceiver].
     */
    fun downloadAndInstall(onProgress: (Int) -> Unit): Boolean {
        val installer = context.packageManager.packageInstaller
        val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL).apply {
            setAppPackageName(context.packageName)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED)
            }
        }
        var sessionId = -1
        return try {
            sessionId = installer.createSession(params)
            installer.openSession(sessionId).use { session ->
                val c = open("ShadowPlay.apk")
                try {
                    if (c.responseCode != 200) throw IllegalStateException("HTTP ${c.responseCode}")
                    val total = c.contentLengthLong
                    var done = 0L
                    c.inputStream.use { input ->
                        session.openWrite("ShadowPlay.apk", 0, if (total > 0) total else -1).use { out ->
                            val buf = ByteArray(64 * 1024)
                            while (true) {
                                val n = input.read(buf)
                                if (n < 0) break
                                out.write(buf, 0, n)
                                done += n
                                check(done <= MAX_BYTES) { "too large" }
                                if (total > 0) onProgress((done * 100 / total).toInt())
                            }
                            session.fsync(out)
                        }
                    }
                    check(done > 0) { "empty download" }
                } finally {
                    c.disconnect()
                }
                val flags = PendingIntent.FLAG_UPDATE_CURRENT or
                    (if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) PendingIntent.FLAG_MUTABLE else 0)
                val result = PendingIntent.getBroadcast(
                    context, sessionId, Intent(context, InstallReceiver::class.java), flags,
                )
                session.commit(result.intentSender)
            }
            true
        } catch (e: Exception) {
            if (sessionId >= 0) runCatching { installer.abandonSession(sessionId) }
            false
        }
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

/** Set when Android reports that an update could not be installed, so the home screen can say so. */
object UpdateEvents {
    val failed = mutableStateOf(false)
}

/** Hears back from Android about an update: show its confirm screen, or note a failure. */
class InstallReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        when (intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)) {
            PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                @Suppress("DEPRECATION")
                val confirm = intent.getParcelableExtra<Intent>(Intent.EXTRA_INTENT) ?: return
                runCatching { context.startActivity(confirm.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
                    .onFailure { UpdateEvents.failed.value = true }
            }
            PackageInstaller.STATUS_SUCCESS -> {} // Android has already replaced the app
            else -> UpdateEvents.failed.value = true
        }
    }
}
