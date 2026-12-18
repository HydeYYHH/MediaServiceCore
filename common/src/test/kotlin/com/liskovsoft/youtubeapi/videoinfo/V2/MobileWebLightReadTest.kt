package com.liskovsoft.youtubeapi.videoinfo.V2

import org.junit.Assert.*
import org.junit.Test

class MobileWebLightReadTest {
    private val playlistBody = """{
      "header":{"playlistHeaderRenderer":{"title":{"simpleText":"Hits"}}},
      "contents":{"twoColumnBrowseResultsRenderer":{"tabs":[{"tabRenderer":{"content":{"sectionListRenderer":{"contents":[
        {"itemSectionRenderer":{"contents":[{"playlistVideoListRenderer":{"contents":[
          {"playlistVideoRenderer":{"videoId":"abcdefghijk","title":{"simpleText":"Song"}}}
        ]}}]}}
      ]}}}}]}}
    }"""

    private val channelBody = """{
      "metadata":{"channelMetadataRenderer":{"externalId":"UC_x5XG1OV2P6uZZ5FSM9Ttw","title":"Dev"}},
      "contents":{"singleColumnBrowseResultsRenderer":{"tabs":[
        {"tabRenderer":{"title":"Home","selected":true,"content":{"sectionListRenderer":{"contents":[]}}}}
      ]}}
    }"""

    @Test fun anonymousLightReadsUseMwebAndFallbackToWebOnParseFailure() {
        val clients = mutableListOf<String>()
        var failFirst = true
        val http = object : HttpClient {
            override fun execute(request: HttpRequest): HttpReply {
                val client = jsonObject(request.body)!!.path("context", "client")!!.text("clientName")!!
                clients += client
                if (failFirst) { failFirst = false; return HttpReply(200, "{}") }
                return HttpReply(200, playlistBody)
            }
        }
        val result = loadPlaylistLight("PLdemo", RequestContext(), http = http)
        assertTrue(result.ok)
        assertEquals("Hits", result.value!!.title)
        assertEquals(listOf("MWEB", "WEB"), clients)

        clients.clear()
        val channel = loadChannelLight("UC_x5XG1OV2P6uZZ5FSM9Ttw", RequestContext(), http = object : HttpClient {
            override fun execute(request: HttpRequest): HttpReply {
                clients += jsonObject(request.body)!!.path("context", "client")!!.text("clientName")!!
                return HttpReply(200, channelBody)
            }
        })
        assertTrue(channel.ok)
        assertEquals("Dev", channel.value!!.title)
        assertEquals(listOf("MWEB"), clients)
    }

    @Test fun signedInLightReadsBypassMwebAndUseDesktopWeb() {
        val clients = mutableListOf<String>()
        val signedIn = RequestContext(accountId = "acct", webSession = WebSession("SAPISID=secret"))
        val http = object : HttpClient {
            override fun execute(request: HttpRequest): HttpReply {
                clients += jsonObject(request.body)!!.path("context", "client")!!.text("clientName")!!
                return HttpReply(200, playlistBody)
            }
        }
        assertTrue(loadPlaylistLight("PLdemo", signedIn, http = http).ok)
        assertEquals(listOf("WEB"), clients)
    }
}
