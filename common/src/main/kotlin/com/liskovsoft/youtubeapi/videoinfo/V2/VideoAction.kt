package com.liskovsoft.youtubeapi.videoinfo.V2

// YouTube uses the same neutral-rating endpoint to remove a like or a dislike.
enum class VideoVote(val endpoint: String) { LIKE("like/like"), UNLIKE("like/removelike"), DISLIKE("like/dislike"), UNDISLIKE("like/removelike") }
enum class ActionState { CONFIRMED, UNCONFIRMED }

/** Returned entities prove only the kind of mutation that requested them. */
internal sealed class ActionEntityScope {
    object Generic : ActionEntityScope()
    object None : ActionEntityScope()
    data class Comment(val id: String) : ActionEntityScope()
}
data class ActionReply @JvmOverloads constructor(val status: String?, val body: String, val state: ActionState = ActionState.UNCONFIRMED,
    val httpStatus: Int? = null, val responseShape: String? = null, val metadata: Map<String, String> = emptyMap()) {
    val confirmed: Boolean get() = state == ActionState.CONFIRMED
    override fun toString() = "ActionReply(status=$status, state=$state)"
}
private val ACTION_REPLY_TAGS = setOf(
    "actionResult", "commentRenderer", "commentEntityPayload", "playlistEditVideoAddedResultData"
)
internal fun actionReply(root: Json.Obj, confirmsState: Boolean = false,
    entityScope: ActionEntityScope = ActionEntityScope.Generic, rawBody: String? = null): ReadResult<ActionReply> {
    val collected = root.collectObjects(ACTION_REPLY_TAGS)
    val rawResults = root.arr("actionResults")
    val results = rawResults.mapNotNull { it as? Json.Obj } + collected["actionResult"].orEmpty()
    val status = root.text("status") ?: results.firstNotNullOfOrNull { it.text("status") }
    val failures = setOf("STATUS_FAILED", "STATUS_ERROR", "FAILED", "ERROR")
    if (root.fields.containsKey("error") || results.any { result ->
        result.text("status") in failures || result.bool("success") == false || result.fields.containsKey("error")
    })
        return ReadResult(error = RequestError(RequestFailure.HTTP, "action_failed"))
    if (root.bool("success") == false || status in listOf("ERROR", "FAILED", "STATUS_FAILED", "STATUS_ERROR"))
        return ReadResult(error = RequestError(RequestFailure.HTTP, status ?: "action_failed"))
    val success = setOf("SUCCESS", "SUCCEEDED", "OK", "STATUS_SUCCESS", "STATUS_SUCCEEDED", "STATUS_OK")
    fun matchingComment(id: String?) = !id.isNullOrBlank() && when (entityScope) {
        ActionEntityScope.Generic -> true
        ActionEntityScope.None -> false
        is ActionEntityScope.Comment -> id == entityScope.id
    }
    val entity = collected["commentRenderer"].orEmpty().any { matchingComment(it.text("commentId")) }
        || collected["commentEntityPayload"].orEmpty().any { matchingComment(it.obj("properties")?.text("commentId")) }
        || entityScope == ActionEntityScope.Generic && (
            collected["playlistEditVideoAddedResultData"].orEmpty().any { !it.text("setVideoId").isNullOrBlank() }
                || !root.text("playlistId").isNullOrBlank())
    fun succeeded(result: Json.Obj) = result.text("status")?.let { it in success } ?: (result.bool("success") == true)
    val confirmed = if (rawResults.any { it !is Json.Obj }) false
        else if (root.text("status")?.let { it !in success } == true) false
        else if (results.isNotEmpty()) results.all(::succeeded)
        else root.bool("success") == true || status in success || entity || confirmsState
    val shapes = listOf("responseContext", "actions", "onResponseReceivedActions", "onResponseReceivedEndpoints",
        "frameworkUpdates", "actionResults", "actionResult", "status", "success", "commentRenderer",
        "commentEntityPayload", "playlistId").filter(root.fields::containsKey)
    return ReadResult(ActionReply(status, rawBody ?: root.encode(), if (confirmed) ActionState.CONFIRMED else ActionState.UNCONFIRMED,
        responseShape = shapes.joinToString(",").ifEmpty { "unrecognized" }))
}
internal fun signedAction(endpoint: String, fields: String, context: RequestContext, http: HttpClient,
    expected: ExpectedViewerState? = null): ReadResult<ActionReply> = signedAction(endpoint, fields, context, http, expected, null)

internal fun signedAction(endpoint: String, fields: String, context: RequestContext, http: HttpClient,
    expected: ExpectedViewerState?, expectedPlaylistSave: ExpectedPlaylistSave?): ReadResult<ActionReply> {
    if (!context.signedIn) return ReadResult(error = RequestError(RequestFailure.AUTH, "sign_in_required"))
    return requestAction(youtubeQuery(YOUTUBE_API + endpoint, fields, context), http, expected,
        ActionEntityScope.Generic, expectedPlaylistSave, context)
}

internal fun requestAction(query: PlayerQuery, http: HttpClient, expected: ExpectedViewerState? = null,
    entityScope: ActionEntityScope = ActionEntityScope.Generic, context: RequestContext? = null): ReadResult<ActionReply> =
    requestAction(query, http, expected, entityScope, null, context)

