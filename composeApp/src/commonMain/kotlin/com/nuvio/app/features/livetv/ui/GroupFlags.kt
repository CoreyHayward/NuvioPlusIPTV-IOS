package com.nuvio.app.features.livetv.ui

/** The country flag in front of a channel group's name. */
internal expect object GroupFlags {
    val available: Boolean
    fun of(title: String): String?
}
