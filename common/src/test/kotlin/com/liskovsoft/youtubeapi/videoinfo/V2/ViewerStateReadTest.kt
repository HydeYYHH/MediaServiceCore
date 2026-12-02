package com.liskovsoft.youtubeapi.videoinfo.V2

import java.net.URLEncoder
import java.net.URLDecoder
import java.util.Base64
import org.junit.Assert.*
import org.junit.Test

class ViewerStateReadTest {
    private val video = "abcdefghijk"
    private val channel = "UCabcdefghijklmnopqrstuv"
    private val context = RequestContext(webSession = WebSession("SAPISID=fixture-token"))
    private fun key(id: String, kind: Int) = URLEncoder.encode(Base64.getEncoder().encodeToString(
        byteArrayOf(18, id.length.toByte()) + id.toByteArray() + byteArrayOf(32, kind.toByte(), 40, 1)), "UTF-8")
    private fun entity(id: String, kind: Int, state: String, type: String = "ENTITY_MUTATION_TYPE_REPLACE", payloadKey: String = key(id, kind)): String {
        val payload = if (kind == 62) "likeStatusEntity" else "subscriptionStateEntity"
        val field = if (kind == 62) "\"likeStatus\":\"$state\"" else "\"subscribed\":$state"
        return """{"entityKey":"${key(id,kind)}","type":"$type","payload":{"$payload":{"key":"$payloadKey",$field}}}"""
    }
    private fun body(vararg mutations: String) = """{"frameworkUpdates":{"entityBatchUpdate":{"mutations":[${mutations.joinToString(",")}]}}}"""
    private class Wire(val body: String, val status: Int = 200) : HttpClient {
        val calls = mutableListOf<HttpRequest>()
        override fun execute(request: HttpRequest): HttpReply { calls += request; return HttpReply(status, body) }
    }
    @Test fun matchingRatingStatesKeepAllThreeMeanings() {
        for (state in listOf("LIKE","DISLIKE","INDIFFERENT"))
            assertEquals(state, loadVideoRatingState(video, context, Wire(body(entity(video,62,state)))).value)
    }
    @Test fun matchingSubscriptionStatesKeepBothMeanings() {
        for (state in listOf(false,true))
            assertEquals(state, loadChannelSubscriptionState(channel, context, Wire(body(entity(channel,51,state.toString())))).value)
    }
    @Test fun unrelatedEntitiesCannotConfirmTheRequestedTarget() {
        assertFalse(loadVideoRatingState(video,context,Wire(body(entity("other_video",62,"LIKE")))).ok)
        assertFalse(loadChannelSubscriptionState(channel,context,Wire(body(entity("UCother",51,"true")))).ok)
    }
    @Test fun aLaterDeleteInvalidatesAnEarlierState() {
        assertFalse(loadVideoRatingState(video,context,Wire(body(entity(video,62,"LIKE"),entity(video,62,"LIKE","ENTITY_MUTATION_TYPE_DELETE")))).ok)
        assertFalse(loadChannelSubscriptionState(channel,context,Wire(body(entity(channel,51,"true"),entity(channel,51,"true","ENTITY_MUTATION_TYPE_DELETE")))).ok)
    }
    @Test fun aMismatchedPayloadKeyCannotGrantState() {
        assertFalse(loadVideoRatingState(video,context,Wire(body(entity(video,62,"LIKE",payloadKey=key("other_video",62))))).ok)
        assertFalse(loadChannelSubscriptionState(channel,context,Wire(body(entity(channel,51,"false",payloadKey=key("UCother",51))))).ok)
    }
    @Test fun missingAndUnknownValuesRemainUnknown() {
        assertFalse(loadVideoRatingState(video,context,Wire("{}")).ok)
        assertFalse(loadVideoRatingState(video,context,Wire(body(entity(video,62,"UNKNOWN")))).ok)
        assertFalse(loadChannelSubscriptionState(channel,context,Wire("{}")).ok)
    }
    @Test fun stateReadsKeepAuthenticationAndReadOnlyRequestBodies() {
        val rating=Wire(body(entity(video,62,"LIKE"))); val subscription=Wire(body(entity(channel,51,"false")))
        assertTrue(loadVideoRatingState(video,context,rating).ok); assertTrue(loadChannelSubscriptionState(channel,context,subscription).ok)
        for (wire in listOf(rating,subscription)) {
            val request=wire.calls.single(); val url=URLDecoder.decode(request.url,"UTF-8")
            assertTrue(url.contains("prettyPrint=false"));assertTrue(url.contains("fields="));assertTrue(url.contains("frameworkUpdates"))
            assertFalse(url.contains("subscribe?"));assertFalse(url.contains("like/"))
            assertTrue(request.headers.keys.any { it.equals("Authorization",true) })
        }
        assertTrue(URLDecoder.decode(rating.calls.single().url,"UTF-8").contains("videoPrimaryInfoRenderer"))
        assertFalse(URLDecoder.decode(subscription.calls.single().url,"UTF-8").contains("twoColumnBrowseResultsRenderer"))
    }
    @Test fun invalidTargetsDoNotStartAnHttpRequest() {
        val wire=Wire("{}");assertFalse(loadVideoRatingState("",context,wire).ok);assertFalse(loadChannelSubscriptionState("",context,wire).ok);assertTrue(wire.calls.isEmpty())
    }
    @Test fun legacyTvTransportAndChannelHeaderStatesRemainReadable() {
        val rating="""{"transportControls":{"transportControlsRenderer":{"likeButton":{"toggleButtonRenderer":{"isToggled":false}},"dislikeButton":{"toggleButtonRenderer":{"isToggled":true}}}}}"""
        assertEquals("DISLIKE",loadVideoRatingState(video,context,Wire(rating)).value)
        val subscribed="""{"header":{"c4TabbedHeaderRenderer":{"channelId":"$channel","subscribeButton":{"subscribeButtonRenderer":{"subscribed":false}}}}}"""
        assertEquals(false,loadChannelSubscriptionState(channel,context,Wire(subscribed)).value)
    }
    @Test fun anHttpFailureDoesNotBecomeAnAbsentViewerState() {
        val wire=Wire("{\"error\":{\"message\":\"Forbidden\"}}",403)
        assertFalse(loadVideoRatingState(video,context,wire).ok);assertFalse(loadChannelSubscriptionState(channel,context,wire).ok)
    }
}
