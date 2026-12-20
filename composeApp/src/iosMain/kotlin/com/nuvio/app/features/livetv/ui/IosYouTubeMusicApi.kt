package com.nuvio.app.features.livetv.ui

import io.ktor.client.HttpClient
import io.ktor.client.engine.darwin.Darwin
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.request.get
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

internal data class IosYouTubeMusicPlaylist(val id: String, val title: String)

/** YouTube Music web client for personalized search; account tokens remain in the feature Keychain scope. */
internal class IosYouTubeMusicApi(private val accounts: IosYouTubeAccounts) {
    private val client by lazy {
        HttpClient(Darwin) {
            expectSuccess = false
            install(HttpTimeout) {
                requestTimeoutMillis = 25_000
                connectTimeoutMillis = 20_000
                socketTimeoutMillis = 25_000
            }
        }
    }
    private var apiKey: String? = null
    private var clientVersion: String? = null

    suspend fun search(rawQuery: String): List<IosMusicTrack> {
        require(rawQuery.isNotBlank()) { "Enter a music search term." }
        val body = buildJsonObject {
            put("query", rawQuery.trim().take(250))
            put("params", "EgWKAQIIAWoKEAkQBRAKEAMQBA%3D%3D")
        }
        return parseTracks(request("search", body))
    }

    suspend fun home(): List<IosMusicTrack> =
        parseTracks(request("browse", buildJsonObject { put("browseId", "FEmusic_home") }))

    suspend fun likedTracks(): List<IosMusicTrack> =
        parseTracks(request("browse", buildJsonObject { put("browseId", "VLLM") }))

    suspend fun librarySongs(): List<IosMusicTrack> =
        parseTracks(request("browse", buildJsonObject { put("browseId", "FEmusic_liked_videos") }))

    suspend fun playlists(): List<IosYouTubeMusicPlaylist> =
        parsePlaylists(request("browse", buildJsonObject { put("browseId", "FEmusic_liked_playlists") }))

    suspend fun playlistTracks(id: String): List<IosMusicTrack> =
        parseTracks(request("browse", buildJsonObject { put("browseId", "VL${id.removePrefix("VL")}") }))

    private suspend fun request(endpoint: String, payload: JsonObject): JsonElement {
        val auth = accounts.auth() ?: error("Sign in to YouTube Music to browse this account.")
        loadClientConfig()
        val key = apiKey?.takeIf(String::isNotBlank) ?: error("YouTube Music did not provide its API key.")
        val version = clientVersion?.takeIf(String::isNotBlank) ?: error("YouTube Music did not provide its client version.")
        val url = URLBuilder("https://music.youtube.com/youtubei/v1/" + endpoint).apply {
            parameters.append("key", key)
            parameters.append("prettyPrint", "false")
        }.buildString()
        val body = buildJsonObject {
            putJsonObject("context") {
                putJsonObject("client") {
                    put("clientName", "WEB_REMIX")
                    put("clientVersion", version)
                    put("hl", "en")
                    put("gl", "US")
                }
                if (auth.dataSyncId.isNotBlank()) {
                    putJsonObject("user") { put("onBehalfOfUser", auth.dataSyncId) }
                }
            }
            payload.forEach { (name, value) -> put(name, value) }
        }
        val response = client.post(url) {
            header("Authorization", "Bearer " + auth.accessToken)
            header("X-YouTube-Client-Name", "67")
            header("X-YouTube-Client-Version", version)
            header("X-Goog-AuthUser", "0")
            if (auth.pageIdToken.isNotBlank()) header("X-Goog-PageId", auth.pageIdToken)
            header("Origin", "https://music.youtube.com")
            header("Accept-Language", "en-US,en;q=0.9")
            contentType(ContentType.Application.Json)
            setBody(body.toString())
        }
        val raw = response.bodyAsText()
        require(raw.length <= 12 * 1024 * 1024) { "YouTube Music returned an oversized response." }
        check(response.status.value in 200..299) { "YouTube Music request returned HTTP " + response.status.value + "." }
        return runCatching { Json.parseToJsonElement(raw) }
            .getOrElse { error("YouTube Music returned unreadable account data.") }
    }

