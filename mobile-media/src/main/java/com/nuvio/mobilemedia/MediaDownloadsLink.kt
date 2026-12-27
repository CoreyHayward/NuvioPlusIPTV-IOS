/*
 * Copyright (C) 2026 ghbarker
 * Originally developed for Nuvio + IPTV
 * https://github.com/homelessbrian/NuvioPlusIPTV
 *
 * SPDX-License-Identifier: GPL-3.0-only
 */
package com.nuvio.mobilemedia

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import com.nuvio.mobilemedia.music.FolderSheetMode
import com.nuvio.mobilemedia.music.MusicAudioQuality
import com.nuvio.mobilemedia.music.MusicDownloadStatus
import com.nuvio.mobilemedia.music.MusicRuntime
import com.nuvio.mobilemedia.music.MusicTheme
import com.nuvio.mobilemedia.music.SongFolder
import com.nuvio.mobilemedia.music.SongFolderSheet
import com.nuvio.mobilemedia.music.byTrack
import com.nuvio.mobilemedia.music.decodeFolders
import com.nuvio.mobilemedia.music.songFromData
import com.nuvio.mobilemedia.music.songListFile
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import org.json.JSONArray
import java.io.File

/**
 * Settings › Downloads › When, as the app saved it ("nuvio_download_rules", kept per phone): "Only on Wi-Fi" and
 * "Keep going with the app closed". Music's song downloads follow these.
 */
internal object SharedDownloadRules {
    private const val FILE = "nuvio_download_rules"
    fun wifiOnly(context: Context) = context.getSharedPreferences(FILE, Context.MODE_PRIVATE).getBoolean("wifi_only", false)
    fun keepGoing(context: Context) = context.getSharedPreferences(FILE, Context.MODE_PRIVATE).getBoolean("keep_going", true)

    /** False while "Only on Wi-Fi" is on and the phone is on mobile data (or offline). */
    fun networkAllowed(context: Context): Boolean {
        if (!wifiOnly(context)) return true
        val manager = context.getSystemService(ConnectivityManager::class.java) ?: return true
        val caps = manager.getNetworkCapabilities(manager.activeNetwork) ?: return false
        return caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED)
    }
}

/** A song download as the app's Downloads page shows it. [status]: QUEUED, DOWNLOADING, PAUSED, COMPLETE or FAILED. */
data class SongDownloadInfo(
    val videoId: String,
    val title: String,
    val artist: String,
    val album: String?,
    val albumKey: String?,
    val artwork: String?,
    val bytes: Long,
    val total: Long,
    val status: String,
    val waitingForWifi: Boolean,
)

/** Music's downloads for the app's Downloads page and Settings › Downloads. */
object SongDownloads {
    /**
     * The phone's song downloads: live from Music while it's open for this profile, else read once from the
     * list Music keeps (songs can't be downloading then).
     */
    @OptIn(ExperimentalCoroutinesApi::class)
    fun items(app: Context, profile: Int): Flow<List<SongDownloadInfo>> = MusicRuntime.live.flatMapLatest { runtime ->
        if (runtime != null && runtime.profile == profile) {
            val store = runtime.musicDownloads
            val index = store.songFiles.collections.map { it.byTrack() }
            combine(store.state, store.songFiles.waitingForWifi, index) { state, wifi, folders ->
                state.items.map { item ->
                    val folder = folders[item.videoId]
                    SongDownloadInfo(
                        videoId = item.videoId,
                        title = item.song.title,
                        artist = item.song.artist,
                        album = folder?.title ?: item.song.albumName,
                        albumKey = folder?.let { "folder:" + it.id } ?: item.song.albumId ?: item.song.albumName?.let { "${item.song.artist}\u0000$it" },
                        artwork = item.song.thumbnailUrl,
                        bytes = item.bytes,
                        total = item.totalBytes,
                        status = item.status.name,
                        waitingForWifi = wifi && item.status == MusicDownloadStatus.DOWNLOADING,
                    )
                }
            }
        } else flow { emit(saved(app, profile)) }.flowOn(kotlinx.coroutines.Dispatchers.IO)
    }

