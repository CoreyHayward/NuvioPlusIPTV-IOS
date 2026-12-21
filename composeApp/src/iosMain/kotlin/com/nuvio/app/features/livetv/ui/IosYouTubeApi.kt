package com.nuvio.app.features.livetv.ui

import io.ktor.client.HttpClient
import io.ktor.client.engine.darwin.Darwin
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.request.header
import io.ktor.client.request.post
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import io.ktor.client.request.setBody
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.URLBuilder
import io.ktor.http.contentType
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.add
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject
import nuvio.composeapp.generated.resources.Res
import nuvio.composeapp.generated.resources.touch_youtube_search_all
import nuvio.composeapp.generated.resources.touch_youtube_search_channels
import nuvio.composeapp.generated.resources.touch_youtube_search_live
import nuvio.composeapp.generated.resources.touch_youtube_search_shorts
import nuvio.composeapp.generated.resources.touch_youtube_search_videos

internal data class IosYouTubePlaylist(val id: String, val title: String, val videoCount: String)
internal data class IosYouTubeLibrary(
    val videos: List<IosVideoClip>,
    val playlists: List<IosYouTubePlaylist>,
    val continuation: String?,
)
internal data class IosYouTubeVideoPage(
    val videos: List<IosVideoClip>,
    val continuation: String?,
    val channelTitle: String? = null,
)
internal data class IosYouTubeFeedChannel(val name: String, val imageUrl: String, val id: String? = null)
internal data class IosYouTubeSubscriptions(
    val videos: List<IosVideoClip>,
    val shorts: List<IosVideoClip>,
    val topChannels: List<IosVideoClip>,
    val channels: List<IosVideoClip>,
    val continuation: String?,
)
internal enum class IosYouTubeSearchFilter(
    val label: org.jetbrains.compose.resources.StringResource,
    val innerTubeParams: String?,
) {
    ALL(Res.string.touch_youtube_search_all, null),
    VIDEOS(Res.string.touch_youtube_search_videos, "EgIQAQ=="),
    SHORTS(Res.string.touch_youtube_search_shorts, "EgIQCQ=="),
    CHANNELS(Res.string.touch_youtube_search_channels, "EgIQAg=="),
    LIVE(Res.string.touch_youtube_search_live, "EgJAAQ=="),
}
internal data class IosYouTubeComment(
    val id: String,
    val author: String,
    val text: String,
    val likes: String,
    val age: String,
    val repliesContinuation: String?,
)
internal data class IosYouTubeCommentPage(val comments: List<IosYouTubeComment>, val continuation: String?)

private const val IOS_YOUTUBE_TV_USER_AGENT =
    "Mozilla/5.0 (ChromiumStylePlatform) Cobalt/25.lts.30.1034943-gold (unlike Gecko), Unknown_TV_Unknown_0/Unknown (Unknown, Unknown)"

/** Authenticated TVHTML5 InnerTube calls used by both NuTube and the YouTube Music source. */
internal class IosYouTubeApi(private val accounts: IosYouTubeAccounts) {
    private val channelMetadataLock = Mutex()
    private val channelMetadataCache = linkedMapOf<String, IosYouTubeFeedChannel?>()
    private val client by lazy {
        HttpClient(Darwin) {
            expectSuccess = false
            install(HttpTimeout) {
                requestTimeoutMillis = 25_000
                connectTimeoutMillis = 20_000
                socketTimeoutMillis = 20_000
            }
        }
    }

    suspend fun search(query: String): List<IosVideoClip> {
        require(query.isNotBlank()) { "Enter a search term." }
        return videos("search", buildJsonObject { put("query", query.trim().take(250)) })
    }

    suspend fun searchPage(query: String, filter: IosYouTubeSearchFilter = IosYouTubeSearchFilter.ALL): IosYouTubeVideoPage {
        require(query.isNotBlank()) { "Enter a search term." }
        val body = buildJsonObject {
            put("query", query.trim().take(250))
            filter.innerTubeParams?.let { put("params", it) }
        }
        return videoPage("search", body, requireSignIn = true, includeChannels = filter == IosYouTubeSearchFilter.CHANNELS)
    }

    suspend fun homePage(): IosYouTubeVideoPage =
        videoPage("browse", buildJsonObject { put("browseId", "FEwhat_to_watch") }, requireSignIn = false)

    suspend fun trendingPage(): IosYouTubeVideoPage =
        videoPage("browse", buildJsonObject { put("browseId", "FEtrending") }, requireSignIn = false)

    suspend fun shortsPage(): IosYouTubeVideoPage {
        val page = videoPage("browse", buildJsonObject { put("browseId", "FEshorts") }, requireSignIn = false)
        return page.copy(videos = page.videos.filterNot { it.isLive }.map { it.copy(isShort = true) })
    }

    suspend fun categoryPage(browseId: String): IosYouTubeVideoPage =
        videoPage("browse", buildJsonObject { put("browseId", browseId) }, requireSignIn = false)

