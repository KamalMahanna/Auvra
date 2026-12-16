package com.auvra.app

import com.auvra.app.data.model.*
import com.auvra.app.data.repository.*
import com.squareup.moshi.Moshi
import kotlinx.coroutines.runBlocking
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import okio.ByteString.Companion.encodeUtf8
import org.junit.Assert.*
import org.junit.Test

class LyricsTest {
    private val moshi = Moshi.Builder().build()

    @Test fun supportsOffsetsRepeatedChorusesAndSeekingBothWays() {
        val lyrics = Lyrics.parse("""
            [offset:+100]
            [00:02.5][01:15.023]Chorus
            [00:01.25]Verse
            [00:09]
        """.trimIndent(), null)
        assertEquals(listOf(1150L, 2400L, 8900L, 74923L), lyrics.lines.map { it.timeMs })
        assertEquals(-1, lyrics.activeIndex(1149))
        assertEquals(1, lyrics.activeIndex(2400))
        assertEquals("", lyrics.lines[lyrics.activeIndex(9000)].text)
        assertEquals("Chorus", lyrics.lines[lyrics.activeIndex(75000)].text)
        assertEquals(0, lyrics.activeIndex(1800))
    }

    @Test fun plainTextDoesNotPretendToBeSynced() {
        val lyrics = Lyrics.parse("[ar:Unknown]\n[00:61.12]invalid", "\nFirst\n\nSecond")
        assertFalse(lyrics.synced)
        assertEquals(2, lyrics.lines.size)
        assertEquals(-1, lyrics.activeIndex(9000))
        assertTrue(Lyrics.parse(null, null).lines.isEmpty())
    }

    @Test fun checksTitleArtistsAndDurationBeforePreferringTimedLyrics() {
        val song = Song("id", "Title (From \"Album\")", duration = 120,
            artists = SongArtists(primary = listOf(ArtistMap(name = "Singer"))))
        val timed = TrackLyrics("Title", "Composer, Singer", 119.5, "[00:01]Line", null)
        val plain = timed.copy(syncedLyrics = null, plainLyrics = "Line")
        val unrelated = listOf(timed.copy(duration = 150.0), timed.copy(artistName = "Another Singer"),
            timed.copy(trackName = "Title (Remix)"))
        assertNull(unrelated.match(song))
        assertEquals(timed, (unrelated + plain + timed).match(song))
    }

    @Test fun parsesTtmlAndEnhancedAndProviderEnvelopes() {
        val ttml = """
            <tt xmlns:ttm="http://www.w3.org/ns/ttml#metadata">
              <body><div>
                <p begin="27.395" end="29.0">
                  <span begin="27.395">I</span> <span begin="27.5">e</span><span begin="27.6">nough</span>
                  <span ttm:role="x-translation">skip me</span>
                  <span ttm:role="x-bg"><span>(oh)</span></span>
                </p>
              </div></body>
            </tt>
        """.trimIndent()
        val parsedTtml = parseTtmlLyrics(ttml)
        assertTrue(parsedTtml.synced)
        assertEquals(LyricLine(27395L, "I enough (oh)", listOf(
            LyricSpan(0, 1, 27395, 27500),
            LyricSpan(2, 3, 27500, 27600),
            LyricSpan(3, 8, 27600, 29000)
        )), parsedTtml.lines.single())

        val enhanced = Lyrics.parse("[00:10.00]<00:10.00>Hi <00:10.50>there&#x27;s", null)
        assertTrue(enhanced.synced)
        assertEquals(LyricLine(10000L, "Hi there's", listOf(
            LyricSpan(0, 2, 10000, 10500), LyricSpan(3, 10, 10500, 11300)
        )), enhanced.lines.single())

        val karaoke = parseProviderLyrics("[1000,500](1000,200)Hel(1200,300)lo", moshi)
        assertTrue(karaoke.synced)
        assertEquals(LyricLine(1000L, "Hello", listOf(
            LyricSpan(0, 3, 1000, 1200), LyricSpan(3, 5, 1200, 1500)
        )), karaoke.lines.single())
        assertEquals(karaoke, parseKaraokeLrc("[1000,500]Hel(1000,200)lo(1200,300)"))

        val wrapped = parseProviderLyrics("""{"data":{"lyrics":"[00:01.00]Wrapped"}}""", moshi)
        assertTrue(wrapped.synced)
        assertEquals("Wrapped", wrapped.lines.single().text)

        assertTrue(parseProviderLyrics("""{"isError":true,"lyrics":"Lyrics not found"}""", moshi).lines.isEmpty())
    }

