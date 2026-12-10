// SPDX-License-Identifier: GPL-3.0-only
// Copyright (C) 2026 Median Browser contributors

package com.xinyv.median;

import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Which URL the omnibox owes the user while a WebView sits on the local error page (r7 / A-05b).
 *
 * <p>{@code showErrorPage} renders the failure with {@code loadDataWithBaseURL("median.invalid/error")},
 * so the history entry keeps the slot of the failed navigation while its URL becomes the internal
 * error document: the failed URL cannot be read back from the WebView. It has to be remembered
 * beside the slot, otherwise the address bar falls back to "whatever URL came before", which is
 * exactly the A-05b report (error page reached by back/forward shows the previous page's address).
 *
 * <p>Two records, deliberately separate:
 * <ul>
 *   <li>"the error page is on screen right now" — cleared the moment the user leaves it, because the
 *       retry channel must not stay armed for a page that is no longer displayed;</li>
 *   <li>"this history slot failed to load {@code X}" — cleared only when that slot is committed with
 *       a real document, because back/forward can return to the error page at any later time.</li>
 * </ul>
 *
 * <p>Pure functions (no Android types) so the self test can drive every state transition without a
 * runtime.
 */
public final class ErrorPageUrlSync {
    private ErrorPageUrlSync() {}

    /**
     * Records the failed URL under the history slot the error document is rendered into.
     *
     * @param failedByIndex slot → failed URL records of one WebView, may be null
     * @param historyIndex  the WebView's current history slot at the moment of the failure
     * @param failedUrl     the URL that failed to load; null/empty keeps the records unchanged
     * @return the records to store back
     */
    public static Map<Integer, String> withFailure(Map<Integer, String> failedByIndex, int historyIndex,
                                                  String failedUrl) {
        if (failedUrl == null || failedUrl.length() == 0) return failedByIndex;
        Map<Integer, String> next = new HashMap<Integer, String>(
                failedByIndex == null ? Collections.<Integer, String>emptyMap() : failedByIndex);
        next.put(Integer.valueOf(historyIndex), failedUrl);
        return next;
    }

    /**
     * Leaving the error page changes no failure record: back, forward, home and retry all keep the
     * slot annotation, because the error document stays in the WebView's history.
     *
     * <p>Stated as an explicit transition (rather than "just don't touch it") so the rule that the
     * bug violated can be asserted in the self test.
     */
    public static Map<Integer, String> afterLeavingErrorPage(Map<Integer, String> failedByIndex) {
        return failedByIndex;
    }

    /**
     * A real document committed into a slot retires that slot's failure record: the slot no longer
     * holds the error page, so there is no failed URL to show when it is reached again.
     *
     * @param historyIndex the slot that just committed a non-error document
     */
    public static Map<Integer, String> afterRealDocument(Map<Integer, String> failedByIndex, int historyIndex) {
        if (failedByIndex == null || !failedByIndex.containsKey(Integer.valueOf(historyIndex))) {
            return failedByIndex;
        }
        Map<Integer, String> next = new HashMap<Integer, String>(failedByIndex);
        next.remove(Integer.valueOf(historyIndex));
        return next;
    }

    /**
     * How many history entries the error page's own 「返回上一页」 button has to step back.
     *
     * <p>{@code showErrorPage} renders the failure into a local error document. Depending on whether
     * the failed navigation committed a history entry of its own, the history around it looks like
     * {@code [real, failed, error-document]} or {@code [real, error-document]}, and a retry stacks
     * another pair. One plain step therefore lands on the failed URL, replays the request, fails
     * again and paints the same error page: the button looks dead.
     *
     * <p>The walk is URL-based on purpose: the slot index recorded at failure time is not reliable
     * (an uncommitted failure leaves {@code historyIndex()} pointing at the previous document), so
     * every entry whose URL is a recorded failure is skipped, together with the local {@code data:}
     * documents above it. The local home document is a {@code data:} entry too, but it is the
     * oldest entry, so it stays a valid destination (see the self-test scenarios).
     *
     * @param historyUrls   history URLs of one WebView, oldest first
     * @param currentIndex  the history slot that shows the error page
     * @param failedByIndex slot → failed URL records of that WebView, may be null
     * @return entries to go back (at least 1), or 0 when no earlier real document exists
     */
    public static int backStepsToPreviousDocument(List<String> historyUrls, int currentIndex,
                                                 Map<Integer, String> failedByIndex) {
        if (historyUrls == null || currentIndex <= 0) return 0;
        for (int i = currentIndex - 1; i >= 0; i--) {
            String url = i < historyUrls.size() ? historyUrls.get(i) : null;
            if (url == null) continue;
            if (isRecordedFailure(failedByIndex, url)) continue;
            if (url.startsWith("data:") && i > 0) continue;
            return currentIndex - i;
        }
        return 0;
    }

    private static boolean isRecordedFailure(Map<Integer, String> failedByIndex, String url) {
        return failedByIndex != null && failedByIndex.containsValue(url);
    }

    /**
     * The URL the address bar shows for one WebView.
     *
     * <p>The slot's own record wins over the WebView's last failure: with two tabs (or with a
     * failure followed by a newer one) the slot is the only record that names <em>this</em> error
     * page's URL.
     *
     * @param onErrorPage   the WebView is currently displaying the local error page
     * @param failedByIndex slot → failed URL records of that WebView, may be null
     * @param historyIndex  the WebView's current history slot
     * @param lastFailedUrl the WebView's most recent failed URL, used when the slot has no record
     * @return the URL to display; empty when the error page is not on screen
     */
    public static String addressBarUrl(boolean onErrorPage, Map<Integer, String> failedByIndex, int historyIndex,
                                       String lastFailedUrl) {
        if (!onErrorPage) return "";
        String slot = failedByIndex == null ? null : failedByIndex.get(Integer.valueOf(historyIndex));
        if (slot != null && slot.length() > 0) return slot;
        return lastFailedUrl == null ? "" : lastFailedUrl;
    }
}
