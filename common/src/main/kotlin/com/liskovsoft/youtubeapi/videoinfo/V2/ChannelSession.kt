package com.liskovsoft.youtubeapi.videoinfo.V2

import java.util.Collections
import java.util.Locale
import java.util.WeakHashMap
import java.util.concurrent.ConcurrentHashMap

/** Semantic channel surfaces. UNKNOWN stays visible without guessing from a translated title. */
enum class ChannelTabKind { HOME, VIDEOS, SHORTS, LIVE, PLAYLISTS, POSTS, UNKNOWN }

/** Opens channel capabilities using one account generation and the endpoints actually returned by the service. */
class ChannelSession @JvmOverloads constructor(private val session: AccountSession, private val http: HttpClient = JvmHttpClient(),
    internal val preferLightReads: Boolean = false) {
    private val issuedHandles = Collections.synchronizedMap(WeakHashMap<ChannelHandle, Boolean>())
    private val authors = Collections.synchronizedMap(WeakHashMap<ChannelHandle, AuthorInfo>())
    internal fun issued(handle: ChannelHandle): Boolean = issuedHandles.containsKey(handle)
    internal fun author(handle: ChannelHandle): AuthorInfo? = if (issued(handle)) authors[handle] else null

    @JvmOverloads fun open(channelIdOrHandle: String, http: HttpClient = this.http): ReadResult<ChannelHandle> {
        val generation = session.snapshot().generation
        return session.runBound(generation) { context ->
            if (!CHANNEL_ID.matches(channelIdOrHandle) && !CHANNEL_HANDLE.matches(channelIdOrHandle))
                return@runBound channelFailure(RequestFailure.INVALID, "invalid_channel_identity")
            val boundHttp = SessionBoundHttp(session, generation, http)
            val resolved = resolveChannelId(channelIdOrHandle, context, boundHttp)
            if (!resolved.ok) return@runBound ReadResult(error = resolved.error)
            val id = resolved.value ?: return@runBound ReadResult(error = resolved.error)
            if (!CHANNEL_ID.matches(id)) return@runBound channelFailure(RequestFailure.PARSE, "resolved_identity_is_not_a_channel")
            var root: Json.Obj? = null
            var parsedChannel: ChannelPage? = null
            var tabs: List<BrowseTab>? = null
            var initialPosts: PostPage? = null
            if (preferLightReads && !context.signedIn) {
                val mweb = requestObject(contextualQuery(
                    mwebQuery(YOUTUBE_API + "browse", payload("browseId" to id), context.visitor), context
                ).withCompactResponse(), boundHttp)
                if (!mweb.ok) return@runBound ReadResult(error = mweb.error)
                val mwebRoot = mweb.value ?: return@runBound channelFailure(RequestFailure.PARSE, "unknown_channel_tabs")
                val mwebParsed = readChannelPage(mwebRoot, id, false)
                val mwebChannel = mwebParsed.value
                val mwebTabs = if (mwebParsed.ok && mwebChannel != null && mwebChannel.id == id) ownedChannelTabs(mwebRoot, id) else null
                val mwebPosts = if (mwebTabs != null) ownedInitialChannelPosts(mwebRoot, id) else null
                if (mwebTabs != null && mwebPosts != null) {
                    root = mwebRoot
                    parsedChannel = mwebChannel
                    tabs = mwebTabs
                    initialPosts = mwebPosts
                }
            }
            if (root == null) {
                val response = if (preferLightReads) {
                    requestObjectProjected(channelQuery(id, context), CHANNEL_WEB_FIELDS, boundHttp)
                } else {
                    requestObject(channelQuery(id, context).withCompactResponse(), boundHttp)
                }
                if (!response.ok) return@runBound ReadResult(error = response.error)
                val webRoot = response.value ?: return@runBound channelFailure(RequestFailure.PARSE, "unknown_channel_tabs")
                val parsed = readChannelPage(webRoot, id, false)
                if (!parsed.ok) return@runBound ReadResult(error = parsed.error)
                val channelValue = parsed.value ?: return@runBound channelFailure(RequestFailure.PARSE, "channel_identity_mismatch")
                if (channelValue.id != id) return@runBound channelFailure(RequestFailure.PARSE, "channel_identity_mismatch")
                root = webRoot
                parsedChannel = channelValue
                tabs = ownedChannelTabs(webRoot, id)
                    ?: return@runBound channelFailure(RequestFailure.PARSE, "unknown_channel_tabs")
                initialPosts = ownedInitialChannelPosts(webRoot, id)
                    ?: return@runBound channelFailure(RequestFailure.PARSE, "unknown_post_page")
            }
            val finalRoot = requireNotNull(root)
            val channel = requireNotNull(parsedChannel).let { it.copy(page = it.page.copy(tabs = requireNotNull(tabs))) }
            val videoItems = ownedChannelVideoItems(finalRoot, id, channel.page, ChannelVideoResponseRole.OPENING)
            val searchParams = finalRoot.objects("expandableTabRenderer").firstNotNullOfOrNull {
                (it.path("endpoint", "browseEndpoint") ?: it.path("navigationEndpoint", "browseEndpoint"))?.text("params")
            }
            ReadResult(ChannelHandle(session, generation, this.http, channel, requireNotNull(initialPosts), this, videoItems, searchParams).also {
                issuedHandles[it] = true
                ownedChannelAuthor(finalRoot, id).takeIf { author -> author.channelId == id }?.let { author -> authors[it] = author }
            })
        }
    }
    companion object {
        private const val CHANNEL_WEB_FIELDS = "header,metadata,contents,onResponseReceivedActions,frameworkUpdates"
        private val CHANNEL_ID = Regex("UC[A-Za-z0-9_-]{22}")
        private val CHANNEL_HANDLE = Regex("@[^\\s/?#]{1,100}")
    }
}

