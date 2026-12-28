package com.nuvio.app.features.downloads

import androidx.compose.runtime.Composable

/** [choose] opens the system's folder picker, [clear] forgets the picked folder. */
internal class PlaylistDownloadFolderPicker(
    val folder: DownloadFolder?,
    val clear: () -> Unit,
    val choose: () -> Unit,
)

@Composable
internal expect fun rememberPlaylistDownloadFolderPicker(
    profileId: Int,
    onResult: (DownloadFolder?) -> Unit = {},
): PlaylistDownloadFolderPicker?
