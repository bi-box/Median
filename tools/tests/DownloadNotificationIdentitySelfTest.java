// SPDX-License-Identifier: GPL-3.0-only
// Copyright (C) 2026 Median Browser contributors

package com.xinyv.median;

import java.util.HashSet;
import java.util.Set;

/**
 * Named scenarios for {@link DownloadNotificationIdentity}: the progress and completion id ranges
 * must stay apart, and adjacent download ids must never share a request code or data URI (that is
 * what made an older notification's "open" jump to a newer file).
 *
 * <p>Runs with plain {@code javac}/{@code java}; no Android types involved.
 */
public final class DownloadNotificationIdentitySelfTest {
    public static void main(String[] args) {
        progressAndCompleteIdRangesDisjoint();
        adjacentIdsDistinctRequest();
        System.out.println("DownloadNotificationIdentitySelfTest passed");
    }

    /** PROGRESS_AND_COMPLETE_ID_RANGES_DISJOINT: cancel(progressId) can never retire a completion. */
    private static void progressAndCompleteIdRangesDisjoint() {
        long[] ids = new long[] { 0L, 1L, 999L, 1000L, 99999L, 100000L, 123456789L };
        for (long id : ids) {
            int progress = DownloadNotificationIdentity.progressId(id);
            int complete = DownloadNotificationIdentity.completionId(id);
            assertTrue(progress >= DownloadNotificationIdentity.PROGRESS_BASE
                            && progress < DownloadNotificationIdentity.PROGRESS_BASE
                            + DownloadNotificationIdentity.PROGRESS_SPAN,
                    "progress id out of range for " + id + ": " + progress);
            assertTrue(complete >= DownloadNotificationIdentity.COMPLETE_BASE,
                    "completion id below base for " + id + ": " + complete);
            assertTrue(progress != complete, "progress and completion id collided for " + id);
        }
        System.out.println("PROGRESS_AND_COMPLETE_ID_RANGES_DISJOINT: "
                + ids.length + " ids, progress in [7200,8199], completion >= 8200");
    }

    /** ADJACENT_IDS_DISTINCT_REQUEST: six (id, action) combinations of two neighbours stay unique. */
    private static void adjacentIdsDistinctRequest() {
        long[] ids = new long[] { 0L, 1L, 998L, 999L };
        for (long id : ids) {
            Set<Integer> codes = new HashSet<>();
            for (long record : new long[] { id, id + 1L }) {
                for (int action = 0; action < 3; action++) {
                    int code = DownloadNotificationIdentity.requestCode(record, action);
                    assertTrue(codes.add(code), "request code " + code + " reused for record " + record
                            + " action " + action);
                }
            }
            for (boolean share : new boolean[] { false, true }) {
                String first = DownloadNotificationIdentity.dataUri(id, share);
                String second = DownloadNotificationIdentity.dataUri(id + 1L, share);
                assertTrue(!first.equals(second), "data URI shared by adjacent records: " + first);
            }
            assertTrue(!DownloadNotificationIdentity.dataUri(id, false)
                            .equals(DownloadNotificationIdentity.dataUri(id, true)),
                    "open and share data URI identical for record " + id);
        }
        System.out.println("ADJACENT_IDS_DISTINCT_REQUEST: "
                + ids.length + " neighbour pairs, 6 unique request codes + 4 distinct data URIs each");
    }

    private static void assertTrue(boolean value, String message) {
        if (!value) throw new AssertionError(message);
    }
}
