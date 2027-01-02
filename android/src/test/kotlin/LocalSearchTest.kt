package app.bbmplay

import app.bbmplay.data.Find
import org.junit.Assert.*
import org.junit.Test

/** A downloaded song named with underscores must be found by any of its words. */
class LocalSearchTest {
    private val title = "Bagdhara_-_Proticchobi_(প্রতিচ্ছবি)"

    @Test fun wordAfterUnderscoreMatches() {
        assertTrue(Find.matches("proticchobi", title))
        assertTrue(Find.matches("bagdhara", title))
        assertTrue(Find.matches("protic", title))
    }

    @Test fun banglaQueryMatchesBanglishTitle() {
        assertTrue(Find.matches("প্রতিচ্ছবি", title))
        assertTrue(Find.matches("proticchobi", "প্রতিচ্ছবি"))
    }

    @Test fun everyTypedWordMustBeThere() {
        assertTrue(Find.matches("bagdhara proticchobi", title))
        assertFalse(Find.matches("bagdhara onnogaan", title))
        assertFalse(Find.matches("xyzqq", title))
    }

    @Test fun spellingVariantsMatch() {
        assertTrue(Find.matches("valobasa", "Bhalobasha"))
        assertTrue(Find.matches("ভালোবাসা", "Bhalobasha"))
    }
}
