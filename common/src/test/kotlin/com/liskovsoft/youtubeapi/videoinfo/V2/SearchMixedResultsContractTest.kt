package com.liskovsoft.youtubeapi.videoinfo.V2

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SearchMixedResultsContractTest {
    private val correction = """{"didYouMeanRenderer":{
        "didYouMean":{"simpleText":"Did you mean"},
        "correctedQuery":{"simpleText":"corrected"},
        "correctedQueryEndpoint":{"searchEndpoint":{"query":"corrected"}},
        "contents":[{"videoRenderer":{"videoId":"xxxxxxx0001"}}]
    }}"""
    private val movie = """{"movieRenderer":{
        "videoId":"aaaaaaaaaaa","title":{"simpleText":"Fixture movie"},"lengthText":{"simpleText":"1:12:03"},
        "offerButtons":[{"buttonRenderer":{"title":"Offer","command":{"browseEndpoint":{"browseId":"FEoffer"}}}}]
    }}"""
    private val video = """{"videoRenderer":{"videoId":"bbbbbbbbbbb","title":{"simpleText":"Fixture video"}}}"""
    private val next = """{"continuationItemRenderer":{"continuationEndpoint":{
        "commandMetadata":{"webCommandMetadata":{"sendPost":true,"apiUrl":"/youtubei/v1/search"}},
        "continuationCommand":{"token":"fixture-search-next","request":"CONTINUATION_REQUEST_TYPE_SEARCH"}
    }}}"""

    private fun opening(rows: String) = """{"estimatedResults":"12","contents":{"twoColumnSearchResultsRenderer":{
        "primaryContents":{"sectionListRenderer":{"targetId":"search-feed","contents":[
            {"itemSectionRenderer":{"contents":[$rows]}}, $next
        ]}}
    }}}"""

    private fun read(slots: String) = loadSearch("uncorrected", http =
        object : HttpClient { override fun execute(request: HttpRequest) = HttpReply(200, opening(slots)) })

    @Test fun correctionAndMovieCardKeepOwnedVideosAndTheSearchContinuation() {
        val result = read("$correction,$movie,$video")
        assertTrue(result.error?.code, result.ok)
        val page = result.value!!
        assertEquals(listOf("aaaaaaaaaaa", "bbbbbbbbbbb"), page.items.map { it.id })
        assertEquals(listOf("video", "video"), page.items.map { it.kind })
        assertEquals("1:12:03", page.items.first().duration)
        assertTrue(page.actions.isEmpty())
        assertTrue(page.items.first().actions.isEmpty())
        assertEquals("fixture-search-next", page.nextKey)
    }

    @Test fun correctionAloneAndAMovieWithoutIdentityCannotEstablishAnOwnedPage() {
        assertEquals("unknown_search_page", read(correction).error?.code)
        assertEquals("unknown_search_page", read("""{"movieRenderer":{"title":"No video identity"}},$video""").error?.code)
    }
}
