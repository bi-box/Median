// SPDX-License-Identifier: GPL-3.0-only
// Copyright (C) 2026 Median Browser contributors

package com.xinyv.median;

/**
 * Pins the rejection-code → message identity mapping in {@code CustomHomeCss}.
 *
 * <p>The r7 defect (REPORT-r7 §四·九 V3a P2-2) was that an unmapped code silently borrowed a
 * specific message, so the user was told "cannot contain {@code </style>}" for a stylesheet that
 * had no style tag. {@code errorTextId} is the R-free pure function that decides which message a
 * code deserves; {@code HomeCustomizationController.customCssErrorText} only binds identities to
 * {@code R.string} keys, and {@code tools/check_css_error_map.py} pins that binding.
 */
public final class CssErrorMapSelfTest {
    public static void main(String[] args) {
        allConstantsMapped();
        unknownCodeIsNotMisleading();
        System.out.println("CssErrorMapSelfTest passed");
    }

    /** CSS_ERROR_ALL_CONSTANTS_MAPPED: every rejection code has its own identity, never unknown. */
    private static void allConstantsMapped() {
        String[] codes = {
                CustomHomeCss.ERROR_TOO_LARGE,
                CustomHomeCss.ERROR_STYLE_TAG,
                CustomHomeCss.ERROR_ESCAPE_SEQUENCE,
                CustomHomeCss.ERROR_IMPORT,
                CustomHomeCss.ERROR_EXTERNAL_URL,
                CustomHomeCss.ERROR_EXPRESSION,
                CustomHomeCss.ERROR_LEGACY_BEHAVIOR,
        };
        int[] identities = {
                CustomHomeCss.TEXT_TOO_LARGE,
                CustomHomeCss.TEXT_STYLE_TAG,
                CustomHomeCss.TEXT_ESCAPE_SEQUENCE,
                CustomHomeCss.TEXT_IMPORT,
                CustomHomeCss.TEXT_EXTERNAL_URL,
                CustomHomeCss.TEXT_EXPRESSION,
                CustomHomeCss.TEXT_LEGACY_BEHAVIOR,
        };
        require(CustomHomeCss.TEXT_UNKNOWN == 0,
                "CSS_ERROR_ALL_CONSTANTS_MAPPED: TEXT_UNKNOWN must be 0 so ids start at 1");
        for (int i = 0; i < codes.length; i++) {
            int actual = CustomHomeCss.errorTextId(codes[i]);
            require(actual == identities[i],
                    "CSS_ERROR_ALL_CONSTANTS_MAPPED: " + codes[i] + " -> " + actual + ", expected "
                            + identities[i]);
            require(actual != CustomHomeCss.TEXT_UNKNOWN,
                    "CSS_ERROR_ALL_CONSTANTS_MAPPED: " + codes[i] + " falls back to the unknown text");
            for (int j = 0; j < i; j++) {
                require(identities[j] != actual,
                        "CSS_ERROR_ALL_CONSTANTS_MAPPED: " + codes[j] + " and " + codes[i]
                                + " share one message (" + actual + ")");
            }
        }
    }

    /** CSS_ERROR_UNKNOWN_CODE_NOT_MISLEADING: an unknown code reports "unknown", not a specific cause. */
    private static void unknownCodeIsNotMisleading() {
        String[] unknown = {"nope", "", "style", "style_tag_typo", null};
        for (String reason : unknown) {
            int actual = CustomHomeCss.errorTextId(reason);
            require(actual == CustomHomeCss.TEXT_UNKNOWN,
                    "CSS_ERROR_UNKNOWN_CODE_NOT_MISLEADING: " + reason + " -> " + actual
                            + ", expected TEXT_UNKNOWN");
        }
        // End to end: acceptable CSS yields no reason at all, so the message path must stay unknown.
        require(CustomHomeCss.error(".brand{color:#123456}").length() == 0,
                "CSS_ERROR_UNKNOWN_CODE_NOT_MISLEADING: safe CSS must not produce a reason code");
        require(CustomHomeCss.errorTextId("") == CustomHomeCss.TEXT_UNKNOWN,
                "CSS_ERROR_UNKNOWN_CODE_NOT_MISLEADING: no-reason must not borrow a specific message");
        // The defect shape: the unknown identity must differ from the style-tag identity, otherwise a
        // controller binding could still show "cannot contain </style>" for an unrecognized code.
        require(CustomHomeCss.TEXT_UNKNOWN != CustomHomeCss.TEXT_STYLE_TAG,
                "CSS_ERROR_UNKNOWN_CODE_NOT_MISLEADING: unknown == style_tag identity");
    }

    private static void require(boolean value, String message) {
        if (!value) throw new AssertionError(message);
    }
}
