package app.bbmplay

import app.bbmplay.data.*
import org.junit.Assert.*
import org.junit.Test

/** Punjabi and Hindi words as people write them in Latin letters. */
class LatinTest {
    private fun all(vararg l: Pair<String, String>) { val bad = l.filter { Latin.of(it.first).lowercase() != it.second }.map { "${it.first}: ${Latin.of(it.first)}, not ${it.second}" }; assertTrue(bad.joinToString("\n"), bad.isEmpty()) }
    @Test fun punjabi() = all("ਤੇਰੇ" to "tere", "ਨਾਲੋਂ" to "naalon", "ਝੱਲੀਏ" to "jhalliye", "ਹਸੀਨ" to "haseen", "ਕੋਈ" to "koi", "ਨਾ" to "na", "ਤਾਰੇ" to "taare", "ਲੱਗਦੀ" to "lagdi", "ਸੱਜਣਾ" to "sajna", "ਰੱਬਾ" to "rabba", "ਚੰਨ" to "chann", "ਅੰਬਰ" to "ambar", "ਜ਼ਮੀਨ" to "zameen", "ਮੈਂ" to "main", "ਜਦੋਂ" to "jadon", "ਮੋਢੇ" to "modhe", "ਉੱਤੇ" to "utte", "ਸਿਰ" to "sir", "ਰੱਖਿਆ" to "rakhiya", "ਇਹ" to "eh", "ਤੋਂ" to "ton", "ਸੱਚੀ" to "sachi", "ਵੀ" to "vi",
        "ਕਰਦੇ" to "karde", "ਕੁੜੀਆਂ" to "kudiyan", "ਵਾਲੀਆਂ" to "waaliyan", "ਪਿਆਰ" to "pyaar", "ਸੋਹਣੀ" to "sohni", "ਤੂੰ" to "tu", "ਸਾਨੂੰ" to "saanu", "ਰਹਿੰਦਾ" to "rehnda", "ਗੱਲ" to "gall", "ਅੱਖੀਆਂ" to "akhiyan", "ਯਾਰ" to "yaar", "ਮੁੰਡਾ" to "munda", "ਜਵਾਨੀ" to "jawani", "ਚਮਕਦਾ" to "chamakda", "ਦਿਲ" to "dil", "ਨਹੀਂ" to "nahin", "ਪ੍ਰੀਤ" to "preet")
    @Test fun hindi() = all("तेरे" to "tere", "ज़िंदगी" to "zindagi", "प्यार" to "pyaar", "मैं" to "main", "में" to "mein", "नहीं" to "nahin", "क्यों" to "kyon", "और" to "aur", "हूँ" to "hoon", "आँखों" to "aankhon", "लिए" to "liye", "आए" to "aaye", "हुआ" to "hua", "बड़ा" to "bada", "पहला" to "pehla", "कहना" to "kehna", "दर्द" to "dard", "मुझे" to "mujhe", "दीवाना" to "deewana", "गई" to "gai", "ज्ञान" to "gyaan", "करना" to "karna", "मोहब्बत" to "mohabbat")
    @Test fun aLineKeepsItsTimes() { val l = Line(0, 4000, "ਤਾਰੇ, ਚੰਨ ok", listOf(Word(0, 500, "ਤਾ"), Word(500, 1000, "ਰੇ, "), Word(1000, 2000, "ਚੰਨ "), Word(2000, 4000, "ok"))); val r = Latin.of(l); assertEquals("Taare, chann ok", r.text); assertEquals(r.text, r.words.joinToString("") { it.text }); assertEquals(listOf(0L, 500L, 1000L, 2000L), r.words.map { it.start }); assertEquals("chann ", r.words[2].text) }
    @Test fun otherWordsStayAsTheyAre() { val l = Lyrics(listOf(Line(0, 1, "Hello, wörld! 5")), true, false, "x"); assertFalse(Latin.reads(l)); assertEquals(l, Latin.of(l)) }
}
