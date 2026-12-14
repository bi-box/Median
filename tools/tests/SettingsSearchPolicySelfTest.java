// SPDX-License-Identifier: GPL-3.0-only
// Copyright (C) 2026 Median Browser contributors

package com.xinyv.median;

/**
 * Named scenarios for {@link SettingsSearchPolicy}: multi-word queries are an AND over the
 * candidate words (the old whole-query {@code contains} made them impossible), and the result cap
 * follows the table size instead of a fixed constant that the 5-row table could never reach.
 *
 * <p>Runs with plain {@code javac}/{@code java}; no Android types involved.
 */
public final class SettingsSearchPolicySelfTest {
    /**
     * What the caller composes for the "display" entry: the map alias ("ziti font"), the locale
     * alias resource ("font size" in values-en, "字体 字号" in values) and the displayed label.
     * Both locale variants are exercised because the device can be in either language.
     */
    private static final String DISPLAY_ALIASES_EN = "ziti font font size";
    private static final String DISPLAY_ALIASES_ZH = "ziti font 字体 字号";
    private static final String DISPLAY_LABEL_EN = "Display";
    private static final String DISPLAY_LABEL_ZH = "显示方式";

    public static void main(String[] args) {
        multiwordQueryAndSemantics();
        searchResultsLimitNotDead();
        System.out.println("SettingsSearchPolicySelfTest passed");
    }

    /** MULTIWORD_QUERY_AND_SEMANTICS: every query word must hit a candidate word. */
    private static void multiwordQueryAndSemantics() {
        assertTrue(SettingsSearchPolicy.matches(DISPLAY_ALIASES_EN, DISPLAY_LABEL_EN, "font size"),
                "\"font size\" must match the two-word English alias");
        assertTrue(SettingsSearchPolicy.matches(DISPLAY_ALIASES_ZH, DISPLAY_LABEL_ZH, "字体 字号"),
                "two-word CJK alias must match");
        assertTrue(SettingsSearchPolicy.matches(DISPLAY_ALIASES_ZH, DISPLAY_LABEL_ZH, "字号"),
                "single CJK word must still match");
        assertTrue(!SettingsSearchPolicy.matches(DISPLAY_ALIASES_EN, DISPLAY_LABEL_EN, "ziti proxy"),
                "a query word with no candidate must fail the whole query");
        assertTrue(!SettingsSearchPolicy.matches(DISPLAY_ALIASES_EN, DISPLAY_LABEL_EN, ""),
                "empty query must not match");
        assertTrue(!SettingsSearchPolicy.matches(DISPLAY_ALIASES_EN, DISPLAY_LABEL_EN, "   "),
                "whitespace-only query must not match");
        assertTrue(!SettingsSearchPolicy.matches(DISPLAY_ALIASES_EN, DISPLAY_LABEL_EN, null),
                "null query must not match");
        assertTrue(SettingsSearchPolicy.matches(DISPLAY_ALIASES_EN, DISPLAY_LABEL_EN, "FONT SIZE"),
                "matching is case-insensitive");
        assertTrue(SettingsSearchPolicy.matches("ziti font", "Display", "font"),
                "single-word query keeps the old behaviour");
        System.out.println("MULTIWORD_QUERY_AND_SEMANTICS: AND over query words, empty/null rejected,"
                + " case-insensitive");
    }

    /** SEARCH_RESULTS_LIMIT_NOT_DEAD: the cap is reachable, i.e. it is the table size. */
    private static void searchResultsLimitNotDead() {
        for (int size : new int[] { 0, 5, 9 }) {
            assertEquals(size, SettingsSearchPolicy.limit(size), "limit must be the map size: " + size);
        }
        System.out.println("SEARCH_RESULTS_LIMIT_NOT_DEAD: limit(0)=0 limit(5)=5 limit(9)=9");
    }

    private static void assertTrue(boolean value, String message) {
        if (!value) throw new AssertionError(message);
    }

    private static void assertEquals(int expected, int actual, String message) {
        if (expected != actual) throw new AssertionError(message + ": expected " + expected + ", got " + actual);
    }
}
