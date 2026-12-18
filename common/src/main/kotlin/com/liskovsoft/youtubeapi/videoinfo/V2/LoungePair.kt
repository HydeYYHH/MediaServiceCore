package com.liskovsoft.youtubeapi.videoinfo.V2

private const val SCREEN_URL = "https://www.youtube.com/api/lounge/pairing/generate_screen_id"
private const val TOKEN_URL = "https://www.youtube.com/api/lounge/pairing/get_lounge_token_batch"
private const val PAIR_URL = "https://www.youtube.com/api/lounge/pairing/get_pairing_code?ctx=pair"

data class LoungeScreen(val screenId: String, val loungeToken: String) {
    override fun toString() = "LoungeScreen"
}

fun screenIdUrl(): String = SCREEN_URL

fun screenId(text: String?): String? {
    if (text == null) return null
    val trimmed = text.trim()
    return if (trimmed.isEmpty()) null else trimmed
}

fun loungeTokenQuery(screenId: String?): PlayerQuery {
    if (screenId.isNullOrBlank()) return PlayerQuery("", emptyMap(), "")
    return loungeFormQuery(TOKEN_URL, listOf(Pair("screen_ids", screenId)))
}

fun loungeScreen(body: String): LoungeScreen? {
    val screens = jsonObject(body)?.fields?.get("screens") as? Json.Arr ?: return null
    val first = screens.items.firstOrNull() as? Json.Obj ?: return null
    val id = first.text("screenId")?.takeIf { it.isNotEmpty() } ?: return null
    val token = first.text("loungeToken")?.takeIf { it.isNotEmpty() } ?: return null
    return LoungeScreen(id, token)
}

fun pairingQuery(
    loungeToken: String?,
    screenId: String?,
    screenName: String?,
    deviceId: String?
): PlayerQuery {
    if (loungeToken.isNullOrBlank() || screenId.isNullOrBlank() || screenName.isNullOrBlank() || deviceId.isNullOrBlank()) {
        return PlayerQuery("", emptyMap(), "")
    }
    return loungeFormQuery(PAIR_URL, listOf(
        Pair("lounge_token", loungeToken),
        Pair("screen_id", screenId),
        Pair("screen_name", screenName),
        Pair("access_type", "permanent"),
        Pair("app", "lb-v4"),
        Pair("device_id", deviceId),
        Pair("qr", "1")
    ))
}

fun pairingCode(body: String): String? {
    // The live manual-link endpoint returns a bare decimal code. Keep it lexical
    // so leading zeroes survive; never coerce arbitrary JSON numbers or HTML.
    val raw = body.trim()
    if (raw.length in 6..16 && raw.all { it in '0'..'9' }) return groupCode(raw)
    val code = jsonObject(body)?.text("code")?.takeIf { it.isNotEmpty() } ?: return null
    return groupCode(code)
}

private fun groupCode(code: String): String {
    val out = StringBuilder()
    for (i in code.indices) {
        if (i > 0 && i % 3 == 0) out.append(' ')
        out.append(code[i])
    }
    return out.toString()
}
