package com.liskovsoft.youtubeapi.videoinfo.V2

private val musicCards = setOf("musicResponsiveListItemRenderer", "musicTwoRowItemRenderer", "musicMultiRowListItemRenderer")

internal fun musicThumbnail(node: Json.Obj): String? = node.thumbnail("thumbnail")
    ?: node.path("thumbnail", "musicThumbnailRenderer")?.thumbnail("thumbnail")
    ?: node.path("thumbnailRenderer", "musicThumbnailRenderer")?.thumbnail("thumbnail")
    ?: node.path("foregroundThumbnail", "musicThumbnailRenderer")?.thumbnail("thumbnail")

internal fun musicItem(wrapper: Json.Obj): MusicItem? {
    val name = musicCards.firstOrNull { wrapper.obj(it) != null }
    val node = name?.let { wrapper.obj(it) }
        ?: wrapper.obj("playlistPanelVideoRenderer")
        ?: wrapper.obj("musicNavigationButtonRenderer") ?: return null
    val columns = node.arr("flexColumns").mapNotNull { (it as? Json.Obj)?.obj("musicResponsiveListItemFlexColumnRenderer")?.obj("text") }
    val titleText = columns.firstOrNull() ?: node.obj("title")
    val title = titleText?.let { it.display("simpleText") ?: it.arr("runs").mapNotNull { r -> (r as? Json.Obj)?.text("text") }.joinToString("").takeIf(String::isNotEmpty) }
        ?: node.display("title") ?: node.display("buttonText")
    val titleCommand = titleText?.arr("runs")?.firstNotNullOfOrNull { (it as? Json.Obj)?.obj("navigationEndpoint") }
    val endpoint = node.obj("navigationEndpoint") ?: node.obj("onTap") ?: node.obj("clickCommand") ?: titleCommand
    val watch = endpoint?.obj("watchEndpoint")
        ?: node.path("overlay", "musicItemThumbnailOverlayRenderer", "content", "musicPlayButtonRenderer", "playNavigationEndpoint", "watchEndpoint")
    val browse = endpoint?.obj("browseEndpoint")
    val playlistData = node.obj("playlistItemData")
    val videoId = node.text("videoId") ?: watch?.text("videoId") ?: playlistData?.text("videoId")
    val browseId = browse?.text("browseId")
    val playlistId = watch?.text("playlistId") ?: browseId?.takeIf { it.startsWith("VL") }?.removePrefix("VL")
    val available = node.text("musicItemRendererDisplayPolicy") != "MUSIC_ITEM_RENDERER_DISPLAY_POLICY_GREY_OUT" && node.bool("isPlayable") != false
    if (title == null || (videoId == null && browseId == null && playlistId == null && available)) return null
    val pageType = browse?.path("browseEndpointContextSupportedConfigs", "browseEndpointContextMusicConfig")?.text("pageType")
    val videoType = watch?.path("watchEndpointMusicSupportedConfigs", "watchEndpointMusicConfig")?.text("musicVideoType")
    val kind = when {
        videoId != null && videoType == "MUSIC_VIDEO_TYPE_PODCAST_EPISODE" -> MusicItemKind.EPISODE
        videoId != null && videoType in setOf("MUSIC_VIDEO_TYPE_OMV", "MUSIC_VIDEO_TYPE_UGC") -> MusicItemKind.VIDEO
        videoId != null || !available -> MusicItemKind.SONG
        pageType in setOf("MUSIC_PAGE_TYPE_ARTIST", "MUSIC_PAGE_TYPE_LIBRARY_ARTIST") || browseId?.startsWith("UC") == true -> MusicItemKind.ARTIST
        pageType == "MUSIC_PAGE_TYPE_ALBUM" || browseId?.startsWith("MPRE") == true -> MusicItemKind.ALBUM
        pageType == "MUSIC_PAGE_TYPE_PODCAST_SHOW_DETAIL_PAGE" -> MusicItemKind.PODCAST
        playlistId != null || pageType == "MUSIC_PAGE_TYPE_PLAYLIST" -> MusicItemKind.PLAYLIST
        browseId == "FEmusic_moods_and_genres_category" -> MusicItemKind.GENRE
        else -> MusicItemKind.UNKNOWN
    }
    val textNodes = columns.drop(1) + listOfNotNull(node.obj("subtitle"), node.obj("longBylineText"))
    val runs = textNodes.flatMap { it.arr("runs") }.mapNotNull { it as? Json.Obj }
    val linked = runs.mapNotNull { run ->
        val nav = run.path("navigationEndpoint", "browseEndpoint") ?: return@mapNotNull null
        MusicLink(run.text("text"), nav.text("browseId"), nav.text("params"))
    }
    val album = linked.firstOrNull { it.browseId?.startsWith("MPRE") == true }
    val artists = linked.filter { it.browseId?.startsWith("UC") == true }.distinctBy { it.browseId }.ifEmpty {
        // Non-link artists occur in real Music responses too. The album boundary
        // identifies their segment without interpreting localized "Song" labels.
        val segments = ArrayList<MutableList<Json.Obj>>()
        segments += ArrayList<Json.Obj>()
        runs.forEach { run ->
            if (run.text("text")?.trim() in setOf("•", "·")) segments.add(ArrayList()) else segments.last().add(run)
        }
        val albumIndex = segments.indexOfFirst { segment -> segment.any {
            it.path("navigationEndpoint", "browseEndpoint")?.text("browseId") == album?.browseId && album != null
        } }
        val names = if (albumIndex > 0) segments[albumIndex - 1] else if (columns.size >= 3) columns[1].arr("runs").mapNotNull { it as? Json.Obj } else emptyList()
        names.mapNotNull { it.text("text")?.trim()?.takeUnless { name -> name.isEmpty() || name in setOf("&", ",", "、", "and") }
            ?.let { name -> MusicLink(name, null) } }
    }
    val fixed = node.arr("fixedColumns").mapNotNull { (it as? Json.Obj)?.obj("musicResponsiveListItemFixedColumnRenderer")?.display("text") }
    val duration = (fixed + listOfNotNull(node.display("lengthText")) + runs.mapNotNull { it.text("text") }).firstNotNullOfOrNull(::musicDuration)
    return MusicItem(kind, title, videoId, browseId, playlistId, browse?.text("params") ?: watch?.text("params"),
        artists, album, musicThumbnail(node), duration,
        textNodes.mapNotNull { nodeText ->
            nodeText.arr("runs").mapNotNull { r -> (r as? Json.Obj)?.text("text") }.joinToString("").trim().takeIf(String::isNotBlank)
        }.joinToString(" • ").takeIf(String::isNotBlank),
        node.objects("musicInlineBadgeRenderer").any { it.path("icon")?.text("iconType") == "MUSIC_EXPLICIT_BADGE" },
        available,
        playlistData?.text("playlistSetVideoId"), musicActions(node))
}

