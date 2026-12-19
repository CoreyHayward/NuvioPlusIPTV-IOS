/*
 * Copyright (C) 2026 ghbarker
 * Originally developed for Nuvio + IPTV
 * https://github.com/homelessbrian/NuvioPlusIPTV-Mobile
 *
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.nuvio.app.features.livetv

import com.nuvio.app.features.livetv.data.NoFollowFileAttributes
import java.io.File
import java.nio.file.Files
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class HostFileIdentityTest {
    @get:Rule val fileIdentity = HostFileIdentityRule()
    @get:Rule val temporary = TemporaryFolder()

    private fun key(file: File) = assertNotNull(NoFollowFileAttributes.read(file).fileKey())

    @Test fun renamingPreservesIdentityButRecreatingIdenticalBytesAtTheOldPathDoesNot() {
        val original = temporary.newFile("recording").apply { writeText("same bytes") }
        val stamp = original.lastModified()
        val id = key(original)
        val retired = Files.move(original.toPath(), File(temporary.root, "retired").toPath()).toFile()
        original.writeBytes(retired.readBytes())
        assertTrue(original.setLastModified(stamp))
        assertEquals(id, key(retired))
        assertNotEquals(id, key(original))
    }

    @Test fun directoryKeyIsStableAcrossChildUpdatesAndDistinctFromTheLinkToIt() {
        val directory = temporary.newFolder("owned")
        val id = key(directory)
        File(directory, "entry").writeText("data")
        assertEquals(id, key(directory))
        val link = Files.createSymbolicLink(File(temporary.root, "alias").toPath(), directory.toPath())
        try {
            val attributes = NoFollowFileAttributes.read(link.toFile())
            assertTrue(attributes.isSymbolicLink)
            assertNotEquals(id, assertNotNull(attributes.fileKey()))
        } finally {
            Files.delete(link)
        }
    }
}
