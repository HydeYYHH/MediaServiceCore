package com.liskovsoft.youtubeapi.videoinfo.V2

enum class PlayerClient {
    VISIONOS,
    WEB,
    WEB_EMBED,
    WEB_SAFARI,
    TV,
    ANDROID_VR,
    TV_TIZEN
}

enum class SignIn { SIGNED_OUT, SIGNED_IN }

enum class PlaybackForm { VOD, LIVE }

data class ClientQueueKey(val signIn: SignIn, val form: PlaybackForm)

enum class ClientOutcome { PLAYED, CONTENT, SOFT }

class PlayerClientQueues @JvmOverloads constructor(
    private val vodFirst: PlayerClient? = null,
    private val onChange: ((ClientQueueKey, List<PlayerClient>) -> Unit)? = null,
    private val liveFirst: PlayerClient? = null,
) {
    private val orders = HashMap<ClientQueueKey, MutableList<PlayerClient>>()

    fun order(key: ClientQueueKey): List<PlayerClient> = synchronized(orders) {
        queue(key).toList()
    }

    fun snapshot(): Map<ClientQueueKey, List<PlayerClient>> = synchronized(orders) {
        orders.mapValues { it.value.toList() }
    }

    fun restore(saved: Map<ClientQueueKey, List<PlayerClient>>) = synchronized(orders) {
        for ((key, savedOrder) in saved) {
            val defaults = defaultOrder(key)
            val allowed = if (key.form == PlaybackForm.LIVE && liveFirst == PlayerClient.VISIONOS && PlayerClient.VISIONOS !in defaults) {
                defaults + PlayerClient.VISIONOS
            } else defaults
            val valid = savedOrder.filter { it in allowed }.distinct()
            if (valid.isNotEmpty()) {
                orders[key] = (valid + allowed.filter { it !in valid }).toMutableList()
            }
        }
    }

    fun commit(key: ClientQueueKey, attempts: List<Pair<PlayerClient, ClientOutcome>>) {
        val played = attempts.indexOfFirst { it.second == ClientOutcome.PLAYED }
        if (played < 0 || attempts.subList(0, played).none { it.second == ClientOutcome.SOFT }) return
        moveToFront(key, attempts[played].first)
    }

    fun demote(key: ClientQueueKey, client: PlayerClient) {
        val updated = synchronized(orders) {
            val queue = queue(key)
            if (queue.remove(client)) {
                queue.add(client)
                queue.toList()
            } else null
        }
        if (updated != null) onChange?.invoke(key, updated)
    }

    private fun moveToFront(key: ClientQueueKey, client: PlayerClient) {
        val updated = synchronized(orders) {
            val queue = queue(key)
            if (queue.remove(client)) {
                queue.add(0, client)
                queue.toList()
            } else null
        }
        if (updated != null) onChange?.invoke(key, updated)
    }

    private fun queue(key: ClientQueueKey): MutableList<PlayerClient> =
        orders.getOrPut(key) {
            val defaults = defaultOrder(key)
            val preferred = when (key.form) {
                PlaybackForm.VOD -> vodFirst
                PlaybackForm.LIVE -> liveFirst
            }
            val eligible = preferred != null && (preferred in defaults ||
                (key.form == PlaybackForm.LIVE && preferred == PlayerClient.VISIONOS))
            if (eligible)
                (listOf(preferred!!) + defaults.filter { it != preferred }).toMutableList()
            else defaults.toMutableList()
        }

    companion object {
        fun defaultOrder(key: ClientQueueKey): List<PlayerClient> = when (key.form) {
            // Verified playback routes: the cookieless direct-URL client leads anonymous
            // VOD; a signed-in session starts from the cookie-bearing WEB_SAFARI before
            // falling back. ANDROID_VR stays the terminal emergency pool.
            PlaybackForm.VOD -> when (key.signIn) {
                SignIn.SIGNED_IN -> listOf(
                    PlayerClient.WEB_SAFARI,
                    PlayerClient.VISIONOS,
                    PlayerClient.TV_TIZEN,
                    PlayerClient.WEB,
                    PlayerClient.WEB_EMBED,
                    PlayerClient.TV,
                    PlayerClient.ANDROID_VR
                )
                else -> listOf(
                    PlayerClient.VISIONOS,
                    PlayerClient.WEB,
                    PlayerClient.WEB_EMBED,
                    PlayerClient.WEB_SAFARI,
                    PlayerClient.TV,
                    PlayerClient.ANDROID_VR
                )
            }
            PlaybackForm.LIVE -> when (key.signIn) {
                SignIn.SIGNED_OUT -> listOf(
                    PlayerClient.WEB,
                    PlayerClient.WEB_SAFARI,
                    PlayerClient.VISIONOS,
                    PlayerClient.WEB_EMBED,
                    PlayerClient.ANDROID_VR
                )
                SignIn.SIGNED_IN -> listOf(
                    PlayerClient.WEB,
                    PlayerClient.WEB_SAFARI,
                    PlayerClient.TV,
                    PlayerClient.WEB_EMBED,
                    PlayerClient.ANDROID_VR
                )
            }
        }
    }
}
