package com.liskovsoft.youtubeapi.videoinfo.V2

import org.junit.Assert.*
import org.junit.Test

class MusicSessionTest {
    @Test fun libraryArtistsAndSubscriptionsKeepTheirDistinctNavigation() {
        val requests = ArrayList<String>()
        val http = object : HttpClient { override fun execute(request: HttpRequest): HttpReply {
            val id = jsonObject(request.body)!!.text("browseId")!!
            requests += id
            val artist = if (id == "FEmusic_library_corpus_track_artists")
                "MPLAUCsaved" to "MUSIC_PAGE_TYPE_LIBRARY_ARTIST" else "UCsubscribed" to "MUSIC_PAGE_TYPE_ARTIST"
            return HttpReply(200, if (id == "MPLAUCsaved") musicTestPage() else musicTestPage("""{
                "musicResponsiveListItemRenderer":{"title":{"simpleText":"Artist"},"navigationEndpoint":{"browseEndpoint":{
                "browseId":"${artist.first}","browseEndpointContextSupportedConfigs":{"browseEndpointContextMusicConfig":{
                "pageType":"${artist.second}"}}}}}}"""))
        } }
        val music = MusicSession(AccountSession(RequestContext(webSession = WebSession("SAPISID=shared"))), http)
        val saved = music.library(MusicLibrarySection.ARTISTS).value!!.page.items.single()
        assertEquals(MusicItemKind.ARTIST, saved.kind)
        assertEquals("MPLAUCsaved", saved.browseId)
        assertEquals("abcdefghijk", music.artist(saved.browseId!!).value!!.page.items.single().videoId)
        val subscription = music.library(MusicLibrarySection.SUBSCRIPTIONS).value!!.page.items.single()
        assertEquals(MusicItemKind.ARTIST, subscription.kind)
        assertEquals("UCsubscribed", subscription.browseId)
        assertEquals(listOf("FEmusic_library_corpus_track_artists", "MPLAUCsaved", "FEmusic_library_corpus_artists"), requests)
    }
    @Test fun followingMusicCursorKeepsItsRouteAndRejectsForeignClientsBeforeIO() {
        val account = AccountSession()
        val requests = ArrayList<HttpRequest>()
        val http = object : HttpClient { override fun execute(request: HttpRequest): HttpReply {
            requests += request
            return HttpReply(200, if (requests.size == 1) musicTestPage() else
                """{"continuationContents":{"musicShelfContinuation":{"contents":[${musicTestTrack("lmnopqrstuv", "Second")}]}}}""")
        } }
        val music = MusicSession(account, http)
        val first = music.search("query", MusicSearchFilter.SONGS).value!!
        val cursor = first.next!!
        assertEquals("foreign_music_cursor", MusicSession(account, http).next(cursor).error!!.code)
        assertEquals(1, requests.size)
        val next = music.next(cursor).value!!
        assertEquals("Second", next.page.items.single().title)
        assertTrue(requests.last().url.startsWith(MUSIC_API + "search"))
        val sent = jsonObject(requests.last().body)!!
        assertEquals("next", sent.text("continuation"))
        assertEquals("query", sent.text("query"))
        assertNull(next.next)
    }
    @Test fun sharedAccountLogoutInvalidatesEveryMusicCursor() {
        val account = AccountSession(RequestContext(webSession = WebSession("SAPISID=shared")))
        var calls = 0
        val http = object : HttpClient { override fun execute(request: HttpRequest): HttpReply { calls++; return HttpReply(200, musicTestPage()) } }
        val music = MusicSession(account, http)
        val cursor = music.library(MusicLibrarySection.SONGS).value!!.next!!
        account.clear()
        assertEquals(RequestFailure.CANCELLED, music.next(cursor).error!!.kind)
        assertEquals(RequestFailure.AUTH, music.library(MusicLibrarySection.SONGS).error!!.kind)
        assertEquals(1, calls)
    }
    @Test fun accountSwitchDuringMusicIOCannotPublishTheOldResponse() {
        val account = AccountSession()
        val http = object : HttpClient { override fun execute(request: HttpRequest): HttpReply {
            account.invalidate()
            return HttpReply(200, musicTestPage())
        } }
        val loaded = MusicSession(account, http).feed()
        assertEquals(RequestFailure.CANCELLED, loaded.error!!.kind)
        assertNull(loaded.value)
    }
    @Test fun localeChangeInvalidatesMusicCursors() {
        val account = AccountSession()
        val http = object : HttpClient { override fun execute(request: HttpRequest) = HttpReply(200, musicTestPage()) }
        val music = MusicSession(account, http)
        val cursor = music.feed().value!!.next!!
        account.updateLocale("de", "DE")
        assertEquals(RequestFailure.CANCELLED, music.next(cursor).error!!.kind)
    }
    @Test fun renewedYoutubeCookiesAreUsedByExistingMusicCursorsWithoutChangingIdentity() {
        val identity = """{"accountItem":{"accountId":"owner","isSelected":true}}"""
        val validation = object : HttpClient { override fun execute(request: HttpRequest) = HttpReply(200, identity) }
        val account = AccountSession()
        assertTrue(account.install(WebSession("SAPISID=old"), validation).ok)
        val requests = ArrayList<HttpRequest>()
        val http = object : HttpClient { override fun execute(request: HttpRequest): HttpReply {
            requests += request
            return HttpReply(200, if (requests.size == 1) musicTestPage() else
                """{"continuationContents":{"musicShelfContinuation":{"contents":[]}}}""")
        } }
        val music = MusicSession(account, http)
        val cursor = music.library(MusicLibrarySection.SONGS).value!!.next!!
        val generation = account.snapshot().generation
        assertTrue(account.update(WebSession("SAPISID=renewed"), validation).ok)
        assertEquals(generation, account.snapshot().generation)
        assertTrue(music.next(cursor).ok)
        assertEquals("SAPISID=renewed", requests.last().headers["Cookie"])
        assertEquals("https://music.youtube.com", requests.last().headers["Origin"])
        assertNotEquals(requests.first().headers["Authorization"], requests.last().headers["Authorization"])
    }
    @Test fun queueAndCatalogCursorsCannotBeConfused() {
        val account = AccountSession()
        val http = object : HttpClient { override fun execute(request: HttpRequest) = HttpReply(200, musicTestPage()) }
        val music = MusicSession(account, http)
        val cursor = music.feed().value!!.next!!
        assertEquals(RequestFailure.INVALID, music.nextQueue(cursor).error!!.kind)
    }
}
