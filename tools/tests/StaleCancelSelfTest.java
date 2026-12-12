// SPDX-License-Identifier: GPL-3.0-only
// Copyright (C) 2026 Median Browser contributors

package com.xinyv.median;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/**
 * Named scenarios for {@link DownloadCancelPolicy}: a stale cancel notification action must not
 * re-post a completion notice, must not relabel a failed record as cancelled, and cancelling an
 * unfinished record must still notify exactly once.
 *
 * <p>Runs with plain {@code javac}/{@code java}: the status strings are inlined here because
 * {@code DownloadStore} pulls in Android classes. They are the persisted values of
 * {@code DownloadStore.STATUS_*}; the policy compares the same literals.
 */
public final class StaleCancelSelfTest {
    /** Resolved from the repository root, which is where {@code tools/static_checks.sh} runs. */
    private static final String SERVICE_SOURCE = "app/src/main/java/com/xinyv/median/AdaptiveDownloadService.java";

    /** Scenarios that actually ran; the summary line is built from this, so deleting a call is visible. */
    private static final List<String> RAN = new ArrayList<String>();

    private static final String STATUS_PENDING = "pending";
    private static final String STATUS_WAITING = "waiting";
    private static final String STATUS_DOWNLOADING = "downloading";
    private static final String STATUS_PAUSED = "paused";
    private static final String STATUS_COMPLETED = "completed";
    private static final String STATUS_FAILED = "failed";
    private static final String STATUS_CANCELLED = "cancelled";

    public static void main(String[] args) {
        // 顺序有讲究：tools/static_checks.sh 只回显最后一行且截断到 100 字符，所以门禁要抓的
        // 「策略三态」场景排在最前（否则名字会被截掉 —— r11 V11 F1 的实测发现）。
        staleCancelFailedCleanPartialOnly();
        staleCancelNoCompletedRepost();
        staleCancelFailedNoStatusRewrite();
        activeCancelNotifiesOnce();
        unknownStatusKeepsCancelBehaviour();
        // 收尾行由**实际跑过的**场景名拼出来（不是写死的字符串）：tools/static_checks.sh 只回显
        // 子进程最后一行（cut -c1-100），门禁据此确认这些场景是真跑出来的。删掉任何一处场景调用，
        // 它的名字就不再出现在收尾行里 ⇒ C4/S7a 必红（r11 V11 F1 的最小改法）。
        System.out.println("passed: " + String.join(" ", RAN));
    }

    /** STALE_CANCEL_NO_COMPLETED_REPOST: terminal completion in the shade -> zero new notices. */
    private static void staleCancelNoCompletedRepost() {
        RAN.add("STALE_CANCEL_NO_COMPLETED_REPOST");
        assertEquals(DownloadCancelPolicy.SKIP, DownloadCancelPolicy.decide(STATUS_COMPLETED),
                "a completed record must not be re-announced");
        assertTrue(DownloadCancelPolicy.SKIP != DownloadCancelPolicy.NOTIFY_CANCELLED,
                "SKIP and NOTIFY_CANCELLED must stay distinct decisions");
        System.out.println("STALE_CANCEL_NO_COMPLETED_REPOST: decided SKIP for " + STATUS_COMPLETED);
    }

    /** ACTIVE_CANCEL_NOTIFIES_ONCE: each unfinished status still posts one cancellation notice. */
    private static void activeCancelNotifiesOnce() {
        RAN.add("ACTIVE_CANCEL_NOTIFIES_ONCE");
        String[] active = new String[] { STATUS_PENDING, STATUS_WAITING, STATUS_DOWNLOADING, STATUS_PAUSED };
        for (String status : active) {
            assertEquals(DownloadCancelPolicy.NOTIFY_CANCELLED, DownloadCancelPolicy.decide(status),
                    "unfinished record must notify cancellation once: " + status);
        }
        // A cancelled record re-sends the same notice (idempotent); a failed one is asserted by
        // STALE_CANCEL_FAILED_CLEAN_PARTIAL_ONLY because r11 moved it to CLEAN_PARTIAL_ONLY.
        assertEquals(DownloadCancelPolicy.NOTIFY_CANCELLED, DownloadCancelPolicy.decide(STATUS_CANCELLED),
                "cancelled record keeps the single cancellation notice");
        System.out.println("ACTIVE_CANCEL_NOTIFIES_ONCE: decided NOTIFY_CANCELLED once for "
                + String.join("/", active) + "/" + STATUS_CANCELLED);
    }

