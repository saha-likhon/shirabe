package com.sahalikhon.shirabe

import com.sahalikhon.shirabe.data.ArchiveConcerts
import com.sahalikhon.shirabe.data.DohDns
import com.sahalikhon.shirabe.data.PlaylistImport
import com.sahalikhon.shirabe.data.Song
import com.sahalikhon.shirabe.data.Subsonic
import com.sahalikhon.shirabe.data.TagEmbed
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Batch 3 parsers: CSV, playlist links, Subsonic auth, DoH, tags. */
class Batch3Test {

    // ---- CSV ----

    @Test fun csvWithHeaderAnyOrder() {
        val tracks = PlaylistImport.parseCsv(
            """
            Artist,Album,Title,Duration
            "Arijit Singh","Album X","Tum Hi Ho","4:22"
            Ed Sheeran,,Shape of You,234
            """.trimIndent(),
        )
        assertEquals(2, tracks.size)
        assertEquals("Tum Hi Ho", tracks[0].title)
        assertEquals("Arijit Singh", tracks[0].artist)
        assertEquals("Album X", tracks[0].album)
        assertEquals(262, tracks[0].durationSec)
        assertEquals(234, tracks[1].durationSec)
    }

    @Test fun csvQuotedCommasAndEscapedQuotes() {
        val tracks = PlaylistImport.parseCsv(
            "title,artist\n\"Hello, World\",\"Say \"\"Hi\"\" Band\"\n",
        )
        assertEquals(1, tracks.size)
        assertEquals("Hello, World", tracks[0].title)
        assertEquals("Say \"Hi\" Band", tracks[0].artist)
    }

    @Test fun csvHeaderlessAndDashRows() {
        val tracks = PlaylistImport.parseCsv(
            "Believer,Imagine Dragons\nAdele - Hello\nJust A Title\n",
        )
        assertEquals(3, tracks.size)
        assertEquals("Believer", tracks[0].title)
        assertEquals("Imagine Dragons", tracks[0].artist)
        assertEquals("Hello", tracks[1].title)
        assertEquals("Adele", tracks[1].artist)
        assertEquals("Just A Title", tracks[2].title)
    }

    @Test fun csvEmptyAndHeaderOnly() {
        assertTrue(PlaylistImport.parseCsv("").isEmpty())
        assertTrue(PlaylistImport.parseCsv("title,artist\n").isEmpty())
    }

    // ---- Playlist link parsing ----

    @Test fun detectSources() {
        assertEquals(
            PlaylistImport.Source.SPOTIFY,
            PlaylistImport.detectSource(
                "https://open.spotify.com/playlist/37i9dQZF1DXcBWIGoYBM5M",
            ),
        )
        assertEquals(
            PlaylistImport.Source.APPLE,
            PlaylistImport.detectSource(
                "https://music.apple.com/us/playlist/today/pl.123",
            ),
        )
        assertEquals(
            PlaylistImport.Source.DEEZER,
            PlaylistImport.detectSource(
                "https://www.deezer.com/en/playlist/908622995",
            ),
        )
        assertEquals(
            PlaylistImport.Source.TIDAL,
            PlaylistImport.detectSource(
                "https://tidal.com/browse/playlist/854e65fb-857a-4db3-9108-4be406e8ea3d",
            ),
        )
        assertEquals(
            PlaylistImport.Source.JIOSAAVN,
            PlaylistImport.detectSource(
                "https://www.jiosaavn.com/featured/hindi/AMoxtXyKHoU_",
            ),
        )
        assertEquals(
            PlaylistImport.Source.UNKNOWN,
            PlaylistImport.detectSource("https://example.com/playlist/1"),
        )
    }

    @Test fun spotifyIds() {
        assertEquals(
            "playlist" to "37i9dQZF1DXcBWIGoYBM5M",
            PlaylistImport.spotifyId(
                "https://open.spotify.com/playlist/37i9dQZF1DXcBWIGoYBM5M?si=x",
            ),
        )
        assertEquals(
            "album" to "4aawyAB9vmqN3uQ7FjRGTy",
            PlaylistImport.spotifyId(
                "spotify:album:4aawyAB9vmqN3uQ7FjRGTy",
            ),
        )
        assertNull(PlaylistImport.spotifyId("https://example.com/x"))
    }

