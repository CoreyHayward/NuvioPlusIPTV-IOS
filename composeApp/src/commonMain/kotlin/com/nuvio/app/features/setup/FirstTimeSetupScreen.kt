package com.nuvio.app.features.setup

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.wrapContentSize
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nuvio.app.core.ui.NuvioInputField
import com.nuvio.app.core.ui.PlatformBackHandler
import com.nuvio.app.features.addons.AddAddonResult
import com.nuvio.app.features.addons.AddonRepository
import com.nuvio.app.features.addons.TrackingAddonConsentDialog
import com.nuvio.app.features.debrid.DebridProvider
import com.nuvio.app.features.debrid.DebridProviders
import com.nuvio.app.features.debrid.DebridSettingsRepository
import com.nuvio.app.features.livetv.data.LiveTvPreferences
import com.nuvio.app.features.livetv.data.LiveTvRepository
import com.nuvio.app.features.livetv.model.PlaylistSource
import com.nuvio.app.features.livetv.ui.AddFromAddonDialog
import com.nuvio.app.features.livetv.ui.M3uForm
import com.nuvio.app.features.livetv.ui.MediaPages
import com.nuvio.app.features.livetv.ui.StalkerForm
import com.nuvio.app.features.livetv.ui.XtreamForm
import com.nuvio.app.features.livetv.ui.playlistStatus
import com.nuvio.app.features.mdblist.MdbListTracker
import com.nuvio.app.features.profiles.ProfileRepository
import com.nuvio.app.features.servers.ServerProviders
import com.nuvio.app.features.servers.ServerRepository
import com.nuvio.app.features.settings.AppBrandWordmark
import com.nuvio.app.features.settings.DebridDeviceAuthDialog
import com.nuvio.app.features.settings.ServerSignInRequest
import com.nuvio.app.features.settings.ServerSignInSheet
import com.nuvio.app.features.settings.TrackingProviderCards
import com.nuvio.app.features.settings.UsenetIndexerSheet
import com.nuvio.app.features.settings.UsenetProviderSheet
import com.nuvio.app.features.simkl.SimklAuthRepository
import com.nuvio.app.features.simkl.SimklConnectionMode
import com.nuvio.app.features.trakt.TraktAuthRepository
import com.nuvio.app.features.trakt.TraktConnectionMode
import com.nuvio.app.features.usenet.UsenetNoticeDialog
import com.nuvio.app.features.usenet.UsenetRepository
import kotlinx.coroutines.launch
import nuvio.composeapp.generated.resources.*
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.painterResource
import org.jetbrains.compose.resources.stringResource

/**
 * First-time setup has its own colours, taken from the app's logo: whoever sees it hasn't picked a theme yet. The forms
 * it opens are the app's own, as in Settings.
 */
private object SetupLook {
    val Background = Color(0xFF0D0D0D)
    val Card = Color(0xDB1E1D26)
    val Line = Color(0xFF35333F)
    val Button = Color(0xFF262626)
    val TextSoft = Color(0xFFB8B8B8)
    val Error = Color(0xFFFF8A80)
    private val colors = listOf(Color(0xFF4DE8F4), Color(0xFF7C8CF5), Color(0xFFB44DF2))
    val LogoAcross: Brush = Brush.horizontalGradient(colors)

    fun icon(name: String, path: String): ImageVector =
        ImageVector.Builder(name, 24.dp, 24.dp, 24f, 24f).addPath(
            pathData = addPathNodes(path),
            stroke = Brush.linearGradient(colors, start = Offset(3f, 3f), end = Offset(21f, 21f)),
            strokeLineWidth = 1.8f,
            strokeLineCap = StrokeCap.Round,
            strokeLineJoin = StrokeJoin.Round,
        ).build()
}

/** Names, the same in every language. */
private const val PLAYLIST_KINDS = "M3U, Xtream, Stalker"

