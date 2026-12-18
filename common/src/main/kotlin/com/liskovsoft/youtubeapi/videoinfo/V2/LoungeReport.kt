package com.liskovsoft.youtubeapi.videoinfo.V2
import java.util.Locale

private const val BIND_URL = LOUNGE_BIND_URL

fun nowPlayingQuery(
    screenName: String?,
    deviceId: String?,
    loungeToken: String?,
    sessionId: String?,
    gSessionId: String?,
    videoId: String?,
    positionMs: Long,
    durationMs: Long,
    state: Int,
    ctt: String?,
    playlistId: String?,
    playlistIndex: String?,
    ofs: Int
): PlayerQuery {
    val url = reportUrl(screenName, deviceId, loungeToken, sessionId, gSessionId)
    if (url.isEmpty()) return PlayerQuery("", emptyMap(), "")
    val fields = ArrayList<Pair<String, String>>()
    fields.add(Pair("count", "1"))
    fields.add(Pair("ofs", ofs.toString()))
    fields.add(Pair("req0__sc", "nowPlaying"))
    addText(fields, "req0_videoId", videoId)
    fields.add(Pair("req0_state", state.toString()))
    addTime(fields, positionMs, durationMs)
    addText(fields, "req0_ctt", ctt)
    addText(fields, "req0_listId", playlistId)
    addText(fields, "req0_currentIndex", playlistIndex)
    return loungeFormQuery(url, fields)
}

fun stateQuery(
    screenName: String?,
    deviceId: String?,
    loungeToken: String?,
    sessionId: String?,
    gSessionId: String?,
    positionMs: Long,
    durationMs: Long,
    state: Int,
    ofs: Int,
    cpn: String = "foo"
): PlayerQuery {
    val url = reportUrl(screenName, deviceId, loungeToken, sessionId, gSessionId)
    if (url.isEmpty()) return PlayerQuery("", emptyMap(), "")
    val position = if (positionMs < 0) durationMs else positionMs
    if (durationMs <= 0 || position > durationMs) return PlayerQuery("", emptyMap(), "")
    val fields = ArrayList<Pair<String, String>>()
    fields.add(Pair("count", "1"))
    fields.add(Pair("ofs", ofs.toString()))
    fields.add(Pair("req0__sc", "onStateChange"))
    fields.add(Pair("req0_state", state.toString()))
    fields.add(Pair("req0_cpn", cpn))
    addTime(fields, position, durationMs)
    return loungeFormQuery(url, fields)
}

fun volumeQuery(
    screenName: String?,
    deviceId: String?,
    loungeToken: String?,
    sessionId: String?,
    gSessionId: String?,
    volume: Int,
    ofs: Int
): PlayerQuery {
    if (volume == -1) return PlayerQuery("", emptyMap(), "")
    val url = reportUrl(screenName, deviceId, loungeToken, sessionId, gSessionId)
    if (url.isEmpty()) return PlayerQuery("", emptyMap(), "")
    val fields = ArrayList<Pair<String, String>>()
    fields.add(Pair("count", "1"))
    fields.add(Pair("ofs", ofs.toString()))
    fields.add(Pair("req0__sc", "onVolumeChanged"))
    fields.add(Pair("req0_volume", volume.toString()))
    fields.add(Pair("req0_muted", "false"))
    return loungeFormQuery(url, fields)
}

fun subtitleQuery(
    screenName: String?,
    deviceId: String?,
    loungeToken: String?,
    sessionId: String?,
    gSessionId: String?,
    vssId: String?,
    languageCode: String?,
    ofs: Int
): PlayerQuery {
    val url = reportUrl(screenName, deviceId, loungeToken, sessionId, gSessionId)
    if (url.isEmpty()) return PlayerQuery("", emptyMap(), "")
    val fields = ArrayList<Pair<String, String>>()
    fields.add(Pair("count", "1"))
    fields.add(Pair("ofs", ofs.toString()))
    fields.add(Pair("req0__sc", "onSubtitlesTrackChanged"))
    val track = vssId?.trim()
    if (!track.isNullOrEmpty()) {
        fields.add(Pair("req0_vss_id", track))
        if (!languageCode.isNullOrEmpty()) {
            fields.add(Pair("req0_languageCode", languageCode))
            fields.add(Pair("req0_sourceLanguageCode", languageCode))
        }
    }
    return loungeFormQuery(url, fields)
}

