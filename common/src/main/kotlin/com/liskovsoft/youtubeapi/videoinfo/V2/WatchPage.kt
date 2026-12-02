package com.liskovsoft.youtubeapi.videoinfo.V2

data class Chapter(val title: String?, val startMs: Long, val thumbnail: String? = null)
data class StoryboardTile(val url: String, val column: Int, val row: Int, val width: Int, val height: Int)
data class StoryboardLevel(val width: Int, val height: Int, val count: Int, val columns: Int, val rows: Int,
    val intervalMs: Long, val name: String, val signature: String)
data class Storyboard(val template: String, val levels: List<StoryboardLevel>) {
    fun tile(timeMs: Long, durationMs: Long, level: Int = levels.lastIndex): StoryboardTile? {
        val grid = levels.getOrNull(level) ?: return null
        val interval = grid.intervalMs.takeIf { it > 0 } ?: (durationMs / grid.count).takeIf { it > 0 } ?: return null
        val frame = (timeMs.coerceAtLeast(0) / interval).coerceAtMost(grid.count.toLong() - 1).toInt()
        val perSheet = grid.columns * grid.rows
        val name = grid.name.replace("\$M", (frame / perSheet).toString())
        val url = template.replace("\$L", level.toString()).replace("\$N", name).replace("\$M", (frame / perSheet).toString())
        return StoryboardTile(urlWithParameter(url, "sigh", grid.signature), frame % grid.columns, (frame % perSheet) / grid.columns, grid.width, grid.height)
    }
}
fun readStoryboard(spec: String?): Storyboard? {
    val parts = spec?.split('|') ?: return null
    val levels = parts.drop(1).mapNotNull { part ->
        val f = part.split('#'); if (f.size < 8) return@mapNotNull null
        val values = f.take(6).map { it.toLongOrNull() ?: return@mapNotNull null }
        if (values.take(5).any { it <= 0 || it > 100000 } || values[5] < 0 || values[3] * values[4] > Int.MAX_VALUE) return@mapNotNull null
        StoryboardLevel(values[0].toInt(), values[1].toInt(), values[2].toInt(), values[3].toInt(), values[4].toInt(), values[5], f[6], f[7])
    }
    return if (levels.isEmpty()) null else Storyboard(parts.first(), levels)
}
data class WatchPage @JvmOverloads constructor(val videoId: String?, val title: String?, val description: String?, val author: String?, val channelId: String?,
    val chapters: List<Chapter>, val related: List<MediaItem>, val nextKey: String?, val commentsKey: String?, val chatKey: String?, val storyboard: Storyboard?,
    val queue: WatchQueue? = null, val resumeSeconds: Long? = null,
    val authorThumbnail: String? = null, val rating: String? = null, val subscribed: Boolean? = null,
    val viewCount: String? = null, val published: String? = null, val commentCount: String? = null,
    val likeCount: String? = null,
    /** Comment-opening capabilities from this same /next response. */
    val commentCreateKey: String? = null, val commentSortOptions: List<CommentSort> = emptyList(),
    val commentsTurnedOff: Boolean = false) {
    // A parser/copy cannot grant discussion routes; only a successful network opening attaches them.
    internal var discussionOpening: WatchDiscussionOpening? = null
}
fun watchPage(body: String, videoId: String? = null): WatchPage {
    return watchPage(jsonObject(body), videoId)
}
private val WATCH_PAGE_TAGS = setOf(
    "videoPrimaryInfoRenderer", "videoSecondaryInfoRenderer", "chapterRenderer",
    "macroMarkersListItemRenderer", "liveChatRenderer", "segmentedLikeDislikeButtonViewModel",
    "likeButtonRenderer", "playerStoryboardSpecRenderer", "subscribeButtonRenderer",
    "commentsEntryPointRenderer", "engagementPanelSectionListRenderer", "messageRenderer",
    "slimVideoMetadataSectionRenderer", "slimVideoInformationRenderer",
    "videoMetadataViewModel", "slimOwnerRenderer",
)
internal fun watchPage(root: Json.Obj?, videoId: String?): WatchPage {
    val nodes = root?.collectObjects(WATCH_PAGE_TAGS).orEmpty()
    val singleColumn = root?.path("contents", "singleColumnWatchNextResults")
    val metadata = singleColumn?.path("results", "results")?.let { results ->
        results.objects("videoMetadataRenderer").firstOrNull()
            ?: results.objects("musicWatchMetadataRenderer").firstOrNull()
    }
    val slimMeta = nodes["videoMetadataViewModel"]?.firstOrNull()
    val slimInfo = nodes["slimVideoInformationRenderer"]?.firstOrNull()
    val slimSubtitle = slimMeta?.path("videoSubtitle", "videoSubtitleViewModel")
    val slimOwner = nodes["slimOwnerRenderer"]?.firstOrNull()
    val primary = nodes["videoPrimaryInfoRenderer"]?.firstOrNull() ?: metadata
    val secondary = nodes["videoSecondaryInfoRenderer"]?.firstOrNull() ?: metadata
    val controls = root?.path("transportControls", "transportControlsRenderer")
    fun control(type: String) = controls?.arr("buttons")?.mapNotNull { it as? Json.Obj }
        ?.firstOrNull { it.text("type") == "TRANSPORT_CONTROLS_BUTTON_TYPE_$type" }?.obj("button")
    val owner = secondary?.path("owner", "videoOwnerRenderer")
        ?: slimOwner
        ?: controls?.path("channelButton", "videoOwnerRenderer")
        ?: control("CHANNEL_BUTTON")?.obj("videoOwnerRenderer")
    val details = root?.obj("videoDetails")
    val chapters = (nodes["chapterRenderer"].orEmpty().mapNotNull { it.long("timeRangeStartMillis")?.let { ms -> Chapter(it.display("title"), ms, it.thumbnail("thumbnail")) } } +
        nodes["macroMarkersListItemRenderer"].orEmpty().mapNotNull {
            it.path("onTap", "watchEndpoint")?.long("startTimeSeconds")?.let { sec -> Chapter(it.display("title"), sec * 1000, it.thumbnail("thumbnail")) }
        }).filter { it.startMs >= 0 }.distinctBy { it.startMs }.sortedBy { it.startMs }
    // Continuation cards can accompany an empty pivot; exclude autoplay from initial pages.
    val recommendations = root?.obj("continuationContents")
        ?: if (singleColumn != null) {
            singleColumn.path("pivot", "pivot")
                ?: singleColumn.path("pivot", "sectionListRenderer")
                ?: singleColumn.path("results", "results")?.let { results ->
                    val sections = results.arr("contents").mapNotNull { (it as? Json.Obj)?.obj("itemSectionRenderer") }
                    if (sections.isNotEmpty()) Json.Arr(sections) else null
                }
        } else {
            root?.path("contents", "twoColumnWatchNextResults", "secondaryResults", "secondaryResults") ?: root
        }
    val liveChat = nodes["liveChatRenderer"]?.firstOrNull()
    val queue = root?.let(::readWatchQueue)
    val like = controls?.path("likeButton", "toggleButtonRenderer") ?: control("LIKE_BUTTON")?.obj("toggleButtonRenderer")
    val dislike = controls?.path("dislikeButton", "toggleButtonRenderer") ?: control("DISLIKE_BUTTON")?.obj("toggleButtonRenderer")
    val likeRenderer = metadata?.path("likeButton", "likeButtonRenderer")
        ?: controls?.objects("likeButtonRenderer")?.firstOrNull()
    val likeButton = nodes["segmentedLikeDislikeButtonViewModel"]?.firstOrNull()
        ?.obj("likeButtonViewModel")?.objects("defaultButtonViewModel")?.firstOrNull()?.obj("buttonViewModel")
    val targetVideoId = videoId ?: details?.text("videoId") ?: metadata?.text("videoId")
    val ownerChannelId = owner?.path("navigationEndpoint", "browseEndpoint")?.text("browseId")
        ?: owner?.objects("browseEndpoint")?.firstNotNullOfOrNull { it.text("browseId")?.takeIf { id -> id.startsWith("UC") } }
        ?: owner?.path("subscribeButton", "subscribeButtonRenderer")?.text("channelId") ?: details?.text("channelId")
    val viewerSubscription = ownerChannelId?.let { channel ->
        root?.let { viewerEntityState(it, ViewerEntityKind.SUBSCRIPTION, channel) }
    }
    val viewerRating = root?.let { current ->
        targetVideoId?.let {
            viewerEntityState(current, ViewerEntityKind.RATING, it)
        }
    }
    val rating = if (viewerRating != null) viewerRating.state else when {
        like?.bool("isToggled") == true -> "LIKE"
        dislike?.bool("isToggled") == true -> "DISLIKE"
        like?.bool("isToggled") != null || dislike?.bool("isToggled") != null -> "INDIFFERENT"
        else -> metadata?.text("likeStatus") ?: nodes["likeButtonRenderer"]?.firstOrNull()?.text("likeStatus")
            ?: root?.let { inlineViewerEntityState(it, ViewerEntityKind.RATING, targetVideoId) }
    }
    return WatchPage(details?.text("videoId") ?: metadata?.text("videoId") ?: videoId,
        primary?.display("title") ?: slimMeta?.display("title") ?: slimInfo?.display("title") ?: details?.text("title"),
        secondary?.display("description") ?: secondary?.obj("attributedDescription")?.text("content") ?: details?.text("shortDescription"),
        // A TV transport button may say "Channel" and open a panel; it is a label,
        // not an owner. Music pages publish their artist in the metadata byline.
        owner?.display("title")?.takeIf {
            owner.path("navigationEndpoint", "showEngagementPanelEndpoint") == null
        } ?: slimOwner?.text("channelName") ?: metadata?.display("byline") ?: details?.text("author"),
        ownerChannelId, chapters,
        recommendations?.let(::contentItems).orEmpty(), recommendations?.let(::pageKey), root?.let(::commentKey), liveChat?.let(::pageKey),
        readStoryboard(nodes["playerStoryboardSpecRenderer"]?.firstOrNull()?.text("spec")), queue,
        root?.let { resumeSeconds(it, queue, details?.text("videoId") ?: metadata?.text("videoId") ?: videoId) },
        owner?.thumbnail("thumbnail"),
        rating,
        if (viewerSubscription != null) viewerSubscription.state?.toBooleanStrictOrNull() else
        controls?.path("subscribeButton", "toggleButtonRenderer")?.bool("isToggled")
            ?: owner?.obj("subscriptionButton")?.bool("subscribed") ?: owner?.bool("subscribed")
            ?: nodes["subscribeButtonRenderer"]?.firstOrNull()?.bool("subscribed"),
        primary?.objects("videoViewCountRenderer")?.firstOrNull()?.let { it.display("shortViewCount") ?: it.display("viewCount") }
            ?: primary?.display("shortViewCountText") ?: primary?.display("viewCountText")
            ?: slimSubtitle?.display("viewCount") ?: slimInfo?.display("collapsedSubtitle"),
        primary?.display("dateText") ?: metadata?.display("publishedTimeText") ?: metadata?.display("publishedTime")
            ?: slimSubtitle?.display("date"),
        nodes["commentsEntryPointRenderer"]?.firstOrNull()?.display("commentCount")
            ?: nodes["engagementPanelSectionListRenderer"]?.firstOrNull {
                it.text("panelIdentifier") in setOf("engagement-panel-comments-section", "comment-item-section")
            }?.objects("engagementPanelTitleHeaderRenderer")?.firstOrNull()?.display("contextualInfo"),
        likeRenderer?.let { it.display("likeCountText") ?: it.long("likeCount")?.toString() }
            ?: like?.display("defaultText")?.takeIf { text -> text.any(Char::isDigit) }
            ?: likeButton?.text("title")?.takeIf { text -> text.any(Char::isDigit) },
        root?.let { commentCreateKey(it) }, root?.let(::commentSortOptions).orEmpty(),
        nodes["messageRenderer"].orEmpty().any { it.display("text")?.contains("Comments are turned off", true) == true })
}
private const val WATCH_METADATA_FIELDS =
    "contents/twoColumnWatchNextResults/results,contents/singleColumnWatchNextResults/results,transportControls," +
        "engagementPanels(engagementPanelSectionListRenderer(panelIdentifier,header)),frameworkUpdates/entityBatchUpdate"