/** What first-time setup offers, in the order of the page (the TV app has the same). */
private enum class SetupService(val title: StringResource?, val brand: String, val text: StringResource?, path: String) {
    IPTV(null, "IPTV", null, "M3 7h18v12H3zM8 3l4 4 4-4"),
    ADDONS(Res.string.compose_settings_page_addons, "", Res.string.setup_addons_text, "M4 4h7v7H4zM13 13h7v7h-7zM4 13h7v7H4zM16.5 4v7M13 7.5h7"),
    DEBRID(
        null, "Debrid", Res.string.setup_debrid_text,
        "M7 18a4.5 4.5 0 0 1-.5-9A6 6 0 0 1 18 8.5a4.8 4.8 0 0 1-.5 9.5zM12 11v5M9.8 14l2.2 2.2 2.2-2.2",
    ),
    SERVER(Res.string.setup_server, "", Res.string.setup_server_text, "M3 4.5h18v12H3zM8 20.5h8M12 16.5v4M10 8l4.5 2.5L10 13z"),
    NUTUBE(Res.string.mobile_videos_enabled, "", Res.string.setup_nutube_text, "M3 6.5h18v11H3zM10 9.5l5 2.5-5 2.5z"),
    MUSIC(
        Res.string.mobile_music_enabled, "", Res.string.setup_music_text,
        "M9 18V5l11-2v13M9 18a3 3 0 1 1-6 0 3 3 0 0 1 6 0zM20 16a3 3 0 1 1-6 0 3 3 0 0 1 6 0z",
    ),
    TRACKING(Res.string.compose_settings_page_tracking, "", Res.string.setup_tracking_text, "M12 21a9 9 0 1 0 0-18 9 9 0 0 0 0 18zM8 12l3 3 5-6"),
    USENET(null, "Usenet", Res.string.setup_usenet_text, "M4 4h16v6H4zM4 14h16v6H4zM8 7h.01M8 17h.01");

    val icon: ImageVector = SetupLook.icon(name, path)

    /** NuTube, Music and built-in Usenet only show where the app has them. */
    val available: Boolean
        get() = when (this) {
            NUTUBE -> MediaPages.videosAvailable
            MUSIC -> MediaPages.available
            USENET -> UsenetRepository.isSupported
            else -> true
        }
}

@Composable
private fun SetupService.label(): String = title?.let { stringResource(it) } ?: brand

/**
 * First-time setup, straight after the sign-in: one page with every service, each set up in its own step and saved as it
 * connects. A phone or an account that is already set up goes on without seeing it.
 */
@Composable
internal fun FirstTimeSetupScreen(onDone: () -> Unit) {
    var phase by remember { mutableStateOf<SetupPhase?>(null) }
    var inUse by rememberSaveable { mutableStateOf(false) }
    val done by rememberUpdatedState(onDone)
    LaunchedEffect(Unit) {
        // Turned over in the middle of setting up: the page stays.
        if (inUse) phase = SetupPhase.CHOOSING else FirstTimeSetup.decide(inUse = { inUse }) { phase = it }
    }
    LaunchedEffect(phase) {
        if (phase == SetupPhase.DONE) {
            FirstTimeSetup.finished()
            done()
        }
    }
    Box(Modifier.fillMaxSize().background(SetupLook.Background).clipToBounds()) {
        Image(
            painter = painterResource(Res.drawable.setup_mark),
            contentDescription = null,
            contentScale = ContentScale.FillBounds,
            alpha = 0.26f,
            // Larger than the page on purpose, so it's laid out without the page's limits.
            modifier = Modifier
                .align(Alignment.TopEnd)
                .wrapContentSize(Alignment.TopEnd, unbounded = true)
                .offset(x = 210.dp, y = (-60).dp)
                .size(514.dp, 560.dp),
        )
        CompositionLocalProvider(LocalContentColor provides Color.White) {
            when (phase) {
                null, SetupPhase.DONE -> Unit
                SetupPhase.CHECKING -> SetupWait(null, stringResource(Res.string.setup_checking))
                SetupPhase.WELCOME_BACK ->
                    SetupWait(stringResource(Res.string.setup_welcome_back), stringResource(Res.string.setup_bringing_back))
                SetupPhase.CHOOSING -> SetupChoices(onOpened = { inUse = true }, onLeave = { phase = SetupPhase.DONE })
            }
        }
    }
}

@Composable
private fun SetupWait(title: String?, text: String) {
    Column(
        modifier = Modifier.fillMaxSize().padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(18.dp, Alignment.CenterVertically),
    ) {
        AppBrandWordmark(Modifier.size(260.dp, 53.dp), iptv = true)
        if (title != null) SetupText(title, 27, Color.White, bold = true)
        SetupText(text, 16)
        val across by rememberInfiniteTransition(label = "setup").animateFloat(
            initialValue = -1f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(tween(1_300, easing = LinearEasing), RepeatMode.Restart),
            label = "setup",
        )
        val bar = RoundedCornerShape(3.dp)
        Box(Modifier.width(220.dp).height(6.dp).clip(bar).background(SetupLook.Button)) {
            Box(Modifier.fillMaxSize().graphicsLayer { translationX = size.width * across }.background(SetupLook.LogoAcross, bar))
        }
    }
}

