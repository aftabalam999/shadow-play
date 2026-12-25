package org.navgurukul.shadowplay

/** Choosing which films and series a game draws its scenes from. */
object Titles {
    /** Every film and series with how many scenes it has, in A to Z order. */
    fun counts(clips: List<Clip>): List<Pair<String, Int>> =
        clips.groupingBy { it.film }.eachCount().toList().sortedBy { it.first.lowercase() }

    /** The scenes from the chosen titles. Nothing chosen, or a choice that no longer exists, means all of them. */
    fun pick(clips: List<Clip>, chosen: Set<String>): List<Clip> =
        clips.filter { it.film in chosen }.ifEmpty { clips }
}

/** What one player got on one clip. */
data class Turn(val player: Int, val clip: Int, val percent: Int)

/**
 * One pass-the-phone game: every player shadows every clip in turn.
 * Plain Kotlin with no Android in it, so the rules are unit tested.
 */
data class Game(
    val players: List<String>,
    val clips: List<Clip>,
    val turns: List<Turn> = emptyList(),
) {
    val clipIndex: Int get() = turns.size / players.size
    val playerIndex: Int get() = turns.size % players.size
    val finished: Boolean get() = turns.size >= players.size * clips.size
    val clip: Clip get() = clips[clipIndex.coerceAtMost(clips.size - 1)]
    val player: String get() = players[playerIndex]

    fun record(percent: Int): Game = copy(turns = turns + Turn(playerIndex, clipIndex, percent.coerceIn(0, 100)))

    /** Leaves a clip that will not play: everyone still to go on it gets 0, so nobody gains. */
    fun skipClip(): Game {
        var g = this
        val at = clipIndex
        while (!g.finished && g.clipIndex == at) g = g.record(0)
        return g
    }

    /** Players with their total points, highest first; equal totals keep seating order. */
    fun scoreboard(): List<Pair<String, Int>> =
        players.mapIndexed { i, name -> name to turns.filter { it.player == i }.sumOf { it.percent } }
            .sortedByDescending { it.second }

    companion object {
        /** Picks [count] clips at random and plays them in film order, so the scenes make sense. */
        fun start(names: List<String>, pool: List<Clip>, count: Int, shuffle: (List<Clip>) -> List<Clip> = { it.shuffled() }): Game {
            val players = names.mapIndexed { i, n -> n.trim().ifEmpty { "Player ${i + 1}" } }
            val picked = shuffle(pool).take(count).sortedWith(compareBy({ it.film }, { it.videoId }, { it.startMs }))
            return Game(players, picked)
        }
    }
}