    suspend fun channelPage(
        channelId: String,
        sourceBrowseId: String? = null,
        sourceBrowseParams: String? = null,
    ): IosYouTubeVideoPage {
        require(channelId.startsWith("UC") && channelId.length > 2) { "This channel cannot be opened." }
        val candidatePages = mutableListOf<JsonElement>()
        // Match MediaServiceCore's BrowseApiHelper.getChannelVideosQuery(clientTV, channelId).
        // A plain channel browse returns the channel shell; the Videos tab needs its fixed params.
        val videosParams = "EgZ2aWRlb3PyBgQKAjoA"
        val browseId = sourceBrowseId?.takeIf { it.startsWith("UC") } ?: channelId
        val requireAccountContext = accounts.selected() != null
        var videoQuerySucceeded = false
        var lastVideoQueryFailure: Exception? = null
        suspend fun tryBrowse(body: JsonObject, videosQuery: Boolean = false): JsonElement? = try {
            request("browse", body, requireSignIn = requireAccountContext).also {
                if (videosQuery) videoQuerySucceeded = true
            }
        } catch (cancelled: kotlinx.coroutines.CancellationException) {
            throw cancelled
        } catch (failure: Exception) {
            if (videosQuery) lastVideoQueryFailure = failure
            null
        }

        val sourceParams = sourceBrowseParams?.takeIf(String::isNotBlank) ?: videosParams
        tryBrowse(buildJsonObject {
            put("browseId", browseId)
            put("params", sourceParams)
        }, videosQuery = true)?.let(candidatePages::add)
        if (browseId != channelId || sourceParams != videosParams) {
            tryBrowse(buildJsonObject {
                put("browseId", channelId)
                put("params", videosParams)
            }, videosQuery = true)?.let(candidatePages::add)
        }

        // The channel shell is useful for its display title and any endpoint-specific params, but
        // it is optional: the Videos-tab query above should still work if the shell request fails.
        val root = tryBrowse(buildJsonObject { put("browseId", channelId) })
        val tabEndpoint = root?.let(::findChannelVideosEndpoint)
        if (candidatePages.none { parseVideos(it).isNotEmpty() } && tabEndpoint != null &&
            (tabEndpoint.first != channelId || tabEndpoint.second != videosParams)
        ) {
            tryBrowse(buildJsonObject {
                put("browseId", tabEndpoint.first)
                tabEndpoint.second.takeIf(String::isNotBlank)?.let { put("params", it) }
            }, videosQuery = true)?.let(candidatePages::add)
        }
        // YouTube's stable uploads playlist is UC… -> UU…. InnerTube browse uses playlist ids
        // with a VL prefix; bare UU… can return a successful but empty channel shell.
        if (candidatePages.none { parseVideos(it).isNotEmpty() }) {
            tryBrowse(buildJsonObject {
                put("browseId", "VL" + "UU" + channelId.removePrefix("UC"))
            }, videosQuery = true)?.let(candidatePages::add)
        }
        if (!videoQuerySucceeded) {
            error(lastVideoQueryFailure?.message ?: "YouTube could not load this channel's videos.")
        }
        root?.let(candidatePages::add)
        // A channel's Videos tab can return an empty shell with a continuation token. Prefer a
        // page that actually contains uploads so that shell doesn't hide the stable UU… feed.
        val uploadsPage = candidatePages.firstOrNull { parseVideos(it).isNotEmpty() }
            ?: candidatePages.firstOrNull { continuation(it) != null }
            ?: candidatePages.firstOrNull()
            ?: error("YouTube could not load this channel's videos.")
        val channelTitle = root?.let(::parseFeedChannel)?.name?.takeIf(String::isNotBlank)
        return IosYouTubeVideoPage(parseVideos(uploadsPage), continuation(uploadsPage), channelTitle)
    }

    /** Resolve channel byline and artwork for feed cards, including cards that omit channel IDs. */
    suspend fun feedChannel(channelId: String, videoId: String = ""): IosYouTubeFeedChannel? = channelMetadataLock.withLock {
        val knownChannelId = channelId.takeIf { it.startsWith("UC") && it.length > 2 }
        val videoKey = videoId.takeIf(String::isNotBlank)?.let { "video:$it" }
        val initialKey = knownChannelId?.let { "channel:$it" } ?: videoKey ?: return null
        // Match the upstream FeedChannels cache: a failed or incomplete lookup is not a
        // permanent answer. YouTube sometimes returns an empty channel shell before the
        // account-scoped feed has finished settling; later cards should be allowed to retry.
        channelMetadataCache[initialKey]?.let { return it }

        var resolvedId = knownChannelId
        var fallbackName = ""
        var fallbackImage = ""
        if (resolvedId == null && !videoId.isNullOrBlank()) {
            val details = try {
                val player = request("player", buildJsonObject { put("videoId", videoId) }, requireSignIn = false)
                findVideoDetails(player)
            } catch (cancelled: kotlinx.coroutines.CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                null
            }
            resolvedId = details?.channelId?.takeIf { it.startsWith("UC") && it.length > 2 }
            fallbackName = details?.author.orEmpty()
            fallbackImage = details?.imageUrl.orEmpty()
        }

        val channelKey = resolvedId?.let { "channel:$it" }
        if (channelKey != null) {
            val cached = channelMetadataCache[channelKey]
            if (cached != null) {
                channelMetadataCache[initialKey] = cached
                return cached
            }
        }
        val channel = if (resolvedId != null) {
            try {
                val page = request("browse", buildJsonObject { put("browseId", resolvedId) }, requireSignIn = false)
                parseFeedChannel(page)
            } catch (cancelled: kotlinx.coroutines.CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                null
            }
        } else null
        val details = when {
            channel != null -> channel.copy(
                name = channel.name.ifBlank { fallbackName },
                imageUrl = channel.imageUrl.ifBlank { fallbackImage },
                id = resolvedId,
            )
            fallbackName.isNotBlank() || fallbackImage.isNotBlank() -> IosYouTubeFeedChannel(fallbackName, fallbackImage, resolvedId)
            else -> null
        }
        if (details != null && (details.name.isNotBlank() || details.imageUrl.isNotBlank())) {
            channelMetadataCache[initialKey] = details
            if (channelKey != null) channelMetadataCache[channelKey] = details
        }
        while (channelMetadataCache.size > 256) channelMetadataCache.entries.iterator().run { next(); remove() }
        details
    }

    private data class IosYouTubeVideoAuthor(val channelId: String?, val author: String, val imageUrl: String)

    private fun findVideoDetails(root: JsonElement): IosYouTubeVideoAuthor? {
        var found: IosYouTubeVideoAuthor? = null
        fun visit(value: JsonElement, depth: Int) {
            if (found != null || depth > 28) return
            when (value) {
                is JsonArray -> value.forEach { visit(it, depth + 1) }
                is JsonObject -> {
                    val details = value["videoDetails"] as? JsonObject
                    if (details != null) {
                        found = IosYouTubeVideoAuthor(
                            channelId = details.string("channelId").takeIf(String::isNotBlank),
                            author = details.string("author"),
                            imageUrl = details.obj("authorThumbnail")?.let(::bestThumbnail).orEmpty(),
                        )
                    } else value.values.forEach { visit(it, depth + 1) }
                }
                else -> Unit
            }
        }
        visit(root, 0)
        return found
    }