private fun musicDuration(text: String): Long? {
    if (!text.matches(Regex("[0-9]{1,3}(?::[0-9]{2}){1,2}"))) return null
    val parts = text.split(':').map(String::toLong)
    if (parts.drop(1).any { it > 59 }) return null
    return parts.fold(0L) { seconds, part -> seconds * 60 + part }
}

internal fun musicActions(node: Json.Obj): List<PageAction> =
    pageActions(node) + node.objects("toggleMenuServiceItemRenderer").mapNotNull { toggle ->
        val selected = toggle.bool("isToggled") == true
        val command = toggle.obj(if (selected) "toggledServiceEndpoint" else "defaultServiceEndpoint")
        val endpoint = actionEndpoint(command) ?: return@mapNotNull null
        PageAction(toggle.display(if (selected) "toggledText" else "defaultText"), endpoint,
            selected || endpoint.name == "likeEndpoint" && jsonObject(endpoint.payload)?.text("status") == "INDIFFERENT")
    } + node.objects("subscribeButtonRenderer").mapNotNull { button ->
        if (button.bool("enabled") == false) return@mapNotNull null
        val selected = button.bool("subscribed") == true
        val name = if (selected) "unsubscribeEndpoint" else "subscribeEndpoint"
        val issued = button.arr("serviceEndpoints").mapNotNull { actionEndpoint(it as? Json.Obj) }.firstOrNull { it.name == name }
            ?: actionEndpoint(button.obj("serviceEndpoint"))?.takeIf { it.name == name }
        val endpoint = issued ?: button.text("channelId")?.let { id ->
            ActionEndpoint(name, "{\"channelIds\":[${Json.Str(id).encode()}]}")
        } ?: return@mapNotNull null
        PageAction(button.display(if (selected) "subscribedButtonText" else "unsubscribedButtonText"), endpoint, selected)
    }

