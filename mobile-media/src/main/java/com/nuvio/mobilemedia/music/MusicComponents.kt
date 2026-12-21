/*
 * Adapted from Nuvio One M (zoga2o3-ops/Nuvio-One-M, 4039fe24).
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.nuvio.mobilemedia.music

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import kotlinx.coroutines.launch
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import coil3.compose.AsyncImage
import com.music.bitchord.data.model.BrowseType
import com.music.bitchord.data.model.HomeShelf
import com.music.bitchord.data.model.ShelfItem
import com.music.bitchord.data.model.Song
import com.music.bitchord.data.model.artworkAt
import com.nuvio.mobilemedia.R
import kotlin.math.abs
import kotlin.math.max
import androidx.compose.ui.res.stringResource
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.LocalTextStyle
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.compositeOver

/**
 * Music colours and font follow the app's theme, so Music changes with the rest of the app.
 * [MusicTheme] sets them from MaterialTheme at the top of the Music page; until then
 * default dark colours are used.
 */
internal object MusicPalette {
    private var scheme by mutableStateOf<ColorScheme?>(null)
    private val fallback = darkColorScheme()
    private val cs get() = scheme ?: fallback

    internal fun use(colors: ColorScheme) { if (scheme != colors) scheme = colors }

    val background get() = cs.background
    val backgroundTop get() = lerp(cs.background, cs.surface, 0.5f)
    val surface get() = cs.surface
    val surfaceRaised get() = cs.surfaceVariant
    val surfaceFocused get() = cs.primaryContainer
    val border get() = cs.outline
    val text get() = cs.onBackground
    val textSecondary get() = cs.onSurfaceVariant
    val textMuted get() = cs.onSurfaceVariant.copy(alpha = 0.7f)
    val accent get() = cs.primary
    val accentPurple get() = cs.secondary
    val accentSoft get() = cs.primary.copy(alpha = 0.18f).compositeOver(cs.surface)
    val accentTeal get() = cs.secondary
    val accentCoral get() = cs.error
    val error get() = cs.error
}

private var musicFont by mutableStateOf<FontFamily?>(null)

/** The app's own font (from its text styles). */
internal val MusicSans: FontFamily get() = musicFont ?: FontFamily.Default

/** The display face is the same family, so headings and lyrics share one voice. */
internal val MusicDisplay: FontFamily get() = MusicSans

/** Picks up the app's theme colours and font for every Music screen below it. */
@Composable
internal fun MusicTheme(content: @Composable () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val font = MaterialTheme.typography.bodyLarge.fontFamily
    MusicPalette.use(colors)
    if (font != null && musicFont != font) musicFont = font
    CompositionLocalProvider(
        LocalTextStyle provides LocalTextStyle.current.merge(TextStyle(fontFamily = font)),
        content = content,
    )
}

/** Album light uses the theme, like the TV: raised card colour into the accent. */
@Suppress("UNUSED_PARAMETER")
internal fun musicAuroraColors(seed: String?): Pair<Color, Color> =
    MusicPalette.surfaceRaised to MusicPalette.accent

/** The spinning record that peeks out from behind the artwork. */
@Composable
internal fun MusicVinyl(
    colors: Pair<Color, Color>,
    modifier: Modifier = Modifier,
    spinning: Boolean = true
) {
    val transition = rememberInfiniteTransition(label = stringResource(R.string.touch_music_ui_musicvinyl))
    val angle by transition.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(
            animation = tween(26000, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = stringResource(R.string.touch_music_ui_musicvinylangle)
    )
    Canvas(
        modifier.graphicsLayer {
            rotationZ = if (spinning) angle else 0f
        }
    ) {
        val radius = size.minDimension / 2f
        drawCircle(Color(0xFF0A0A0C), radius)
        for (ring in 1..18) {
            drawCircle(
                color = Color.White.copy(alpha = 0.025f + (ring % 3) * 0.012f),
                radius = radius * (ring / 20f),
                style = Stroke(width = 1.1f)
            )
        }
        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(colors.first, colors.second),
                center = center,
                radius = radius * 0.36f
            ),
            radius = radius * 0.36f
        )
        drawCircle(Color(0xFF0B0B0D), radius = radius * 0.075f)
    }
}

