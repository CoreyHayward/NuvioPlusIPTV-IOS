/*
 * Copyright (C) 2026 ghbarker
 * Originally developed for Nuvio + IPTV
 * https://github.com/homelessbrian/NuvioPlusIPTV-Mobile
 *
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.nuvio.android;

import android.os.Build;
import androidx.test.platform.app.InstrumentationRegistry;
import com.nuvio.app.features.livetv.data.LiveTvAtomicSmallFile;
import com.nuvio.app.features.livetv.record.documents.RecordingDocumentHevcWork;
import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Comparator;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Stream;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import static org.junit.Assert.*;
import static org.junit.Assume.assumeTrue;

/** Exercise production file ownership checks on Android, independently of the host file system. */
public final class MediaStorageTest {
    private Path root;

    @Before public void setup() throws IOException {
        assumeTrue(Build.VERSION.SDK_INT >= 26);
        File cache = InstrumentationRegistry.getInstrumentation().getTargetContext().getCacheDir();
        root = Files.createTempDirectory(cache.toPath(), "mobile-storage-");
    }

    @After public void cleanup() throws IOException {
        if (root == null) return;
        try (Stream<Path> paths = Files.walk(root)) {
            for (Path file : paths.sorted(Comparator.reverseOrder()).toArray(Path[]::new)) {
                Files.deleteIfExists(file);
            }
        }
    }

    @Test public void cancelledWriteKeepsCommittedScheduleAndLinksAreRefused() throws IOException {
        LiveTvAtomicSmallFile store = new LiveTvAtomicSmallFile(root.toFile());
        String name = "calendar_phone_plans_v1.json";
        assertTrue(store.write("state", name, "before", () -> true));
        AtomicInteger checks = new AtomicInteger();
        assertFalse(store.write("state", name, "after", () -> checks.incrementAndGet() < 2));
        assertEquals(2, checks.get());
        assertEquals("before", store.read("state", name, 1024));
        Path target = root.resolve("livetv/state").resolve(name);
        Path saved = Files.move(target, root.resolve("original"));
        Files.createSymbolicLink(target, saved);
        assertNull(store.read("state", name, 1024));
        assertFalse(store.write("state", name, "replacement", () -> true));
        assertArrayEquals("before".getBytes(java.nio.charset.StandardCharsets.UTF_8), Files.readAllBytes(saved));
    }

    @Test public void startupReportUriIsReadableAndReadOnlyOnAndroid() throws IOException {
        android.content.Context app = InstrumentationRegistry.getInstrumentation().getTargetContext();
        String report = "Offline fixture · guide ☃";
        android.content.Intent share = com.nuvio.app.features.livetv.ui.ReportSharing_androidKt
            .createStartupReportShareIntent(app, "Synthetic report", report);
        android.net.Uri uri = share.getClipData().getItemAt(0).getUri();
        assertEquals(app.getPackageName() + ".fileprovider", uri.getAuthority());
        assertEquals("nuvio_startup_reports", uri.getPathSegments().get(0));
        assertTrue((share.getFlags() & android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION) != 0);
        assertEquals(0, share.getFlags() & android.content.Intent.FLAG_GRANT_WRITE_URI_PERMISSION);
        try (java.io.InputStream stream = app.getContentResolver().openInputStream(uri)) {
            assertNotNull(stream);
            byte[] bytes = report.getBytes(java.nio.charset.StandardCharsets.UTF_8);
            for (byte b : bytes) assertEquals(b & 0xff, stream.read());
            assertEquals(-1, stream.read());
        } finally {
            new File(new File(app.getCacheDir(), "startup-reports"), uri.getLastPathSegment()).delete();
        }
    }

    @Test public void conversionWorkIdentifiesAndCleansOnlyItsOwnFiles() throws IOException {
        File input;
        try (RecordingDocumentHevcWork work = RecordingDocumentHevcWork.Companion.open(root.toFile())) {
            input = work.input("ts");
            Files.write(input.toPath(), new byte[]{1,2,3});
            work.requireInput(input, 3L);
            Files.write(work.getOutput().toPath(), new byte[]{3,2});
            assertTrue(work.validOutput(2L));
            assertFalse(work.validOutput(3L));
        }
        assertFalse(input.exists());
        assertFalse(input.getParentFile().exists());
    }
}
