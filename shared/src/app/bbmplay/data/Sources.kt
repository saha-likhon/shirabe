package app.bbmplay.data

/** Live concerts that their bands let everyone record and share, kept by the Internet Archive in FLAC. */
object Concerts {
    private const val HOST = "https://archive.org"
    enum class Pick(val label: String, val query: String, val sort: String) {
        Loved("Most played concerts", "collection:etree AND format:(24bit Flac)", "downloads desc"),
        Fresh("New recordings", "collection:etree AND format:(24bit Flac)", "publicdate desc"),
        Classics("From the seventies", "collection:etree AND format:(Flac) AND year:[1968 TO 1979]", "downloads desc"),
        Rated("Highest rated", "collection:etree AND format:(24bit Flac) AND num_reviews:[5 TO 500]", "avg_rating desc"),
    }
    suspend fun shelf(p: Pick, rows: Int = 24): Shelf = Shelf(p.label, find(p.query, p.sort, rows), strap = "LOSSLESS")
    suspend fun search(text: String): List<Entry> = find("collection:etree AND format:(Flac) AND (title:(${text.filter { it.isLetterOrDigit() || it == ' ' }}) OR creator:(${text.filter { it.isLetterOrDigit() || it == ' ' }}))", "downloads desc", 24)

    private suspend fun find(q: String, sort: String, rows: Int): List<Entry> {
        val d = Net.json("$HOST/advancedsearch.php?q=${Net.enc(q)}&fl[]=identifier&fl[]=title&fl[]=creator&fl[]=date&fl[]=venue&sort[]=${Net.enc(sort)}&rows=$rows&output=json", tries = 2)
        return d.at("response", "docs").list.mapNotNull { x ->
            val id = x["identifier"].str ?: return@mapNotNull null
            val who = x["creator"].str ?: x["creator"].at(0).str ?: return@mapNotNull null
            Tile(Card(Kind.Concert, id, who, listOfNotNull(x["venue"].str, x["date"].str?.take(10)).joinToString(" • ").ifEmpty { x["title"].str.orEmpty() }, "$HOST/services/img/$id"))
        }
    }

    suspend fun open(card: Card): Collection {
        val d = Net.json("$HOST/metadata/${card.id}", tries = 2); val m = d["metadata"]
        val who = m["creator"].str ?: m["creator"].at(0).str ?: card.title
        val files = d["files"].list
        fun of(vararg f: String) = files.filter { it["format"].str in f }
        val best = of("24bit Flac").ifEmpty { of("Flac") }.ifEmpty { of("VBR MP3", "MP3") }
        val album = Ref(m["title"].str ?: card.title, card.id)
        val tracks = best.sortedBy { it["name"].str }.mapIndexed { i, f ->
            val name = f["name"].str.orEmpty(); val len = f["length"].str
            val q = when (f["format"].str) { "24bit Flac" -> "FLAC 24-bit"; "Flac" -> "FLAC 16-bit"; else -> "MP3" }
            Track("$HOST/download/${card.id}/${name.split('/').joinToString("/") { Net.enc(it) }}", f["title"].str ?: "Track ${i + 1}", listOf(Ref(who)), album, card.art,
                if (len?.contains(':') == true) YtMusic.seconds(len) else len?.toDoubleOrNull()?.toInt() ?: 0, source = Source.Archive, quality = q, year = m["year"].str)
        }
        val facts = listOfNotNull(m["venue"].str, m["coverage"].str, m["date"].str?.take(10)).joinToString(" • ")
        return Collection(card.copy(title = album.name), tracks, m["description"].str?.replace(Regex("<br ?/?>|</p>|</div>"), "\n")?.replace(Regex("<[^>]*>"), "")?.trim(), facts, by = Ref(who))
    }
}

