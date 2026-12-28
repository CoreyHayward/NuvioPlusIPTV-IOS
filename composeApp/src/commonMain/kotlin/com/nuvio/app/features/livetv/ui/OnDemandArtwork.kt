package com.nuvio.app.features.livetv.ui

import androidx.compose.runtime.*
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.findRootCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import com.nuvio.app.core.poster.CustomPosterScreen
import com.nuvio.app.core.poster.CustomPosterUrlRepository
import com.nuvio.app.core.ui.LocalScreenActive
import com.nuvio.app.features.addons.AddonRepository
import com.nuvio.app.features.livetv.data.AddonPosters
import com.nuvio.app.features.livetv.data.LiveTvPreferences
import com.nuvio.app.features.livetv.data.TitleMatchFixes
import com.nuvio.app.features.livetv.ondemand.*
import com.nuvio.app.features.livetv.parental.ParentalControls
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private class OnDemandArtworkOwner { var present = true }

/** Your add-ons' posters and the provider's own enter this owner. Existing TMDB matching stays unchanged. */
@Composable
internal fun rememberOnDemandArtwork(item: VodItem, visible: Boolean = true): VodMatch? {
    val profile by LiveTvPreferences.activeProfile.collectAsStateWithLifecycle()
    val version by OnDemandRepository.version.collectAsStateWithLifecycle()
    val settings by LiveTvPreferences.settings.collectAsStateWithLifecycle()
    val user by LiveTvPreferences.userState.collectAsStateWithLifecycle()
    val providers by LiveTvPreferences.playlists.collectAsStateWithLifecycle()
    val addons by AddonRepository.uiState.collectAsStateWithLifecycle()
    val unlocked by ParentalControls.unlocked.collectAsStateWithLifecycle()
    val fixes by TitleMatchFixes.fixes.collectAsStateWithLifecycle()
    val request = remember(item, profile, version, addons.addons, providers, settings.onDemandArtworkSource,
        settings.onDemandEnabled, settings.parentalPin, settings.lockAdultContent, user.vodHiddenCategories,
        user.hiddenPlaylists, user.lockedGroups, unlocked) {
        OnDemandArtworkRepository.capture(item, profile, version, addons.addons)
    } ?: return null
    val pick = fixes[TitleMatchFixes.vodKey(item.uid)]
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val active = LocalScreenActive.current && visible
    return key(request.key, pick) {
        val owner = remember { OnDemandArtworkOwner() }
        DisposableEffect(owner) { onDispose { owner.present = false } }
        val currentActive by rememberUpdatedState(active)
        fun current() = owner.present && currentActive && lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED) &&
            OnDemandArtworkRepository.current(request)
        val value by produceState<VodMatch?>(null, lifecycle, active) {
            value = null
            if (!active) return@produceState
            lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
                if (!current()) return@repeatOnLifecycle
                try {
                    val result = OnDemandArtworkRepository.resolve(request, ::current)
                    if (current()) value = result
                } catch (cancelled: CancellationException) { throw cancelled }
                catch (_: Exception) { if (current()) value = null }
            }
        }
        value.takeIf { current() }
    }
}

internal data class OnDemandArtworkCard(val match: VodMatch?, val modifier: Modifier = Modifier)
private class OnDemandArtworkViewport { var visible by mutableStateOf(false) }

@Composable
private fun rememberArtworkViewport(): Pair<Boolean, Modifier> {
    val owner = remember { OnDemandArtworkViewport() }
    DisposableEffect(owner) { onDispose { owner.visible = false } }
    val modifier = remember(owner) { Modifier.onGloballyPositioned { coordinates ->
        owner.visible = if (!coordinates.isAttached) false else {
            val root = coordinates.findRootCoordinates().size
            val bounds = coordinates.boundsInRoot()
            bounds.width > 0 && bounds.height > 0 && bounds.overlaps(Rect(0f, 0f, root.width.toFloat(), root.height.toFloat()))
        }
    } }
    return owner.visible to modifier
}