    @Test fun enhancedLrcShiftsRepeatedChorusesAndHonorsClosingStamps() {
        val lyrics = Lyrics.parse("""
            [offset:+100]
            [00:02][00:12]<00:02>Go <00:02.40>go<00:03>
            [00:04]Just a line
            [00:05]<00:05>One <00:05.50>two
            [00:06]
        """.trimIndent(), null)
        assertEquals(listOf(LyricSpan(0, 2, 1900, 2300), LyricSpan(3, 5, 2300, 2900)), lyrics.lines.first().spans)
        assertEquals(listOf(LyricSpan(0, 2, 11900, 12300), LyricSpan(3, 5, 12300, 12900)), lyrics.lines.last().spans)
        assertTrue(lyrics.lines[1].spans.isEmpty())
        assertEquals(5900L, lyrics.lines[2].spans.last().endMs)
        assertTrue(lyrics.lines[3].spans.isEmpty())
    }

    @Test fun explicitPausesAndNestedTtmlSurviveSeeking() {
        val line = parseTtmlLyrics("""
            <tt><body><p begin="1s" end="4s">
              <span begin="1s" end="1.5s"><span>Go</span></span>
              <span begin="2s" dur="1s">go</span>
            </p></body></tt>
        """.trimIndent()).lines.single()
        assertEquals("Go go", line.text)
        assertEquals(1f, line.spans.first().progress(1750))
        assertEquals(0f, line.spans.last().progress(1750))
        assertEquals(.5f, line.spans.last().progress(2500))
        assertEquals(.5f, line.spans.first().progress(1250))
    }

    @Test fun simultaneousBackingVocalsKeepTheirOwnTimesInDisplayOrder() {
        val line = parseTtmlLyrics("""
            <tt xmlns:ttm="http://www.w3.org/ns/ttml#metadata"><body>
              <p begin="1s" end="4s">
                <span begin="1s" end="2s">Hold</span> <span begin="3s" end="4s">on</span>
                <span ttm:role="x-bg"><span begin="2.5s" end="3.5s">(oh)</span></span>
              </p>
            </body></tt>
        """.trimIndent()).lines.single()
        assertEquals("Hold on (oh)", line.text)
        assertEquals(listOf(1000L, 3000L, 2500L), line.spans.map { it.startMs })
        assertEquals(.5f, line.spans.last().progress(3000))
    }

    @Test fun matchesLrcRedStripsKugouAndParsesGeniusHtml() {
        val candidates = listOf(
            LrcRedMatchCandidate("USABC1234567", "Song (Live)", "ROSÉ", 180.0),
            LrcRedMatchCandidate("USXYZ1234567", "Song (From \"Movie\")", "Rosé", 181.0)
        )
        assertEquals("USXYZ1234567", bestLrcRedHit(candidates, "Song", "Rose", 180)?.isrc)

        val kugou = """
            [00:00.00]作词: Writer
            [00:12.34]Real lyric
            [02:10.00]制作: Producer
        """.trimIndent()
        assertEquals("[00:12.34]Real lyric", stripKugouCredits(kugou))
        assertTrue(isInstrumentalNotice(Lyrics.parse("[00:01.00]纯音乐，请欣赏", null)))

        val geniusHtml = """
            <div data-lyrics-container="true">
              <div class="LyricsHeader__Container">Header</div>
              <div>Verse 1<br>Line 1</div>
              Line 2<br>12You might also like<span data-exclude-from-selection="true">Ad</span>
            </div>
            <div data-lyrics-container="true">Line 3<br>123Embed</div>
        """.trimIndent()
        val genius = parseGeniusHtml(geniusHtml)
        assertFalse(genius.synced)
        assertEquals(listOf("Verse 1", "Line 1", "Line 2", "Line 3"), genius.lines.map { it.text })
    }

