package com.liskovsoft.youtubeapi.videoinfo.V2

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PlayerPlaybackTest {
    @Test
    fun liveUsesHls() {
        val playback = selectPlayback(answer(
            live = true,
            hlsUrl = "https://manifest.example/hls",
            muxed = listOf(format("https://muxed.example/a", height = 720))
        ))
        assertEquals("https://manifest.example/hls", playback.hlsUrl)
        assertNull(playback.videoUrl)
        assertNull(playback.audioUrl)
    }

    @Test
    fun vodPicksTheTallerMuxedStream() {
        val playback = selectPlayback(answer(muxed = listOf(
            format("https://muxed.example/low", height = 360, bitrate = 900000),
            format("https://muxed.example/high", height = 720, bitrate = 1000),
            format("https://muxed.example/tied", height = 720, bitrate = 1000)
        )))
        assertEquals(Playback(null, "https://muxed.example/high", null), playback)
    }

    @Test
    fun adaptivePicksVideoAndAudio() {
        val playback = selectPlayback(answer(adaptive = listOf(
            format("https://video.example/sd", "video/mp4", 480, 500000),
            format("https://video.example/hd", "video/webm", 1080, 2000000),
            format("https://audio.example/low", "audio/mp4", null, 64000),
            format("https://audio.example/high", "audio/webm", null, 128000)
        )))
        assertEquals(Playback(null, "https://video.example/hd", "https://audio.example/high"), playback)
    }

    private fun format(
        url: String,
        mime: String = "video/mp4",
        height: Int? = null,
        bitrate: Int? = null
    ) = PlayerFormat(null, mime, url, null, height, bitrate, null)

    private fun answer(
        live: Boolean = false,
        hlsUrl: String? = null,
        muxed: List<PlayerFormat> = emptyList(),
        adaptive: List<PlayerFormat> = emptyList()
    ) = PlayerAnswer(
        false,
        "OK",
        null,
        muxed.any { it.url != null } || adaptive.any { it.url != null },
        hlsUrl != null,
        muxed.any { it.url != null },
        live,
        hlsUrl,
        muxed.mapNotNull { it.url },
        adaptive.mapNotNull { it.url },
        muxed,
        adaptive
    )
}
