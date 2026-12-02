package com.liskovsoft.youtubeapi.videoinfo.V2

import java.util.Locale

data class Account @JvmOverloads constructor(val id: String, val name: String?, val email: String?, val photo: String?,
    val selected: Boolean, val disabled: Boolean, val pageId: String?, val handle: String? = null)
fun readAccounts(body: String): List<Account> = readAccounts(jsonObject(body))

internal fun readAccounts(root: Json.Obj?): List<Account> {
    if (root == null) return emptyList()
    return (root.objects("accountItem") + root.objects("accountItemRenderer")).mapNotNull { item ->
        val page = item.objects("pageIdToken").firstNotNullOfOrNull { it.text("pageId")?.takeIf(String::isNotBlank) }
        // WEB and TV render different account bylines for the same identity. The
        // account-state token is stable across those profiles and cookie renewal.
        // A brand's page token takes precedence over its owner's Google identity.
        val gaia = item.objects("accountStateToken").firstNotNullOfOrNull {
            it.text("obfuscatedGaiaId")?.takeIf(String::isNotBlank)
        }
        val id = page ?: gaia?.let { "gaia:$it" } ?: item.text("accountId")?.takeIf(String::isNotBlank) ?: return@mapNotNull null
        val email = item.display("accountByline")?.takeIf { it.matches(Regex("^[^\\s@]+@[^\\s@]+\\.[^\\s@]+$")) }
        Account(id, item.display("accountName"), email, item.thumbnail("accountPhoto"),
            item.bool("isSelected") == true, item.bool("isDisabled") == true, page, item.display("channelHandle"))
    }.distinctBy { it.id }
}
fun loadAccounts(context: RequestContext, http: HttpClient = JvmHttpClient()): ReadResult<List<Account>> {
    if (!context.signedIn) return ReadResult(error = RequestError(RequestFailure.AUTH, "sign_in_required"))
    val result = requestObject(youtubeQuery(YOUTUBE_API + "account/accounts_list",
        "\"accountReadMask\":{\"returnOwner\":true,\"returnBrandAccounts\":true,\"returnPersonaAccounts\":false}", context).withCompactResponse(), http)
    return if (result.ok) ReadResult(readAccounts(result.value)) else ReadResult(error = result.error)
}

/** The TV request profile exposes a stable active identity while using web-cookie authorization. */
fun loadActiveAccount(context: RequestContext, http: HttpClient = JvmHttpClient()): ReadResult<Account> {
    if (!context.signedIn) return ReadResult(error = RequestError(RequestFailure.AUTH, "sign_in_required"))
    val query = contextualQuery(tvQuery(YOUTUBE_API + "account/accounts_list", "", context.visitor), context).withCompactResponse()
    val result = requestObject(query, http)
    if (!result.ok) return ReadResult(error = result.error)
    val accounts = readAccounts(result.value).filter { !it.disabled }
    val active = accounts.singleOrNull { it.selected } ?: accounts.singleOrNull()
    return if (active != null) ReadResult(active)
        else ReadResult(error = RequestError(RequestFailure.PARSE, "missing_active_account"))
}
/** Host-owned cookies, validated account identities, and immutable request snapshots. */
class AccountSession(private var context: RequestContext = RequestContext()) {
    private var accounts = emptyList<Account>()
    private var revision = 0L
    @Synchronized fun snapshot() = context
    /** Long-lived operations capture a generation and refuse to cross an account switch. */
    @Synchronized fun snapshot(expectedGeneration: Long): ReadResult<RequestContext> =
        if (context.generation == expectedGeneration) ReadResult(context) else sessionChanged()
    @Synchronized fun accounts(): List<Account> = accounts.toList()

    /** Locale changes retire old reads without revalidating or changing the installed identity. */
    @Synchronized fun updateLocale(language: String, region: String): RequestContext {
        require(language.matches(Regex("[A-Za-z]{2,8}(?:-[A-Za-z0-9]{1,8})*"))) { "Invalid language" }
        require(region.matches(Regex("[A-Za-z]{2}|[0-9]{3}"))) { "Invalid region" }
        val country = region.uppercase(Locale.ROOT)
        if (context.language == language && context.region == country) return context
        check(context.generation < Long.MAX_VALUE) { "Session generation exhausted" }
        revision++
        context = context.copy(language = language, region = country, generation = context.generation + 1)
        return context
    }

    /** Retire issued operations while retaining this host-owned account or visitor profile. */
    @JvmOverloads @Synchronized fun invalidate(minimumGeneration: Long = 0): RequestContext {
        require(minimumGeneration >= 0) { "Invalid minimum generation" }
        check(context.generation < Long.MAX_VALUE) { "Session generation exhausted" }
        revision++
        context = context.copy(generation = maxOf(context.generation + 1, minimumGeneration))
        return context
    }

    /** Install/restore a host-owned anonymous profile through the same generation fence as login. */
    @Synchronized fun installVisitor(visitor: VisitorSession): RequestContext {
        revision++
        val same = !context.signedIn && context.accountId == null && context.onBehalfOfUser == null &&
            visitorIdentity(context.visitorCookie, context.visitor) == visitorIdentity(visitor.cookies, visitor.visitorData)
        context = visitor.requestContext(context.language, context.region, context.generation + if (same) 0 else 1)
            .copy(actionAttestationProvider = context.actionAttestationProvider)
        accounts = emptyList()
        return context
    }

