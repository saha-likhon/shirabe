package app.bbmplay.data

import kotlinx.serialization.Serializable

/** In which letters lyrics are shown. */
@Serializable enum class Letters { Own, Hinglish, Both }

/** Bangla in the letters people type in (Banglish): "ভালোবাসা" becomes "Bhalobasha". Punjabi and Hindi are read the same way, by the sound of the letters, on the device and without a network.
 *  Both of those scripts have the same order in Unicode, so that one table serves both. Urdu, and Punjabi in Arabic letters, is read by [Urdu]. */
object Latin {
    private val consonants = mapOf('क' to "k", 'ख' to "kh", 'ग' to "g", 'घ' to "gh", 'ङ' to "ng", 'च' to "ch", 'छ' to "chh", 'ज' to "j", 'झ' to "jh", 'ञ' to "ny", 'ट' to "t", 'ठ' to "th", 'ड' to "d", 'ढ' to "dh", 'ण' to "n", 'त' to "t", 'थ' to "th", 'द' to "d", 'ध' to "dh", 'न' to "n", '\u0929' to "n",
        'प' to "p", 'फ' to "ph", 'ब' to "b", 'भ' to "bh", 'म' to "m", 'य' to "y", 'र' to "r", '\u0931' to "r", 'ल' to "l", 'ळ' to "l", '\u0934' to "l", 'व' to "v", 'श' to "sh", 'ष' to "sh", 'स' to "s", 'ह' to "h", '\u0958' to "q", '\u0959' to "kh", '\u095A' to "gh", '\u095B' to "z", '\u095C' to "d", '\u095D' to "dh", '\u095E' to "f", '\u095F' to "y")
    /** A letter with a dot below it, written as two signs. */
    private val dotted = mapOf('क' to '\u0958', 'ख' to '\u0959', 'ग' to '\u095A', 'ज' to '\u095B', 'ड' to '\u095C', 'ढ' to '\u095D', 'फ' to '\u095E', 'य' to '\u095F', 'स' to 'श', 'ल' to 'ळ', 'न' to '\u0929', 'र' to '\u0931')
    private val signs = mapOf('ा' to "aa", 'ि' to "i", 'ी' to "ee", 'ु' to "u", 'ू' to "oo", 'ृ' to "ri", 'ॅ' to "e", 'ॆ' to "e", 'े' to "e", 'ै' to "ai", 'ॉ' to "o", 'ॊ' to "o", 'ो' to "o", 'ौ' to "au")
    private val vowels = mapOf('अ' to "a", 'आ' to "aa", 'इ' to "i", 'ई' to "ee", 'उ' to "u", 'ऊ' to "oo", 'ऋ' to "ri", 'ऍ' to "e", 'ऎ' to "e", 'ए' to "e", 'ऐ' to "ai", 'ऑ' to "o", 'ऒ' to "o", 'ओ' to "o", 'औ' to "au")
    /** Words that everyone writes in one certain way. */
    private val known = mapOf("ਇਹ" to "eh", "ਉਹ" to "oh", "ਇਹਨਾਂ" to "ehna", "ਉਹਨਾਂ" to "ohna", "ਇਸ਼ਕ" to "ishq", "ਕਿਉਂ" to "kyun", "ਗਿਆ" to "gaya", "ਕਿਆ" to "kya", "ਕੀ" to "ki", "ਇੱਕ" to "ikk", "ਇਕ" to "ik", "ਹਾਂ" to "haan", "ਕੱਲ੍ਹ" to "kal", "ਕੱਲ" to "kal",
        "यह" to "yeh", "वह" to "woh", "वो" to "woh", "में" to "mein", "इश्क" to "ishq", "इश्क़" to "ishq", "क्यूँ" to "kyun", "क्यूं" to "kyun", "मुहब्बत" to "mohabbat", "हाँ" to "haan", "हां" to "haan",
        "ਤੁਸੀਂ" to "tussi", "ਤੁਸੀ" to "tussi", "ਅਸੀਂ" to "assi", "ਅਸੀ" to "assi", "ਸੋਹਣਿਆ" to "sohneya", "ਹੋਇਆ" to "hoya", "ਚਾਹੁੰਦਾ" to "chahunda", "ਚਾਹੁੰਦੀ" to "chahundi", "ਪੰਜਾਬ" to "punjab", "ਪੰਜਾਬੀ" to "punjabi", "ਵਰਗਾ" to "warga", "ਵਰਗੀ" to "wargi", "ਵਰਗੇ" to "warge", "हम" to "hum", "हमें" to "humein", "हमको" to "humko", "हमने" to "humne", "ख़्वाब" to "khwab", "ख्वाब" to "khwab", "ख़्वाबों" to "khwabon", "ख्वाबों" to "khwabon", "आसमान" to "aasman", "आसमां" to "aasman", "आसमाँ" to "aasman", "जिंदगी" to "zindagi", "जिन्दगी" to "zindagi", "जिंदा" to "zinda", "वहाँ" to "wahan", "वहां" to "wahan", "वहीं" to "wahin", "वही" to "wahi", "इंतज़ार" to "intezaar", "इंतजार" to "intezaar", "इन्तज़ार" to "intezaar", "वफ़ा" to "wafa", "वफा" to "wafa", "बेवफ़ा" to "bewafa", "बेवफा" to "bewafa", "वक़्त" to "waqt", "वक्त" to "waqt", "आवाज़" to "awaaz", "आवाज" to "awaaz", "कुछ" to "kuch", "मेहरबान" to "meherbaan", "इबादत" to "ibaadat", "नजर" to "nazar", "जरा" to "zara", "जमीन" to "zameen", "जमाना" to "zamana", "जमाने" to "zamane", "मंजिल" to "manzil", "हजार" to "hazaar", "हजारों" to "hazaaron", "रोज" to "roz", "चीज" to "cheez", "गम" to "gham", "सफर" to "safar", "सिर्फ" to "sirf", "मैंने" to "maine", "आ" to "aa", "ਆ" to "aa", "ਰਿਹਾ" to "reha", "तूफान" to "toofan", "बाजार" to "bazaar", "गजल" to "ghazal", "जुल्फ" to "zulf", "जुल्फें" to "zulfein", "इजहार" to "izhaar", "फिजा" to "fiza", "खुदा" to "khuda", "दुआएँ" to "duaayein", "मुहब्बतें" to "mohabbatein").mapKeys { (k, _) -> plain(k) }

