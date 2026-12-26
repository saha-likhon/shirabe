package app.bbmplay

import androidx.compose.ui.graphics.*
import app.bbmplay.ui.*
import app.bbmplay.ui.Paint
import org.junit.Assert.*
import org.junit.Test

/** Names of songs, albums and singers can be read with every theme, every accent and any cover. */
class ReadTest {
    private fun each(f: (String, Paint) -> Unit) { val hues = (0 until 360 step 15).flatMap { h -> listOf(0.0f, 0.4f, 0.7f, 1f).flatMap { s -> listOf(0.15f, 0.35f, 0.5f, 0.65f, 0.9f).map { l -> Color.hsl(h.toFloat(), s, l) } } }
        for ((i, c) in hues.withIndex()) for (second in listOf(hues[(i * 7 + 31) % hues.size], hues[(i * 13 + 5) % hues.size])) for ((n, d, b, tv) in listOf(L("light", false, false, false), L("dark", true, false, false), L("black", true, true, false), L("tv", true, false, true)))
            f("$n ${Integer.toHexString(c.toArgb())}", paintOf(d, b, tv, c, second, lerp(c, Color.Black, 0.8f), c)) }
    private data class L(val n: String, val d: Boolean, val b: Boolean, val tv: Boolean)
    @Test fun namesOnEveryPage() { var least = 99f; each { n, p -> for (g in grounds(p.dark, p.pure, p.ground, p.high, p.text, p.glow, p.second) + p.panel) { for ((w, c, m) in listOf(Triple("title", p.text, 4.5f), Triple("singer", p.name, 4.5f), Triple("album", p.soft, 4.4f), Triple("accent", p.accent, 4.4f), Triple("faint", p.faint, 3f))) { val k = contrast(c, g); if (w == "album" || w == "singer") least = minOf(least, k); assertTrue("$n: $w has $k", k >= m) } } }; println("least contrast of a name: $least") }
    @Test fun namesOnPlates() { var least = 99f; each { n, p -> for (q in listOf(p, staged(p))) { val (a, b) = plate(q); for (g in listOf(a, b)) { val k = contrast(q.text, g); least = minOf(least, k); assertTrue("$n: plate has $k", k >= 4.5f) } } }; println("least contrast on a plate: $least") }
    @Test fun whiteWordsOnThePlayer() { each { n, p -> for (c in listOf(p.glow, p.second)) { val g = lerp(calm(c), Color.Black, 0.16f); for (a in listOf(1f, 0.90f)) { val k = contrast(lerp(g, Color.White, a), g); assertTrue("$n: player has $k", k >= 4.4f) } } } }
}
