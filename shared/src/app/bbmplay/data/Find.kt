package app.bbmplay.data

/** Finding a song that is already here. A downloaded file is often named
 *  "Bagdhara_-_Proticchobi_(প্রতিচ্ছবি)": the underscores are word breaks, not
 *  letters, so typing "proticchobi" — or "প্রতিচ্ছবি", or half of either —
 *  must find it without the singer's name in front. Bangla and Banglish are
 *  read as the same words, and Banglish spelling wanders (Bhalobasha/Valobasa,
 *  Singh/Sing), so both sides are folded the way lyrics matching folds them. */
object Find {
    private fun fold(w: String) = (if (w.startsWith("o")) "a" + w.drop(1) else w)
        .replace("chchh", "cch").replace("chch", "cch").replace("chh", "ch").replace("sh", "s").replace("bh", "b").replace("ph", "f")
        .replace("gh", "g").replace("jh", "j").replace("kh", "k").replace("dh", "d").replace("th", "t")
        .replace("ee", "i").replace("oo", "u").replace("aa", "a").replace('v', 'b').replace('y', 'j')

    /** The words of a name, in Latin letters, split on anything that is not a
     *  letter or a digit: spaces, underscores, dashes, brackets, dots. */
    fun words(s: String): List<String> =
        Latin.of(s).lowercase().split(Regex("[^\\p{L}\\p{N}]+")).filter { it.isNotEmpty() }.map(::fold)

    /** Every word typed must be found — whole, or as part of a word, or across
     *  words run together ("bagdharaproticchobi") — in any of the fields. */
    fun matches(query: String, vararg fields: String?): Boolean {
        val asked = words(query)
        if (asked.isEmpty()) return true
        val here = fields.flatMap { words(it.orEmpty()) }
        if (here.isEmpty()) return false
        val joined = here.joinToString("")
        return asked.all { w -> here.any { w in it } || w in joined }
    }

    fun track(query: String, t: Track) = matches(query, t.title, t.artist, t.album?.name)
}