private const val WATCH_RESUME_FIELDS =
    "currentVideoEndpoint/watchEndpoint,contents/twoColumnWatchNextResults/playlist,contents/singleColumnWatchNextResults/playlist"
internal const val WATCH_WEB_FIELDS =
    "currentVideoEndpoint,frameworkUpdates,onResponseReceivedEndpoints,continuationContents," +
        "contents/singleColumnWatchNextResults," +
        "contents/twoColumnWatchNextResults(results,secondaryResults,playlist,conversationBar)," +
        "engagementPanels"

private const val MWEB_WATCH_FIELDS =
    "contents,currentVideoEndpoint,engagementPanels,frameworkUpdates"

/** Lightweight /next read for metadata hydration (e.g. Shorts) without recommendations or comment threads. */
@JvmOverloads
fun loadWatchMetadata(videoId: String, context: RequestContext = RequestContext(),
    http: HttpClient = JvmHttpClient()): ReadResult<WatchPage> {
    if (!videoIdAccepted(videoId)) return ReadResult(error = RequestError(RequestFailure.INVALID, "invalid_video_id"))
    val reply = requestObjectProjected(youtubeQuery(YOUTUBE_API + "next", payload("videoId" to videoId), context), WATCH_METADATA_FIELDS, http)
    if (!reply.ok) return ReadResult(error = reply.error)
    return readWatchPage(reply.value!!, videoId, false)
}