    private fun punjabi(c: Char) = c in '\u0A05'..'\u0A39' || c in '\u0A59'..'\u0A5E'
    private fun indic(s: String) = s.any { it in '\u0904'..'\u0939' || it in '\u0958'..'\u095F' || punjabi(it) }
    /** Arabic letters alone say little: Arabic and Persian stay as they are. Ask for the whole song, as one short line can lack the signs of Urdu. */
    fun reads(s: String) = bengali(s) || indic(s) || Urdu.letters(s) && Urdu.reads(sequenceOf(s))
    fun reads(l: Lyrics) = l.lines.any { bengali(it.text) || indic(it.text) } || l.lines.any { Urdu.letters(it.text) } && Urdu.reads(l.lines.asSequence().map { it.text })
    /** The name of the script in its own letters. */
    fun own(l: Lyrics) = if (l.lines.any { bengali(it.text) }) "বাংলা" else if (l.lines.any { x -> x.text.any(::punjabi) }) "ਪੰਜਾਬੀ" else if (l.lines.any { indic(it.text) }) "हिन्दी" else Urdu.own(l.lines.asSequence().map { it.text })
    private fun plain(s: String) = one(s).joinToString("") { it.c.toString() }

    /** One sign in the common table, and how far the text had come after it. */
    internal class Sign(val c: Char, val from: Int, var to: Int)
    private const val TWICE = '\u0001'; private const val NASAL = 'ं'; private const val STOP = '्'
    private fun one(s: String): List<Sign> { val l = ArrayList<Sign>(); s.forEachIndexed { i, x -> val c = when (x) { '\u0A71' -> TWICE; '\u0A70', '\u0A02', '\u0A01', 'ँ' -> NASAL; in '\u0A03'..'\u0A6F' -> x - 0x100; else -> x }
        if (c == '़') { val last = l.lastOrNull(); val d = last?.let { dotted[it.c] }; if (d != null) l[l.lastIndex] = Sign(d, last.from, i + 1) else last?.to = i + 1 } else l += Sign(c, i, i + 1) }; return l }
    private fun part(c: Char) = c in consonants || c in signs || c in vowels || c == TWICE || c == NASAL || c == STOP || c == 'ः' || c == '\u0A75'

