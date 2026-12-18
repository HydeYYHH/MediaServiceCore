package com.liskovsoft.youtubeapi.videoinfo.V2

import java.util.LinkedHashMap
import java.util.UUID
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.AtomicReference

data class PlayerSource @JvmOverloads constructor(val videoId: String, val client: PlayerClient, val context: RequestContext, val urls: Set<String>, val sequence: Long,
    val preference: PlaybackPreference = PlaybackPreference(), val sessionId: String? = null)
class PlaybackSession @JvmOverloads constructor(private val http: HttpClient = JvmHttpClient(), private val script: PlayerScript? = null,
    private val solver: PlayerSolver? = null, private val tokens: PlayerTokenProvider? = null,
    private val now: () -> Long = System::currentTimeMillis, private val scripts: PlayerScriptProvider? = null,
    private val onAttempt: ((PlayerLoadAttempt) -> Unit)? = null,
    private val queues: PlayerClientQueues = PlayerClientQueues(),
    private val parallelMuxedFloor: () -> Boolean = { false }) {
    private val lock = PlaybackLock()
    private val sequence = AtomicLong()
    private val sessionId = UUID.randomUUID().toString()
    private val results = PlaybackResults(64, now)
    private val sources = LinkedHashMap<Long, PlayerSource>(16, 0.75f, true)
    private val sourceRoots = HashMap<Long, Set<String>>()
    private val scopedSolver = solver?.let { CachedPlayerSolver(it, MemoryPlaybackCache(now = now)) }
    private val scopedTokens = tokens?.let { CachedPlayerTokens(it, now = now) }
    fun invalidate() = results.clear()

/**
 * Trusted roots cover the whole answer catalog, not only the selected playback:
 * quality switching and downloads consume sibling formats of one response, and
 * derived (range/rn) child requests extend these roots via [registerRequest].
 */
private fun sourceUrls(answer: PlayerAnswer?, playback: Playback): Set<String> {
    if (answer == null) return listOfNotNull(playback.hlsUrl, playback.dashUrl, playback.sabrUrl, playback.videoUrl, playback.audioUrl).toSet()
    return (answer.muxedUrls.asSequence() + answer.adaptiveUrls.asSequence() +
        answer.muxedFormats.asSequence().mapNotNull { it.url } + answer.adaptiveFormats.asSequence().mapNotNull { it.url } +
        sequenceOf(playback.hlsUrl, playback.dashUrl, playback.sabrUrl, playback.videoUrl, playback.audioUrl))
        .filterNotNull().filter { it.isNotEmpty() }.toSet()
}
    @Synchronized internal fun source(load: PlaybackLoad): PlayerSource? {
        val supplied = load.source ?: return null
        val known = sources[supplied.sequence] ?: return null
        return known.takeIf { it.sessionId == supplied.sessionId && it.videoId == supplied.videoId &&
            it.client == supplied.client && it.context.scope() == supplied.context.scope() }
    }
    @Synchronized private fun remember(source: PlayerSource): PlayerSource {
        sources[source.sequence] = source
        sourceRoots.putIfAbsent(source.sequence, source.urls.toSet())
        while (sources.size > 64) {
            val oldest = sources.keys.first()
            sources.remove(oldest)
            sourceRoots.remove(oldest)
        }
        return source
    }
    @Synchronized fun registerRequest(load: PlaybackLoad, parentUrl: String, url: String): ReadResult<PlaybackLoad> {
        val known = source(load) ?: return ReadResult(error = RequestError(RequestFailure.INVALID, "unknown_source"))
        if (parentUrl !in known.urls) return ReadResult(error = RequestError(RequestFailure.INVALID, "unknown_parent_request"))
        val uri = parseUri(url)
        if (uri?.scheme !in listOf("http", "https") || uri?.host.isNullOrBlank())
            return ReadResult(error = RequestError(RequestFailure.INVALID, "invalid_media_url"))
        val selected = sourceRoots.getValue(known.sequence)
        val children = (known.urls - selected - url).toList().takeLast(511) + url
        val updated = remember(known.copy(urls = selected + children))
        return ReadResult(load.copy(source = updated))
    }
    @JvmOverloads fun load(videoId: String, context: RequestContext = RequestContext(), preference: PlaybackPreference = PlaybackPreference(),
        fresh: Boolean = false, excluded: Set<PlayerClient> = emptySet(),
        includeMuxedFloor: Boolean = true, deferred: Set<PlayerClient> = emptySet(),
        cacheNamespace: String = ""): ReadResult<PlaybackLoad> {
        if (!videoIdAccepted(videoId)) return ReadResult(error = RequestError(RequestFailure.INVALID, "invalid_video_id"))
        val scope = listOf(videoId, context.scope(), cacheNamespace).joinToString("\u0001")
        val revision = scripts?.cacheKey(videoId, context)
        val resolved by lazy {
            try { scripts?.script(videoId, context, fresh) } catch (error: InterruptedException) {
                Thread.currentThread().interrupt()
                throw error
            } catch (error: Exception) {
                val transport = transportError(error)
                ReadResult<PlayerScript>(error = if (transport.code == "transport_failed")
                    RequestError(RequestFailure.TRANSPORT, "script_load_failed", cause = transport.cause) else transport)
            }
        }
        fun activeScript(): PlayerScript? {
            val result = resolved
            if (result != null && !result.ok) throw PlayerScriptException(requireNotNull(result.error))
            return result?.value ?: script
        }
        val eagerScript = try { if (revision == null) activeScript() else script }
        catch (_: InterruptedException) {
            if (fresh) results.ticket(scope, refresh = true)
            Thread.currentThread().interrupt()
            return ReadResult(error = RequestError(RequestFailure.CANCELLED, "cancelled"))
        } catch (failure: PlayerScriptException) {
            if (fresh) results.ticket(scope, refresh = true)
            return ReadResult(error = failure.error)
        }
        val demand = listOf(preference.copy(mimeTypes = preference.mimeTypes.toSortedSet(),
            videoCodecs = preference.videoCodecs.toSortedSet(), audioCodecs = preference.audioCodecs.toSortedSet()).toString(),
            revision, eagerScript?.url, eagerScript?.source?.let(::textDigest),
            excluded.sortedBy { it.name }.toString(), deferred.sortedBy { it.name }.toString()).joinToString("\u0001")
        val key = "$demand\u0001$includeMuxedFloor"
        val ticket = if (fresh) null else results.ticket(scope)
        if (ticket != null) results.get(ticket, key)?.let { return ReadResult(it) }
        // Refresh callers coalesce before advancing the scoped fence; ordinary loads
        // started before it cannot publish stale URLs or attract subsequent callers.
        val flight = if (fresh) "fresh\u0001${results.generation()}" else "normal\u0001${ticket!!.version}"
        val loaded = try { lock.load("$scope\u0001$key\u0001$flight") compute@{
            val current = ticket ?: results.ticket(scope, refresh = true)
            if (fresh) scopedTokens?.clear()
            else results.get(current, key)?.let { return@compute it }
            val floorRef = AtomicReference<ReadResult<Json.Obj>?>(null)
            val floorThread = if (includeMuxedFloor && PlayerClient.ANDROID_VR !in excluded && parallelMuxedFloor()) {
                Thread({
                    val query = reelFloorQuery(videoId, context.visitor, nonce(16), nonce(12))
                    floorRef.set(requestObject(query, http))
                }, "msc-muxed-floor").apply {
                    isDaemon = true
                    start()
                }
            } else null
            val result = try {
                loadPlayer(videoId, context, http, eagerScript, scopedSolver, scopedTokens, queues,
                    excluded, now, preference, onAttempt, deferred, ::activeScript)
            } catch (error: Throwable) {
                floorThread?.interrupt()
                throw error
            }
            val loaded = if (!result.ok) {
                floorThread?.interrupt()
                PlaybackLoad(PlaybackForm.VOD, null, Playback(null, null, null), error = result.error)
            } else {
                val player = result.value!!
                val needsFloor = includeMuxedFloor && PlayerClient.ANDROID_VR !in excluded &&
                    player.form == PlaybackForm.VOD && player.answer?.live == false &&
                    player.answer.muxedFormats.none { !it.url.isNullOrBlank() }
                if (!needsFloor) floorThread?.interrupt()
                val floor = if (!needsFloor) player.answer to null
                    else {
                        val prefetched = if (floorThread != null) {
                            try {
                                floorThread.join()
                            } catch (interrupted: InterruptedException) {
                                floorThread.interrupt()
                                throw interrupted
                            }
                            floorRef.get()
                        } else null
                        mergeFloor(player, videoId, context, eagerScript, ::activeScript, prefetched)
                    }
                val answer = floor?.first
                val playback = selectPlayback(answer, preference)
                val urls = sourceUrls(answer, playback)
                if (urls.isEmpty()) PlaybackLoad(player.form, player.client, playback, error = RequestError(RequestFailure.UNSUPPORTED, "no_matching_format"))
                else PlaybackLoad(player.form, player.client, playback, answer,
                    remember(PlayerSource(videoId, player.client!!, context, urls, sequence.incrementAndGet(), preference, sessionId)),
                    floorClient = floor?.second)
            }
            if (loaded.error == null) {
                val lifetime = loaded.answer?.expiresAtMs?.minus(now()) ?: MAX_CACHE_TTL_MS
                val ttl = minOf(MAX_CACHE_TTL_MS, lifetime)
                results.put(current, key, loaded, ttl)
                // A complete catalog also satisfies a startup request that omits the floor.
                if (includeMuxedFloor) results.put(current, "$demand\u0001false", loaded, ttl)
            }
            loaded
        }} catch (_: InterruptedException) {
            Thread.currentThread().interrupt()
            return ReadResult(error = RequestError(RequestFailure.CANCELLED, "cancelled"))
        }
        return if (loaded.error != null) ReadResult(error = loaded.error) else ReadResult(loaded)
    }

    /**
     * The direct-URL queue leaders answer VOD without progressive formats; the ANDROID
     * reel_item_watch response carries a window-exempt muxed floor that VOD answers merge
     * so playback and downloads share one catalog. A failed floor fetch never demotes the
     * primary answer.
     */
    private fun mergeFloor(player: PlayerLoad, videoId: String, context: RequestContext,
        activeScript: PlayerScript?, scriptLoader: () -> PlayerScript?,
        prefetched: ReadResult<Json.Obj>? = null): Pair<PlayerAnswer?, PlayerClient?>? {
        val answer = player.answer ?: return null
        if (player.form != PlaybackForm.VOD || answer.live) return answer to null
        if (answer.muxedFormats.any { !it.url.isNullOrBlank() }) return answer to null
        val response = prefetched ?: run {
            if (Thread.currentThread().isInterrupted) throw InterruptedException()
            requestObject(reelFloorQuery(videoId, context.visitor, nonce(16), nonce(12)), http)
        }
        if (!response.ok) return answer to null
        val reelRoot = response.value?.obj("playerResponse")
            ?: return answer to null
        var floor = playerAnswer(reelRoot)
        if (floor.details?.videoId != videoId) return answer to null
        floor = try { openBoundFormats(floor, activeScript, scopedSolver, scriptLoader) }
        catch (failure: InterruptedException) { throw failure }
        catch (_: PlayerScriptException) { return answer to null }
        val receivedAt = now()
        val deadlines = listOfNotNull(floor.expiresInSeconds?.let { receivedAt + it.coerceIn(0, 31536000) * 1000 })
        floor = floor.copy(expiresAtMs = deadlines.minOrNull())
        if (floor.muxedFormats.none { !it.url.isNullOrBlank() }) return answer to null
        return answer.copy(
            muxedFormats = floor.muxedFormats,
            muxedUrls = floor.muxedUrls,
            hasMuxed = answer.hasMuxed || floor.hasMuxed,
            hasDirectUrl = answer.hasDirectUrl || floor.hasDirectUrl,
            expiresAtMs = listOfNotNull(answer.expiresAtMs, floor.expiresAtMs).minOrNull(),
        ) to PlayerClient.ANDROID_VR
    }

    private companion object {
        const val MAX_CACHE_TTL_MS = 300_000L
    }
}
