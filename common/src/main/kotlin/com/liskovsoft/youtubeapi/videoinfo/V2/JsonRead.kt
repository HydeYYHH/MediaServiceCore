package com.liskovsoft.youtubeapi.videoinfo.V2

internal class JsonReader(
    private val text: String,
    private val skipKeys: Set<String> = emptySet(),
) {
    private val len = text.length
    private var i = 0
    private var depth = 0
    fun parse(): Json {
        val result = value()
        skip()
        if (i != len) throw JsonEnd()
        return result
    }
    private fun value(): Json {
        skip()
        if (i >= len || ++depth > 128) throw JsonEnd()
        try {
            return when (text[i]) {
                '{' -> obj()
                '[' -> arr()
                '"' -> Json.Str(str())
                't' -> literal("true", Json.Bool(true))
                'f' -> literal("false", Json.Bool(false))
                'n' -> literal("null", Json.Null)
                else -> number()
            }
        } finally { depth-- }
    }
    private fun obj(): Json.Obj {
        expect('{')
        skip()
        if (take('}')) return EMPTY_OBJ
        // Most Innertube AST nodes hold 1-6 keys ({"text":...}, {"url":...,"width":...}).
        // Store <= 8 entries in a flat CompactJsonMap to avoid LinkedHashMap table + Entry churn.
        val fields = CompactJsonMap()
        while (true) {
            skip()
            val rawKey = str()
            val key = INTERNED_KEYS[rawKey] ?: rawKey
            expect(':')
            if (skipKeys.isNotEmpty() && key in skipKeys) {
                skipValue()
            } else {
                fields.putKeyValue(key, value())
            }
            skip()
            if (take('}')) return if (fields.isEmpty()) EMPTY_OBJ else Json.Obj(fields)
            expect(',')
        }
    }
    private fun skipValue() {
        skip()
        if (i >= len || ++depth > 128) throw JsonEnd()
        try {
            when (text[i]) {
                '{' -> {
                    i++
                    skip()
                    if (take('}')) return
                    while (true) {
                        skip()
                        skipStr()
                        expect(':')
                        skipValue()
                        skip()
                        if (take('}')) return
                        expect(',')
                    }
                }
                '[' -> {
                    i++
                    skip()
                    if (take(']')) return
                    while (true) {
                        skipValue()
                        skip()
                        if (take(']')) return
                        expect(',')
                    }
                }
                '"' -> skipStr()
                't' -> skipLiteral("true")
                'f' -> skipLiteral("false")
                'n' -> skipLiteral("null")
                else -> skipNumber()
            }
        } finally { depth-- }
    }
    private fun skipStr() {
        expect('"')
        while (i < len) {
            val c = text[i++]
            if (c == '"') return
            if (c < ' ') throw JsonEnd()
            if (c != '\\') continue
            if (i == len) throw JsonEnd()
            when (text[i++]) {
                '"', '\\', '/', 'b', 'f', 'n', 'r', 't' -> Unit
                'u' -> {
                    if (i + 4 > len) throw JsonEnd()
                    repeat(4) {
                        val hex = text[i++]
                        if (hex !in '0'..'9' && hex !in 'a'..'f' && hex !in 'A'..'F') throw JsonEnd()
                    }
                }
                else -> throw JsonEnd()
            }
        }
        throw JsonEnd()
    }
    private fun skipNumber() {
        take('-')
        if (!take('0')) digits()
        if (take('.')) digits()
        if (take('e') || take('E')) {
            if (!take('+')) take('-')
            digits()
        }
    }
    private fun skipLiteral(word: String) {
        val wlen = word.length
        if (i + wlen > len) throw JsonEnd()
        for (k in 0 until wlen) {
            if (text[i + k] != word[k]) throw JsonEnd()
        }
        i += wlen
    }
    private fun arr(): Json.Arr {
        expect('[')
        skip()
        if (take(']')) return EMPTY_ARR
        val items = ArrayList<Json>(4)
        while (true) {
            items.add(value())
            skip()
            if (take(']')) return Json.Arr(items)
            expect(',')
        }
    }
    private fun str(): String {
        expect('"')
        var start = i
        var out: StringBuilder? = null
        while (i < len) {
            val c = text[i++]
            if (c == '"') return out?.append(text, start, i - 1)?.toString() ?: text.substring(start, i - 1)
            if (c < ' ') throw JsonEnd()
            if (c != '\\') continue
            val escaped = out ?: StringBuilder(32).also { out = it }
            escaped.append(text, start, i - 1)
            if (i == len) throw JsonEnd()
            when (text[i++]) {
                '"' -> escaped.append('"')
                '\\' -> escaped.append('\\')
                '/' -> escaped.append('/')
                'b' -> escaped.append('\b')
                'f' -> escaped.append('\u000c')
                'n' -> escaped.append('\n')
                'r' -> escaped.append('\r')
                't' -> escaped.append('\t')
                'u' -> {
                    if (i + 4 > len) throw JsonEnd()
                    var code = 0
                    repeat(4) {
                        val hex = text[i++]
                        val digit = when {
                            hex in '0'..'9' -> hex - '0'
                            hex in 'a'..'f' -> hex - 'a' + 10
                            hex in 'A'..'F' -> hex - 'A' + 10
                            else -> throw JsonEnd()
                        }
                        code = (code shl 4) or digit
                    }
                    escaped.append(code.toChar())
                }
                else -> throw JsonEnd()
            }
            start = i
        }
        throw JsonEnd()
    }
    private fun number(): Json {
        val start = i
        take('-')
        if (!take('0')) digits()
        if (take('.')) digits()
        if (take('e') || take('E')) {
            if (!take('+')) take('-')
            digits()
        }
        return Json.Num(text.substring(start, i))
    }
    private fun digits() {
        val start = i
        while (i < len && text[i] in '0'..'9') i++
        if (start == i) throw JsonEnd()
    }
    private fun literal(word: String, result: Json): Json {
        val wlen = word.length
        if (i + wlen > len) throw JsonEnd()
        for (k in 0 until wlen) {
            if (text[i + k] != word[k]) throw JsonEnd()
        }
        i += wlen
        return result
    }
    private fun skip() {
        while (i < len) {
            val c = text[i]
            if (c != ' ' && c != '\n' && c != '\r' && c != '\t') break
            i++
        }
    }
    private fun take(c: Char): Boolean {
        if (i >= len || text[i] != c) return false
        i++
        return true
    }
    private fun expect(c: Char) { skip(); if (!take(c)) throw JsonEnd() }

    private companion object {
        val EMPTY_OBJ = Json.Obj(emptyMap())
        val EMPTY_ARR = Json.Arr(emptyList())
        val INTERNED_KEYS: Map<String, String> = listOf(
            "text", "runs", "url", "width", "height", "thumbnails", "sources", "videoId",
            "title", "simpleText", "content", "contents", "items", "browseId", "params",
            "browseEndpoint", "watchEndpoint", "navigationEndpoint", "serviceEndpoint",
            "commandMetadata", "webCommandMetadata", "apiUrl", "sendPost", "continuation",
            "token", "iconType", "style", "label", "thumbnail", "image", "metadata",
            "header", "rendererContext", "commandContext", "onTap", "innertubeCommand",
            "accessibility", "accessibilityData", "trackingParams", "clickTrackingParams",
            "loggingDirectives", "badges", "ownerText", "shortBylineText", "longBylineText",
            "lengthText", "viewCountText", "shortViewCountText", "publishedTimeText",
            "videoRenderer", "lockupViewModel", "channelId", "playlistId", "index",
            "formats", "adaptiveFormats", "itag", "mimeType", "bitrate", "fps", "initRange",
            "indexRange", "start", "end", "responseContext", "playabilityStatus",
            "videoWithContextRenderer", "compactVideoRenderer", "itemSectionRenderer",
            "richItemRenderer", "continuationItemRenderer", "channelThumbnail",
            "subscribeButtonRenderer", "frameworkUpdates", "entityBatchUpdate",
            "mutations", "payload", "entityKey", "type", "status",
        ).associateWith { it }
    }
}