    /** A sound: a consonant with its vowel, or a vowel alone. */
    private class Beat(val c: Char?, var v: String, val from: Int) { var to = from; var twice = false; var nasal = false; var bound = false; val open get() = v == SILENT; var gone = false }
    private const val SILENT = "·"

    /** The text in Latin letters, and for every place in [s] the place in the result: the light that runs through a line needs it. */
    fun trace(s: String): Pair<String, IntArray> { val l = one(s); val o = StringBuilder(); val at = IntArray(s.length + 1); var i = 0; val urdu = if (Urdu.letters(s)) Urdu.pieces(s) else emptyList(); var u = 0
        fun mark(from: Int, to: Int, start: Int) { for (k in from + 1..to) at[k] = start + (o.length - start) * (k - from) / (to - from) }
        while (i < l.size) { val c = l[i].c
            if (c in '\u0980'..'\u09FF') { var j = i; while (j < l.size && (l[j].c in '\u0980'..'\u09FF' || l[j].c == '\u200C' || l[j].c == '\u200D')) j++
                val b = o.length; o.append(banglish(s.substring(l[i].from, l[j - 1].to))); mark(l[i].from, l[j - 1].to, b); i = j; continue }
            if (u < urdu.size && l[i].from >= urdu[u].from) { val x = urdu[u++]; val b = o.length; o.append(x.text); mark(x.from, x.to, b); while (i < l.size && l[i].from < x.to) i++; continue }
            if (!part(c)) { val b = o.length; when (c) { '।', '॥' -> o.append('.'); in '०'..'९' -> o.append('0' + (c - '०')); in '۰'..'۹' -> o.append('0' + (c - '۰')); in '٠'..'٩' -> o.append('0' + (c - '٠')); '۔' -> o.append('.'); '،' -> o.append(','); '؟' -> o.append('?'); '؛' -> o.append(';'); '٪' -> o.append('%'); in '\u064B'..'\u065F', 'ـ', in '\u200E'..'\u200F', in '\u202A'..'\u202E', in '\u2066'..'\u2069' -> {}; 'ॐ' -> o.append("Om"); '\u200C', '\u200D' -> {}; else -> o.append(if (c == s[l[i].from]) c else s[l[i].from]) }; mark(l[i].from, l[i].to, b); i++; continue }
            var j = i; while (j < l.size && (part(l[j].c) || (l[j].c == '\u200C' || l[j].c == '\u200D') && j + 1 < l.size && part(l[j + 1].c))) j++
            // A line can contain both scripts. Apply nasal and vowel rules to each word separately.
            val word = l.subList(i, j)
            val gurmukhi = word.any { punjabi(s[it.from]) }
            val b = o.length; val w = known[word.joinToString("") { it.c.toString() }]
            if (w != null) { o.append(w); mark(word.first().from, word.last().to, b) } else for (x in beats(word, gurmukhi)) { val y = o.length; o.append(x.second); mark(x.first.from, x.first.to, y) }
            i = j }
        for (k in 1..s.length) if (at[k] < at[k - 1]) at[k] = at[k - 1]
        for (k in o.indices) if (o[k].isLetter()) { o[k] = o[k].uppercaseChar(); break }
        return o.toString() to at }

