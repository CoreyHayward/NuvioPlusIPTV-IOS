package com.nuvio.app.features.usenet

import co.touchlab.kermit.Logger
import com.nuvio.app.core.build.AppFeaturePolicy
import com.nuvio.app.features.livetv.data.LiveTvPreferences
import com.nuvio.app.features.livetv.data.PrefValue
import com.nuvio.app.features.profiles.MAX_PROFILES
import com.nuvio.app.features.profiles.ProfileRepository
import com.nuvio.app.isIos
import kotlinx.atomicfu.locks.SynchronizedObject
import kotlinx.atomicfu.locks.synchronized
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

data class UsenetUiState(
    val profileId: Int = 0,
    val sources: UsenetSourceConfiguration = UsenetSourceConfiguration(),
    val engine: UsenetConfiguration = UsenetConfiguration(),
    val loaded: Boolean = false,
    /** The stored sources could not be read, for example after the device keystore was reset. */
    val error: Boolean = false,
)

/**
 * The active profile's Usenet sources and the device's engine settings. Sources hold provider
 * passwords and indexer keys: they are kept encrypted on the device, and on Android they also go
 * along with the Live TV setup (see [UsenetSharing]), so the TVs and phones of one account share
 * them. The engine settings stay on each device.
 */
object UsenetRepository {
    private val log = Logger.withTag("UsenetRepository")
    private val _uiState = MutableStateFlow(UsenetUiState())
    val uiState: StateFlow<UsenetUiState> = _uiState.asStateFlow()

    /** Whether this build and platform can play Usenet at all. */
    val isSupported: Boolean
        get() = AppFeaturePolicy.usenetEnabled && UsenetPlatform.isSupported

    private var hasLoaded = false
    private var watching = false
    private val lock = SynchronizedObject()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    /** The iPhone keeps them in its Keychain only: its Live TV setup is not saved encrypted. */
    private val shares: Boolean get() = !isIos

    fun ensureLoaded() {
        if (hasLoaded || !isSupported) return
        load()
    }

    fun onProfileChanged() {
        if (!isSupported) return
        load()
    }

    /** After an account reset: every profile's sources and the search state are gone. */
    fun clearLocalState() {
        hasLoaded = false
        synchronized(lock) {
            if (isSupported) {
                runCatching { UsenetPlatform.clearAll() }
                (1..MAX_PROFILES).forEach(::forgetShared)
            }
            _uiState.value = UsenetUiState()
        }
    }

    /** A deleted profile's sources and credentials are removed from this device. */
    fun removeProfile(profileId: Int) {
        if (!isSupported) return
        synchronized(lock) {
            runCatching { UsenetPlatform.removeProfile(profileId) }
            forgetShared(profileId)
        }
        if (_uiState.value.profileId == profileId) load()
    }

    fun onAppForegrounded() {
        if (isSupported) UsenetPlatform.onAppForegrounded()
    }

    fun onAppBackgrounded() {
        if (isSupported) UsenetPlatform.onAppBackgrounded()
    }

    /** The active profile's sources, loaded if needed; empty where Usenet is unsupported. */
    fun sources(): UsenetSourceConfiguration {
        ensureLoaded()
        val state = _uiState.value
        return if (state.profileId == ProfileRepository.activeProfileId) state.sources else UsenetSourceConfiguration()
    }

    fun engineSettings(): UsenetConfiguration {
        ensureLoaded()
        return _uiState.value.engine
    }

    /**
     * Applies [change] to the active profile's sources and stores the result. Failure carries the
     * validation message, which names no credential.
     */
    fun updateSources(change: (UsenetSourceConfiguration) -> UsenetSourceConfiguration): Result<UsenetSourceConfiguration> {
        ensureLoaded()
        synchronized(lock) {
            // Something another device just changed first, so this edit is made on top of it.
            refresh()
            val current = _uiState.value
            if (!current.loaded || current.profileId != ProfileRepository.activeProfileId) {
                return Result.failure(IllegalStateException("Usenet sources are not loaded"))
            }
            return runCatching {
                val updated = change(current.sources).normalized()
                UsenetPlatform.saveSources(current.profileId, updated)
                _uiState.value = current.copy(sources = updated, error = false)
                settle(current.profileId)
                updated
            }
        }
    }

