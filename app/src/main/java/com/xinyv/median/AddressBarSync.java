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

    /**
     * A-05 second branch: editing is a mode with an exit. A navigation started from the chrome
     * (back, forward, tab switch, session restore, bookmark open, loadInput) retires whatever the
     * user had typed, so the dirty flag has to go back to false — otherwise one half-typed URL
     * keeps owning the omnibox for the rest of the session (r4: strip open on "exa", bottom-bar
     * back navigates, address bar stays on "exa").
     *
     * <p>A redirect the page starts itself must pass {@code false}: the user may still be typing,
     * and stealing that text is the bug {@link #shouldSync} exists to prevent. The caller states
     * the origin instead of the policy guessing from "a write happened".
     *
     * @return the dirty value after the event
     */
    public static boolean dirtyAfterNavigation(boolean userEdited, boolean programmaticNavigation) {
        return !programmaticNavigation && userEdited;
    }

    /**
     * The suggestion strip is a view of "what the user is typing right now" (A-12), so it only
     * lives while the omnibox is both focused and edited. Once navigation retires the edit state
     * the strip has to close with it; leaving rows tappable over an already-loaded page is how the
     * stale-candidate bug reads on screen.
     */
    public static boolean showsSuggestions(boolean hasFocus, boolean userEdited) {
        return hasFocus && userEdited;
    }
}