@Composable
private fun SetupText(
    text: String,
    size: Int,
    color: Color = SetupLook.TextSoft,
    modifier: Modifier = Modifier,
    bold: Boolean = false,
    maxLines: Int = Int.MAX_VALUE,
    align: TextAlign? = null,
) {
    Text(
        text = text,
        modifier = modifier,
        color = color,
        fontSize = size.sp,
        lineHeight = (size * 1.35f).sp,
        fontWeight = if (bold) FontWeight.Bold else FontWeight.Normal,
        maxLines = maxLines,
        overflow = TextOverflow.Ellipsis,
        textAlign = align,
    )
}

/** What a row says about its service; [done] once it's ready to use. */
private class SetupTagText(val text: StringResource, val done: Boolean)

/** Never downloaded, and the last try failed: most likely a typo in the link or the login. */
private val PlaylistSource.neverLoaded: Boolean get() = lastError != null && lastUpdatedMs == 0L

@Composable
private fun SetupChoices(onOpened: () -> Unit, onLeave: () -> Unit) {
    val playlists by remember { LiveTvRepository.ensureLoaded(); LiveTvPreferences.playlists }.collectAsStateWithLifecycle()
    val liveStatus by LiveTvRepository.status.collectAsStateWithLifecycle()
    val settings by LiveTvPreferences.settings.collectAsStateWithLifecycle()
    val addons by AddonRepository.uiState.collectAsStateWithLifecycle()
    val debrid by DebridSettingsRepository.uiState.collectAsStateWithLifecycle()
    val servers by ServerRepository.uiState.collectAsStateWithLifecycle()
    val trakt by remember { TraktAuthRepository.ensureLoaded(); TraktAuthRepository.uiState }.collectAsStateWithLifecycle()
    val simkl by remember { SimklAuthRepository.ensureLoaded(); SimklAuthRepository.uiState }.collectAsStateWithLifecycle()
    val mdbList by remember { MdbListTracker.ensureLoaded(); MdbListTracker.auth.state }.collectAsStateWithLifecycle()
    val usenet by remember { UsenetRepository.ensureLoaded(); UsenetRepository.uiState }.collectAsStateWithLifecycle()

    val iptvTag = when {
        playlists.isEmpty() -> null
        playlists.any { it.neverLoaded } -> SetupTagText(Res.string.setup_tag_check, done = false)
        playlists.any { it.liveEnabled && (it.lastUpdatedMs == 0L || (it.channelCount == 0 && liveStatus.loading)) } ->
            SetupTagText(Res.string.setup_tag_loading, done = false)
        else -> SetupTagText(Res.string.livetv_ui_connected, done = true)
    }
    val tracking = trakt.mode == TraktConnectionMode.CONNECTED || simkl.mode == SimklConnectionMode.CONNECTED || mdbList.isAuthenticated
    fun ready(yes: Boolean, text: StringResource): SetupTagText? = if (yes) SetupTagText(text, done = true) else null
    val tags: Map<SetupService, SetupTagText?> = mapOf(
        SetupService.IPTV to iptvTag,
        SetupService.ADDONS to ready(addedAddons(addons.addons.map { it.manifestUrl }).isNotEmpty(), Res.string.livetv_addon_pick_added),
        SetupService.DEBRID to ready(DebridProviders.visible().any { debrid.apiKeyFor(it.id).isNotBlank() }, Res.string.livetv_ui_connected),
        SetupService.SERVER to ready(servers.connections.isNotEmpty(), Res.string.livetv_ui_connected),
        SetupService.NUTUBE to ready(settings.videosEnabled, Res.string.compose_action_on),
        SetupService.MUSIC to ready(settings.musicEnabled, Res.string.compose_action_on),
        SetupService.TRACKING to ready(tracking, Res.string.livetv_ui_connected),
        SetupService.USENET to ready(usenet.sources.configured, Res.string.livetv_ui_connected),
    )

    var shown by rememberSaveable { mutableStateOf<String?>(null) }
    val step = SetupService.entries.firstOrNull { it.name == shown }
    if (step == null) {
        SetupHub(tags, onOpen = { service -> onOpened(); shown = service.name }, onLeave = onLeave)
        return
    }
    val back: () -> Unit = { shown = null }
    PlatformBackHandler(enabled = true, onBack = back)
    val done = tags[step] != null
    when (step) {
        SetupService.IPTV -> IptvStep(playlists, done, back)
        SetupService.ADDONS -> AddonsStep(done, back)
        SetupService.DEBRID -> DebridStep(done, back)
        SetupService.SERVER -> ServerStep(done, back)
        SetupService.NUTUBE -> MediaStep(videos = true, on = settings.videosEnabled, onBack = back) { on ->
            LiveTvPreferences.updateSettings { it.copy(videosEnabled = on) }
        }
        SetupService.MUSIC -> MediaStep(videos = false, on = settings.musicEnabled, onBack = back) { on ->
            LiveTvPreferences.updateSettings { it.copy(musicEnabled = on) }
        }
        SetupService.TRACKING -> SetupStepPage(
            step, stringResource(Res.string.setup_tracking_title), stringResource(Res.string.setup_tracking_subtitle), done, back,
        ) {
            TrackingProviderCards(isTablet = false, traktUiState = trakt, simklUiState = simkl)
        }
        SetupService.USENET -> UsenetStep(done, back)
    }
}

