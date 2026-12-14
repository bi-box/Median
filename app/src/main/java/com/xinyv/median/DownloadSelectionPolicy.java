// SPDX-License-Identifier: GPL-3.0-only
// Copyright (C) 2026 Median Browser contributors

package com.xinyv.median;

/**
 * Pure rules for the download centre's multi-select delete. No Android type is touched here: the
 * activity feeds in a row's effective status and performs the action this class picks.
 *
 * <p>Deliberately free of {@link DownloadStore} references so the gate can compile it with plain
 * {@code javac}; the status strings below are {@code DownloadStore.STATUS_*} values and must stay
 * set-equal to them (same contract as {@link DownloadCancelPolicy}).
 */
final class DownloadSelectionPolicy {
    private DownloadSelectionPolicy() {}

    private static final String STATUS_PENDING = "pending";
    private static final String STATUS_WAITING = "waiting";
    private static final String STATUS_DOWNLOADING = "downloading";
    private static final String STATUS_PAUSED = "paused";
    private static final String STATUS_COMPLETED = "completed";
    private static final String STATUS_FAILED = "failed";
    private static final String STATUS_CANCELLED = "cancelled";

    /** Every status a stored record can carry; must stay set-equal to {@code DownloadStore.STATUS_*}. */
    private static final String[] KNOWN_STATUSES = {
            STATUS_PENDING, STATUS_WAITING, STATUS_DOWNLOADING,
            STATUS_PAUSED, STATUS_COMPLETED, STATUS_FAILED, STATUS_CANCELLED
    };

    /** What a batch delete does with one selected record; mirrors the single-row buttons exactly. */
    enum Action {
        /** Finished record: delete the bytes via {@link DownloadDeletePolicy}, then drop the record. */
        DELETE_BYTES,
        /** Unfinished record: stop the task with the existing cancel semantics, then drop the record. */
        CANCEL_THEN_REMOVE
    }

    /**
     * A row may join the batch only when its status is one this screen knows. A batch runs as one
     * unattended pass after a single confirmation, so a record whose status cannot be classified
     * (corrupt store, status written by a newer build) stays out: it keeps its own row buttons,
     * where every consequence is spelled out. Unknown statuses also never reach
     * {@link Action#DELETE_BYTES}, so a batch can never delete bytes on a guess.
     */
    static boolean canSelect(String status) {
        for (String known : KNOWN_STATUSES) if (known.equals(status)) return true;
        return false;
    }

    /** The single-row path a batch must reuse for this record. Call only when {@link #canSelect}. */
    static Action actionFor(String status) {
        return STATUS_COMPLETED.equals(status) ? Action.DELETE_BYTES : Action.CANCEL_THEN_REMOVE;
    }

    /** The batch toolbar's delete button is live only inside the selection mode with a target. */
    static boolean canDelete(boolean selecting, int selectedCount) {
        return selecting && selectedCount > 0;
    }

    /**
     * A legacy (DownloadManager-backed) record may still own a live system task in these states:
     * pending/queued, waiting for a network, downloading, or paused with bytes on disk. Dropping
     * such a record without {@code DownloadManager.remove()} would leave the task running (or
     * parked) with no row left to reach it — invisible bytes and, for an active one, a download
     * that keeps writing into the public directory after the user deleted its row.
     *
     * <p>Terminal states are deliberately out: {@code DownloadManager.remove()} also deletes the
     * downloaded file, and dropping a finished record's row must not touch its file (that is what
     * the separate "delete file" button and {@link DownloadDeletePolicy} are for).
     */
    static boolean ownsSystemTask(String status) {
        return STATUS_PENDING.equals(status) || STATUS_WAITING.equals(status)
                || STATUS_DOWNLOADING.equals(status) || STATUS_PAUSED.equals(status);
    }
}
