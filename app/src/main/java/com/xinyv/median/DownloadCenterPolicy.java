// SPDX-License-Identifier: GPL-3.0-only
// Copyright (C) 2026 Median Browser contributors

package com.xinyv.median;

/** Pure task-state rules shared by the download center UI and its self-test. */
final class DownloadCenterPolicy {
    private DownloadCenterPolicy() {}

    static boolean isActive(String status) {
        return DownloadStore.STATUS_PENDING.equals(status) || DownloadStore.STATUS_WAITING.equals(status) ||
                DownloadStore.STATUS_DOWNLOADING.equals(status);
    }

    static boolean isProblem(String status) {
        return DownloadStore.STATUS_FAILED.equals(status) || DownloadStore.STATUS_CANCELLED.equals(status);
    }

    static boolean canResume(String status) {
        return DownloadStore.STATUS_PAUSED.equals(status) ||
                DownloadStore.STATUS_FAILED.equals(status);
    }

    static boolean canOpen(String status) { return DownloadStore.STATUS_COMPLETED.equals(status); }

    /**
     * 下载中心展示用的状态：adaptive（自研引擎）记录只信自己存的状态；legacy（系统 DownloadManager）
     * 记录优先用系统上报的状态，系统那边已经没有这条任务时（{@code systemStatus == null}），
     * 存着的「还在跑」状态（pending/waiting/downloading）回落成「已取消」——否则一条系统任务早已消失的
     * 记录会永远显示为进行中，还继续占着「进行中」计数。终态与 paused 原样保留。
     */
    static String effectiveStatus(boolean adaptive, String storedStatus, String systemStatus) {
        if (adaptive) return storedStatus;
        if (systemStatus != null) return systemStatus;
        return isActive(storedStatus) ? DownloadStore.STATUS_CANCELLED : storedStatus;
    }

    /** Keeps a previously discovered size when a later telemetry tick has no size information. */
    static long resolvedTotal(long knownTotal, long reportedTotal) {
        return reportedTotal > 0L ? reportedTotal : Math.max(0L, knownTotal);
    }

    /** Overflow-safe progress in tenths of one percent, clamped to 0..1000. */
    static int progressPermille(long downloaded, long total) {
        if (total <= 0L || downloaded <= 0L) return 0;
        if (downloaded >= total) return 1000;
        return (int) Math.min(999L, (long) Math.floor((downloaded / (double) total) * 1000d));
    }
}
