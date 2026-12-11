// SPDX-License-Identifier: GPL-3.0-only
// Copyright (C) 2026 Median Browser contributors

package com.xinyv.median;

/**
 * Pure decision table for an incoming {@code ACTION_CANCEL} on the adaptive downloader.
 *
 * <p>Notification actions outlive the task they were built for: the shade can still hold the
 * progress notification's cancel button after the worker has committed a completion. Re-posting a
 * "completed" banner on that stale tap produces a second, action-less completion notification next
 * to the real one, so a terminal record must be left alone.
 *
 * <p>Deliberately free of Android and {@link DownloadStore} references so the gate can compile it
 * with plain {@code javac}; the status strings below are {@code DownloadStore.STATUS_*} values.
 */
final class DownloadCancelPolicy {
    /** Terminal record: post nothing, the completion notification already exists. */
    static final int SKIP = 0;
    /** Unfinished or unknown record: clean up and post exactly one cancellation notification. */
    static final int NOTIFY_CANCELLED = 1;

    private static final String STATUS_COMPLETED = "completed";

    private DownloadCancelPolicy() {}

    /**
     * @param status persisted download status, may be {@code null} when the record disappeared;
     *               an unknown status keeps the historical cancel behaviour rather than silently
     *               dropping the request.
     */
    static int decide(String status) {
        return STATUS_COMPLETED.equals(status) ? SKIP : NOTIFY_CANCELLED;
    }
}
