/*
 * Copyright (C) 2026 ghbarker
 * Originally developed for Nuvio + IPTV
 * https://github.com/homelessbrian/NuvioPlusIPTV
 *
 * SPDX-License-Identifier: GPL-3.0-only
 */
package com.nuvio.app.features.livetv.media

import android.content.Context
import android.net.Uri
import androidx.compose.runtime.*
import androidx.media3.common.*
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import kotlinx.coroutines.*
import okhttp3.Credentials
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.ResponseBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.util.concurrent.TimeUnit

internal fun ResponseBody.readSmallText(): String {
    // A server returning an audio file instead of JSON/XML must not consume the device heap.
    val limit = 4L * 1024 * 1024
    if (contentLength() > limit || source().request(limit + 1)) throw IOException("Response too large")
    return string()
}

internal fun serverBase(raw: String): String {
    val url = raw.trim().toHttpUrl()
    require(url.username.isEmpty() && url.password.isEmpty() && url.query == null && url.fragment == null)
    require(url.isHttps || url.host == "localhost" || url.host == "127.0.0.1") {
        "Use HTTPS for your music server."
    }
    return url.toString().trimEnd('/') + "/"
}

/** Owned by the active profile. No player, network client or library scan at application startup. */
internal class MusicSession(private val app: Context, val profile: Int) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var player: ExoPlayer? = null
    private val http by lazy {
        OkHttpClient.Builder().followRedirects(false).followSslRedirects(false)
            .callTimeout(20, TimeUnit.SECONDS).build()
    }
    private val store by lazy { ProtectedProfilePreferences(app, "media_sources", "nuvio.media_sources") }
    private var sources = JSONObject()
    private var web = WebDavConfig()
    private var navi = NavidromeConfig()
    var reportPlays by mutableStateOf(false)
        private set
    private var reporting: Job? = null
    private var announced = false
    private var submitted = false

    fun reportNavidromePlays(enable: Boolean) {
        reportPlays = enable && hasNavi
        library.edit().putBoolean("nav_scrobble", reportPlays).apply()
        updateReporting()
    }

    // Same threshold as TV. Use actual listening time so seeking past halfway doesn't submit a play.
    private fun updateReporting(newTrack: Boolean = false) {
        if (newTrack) {
            reporting?.cancel()
            announced = false
            submitted = false
            listened = 0L
        }
        val current = player
        val track = song
        if (!reportPlays || current == null || !current.isPlaying || track == null ||
            !track.localUri.startsWith("navidrome:") || submitted) {
            reporting?.cancel()
            return
        }
        if (reporting?.isActive == true) return
        val server = navidrome()
        reporting = scope.launch {
            if (!announced) {
                announced = true
                launch(Dispatchers.IO) { server.scrobble(track, submission = false) }
            }
            while (current.isPlaying && current.currentMediaItem?.mediaId == track.videoId) {
                delay(1_000)
                listened += 1_000L
                if (eligibleForScrobble(current.duration, listened)) {
                    submitted = true
                    withContext(Dispatchers.IO) { server.scrobble(track, submission = true) }
                    break
                }
            }
        }
    }

    private var listened = 0L
    var ready by mutableStateOf(false)
        private set
    var hasWeb by mutableStateOf(false)
        private set
    var hasNavi by mutableStateOf(false)
        private set
    var queue by mutableStateOf<List<Song>>(emptyList())
        private set
    var index by mutableIntStateOf(0)
        private set
    val song get() = queue.getOrNull(index)
    var playing by mutableStateOf(false)
        private set
    var failed by mutableStateOf(false)
        private set
    var collections by mutableStateOf<Map<String, List<Song>>>(emptyMap())
        private set
    private var loadStarted = false
    private val library by lazy { app.getSharedPreferences("music_library_" + profile, Context.MODE_PRIVATE) }

    fun load() {
        if (loadStarted) return
        loadStarted = true
        scope.launch {
            try {
                val (data, playlists) = withContext(Dispatchers.IO) {
                    val source = store.read(profile)?.let { JSONObject(it) } ?: JSONObject()
                    val saved = library.getString("lists", null)?.let { JSONObject(it) } ?: JSONObject()
                    val lists = saved.keys().asSequence().associateWith { name ->
                        val entries = saved.getJSONArray(name)
                        List(entries.length()) { i ->
                            val e = entries.getJSONObject(i)
                            Song(e.getString("id"), e.getString("name"), e.getString("artist"), localUri = e.getString("uri"))
                        }
                    }
                    source to lists
                }
                restore(data)
                collections = playlists
            } catch (_: Exception) {
                failed = true
            } finally {
                ready = true
            }
        }
    }

    private fun restore(data: JSONObject) {
        sources = data
        web = WebDavConfig(data.optString("dav"), data.optString("user"), data.optString("pass"))
        navi = NavidromeConfig(data.optString("nav"), data.optString("account"), data.optString("token"), data.optString("salt"))
        hasWeb = web.configured
        hasNavi = navi.configured
        reportPlays = hasNavi && library.getBoolean("nav_scrobble", false)
    }

    suspend fun configure(dav: Boolean, url: String, username: String, password: String) {
        val data = JSONObject(sources.toString())
        withContext(Dispatchers.IO) {
            if (dav) {
                val base = if (url.isBlank()) "" else serverBase(url)
                val candidate = if (base.isEmpty()) WebDavConfig() else WebDavConfig(base, username.trim(), password)
                if (candidate.configured) MusicWebDav(candidate, http).list(base)
                data.put("dav", base).put("user", candidate.username).put("pass", candidate.password)
            } else {
                val candidate = if (url.isBlank()) NavidromeConfig() else
                    MusicNavidrome(NavidromeConfig(url = serverBase(url)), http).connect(username, password)
                data.put("nav", candidate.url).put("account", candidate.username)
                    .put("token", candidate.token).put("salt", candidate.salt)
            }
            ensureActive()
            store.write(profile, data.toString())
        }
        resetPlayer()
        if (!dav) reportNavidromePlays(false)
        restore(data)
    }

    fun directory(path: String) = MusicWebDav(web, http).list(web.url + path)
    fun relativePath(url: String) = url.removePrefix(web.url)
    fun navidrome() = MusicNavidrome(navi, http)

    private fun audioPlayer(): ExoPlayer {
        player?.let { return it }
        val client = http.newBuilder().callTimeout(0, TimeUnit.MILLISECONDS)
            .addInterceptor { chain ->
                val req = chain.request()
                val url = req.url.toString()
                val request = when {
                    web.configured && insideCollection(web.url, url) && web.username.isNotEmpty() &&
                        req.url.query == null -> req.newBuilder()
                        .header("Authorization", Credentials.basic(web.username, web.password)).build()
                    else -> req
                }
                chain.proceed(request)
            }.build()
        val factory = DefaultDataSource.Factory(app, OkHttpDataSource.Factory(client))
        return ExoPlayer.Builder(app)
            .setMediaSourceFactory(DefaultMediaSourceFactory(factory))
            .setAudioAttributes(AudioAttributes.DEFAULT, true)
            .setHandleAudioBecomingNoisy(true)
            .build().also { created ->
                player = created
                created.addListener(object : Player.Listener {
                    override fun onEvents(player: Player, events: Player.Events) {
                        if (player !== this@MusicSession.player) return
                        playing = player.playWhenReady && player.playbackState != Player.STATE_ENDED
                        index = player.currentMediaItemIndex
                        if (events.containsAny(Player.EVENT_MEDIA_ITEM_TRANSITION, Player.EVENT_IS_PLAYING_CHANGED)) {
                            updateReporting(events.contains(Player.EVENT_MEDIA_ITEM_TRANSITION))
                        }
                    }
                    override fun onPlayerError(error: PlaybackException) {
                        failed = true
                        pause()
                    }
                })
            }
    }

    // Resolve server IDs at read time, after the profile's credentials have been restored.
    private fun mediaItem(track: Song): MediaItem {
        val uri = track.localUri
        val resolved = when {
            uri.startsWith("navidrome:") && hasNavi -> navidrome().stream(uri.substringAfter(':'))
            uri.startsWith("webdav:") && hasWeb -> (web.url + uri.substringAfter(':')).also {
                require(insideCollection(web.url, it))
            }
            Uri.parse(uri).scheme == "content" -> uri
            else -> error("Music source unavailable")
        }
        return MediaItem.Builder().setUri(resolved).setMediaId(track.videoId)
            .setMediaMetadata(MediaMetadata.Builder().setTitle(track.title).setArtist(track.artist).build()).build()
    }

    fun play(songs: List<Song>, start: Int = 0) {
        if (start !in songs.indices) return
        failed = false
        runCatching {
            val items = songs.map { mediaItem(it) }
            val p = audioPlayer()
            queue = songs
            index = start
            p.setMediaItems(items, start, 0)
            p.prepare()
            pauseOnlineMusic()
            p.play()
        }.onFailure { failed = true }
    }

    fun enqueue(track: Song) {
        val p = player ?: return play(listOf(track))
        runCatching { p.addMediaItem(mediaItem(track)); queue = queue + track }.onFailure { failed = true }
    }

    internal val activePlayer: ExoPlayer? get() = player

    fun pause() {
        player?.pause()
    }
    fun save(name: String, tracks: List<Song>) {
        collections = if (tracks.isEmpty()) collections - name else collections + (name to tracks)
        val snapshot = collections
        scope.launch(Dispatchers.IO) {
            val lists = JSONObject()
            for ((key, songs) in snapshot) {
                val entries = JSONArray()
                songs.forEach { item ->
                    entries.put(JSONObject().put("id", item.videoId).put("name", item.title)
                        .put("artist", item.artist).put("uri", item.localUri))
                }
                lists.put(key, entries)
            }
            if (snapshot === collections) library.edit().putString("lists", lists.toString()).apply()
        }
    }

    fun resetPlayer() {
        reporting?.cancel()
        MusicPlayback.releaseSession()
        app.stopService(android.content.Intent(app, MusicService::class.java))
        player?.release()
        player = null
        queue = emptyList()
        playing = false
        index = 0
    }

    fun close() {
        scope.cancel()
        resetPlayer()
    }
}

internal fun eligibleForScrobble(durationMs: Long, listenedMs: Long): Boolean =
    durationMs >= 30_000 && listenedMs >= minOf(durationMs / 2, 240_000L)