fun previousNextQuery(
    screenName: String?,
    deviceId: String?,
    loungeToken: String?,
    sessionId: String?,
    gSessionId: String?,
    ofs: Int,
    hasPrevious: Boolean = false,
    hasNext: Boolean = false
): PlayerQuery {
    val url = reportUrl(screenName, deviceId, loungeToken, sessionId, gSessionId)
    if (url.isEmpty()) return PlayerQuery("", emptyMap(), "")
    val fields = ArrayList<Pair<String, String>>()
    fields.add(Pair("count", "1"))
    fields.add(Pair("ofs", ofs.toString()))
    fields.add(Pair("req0__sc", "onHasPreviousNextChanged"))
    fields.add(Pair("req0_hasPrevious", hasPrevious.toString()))
    fields.add(Pair("req0_hasNext", hasNext.toString()))
    addTime(fields, -1, -1)
    return loungeFormQuery(url, fields)
}

fun qualityQuery(
    screenName: String?,
    deviceId: String?,
    loungeToken: String?,
    sessionId: String?,
    gSessionId: String?,
    videoId: String?,
    quality: String?,
    levels: List<String>?,
    ofs: Int
): PlayerQuery {
    val url = reportUrl(screenName, deviceId, loungeToken, sessionId, gSessionId)
    if (url.isEmpty()) return PlayerQuery("", emptyMap(), "")
    val fields = ArrayList<Pair<String, String>>()
    fields.add(Pair("count", "1"))
    fields.add(Pair("ofs", ofs.toString()))
    fields.add(Pair("req0__sc", "onVideoQualityChanged"))
    addText(fields, "req0_videoId", videoId)
    addText(fields, "req0_qualityLevel", quality)
    addText(fields, "req0_availableQualityLevels", qualityLevels(levels))
    return loungeFormQuery(url, fields)
}

fun discoveryQuery(
    screenName: String?,
    deviceId: String?,
    loungeToken: String?,
    sessionId: String?,
    gSessionId: String?,
    discoveryId: String?,
    ofs: Int
): PlayerQuery {
    val id = discoveryId?.trim()
    if (id.isNullOrEmpty()) return PlayerQuery("", emptyMap(), "")
    val url = reportUrl(screenName, deviceId, loungeToken, sessionId, gSessionId)
    if (url.isEmpty()) return PlayerQuery("", emptyMap(), "")
    val fields = ArrayList<Pair<String, String>>()
    fields.add(Pair("count", "1"))
    fields.add(Pair("ofs", ofs.toString()))
    fields.add(Pair("req0__sc", "setDiscoveryDeviceId"))
    fields.add(Pair("req0_discoveryDeviceId", id))
    fields.add(Pair("req0_loungeDeviceId", id))
    return loungeFormQuery(url, fields)
}

private fun reportUrl(
    screenName: String?,
    deviceId: String?,
    loungeToken: String?,
    sessionId: String?,
    gSessionId: String?
): String {
    if (screenName.isNullOrBlank() || deviceId.isNullOrBlank() || loungeToken.isNullOrBlank() ||
        sessionId.isNullOrBlank() || gSessionId.isNullOrBlank()
    ) {
        return ""
    }
    return BIND_URL +
        "&name=" + urlEncode(screenName) +
        "&id=" + urlEncode(deviceId) +
        "&loungeIdToken=" + urlEncode(loungeToken) +
        "&SID=" + urlEncode(sessionId) +
        "&gsessionid=" + urlEncode(gSessionId)
}

private fun addTime(fields: MutableList<Pair<String, String>>, positionMs: Long, durationMs: Long) {
    val position = if (positionMs < 0) durationMs else positionMs
    if (position >= 0) fields.add(Pair("req0_currentTime", seconds(position)))
    if (durationMs > 0) {
        val text = seconds(durationMs)
        fields.add(Pair("req0_duration", text))
        fields.add(Pair("req0_seekableEndTime", text))
    }
    fields.add(Pair("req0_loadedTime", "0"))
    fields.add(Pair("req0_seekableStartTime", "0"))
}

private fun qualityLevels(levels: List<String>?): String? {
    if (levels == null) return null
    val out = StringBuilder()
    for (level in levels) {
        val text = level.lowercase(Locale.ROOT).replace("p", "").trim()
        if (text.isEmpty()) continue
        if (out.length > 0) out.append(',')
        out.append(text)
    }
    return if (out.length == 0) null else out.toString()
}

private fun addText(fields: MutableList<Pair<String, String>>, name: String, value: String?) {
    if (value.isNullOrBlank()) return
    fields.add(Pair(name, value))
}

private fun seconds(ms: Long): String = (ms / 1000f).toString()
