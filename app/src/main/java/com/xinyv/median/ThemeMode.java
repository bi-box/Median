// SPDX-License-Identifier: GPL-3.0-only
// Copyright (C) 2026 Median Browser contributors

package com.xinyv.median;

/**
 * Tri-state theme preference: follow the system, force light, force dark.
 *
 * <p>Plain arithmetic on strings so the policy can be asserted from a plain JVM self test
 * (see {@code tools/tests/ThemeModeSelfTest.java}); the Android plumbing (SharedPreferences and
 * {@code Configuration}) stays in the activities.
 */
public final class ThemeMode {
    public static final String SYSTEM = "system";
    public static final String LIGHT = "light";
    public static final String DARK = "dark";

    /** Storage keys: {@code theme_mode} is authoritative, {@code night_mode} is the legacy boolean. */
    public static final String PREF_KEY = "theme_mode";
    public static final String LEGACY_PREF_KEY = "night_mode";

    private ThemeMode() {}

    /** Unknown or absent values follow the system; only the two explicit values override it. */
    public static String normalize(String stored) {
        if (LIGHT.equals(stored)) return LIGHT;
        if (DARK.equals(stored)) return DARK;
        return SYSTEM;
    }

    public static boolean isDark(String mode, boolean systemDark) {
        String normal = normalize(mode);
        if (DARK.equals(normal)) return true;
        if (LIGHT.equals(normal)) return false;
        return systemDark;
    }

    /**
     * Maps the stored state onto the tri-state value. A user who had turned the old dark toggle on
     * keeps dark; everybody else starts following the system, which is the r2 default.
     */
    public static String migrate(boolean hasMode, String storedMode, boolean hasLegacy, boolean legacyNight) {
        if (hasMode) return normalize(storedMode);
        if (hasLegacy && legacyNight) return DARK;
        return SYSTEM;
    }

    /** Cycle order for the quick toggle: follow system → light → dark → follow system. */
    public static String next(String mode) {
        String normal = normalize(mode);
        if (SYSTEM.equals(normal)) return LIGHT;
        if (LIGHT.equals(normal)) return DARK;
        return SYSTEM;
    }

    public static String label(String mode) {
        String normal = normalize(mode);
        if (LIGHT.equals(normal)) return "浅色";
        if (DARK.equals(normal)) return "深色";
        return "跟随系统";
    }
}
