/*
 * Copyright (C) 2026 ghbarker
 * Originally developed for Nuvio + IPTV
 * https://github.com/homelessbrian/NuvioPlusIPTV-Mobile
 *
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.nuvio.app.features.livetv.media

import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.net.Uri
import android.os.StatFs
import android.provider.DocumentsContract
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.nuvio.app.R
import com.nuvio.app.features.downloads.DownloadChoiceRow
import com.nuvio.app.features.downloads.DownloadRules
import com.nuvio.app.features.downloads.DownloadSettingValue
import com.nuvio.app.features.downloads.MediaDownload
import com.nuvio.app.features.downloads.MediaDownloadKind
import com.nuvio.app.features.downloads.MediaDownloadSource
import com.nuvio.app.features.downloads.MediaDownloadState
import com.nuvio.app.features.downloads.MediaDownloads
import com.nuvio.app.features.downloads.SavedVideoPlayback
import com.nuvio.app.features.livetv.data.LiveTvPreferences
import com.nuvio.app.features.livetv.ui.MediaPages
import com.nuvio.app.features.settings.SettingsGroupDivider
import com.nuvio.app.features.settings.SettingsNavigationRow
import com.nuvio.mobilemedia.SongDownloadInfo
import com.nuvio.mobilemedia.SongDownloads
import com.nuvio.mobilemedia.SongFolderChooser
import com.nuvio.mobilemedia.inAppLanguage
import com.nuvio.mobilemedia.rememberMusicDownloadSettings
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** NuTube's and Music's downloads on the app's Downloads page (videos of the profile in use, its songs). */
@OptIn(ExperimentalCoroutinesApi::class)
internal class AndroidMediaDownloads(private val app: Context) : MediaDownloadSource {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val positionWrites = Dispatchers.IO.limitedParallelism(1)
    private val reread = MutableStateFlow(0)
    private val profile get() = LiveTvPreferences.activeProfile.value

    private val videos = combine(LiveTvPreferences.activeProfile, NuTubeDownloads.revision, reread) { p, _, _ -> p }
        .map { p -> p to withContext(Dispatchers.IO) { NuTubeDownloads.saved(app, p) } }

    private val songs = combine(LiveTvPreferences.activeProfile, reread) { p, _ -> p }
        .flatMapLatest { p -> if (MediaPages.available) SongDownloads.items(app, p) else flowOf(emptyList()) }

    override val items: StateFlow<List<MediaDownload>> =
        combine(videos, NuTubeDownloads.queue, NuTubeDownloads.status, songs) { (p, saved), queue, now, songList ->
            val waiting = queue.filter { it.profile == p }.map { it.toItem(now?.requestId == it.requestId) }
            waiting + saved.map { it.toItem() } + songList.map { it.toItem() }
        }.stateIn(scope, SharingStarted.WhileSubscribed(5_000), emptyList())

    private fun Transfer.toItem(running: Boolean) = MediaDownload(
        key = "v:$requestId",
        kind = MediaDownloadKind.Video,
        title = clip.title,
        detail = listOfNotNull("NuTube", height?.let { "${it}p" }).joinToString(" · "),
        artwork = clip.thumbnail,
        bytes = percent.coerceAtLeast(0).toLong(),
        total = if (percent >= 0) 100L else 0L,
        state = when {
            failed -> MediaDownloadState.Failed
            paused -> MediaDownloadState.Paused
            waitingForWifi -> MediaDownloadState.WaitingForWifi
            running -> MediaDownloadState.Downloading
            else -> MediaDownloadState.Waiting
        },
        problem = if (failed) problem ?: app.getString(R.string.nt_download_failed) else null,
    )

    private fun SavedVideo.toItem() = MediaDownload(
        key = "d:" + clip.id,
        kind = MediaDownloadKind.Video,
        title = clip.title,
        detail = listOfNotNull(clip.channel.takeIf { it.isNotBlank() }, height?.let { "${it}p" }).joinToString(" · "),
        artwork = clip.thumbnail,
        bytes = bytes,
        total = bytes,
        state = MediaDownloadState.Done,
    )

