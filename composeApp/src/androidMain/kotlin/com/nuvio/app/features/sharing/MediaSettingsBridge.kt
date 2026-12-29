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
                SharingPolicy.state,
            ) { profiles, _, _, _ -> profiles }.conflate().collect { profiles ->
                runCatching { settle(app, profiles) }
                    .onFailure { com.nuvio.app.features.livetv.model.LiveTvLoadReport.add("NuTube and Music settings: couldn't share (${it::class.simpleName})") }
                delay(300)
            }
        }
    }

    private val OWNERS = listOf(MediaSettingsShare.MUSIC, MediaSettingsShare.NUTUBE)

    /** The same files the NuTube and Music pages use. */
    fun store(context: Context, owner: String, profile: Int): SharedPreferences = context.getSharedPreferences(
        if (owner == MediaSettingsShare.MUSIC) "nuvio_music_settings_p$profile" else "youtube_settings_$profile", Context.MODE_PRIVATE)

    private fun settle(context: Context, everyone: List<Int>) {
        val profiles = everyone.filter { it in 1..MAX_PROFILES }.sorted()
        if (profiles.isEmpty()) return
        val noteStore = context.getSharedPreferences("media_settings_agreed", Context.MODE_PRIVATE)
        val saved = profiles.flatMap { p -> OWNERS.map { it to p } }.associateWith { (owner, p) -> store(context, owner, p).all }
        val setup = LiveTvPreferences.rawData.value.mapNotNull { (key, value) ->
            (value as? PrefValue.Str)?.takeIf { MediaSettingsShare.isWire(key) }?.let { key to it.value }
        }.toMap()
        val rules = SharingPolicy.current
        val plan = MediaSettingsShare.plan(profiles, rules, setup, noteStore.all.mapNotNull { (k, v) -> (v as? String)?.let { k to it } }.toMap()) { field, profile ->
            saved.getValue(field.substringBefore('/') to profile)[field.substringAfter('/')]?.let { runCatching { SharingValue.encode(it) }.getOrNull() }
        }
        // Refused when someone changes a choice at this moment: that change starts the next run.
        if (plan.rules.encode() != rules.encode()) SharingPolicy.saveNow(plan.rules, rules.revision)
        for ((where, values) in plan.own.entries.groupBy { it.key.first.substringBefore('/') to it.key.second }) {
            val edit = store(context, where.first, where.second).edit()
            for ((which, value) in values) SharingPlatform.put(edit, which.first.substringAfter('/'), value)
            edit.apply()
        }
        if (plan.setup.isNotEmpty()) LiveTvPreferences.editImported { p ->
            for ((key, value) in plan.setup) if (value == null) p.remove(key) else p[key] = PrefValue.Str(value)
        }
        if (plan.notes.isNotEmpty()) noteStore.edit().also { edit ->
            for ((key, value) in plan.notes) if (value == null) edit.remove(key) else edit.putString(key, value)
        }.apply()
        if (plan.own.keys.any { it.first == "${MediaSettingsShare.NUTUBE}/continue_watching_home" }) MediaPages.homeRowChanged?.invoke()
    }
}
