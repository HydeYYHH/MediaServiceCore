package com.liskovsoft.youtubeapi.videoinfo.V2
import java.util.Collections
import java.util.WeakHashMap

enum class MusicFeed(internal val browseId: String) {
    HOME("FEmusic_home"), EXPLORE("FEmusic_explore"), CHARTS("FEmusic_charts"),
    NEW_ALBUMS("FEmusic_new_releases_albums"), NEW_VIDEOS("FEmusic_new_releases_videos"),
    MOODS_AND_GENRES("FEmusic_moods_and_genres")
}

/** Cursors belong to this Music client, request route and account generation. */
class MusicCursor internal constructor(internal val owner: MusicSession, internal val generation: Long,
    internal val route: MusicRoute, internal val key: String, internal val visitor: String?) {
    override fun toString() = "MusicCursor(generation=$generation)"
}
internal sealed interface MusicRoute {
    data class Browse(val id: String, val params: String? = null, val authenticated: Boolean = false) : MusicRoute
    data class Search(val query: String, val filter: MusicSearchFilter) : MusicRoute
    data class FilteredSearch(val query: String, val params: String?) : MusicRoute
    data class Queue(val videoId: String?, val playlistId: String?) : MusicRoute
}
data class MusicCatalogSection(val section: MusicSection, val next: MusicCursor?)
data class MusicCatalogPage(val page: MusicPage, val next: MusicCursor?, val sections: List<MusicCatalogSection>,
    internal val owner: MusicSession? = null, internal val generation: Long = -1) {
    /** The primary list can expose the same continuation both on its shelf and on the page. */
    val primaryShelfIndex: Int? get() = next?.let { cursor ->
        sections.indexOfFirst { it.next?.key == cursor.key }.takeIf { it >= 0 }
    }
}
class MusicTrack internal constructor(val queue: MusicQueue, val next: MusicCursor?,
    internal val owner: MusicSession, internal val generation: Long)