    suspend fun continuationPage(
        token: String,
        requireSignIn: Boolean = true,
        filter: IosYouTubeSearchFilter = IosYouTubeSearchFilter.ALL,
    ): IosYouTubeVideoPage = videoPage(
        "browse",
        buildJsonObject { put("continuation", token) },
        requireSignIn = requireSignIn,
        includeChannels = filter == IosYouTubeSearchFilter.CHANNELS,
    )

    suspend fun subscriptionsPage(): IosYouTubeVideoPage =
        videoPage("browse", buildJsonObject { put("browseId", "FEsubscriptions") }, requireSignIn = true)

    suspend fun subscriptionsData(): IosYouTubeSubscriptions {
        var lastFailure: Exception? = null
        repeat(3) { attempt ->
            try {
                val root = request("browse", buildJsonObject { put("browseId", "FEsubscriptions") }, requireSignIn = true)
                return parseSubscriptions(root)
            } catch (cancelled: kotlinx.coroutines.CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                lastFailure = failure
                if (attempt < 2) kotlinx.coroutines.delay(300L * (attempt + 1))
            }
        }
        throw lastFailure ?: IllegalStateException("Could not load YouTube subscriptions.")
    }

    suspend fun historyPage(): IosYouTubeVideoPage =
        videoPage("browse", buildJsonObject { put("browseId", "FEhistory") }, requireSignIn = true)

    suspend fun watchLaterPage(): IosYouTubeVideoPage =
        videoPage("browse", buildJsonObject { put("browseId", "VLWL") }, requireSignIn = true)

    suspend fun subscriptions(): List<IosVideoClip> =
        videos("browse", buildJsonObject { put("browseId", "FEsubscriptions") })

    suspend fun history(): List<IosVideoClip> =
        videos("browse", buildJsonObject { put("browseId", "FEhistory") })

    suspend fun watchLater(): List<IosVideoClip> =
        videos("browse", buildJsonObject { put("browseId", "VLWL") })

    suspend fun library(): IosYouTubeLibrary {
        val root = request("browse", buildJsonObject { put("browseId", "FElibrary") })
        return parseLibrary(root)
    }

    suspend fun playlistPage(playlistId: String): IosYouTubeVideoPage =
        videoPage("browse", buildJsonObject { put("browseId", "VL${playlistId.removePrefix("VL")}") })

    suspend fun commentsPage(videoId: String, token: String? = null): IosYouTubeCommentPage {
        val body = buildJsonObject {
            if (token == null) put("videoId", videoId) else put("continuation", token)
        }
        val root = request("next", body, requireSignIn = false)
        return IosYouTubeCommentPage(parseComments(root), continuation(root))
    }

    suspend fun setVideoRating(videoId: String, rating: String) {
        require(rating in setOf("like", "dislike", "remove"))
        val endpoint = when (rating) {
            "like" -> "like/like"
            "dislike" -> "like/dislike"
            else -> "like/removelike"
        }
        request(endpoint, buildJsonObject { putJsonObject("target") { put("videoId", videoId) } })
    }

    suspend fun setCommentRating(commentId: String, rating: String) {
        require(commentId.isNotBlank() && rating in setOf("like", "remove"))
        request(
            if (rating == "like") "like/like" else "like/removelike",
            buildJsonObject { putJsonObject("target") { put("commentId", commentId) } },
        )
    }

    suspend fun setChannelSubscription(channelId: String, subscribed: Boolean) {
        require(channelId.startsWith("UC") && channelId.length > 2) { "This channel cannot be subscribed to." }
        val endpoint = if (subscribed) "subscription/subscribe" else "subscription/unsubscribe"
        request(endpoint, buildJsonObject {
            put("channelIds", kotlinx.serialization.json.buildJsonArray { add(kotlinx.serialization.json.JsonPrimitive(channelId)) })
        })
    }

    suspend fun addVideoToPlaylist(playlistId: String, videoId: String) {
        require(playlistId.isNotBlank() && IosVideoLibrary.isVideoId(videoId))
        request("playlist/edit", buildJsonObject {
            put("playlistId", playlistId.removePrefix("VL"))
            put("actions", kotlinx.serialization.json.buildJsonArray {
                add(buildJsonObject {
                    put("action", "ACTION_ADD_VIDEO")
                    put("addedVideoId", videoId)
                })
            })
        })
    }

    private suspend fun videos(endpoint: String, body: JsonObject): List<IosVideoClip> =
        parseVideos(request(endpoint, body))

    private suspend fun videoPage(
        endpoint: String,
        body: JsonObject,
        requireSignIn: Boolean = true,
        includeChannels: Boolean = false,
    ): IosYouTubeVideoPage {
        val root = request(endpoint, body, requireSignIn)
        return IosYouTubeVideoPage(parseVideos(root, includeChannels), continuation(root))
    }

