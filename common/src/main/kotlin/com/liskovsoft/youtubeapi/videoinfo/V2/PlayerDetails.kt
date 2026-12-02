package com.liskovsoft.youtubeapi.videoinfo.V2

data class PlayerDetails(val videoId: String?, val title: String?, val author: String?, val channelId: String?,
    val description: String?, val durationSeconds: Long?, val viewCount: Long?, val thumbnail: String?, val liveContent: Boolean,
    /** True only while the stream is live now; [liveContent] stays true after a stream ends. */
    val live: Boolean = false,
    val tracking: PlayerTracking? = null,
    val published: String? = null)

private const val PLAYER_DETAILS_FIELDS =
    "videoDetails,microformat/playerMicroformatRenderer/publishDate,playabilityStatus,playbackTracking"

fun loadPlayerDetails(videoId: String, context: RequestContext = RequestContext(), http: HttpClient = JvmHttpClient()): ReadResult<PlayerDetails> {
    if (!videoIdAccepted(videoId)) return ReadResult(error = RequestError(RequestFailure.INVALID, "invalid_video_id"))
    val response = requestObjectProjected(youtubeQuery(YOUTUBE_API + "player", payload("videoId" to videoId), context), PLAYER_DETAILS_FIELDS, http)
    if (!response.ok) return ReadResult(error = response.error)
    val details = readPlayerDetails(response.value!!)
    return if (details != null) ReadResult(details) else ReadResult(error = RequestError(RequestFailure.PARSE, "missing_video_details"))
}
data class PlayerRange(val start: Long, val end: Long)
internal fun playerRange(node: Json.Obj?): PlayerRange? {
    val start = node?.long("start") ?: return null
    val end = node.long("end") ?: return null
    return if (start >= 0 && end >= start) PlayerRange(start, end) else null
}
internal fun readPlayerDetails(root: Json.Obj): PlayerDetails? {
    val d = root.obj("videoDetails") ?: return null
    // isLiveContent marks every stream that ever was live; isLive only while it runs.
    val live = d.bool("isLive") == true ||
        root.obj("playabilityStatus")?.fields?.containsKey("liveStreamability") == true
    return PlayerDetails(d.text("videoId"), d.text("title"), d.text("author"), d.text("channelId"),
        d.text("shortDescription"), d.long("lengthSeconds"), d.long("viewCount"), d.thumbnail("thumbnail"), d.bool("isLiveContent") == true,
        live,
        playerTracking(root),
        root.path("microformat", "playerMicroformatRenderer")?.text("publishDate"))
}
