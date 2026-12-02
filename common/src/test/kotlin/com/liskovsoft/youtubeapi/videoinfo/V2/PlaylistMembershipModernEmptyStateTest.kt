package com.liskovsoft.youtubeapi.videoinfo.V2

import org.junit.Assert.*
import org.junit.Test

class PlaylistMembershipModernEmptyStateTest {
    private val target = "PLowned"
    private val video = "jNQXAC9IVRw"
    private val context = RequestContext(accountId="fixture", webSession=WebSession("SAPISID=fixture"), generation=8)
    private fun page(count: String="No videos", addTarget: String?=target, extra: Boolean=false,
        secondTab: Boolean=false, continuation: Boolean=false, conflict: Boolean=false): String {
        val button = addTarget?.let { """{"buttonViewModel":{"iconName":"ADD","onTap":{"innertubeCommand":{"signalServiceEndpoint":{"actions":[{"openOnePickAddVideoModalCommand":{"listId":"$it"}}]}}}}}""" }.orEmpty()
        val message = """{"messageRenderer":{"text":{"simpleText":"No videos in this playlist yet"}}}"""
        val section = """{"sectionListRenderer":{"contents":[{"itemSectionRenderer":{"contents":[$message${if(extra) ",$message" else ""}]}}]${if(continuation) ",\"continuations\":[]" else ""}}}"""
        val conflictPart = if(conflict) """,{"text":{"content":"1 video"}}""" else ""
        val tab = """{"tabRenderer":{"selected":true,"endpoint":{"browseEndpoint":{"browseId":"VL$target"}},"content":$section}}"""
        return """{"metadata":{"playlistMetadataRenderer":{"title":"Owned"}},"header":{"pageHeaderRenderer":{"pageTitle":"Owned","content":{"pageHeaderViewModel":{"metadata":{"contentMetadataViewModel":{"metadataRows":[{"metadataParts":[{"text":{"content":"Playlist"}},{"text":{"content":"Private"}},{"text":{"content":"$count"}},{"text":{"content":"No views"}}$conflictPart]}]}},"actions":{"flexibleActionsViewModel":{"actionsRows":[{"actions":[$button]}]}}}}}},"contents":{"twoColumnBrowseResultsRenderer":{"tabs":[$tab${if(secondTab) ",$tab" else ""}]}}}"""
    }
    private fun read(body: String): ReadResult<PlaylistPresence> = loadPlaylistMembership(target, video, context,
        object:HttpClient { override fun execute(request:HttpRequest)=HttpReply(200,body) })
    private fun unknown(body: String) { val result=read(body);assertFalse(result.ok);assertNull(result.value) }

    @Test fun observedOwnedModernEmptyPlaylistProvesAbsence() { assertEquals(PlaylistPresence.ABSENT,read(page()).value) }
    @Test fun explicitNumericZeroVideosAlsoProvesAbsence() { assertEquals(PlaylistPresence.ABSENT,read(page(count="0 videos")).value) }
    @Test fun anAlreadyAbsentDirectoryDoesNotSubmitRemoval() {
        var edits=0
        val http=object:HttpClient {
            override fun execute(request:HttpRequest):HttpReply {
                if(request.url.contains("get_add_to_playlist")) return HttpReply(200,"""{"contents":[{"addToPlaylistRenderer":{"playlists":[{"playlistAddToOptionRenderer":{"playlistId":"$target","containsSelectedVideos":"NONE"}}]}}]}""")
                if(request.url.contains("edit_playlist")) { edits++;error("No removal is allowed for a verified absent item") }
                return HttpReply(200,page())
            }
        }
        val directory=PlaylistMembershipSession(AccountSession(context),http).open(video).value!!
        val result=directory.setContains(directory.entries.single(),false).value!!
        assertEquals(PlaylistMembershipOutcome.ALREADY_MATCHED,result.outcome);assertEquals(0,edits);assertFalse(result.submitted)
    }
    @Test fun anotherPlaylistsAddCommandCannotProveAbsence() { unknown(page(addTarget="PLforeign")) }
    @Test fun zeroViewsCannotBeMistakenForZeroVideos() { unknown(page(count="No views")) }
    @Test fun missingOwnedEditCapabilityStaysUnknown() { unknown(page(addTarget=null)) }
    @Test fun anotherPrimaryContentItemStaysUnknown() { unknown(page(extra=true)) }
    @Test fun multipleSelectedTabsStayUnknown() { unknown(page(secondTab=true)) }
    @Test fun nonterminalSectionStaysUnknown() { unknown(page(continuation=true)) }
    @Test fun contradictoryPositiveVideoCountStaysUnknown() { unknown(page(conflict=true)) }
}
