package com.nuvio.app.features.livetv.ui

import io.ktor.client.HttpClient
import io.ktor.client.engine.darwin.Darwin
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.request.header
import io.ktor.client.request.post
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
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject

internal data class IosYouTubePlaylist(val id: String, val title: String, val videoCount: String)
internal data class IosYouTubeLibrary(
    val videos: List<IosVideoClip>,
    val playlists: List<IosYouTubePlaylist>,
    val continuation: String?,
)
internal data class IosYouTubeVideoPage(val videos: List<IosVideoClip>, val continuation: String?)

/** Authenticated TVHTML5 InnerTube calls used by both NuTube and the YouTube Music source. */
internal class IosYouTubeApi(private val accounts: IosYouTubeAccounts) {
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

    suspend fun searchPage(query: String): IosYouTubeVideoPage {
        require(query.isNotBlank()) { "Enter a search term." }
        return videoPage("search", buildJsonObject { put("query", query.trim().take(250)) }, requireSignIn = true)
    }

    suspend fun homePage(): IosYouTubeVideoPage =
        videoPage("browse", buildJsonObject { put("browseId", "FEwhat_to_watch") }, requireSignIn = false)

    suspend fun trendingPage(): IosYouTubeVideoPage =
        videoPage("browse", buildJsonObject { put("browseId", "FEtrending") }, requireSignIn = false)

    suspend fun categoryPage(browseId: String): IosYouTubeVideoPage =
        videoPage("browse", buildJsonObject { put("browseId", browseId) }, requireSignIn = false)

    suspend fun channelPage(channelId: String): IosYouTubeVideoPage {
        require(channelId.startsWith("UC") && channelId.length > 2) { "This channel cannot be opened." }
        return videoPage("browse", buildJsonObject { put("browseId", channelId) }, requireSignIn = false)
    }

    suspend fun continuationPage(token: String): IosYouTubeVideoPage =
        videoPage("browse", buildJsonObject { put("continuation", token) }, requireSignIn = false)

    suspend fun subscriptionsPage(): IosYouTubeVideoPage =
        videoPage("browse", buildJsonObject { put("browseId", "FEsubscriptions") }, requireSignIn = true)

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

    private suspend fun videos(endpoint: String, body: JsonObject): List<IosVideoClip> =
        parseVideos(request(endpoint, body))

    private suspend fun videoPage(endpoint: String, body: JsonObject, requireSignIn: Boolean = true): IosYouTubeVideoPage {
        val root = request(endpoint, body, requireSignIn)
        return IosYouTubeVideoPage(parseVideos(root), continuation(root))
    }

    private suspend fun request(endpoint: String, body: JsonObject, requireSignIn: Boolean = true): JsonElement {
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
                    put("hl", "en")
                    put("gl", "US")
                    put("clientScreen", "TV")
                }
                auth?.dataSyncId?.takeIf(String::isNotBlank)?.let { dataSyncId ->
                    putJsonObject("user") { put("onBehalfOfUser", dataSyncId) }
                }
            }
            body.forEach { (key, value) -> put(key, value) }
        }
        val response = client.post(url) {
            auth?.let { header("Authorization", "Bearer " + it.accessToken) }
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
        check(response.status.value in 200..299) { "YouTube account request returned HTTP " + response.status.value + "." }
        return runCatching { Json.parseToJsonElement(raw) }
            .getOrElse { error("YouTube returned unreadable account data.") }
    }

    private fun parseVideos(root: JsonElement): List<IosVideoClip> {
        val found = linkedMapOf<String, IosVideoClip>()
        fun visit(value: JsonElement, depth: Int) {
            if (depth > 32 || found.size >= 250) return
            when (value) {
                is JsonArray -> value.forEach { visit(it, depth + 1) }
                is JsonObject -> {
                    val renderer = sequenceOf(
                        "videoRenderer",
                        "gridVideoRenderer",
                        "compactVideoRenderer",
                        "playlistVideoRenderer",
                        "playlistPanelVideoRenderer",
                    ).firstNotNullOfOrNull { value[it] as? JsonObject }
                    if (renderer != null) {
                        val id = renderer.string("videoId").takeIf(IosVideoLibrary::isVideoId)
                        if (id != null) {
                            found[id] = IosVideoClip(
                                id = id,
                                title = renderer.label("title").ifBlank { id },
                                channel = renderer.label("ownerText")
                                    .ifBlank { renderer.label("shortBylineText") }
                                    .ifBlank { renderer.label("longBylineText") },
                                duration = renderer.label("lengthText")
                                    .ifBlank { renderer.label("lengthSeconds") },
                                channelId = renderer.ownerChannelId(),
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

    private fun JsonObject.string(key: String): String =
        (this[key] as? JsonPrimitive)?.content.orEmpty()

    private fun JsonObject.label(key: String): String {
        val value = this[key] as? JsonObject ?: return string(key)
        (value["simpleText"] as? JsonPrimitive)?.content?.let { return it }
        val runs = value["runs"] as? JsonArray ?: return ""
        return runs.mapNotNull { (it as? JsonObject)?.get("text") as? JsonPrimitive }
            .joinToString("") { it.content }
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