/**
 * Insertion-ordered Map<String, Json> storing up to 8 entries in a single flat Object[]
 * ([k0, v0, k1, v1, ...]) before upgrading to LinkedHashMap.
 */
internal class CompactJsonMap : AbstractMap<String, Json>() {
    private var flat: Array<Any?>? = arrayOfNulls(8)
    private var count = 0
    private var overflow: LinkedHashMap<String, Json>? = null

    fun putKeyValue(key: String, value: Json) {
        val map = overflow
        if (map != null) {
            map[key] = value
            return
        }
        val arr = flat!!
        var idx = 0
        val limit = count shl 1
        while (idx < limit) {
            if (arr[idx] == key) {
                arr[idx + 1] = value
                return
            }
            idx += 2
        }
        if (count >= MAX_FLAT_ENTRIES) {
            val upgraded = LinkedHashMap<String, Json>(16)
            var j = 0
            while (j < limit) {
                @Suppress("UNCHECKED_CAST")
                upgraded[arr[j] as String] = arr[j + 1] as Json
                j += 2
            }
            upgraded[key] = value
            overflow = upgraded
            flat = null
            count = 0
            return
        }
        val needed = (count + 1) shl 1
        val target = if (needed > arr.size) arr.copyOf(minOf(MAX_FLAT_ENTRIES shl 1, arr.size shl 1)) else arr
        target[limit] = key
        target[limit + 1] = value
        flat = target
        count++
    }

