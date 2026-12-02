package com.liskovsoft.youtubeapi.videoinfo.V2

import org.junit.Assert.*
import org.junit.Test

/** Reduced from fDjbYXl-jXo's public WEB comments response, 2026-11-30; all content and keys replaced. */
class CommentPaidChipTest {
    private fun fixture() = javaClass.getResource("/fixtures/comment-paid-chip.json")!!.readText()
    private fun parsed(body: String) = readCommentPage(jsonObject(body)!!)

    @Test fun paidDecorationDoesNotDiscardCommentsOrTheirExistingFields() {
        val body = fixture()
        val expected = commentPage(body)
        val page = parsed(body).value!!
        assertEquals(expected.comments, page.comments)
        assertEquals(listOf("paid", "plain"), page.comments.map { it.id })
        val paid = page.comments.first()
        assertEquals("Synthetic paid comment", paid.text)
        assertEquals("Paid author", paid.author)
        assertEquals("UCpaid", paid.authorId)
        assertEquals("https://images.example.test/paid", paid.authorPhoto)
        assertEquals("7", paid.likeCount)
        assertEquals("2", paid.replyCount)
        assertEquals("paid-replies", paid.replyKey)
        assertNull(paid.likeKey); assertNull(paid.deleteKey); assertNull(paid.replyCreateKey)
        assertFalse(ownedCommentResponse(jsonObject(body)!!)!!.encode().contains("pdgCommentChip"))
    }

    @Test fun iconAllowanceIsConfinedToTheKnownBadgeRole() {
        assertFalse(parsed(fixture().replace("\"pdgCommentChip\":", "\"unrecognizedBadge\":")).ok)
        assertFalse(parsed(fixture().replace("\"content\": {\"content\": \"Synthetic plain comment\"}",
            "\"content\": {\"content\": \"Synthetic plain comment\", \"iconType\": \"DELETE\"}")).ok)
    }

    @Test fun aBadgeCannotContainExecutableCommandsOrCommentEntities() {
        for (name in listOf("innertubeCommand", "watchEndpoint", "performCommentActionEndpoint", "continuationCommand", "commentRenderer")) {
            val body = fixture().replace("\"simpleText\": \"Thanks\"", "\"simpleText\": \"Thanks\", \"$name\": {}")
            assertFalse(name, parsed(body).ok)
        }
    }

    @Test fun unknownBadgeRenderersAndMalformedIconsStayRejected() {
        assertFalse(parsed(fixture().replace("\"pdgCommentChipRenderer\"", "\"unknownChipRenderer\"")).ok)
        assertFalse(parsed(fixture().replace("\"chipIcon\": {\"iconType\": \"PAID_DIGITAL_GOODS\"}", "\"chipIcon\": \"not-an-icon\"")).ok)
        assertFalse(parsed(fixture().replace("\"iconType\": \"PAID_DIGITAL_GOODS\"", "\"iconType\": \"PAID_DIGITAL_GOODS\", \"onTap\": {} ")).ok)
    }

    @Test fun thePaidBadgeDoesNotRelaxEntityOwnershipOrMissingEntityChecks() {
        assertFalse(parsed(fixture().replace("\"key\": \"surface-paid\"", "\"key\": \"different-surface\"")).ok)
        assertFalse(parsed(fixture().replace("\"entityKey\": \"comment-paid\"", "\"entityKey\": \"unrelated-comment\"")).ok)
        val page = parsed(fixture().replace("\"surface-plain\"", "\"surface-without-badge\"")).value!!
        assertEquals("Synthetic plain comment", page.comments[1].text)
        assertNull(page.comments[1].likeKey)
        assertNull(page.comments[1].deleteKey)
    }

    @Test fun explicitNullOrAbsentBadgesKeepTheRegularContentPath() {
        val root = jsonObject(fixture())!!
        val framework = root.obj("frameworkUpdates")!!
        val batch = framework.obj("entityBatchUpdate")!!
        val mutations = batch.arr("mutations")
        val paid = mutations.mapNotNull { it as? Json.Obj }.single { it.text("entityKey") == "surface-paid" }
        val payload = paid.obj("payload")!!
        val surface = payload.obj("commentSurfaceEntityPayload")!!
        for (replacement in listOf(Json.Obj(surface.fields + ("pdgCommentChip" to Json.Null)), Json.Obj(surface.fields - "pdgCommentChip"))) {
            val replaced = Json.Obj(paid.fields + ("payload" to Json.Obj(payload.fields + ("commentSurfaceEntityPayload" to replacement))))
            val newBatch = Json.Obj(batch.fields + ("mutations" to Json.Arr(mutations.map { if (it === paid) replaced else it })))
            val newRoot = Json.Obj(root.fields + ("frameworkUpdates" to Json.Obj(framework.fields + ("entityBatchUpdate" to newBatch))))
            assertEquals(2, readCommentPage(newRoot).value!!.comments.size)
        }
    }

    @Test fun knownEmptyAndDisabledCommentPagesRemainDistinctSuccessfulReads() {
        val empty = parsed("""{"continuationContents":{"itemSectionContinuation":{"contents":[]}}}""").value!!
        assertTrue(empty.comments.isEmpty())
        assertFalse(empty.turnedOff)
        val disabled = parsed("""{"continuationContents":{"itemSectionContinuation":{"contents":[
            {"messageRenderer":{"text":{"simpleText":"Comments are turned off"}}}]}}}""").value!!
        assertTrue(disabled.comments.isEmpty())
        assertTrue(disabled.turnedOff)
    }
}
