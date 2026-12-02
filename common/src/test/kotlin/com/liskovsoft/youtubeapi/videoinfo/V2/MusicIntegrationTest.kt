package com.liskovsoft.youtubeapi.videoinfo.V2

import org.junit.Assert.*
import org.junit.Test

class MusicIntegrationTest {
    @Test fun subscribedArtistUsesItsUnsubscribeEndpointAndCurrentState() {
        val actions = musicActions(jsonObject("""{"subscriptionButton":{"subscribeButtonRenderer":{
            "subscribed":true,"channelId":"UC_artist","subscribedButtonText":{"simpleText":"Subscribed"},
            "serviceEndpoints":[{"unsubscribeEndpoint":{"channelIds":["UC_artist"],"params":"server"}}]}}}""")!!)
        assertTrue(actions.single().selected)
        assertEquals("unsubscribeEndpoint", actions.single().endpoint.name)
        assertTrue(actions.single().endpoint.payload.contains("server"))
    }

    @Test fun twoRowAlbumKeepsItsThumbnailRendererArtwork() {
        val item = musicItem(jsonObject("""{"musicTwoRowItemRenderer":{"title":{"simpleText":"Album"},
            "navigationEndpoint":{"browseEndpoint":{"browseId":"MPRE_album"}},
            "thumbnailRenderer":{"musicThumbnailRenderer":{"thumbnail":{"thumbnails":[{"url":"https://lh3.googleusercontent.com/album","width":544}]}}}}}""")!!)!!
        assertEquals(MusicItemKind.ALBUM, item.kind)
        assertEquals("https://lh3.googleusercontent.com/album", item.thumbnail)
    }


    @Test fun alternativesBelongOnlyToTheCurrentSongsServerWrapper() {
        fun item(id: String) = """{"playlistPanelVideoRenderer":{"videoId":"$id","title":{"simpleText":"$id"}}}"""
        fun group(song: String, video: String) = """{"playlistPanelVideoWrapperRenderer":{"primaryRenderer":${item(song)},"counterpart":[{"counterpartRenderer":${item(video)}}]}}"""
        val reply = """{"contents":{"singleColumnMusicWatchNextResultsRenderer":{"tabbedRenderer":{"watchNextTabbedResultsRenderer":{"tabs":[{"tabRenderer":{"content":{"musicQueueRenderer":{"content":{"playlistPanelRenderer":{"contents":[${group("abcdefghijk", "lmnopqrstuv")},${group("12345678901", "ABCDEFGHIJK")}]}}}}}}]}}}}}"""
        val http = object : HttpClient { override fun execute(request: HttpRequest) = HttpReply(200, reply) }
        val queue = loadMusicQueue("lmnopqrstuv", http = http).value!!
        assertEquals("lmnopqrstuv", queue.current!!.videoId)
        assertEquals(listOf("abcdefghijk"), queue.alternatives.map { it.videoId })
        assertEquals(listOf("lmnopqrstuv", "12345678901"), queue.items.map { it.videoId })
    }

    @Test fun continuationUsesTheCallingOperationsTransport() {
        var first = 0
        var second = 0
        val initial = object : HttpClient { override fun execute(request: HttpRequest): HttpReply {
            first++
            return HttpReply(200, musicTestQueue())
        } }
        val next = object : HttpClient { override fun execute(request: HttpRequest): HttpReply {
            second++
            return HttpReply(200, musicTestQueue(true))
        } }
        val music = MusicSession(AccountSession(), initial)
        val track = music.details("abcdefghijk").value!!
        assertTrue(music.nextQueue(track.next!!, next).ok)
        assertEquals(1, first)
        assertEquals(1, second)
    }

    @Test fun timedLyricsKeepServerTimesAndAttribution() {
        val http = object : HttpClient { override fun execute(request: HttpRequest) = HttpReply(200,
            """{"contents":{"sectionListRenderer":{"contents":[{"timedLyricsRenderer":{"lyricsData":{"timedLyricsData":[
                {"lyricLine":"First","cueRange":{"startTimeMilliseconds":"1000","endTimeMilliseconds":"2000"}},
                {"lyricLine":"Second","cueRange":{"startTimeMilliseconds":2500,"endTimeMilliseconds":3000}}]},
                "sourceMessage":{"simpleText":"Provider"}}}]}}}""") }
        val lyrics = loadMusicLyrics("lyrics", http = http).value!!
        assertEquals("First\nSecond", lyrics.text)
        assertEquals(listOf(1000L, 2500L), lyrics.lines.map { it.startMs })
        assertEquals("Provider", lyrics.source)
    }

    @Test fun foreignAndStaleMusicActionsNeverReachTheNetwork() {
        var calls = 0
        val account = AccountSession(RequestContext(accountId = "owner", webSession = WebSession("SAPISID=shared")))
        val http = object : HttpClient { override fun execute(request: HttpRequest): HttpReply {
            calls++
            return HttpReply(200, """{"contents":{"singleColumnBrowseResultsRenderer":{"tabs":[{"tabRenderer":{"selected":true,
                "content":{"sectionListRenderer":{"contents":[{"musicShelfRenderer":{"contents":[]}}]}}}}]}},
                "header":{"musicDetailHeaderRenderer":{"title":{"simpleText":"Album"},"buttons":[{"buttonRenderer":{
                "text":{"simpleText":"Save"},"serviceEndpoint":{"feedbackEndpoint":{"feedbackToken":"token"}}}}]}}}""")
        } }
        val music = MusicSession(account, http)
        val page = music.feed().value!!
        val action = music.actions(page).single()
        assertEquals(RequestFailure.INVALID, MusicSession(account, http).perform(action).error!!.kind)
        account.clear()
        assertEquals(RequestFailure.CANCELLED, music.perform(action).error!!.kind)
        assertEquals(1, calls)
    }
}