    override val size: Int
        get() = overflow?.size ?: count

    override fun isEmpty(): Boolean = overflow?.isEmpty() ?: (count == 0)

    override fun containsKey(key: String): Boolean {
        val map = overflow
        if (map != null) return map.containsKey(key)
        val arr = flat ?: return false
        var idx = 0
        val limit = count shl 1
        while (idx < limit) {
            if (arr[idx] == key) return true
            idx += 2
        }
        return false
    }

    override fun get(key: String): Json? {
        val map = overflow
        if (map != null) return map[key]
        val arr = flat ?: return null
        var idx = 0
        val limit = count shl 1
        while (idx < limit) {
            if (arr[idx] == key) return arr[idx + 1] as Json
            idx += 2
        }
        return null
    }

    override val entries: Set<Map.Entry<String, Json>>
        get() {
            val map = overflow
            if (map != null) return map.entries
            val arr = flat ?: return emptySet()
            val n = count
            return object : AbstractSet<Map.Entry<String, Json>>() {
                override val size: Int get() = n
                override fun iterator(): Iterator<Map.Entry<String, Json>> = object : Iterator<Map.Entry<String, Json>> {
                    private var cursor = 0
                    override fun hasNext(): Boolean = cursor < n
                    override fun next(): Map.Entry<String, Json> {
                        if (cursor >= n) throw NoSuchElementException()
                        val off = cursor shl 1
                        cursor++
                        @Suppress("UNCHECKED_CAST")
                        return java.util.AbstractMap.SimpleImmutableEntry(arr[off] as String, arr[off + 1] as Json)
                    }
                }
            }
        }

    private companion object {
        const val MAX_FLAT_ENTRIES = 8
    }
}

/** Dead telemetry/ad-payload keys never read by any MediaServiceCore parser. */
internal val INNERTUBE_SKIP_KEYS: Set<String> = setOf(
    "loggingDirectives",
    "playerAds",
    "adBreakHeartbeatParams",
    "veType",
    "loggingExpectations",
    "serializedShareEntity",
    "richThumbnail",
    "movingThumbnailRenderer",
    "inlinePlaybackEndpoint",
    "thumbnailOverlayNowPlayingRenderer",
    "accessibilityPauseData",
    "onVisible",
)

internal fun jsonValue(text: String, skipKeys: Set<String> = emptySet()): Json? =
    try { JsonReader(text, skipKeys).parse() } catch (_: JsonEnd) { null }

internal fun innertubeJsonObject(body: String): Json.Obj? =
    try { JsonReader(body.trim(), INNERTUBE_SKIP_KEYS).parse() as? Json.Obj } catch (_: JsonEnd) { null }