/** Radio from all over the world, from the community's Radio Browser. */
object Radio {
    private val hosts = listOf("https://de1.api.radio-browser.info", "https://de2.api.radio-browser.info", "https://fi1.api.radio-browser.info", "https://nl1.api.radio-browser.info")
    private suspend fun ask(q: String): List<Track> {
        var last: Exception? = null
        for (h in hosts) try {
            return Net.json("$h/json/stations/search?hidebroken=true&$q", tries = 1).list.mapNotNull(::station).distinctBy { it.title.lowercase() }
        } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) { last = e }
        throw last!!
    }
    private fun station(s: kotlinx.serialization.json.JsonElement): Track? {
        val url = s["url_resolved"].str?.takeIf { it.startsWith("http") } ?: return null
        val codec = s["codec"].str?.takeIf { it.isNotBlank() && it != "UNKNOWN" }; val rate = s["bitrate"].long ?: 0
        val q = when { codec == null -> null; codec.contains("FLAC", true) || (codec == "OGG" && rate > 500) -> "FLAC lossless"; rate > 0 -> "$codec $rate kbps"; else -> codec }
        val place = listOfNotNull(s["country"].str?.takeIf { it.isNotBlank() }, s["tags"].str?.split(',')?.firstOrNull { it.isNotBlank() }?.replaceFirstChar { it.uppercase() })
        return Track(url, s["name"].str?.trim()?.ifEmpty { null } ?: return null, listOf(Ref(place.joinToString(" • ").ifEmpty { "Radio" })), art = s["favicon"].str?.takeIf { it.startsWith("https") }, source = Source.Radio, quality = q)
    }
    suspend fun lossless() = ask("codec=FLAC&order=votes&reverse=true&limit=60")
    suspend fun near(country: String) = ask("countrycode=$country&order=clickcount&reverse=true&limit=60")
    suspend fun top() = ask("order=clickcount&reverse=true&limit=60")
    suspend fun genre(tag: String) = ask("tag=${Net.enc(tag)}&order=votes&reverse=true&limit=60")
    suspend fun search(text: String) = ask("name=${Net.enc(text)}&order=votes&reverse=true&limit=60")
    val genres = listOf("jazz", "classical", "bollywood", "lofi", "rock", "electronic", "ambient", "hip hop", "80s", "news")
}

/** The user's own music server: Navidrome, Jellyfin with its plugin, Gonic, Ampache. It sends files as they are. */
class Server(private val host: String, private val user: String, private val password: String) {
    private fun url(method: String, extra: String = "", salt: String = java.util.UUID.randomUUID().toString().take(10)): String {
        val token = java.security.MessageDigest.getInstance("MD5").digest((password + salt).toByteArray()).joinToString("") { "%02x".format(it) }
        return "${host.trimEnd('/')}/rest/$method.view?u=${Net.enc(user)}&t=$token&s=$salt&v=1.16.1&c=1-wave&f=json$extra"
    }
    private suspend fun ask(method: String, extra: String = ""): kotlinx.serialization.json.JsonElement? {
        val r = Net.json(url(method, extra), tries = 2)["subsonic-response"]
        if (r["status"].str != "ok") throw java.io.IOException(r.at("error", "message").str ?: "The server refused")
        return r
    }
    suspend fun ping() { ask("ping") }
    /** Plays from a fresh address each time, so that no password stands in the library. */
    fun stream(id: String) = url("stream", "&id=${Net.enc(id)}&format=raw")
    /** A cover keeps its address, or it would be fetched anew each time it is seen. */
    fun art(id: String) = url("getCoverArt", "&id=${Net.enc(id)}&size=600", "c0ver" + Integer.toHexString("$host $user".hashCode()))
    private fun track(s: kotlinx.serialization.json.JsonElement) = Track(s["id"].str.orEmpty(), s["title"].str.orEmpty(), listOf(Ref(s["artist"].str.orEmpty())), s["album"].str?.let { Ref(it, s["albumId"].str) },
        s["coverArt"].str?.let { "server:$it" }, s["duration"].long?.toInt() ?: 0, source = Source.Server,
        quality = listOfNotNull(s["suffix"].str?.uppercase(), s["bitDepth"].long?.takeIf { it > 0 }?.let { "$it-bit" }, s["samplingRate"].long?.takeIf { it > 0 }?.let { "${it / 1000.0} kHz".replace(".0 ", " ") }, s["bitRate"].long?.takeIf { s["bitDepth"].long == null }?.let { "$it kbps" }).joinToString(" "))
    suspend fun albums(type: String): List<Entry> = ask("getAlbumList2", "&type=$type&size=60").at("albumList2", "album").list.map { Tile(Card(Kind.Album, "server:${it["id"].str}", it["name"].str.orEmpty(), it["artist"].str.orEmpty(), it["coverArt"].str?.let { c -> "server:$c" })) }
    suspend fun album(card: Card): Collection { val a = ask("getAlbum", "&id=${Net.enc(card.id.removePrefix("server:"))}")["album"]; return Collection(card, a["song"].list.map(::track), facts = listOfNotNull(a["year"].str, a["genre"].str).joinToString(" • ")) }
    suspend fun search(q: String): List<Track> = ask("search3", "&query=${Net.enc(q)}&songCount=40&albumCount=0&artistCount=0").at("searchResult3", "song").list.map(::track)
}

