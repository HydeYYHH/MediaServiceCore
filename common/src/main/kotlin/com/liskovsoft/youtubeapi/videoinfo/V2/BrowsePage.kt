package com.liskovsoft.youtubeapi.videoinfo.V2
import java.util.IdentityHashMap

data class BrowseTab @JvmOverloads constructor(val title: String?, val browseId: String?, val params: String?, val selected: Boolean,
    val kind: ChannelTabKind = ChannelTabKind.UNKNOWN)
data class BrowsePage @JvmOverloads constructor(val items: List<MediaItem>, val groups: List<MediaGroup>, val tabs: List<BrowseTab>, val nextKey: String?,
    val messages: List<String> = emptyList(), val actions: List<PageAction> = emptyList(), val visitor: String? = null)
fun browsePage(body: String): BrowsePage = browsePage(jsonObject(body))

private val BROWSE_PAGE_TAGS = setOf("tabRenderer", "tileRenderer", "expandableTabRenderer")

internal fun browsePage(root: Json.Obj?): BrowsePage {
    root ?: return BrowsePage(emptyList(), emptyList(), emptyList(), null)
    val nodes = root.collectObjects(BROWSE_PAGE_TAGS)
    val tabRenderers = nodes["tabRenderer"].orEmpty()
    val tabs = tabRenderers.map {
        val command = it.obj("endpoint") ?: it.obj("navigationEndpoint") ?: it.obj("serviceEndpoint")
        val endpoint = command?.obj("browseEndpoint")
        BrowseTab(it.text("title") ?: it.display("title"), endpoint?.text("browseId"), endpoint?.text("params"), it.bool("selected") == true,
            channelTabKind(it.text("tabIdentifier"), command?.path("commandMetadata", "webCommandMetadata")?.text("url")))
    }.ifEmpty {
        nodes["tileRenderer"].orEmpty().mapNotNull { tile ->
            if (tile.text("style") != "TILE_STYLE_YTLR_WORMHOLE_RECTANGULAR") return@mapNotNull null
            val command = tile.obj("onSelectCommand") ?: return@mapNotNull null
            val endpoint = command.obj("browseEndpoint") ?: return@mapNotNull null
            val title = tile.objects("tileMetadataRenderer").firstNotNullOfOrNull { it.display("title") }
            BrowseTab(title, endpoint.text("browseId"), endpoint.text("params"), false,
                channelTabKind(tile.text("tabIdentifier"), command.path("commandMetadata", "webCommandMetadata")?.text("url")))
        }.distinctBy { it.browseId to it.params }
    }
    // Continuation responses wrap their content in continuationContents.<kind>Continuation.
    val continued = root.obj("continuationContents")?.fields?.values?.singleOrNull() as? Json.Obj
    val selected = continued
        ?: nodes["expandableTabRenderer"]?.firstOrNull { it.bool("selected") == true }?.obj("content")
        ?: tabRenderers.firstOrNull { it.bool("selected") == true }?.obj("content")
        ?: root
    val messages = pageMessages(selected)
    val itemCache = IdentityHashMap<Json.Obj, MediaItem?>()
    return BrowsePage(contentItems(selected, itemCache), pageGroups(selected, itemCache), tabs, pageKey(selected, forwardOnly = true), messages, pageActions(selected),
        root.obj("responseContext")?.text("visitorData"))
}
fun browseQuery(browseId: String?, context: RequestContext = RequestContext(), params: String? = null, continuation: String? = null): PlayerQuery {
    if (browseId.isNullOrBlank() && continuation.isNullOrBlank()) return PlayerQuery("", emptyMap(), "")
    return youtubeQuery(YOUTUBE_API + "browse", if (continuation != null) payload("continuation" to continuation)
        else payload("browseId" to browseId, "params" to params), context)
}
internal const val BROWSE_COMPACT_FIELDS =
    "contents,header,metadata,onResponseReceivedActions,onResponseReceivedEndpoints,continuationContents," +
        "responseContext/visitorData,frameworkUpdates/entityBatchUpdate"

fun loadBrowse(browseId: String?, context: RequestContext = RequestContext(), params: String? = null, continuation: String? = null,
    http: HttpClient = JvmHttpClient()): ReadResult<BrowsePage> {
    val reply = requestObject(browseQuery(browseId, context, params, continuation).withCompactResponse(), http)
    val root = reply.value ?: return ReadResult(error = reply.error)
    return if (reply.ok) readBrowsePage(root, continuation != null) else ReadResult(error = reply.error)
}

internal fun loadBrowseProjected(browseId: String?, context: RequestContext = RequestContext(), params: String? = null,
    continuation: String? = null, http: HttpClient = JvmHttpClient()): ReadResult<BrowsePage> {
    val reply = requestObject(browseQuery(browseId, context, params, continuation).withFields(BROWSE_COMPACT_FIELDS), http)
    val root = reply.value
    if (!reply.ok || root == null) {
        if (reply.error?.status == 400) return loadBrowse(browseId, context, params, continuation, http)
        return ReadResult(error = reply.error)
    }
    val parsed = readBrowsePage(root, continuation != null)
    if (!parsed.ok) return loadBrowse(browseId, context, params, continuation, http)
    return parsed
}
