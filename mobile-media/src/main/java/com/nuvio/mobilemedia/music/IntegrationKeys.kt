/*
 * Copyright (C) 2026 ghbarker
 * Originally developed for Nuvio + IPTV
 * https://github.com/homelessbrian/NuvioPlusIPTV-Mobile
 *
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.nuvio.mobilemedia.music

import android.content.Context
import android.content.SharedPreferences
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Access belongs to the current profile. No application credentials are included in an APK. */
internal class IntegrationKeys(private val owner: MusicRuntime) {
    internal class Client(val id: String, val secret: String) {
        val ready get() = id.isNotBlank() && secret.isNotBlank()
    }

    private lateinit var store: SharedPreferences
    private val last = MutableStateFlow(Client("", ""))
    private val google = MutableStateFlow(Client("", ""))
    val lastFm = last.asStateFlow()
    val drive = google.asStateFlow()

    fun load(app: Context) {
        store = owner.musicSecurePreferences.open(app, "nuvio_music_clients")
        fun read(type: String) = Client(store.getString(type, "").orEmpty(), store.getString(type + "_secret", "").orEmpty())
        last.value = read("lastfm")
        google.value = read("drive")
    }

    fun store(drive: Boolean, id: String, secret: String) {
        if (owner.removed || MusicRuntime.current !== owner) return
        val type = if (drive) "drive" else "lastfm"
        val client = Client(id.trim(), secret.trim())
        if (client.ready) store.edit().putString(type, client.id).putString(type + "_secret", client.secret).apply()
        else store.edit().remove(type).remove(type + "_secret").apply()
        if (drive) google.value = client else last.value = client
    }
}
