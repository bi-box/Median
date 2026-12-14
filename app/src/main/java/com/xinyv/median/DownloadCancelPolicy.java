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
 * <p>A failed record is terminal in a different sense: its banner already explains why the download
 * broke, so a stale cancel may retire the leftover partial bytes but must not rewrite the status or
 * post a second notice (that would relabel the failure as "cancelled" and hide the reason).
 *
 * <p>Deliberately free of Android and {@link DownloadStore} references so the gate can compile it
 * with plain {@code javac}; the status strings below are {@code DownloadStore.STATUS_*} values.
 */
final class DownloadCancelPolicy {
    /** Completed record: post nothing, the completion notification already exists. */
    static final int SKIP = 0;
    /** Failed record: delete the partial files only — status, reason and banner stay as they are. */
    static final int CLEAN_PARTIAL_ONLY = 1;
    /** Unfinished or unknown record: clean up and post exactly one cancellation notification. */
    static final int NOTIFY_CANCELLED = 2;

    private static final String STATUS_COMPLETED = "completed";
    private static final String STATUS_FAILED = "failed";
    private static final String STATUS_CANCELLED = "cancelled";

    /** The terminal statuses this policy owns; must stay set-equal to {@code DownloadStore.isTerminal}. */
    static final String[] TERMINAL_STATUSES = {STATUS_COMPLETED, STATUS_FAILED, STATUS_CANCELLED};

    private DownloadCancelPolicy() {}

    /**
     * @param status persisted download status, may be {@code null} when the record disappeared;
     *               an unknown status keeps the historical cancel behaviour rather than silently
     *               dropping the request.
     *
     * <p>A cancelled record falls through to {@link #NOTIFY_CANCELLED} instead of a fourth branch:
     * re-sending the cancellation notice is idempotent (same notification id, same text), and the
     * historical path already retires any partial bytes left behind, so a dedicated branch would
     * only add a case without changing what the user sees.
     */
    static int decide(String status) {
        if (STATUS_COMPLETED.equals(status)) return SKIP;
        if (STATUS_FAILED.equals(status)) return CLEAN_PARTIAL_ONLY;
        // fallthrough: STATUS_CANCELLED —— 重发同一条取消通知是幂等的，历史路径已经清过 partial，
        // 加第四个分支不改变用户看到的东西（gate-r12 H2 要求每个终态都有分支或这条显式豁免）。
        return NOTIFY_CANCELLED;
    }
}