    private suspend fun request(
        endpoint: String,
        body: JsonObject,
        requireSignIn: Boolean = true,
        retryUnauthorized: Boolean = true,
    ): JsonElement {
        val auth = try {
            accounts.auth()
        } catch (cancelled: kotlinx.coroutines.CancellationException) {
            throw cancelled
        } catch (failure: Exception) {
            if (requireSignIn) throw failure else null
        }
        if (requireSignIn && auth == null) error("Sign in to YouTube to browse this account library.")
        val publicConfig = if (auth == null) accounts.apiConfiguration() else null
        val apiKey = auth?.apiKey ?: publicConfig?.apiKey.orEmpty()
        val version = auth?.clientVersion ?: publicConfig?.clientVersion.orEmpty()
        val visitorData = auth?.visitorData ?: publicConfig?.visitorData.orEmpty()
        require(apiKey.isNotBlank()) { "YouTube did not provide its InnerTube API key." }
        val url = URLBuilder("https://www.youtube.com/youtubei/v1/" + endpoint).apply {
            parameters.append("key", apiKey)
            parameters.append("prettyPrint", "false")
        }.buildString()
        val contextualBody = buildJsonObject {
            putJsonObject("context") {
                putJsonObject("client") {
                    put("clientName", "TVHTML5")
                    put("clientVersion", version)
                    put("clientScreen", "WATCH")
                    put("userAgent", IOS_YOUTUBE_TV_USER_AGENT)
                    put("hl", "en")
                    put("gl", "US")
                    put("acceptLanguage", "en-US,en")
                    put("acceptRegion", "US")
                    put("utcOffsetMinutes", "0")
                    visitorData.takeIf(String::isNotBlank)?.let { put("visitorData", it) }
                    putJsonObject("tvAppInfo") {
                        put("appQuality", "TV_APP_QUALITY_FULL_ANIMATION")
                        put("zylonLeftNav", true)
                    }
                    put("webpSupport", false)
                    put("animatedWebpSupport", true)
                }
                putJsonObject("request") { put("useSsl", true) }
                putJsonObject("user") {
                    put("enableSafetyMode", false)
                    put("lockedSafetyMode", false)
                    auth?.dataSyncId?.takeIf(String::isNotBlank)?.let { dataSyncId ->
                        put("onBehalfOfUser", dataSyncId)
                    }
                }
            }
            put("racyCheckOk", true)
            put("contentCheckOk", true)
            body.forEach { (key, value) -> put(key, value) }
        }
        val response = client.post(url) {
            auth?.let { header("Authorization", "Bearer " + it.accessToken) }
            header("User-Agent", IOS_YOUTUBE_TV_USER_AGENT)
            header("Referer", "https://www.youtube.com/tv")
            header("X-YouTube-Client-Name", "7")
            header("X-YouTube-Client-Version", version)
            if (auth != null) {
                header("X-Goog-AuthUser", "0")
                auth.pageIdToken.takeIf(String::isNotBlank)?.let { pageId -> header("X-Goog-PageId", pageId) }
            }
            header("Origin", "https://www.youtube.com")
            header("Accept-Language", "en-US,en;q=0.9")
            contentType(ContentType.Application.Json)
            setBody(contextualBody.toString())
        }
        val raw = response.bodyAsText()
        require(raw.length <= 12 * 1024 * 1024) { "YouTube returned an oversized account library." }
        if (response.status.value == 401 && auth != null && retryUnauthorized) {
            accounts.invalidateAccessToken(auth.accessToken)
            return request(endpoint, body, requireSignIn, retryUnauthorized = false)
        }
        check(response.status.value in 200..299) { "YouTube $endpoint request returned HTTP " + response.status.value + "." }
        return runCatching { Json.parseToJsonElement(raw) }
            .getOrElse { error("YouTube returned unreadable account data.") }
    }

    private fun parseVideos(root: JsonElement, includeChannels: Boolean = false): List<IosVideoClip> {
        val found = linkedMapOf<String, IosVideoClip>()
        fun visit(value: JsonElement, depth: Int) {
            if (depth > 32 || found.size >= 250) return
            when (value) {
                is JsonArray -> value.forEach { visit(it, depth + 1) }
                is JsonObject -> {
                    val channelRenderer = if (includeChannels) sequenceOf(
                        "channelRenderer",
                        "gridChannelRenderer",
                        "compactChannelRenderer",
                    ).firstNotNullOfOrNull { value[it] as? JsonObject } else null
                    val renderer = sequenceOf(
                        "videoRenderer",
                        "gridVideoRenderer",
                        "compactVideoRenderer",
                        "pivotVideoRenderer",
                        "tvMusicVideoRenderer",
                        "playlistVideoRenderer",
                        "playlistPanelVideoRenderer",
                        "reelItemRenderer",
                    ).firstNotNullOfOrNull { value[it] as? JsonObject }
                    val shortsRenderer = value["shortsLockupViewModel"] as? JsonObject
                    val tileRenderer = value["tileRenderer"] as? JsonObject
                    val lockupRenderer = value["lockupViewModel"] as? JsonObject
                    when {
                        channelRenderer != null -> {
                            val id = channelRenderer.string("channelId").ifBlank { channelRenderer.browseChannelId() }
                            if (id.startsWith("UC") && id.length > 2) {
                                found[id] = IosVideoClip(
                                    id = id,
                                    title = channelRenderer.label("title")
                                        .ifBlank { channelRenderer.findText("title").orEmpty() }
                                        .ifBlank { "YouTube channel" },
                                    channel = channelRenderer.label("subscriberCountText"),
                                    channelId = id,
                                    thumbnailUrl = channelRenderer.thumbnailUrl(),
                                    isChannel = true,
                                    channelHandle = channelRenderer.label("channelHandleText").ifBlank { channelRenderer.findChannelHandle() },
                                    sourceBrowseId = channelRenderer.endpointBrowseId().takeIf(String::isNotBlank),
                                    sourceBrowseParams = channelRenderer.endpointBrowseParams().takeIf(String::isNotBlank),
                                )
                            }
                        }
                        shortsRenderer != null -> {
                            val id = shortsRenderer.findString("videoId").orEmpty().takeIf(IosVideoLibrary::isVideoId)
                            if (id != null) {
                                val metadata = shortsRenderer.obj("overlayMetadata")
                                found[id] = IosVideoClip(
                                    id = id,
                                    title = metadata?.label("primaryText").orEmpty().ifBlank { id },
                                    channel = metadata?.label("secondaryText").orEmpty(),
                                    isShort = true,
                                    thumbnailUrl = shortsRenderer.thumbnailUrl(),
                                )
                            }
                            shortsRenderer.values.forEach { visit(it, depth + 1) }
                        }
                        tileRenderer != null || lockupRenderer != null -> {
                            val modernRenderer = tileRenderer ?: lockupRenderer ?: return
                            val id = modernRenderer.findString("videoId").orEmpty().takeIf(IosVideoLibrary::isVideoId)
                            if (id != null) {
                                val contentType = modernRenderer.findString("contentType").orEmpty()
                                val title = modernRenderer.findText("title").orEmpty().ifBlank { id }
                                val subtitle = modernRenderer.findText("subtitle").orEmpty()
                                val isShort = contentType.contains("SHORT", ignoreCase = true) ||
                                    modernRenderer.findString("style").orEmpty().contains("SHORTS", ignoreCase = true)
                                found[id] = IosVideoClip(
                                    id = id,
                                    title = title,
                                    channel = subtitle,
                                    duration = modernRenderer.findText("lengthText").orEmpty(),
                                    channelId = modernRenderer.findString("channelId")
                                        ?.takeIf { it.startsWith("UC") }
                                        ?: modernRenderer.findString("browseId")?.takeIf { it.startsWith("UC") }
                                        ?: modernRenderer.ownerChannelId(),
                                    isShort = isShort,
                                    isLive = modernRenderer.hasLiveBadge(),
                                    thumbnailUrl = modernRenderer.thumbnailUrl(),
                                    percentWatched = modernRenderer.findInt("percentDurationWatched")
                                        ?: modernRenderer.findInt("startPercent")
                                        ?: 0,
                                )
                            }
                            modernRenderer.values.forEach { visit(it, depth + 1) }
                        }
                        renderer != null -> {
                            val id = renderer.string("videoId").takeIf(IosVideoLibrary::isVideoId)
                                ?: renderer.findString("videoId")?.takeIf(IosVideoLibrary::isVideoId)
                            if (id != null) {
                                found[id] = IosVideoClip(
                                    id = id,
                                    title = renderer.label("title").ifBlank { renderer.label("primaryText") }.ifBlank { id },
                                    channel = renderer.label("ownerText")
                                        .ifBlank { renderer.label("shortBylineText") }
                                        .ifBlank { renderer.label("longBylineText") },
                                    duration = renderer.label("lengthText")
                                        .ifBlank { renderer.label("lengthSeconds") },
                                    channelId = renderer.ownerChannelId(),
                                    isShort = value.containsKey("reelItemRenderer") || value.containsKey("tvMusicVideoRenderer") &&
                                        renderer.label("badges").contains("short", ignoreCase = true),
                                    isLive = renderer.containsKey("upcomingEventData") ||
                                        renderer.label("badges").contains("live", ignoreCase = true) ||
                                        renderer.label("lengthText").equals("LIVE", ignoreCase = true),
                                    thumbnailUrl = renderer.thumbnailUrl(),
                                    hasNew = renderer.hasNewContent(),
                                    percentWatched = renderer.findInt("percentDurationWatched")
                                        ?: renderer.findInt("percentWatched")
                                        ?: 0,
                                )
                            }
                        }
                        else -> value.values.forEach { visit(it, depth + 1) }
                    }
                }
                else -> Unit
            }
        }
        visit(root, 0)
        return found.values.toList()
    }

