package com.liskovsoft.youtubeapi.videoinfo.V2

import java.net.URLEncoder

/** Read current viewer state without downloading recommendations or a channel's catalog. */
fun loadVideoRatingState(videoId: String, context: RequestContext = RequestContext(),
    http: HttpClient = JvmHttpClient()): ReadResult<String> {
    if (!videoIdAccepted(videoId)) return ReadResult(error = RequestError(RequestFailure.INVALID, "invalid_video_id"))
    val query = youtubeQuery(YOUTUBE_API + "next", payload("videoId" to videoId), context)
        .withViewerStateFields("responseContext,frameworkUpdates,transportControls," +
            "contents/twoColumnWatchNextResults/results/results/contents/videoPrimaryInfoRenderer," +
            "contents/singleColumnWatchNextResults/results/results")
    val response = requestObject(query, http)
    if (!response.ok) return ReadResult(error = response.error)
    val state = watchPage(response.value!!, videoId).rating?.takeIf { it in setOf("LIKE", "DISLIKE", "INDIFFERENT") }
    return if (state != null) ReadResult(state) else
        ReadResult(error = RequestError(RequestFailure.PARSE, "video_rating_state_missing"))
}

fun loadChannelSubscriptionState(channelId: String, context: RequestContext = RequestContext(),
    http: HttpClient = JvmHttpClient()): ReadResult<Boolean> {
    if (!videoIdAccepted(channelId)) return ReadResult(error = RequestError(RequestFailure.INVALID, "invalid_channel_id"))
    val query = channelQuery(channelId, context).withViewerStateFields("responseContext,metadata,header,frameworkUpdates," +
        "contents/tvBrowseRenderer/content/tvSurfaceContentRenderer/header")
    val response = requestObject(query, http)
    if (!response.ok) return ReadResult(error = response.error)
    val state = channelPage(response.value!!, channelId).subscribed
    return if (state != null) ReadResult(state) else
        ReadResult(error = RequestError(RequestFailure.PARSE, "channel_subscription_state_missing"))
}

private fun PlayerQuery.withViewerStateFields(fields: String): PlayerQuery {
    val compact = withCompactResponse()
    return if (compact.url.isEmpty()) compact else
        compact.copy(url = compact.url + "&fields=" + URLEncoder.encode(fields, "UTF-8"))
}
