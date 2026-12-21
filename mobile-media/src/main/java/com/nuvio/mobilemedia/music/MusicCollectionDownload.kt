/*
 * Copyright (C) 2026 ghbarker
 * Originally developed for Nuvio + IPTV
 * https://github.com/homelessbrian/NuvioPlusIPTV-Mobile
 *
 * SPDX-License-Identifier: GPL-3.0-only
 */
package com.nuvio.mobilemedia.music

import com.music.bitchord.data.YtMusicRepository
import com.music.bitchord.data.model.Song
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

// Scrolling loads only the visible pages. Only an explicit Download all should
// follow the remaining cursors. Keep the original track order and repeats for Play.
internal suspend fun collectionTracks(
    songs: List<Song>,
    continuation: String?,
    more: suspend (String) -> Result<YtMusicRepository.SongPage> = YtMusicRepository::moreSongs
): List<Song> {
    if (continuation.isNullOrBlank()) return songs
    val tracks = songs.toMutableList()
    val seen = mutableSetOf<String>()
    var cursor = continuation
    while (!cursor.isNullOrBlank()) {
        currentCoroutineContext().ensureActive()
        check(seen.add(cursor)) { "Repeated music page" }
        val page = more(cursor).getOrThrow()
        tracks.addAll(page.songs)
        cursor = page.continuation
    }
    return tracks
}

internal fun Song.canDownload() = videoId.isNotBlank() && localUri.isNullOrBlank()

// A playlist may contain the same track on several pages. A file belongs
// to the track, so preserve the first occurrence and any partial download.
internal fun queuedCollection(files: List<SongFile>, tracks: List<Song>): List<SongFile> {
    val pending = tracks.filter { it.canDownload() }.distinctBy { it.videoId }
        .associateByTo(linkedMapOf()) { it.videoId }
    val updated = files.map { file ->
        if (pending.remove(file.videoId) != null && file.status == MusicDownloadStatus.FAILED) {
            file.copy(status = MusicDownloadStatus.QUEUED, error = null)
        } else file
    }
    return updated + pending.values.map { SongFile(it, MusicDownloadStatus.QUEUED) }
}

internal data class CollectionProgress(
    val total: Int,
    val completed: Int,
    val active: Boolean,
    val paused: Boolean,
    val fraction: Float,
    val canQueue: Boolean
)

internal fun collectionProgress(
    tracks: List<Song>,
    morePages: Boolean,
    downloads: MusicDownloadsState,
    folder: MusicFolder? = null,
    saved: List<MusicFolder> = emptyList(),
): CollectionProgress {
    val items = downloads.items.associateBy { it.videoId }
    val ids = tracks.filter { it.canDownload() }.mapTo(mutableSetOf()) { it.videoId }
    var done = 0
    var active = 0
    var paused = 0
    var partial = 0f
    for (id in ids) {
        val item = items[id]
        when (item?.status) {
            MusicDownloadStatus.COMPLETE -> done++
            MusicDownloadStatus.DOWNLOADING, MusicDownloadStatus.PAUSED -> {
                active++
                if (item.status == MusicDownloadStatus.PAUSED) paused++
                partial += item.progress
            }
            MusicDownloadStatus.QUEUED -> active++
            else -> if (id in downloads.starting) active++
        }
    }
    // Download all can also group tracks that are already on the phone.
    val needsFolder = folder != null && ids.isNotEmpty() &&
        saved.none { it.id == folder.id && it.ids == ids.toList() }
    return CollectionProgress(
        total = ids.size, completed = done, active = active > 0,
        paused = active > 0 && (downloads.paused || paused == active),
        fraction = (done + partial) / ids.size.coerceAtLeast(1),
        canQueue = morePages || done + active < ids.size || needsFolder
    )
}
