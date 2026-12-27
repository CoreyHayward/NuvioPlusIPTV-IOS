package com.nuvio.app.features.trailer

import kotlin.coroutines.AbstractCoroutineContextElement
import kotlin.coroutines.CoroutineContext

/**
 * Put around a YouTube lookup whose video is not played by the trailer player (Sports highlights):
 * it then stays inside a Full app VPN, the same way as its playback.
 */
internal object TrailerInsideOnly :
    AbstractCoroutineContextElement(Key), CoroutineContext.Element {
    object Key : CoroutineContext.Key<TrailerInsideOnly>
}
