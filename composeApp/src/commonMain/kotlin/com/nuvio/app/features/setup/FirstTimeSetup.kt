package com.nuvio.app.features.setup

import com.nuvio.app.core.auth.AuthRepository
import com.nuvio.app.core.auth.AuthState
import com.nuvio.app.core.sync.SyncManager
import com.nuvio.app.features.addons.AddonRepository
import com.nuvio.app.features.debrid.DebridProviders
import com.nuvio.app.features.debrid.DebridSettingsRepository
import com.nuvio.app.features.livetv.data.LiveTvPreferences
import com.nuvio.app.features.livetv.sync.LiveTvCloudSync
import com.nuvio.app.features.livetv.sync.LiveTvDriveHttp
import com.nuvio.app.features.profiles.ProfileRepository
import com.nuvio.app.features.servers.ServerRepository
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

internal enum class SetupPhase {
    /** Signed in: looking at what the account brings. */
    CHECKING,

    /** The account has a setup, and the rest of it is on its way. */
    WELCOME_BACK,

    /** Nothing to bring back: "What do you want to set up?" */
    CHOOSING,

    /** Set up already: straight on to the app. */
    DONE,
}

/** The add-ons a new account starts with; they don't mean anyone has set anything up. */
private val STARTER_ADDONS = listOf("v3-cinemeta.strem.io", "opensubtitles-v3.strem.io")

/** The add-ons in [urls] that someone added themselves. */
internal fun addedAddons(urls: List<String>): List<String> =
    urls.filterNot { url -> STARTER_ADDONS.any { url.contains(it, ignoreCase = true) } }

/** Who sees first-time setup: only a device that starts at the sign-in screen, and never someone who is already set up. */
internal object FirstTimeSetup {
    private const val KEY = "first_time_setup"
    private const val PENDING = "pending"
    private const val DONE = "done"

    /** How long an account's setup is waited for before the choices are shown. */
    private const val ACCOUNT_CHECK_MS = 8_000L

    val pending: Boolean get() = LiveTvDriveHttp.getString(KEY) == PENDING

    /** The sign-in screen came up. The first time only, setup comes after it; an update of a phone in use never gets here. */
    fun signInShown() {
        if (LiveTvDriveHttp.getString(KEY) == null) LiveTvDriveHttp.putString(KEY, PENDING)
    }

    fun finished() = LiveTvDriveHttp.putString(KEY, DONE)

    private fun setUpBefore(): Flow<Boolean> {
        DebridSettingsRepository.ensureLoaded()
        ServerRepository.ensureLoaded()
        AddonRepository.initialize()
        return combine(
            LiveTvPreferences.playlists,
            AddonRepository.uiState,
            DebridSettingsRepository.uiState,
            ServerRepository.uiState,
        ) { playlists, addons, debrid, servers ->
            playlists.isNotEmpty() ||
                addedAddons(addons.addons.map { it.manifestUrl }).isNotEmpty() ||
                DebridProviders.all().any { debrid.apiKeyFor(it.id).isNotBlank() } ||
                servers.connections.isNotEmpty()
        }.distinctUntilChanged()
    }

    /** Runs while the setup screen is up. [inUse]: something was opened, so the page stays until they leave it. */
    suspend fun decide(inUse: () -> Boolean, show: (SetupPhase) -> Unit) {
        val setUpBefore = setUpBefore()
        if (setUpBefore.first()) return show(SetupPhase.DONE)
        val account = AuthRepository.state.value as? AuthState.Authenticated
        if (account == null || account.isAnonymous) return show(SetupPhase.CHOOSING)
        show(SetupPhase.CHECKING)
        withTimeoutOrNull(ACCOUNT_CHECK_MS) {
            coroutineScope {
                val found = launch {
                    setUpBefore.first { it }
                    show(SetupPhase.WELCOME_BACK)
                }
                SyncManager.awaitSetupPulled(ProfileRepository.activeProfileId)
                LiveTvCloudSync.awaitChecked(account.userId)
                found.cancel()
            }
        }
        // Too slow or no internet, but it has started coming in: the rest follows inside the app.
        if (setUpBefore.first()) return show(SetupPhase.DONE)
        show(SetupPhase.CHOOSING)
        // A setup that comes in late closes the page by itself, unless they've begun setting up here.
        setUpBefore.first { it }
        if (!inUse()) show(SetupPhase.DONE)
    }
}