    private fun SongDownloadInfo.toItem() = MediaDownload(
        key = "s:$videoId",
        kind = MediaDownloadKind.Song,
        title = title,
        detail = artist,
        artwork = artwork,
        bytes = bytes,
        total = total,
        state = when (status) {
            "COMPLETE" -> MediaDownloadState.Done
            "DOWNLOADING" -> if (waitingForWifi) MediaDownloadState.WaitingForWifi else MediaDownloadState.Downloading
            "QUEUED" -> MediaDownloadState.Waiting
            "PAUSED" -> MediaDownloadState.Paused
            else -> MediaDownloadState.Failed
        },
        albumKey = albumKey,
        albumTitle = album,
        artist = artist,
    )

    override fun refresh() { reread.value++ }

    override fun pause(item: MediaDownload) = when {
        item.key.startsWith("v:") -> NuTubeDownloads.pause(app, item.key.drop(2))
        item.key.startsWith("s:") -> SongDownloads.pause(profile, item.key.drop(2))
        else -> Unit
    }

    override fun resume(item: MediaDownload) = when {
        item.key.startsWith("v:") -> NuTubeDownloads.resume(app, item.key.drop(2))
        item.key.startsWith("s:") -> SongDownloads.resume(profile, item.key.drop(2))
        else -> Unit
    }

    override fun remove(item: MediaDownload) {
        when {
            item.key.startsWith("v:") -> NuTubeDownloads.drop(app, item.key.drop(2))
            item.key.startsWith("s:") -> SongDownloads.remove(profile, item.key.drop(2))
            item.key.startsWith("d:") -> {
                val p = profile
                scope.launch(Dispatchers.IO) {
                    if (!NuTubeDownloads.remove(app, p, item.key.drop(2))) withContext(Dispatchers.Main) {
                        Toast.makeText(app, R.string.nt_failed, Toast.LENGTH_SHORT).show()
                    }
                }
            }
        }
    }

    override fun open(item: MediaDownload) {
        if (item.kind == MediaDownloadKind.Song) openMusic() else if (item.key.startsWith("d:")) play(item)
    }

    private var opening: Job? = null

    /** A downloaded video plays like the other downloads: Nuvio's player, or the external one when chosen. */
    private fun play(item: MediaDownload) {
        if (opening?.isActive == true) return
        val id = item.key.drop(2)
        val p = profile
        opening = scope.launch(Dispatchers.Main) {
            val (uri, position) = withContext(Dispatchers.IO) {
                NuTubeDownloads.saved(app, p).firstOrNull { it.clip.id == id }?.uri to NuTubeDownloads.position(app, p, id)
            }
            if (uri == null) { refresh(); return@launch }
            pauseOnlineMusic()
            MusicPlayback.pause()
            MediaDownloads.playVideo?.invoke(
                SavedVideoPlayback.launch(p, id, item.title, item.detail, item.artwork, uri.toString(), position))
        }
    }

    override fun notePosition(profileId: Int, id: String, positionMs: Long, durationMs: Long, ended: Boolean) {
        scope.launch(positionWrites) { NuTubeDownloads.notePosition(app, profileId, id, positionMs, durationMs, ended) }
    }

    override fun pauseAll() {
        NuTubeDownloads.pauseAll(app)
        SongDownloads.pauseAll(profile)
    }

    override fun resumeAll() {
        NuTubeDownloads.resumeAll(app)
        SongDownloads.resumeAll(profile)
    }

    override fun openMusic() {
        SongDownloads.openLocal()
        MediaPages.open(MediaPages.MUSIC)
    }

    override fun freeBytes(): Long? = runCatching { StatFs(app.filesDir.path).availableBytes }.getOrNull()

    private val menu = MutableStateFlow<MediaDownload?>(null)

    override fun openMenu(item: MediaDownload) { menu.value = item }

    @Composable
    override fun Host() {
        val opened by menu.collectAsState()
        opened?.let { item -> VideoMenu(item) { menu.value = null } }
        val moveAll by movingAll.collectAsState()
        if (moveAll) VideoFolderDialog(
            title = stringResource(R.string.dl_move_all),
            current = null,
            moving = true,
            close = { movingAll.value = false },
        ) { tree -> moveVideos(tree) }
    }

