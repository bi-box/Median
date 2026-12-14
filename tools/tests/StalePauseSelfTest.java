// SPDX-License-Identifier: GPL-3.0-only
// Copyright (C) 2026 Median Browser contributors

package com.xinyv.median;

/**
 * Named scenarios for {@link DownloadPausePolicy}: a stale pause notification action must not
 * re-post a finished record as "paused", while pausing an unfinished record must still persist
 * {@code STATUS_PAUSED} and notify exactly once.
 *
 * <p>Runs with plain {@code javac}/{@code java}: the status strings are inlined here because
 * {@code DownloadStore} pulls in Android classes. They are the persisted values of
 * {@code DownloadStore.STATUS_*}; the policy compares the same literals.
 *
 * <p>{@code STATUS_FAILED} is part of the SKIP set: {@code DownloadStore.Item.isTerminal()} is
 * completed/failed/cancelled, so the table and that guard agree on all three.
 */
public final class StalePauseSelfTest {
    private static final String STATUS_PENDING = "pending";
    private static final String STATUS_WAITING = "waiting";
    private static final String STATUS_DOWNLOADING = "downloading";
    private static final String STATUS_PAUSED = "paused";
    private static final String STATUS_COMPLETED = "completed";
    private static final String STATUS_FAILED = "failed";
    private static final String STATUS_CANCELLED = "cancelled";

    public static void main(String[] args) {
        stalePauseNoCompletedRepost();
        failedRecordStalePauseSkipped();
        activePauseNotifiesOnce();
        unknownStatusKeepsPauseBehaviour();
        System.out.println("StalePauseSelfTest passed");
    }

    /** STALE_PAUSE_NO_COMPLETED_REPOST: terminal record in the shade -> zero new notices. */
    private static void stalePauseNoCompletedRepost() {
        String[] terminal = new String[] { STATUS_COMPLETED, STATUS_CANCELLED };
        for (String status : terminal) {
            assertEquals(DownloadPausePolicy.SKIP, DownloadPausePolicy.decide(status),
                    "a terminal record must not be re-announced as paused: " + status);
            MarkPausedProbe probe = new MarkPausedProbe();
            probe.markPaused(status);
            assertEquals(0, probe.notifications, "stale pause on " + status + " must post no notice");
            assertEquals(null, probe.persistedStatus,
                    "stale pause on " + status + " must not rewrite the persisted status");
        }
        assertTrue(DownloadPausePolicy.SKIP != DownloadPausePolicy.NOTIFY_PAUSED,
                "SKIP and NOTIFY_PAUSED must stay distinct decisions");
        System.out.println("STALE_PAUSE_NO_COMPLETED_REPOST: decided SKIP for "
                + String.join("/", terminal) + " -> 0 notifications, status untouched");
    }

    /** FAILED_RECORD_STALE_PAUSE_SKIPPED: a failed record is terminal too -> zero new notices. */
    private static void failedRecordStalePauseSkipped() {
        assertEquals(DownloadPausePolicy.SKIP, DownloadPausePolicy.decide(STATUS_FAILED),
                "a failed record must not be re-announced as paused");
        MarkPausedProbe probe = new MarkPausedProbe();
        probe.markPaused(STATUS_FAILED);
        assertEquals(0, probe.notifications, "stale pause on failed must post no notice");
        assertEquals(null, probe.persistedStatus,
                "stale pause on failed must not rewrite the persisted status");
        System.out.println("FAILED_RECORD_STALE_PAUSE_SKIPPED: decided SKIP for " + STATUS_FAILED
                + " -> 0 notifications, status untouched");
    }

    /** ACTIVE_PAUSE_NOTIFIES_ONCE: each unfinished status still persists PAUSED and notifies once. */
    private static void activePauseNotifiesOnce() {
        String[] active = new String[] { STATUS_PENDING, STATUS_WAITING, STATUS_DOWNLOADING, STATUS_PAUSED };
        for (String status : active) {
            assertEquals(DownloadPausePolicy.NOTIFY_PAUSED, DownloadPausePolicy.decide(status),
                    "unfinished record must notify the pause: " + status);
            MarkPausedProbe probe = new MarkPausedProbe();
            probe.markPaused(status);
            assertEquals(1, probe.notifications, "pause must notify exactly once: " + status);
            assertEquals(STATUS_PAUSED, probe.persistedStatus,
                    "pause must persist STATUS_PAUSED for: " + status);
        }
        System.out.println("ACTIVE_PAUSE_NOTIFIES_ONCE: decided NOTIFY_PAUSED once for "
                + String.join("/", active) + " -> STATUS_PAUSED persisted");
    }

    /** A vanished record must not swallow the pause; the historical path still runs. */
    private static void unknownStatusKeepsPauseBehaviour() {
        MarkPausedProbe probe = new MarkPausedProbe();
        probe.markPaused(null);
        assertEquals(1, probe.notifications, "missing record must still notify the pause once");
        assertEquals(STATUS_PAUSED, probe.persistedStatus, "missing record still persists STATUS_PAUSED");
        assertEquals(DownloadPausePolicy.NOTIFY_PAUSED, DownloadPausePolicy.decide(null),
                "missing record keeps the historical pause path");
        assertEquals(DownloadPausePolicy.NOTIFY_PAUSED, DownloadPausePolicy.decide(""),
                "empty status keeps the historical pause path");
        assertEquals(DownloadPausePolicy.NOTIFY_PAUSED, DownloadPausePolicy.decide("probe"),
                "unknown status keeps the historical pause path");
        System.out.println("UNKNOWN_STATUS_KEEPS_PAUSE_PATH: only completed/failed/cancelled are skipped");
    }

    /** Mirrors {@code AdaptiveDownloadService.markPaused}: a counter/stub, not a print. */
    private static final class MarkPausedProbe {
        int notifications;
        String persistedStatus;

        void markPaused(String status) {
            if (DownloadPausePolicy.decide(status) == DownloadPausePolicy.SKIP) return;
            // The service's non-terminal path: updateAdaptiveTelemetry(STATUS_PAUSED) + one notify.
            persistedStatus = STATUS_PAUSED;
            notifications++;
        }
    }

    private static void assertTrue(boolean value, String message) {
        if (!value) throw new AssertionError(message);
    }

    private static void assertEquals(Object expected, Object actual, String message) {
        if (expected == null ? actual != null : !expected.equals(actual))
            throw new AssertionError(message + ": expected " + expected + ", got " + actual);
    }
}
