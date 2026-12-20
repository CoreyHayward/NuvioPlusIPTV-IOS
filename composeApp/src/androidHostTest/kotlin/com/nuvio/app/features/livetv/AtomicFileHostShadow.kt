/*
 * Copyright (C) 2026 ghbarker
 * Originally developed for Nuvio + IPTV
 * https://github.com/homelessbrian/NuvioPlusIPTV-Mobile
 *
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.nuvio.app.features.livetv

import android.util.AtomicFile
import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption.ATOMIC_MOVE
import java.nio.file.StandardCopyOption.REPLACE_EXISTING
import org.robolectric.annotation.Implementation
import org.robolectric.annotation.Implements
import org.robolectric.shadow.api.Shadow
import org.robolectric.util.ReflectionHelpers.ClassParameter

/**
 * Android's rename replaces an existing file. Windows File.renameTo rejects it, so use a
 * real atomic replacement for this one operation. Keep AtomicFile's write, recovery,
 * cancellation and cleanup logic and never delete the destination before moving.
 */
@Implements(AtomicFile::class)
class AtomicFileHostShadow {
    companion object {
        @JvmStatic
        @Implementation
        fun rename(source: File, destination: File) {
            if (File.separatorChar == '\\') {
                Files.move(source.toPath(), destination.toPath(), ATOMIC_MOVE, REPLACE_EXISTING)
            } else {
                Shadow.directlyOn<Void, AtomicFile>(
                    AtomicFile::class.java, "rename",
                    ClassParameter.from(File::class.java, source),
                    ClassParameter.from(File::class.java, destination),
                )
            }
        }
    }
}
