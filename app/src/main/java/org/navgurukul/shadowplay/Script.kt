package org.navgurukul.shadowplay

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

/**
 * The words spoken in a scene, read from YouTube's own subtitles while the scene is on screen.
 * They are asked for each time over the internet and kept only in memory: nothing is saved on the phone.
 */
object Script {
    private const val AGENT = "com.google.android.youtube/20.10.38 (Linux; U; Android 14) gzip"

    /** The subtitles of the videos seen since the app opened, so a replay does not ask again. */
    private val seen = HashMap<String, String>()

    /** The words between [startMs] and [endMs] of a subtitle file in YouTube's "json3" form. */
    fun between(json3: String, startMs: Long, endMs: Long): String {
        val events = JSONObject(json3).optJSONArray("events") ?: return ""
        val out = StringBuilder()
        for (i in 0 until events.length()) {
            val e = events.getJSONObject(i)
            val at = e.optLong("tStartMs", -1)
            val segs = e.optJSONArray("segs") ?: continue
            if (at < 0) continue
            for (j in 0 until segs.length()) {
                val s = segs.getJSONObject(j)
                // Auto-made subtitles time each word; typed ones time the whole line.
                val t = at + s.optLong("tOffsetMs", 0)
                if (t >= startMs - 400 && t < endMs - 150) out.append(s.optString("utf8"))
            }
            out.append(' ')
        }
        return clean(out.toString())
    }

    /** One tidy paragraph: no sound notes like [Music], no line breaks, no doubled spaces. */
    fun clean(text: String): String =
        text.replace(Regex("\\[[^\\]]*\\]|\\([^)]*\\)|♪"), " ")
            .replace(">>", " ")
            .replace(Regex("\\s+"), " ")
            .trim()

    /** The English subtitle address in YouTube's answer about a video: typed subtitles first, then auto-made. */
    fun trackUrl(playerJson: String): String? {
        val tracks = JSONObject(playerJson).optJSONObject("captions")
            ?.optJSONObject("playerCaptionsTracklistRenderer")?.optJSONArray("captionTracks") ?: return null
        val english = (0 until tracks.length()).map { tracks.getJSONObject(it) }
            .filter { it.optString("languageCode").startsWith("en") }
        val best = english.firstOrNull { it.optString("kind") != "asr" } ?: english.firstOrNull() ?: return null
        val base = best.optString("baseUrl").ifBlank { return null }
        return if (base.contains("fmt=")) base.replace(Regex("fmt=[^&]*"), "fmt=json3") else "$base&fmt=json3"
    }

    /** The scene's words, or "" when YouTube does not give them (the subtitles on the video still show). */
    suspend fun of(clip: Clip): String = withContext(Dispatchers.IO) {
        try {
            val subtitles = synchronized(seen) { seen[clip.videoId] } ?: run {
                val body = """{"videoId":"${clip.videoId}","context":{"client":{"clientName":"ANDROID","clientVersion":"20.10.38","androidSdkVersion":34,"hl":"en"}}}"""
                val url = trackUrl(fetch("https://www.youtube.com/youtubei/v1/player?prettyPrint=false", body)) ?: return@withContext ""
                fetch(url, null).also { synchronized(seen) { seen[clip.videoId] = it } }
            }
            between(subtitles, clip.startMs, clip.endMs)
        } catch (e: Exception) {
            ""
        }
    }

    private fun fetch(address: String, post: String?): String {
        val c = URL(address).openConnection() as HttpURLConnection
        try {
            c.connectTimeout = 10_000
            c.readTimeout = 15_000
            c.setRequestProperty("User-Agent", AGENT)
            if (post != null) {
                c.requestMethod = "POST"
                c.doOutput = true
                c.setRequestProperty("Content-Type", "application/json")
                c.outputStream.use { it.write(post.toByteArray()) }
            }
            return c.inputStream.bufferedReader().use { it.readText() }
        } finally {
            c.disconnect()
        }
    }
}
