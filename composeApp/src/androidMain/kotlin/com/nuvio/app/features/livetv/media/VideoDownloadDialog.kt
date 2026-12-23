/*
 * Copyright (C) 2026 ghbarker
 * Originally developed for Nuvio + IPTV
 * https://github.com/homelessbrian/NuvioPlusIPTV-Mobile
 *
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.nuvio.app.features.livetv.media

import android.widget.Toast
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.nuvio.app.R
import com.nuvio.app.features.trailer.TrailerPlaybackResolver
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

@Composable
internal fun VideoDownloadDialog(
    profile: Int,
    clip: Clip,
    resolve: suspend (String) -> String? = TrailerPlaybackResolver::resolveSingleUrlFromYouTubeUrl,
    dismiss: () -> Unit,
) = key(profile, clip.id) {
    val app = LocalContext.current.applicationContext
    var choices by remember { mutableStateOf<List<VideoDownloadQuality>?>(null) }
    var selected by remember { mutableIntStateOf(0) }
    var message by remember { mutableIntStateOf(0) }
    LaunchedEffect(Unit) {
        try {
            val saved = withContext(Dispatchers.IO) {
                NuTubeDownloads.saved(app, profile).any { it.clip.id == clip.id }
            }
            if (saved) {
                message = R.string.nt_download_saved
                return@LaunchedEffect
            }
            if (NuTubeDownloads.queued(profile, clip.id)) {
                message = R.string.nt_download_waiting
                return@LaunchedEffect
            }
            // Settings › Downloads › NuTube video quality: a height set there downloads without asking.
            val height = NuTubeDownloadSettings.height(app)
            if (height > 0) {
                val started = NuTubeDownloads.start(app, profile, clip, height = height)
                Toast.makeText(app, if (started) R.string.nt_download_queued else R.string.nt_download_failed, Toast.LENGTH_SHORT).show()
                dismiss()
                return@LaunchedEffect
            }
            val source = checkNotNull(resolve(clip.watch))
            ensureActive()
            choices = downloadQualities(app, source)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            message = R.string.nt_download_failed
        }
    }
    AlertDialog(
        onDismissRequest = dismiss,
        title = { Text(clip.title, maxLines = 2, overflow = TextOverflow.Ellipsis) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (message != 0) Text(stringResource(message))
                else {
                    Text(stringResource(R.string.nt_download_detail))
                    Text(stringResource(R.string.nt_download_quality), style = MaterialTheme.typography.titleSmall)
                    val options = choices
                    if (options == null) LinearProgressIndicator()
                    else FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        options.forEachIndexed { index, quality ->
                            FilterChip(
                                selected = selected == index,
                                onClick = { selected = index },
                                label = { Text(quality.height?.let { "${it}p" } ?: stringResource(R.string.nt_download_original)) },
                            )
                        }
                    }
                }
            }
        },
        dismissButton = { TextButton(onClick = dismiss) { Text(stringResource(android.R.string.cancel)) } },
        confirmButton = {
            val quality = choices?.getOrNull(selected)
            if (quality != null) Button(onClick = {
                val started = NuTubeDownloads.start(app, profile, clip, quality)
                val text = if (started) R.string.nt_download_queued else R.string.nt_download_failed
                Toast.makeText(app, text, Toast.LENGTH_SHORT).show()
                dismiss()
            }) { Text(stringResource(R.string.nt_download)) }
        },
    )
}
