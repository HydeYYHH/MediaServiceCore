package com.liskovsoft.youtubeapi.videoinfo.V2

// WEB puts channel metadata at the root; TV puts its header inside the surface.
// Do not download the channel's videos, shelves and action panels for an avatar.
private const val AVATAR_FIELDS = "metadata,header,contents/tvBrowseRenderer/content/tvSurfaceContentRenderer/header"

/**
 * Public author artwork never needs account credentials. YouTube Music's header
 * is small (~5 KB) even for regular channels with large catalogs. Fall back to
 * projected WEB channel metadata once when Music has no supported avatar.
 * HTTP/transport failures retain their classification for the host retry policy.
 */
fun loadChannelAvatar(channelId: String, context: RequestContext = RequestContext(),
    http: HttpClient = JvmHttpClient()): ReadResult<String> {
    val publicContext = context.anonymous()
    if (!videoIdAccepted(channelId)) return ReadResult(error = RequestError(RequestFailure.INVALID, "invalid_channel_id"))
    val first = requestObject(channelAvatarQuery(channelId, publicContext), http)
    if (!first.ok) return ReadResult(error = first.error)
    val firstRoot = first.value ?: return ReadResult(error = RequestError(RequestFailure.PARSE, "channel_avatar_missing"))
    musicChannelAvatar(firstRoot)?.takeIf(String::isNotBlank)?.let { return ReadResult(it) }

    val second = requestObjectProjected(channelQuery(channelId, publicContext), AVATAR_FIELDS, http)
    if (!second.ok) return ReadResult(error = second.error)
    val secondRoot = second.value ?: return ReadResult(error = RequestError(RequestFailure.PARSE, "channel_avatar_missing"))
    val avatar = channelPage(secondRoot, channelId).thumbnail?.takeIf(String::isNotBlank)
    return if (avatar != null) ReadResult(avatar) else
        ReadResult(error = RequestError(RequestFailure.PARSE, "channel_avatar_missing"))
}

internal const val MUSIC_ORIGIN = "https://music.youtube.com"
internal const val MUSIC_CLIENT_VERSION = "1.20261110.04.00"

/** WEB_REMIX is used only for public channel artwork, never for playback or account reads. */
fun channelAvatarQuery(channelId: String, context: RequestContext = RequestContext()): PlayerQuery {
    if (!videoIdAccepted(channelId)) return PlayerQuery("", emptyMap(), "")
    val publicContext = context.anonymous()
    val headers = clientHeaders("67", MUSIC_CLIENT_VERSION, playerUserAgent(PlayerClient.WEB), publicContext.visitor) +
        mapOf("Referer" to "$MUSIC_ORIGIN/")
    val body = clientQueryBody("WEB_REMIX", MUSIC_CLIENT_VERSION, payload = payload("browseId" to channelId))
    val query = contextualQuery(PlayerQuery(YOUTUBE_API + "browse", headers, body), publicContext)
    return query.copy(url = query.url + "?prettyPrint=false&fields=header")
}

internal fun musicChannelAvatar(root: Json.Obj): String? =
    root.path("header", "musicVisualHeaderRenderer", "foregroundThumbnail", "musicThumbnailRenderer")?.thumbnail("thumbnail")
        ?: root.path("header", "musicImmersiveHeaderRenderer", "thumbnail", "musicThumbnailRenderer")?.thumbnail("thumbnail")

/** A TV home card can name its author only in its small, read-only context menu. */
fun loadMenuChannelId(endpoint: MenuEndpoint, context: RequestContext = RequestContext(),
    http: HttpClient = JvmHttpClient()): ReadResult<String> {
    val menu = loadMenu(endpoint, context.anonymous(), http)
    if (!menu.ok) return ReadResult(error = menu.error)
    val channel = menu.value.orEmpty().firstNotNullOfOrNull { action ->
        val root = jsonObject(action.endpoint.payload)
        (if (action.endpoint.name == "browseEndpoint") root?.text("browseId") else null)
            ?.takeIf { it.startsWith("UC") }
            ?: root?.objects("browseEndpoint")?.firstNotNullOfOrNull {
                it.text("browseId")?.takeIf { id -> id.startsWith("UC") }
            }
    }
    return if (channel != null) ReadResult(channel) else
        ReadResult(error = RequestError(RequestFailure.PARSE, "menu_channel_missing"))
}