    private val movingAll = MutableStateFlow(false)

    override fun openMoveAll() { movingAll.value = true }

    @Composable
    override fun moveAllLabel(): String = stringResource(R.string.dl_move_all)

    @Composable
    override fun movingLabel(): String? {
        val now by NuTubeDownloads.moving.collectAsState()
        return now?.let { stringResource(R.string.dl_moving, it.number, it.total) }
    }

    /**
     * Moves downloaded videos ([ids]; null = all) into [tree] (null = inside the app) and says how it went.
     * Goes on when the page is left.
     */
    fun moveVideos(tree: String?, ids: List<String>? = null) {
        val p = profile
        scope.launch {
            val failed = NuTubeDownloads.move(app, p,
                ids ?: withContext(Dispatchers.IO) { NuTubeDownloads.elsewhere(app, p, tree) }, tree)
            withContext(Dispatchers.Main) {
                val words = app.inAppLanguage()
                Toast.makeText(app, if (failed == 0) words.getString(R.string.dl_moved)
                    else words.getString(R.string.dl_move_failed, failed), Toast.LENGTH_LONG).show()
            }
        }
    }

    /** ⋯ on a downloaded video: Play, Move to…, Remove. */
    @Composable
    private fun VideoMenu(item: MediaDownload, close: () -> Unit) {
        var moving by remember { mutableStateOf(false) }
        var confirm by remember { mutableStateOf(false) }
        when {
            moving -> VideoFolderDialog(
                title = stringResource(R.string.dl_move_to),
                current = null,
                moving = true,
                close = close,
            ) { tree -> moveVideos(tree, listOf(item.key.drop(2))) }
            confirm -> AlertDialog(
                onDismissRequest = close,
                title = { Text(stringResource(R.string.dl_remove_q, item.title)) },
                text = { Text(stringResource(R.string.dl_remove_body)) },
                confirmButton = { TextButton({ close(); remove(item) }) { Text(stringResource(R.string.nt_remove)) } },
                dismissButton = { TextButton(close) { Text(stringResource(android.R.string.cancel)) } },
            )
            else -> AlertDialog(
                onDismissRequest = close,
                title = { Text(item.title, maxLines = 2, overflow = TextOverflow.Ellipsis) },
                text = {
                    Column {
                        MenuLine(stringResource(R.string.nt_play)) { close(); play(item) }
                        MenuLine(stringResource(R.string.dl_move_to)) { moving = true }
                        MenuLine(stringResource(R.string.nt_remove)) { confirm = true }
                    }
                },
                confirmButton = {},
                dismissButton = { TextButton(close) { Text(stringResource(android.R.string.cancel)) } },
            )
        }
    }
}

@Composable
private fun MenuLine(label: String, onClick: () -> Unit) {
    Text(label, Modifier.fillMaxWidth().clickable(onClick = onClick).padding(vertical = 12.dp),
        style = MaterialTheme.typography.bodyLarge)
}

/**
 * Where NuTube videos go: with the other downloads (the films and shows folder, else inside the app), inside the
 * app, or a folder you pick. For the setting, [current] marks today's choice (null = with the other downloads)
 * and [pick] gets null for that or [NuTubeDownloadSettings.INSIDE_APP]. When [moving] a video, null = inside the app.
 */