/** A soft two-colour wash for the hero and the Now Playing screen. */
@Composable
internal fun MusicAuroraBackground(
    seed: String?,
    modifier: Modifier = Modifier
) {
    val (first, second) = musicAuroraColors(seed)
    Box(
        modifier.background(
            Brush.linearGradient(
                colors = listOf(
                    first.copy(alpha = 0.20f),
                    MusicPalette.background,
                    second.copy(alpha = 0.13f)
                )
            )
        )
    )
}

/**
 * Service metadata often arrives as stringResource(R.string.touch_music_ui_playlist_youtube_music). The app is called Nuvio,
 * so strip the provider name from descriptive lines without changing song or album titles.
 */
internal fun String.withoutMusicServiceBrand(): String = replace(
    Regex("""(?i)\s*[•·|]\s*YouTube Music"""),
    ""
)
    .replace("YouTube Music", "Music", ignoreCase = true)
    .replace("YouTube", "Music", ignoreCase = true)
    .trim()
    .trim('•', '·', '|', '-')
    .trim()

internal val MusicCardWidth = 154.dp

@Composable
internal fun MusicArtwork(
    url: String?,
    modifier: Modifier = Modifier,
    cornerRadius: Dp = 10.dp,
    iconSize: Dp = 30.dp,
    artworkPx: Int = 480,
    preferHighResolutionVideoThumbnail: Boolean = false,
) {
    val shape = RoundedCornerShape(cornerRadius)
    val (first, second) = musicAuroraColors(url)
    // Request large Google-hosted artwork and, for the full-screen player, try larger YouTube
    // video-thumbnail variants before falling back to the original image.
    val imageUrls = remember(url, artworkPx, preferHighResolutionVideoThumbnail) {
        artworkCandidates(url, artworkPx, preferHighResolutionVideoThumbnail)
    }
    var imageCandidateIndex by remember(url, artworkPx, preferHighResolutionVideoThumbnail) { mutableIntStateOf(0) }
    val imageUrl = imageUrls.getOrNull(imageCandidateIndex)
    Box(
        modifier
            .clip(shape)
            .background(
                Brush.linearGradient(
                    listOf(
                        first.copy(alpha = 0.62f),
                        second.copy(alpha = 0.40f),
                        Color(0xFF101015)
                    )
                )
            )
            .border(1.dp, Color.White.copy(alpha = 0.07f), shape),
        contentAlignment = Alignment.Center
    ) {
        if (imageUrl.isNullOrBlank()) {
            Icon(
                Icons.Default.MusicNote,
                contentDescription = null,
                tint = MusicPalette.text.copy(alpha = 0.75f),
                modifier = Modifier.size(iconSize)
            )
        } else {
            AsyncImage(
                model = imageUrl,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
                onError = {
                    if (imageCandidateIndex < imageUrls.lastIndex) imageCandidateIndex++
                },
            )
        }
    }
}

private fun artworkCandidates(url: String?, px: Int, preferHighResolutionVideoThumbnail: Boolean): List<String> {
    val sized = url?.artworkAt(px) ?: return emptyList()
    if (!preferHighResolutionVideoThumbnail) return listOf(sized)

    val match = Regex("""^(https?://i\.ytimg\.com/vi(?:_webp)?/[^/?]+/)([^/?]+)(\?.*)?$""", RegexOption.IGNORE_CASE)
        .matchEntire(url.orEmpty()) ?: return listOf(sized)
    val prefix = match.groupValues[1]
    val sourceFile = match.groupValues[2]
    val query = match.groupValues[3]
    val extension = sourceFile.substringAfterLast('.', "jpg")
    val sourceName = sourceFile.substringBeforeLast('.', sourceFile)
    if (sourceName !in setOf("default", "mqdefault", "hqdefault", "sddefault", "maxresdefault")) return listOf(sized)

    return listOf("maxresdefault", "sddefault")
        .map { "$prefix$it.$extension$query" }
        .plus(sized)
        .distinct()
}

