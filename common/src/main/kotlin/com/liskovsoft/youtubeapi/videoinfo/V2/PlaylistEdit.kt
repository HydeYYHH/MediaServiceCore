package com.liskovsoft.youtubeapi.videoinfo.V2

private const val CHOICES_URL =
    "https://www.youtube.com/youtubei/v1/playlist/get_add_to_playlist?prettyPrint=false"

data class PlaylistChoice @JvmOverloads constructor(val id: String, val title: String?, val contains: Boolean,
    /** Null when the server did not explicitly say ALL or NONE for this single video. */
    val containsState: Boolean? = contains)

fun playlistChoicesQuery(videoId: String?, visitor: String?): PlayerQuery {
    if (videoId == null || !videoIdAccepted(videoId)) return PlayerQuery("", emptyMap(), "")
    return webQuery(CHOICES_URL, """"videoIds":["${jsonEscape(videoId)}"]""", visitor)
}

fun playlistChoices(body: String): List<PlaylistChoice> = playlistChoices(jsonObject(body))

internal fun playlistChoices(root: Json.Obj?): List<PlaylistChoice> {
    val contents = root?.fields?.get("contents") as? Json.Arr ?: return emptyList()
    val playlists = (contents.items.firstOrNull() as? Json.Obj)
        ?.obj("addToPlaylistRenderer")
        ?.fields?.get("playlists") as? Json.Arr ?: return emptyList()
    val choices = ArrayList<PlaylistChoice>()
    for (item in playlists.items) {
        val option = (item as? Json.Obj)?.obj("playlistAddToOptionRenderer") ?: continue
        val id = option.text("playlistId")?.takeIf { it.isNotEmpty() } ?: continue
        val title = displayText(option.obj("title"))
        val state = when (option.text("containsSelectedVideos")) { "ALL" -> true; "NONE" -> false; else -> null }
        choices.add(PlaylistChoice(id, title, state == true, state))
    }
    return choices
}
