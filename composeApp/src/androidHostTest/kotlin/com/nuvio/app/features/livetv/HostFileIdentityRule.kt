/*
 * Copyright (C) 2026 ghbarker
 * Originally developed for Nuvio + IPTV
 * https://github.com/homelessbrian/NuvioPlusIPTV-Mobile
 *
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.nuvio.app.features.livetv

import com.nuvio.app.features.livetv.data.NoFollowFileAttributes
import com.sun.jna.platform.win32.Kernel32
import com.sun.jna.platform.win32.WinBase
import com.sun.jna.platform.win32.WinDef
import com.sun.jna.platform.win32.WinNT
import io.mockk.every
import io.mockk.mockkObject
import io.mockk.unmockkObject
import java.io.File
import java.nio.file.attribute.BasicFileAttributes
import org.junit.rules.TestRule
import org.junit.runner.Description
import org.junit.runners.model.Statement

/**
 * The Windows JDK returns no BasicFileAttributes.fileKey. Keep the real file system,
 * including type and link checks, and supply the missing key from the Windows file handle.
 * The identity follows a rename and changes when a new owner occupies the same path.
 */
class HostFileIdentityRule : TestRule {
    override fun apply(base: Statement, description: Description): Statement {
        if (File.separatorChar != '\\') return base
        return object : Statement() {
            override fun evaluate() {
                mockkObject(NoFollowFileAttributes)
                try {
                    every { NoFollowFileAttributes.read(any()) } answers {
                        val attributes = callOriginal()
                        if (attributes.fileKey() != null) return@answers attributes
                        val key = windowsFileId(firstArg())
                        object : BasicFileAttributes by attributes {
                            override fun fileKey() = key
                        }
                    }
                    base.evaluate()
                } finally {
                    unmockkObject(NoFollowFileAttributes)
                }
            }
        }
    }

    private fun windowsFileId(file: File): String {
        val api = Kernel32.INSTANCE
        val handle = api.CreateFile(
            file.absolutePath, 0,
            WinNT.FILE_SHARE_READ or WinNT.FILE_SHARE_WRITE or WinNT.FILE_SHARE_DELETE,
            null, WinNT.OPEN_EXISTING,
            WinNT.FILE_FLAG_BACKUP_SEMANTICS or WinNT.FILE_FLAG_OPEN_REPARSE_POINT, null,
        )
        check(handle != WinBase.INVALID_HANDLE_VALUE) { "Opening file identity failed (${api.GetLastError()})" }
        try {
            val info = WinBase.FILE_ID_INFO()
            check(api.GetFileInformationByHandleEx(handle, WinBase.FileIdInfo, info.pointer, WinDef.DWORD(info.size().toLong()))) {
                "Reading file identity failed (${api.GetLastError()})"
            }
            info.read()
            return "${info.VolumeSerialNumber}:" + info.FileId.Identifier.joinToString(".") { it.toInt().toString() }
        } finally {
            api.CloseHandle(handle)
        }
    }
}
