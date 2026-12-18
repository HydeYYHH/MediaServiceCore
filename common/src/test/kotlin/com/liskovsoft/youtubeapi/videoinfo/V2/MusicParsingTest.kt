package com.liskovsoft.youtubeapi.videoinfo.V2

import org.junit.Assert.*
import org.junit.Test

internal fun musicTestTrack(id: String = "abcdefghijk", title: String = "Song") = """{"musicResponsiveListItemRenderer":{
    "playlistItemData":{"videoId":"$id","playlistSetVideoId":"set-id"},
    "flexColumns":[{"musicResponsiveListItemFlexColumnRenderer":{"text":{"runs":[{"text":"$title"}]}}},
    {"musicResponsiveListItemFlexColumnRenderer":{"text":{"runs":[{"text":"Artist","navigationEndpoint":{"browseEndpoint":{"browseId":"UCartist"}}},
    {"text":" • "},{"text":"Album","navigationEndpoint":{"browseEndpoint":{"browseId":"MPREalbum"}}}]}}}],
    "fixedColumns":[{"musicResponsiveListItemFixedColumnRenderer":{"text":{"runs":[{"text":"3:42"}]}}}],
    "thumbnail":{"musicThumbnailRenderer":{"thumbnail":{"thumbnails":[{"url":"https://lh3.googleusercontent.com/art"}]}}},
    "badges":[{"musicInlineBadgeRenderer":{"icon":{"iconType":"MUSIC_EXPLICIT_BADGE"}}}],
    "menu":{"fake":{"musicResponsiveListItemRenderer":{"playlistItemData":{"videoId":"menu-only"},"title":{"simpleText":"Hidden"}}}}
}}"""
internal fun musicTestPage(items: String = musicTestTrack(), token: String? = "next") = """{"contents":{
    "singleColumnBrowseResultsRenderer":{"tabs":[{"tabRenderer":{"selected":true,"content":{
    "sectionListRenderer":{"contents":[{"musicShelfRenderer":{"title":{"runs":[{"text":"Songs"}]},"contents":[$items]
    ${token?.let { ",\"continuations\":[{\"nextContinuationData\":{\"continuation\":\"$it\"}}]" }.orEmpty()}}}]}}}}]}}}"""

class MusicParsingTest {
    @Test fun parsesTrackMetadataWithoutWalkingIntoMenus() {
        val page = readMusicPage(jsonObject(musicTestPage())!!).value!!
        assertEquals(1, page.items.size)
        val track = page.items.single()
        assertEquals(MusicItemKind.SONG, track.kind)
        assertEquals("abcdefghijk", track.videoId)
        assertEquals("Song", track.title)
        assertEquals("UCartist", track.artists.single().browseId)
        assertEquals("MPREalbum", track.album!!.browseId)
        assertEquals(222L, track.durationSeconds)
        assertEquals("set-id", track.setVideoId)
        assertTrue(track.explicit)
        assertEquals("https://lh3.googleusercontent.com/art", track.thumbnail)
        assertEquals("next", page.nextKey)
    }
    @Test fun continuationSupportsBothMusicAndCommandEnvelopes() {
        val body = """{"continuationContents":{"musicShelfContinuation":{"contents":[${musicTestTrack()}],"continuations":[{"nextContinuationData":{"continuation":"second"}}]}}}"""
        val page = readMusicPage(jsonObject(body)!!, true).value!!
        assertEquals(1, page.items.size)
        assertEquals("second", page.nextKey)
        val command = """{"onResponseReceivedActions":[{"appendContinuationItemsAction":{"continuationItems":[${musicTestTrack()}]}}]}"""
        assertEquals(1, readMusicPage(jsonObject(command)!!, true).value!!.items.size)
    }
    @Test fun shelfTokensCannotReplaceTheHomeFeedCursor() {
        val shelf = """{"musicShelfRenderer":{"contents":[${musicTestTrack()}],"continuations":[{"nextContinuationData":{"continuation":"shelf"}}]}}"""
        val root = jsonObject("""{"contents":{"singleColumnBrowseResultsRenderer":{"tabs":[{"tabRenderer":{"content":{"sectionListRenderer":{
            "contents":[$shelf,$shelf],"continuations":[{"nextContinuationData":{"continuation":"home"}}]}}}}]}}}""")!!
        val page = readMusicPage(root).value!!
        assertEquals("home", page.nextKey)
        assertEquals(listOf("shelf", "shelf"), page.sections.map { it.nextKey })
    }
    @Test fun doesNotFlattenTheUnselectedTabOrInventSuccessForUnknownResponses() {
        val original = jsonObject(musicTestPage())!!
        val column = original.path("contents", "singleColumnBrowseResultsRenderer")!!
        val root = Json.Obj(mapOf("contents" to Json.Obj(mapOf("singleColumnBrowseResultsRenderer" to
            Json.Obj(mapOf("tabs" to Json.Arr(column.arr("tabs") + jsonObject("""{"tabRenderer":{"content":{"sectionListRenderer":{"contents":[${musicTestTrack("hidden", "Hidden")}]}}}}""")!!)))))))
        assertEquals(listOf("Song"), readMusicPage(root).value!!.items.map { it.title })
        for (body in listOf("{}", "{\"items\":[]}", "{\"continuationContents\":{\"unknown\":{\"contents\":[]}}}"))
            assertEquals(RequestFailure.PARSE, readMusicPage(jsonObject(body)!!, body.contains("continuation")).error!!.kind)
    }
    @Test fun emptyKnownShelfAndMetadataContinuationEndAreValid() {
        assertTrue(readMusicPage(jsonObject(musicTestPage("", null))!!).ok)
        assertTrue(readMusicPage(jsonObject("""{"responseContext":{}}""")!!, true).ok)
    }
    @Test fun twoColumnAlbumRetainsHeaderAndTracks() {
        val root = jsonObject("""{"header":{"musicDetailHeaderRenderer":{"title":{"runs":[{"text":"Album"}]}}},"contents":{
            "twoColumnBrowseResultsRenderer":{"tabs":[{"tabRenderer":{"content":{"sectionListRenderer":{"contents":[]}}}}],
            "secondaryContents":{"sectionListRenderer":{"contents":[{"musicPlaylistShelfRenderer":{"contents":[${musicTestTrack()}]}}]}}}}}""")!!
        val page = readMusicPage(root).value!!
        assertEquals("Album", page.header!!.title)
        assertEquals(1, page.items.size)
    }
    @Test fun unlinkedArtistsAndUnavailableRowsKeepTheirMetadata() {
        val track = musicTestTrack().replace(
            "\"navigationEndpoint\":{\"browseEndpoint\":{\"browseId\":\"UCartist\"}}", "\"unlinked\":true")
        assertEquals(listOf(MusicLink("Artist", null)), readMusicPage(jsonObject(musicTestPage(track))!!).value!!.items.single().artists)
        val unavailable = """{"musicResponsiveListItemRenderer":{"title":{"simpleText":"Removed song"},
            "musicItemRendererDisplayPolicy":"MUSIC_ITEM_RENDERER_DISPLAY_POLICY_GREY_OUT"}}"""
        val row = readMusicPage(jsonObject(musicTestPage(unavailable))!!).value!!.items.single()
        assertFalse(row.available)
        assertNull(row.videoId)
        assertEquals(MusicItemKind.SONG, row.kind)
    }
}
