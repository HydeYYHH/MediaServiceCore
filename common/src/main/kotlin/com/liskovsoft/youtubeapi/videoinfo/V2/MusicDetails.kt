package com.liskovsoft.youtubeapi.videoinfo.V2

data class MusicQueue @JvmOverloads constructor(
    val items: List<MusicItem>, val nextKey: String?, val lyricsId: String?, val relatedId: String?,
    val current: MusicItem?, val alternatives: List<MusicItem> = emptyList(),
    val lyricsParams: String? = null, val relatedParams: String? = null,
)
data class MusicLyricLine(val text: String, val startMs: Long, val endMs: Long? = null)
data class MusicLyrics(val text: String, val source: String?, val lines: List<MusicLyricLine> = emptyList())

@JvmOverloads fun musicNextQuery(videoId: String?, context: RequestContext = RequestContext(), playlistId: String? = null,
    continuation: String? = null): PlayerQuery {
    if (videoId.isNullOrBlank() && playlistId.isNullOrBlank() && continuation.isNullOrBlank()) return PlayerQuery("", emptyMap(), "")
    if (videoId != null && !videoIdAccepted(videoId)) return PlayerQuery("", emptyMap(), "")
    val fields = if (continuation != null) payload("continuation" to continuation)
        else payload("videoId" to videoId, "playlistId" to playlistId) +
            ",\"enablePersistentPlaylistPanel\":true,\"isAudioOnly\":true,\"tunerSettingValue\":\"AUTOMIX_SETTING_NORMAL\""
    return musicQuery("next", fields, context)
}

private const val MUSIC_QUEUE_VIDEO_FIELDS =
    "playlistPanelVideoRenderer(videoId,title,shortBylineText,longBylineText,lengthText,thumbnail," +
        "navigationEndpoint/watchEndpoint(videoId,playlistId,params,watchEndpointMusicSupportedConfigs),badges)"

private const val MUSIC_QUEUE_WRAPPER_FIELDS =
    "playlistPanelVideoWrapperRenderer(primaryRenderer/$MUSIC_QUEUE_VIDEO_FIELDS,counterpart/counterpartRenderer/$MUSIC_QUEUE_VIDEO_FIELDS)"

internal const val MUSIC_QUEUE_FIELDS =
    "contents/singleColumnMusicWatchNextResultsRenderer/tabbedRenderer/watchNextTabbedResultsRenderer/tabs/tabRenderer(" +
        "content/musicQueueRenderer/content/playlistPanelRenderer(contents($MUSIC_QUEUE_VIDEO_FIELDS,$MUSIC_QUEUE_WRAPPER_FIELDS),continuations)," +
        "endpoint/browseEndpoint(browseId,params,browseEndpointContextSupportedConfigs/browseEndpointContextMusicConfig/pageType))," +
        "continuationContents/playlistPanelContinuation(contents($MUSIC_QUEUE_VIDEO_FIELDS,$MUSIC_QUEUE_WRAPPER_FIELDS),continuations)"

@JvmOverloads fun loadMusicQueue(videoId: String?, context: RequestContext = RequestContext(), playlistId: String? = null,
    continuation: String? = null, http: HttpClient = JvmHttpClient()): ReadResult<MusicQueue> {
    val reply = requestObject(musicNextQuery(videoId, context, playlistId, continuation), http)
    if (!reply.ok) return ReadResult(error = reply.error)
    return parseMusicQueue(reply.value!!, videoId, continuation)
}

internal fun loadMusicQueueProjected(videoId: String?, context: RequestContext = RequestContext(), playlistId: String? = null,
    continuation: String? = null, http: HttpClient = JvmHttpClient()): ReadResult<MusicQueue> {
    val base = musicNextQuery(videoId, context, playlistId, continuation)
    if (base.url.isEmpty()) return ReadResult(error = RequestError(RequestFailure.INVALID, "missing_music_queue"))
    return requestProjected(base, MUSIC_QUEUE_FIELDS, http) { parseMusicQueue(it, videoId, continuation) }
}

