package com.liskovsoft.youtubeapi.videoinfo.V2

import java.net.URLDecoder
import org.junit.Assert.*
import org.junit.Test

class MusicAndCommentProjectionTest {
    private val musicBody = """{
      "responseContext":{"visitorData":"vis1"},
      "contents":{"singleColumnBrowseResultsRenderer":{"tabs":[{"tabRenderer":{"selected":true,"content":{"sectionListRenderer":{"contents":[
        {"musicCarouselShelfRenderer":{
          "header":{"musicCarouselShelfBasicHeaderRenderer":{"title":{"runs":[{"text":"Picks"}]}}},
          "contents":[{"musicTwoRowItemRenderer":{
            "title":{"runs":[{"text":"Song A"}]},
            "subtitle":{"runs":[{"text":"Artist"}]},
            "navigationEndpoint":{"watchEndpoint":{"videoId":"abcdefghijk"}}
          }}]
        }}
      ]}}}}]}}
    }"""

    private val watchOpeningBody = """{
      "currentVideoEndpoint":{"watchEndpoint":{"videoId":"abcdefghijk"}},
      "contents":{"twoColumnWatchNextResults":{"results":{"results":{"contents":[
        {"videoPrimaryInfoRenderer":{"title":{"runs":[{"text":"Demo"}]}}}
      ]}}}},
      "engagementPanels":[{"engagementPanelSectionListRenderer":{
        "panelIdentifier":"engagement-panel-comments-section",
        "content":{"sectionListRenderer":{"contents":[{"itemSectionRenderer":{"contents":[
          {"continuationItemRenderer":{"continuationEndpoint":{"continuationCommand":{"token":"ctok1"}}}}
        ]}}]}}
      }}]
    }"""

    private val commentsPageBody = """{
      "responseContext":{"visitorData":"vis2"},
      "onResponseReceivedEndpoints":[{"reloadContinuationItemsCommand":{
        "targetId":"comments-section",
        "slot":"RELOAD_CONTINUATION_SLOT_BODY",
        "continuationItems":[{"commentThreadRenderer":{"commentViewModel":{"commentViewModel":{
          "commentKey":"ck1","commentId":"cid1","toolbarStateKey":"ts1","toolbarSurfaceKey":"tsurf1"
        }}}}]
      }}],
      "frameworkUpdates":{"entityBatchUpdate":{"mutations":[
        {"entityKey":"ck1","type":"ENTITY_MUTATION_TYPE_REPLACE","payload":{"commentEntityPayload":{
          "key":"ck1",
          "properties":{"commentId":"cid1","content":{"content":"Nice video"},"publishedTime":"1 day ago"},
          "author":{"displayName":"Alice","channelId":"UC1234567890123456789012"},
          "toolbar":{"likeCountNotliked":"5"}
        }}},
        {"entityKey":"ts1","type":"ENTITY_MUTATION_TYPE_REPLACE","payload":{"engagementToolbarStateEntityPayload":{
          "key":"ts1","likeState":"TOOLBAR_LIKE_STATE_INDIFFERENT"
        }}},
        {"entityKey":"tsurf1","type":"ENTITY_MUTATION_TYPE_REPLACE","payload":{"engagementToolbarSurfaceEntityPayload":{
          "key":"tsurf1"
        }}}
      ]}}
    }"""

    @Test fun musicSessionLightReadsSelectAnonVsSignedMaskAndFallbackOn400() {
        val anonUrls = mutableListOf<String>()
        val anonHttp = object : HttpClient {
            override fun execute(request: HttpRequest): HttpReply {
                anonUrls += request.url
                return HttpReply(200, musicBody)
            }
        }
        val anonSession = AccountSession(RequestContext())
        val defaultMusic = MusicSession(anonSession, anonHttp)
        assertTrue(defaultMusic.feed(MusicFeed.EXPLORE).ok)
        assertFalse(anonUrls.last().contains("fields="))

        anonUrls.clear()
        val lightAnon = MusicSession(anonSession, anonHttp, preferLightReads = true)
        val explore = lightAnon.feed(MusicFeed.EXPLORE)
        assertTrue(explore.ok)
        assertEquals(1, explore.value!!.page.items.size)
        assertEquals("Song A", explore.value!!.page.items.single().title)
        val decodedAnon = URLDecoder.decode(anonUrls.single(), "UTF-8")
        assertTrue(decodedAnon.contains("fields=$MUSIC_BROWSE_ANON_FIELDS"))
        assertFalse(decodedAnon.contains("menuServiceItemRenderer"))

        // Signed-in uses signed mask (with menuServiceItemRenderer) and retries unprojected on HTTP 400.
        val signedUrls = mutableListOf<String>()
        var failFirst = true
        val signedHttp = object : HttpClient {
            override fun execute(request: HttpRequest): HttpReply {
                signedUrls += request.url
                if (failFirst) {
                    failFirst = false
                    return HttpReply(400, """{"error":{"code":400}}""")
                }
                return HttpReply(200, musicBody)
            }
        }
        val signedAccount = AccountSession(RequestContext(accountId = "acct", webSession = WebSession("SAPISID=secret")))
        val lightSigned = MusicSession(signedAccount, signedHttp, preferLightReads = true)
        val home = lightSigned.feed(MusicFeed.HOME)
        assertTrue(home.ok)
        assertEquals(2, signedUrls.size)
        val decodedSigned = URLDecoder.decode(signedUrls[0], "UTF-8")
        assertTrue(decodedSigned.contains("fields=$MUSIC_BROWSE_SIGNED_FIELDS"))
        assertTrue(decodedSigned.contains("menuServiceItemRenderer"))
        assertFalse(signedUrls[1].contains("fields="))
    }

