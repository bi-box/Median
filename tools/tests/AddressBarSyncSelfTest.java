// SPDX-License-Identifier: GPL-3.0-only
// Copyright (C) 2026 Median Browser contributors

package com.xinyv.median;

/**
 * Guards the omnibox sync policy (r2 / finding A-05): a focused but unedited address bar must keep
 * following navigation, while an address bar the user is typing into must not be overwritten.
 */
public final class AddressBarSyncSelfTest {
    private static int checks;

    public static void main(String[] args) {
        // Focused and edited: never overwrite what the user is typing.
        expect("typing-blocks-sync", false, AddressBarSync.shouldSync(true, true));
        // Focused but untouched: navigation still updates the field.
        expect("focused-unedited-syncs", true, AddressBarSync.shouldSync(true, false));
        // Unfocused always syncs, edited flag is stale by then but must not matter.
        expect("unfocused-edited-syncs", true, AddressBarSync.shouldSync(false, true));
        expect("unfocused-unedited-syncs", true, AddressBarSync.shouldSync(false, false));

        // Programmatic writes must not mark the field dirty, user keystrokes must.
        expect("programmatic-write-not-a-user-edit", false, AddressBarSync.marksUserEdit(true));
        expect("keystroke-is-a-user-edit", true, AddressBarSync.marksUserEdit(false));

        // The two together: a focus that only pre-fills the URL stays syncable afterwards.
        boolean dirty = AddressBarSync.marksUserEdit(true);
        expect("prefill-then-navigate-syncs", true, AddressBarSync.shouldSync(true, dirty));
        dirty = AddressBarSync.marksUserEdit(false);
        expect("typed-then-navigate-blocked", false, AddressBarSync.shouldSync(true, dirty));

        System.out.println("AddressBarSyncSelfTest passed (" + checks + " assertions)");
    }

    private static void expect(String name, boolean expected, boolean actual) {
        if (expected != actual) {
            throw new AssertionError(name + ": expected " + expected + " but was " + actual);
        }
        checks++;
    }
}