@Composable
private fun VideoFolderDialog(
    title: String,
    current: String?,
    moving: Boolean,
    close: () -> Unit,
    pick: (String?) -> Unit,
) {
    val context = LocalContext.current
    val movies = remember {
        context.getSharedPreferences("playlist_download_folders", Context.MODE_PRIVATE)
            .getString("uri_${com.nuvio.app.features.profiles.ProfileRepository.activeProfileId}", null)
    }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri: Uri? ->
        if (uri != null) {
            runCatching {
                context.contentResolver.takePersistableUriPermission(uri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
            }
            pick(uri.toString())
        }
        close()
    }
    AlertDialog(
        onDismissRequest = close,
        title = { Text(title) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                @Composable
                fun Choice(label: String, chosen: Boolean, enabled: Boolean = true, onClick: () -> Unit) {
                    Row(
                        Modifier.fillMaxWidth().clickable(enabled = enabled, onClick = onClick).padding(vertical = 4.dp),
                        verticalAlignment = androidx.compose.ui.Alignment.CenterVertically,
                    ) {
                        RadioButton(selected = chosen, onClick = onClick, enabled = enabled)
                        Text(label)
                    }
                }
                if (!moving) {
                    Choice(stringResource(R.string.dl_same_as_movies), current == null) { pick(null); close() }
                    Choice(stringResource(R.string.dl_inside_app), current == NuTubeDownloadSettings.INSIDE_APP) {
                        pick(NuTubeDownloadSettings.INSIDE_APP)
                        close()
                    }
                } else {
                    Choice(stringResource(R.string.dl_with_downloads), false, enabled = movies != null) { pick(movies); close() }
                    Choice(stringResource(R.string.dl_inside_app), false) { pick(null); close() }
                }
                Choice(stringResource(R.string.dl_pick_folder), !moving && !current.isNullOrEmpty()) {
                    runCatching { launcher.launch(null) }.onFailure { close() }
                }
            }
        },
        confirmButton = {},
        dismissButton = { TextButton(close) { Text(stringResource(android.R.string.cancel)) } },
    )
}

private fun folderLabel(context: Context, uri: String): String = runCatching {
    val tree = Uri.parse(uri)
    val doc = DocumentsContract.buildDocumentUriUsingTree(tree, DocumentsContract.getTreeDocumentId(tree))
    context.contentResolver.query(doc, arrayOf(DocumentsContract.Document.COLUMN_DISPLAY_NAME), null, null, null)?.use { c ->
        if (c.moveToFirst()) c.getString(0) else null
    }
}.getOrNull() ?: Uri.parse(uri).lastPathSegment?.substringAfterLast(':').orEmpty()

/**
 * Watches where NuTube videos save (their own setting, or the Movies & TV folder they follow) and offers to move
 * the ones already downloaded when that changes.
 */
@Composable
private fun OfferToMoveVideos(app: Context, source: AndroidMediaDownloads, profile: Int, revision: Int) {
    var moviesChanged by remember { mutableIntStateOf(0) }
    DisposableEffect(app) {
        val prefs = app.getSharedPreferences("playlist_download_folders", Context.MODE_PRIVATE)
        val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, _ -> moviesChanged++ }
        prefs.registerOnSharedPreferenceChangeListener(listener)
        onDispose { prefs.unregisterOnSharedPreferenceChangeListener(listener) }
    }
    val place = remember(revision, moviesChanged, profile) {
        NuTubeDownloads.destination(app) ?: NuTubeDownloadSettings.INSIDE_APP
    }
    // Kept while the system's folder picker is open, even if Android restarts the page meanwhile.
    var known by rememberSaveable(profile) { mutableStateOf(place) }
    var videos by remember(profile) { mutableStateOf(emptyList<String>()) }
    val tree = place.takeIf { it != NuTubeDownloadSettings.INSIDE_APP }
    LaunchedEffect(place, profile) {
        if (place == known) return@LaunchedEffect
        videos = withContext(Dispatchers.IO) { NuTubeDownloads.elsewhere(app, profile, tree) }
        known = place
    }
    if (videos.isNotEmpty()) AlertDialog(
        onDismissRequest = { videos = emptyList() },
        title = { Text(stringResource(R.string.dl_move_existing_q)) },
        text = { Text(stringResource(R.string.dl_move_existing_count, videos.size)) },
        confirmButton = {
            TextButton({ source.moveVideos(tree, videos); videos = emptyList() }) { Text(stringResource(R.string.dl_move)) }
        },
        dismissButton = { TextButton({ videos = emptyList() }) { Text(stringResource(R.string.dl_leave)) } },
    )
}