@Composable
private fun SetupHub(tags: Map<SetupService, SetupTagText?>, onOpen: (SetupService) -> Unit, onLeave: () -> Unit) {
    SetupFrame(
        bottom = {
            SetupMainButton(stringResource(if (tags.values.any { it != null }) Res.string.action_continue else Res.string.setup_skip), tags.values.any { it != null }, onLeave)
        },
    ) {
        Spacer(Modifier.height(12.dp))
        AppBrandWordmark(Modifier.size(188.dp, 38.dp), iptv = true)
        Spacer(Modifier.height(18.dp))
        SetupText(stringResource(Res.string.setup_title), 24, Color.White, bold = true)
        SetupText(stringResource(Res.string.setup_subtitle), 15, modifier = Modifier.padding(top = 6.dp, bottom = 16.dp))
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            SetupService.entries.filter { it.available }.forEach { service ->
                SetupCard(onClick = { onOpen(service) }) {
                    Image(rememberVectorPainter(service.icon), contentDescription = null, modifier = Modifier.size(24.dp))
                    Column(Modifier.weight(1f)) {
                        SetupText(service.label(), 16, Color.White, bold = true, maxLines = 1)
                        SetupText(service.text?.let { stringResource(it) } ?: PLAYLIST_KINDS, 13, maxLines = 2)
                    }
                    tags[service]?.let { SetupTag(stringResource(it.text), it.done) }
                }
            }
        }
    }
}

/** The page's room: its content scrolls when it has to, and [bottom] stays in reach under it. */
@Composable
private fun SetupFrame(bottom: @Composable ColumnScope.() -> Unit, content: @Composable ColumnScope.() -> Unit) {
    Box(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing), contentAlignment = Alignment.TopCenter) {
        Column(Modifier.widthIn(max = 560.dp).fillMaxSize().padding(horizontal = 20.dp)) {
            Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()), content = content)
            Column(Modifier.fillMaxWidth().padding(top = 12.dp, bottom = 16.dp), verticalArrangement = Arrangement.spacedBy(10.dp), content = bottom)
        }
    }
}

@Composable
private fun SetupStepPage(
    service: SetupService,
    title: String,
    subtitle: String,
    /** Something was set up, so the button says Done. */
    done: Boolean,
    onBack: () -> Unit,
    extra: @Composable ColumnScope.() -> Unit = {},
    content: @Composable ColumnScope.() -> Unit,
) {
    // The mark behind it is fainter here, so what has to be read stands out.
    Box(Modifier.fillMaxSize().background(SetupLook.Background.copy(alpha = 0.45f)))
    SetupFrame(
        bottom = {
            extra()
            SetupMainButton(stringResource(if (done) Res.string.action_done else Res.string.action_back), done, onBack)
        },
    ) {
        IconButton(onClick = onBack, modifier = Modifier.offset(x = (-10).dp).size(48.dp)) {
            Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = stringResource(Res.string.action_back), tint = Color.White)
        }
        Row(Modifier.padding(top = 4.dp), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
            Image(rememberVectorPainter(service.icon), contentDescription = null, modifier = Modifier.size(28.dp))
            SetupText(title, 26, Color.White, bold = true)
        }
        SetupText(subtitle, 15, modifier = Modifier.padding(top = 8.dp, bottom = 20.dp))
        Column(verticalArrangement = Arrangement.spacedBy(12.dp), content = content)
    }
}

