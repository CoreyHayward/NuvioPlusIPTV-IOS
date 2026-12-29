package com.nuvio.app.features.sharing

import kotlinx.serialization.json.*

/**
 * The NuTube and Music settings phones and TVs have in common. The TV app already sends each of them as
 * an entry of its own; the phone reads and writes those same entries, so nothing changes on the TV.
 * Left out: picture and sound quality, which depend on the device and its connection, and how the page
 * looks (columns, clock, tabs, live chat), because phones and TVs keep their own look.
 */
internal object MediaSettingsShare {
    const val MUSIC = "media:music"
    const val NUTUBE = "media:nutube"
    private const val PREFIX = SharingTransfer.PREFIX + "tv_"
    private const val SHARED = PREFIX + "shared/"

    /** Each setting ("owner/key") with the type both apps save it as. */
    val FIELDS: Map<String, String> = linkedMapOf(
        "$MUSIC/autoplay" to "b",
        "$MUSIC/skip_silence" to "b",
        "$MUSIC/playback_speed" to "f",
        "$MUSIC/fade_seconds" to "i",
        "$MUSIC/prefer_addon_sources" to "b",
        "$NUTUBE/autoplay_next" to "b",
        "$NUTUBE/playback_speed" to "f",
        "$NUTUBE/auto_subtitles" to "b",
        "$NUTUBE/hide_shorts" to "b",
        "$NUTUBE/hidden_keywords" to "s",
        "$NUTUBE/hidden_channels" to "s",
        "$NUTUBE/hide_watched" to "b",
        "$NUTUBE/hide_upcoming" to "b",
        "$NUTUBE/content_region" to "str",
        "$NUTUBE/pinned_playlists" to "s",
        "$NUTUBE/continue_watching_home" to "b",
        "$NUTUBE/dearrow_titles" to "b",
        "$NUTUBE/dearrow_thumbnails" to "b",
        "$NUTUBE/sponsorblock_enabled" to "b",
        "$NUTUBE/sponsorblock_categories" to "s",
        "$NUTUBE/sponsorblock_notice" to "b",
        "$NUTUBE/sponsorblock_ask" to "b",
    )

    /** Lists people add to: the first time, both sides' entries are kept. */
    private val LISTS = setOf("$NUTUBE/hidden_keywords", "$NUTUBE/hidden_channels", "$NUTUBE/pinned_playlists")

    fun wire(field: String, profile: Int): String = "${PREFIX}p$profile/$field"

    /** Where a TV keeps the setting when it's set to apply to all profiles. */
    fun sharedWire(field: String): String = SHARED + field

    fun isWire(key: String): Boolean = key.startsWith(PREFIX) && key.substringAfter('/') in FIELDS

    /** The setting inside a saved entry, or null when it was never chosen or can't be used. */
    fun value(field: String, saved: String?): JsonElement? = runCatching {
        val value = Json.parseToJsonElement(saved ?: return null).jsonObject["value"] as? JsonObject ?: return null
        value.takeIf { SharingSnapshot.valid(it) && it.getValue("t").jsonPrimitive.content == FIELDS[field] && inRange(field, it) }
    }.getOrNull()

    /** A TV refuses a whole sync over a speed it can't play. */
    private fun inRange(field: String, value: JsonObject): Boolean = !field.endsWith("/playback_speed") ||
        value.getValue("v").jsonPrimitive.float in (if (field.startsWith(MUSIC)) 0.5f..2f else 0.25f..2f)

    /** The saved entry with [value] in it, written exactly as a TV writes it so neither sees a change that isn't one. */
    fun entry(value: JsonElement, forAll: Boolean): String = buildJsonObject {
        put("version", 1)
        put("scope", if (forAll) SharingScope.ALL_PROFILES.name else SharingScope.THIS_PROFILE.name)
        put("value", value)
    }.toString()

    sealed interface Step {
        data object Leave : Step
        data class Take(val value: JsonElement) : Step
        data class Give(val value: JsonElement) : Step
        /** Both had their own: keep this one here and in the shared setup. */
        data class Both(val value: JsonElement) : Step
    }

    /** [own]: this phone's choice. [shared]: the setup's. [agreed]: what the two last were, when they were the same. */
    fun settle(field: String, own: JsonElement?, shared: JsonElement?, agreed: JsonElement?): Step = when {
        own == shared -> Step.Leave
        shared == null -> if (inRange(field, own as JsonObject)) Step.Give(own) else Step.Leave
        own == null || agreed == own -> Step.Take(shared)
        agreed == shared -> if (inRange(field, own as JsonObject)) Step.Give(own) else Step.Leave
        else -> both(field, shared, own).let { if (it == shared) Step.Take(shared) else Step.Both(it) }
    }

    /** [main]'s choice; for lists people add to, with the other side's entries added. */
    private fun both(field: String, main: JsonElement, other: JsonElement): JsonElement {
        if (field !in LISTS) return main
        fun items(e: JsonElement) = e.jsonObject.getValue("v").jsonArray.map { it.jsonPrimitive.content }
        // "id|name": the same channel can be saved with a changed name.
        val have = items(main).mapTo(HashSet()) { it.substringBefore('|') }
        val all = items(main) + items(other).filter { have.add(it.substringBefore('|')) }
        return SharingValue.encode(all.toSet())
    }

    /**
     * For settings the two sides never compared before ([base] doesn't have them): the saved setup's
     * choice wins over this phone's instead of being replaced by it, and lists keep both sides' entries.
     * [out] is the combined setup so far.
     */
    fun mergeFirstTime(out: MutableMap<String, JsonElement>, base: JsonObject?, local: JsonObject, remote: JsonObject) {
        for ((key, here) in local) {
            if (!isWire(key) || base?.containsKey(key) == true) continue
            val field = key.substringAfter('/')
            // The TVs use one choice for all profiles: adding one for a single profile would undo that.
            val target = sharedWire(field).takeIf { key !in remote && it in remote } ?: key
            if (target != key) out.remove(key)
            val mine = value(field, text(here))
            val current = out[target].takeIf { target != key } ?: remote[target]
            val theirs = value(field, text(current))
            out[target] = when {
                current == null -> here
                mine == null -> current
                else -> stored(entry(if (theirs == null) mine else both(field, theirs, mine), target.startsWith(SHARED)))
            }
        }
    }

    private fun text(entry: JsonElement?): String? = ((entry as? JsonObject)?.get("v") as? JsonPrimitive)?.content

    private fun stored(text: String): JsonElement = JsonObject(mapOf("t" to JsonPrimitive("str"), "v" to JsonPrimitive(text)))
}
