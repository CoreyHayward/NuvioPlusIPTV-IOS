package com.liskovsoft.youtubeapi.videoinfo.models;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Where a live stream was when its links were looked up: the newest piece and its time on the stream's own clock. The start
 * time and first piece in DashInfo are rounded for each piece, which is seconds off on a stream that has been on for months.
 */
public final class LiveHead {
    private static final int MAX_KEPT = 16;
    private static final Map<String, LiveHead> sHeads = new ConcurrentHashMap<>();

    /** The newest piece's number. */
    public final int number;
    /** The newest piece's time on the stream's own clock. */
    public final long timeMs;
    /** This device's clock when that was so. */
    public final long atMs;

    private LiveHead(int number, long timeMs, long atMs) {
        this.number = number;
        this.timeMs = timeMs;
        this.atMs = atMs;
    }

    /** Keeps [videoId]'s; forgets the one before when YouTube didn't say. */
    public static void keep(String videoId, DashInfo info) {
        if (videoId == null) {
            return;
        }

        sHeads.remove(videoId);

        if (!(info instanceof DashInfoHeaders)) {
            return;
        }

        DashInfoHeaders headers = (DashInfoHeaders) info;

        if (headers.getLastSegmentNum() <= 0 || headers.getStreamDurationMs() <= 0) {
            return;
        }

        if (sHeads.size() >= MAX_KEPT) {
            sHeads.clear();
        }

        sHeads.put(videoId, new LiveHead(headers.getLastSegmentNum(), headers.getStreamDurationMs(), System.currentTimeMillis()));
    }

    public static LiveHead of(String videoId) {
        return videoId != null ? sHeads.get(videoId) : null;
    }
}