    private suspend fun loadClientConfig() {
        if (!apiKey.isNullOrBlank() && !clientVersion.isNullOrBlank()) return
        val response = client.get("https://music.youtube.com/") {
            header("User-Agent", "Mozilla/5.0 (iPhone; CPU iPhone OS 18_0 like Mac OS X) AppleWebKit/605.1.15 (KHTML, like Gecko) Version/18.0 Mobile/15E148 Safari/604.1")
            header("Accept-Language", "en-US,en;q=0.9")
        }
        check(response.status.value in 200..299) {
            "YouTube Music returned HTTP " + response.status.value + "."
        }
        val html = response.bodyAsText()
        require(html.length <= 8 * 1024 * 1024) { "YouTube Music configuration was too large." }
        apiKey = Regex(""""INNERTUBE_API_KEY":"([^"]+)"""").find(html)?.groupValues?.get(1)
        clientVersion = Regex(""""INNERTUBE_CLIENT_VERSION":"([^"]+)"""").find(html)?.groupValues?.get(1)
    }

    private fun parseTracks(root: JsonElement): List<IosMusicTrack> {
        val result = linkedMapOf<String, IosMusicTrack>()
        fun visit(value: JsonElement, depth: Int) {
            if (depth > 32 || result.size >= 150) return
            when (value) {
                is JsonArray -> value.forEach { visit(it, depth + 1) }
                is JsonObject -> {
                    val renderer = value["musicResponsiveListItemRenderer"] as? JsonObject
                    if (renderer != null) {
                        val videoId = findText(renderer, "videoId").takeIf(IosVideoLibrary::isVideoId)
                        if (videoId != null) {
                            val columns = (renderer["flexColumns"] as? JsonArray).orEmpty().mapNotNull { column ->
                                (column as? JsonObject)?.get("musicResponsiveListItemFlexColumnRenderer") as? JsonObject
                            }
                            val title = columns.firstOrNull()?.let { displayText(it["text"]) }.orEmpty()
                            val artist = columns.getOrNull(1)?.let { displayText(it["text"]) }.orEmpty()
                            val album = columns.getOrNull(2)?.let { displayText(it["text"]) }.orEmpty()
                            val fixed = (renderer["fixedColumns"] as? JsonArray)?.firstOrNull()
                                ?.let { it as? JsonObject }
                                ?.get("musicResponsiveListItemFixedColumnRenderer") as? JsonObject
                            val duration = fixed?.let { displayText(it["text"]) }.orEmpty()
                            val track = IosMusicTrack(
                                id = "youtube:" + videoId,
                                title = title.ifBlank { "YouTube Music track" },
                                uri = "youtube:" + videoId,
                                artist = artist.ifBlank { "YouTube Music" },
                                albumName = album.takeIf(String::isNotBlank),
                                duration = duration,
                            )
                            result[track.id] = track
                        }
                    } else value.values.forEach { visit(it, depth + 1) }
                }
                else -> Unit
            }
        }
        visit(root, 0)
        return result.values.toList()
    }

    private fun parsePlaylists(root: JsonElement): List<IosYouTubeMusicPlaylist> {
        val result = linkedMapOf<String, IosYouTubeMusicPlaylist>()
        fun visit(value: JsonElement, depth: Int) {
            if (depth > 32 || result.size >= 100) return
            when (value) {
                is JsonArray -> value.forEach { visit(it, depth + 1) }
                is JsonObject -> {
                    val renderer = value["musicTwoRowItemRenderer"] as? JsonObject
                    if (renderer != null) {
                        val id = findText(renderer, "playlistId")
                            .ifBlank { findText(renderer, "browseId") }
                        val title = displayText(renderer["title"])
                        if (id.isNotBlank() && title.isNotBlank()) {
                            result[id.removePrefix("VL")] = IosYouTubeMusicPlaylist(id.removePrefix("VL"), title)
                        }
                    } else value.values.forEach { visit(it, depth + 1) }
                }
                else -> Unit
            }
        }
        visit(root, 0)
        return result.values.toList()
    }

    private fun findText(root: JsonElement, key: String): String {
        var found = ""
        fun visit(value: JsonElement, depth: Int) {
            if (found.isNotBlank() || depth > 24) return
            when (value) {
                is JsonArray -> value.forEach { visit(it, depth + 1) }
                is JsonObject -> {
                    val candidate = value[key] as? JsonPrimitive
                    if (candidate != null && candidate.content.isNotBlank()) found = candidate.content
                    else value.values.forEach { visit(it, depth + 1) }
                }
                else -> Unit
            }
        }
        visit(root, 0)
        return found
    }

    private fun displayText(value: JsonElement?): String {
        if (value is JsonPrimitive) return value.content
        val obj = value as? JsonObject ?: return ""
        (obj["simpleText"] as? JsonPrimitive)?.content?.let { return it }
        val runs = obj["runs"] as? JsonArray ?: return ""
        return runs.mapNotNull { (it as? JsonObject)?.get("text") as? JsonPrimitive }
            .joinToString("") { it.content }
    }

    private fun JsonArray?.orEmpty(): List<JsonElement> = this?.toList().orEmpty()
}
