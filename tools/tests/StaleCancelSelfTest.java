// SPDX-License-Identifier: GPL-3.0-only
// Copyright (C) 2026 Median Browser contributors

package com.xinyv.median;

/**
 * Named scenarios for {@link DownloadCancelPolicy}: a stale cancel notification action must not
 * re-post a completion notice, while cancelling an unfinished record must still notify exactly once.
 *
 * <p>Runs with plain {@code javac}/{@code java}: the status strings are inlined here because
 * {@code DownloadStore} pulls in Android classes. They are the persisted values of
 * {@code DownloadStore.STATUS_*}; the policy compares the same literals.
 */
public final class StaleCancelSelfTest {
    private static final String STATUS_PENDING = "pending";
    private static final String STATUS_WAITING = "waiting";
    private static final String STATUS_DOWNLOADING = "downloading";
    private static final String STATUS_PAUSED = "paused";
    private static final String STATUS_COMPLETED = "completed";
    private static final String STATUS_FAILED = "failed";
    private static final String STATUS_CANCELLED = "cancelled";

    public static void main(String[] args) {
        staleCancelNoCompletedRepost();
        activeCancelNotifiesOnce();
        unknownStatusKeepsCancelBehaviour();
        System.out.println("StaleCancelSelfTest passed");
    }

    /** STALE_CANCEL_NO_COMPLETED_REPOST: terminal completion in the shade -> zero new notices. */
    private static void staleCancelNoCompletedRepost() {
        assertEquals(DownloadCancelPolicy.SKIP, DownloadCancelPolicy.decide(STATUS_COMPLETED),
                "a completed record must not be re-announced");
        assertTrue(DownloadCancelPolicy.SKIP != DownloadCancelPolicy.NOTIFY_CANCELLED,
                "SKIP and NOTIFY_CANCELLED must stay distinct decisions");
        System.out.println("STALE_CANCEL_NO_COMPLETED_REPOST: decided SKIP for " + STATUS_COMPLETED);
    }

    /** ACTIVE_CANCEL_NOTIFIES_ONCE: each unfinished status still posts one cancellation notice. */
    private static void activeCancelNotifiesOnce() {
        String[] active = new String[] { STATUS_PENDING, STATUS_WAITING, STATUS_DOWNLOADING, STATUS_PAUSED };
        for (String status : active) {
            assertEquals(DownloadCancelPolicy.NOTIFY_CANCELLED, DownloadCancelPolicy.decide(status),
                    "unfinished record must notify cancellation once: " + status);
        }
        // Failed/cancelled records already look inactive but still have partial data to retire,
        // so the historical "one cancellation notice" path stays in place for them too.
        assertEquals(DownloadCancelPolicy.NOTIFY_CANCELLED, DownloadCancelPolicy.decide(STATUS_FAILED),
                "failed record keeps the single cancellation notice");
        assertEquals(DownloadCancelPolicy.NOTIFY_CANCELLED, DownloadCancelPolicy.decide(STATUS_CANCELLED),
                "cancelled record keeps the single cancellation notice");
        System.out.println("ACTIVE_CANCEL_NOTIFIES_ONCE: decided NOTIFY_CANCELLED once for "
                + String.join("/", active) + "/" + STATUS_FAILED + "/" + STATUS_CANCELLED);
    }

    /** A vanished record must not silently swallow the cancel; cleanup still runs. */
    private static void unknownStatusKeepsCancelBehaviour() {
        assertEquals(DownloadCancelPolicy.NOTIFY_CANCELLED, DownloadCancelPolicy.decide(null),
                "missing record keeps the historical cancel path");
        assertEquals(DownloadCancelPolicy.NOTIFY_CANCELLED, DownloadCancelPolicy.decide(""),
                "empty status keeps the historical cancel path");
        assertEquals(DownloadCancelPolicy.NOTIFY_CANCELLED, DownloadCancelPolicy.decide("probe"),
                "unknown status keeps the historical cancel path");
        System.out.println("UNKNOWN_STATUS_KEEPS_CANCEL_PATH: only completed is skipped");
    }

    private static void assertTrue(boolean value, String message) {
        if (!value) throw new AssertionError(message);
    }

    private static void assertEquals(int expected, int actual, String message) {
        if (expected != actual) throw new AssertionError(message + ": expected " + expected + ", got " + actual);
    }
}