/** A reusable opened channel. All route/cursor ownership stays inside MSC. */
class ChannelHandle @JvmOverloads internal constructor(private val session: AccountSession, private val generation: Long,
    private val http: HttpClient, val channel: ChannelPage, private val initialPosts: PostPage,
    private val issuer: ChannelSession? = null, private val initialVideoItems: Set<MediaItem> = emptySet(),
    private val searchParams: String? = null) {
    private data class OpenedTab(val page: BrowsePage, val ownerDisplayItems: Set<MediaItem> = emptySet(),
        val ownerDisplayScope: Boolean = false)
    private val routes = channel.page.tabs.toList()
    private val openedTabs = ConcurrentHashMap<ChannelTabKind, OpenedTab>()
    private val tabCursors = Collections.synchronizedMap(WeakHashMap<ChannelTabCursor, Boolean>())
    private val postCursors = Collections.synchronizedMap(WeakHashMap<ChannelPostsCursor, Boolean>())
    private val searchCursors = Collections.synchronizedMap(WeakHashMap<ChannelSearchCursor, Boolean>())
    @Volatile private var openedPosts: PostPage? = null
    val availableTabs: List<ChannelTabKind> = Collections.unmodifiableList(routes.map { it.kind }.distinct())
    internal fun ownedBy(account: AccountSession): Boolean = session === account
    internal fun preparedAuthor(): AuthorInfo? = issuer?.author(this)

    private fun <T> bound(operation: (RequestContext) -> ReadResult<T>): ReadResult<T> =
        if (issuer?.issued(this) != true) channelFailure(RequestFailure.INVALID, "unissued_channel_handle")
        else session.runBound(generation, operation)

    @JvmOverloads fun openTab(kind: ChannelTabKind, http: HttpClient = this.http): ReadResult<ChannelTabPage> = bound { context ->
        if (kind == ChannelTabKind.UNKNOWN) return@bound channelFailure(RequestFailure.UNSUPPORTED, "unknown_channel_tab")
        if (kind == ChannelTabKind.POSTS) return@bound channelFailure(RequestFailure.UNSUPPORTED, "channel_posts_requires_typed_reader")
        val tab = route(kind) ?: return@bound channelFailure(RequestFailure.UNSUPPORTED, "channel_tab_unavailable_or_ambiguous")
        val scope = kind == ChannelTabKind.VIDEOS && (tab.browseId == null || tab.browseId == channel.id)
        val page = openedTabs[kind] ?: if (tab.selected) OpenedTab(channel.page,
            if (scope) initialVideoItems else emptySet(), scope) else {
            if (!navigable(tab)) return@bound channelFailure(RequestFailure.UNSUPPORTED, "channel_tab_has_no_navigation_capability")
            val loaded = readTab(kind, tab.browseId ?: channel.id, context, tab.params, http = http)
            val tabPage = loaded.value ?: return@bound ReadResult(error = loaded.error)
            tabPage
        }
        openedTabs[kind] = page
        ReadResult(tabPage(kind, page))
    }

    @JvmOverloads fun next(cursor: ChannelTabCursor, http: HttpClient = this.http): ReadResult<ChannelTabPage> {
        if (cursor.owner !== this || !tabCursors.containsKey(cursor)) return channelFailure(RequestFailure.INVALID, "foreign_channel_cursor")
        return bound { context ->
            val loaded = readTab(cursor.kind, null, context, continuation = cursor.key, ownerDisplayScope = tabCursors[cursor] == true, http = http)
            val tabPage = loaded.value ?: return@bound ReadResult(error = loaded.error)
            ReadResult(tabPage(cursor.kind, tabPage))
        }
    }

    @JvmOverloads fun openPosts(http: HttpClient = this.http): ReadResult<ChannelPostsPage> = bound { context ->
        val tab = route(ChannelTabKind.POSTS)
            ?: return@bound channelFailure(RequestFailure.UNSUPPORTED, "channel_posts_unavailable_or_ambiguous")
        val channelId = channel.id ?: return@bound channelFailure(RequestFailure.INVALID, "missing_channel_id")
        val page = openedPosts ?: if (tab.selected) initialPosts else {
            if (!navigable(tab)) return@bound channelFailure(RequestFailure.UNSUPPORTED, "channel_tab_has_no_navigation_capability")
            val loaded = loadChannelPostsDirect(tab.browseId ?: channelId, context, tab.params, http = SessionBoundHttp(session, generation, http))
            loaded.value ?: return@bound ReadResult(error = loaded.error)
        }
        openedPosts = page
        ReadResult(postsPage(page))
    }

    @JvmOverloads fun nextPosts(cursor: ChannelPostsCursor, http: HttpClient = this.http): ReadResult<ChannelPostsPage> {
        if (cursor.owner !== this || !postCursors.containsKey(cursor)) return channelFailure(RequestFailure.INVALID, "foreign_channel_posts_cursor")
        return bound { context ->
            val tab = route(ChannelTabKind.POSTS)
                ?: return@bound channelFailure(RequestFailure.UNSUPPORTED, "channel_posts_unavailable_or_ambiguous")
            val channelId = channel.id ?: return@bound channelFailure(RequestFailure.INVALID, "missing_channel_id")
            val loaded = loadChannelPostsDirect(tab.browseId ?: channelId, context, continuation = cursor.key, http = SessionBoundHttp(session, generation, http))
            val posts = loaded.value ?: return@bound ReadResult(error = loaded.error)
            ReadResult(postsPage(posts))
        }
    }

    private fun route(kind: ChannelTabKind): BrowseTab? = routes.filter { it.kind == kind }.singleOrNull()

    @JvmOverloads fun search(query: String, http: HttpClient = this.http): ReadResult<ChannelSearchPage> = bound { context ->
        if (query.isBlank()) return@bound channelFailure(RequestFailure.INVALID, "missing_search_query")
        val channelId = channel.id ?: return@bound channelFailure(RequestFailure.INVALID, "missing_channel_id")
        val loaded = loadChannel(channelId, context, params = searchParams, search = query.trim(),
            http = SessionBoundHttp(session, generation, http))
        val channelPage = loaded.value ?: return@bound ReadResult(error = loaded.error)
        ReadResult(searchPage(channelPage.page))
    }

    @JvmOverloads fun nextSearch(cursor: ChannelSearchCursor, http: HttpClient = this.http): ReadResult<ChannelSearchPage> {
        if (cursor.owner !== this || !searchCursors.containsKey(cursor))
            return channelFailure(RequestFailure.INVALID, "foreign_channel_search_cursor")
        return bound { context ->
            val channelId = channel.id ?: return@bound channelFailure(RequestFailure.INVALID, "missing_channel_id")
            val loaded = loadChannel(channelId, context, continuation = cursor.key,
                http = SessionBoundHttp(session, generation, http))
            val channelPage = loaded.value ?: return@bound ReadResult(error = loaded.error)
            ReadResult(searchPage(channelPage.page))
        }
    }

    private fun searchPage(page: BrowsePage) = ChannelSearchPage(page,
        page.nextKey?.takeIf(String::isNotBlank)?.let { key ->
            ChannelSearchCursor(this, key).also { searchCursors[it] = true }
        })
    private fun navigable(tab: BrowseTab) = channelTabHasNavigation(tab, channel.id)
    private fun readTab(kind: ChannelTabKind, id: String?, context: RequestContext, params: String? = null,
        continuation: String? = null, ownerDisplayScope: Boolean = kind == ChannelTabKind.VIDEOS && id == channel.id, http: HttpClient = this.http): ReadResult<OpenedTab> {
        val bound = SessionBoundHttp(session, generation, http)
        val base = browseQuery(id, context, params, continuation)
        val parsed = if (issuer?.preferLightReads == true) {
            requestProjected(base, BROWSE_COMPACT_FIELDS, bound) { root ->
                readBrowsePage(root, continuation != null).let { res ->
                    if (res.ok) ReadResult(root to res.value!!) else ReadResult(error = res.error)
                }
            }
        } else {
            val response = requestObject(base.withCompactResponse(), bound)
            if (!response.ok) ReadResult(error = response.error)
            else readBrowsePage(response.value!!, continuation != null).let { res ->
                if (res.ok) ReadResult(response.value!! to res.value!!) else ReadResult(error = res.error)
            }
        }
        val (webRoot, page) = parsed.value ?: return ReadResult(error = parsed.error)
        val channelId = channel.id ?: return channelFailure(RequestFailure.INVALID, "missing_channel_id")
        val items = if (ownerDisplayScope) ownedChannelVideoItems(webRoot, channelId, page,
            if (continuation == null) ChannelVideoResponseRole.ISSUED_TAB else ChannelVideoResponseRole.ISSUED_CONTINUATION) else emptySet()
        return ReadResult(OpenedTab(page, items, ownerDisplayScope))
    }
    private fun tabPage(kind: ChannelTabKind, opened: OpenedTab): ChannelTabPage {
        val page = opened.page
        return ChannelTabPage(kind, page,
            page.nextKey?.takeIf(String::isNotBlank)?.let { ChannelTabCursor(this, kind, it).also { cursor -> tabCursors[cursor] = opened.ownerDisplayScope } }, opened.ownerDisplayItems)
    }
    private fun postsPage(page: PostPage) = ChannelPostsPage(page,
        page.nextKey?.takeIf(String::isNotBlank)?.let { ChannelPostsCursor(this, it).also { cursor -> postCursors[cursor] = true } })
    override fun toString() = "ChannelHandle(availableTabs=$availableTabs)"
}