    @Test fun discussionSessionLightReadsProjectNextContinuationAndFallbackOn400() {
        val urls = mutableListOf<String>()
        var failContinuationOnce = true
        val http = object : HttpClient {
            override fun execute(request: HttpRequest): HttpReply {
                urls += request.url
                val body = jsonObject(request.body)!!
                if (body.text("videoId") == "abcdefghijk") return HttpReply(200, watchOpeningBody)
                if (request.url.contains("fields=") && failContinuationOnce) {
                    failContinuationOnce = false
                    return HttpReply(400, """{"error":{"code":400}}""")
                }
                return HttpReply(200, commentsPageBody)
            }
        }
        val account = AccountSession(RequestContext())
        val lightThread = DiscussionSession(account, http, preferLightReads = true).openVideo("abcdefghijk").value!!
        val loaded = lightThread.load()
        assertTrue(loaded.ok)
        assertEquals(1, loaded.value!!.comments.size)
        assertEquals("Nice video", loaded.value!!.comments.single().content.text)
        // [0] opening /next (unprojected), [1] projected /next -> 400, [2] unprojected /next retry -> 200
        assertEquals(3, urls.size)
        assertTrue(URLDecoder.decode(urls[1], "UTF-8").contains("fields=$COMMENT_NEXT_FIELDS"))
        assertFalse(urls[2].contains("fields="))

        // Second load without 400 uses projected /next directly.
        urls.clear()
        val lightThread2 = DiscussionSession(account, http, preferLightReads = true).openVideo("abcdefghijk").value!!
        val loaded2 = lightThread2.load()
        assertTrue(loaded2.ok)
        assertEquals(2, urls.size)
        assertTrue(URLDecoder.decode(urls[1], "UTF-8").contains("fields=$COMMENT_NEXT_FIELDS"))

        // Default DiscussionSession stays unprojected.
        urls.clear()
        val defaultThread = DiscussionSession(account, http).openVideo("abcdefghijk").value!!
        assertTrue(defaultThread.load().ok)
        assertTrue(urls.none { it.contains("fields=") })
    }

    @Test fun projectedMusicAndCommentsFallbackOnParseFailureOrEmptyProjectedPage() {
        val musicUrls = mutableListOf<String>()
        val musicHttp = object : HttpClient {
            override fun execute(request: HttpRequest): HttpReply {
                musicUrls += request.url
                // Projected response returns a valid envelope with empty contents, so it falls back to unprojected.
                return if (request.url.contains("fields=")) {
                    HttpReply(200, """{"contents":{"singleColumnBrowseResultsRenderer":{"tabs":[{"tabRenderer":{"selected":true,"content":{"sectionListRenderer":{"contents":[]}}}}]}}}""")
                } else {
                    HttpReply(200, musicBody)
                }
            }
        }
        val lightMusic = MusicSession(AccountSession(RequestContext()), musicHttp, preferLightReads = true)
        val recoveredMusic = lightMusic.feed(MusicFeed.HOME)
        assertTrue(recoveredMusic.ok)
        assertEquals(1, recoveredMusic.value!!.page.items.size)
        assertEquals(2, musicUrls.size)
        assertTrue(musicUrls[0].contains("fields="))
        assertFalse(musicUrls[1].contains("fields="))

        val commentUrls = mutableListOf<String>()
        val commentHttp = object : HttpClient {
            override fun execute(request: HttpRequest): HttpReply {
                commentUrls += request.url
                val body = jsonObject(request.body)!!
                if (body.text("videoId") == "abcdefghijk") return HttpReply(200, watchOpeningBody)
                return if (request.url.contains("fields=")) HttpReply(200, "{}")
                else HttpReply(200, commentsPageBody)
            }
        }
        val thread = DiscussionSession(AccountSession(RequestContext()), commentHttp, preferLightReads = true).openVideo("abcdefghijk").value!!
        val recoveredComments = thread.load()
        assertTrue(recoveredComments.ok)
        assertEquals(1, recoveredComments.value!!.comments.size)
        assertEquals(3, commentUrls.size)
        assertTrue(commentUrls[1].contains("fields="))
        assertFalse(commentUrls[2].contains("fields="))
    }

