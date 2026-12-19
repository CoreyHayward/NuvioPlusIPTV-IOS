/*
 * Copyright (C) 2026 ghbarker
 * Originally developed for Nuvio + IPTV
 * https://github.com/homelessbrian/NuvioPlusIPTV-Mobile
 *
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.nuvio.app.features.livetv.media

import java.net.URI
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import org.json.JSONTokener

internal data class Clip(val id: String, val title: String, val channel: String = "", val duration: String = "") {
    val watch get() = "https://www.youtube.com/watch?v=$id"
    val thumbnail get() = "https://i.ytimg.com/vi/$id/mqdefault.jpg"
}

internal object VideoLibrary {
    private val idPattern = Regex("[a-zA-Z0-9_-]{11}")
    private val client by lazy { OkHttpClient.Builder().followRedirects(false).build() }

    fun id(input: String): String? {
        val text = input.trim()
        if (idPattern.matches(text)) return text
        val uri = runCatching { URI(if ("://" in text) text else "https://$text") }.getOrNull() ?: return null
        if (uri.scheme !in listOf("http", "https") || uri.userInfo != null) return null
        val path = uri.path.orEmpty().trim('/').split('/')
        val candidate = when (uri.host?.lowercase()) {
            "youtu.be" -> path.firstOrNull()
            "youtube.com", "www.youtube.com", "m.youtube.com", "music.youtube.com" -> when (path.firstOrNull()) {
                "watch" -> uri.rawQuery?.split('&')?.firstOrNull { it.startsWith("v=") }?.drop(2)
                "live", "embed", "shorts" -> path.getOrNull(1)
                else -> null
            }
            else -> null
        }
        return candidate?.takeIf(idPattern::matches)
    }

    /** Only public IDs and display metadata go in the library. Never persist expiring playback URLs. */
    fun encode(clips: List<Clip>): String = JSONArray().apply {
        clips.distinctBy { it.id }.forEach {
            put(JSONArray().put(it.id).put(it.title).put(it.channel).put(it.duration))
        }
    }.toString()

    fun decode(raw: String?): List<Clip> {
        val rows = runCatching { JSONArray(raw ?: "[]") }.getOrNull() ?: return emptyList()
        return buildList {
            for (i in 0 until rows.length()) {
                val row = rows.optJSONArray(i) ?: continue
                val key = row.optString(0).takeIf(idPattern::matches) ?: continue
                add(Clip(key, row.optString(1).ifBlank { key }, row.optString(2), row.optString(3)))
            }
        }.distinctBy { it.id }
    }

    suspend fun search(query: String): List<Clip> = withContext(Dispatchers.IO) {
        id(query)?.let { return@withContext listOf(Clip(it, it)) }
        require("://" !in query)
        val url = "https://www.youtube.com/results".toHttpUrl().newBuilder()
            .addQueryParameter("search_query", query.take(250)).build()
        client.newCall(Request.Builder().url(url)
            .header("User-Agent", "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 Chrome/131.0 Safari/537.36")
            .build()).execute().use {
            check(it.isSuccessful)
            val page = it.peekBody(6L * 1024 * 1024).string()
            val marker = Regex("""(?:var ytInitialData|window\["ytInitialData"])\s*=\s*""").find(page)
                ?: error("No video results")
            parseResults(JSONTokener(page.substring(marker.range.last + 1)).nextValue() as JSONObject)
        }
    }

    internal fun parseResults(root: JSONObject): List<Clip> {
        val result = linkedMapOf<String, Clip>()
        fun JSONObject.label(name: String): String {
            val label = optJSONObject(name) ?: return ""
            return label.optString("simpleText").ifBlank {
                label.optJSONArray("runs")?.optJSONObject(0)?.optString("text").orEmpty()
            }
        }
        fun visit(node: Any?, depth: Int) {
            if (depth > 24 || result.size >= 50) return
            when (node) {
                is JSONArray -> for (index in 0 until node.length()) visit(node.opt(index), depth + 1)
                is JSONObject -> {
                    val row = node.optJSONObject("videoRenderer")
                    if (row != null) {
                        val key = row.optString("videoId").takeIf(idPattern::matches) ?: return
                        result[key] = Clip(key, row.label("title").ifBlank { key },
                            row.label("ownerText").ifBlank { row.label("longBylineText") }, row.label("lengthText"))
                    } else for (key in node.keys()) visit(node.opt(key), depth + 1)
                }
            }
        }
        visit(root.opt("contents"), 0)
        return result.values.toList()
    }
}
