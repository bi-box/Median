// SPDX-License-Identifier: GPL-3.0-only
// Copyright (C) 2026 Median Browser contributors

package com.xinyv.median;

/**
 * Single source of truth for the app's colour palette and chrome metrics.
 *
 * <p>Median deliberately ships without a design-system dependency, so every screen used to carry
 * its own copy of the palette: the browser chrome, the download centre and the private window had
 * three different accent colours and two different surface ramps. This class keeps one copy.
 *
 * <p>Values are plain {@code int}s (no Context, no Resources) so they can be referenced from
 * static initialisers and compared in tests. Anything that must react to the runtime theme is
 * exposed as a {@code (boolean dark)} accessor instead of a constant.
 */
final class Theme {

    // ---- Accent -------------------------------------------------------------------------
    /**
     * Filled/interactive accent: 3.59:1 on {@link #BACKGROUND_LIGHT}, which is enough for a filled
     * button or a progress bar but not for text. Use {@link #ACCENT_TEXT_LIGHT} for accent-coloured
     * labels.
     */
    static final int ACCENT_LIGHT = 0xFF3B82F6;
    static final int ACCENT_DARK = 0xFF60A5FA;
    /** Accent as small/bold text: 6.54:1 on light background, 5.85:1 on a selected tile. */
    static final int ACCENT_TEXT_LIGHT = 0xFF1D4ED8;
    /** 7.65:1 on {@link #BACKGROUND_DARK}. */
    static final int ACCENT_TEXT_DARK = 0xFF60A5FA;
    /** Translucent accent used for a "selected" row background. */
    static final int ACCENT_SELECTED_LIGHT = 0x1F3B82F6;
    static final int ACCENT_SELECTED_DARK = 0x3360A5FA;

    // ---- Surfaces (light) ---------------------------------------------------------------
    static final int BACKGROUND_LIGHT = 0xFFFCFCFD;
    static final int SURFACE_LIGHT = 0xFFF4F6F8;
    static final int CARD_LIGHT = 0xFFFFFFFF;
    static final int DIVIDER_LIGHT = 0xFFE5E8EC;
    /** Address pill: needs to separate itself from {@link #BACKGROUND_LIGHT} (1.06:1→1.13:1 + stroke). */
    static final int FIELD_LIGHT = 0xFFEDF0F4;

    // ---- Surfaces (dark) ----------------------------------------------------------------
    static final int WEB_DARK = 0xFF05070C;
    static final int BACKGROUND_DARK = 0xFF0A0D12;
    static final int SURFACE_DARK = 0xFF1E2636;
    static final int CARD_DARK = 0xFF161D2B;
    static final int SHEET_DARK = 0xFF0F131C;
    static final int DIVIDER_DARK = 0xFF2A3446;
    static final int FIELD_DARK = 0xFF232C3D;

    // ---- Text ---------------------------------------------------------------------------
    static final int TEXT_LIGHT = 0xFF0A0D12;
    static final int TEXT_DARK = 0xFFF0F1F3;
    /** 5.64:1 on {@link #BACKGROUND_LIGHT}, 5.05:1 on {@link #FIELD_LIGHT}. */
    static final int MUTED_LIGHT = 0xFF5F6673;
    static final int MUTED_DARK = 0xFF9CA3AF;
    /** Hint/placeholder: same value as muted, kept separate so it can be tuned independently. */
    static final int HINT_LIGHT = 0xFF5F6673;
    static final int HINT_DARK = 0xFF9CA3AF;

    // ---- Semantic status ----------------------------------------------------------------
    static final int SUCCESS_LIGHT = 0xFF15803D;
    static final int SUCCESS_DARK = 0xFF4ADE80;
    static final int DANGER_LIGHT = 0xFFBE302A;
    static final int DANGER_DARK = 0xFFF87171;
    static final int WARNING_LIGHT = 0xFFAE6500;
    static final int WARNING_DARK = 0xFFFBBF24;

    // ---- Scrims -------------------------------------------------------------------------
    static final int SCRIM_SHEET = 0x68000000;
    static final int SCRIM_PAGE = 0xCC000000;

    // ---- Chrome metrics (dp) ------------------------------------------------------------
    /**
     * Top/bottom browser bar height: a 48dp control plus 4dp of breathing room above and below.
     * 64dp left ~19dp of dead space over and under the 26dp-tall bottom glyphs, which read as a bar
     * that floats off the screen edge instead of sitting on it.
     */
    static final int CHROME_BAR_DP = 56;
    /**
     * A-10: bar height above and below a landscape phone / split-screen window. 52dp keeps a 44dp
     * content row (52 − 2×4dp padding), which is one step past the 44dp touch target the full bar
     * reserves; at {@link #CHROME_BAR_DP} the two bars would eat 128dp of a ~390dp-tall landscape
     * window (a third of the page), at this value 104dp.
     */
    static final int CHROME_BAR_COMPACT_DP = 52;
    /** Below this window height (dp) the app is on a landscape phone or a split-screen pane. */
    static final int COMPACT_SCREEN_HEIGHT_DP = 600;
    /** Minimum touch target for a chrome icon button; 48dp is the platform minimum. */
    static final int ICON_TARGET_DP = 48;
    /** Height of the address pill inside the top bar. */
    static final int ADDRESS_PILL_DP = 48;
    static final int PROGRESS_DP = 2;

