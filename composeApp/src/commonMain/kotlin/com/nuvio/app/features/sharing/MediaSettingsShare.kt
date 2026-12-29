package com.nuvio.app.features.sharing

import kotlinx.serialization.json.*

/**
 * NuTube's and Music's own settings, shared between devices. The TV app sends each of them as an entry of
 * its own; for the settings phones and TVs have in common the phone reads and writes those same entries.
 * Picture and sound quality (they depend on the device and its connection) and how the page looks go to
 * other phones only: phones and TVs keep their own.
 *
 * Who each setting is for, and whether it leaves this device, is [SharingRules], like every other setting.
 */
internal object MediaSettingsShare {
    const val MUSIC = "media:music"
    const val NUTUBE = "media:nutube"
    private const val TV = SharingTransfer.PREFIX + "tv_"
    private const val PHONE = SharingTransfer.PREFIX + "phone_"

    /** Settings that stay between phones. */
    private val PHONES_ONLY = setOf(
        "$MUSIC/audio_quality", "$MUSIC/download_quality", "$MUSIC/equalizer_preset",
        "$NUTUBE/preferred_height", "$NUTUBE/codec_preference", "$NUTUBE/compatibility_mode", "$NUTUBE/volume_offset_db",
        "$NUTUBE/video_previews", "$NUTUBE/poster_columns", "$NUTUBE/show_clock", "$NUTUBE/hidden_tabs", "$NUTUBE/tab_order",
        "$NUTUBE/remember_last_tab", "$NUTUBE/chat_position", "$NUTUBE/chat_size", "$NUTUBE/chat_text_color",
        "$NUTUBE/chat_name_color", "$NUTUBE/chat_background_opacity",
    )

    /** Each setting ("owner/key") with the type both apps save it as. */
    val FIELDS: Map<String, String> by lazy {
        SharingCatalog.fields.filter { it.isMedia }.associate { it.id to checkNotNull(it.valueType) }
    }

    /** Lists people add to: the first time, both sides' entries are kept. */
    private val LISTS = setOf("$NUTUBE/hidden_keywords", "$NUTUBE/hidden_channels", "$NUTUBE/pinned_playlists")

    private fun prefix(field: String) = if (field in PHONES_ONLY) PHONE else TV

    fun wire(field: String, profile: Int): String = "${prefix(field)}p$profile/$field"

    /** Where the setting is kept when it's set to apply to all profiles. */
    fun sharedWire(field: String): String = "${prefix(field)}shared/$field"

    private fun isSharedWire(key: String) = key.startsWith(TV + "shared/") || key.startsWith(PHONE + "shared/")

    fun isWire(key: String): Boolean = (key.startsWith(TV) || key.startsWith(PHONE)) &&
        key.substringAfter('/').let { it in FIELDS && key.startsWith(prefix(it)) }

    /** The setting inside a saved entry, or null when it was never chosen or can't be used. */
    fun value(field: String, saved: String?): JsonElement? = runCatching {
        val value = Json.parseToJsonElement(saved ?: return null).jsonObject["value"] as? JsonObject ?: return null
        value.takeIf { SharingSnapshot.valid(it) && it.getValue("t").jsonPrimitive.content == FIELDS[field] && inRange(field, it) }
    }.getOrNull()

    /** A TV refuses a whole sync over a speed it can't play. */
    private fun inRange(field: String, value: JsonObject): Boolean = !field.endsWith("/playback_speed") ||
        value.getValue("v").jsonPrimitive.float in (if (field.startsWith(MUSIC)) 0.5f..2f else 0.25f..2f)

    /** The saved entry with [value] in it, written exactly as a TV writes it so neither sees a change that isn't one. */
    fun entry(value: JsonElement?, forAll: Boolean): String = buildJsonObject {
        put("version", 1)
        put("scope", if (forAll) SharingScope.ALL_PROFILES.name else SharingScope.THIS_PROFILE.name)
        put("value", value ?: JsonNull)
    }.toString()

    private fun scopeOf(saved: String?): SharingScope? = runCatching {
        SharingScope.valueOf(Json.parseToJsonElement(saved ?: return null).jsonObject.getValue("scope").jsonPrimitive.content)
    }.getOrNull()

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

    /** What has to change here ([own]: setting and profile), in the setup, in [notes] and in the sharing choices. */
    class Plan(
        val own: Map<Pair<String, Int>, JsonElement>,
        val setup: Map<String, String?>,
        val notes: Map<String, String?>,
        val rules: SharingRules,
    )

