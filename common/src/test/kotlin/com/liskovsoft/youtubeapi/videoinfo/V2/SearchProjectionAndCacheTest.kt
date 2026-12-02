package com.liskovsoft.youtubeapi.videoinfo.V2

import java.util.concurrent.atomic.AtomicInteger
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SearchProjectionAndCacheTest {

    @Test
    fun signedInLiveHonorsVisionOsLiveFirstWithoutBreakingDefaultOrder() {
        val defaultQueues = PlayerClientQueues()
        val signedInLive = ClientQueueKey(SignIn.SIGNED_IN, PlaybackForm.LIVE)
        assertEquals(PlayerClient.WEB, defaultQueues.order(signedInLive).first())
        assertFalse(PlayerClient.VISIONOS in defaultQueues.order(signedInLive))

        val fastQueues = PlayerClientQueues(vodFirst = PlayerClient.VISIONOS, liveFirst = PlayerClient.VISIONOS)
        assertEquals(PlayerClient.VISIONOS, fastQueues.order(signedInLive).first())
        assertTrue(PlayerClient.WEB in fastQueues.order(signedInLive))
        assertTrue(PlayerClient.WEB_SAFARI in fastQueues.order(signedInLive))
    }

    @Test
    fun jsonReaderSkipsDeadKeysLosslesslyAcrossNestedStructures() {
        val sample = """{
            "title":"Hello",
            "loggingDirectives":{"trackingParams":"abc\"escaped\\","visibility":{"types":"12"},"arr":[1,true,false,null,{"nested":[]}]},
            "playerAds":[{"a":1},{"b":[2,3]}],
            "veType":12345,
            "nested":{"keep":true,"serializedShareEntity":"xyz","loggingExpectations":{"foo":"bar"},"items":[1,2]}
        }"""
        val pruned = innertubeJsonObject(sample)!!
        assertEquals("Hello", pruned.text("title"))
        assertFalse("loggingDirectives" in pruned.fields)
        assertFalse("playerAds" in pruned.fields)
        assertFalse("veType" in pruned.fields)
        val nested = pruned.obj("nested")!!
        assertEquals(true, nested.bool("keep"))
        assertFalse("serializedShareEntity" in nested.fields)
        assertFalse("loggingExpectations" in nested.fields)
        assertEquals(2, nested.arr("items").size)
        // Generic jsonValue retains everything when skipKeys is empty
        val full = jsonValue(sample) as Json.Obj
        assertTrue("loggingDirectives" in full.fields)
    }

    @Test
    fun encodeSearchFilterParamsRoundTripsAllDimensions() {
        assertNull(encodeSearchFilterParams(SearchFilterState()))
        val states = listOf(
            SearchFilterState(type = SearchFilterType.VIDEO, uploaded = SearchFilterDate.THIS_WEEK),
            SearchFilterState(duration = SearchFilterDuration.OVER_TWENTY_MINUTES, order = SearchFilterOrder.POPULARITY),
            SearchFilterState(
                type = SearchFilterType.VIDEO,
                uploaded = SearchFilterDate.TODAY,
                duration = SearchFilterDuration.UNDER_THREE_MINUTES,
                features = setOf(SearchFilterFeature.LIVE, SearchFilterFeature.HD, SearchFilterFeature.FOUR_K, SearchFilterFeature.HDR),
                order = SearchFilterOrder.POPULARITY,
            ),
            SearchFilterState(type = SearchFilterType.CHANNEL),
            SearchFilterState(type = SearchFilterType.PLAYLIST, features = setOf(SearchFilterFeature.SUBTITLES)),
        )
        for (state in states) {
            val encoded = encodeSearchFilterParams(state)
            assertNotNull("Expected non-null encoded params for $state", encoded)
            assertEquals(state, searchFilterState(encoded))
        }
    }

    @Test
    fun accountSessionOptimisticInstallPreservesGenerationWhenValidatedIdentityMatches() {
        val session = AccountSession()
        val optimistic = session.installOptimistic(WebSession("SAPISID=abc", 0), "owner", null)
        assertTrue(optimistic.signedIn)
        assertEquals("owner", optimistic.accountId)
        val optimisticGen = optimistic.generation

        val ownerJson = """{"accountItem":{"accountId":"owner","accountName":{"simpleText":"Owner"},"isSelected":true}}"""
        val http = object : HttpClient {
            override fun execute(request: HttpRequest): HttpReply =
                HttpReply(200, """{"items":[$ownerJson]}""")
        }
        val validated = session.update(WebSession("SAPISID=abc", 0), http)
        assertTrue(validated.ok)
        assertEquals(optimisticGen, validated.value!!.generation)
        assertEquals(1, session.accounts().size)
    }

    @Test
    fun mwebSearchAndWatchParsersExtractMobileRenderers() {
        val mwebSearchJson = """{
            "contents":{"sectionListRenderer":{"contents":[{"itemSectionRenderer":{"contents":[
                {"videoWithContextRenderer":{
                    "videoId":"dQw4w9WgXcQ",
                    "headline":{"runs":[{"text":"Never Gonna Give You Up"}]},
                    "shortBylineText":{"runs":[{"text":"Rick Astley"}]},
                    "shortViewCountText":{"runs":[{"text":"1.5B views"}]},
                    "thumbnail":{"thumbnails":[{"url":"https://i.ytimg.com/vi/dQw4w9WgXcQ/hqdefault.jpg"}]}
                }}
            ]}}]}},
            "estimatedResults":"100"
        }"""
        val mwebWatchJson = """{
            "contents":{"singleColumnWatchNextResults":{"results":{"results":{"contents":[
                {"slimVideoMetadataSectionRenderer":{"contents":[
                    {"videoMetadataViewModel":{"title":{"content":"Sample MWEB Title"}}},
                    {"slimOwnerRenderer":{
                        "title":{"runs":[{"text":"Sample Channel"}]},
                        "navigationEndpoint":{"browseEndpoint":{"browseId":"UC1234567890123456789012"}}
                    }}
                ]}},
                {"itemSectionRenderer":{"contents":[
                    {"videoWithContextRenderer":{
                        "videoId":"abcdefghijk",
                        "headline":{"runs":[{"text":"Related Video"}]},
                        "shortBylineText":{"runs":[{"text":"Related Author"}]},
                        "thumbnail":{"thumbnails":[{"url":"https://i.ytimg.com/vi/abcdefghijk/hqdefault.jpg"}]}
                    }}
                ]}}
            ]}}}}
        }"""
        val calls = AtomicInteger()
        val searchHttp = object : HttpClient {
            override fun execute(request: HttpRequest): HttpReply {
                calls.incrementAndGet()
                assertEquals("1", request.headers["X-Youtube-Client-Name"])
                assertTrue("loadSearchLight should project WEB fields", request.url.contains("fields="))
                return HttpReply(200, mwebSearchJson)
            }
        }
        val search = loadSearchLight("rick", http = searchHttp)
        assertTrue(search.ok)
        assertEquals(1, calls.get())
        assertEquals("dQw4w9WgXcQ", search.value!!.items.single().id)
        assertEquals("Never Gonna Give You Up", search.value!!.items.single().title)

        val watchHttp = object : HttpClient {
            override fun execute(request: HttpRequest): HttpReply {
                assertEquals("2", request.headers["X-Youtube-Client-Name"])
                assertTrue("Anonymous MWEB watch should project fields", request.url.contains("fields="))
                return HttpReply(200, mwebWatchJson)
            }
        }
        val watch = loadWatchLight("dQw4w9WgXcQ", http = watchHttp)
        assertTrue(watch.ok)
        assertEquals("Sample MWEB Title", watch.value!!.title)
        assertEquals("Sample Channel", watch.value!!.author)
        assertEquals("UC1234567890123456789012", watch.value!!.channelId)
        assertEquals("abcdefghijk", watch.value!!.related.single().id)
    }

    @Test
    fun loadPlayerUsesFieldsProjectionAndKeepsPrimaryClientPriority() {
        val playableJson = """{
            "playabilityStatus":{"status":"OK"},
            "videoDetails":{"videoId":"dQw4w9WgXcQ","title":"Test","author":"Author","lengthSeconds":"120"},
            "streamingData":{"expiresInSeconds":"21600","adaptiveFormats":[
                {"itag":18,"mimeType":"video/mp4; codecs=\"avc1.42001E\"","url":"https://rr1.googlevideo.com/videoplayback?id=1","height":360,"bitrate":500000},
                {"itag":140,"mimeType":"audio/mp4; codecs=\"mp4a.40.2\"","url":"https://rr1.googlevideo.com/videoplayback?id=2","bitrate":128000}
            ]}
        }"""
        val clientsSeen = mutableListOf<String?>()
        val http = object : HttpClient {
            override fun execute(request: HttpRequest): HttpReply {
                assertTrue("Player request should include fields projection", request.url.contains("fields="))
                clientsSeen += request.headers["X-Youtube-Client-Name"]
                return HttpReply(200, playableJson)
            }
        }
        val result = loadPlayer(
            videoId = "dQw4w9WgXcQ",
            context = RequestContext(),
            http = http,
            queues = PlayerClientQueues(vodFirst = PlayerClient.VISIONOS),
        )
        assertTrue("Expected player load to succeed: ${result.error}", result.ok)
        assertEquals(PlayerClient.VISIONOS, result.value!!.client)
        assertEquals(listOf("101"), clientsSeen)
    }

    @Test
    fun compactJsonMapPreservesOrderEqualityAndOverflowUpgrade() {
        val map = CompactJsonMap()
        val updated = Json.Str("updated")
        for (idx in 1..6) map.putKeyValue("k$idx", Json.Num(idx.toString()))
        map.putKeyValue("k3", updated)
        assertEquals(6, map.size)
        assertEquals("updated", (map["k3"] as Json.Str).value)
        assertEquals(listOf("k1", "k2", "k3", "k4", "k5", "k6"), map.keys.toList())

        // Cross > 8 entry overflow threshold into LinkedHashMap seamlessly
        for (idx in 7..12) map.putKeyValue("k$idx", Json.Num(idx.toString()))
        assertEquals(12, map.size)
        assertEquals("12", (map["k12"] as Json.Num).text)
        assertEquals((1..12).map { "k$it" }, map.keys.toList())
        val expectedEncoded = (1..12).associate { idx ->
            "k$idx" to if (idx == 3) "\"updated\"" else idx.toString()
        }
        assertEquals(expectedEncoded, map.mapValues { it.value.encode() })
    }

    @Test
    fun signedInWatchLightUsesWebFieldsProjectionAndSkipKeysIgnoreBloat() {
        val sample = """{
            "contents":{"twoColumnWatchNextResults":{
                "results":{"results":{"contents":[
                    {"videoPrimaryInfoRenderer":{"title":{"simpleText":"Projected Watch"}}}
                ]}},
                "secondaryResults":{"secondaryResults":{"results":[
                    {"itemSectionRenderer":{"contents":[
                        {"compactVideoRenderer":{"videoId":"relvideo123","title":{"simpleText":"Related Inside ItemSection"}}}
                    ]}}
                ]}}
            }},
            "richThumbnail":{"movingThumbnailRenderer":{"url":"https://i.ytimg.com/an_webp/test"}},
            "inlinePlaybackEndpoint":{"watchEndpoint":{"videoId":"ignored"}},
            "onVisible":[{"send":true}]
        }"""
        val parsed = innertubeJsonObject(sample)!!
        assertFalse("richThumbnail" in parsed.fields)
        assertFalse("inlinePlaybackEndpoint" in parsed.fields)
        assertFalse("onVisible" in parsed.fields)

        val urls = mutableListOf<String>()
        val http = object : HttpClient {
            override fun execute(request: HttpRequest): HttpReply {
                urls += request.url
                assertTrue(request.body.contains("\"clientName\":\"WEB\""))
                return HttpReply(200, sample)
            }
        }
        val signedIn = RequestContext(accountId = "acct", webSession = WebSession("SAPISID=secret"))
        val watch = loadWatchLight("dQw4w9WgXcQ", signedIn, http = http)
        assertTrue(watch.ok)
        assertEquals("Projected Watch", watch.value!!.title)
        assertEquals(listOf("relvideo123"), watch.value!!.related.map { it.id })
        assertTrue("Signed-in loadWatchLight should project WEB fields", urls.single().contains("fields="))
        assertFalse("WATCH_WEB_FIELDS must not contain non-proto top-level names", WATCH_WEB_FIELDS.contains("liveChatRenderer"))
        assertTrue("WATCH_WEB_FIELDS must include conversationBar for live chat", WATCH_WEB_FIELDS.contains("conversationBar"))
        assertTrue("WATCH_WEB_FIELDS must keep full secondaryResults so itemSectionRenderer related videos are never stripped",
            WATCH_WEB_FIELDS.contains("secondaryResults,"))

        // If a server ever rejects fields= with HTTP 400, loadWatchLight falls back to unprojected WEB.
        val fallbackUrls = mutableListOf<String>()
        val fallbackHttp = object : HttpClient {
            override fun execute(request: HttpRequest): HttpReply {
                fallbackUrls += request.url
                return if (request.url.contains("fields=")) HttpReply(400, """{"error":{"code":400}}""")
                else HttpReply(200, sample)
            }
        }
        val recovered = loadWatchLight("dQw4w9WgXcQ", signedIn, http = fallbackHttp)
        assertTrue(recovered.ok)
        assertEquals("Projected Watch", recovered.value!!.title)
        assertEquals(2, fallbackUrls.size)
        assertTrue(fallbackUrls[0].contains("fields="))
        assertFalse(fallbackUrls[1].contains("fields="))

        // If a projected response fails to parse (e.g. unexpected envelope), loadWatchLight falls back to unprojected WEB.
        val unparseable = "{}"
        val emptyFallbackUrls = mutableListOf<String>()
        val emptyFallbackHttp = object : HttpClient {
            override fun execute(request: HttpRequest): HttpReply {
                emptyFallbackUrls += request.url
                return if (request.url.contains("fields=")) HttpReply(200, unparseable)
                else HttpReply(200, sample)
            }
        }
        val recoveredRelated = loadWatchLight("dQw4w9WgXcQ", signedIn, http = emptyFallbackHttp)
        assertTrue(recoveredRelated.ok)
        assertEquals(listOf("relvideo123"), recoveredRelated.value!!.related.map { it.id })
        assertEquals(2, emptyFallbackUrls.size)
        assertTrue(emptyFallbackUrls[0].contains("fields="))
        assertFalse(emptyFallbackUrls[1].contains("fields="))

        // If a projected signed-in response loses all related videos (and has no continuation), fall back to unprojected WEB.
        val missingRelatedJson = """{
            "contents":{"twoColumnWatchNextResults":{
                "results":{"results":{"contents":[{"videoPrimaryInfoRenderer":{"title":{"simpleText":"No Related Yet"}}}]}},
                "secondaryResults":{"secondaryResults":{"results":[]}}
            }}
        }"""
        val missingRelUrls = mutableListOf<String>()
        val missingRelHttp = object : HttpClient {
            override fun execute(request: HttpRequest): HttpReply {
                missingRelUrls += request.url
                return if (request.url.contains("fields=")) HttpReply(200, missingRelatedJson)
                else HttpReply(200, sample)
            }
        }
        val recoveredMissingRel = loadWatchLight("dQw4w9WgXcQ", signedIn, http = missingRelHttp)
        assertTrue(recoveredMissingRel.ok)
        assertEquals(listOf("relvideo123"), recoveredMissingRel.value!!.related.map { it.id })
        assertEquals(2, missingRelUrls.size)
    }

    @Test
    fun subscribeChannelConfirmsOnlyTargetBoundUpdateSubscribeButtonStateCommand() {
        val channelId = "UCabcdefghijklmnopqrstuv"
        val context = RequestContext(webSession = WebSession("SAPISID=fixture-token"))
        val matchingBody = """{"responseContext":{},"actions":[
            {"updateSubscribeButtonStateCommand":{"channelId":"$channelId","subscribed":true}}
        ]}"""
        val wrongChannelBody = """{"responseContext":{},"actions":[
            {"updateSubscribeButtonStateCommand":{"channelId":"UCotherchannel1234567890","subscribed":true}}
        ]}"""
        val wrongStateBody = """{"responseContext":{},"actions":[
            {"updateSubscribeButtonStateCommand":{"channelId":"$channelId","subscribed":false}}
        ]}"""
        fun http(body: String) = object : HttpClient {
            override fun execute(request: HttpRequest) = HttpReply(200, body)
        }
        assertTrue(subscribeChannel(channelId, true, context, http = http(matchingBody)).value!!.confirmed)
        assertFalse(subscribeChannel(channelId, true, context, http = http(wrongChannelBody)).value!!.confirmed)
        assertFalse(subscribeChannel(channelId, true, context, http = http(wrongStateBody)).value!!.confirmed)
    }
}