@Composable
private fun SetupCard(onClick: () -> Unit, content: @Composable RowScope.() -> Unit) {
    val shape = RoundedCornerShape(14.dp)
    Surface(
        modifier = Modifier.fillMaxWidth().clip(shape).clickable(role = Role.Button, onClick = onClick),
        shape = shape,
        color = SetupLook.Card,
        contentColor = Color.White,
        border = BorderStroke(1.dp, SetupLook.Line),
    ) {
        Row(
            Modifier.heightIn(min = 58.dp).padding(horizontal = 14.dp, vertical = 9.dp),
            horizontalArrangement = Arrangement.spacedBy(14.dp),
            verticalAlignment = Alignment.CenterVertically,
            content = content,
        )
    }
}

/** One of several services in a step: opens its own sign-in or form. */
@Composable
private fun SetupOption(name: String, text: String?, tag: String? = null, onClick: () -> Unit) {
    SetupCard(onClick) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            SetupText(name, 17, Color.White, bold = true, maxLines = 1)
            if (text != null) SetupText(text, 14, maxLines = 2)
        }
        if (tag != null) SetupTag(tag, done = true)
    }
}

@Composable
private fun SetupTag(text: String, done: Boolean) {
    SetupText(
        text, 12, if (done) SetupLook.Background else Color.White,
        Modifier.clip(RoundedCornerShape(50)).background(if (done) Color.White else Color(0xFF3A3A3A)).padding(horizontal = 10.dp, vertical = 3.dp),
        bold = true, maxLines = 1,
    )
}

@Composable
private fun SetupMainButton(text: String, primary: Boolean, onClick: () -> Unit) {
    Box(
        Modifier
            .fillMaxWidth()
            .heightIn(min = 52.dp)
            .clip(RoundedCornerShape(50))
            .background(if (primary) Color.White else SetupLook.Button)
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 20.dp, vertical = 12.dp),
        contentAlignment = Alignment.Center,
    ) {
        SetupText(text, 16, if (primary) SetupLook.Background else Color.White, bold = true, maxLines = 1)
    }
}

private enum class PlaylistForm { M3U, XTREAM, STALKER, ADDON }

@Composable
private fun IptvStep(playlists: List<PlaylistSource>, done: Boolean, onBack: () -> Unit) {
    var form by remember { mutableStateOf<PlaylistForm?>(null) }
    val failed = playlists.firstOrNull { it.neverLoaded }
    SetupStepPage(
        SetupService.IPTV, stringResource(Res.string.setup_iptv_title), stringResource(Res.string.setup_iptv_subtitle), done, onBack,
        extra = {
            if (failed != null) SetupMainButton(stringResource(Res.string.setup_iptv_try_again), primary = false) {
                LiveTvRepository.removePlaylist(failed.id)
            }
        },
    ) {
        SetupOption(stringResource(Res.string.livetv_add_m3u), null) { form = PlaylistForm.M3U }
        SetupOption(stringResource(Res.string.livetv_add_xtream), null) { form = PlaylistForm.XTREAM }
        SetupOption(stringResource(Res.string.livetv_add_stalker), null) { form = PlaylistForm.STALKER }
        SetupOption(stringResource(Res.string.livetv_addon_add), null) { form = PlaylistForm.ADDON }
        playlists.forEach { playlist ->
            Column(Modifier.padding(horizontal = 4.dp, vertical = 2.dp)) {
                SetupText(playlist.name, 15, Color.White, bold = true, maxLines = 1)
                SetupText(playlistStatus(playlist, account = null), 14, if (playlist.neverLoaded) SetupLook.Error else SetupLook.TextSoft)
            }
        }
    }
    val close = { form = null }
    when (form) {
        PlaylistForm.M3U -> M3uForm(existing = null, onDismiss = close)
        PlaylistForm.XTREAM -> XtreamForm(existing = null, onDismiss = close)
        PlaylistForm.STALKER -> StalkerForm(existing = null, onDismiss = close)
        PlaylistForm.ADDON -> AddFromAddonDialog(playlists, onDismiss = close)
        null -> Unit
    }
}