    @Test fun deezerAndTidalIds() {
        assertEquals(
            "playlist" to "908622995",
            PlaylistImport.deezerId(
                "https://www.deezer.com/us/playlist/908622995",
            ),
        )
        assertEquals(
            "playlist" to "854e65fb-857a-4db3-9108-4be406e8ea3d",
            PlaylistImport.tidalId(
                "https://tidal.com/browse/playlist/854e65fb-857a-4db3-9108-4be406e8ea3d",
            ),
        )
    }

    @Test fun spotifyEmbedParse() {
        val html = """
            <html><script id="__NEXT_DATA__" type="application/json">
            {"props":{"pageProps":{"state":{"data":{"entity":{
              "trackList":[
                {"uri":"spotify:track:abc","title":"Song One",
                 "subtitle":"Artist One","duration":200000},
                {"uri":"spotify:track:def","title":"Song Two",
                 "subtitle":"Artist Two","duration":180000}
              ]}}}}}}
            </script></html>
        """.trimIndent()
        val tracks = PlaylistImport.parseSpotifyEmbed(html)
        assertEquals(2, tracks.size)
        assertEquals("Song One", tracks[0].title)
        assertEquals("Artist One", tracks[0].artist)
        assertEquals(200, tracks[0].durationSec)
    }

    @Test fun appleJsonLdParse() {
        val html = """
            <script type="application/ld+json">
            {"@type":"MusicPlaylist","track":[
              {"@type":"MusicRecording","name":"Track A",
               "byArtist":{"@type":"MusicGroup","name":"Band A"}},
              {"@type":"MusicRecording","name":"Track B",
               "byArtist":[{"name":"Singer B"}]}
            ]}
            </script>
        """.trimIndent()
        val tracks = PlaylistImport.parseApplePage(html)
        assertEquals(2, tracks.size)
        assertEquals("Track A", tracks[0].title)
        assertEquals("Band A", tracks[0].artist)
        assertEquals("Singer B", tracks[1].artist)
    }

    @Test fun matchScorePrefersExact() {
        val track = PlaylistImport.ImportTrack(
            "Tum Hi Ho", "Arijit Singh", durationSec = 262,
        )
        val exact = Song(
            id = "x", title = "Tum Hi Ho", artist = "Arijit Singh",
            durationSec = 260,
        )
        val wrong = Song(
            id = "y", title = "Other Song", artist = "Someone Else",
            durationSec = 100,
        )
        assertTrue(
            PlaylistImport.matchScore(track, exact) >
                PlaylistImport.matchScore(track, wrong),
        )
        assertTrue(PlaylistImport.matchScore(track, exact) >= 40)
    }

    // ---- Subsonic auth ----

    @Test fun subsonicTokenMatchesSpecExample() {
        // Spec example: password "sesame", salt "c19b2d".
        assertEquals(
            "26719a1196d2a940705a59634eb18eab",
            Subsonic.authToken("sesame", "c19b2d"),
        )
    }

    @Test fun subsonicUrlCarriesTokenNotPassword() {
        val server = Subsonic.Server(
            "https://music.example.com", "joe", "sesame",
        )
        val url = Subsonic.buildUrl(
            server, "ping", salt = "c19b2d",
        )
        assertTrue(url.startsWith("https://music.example.com/rest/ping.view?"))
        assertTrue(url.contains("u=joe"))
        assertTrue(url.contains("t=26719a1196d2a940705a59634eb18eab"))
        assertTrue(url.contains("s=c19b2d"))
        assertTrue(!url.contains("sesame"))
        assertTrue(url.contains("f=json"))
    }

    @Test fun subsonicSongIdRoundTrip() {
        val appId = Subsonic.appSongId("abc/123 xyz")
        assertTrue(appId.startsWith(Song.SUBSONIC_ID_PREFIX))
        assertEquals("abc/123 xyz", Subsonic.serverSongId(appId))
        assertNull(Subsonic.serverSongId("dQw4w9WgXcQ"))
    }

    // ---- Archive ----

