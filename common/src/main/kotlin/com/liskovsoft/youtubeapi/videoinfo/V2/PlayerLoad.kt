package com.liskovsoft.youtubeapi.videoinfo.V2

data class PlayerLoad(
    val form: PlaybackForm,
    val client: PlayerClient?,
    val answer: PlayerAnswer?
)