    private fun parseFeedChannel(root: JsonElement): IosYouTubeFeedChannel? {
        var found: IosYouTubeFeedChannel? = null
        fun visit(value: JsonElement, depth: Int) {
            if (depth > 36 || found != null) return
            when (value) {
                is JsonArray -> value.forEach { visit(it, depth + 1) }
                is JsonObject -> {
                    val renderer = (value["channelMetadataRenderer"] as? JsonObject)
                        ?: (value["c4TabbedHeaderRenderer"] as? JsonObject)
                        ?: (value["channelHeaderRenderer"] as? JsonObject)
                    if (renderer != null) {
                        val name = renderer.label("title")
                        val avatar = renderer.obj("avatar")?.let(::bestThumbnail)
                            ?: renderer.obj("thumbnail")?.let(::bestThumbnail)
                        if (name.isNotBlank() || !avatar.isNullOrBlank()) {
                            found = IosYouTubeFeedChannel(name, avatar.orEmpty())
                        }
                    } else value.values.forEach { visit(it, depth + 1) }
                }
                else -> Unit
            }
        }
        visit(root, 0)
        return found
    }

    private fun findChannelVideosEndpoint(root: JsonElement): Pair<String, String>? {
        var found: Pair<String, String>? = null
        fun visit(value: JsonElement, depth: Int) {
            if (depth > 36 || found != null) return
            when (value) {
                is JsonArray -> value.forEach { visit(it, depth + 1) }
                is JsonObject -> {
                    val tab = value["tabRenderer"] as? JsonObject
                    if (tab != null && tab.label("title").equals("Videos", ignoreCase = true)) {
                        val endpoint = tab.obj("endpoint")?.obj("browseEndpoint")
                            ?: tab.obj("navigationEndpoint")?.obj("browseEndpoint")
                        val browseId = endpoint?.string("browseId").orEmpty()
                        if (browseId.startsWith("UC")) {
                            found = browseId to endpoint?.string("params").orEmpty()
                            return
                        }
                    }
                    value.values.forEach { visit(it, depth + 1) }
                }
                else -> Unit
            }
        }
        visit(root, 0)
        return found
    }

    private fun bestThumbnail(value: JsonObject): String? =
        (value["thumbnails"] as? JsonArray).orEmpty()
            .mapNotNull { it as? JsonObject }
            .mapNotNull { thumbnail ->
                val url = thumbnail.string("url")
                val size = (thumbnail["width"] as? JsonPrimitive)?.content?.toIntOrNull()?.let { width ->
                    width * ((thumbnail["height"] as? JsonPrimitive)?.content?.toIntOrNull() ?: width)
                } ?: 0
                url.takeIf { it.startsWith("https://", ignoreCase = true) }?.let { size to it }
            }
            .maxByOrNull { it.first }
            ?.second

