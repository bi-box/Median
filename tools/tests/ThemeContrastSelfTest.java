package com.xinyv.median;

/**
 * Guards the palette in {@link Theme}: every text/surface pair the UI actually uses must clear the
 * WCAG AA ratio for its size, and the two themes must not silently collapse onto each other.
 *
 * <p>Runs on a plain JVM (no Android jars) because {@link Theme} only does bit arithmetic.
 */
public final class ThemeContrastSelfTest {
    /** AA for body text. */
    private static final double AA_TEXT = 4.5d;
    /** AA for large/bold text and for UI component boundaries. */
    private static final double AA_LARGE = 3.0d;

    public static void main(String[] args) {
        // Body text on every surface it can land on.
        requireContrast("text/background light", Theme.TEXT_LIGHT, Theme.BACKGROUND_LIGHT, AA_TEXT);
        requireContrast("text/surface light", Theme.TEXT_LIGHT, Theme.SURFACE_LIGHT, AA_TEXT);
        requireContrast("text/card light", Theme.TEXT_LIGHT, Theme.CARD_LIGHT, AA_TEXT);
        requireContrast("text/background dark", Theme.TEXT_DARK, Theme.BACKGROUND_DARK, AA_TEXT);
        requireContrast("text/sheet dark", Theme.TEXT_DARK, Theme.SHEET_DARK, AA_TEXT);
        requireContrast("text/card dark", Theme.TEXT_DARK, Theme.CARD_DARK, AA_TEXT);

        // Secondary text.
        requireContrast("muted/background light", Theme.MUTED_LIGHT, Theme.BACKGROUND_LIGHT, AA_TEXT);
        requireContrast("muted/field light", Theme.MUTED_LIGHT, Theme.FIELD_LIGHT, AA_TEXT);
        requireContrast("muted/surface light", Theme.MUTED_LIGHT, Theme.SURFACE_LIGHT, AA_TEXT);
        requireContrast("muted/background dark", Theme.MUTED_DARK, Theme.BACKGROUND_DARK, AA_TEXT);
        requireContrast("muted/sheet dark", Theme.MUTED_DARK, Theme.SHEET_DARK, AA_TEXT);

        // Placeholders use the hint tokens; they must stay above the old 3.4:1 literal.
        requireContrast("hint/field light", Theme.HINT_LIGHT, Theme.FIELD_LIGHT, AA_TEXT);
        requireContrast("hint/field dark", Theme.HINT_DARK, Theme.FIELD_DARK, AA_TEXT);

        // Accent is used for selection text and for the progress bar.
        requireContrast("accent/background light", Theme.ACCENT_LIGHT, Theme.BACKGROUND_LIGHT, AA_LARGE);
        requireContrast("accent/background dark", Theme.ACCENT_DARK, Theme.BACKGROUND_DARK, AA_LARGE);

        // Status colours are drawn as text in the download centre.
        requireContrast("success/card light", Theme.SUCCESS_LIGHT, Theme.CARD_LIGHT, AA_TEXT);
        requireContrast("danger/card light", Theme.DANGER_LIGHT, Theme.CARD_LIGHT, AA_TEXT);
        requireContrast("warning/card light", Theme.WARNING_LIGHT, Theme.CARD_LIGHT, AA_TEXT);
        requireContrast("success/card dark", Theme.SUCCESS_DARK, Theme.CARD_DARK, AA_TEXT);
        requireContrast("danger/card dark", Theme.DANGER_DARK, Theme.CARD_DARK, AA_TEXT);
        requireContrast("warning/card dark", Theme.WARNING_DARK, Theme.CARD_DARK, AA_TEXT);

        // The address pill must be visible against the bar, not only by elevation.
        require("pill separates from bar (light)",
                Theme.contrast(Theme.FIELD_LIGHT, Theme.BACKGROUND_LIGHT) > 1.05d);
        require("pill separates from sheet (dark)",
                Theme.contrast(Theme.FIELD_DARK, Theme.BACKGROUND_DARK) > 1.2d);

        // Reachability of the accessors, so a rename cannot leave a stale branch behind.
        require("background accessor", Theme.background(false) == Theme.BACKGROUND_LIGHT
                && Theme.background(true) == Theme.BACKGROUND_DARK);
        require("sheet accessor", Theme.sheet(false) == Theme.CARD_LIGHT
                && Theme.sheet(true) == Theme.SHEET_DARK);
        require("accent accessor", Theme.accent(false) == Theme.ACCENT_LIGHT
                && Theme.accent(true) == Theme.ACCENT_DARK);

        // Touch targets must not drift below the platform minimum.
        require("icon target >= 48dp", Theme.ICON_TARGET_DP >= 48);
        require("chrome bar fits the icon target", Theme.CHROME_BAR_DP >= Theme.ICON_TARGET_DP);
        require("sheet header button >= 44dp", Theme.SHEET_HEADER_BUTTON_DP >= 44);

        // Sanity: light vs dark must not be the same value (catches a bad copy/paste).
        require("themes differ", Theme.text(true) != Theme.text(false)
                && Theme.background(true) != Theme.background(false));

        System.out.println("ThemeContrastSelfTest passed ("
                + count + " checks)");
    }

    private static int count = 0;

    private static void requireContrast(String what, int foreground, int background, double minimum) {
        count++;
        double ratio = Theme.contrast(foreground, background);
        if (ratio + 1e-9 < minimum) {
            throw new AssertionError(what + ": " + String.format(java.util.Locale.US, "%.2f", ratio)
                    + ":1 < " + minimum + ":1");
        }
    }

    private static void require(String what, boolean condition) {
        count++;
        if (!condition) throw new AssertionError(what);
    }
}
