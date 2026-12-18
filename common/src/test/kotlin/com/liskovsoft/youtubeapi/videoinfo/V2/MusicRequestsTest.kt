package com.liskovsoft.youtubeapi.videoinfo.V2

import java.security.MessageDigest
import org.junit.Assert.*
import org.junit.Test

class MusicRequestsTest {
    private val context = RequestContext("brand", "visitor", "zh-CN", "HK", 7, "page",
        WebSession("SAPISID=secret; SID=session", 2))

    @Test fun sharedCookiesUseOriginBoundSignaturesWithoutChangingYoutubeAuthorization() {
        val session = context.webSession!!
        val music = session.headers(MUSIC_ORIGIN, 123L)
        val digest = MessageDigest.getInstance("SHA-1").digest("123 secret $MUSIC_ORIGIN".toByteArray())
            .joinToString("") { "%02x".format(it.toInt() and 255) }
        assertEquals("SAPISIDHASH 123_$digest", music["Authorization"])
        assertEquals(session.cookies, music["Cookie"])
        assertEquals("2", music["X-Goog-AuthUser"])
        assertEquals(MUSIC_ORIGIN, music["X-Origin"])
        assertNotEquals(session.headers(123)["Authorization"], music["Authorization"])
        assertEquals("https://www.youtube.com", session.headers(123)["Origin"])
    }
    @Test fun musicUsesRemixProfileWithTheExistingAccountSelectionAndLocale() {
        val query = musicBrowseQuery("FEmusic_home", context)
        assertEquals(MUSIC_API + "browse?prettyPrint=false", query.url)
        assertEquals("67", query.headers["X-Youtube-Client-Name"])
        assertEquals("page", query.headers["X-Goog-PageId"])
        assertEquals(context.webSession!!.cookies, query.headers["Cookie"])
        val root = jsonObject(query.body)!!
        val client = root.path("context", "client")!!
        assertEquals("WEB_REMIX", client.text("clientName"))
        assertEquals("zh-CN", client.text("hl"))
        assertEquals("HK", client.text("gl"))
        assertEquals("visitor", client.text("visitorData"))
        assertEquals("page", root.path("context", "user")!!.text("onBehalfOfUser"))
        assertEquals("FEmusic_home", root.text("browseId"))
    }
    @Test fun anonymousMusicDoesNotSendAccountHeaders() {
        val query = musicSearchQuery("quote\"\n歌", context.anonymous())
        assertEquals("quote\"\n歌", jsonObject(query.body)!!.text("query"))
        for (name in listOf("Cookie", "Authorization", "X-Goog-AuthUser", "X-Goog-PageId")) assertNull(query.headers[name])
        assertNull(jsonObject(query.body)!!.path("context", "user")?.text("onBehalfOfUser"))
    }
    @Test fun credentialsCannotBeRedirectedToOtherOriginsOrPorts() {
        for (url in listOf("https://music.youtube.com.evil.test/youtubei/v1/browse", "http://music.youtube.com/youtubei/v1/browse",
            "https://music.youtube.com:444/youtubei/v1/browse", "https://user@music.youtube.com/youtubei/v1/browse",
            "https://music.youtube.com/not-api", "https://www.youtube.com/youtubei/v1/browse")) {
            val query = contextualQuery(PlayerQuery(url, context.webSession!!.headers(),
                """{"context":{"client":{"visitorData":"old"},"user":{"onBehalfOfUser":"old"}}}"""), context, MUSIC_ORIGIN)
            for (name in listOf("Cookie", "Authorization", "X-Goog-AuthUser", "X-Goog-PageId", "Origin")) assertNull(url, query.headers[name])
            assertNull(jsonObject(query.body)!!.path("context", "client")!!.text("visitorData"))
        }
        try { context.webSession!!.headers("https://evil.test"); fail() } catch (_: IllegalArgumentException) { }
    }
    @Test fun privateLibraryAndInvalidRequestsFailWithoutNetworkIO() {
        var calls = 0
        val http = object : HttpClient { override fun execute(request: HttpRequest): HttpReply { calls++; error("unexpected IO") } }
        assertEquals(RequestFailure.AUTH, loadMusicLibrary(MusicLibrarySection.SONGS, RequestContext(), http = http).error!!.kind)
        assertEquals(RequestFailure.INVALID, loadMusicSearch(" ", http = http).error!!.kind)
        assertEquals(RequestFailure.INVALID, loadMusicBrowse(null, http = http).error!!.kind)
        assertEquals(0, calls)
    }
    @Test fun musicHttpErrorsKeepCoreClassification() {
        val http = object : HttpClient { override fun execute(request: HttpRequest) = HttpReply(403, "") }
        assertEquals(RequestFailure.AUTH, loadMusicHome(http = http).error!!.kind)
    }
}
