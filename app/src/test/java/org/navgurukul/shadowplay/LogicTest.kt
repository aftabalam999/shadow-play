package org.navgurukul.shadowplay

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.io.File

class LogicTest {
    @Test fun perfectShadowScoresHundred() {
        val s = Scoring.score("You're lucky your blood's still flowing.", "you're lucky your blood's still flowing")
        assertEquals(100, s.percent)
    }

    @Test fun missedWordsLowerTheScoreAndAreMarked() {
        val s = Scoring.score("This blade has a dark past.", "this blade has dark")
        assertEquals(67, s.percent)
        assertEquals(listOf(true, true, true, false, true, false), s.words.map { it.second })
        assertEquals("past.", s.words.last().first)
    }

    @Test fun wordsOutOfOrderDoNotAllCount() {
        assertEquals(50, Scoring.score("thank you", "you thank").percent)
    }

    @Test fun silenceScoresZero() {
        assertEquals(0, Scoring.score("Thank you.", "").percent)
    }

    @Test fun starsBecomeAScore() {
        assertEquals(20, Scoring.fromStars(1))
        assertEquals(100, Scoring.fromStars(5))
    }

    @Test fun csvKeepsCommasInsideQuotes() {
        val clips = ClipCsv.parse("id,video_id,start_ms,end_ms,text,film\n3,abcdefghijk,100,900,\"You, me\",Sintel\nbad,row\n")
        assertEquals(1, clips.size)
        assertEquals("You, me", clips[0].text)
        assertEquals(clips, ClipCsv.parse(ClipCsv.toLine(clips[0]), hasHeader = false))
    }

    @Test fun bundledClipsAllParse() {
        val file = listOf("src/main/assets/clips.csv", "app/src/main/assets/clips.csv").map(::File).first { it.exists() }
        val text = file.readText()
        val clips = ClipCsv.parse(text)
        assertEquals(text.lines().count { it.isNotBlank() } - 1, clips.size)
        assertEquals(clips.size, clips.map { it.id }.toSet().size)
        // Every scene is long enough for 2 to 3 sentences and short enough to remember.
        clips.forEach { assertEquals("${it.id} length", true, it.endMs - it.startMs in 7_000..16_000) }
        assertEquals(true, clips.map { it.film }.toSet().size >= 10)
    }

    @Test fun sheetColumnsAreFoundByNameAndTakeLinksAndSeconds() {
        val sheet = "film,text,id,youtube_link,start_sec,end_sec,notes\r\n" +
            "Sintel,\"Thank\nyou.\",5,https://youtu.be/eRsGyueVLvQ,124.95,126.6,hello\r\n"
        assertEquals(listOf(Clip("5", "eRsGyueVLvQ", 124950, 126600, "Thank you.", "Sintel")), ClipCsv.parse(sheet))
    }

    @Test fun badSheetRowsAndRepeatedIdsAreSkipped() {
        val sheet = """
            id,video_id,start_sec,end_sec,text,film
            1,eRsGyueVLvQ,10,14,Good row,Sintel
            1,eRsGyueVLvQ,20,24,Same id again,Sintel
            2,eRsGyueVLvQ,1:47,1:50,Time typed as a clock,Sintel
            3,not a link,10,14,No video,Sintel
            4,eRsGyueVLvQ,30,25,Ends before it starts,Sintel
            ,eRsGyueVLvQ,10,14,No id,Sintel
        """.trimIndent()
        assertEquals(listOf("Good row"), ClipCsv.parse(sheet).map { it.text })
    }

    @Test fun offersOnlyNewerVersions() {
        assertEquals(12, UpdateCheck.newer("12\n", installed = 11))
        assertNull(UpdateCheck.newer("11", installed = 11))
        assertNull(UpdateCheck.newer("10", installed = 11))
        assertNull("a web page, not a number", UpdateCheck.newer("<!DOCTYPE html>", installed = 1))
        assertNull("no internet", UpdateCheck.newer(null, installed = 1))
    }

