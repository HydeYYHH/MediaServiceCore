package com.liskovsoft.youtubeapi.videoinfo.V2

import org.junit.Assert.*
import org.junit.Test

/** Structure reduced from a public WEB /next response captured 2026-11-30.
 * All video IDs, counts and opaque continuation values are synthetic.
 */
class CommentsPanelTitleSortTest {
    @Test fun theOwnedPanelTitleMenuSuppliesTopAndNewestWithoutReadingTheDefaultPage() {
        for ((index, expected) in listOf(0 to "top", 1 to "newest")) {
            val wire = Wire()
            val thread = wire.open()
            val page = thread.load(index).value!!
            assertEquals(expected, page.comments.single().content.id)
            assertEquals(listOf("Top comments", "Newest first"), page.sortOrders.map { it.title })
            assertTrue(page.sortOrders[index].selected)
            assertEquals(listOf("opening", "$expected-order"), wire.reads)
            val continued = thread.next(page.next!!).value!!
            assertEquals("$expected-next-row", continued.comments.single().content.id)
            assertEquals("$expected-next", wire.reads.last())
        }
    }

    @Test fun sortingRetiresThePreviousPagesCursorWithoutIssuingAnotherRead() {
        val wire = Wire()
        val thread = wire.open()
        val top = thread.load(0).value!!
        val newest = thread.sort(top.sortOrders[1]).value!!
        assertEquals("newest", newest.comments.single().content.id)
        val count = wire.reads.size
        assertEquals("discussion_page_changed", thread.next(top.next!!).error?.code)
        assertEquals(count, wire.reads.size)
    }

    @Test fun anUnrelatedPanelsTitleMenuCannotSupplyCommentSorting() {
        val wire = Wire(opening().replace("\"panelIdentifier\": \"engagement-panel-comments-section\"",
            "\"panelIdentifier\": \"engagement-panel-related-videos\""))
        val page = wire.open().load(1).value!!
        assertTrue(page.sortOrders.isEmpty())
        assertEquals(listOf("opening", "inline-root"), wire.reads)
    }

    @Test fun recommendationAndOtherMenusCannotOverrideTheOwnedSortMenu() {
        val root = jsonObject(opening())!!
        val foreign = jsonObject("""{"sortFilterSubMenuRenderer":{"subMenuItems":[{"title":"Unrelated",
            "serviceEndpoint":{"continuationCommand":{"token":"unrelated-token"}}}]}}""")!!
        val injected = Json.Obj(root.fields + ("secondaryResults" to foreign) + ("menu" to foreign))
        val wire = Wire(injected.encode())
        val page = wire.open().load(1).value!!
        assertEquals("newest", page.comments.single().content.id)
        assertEquals(listOf("Top comments", "Newest first"), page.sortOrders.map { it.title })
        assertFalse("unrelated-token" in wire.reads)
    }

    @Test fun aForeignSortEndpointInTheOwnedHeaderCannotReceiveARead() {
        val wire = Wire(opening().replace("\"sendPost\": true, \"apiUrl\": \"/youtubei/v1/next\"",
            "\"sendPost\": true, \"apiUrl\": \"https://unrelated.invalid/youtubei/v1/next\""))
        assertFalse(DiscussionSession(wire.session, wire).openVideo(VIDEO).ok)
        assertEquals(listOf("opening"), wire.reads)
    }

    @Test fun conflictingMenusOnTheSameOwnedPanelAreRejectedInsteadOfMerged() {
        val root = jsonObject(opening())!!
        val wrapper = root.arr("engagementPanels").single() as Json.Obj
        val panel = wrapper.obj("engagementPanelSectionListRenderer")!!
        val panelHeader = panel.obj("header")!!
        val other = jsonObject("""{"sortFilterSubMenuRenderer":{"subMenuItems":[{"title":"Conflicting",
            "serviceEndpoint":{"continuationCommand":{"token":"conflicting-order"}}}]}}""")!!
        val replacedHeader = Json.Obj(panelHeader.fields + ("commentsHeaderRenderer" to other))
        val replacedPanel = Json.Obj(panel.fields + ("header" to replacedHeader))
        val replacedWrapper = Json.Obj(wrapper.fields + ("engagementPanelSectionListRenderer" to replacedPanel))
        val replacedRoot = Json.Obj(root.fields + ("engagementPanels" to Json.Arr(listOf(replacedWrapper))))
        val wire = Wire(replacedRoot.encode())
        assertFalse(DiscussionSession(wire.session, wire).openVideo(VIDEO).ok)
        assertEquals(listOf("opening"), wire.reads)
    }

    private class Wire(private val initial: String = opening()) : HttpClient {
        val session = AccountSession()
        val reads = mutableListOf<String>()
        fun open() = DiscussionSession(session, this).openVideo(VIDEO).value!!
        override fun execute(request: HttpRequest): HttpReply {
            assertEquals(YOUTUBE_API + "next?prettyPrint=false", request.url)
            val body = jsonObject(request.body)!!
            val key = body.text("continuation") ?: "opening"
            reads += key
            val content = when (key) {
                "opening" -> initial
                "top-order" -> page("top", "top-next")
                "newest-order" -> page("newest", "newest-next")
                "top-next" -> page("top-next-row")
                "newest-next" -> page("newest-next-row")
                "panel-root", "inline-root" -> page("default")
                else -> error("Unexpected continuation")
            }
            return HttpReply(200, content)
        }
    }

    private companion object {
        const val VIDEO = "abcdefghijk"
        fun opening() = checkNotNull(CommentsPanelTitleSortTest::class.java.getResourceAsStream(
            "/fixtures/comments-panel-title-sort-opening.json")).bufferedReader().use { it.readText() }
        fun page(id: String, next: String? = null): String {
            val continuation = next?.let { """,{"continuationItemRenderer":{"continuationEndpoint":{
                "commandMetadata":{"webCommandMetadata":{"apiUrl":"/youtubei/v1/next"}},
                "continuationCommand":{"token":"$it"}}}}""" }.orEmpty()
            return """{"continuationContents":{"itemSectionContinuation":{"contents":[
                {"commentRenderer":{"commentId":"$id","contentText":{"simpleText":"Comment"}}}$continuation
                ]}}}"""
        }
    }
}
