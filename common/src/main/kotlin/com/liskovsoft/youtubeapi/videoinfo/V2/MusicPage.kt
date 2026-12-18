package com.liskovsoft.youtubeapi.videoinfo.V2

private val musicLists = mapOf("sectionListRenderer" to "contents", "musicShelfRenderer" to "contents",
    "musicPlaylistShelfRenderer" to "contents", "musicCarouselShelfRenderer" to "contents",
    "musicImmersiveCarouselShelfRenderer" to "contents", "gridRenderer" to "items", "itemSectionRenderer" to "contents")
private val musicContinuations = mapOf("sectionListContinuation" to "contents", "musicShelfContinuation" to "contents",
    "musicPlaylistShelfContinuation" to "contents", "gridContinuation" to "items")

/** Select only the operation's content tree; menus, hidden tabs and recommendation endpoints are not results. */
internal fun readMusicPage(root: Json.Obj, continuation: Boolean = false): ReadResult<MusicPage> {
    val owners = ArrayList<Json.Obj>()
    val continued = root.obj("continuationContents")
    if (continuation && continued != null) {
        for ((name, value) in continued.fields) {
            val field = musicContinuations[name] ?: return unknownMusicPage()
            val node = value as? Json.Obj ?: return unknownMusicPage()
            if (node.fields[field] !is Json.Arr) return unknownMusicPage()
            owners += Json.Obj(mapOf((if (field == "items") "gridRenderer" else "sectionListRenderer") to node))
        }
    } else if (continuation) {
        for (name in listOf("onResponseReceivedActions", "onResponseReceivedEndpoints", "onResponseReceivedCommands")) {
            for (value in root.arr(name)) {
                val action = value as? Json.Obj ?: return unknownMusicPage()
                val append = action.obj("appendContinuationItemsAction") ?: action.obj("reloadContinuationItemsCommand") ?: continue
                val items = append.fields["continuationItems"] as? Json.Arr ?: return unknownMusicPage()
                owners += Json.Obj(mapOf("sectionListRenderer" to Json.Obj(mapOf("contents" to items))))
            }
        }
        if (owners.isEmpty() && root.fields["responseContext"] is Json.Obj &&
            root.fields.keys.all { it in setOf("responseContext", "trackingParams") })
            return ReadResult(MusicPage(emptyList(), emptyList(), null))
    } else {
        if (continued != null) return unknownMusicPage()
        val contents = root.obj("contents") ?: return unknownMusicPage()
        for (name in listOf("singleColumnBrowseResultsRenderer", "twoColumnBrowseResultsRenderer", "tabbedSearchResultsRenderer")) {
            val column = contents.obj(name) ?: continue
            val tabs = (column.arr("tabs") + column.arr("contents")).mapNotNull { (it as? Json.Obj)?.obj("tabRenderer") }
            val selected = tabs.singleOrNull { it.bool("selected") == true } ?: tabs.singleOrNull() ?: tabs.firstOrNull()
            selected?.obj("content")?.let(owners::add)
            column.obj("secondaryContents")?.let(owners::add)
        }
        // Lyrics/related responses may directly expose a section list.
        if (contents.obj("sectionListRenderer") != null) owners += contents
    }
    if (owners.isEmpty()) return unknownMusicPage()
    val sections = ArrayList<MusicSection>()
    val direct = ArrayList<MusicItem>()
    val outerKeys = ArrayList<String>()
    var knownList = false
    fun walk(node: Json.Obj) {
        for ((name, field) in musicLists) {
            val list = node.obj(name) ?: continue
            if (list.fields[field] !is Json.Arr) continue
            knownList = true
            val values = list.arr(field)
            val grouped = name in setOf("musicShelfRenderer", "musicPlaylistShelfRenderer", "musicCarouselShelfRenderer", "musicImmersiveCarouselShelfRenderer")
            if (grouped) {
                val items = values.mapNotNull { (it as? Json.Obj)?.let(::musicItem) }
                val header = list.path("header", "musicCarouselShelfBasicHeaderRenderer")
                val more = list.obj("bottomEndpoint")?.obj("browseEndpoint")
                    ?: header?.path("moreContentButton", "buttonRenderer", "navigationEndpoint", "browseEndpoint")
                sections += MusicSection(list.display("title") ?: header?.display("title"), items, musicListKey(list),
                    more?.text("browseId")?.let { MusicLink(null, it, more.text("params")) })
            } else {
                musicListKey(list)?.let(outerKeys::add)
                for (value in values) {
                    val entry = value as? Json.Obj ?: continue
                    val item = musicItem(entry)
                    if (item != null) direct += item else walk(entry)
                }
            }
        }
        node.obj("musicCardShelfRenderer")?.let { card ->
            knownList = true
            musicItem(Json.Obj(mapOf("musicTwoRowItemRenderer" to card)))?.let(direct::add)
            card.arr("contents").mapNotNull { (it as? Json.Obj)?.let(::musicItem) }.forEach(direct::add)
        }
        node.obj("musicDescriptionShelfRenderer")?.let { knownList = true }
    }
    owners.forEach(::walk)
    if (!knownList) return unknownMusicPage()
    val headerRoot = root.obj("header") ?: owners.firstNotNullOfOrNull { owner ->
        owner.obj("sectionListRenderer")?.arr("contents")?.mapNotNull { it as? Json.Obj }
            ?.firstOrNull { it.obj("musicResponsiveHeaderRenderer") != null }
    }
    val header = headerRoot?.let { h -> listOf("musicDetailHeaderRenderer", "musicResponsiveHeaderRenderer",
        "musicImmersiveHeaderRenderer", "musicVisualHeaderRenderer", "musicEditablePlaylistDetailHeaderRenderer")
        .firstNotNullOfOrNull { h.obj(it) } }?.let { h ->
            val actual = h.path("header", "musicDetailHeaderRenderer") ?: h
            val strapRuns = actual.obj("straplineTextOne")?.arr("runs")?.mapNotNull { it as? Json.Obj }.orEmpty()
            val linkedArtists = strapRuns.mapNotNull { run ->
                val artistTitle = run.text("text")?.trim()?.takeIf(String::isNotBlank) ?: return@mapNotNull null
                val browse = run.path("navigationEndpoint", "browseEndpoint") ?: return@mapNotNull null
                val browseId = browse.text("browseId")
                if (browseId?.startsWith("UC") == true) MusicLink(artistTitle, browseId, browse.text("params")) else null
            }.distinctBy { it.browseId ?: it.title }
            val headerArtists = linkedArtists.ifEmpty {
                strapRuns.mapNotNull { run ->
                    val name = run.text("text")?.trim()?.takeUnless {
                        it.isEmpty() || it in setOf("•", "·", "&", ",", "、", "and")
                    } ?: return@mapNotNull null
                    val nav = run.path("navigationEndpoint", "browseEndpoint")
                    MusicLink(name, nav?.text("browseId"), nav?.text("params"))
                }
            }
            MusicHeader(actual.display("title"), actual.display("subtitle"), actual.display("description"),
                musicThumbnail(actual), musicActions(actual), headerArtists)
        }
    val headerArtists = header?.artists.orEmpty()
    fun List<MusicItem>.withHeaderArtists(): List<MusicItem> =
        if (headerArtists.isEmpty()) this
        else map { item ->
            if (item.videoId != null && item.artists.isEmpty()) item.copy(artists = headerArtists) else item
        }
    val resolvedSections = sections.map { it.copy(items = it.items.withHeaderArtists()) }
    val resolvedItems = direct.withHeaderArtists() + resolvedSections.flatMap { it.items }
    val messages = owners.flatMap(::pageMessages).distinct()
    // A shelf cursor stays attached to its shelf. A single shelf is the page's primary list.
    val next = outerKeys.distinct().singleOrNull() ?: resolvedSections.singleOrNull()?.nextKey
    return ReadResult(MusicPage(resolvedItems, resolvedSections, next, header, messages,
        root.obj("responseContext")?.text("visitorData"), owners.flatMap { owner ->
            owner.objects("chipCloudChipRenderer").mapNotNull { chip ->
                val endpoint = chip.obj("navigationEndpoint") ?: return@mapNotNull null
                val browse = endpoint.obj("browseEndpoint")
                val search = endpoint.obj("searchEndpoint")
                if (browse == null && search == null) return@mapNotNull null
                MusicFilter(chip.display("text"), browse?.text("browseId"), (browse ?: search)?.text("params"),
                    chip.bool("isSelected") == true, search?.text("query"))
            }
        }.distinct()))
}

private fun unknownMusicPage(): ReadResult<MusicPage> = ReadResult(error = RequestError(RequestFailure.PARSE, "unknown_music_page"))

internal fun musicListKey(owner: Json.Obj, radio: Boolean = false): String? {
    val keys = ArrayList<String>()
    owner.arr("continuations").forEach { value ->
        val node = value as? Json.Obj ?: return@forEach
        (node.obj("nextContinuationData") ?: if (radio) node.obj("nextRadioContinuationData") else null)
            ?.text("continuation")?.takeIf(String::isNotBlank)?.let(keys::add)
    }
    for (value in owner.arr("contents") + owner.arr("items")) {
        val command = (value as? Json.Obj)?.path("continuationItemRenderer", "continuationEndpoint") ?: continue
        command.obj("continuationCommand")?.text("token")?.let(keys::add)
        command.path("commandExecutorCommand")?.arr("commands")?.forEach { item ->
            (item as? Json.Obj)?.obj("continuationCommand")?.text("token")?.let(keys::add)
        }
    }
    return keys.distinct().singleOrNull()
}
