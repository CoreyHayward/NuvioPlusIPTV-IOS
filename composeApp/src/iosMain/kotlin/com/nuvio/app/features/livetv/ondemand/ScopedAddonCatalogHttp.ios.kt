package com.nuvio.app.features.livetv.ondemand

import com.nuvio.app.features.addons.fetchAddonResponseText

/** The existing Darwin request suspends with its owning coroutine; keep its client policy. */
internal actual suspend fun fetchScopedAddonCatalogText(url: String): String = fetchAddonResponseText(url, forceRefresh = false)
