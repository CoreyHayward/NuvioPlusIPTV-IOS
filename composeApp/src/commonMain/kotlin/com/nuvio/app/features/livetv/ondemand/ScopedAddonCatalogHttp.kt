package com.nuvio.app.features.livetv.ondemand

/** A screen-owned addon catalog request. The normal addon client/cache policy is retained;
 * cancellation closes this request, including a body read already in progress. */
internal expect suspend fun fetchScopedAddonCatalogText(url: String): String
