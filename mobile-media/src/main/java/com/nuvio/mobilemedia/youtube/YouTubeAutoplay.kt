/*
 * Adapted from Nuvio One M (zoga2o3-ops/Nuvio-One-M, 4039fe24).
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.nuvio.mobilemedia.youtube

import androidx.compose.material3.MaterialTheme
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import com.nuvio.mobilemedia.R
import androidx.compose.ui.res.stringResource

/** When the up-next card appears, and when the next video is picked so it's ready in time. */
private const val SHOW_WITHIN_MS = 12_000L
internal const val PICK_WITHIN_MS = 45_000L

internal fun autoplayRemaining(duration: Long, position: Long): Long =
    if (duration > position && position >= 0) (duration - position).takeIf { it <= PICK_WITHIN_MS } ?: 0L else 0L

@Composable
internal fun NextVideoCard(item: YtItem?, remaining: Long, start: () -> Unit) {
    if (item == null || remaining !in 1..SHOW_WITHIN_MS) return
    val seconds = ((remaining + 999) / 1000).toInt().coerceAtLeast(1)
    Box(Modifier.fillMaxSize()) {
        Column(
            Modifier
                .align(Alignment.BottomEnd)
                // Above the seek bar and its buttons.
                .padding(end = 12.dp, bottom = 12.dp)
                .width(140.dp)
                .clip(RoundedCornerShape(10.dp))
                .background(MaterialTheme.colorScheme.surface.copy(alpha = 0.95f))
                .clickable { start() }
        ) {
            Box(Modifier.fillMaxWidth().aspectRatio(16f / 9f)) {
                AsyncImage(
                    model = item.thumbnail,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxWidth().aspectRatio(16f / 9f),
                )
            }
            Column(Modifier.padding(horizontal = 9.dp, vertical = 7.dp)) {
                Text(stringResource(R.string.touch_youtube_ui_up_next_in, seconds), color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                Text(item.title, color = Color.White, fontSize = 12.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}
