package com.auvra.app

import com.auvra.app.data.api.SaavnApiImpl
import com.auvra.app.data.repository.MusicRepository
import com.squareup.moshi.Moshi
import kotlinx.coroutines.runBlocking
import okhttp3.HttpUrl
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MusicRepositoryTest {
    private fun repository(reply: (HttpUrl) -> String): MusicRepository {
        val client = OkHttpClient.Builder().addInterceptor { chain ->
            Response.Builder()
                .request(chain.request())
                .protocol(Protocol.HTTP_1_1)
                .code(200)
                .message("OK")
                .body(reply(chain.request().url).toResponseBody())
                .build()
        }.build()
        return MusicRepository(SaavnApiImpl(client, Moshi.Builder().build()))
    }

    @Test fun sameQueryCachesEachSearchCategorySeparately() = runBlocking {
        val calls = mutableListOf<String>()
        val repo = repository { url ->
            assertEquals("music", url.queryParameter("q"))
            assertEquals("0", url.queryParameter("p"))
            assertEquals("50", url.queryParameter("n"))
            val method = url.queryParameter("__call")!!
            calls += method
            val item = when (method) {
                "search.getResults" -> """{"id":"song","title":"One","play_count":"12"}"""
                "search.getArtistResults" -> """{"artistId":"artist","name":"Two"}"""
                "search.getAlbumResults" -> """{"albumid":"album","title":"Three","year":2024}"""
                "search.getPlaylistResults" -> """{"listid":"playlist","title":"Four","list_count":"17"}"""
                else -> error(method)
            }
            """{"results":[$item]}"""
        }
        repeat(2) {
            assertEquals(12, repo.searchSongs("music").getOrThrow().single().playCount)
            assertEquals("artist", repo.searchArtists("music").getOrThrow().single().id)
            assertEquals(2024, repo.searchAlbums("music").getOrThrow().single().year)
            assertEquals(17, repo.searchPlaylists("music").getOrThrow().single().songCount)
        }
        assertEquals(4, calls.size)
    }

    @Test fun emptySongDetailsAreNotCached() = runBlocking {
        var requests = 0
        val repo = repository {
            if (++requests == 1) """{"songs":[]}""" else """{"songs":[{"id":"one","title":"First"}]}"""
        }
        assertTrue(repo.getSongById("one").isFailure)
        repeat(2) { assertEquals("First", repo.getSongById("one").getOrThrow().name) }
        assertEquals(2, requests)
    }

    @Test fun artistDetailsKeepNestedSongsAndFollowerCount() = runBlocking {
        val repo = repository {
            """{"artistId":"a","follower_count":"123","topSongs":{"songs":[{"id":"s","title":"Song"}]}}"""
        }
        val artist = repo.getArtistById("a").getOrThrow()
        assertEquals(123, artist.followerCount)
        assertEquals("s", artist.topSongs?.single()?.id)
        assertEquals(artist, repo.getCachedArtist("a"))
    }
}
