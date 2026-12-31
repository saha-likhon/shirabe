package app.bbmplay.ui

import app.bbmplay.data.Track

/** Lyrics share card styles, as picked for the normal version. */
enum class ShareCardStyle(val label: String) {
    CobaltSheet("Cobalt Sheet"), VermilionSerif("Vermilion Serif"), MarigoldTicket("Marigold Ticket")
}

/** The card as shareable text in the picked style; the platform share sheet carries it. */
fun lyricsShareCard(t: Track, lines: List<String>, style: ShareCardStyle): String {
    val body = lines.filter { it.isNotBlank() }.take(8).joinToString("\n")
    return when (style) {
        ShareCardStyle.CobaltSheet -> "🎵 ${t.title} — ${t.artist}\n\n$body\n\n— via Shirabe"
        ShareCardStyle.VermilionSerif -> "❝$body❞\n\n${t.title} · ${t.artist}\nShirabe"
        ShareCardStyle.MarigoldTicket -> "✿ ${t.title} ✿\n${t.artist}\n\n$body\n\n🎧 Shirabe"
    }
}
