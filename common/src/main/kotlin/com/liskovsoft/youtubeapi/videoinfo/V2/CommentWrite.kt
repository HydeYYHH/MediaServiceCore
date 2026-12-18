package com.liskovsoft.youtubeapi.videoinfo.V2

private const val ACTION_URL =
    "https://www.youtube.com/youtubei/v1/comment/perform_comment_action?prettyPrint=false"
private const val CREATE_URL =
    "https://www.youtube.com/youtubei/v1/comment/create_comment?prettyPrint=false"
private const val REPLY_URL =
    "https://www.youtube.com/youtubei/v1/comment/create_comment_reply?prettyPrint=false"

fun commentActionQuery(action: String?, visitor: String?): PlayerQuery {
    if (action.isNullOrEmpty()) return PlayerQuery("", emptyMap(), "")
    return webQuery(ACTION_URL, """"actions":["${jsonEscape(action)}"]""", visitor)
}

fun createCommentQuery(text: String?, createKey: String?, visitor: String?): PlayerQuery {
    return textQuery(CREATE_URL, "createCommentParams", text, createKey, visitor)
}

fun replyCommentQuery(text: String?, replyCreateKey: String?, visitor: String?): PlayerQuery {
    return textQuery(REPLY_URL, "createReplyParams", text, replyCreateKey, visitor)
}

private fun textQuery(
    url: String,
    paramsField: String,
    text: String?,
    params: String?,
    visitor: String?
): PlayerQuery {
    if (text.isNullOrBlank() || params.isNullOrEmpty()) return PlayerQuery("", emptyMap(), "")
    val payload = """"commentText":"${jsonEscape(text)}","$paramsField":"${jsonEscape(params)}""""
    return webQuery(url, payload, visitor)
}