/** Fills the Downloads page and Settings › Downloads with NuTube's and Music's parts. */
internal fun installMediaDownloads(app: Context) {
    val source = AndroidMediaDownloads(app)
    MediaDownloads.source = source
    DownloadRules.onWifiChanged = SongDownloads::wifiChanged
    DownloadRules.onHold = SongDownloads::hold
    MediaDownloads.whereRows = { isTablet ->
        val settings by LiveTvPreferences.settings.collectAsState()
        val profile by LiveTvPreferences.activeProfile.collectAsState()
        var first = true
        if (settings.videosEnabled) {
            first = false
            val revision by NuTubeDownloadSettings.revision.collectAsState()
            val folder = remember(revision) { NuTubeDownloadSettings.folder(app) }
            var choosing by remember { mutableStateOf(false) }
            SettingsNavigationRow(
                title = stringResource(R.string.dl_videos),
                description = source.movingLabel() ?: stringResource(R.string.dl_videos_desc),
                isTablet = isTablet,
                trailingContent = {
                    DownloadSettingValue(when {
                        folder == null -> stringResource(R.string.dl_same_as_movies)
                        folder.first == NuTubeDownloadSettings.INSIDE_APP -> stringResource(R.string.dl_inside_app)
                        else -> folder.second.ifBlank { stringResource(R.string.dl_pick_folder) }
                    })
                },
                onClick = { choosing = true },
            )
            if (choosing) VideoFolderDialog(stringResource(R.string.dl_videos), folder?.first, moving = false, { choosing = false }) { tree ->
                NuTubeDownloadSettings.setFolder(app, tree, tree?.takeIf { it.isNotEmpty() }?.let { folderLabel(app, it) })
            }
            OfferToMoveVideos(app, source, profile, revision)
        }
        if (settings.musicEnabled) {
            val music = rememberMusicDownloadSettings(profile)
            var choosing by remember { mutableStateOf(false) }
            if (!first) SettingsGroupDivider(isTablet = isTablet)
            SettingsNavigationRow(
                title = stringResource(R.string.dl_music),
                description = if (music?.inPhoneMusic != false) stringResource(R.string.dl_music_desc) else null,
                isTablet = isTablet,
                enabled = music != null,
                trailingContent = { music?.let { DownloadSettingValue(it.folderLabel) } },
                onClick = { choosing = true },
            )
            if (choosing && music != null) SongFolderChooser { choosing = false }
        }
    }
    MediaDownloads.qualityRows = { isTablet ->
        val settings by LiveTvPreferences.settings.collectAsState()
        val profile by LiveTvPreferences.activeProfile.collectAsState()
        if (settings.videosEnabled) {
            val revision by NuTubeDownloadSettings.revision.collectAsState()
            val height = remember(revision) { NuTubeDownloadSettings.height(app) }
            val heights = NuTubeDownloadSettings.heights
            DownloadChoiceRow(
                title = stringResource(R.string.dl_video_quality),
                description = stringResource(R.string.dl_video_quality_desc),
                choices = heights.map { if (it == 0) stringResource(R.string.dl_ask) else "${it}p" },
                selected = heights.indexOf(height).coerceAtLeast(0),
                isTablet = isTablet,
            ) { NuTubeDownloadSettings.setHeight(app, heights[it]) }
        }
        if (settings.musicEnabled) {
            val music = rememberMusicDownloadSettings(profile)
            if (settings.videosEnabled) SettingsGroupDivider(isTablet = isTablet)
            if (music != null) DownloadChoiceRow(
                title = stringResource(R.string.dl_song_quality),
                description = stringResource(R.string.dl_song_quality_desc),
                choices = music.qualities,
                selected = music.quality,
                isTablet = isTablet,
                onPick = music.setQuality,
            ) else SettingsNavigationRow(
                title = stringResource(R.string.dl_song_quality),
                description = stringResource(R.string.dl_song_quality_desc),
                isTablet = isTablet,
                enabled = false,
                onClick = {},
            )
        }
    }
    MediaDownloads.backupRows = { isTablet ->
        val settings by LiveTvPreferences.settings.collectAsState()
        if (settings.musicEnabled) SettingsNavigationRow(
            title = stringResource(R.string.dl_drive),
            description = stringResource(R.string.dl_drive_desc),
            isTablet = isTablet,
            onClick = {
                SongDownloads.openDrive()
                MediaPages.open(MediaPages.MUSIC)
            },
        )
    }
}