class ChannelTabPage internal constructor(val kind: ChannelTabKind, val page: BrowsePage, val next: ChannelTabCursor?,
    internal val ownerDisplayItems: Set<MediaItem>)
class ChannelPostsPage internal constructor(val page: PostPage, val next: ChannelPostsCursor?)
class ChannelSearchPage internal constructor(val page: BrowsePage, val next: ChannelSearchCursor?)
class ChannelSearchCursor internal constructor(internal val owner: ChannelHandle, internal val key: String) {
    override fun toString() = "ChannelSearchCursor"
}
class ChannelTabCursor internal constructor(internal val owner: ChannelHandle, val kind: ChannelTabKind, internal val key: String) {
    override fun toString() = "ChannelTabCursor(kind=$kind)"
}
class ChannelPostsCursor internal constructor(internal val owner: ChannelHandle, internal val key: String) {
    override fun toString() = "ChannelPostsCursor"
}

internal fun channelTabHasNavigation(tab: BrowseTab, channelId: String?): Boolean =
    !tab.params.isNullOrBlank() ||
        tab.kind == ChannelTabKind.HOME && channelId != null && tab.browseId == channelId ||
        tab.browseId?.let { it != channelId && videoIdAccepted(it) } == true

/** Stable protocol identifiers/URL paths only. A translated label is never a route identifier. */
internal fun channelTabKind(identifier: String?, endpointUrl: String?): ChannelTabKind {
    fun named(value: String?) = when (value?.lowercase(Locale.ROOT)) {
        "featured", "home" -> ChannelTabKind.HOME
        "videos" -> ChannelTabKind.VIDEOS
        "shorts" -> ChannelTabKind.SHORTS
        "streams", "live" -> ChannelTabKind.LIVE
        "playlists" -> ChannelTabKind.PLAYLISTS
        "community", "posts" -> ChannelTabKind.POSTS
        else -> null
    }
    val fromIdentifier = named(identifier)
    val uri = endpointUrl?.let(::parseUri)
    val allowed = uri != null && uri.rawUserInfo == null && uri.fragment == null &&
        (uri.rawAuthority == null && uri.scheme == null && uri.path?.startsWith('/') == true ||
            uri.scheme == "https" && uri.host in setOf("www.youtube.com", "youtube.com", "m.youtube.com") && uri.port in listOf(-1, 443))
    val path = uri?.path.orEmpty().trim('/').split('/')
    val channelSegments = when {
        path.firstOrNull()?.startsWith('@') == true -> 1
        path.firstOrNull() in setOf("channel", "c", "user") && path.getOrNull(1)?.isNotBlank() == true -> 2
        else -> -1
    }
    val fromUrl = if (allowed && channelSegments >= 0) when (path.size) {
        channelSegments -> ChannelTabKind.HOME
        channelSegments + 1 -> named(path.last())
        else -> null
    } else null
    return if (fromIdentifier != null && fromUrl != null && fromIdentifier != fromUrl) ChannelTabKind.UNKNOWN
        else fromIdentifier ?: fromUrl ?: ChannelTabKind.UNKNOWN
}

private fun <T> channelFailure(kind: RequestFailure, code: String) = ReadResult<T>(error = RequestError(kind, code))