    @Test fun readsYouTubeLinksAndTimes() {
        assertEquals("eRsGyueVLvQ", YouTubeLink.videoId("https://www.youtube.com/watch?v=eRsGyueVLvQ&t=10s"))
        assertEquals("eRsGyueVLvQ", YouTubeLink.videoId("https://youtu.be/eRsGyueVLvQ?si=abc"))
        assertEquals("eRsGyueVLvQ", YouTubeLink.videoId("eRsGyueVLvQ"))
        assertNull(YouTubeLink.videoId("https://example.com/video"))
        assertEquals(75_000L, YouTubeLink.timeMs("1:15"))
        assertEquals(12_500L, YouTubeLink.timeMs("12.5"))
        assertNull(YouTubeLink.timeMs("soon"))
    }
}

class GameTest {
    private fun clip(n: Int) = Clip("$n", "abcdefghijk", n * 1000L, n * 1000L + 500, "line $n", "Film")

    @Test fun everyPlayerShadowsEveryClipInTurn() {
        var g = Game.start(listOf("Asha", " "), listOf(clip(1), clip(2)), 2) { it }
        assertEquals(listOf("Asha", "Player 2"), g.players)
        assertEquals("Asha", g.player); assertEquals(0, g.clipIndex)
        g = g.record(80)
        assertEquals("Player 2", g.player); assertEquals(0, g.clipIndex)
        g = g.record(100)
        assertEquals("Asha", g.player); assertEquals(1, g.clipIndex)
        g = g.record(50).record(20)
        assertEquals(true, g.finished)
        assertEquals(listOf("Asha" to 130, "Player 2" to 120), g.scoreboard())
    }

    @Test fun choosingTitlesNarrowsTheScenes() {
        val clips = listOf(clip(1).copy(film = "Shrek"), clip(2).copy(film = "Sherlock"), clip(3).copy(film = "shrek 2"), clip(4).copy(film = "Shrek"))
        assertEquals(listOf("Sherlock" to 1, "Shrek" to 2, "shrek 2" to 1), Titles.counts(clips))
        assertEquals(listOf("1", "4"), Titles.pick(clips, setOf("Shrek")).map { it.id })
        assertEquals(clips, Titles.pick(clips, emptySet()))
        assertEquals("a title that was removed plays everything", clips, Titles.pick(clips, setOf("Gone")))
    }

    @Test fun pickedClipsPlayInFilmOrder() {
        val g = Game.start(listOf("A", "B"), listOf(clip(5), clip(2), clip(9)), 2) { it }
        assertEquals(listOf("2", "5"), g.clips.map { it.id })
    }

    @Test fun scriptKeepsOnlyTheWordsOfTheScene() {
        val typed = """{"events":[{"tStartMs":1000,"segs":[{"utf8":"Before."}]},
            {"tStartMs":5000,"segs":[{"utf8":"Hello\nthere."}]},{"tStartMs":7000,"segs":[{"utf8":"[Music]"}]},
            {"tStartMs":8000,"segs":[{"utf8":"How are you?"}]},{"tStartMs":12000,"segs":[{"utf8":"After."}]}]}"""
        assertEquals("Hello there. How are you?", Script.between(typed, 5000, 12000))
        val auto = """{"events":[{"tStartMs":4000,"segs":[{"utf8":"so"},{"utf8":" well","tOffsetMs":1200},{"utf8":" done","tOffsetMs":1600}]},
            {"tStartMs":5700,"aAppend":1,"segs":[{"utf8":"\n"}]},{"tStartMs":6000,"segs":[{"utf8":"my"},{"utf8":" friend","tOffsetMs":500},{"utf8":" bye","tOffsetMs":3000}]}]}"""
        assertEquals("well done my friend", Script.between(auto, 5000, 9000))
        assertEquals("", Script.between("{}", 0, 9000))
    }

    @Test fun scriptPrefersTypedEnglishSubtitles() {
        val answer = """{"captions":{"playerCaptionsTracklistRenderer":{"captionTracks":[
            {"baseUrl":"https://y/t?lang=pt","languageCode":"pt"},
            {"baseUrl":"https://y/t?lang=en&kind=asr&fmt=srv3","languageCode":"en","kind":"asr"},
            {"baseUrl":"https://y/t?lang=en-GB","languageCode":"en-GB"}]}}}"""
        assertEquals("https://y/t?lang=en-GB&fmt=json3", Script.trackUrl(answer))
        assertEquals("https://y/t?lang=en&kind=asr&fmt=json3", Script.trackUrl(answer.replace("en-GB", "fr")))
        assertEquals(null, Script.trackUrl("{}"))
    }
}
