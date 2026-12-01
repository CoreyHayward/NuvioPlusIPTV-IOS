package com.nuvio.app.features.livetv.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import com.nuvio.app.core.ui.LocalScreenActive
import com.nuvio.app.features.livetv.calendar.CalendarGuideSessions
import kotlinx.coroutines.awaitCancellation

/** No lease is owned by retained/inactive tabs, background screens or absent Home rows. */
@Composable
internal fun CalendarGuideConsumer(active: Boolean = true) {
    val visible = active && LocalScreenActive.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(visible, lifecycle) {
        if (!visible) return@LaunchedEffect
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            val lease = CalendarGuideSessions.acquire()
            try { awaitCancellation() } finally { lease.close() }
        }
    }
}