private fun parseMusicQueue(root: Json.Obj, videoId: String?, continuation: String?): ReadResult<MusicQueue> {
    val tabs = root.path("contents", "singleColumnMusicWatchNextResultsRenderer", "tabbedRenderer", "watchNextTabbedResultsRenderer")
        ?.arr("tabs").orEmpty().mapNotNull { (it as? Json.Obj)?.obj("tabRenderer") }
    val panel = if (continuation != null) root.path("continuationContents", "playlistPanelContinuation")
        else tabs.firstNotNullOfOrNull { it.path("content", "musicQueueRenderer", "content", "playlistPanelRenderer") }
    if (panel?.fields?.get("contents") !is Json.Arr)
        return ReadResult(error = RequestError(RequestFailure.PARSE, "unknown_music_queue"))
    val groups = panel.arr("contents").mapNotNull { entry ->
        val wrapper = entry as? Json.Obj ?: return@mapNotNull null
        val grouped = wrapper.obj("playlistPanelVideoWrapperRenderer")
        val primary = musicItem(wrapper) ?: grouped?.obj("primaryRenderer")?.let(::musicItem) ?: return@mapNotNull null
        primary to grouped?.arr("counterpart").orEmpty().mapNotNull {
            (it as? Json.Obj)?.obj("counterpartRenderer")?.let(::musicItem)
        }
    }
    val items = groups.map { (primary, counterparts) -> counterparts.firstOrNull { it.videoId == videoId } ?: primary }
    fun tabEndpoint(type: String) = tabs.firstNotNullOfOrNull { tab ->
        tab.path("endpoint", "browseEndpoint")?.takeIf {
            it.text("browseId")?.isNotBlank() == true &&
                it.path("browseEndpointContextSupportedConfigs", "browseEndpointContextMusicConfig")?.text("pageType") == type
        }
    }
    val lyrics = tabEndpoint("MUSIC_PAGE_TYPE_TRACK_LYRICS")
    val related = tabEndpoint("MUSIC_PAGE_TYPE_TRACK_RELATED")
    val current = videoId?.let { id -> items.firstOrNull { it.videoId == id } } ?: items.firstOrNull()
    return ReadResult(MusicQueue(items, musicListKey(panel, radio = true), lyrics?.text("browseId"),
        related?.text("browseId"), current,
        groups.firstOrNull { (primary, counterparts) -> primary.videoId == current?.videoId || counterparts.any { it.videoId == current?.videoId } }
            ?.let { (primary, counterparts) -> (listOf(primary) + counterparts).filter { it.videoId != current?.videoId } }
            .orEmpty().distinctBy { it.videoId }, lyrics?.text("params"), related?.text("params")))
}

@JvmOverloads fun loadMusicRadio(videoId: String, context: RequestContext = RequestContext(),
    http: HttpClient = JvmHttpClient()): ReadResult<MusicQueue> {
    if (!videoIdAccepted(videoId)) return ReadResult(error = RequestError(RequestFailure.INVALID, "invalid_video_id"))
    return loadMusicQueue(videoId, context, "RDAMVM$videoId", http = http)
}

@JvmOverloads fun loadMusicLyrics(browseId: String, context: RequestContext = RequestContext(),
    http: HttpClient = JvmHttpClient()): ReadResult<MusicLyrics> = loadMusicLyrics(browseId, context, http, null)

internal fun loadMusicLyrics(browseId: String, context: RequestContext, http: HttpClient,
    params: String?): ReadResult<MusicLyrics> {
    if (browseId.isBlank()) return ReadResult(error = RequestError(RequestFailure.INVALID, "invalid_lyrics_id"))
    val reply = requestObject(musicBrowseQuery(browseId, context, params), http)
    if (!reply.ok) return ReadResult(error = reply.error)
    val contents = reply.value!!.obj("contents")
    val shelf = contents?.obj("sectionListRenderer")?.arr("contents")?.firstNotNullOfOrNull {
        (it as? Json.Obj)?.obj("musicDescriptionShelfRenderer")
    }
    val timed = contents?.objects("timedLyricsRenderer")?.firstOrNull()
    val cues = timed?.path("lyricsData")?.arr("timedLyricsData").orEmpty().mapNotNull { value ->
        val line = value as? Json.Obj ?: return@mapNotNull null
        val text = line.text("lyricLine") ?: return@mapNotNull null
        val cue = line.obj("cueRange") ?: return@mapNotNull null
        val start = cue.text("startTimeMilliseconds")?.toLongOrNull()
            ?: cue.fields["startTimeMilliseconds"]?.encode()?.toLongOrNull() ?: return@mapNotNull null
        val end = cue.text("endTimeMilliseconds")?.toLongOrNull()
            ?: cue.fields["endTimeMilliseconds"]?.encode()?.toLongOrNull()
        MusicLyricLine(text, start, end)
    }.filter { it.startMs >= 0 }.sortedBy { it.startMs }
    val lines = cues.mapIndexed { index, cue ->
        val nextStart = cues.getOrNull(index + 1)?.startMs?.takeIf { it > cue.startMs }
        val end = cue.endMs?.takeIf { it > cue.startMs }
        cue.copy(endMs = when {
            end == null -> nextStart
            nextStart == null -> end
            else -> minOf(end, nextStart)
        })
    }
    if (lines.isNotEmpty()) return ReadResult(MusicLyrics(lines.joinToString("\n") { it.text },
        timed?.display("sourceMessage"), lines))
    val text = shelf?.display("description")
    return if (text != null) ReadResult(MusicLyrics(text, shelf.display("footer")))
        else ReadResult(error = RequestError(RequestFailure.UNSUPPORTED, "music_lyrics_unavailable"))
}
