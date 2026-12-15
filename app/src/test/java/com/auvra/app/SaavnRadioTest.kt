package com.auvra.app

import com.auvra.app.data.api.SaavnApiImpl
import com.squareup.moshi.Moshi
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Test

class SaavnRadioTest {
    @Test fun recommendationsUseSaavnAndOnlyOfferAvailableMediaQualities() = runBlocking {
        // Fixture for http://aac.saavncdn.com/test_96.mp4
        val media = "iPPGVzyogeiPwpro65A0eUaQggN+8+J4mniDIGbWrQmD8xWi/2ivew=="
        val client = OkHttpClient.Builder().addInterceptor { chain ->
            val url = chain.request().url
            assertEquals("www.jiosaavn.com", url.host)
            val body = when (url.queryParameter("__call")) {
                "webradio.createEntityStation" -> {
                    assertEquals("""["seed"]""", url.queryParameter("entity_id"))
                    """{"stationid":"station"}"""
                }
                "webradio.getSong" -> {
                    assertEquals("station", url.queryParameter("stationid"))
                    """{
                        "0":{"song":{"id":"unplayable"}},
                        "1":{"song":{"id":"first","more_info":{"320kbps":"false","encrypted_media_url":"$media"}}},
                        "2":{"song":{"id":"second","more_info":{"320kbps":"true","encrypted_media_url":"$media"}}}
                    }"""
                }
                else -> throw AssertionError("Unexpected request $url")
            }
            Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1)
                .message("OK").code(200).body(body.toResponseBody()).build()
        }.build()
        val api = SaavnApiImpl(client, Moshi.Builder().build())
        val tracks = api.getSongSuggestions("seed", 2).data.orEmpty()
        assertEquals(listOf("first", "second"), tracks.map { it.id })
        assertEquals("https://aac.saavncdn.com/test_160.mp4", tracks.first().highQualityDownloadUrl)
        assertEquals("https://aac.saavncdn.com/test_320.mp4", tracks.last().highQualityDownloadUrl)
    }
}