/** Your poster service set in Nuvio (Settings › custom posters, on for Home's rows), or "". */
@Composable
internal fun rememberPosterService(): String {
    val pattern by remember { CustomPosterUrlRepository.ensureLoaded(); CustomPosterUrlRepository.pattern }.collectAsStateWithLifecycle()
    val screens by CustomPosterUrlRepository.enabledScreens.collectAsStateWithLifecycle()
    return if (CustomPosterScreen.HOME in screens) pattern else ""
}

/** [match] with your poster service's picture for the title, once it's known which title it is. */
@Composable
internal fun rememberServicePoster(item: VodItem, match: VodMatch?): VodMatch? {
    val pattern = rememberPosterService()
    val tmdb = (match?.tmdbId ?: item.tmdbId)?.takeIf { it.toLongOrNull()?.let { id -> id > 0 } == true }
    val type = if (item.kind == VodKind.SERIES) "series" else "movie"
    val poster by produceState<Pair<String, String?>?>(null, pattern, tmdb, type) {
        value = tmdb?.let { it to AddonPosters.service("tmdb:$it", type, pattern) }
    }
    val own = poster?.takeIf { it.first == tmdb }?.second ?: return match
    return match?.copy(poster = own) ?: VodMatch(own, null, tmdb, 0)
}

/** What this title was matched to before, shown while your add-ons are asked. */
@Composable
internal fun rememberSavedVodMatch(item: VodItem): VodMatch? {
    val saved by produceState<Pair<String, VodMatch?>?>(null, item.uid) {
        value = item.uid to withContext(Dispatchers.Default) { runCatching { OnDemandStore.cachedMatch(item.uid) }.getOrNull()?.takeIf { it.found } }
    }
    return saved?.takeIf { it.first == item.uid }?.second
}

/** Your poster service's picture, else your add-ons' in their order (looked up while the card is on screen), else TMDB's. */
@Composable
internal fun rememberVodArtworkCard(item: VodItem): OnDemandArtworkCard {
    val settings by LiveTvPreferences.settings.collectAsStateWithLifecycle()
    val source = OnDemandArtworkSource.of(settings.onDemandArtworkSource)
    if (source != OnDemandArtworkSource.PROVIDER && rememberPosterService().isNotBlank())
        return OnDemandArtworkCard(rememberServicePoster(item, rememberLegacyVodMatch(item)))
    return when (source) {
        OnDemandArtworkSource.TMDB -> OnDemandArtworkCard(rememberLegacyVodMatch(item))
        OnDemandArtworkSource.PROVIDER -> OnDemandArtworkCard(rememberOnDemandArtwork(item))
        OnDemandArtworkSource.ADDONS -> {
            val (visible, modifier) = rememberArtworkViewport()
            OnDemandArtworkCard(rememberOnDemandArtwork(item, visible) ?: rememberSavedVodMatch(item), modifier)
        }
    }
}

/** Curated Tidy cards already carry TMDB's poster: shown until (or unless) your service or an add-on has its own. */
@Composable
internal fun rememberTidyArtworkCard(item: VodItem, fallback: VodMatch?): OnDemandArtworkCard {
    val settings by LiveTvPreferences.settings.collectAsStateWithLifecycle()
    val source = OnDemandArtworkSource.of(settings.onDemandArtworkSource)
    if (source != OnDemandArtworkSource.PROVIDER && rememberPosterService().isNotBlank())
        return OnDemandArtworkCard(rememberServicePoster(item, fallback))
    return when (source) {
        OnDemandArtworkSource.TMDB -> OnDemandArtworkCard(fallback)
        OnDemandArtworkSource.PROVIDER -> OnDemandArtworkCard(fallback?.copy(poster = item.icon.orEmpty()))
        OnDemandArtworkSource.ADDONS -> {
            val (visible, modifier) = rememberArtworkViewport()
            val known = if (item.tmdbId.isNullOrBlank() && fallback?.tmdbId != null) item.copy(tmdbId = fallback.tmdbId) else item
            OnDemandArtworkCard(rememberOnDemandArtwork(known, visible) ?: fallback, modifier)
        }
    }
}