    /** A word given in the signs of Hindi, sound by sound, for [Urdu]. */
    internal class Sound(val from: Int, val to: Int, val text: String)
    internal fun sound(word: List<Sign>) = beats(word, false).map { Sound(it.first.from, it.first.to, it.second) }

    private fun beats(word: List<Sign>, gurmukhi: Boolean): List<Pair<Beat, String>> { val l = ArrayList<Beat>(); var twice = false
        for (s in word) { val last = l.lastOrNull(); when (val c = s.c) {
            in consonants -> l += Beat(c, SILENT, s.from).also { it.twice = twice; twice = false }
            in vowels -> l += Beat(null, vowels.getValue(c), s.from)
            in signs -> if (last != null) last.v = signs.getValue(c) else l += Beat(null, signs.getValue(c), s.from)
            STOP -> last?.let { it.v = ""; it.bound = true }; NASAL -> last?.nasal = true; TWICE -> twice = true; 'ः' -> {}; else -> {} }
            l.lastOrNull()?.to = s.to }
        // The short "a" that is written nowhere: silent at the end, and between two sounds that lean on each other.
        val e = l.lastIndex; for (i in e downTo 0) { val x = l[i]; if (!x.open) continue; val n = l.getOrNull(i + 1); val p = l.getOrNull(i - 1)
            if (i == e) x.gone = !x.nasal && i > 0 && !(p!!.bound && x.c != null && x.c in "रयव")
            else if (n!!.c != null && !x.nasal && !n.twice && !n.bound && i > 0 && !(n.open && n.gone) && !(p!!.nasal && x.c != 'म') && !p.bound && !(p.open && p.gone)) { x.gone = true; x.twice = false } }
        // "kahna" is said and written "kehna".
        for (i in 1..e) { val x = l[i]; val p = l[i - 1]; if (x.c == 'ह' && p.open && !p.gone && !p.nasal && p.c != null && (x.v == "i" || x.open)) { p.v = "e"; if (x.v == "i") x.v = "" } }
        var first = true; return l.mapIndexed { i, x -> val n = l.getOrNull(i + 1); val p = l.getOrNull(i - 1); val o = StringBuilder()
            if (x.c != null) { val c = if (x.c == 'व' && (x.v == "aa")) "w" else if (x.c == 'ञ' && p?.bound == true && p.c == 'ज') "y" else if (x.c == 'ह' && p?.bound == true && p.c == '\u095C') "h" else consonants.getValue(x.c); if (x.twice && c.length == 1) o.append(c); o.append(if (x.c == 'ज' && x.bound && n?.c == 'ञ') "g" else c) }
            var v = if (x.gone) "" else if (x.open) "a" else x.v
            val shut = n?.c != null && i + 1 == e && (n.gone || n.v == ""); val long = first && n != null || shut
            // "Yaadein", as it is written nearly always.
            if (x.nasal && n == null && v == "e" && !gurmukhi) v = "ei"
            // "Pyaar", not "piaar".
            if (x.c != null && v == "i" && i == 0 && n?.c == null && n?.v == "aa" && l.getOrNull(i + 2)?.c != null) v = "y"
            else if (v == "aa" && !long && !(first && x.nasal)) v = "a" else if (v == "ee" && (!long || n?.c == null && n != null)) v = "i" else if (v == "oo" && (!long && !(x.nasal && !gurmukhi) || n?.c == null && n != null || x.nasal && gurmukhi && n == null)) v = "u"
            if (x.c == null && p != null && (v.startsWith("a") && (p.v == "i" || p.v == "ee") || v == "e" && (p.open || p.v in listOf("i", "ee", "aa", "o"))) && !(p.v == "i" && i == 1 && p.c != null && n?.c != null && x.v == "aa")) o.append('y')
            o.append(v); if (v.isNotEmpty() && v != "y") first = false
            if (x.nasal && !(gurmukhi && n == null && x.v == "oo")) o.append(if (n?.c != null && consonants.getValue(n.c)[0] in "pbm") "m" else "n")
            x to o.toString() } }

