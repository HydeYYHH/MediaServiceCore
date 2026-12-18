package com.liskovsoft.youtubeapi.videoinfo.V2

internal const val LOUNGE_BIND_BASE = "https://www.youtube.com/api/lounge/bc/bind" +
    "?device=LOUNGE_SCREEN" +
    "&theme=cl" +
    "&capabilities=dsp%2Cmic%2Cdpa" +
    "&mdxVersion=2" +
    "&VER=8" +
    "&v=2" +
    "&t=1" +
    "&app=lb-v4" +
    "&AID=42" +
    "&zx=xxxxxxxxxxxx"
internal const val LOUNGE_BIND_URL = LOUNGE_BIND_BASE + "&RID=1337"
private const val LISTEN_URL = LOUNGE_BIND_BASE + "&RID=rpc&CI=0"
private const val FORM = "application/x-www-form-urlencoded"

data class LoungeSession(val sessionId: String, val gSessionId: String, val listenUrl: String)

fun bindQuery(screenName: String?, deviceId: String?, loungeToken: String?): PlayerQuery {
    if (screenName.isNullOrBlank() || deviceId.isNullOrBlank() || loungeToken.isNullOrBlank()) {
        return PlayerQuery("", emptyMap(), "")
    }
    val headers = linkedMapOf("Content-Type" to FORM)
    return PlayerQuery(identityUrl(LOUNGE_BIND_URL, screenName, deviceId, loungeToken), headers, "count=0")
}

fun loungeSession(body: String, screenName: String?, deviceId: String?, loungeToken: String?): LoungeSession? {
    if (screenName.isNullOrBlank() || deviceId.isNullOrBlank() || loungeToken.isNullOrBlank()) return null
    val commands = loungeJsonArray(body) ?: return null
    var sessionId: String? = null
    var gSessionId: String? = null
    for (item in commands.items) {
        val row = item as? Json.Arr ?: continue
        if (row.items.size < 2) continue
        val command = row.items[1] as? Json.Arr ?: continue
        val type = (command.items.firstOrNull() as? Json.Str)?.value ?: continue
        val param = firstParam(command) ?: continue
        if (type == "c" && sessionId == null) sessionId = param
        if (type == "S" && gSessionId == null) gSessionId = param
    }
    val sid = sessionId ?: return null
    val gsid = gSessionId ?: return null
    val listen = identityUrl(LISTEN_URL, screenName, deviceId, loungeToken) +
        "&SID=" + urlEncode(sid) +
        "&gsessionid=" + urlEncode(gsid)
    return LoungeSession(sid, gsid, listen)
}

private fun identityUrl(base: String, screenName: String, deviceId: String, loungeToken: String): String {
    return base +
        "&name=" + urlEncode(screenName) +
        "&id=" + urlEncode(deviceId) +
        "&loungeIdToken=" + urlEncode(loungeToken)
}

internal fun loungeFormQuery(url: String, fields: List<Pair<String, String>>): PlayerQuery =
    PlayerQuery(url, linkedMapOf("Content-Type" to FORM), fields.joinToString("&") { "${urlEncode(it.first)}=${urlEncode(it.second)}" })

internal fun loungeJsonArray(body: String): Json.Arr? {
    val trimmed = body.trim()
    if (trimmed.isEmpty()) return null
    val newline = trimmed.indexOf('\n')
    val json = if (newline < 0) trimmed else {
        val first = trimmed.substring(0, newline).trim()
        if (first.isNotEmpty() && first.all { it in '0'..'9' }) trimmed.substring(newline + 1).trim().takeIf { it.isNotEmpty() } else trimmed
    } ?: return null
    return try { JsonReader(json).parse() as? Json.Arr } catch (_: JsonEnd) { null }
}

private fun firstParam(command: Json.Arr): String? {
    for (i in 1 until command.items.size) {
        val text = (command.items[i] as? Json.Str)?.value ?: continue
        if (text.isNotEmpty()) return text
    }
    return null
}
