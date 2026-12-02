package com.liskovsoft.youtubeapi.videoinfo.V2

import org.junit.Assert.*
import org.junit.Test

/** Synthetic purchase data on the existing anonymous reduced badge fixture; no private response. */
class CommentPaidPurchaseTest {
    private fun fixture(name: String = "comment-paid-chip-purchase.json") =
        jsonObject(javaClass.getResource("/fixtures/$name")!!.readText())!!

    private fun changed(root: Json.Obj = fixture(), transform: (Json.Obj) -> Json.Obj): Json.Obj {
        val framework = root.obj("frameworkUpdates")!!
        val batch = framework.obj("entityBatchUpdate")!!
        val mutations = batch.arr("mutations").map { item ->
            val mutation = item as Json.Obj
            if (mutation.text("entityKey") != "surface-paid") item else {
                val payload = mutation.obj("payload")!!
                val surface = payload.obj("commentSurfaceEntityPayload")!!
                Json.Obj(mutation.fields + ("payload" to Json.Obj(payload.fields +
                    ("commentSurfaceEntityPayload" to transform(surface)))))
            }
        }
        return Json.Obj(root.fields + ("frameworkUpdates" to Json.Obj(framework.fields +
            ("entityBatchUpdate" to Json.Obj(batch.fields + ("mutations" to Json.Arr(mutations)))))))
    }

    private fun command(value: Json): Json.Obj = changed { surface ->
        val wrapper = surface.obj("pdgCommentChip")!!
        val chip = wrapper.obj("pdgCommentChipRenderer")!!
        Json.Obj(surface.fields + ("pdgCommentChip" to Json.Obj(wrapper.fields +
            ("pdgCommentChipRenderer" to Json.Obj(chip.fields + ("command" to value))))))
    }
    private fun envelope(body: Json = Json.Obj(emptyMap()), metadata: Json? = null) = Json.Obj(
        linkedMapOf<String, Json>("getPdgBuyFlowCommand" to body).apply { metadata?.let { put("commandMetadata", it) } })
    private fun web(vararg entries: Pair<String, Json>) = Json.Obj(mapOf("webCommandMetadata" to Json.Obj(mapOf(*entries))))
    private fun rejected(value: Json.Obj) = assertFalse(readCommentPage(value).ok)

    @Test fun purchaseDecorationPreservesTheWholePageAndIsNeverACommentCapability() {
        val original = fixture("comment-paid-chip.json")
        val actual = fixture()
        assertEquals(readCommentPage(original).value, readCommentPage(actual).value)
        val projected = ownedCommentResponse(actual)!!.encode()
        assertEquals(ownedCommentResponse(original)!!.encode(), projected)
        for (value in listOf("pdgCommentChip", "getPdgBuyFlowCommand", "synthetic-purchase-params", "synthetic-click"))
            assertFalse(projected.contains(value))
    }

    @Test fun onlyExplicitInertMetadataAndThePdgNamespaceAreAccepted() {
        for (metadata in listOf(Json.Obj(emptyMap()), web(), web("ignoreNavigation" to Json.Bool(true)),
            web("sendPost" to Json.Bool(true), "apiUrl" to Json.Str("/youtubei/v1/pdg/synthetic_buy_flow")),
            web("apiUrl" to Json.Str("https://www.youtube.com/youtubei/v1/pdg/synthetic_buy_flow?prettyPrint=false"))))
            assertTrue(readCommentPage(command(envelope(metadata = metadata))).ok)
    }

    @Test fun aSinglePurchaseCommandCannotCarrySiblingCommentOrOtherActions() {
        for (name in listOf("performCommentActionEndpoint", "createCommentEndpoint", "createReplyEndpoint",
            "deleteCommentCommand", "likeEndpoint", "replyCommand", "watchEndpoint", "innertubeCommand", "commandExecutorCommand"))
            rejected(command(Json.Obj(envelope().fields + (name to Json.Obj(emptyMap())))))
        rejected(command(Json.Obj(envelope().fields + ("trackingParams" to Json.Str("unrecognized-envelope-field")))))
    }