    // ---- Bangla (Bengali, U+0980–U+09FF) to Banglish ----
    private fun bengali(s: String) = s.any { it in '\u0980'..'\u09FF' }

    /** Common words as people actually type them. */
    private val banglaKnown = mapOf(
        "আমি" to "ami", "তুমি" to "tumi", "আমরা" to "amra", "তোমরা" to "tomra", "তারা" to "tara", "সে" to "she",
        "ভালো" to "bhalo", "ভালোবাসা" to "bhalobasha", "ভালোবাসি" to "bhalobashi", "ভালোবাসে" to "bhalobashe",
        "গান" to "gan", "মন" to "mon", "প্রেম" to "prem", "জীবন" to "jibon", "হৃদয়" to "hridoy", "চোখ" to "chokh",
        "আকাশ" to "akash", "বাতাস" to "batash", "নদী" to "nodi", "ফুল" to "ful", "রাত" to "rat", "দিন" to "din",
        "আজ" to "aj", "কাল" to "kal", "এখন" to "ekhon", "কখন" to "kokhon", "কেন" to "keno", "কি" to "ki", "কী" to "ki",
        "না" to "na", "হ্যাঁ" to "hya", "আছে" to "achhe", "নেই" to "nei", "হয়" to "hoy", "হবে" to "hobe", "ছিল" to "chhilo",
        "আমার" to "amar", "তোমার" to "tomar", "তার" to "tar", "এই" to "ei", "ওই" to "oi", "সেই" to "shei", "কোন" to "kon",
        "সব" to "shob", "অনেক" to "onek", "খুব" to "khub", "আর" to "ar", "এবং" to "ebong", "কিন্তু" to "kintu",
        "যদি" to "jodi", "তবে" to "tobe", "যেন" to "jeno", "মতো" to "moto", "করে" to "kore", "করা" to "kora",
        "করি" to "kori", "করো" to "koro", "যাই" to "jai", "যাও" to "jao", "যায়" to "jay", "আসে" to "ashe", "এসো" to "esho",
        "বলো" to "bolo", "বলে" to "bole", "শোনো" to "shono", "দেখো" to "dekho", "জানি" to "jani", "জানো" to "jano",
        "চাই" to "chai", "পাই" to "pai", "দাও" to "dao", "নাও" to "nao", "বাংলা" to "bangla", "বাংলাদেশ" to "bangladesh",
        "ঢাকা" to "dhaka", "সোনা" to "shona", "সোনার" to "shonar", "রূপা" to "rupa", "চাঁদ" to "chand", "সূর্য" to "shurjo",
        "পৃথিবী" to "prithibi", "মানুষ" to "manush", "বন্ধু" to "bondhu", "মা" to "ma", "বাবা" to "baba", "ভাই" to "bhai",
        "বোন" to "bon", "ছেলে" to "chhele", "মেয়ে" to "meye", "কষ্ট" to "koshto", "সুখ" to "shukh", "দুঃখ" to "dukkho",
        "স্বপ্ন" to "shopno", "আশা" to "asha", "ভাষা" to "bhasha", "কথা" to "kotha", "গল্প" to "golpo", "কবিতা" to "kobita",
        "শহর" to "shohor", "গ্রাম" to "gram", "পথ" to "poth", "দূর" to "dur", "কাছে" to "kachhe", "ভিতর" to "bhitor",
        "বাইরে" to "baire", "উপরে" to "upore", "নিচে" to "niche", "সামনে" to "shamne", "পিছনে" to "pichhone",
        "কেমন" to "kemon", "এমন" to "emon", "যেমন" to "jemon", "তেমন" to "temon", "যখন" to "jokhon", "তখন" to "tokhon",
        "সত্য" to "shotto", "মিথ্যা" to "mittha", "অন্ধকার" to "ondhokar", "আলো" to "alo", "ছায়া" to "chhaya",
        "মায়া" to "maya", "হাওয়া" to "hawa", "বৃষ্টি" to "brishti", "মেঘ" to "megh", "রোদ" to "rod", "শীত" to "shit",
        "গরম" to "gorom", "বসন্ত" to "boshonto", "শ্রাবণ" to "shrabon", "ফাগুন" to "fagun", "বৈশাখ" to "boishakh",
        "র‍্যাপ" to "rap", "র‍্যাব" to "rab")

