package com.liskovsoft.youtubeapi.videoinfo.V2

enum class MusicItemKind { SONG, VIDEO, ALBUM, ARTIST, PLAYLIST, PODCAST, EPISODE, GENRE, UNKNOWN }
data class MusicLink @JvmOverloads constructor(val title: String?, val browseId: String?, val params: String? = null)
data class MusicItem @JvmOverloads constructor(
    val kind: MusicItemKind, val title: String?, val videoId: String? = null, val browseId: String? = null,
    val playlistId: String? = null, val params: String? = null, val artists: List<MusicLink> = emptyList(),
    val album: MusicLink? = null, val thumbnail: String? = null, val durationSeconds: Long? = null,
    val subtitle: String? = null, val explicit: Boolean = false, val available: Boolean = true,
    val setVideoId: String? = null,
    val actions: List<PageAction> = emptyList(),
)
data class MusicHeader @JvmOverloads constructor(val title: String?, val subtitle: String?, val description: String?, val thumbnail: String?,
    val actions: List<PageAction> = emptyList(), val artists: List<MusicLink> = emptyList())
data class MusicSection(val title: String?, val items: List<MusicItem>, val nextKey: String?, val more: MusicLink?)
data class MusicPage @JvmOverloads constructor(val items: List<MusicItem>, val sections: List<MusicSection>,
    val nextKey: String?, val header: MusicHeader? = null, val messages: List<String> = emptyList(), val visitor: String? = null,
    val filters: List<MusicFilter> = emptyList())

data class MusicFilter(val title: String?, val browseId: String?, val params: String?, val selected: Boolean,
    val query: String? = null)
