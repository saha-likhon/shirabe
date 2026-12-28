package app.bbmplay

import app.bbmplay.ui.playerCredits
import app.bbmplay.data.*
import org.junit.Assert.assertEquals
import org.junit.Test

class CreditReadTest {
    @Test fun radioFiltersCombineAndEscapeInput() {
        val q = Radio.filterQuery("A&B", "pop", "Hindi", "in", true, 1, true)
        assertEquals("order=clicktrend&reverse=true&limit=100&name=A%26B&tag=pop&language=hindi&countrycode=IN&codec=FLAC", q)
        assertEquals("order=name&reverse=false&limit=100", Radio.filterQuery("", "", "", "", false, 3, false))
    }
    @Test fun separateFilmWithoutChangingMetadata() {
        val t = Track("id", "Mera Yaar (From \"Lekh\")")
        assertEquals("Mera Yaar" to "Lekh", playerCredits(t))
        assertEquals("Mera Yaar (From \"Lekh\")", t.title)
        assertEquals("Song (Live)" to "Film", playerCredits(t.copy(title = "Song (Live)", album = Ref("Film (Original Motion Picture Soundtrack)"))))
        assertEquals("Song" to "City", playerCredits(t.copy(title = "Song", album = Ref("Song (From “City”)"))))
        assertEquals("Song (Live)" to null, playerCredits(t.copy(title = "Song (Live)")))
    }
}
