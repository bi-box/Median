// SPDX-License-Identifier: GPL-3.0-only
// Copyright (C) 2026 Median Browser contributors

package com.xinyv.median;

/**
 * Policy for the address bar's two competing writers (r2 / finding A-05).
 *
 * <p>Before r2 the omnibox simply refused every programmatic update while it had focus, so a page
 * loaded by another route (link click, tab switch, restored session) left the old URL on screen
 * for as long as the cursor stayed in the field. The distinction that actually matters is
 * "focused because the user tapped it" versus "focused and edited": only the second one owns the
 * text.
 *
 * <p>Pure functions so the self test can assert every state pair without an Android runtime.
 */
public final class AddressBarSync {
    private AddressBarSync() {}

    /** A programmatic write may land unless the user is actively editing. */
    public static boolean shouldSync(boolean hasFocus, boolean userEdited) {
        return !(hasFocus && userEdited);
    }

    /**
     * A text change counts as user editing unless it was our own programmatic write. Focus alone
     * is not editing: focusing pre-fills the full URL and that must stay syncable.
     */
    public static boolean marksUserEdit(boolean programmaticWrite) {
        return !programmaticWrite;
    }
}