/** Measured corrections for thousands of headphones, from the AutoEq project. */
object AutoEq {
    private const val RAW = "https://raw.githubusercontent.com/jaakkopasanen/AutoEq/master/results"
    data class Phone(val name: String, val by: String, val path: String)
    @Volatile private var index: List<Phone>? = null
    suspend fun all(): List<Phone> = index ?: Net.text("$RAW/INDEX.md").lines().mapNotNull { l ->
        val m = ROW.find(l) ?: return@mapNotNull null
        Phone(m.groupValues[1], m.groupValues[3].trim(), m.groupValues[2].removePrefix("./"))
    }.also { index = it }
    private val ROW = Regex("^- \\[(.+?)]\\((.+)\\) by (.+)$")
    suspend fun load(p: Phone): app.bbmplay.audio.EqCurve {
        val file = java.net.URLDecoder.decode(p.path.substringAfterLast('/').replace("+", "%2B"), "UTF-8")
        return parse(Net.text("$RAW/${p.path}/${Net.enc("$file ParametricEQ.txt")}"), p.name)
    }
    /** "Filter 1: ON PK Fc 105 Hz Gain 6.1 dB Q 0.70", as AutoEq, Equalizer APO and many others write it. */
    fun parse(text: String, name: String): app.bbmplay.audio.EqCurve {
        val pre = Regex("Preamp:\\s*(-?[\\d.]+)").find(text)?.groupValues?.get(1)?.toFloatOrNull() ?: 0f
        val bands = Regex("ON\\s+(PK|LSC?|HSC?|LP|HP)\\s+Fc\\s+([\\d.]+)\\s*Hz(?:\\s+Gain\\s+(-?[\\d.]+)\\s*dB)?(?:\\s+Q\\s+([\\d.]+))?").findAll(text).map { m ->
            val t = when (m.groupValues[1].take(2)) { "LS" -> app.bbmplay.audio.BandType.LowShelf; "HS" -> app.bbmplay.audio.BandType.HighShelf; "LP" -> app.bbmplay.audio.BandType.LowPass; "HP" -> app.bbmplay.audio.BandType.HighPass; else -> app.bbmplay.audio.BandType.Peak }
            app.bbmplay.audio.EqBand(t, m.groupValues[2].toFloat(), m.groupValues[3].toFloatOrNull() ?: 0f, m.groupValues[4].toFloatOrNull() ?: 0.707f)
        }.toList()
        if (bands.isEmpty()) throw java.io.IOException("No filters in this text")
        return app.bbmplay.audio.EqCurve(name, pre, bands)
    }
}

/** Playlists from elsewhere, read from their public pages. */
object Import {
    data class Wanted(val title: String, val artist: String, val seconds: Int)
    data class Found(val name: String, val wanted: List<Wanted> = emptyList(), val card: Card? = null)
    /** Services whose public pages say which songs a list holds. Only names are read there; the music comes from the app's own sources. */
    private val services = Regex("https?://(?:[\\w-]+\\.)*(?:spotify\\.com|spotify\\.link|deezer\\.com|link\\.deezer\\.com|deezer\\.page\\.link|music\\.apple\\.com|tidal\\.com|jiosaavn\\.com|saavn\\.com)/\\S+")
    fun service(text: String): String? = services.find(text)?.value

    fun youtubeList(link: String): String? = Regex("[?&]list=([\\w-]+)").find(link)?.groupValues?.get(1)
    fun youtubeVideo(link: String): String? = Regex("(?:v=|youtu\\.be/|shorts/|embed/)([\\w-]{11})").find(link)?.groupValues?.get(1)

