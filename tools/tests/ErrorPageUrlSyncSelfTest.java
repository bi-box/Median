// SPDX-License-Identifier: GPL-3.0-only
// Copyright (C) 2026 Median Browser contributors

package com.xinyv.median;

import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Guards the error-page address bar policy (r7 / A-05b): while a WebView displays the local error
 * document the omnibox must show the URL that failed, including after the user left the page and
 * came back to it through the WebView's own history.
 */
public final class ErrorPageUrlSyncSelfTest {
    private static final String FAILED = "https://example.invalid/x7";
    private static final String OTHER_FAILED = "https://example.invalid/older";
    private static final String REAL = "https://example.org/";

    private static int checks;

    public static void main(String[] args) {
        // ERROR_PAGE_SHOWS_FAILED_URL: the failure recorded for the slot that is on screen wins over
        // the URL that came before it and over an older failure of the same WebView.
        Map<Integer, String> slots = ErrorPageUrlSync.withFailure(null, 2, FAILED);
        expect("ERROR_PAGE_SHOWS_FAILED_URL", FAILED,
                ErrorPageUrlSync.addressBarUrl(true, slots, 2, OTHER_FAILED));
        // A slot without its own record falls back to the WebView's latest failure.
        expect("error-page-falls-back-to-last-failure", OTHER_FAILED,
                ErrorPageUrlSync.addressBarUrl(true, slots, 3, OTHER_FAILED));

        // BACK_FROM_ERROR_PAGE_KEEPS_FAILED_URL: the error page's own 返回 button clears "the page is
        // on screen" only. A null fallback here proves the URL comes from the surviving slot record
        // and not from lastFailedUrl, which is what the A-05b code deleted.
        Map<Integer, String> afterBackButton = ErrorPageUrlSync.afterLeavingErrorPage(slots);
        expect("BACK_FROM_ERROR_PAGE_KEEPS_FAILED_URL", FAILED,
                ErrorPageUrlSync.addressBarUrl(true, afterBackButton, 2, null));
        // The user then browses on (slot 3 commits a real page, slot 4 fails later) and comes back to
        // the error page at slot 2: it must still show THIS slot's failed URL, not the newer failure
        // and not the page they came from. A "latest failure wins" implementation gets this wrong.
        Map<Integer, String> browsedOn = ErrorPageUrlSync.afterRealDocument(afterBackButton, 3);
        browsedOn = ErrorPageUrlSync.withFailure(browsedOn, 4, OTHER_FAILED);
        expect("back-then-forward-keeps-failed-url", FAILED,
                ErrorPageUrlSync.addressBarUrl(true, browsedOn, 2, OTHER_FAILED));
        // ... and the record belongs to the slot, not to "the last thing the user did".
        expect("back-from-error-page-ignores-previous-page", FAILED,
                ErrorPageUrlSync.addressBarUrl(true, browsedOn, 2, REAL));

        // A real document committed into the error page's own slot retires the record.
        Map<Integer, String> retired = ErrorPageUrlSync.afterRealDocument(slots, 2);
        expect("real-document-retires-slot-record", "",
                ErrorPageUrlSync.addressBarUrl(true, retired, 2, null));

        // Leaving the error page clears nothing ...
        Map<Integer, String> kept = ErrorPageUrlSync.afterLeavingErrorPage(ErrorPageUrlSync.withFailure(null, 0, FAILED));
        expect("leave-keeps-record", FAILED, ErrorPageUrlSync.addressBarUrl(true, kept, 0, null));

        // ... but the address bar is no longer driven by the error page once it is off screen.
        expect("not-on-error-page-no-failed-url", "",
                ErrorPageUrlSync.addressBarUrl(false, kept, 0, FAILED));

        // Records of different WebViews are independent: each slot keeps its own failed URL.
        Map<Integer, String> twoTabs = ErrorPageUrlSync.withFailure(
                ErrorPageUrlSync.withFailure(null, 1, FAILED), 4, OTHER_FAILED);
        expect("per-slot-records-independent", FAILED, ErrorPageUrlSync.addressBarUrl(true, twoTabs, 1, OTHER_FAILED));
        expect("per-slot-records-independent-second", OTHER_FAILED,
                ErrorPageUrlSync.addressBarUrl(true, twoTabs, 4, FAILED));

        // An empty failure never overwrites a slot, and a missing record set is safe.
        expect("empty-failure-keeps-records", FAILED,
                ErrorPageUrlSync.addressBarUrl(true, ErrorPageUrlSync.withFailure(twoTabs, 1, ""), 1, null));
        expect("null-records-safe", "", ErrorPageUrlSync.addressBarUrl(true, null, 0, null));

        // A fresh map keeps the caller's records intact (no shared mutation), so a record can be
        // published to a ConcurrentHashMap without a second writer seeing a half-updated map.
        Map<Integer, String> original = new HashMap<Integer, String>();
        original.put(Integer.valueOf(0), FAILED);
        ErrorPageUrlSync.withFailure(original, 1, REAL);
        expect("with-failure-keeps-existing-record", FAILED,
                ErrorPageUrlSync.addressBarUrl(true, original, 0, null));
        expect("with-failure-does-not-mutate-input", "",
                ErrorPageUrlSync.addressBarUrl(true, original, 1, null));

        // BACK_FROM_ERROR_PAGE_NAVIGATES_TO_PREVIOUS_DOCUMENT: the error document is a history
        // entry of its own, stacked on the navigation that failed, so 「返回上一页」 must step over that
        // failed entry instead of replaying the request (which repaints the same error page).
        List<String> history = Arrays.asList(
                "data:text/html;charset=utf-8;base64,",   // 0: local home document
                REAL,                                       // 1: the page the user came from
                FAILED,                                     // 2: the navigation that failed
                "data:text/html;charset=utf-8;base64,");    // 3: the error document on screen
        expectSteps("BACK_FROM_ERROR_PAGE_NAVIGATES_TO_PREVIOUS_DOCUMENT", 2,
                ErrorPageUrlSync.backStepsToPreviousDocument(history, 3, slots));
        // A retry stacks another failed-URL/error-document pair; every pair is stepped over.
        List<String> afterRetry = Arrays.asList(
                "data:text/html;charset=utf-8;base64,", REAL, FAILED,
                "data:text/html;charset=utf-8;base64,", FAILED,
                "data:text/html;charset=utf-8;base64,");
        Map<Integer, String> retried = ErrorPageUrlSync.withFailure(slots, 4, FAILED);
        expectSteps("back-from-error-page-skips-every-retried-pair", 4,
                ErrorPageUrlSync.backStepsToPreviousDocument(afterRetry, 5, retried));
        // The page the user came from is the destination even when it is the local home document:
        // home is not an error document, so it stays a valid "previous page".
        expectSteps("back-from-error-page-reaches-home-document", 2,
                ErrorPageUrlSync.backStepsToPreviousDocument(
                        Arrays.asList("data:text/html;charset=utf-8;base64,", FAILED,
                                "data:text/html;charset=utf-8;base64,"),
                        2, ErrorPageUrlSync.withFailure(null, 1, FAILED)));
        // Nothing but failed entries behind the error page: the caller falls back to the home page.
        expectSteps("back-from-error-page-without-previous-document", 0,
                ErrorPageUrlSync.backStepsToPreviousDocument(
                        Arrays.asList(FAILED, "data:text/html;charset=utf-8;base64,"), 1,
                        ErrorPageUrlSync.withFailure(null, 0, FAILED)));
        // A real document that merely looks like a data: entry (no failure below it) is a destination.
        expectSteps("back-from-error-page-keeps-plain-local-document", 1,
                ErrorPageUrlSync.backStepsToPreviousDocument(
                        Arrays.asList("data:text/html;charset=utf-8;base64,", "data:text/html;charset=utf-8;base64,"),
                        1, null));
        // An uncommitted failure leaves the recorded slot index pointing at the *previous* document
        // (historyIndex() has not advanced yet). The walk must not trust that index: the previous
        // document is the destination, not something to skip.
        expectSteps("back-from-error-page-when-failure-did-not-commit", 1,
                ErrorPageUrlSync.backStepsToPreviousDocument(
                        Arrays.asList("data:text/html;charset=utf-8;base64,", REAL,
                                "data:text/html;charset=utf-8;base64,"),
                        2, ErrorPageUrlSync.withFailure(null, 1, FAILED)));
        expectSteps("back-steps-need-history", 0, ErrorPageUrlSync.backStepsToPreviousDocument(null, 3, slots));

        System.out.println("ErrorPageUrlSyncSelfTest passed (" + checks + " assertions)");
    }

    private static void expectSteps(String name, int want, int got) {
        checks++;
        if (want != got) {
            throw new AssertionError(name + ": expected <" + want + "> but was <" + got + ">");
        }
        System.out.println("  ok " + name);
    }

    private static void expect(String name, String want, String got) {
        checks++;
        if (!want.equals(got)) {
            throw new AssertionError(name + ": expected <" + want + "> but was <" + got + ">");
        }
        System.out.println("  ok " + name);
    }
}
