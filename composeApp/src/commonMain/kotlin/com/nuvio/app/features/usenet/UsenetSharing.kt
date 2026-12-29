package com.nuvio.app.features.usenet

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject

/**
 * How a profile's Usenet setup travels with the Live TV setup, in the TV app's format: one entry per
 * profile, holding its providers, indexers and result choices. The TV app reads and writes the same
 * entry, so what this app doesn't know in it (a TV-only choice) is kept as it is.
 */
internal object UsenetSharing {
    private const val PREFIX = "usenet_sources_v1_p"
    private val LISTS = listOf("providers", "indexers")
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    fun key(profileId: Int): String = PREFIX + profileId

    /** On this device only: the shared entry this profile's setup was last the same as. */
    fun agreedKey(profileId: Int): String = "usenet_agreed_p$profileId"

    sealed interface Step {
        /** Nothing to do, or the shared entry can't be read: both sides stay as they are. */
        data object Leave : Step
        /** Both are the same already. */
        data object Agree : Step
        /** The shared setup is newer: use it here. */
        data class Take(val sources: UsenetSourceConfiguration) : Step
        /** This device's setup is newer, or the two were combined: use it here and share it. */
        data class Give(val sources: UsenetSourceConfiguration, val shared: String) : Step
    }

    /**
     * What to do with this device's [own] setup (null when it can't be read) and the [shared] entry.
     * [agreed] says the shared entry hasn't changed since the two were last the same; null when they
     * never were, and then nobody's logins are dropped: they are combined.
     */
    fun settle(own: UsenetSourceConfiguration?, shared: String?, agreed: Boolean?): Step {
        if (shared == null) {
            return if (own == null || own == UsenetSourceConfiguration()) Step.Leave else give(own, null)
        }
        val theirs = decode(shared) ?: return Step.Leave
        return when {
            own == theirs -> Step.Agree
            own == null -> Step.Take(theirs)
            agreed == true -> give(own, shared)
            agreed == false || !own.hasSources() -> Step.Take(theirs)
            else -> {
                val both = combine(shared, encode(own, null))
                decode(both)?.let { Step.Give(it, both) } ?: Step.Leave
            }
        }
    }

    /** A setup the TV app would refuse must never be shared: its whole sync would stop on it. */
    private fun give(own: UsenetSourceConfiguration, shared: String?): Step =
        if (runCatching { own.validate() }.isSuccess) Step.Give(own, encode(own, shared)) else Step.Leave

    /**
     * Two setups that never met: [main]'s choices, and the logins of both. Falls back to [main] when
     * the two together are more than the app allows. A side without any login gives way to the other.
     */
    fun combine(main: String, other: String): String {
        val first = parse(main) ?: return main
        val second = parse(other) ?: return main
        if (!hasLogins(second)) return main
        if (!hasLogins(first)) return other
        val merged = first.toMutableMap()
        for (list in LISTS) {
            val have = first.items(list)
            val ids = have.mapTo(HashSet()) { it.text("id") }
            val accounts = have.mapTo(HashSet()) { account(list, it) }
            merged[list] = JsonArray(have + second.items(list).filter { it.text("id") !in ids && accounts.add(account(list, it)) })
        }
        val both = JsonObject(merged).toString()
        return if (both != first.toString() && decode(both) != null) both else main
    }

    private fun account(list: String, item: JsonObject): String =
        if (list == "providers") item.text("host").trim().lowercase() + "\n" + item.text("username")
        else item.text("apiUrl").trim().trimEnd('/').lowercase() + "\n" + item.text("apiKey")

    private fun hasLogins(setup: JsonObject): Boolean = LISTS.any { setup.items(it).isNotEmpty() }

    private fun UsenetSourceConfiguration.hasSources(): Boolean = providers.isNotEmpty() || indexers.isNotEmpty()

    private fun decode(raw: String): UsenetSourceConfiguration? = runCatching {
        json.decodeFromString(UsenetSourceConfiguration.serializer(), raw).also { it.validate() }
    }.getOrNull()

    /** [sources] in the shared format, on top of [shared] so that what only the TV knows stays. */
    private fun encode(sources: UsenetSourceConfiguration, shared: String?): String {
        val new = json.encodeToJsonElement(UsenetSourceConfiguration.serializer(), sources).jsonObject
        val old = shared?.let(::parse) ?: return new.toString()
        val out = (old + new).toMutableMap()
        for (list in LISTS) {
            val before = old.items(list).associateBy { it.text("id") }
            out[list] = JsonArray(new.items(list).map { item -> before[item.text("id")]?.let { JsonObject(it + item) } ?: item })
        }
        return JsonObject(out).toString()
    }

    private fun parse(raw: String): JsonObject? = runCatching { json.parseToJsonElement(raw) as? JsonObject }.getOrNull()

    private fun JsonObject.items(name: String): List<JsonObject> = (this[name] as? JsonArray)?.filterIsInstance<JsonObject>().orEmpty()

    private fun JsonObject.text(name: String): String = (this[name] as? JsonPrimitive)?.content.orEmpty()
}
