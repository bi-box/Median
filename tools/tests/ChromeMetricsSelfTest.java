// SPDX-License-Identifier: GPL-3.0-only
// Copyright (C) 2026 Median Browser contributors

package com.xinyv.median;

/**
 * Named scenarios for {@link Theme#chromeBarHeightDp(int, int)} (A-10 compact chrome).
 *
 * <p>Why this exists: the r7 gate assertion was a {@code grep} for the constant name, the string
 * {@code screenHeightDp} and a call-site count >= 3, so inverting the predicate
 * ({@code screenHeightDp < COMPACT_SCREEN_HEIGHT_DP} to {@code >}) — which makes landscape render
 * the tall bar and portrait the short one — still passed. The numbers below pin the predicate
 * itself: 52dp for a short window, 64dp everywhere else.
 *
 * <p>{@code Theme} is plain {@code int}s (no Context, no Resources), so this runs with plain
 * {@code javac}/{@code java}: {@code javac -d /tmp/out Theme.java ChromeMetricsSelfTest.java}.
 */
public final class ChromeMetricsSelfTest {
    /** Scenario name (also asserted by gate-r7.sh S8 so a deleted scenario cannot pass silently). */
    static final String COMPACT_SCREEN_USES_52DP = "COMPACT_SCREEN_USES_52DP";
    /** Scenario name (see {@link #COMPACT_SCREEN_USES_52DP}). */
    static final String REGULAR_SCREEN_USES_64DP = "REGULAR_SCREEN_USES_64DP";

    private static final int BASE_DP = 64;

    public static void main(String[] args) {
        compactScreenUses52dp();
        regularScreenUses64dp();
        System.out.println("ChromeMetricsSelfTest passed (2 scenarios)");
    }

    /** A short window (landscape phone / split-screen pane) gets the compact bar. */
    private static void compactScreenUses52dp() {
        assertHeight(52, 362, "a 362dp-tall window is a landscape phone");
        assertHeight(52, 599, "just under COMPACT_SCREEN_HEIGHT_DP(600) is still compact");
        assertHeight(52, 1, "a 1dp window is degenerate but still short");
        System.out.println(COMPACT_SCREEN_USES_52DP
                + ": chromeBarHeightDp(362,64)=52 (599,64)=52 (1,64)=52");
    }

    /**
     * Everything else keeps {@code baseDp}: the exact threshold, portrait windows, and the two
     * "not measured yet" values ({@code 0} before the window is measured, negative on garbage input).
     * {@code 0}/{@code -1} matter because the stale r7 predicate fallback was what hid the inversion.
     */
    private static void regularScreenUses64dp() {
        assertHeight(64, 600, "COMPACT_SCREEN_HEIGHT_DP itself is regular");
        assertHeight(64, 800, "portrait phone is regular");
        assertHeight(64, 0, "0 = window not measured yet must fall back to baseDp");
        assertHeight(64, -1, "negative height must fall back to baseDp");
        System.out.println(REGULAR_SCREEN_USES_64DP
                + ": chromeBarHeightDp(600,64)=64 (800,64)=64 (0,64)=64 (-1,64)=64");
    }

    private static void assertHeight(int expected, int screenHeightDp, String message) {
        int actual = Theme.chromeBarHeightDp(screenHeightDp, BASE_DP);
        if (actual != expected) {
            throw new AssertionError(message + ": chromeBarHeightDp(" + screenHeightDp + "," + BASE_DP
                    + ") expected " + expected + ", got " + actual);
        }
    }
}