@Composable
private fun AddonsStep(done: Boolean, onBack: () -> Unit) {
    val addons by AddonRepository.uiState.collectAsStateWithLifecycle()
    val consent by AddonRepository.pendingTrackingConsent.collectAsStateWithLifecycle()
    var link by rememberSaveable { mutableStateOf("") }
    var installing by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()

    fun install(add: suspend () -> AddAddonResult) {
        if (installing) return
        installing = true
        error = null
        scope.launch {
            when (val result = add()) {
                is AddAddonResult.Success -> link = ""
                is AddAddonResult.TrackingConsentRequired -> AddonRepository.requestTrackingConsent(result.manifest)
                is AddAddonResult.Error -> error = result.message
            }
            installing = false
        }
    }

    SetupStepPage(
        SetupService.ADDONS, stringResource(Res.string.setup_addons_title), stringResource(Res.string.setup_addons_text), done, onBack,
    ) {
        SetupText(stringResource(Res.string.setup_addon_link), 14)
        NuvioInputField(value = link, onValueChange = { link = it }, placeholder = "https://")
        SetupMainButton(
            stringResource(if (installing) Res.string.addon_installing else Res.string.action_install),
            primary = link.isNotBlank() && !installing,
        ) { if (link.isNotBlank()) install { AddonRepository.addAddon(link) } }
        error?.let { SetupText(it, 14, SetupLook.Error) }
        val own = addedAddons(addons.addons.map { it.manifestUrl })
        addons.addons.filter { it.manifestUrl in own }.forEach { addon ->
            Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                SetupText(addon.userSetName ?: addon.manifest?.name ?: addon.manifestUrl, 15, Color.White, Modifier.weight(1f), bold = true, maxLines = 1)
                SetupTag(stringResource(Res.string.livetv_addon_pick_added), done = true)
            }
        }
    }
    consent?.let { manifest ->
        TrackingAddonConsentDialog(
            manifest = manifest,
            onInstall = { install { AddonRepository.installWithTrackingConsent(manifest) } },
            onDismiss = AddonRepository::dismissTrackingConsent,
        )
    }
}

@Composable
private fun DebridStep(done: Boolean, onBack: () -> Unit) {
    val settings by DebridSettingsRepository.uiState.collectAsStateWithLifecycle()
    var picked by remember { mutableStateOf<DebridProvider?>(null) }
    val connected = stringResource(Res.string.livetv_ui_connected)
    SetupStepPage(
        SetupService.DEBRID, stringResource(Res.string.setup_debrid_title), stringResource(Res.string.setup_debrid_text), done, onBack,
    ) {
        DebridProviders.visible().forEach { provider ->
            SetupOption(
                provider.displayName, stringResource(Res.string.setup_with_code),
                tag = connected.takeIf { settings.apiKeyFor(provider.id).isNotBlank() },
            ) { picked = provider }
        }
        SetupText(stringResource(Res.string.setup_debrid_real), 14, modifier = Modifier.padding(horizontal = 4.dp))
    }
    picked?.let { provider ->
        DebridDeviceAuthDialog(
            provider = provider,
            currentValue = settings.apiKeyFor(provider.id),
            onConnected = { token -> DebridSettingsRepository.setProviderApiKey(provider.id, token) },
            onDisconnect = { DebridSettingsRepository.setProviderApiKey(provider.id, "") },
            onDismiss = { picked = null },
        )
    }
}

@Composable
private fun ServerStep(done: Boolean, onBack: () -> Unit) {
    val state by ServerRepository.uiState.collectAsStateWithLifecycle()
    var request by remember { mutableStateOf<ServerSignInRequest?>(null) }
    val connected = stringResource(Res.string.livetv_ui_connected)
    val providers = remember {
        val order = listOf("plex", "jellyfin", "emby", "silo")
        ServerProviders.registered.sortedBy { order.indexOf(it.id) }
    }
    SetupStepPage(
        SetupService.SERVER, stringResource(Res.string.setup_server_title), stringResource(Res.string.setup_server_text), done, onBack,
    ) {
        providers.forEach { provider ->
            SetupOption(
                provider.displayName,
                stringResource(
                    if (provider.id == "plex" || provider.id == "silo") Res.string.setup_with_code else Res.string.setup_with_login,
                ),
                tag = connected.takeIf { state.connections.any { it.providerId == provider.id } },
            ) { request = ServerSignInRequest(provider) }
        }
    }
    request?.let { current ->
        ServerSignInSheet(request = current, onConnected = { request = null }, onDismiss = { request = null })
    }
}