    private val bnVowels = mapOf("অ" to "o", "আ" to "a", "ই" to "i", "ঈ" to "i", "উ" to "u", "ঊ" to "u", "ঋ" to "ri",
        "এ" to "e", "ঐ" to "oi", "ও" to "o", "ঔ" to "ou")
    private val bnSigns = mapOf("া" to "a", "ি" to "i", "ী" to "i", "ু" to "u", "ূ" to "u", "ৃ" to "ri",
        "ে" to "e", "ৈ" to "oi", "ো" to "o", "ৌ" to "ou")
    private val bnCons = mapOf("ক" to "k", "খ" to "kh", "গ" to "g", "ঘ" to "gh", "ঙ" to "ng", "চ" to "ch", "ছ" to "chh",
        "জ" to "j", "ঝ" to "jh", "ঞ" to "n", "ট" to "t", "ঠ" to "th", "ড" to "d", "ঢ" to "dh", "ণ" to "n",
        "ত" to "t", "থ" to "th", "দ" to "d", "ধ" to "dh", "ন" to "n", "প" to "p", "ফ" to "f", "ব" to "b",
        "ভ" to "bh", "ম" to "m", "য" to "j", "র" to "r", "ল" to "l", "শ" to "sh", "ষ" to "sh", "স" to "sh",
        "হ" to "h", "ড়" to "r", "ঢ়" to "rh", "য়" to "y", "ৎ" to "t")

