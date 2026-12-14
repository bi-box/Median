// SPDX-License-Identifier: GPL-3.0-only
// Copyright (C) 2026 Median Browser contributors

package com.xinyv.median;

/**
 * Notification identity for one download record: progress id, completion id, the distinguishing
 * intent data and the {@code PendingIntent} request code.
 *
 * <p>Why this exists: {@code Intent.filterEquals} compares action/data/type/component/categories —
 * <em>not</em> extras. With {@code FLAG_UPDATE_CURRENT} two completion notifications whose intents
 * differ only in extras therefore share one {@code PendingIntent}, and the second download rewrites
 * the first one's "open" payload: tapping the earlier notification opened the later file. Two
 * independent knobs fix that here:
 *
 * <ul>
 *   <li>{@link #dataUri} gives every (record, open/share) pair its own data URI, which does take
 *       part in {@code filterEquals};</li>
 *   <li>{@link #requestCode} derives a request code from the record and the action, so adjacent
 *       ids can never produce overlapping code sets.</li>
 * </ul>
 *
 * <p>The progress and completion id ranges are disjoint as well, so {@code cancel(progressId)}
 * can never retire a completion notification (and vice versa). Ranges are deliberately narrow on
 * the progress side: 1000 concurrent progress slots is far beyond the pool, while completion
 * records accumulate and need the wider window.
 *
 * <p>No Android types on purpose: the gate compiles this with plain {@code javac}.
 */
final class DownloadNotificationIdentity {
    /** Progress notifications live in 7200..8199 (1000 slots). */
    static final int PROGRESS_BASE = 7200;
    static final int PROGRESS_SPAN = 1000;
    /** Completion notifications live in 8200..108199, never overlapping the progress range. */
    static final int COMPLETE_BASE = 8200;
    static final int COMPLETE_SPAN = 100000;

    private DownloadNotificationIdentity() {}

    /** Notification id of the in-flight progress notification for {@code id}. */
    static int progressId(long id) {
        // Reduce first, then negate: Math.abs(Long.MIN_VALUE) would stay negative.
        return PROGRESS_BASE + (int) Math.abs(id % PROGRESS_SPAN);
    }

    /** Notification id of the completion notification for {@code id}. */
    static int completionId(long id) {
        return COMPLETE_BASE + (int) Math.abs(id % COMPLETE_SPAN);
    }

    /**
     * Intent data for the open/share deep link. The data URI is what makes two records with equal
     * extras distinguishable to {@code Intent.filterEquals}.
     */
    static String dataUri(long id, boolean share) {
        return "median://download/" + Math.abs(id) + (share ? "/share" : "/open");
    }

    /**
     * Request code for one {@code PendingIntent.getActivity} of a completion notification.
     *
     * @param action 0 = content tap, 1 = "open" action, 2 = "share" action
     */
    static int requestCode(long id, int action) {
        // Three codes per record: consecutive completion ids stay 3 apart, so the sets
        // {c*3, c*3+1, c*3+2} and {(c+1)*3 .. (c+1)*3+2} never intersect.
        return completionId(id) * 3 + action;
    }
}
