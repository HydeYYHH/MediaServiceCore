package com.liskovsoft.youtubeapi.videoinfo.V2

import org.junit.Assert.*
import org.junit.Test

internal fun musicTestQueue(continuation: Boolean = false): String {
    val panel = """{"contents":[{"playlistPanelVideoRenderer":{"videoId":"abcdefghijk","title":{"runs":[{"text":"Track"}]},
        "longBylineText":{"runs":[{"text":"Artist","navigationEndpoint":{"browseEndpoint":{"browseId":"UCartist"}}}]},
        "lengthText":{"simpleText":"3:20"},"thumbnail":{"thumbnails":[{"url":"https://i.ytimg.com/track"}]}}}],
        "continuations":[{"nextRadioContinuationData":{"continuation":"radio-next"}}]}"""
    if (continuation) return """{"continuationContents":{"playlistPanelContinuation":$panel}}"""
    return """{"contents":{"singleColumnMusicWatchNextResultsRenderer":{"tabbedRenderer":{"watchNextTabbedResultsRenderer":{"tabs":[
        {"tabRenderer":{"content":{"musicQueueRenderer":{"content":{"playlistPanelRenderer":$panel}}}}},
        {"tabRenderer":{"endpoint":{"browseEndpoint":{"browseId":"lyrics-id","params":"lyrics-params","browseEndpointContextSupportedConfigs":{
            "browseEndpointContextMusicConfig":{"pageType":"MUSIC_PAGE_TYPE_TRACK_LYRICS"}}}}}},
        {"tabRenderer":{"endpoint":{"browseEndpoint":{"browseId":"related-id","browseEndpointContextSupportedConfigs":{
            "browseEndpointContextMusicConfig":{"pageType":"MUSIC_PAGE_TYPE_TRACK_RELATED"}}}}}}
        ]}}}}}"""
}

class MusicDetailsTest {
    @Test fun queueExposesOnlyItsTracksAndServerAdvertisedTabs() {
        val http = object : HttpClient { override fun execute(request: HttpRequest) = HttpReply(200, musicTestQueue()) }
        val queue = loadMusicQueue("abcdefghijk", http = http).value!!
        assertEquals("lyrics-id", queue.lyricsId)
        assertEquals("lyrics-params", queue.lyricsParams)
        assertEquals("related-id", queue.relatedId)
        assertEquals("radio-next", queue.nextKey)
        assertEquals("abcdefghijk", queue.current!!.videoId)
        assertEquals(200L, queue.current!!.durationSeconds)
        assertEquals(1, queue.items.size)
    }
    @Test fun radioContinuationUsesNextAndRetainsTypedTracks() {
        var query: HttpRequest? = null
        val http = object : HttpClient { override fun execute(request: HttpRequest): HttpReply {
            query = request; return HttpReply(200, musicTestQueue(true))
        } }
        val queue = loadMusicQueue(null, continuation = "previous", http = http).value!!
        assertTrue(query!!.url.startsWith(MUSIC_API + "next"))
        assertEquals("previous", jsonObject(query!!.body)!!.text("continuation"))
        assertEquals("radio-next", queue.nextKey)
    }
    @Test fun lyricsPreserveLineBreaksAndAttributionAndUnavailableIsExplicit() {
        var body = """{"contents":{"sectionListRenderer":{"contents":[{"musicDescriptionShelfRenderer":{
            "description":{"runs":[{"text":"Line one\n"},{"text":"Line two"}]},"footer":{"runs":[{"text":"Source"}]}}}]}}}"""
        val http = object : HttpClient { override fun execute(request: HttpRequest) = HttpReply(200, body) }
        val lyrics = loadMusicLyrics("lyrics-id", http = http).value!!
        assertEquals("Line one\nLine two", lyrics.text)
        assertEquals("Source", lyrics.source)
        body = """{"contents":{"messageRenderer":{"text":{"simpleText":"Unavailable"}}}}"""
        assertEquals("music_lyrics_unavailable", loadMusicLyrics("lyrics-id", http = http).error!!.code)
    }
    @Test fun sessionForwardsLyricParamsAndRepairsIncompleteCueRanges() {
        val http = object : HttpClient {
            override fun execute(request: HttpRequest): HttpReply {
                if (request.url.startsWith(MUSIC_API + "next")) return HttpReply(200, musicTestQueue())
                val body = jsonObject(request.body)!!
                assertEquals("lyrics-id", body.text("browseId"))
                assertEquals("lyrics-params", body.text("params"))
                return HttpReply(200, """{"contents":{"timedLyricsRenderer":{"lyricsData":{"timedLyricsData":[
                    {"lyricLine":"First","cueRange":{"startTimeMilliseconds":"1000","endTimeMilliseconds":500}},
                    {"lyricLine":"Second","cueRange":{"startTimeMilliseconds":2000,"endTimeMilliseconds":"5000"}},
                    {"lyricLine":"Third","cueRange":{"startTimeMilliseconds":4000}}
                ]}}}}""")
            }
        }
        val music = MusicSession(AccountSession(), http)
        val track = music.details("abcdefghijk").value!!
        assertEquals(
            listOf(MusicLyricLine("First", 1000, 2000), MusicLyricLine("Second", 2000, 4000), MusicLyricLine("Third", 4000)),
            music.lyrics(track).value!!.lines,
        )
    }
    @Test fun switchingTheSharedSessionRetiresLyricsAndQueueHandles() {
        val account = AccountSession()
        var calls = 0
        val http = object : HttpClient { override fun execute(request: HttpRequest): HttpReply {
            calls++; return HttpReply(200, musicTestQueue())
        } }
        val music = MusicSession(account, http)
        val track = music.details("abcdefghijk").value!!
        assertEquals(RequestFailure.INVALID, MusicSession(account, http).lyrics(track).error!!.kind)
        account.clear()
        assertEquals(RequestFailure.CANCELLED, music.lyrics(track).error!!.kind)
        assertEquals(RequestFailure.CANCELLED, music.nextQueue(track.next!!).error!!.kind)
        assertEquals(1, calls)
    }
    @Test fun musicPlaybackUsesTheYoutubeEngineWithAudioOnlyAndSharedIdentity() {
        val account = AccountSession(RequestContext(accountId = "owner", webSession = WebSession("SAPISID=shared")))
        val catalog = object : HttpClient { override fun execute(request: HttpRequest) = HttpReply(200, musicTestQueue()) }
        val music = MusicSession(account, catalog)
        val track = music.details("abcdefghijk").value!!
        var calls = 0
        val player = PlaybackSession(object : HttpClient { override fun execute(request: HttpRequest): HttpReply {
            calls++
            return HttpReply(200, """{"streamingData":{"adaptiveFormats":[
                {"itag":140,"mimeType":"audio/mp4; codecs=\"mp4a.40.2\"","bitrate":128000,"url":"https://media/audio"},
                {"itag":137,"mimeType":"video/mp4; codecs=\"avc1.640028\"","height":1080,"url":"https://media/video"}]}}""")
        } })
        val load = music.playback(track, player, PlaybackPreference(audioOnly = false)).value!!
        assertEquals("https://media/audio", load.playback.audioUrl)
        assertNull(load.playback.videoUrl)
        assertTrue(load.source!!.preference.audioOnly)
        assertEquals(account.snapshot(), load.source!!.context)
        assertEquals(1, calls)
        account.clear()
        assertEquals(RequestFailure.CANCELLED, music.playback(track, player).error!!.kind)
        assertEquals(1, calls)
    }
}
