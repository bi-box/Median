// SPDX-License-Identifier: GPL-3.0-only
// Copyright (C) 2026 Median Browser contributors

package com.xinyv.median;

/**
 * Pure decision table for a stale {@code ACTION_PAUSE} on the adaptive downloader.
 *
 * <p>Notification actions outlive the task they were built for: the shade can still hold the
 * progress notification's pause button after the worker has committed a completion or a cancel.
 * Re-posting "paused" on that late tap flips a finished record into an active-looking notice, so a
 * terminal record must be left alone.
 *
 * <p>Deliberately free of Android and {@link DownloadStore} references so the gate can compile it
 * with plain {@code javac}; the status strings below are {@code DownloadStore.STATUS_*} values.
 */
final class DownloadPausePolicy {
    /** Terminal record: post nothing, the completion/cancellation notice is already there. */
    static final int SKIP = 0;
    /** Unfinished or unknown record: persist the pause and post exactly one paused notification. */
    static final int NOTIFY_PAUSED = 1;

    private static final String STATUS_COMPLETED = "completed";
    private static final String STATUS_FAILED = "failed";
    private static final String STATUS_CANCELLED = "cancelled";

    private DownloadPausePolicy() {}

    /**
     * @param status persisted download status, may be {@code null} when the record disappeared;
     *               an unknown status keeps the historical pause behaviour rather than silently
     *               dropping the request.
     */
    static int decide(String status) {
        return STATUS_COMPLETED.equals(status) || STATUS_FAILED.equals(status)
                || STATUS_CANCELLED.equals(status) ? SKIP : NOTIFY_PAUSED;
    }
}
