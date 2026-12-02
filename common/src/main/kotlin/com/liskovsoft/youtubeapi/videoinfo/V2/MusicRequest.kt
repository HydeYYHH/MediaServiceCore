package com.liskovsoft.youtubeapi.videoinfo.V2

internal const val MUSIC_API = "$MUSIC_ORIGIN/youtubei/v1/"

internal fun musicQuery(endpoint: String, fields: String, context: RequestContext): PlayerQuery {
    require(endpoint in setOf("browse", "search", "next", "music/get_search_suggestions", "feedback", "like/like", "like/dislike", "like/removelike",
        "subscription/subscribe", "subscription/unsubscribe", "browse/edit_playlist"))
    val headers = clientHeaders("67", MUSIC_CLIENT_VERSION, playerUserAgent(PlayerClient.WEB), context.visitor) +
        mapOf("Referer" to "$MUSIC_ORIGIN/")
    val body = clientQueryBody("WEB_REMIX", MUSIC_CLIENT_VERSION, payload = fields)
    val contextual = contextualQuery(PlayerQuery("$MUSIC_API$endpoint?prettyPrint=false", headers, body), context, MUSIC_ORIGIN)
    return contextual.copy(headers = mapOf("Origin" to MUSIC_ORIGIN) + contextual.headers)
}

enum class MusicSearchFilter(internal val params: String?) {
    PODCASTS("EgWKAQJQAWoSEBEQEBADEAUQChAEEAkQFRAO"),
    EPISODES("EgWKAQJIAWoSEBEQEBADEAUQChAEEAkQFRAO"),
    ALL(null), SONGS("EgWKAQIIAWoKEAkQBRAKEAMQBA%3D%3D"),
    VIDEOS("EgWKAQIQAWoKEAkQChAFEAMQBA%3D%3D"), ALBUMS("EgWKAQIYAWoKEAkQChAFEAMQBA%3D%3D"),
    ARTISTS("EgWKAQIgAWoKEAkQChAFEAMQBA%3D%3D"), PLAYLISTS("EgWKAQIoAWoKEAkQChAFEAMQBA%3D%3D")
}

enum class MusicLibrarySection(internal val browseId: String, internal val params: String? = null) {
    PLAYLISTS("FEmusic_liked_playlists"), SONGS("FEmusic_liked_videos"),
    ALBUMS("FEmusic_liked_albums"), ARTISTS("FEmusic_library_corpus_track_artists"),
    SUBSCRIPTIONS("FEmusic_library_corpus_artists"), HISTORY("FEmusic_history", "oggECgIIAQ%3D%3D"), LIKED("VLLM")
}

@JvmOverloads fun musicBrowseQuery(browseId: String?, context: RequestContext = RequestContext(),
    params: String? = null, continuation: String? = null): PlayerQuery {
    if (browseId.isNullOrBlank() && continuation.isNullOrBlank()) return PlayerQuery("", emptyMap(), "")
    return musicQuery("browse", if (continuation != null) payload("continuation" to continuation)
        else payload("browseId" to browseId, "params" to params), context)
}

private const val MUSIC_MENU_SIGNED_FIELDS =
    ",menu/menuRenderer/items(" +
        "menuServiceItemRenderer(text,serviceEndpoint)," +
        "toggleMenuServiceItemRenderer(isToggled,defaultText,toggledText,defaultServiceEndpoint,toggledServiceEndpoint)" +
    ")"

private fun musicBrowseMask(withMenu: Boolean): String {
    val menu = if (withMenu) MUSIC_MENU_SIGNED_FIELDS else ""
    val twoRow = "musicTwoRowItemRenderer(title,subtitle,thumbnailRenderer,navigationEndpoint,subtitleBadges$menu)"
    val resp = "musicResponsiveListItemRenderer(flexColumns,fixedColumns,thumbnail,navigationEndpoint," +
        "overlay/musicItemThumbnailOverlayRenderer/content/musicPlayButtonRenderer/playNavigationEndpoint/watchEndpoint," +
        "playlistItemData,badges,musicItemRendererDisplayPolicy$menu)"
    val multi = "musicMultiRowListItemRenderer(title,subtitle,thumbnail,onTap$menu)"
    val nav = "musicNavigationButtonRenderer(buttonText,clickCommand)"
    return "header,continuationContents,onResponseReceivedActions,onResponseReceivedEndpoints,responseContext/visitorData," +
        "contents(sectionListRenderer,twoColumnBrowseResultsRenderer,singleColumnBrowseResultsRenderer/tabs/tabRenderer(" +
            "selected,content/sectionListRenderer(" +
                "header,continuations," +
                "contents(" +
                    "musicCarouselShelfRenderer(header,contents($twoRow,$resp,$multi,$nav))," +
                    "musicImmersiveCarouselShelfRenderer(header,contents($twoRow,$resp,$multi))," +
                    "musicShelfRenderer(title,bottomEndpoint,continuations,contents($resp))," +
                    "musicPlaylistShelfRenderer(continuations,contents($resp,continuationItemRenderer))," +
                    "gridRenderer(items($twoRow,$nav),continuations)," +
                    "musicCardShelfRenderer,musicDescriptionShelfRenderer,musicResponsiveHeaderRenderer,itemSectionRenderer,continuationItemRenderer,messageRenderer" +
                ")" +
            ")" +
        "))"
}