    private fun parseLibrary(root: JsonElement): IosYouTubeLibrary {
        val videos = parseVideos(root)
        val playlists = linkedMapOf<String, IosYouTubePlaylist>()
        fun visit(value: JsonElement, depth: Int) {
            if (depth > 32 || playlists.size >= 100) return
            when (value) {
                is JsonArray -> value.forEach { visit(it, depth + 1) }
                is JsonObject -> {
                    val renderer = sequenceOf("playlistRenderer", "gridPlaylistRenderer", "compactPlaylistRenderer")
                        .firstNotNullOfOrNull { value[it] as? JsonObject }
                    if (renderer != null) {
                        val id = renderer.string("playlistId").ifBlank { renderer.string("browseId") }
                        val title = renderer.label("title")
                        if (id.isNotBlank() && title.isNotBlank()) {
                            playlists[id] = IosYouTubePlaylist(id, title, renderer.label("videoCount"))
                        }
                    } else value.values.forEach { visit(it, depth + 1) }
                }
                else -> Unit
            }
        }
        visit(root, 0)
        return IosYouTubeLibrary(videos, playlists.values.toList(), continuation(root))
    }

    private fun parseSubscriptions(root: JsonElement): IosYouTubeSubscriptions {
        val page = root as? JsonObject
        val tvBrowse = page?.obj("contents")?.obj("tvBrowseRenderer")
        val tvBrowseContent = tvBrowse?.obj("content")
        val rootContent = tvBrowseContent?.obj("tvSurfaceContentRenderer")?.obj("content")
        // The TV page can split the secondary navigation into several sections. Android's
        // BrowseHelper returns tabs across those sections; looking only at section zero can miss
        // every subscribed channel while still making the page look successfully empty.
        val navSections = tvBrowseContent?.obj("tvSecondaryNavRenderer")?.get("sections") as? JsonArray
        val channelTabs = navSections?.flatMap { sectionWrapper ->
            val section = sectionWrapper as? JsonObject ?: return@flatMap emptyList()
            val sectionRenderer = section.obj("tvSecondaryNavSectionRenderer") ?: section
            val tabs = sectionRenderer.get("tabs") as? JsonArray ?: return@flatMap emptyList()
            tabs.mapNotNull { wrapper ->
                val item = wrapper as? JsonObject ?: return@mapNotNull null
                item.obj("tabRenderer") ?: item.obj("expandableTabRenderer")
            }
        }.orEmpty()
        val subscriptionsTab = channelTabs.firstOrNull { it.endpointBrowseId() == "FEsubscriptions" }
            ?: channelTabs.firstOrNull()
        val selectedContent = subscriptionsTab?.obj("content")
        val selectedTvContent = selectedContent?.obj("tvSurfaceContentRenderer")?.obj("content")
        val rootGridItems = rootContent?.obj("gridRenderer")?.get("items")
        val rootPlaylistItems = rootContent?.obj("twoColumnRenderer")?.obj("rightColumn")
            ?.obj("playlistVideoListRenderer")?.get("contents")
        val rootSectionItems = rootContent?.obj("sectionListRenderer")?.get("contents") as? JsonArray
        val rootShelfItems = rootSectionItems?.firstOrNull { item ->
            (item as? JsonObject)?.containsKey("shelfRenderer") == true
        }
        // Prefer the selected FEsubscriptions tab. Some TV responses include an empty root grid
        // for the channel navigation alongside the real feed under the selected tab; choosing the
        // first non-null container makes that empty grid look like a successful empty feed.
        val feedCandidates = listOfNotNull(
            selectedContent?.obj("sectionListRenderer")?.get("contents"),
            selectedContent?.obj("richGridRenderer")?.get("contents"),
            selectedTvContent?.obj("richGridRenderer")?.get("contents"),
            selectedTvContent?.obj("gridRenderer")?.get("items"),
            selectedTvContent?.obj("sectionListRenderer")?.get("contents"),
            selectedTvContent?.obj("twoColumnRenderer")?.obj("rightColumn")
                ?.obj("playlistVideoListRenderer")?.get("contents"),
            selectedContent?.obj("gridRenderer")?.get("items"),
            rootGridItems,
            rootPlaylistItems,
            rootShelfItems,
            rootSectionItems,
        )
        val feedItems = feedCandidates.firstOrNull { candidate -> parseVideos(candidate).isNotEmpty() }
        val feedRoot = (subscriptionsTab ?: rootContent) ?: root
        val hasRecognizedLayout = channelTabs.isNotEmpty() || rootGridItems != null || rootPlaylistItems != null ||
            feedCandidates.isNotEmpty() || rootContent?.obj("sectionListRenderer") != null
        check(hasRecognizedLayout) {
            "YouTube returned an unsupported Subscriptions layout. Refresh the page or try again later."
        }
        data class Shelf(val title: String, val videos: List<IosVideoClip>, val isShorts: Boolean)
        val shelves = mutableListOf<Shelf>()
        fun collectShelves(value: JsonElement, depth: Int) {
            if (depth > 32) return
            when (value) {
                is JsonArray -> value.forEach { collectShelves(it, depth + 1) }
                is JsonObject -> {
                    val renderer = (value["shelfRenderer"] as? JsonObject)
                        ?: (value["richShelfRenderer"] as? JsonObject)
                        ?: (value["gridRenderer"] as? JsonObject)
                        ?: (value["playlistVideoListRenderer"] as? JsonObject)
                    if (renderer != null) {
                        val videos = parseVideos(renderer)
                        val title = renderer.label("title")
                        val isShorts = title.contains("short", ignoreCase = true) ||
                            (videos.isNotEmpty() && videos.all { it.isShort })
                        if (videos.isNotEmpty()) shelves += Shelf(title, videos, isShorts)
                    } else value.values.forEach { collectShelves(it, depth + 1) }
                }
                else -> Unit
            }
        }
        collectShelves(feedRoot, 0)
        // Keep the specific rows when available, but walk the selected FEsubscriptions tab as a
        // fallback. YouTube has moved the feed between sectionListRenderer, richGridRenderer, and
        // the TV surface wrapper without changing the browse endpoint.
        val allVideos = feedItems?.let { parseVideos(it) }
            ?.takeIf { it.isNotEmpty() }
            ?: subscriptionsTab?.let { parseVideos(it) }.orEmpty()
        val hasTripletRows = shelves.any { !it.isShorts && it.videos.size == 3 }
        val usingSectionListFallback = rootGridItems == null && rootPlaylistItems == null &&
            selectedContent?.obj("sectionListRenderer") != null
        val latest = if (usingSectionListFallback && hasTripletRows) {
            shelves.filter { !it.isShorts && it.videos.size == 3 }.flatMap { it.videos }
        } else allVideos.filterNot { it.isShort }
        val shorts = (shelves.filter { it.isShorts }.flatMap { it.videos } + allVideos.filter { it.isShort })
            .map { it.copy(isShort = true) }
            .distinctBy { it.id }
        val hasUnparsedFeedEntries = feedItems == null && feedCandidates.any { candidate ->
            when (candidate) {
                is JsonArray -> candidate.isNotEmpty()
                is JsonObject -> candidate.isNotEmpty()
                else -> false
            }
        }
        check(!hasUnparsedFeedEntries || allVideos.isNotEmpty() || shorts.isNotEmpty()) {
            "YouTube returned subscription entries in a format this iOS version could not display. Refresh the page or try again later."
        }

        val channelClips = channelTabs.mapNotNull { tab ->
            val id = tab.endpointBrowseId().takeIf { it.startsWith("UC") } ?: return@mapNotNull null
            val title = tab.label("title").trim()
            val artwork = tab.thumbnailUrl()
            if (title.isBlank() || artwork.isBlank()) return@mapNotNull null
            IosVideoClip(
                id = id,
                title = title,
                channelId = id,
                thumbnailUrl = artwork,
                isChannel = true,
                channelHandle = tab.label("channelHandleText").ifBlank { tab.findChannelHandle() },
                hasNew = tab.obj("presentationStyle")?.string("style") == "NEW_CONTENT",
                sourceBrowseId = id,
                sourceBrowseParams = tab.endpointBrowseParams().takeIf(String::isNotBlank),
            )
        }
        val distinctCount = channelClips.map { it.channelId }.distinct().size
        val split = (channelClips.size - distinctCount).coerceAtLeast(0)
        val topChannels = channelClips.take(split).distinctBy { it.channelId }
        var channels = channelClips.drop(split).distinctBy { it.channelId }
        var top = topChannels
        if (channels.size != distinctCount) {
            top = emptyList()
            channels = channelClips.distinctBy { it.channelId }
        }
        channels = channels.sortedBy { it.title.lowercase() }
        return IosYouTubeSubscriptions(latest, shorts, top, channels, continuation(feedRoot) ?: continuation(root))
    }