    fun updateEngineSettings(change: (UsenetConfiguration) -> UsenetConfiguration) {
        ensureLoaded()
        val updated = change(_uiState.value.engine).sanitized()
        runCatching { UsenetPlatform.saveEngineSettings(updated) }
            .onSuccess { _uiState.value = _uiState.value.copy(engine = updated) }
            .onFailure { log.w { "Could not save Usenet engine settings: ${it::class.simpleName}" } }
    }

    private fun load() {
        hasLoaded = true
        val profileId = ProfileRepository.activeProfileId
        val engine = runCatching { UsenetPlatform.loadEngineSettings() }.getOrDefault(UsenetConfiguration())
        synchronized(lock) {
            _uiState.value = settle(profileId).fold(
                onSuccess = { UsenetUiState(profileId, it, engine, loaded = true) },
                onFailure = {
                    // Never overwrite stored credentials that could not be read.
                    log.w { "Could not read Usenet sources: ${it::class.simpleName}" }
                    UsenetUiState(profileId, engine = engine, error = true)
                },
            )
        }
        watchShared()
    }

    /** Picks up what sync or a restored backup brought in while the app is open. */
    private fun watchShared() {
        if (watching || !shares) return
        watching = true
        scope.launch {
            LiveTvPreferences.rawData
                .map { it[UsenetSharing.key(_uiState.value.profileId)] }
                .distinctUntilChanged()
                .collect { if (hasLoaded) synchronized(lock) { refresh() } }
        }
    }

    /** The open profile's sources again, when they changed. Call with [lock] held. */
    private fun refresh() {
        val current = _uiState.value
        if (!current.loaded && !current.error) return
        settle(current.profileId).onSuccess {
            if (current.error || it != current.sources) _uiState.value = current.copy(sources = it, loaded = true, error = false)
        }
    }

    /** The profile's sources, after bringing them and the shared entry in line. Call with [lock] held. */
    private fun settle(profileId: Int): Result<UsenetSourceConfiguration> {
        val own = runCatching { UsenetPlatform.loadSources(profileId) }
        if (!shares || profileId !in 1..MAX_PROFILES) return own
        return runCatching {
            val entry = LiveTvPreferences.rawData.value[UsenetSharing.key(profileId)]
            // Saved here but unreadable now: the copy sync brings back repairs it.
            if (entry is PrefValue.UnavailableBackupSecret) return own
            val shared = (entry as? PrefValue.Str)?.value
            val agreed = (LiveTvPreferences.rawDevice.value[UsenetSharing.agreedKey(profileId)] as? PrefValue.Str)?.value
            when (val step = UsenetSharing.settle(own.getOrNull(), shared, agreed?.let { it == shared?.let(UsenetText::sha256Hex) })) {
                UsenetSharing.Step.Leave -> return own
                UsenetSharing.Step.Agree -> {
                    if (shared != null) rememberAgreed(profileId, shared)
                    own.getOrThrow()
                }
                is UsenetSharing.Step.Take -> {
                    UsenetPlatform.saveSources(profileId, step.sources)
                    if (shared != null) rememberAgreed(profileId, shared)
                    step.sources
                }
                is UsenetSharing.Step.Give -> {
                    if (own.getOrNull() != step.sources) UsenetPlatform.saveSources(profileId, step.sources)
                    LiveTvPreferences.editImported { it[UsenetSharing.key(profileId)] = PrefValue.Str(step.shared) }
                    rememberAgreed(profileId, step.shared)
                    step.sources
                }
            }
        }.recoverCatching {
            log.w { "Could not share Usenet sources: ${it::class.simpleName}" }
            own.getOrThrow()
        }
    }

    private fun rememberAgreed(profileId: Int, shared: String) {
        LiveTvPreferences.editDevice { it[UsenetSharing.agreedKey(profileId)] = PrefValue.Str(UsenetText.sha256Hex(shared)) }
    }

    /** Only here: a missing entry never removes the copy the account or another device has. */
    private fun forgetShared(profileId: Int) {
        if (!shares) return
        runCatching {
            LiveTvPreferences.editImported { it.remove(UsenetSharing.key(profileId)) }
            LiveTvPreferences.editDevice { it.remove(UsenetSharing.agreedKey(profileId)) }
        }
    }
}