/** Music navigation bound to the host's YouTube account. */
class MusicSession @JvmOverloads constructor(private val account: AccountSession,
    private val http: HttpClient = JvmHttpClient(), private val preferLightReads: Boolean = false) {
    private val cursors = Collections.synchronizedMap(WeakHashMap<MusicCursor, Unit>())

    @JvmOverloads fun feed(feed: MusicFeed = MusicFeed.HOME, http: HttpClient = this.http): ReadResult<MusicCatalogPage> =
        open(MusicRoute.Browse(feed.browseId, if (feed == MusicFeed.CHARTS) "sgYPRkVtdXNpY19leHBsb3Jl" else null), http)

    @JvmOverloads fun browse(browseId: String, params: String? = null, http: HttpClient = this.http): ReadResult<MusicCatalogPage> =
        open(MusicRoute.Browse(browseId, params), http)

    @JvmOverloads fun album(browseId: String, http: HttpClient = this.http): ReadResult<MusicCatalogPage> = browse(browseId, http = http)
    @JvmOverloads fun artist(channelId: String, http: HttpClient = this.http): ReadResult<MusicCatalogPage> = browse(channelId, http = http)
    @JvmOverloads fun playlist(playlistId: String, http: HttpClient = this.http): ReadResult<MusicCatalogPage> = browse(if (playlistId.startsWith("VL")) playlistId else "VL$playlistId", http = http)
    @JvmOverloads fun genre(params: String, http: HttpClient = this.http): ReadResult<MusicCatalogPage> = browse("FEmusic_moods_and_genres_category", params, http = http)
    @JvmOverloads fun library(section: MusicLibrarySection, http: HttpClient = this.http): ReadResult<MusicCatalogPage> =
        open(MusicRoute.Browse(section.browseId, section.params, true), http)
    @JvmOverloads fun search(query: String, filter: MusicSearchFilter = MusicSearchFilter.ALL, http: HttpClient = this.http): ReadResult<MusicCatalogPage> =
        open(MusicRoute.Search(query, filter), http)
    @JvmOverloads fun suggestions(query: String, http: HttpClient = this.http): ReadResult<List<String>> = bound(account.snapshot().generation, http) { context, transport ->
        loadMusicSuggestions(query, context, transport)
    }
    @JvmOverloads fun next(cursor: MusicCursor, http: HttpClient = this.http): ReadResult<MusicCatalogPage> {
        cursorError(cursor)?.let { return ReadResult(error = it) }
        if (cursor.route is MusicRoute.Queue) return ReadResult(error = RequestError(RequestFailure.INVALID, "music_queue_cursor_required"))
        return load(cursor.route, cursor.generation, cursor.key, cursor.visitor, http)
    }
    @JvmOverloads fun details(videoId: String, playlistId: String? = null, http: HttpClient = this.http): ReadResult<MusicTrack> =
        queue(MusicRoute.Queue(videoId, playlistId), account.snapshot().generation, null, http = http)
    @JvmOverloads fun radio(videoId: String, http: HttpClient = this.http): ReadResult<MusicTrack> = details(videoId, "RDAMVM$videoId", http)
    @JvmOverloads fun radioPlaylist(playlistId: String, http: HttpClient = this.http): ReadResult<MusicTrack> =
        queue(MusicRoute.Queue(null, "RDAMPL$playlistId"), account.snapshot().generation, null, http = http)
    @JvmOverloads fun nextQueue(cursor: MusicCursor, http: HttpClient = this.http): ReadResult<MusicTrack> {
        cursorError(cursor)?.let { return ReadResult(error = it) }
        val route = cursor.route as? MusicRoute.Queue
            ?: return ReadResult(error = RequestError(RequestFailure.INVALID, "music_catalog_cursor_required"))
        return queue(route, cursor.generation, cursor.key, cursor.visitor, http)
    }
    @JvmOverloads fun lyrics(track: MusicTrack, http: HttpClient = this.http): ReadResult<MusicLyrics> {
        if (track.owner !== this) return ReadResult(error = RequestError(RequestFailure.INVALID, "foreign_music_track"))
        return bound(track.generation, http) { context, transport ->
            track.queue.lyricsId?.let { loadMusicLyrics(it, context, transport, track.queue.lyricsParams) }
                ?: ReadResult(error = RequestError(RequestFailure.UNSUPPORTED, "music_lyrics_unavailable"))
        }
    }
    @JvmOverloads fun related(track: MusicTrack, http: HttpClient = this.http): ReadResult<MusicCatalogPage> {
        if (track.owner !== this) return ReadResult(error = RequestError(RequestFailure.INVALID, "foreign_music_track"))
        val id = track.queue.relatedId ?: return ReadResult(error = RequestError(RequestFailure.UNSUPPORTED, "music_related_unavailable"))
        return load(MusicRoute.Browse(id, track.queue.relatedParams), track.generation, null, null, http)
    }
    @JvmOverloads fun playback(track: MusicTrack, playback: PlaybackSession,
        preference: PlaybackPreference = PlaybackPreference(audioOnly = true)): ReadResult<PlaybackLoad> {
        if (track.owner !== this) return ReadResult(error = RequestError(RequestFailure.INVALID, "foreign_music_track"))
        return bound(track.generation, http) { context, _ ->
            val id = track.queue.current?.videoId
                ?: return@bound ReadResult(error = RequestError(RequestFailure.UNSUPPORTED, "music_track_unavailable"))
            playback.load(id, context, preference.copy(audioOnly = true), includeMuxedFloor = false)
        }
    }

    private val actions = Collections.synchronizedMap(WeakHashMap<MusicAction, Unit>())
    private val filters = Collections.synchronizedMap(WeakHashMap<MusicFilterHandle, Unit>())
    fun filters(page: MusicCatalogPage): List<MusicFilterHandle> = if (page.owner !== this) emptyList() else page.page.filters.map {
        MusicFilterHandle(this, page.generation, it).also { handle -> filters[handle] = Unit }
    }
    @JvmOverloads fun filter(handle: MusicFilterHandle, http: HttpClient = this.http): ReadResult<MusicCatalogPage> {
        if (handle.owner !== this || !filters.containsKey(handle))
            return ReadResult(error = RequestError(RequestFailure.INVALID, "foreign_music_filter"))
        return bound(handle.generation, http) { context, transport ->
            val value = handle.value
            val result = if (value.browseId != null) {
                if (preferLightReads) loadMusicBrowseProjected(value.browseId, context, value.params, http = transport)
                else loadMusicBrowse(value.browseId, context, value.params, http = transport)
            } else requestObject(musicQuery("search", payload("query" to value.query, "params" to value.params), context), transport)
                    .let { reply -> reply.value?.let { readMusicPage(it) } ?: ReadResult(error = reply.error) }
            val page = result.value ?: return@bound ReadResult(error = result.error)
            val route = value.browseId?.let { MusicRoute.Browse(it, value.params) }
                ?: MusicRoute.FilteredSearch(value.query.orEmpty(), value.params)
            ReadResult(MusicCatalogPage(page, cursor(route, handle.generation, page.nextKey, page.visitor),
                page.sections.map { MusicCatalogSection(it, cursor(route, handle.generation, it.nextKey, page.visitor)) }, this, handle.generation))
        }
    }
    fun actions(page: MusicCatalogPage, item: MusicItem): List<MusicAction> =
        if (page.owner !== this || item !in page.page.items) emptyList() else issueActions(item.actions, page.generation)
    fun actions(page: MusicCatalogPage): List<MusicAction> =
        if (page.owner !== this) emptyList() else issueActions(page.page.header?.actions.orEmpty(), page.generation)
    private fun issueActions(values: List<PageAction>, generation: Long) = values.filter { musicActionPath(it.endpoint) != null }.map {
        MusicAction(this, generation, it).also { handle -> actions[handle] = Unit }
    }
    @JvmOverloads fun perform(handle: MusicAction, http: HttpClient = this.http): ReadResult<ActionReply> {
        if (handle.owner !== this || !actions.containsKey(handle))
            return ReadResult(error = RequestError(RequestFailure.INVALID, "foreign_music_action"))
        return bound(handle.generation, http) { context, transport ->
            if (!context.signedIn) return@bound ReadResult(error = RequestError(RequestFailure.AUTH, "sign_in_required"))
            val endpoint = handle.value.endpoint
            val path = musicActionPath(endpoint)
                ?: return@bound ReadResult(error = RequestError(RequestFailure.UNSUPPORTED, "music_action_unavailable"))
            val payload = jsonObject(endpoint.payload)
                ?: return@bound ReadResult(error = RequestError(RequestFailure.INVALID, "invalid_music_action"))
            val feedback = if (path == "feedback") payload.normalizedMusicFeedback() else null
            val fields = (feedback ?: payload).encode().removeSurrounding("{", "}")
            val reply = requestAction(musicQuery(path, fields, context), transport, expectedMusicState(path, payload), context = context)
            val result = reply.value
            if (path == "feedback" && reply.ok && result != null && feedbackReply(result.body).processed) {
                ReadResult(result.copy(state = ActionState.CONFIRMED, responseShape = "feedbackResponses"))
            } else reply
        }
    }

    private fun open(route: MusicRoute, http: HttpClient) = load(route, account.snapshot().generation, null, null, http)
    private fun load(route: MusicRoute, generation: Long, key: String?, visitor: String?, http: HttpClient): ReadResult<MusicCatalogPage> =
        bound(generation, http) { snapshot, transport ->
            val context = snapshot.copy(visitor = visitor ?: snapshot.visitor)
            val loaded = when (route) {
                is MusicRoute.Browse -> if (route.authenticated && !context.signedIn)
                    ReadResult(error = RequestError(RequestFailure.AUTH, "sign_in_required"))
                    else if (preferLightReads) loadMusicBrowseProjected(route.id, context, route.params, key, transport)
                    else loadMusicBrowse(route.id, context, route.params, key, transport)
                is MusicRoute.Search -> loadMusicSearch(route.query, context, route.filter, key, transport)
                is MusicRoute.FilteredSearch -> requestObject(musicQuery("search",
                    if (key == null) payload("query" to route.query, "params" to route.params)
                    else payload("continuation" to key), context), transport).let { reply ->
                    reply.value?.let { readMusicPage(it, key != null) } ?: ReadResult(error = reply.error)
                }
                is MusicRoute.Queue -> return@bound ReadResult(error = RequestError(RequestFailure.INVALID, "music_catalog_cursor_required"))
            }
            val page = loaded.value ?: return@bound ReadResult(error = loaded.error)
            val identity = page.visitor ?: context.visitor
            ReadResult(MusicCatalogPage(page, cursor(route, generation, page.nextKey, identity), page.sections.map {
                MusicCatalogSection(it, cursor(route, generation, it.nextKey, identity))
            }, this, generation))
        }
    private fun queue(route: MusicRoute.Queue, generation: Long, key: String?, visitor: String? = null, http: HttpClient = this.http): ReadResult<MusicTrack> =
        bound(generation, http) { snapshot, transport ->
            val context = snapshot.copy(visitor = visitor ?: snapshot.visitor)
            val loaded = if (preferLightReads) loadMusicQueueProjected(route.videoId, context, route.playlistId, key, transport)
                else loadMusicQueue(route.videoId, context, route.playlistId, key, transport)
            val queue = loaded.value ?: return@bound ReadResult(error = loaded.error)
            ReadResult(MusicTrack(queue, cursor(route, generation, queue.nextKey, context.visitor), this, generation))
        }
    private fun cursor(route: MusicRoute, generation: Long, key: String?, visitor: String?): MusicCursor? =
        key?.takeIf(String::isNotBlank)?.let { MusicCursor(this, generation, route, it, visitor).also { cursors[it] = Unit } }
    private fun cursorError(cursor: MusicCursor): RequestError? =
        if (cursor.owner !== this || !cursors.containsKey(cursor))
            RequestError(RequestFailure.INVALID, "foreign_music_cursor") else null
    private fun <T> bound(generation: Long, http: HttpClient = this.http, operation: (RequestContext, HttpClient) -> ReadResult<T>): ReadResult<T> =
        account.runBound(generation) { context -> operation(context, SessionBoundHttp(account, generation, http)) }
}