    @Test fun archiveIdRoundTripAndLength() {
        val appId = ArchiveConcerts.appSongId(
            "gd1977-05-08.sbd", "gd77-05-08d1t01.flac",
        )
        assertEquals(
            "https://archive.org/download/gd1977-05-08.sbd/" +
                "gd77-05-08d1t01.flac",
            ArchiveConcerts.streamUrlForAppId(appId),
        )
        assertEquals(262, ArchiveConcerts.parseLengthSec("262.4"))
        assertEquals(262, ArchiveConcerts.parseLengthSec("4:22"))
        assertEquals(3723, ArchiveConcerts.parseLengthSec("1:02:03"))
        assertEquals(0, ArchiveConcerts.parseLengthSec(null))
    }

    @Test fun solrEscape() {
        assertEquals(
            """a\:b \(c\)""",
            ArchiveConcerts.escapeSolr("a:b (c)"),
        )
    }

    // ---- DoH ----

    @Test fun dohJsonParse() {
        val body = """
            {"Status":0,"Answer":[
              {"name":"example.com","type":5,"TTL":300,"data":"alias.example.net."},
              {"name":"example.com","type":1,"TTL":120,"data":"93.184.216.34"},
              {"name":"example.com","type":28,"TTL":120,"data":"2606:2800:220:1:248:1893:25c8:1946"}
            ]}
        """.trimIndent()
        val answer = DohDns.parseDohJson(body)
        assertEquals(2, answer.addresses.size)
        assertEquals(120, answer.ttlSec)
        assertEquals(
            "93.184.216.34", answer.addresses[0].hostAddress,
        )
        assertTrue(DohDns.parseDohJson("not json").addresses.isEmpty())
        assertTrue(DohDns.isIpLiteral("1.1.1.1"))
        assertTrue(!DohDns.isIpLiteral("music.example.com"))
    }

    // ---- Tag embedding ----

    @Test fun id3TagContainsFrames() {
        val tag = TagEmbed.buildId3Tag(
            TagEmbed.Tags(
                title = "My Song",
                artist = "My Artist",
                album = "My Album",
                coverJpegOrPng = byteArrayOf(1, 2, 3),
                lyricsPlain = "la la la",
                lyricsSyncedLrc = null,
            ),
        )
        val text = tag.decodeToString()
        assertTrue(text.startsWith("ID3"))
        assertTrue("TIT2" in text && "My Song" in text)
        assertTrue("TPE1" in text && "My Artist" in text)
        assertTrue("APIC" in text)
        assertTrue("USLT" in text && "la la la" in text)
        // Header size (synchsafe) must equal body size.
        val size = ((tag[6].toInt() and 0x7F) shl 21) or
            ((tag[7].toInt() and 0x7F) shl 14) or
            ((tag[8].toInt() and 0x7F) shl 7) or
            (tag[9].toInt() and 0x7F)
        assertEquals(tag.size - 10, size)
    }

    @Test fun mp3AudioOffsetSkipsExistingTag() {
        val head = ByteArray(10)
        "ID3".toByteArray().copyInto(head)
        head[3] = 3
        // Synchsafe size 300 = 0x02 0x2C in last two bytes.
        head[8] = 2
        head[9] = 44
        assertEquals(310, TagEmbed.mp3AudioOffset(head))
        assertEquals(
            0,
            TagEmbed.mp3AudioOffset(byteArrayOf(-1, -5, 0, 0)),
        )
    }

    @Test fun vorbisCommentAndLrc() {
        val comment = TagEmbed.buildVorbisComment(
            TagEmbed.Tags(
                title = "T", artist = "A", album = null,
                coverJpegOrPng = null,
                lyricsPlain = null,
                lyricsSyncedLrc = "[00:01.00]hello\n[00:02.50]world",
            ),
        ).decodeToString()
        assertTrue("TITLE=T" in comment)
        assertTrue("ARTIST=A" in comment)
        assertTrue("LYRICS=hello\nworld" in comment)
        assertEquals(
            "[00:01.50]hi",
            TagEmbed.toLrc(
                listOf(
                    com.sahalikhon.shirabe.data.LyricLine(1500, "hi"),
                ),
            ),
        )
    }
}