    private fun parseComments(root: JsonElement): List<IosYouTubeComment> {
        val found = linkedMapOf<String, IosYouTubeComment>()
        fun visit(value: JsonElement, depth: Int) {
            if (depth > 36 || found.size >= 200) return
            when (value) {
                is JsonArray -> value.forEach { visit(it, depth + 1) }
                is JsonObject -> {
                    val thread = value["commentThreadRenderer"] as? JsonObject
                    val renderer = thread?.obj("comment")?.obj("commentRenderer") ?: value["commentRenderer"] as? JsonObject
                    if (renderer != null) {
                        val id = renderer.string("commentId")
                        val text = renderer.label("contentText")
                        if (id.isNotBlank() && text.isNotBlank()) {
                            found[id] = IosYouTubeComment(
                                id = id,
                                author = renderer.label("authorText").ifBlank { "YouTube user" },
                                text = text,
                                likes = renderer.label("voteCount"),
                                age = renderer.label("publishedTimeText"),
                                repliesContinuation = thread?.obj("replies")?.let(::continuation),
                            )
                        }
                    } else value.values.forEach { visit(it, depth + 1) }
                }
                else -> Unit
            }
        }
        visit(root, 0)
        return found.values.toList()
    }

    private fun JsonObject.string(key: String): String =
        (this[key] as? JsonPrimitive)?.content.orEmpty()

    private fun JsonObject.obj(key: String): JsonObject? = this[key] as? JsonObject

    private fun JsonObject.thumbnailUrl(): String {
        fun visit(value: JsonElement, depth: Int): String? {
            if (depth > 24) return null
            return when (value) {
                is JsonArray -> value.firstNotNullOfOrNull { visit(it, depth + 1) }
                is JsonObject -> {
                    val thumbnails = (value["thumbnails"] as? JsonArray) ?: (value["sources"] as? JsonArray)
                    val url = thumbnails?.mapNotNull { (it as? JsonObject)?.string("url") }?.lastOrNull()
                    url ?: value.values.firstNotNullOfOrNull { visit(it, depth + 1) }
                }
                else -> null
            }
        }
        return visit(this, 0).orEmpty()
    }

    private fun JsonObject.label(key: String): String {
        return this[key]?.readText().orEmpty().ifBlank { string(key) }
    }

    private fun JsonObject.endpointBrowseId(): String =
        obj("endpoint")?.obj("browseEndpoint")?.string("browseId")
            ?.takeIf(String::isNotBlank)
            ?: obj("navigationEndpoint")?.obj("browseEndpoint")?.string("browseId")
                ?.takeIf(String::isNotBlank)
            ?: string("browseId")

    private fun JsonObject.endpointBrowseParams(): String =
        obj("endpoint")?.obj("browseEndpoint")?.string("params")
            ?.takeIf(String::isNotBlank)
            ?: obj("navigationEndpoint")?.obj("browseEndpoint")?.string("params")
                ?.takeIf(String::isNotBlank)
            .orEmpty()

    private fun JsonObject.findText(key: String, depth: Int = 0): String? {
        if (depth > 24) return null
        this[key]?.readText()?.takeIf(String::isNotBlank)?.let { return it }
        return values.firstNotNullOfOrNull { value ->
            when (value) {
                is JsonArray -> value.firstNotNullOfOrNull { (it as? JsonObject)?.findText(key, depth + 1) }
                is JsonObject -> value.findText(key, depth + 1)
                else -> null
            }
        }
    }

