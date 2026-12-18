package com.liskovsoft.youtubeapi.videoinfo.V2

import org.junit.Assert.*
import org.junit.Test

/** Sanitized structural regression from three real owned-WL responses captured in865. */
class PlaylistMembershipClassicEmptyStateTest {
    private val target="WL"
    private fun response(headerId:String=target,count:String="No videos",selected:Boolean=true,editable:Boolean=true,
                         extra:String="",message:String="No videos in this playlist yet",recommendation:Boolean=false):String = """{
      "header":{"playlistHeaderRenderer":{"playlistId":"$headerId","isEditable":$editable,"numVideosText":{"runs":[{"text":"$count"}]}}},
      "contents":{"twoColumnBrowseResultsRenderer":{"tabs":[{"tabRenderer":{"selected":$selected,"content":{
        "sectionListRenderer":{"contents":[{"itemSectionRenderer":{"contents":[{"messageRenderer":{"text":{"runs":[{"text":"$message"}]}}}]}}$extra]}}}}]
        ${if(recommendation) ",\"secondaryContents\":{\"playlistVideoRenderer\":{\"videoId\":\"abcdefghijk\"}}" else ""}}}
    }"""
    private fun read(body:String):PlaylistMembershipUpdate {
        val calls=mutableListOf<HttpRequest>()
        val wire=object:HttpClient {
            override fun execute(request:HttpRequest):HttpReply {
                calls+=request;assertFalse("An unknown or empty already-absent list must not mutate",request.url.contains("edit_playlist"))
                return HttpReply(200,if(request.url.contains("get_add_to_playlist")) """{
                  "contents":[{"addToPlaylistRenderer":{"playlists":[{"playlistAddToOptionRenderer":{
                  "playlistId":"WL","title":{"simpleText":"Watch later"},"containsSelectedVideos":"NONE"}}]}}]}""" else body)
            }
        }
        val session=AccountSession(RequestContext(accountId="fixture-owner",webSession=WebSession("SAPISID=fixture")))
        val directory=PlaylistMembershipSession(session,wire).open("abcdefghijk").value!!
        val update=directory.setContains(directory.entries.single(),false).value!!
        assertEquals(3,calls.size);assertFalse(update.submitted)
        return update
    }
    private fun absent(body:String) {
        val value=read(body);assertEquals(PlaylistPresence.ABSENT,value.before);assertEquals(PlaylistPresence.ABSENT,value.after)
        assertEquals(PlaylistMembershipOutcome.ALREADY_MATCHED,value.outcome);assertNull(value.readError)
    }
    private fun unknown(body:String) {
        val value=read(body);assertEquals(PlaylistPresence.UNKNOWN,value.before);assertEquals(PlaylistMembershipOutcome.UNKNOWN,value.outcome)
        assertNotNull(value.readError)
    }
    @Test fun observedOwnedEmptyMessageIsKnownAbsentWithoutAWrite() = absent(response())
    @Test fun explicitZeroCountDoesNotDependOnTheMessageLanguage() = absent(response(count="0 个视频",message="播放列表中还没有视频"))
    @Test fun aRecommendedVideoOutsideTheEmptyCollectionCannotBecomeMembership() = absent(response(recommendation=true))
    @Test fun aDifferentPlaylistHeaderCannotProveTheRequestedCollectionIsEmpty() = unknown(response(headerId="PLother"))
    @Test fun anUnselectedTabCannotProveAbsence() = unknown(response(selected=false))
    @Test fun anUnavailableOrNonEditableCollectionCannotAuthorizeAnEdit() {
        unknown(response(count="8 videos",message="Videos are unavailable"));unknown(response(editable=false))
    }
    @Test fun aSiblingContinuationOrUnknownCardPreventsAnEmptyProof() {
        unknown(response(extra=",{\"continuationItemRenderer\":{\"continuationEndpoint\":{\"continuationCommand\":{\"token\":\"next\"}}}}"))
        unknown(response(extra=",{\"itemSectionRenderer\":{\"contents\":[]}}"))
    }
    @Test fun anAmbiguousCounterIsUnknownRatherThanAnEmptyList() {
        unknown(response(count="0.5 videos"));unknown(response(count="0 of 10 videos"));unknown(response(count=""))
    }
}