    // ---- Sheet metrics (dp) -------------------------------------------------------------
    static final int SHEET_RADIUS_DP = 20;
    static final int SHEET_HANDLE_WIDTH_DP = 48;
    static final int SHEET_HANDLE_HEIGHT_DP = 32;
    static final int SHEET_HEADER_BUTTON_DP = 48;
    static final int SHEET_PADDING_H_DP = 10;
    static final int SHEET_PADDING_TOP_DP = 7;
    static final int SHEET_PADDING_BOTTOM_DP = 8;
    /** Row height for a single-line / two-line sheet row. */
    static final int SHEET_ROW_DP = 48;
    static final int SHEET_ROW_DETAIL_DP = 60;

    // ---- Text sizes (sp) ----------------------------------------------------------------
    static final float TEXT_TITLE_SP = 18f;
    static final float TEXT_SUBTITLE_SP = 12f;
    static final float TEXT_ROW_SP = 15.5f;
    static final float TEXT_ROW_DETAIL_SP = 12.5f;
    static final float TEXT_BODY_SP = 14f;
    static final float TEXT_ADDRESS_SP = 15.5f;

    /**
     * A-10: one chrome bar's height in dp. "Short window" means a landscape phone or a split-screen
     * pane ({@code screenHeightDp} under {@link #COMPACT_SCREEN_HEIGHT_DP}); every other case keeps
     * {@code baseDp}, so a portrait phone renders exactly as before. {@code screenHeightDp} is
     * {@code Configuration.screenHeightDp}, which is {@code 0} before the window is measured — that
     * case falls back to {@code baseDp} rather than shrinking on a half-built configuration.
     */
    static int chromeBarHeightDp(int screenHeightDp, int baseDp) {
        return screenHeightDp > 0 && screenHeightDp < COMPACT_SCREEN_HEIGHT_DP ? CHROME_BAR_COMPACT_DP : baseDp;
    }

    // ---- Accessors ----------------------------------------------------------------------
    static int background(boolean dark) { return dark ? BACKGROUND_DARK : BACKGROUND_LIGHT; }

    static int surface(boolean dark) { return dark ? SURFACE_DARK : SURFACE_LIGHT; }

    static int card(boolean dark) { return dark ? CARD_DARK : CARD_LIGHT; }

    static int sheet(boolean dark) { return dark ? SHEET_DARK : CARD_LIGHT; }

    static int divider(boolean dark) { return dark ? DIVIDER_DARK : DIVIDER_LIGHT; }

    static int field(boolean dark) { return dark ? FIELD_DARK : FIELD_LIGHT; }

    static int text(boolean dark) { return dark ? TEXT_DARK : TEXT_LIGHT; }

    static int muted(boolean dark) { return dark ? MUTED_DARK : MUTED_LIGHT; }

    /** Placeholder text; kept separate from {@link #muted(boolean)} so it can be tuned per surface. */
    static int hint(boolean dark) { return dark ? HINT_DARK : HINT_LIGHT; }

    static int accent(boolean dark) { return dark ? ACCENT_DARK : ACCENT_LIGHT; }

    /** Accent for text: darker than {@link #accent(boolean)} in the light theme so it clears AA. */
    static int accentText(boolean dark) { return dark ? ACCENT_TEXT_DARK : ACCENT_TEXT_LIGHT; }

    static int accentSelected(boolean dark) { return dark ? ACCENT_SELECTED_DARK : ACCENT_SELECTED_LIGHT; }

    static int success(boolean dark) { return dark ? SUCCESS_DARK : SUCCESS_LIGHT; }

    static int danger(boolean dark) { return dark ? DANGER_DARK : DANGER_LIGHT; }

    static int warning(boolean dark) { return dark ? WARNING_DARK : WARNING_LIGHT; }

    /** True when the given colour is light enough to need dark text on top of it. */
    static boolean isLight(int color) {
        double luminance = luminance(color);
        return luminance > 0.5d;
    }

    /**
     * WCAG relative luminance (sRGB). Exposed because the palette decisions above are checked in
     * {@code tools/tests/ThemeContrastSelfTest.java} rather than by eye.
     */
    static double luminance(int color) {
        // Bit shifts instead of android.graphics.Color so plain JVM self-tests can call this.
        double r = linear(((color >> 16) & 0xFF) / 255d);
        double g = linear(((color >> 8) & 0xFF) / 255d);
        double b = linear((color & 0xFF) / 255d);
        return 0.2126d * r + 0.7152d * g + 0.0722d * b;
    }

    /** WCAG contrast ratio between two opaque colours, 1.0 … 21.0. */
    static double contrast(int foreground, int background) {
        double a = luminance(foreground);
        double b = luminance(background);
        double hi = Math.max(a, b);
        double lo = Math.min(a, b);
        return (hi + 0.05d) / (lo + 0.05d);
    }

    private static double linear(double channel) {
        return channel <= 0.04045d ? channel / 12.92d : Math.pow((channel + 0.055d) / 1.055d, 2.4d);
    }

    private Theme() {}
}
