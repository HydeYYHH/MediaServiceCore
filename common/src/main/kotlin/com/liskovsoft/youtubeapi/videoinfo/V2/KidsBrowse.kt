package com.liskovsoft.youtubeapi.videoinfo.V2

// WEB_KIDS uses a dedicated client profile and anonymous requests.
internal fun kidsHomeQuery(context: RequestContext, continuation: String?): PlayerQuery {
    val fields = if (continuation == null) payload("browseId" to "FEkids_home") else payload("continuation" to continuation)
    val categories = listOf("approved_for_you", "black_joy", "camp", "collections", "earth", "explore",
        "favorites", "gaming", "halloween", "hero", "learning", "move", "music", "reading",
        "shared_by_parents", "shows", "soccer", "sports", "spotlight", "winter")
    val kidsAppInfo = Json.Obj(mapOf(
        "categorySettings" to Json.Obj(mapOf("enabledCategories" to Json.Arr(categories.map { Json.Str(it) }))),
        "contentSettings" to Json.Obj(mapOf("corpusPreference" to Json.Str("KIDS_CORPUS_PREFERENCE_YOUNGER"),
            "kidsNoSearchMode" to Json.Str("YT_KIDS_NO_SEARCH_MODE_OFF")))))
    val headers = clientHeaders("76", KIDS_VERSION, playerUserAgent(PlayerClient.WEB), context.visitor) +
        mapOf("Accept" to "*/*", "Origin" to "https://www.youtube.com")
    val body = clientQueryBody(
        "WEB_KIDS",
        KIDS_VERSION,
        language = context.language,
        region = context.region,
        payload = fields,
        extraClientFields = mapOf("kidsAppInfo" to kidsAppInfo),
        user = Json.Obj(mapOf("enableSafetyMode" to Json.Bool(false), "lockedSafetyMode" to Json.Bool(false))),
        request = Json.Obj(mapOf("useSsl" to Json.Bool(true), "internalExperimentFlags" to Json.Arr(emptyList()))),
    )
    // Deliberately avoid contextualQuery/sessionHeaders: WEB_KIDS never receives login cookies or delegation.
    return PlayerQuery(YOUTUBE_API + "browse?prettyPrint=false&alt=json", headers, body)
}

internal fun kidsHomeContextError(context: RequestContext): RequestError? =
    if (context.signedIn || context.onBehalfOfUser != null) RequestError(RequestFailure.UNSUPPORTED,
        "kids_requires_explicit_anonymous_context") else null

private const val KIDS_VERSION = "2.20260205.00.00"
