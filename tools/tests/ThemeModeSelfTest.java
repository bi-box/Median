// SPDX-License-Identifier: GPL-3.0-only
// Copyright (C) 2026 Median Browser contributors

package com.xinyv.median;

/**
 * Guards the tri-state theme preference (r2 / finding E-10): the resolver must follow the system
 * by default, must honour an explicit light/dark override, and must keep a user who had the old
 * boolean dark toggle on from silently flipping back to light.
 */
public final class ThemeModeSelfTest {
    private static int checks;

    public static void main(String[] args) {
        // Default is follow-system, in both system appearances.
        expect("default/system-dark", true, ThemeMode.isDark(ThemeMode.SYSTEM, true));
        expect("default/system-light", false, ThemeMode.isDark(ThemeMode.SYSTEM, false));
        // Absent or garbage values must degrade to follow-system, never to an explicit override.
        expect("null-follows-system-dark", true, ThemeMode.isDark(null, true));
        expect("null-follows-system-light", false, ThemeMode.isDark(null, false));
        expect("garbage-follows-system-dark", true, ThemeMode.isDark("Dark ", true));
        expect("empty-follows-system-light", false, ThemeMode.isDark("", false));

        // Explicit overrides ignore the system appearance.
        expect("force-dark-on-light-system", true, ThemeMode.isDark(ThemeMode.DARK, false));
        expect("force-light-on-dark-system", false, ThemeMode.isDark(ThemeMode.LIGHT, true));

        // Migration from the legacy boolean.
        check("migrate legacy-dark", ThemeMode.DARK.equals(
                ThemeMode.migrate(false, null, true, true)));
        check("migrate legacy-light-follows-system", ThemeMode.SYSTEM.equals(
                ThemeMode.migrate(false, null, true, false)));
        check("migrate fresh-install-follows-system", ThemeMode.SYSTEM.equals(
                ThemeMode.migrate(false, null, false, false)));
        check("migrate keeps explicit mode", ThemeMode.LIGHT.equals(
                ThemeMode.migrate(true, ThemeMode.LIGHT, true, true)));
        check("migrate normalises garbage mode", ThemeMode.SYSTEM.equals(
                ThemeMode.migrate(true, "auto", false, false)));

        // Cycle order has to visit all three states exactly once and come back.
        String mode = ThemeMode.SYSTEM;
        mode = ThemeMode.next(mode);
        check("cycle-1-light", ThemeMode.LIGHT.equals(mode));
        mode = ThemeMode.next(mode);
        check("cycle-2-dark", ThemeMode.DARK.equals(mode));
        mode = ThemeMode.next(mode);
        check("cycle-3-system", ThemeMode.SYSTEM.equals(mode));
        check("cycle-normalises-unknown", ThemeMode.LIGHT.equals(ThemeMode.next("weird")));

        // Labels are user-visible; keep them distinct so a stale one cannot pass for another.
        check("label-system", "跟随系统".equals(ThemeMode.label(ThemeMode.SYSTEM)));
        check("label-light", "浅色".equals(ThemeMode.label(ThemeMode.LIGHT)));
        check("label-dark", "深色".equals(ThemeMode.label(ThemeMode.DARK)));
        check("label-unknown", "跟随系统".equals(ThemeMode.label(null)));

        System.out.println("ThemeModeSelfTest passed (" + checks + " assertions)");
    }

    private static void expect(String name, boolean expected, boolean actual) {
        if (expected != actual) {
            throw new AssertionError(name + ": expected " + expected + " but was " + actual);
        }
        checks++;
    }

    private static void check(String name, boolean condition) {
        if (!condition) throw new AssertionError(name);
        checks++;
    }
}
