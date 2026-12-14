package com.xinyv.median;

public final class DownloadCenterPolicySelfTest {
    public static void main(String[] args) {
        assertTrue(DownloadCenterPolicy.isActive(DownloadStore.STATUS_PENDING), "pending must be active");
        assertTrue(DownloadCenterPolicy.isActive(DownloadStore.STATUS_DOWNLOADING), "downloading must be active");
        assertFalse(DownloadCenterPolicy.isActive(DownloadStore.STATUS_PAUSED), "paused must not be active");
        assertTrue(DownloadCenterPolicy.isProblem(DownloadStore.STATUS_FAILED), "failed must be a problem");
        assertFalse(DownloadCenterPolicy.isProblem(DownloadStore.STATUS_COMPLETED), "completed must not be a problem");
        assertTrue(DownloadCenterPolicy.canResume(DownloadStore.STATUS_FAILED),
                "ordinary failures should offer retry");
        assertTrue(DownloadCenterPolicy.canResume(DownloadStore.STATUS_PAUSED),
                "paused tasks should offer resume");
        assertTrue(DownloadCenterPolicy.canOpen(DownloadStore.STATUS_COMPLETED), "completed must open");
        assertEquals(0L, DownloadCenterPolicy.resolvedTotal(0L, 0L), "unknown total");
        assertEquals(4096L, DownloadCenterPolicy.resolvedTotal(4096L, 0L), "known total must survive empty telemetry");
        assertEquals(8192L, DownloadCenterPolicy.resolvedTotal(4096L, 8192L), "response total must replace hint");
        assertEquals(0, DownloadCenterPolicy.progressPermille(512L, 0L), "unknown progress");
        assertEquals(500, DownloadCenterPolicy.progressPermille(512L, 1024L), "half progress");
        assertEquals(1000, DownloadCenterPolicy.progressPermille(2048L, 1024L), "overrun progress");
        assertEquals(999, DownloadCenterPolicy.progressPermille(Long.MAX_VALUE - 1L, Long.MAX_VALUE), "large progress");
        DownloadStore.Item item = new DownloadStore.Item();
        item.filename = "one.bin";
        item.downloadedBytes = 7L;
        DownloadStore.Item copy = item.copy();
        copy.filename = "two.bin";
        assertTrue("one.bin".equals(item.filename) && copy.downloadedBytes == 7L, "download snapshot clone");
        effectiveStatusMatrix();
        System.out.println("DownloadCenterPolicySelfTest passed");
    }

    /**
     * EFFECTIVE_STATUS_*: 下载中心展示状态的回落口径。设备面（r22 B1）只验过一种，这里把矩阵钉住：
     * legacy 记录的系统任务消失后只有「还在跑」的三个状态回落成 cancelled，其余原样；
     * 系统上报仍存在时永远以系统为准；adaptive 记录根本不看系统侧。
     */
    private static void effectiveStatusMatrix() {
        String[] legacyActive = new String[] { DownloadStore.STATUS_PENDING, DownloadStore.STATUS_WAITING,
                DownloadStore.STATUS_DOWNLOADING };
        for (String stored : legacyActive) {
            assertEquals(DownloadStore.STATUS_CANCELLED,
                    DownloadCenterPolicy.effectiveStatus(false, stored, null),
                    "EFFECTIVE_STATUS_LEGACY_TASK_GONE_ACTIVE_FALLS_BACK: " + stored);
            assertEquals(stored, DownloadCenterPolicy.effectiveStatus(true, stored, null),
                    "EFFECTIVE_STATUS_ADAPTIVE_IGNORES_SYSTEM_SIDE: " + stored);
        }
        String[] keeps = new String[] { DownloadStore.STATUS_PAUSED, DownloadStore.STATUS_COMPLETED,
                DownloadStore.STATUS_FAILED, DownloadStore.STATUS_CANCELLED };
        for (String stored : keeps) {
            assertEquals(stored, DownloadCenterPolicy.effectiveStatus(false, stored, null),
                    "EFFECTIVE_STATUS_LEGACY_TASK_GONE_TERMINAL_KEPT: " + stored);
        }
        // 系统上报存在就以系统为准，连「存的是终态、系统说在跑」这种迷路也交给系统。
        assertEquals(DownloadStore.STATUS_DOWNLOADING,
                DownloadCenterPolicy.effectiveStatus(false, DownloadStore.STATUS_COMPLETED,
                        DownloadStore.STATUS_DOWNLOADING),
                "EFFECTIVE_STATUS_SYSTEM_WINS_WHEN_PRESENT");
        assertEquals(DownloadStore.STATUS_COMPLETED,
                DownloadCenterPolicy.effectiveStatus(false, DownloadStore.STATUS_PENDING,
                        DownloadStore.STATUS_COMPLETED),
                "EFFECTIVE_STATUS_SYSTEM_COMPLETED_WINS");
        // 空串（value(null) 的产物）不是活跃态，原样返回，不会被误判成 cancelled。
        assertEquals("", DownloadCenterPolicy.effectiveStatus(false, "", null),
                "EFFECTIVE_STATUS_UNKNOWN_STORED_KEPT");
        System.out.println("EFFECTIVE_STATUS: 3 活跃态回落 cancelled / 4 个非活跃态原样 / 系统上报优先 / adaptive 不看系统侧");
    }

    private static void assertTrue(boolean value, String message) {
        if (!value) throw new AssertionError(message);
    }

    private static void assertFalse(boolean value, String message) { assertTrue(!value, message); }

    private static void assertEquals(String expected, String actual, String message) {
        if (expected == null ? actual != null : !expected.equals(actual)) {
            throw new AssertionError(message + ": expected " + expected + ", got " + actual);
        }
    }

    private static void assertEquals(long expected, long actual, String message) {
        if (expected != actual) throw new AssertionError(message + ": expected " + expected + ", got " + actual);
    }
}