    @Test fun musicQueueShortsSequenceReelFloorAndWritesUseProvenProjections() {
        val queueBody = """{
          "contents":{"singleColumnMusicWatchNextResultsRenderer":{"tabbedRenderer":{"watchNextTabbedResultsRenderer":{"tabs":[
            {"tabRenderer":{"content":{"musicQueueRenderer":{"content":{"playlistPanelRenderer":{"contents":[
              {"playlistPanelVideoRenderer":{"videoId":"abcdefghijk","title":{"runs":[{"text":"Track 1"}]}}}
            ]}}}}}}
          ]}}}}
        }"""
        val queueUrls = mutableListOf<String>()
        var failQueueOnce = true
        val queueHttp = object : HttpClient {
            override fun execute(request: HttpRequest): HttpReply {
                queueUrls += request.url
                if (request.url.contains("fields=") && failQueueOnce) {
                    failQueueOnce = false
                    return HttpReply(400, """{"error":{"code":400}}""")
                }
                return HttpReply(200, queueBody)
            }
        }
        val lightMusic = MusicSession(AccountSession(RequestContext()), queueHttp, preferLightReads = true)
        val track = lightMusic.details("abcdefghijk")
        assertTrue(track.ok)
        assertEquals("Track 1", track.value!!.queue.items.single().title)
        assertEquals(2, queueUrls.size)
        assertTrue(URLDecoder.decode(queueUrls[0], "UTF-8").contains("fields=$MUSIC_QUEUE_FIELDS"))
        assertFalse(queueUrls[1].contains("fields="))

        val shortsUrls = mutableListOf<String>()
        val shortsHttp = object : HttpClient {
            override fun execute(request: HttpRequest): HttpReply {
                shortsUrls += request.url
                return HttpReply(200, """{"entries":[{"command":{"reelWatchEndpoint":{"videoId":"short123456"}}}],"continuationEndpoint":{"continuationCommand":{"token":"nextTok"}}}""")
            }
        }
        val shorts = loadHome(HomeSection.SHORTS, RequestContext(), continuation = "seqTok", http = shortsHttp, preferLightReads = true)
        assertTrue(shorts.ok)
        assertEquals("short123456", shorts.value!!.items.single().id)
        assertTrue(shortsUrls.single().contains("prettyPrint=false"))
        assertTrue(shortsUrls.single().contains("fields="))

        val floorQuery = reelFloorQuery("abcdefghijk", null, "cpn123", "t123")
        assertTrue(floorQuery.url.contains("streamingData(formats,expiresInSeconds)"))
        assertTrue(floorQuery.url.contains("videoDetails/videoId"))

        val chatUrls = mutableListOf<String>()
        var failChatOnce = true
        val chatHttp = object : HttpClient {
            override fun execute(request: HttpRequest): HttpReply {
                chatUrls += request.url
                if (request.url.contains("fields=") && failChatOnce) {
                    failChatOnce = false
                    return HttpReply(400, """{"error":{"code":400}}""")
                }
                return HttpReply(200, """{"continuationContents":{"liveChatContinuation":{"continuations":[{"timedContinuationData":{"continuation":"nextChat","timeoutMs":2000}}],"actions":[{"addChatItemAction":{"item":{"liveChatTextMessageRenderer":{"id":"m1","authorName":{"simpleText":"Bob"},"message":{"runs":[{"text":"hi"}]}}}}}]}}}""")
            }
        }
        val lightPoller = ChatPoller("chatTok", AccountSession(RequestContext()), preferLightReads = true)
        val chatPage = lightPoller.read(chatHttp)
        assertTrue(chatPage.ok)
        assertEquals(1, chatPage.value!!.messages.size)
        assertEquals(2, chatUrls.size)
        assertTrue(URLDecoder.decode(chatUrls[0], "UTF-8").contains("fields=$LIVE_CHAT_FIELDS"))
        assertFalse(chatUrls[1].contains("fields="))
    }
}