    /**
     * Optimistically restores a previously validated host-persisted identity on cold start without
     * blocking reads on network validation. A subsequent [update] call keeps the same generation
     * when the server identity matches, or invalidates on auth failure/mismatch.
     */
    @JvmOverloads @Synchronized fun installOptimistic(webSession: WebSession, accountId: String,
        pageId: String? = null): RequestContext {
        require(webSession.signedIn && accountId.isNotBlank()) { "Invalid optimistic session" }
        revision++
        val unchanged = context.signedIn && context.accountId == accountId &&
            context.onBehalfOfUser == pageId && context.webSession?.accountIndex == webSession.accountIndex &&
            context.webSession?.cookies == webSession.cookies
        context = context.anonymous().copy(
            webSession = webSession,
            accountId = accountId,
            onBehalfOfUser = pageId?.takeIf(String::isNotBlank),
            generation = context.generation + if (unchanged) 0 else 1,
        )
        return context
    }

    /** Validate a new web login outside the monitor, then install it atomically. */
    fun install(webSession: WebSession, http: HttpClient = JvmHttpClient()): ReadResult<RequestContext> =
        validate(webSession, http, preserveSelection = false)

    /** Renew cookies while retaining a still-available selected brand identity. */
    fun update(webSession: WebSession, http: HttpClient = JvmHttpClient()): ReadResult<RequestContext> =
        validate(webSession, http, preserveSelection = true)

    private fun validate(webSession: WebSession, http: HttpClient, preserveSelection: Boolean): ReadResult<RequestContext> {
        if (!webSession.signedIn) return ReadResult(error = RequestError(RequestFailure.AUTH, "sign_in_required"))
        val (before, ticket) = synchronized(this) { context to ++revision }
        val candidate = before.anonymous().copy(webSession = webSession)
        val profiles = loadAccounts(candidate, http)
        if (!currentRevision(ticket)) return sessionChanged()
        if (!profiles.ok) return ReadResult(error = profiles.error)
        val available = (profiles.value ?: return ReadResult(error = RequestError(RequestFailure.PARSE, "missing_accounts"))).filter { !it.disabled }
        if (available.isEmpty()) return ReadResult(error = RequestError(RequestFailure.PARSE, "missing_accounts"))
        val previous = if (preserveSelection && before.webSession?.accountIndex == webSession.accountIndex)
            available.firstOrNull { it.id == before.accountId } else null
        val active = loadActiveAccount(candidate.copy(onBehalfOfUser = previous?.pageId), http)
        if (!currentRevision(ticket)) return sessionChanged()
        if (!active.ok) return ReadResult(error = active.error)
        val identity = active.value ?: return ReadResult(error = RequestError(RequestFailure.PARSE, "missing_active_account"))
        val match = available.singleOrNull { sameAccount(it, identity) }
            ?: return ReadResult(error = RequestError(RequestFailure.AUTH, "account_identity_mismatch"))
        if (previous != null && !sameAccount(previous, identity))
            return ReadResult(error = RequestError(RequestFailure.AUTH, "account_identity_mismatch"))
        val pageId = identity.pageId ?: match.pageId
        return synchronized(this) {
            if (revision != ticket || context.generation != before.generation) return@synchronized sessionChanged()
            val unchanged = before.signedIn && before.accountId == identity.id && before.onBehalfOfUser == pageId &&
                before.webSession?.accountIndex == webSession.accountIndex
            context = candidate.copy(accountId = identity.id, onBehalfOfUser = pageId,
                generation = before.generation + if (unchanged) 0 else 1)
            val known = if (before.signedIn && before.webSession?.accountIndex == webSession.accountIndex)
                accounts.associateBy { it.id } else emptyMap()
            accounts = profiles.value.map { profile ->
                val verified = if (profile === match) match.withLabelsFrom(identity).copy(pageId = pageId, selected = true)
                    else profile.copy(selected = false)
                verified.withLabelsFrom(known[verified.id])
            }
            ReadResult(context)
        }
    }

    /** Refresh labels for the installed identity; account changes go through [select] or [install]. */
    @Synchronized fun updateAccounts(items: List<Account>): Boolean {
        if (!context.signedIn) return false
        if (items.map { it.id }.distinct().size != items.size) return false
        val known = accounts.associateBy { it.id }
        if (items.any { item -> known[item.id]?.let { it.pageId == item.pageId } != true }) return false
        val selected = items.firstOrNull { it.id == context.accountId } ?: return false
        if (selected.pageId != context.onBehalfOfUser) return false
        revision++
        accounts = items.map { it.withLabelsFrom(known[it.id]).copy(selected = it.id == selected.id) }
        return true
    }
    @Synchronized fun select(id: String): Boolean {
        val selected = accounts.firstOrNull { it.id == id && !it.disabled } ?: return false
        revision++
        if (context.accountId != selected.id || context.onBehalfOfUser != selected.pageId)
            context = context.copy(accountId = selected.id, onBehalfOfUser = selected.pageId, generation = context.generation + 1)
        accounts = accounts.map { it.copy(selected = it.id == id) }
        return true
    }
    @Synchronized fun clear() {
        revision++
        accounts = emptyList()
        context = context.anonymous().copy(generation = context.generation + 1)
    }

    private fun sameAccount(first: Account, second: Account): Boolean =
        first.id == second.id && first.pageId == second.pageId

    private fun Account.withLabelsFrom(known: Account?): Account {
        if (known == null || !sameAccount(this, known)) return this
        return copy(name = name?.takeIf(String::isNotBlank) ?: known.name,
            email = email?.takeIf(String::isNotBlank) ?: known.email,
            photo = photo?.takeIf(String::isNotBlank) ?: known.photo,
            handle = handle?.takeIf(String::isNotBlank) ?: known.handle)
    }

    @Synchronized private fun currentRevision(expected: Long) = revision == expected

    private fun sessionChanged(): ReadResult<RequestContext> =
        ReadResult(error = RequestError(RequestFailure.CANCELLED, "session_changed"))
}
