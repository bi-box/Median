package com.xinyv.median;

/** Named scenarios for the download centre's multi-select delete rules (pure, no Android runtime). */
public final class DownloadSelectionPolicySelfTest {
    private static final String[] KNOWN = {
            "pending", "waiting", "downloading", "paused", "completed", "failed", "cancelled"
    };

    public static void main(String[] args) {
        selectKnownStatuses();
        selectUnknownStatusRejected();
        actionMatchesSingleRowPath();
        canDeleteRequiresSelection();
        ownsSystemTaskCoversUnfinishedOnly();
        System.out.println("DownloadSelectionPolicySelfTest passed");
    }

    /** Every status a stored record can carry is selectable, so no row is silently un-batchable. */
    private static void selectKnownStatuses() {
        for (String status : KNOWN) {
            assertTrue(DownloadSelectionPolicy.canSelect(status), "SELECT_KNOWN_STATUSES " + status);
        }
        assertTrue(KNOWN.length == 7, "SELECT_KNOWN_STATUSES status list must cover DownloadStore.STATUS_*");
        System.out.println("passed SELECT_KNOWN_STATUSES");
    }

    /**
     * A batch is one unattended pass: a status this class cannot classify must stay out of it
     * instead of being guessed into a delete.
     */
    private static void selectUnknownStatusRejected() {
        String[] unknown = {
                null, "", " ", "publishing", "cancelling", "preparing", "COMPLETED",
                "completed ", "downloading ", "done"
        };
        for (String status : unknown) {
            assertFalse(DownloadSelectionPolicy.canSelect(status), "SELECT_UNKNOWN_STATUS_REJECTED " + status);
            assertTrue(DownloadSelectionPolicy.actionFor(status) != DownloadSelectionPolicy.Action.DELETE_BYTES,
                    "SELECT_UNKNOWN_STATUS_REJECTED unknown status must never delete bytes: " + status);
        }
        System.out.println("passed SELECT_UNKNOWN_STATUS_REJECTED");
    }

    /** The batch must reuse the single-row path: finished deletes bytes, everything else cancels first. */
    private static void actionMatchesSingleRowPath() {
        assertEquals(DownloadSelectionPolicy.Action.DELETE_BYTES,
                DownloadSelectionPolicy.actionFor("completed"), "ACTION_MATCHES_SINGLE_ROW_PATH completed");
        String[] unfinished = { "pending", "waiting", "downloading", "paused", "failed", "cancelled" };
        for (String status : unfinished) {
            assertEquals(DownloadSelectionPolicy.Action.CANCEL_THEN_REMOVE,
                    DownloadSelectionPolicy.actionFor(status), "ACTION_MATCHES_SINGLE_ROW_PATH " + status);
        }
        System.out.println("passed ACTION_MATCHES_SINGLE_ROW_PATH");
    }

    /** The toolbar delete button never fires outside the selection mode or with nothing selected. */
    private static void canDeleteRequiresSelection() {
        assertFalse(DownloadSelectionPolicy.canDelete(false, 0), "CAN_DELETE_REQUIRES_SELECTION idle, nothing selected");
        assertFalse(DownloadSelectionPolicy.canDelete(false, 3), "CAN_DELETE_REQUIRES_SELECTION idle with leftovers");
        assertFalse(DownloadSelectionPolicy.canDelete(true, 0), "CAN_DELETE_REQUIRES_SELECTION every row deselected");
        assertFalse(DownloadSelectionPolicy.canDelete(true, -1), "CAN_DELETE_REQUIRES_SELECTION negative count");
        assertTrue(DownloadSelectionPolicy.canDelete(true, 1), "CAN_DELETE_REQUIRES_SELECTION one row");
        assertTrue(DownloadSelectionPolicy.canDelete(true, 9), "CAN_DELETE_REQUIRES_SELECTION many rows");
        System.out.println("passed CAN_DELETE_REQUIRES_SELECTION");
    }

    /**
     * Dropping a legacy row must also detach its system task while that task can still run (or be
     * resumed); in terminal states the task must be left alone, because removing it would delete
     * the downloaded file. Any status this class does not know is never treated as live.
     */
    private static void ownsSystemTaskCoversUnfinishedOnly() {
        String[] live = { "pending", "waiting", "downloading", "paused" };
        for (String status : live) {
            assertTrue(DownloadSelectionPolicy.ownsSystemTask(status), "OWNS_SYSTEM_TASK_UNFINISHED " + status);
        }
        String[] terminal = { "completed", "failed", "cancelled", "", "publishing", "COMPLETED" };
        for (String status : terminal) {
            assertFalse(DownloadSelectionPolicy.ownsSystemTask(status), "OWNS_SYSTEM_TASK_TERMINAL " + status);
        }
        System.out.println("passed OWNS_SYSTEM_TASK_UNFINISHED");
    }

    private static void assertTrue(boolean value, String message) {
        if (!value) throw new AssertionError(message);
    }

    private static void assertFalse(boolean value, String message) { assertTrue(!value, message); }

    private static void assertEquals(DownloadSelectionPolicy.Action expected, DownloadSelectionPolicy.Action actual,
                                     String message) {
        if (expected != actual) throw new AssertionError(message + ": expected " + expected + ", got " + actual);
    }
}