internal val MUSIC_BROWSE_SIGNED_FIELDS: String = musicBrowseMask(withMenu = true)
internal val MUSIC_BROWSE_ANON_FIELDS: String = musicBrowseMask(withMenu = false)

@JvmOverloads fun loadMusicBrowse(browseId: String?, context: RequestContext = RequestContext(),
    params: String? = null, continuation: String? = null, http: HttpClient = JvmHttpClient()): ReadResult<MusicPage> {
    val reply = requestObject(musicBrowseQuery(browseId, context, params, continuation), http)
    return if (reply.ok) readMusicPage(reply.value!!, continuation != null) else ReadResult(error = reply.error)
}

internal fun loadMusicBrowseProjected(browseId: String?, context: RequestContext = RequestContext(),
    params: String? = null, continuation: String? = null, http: HttpClient = JvmHttpClient()): ReadResult<MusicPage> {
    val base = musicBrowseQuery(browseId, context, params, continuation)
    if (base.url.isEmpty()) return ReadResult(error = RequestError(RequestFailure.INVALID, "missing_music_browse"))
    val mask = if (context.signedIn) MUSIC_BROWSE_SIGNED_FIELDS else MUSIC_BROWSE_ANON_FIELDS
    val reply = requestObject(base.withFields(mask), http)
    if (!reply.ok) {
        if (reply.error?.status == 400) return loadMusicBrowse(browseId, context, params, continuation, http)
        return ReadResult(error = reply.error)
    }
    val parsed = readMusicPage(reply.value!!, continuation != null)
    if (!parsed.ok || (continuation == null && parsed.value!!.let { it.items.isEmpty() && it.sections.isEmpty() && it.messages.isEmpty() })) {
        return loadMusicBrowse(browseId, context, params, continuation, http)
    }
    return parsed
}

@JvmOverloads fun loadMusicHome(context: RequestContext = RequestContext(), continuation: String? = null,
    http: HttpClient = JvmHttpClient()): ReadResult<MusicPage> =
    loadMusicBrowse("FEmusic_home", context, continuation = continuation, http = http)

@JvmOverloads fun loadMusicExplore(context: RequestContext = RequestContext(), http: HttpClient = JvmHttpClient()): ReadResult<MusicPage> =
    loadMusicBrowse("FEmusic_explore", context, http = http)

@JvmOverloads fun loadMusicLibrary(section: MusicLibrarySection, context: RequestContext,
    continuation: String? = null, http: HttpClient = JvmHttpClient()): ReadResult<MusicPage> {
    if (!context.signedIn) return ReadResult(error = RequestError(RequestFailure.AUTH, "sign_in_required"))
    return loadMusicBrowse(section.browseId, context, section.params, continuation, http)
}

@JvmOverloads fun musicSearchQuery(query: String, context: RequestContext = RequestContext(),
    filter: MusicSearchFilter = MusicSearchFilter.ALL, continuation: String? = null): PlayerQuery {
    if (query.isBlank()) return PlayerQuery("", emptyMap(), "")
    return musicQuery("search", if (continuation == null) payload("query" to query, "params" to filter.params)
        else payload("query" to query, "params" to filter.params, "continuation" to continuation), context)
}

@JvmOverloads fun loadMusicSearch(query: String, context: RequestContext = RequestContext(),
    filter: MusicSearchFilter = MusicSearchFilter.ALL, continuation: String? = null,
    http: HttpClient = JvmHttpClient()): ReadResult<MusicPage> {
    val reply = requestObject(musicSearchQuery(query, context, filter, continuation), http)
    return if (reply.ok) readMusicPage(reply.value!!, continuation != null) else ReadResult(error = reply.error)
}

@JvmOverloads fun loadMusicSuggestions(query: String, context: RequestContext = RequestContext(),
    http: HttpClient = JvmHttpClient()): ReadResult<List<String>> {
    if (query.isBlank()) return ReadResult(emptyList())
    val reply = requestObject(musicQuery("music/get_search_suggestions", payload("input" to query), context), http)
    if (!reply.ok) return ReadResult(error = reply.error)
    val root = reply.value!!
    if (root.fields["contents"] !is Json.Arr) return ReadResult(error = RequestError(RequestFailure.PARSE, "unknown_music_suggestions"))
    return ReadResult(root.objects("searchSuggestionRenderer").mapNotNull { it.display("suggestion") }.distinct())
}