class MusicAction internal constructor(internal val owner: MusicSession, internal val generation: Long,
    internal val value: PageAction) {
    val title: String? get() = value.title
    val selected: Boolean get() = value.selected
    val isSubscriptionAction: Boolean get() = value.endpoint.name in setOf("subscribeEndpoint", "unsubscribeEndpoint")
    val isUnsubscribeAction: Boolean get() = value.endpoint.name == "unsubscribeEndpoint"
    val historyRemovalCandidate: Boolean get() = value.kind == null &&
        value.endpoint.name == "feedbackEndpoint" && value.feedbackToken() != null
}
class MusicFilterHandle internal constructor(internal val owner: MusicSession, internal val generation: Long,
    internal val value: MusicFilter) {
    val title: String? get() = value.title
    val selected: Boolean get() = value.selected
    /** A selection can be restored from a newly issued handle without persisting that handle. */
    val selectionId: String get() = textDigest(listOf(value.browseId, value.params, value.query).joinToString("\u0000"))
}

private fun musicActionPath(endpoint: ActionEndpoint): String? {
    val path = endpoint.apiUrl?.removePrefix("/youtubei/v1/") ?: when (endpoint.name) {
        "feedbackEndpoint" -> "feedback"
        "subscribeEndpoint" -> "subscription/subscribe"
        "unsubscribeEndpoint" -> "subscription/unsubscribe"
        "likeEndpoint" -> when (jsonObject(endpoint.payload)?.text("status")) {
            "LIKE" -> "like/like"
            "DISLIKE" -> "like/dislike"
            "INDIFFERENT" -> "like/removelike"
            else -> null
        }
        else -> null
    }
    return path?.takeIf { it in setOf("feedback", "like/like", "like/dislike", "like/removelike",
        "subscription/subscribe", "subscription/unsubscribe", "browse/edit_playlist") }
}