/** Lightweight /next read projected only to account resume position endpoints. */
@JvmOverloads
fun loadWatchResume(videoId: String, context: RequestContext = RequestContext(),
    http: HttpClient = JvmHttpClient()): ReadResult<Long?> {
    if (!videoIdAccepted(videoId)) return ReadResult(error = RequestError(RequestFailure.INVALID, "invalid_video_id"))
    val reply = requestObjectProjected(youtubeQuery(YOUTUBE_API + "next", payload("videoId" to videoId), context), WATCH_RESUME_FIELDS, http)
    if (!reply.ok) return ReadResult(error = reply.error)
    val root = reply.value!!
    return ReadResult(resumeSeconds(root, readWatchQueue(root), videoId))
}

@JvmOverloads
fun loadWatch(videoId: String?, context: RequestContext = RequestContext(), continuation: String? = null,
    http: HttpClient = JvmHttpClient(), playlistId: String? = null, index: Int? = null, params: String? = null): ReadResult<WatchPage> {
    if (continuation == null && (videoId == null || !videoIdAccepted(videoId))) return ReadResult(error = RequestError(RequestFailure.INVALID, "invalid_video_id"))
    if (index != null && index < 0) return ReadResult(error = RequestError(RequestFailure.INVALID, "invalid_queue_index"))
    val fields = if (continuation != null) payload("continuation" to continuation) else
        payload("videoId" to videoId, "playlistId" to playlistId, "params" to params) + if (index == null) "" else ",\"index\":$index"
    val reply = requestObject(youtubeQuery(YOUTUBE_API + "next", fields, context).withCompactResponse(), http)
    if (!reply.ok) return ReadResult(error = reply.error)
    val root = reply.value!!
    val parsed = readWatchPage(root, videoId, continuation != null)
    if (parsed.ok && continuation == null && videoId != null) {
        val page = parsed.value!!
        page.discussionOpening = WatchDiscussionOpening(context.ledgerScope(), context.language, context.region,
            parseDiscussionOpening(root, videoId, page))
    }
    return parsed
}

