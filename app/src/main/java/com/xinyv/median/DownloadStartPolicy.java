// SPDX-License-Identifier: GPL-3.0-only
// Copyright (C) 2026 Median Browser contributors

package com.xinyv.median;

/**
 * Pure decision table for an incoming start request on the adaptive downloader
 * ({@code ACTION_DOWNLOAD} / {@code ACTION_RESUME}).
 *
 * <p>Notification actions outlive the task they were built for, and {@code START_REDELIVER_INTENT}
 * can replay the original download intent: a start can therefore name a record that already
 * finished. {@code runTask} refuses to publish such a record again, but by then
 * {@code onStartCommand} has already posted the 72xx "preparing download" progress notification and
 * entered the foreground — the user sees an active-looking notice flash next to the 82xx completion
 * banner, Android 15+ spends part of its shared six-hour dataSync budget on a no-op, and if
 * {@code startForeground} is rejected the catch block rewrites the finished record as failed.
 *
 * <p>A failed record is deliberately <em>not</em> skipped: its banner carries its own "continue"
 * action and that retry is a real download, not a no-op.
 *
 * <p>Deliberately free of Android and {@link DownloadStore} references so the gate can compile it
 * with plain {@code javac}; the status strings below are {@code DownloadStore.STATUS_*} values.
 */
final class DownloadStartPolicy {
    /** {@code runTask} would return without doing any work: post nothing, start nothing. */
    static final int SKIP = 0;
    /** The worker has something to do (fresh, paused, or an explicit retry of a failed record). */
    static final int START = 1;

    private static final String STATUS_COMPLETED = "completed";
    private static final String STATUS_CANCELLED = "cancelled";

    private DownloadStartPolicy() {}

    /**
     * @param status persisted download status, may be {@code null} when the record disappeared
     *               (the caller stops the service in that case, so the value is not inspected).
     */
    static int decide(String status) {
        // 取消记录在 onStartCommand 的更早分支里被拦下并 deletePartialFiles：这里的 SKIP 只表达
        // 「runTask 不会干活」，不替代那段清理，改代码时别把清理一起删掉。
        return STATUS_COMPLETED.equals(status) || STATUS_CANCELLED.equals(status) ? SKIP : START;
    }
}