    @Test fun fallsBackSequentiallyUntilHitOrReturnsEmpty() = runBlocking {
        val song = Song(
            id = "s1",
            name = "Song (From \"Album\")",
            duration = 200,
            hasLyrics = true,
            lyricsId = "lyr1",
            album = SongAlbum(id = null, name = "Album", url = null),
            artists = SongArtists(primary = listOf(ArtistMap(name = "Artist")))
        )

        fun repo(handler: (String) -> Pair<Int, String>): Pair<LyricsRepository, MutableList<String>> {
            val visited = mutableListOf<String>()
            val client = OkHttpClient.Builder()
                .addInterceptor(Interceptor { chain ->
                    val url = chain.request().url.toString()
                    visited += url
                    val (code, body) = handler(url)
                    val type = if (body.trimStart().startsWith("<")) "text/html" else "application/json"
                    Response.Builder()
                        .request(chain.request())
                        .protocol(Protocol.HTTP_1_1)
                        .code(code)
                        .message(if (code in 200..299) "OK" else "Missing")
                        .body(body.toResponseBody(type.toMediaType()))
                        .build()
                })
                .build()
            return LyricsRepository(client, moshi) to visited
        }

        // 1. Stops at first source (lrc.red) when synced lyrics are found, before LRCLIB or others.
        val (firstRepo, firstCalls) = repo { url ->
            when {
                url.startsWith("https://lrc.red/search.json") ->
                    200 to """{"hits":[{"isrc":"USABC1234567","title":"Song","artist":"Artist","duration":200.0}]}"""
                url == "https://lrc.red/s/USABC1234567.ttml" ->
                    200 to """<tt><body><div><p begin="1.0">First</p></div></body></tt>"""
                else -> 404 to ""
            }
        }
        val firstRes = firstRepo.load(song)
        assertTrue(firstRes.synced)
        assertEquals("First", firstRes.lines.single().text)
        assertEquals(2, firstCalls.size)
        assertTrue(firstCalls.all { "lrc.red" in it })

        // 2. Prioritizes lrc.red -> BiniLyrics -> BetterLyrics ahead of LRCLIB when available.
        val (betterRepo, betterCalls) = repo { url ->
            when {
                "lyrics-api.boidu.dev/getLyrics" in url -> 200 to "[00:02.00]From BetterLyrics"
                "lrclib.net" in url -> 200 to """[{"trackName":"Song","artistName":"Artist","duration":200.0,"syncedLyrics":"[00:01.00]From LRCLIB","plainLyrics":null}]"""
                else -> 404 to ""
            }
        }
        val betterRes = betterRepo.load(song)
        assertTrue(betterRes.synced)
        assertEquals("From BetterLyrics", betterRes.lines.single().text)
        assertFalse(betterCalls.any { "lrclib.net" in it })

        val (upgradeRepo, upgradeCalls) = repo { url ->
            when {
                "lrclib.net" in url -> 200 to """[{"trackName":"Song","artistName":"Artist","duration":200.0,"syncedLyrics":"[00:01]Go away"}]"""
                "/v2/lyrics/get" in url -> 200 to """{"lyrics":[{"time":1000,"duration":2300,"syllabus":[
                    {"text":"Go ", "time":1000,"duration":500},{"text":"a","time":1800},{"text":"way","time":2000}
                ]}]}"""
                else -> 404 to ""
            }
        }
        val initial = mutableListOf<Lyrics>()
        val upgraded = upgradeRepo.load(song) { initial += it }
        assertEquals(LyricLine(1000, "Go away"), initial.single().lines.single())
        assertEquals(LyricLine(1000, "Go away", listOf(
            LyricSpan(0, 2, 1000, 1500), LyricSpan(3, 4, 1800, 2000), LyricSpan(4, 7, 2000, 3300)
        )), upgraded.lines.single())
        assertFalse(upgradeCalls.any { "unison" in it || "kugou" in it })

        // 3. Plain on LRCLIB continues through remaining synced sources until KuGou succeeds, skipping JioSaavn & Genius.
        val encodedKugou = "[00:05.00]From KuGou".encodeUtf8().base64()
        val (kugouRepo, kugouCalls) = repo { url ->
            when {
                "lrclib.net" in url -> 200 to """[{"trackName":"Song","artistName":"Artist","duration":200.0,"syncedLyrics":null,"plainLyrics":"Plain LRC"}]"""
                "mobileservice.kugou.com" in url -> 200 to """{"data":{"info":[{"hash":"h1","duration":200}]}}"""
                "lyrics.kugou.com/search" in url -> 200 to """{"candidates":[{"id":"1","accesskey":"k"}]}"""
                "lyrics.kugou.com/download" in url -> 200 to """{"content":"$encodedKugou"}"""
                else -> 404 to ""
            }
        }
        val kugouRes = kugouRepo.load(song)
        assertTrue(kugouRes.synced)
        assertEquals("From KuGou", kugouRes.lines.single().text)
        assertFalse(kugouCalls.any { "jiosaavn.com" in it || "genius.com" in it })

        // 3. All synced sources miss -> falls back to JioSaavn plain lyrics.
        val (saavnRepo, saavnCalls) = repo { url ->
            if ("jiosaavn.com" in url) 200 to """{"lyrics":"Line A<br>Line B"}""" else 404 to ""
        }
        val saavnRes = saavnRepo.load(song)
        assertFalse(saavnRes.synced)
        assertEquals(listOf("Line A", "Line B"), saavnRes.lines.map { it.text })
        assertFalse(saavnCalls.any { "genius.com" in it })

        // 4. JioSaavn unavailable -> falls back to Genius as last resort.
        val (geniusRepo, _) = repo { url ->
            when {
                "genius.com/api/search/multi" in url ->
                    200 to """{"response":{"sections":[{"type":"song","hits":[{"result":{"title":"Song","artist_names":"Artist","path":"/Artist-song-lyrics","url":"https://genius.com/song"}}]}]}}"""
                url == "https://genius.com/song" ->
                    200 to """<div data-lyrics-container="true">Genius Line</div>"""
                else -> 404 to ""
            }
        }
        val geniusRes = geniusRepo.load(song.copy(hasLyrics = false))
        assertFalse(geniusRes.synced)
        assertEquals(listOf("Genius Line"), geniusRes.lines.map { it.text })

        // 5. All sources miss -> returns empty Lyrics (left blank in UI).
        val (emptyRepo, _) = repo { 404 to "" }
        assertTrue(emptyRepo.load(song).lines.isEmpty())
    }
}