@Composable
internal fun MusicCard(
    item: ShelfItem,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    val menu = LocalTrackMenu.current
    var focused by remember { mutableStateOf(false) }
    // Hold an album or playlist: Download (every song on it).
    var collectionMenu by remember { mutableStateOf(false) }
    if (collectionMenu) item.browseId?.let { CollectionMenu(it, item.title, item.subtitle, item.thumbnailUrl) { collectionMenu = false } }
    val scale by animateFloatAsState(
        targetValue = if (focused) 1.035f else 1f,
        animationSpec = tween(140),
        label = stringResource(R.string.touch_music_ui_musiccardscale)
    )
    val artShape = RoundedCornerShape(12.dp)
    val cardShape = RoundedCornerShape(14.dp)
    Column(
        modifier
            .width(MusicCardWidth)
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            }
            .onFocusChanged { focused = it.isFocused }
            .clip(cardShape)
            .background(if (focused) MusicPalette.surfaceRaised else Color.Transparent)
            .border(
                width = 2.dp,
                color = if (focused) Color.White else Color.Transparent,
                shape = cardShape
            )
            .combinedClickable(
                onClick = onClick,
                onLongClick = item.videoId?.takeUnless { it.contains(':') }?.let { id ->
                    { menu(Song(id, item.title, item.subtitle, item.thumbnailUrl, isVideo = item.isVideo)) }
                } ?: item.browseId?.takeIf(::isSongCollection)?.let { { collectionMenu = true } }
            )
            .padding(6.dp)
    ) {
        Box(
            Modifier
                .fillMaxWidth()
                .aspectRatio(if (item.isVideo) 16f / 9f else 1f)
                .clip(artShape)
        ) {
            MusicArtwork(
                url = item.thumbnailUrl,
                modifier = Modifier.fillMaxSize(),
                cornerRadius = 12.dp
            )
            // Drawn after the artwork, which otherwise covers a border on the container.
            if (focused) {
                Box(
                    Modifier
                        .matchParentSize()
                        .border(2.dp, Color.White.copy(alpha = 0.85f), artShape)
                )
            }
            // The mockup only reveals the play affordance on the focused card.
            if (item.videoId != null && focused) {
                Box(
                    Modifier
                        .align(Alignment.BottomEnd)
                        .padding(8.dp)
                        .size(29.dp)
                        .clip(CircleShape)
                        .background(Color(0xCC08070B))
                        .border(1.dp, Color.White.copy(alpha = 0.18f), CircleShape),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        Icons.Default.PlayArrow,
                        contentDescription = null,
                        tint = Color.White,
                        modifier = Modifier.size(15.dp)
                    )
                }
            }
        }
        Spacer(Modifier.height(8.dp))
        Text(
            text = item.title,
            color = MusicPalette.text,
            fontSize = 14.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        val subtitle = item.subtitle.withoutMusicServiceBrand()
        if (subtitle.isNotBlank()) {
            Spacer(Modifier.height(3.dp))
            Text(
                text = subtitle,
                color = MusicPalette.textSecondary,
                fontSize = 10.5.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
internal fun MusicShelfRow(
    shelf: HomeShelf,
    onItemClick: (ShelfItem, Int) -> Unit,
    compact: Boolean = false,
    modifier: Modifier = Modifier,
    /** Holding the row's title (Music Home: opens Edit Music Home). */
    onTitleHold: (() -> Unit)? = null,
) {
    Column(modifier.fillMaxWidth()) {
        Column(
            Modifier.then(if (onTitleHold != null) Modifier.combinedClickable(onClick = {}, onLongClick = onTitleHold) else Modifier)
                .padding(
                start = if (compact) 24.dp else 26.dp,
                end = if (compact) 16.dp else 26.dp
            )
        ) {
            Text(
                text = shelf.title,
                color = MusicPalette.text,
                fontFamily = MusicDisplay,
                fontSize = if (compact) 19.sp else 21.sp,
                lineHeight = if (compact) 22.sp else 24.sp,
                fontWeight = FontWeight.Bold
            )
            val shelfSubtitle = shelf.subtitle.withoutMusicServiceBrand()
            if (shelfSubtitle.isNotBlank()) {
                Spacer(Modifier.height(4.dp))
                Text(
                    text = shelfSubtitle,
                    color = MusicPalette.textSecondary,
                    fontSize = 10.5.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
        Spacer(Modifier.height(10.dp))
        LazyRow(
            contentPadding = PaddingValues(horizontal = if (compact) 16.dp else 27.dp),
            horizontalArrangement = Arrangement.spacedBy(if (compact) 10.dp else 14.dp)
        ) {
            itemsIndexed(
                items = shelf.items,
                key = { index, item ->
                    "${item.videoId ?: item.browseId ?: item.title}#$index"
                }
            ) { index, item ->
                MusicCard(item = item, onClick = { onItemClick(item, index) })
            }
        }
    }
}

@Composable
internal fun MusicTrackRow(
    song: Song,
    index: Int,
    isCurrent: Boolean,
    isPlaying: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    showArtwork: Boolean = true,
    compact: Boolean = false
) {
    val menu = LocalTrackMenu.current
    var focused by remember { mutableStateOf(false) }
    val background by animateColorAsState(
        targetValue = when {
            focused -> MusicPalette.surfaceFocused
            isCurrent -> MusicPalette.accentSoft
            else -> Color.Transparent
        },
        animationSpec = tween(120),
        label = stringResource(R.string.touch_music_ui_musictrackrowbackground)
    )
    Row(
        modifier
            .fillMaxWidth()
            .heightIn(min = if (compact) 54.dp else 64.dp)
            .onFocusChanged { focused = it.isFocused }
            .combinedClickable(onClick = onClick, onLongClick = { menu(song) })
            .clip(RoundedCornerShape(10.dp))
            .background(background)
            .border(
                width = 2.dp,
                color = if (focused) Color.White else Color.Transparent,
                shape = RoundedCornerShape(10.dp)
            )
            .padding(horizontal = if (compact) 6.dp else 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(if (compact) 8.dp else 14.dp)
    ) {
        Box(Modifier.width(if (compact) 23.dp else 26.dp), contentAlignment = Alignment.Center) {
            if (isCurrent) {
                Icon(
                    Icons.Default.GraphicEq,
                    contentDescription = null,
                    tint = MusicPalette.accent,
                    modifier = Modifier.size(20.dp)
                )
            } else {
                Text(
                    text = (index + 1).toString(),
                    color = if (focused) MusicPalette.textSecondary else MusicPalette.textMuted,
                    fontSize = 13.sp
                )
            }
        }
        if (showArtwork) {
            MusicArtwork(
                url = song.thumbnailUrl,
                modifier = Modifier.size(if (compact) 40.dp else 44.dp),
                cornerRadius = 7.dp,
                iconSize = 18.dp
            )
        }
        Column(Modifier.weight(1f)) {
            Text(
                text = song.title,
                color = if (isCurrent) MusicPalette.accent else MusicPalette.text,
                fontSize = if (compact) 13.sp else 14.sp,
                lineHeight = if (compact) 17.sp else TextUnit.Unspecified,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(Modifier.height(2.dp))
            Text(
                text = buildString {
                    append(song.artist)
                    if (!song.albumName.isNullOrBlank() && song.albumName != song.title) {
                        if (isNotEmpty()) append(" · ")
                        append(song.albumName)
                    }
                },
                color = MusicPalette.textSecondary,
                fontSize = 11.sp,
                lineHeight = if (compact) 15.sp else TextUnit.Unspecified,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        song.durationText?.takeIf { it.isNotBlank() }?.let { duration ->
            Text(
                text = duration,
                color = MusicPalette.textMuted,
                fontSize = 11.sp
            )
        }
    }
}

@Composable
internal fun MusicBrowseRow(
    title: String,
    subtitle: String,
    thumbnailUrl: String?,
    type: BrowseType,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    var focused by remember { mutableStateOf(false) }
    Row(
        modifier
            .fillMaxWidth()
            .height(68.dp)
            .onFocusChanged { focused = it.isFocused }
            .clickable(onClick = onClick)
            .clip(RoundedCornerShape(10.dp))
            .background(if (focused) MusicPalette.surfaceFocused else Color.Transparent)
            .border(
                width = 2.dp,
                color = if (focused) Color.White else Color.Transparent,
                shape = RoundedCornerShape(10.dp)
            )
            .padding(horizontal = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        MusicArtwork(
            url = thumbnailUrl,
            modifier = Modifier
                .size(48.dp)
                .clip(if (type == BrowseType.ARTIST) CircleShape else RoundedCornerShape(8.dp)),
            cornerRadius = if (type == BrowseType.ARTIST) 24.dp else 8.dp,
            iconSize = 18.dp
        )
        Column(Modifier.weight(1f)) {
            Text(
                text = title,
                color = MusicPalette.text,
                fontSize = 15.sp,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            val cleanSubtitle = subtitle.withoutMusicServiceBrand()
            if (cleanSubtitle.isNotBlank()) {
                Text(
                    text = cleanSubtitle,
                    color = MusicPalette.textSecondary,
                    fontSize = 12.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
        Text(
            text = when (type) {
                BrowseType.ALBUM -> stringResource(R.string.touch_music_ui_album)
                BrowseType.ARTIST -> stringResource(R.string.touch_music_ui_artist)
                BrowseType.PLAYLIST -> stringResource(R.string.touch_music_ui_playlist)
                BrowseType.OTHER -> ""
            },
            color = MusicPalette.textMuted,
            fontSize = 11.sp
        )
    }
}

@Composable
internal fun MusicPill(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    compact: Boolean = false
) {
    var focused by remember { mutableStateOf(false) }
    val scale by animateFloatAsState(
        targetValue = if (focused) 1.06f else 1f,
        animationSpec = tween(140),
        label = stringResource(R.string.touch_music_ui_musicpillscale)
    )
    val background by animateColorAsState(
        targetValue = when {
            selected -> MusicPalette.text
            focused -> MusicPalette.surfaceFocused
            else -> MusicPalette.surface
        },
        animationSpec = tween(140),
        label = stringResource(R.string.touch_music_ui_musicpillbackground)
    )
    Box(
        modifier
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            }
            .clip(RoundedCornerShape(50))
            .background(background)
            .border(
                width = 2.dp,
                color = when {
                    !focused -> Color.Transparent
                    selected -> MusicPalette.accent
                    else -> MusicPalette.text
                },
                shape = RoundedCornerShape(50)
            )
            .onFocusChanged { focused = it.isFocused }
            .clickable(onClick = onClick)
            .padding(
                horizontal = if (compact) 11.dp else 20.dp,
                vertical = if (compact) 7.dp else 9.dp
            ),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = label,
            color = if (selected) MusicPalette.background else MusicPalette.text,
            fontSize = if (compact) 12.sp else 14.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1
        )
    }
}

@Composable
internal fun MusicSectionHeader(
    title: String,
    modifier: Modifier = Modifier,
    subtitle: String? = null
) {
    Column(modifier.fillMaxWidth().padding(horizontal = 26.dp)) {
        Text(
            text = title,
            color = MusicPalette.text,
            fontFamily = MusicDisplay,
            fontSize = 21.sp,
            lineHeight = 24.sp,
            fontWeight = FontWeight.Bold
        )
        if (!subtitle.isNullOrBlank()) {
            Spacer(Modifier.height(4.dp))
            Text(
                text = subtitle,
                color = MusicPalette.textSecondary,
                fontSize = 10.5.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
internal fun MusicLoading(modifier: Modifier = Modifier) {
    Box(modifier, contentAlignment = Alignment.Center) {
        androidx.compose.material3.CircularProgressIndicator(
            color = MusicPalette.accent,
            strokeWidth = 3.dp,
            modifier = Modifier.size(38.dp)
        )
    }
}

@Composable
internal fun MusicErrorState(
    message: String,
    onRetry: () -> Unit,
    modifier: Modifier = Modifier
) {
    var focused by remember { mutableStateOf(false) }
    Column(
        modifier.fillMaxSize().padding(40.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(
            text = stringResource(R.string.touch_person_something_wrong),
            color = MusicPalette.text,
            fontSize = 24.sp,
            fontWeight = FontWeight.Bold
        )
        Spacer(Modifier.height(8.dp))
        Text(
            text = message,
            color = MusicPalette.textSecondary,
            fontSize = 14.sp
        )
        Spacer(Modifier.height(20.dp))
        Row(
            Modifier
                .clip(RoundedCornerShape(50))
                .background(if (focused) MusicPalette.text else MusicPalette.surfaceRaised)
                .border(
                    2.dp,
                    if (focused) MusicPalette.text else MusicPalette.border,
                    RoundedCornerShape(50)
                )
                .onFocusChanged { focused = it.isFocused }
                .clickable(onClick = onRetry)
                .padding(horizontal = 22.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Icon(
                Icons.Default.Refresh,
                contentDescription = null,
                tint = if (focused) MusicPalette.background else MusicPalette.text,
                modifier = Modifier.size(18.dp)
            )
            Text(
                text = stringResource(R.string.touch_whats_new_retry),
                color = if (focused) MusicPalette.background else MusicPalette.text,
                fontSize = 14.sp,
                fontWeight = FontWeight.SemiBold
            )
        }
    }
}

@Composable
internal fun MusicEmptyState(
    title: String,
    message: String,
    modifier: Modifier = Modifier
) {
    Column(
        modifier.fillMaxSize().padding(40.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Box(
            Modifier
                .size(84.dp)
                .clip(CircleShape)
                .background(MusicPalette.surfaceRaised),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                Icons.Default.MusicNote,
                contentDescription = null,
                tint = MusicPalette.textSecondary,
                modifier = Modifier.size(36.dp)
            )
        }
        Spacer(Modifier.height(18.dp))
        Text(
            text = title,
            color = MusicPalette.text,
            fontSize = 24.sp,
            fontWeight = FontWeight.Bold
        )
        Spacer(Modifier.height(6.dp))
        Text(
            text = message,
            color = MusicPalette.textSecondary,
            fontSize = 14.sp
        )
    }
}

/** "3:07" / "1:02:44"; negative or unknown lengths become "0:00". */
internal fun formatMusicTime(milliseconds: Long): String {
    val totalSeconds = max(0L, milliseconds / 1000L)
    val hours = totalSeconds / 3600L
    val minutes = (totalSeconds % 3600L) / 60L
    val seconds = totalSeconds % 60L
    return if (hours > 0) {
        "%d:%02d:%02d".format(hours, minutes, seconds)
    } else {
        "%d:%02d".format(minutes, seconds)
    }
}

internal val LocalTrackMenu = androidx.compose.runtime.staticCompositionLocalOf<(Song) -> Unit> {
    error("Music track menu missing")
}


/** An album or playlist browse id (not an artist or a page), whose songs can be downloaded at once. */
internal fun isSongCollection(browseId: String): Boolean =
    browseId.startsWith("MPREb") || browseId.startsWith("VL") || browseId.startsWith("OLAK5uy")

/** Hold an album or playlist card: Download every song on it (they go to Music › Local and the Downloads page). */
@Composable
internal fun CollectionMenu(browseId: String, title: String, subtitle: String, cover: String?, onDismiss: () -> Unit) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    var loading by remember { mutableStateOf(false) }
    val failed = stringResource(R.string.music_dl_collection_failed)
    LocalSheet(onDismiss = onDismiss) {
        SheetHeader(cover, title, subtitle)
        SheetRow(androidx.compose.material.icons.Icons.Default.Download, stringResource(R.string.music_dl_download),
            if (loading) stringResource(R.string.music_dl_collection_loading) else null, enabled = !loading) {
            loading = true
            scope.launch {
                val songs = com.music.bitchord.data.YtMusicRepository.allSongs(browseId).getOrNull()
                loading = false
                if (songs.isNullOrEmpty()) {
                    android.widget.Toast.makeText(context, failed, android.widget.Toast.LENGTH_SHORT).show()
                } else {
                    MusicDownloads.downloadAll(songs, collection = musicFolder(browseId, title))
                    android.widget.Toast.makeText(context,
                        context.resources.getQuantityString(R.plurals.music_dl_collection_added, songs.size, songs.size),
                        android.widget.Toast.LENGTH_SHORT).show()
                    onDismiss()
                }
            }
        }
    }
}
