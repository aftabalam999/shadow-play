package org.navgurukul.shadowplay

import android.content.Context

/** The clips that ship with the app, plus the ones players added on this phone. Nothing leaves the phone. */
class ClipStore(private val context: Context) {
    private val prefs = context.getSharedPreferences("my_clips", Context.MODE_PRIVATE)

    private val bundled: List<Clip> by lazy {
        ClipCsv.parse(context.assets.open("clips.csv").bufferedReader().use { it.readText() })
    }

    /** The clips that ship inside the app. */
    fun main(): List<Clip> = bundled

    /** The films and series the players last chose; empty means all. */
    fun chosenTitles(): Set<String> = prefs.getStringSet("titles", emptySet())!!.toSet()

    fun chooseTitles(titles: Set<String>) = prefs.edit().putStringSet("titles", titles).apply()

    fun mine(): List<Clip> = ClipCsv.parse(prefs.getString("csv", "") ?: "", hasHeader = false)

    fun add(videoId: String, startMs: Long, endMs: Long, text: String, film: String) {
        val next = prefs.getInt("next_id", 1)
        val clip = Clip("my$next", videoId, startMs, endMs, text.trim(), film.trim().ifEmpty { "My clip" })
        save(mine() + clip)
        prefs.edit().putInt("next_id", next + 1).apply()
    }

    fun remove(id: String) = save(mine().filterNot { it.id == id })

    private fun save(clips: List<Clip>) =
        prefs.edit().putString("csv", clips.joinToString("\n", transform = ClipCsv::toLine)).apply()
}