    /**
     * STALE_CANCEL_FAILED_CLEAN_PARTIAL_ONLY: a stale cancel on a failed record retires the partial
     * bytes only, so it must not be confused with the notifying decision.
     */
    private static void staleCancelFailedCleanPartialOnly() {
        RAN.add("STALE_CANCEL_FAILED_CLEAN_PARTIAL_ONLY");
        assertEquals(DownloadCancelPolicy.CLEAN_PARTIAL_ONLY, DownloadCancelPolicy.decide(STATUS_FAILED),
                "failed record must only have its partial files retired");
        assertTrue(DownloadCancelPolicy.CLEAN_PARTIAL_ONLY != DownloadCancelPolicy.NOTIFY_CANCELLED,
                "CLEAN_PARTIAL_ONLY and NOTIFY_CANCELLED must stay distinct decisions");
        System.out.println("STALE_CANCEL_FAILED_CLEAN_PARTIAL_ONLY: decided CLEAN_PARTIAL_ONLY for "
                + STATUS_FAILED + " (no status rewrite, no notification)");
    }

    /**
     * STALE_CANCEL_FAILED_NO_STATUS_REWRITE: the service-side pin — the {@code CLEAN_PARTIAL_ONLY}
     * branch of {@code ACTION_CANCEL} deletes the partial files and touches nothing else.
     */
    private static void staleCancelFailedNoStatusRewrite() {
        RAN.add("STALE_CANCEL_FAILED_NO_STATUS_REWRITE");
        assertTrue(DownloadCancelPolicy.SKIP != DownloadCancelPolicy.CLEAN_PARTIAL_ONLY
                        && DownloadCancelPolicy.SKIP != DownloadCancelPolicy.NOTIFY_CANCELLED
                        && DownloadCancelPolicy.CLEAN_PARTIAL_ONLY != DownloadCancelPolicy.NOTIFY_CANCELLED,
                "the three decisions must stay mutually distinct");
        String source = readServiceSource();
        String branch = cleanPartialOnlyBranch(source);
        assertTrue(branch != null,
                "STALE_CANCEL_FAILED_NO_STATUS_REWRITE: " + SERVICE_SOURCE + " 里找不到 CLEAN_PARTIAL_ONLY 分支");
        assertTrue(branch.contains("deletePartialFiles(id)"),
                "CLEAN_PARTIAL_ONLY 分支必须清理 partial 文件");
        assertTrue(!branch.contains("updateAdaptive"),
                "CLEAN_PARTIAL_ONLY 分支不许改写 status: " + branch);
        assertTrue(!branch.contains("notifyTask"),
                "CLEAN_PARTIAL_ONLY 分支不许发通知: " + branch);
        System.out.println("STALE_CANCEL_FAILED_NO_STATUS_REWRITE: CLEAN_PARTIAL_ONLY 分支只 deletePartialFiles"
                + "（无 updateAdaptive / 无 notifyTask）");
    }

    /** A vanished record must not silently swallow the cancel; cleanup still runs. */
    private static void unknownStatusKeepsCancelBehaviour() {
        RAN.add("UNKNOWN_STATUS_KEEPS_CANCEL_PATH");
        assertEquals(DownloadCancelPolicy.NOTIFY_CANCELLED, DownloadCancelPolicy.decide(null),
                "missing record keeps the historical cancel path");
        assertEquals(DownloadCancelPolicy.NOTIFY_CANCELLED, DownloadCancelPolicy.decide(""),
                "empty status keeps the historical cancel path");
        assertEquals(DownloadCancelPolicy.NOTIFY_CANCELLED, DownloadCancelPolicy.decide("probe"),
                "unknown status keeps the historical cancel path");
        System.out.println("UNKNOWN_STATUS_KEEPS_CANCEL_PATH: only completed and failed are special-cased");
    }

    private static String readServiceSource() {
        try {
            return Files.readString(Path.of(SERVICE_SOURCE), StandardCharsets.UTF_8);
        } catch (IOException error) {
            throw new AssertionError("读不到 " + SERVICE_SOURCE + "（cwd 必须是仓库根）: " + error);
        }
    }

    /** First {@code CLEAN_PARTIAL_ONLY} branch of {@code ACTION_CANCEL}, delimited by brace pairing. */
    private static String cleanPartialOnlyBranch(String source) {
        String[] lines = source.split("\n", -1);
        for (int i = 0; i < lines.length; i++) {
            if (!lines[i].contains("CLEAN_PARTIAL_ONLY") || !lines[i].contains("DownloadCancelPolicy")) continue;
            StringBuilder branch = new StringBuilder();
            int depth = 0;
            for (int j = i; j < lines.length && j < i + 30; j++) {
                branch.append(lines[j]).append('\n');
                depth += count(lines[j], '{') - count(lines[j], '}');
                if (depth <= 0 && j > i) break;
            }
            return branch.toString();
        }
        return null;
    }

    private static int count(String text, char needle) {
        int total = 0;
        for (int i = 0; i < text.length(); i++) if (text.charAt(i) == needle) total++;
        return total;
    }

    private static void assertTrue(boolean value, String message) {
        if (!value) throw new AssertionError(message);
    }

    private static void assertEquals(int expected, int actual, String message) {
        if (expected != actual) throw new AssertionError(message + ": expected " + expected + ", got " + actual);
    }
}