internal fun requestAction(query: PlayerQuery, http: HttpClient, expected: ExpectedViewerState?, entityScope: ActionEntityScope,
    expectedPlaylistSave: ExpectedPlaylistSave?, context: RequestContext? = null): ReadResult<ActionReply> {
    val prepared = withTvActionContext(query)
    var status: Int? = null
    val transport = object : HttpClient {
        override fun execute(request: HttpRequest): HttpReply = http.execute(request).also { if (status == null) status = it.status }
    }
    val reply = requestObjectWithRaw(prepared, transport)
    if (!reply.ok) return ReadResult(error = reply.error?.let { it.copy(status = it.status ?: status) })
    val (root, rawBody) = requireNotNull(reply.value)
    val observed = expected?.let { viewerEntityState(root, it.kind, it.target) }
    val confirmsCommand = expected?.kind == ViewerEntityKind.SUBSCRIPTION && observed == null &&
        confirmsSubscriptionActionCommand(root, expected.target, expected.state)
    val confirmsState = expected != null && ((observed?.mutation == "replace" && observed.state == expected.state) || confirmsCommand)
    val playlistAck = expectedPlaylistSave?.let { playlistSaveAcknowledgement(root, it, observed) }
    val action = actionReply(root, confirmsState || playlistAck?.confirmed == true,
        if (expected != null || expectedPlaylistSave != null) ActionEntityScope.None else entityScope, rawBody)
    val metadata = actionRequestMetadata(prepared) + actionResponseMetadata(root) + if (expected == null) emptyMap() else
        (observed ?: ViewerEntityState(expected.kind, null, "missing")).metadata()
    val playlistMetadata = playlistAck?.let { mapOf("playlist_save_acknowledgement" to it.metadata) }.orEmpty()
    return if (action.ok) {
        val value = requireNotNull(action.value)
        val commands = actionAttestationCommands(root)
        val provider = context?.actionAttestationProvider
        val deferred = commands.isNotEmpty() && value.confirmed &&
            playlistAck != PlaylistSaveAcknowledgement.REJECTED &&
            provider != null && provider.scheduleAsync(context.generation) {
                completeActionAttestation(commands, prepared, context, provider.asyncTransport(context.generation) ?: transport)
            }
        val attestation = if (commands.isEmpty() || deferred) null
            else completeActionAttestation(commands, prepared, context, transport)
        val attestationMetadata = if (commands.isEmpty()) emptyMap() else mapOf("attestation" to when {
            deferred -> "deferred"
            attestation == null -> "completed"
            else -> "pending"
        }, "mutation_confirmed" to value.confirmed.toString())
        ReadResult(value.copy(httpStatus = status, metadata = metadata + playlistMetadata + attestationMetadata,
            state = if (playlistAck == PlaylistSaveAcknowledgement.REJECTED) ActionState.UNCONFIRMED else value.state),
            error = attestation?.let { it.copy(status = it.status ?: status) })
    } else ReadResult(error = action.error?.let { it.copy(status = it.status ?: status) })
}

/** Accepts target-bound updateSubscribeButtonStateCommand only when channelId and subscribed both match. */
internal fun confirmsSubscriptionActionCommand(root: Json.Obj, channelId: String, expectedState: String): Boolean {
    var matched: Boolean? = null
    for (name in listOf("actions", "onResponseReceivedActions", "onResponseReceivedEndpoints")) {
        for (item in root.arr(name)) {
            val cmd = (item as? Json.Obj)?.obj("updateSubscribeButtonStateCommand") ?: continue
            val target = cmd.text("channelId") ?: continue
            if (target != channelId) continue
            val state = cmd.bool("subscribed")?.toString()
            matched = (state == expectedState)
        }
    }
    return matched == true
}

fun voteVideo(videoId: String, vote: VideoVote, context: RequestContext, http: HttpClient = JvmHttpClient()): ReadResult<ActionReply> {
    if (!videoIdAccepted(videoId)) return ReadResult(error = RequestError(RequestFailure.INVALID, "invalid_video_id"))
    val expected = when (vote) {
        VideoVote.LIKE -> "LIKE"
        VideoVote.DISLIKE -> "DISLIKE"
        VideoVote.UNLIKE, VideoVote.UNDISLIKE -> "INDIFFERENT"
    }
    return signedAction(vote.endpoint, "\"target\":{${payload("videoId" to videoId)}}", context, http,
        ExpectedViewerState(ViewerEntityKind.RATING, videoId, expected))
}
fun subscribeChannel(channelId: String, subscribed: Boolean, context: RequestContext, params: String? = null,
    http: HttpClient = JvmHttpClient()): ReadResult<ActionReply> {
    if (!videoIdAccepted(channelId)) return ReadResult(error = RequestError(RequestFailure.INVALID, "invalid_channel_id"))
    return signedAction("subscription/" + if (subscribed) "subscribe" else "unsubscribe",
        "\"channelIds\":[${jsonQuote(channelId)}],"+payload("params" to (params ?: "")), context, http,
        ExpectedViewerState(ViewerEntityKind.SUBSCRIPTION, channelId, subscribed.toString()))
}
