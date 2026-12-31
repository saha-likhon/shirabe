package app.bbmplay

import app.bbmplay.data.*
import org.junit.Assert.*
import org.junit.Test

/** Import matching: romaji and topic-channel names must not lose a song. */
class ImportMatchTest {
    private fun track(title: String, artist: String, seconds: Int) =
        Track("x", title, listOf(Ref(artist)), seconds = seconds)

    @Test fun exactTitleSurvivesADifferentSingerName() {
        // ONE OK ROCK on a topic channel, right length: used to score 0.
        val p = YtMusic.matchScore("Kanzen kankaku Dreamer", "ONE OK ROCK", 260, track("Kanzen kankaku Dreamer", "ONE OK ROCK - Topic", 261))
        assertTrue("$p", p >= 3.2)
    }

    @Test fun romajiSpellingWanderStillMatches() {
        val p = YtMusic.matchScore("Mr. gendai Speaker", "ONE OK ROCK", 200, track("Mr. Gendai Speaker", "ONE OK ROCK", 200))
        assertTrue("$p", p >= 5.0)
        val q = YtMusic.matchScore("Sekenshirazu no uchuhikoushi", "ONE OK ROCK", 210, track("Seken Shirazu no Uchu Hikoushi", "ONE OK ROCK", 212))
        assertTrue("$q", q >= 3.2)
    }

    @Test fun aDifferentSongDoesNotMatch() {
        val p = YtMusic.matchScore("Answer is near", "ONE OK ROCK", 180, track("Completely Other Song", "Someone Else", 95))
        assertTrue("$p", p < 3.2)
    }
}
