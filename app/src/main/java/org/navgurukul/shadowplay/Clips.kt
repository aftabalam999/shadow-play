package org.navgurukul.shadowplay

/** One short piece of a YouTube video that players shadow. [text] may be empty for clips a player added. */
data class Clip(
    val id: String,
    val videoId: String,
    val startMs: Long,
    val endMs: Long,
    val text: String,
    val film: String,
)

object ClipCsv {
    /** Splits CSV text into rows of fields. Handles "quoted, fields", doubled "" quotes and line breaks inside quotes. */
    fun records(csv: String): List<List<String>> {
        val rows = ArrayList<List<String>>()
        var row = ArrayList<String>()
        val cur = StringBuilder()
        var quoted = false
        fun endRow() {
            row.add(cur.toString()); cur.setLength(0)
            if (row.any { it.isNotBlank() }) rows.add(row)
            row = ArrayList()
        }
        var i = 0
        while (i < csv.length) {
            val c = csv[i]
            when {
                quoted && c == '"' && i + 1 < csv.length && csv[i + 1] == '"' -> { cur.append('"'); i++ }
                c == '"' -> quoted = !quoted
                quoted -> cur.append(if (c == '\n' || c == '\r') ' ' else c)
                c == ',' -> { row.add(cur.toString()); cur.setLength(0) }
                c == '\n' -> endRow()
                c == '\r' -> {}
                else -> cur.append(c)
            }
            i++
        }
        endRow()
        return rows
    }

    fun field(s: String): String = "\"" + s.replace("\"", "\"\"").replace("\n", " ") + "\""

    private val plainColumns = listOf("id", "video_id", "start_ms", "end_ms", "text", "film")

    /**
     * Reads clips from CSV. With a header row, columns are found by name, in any order:
     * id, video_id or youtube_link, start_ms or start_sec, end_ms or end_sec, text, film.
     * Without one, the six columns are id,video_id,start_ms,end_ms,text,film.
     * Bad rows and repeated ids are skipped, never fatal.
     */
    fun parse(csv: String, hasHeader: Boolean = true): List<Clip> {
        val rows = records(csv.removePrefix("\uFEFF"))
        if (rows.isEmpty()) return emptyList()
        val names = if (hasHeader) rows[0].map { it.trim().lowercase() } else plainColumns
        fun col(vararg options: String): Int = options.map { names.indexOf(it) }.firstOrNull { it >= 0 } ?: -1
        val id = col("id"); val video = col("video_id", "youtube_link")
        val startMs = col("start_ms"); val startSec = col("start_sec")
        val endMs = col("end_ms"); val endSec = col("end_sec")
        val text = col("text"); val film = col("film")
        if (id < 0 || video < 0 || (startMs < 0 && startSec < 0) || (endMs < 0 && endSec < 0)) return emptyList()

        fun List<String>.at(i: Int): String = getOrNull(i)?.trim().orEmpty()
        fun List<String>.time(ms: Int, sec: Int): Long? =
            if (ms >= 0) at(ms).toLongOrNull()
            else at(sec).toDoubleOrNull()?.takeIf { it >= 0 && it.isFinite() }?.let { Math.round(it * 1000) }

        val seen = HashSet<String>()
        return rows.drop(if (hasHeader) 1 else 0).mapNotNull { r ->
            val clipId = r.at(id)
            val videoId = YouTubeLink.videoId(r.at(video))
            val start = r.time(startMs, startSec)
            val end = r.time(endMs, endSec)
            if (clipId.isEmpty() || videoId == null || start == null || end == null || start < 0 || end <= start) null
            else if (!seen.add(clipId)) null
            else Clip(clipId, videoId, start, end, r.at(text), r.at(film).ifEmpty { "Movie clip" })
        }
    }

    fun toLine(c: Clip): String =
        listOf(c.id, c.videoId, c.startMs.toString(), c.endMs.toString(), field(c.text), field(c.film)).joinToString(",")
}

object YouTubeLink {
    private val patterns = listOf(
        Regex("""youtu\.be/([A-Za-z0-9_-]{11})"""),
        Regex("""[?&]v=([A-Za-z0-9_-]{11})"""),
        Regex("""youtube\.com/(?:embed|shorts|live)/([A-Za-z0-9_-]{11})"""),
    )

    /** The 11-character video id from a YouTube link, or from a bare id. Null if there is none. */
    fun videoId(input: String): String? {
        val s = input.trim()
        if (Regex("""[A-Za-z0-9_-]{11}""").matches(s)) return s
        return patterns.firstNotNullOfOrNull { it.find(s)?.groupValues?.get(1) }
    }

    /** "75", "1:15" or "1:02:03" (seconds may have a decimal part) to milliseconds. Null if not a time. */
    fun timeMs(input: String): Long? {
        val parts = input.trim().split(":")
        if (parts.isEmpty() || parts.size > 3 || parts.any { it.isBlank() }) return null
        var total = 0.0
        for (p in parts) {
            val v = p.toDoubleOrNull() ?: return null
            if (v < 0) return null
            total = total * 60 + v
        }
        return (total * 1000).toLong()
    }
}
