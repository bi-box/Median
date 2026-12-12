// SPDX-License-Identifier: GPL-3.0-only
// Copyright (C) 2026 Median Browser contributors

package com.xinyv.median;

import java.util.Locale;

/**
 * Matching rules for the in-settings search row.
 *
 * <p>The candidate text is split into words, and the query is split into words too: every query
 * word has to hit some candidate word. Comparing the whole query against single words (the old
 * behaviour) made multi-word queries impossible to satisfy — {@code "font size"} could never match
 * a candidate that holds {@code font} and {@code size} as separate words, which is exactly how the
 * English aliases are written.
 *
 * <p>No Android types on purpose: the gate compiles this with plain {@code javac}.
 */
final class SettingsSearchPolicy {
    private SettingsSearchPolicy() {}

    /**
     * @param aliases whitespace-separated pinyin/English words plus any CJK alias words; both are
     *                match-only text and never shown in the UI
     * @param label   the entry name as displayed (last resort so "下载" also finds downloads)
     * @param query   raw user input, already trimmed by the caller is fine but not required
     * @return true when every whitespace-separated query word is a substring of some candidate
     *         word; an empty query never matches
     */
    static boolean matches(String aliases, String label, String query) {
        if (query == null) return false;
        String normalized = query.trim().toLowerCase(Locale.US);
        if (normalized.length() == 0) return false;
        String candidates = ((aliases == null ? "" : aliases) + " " + (label == null ? "" : label))
                .toLowerCase(Locale.US);
        String[] words = candidates.split("\\s+");
        for (String token : normalized.split("\\s+")) {
            if (token.length() == 0) continue;
            boolean hit = false;
            for (String word : words) {
                if (word.length() > 0 && word.contains(token)) { hit = true; break; }
            }
            if (!hit) return false;
        }
        return true;
    }

    /**
     * Result cap for one search. It is the map size, i.e. every matching entry is reachable — the
     * historical fixed cap of 6 against a 5-row table could never be hit, so it only encoded a
     * future truncation nobody asked for.
     */
    static int limit(int mapSize) {
        return Math.max(0, mapSize);
    }
}