private fun Json.Obj.normalizedMusicFeedback(): Json.Obj? {
    val token = text("feedbackToken")?.takeIf(String::isNotBlank) ?: return null
    val extra = arr("extraFeedbackTokens").filterIsInstance<Json.Str>().filter { it.value.isNotBlank() }
    val fields = mutableMapOf<String, Json>(
        "feedbackTokens" to Json.Arr(listOf(Json.Str(token)) + extra),
        "shouldMerge" to Json.Bool(bool("shouldMerge") == true || extra.isNotEmpty()),
        "isFeedbackTokenUnencrypted" to Json.Bool(bool("isFeedbackTokenUnencrypted") == true),
    )
    text("cpn")?.takeIf(String::isNotBlank)?.let { fields["feedbackContext"] = Json.Obj(mapOf("cpn" to Json.Str(it))) }
    return Json.Obj(fields)
}

private fun expectedMusicState(path: String, payload: Json.Obj): ExpectedViewerState? = when (path) {
    "subscription/subscribe", "subscription/unsubscribe" -> {
        val channel = (payload.arr("channelIds").singleOrNull() as? Json.Str)?.value
        channel?.let { ExpectedViewerState(ViewerEntityKind.SUBSCRIPTION, it, (path == "subscription/subscribe").toString()) }
    }
    "like/like", "like/dislike", "like/removelike" -> {
        val video = payload.obj("target")?.text("videoId")
        val state = when (path) {
            "like/like" -> "LIKE"
            "like/dislike" -> "DISLIKE"
            else -> "INDIFFERENT"
        }
        video?.let { ExpectedViewerState(ViewerEntityKind.RATING, it, state) }
    }
    else -> null
}