    /** One Bengali word in Banglish: কার-চিহ্ন, যুক্তাক্ষর (ক্ষ, জ্ঞ, রেফ, য/র/ব-ফলা) and the unwritten inherent "o" are handled by sound. */
    private fun banglish(word: String): String {
        banglaKnown[word]?.let { return it }
        // Split into units, joining nukta forms (ড়, ঢ়, য়) and dropping joiners.
        val units = ArrayList<String>(); var k = 0
        while (k < word.length) { val c = word[k]
            when {
                c == '\u200C' || c == '\u200D' -> k++
                c == '\u09DC' -> { units += "ড়"; k++ }
                c == '\u09DD' -> { units += "ঢ়"; k++ }
                c == '\u09DF' -> { units += "য়"; k++ }
                k + 1 < word.length && word[k + 1] == '\u09BC' && c.toString() in setOf("ড", "ঢ", "য") -> { units += word.substring(k, k + 2); k += 2 }
                else -> { units += c.toString(); k++ } } }
        val out = StringBuilder(); var i = 0; var syllables = 0; var doubleNext = false
        fun clusterSound(cluster: List<String>, first: Boolean): String {
            when (cluster) {
                listOf("ক", "ষ") -> return if (first) "kh" else "kkh"   // ক্ষমা khoma, শিক্ষা shikkha
                listOf("জ", "ঞ") -> return "gg"                          // জ্ঞান ggan, বিজ্ঞান biggan
                listOf("ত", "ম") -> return "tt"                          // আত্মা atta
                listOf("দ", "ম") -> return "dd"                          // পদ্ম poddo
                listOf("হ", "ন") -> return "nh"                          // চিহ্ন chinho
                listOf("হ", "ম") -> return "mh"                          // ব্রাহ্মণ bramhon
                listOf("র", "য"), listOf("র", "জ") -> return "rj"        // সূর্য shurjo, অর্জন orjon
            }
            val b = StringBuilder()
            cluster.forEachIndexed { idx, c ->
                val prev = cluster.getOrNull(idx - 1)
                when {
                    idx == 0 -> b.append(bnCons.getValue(c))
                    c == "য" && prev in setOf("ত", "দ") -> b.append(bnCons.getValue(prev!!)) // সত্য shotto, বিদ্যা bidda
                    c == "য" && prev == "র" -> b.append("j")
                    c == "য" -> b.append("y")                                                  // ব্যা bya, ধ্যান dhyan
                    c == "ব" && prev in setOf("স", "শ", "ষ") -> if (!first) b.append(bnCons.getValue(prev!!)) // স্বপ্ন shopno, বিশ্ব bishsho
                    c == "স" && idx < cluster.lastIndex -> b.append("s")
                    else -> b.append(bnCons.getValue(c)) } }
            // A স that opens a cluster is said "s", not "sh": স্ত্রী stri, স্কুল skul.
            if (cluster.size > 1 && cluster[0] == "স") return "s" + b.substring(2)
            return b.toString() }
        while (i < units.size) { val u = units[i]
            when {
                u in bnVowels -> { out.append(bnVowels.getValue(u)); syllables++; i++ }
                u in bnCons -> {
                    val cluster = ArrayList<String>(); cluster += u; i++
                    var dead = false
                    while (i + 1 < units.size && units[i] == "্" && units[i + 1] in bnCons) { cluster += units[i + 1]; i += 2 }
                    if (i < units.size && units[i] == "্") { dead = true; i++ }
                    var sign: String? = null; val marks = ArrayList<String>()
                    while (i < units.size && (units[i] in bnSigns || units[i] in setOf("ং", "ঃ", "ঁ"))) {
                        if (units[i] in bnSigns) sign = bnSigns.getValue(units[i]) else marks += units[i]; i++ }
                    val last = i >= units.size
                    val vowel = when {
                        dead -> ""
                        sign != null -> sign
                        cluster == listOf("য়") && last && syllables > 0 -> ""      // হয় hoy, যায় jay
                        last && syllables > 0 && cluster.size == 1 -> ""           // মন mon, আমার amar
                        else -> "o" }                                              // কেমন kemon, কষ্ট koshto, গল্প golpo
                    var sound = clusterSound(cluster, syllables == 0)
                    if (doubleNext && sound.isNotEmpty()) { sound = sound[0] + sound; doubleNext = false }
                    out.append(sound).append(vowel); syllables++
                    for (m in marks) when (m) { "ং" -> out.append("ng"); "ঁ" -> out.append("n"); "ঃ" -> if (i < units.size) doubleNext = true else out.append("h") } }
                u in bnSigns -> { out.append(bnSigns.getValue(u)); i++ }
                u == "ং" -> { out.append("ng"); i++ }
                u == "ঁ" -> { out.append("n"); i++ }
                u == "ঃ" -> { if (i + 1 < units.size) doubleNext = true else out.append("h"); i++ }
                u == "্" -> i++
                u.length == 1 && u[0] in '০'..'৯' -> { out.append('0' + (u[0] - '০')); i++ }
                u == "।" || u == "॥" -> { out.append('.'); i++ }
                else -> { out.append(u); i++ } } }
        return out.toString() }

    fun of(s: String) = trace(s).first
    /** The same lyrics in Latin letters; every word keeps its time. */
    fun of(l: Lyrics) = if (reads(l)) l.copy(lines = l.lines.map(::of)) else l
    fun of(l: Line): Line { if (!bengali(l.text) && !indic(l.text) && !Urdu.letters(l.text)) return l; if (l.words.isEmpty()) return l.copy(text = of(l.text)); val (t, at) = trace(l.words.joinToString("") { it.text }); var n = 0; return l.copy(text = t.trim(), words = l.words.map { w -> val a = at[n]; n += w.text.length; w.copy(text = t.substring(a, at[n])) }) }
}
