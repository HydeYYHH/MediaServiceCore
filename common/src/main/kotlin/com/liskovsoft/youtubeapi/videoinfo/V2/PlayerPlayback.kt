package com.liskovsoft.youtubeapi.videoinfo.V2

data class Playback(
    val hlsUrl: String?,
    val videoUrl: String?,
    val audioUrl: String?,
    val dashUrl: String? = null,
    val sabrUrl: String? = null,
    val ustreamerConfig: String? = null
)

data class PlaybackLoad(
    val form: PlaybackForm,
    val client: PlayerClient?,
    val playback: Playback,
    val answer: PlayerAnswer? = null,
    val source: PlayerSource? = null,
    val error: RequestError? = null,
    /** Client that minted the merged muxed floor, when the primary answer had none. */
    val floorClient: PlayerClient? = null
)

fun selectPlayback(answer: PlayerAnswer?, preference: PlaybackPreference = PlaybackPreference()): Playback = preferredPlayback(answer, preference)
