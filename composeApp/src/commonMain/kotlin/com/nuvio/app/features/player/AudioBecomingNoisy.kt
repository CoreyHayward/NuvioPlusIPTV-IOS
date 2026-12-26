package com.nuvio.app.features.player

import androidx.compose.runtime.Composable

/** Calls [onNoisy] while on screen when the sound is about to move to the speaker by itself. */
@Composable
internal expect fun OnAudioBecomingNoisy(onNoisy: () -> Unit)
