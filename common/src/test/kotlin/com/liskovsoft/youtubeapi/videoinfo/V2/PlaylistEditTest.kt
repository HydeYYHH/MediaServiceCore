package com.liskovsoft.youtubeapi.videoinfo.V2

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PlaylistEditTest {
    private val choices = """
        {"contents":[{"addToPlaylistRenderer":{"playlists":[
          {"playlistAddToOptionRenderer":{"playlistId":"PLone","title":{"simpleText":"Later"},"containsSelectedVideos":"ALL"}},
          {"playlistAddToOptionRenderer":{"playlistId":"PLtwo","title":{"runs":[{"text":"My "},{"text":"list"}]},"containsSelectedVideos":"NONE"}}
        ]}}]}
    """

    @Test
    fun readsPlaylistChoices() {
        val query = playlistChoicesQuery("dQw4w9WgXcQ", "visitor-1")
        assertTrue(query.url.contains("/playlist/get_add_to_playlist"))
        assertTrue(query.body.contains("\"videoIds\":[\"dQw4w9WgXcQ\"]"))
        assertEquals("visitor-1", query.headers["X-Goog-Visitor-Id"])
        val parsed = playlistChoices(choices)
        assertEquals(2, parsed.size)
        assertEquals("PLone", parsed[0].id)
        assertEquals("Later", parsed[0].title)
        assertTrue(parsed[0].contains)
        assertEquals("PLtwo", parsed[1].id)
        assertEquals("My list", parsed[1].title)
        assertFalse(parsed[1].contains)
    }

    @Test
    fun badVideoIdProducesEmptyChoicesQuery() {
        assertTrue(playlistChoicesQuery("bad id", null).url.isEmpty())
    }
}
