package com.nuvio.app.features.sharing

import android.content.Context
import android.content.SharedPreferences
import com.nuvio.app.features.livetv.data.LiveTvPreferences
import com.nuvio.app.features.livetv.data.PrefValue
import com.nuvio.app.features.livetv.ui.MediaPages
import com.nuvio.app.features.profiles.MAX_PROFILES
import com.nuvio.app.features.profiles.ProfileRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.jsonObject

/** Keeps NuTube's and Music's own settings and the entries the TVs use for them ([MediaSettingsShare]) in line. */
internal object MediaSettingsBridge {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val changed = MutableStateFlow(0)
    // Android only keeps weak references to these.
    private val listeners = ArrayList<SharedPreferences.OnSharedPreferenceChangeListener>()
    private var started = false

    fun start(context: Context) {
        if (started) return
        started = true
        val app = context.applicationContext
        scope.launch {
            // Nothing on the first screens needs it.
            delay(5_000)
            if (!MediaPages.available) return@launch
            for (profile in 1..MAX_PROFILES) for (owner in OWNERS) {
                val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
                    if (key == null || "$owner/$key" in MediaSettingsShare.FIELDS) changed.value++
                }
                store(app, owner, profile).registerOnSharedPreferenceChangeListener(listener)
                listeners += listener
            }
            combine(
                ProfileRepository.state.map { s -> s.profiles.map { it.profileIndex } }.distinctUntilChanged(),
                LiveTvPreferences.rawData.map { data -> data.filterKeys(MediaSettingsShare::isWire) }.distinctUntilChanged(),
                changed,
            ) { profiles, _, _ -> profiles }.conflate().collect { profiles ->
                runCatching { settle(app, profiles) }
                    .onFailure { com.nuvio.app.features.livetv.model.LiveTvLoadReport.add("NuTube and Music settings: couldn't share (${it::class.simpleName})") }
                delay(300)
            }
        }
    }

    private val OWNERS = listOf(MediaSettingsShare.MUSIC, MediaSettingsShare.NUTUBE)

    /** The same files the NuTube and Music pages use. */
    private fun store(context: Context, owner: String, profile: Int): SharedPreferences = context.getSharedPreferences(
        if (owner == MediaSettingsShare.MUSIC) "nuvio_music_settings_p$profile" else "youtube_settings_$profile", Context.MODE_PRIVATE)

    private fun settle(context: Context, profiles: List<Int>) {
        val agreedStore = context.getSharedPreferences("media_settings_agreed", Context.MODE_PRIVATE)
        var homeRow = false
        for (profile in profiles) if (profile in 1..MAX_PROFILES) for ((owner, fields) in MediaSettingsShare.FIELDS.entries.groupBy { it.key.substringBefore('/') }) {
            val store = store(context, owner, profile)
            val saved = store.all
            val shared = LiveTvPreferences.rawData.value
            val here = store.edit()
            val agreed = agreedStore.edit()
            val give = LinkedHashMap<String, String>()
            var writes = false
            for ((field, _) in fields) {
                val key = field.substringAfter('/')
                val forAll = MediaSettingsShare.sharedWire(field)
                val wire = if (forAll in shared) forAll else MediaSettingsShare.wire(field, profile)
                val own = saved[key]?.let { runCatching { SharingValue.encode(it) }.getOrNull() }
                val theirs = MediaSettingsShare.value(field, (shared[wire] as? PrefValue.Str)?.value)
                val before = agreedStore.getString("$profile/$field", null)?.let { runCatching { Json.parseToJsonElement(it) }.getOrNull() }
                val now: JsonElement = when (val step = MediaSettingsShare.settle(field, own, theirs, before)) {
                    MediaSettingsShare.Step.Leave -> own?.takeIf { it == theirs } ?: continue
                    is MediaSettingsShare.Step.Take -> step.value.also { put(here, key, it); writes = true }
                    is MediaSettingsShare.Step.Give -> step.value.also { give[wire] = MediaSettingsShare.entry(it, wire == forAll) }
                    is MediaSettingsShare.Step.Both -> step.value.also {
                        put(here, key, it); writes = true
                        give[wire] = MediaSettingsShare.entry(it, wire == forAll)
                    }
                }
                if (now != before) agreed.putString("$profile/$field", now.toString())
                if (key == "continue_watching_home" && now != own) homeRow = true
            }
            if (writes) here.apply()
            if (give.isNotEmpty()) LiveTvPreferences.editImported { p -> give.forEach { (k, v) -> p[k] = PrefValue.Str(v) } }
            agreed.apply()
        }
        if (homeRow) MediaPages.homeRowChanged?.invoke()
    }

    private fun put(edit: SharedPreferences.Editor, key: String, value: JsonElement) = SharingPlatform.put(edit, key, value.jsonObject)
}