/**
 * Lightweight /next read:
 * - Anonymous initial watch uses MWEB (~52% smaller raw JSON than desktop WEB).
 * - Signed-in initial watch uses desktop WEB with nested [WATCH_WEB_FIELDS] projection (~42% smaller than unprojected WEB,
 *   stripping playerOverlays, topbar, hover previews, and telemetry while preserving every signed-in/discussion field).
 * Continuations, playlist/queue routes, and parse fallbacks transparently use desktop WEB.
 */
@JvmOverloads
fun loadWatchLight(videoId: String?, context: RequestContext = RequestContext(), continuation: String? = null,
    http: HttpClient = JvmHttpClient(), playlistId: String? = null, index: Int? = null, params: String? = null): ReadResult<WatchPage> {
    if (continuation == null && playlistId == null && index == null && params == null &&
        videoId != null && videoIdAccepted(videoId)) {
        if (!context.signedIn) {
            val base = contextualQuery(
                mwebQuery(YOUTUBE_API + "next", payload("videoId" to videoId), context.visitor),
                context,
            )
            val reply = requestObjectProjected(base, MWEB_WATCH_FIELDS, http)
            if (!reply.ok) {
                val kind = reply.error?.kind
                if (kind == RequestFailure.VERIFICATION || kind == RequestFailure.CANCELLED) {
                    return ReadResult(error = reply.error)
                }
            } else {
                val root = reply.value!!
                val parsed = readWatchPage(root, videoId, false)
                if (parsed.ok) {
                    val page = parsed.value!!
                    val missingMwebRelated = root.path("contents", "singleColumnWatchNextResults") != null &&
                        page.related.isEmpty()
                    if (!page.title.isNullOrBlank() && !missingMwebRelated) {
                        page.discussionOpening = WatchDiscussionOpening(context.ledgerScope(), context.language, context.region,
                            parseDiscussionOpening(root, videoId, page))
                        return parsed
                    }
                }
            }
        } else {
            val query = youtubeQuery(YOUTUBE_API + "next", payload("videoId" to videoId), context)
                .withFields(WATCH_WEB_FIELDS)
            val reply = requestObject(query, http)
            if (!reply.ok) {
                // If YouTube rejects a field mask with HTTP 400, transparently retry unprojected desktop WEB.
                if (reply.error?.status == 400) {
                    return loadWatch(videoId, context, continuation, http, playlistId, index, params)
                }
                return ReadResult(error = reply.error)
            }
            val root = reply.value!!
            val parsed = readWatchPage(root, videoId, false)
            if (parsed.ok) {
                val page = parsed.value!!
                val strippedSecondary = root.path("contents", "twoColumnWatchNextResults", "secondaryResults") != null &&
                    page.related.isEmpty() && page.nextKey == null
                if (!page.title.isNullOrBlank() && !strippedSecondary) {
                    page.discussionOpening = WatchDiscussionOpening(context.ledgerScope(), context.language, context.region,
                        parseDiscussionOpening(root, videoId, page))
                    return parsed
                }
            }
            // Parse failure or stripped title/related under projection: transparently retry unprojected desktop WEB.
            return loadWatch(videoId, context, continuation, http, playlistId, index, params)
        }
    }
    return loadWatch(videoId, context, continuation, http, playlistId, index, params)
}