    /**
     * Brings every profile's settings in line with the setup, following the choices in [rules].
     * [notes] is what this phone remembers between runs: for each profile and setting the value and the
     * "for this profile / for all profiles" choice last agreed with the setup (so it's clear which side changed
     * since), whether it was kept on this device, and for those kept here the one value all profiles use.
     */
    fun plan(
        profiles: List<Int>,
        rules: SharingRules,
        setup: Map<String, String>,
        notes: Map<String, String>,
        own: (field: String, profile: Int) -> JsonElement?,
    ): Plan {
        val changed = LinkedHashMap<Pair<String, Int>, JsonElement>()
        val view = setup.toMutableMap()
        val kept = notes.toMutableMap()
        var next = rules
        for (id in FIELDS.keys) {
            val field = SharingCatalog.byId.getValue(id)
            val scopes = LinkedHashMap<Int, SharingScope>()
            for (profile in profiles) {
                val before = own(id, profile)
                var value = before
                val note = "$profile/$id"
                var scope = rules.scope(field, profile)
                if (!rules.canSync(field, profile)) {
                    kept["$note#off"] = "1"
                    kept.remove("$note#scope")
                    if (scope == SharingScope.ALL_PROFILES) {
                        when (val step = settle(id, value, parse(kept["all/$id"]), parse(kept[note]))) {
                            Step.Leave -> Unit
                            is Step.Take -> value = step.value
                            is Step.Give -> kept["all/$id"] = step.value.toString()
                            is Step.Both -> { value = step.value; kept["all/$id"] = step.value.toString() }
                        }
                        value?.let { kept[note] = it.toString() }
                    }
                } else {
                    val forAll = sharedWire(id)
                    val forOne = wire(id, profile)
                    val there = when {
                        forOne in view && scopeOf(view[forOne]) != SharingScope.ALL_PROFILES -> SharingScope.THIS_PROFILE
                        forAll in view -> SharingScope.ALL_PROFILES
                        else -> null
                    }
                    val wasOff = kept.remove("$note#off") != null
                    // Sharing it was switched on here: this phone's value is the one to share.
                    val turnedOnHere = wasOff && rules.switches[if (scope == SharingScope.ALL_PROFILES) id else "$id@$profile"]?.startsWith("L1") == true
                    var agreed = parse(kept[note])
                    var mine = turnedOnHere
                    if (wasOff && !turnedOnHere) agreed = value
                    if (there != null && there != scope) {
                        val last = kept["$note#scope"]?.let { runCatching { SharingScope.valueOf(it) }.getOrNull() }
                        if (turnedOnHere || last == there || (last == null && !wasOff && rules.isExplicit(field, profile))) {
                            // Changed on this phone. The main profile's value becomes everyone's; another one joins it.
                            if (scope == SharingScope.ALL_PROFILES) view.remove(forOne)
                            mine = scope == SharingScope.THIS_PROFILE || profile == 1 || forAll !in view
                        } else {
                            scope = there
                            mine = false
                        }
                        agreed = value
                    }
                    val target = if (scope == SharingScope.ALL_PROFILES) forAll else forOne
                    if (mine && (value == null || inRange(id, value as JsonObject))) {
                        if (value != null || target in view || there != null) view[target] = entry(value, scope == SharingScope.ALL_PROFILES)
                    } else when (val step = settle(id, value, value(id, view[target]), agreed)) {
                        Step.Leave -> Unit
                        is Step.Take -> value = step.value
                        is Step.Give -> view[target] = entry(step.value, scope == SharingScope.ALL_PROFILES)
                        is Step.Both -> { value = step.value; view[target] = entry(step.value, scope == SharingScope.ALL_PROFILES) }
                    }
                    if (value != null && value == value(id, view[target])) kept[note] = value.toString()
                    if (target in view) kept["$note#scope"] = scope.name else kept.remove("$note#scope")
                }
                scopes[profile] = scope
                if (value != null && value != before) changed[id to profile] = value
            }
            // Choices made on another device. Joining makes the setting everyone's, so profiles with their own keep it by name.
            for ((profile, scope) in scopes) if (scope == SharingScope.ALL_PROFILES && rules.scope(field, profile) != scope) {
                next = next.join(field, profile).let { it.copy(sync = it.sync + (id to (it.sync[id] ?: true))) }
            }
            for ((profile, scope) in scopes) if (scope == SharingScope.THIS_PROFILE && next.scope(field, profile) != scope) {
                next = next.withScope(field, profile, scope).manage(field, profile)
            }
        }
        fun changes(from: Map<String, String>, to: Map<String, String>) =
            (from.keys + to.keys).filter { from[it] != to[it] }.associateWith { to[it] }
        return Plan(changed, changes(setup, view), changes(notes, kept), next)
    }

    private fun parse(text: String?): JsonElement? = text?.let { runCatching { Json.parseToJsonElement(it) }.getOrNull() }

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
            // Shared before, and just now set to be for this profile only.
            if (base?.containsKey(sharedWire(field)) == true) continue
            // The TVs use one choice for all profiles: adding one for a single profile would undo that.
            val target = sharedWire(field).takeIf { key !in remote && it in remote } ?: key
            if (target != key) out.remove(key)
            val mine = value(field, text(here))
            val current = out[target].takeIf { target != key } ?: remote[target]
            val theirs = value(field, text(current))
            out[target] = when {
                current == null -> here
                mine == null -> current
                else -> stored(entry(if (theirs == null) mine else both(field, theirs, mine), isSharedWire(target)))
            }
        }
    }

    private fun text(entry: JsonElement?): String? = ((entry as? JsonObject)?.get("v") as? JsonPrimitive)?.content

    private fun stored(text: String): JsonElement = JsonObject(mapOf("t" to JsonPrimitive("str"), "v" to JsonPrimitive(text)))
}
