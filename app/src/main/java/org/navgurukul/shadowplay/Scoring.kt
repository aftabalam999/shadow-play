package org.navgurukul.shadowplay

/** How much of the clip's line the player said. */
data class ShadowScore(
    /** 0 to 100: the share of the line's words that were said, in order. */
    val percent: Int,
    /** The line's words as written, each with whether the player said it. */
    val words: List<Pair<String, Boolean>>,
)

object Scoring {
    private fun key(word: String): String = word.lowercase().filter { it.isLetterOrDigit() }

    /**
     * Compares what the phone heard with the clip's line, word by word and in order
     * (longest common subsequence), ignoring capitals and punctuation.
     */
    fun score(reference: String, heard: String): ShadowScore {
        val shown = reference.split(Regex("\\s+")).filter { key(it).isNotEmpty() }
        val ref = shown.map(::key)
        val said = heard.split(Regex("\\s+")).map(::key).filter { it.isNotEmpty() }
        if (ref.isEmpty()) return ShadowScore(0, emptyList())

        val lcs = Array(ref.size + 1) { IntArray(said.size + 1) }
        for (i in ref.indices.reversed()) for (j in said.indices.reversed()) {
            lcs[i][j] = if (ref[i] == said[j]) lcs[i + 1][j + 1] + 1 else maxOf(lcs[i + 1][j], lcs[i][j + 1])
        }
        val matched = BooleanArray(ref.size)
        var i = 0
        var j = 0
        while (i < ref.size && j < said.size) {
            when {
                ref[i] == said[j] -> { matched[i] = true; i++; j++ }
                lcs[i + 1][j] >= lcs[i][j + 1] -> i++
                else -> j++
            }
        }
        val hit = matched.count { it }
        return ShadowScore(Math.round(100f * hit / ref.size), shown.mapIndexed { n, w -> w to matched[n] })
    }

    /** Stars from the other players (1 to 5) as a score out of 100. */
    fun fromStars(stars: Int): Int = stars.coerceIn(1, 5) * 20
}
