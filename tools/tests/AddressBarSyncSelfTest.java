// SPDX-License-Identifier: GPL-3.0-only
// Copyright (C) 2026 Median Browser contributors

package com.xinyv.median;

/**
 * Guards the omnibox sync policy (r2 / finding A-05): a focused but unedited address bar must keep
 * following navigation, while an address bar the user is typing into must not be overwritten.
 *
 * <p>Also guards the r6 second branch: a navigation started from the chrome ends the edit mode
 * (dirty cleared, suggestion strip closed), while a page-driven redirect must leave both alone.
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

        // ---- A-05 第二退化分支：程序化导航是编辑态的终点 ----

        // PROGRAMMATIC_NAVIGATION_RESETS_DIRTY：用户在输入（dirty），chrome 上发起一次导航
        // （后退/前进/切标签/恢复会话/点书签/loadInput）→ dirty 归零，随后的写入必须能落地。
        dirty = AddressBarSync.dirtyAfterNavigation(true, true);
        expect("PROGRAMMATIC_NAVIGATION_RESETS_DIRTY: dirty cleared", false, dirty);
        expect("PROGRAMMATIC_NAVIGATION_RESETS_DIRTY: focused field follows new URL",
                true, AddressBarSync.shouldSync(true, dirty));
        // 已经干净的字段再导航一次也没有副作用。
        expect("PROGRAMMATIC_NAVIGATION_RESETS_DIRTY: idempotent on a clean field",
                false, AddressBarSync.dirtyAfterNavigation(false, true));
        // 无焦点时的脏标记同样被清掉，避免下次获焦带着陈旧状态。
        expect("PROGRAMMATIC_NAVIGATION_RESETS_DIRTY: stale dirty cleared without focus",
                true, AddressBarSync.shouldSync(false, AddressBarSync.dirtyAfterNavigation(true, true)));

        // EDIT_MODE_KEEPS_TEXT：页面自己重定向（不是 chrome 发起的导航）不得抢走正在输入的文本。
        dirty = AddressBarSync.dirtyAfterNavigation(true, false);
        expect("EDIT_MODE_KEEPS_TEXT: dirty survives a page-driven redirect", true, dirty);
        expect("EDIT_MODE_KEEPS_TEXT: typed text is not overwritten",
                false, AddressBarSync.shouldSync(true, dirty));
        expect("EDIT_MODE_KEEPS_TEXT: clean field still follows the redirect",
                true, AddressBarSync.shouldSync(true, AddressBarSync.dirtyAfterNavigation(false, false)));

        // SUGGESTION_STRIP_CLOSES_ON_NAVIGATION：建议条 = 用户此刻的输入，导航结束编辑态即收起。
        expect("SUGGESTION_STRIP_CLOSES_ON_NAVIGATION: visible while editing",
                true, AddressBarSync.showsSuggestions(true, true));
        expect("SUGGESTION_STRIP_CLOSES_ON_NAVIGATION: hidden after the reset",
                false, AddressBarSync.showsSuggestions(true, AddressBarSync.dirtyAfterNavigation(true, true)));
        expect("SUGGESTION_STRIP_CLOSES_ON_NAVIGATION: blurred field never shows it",
                false, AddressBarSync.showsSuggestions(false, true));

        System.out.println("AddressBarSyncSelfTest passed (" + checks + " assertions)");
    }

    private static void expect(String name, boolean expected, boolean actual) {
        if (expected != actual) {
            throw new AssertionError(name + ": expected " + expected + " but was " + actual);
        }
        checks++;
    }
}