    /** The songs in Music's saved list (files only; the older in-app ones need Music open to read). */
    private fun saved(app: Context, profile: Int): List<SongDownloadInfo> = runCatching {
        val file = songListFile(app.filesDir)
        if (!file.isFile) return@runCatching emptyList()
        val array = JSONArray(file.readText())
        val folders = decodeFolders(array.optJSONObject(array.length() - 1)?.optString("folders").orEmpty()).byTrack()
        (0 until array.length()).mapNotNull { i ->
            val o = array.getJSONObject(i)
            val song = songFromData(o.optJSONObject("song")?.toString()?.toByteArray(Charsets.UTF_8)) ?: return@mapNotNull null
            val folder = folders[song.videoId]
            val bytes = o.optLong("bytes")
            val status = o.optString("status").ifBlank { "FAILED" }
            SongDownloadInfo(
                videoId = song.videoId,
                title = song.title,
                artist = song.artist,
                album = folder?.title ?: song.albumName,
                albumKey = folder?.let { "folder:" + it.id } ?: song.albumId ?: song.albumName?.let { "${song.artist}\u0000$it" },
                artwork = song.thumbnailUrl,
                bytes = bytes,
                total = if (status == "COMPLETE") bytes else o.optLong("total"),
                // Nothing downloads while Music is closed: what was going waits.
                status = if (status == "DOWNLOADING") "QUEUED" else status,
                waitingForWifi = false,
            )
        }
    }.getOrDefault(emptyList())

    private fun downloads(profile: Int) = MusicRuntime.current?.takeIf { it.profile == profile }?.musicDownloads

    fun pause(profile: Int, videoId: String) { downloads(profile)?.pause(videoId) }
    fun resume(profile: Int, videoId: String) {
        val store = downloads(profile) ?: return
        val item = store.state.value.entry(videoId) ?: return
        if (item.status == MusicDownloadStatus.FAILED) store.retry(item) else store.resume(videoId)
    }
    fun remove(profile: Int, videoId: String) { downloads(profile)?.remove(videoId) }
    fun pauseAll(profile: Int) { downloads(profile)?.pauseAll() }
    fun resumeAll(profile: Int) { downloads(profile)?.resumeAll() }

    /** The app was left with "Keep going with the app closed" off: song downloads stop until it comes back. */
    fun hold(on: Boolean) {
        MusicRuntime.current?.musicDownloads?.songFiles?.hold(on)
    }

    /** Settings › Downloads › Only on Wi-Fi changed: Music's older download queue follows it too. */
    fun wifiChanged(on: Boolean) {
        MusicRuntime.current?.musicSettings?.setWifiOnlyDownloads(on)
    }

    /** Opens Music › Local (downloaded songs by album) the next time the Music page shows. */
    fun openLocal() { MusicBarLink.pending = MusicPageAction.Local }

    /** Opens Music's Google Drive page (backing up downloaded songs) the next time the Music page shows. */
    fun openDrive() { MusicBarLink.pending = MusicPageAction.Drive }
}

/** Music's rows of Settings › Downloads: where songs save, their quality. Null while Music starts. */
class MusicDownloadSettings internal constructor(
    val folderLabel: String,
    val inPhoneMusic: Boolean,
    val quality: Int,
    val qualities: List<String>,
    val setQuality: (Int) -> Unit,
)

@Composable
fun rememberMusicDownloadSettings(profile: Int): MusicDownloadSettings? {
    val app = LocalContext.current.applicationContext
    var ready by remember(profile) { mutableStateOf(MusicRuntime.current?.profile == profile) }
    LaunchedEffect(profile) {
        if (!ready) ready = runCatching { MobileMedia.ensureMusic(app, profile) }.getOrDefault(false)
    }
    val runtime by MusicRuntime.live.collectAsState()
    val live = runtime?.takeIf { ready && it.profile == profile } ?: return null
    val folder by live.musicDownloads.songFiles.folder.collectAsState()
    val quality by live.musicSettings.downloadQuality.collectAsState()
    val label = when (val f = folder) {
        SongFolder.PhoneMusic -> stringResource(R.string.music_dl_folder_music_short)
        SongFolder.OtherDownloads -> stringResource(R.string.music_dl_folder_downloads)
        is SongFolder.Picked -> f.label.ifBlank { stringResource(R.string.music_dl_folder_pick) }
    }
    val names = MusicAudioQuality.entries.map { stringResource(it.labelRes) + " · " + it.maxKbps + " kbps" }
    return MusicDownloadSettings(
        folderLabel = label,
        inPhoneMusic = folder == SongFolder.PhoneMusic,
        quality = quality.ordinal,
        qualities = names,
        setQuality = { live.musicSettings.setDownloadQuality(MusicAudioQuality.entries[it]) },
    )
}

/** "Save songs to": the phone's Music folder, the app's download folder, or a folder you choose. */
@Composable
fun SongFolderChooser(onDismiss: () -> Unit) {
    if (MusicRuntime.current == null) return
    MusicTheme { SongFolderSheet(FolderSheetMode.SaveTo, onDismiss) }
}
