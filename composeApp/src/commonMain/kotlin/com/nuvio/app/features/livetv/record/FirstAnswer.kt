package com.nuvio.app.features.livetv.record

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay

/**
 * Asks again, a little less often each time, until [ask] answers. [keepTrying] says whether there
 * is still time for another go after waiting that long; if not, the last failure is thrown.
 */
internal suspend fun <T> askUntilAnswered(
    keepTrying: (waitMs: Long) -> Boolean,
    onNoAnswer: suspend (Exception) -> Unit,
    pause: suspend (Long) -> Unit = { delay(it) },
    ask: suspend () -> T,
): T {
    var waitMs = 3_000L
    while (true) {
        try {
            return ask()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (!keepTrying(waitMs)) throw e
            onNoAnswer(e)
            pause(waitMs)
            // Stopped while waiting: don't ask again.
            if (!keepTrying(0L)) throw e
            waitMs = minOf(waitMs * 2, 60_000L)
        }
    }
}