    @Test fun malformedBodiesEnvelopesAndMetadataRemainInvalid() {
        for (value in listOf(Json.Null, Json.Str("opaque"), Json.Arr(emptyList()), Json.Bool(true))) rejected(command(value))
        for (value in listOf(Json.Null, Json.Str("opaque"), Json.Arr(emptyList()))) {
            rejected(command(envelope(body = value))); rejected(command(envelope(metadata = value)))
        }
        rejected(command(Json.Obj(mapOf("clickTrackingParams" to Json.Str("only-tracking")))))
        rejected(command(Json.Obj(envelope().fields + ("clickTrackingParams" to Json.Bool(true)))))
        rejected(command(envelope(metadata = Json.Obj(mapOf("webCommandMetadata" to Json.Str("bad"))))))
        rejected(command(envelope(metadata = web("sendPost" to Json.Bool(false)))))
        rejected(command(envelope(metadata = web("ignoreNavigation" to Json.Str("true")))))
        rejected(command(envelope(metadata = web("url" to Json.Str("/watch?v=synthetic")))))
    }

    @Test fun purchaseMetadataCannotBorrowACommentReadWriteOrExternalRoute() {
        for (route in listOf("/youtubei/v1/next", "/youtubei/v1/comment/perform_comment_action", "/youtubei/v1/like/like",
            "/youtubei/v1/subscription/subscribe", "https://example.test/youtubei/v1/pdg/buy", "//example.test/youtubei/v1/pdg/buy",
            "https://user@www.youtube.com/youtubei/v1/pdg/buy", "/youtubei/v1/pdg/../comment/perform_comment_action",
            "/youtubei/v1/pdg/%62uy", "/youtubei/v1/pdg/buy?token=synthetic", "/youtubei/v1/pdg/buy#fragment"))
            rejected(command(envelope(metadata = web("apiUrl" to Json.Str(route)))))
    }

    @Test fun nestedCommandsAndCommentEntitiesCannotHideInsideTheDiscardedPurchaseBody() {
        for (name in listOf("performCommentActionEndpoint", "createReplyEndpoint", "commentEntityPayload", "commentRenderer",
            "getPdgBuyFlowCommand", "innertubeCommand", "commands", "actions", "commandMetadata")) {
            val nested = Json.Obj(mapOf("data" to Json.Arr(listOf(Json.Obj(mapOf(name to Json.Obj(emptyMap())))))))
            rejected(command(envelope(body = nested)))
        }
    }

    @Test fun theAllowanceCannotEscapeItsBadgeRoleOrCrossTheJoinedSurfaceIdentity() {
        rejected(changed { surface -> Json.Obj(surface.fields + ("key" to Json.Str("surface-plain"))) })
        rejected(changed { surface -> Json.Obj((surface.fields - "pdgCommentChip") + ("command" to envelope())) })
        rejected(changed { surface ->
            val chip = Json.Obj(mapOf("chipText" to Json.Obj(mapOf("getPdgBuyFlowCommand" to Json.Obj(emptyMap())))))
            Json.Obj(surface.fields + ("pdgCommentChip" to Json.Obj(mapOf("pdgCommentChipRenderer" to chip))))
        })
    }

    @Test fun anUnownedMutationCannotDonatePurchaseOrCommentCapabilities() {
        val root = fixture(); val framework = root.obj("frameworkUpdates")!!; val batch = framework.obj("entityBatchUpdate")!!
        val unrelated = Json.Obj(mapOf("entityKey" to Json.Str("unrelated-key"), "payload" to Json.Obj(mapOf(
            "commentSurfaceEntityPayload" to Json.Obj(mapOf("getPdgBuyFlowCommand" to Json.Obj(mapOf(
                "performCommentActionEndpoint" to Json.Obj(mapOf("action" to Json.Str("unrelated-action")))))))))))
        val newBatch = Json.Obj(batch.fields + ("mutations" to Json.Arr(batch.arr("mutations") + unrelated)))
        val newFramework = Json.Obj(framework.fields + ("entityBatchUpdate" to newBatch))
        val expanded = Json.Obj(root.fields + ("frameworkUpdates" to newFramework))
        assertEquals(readCommentPage(root).value, readCommentPage(expanded).value)
        assertFalse(ownedCommentResponse(expanded)!!.encode().contains("unrelated-action"))
    }
}