    suspend fun read(link: String): Found {
        service(link)?.let { return from(it) }
        youtubeList(link)?.let { return Found("", card = Card(Kind.Playlist, if (it.startsWith("VL")) it else "VL$it", "Playlist")) }
        // A plain list, one "Artist - Song" on each line, or a CSV with a heading.
        val lines = link.lines().filter { it.isNotBlank() }
        if (lines.size > 1) return Found("Imported songs", if (lines[0].contains("Track Name", true)) csv(lines) else lines.mapNotNull { l -> val p = l.split(" - ", limit = 2); if (p.size == 2) Wanted(p[1].trim(), p[0].trim(), 0) else Wanted(l.trim(), "", 0) })
        throw java.io.IOException("Paste a link from YouTube, Spotify, Apple Music, Deezer, Tidal or JioSaavn, or a list of songs")
    }
    private val gone get() = java.io.IOException("This link isn't public, or it is empty")
    private fun clean(s: String) = s.replace("&quot;", "\"").replace("&#039;", "'").replace("&#39;", "'").replace("&lt;", "<").replace("&gt;", ">").replace("&amp;", "&").replace('\u00a0', ' ').trim()
    private suspend fun page(url: String) = Net.text(url, mapOf("User-Agent" to Net.BROWSER), tries = 2)
    private suspend fun from(first: String): Found {
        // Short links from the share buttons lead to the real address.
        val link = if (Regex("spotify\\.link|link\\.deezer|deezer\\.page\\.link").containsMatchIn(first)) service(Net.where(first)) ?: throw gone else first
        val f = when { "spotify.com/" in link -> spotify(link); "deezer.com/" in link -> deezer(link); "music.apple.com/" in link -> apple(link); "tidal.com/" in link -> tidal(link); else -> saavn(link) }
        return f.copy(wanted = f.wanted.filter { it.title.isNotBlank() }.take(5000)).also { if (it.wanted.isEmpty()) throw gone }
    }
    private suspend fun spotify(link: String): Found { val m = Regex("spotify\\.com/(?:intl-\\w+/)?(?:embed/)?(playlist|album|track)/(\\w+)").find(link) ?: throw gone
        val e = json.parseToJsonElement(page("https://open.spotify.com/embed/${m.groupValues[1]}/${m.groupValues[2]}").substringAfter("__NEXT_DATA__\" type=\"application/json\">", "{}").substringBefore("</script>")).first("entity") ?: throw gone; val name = e["name"].str ?: e["title"].str ?: "Playlist"
        if (m.groupValues[1] == "track") return Found(name, listOf(Wanted(name, e["artists"].list.mapNotNull { it["name"].str }.joinToString(", "), ((e["duration"].long ?: 0) / 1000).toInt())))
        return Found(name, e["trackList"].list.map { Wanted(it["title"].str.orEmpty(), clean(it["subtitle"].str.orEmpty()), ((it["duration"].long ?: 0) / 1000).toInt()) }) }
    private suspend fun deezer(link: String): Found { val m = Regex("deezer\\.com/(?:\\w\\w(?:-\\w\\w)?/)?(playlist|album|track)/(\\d+)").find(link) ?: throw gone; val (kind, id) = m.destructured; val d = Net.json("https://api.deezer.com/$kind/$id", tries = 2); val name = d["title"].str ?: throw gone
        fun w(x: kotlinx.serialization.json.JsonElement) = Wanted(x["title"].str.orEmpty(), x.at("artist", "name").str.orEmpty(), x["duration"].long?.toInt() ?: 0)
        if (kind == "track") return Found(name, listOf(w(d))); val out = ArrayList<Wanted>(); do { val l = Net.json("https://api.deezer.com/$kind/$id/tracks?limit=200&index=${out.size}", tries = 2)["data"].list; out += l.map(::w) } while (l.size == 200 && out.size < 5000); return Found(name, out) }
    private suspend fun apple(link: String): Found { val m = Regex("music\\.apple\\.com/(\\w\\w)/(playlist|album|song)/(?:[^/?#]+/)?([\\w.-]+)").find(link) ?: throw gone; val (land, kind, id) = m.destructured; val one = Regex("[?&]i=(\\d+)").find(link)?.groupValues?.get(1) ?: id.takeIf { kind == "song" }
        val d = json.parseToJsonElement(page("https://music.apple.com/$land/$kind/x/$id" + if (one != null && kind != "song") "?i=$one" else "").substringAfter("id=\"serialized-server-data\">", "{}").substringBefore("</script>")).let { if (it is kotlinx.serialization.json.JsonArray) it else it["data"] }; val sec = d.at(0).at("data", "sections").list
        val l = sec.flatMap { it["items"].list }.filter { it["artistName"].str != null && it["duration"].long != null }; val name = d.first("pageTitle").str.orEmpty().substringBefore(" - ").replace('\u200e', ' ').trim().ifEmpty { "Apple Music" }
        fun w(x: kotlinx.serialization.json.JsonElement) = Wanted(x["title"].str.orEmpty(), x["artistName"].str.orEmpty(), ((x["duration"].long ?: 0) / 1000).toInt())
        return Found(name, if (one != null) l.filter { it.at("contentDescriptor", "identifiers", "storeAdamID").str == one }.ifEmpty { l.filter { it["isProminent"].str == "true" } }.ifEmpty { l }.take(1).map(::w) else l.map(::w)) }
    private suspend fun tidal(link: String): Found { val m = Regex("tidal\\.com/(?:browse/)?(?:album/\\d+/)?(playlist|album|track)/([\\w-]+)").find(link) ?: throw gone; val (kind, id) = m.destructured; val title = Regex("og:title\" content=\"([^\"]*)").find(page("https://tidal.com/browse/$kind/$id"))?.groupValues?.get(1)?.let(::clean).orEmpty(); val who = if (kind == "playlist") "" else title.substringBefore(" - ", "")
        if (kind == "track") return Found(title, listOf(Wanted(title.substringAfter(" - "), who, 0)))
        val l = page("https://embed.tidal.com/${kind}s/$id").split("<list-item").drop(1).map { x -> fun slot(n: String): String { return clean(Regex("slot=\"$n\"[^>]*>(.*?)</(?:span|time)>", RegexOption.DOT_MATCHES_ALL).find(x)?.groupValues?.get(1).orEmpty().replace(Regex("<[^>]*>"), "")) }
            Wanted(slot("title"), slot("artist").ifEmpty { who }, YtMusic.seconds(slot("duration"))) }; return Found(title.removePrefix("$who - ").ifEmpty { "Tidal" }, l) }
    private suspend fun saavn(link: String): Found { val m = Regex("saavn\\.com/(?:s/)?(song|album|playlist|featured)/(?:[^?#\\s]*/)?([\\w-]+)").find(link) ?: throw gone; val kind = if (m.groupValues[1] == "featured") "playlist" else m.groupValues[1]
        suspend fun ask(n: Int): kotlinx.serialization.json.JsonElement { return Net.json("https://www.jiosaavn.com/api.php?__call=webapi.get&token=${m.groupValues[2]}&type=$kind&p=$n&n=100&includeMetaTags=0&ctx=web6dot0&api_version=4&_format=json&_marker=0", tries = 2) }
        val d = ask(1)
        fun w(x: kotlinx.serialization.json.JsonElement): Wanted { val i = x["more_info"]; return Wanted(clean(x["title"].str.orEmpty()), clean(i.at("artistMap", "primary_artists").list.mapNotNull { it["name"].str }.joinToString(", ").ifEmpty { i["music"].str.orEmpty() }), i["duration"].str?.toIntOrNull() ?: 0) }
        if (kind == "song") return d["songs"].list.map(::w).let { Found(it.firstOrNull()?.title.orEmpty(), it.take(1)) }; val out = d["list"].list.map(::w).toMutableList(); val all = d["list_count"].str?.toIntOrNull() ?: 0; var n = 2; while (out.size < all && n < 50) { val x = ask(n++)["list"].list; if (x.isEmpty()) break; out += x.map(::w) }; return Found(clean(d["title"].str.orEmpty()).ifEmpty { "JioSaavn" }, out) }
    private fun csv(lines: List<String>): List<Wanted> {
        fun cells(l: String): List<String> { val out = mutableListOf(StringBuilder()); var q = false; for (c in l) when { c == '"' -> q = !q; c == ',' && !q -> out += StringBuilder(); else -> out.last().append(c) }; return out.map { it.toString() } }
        val head = cells(lines[0]).map { it.lowercase() }; val t = head.indexOfFirst { "track name" in it }; val a = head.indexOfFirst { "artist name" in it }; val d = head.indexOfFirst { "duration" in it }
        return lines.drop(1).map(::cells).filter { it.size > t }.map { Wanted(it[t], it.getOrNull(a).orEmpty().replace(';', ','), ((it.getOrNull(d)?.toLongOrNull() ?: 0) / 1000).toInt()) }
    }
}