/** NuTube and Music: a switch, and a Google sign-in that can be left out. */
@Composable
private fun MediaStep(videos: Boolean, on: Boolean, onBack: () -> Unit, onSwitch: (Boolean) -> Unit) {
    val name = stringResource(if (videos) Res.string.mobile_videos_enabled else Res.string.mobile_music_enabled)
    val shape = RoundedCornerShape(14.dp)
    SetupStepPage(
        if (videos) SetupService.NUTUBE else SetupService.MUSIC,
        stringResource(Res.string.setup_turn_on, name),
        stringResource(if (videos) Res.string.setup_nutube_text else Res.string.setup_music_text),
        done = on,
        onBack = onBack,
    ) {
        Row(
            Modifier.fillMaxWidth().clip(shape).background(SetupLook.Card).toggleable(value = on, role = Role.Switch, onValueChange = onSwitch).padding(16.dp),
            horizontalArrangement = Arrangement.spacedBy(16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                SetupText(name, 17, Color.White, bold = true)
                SetupText(stringResource(Res.string.setup_adds_to_menu, name), 14)
            }
            Switch(
                checked = on, onCheckedChange = null,
                colors = SwitchDefaults.colors(checkedTrackColor = Color.White, checkedThumbColor = SetupLook.Background, checkedBorderColor = Color.White),
            )
        }
        val googleSignIn = MediaPages.signIn
        if (on && googleSignIn != null) {
            Column(Modifier.fillMaxWidth().clip(shape).background(SetupLook.Card).padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                SetupText(stringResource(Res.string.setup_google_title), 18, Color.White, bold = true)
                SetupText(stringResource(if (videos) Res.string.setup_nutube_signin else Res.string.setup_music_signin), 14)
                // It has a list of its own, which needs a limit inside this scrolling page.
                Box(Modifier.fillMaxWidth().heightIn(max = 340.dp)) {
                    googleSignIn(videos, ProfileRepository.activeProfileId)
                }
                SetupText(stringResource(Res.string.setup_google_skip), 14)
            }
        }
    }
}

private enum class UsenetForm { PROVIDER, INDEXER }

@Composable
private fun UsenetStep(done: Boolean, onBack: () -> Unit) {
    val state by UsenetRepository.uiState.collectAsStateWithLifecycle()
    var form by remember { mutableStateOf<UsenetForm?>(null) }
    var askedOnce by rememberSaveable { mutableStateOf(false) }
    val sources = state.sources
    val added = stringResource(Res.string.livetv_addon_pick_added)
    SetupStepPage(
        SetupService.USENET, stringResource(Res.string.setup_usenet_title), stringResource(Res.string.setup_usenet_subtitle), done, onBack,
    ) {
        SetupOption(
            stringResource(Res.string.livetv_vod_artwork_provider), sources.providers.firstOrNull()?.name,
            tag = added.takeIf { sources.providers.isNotEmpty() },
        ) { form = UsenetForm.PROVIDER }
        SetupOption(
            stringResource(Res.string.usenet_filter_indexer), sources.indexers.firstOrNull()?.name,
            tag = added.takeIf { sources.indexers.isNotEmpty() },
        ) { form = UsenetForm.INDEXER }
    }
    when (form) {
        UsenetForm.PROVIDER -> UsenetProviderSheet(
            existing = sources.providers.firstOrNull(),
            allowPrivateNetwork = state.engine.allowPrivateNetwork,
            onDismiss = { form = null },
        )
        UsenetForm.INDEXER -> UsenetIndexerSheet(existing = sources.indexers.firstOrNull(), onDismiss = { form = null })
        null -> Unit
    }
    // Both are in: playing from Usenet asks once whether it may connect directly, as in Settings.
    if (form == null && sources.configured && !sources.firstUseAccepted && !askedOnce) {
        UsenetNoticeDialog(
            onTurnOn = {
                askedOnce = true
                UsenetRepository.updateSources { it.copy(enabled = true, firstUseAccepted = true) }
            },
            onDismiss = { askedOnce = true },
        )
    }
}