    private fun JsonElement.readText(depth: Int = 0): String? {
        if (depth > 16) return null
        return when (this) {
            is JsonPrimitive -> if (isString) content.takeIf(String::isNotBlank) else null
            is JsonArray -> mapNotNull { it.readText(depth + 1) }.joinToString("").takeIf(String::isNotBlank)
            is JsonObject -> {
                sequenceOf("simpleText", "content", "text")
                    .firstNotNullOfOrNull { key -> (this[key] as? JsonPrimitive)?.content?.takeIf(String::isNotBlank) }
                    ?: (this["runs"] as? JsonArray)?.mapNotNull { (it as? JsonObject)?.get("text")?.readText(depth + 1) }
                        ?.joinToString("")?.takeIf(String::isNotBlank)
                    ?: (this["accessibilityData"] as? JsonObject)?.string("label")?.takeIf(String::isNotBlank)
                    ?: (this["accessibility"] as? JsonObject)?.obj("accessibilityData")?.string("label")
                        ?.takeIf(String::isNotBlank)
            }
        }
    }

    private fun JsonObject.hasLiveBadge(): Boolean {
        fun find(value: JsonElement, depth: Int): Boolean {
            if (depth > 20) return false
            return when (value) {
                is JsonPrimitive -> false
                is JsonArray -> value.any { find(it, depth + 1) }
                is JsonObject -> value.any { (key, child) ->
                    if (key.contains("badge", true) || key.contains("live", true) || key.contains("upcoming", true)) {
                        child.toString().contains("LIVE", true) || child.toString().contains("UPCOMING", true)
                    } else find(child, depth + 1)
                }
            }
        }
        return find(this, 0)
    }

    private fun JsonObject.ownerChannelId(): String {
        val owner = this["ownerText"] ?: this["shortBylineText"] ?: this["longBylineText"] ?: return ""
        fun find(value: JsonElement, depth: Int): String? {
            if (depth > 12) return null
            return when (value) {
                is JsonArray -> value.firstNotNullOfOrNull { find(it, depth + 1) }
                is JsonObject -> {
                    val navigation = value["navigationEndpoint"] as? JsonObject
                    val browse = navigation?.get("browseEndpoint") as? JsonObject
                    val id = (browse?.get("browseId") as? JsonPrimitive)?.content
                    id?.takeIf { it.startsWith("UC") } ?: value.values.firstNotNullOfOrNull { find(it, depth + 1) }
                }
                else -> null
            }
        }
        return find(owner, 0).orEmpty()
    }

    private fun JsonObject.browseChannelId(): String {
        fun find(value: JsonElement, depth: Int): String? {
            if (depth > 16) return null
            return when (value) {
                is JsonArray -> value.firstNotNullOfOrNull { find(it, depth + 1) }
                is JsonObject -> {
                    val browseId = (value["browseId"] as? JsonPrimitive)?.content
                    browseId?.takeIf { it.startsWith("UC") }
                        ?: value.values.firstNotNullOfOrNull { find(it, depth + 1) }
                }
                else -> null
            }
        }
        return find(this, 0).orEmpty()
    }

    private fun JsonObject.findString(key: String, depth: Int = 0): String? {
        if (depth > 24) return null
        (this[key] as? JsonPrimitive)?.content?.takeIf(String::isNotBlank)?.let { return it }
        return values.firstNotNullOfOrNull { value ->
            when (value) {
                is JsonArray -> value.firstNotNullOfOrNull { element ->
                    (element as? JsonObject)?.findString(key, depth + 1)
                }
                is JsonObject -> value.findString(key, depth + 1)
                else -> null
            }
        }
    }

    private fun JsonObject.findChannelHandle(): String {
        fun find(value: JsonElement, depth: Int): String? {
            if (depth > 24) return null
            return when (value) {
                is JsonArray -> value.firstNotNullOfOrNull { find(it, depth + 1) }
                is JsonObject -> value.values.firstNotNullOfOrNull { find(it, depth + 1) }
                is JsonPrimitive -> Regex("@[\\w.\\-]+").find(value.content)?.value
                else -> null
            }
        }
        return find(this, 0).orEmpty()
    }

    private fun JsonObject.findInt(key: String, depth: Int = 0): Int? {
        if (depth > 24) return null
        (this[key] as? JsonPrimitive)?.content?.toIntOrNull()?.let { return it.coerceIn(0, 100) }
        return values.firstNotNullOfOrNull { value ->
            when (value) {
                is JsonArray -> value.firstNotNullOfOrNull { (it as? JsonObject)?.findInt(key, depth + 1) }
                is JsonObject -> value.findInt(key, depth + 1)
                else -> null
            }
        }
    }

    private fun JsonObject.hasNewContent(): Boolean {
        fun find(value: JsonElement, depth: Int): Boolean {
            if (depth > 24) return false
            return when (value) {
                is JsonArray -> value.any { find(it, depth + 1) }
                is JsonObject -> value.any { (key, item) ->
                    val normalized = key.lowercase()
                    if ("new" in normalized || "unseen" in normalized) {
                        when (item) {
                            is JsonPrimitive -> item.content.equals("true", true) ||
                                (item.content.toIntOrNull() ?: 0) > 0 || item.content.contains("new", true)
                            else -> item.toString() != "null"
                        }
                    } else find(item, depth + 1)
                }
                else -> false
            }
        }
        return find(this, 0)
    }

    private fun continuation(root: JsonElement): String? {
        fun find(value: JsonElement, depth: Int): String? {
            if (depth > 32) return null
            return when (value) {
                is JsonArray -> value.firstNotNullOfOrNull { find(it, depth + 1) }
                is JsonObject -> {
                    val renderer = value["continuationItemRenderer"] as? JsonObject
                    if (renderer != null) {
                        val endpoint = renderer["continuationEndpoint"] as? JsonObject
                        val command = endpoint?.get("continuationCommand") as? JsonObject
                        (command?.get("token") as? JsonPrimitive)?.content?.takeIf(String::isNotBlank)
                    } else value.values.firstNotNullOfOrNull { find(it, depth + 1) }
                }
                else -> null
            }
        }
        return find(root, 0)
    }
}