private fun appendJsonQuote(sb: StringBuilder, text: String) {
    sb.append('"')
    for (i in 0 until text.length) {
        when (val c = text[i]) {
            '"' -> sb.append("\\\"")
            '\\' -> sb.append("\\\\")
            '\n' -> sb.append("\\n")
            '\r' -> sb.append("\\r")
            '\t' -> sb.append("\\t")
            else -> if (c < ' ') sb.append("\\u%04x".format(c.code)) else sb.append(c)
        }
    }
    sb.append('"')
}
internal fun jsonQuote(text: String): String = StringBuilder(text.length + 2).also { appendJsonQuote(it, text) }.toString()
internal fun Json.Obj.arr(name: String): List<Json> = (fields[name] as? Json.Arr)?.items.orEmpty()
internal fun jsonEscape(text: String): String = jsonQuote(text).let { it.substring(1, it.length - 1) }
internal fun Json.Obj.scalar(name: String): String? = when (val v = fields[name]) {
    is Json.Str -> v.value
    is Json.Num -> v.text
    else -> null
}
internal fun Json.Obj.long(name: String) = scalar(name)?.toLongOrNull()
internal fun Json.Obj.int(name: String) = scalar(name)?.toIntOrNull()
internal fun Json.Obj.path(vararg names: String): Json.Obj? {
    var node: Json.Obj = this
    for (name in names) node = node.obj(name) ?: return null
    return node
}
internal fun Json.objects(name: String): List<Json.Obj> {
    val result = ArrayList<Json.Obj>()
    fun visit(node: Json) {
        when (node) {
            is Json.Obj -> {
                node.obj(name)?.let { result.add(it) }
                node.fields.values.forEach { visit(it) }
            }
            is Json.Arr -> node.items.forEach { visit(it) }
            else -> Unit
        }
    }
    visit(this)
    return result
}
internal fun Json.collectObjects(names: Set<String>): Map<String, List<Json.Obj>> {
    val result = HashMap<String, MutableList<Json.Obj>>(names.size * 2)
    fun visit(node: Json) {
        when (node) {
            is Json.Obj -> {
                for ((key, value) in node.fields) {
                    if (key in names && value is Json.Obj) {
                        result.getOrPut(key) { ArrayList() }.add(value)
                    }
                    visit(value)
                }
            }
            is Json.Arr -> {
                for (item in node.items) visit(item)
            }
            else -> Unit
        }
    }
    visit(this)
    return result
}
internal fun Json.Obj.display(name: String): String? = text(name) ?: obj(name)?.let { text ->
    text.text("simpleText") ?: text.text("content") ?: run {
        val runs = text.arr("runs")
        when (runs.size) {
            0 -> null
            1 -> (runs[0] as? Json.Obj)?.text("text")?.takeIf { it.isNotEmpty() }
            else -> {
                var sb: StringBuilder? = null
                for (run in runs) {
                    val part = (run as? Json.Obj)?.text("text") ?: continue
                    if (sb == null) sb = StringBuilder(part.length * runs.size)
                    sb.append(part)
                }
                sb?.toString()?.takeIf { it.isNotEmpty() }
            }
        }
    }
}
internal fun Json.Obj.thumbnail(name: String): String? =
    obj(name)?.let { image ->
        val sources = image.arr("sources")
        for (idx in sources.lastIndex downTo 0) {
            val url = (sources[idx] as? Json.Obj)?.text("url")
            if (url != null) return@let url
        }
        val thumbs = image.arr("thumbnails")
        for (idx in thumbs.lastIndex downTo 0) {
            val url = (thumbs[idx] as? Json.Obj)?.text("url")
            if (url != null) return@let url
        }
        null
    }

internal fun Json.encode(): String = StringBuilder().also { appendJson(it) }.toString()

private fun Json.appendJson(sb: StringBuilder) {
    when (this) {
        Json.Null -> sb.append("null")
        is Json.Bool -> sb.append(if (value) "true" else "false")
        is Json.Str -> appendJsonQuote(sb, value)
        is Json.Num -> sb.append(text)
        is Json.Arr -> {
            sb.append('[')
            for (idx in items.indices) {
                if (idx > 0) sb.append(',')
                items[idx].appendJson(sb)
            }
            sb.append(']')
        }
        is Json.Obj -> {
            sb.append('{')
            var first = true
            for ((key, value) in fields) {
                if (!first) sb.append(',') else first = false
                appendJsonQuote(sb, key)
                sb.append(':')
                value.appendJson(sb)
            }
            sb.append('}')
        }
    }
}
internal fun payload(vararg fields: Pair<String, String?>) = fields.filter { it.second != null }.joinToString(",") { jsonQuote(it.first) + ":" + jsonQuote(it.second!!) }
internal fun displayText(node: Json.Obj?): String? {
    if (node == null) return null
    val simple = node.text("simpleText")
    if (simple != null && simple.isNotEmpty()) return simple
    val runs = node.fields["runs"] as? Json.Arr ?: return null
    val out = StringBuilder()
    for (run in runs.items) {
        val text = (run as? Json.Obj)?.text("text")
        if (text != null) out.append(text)
    }
    return if (out.isEmpty()) null else out.toString()
}
internal fun firstThumbnail(node: Json.Obj?): String? {
    val thumbs = node?.fields?.get("thumbnails") as? Json.Arr ?: return null
    for (item in thumbs.items) {
        val url = (item as? Json.Obj)?.text("url")
        if (url != null && url.isNotEmpty()) return url
    }
    return null
}
internal fun wholeText(text: String): String? {
    val digits = if (text.startsWith("-")) text.substring(1) else text
    if (digits.isEmpty() || digits.any { it !in '0'..'9' }) return null
    return text
}
internal fun wholeNumber(node: Json.Obj, name: String): Int? =
    (node.fields[name] as? Json.Num)?.let { wholeText(it.text)?.toIntOrNull() }
