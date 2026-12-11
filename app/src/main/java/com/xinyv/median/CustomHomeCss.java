// SPDX-License-Identifier: GPL-3.0-only
// Copyright (C) 2026 Median Browser contributors

package com.xinyv.median;

import java.nio.charset.StandardCharsets;
import java.util.Locale;

/** Validates local appearance-only CSS before it is embedded in the trusted homepage. */
final class CustomHomeCss {
    static final int MAX_BYTES = 32 * 1024;

    /**
     * Rejection reasons returned by {@link #error(String)}. They are stable ASCII codes rather
     * than display text because this validator is also compiled by a plain-JVM self test with no
     * Context; {@code HomeCustomizationController} maps a code to the localized message.
     */
    static final String ERROR_TOO_LARGE = "too_large";
    static final String ERROR_STYLE_TAG = "style_tag";
    static final String ERROR_ESCAPE_SEQUENCE = "escape_sequence";
    static final String ERROR_IMPORT = "import";
    static final String ERROR_EXTERNAL_URL = "external_url";
    static final String ERROR_EXPRESSION = "expression";
    static final String ERROR_LEGACY_BEHAVIOR = "legacy_behavior";

    /**
     * Message identities for the codes above. A code without a dedicated identity must report
     * {@link #TEXT_UNKNOWN} so the UI can say "unknown reason" instead of borrowing a specific
     * message that happens to be nearby (the r7 defect: an unmapped code claimed the CSS contained
     * {@code </style>}). They are plain ints, not {@code R.string} ids, because this class is also
     * compiled and exercised by a plain-JVM self test that has no generated {@code R} class.
     */
    static final int TEXT_UNKNOWN = 0;
    static final int TEXT_TOO_LARGE = 1;
    static final int TEXT_STYLE_TAG = 2;
    static final int TEXT_ESCAPE_SEQUENCE = 3;
    static final int TEXT_IMPORT = 4;
    static final int TEXT_EXTERNAL_URL = 5;
    static final int TEXT_EXPRESSION = 6;
    static final int TEXT_LEGACY_BEHAVIOR = 7;

    private CustomHomeCss() {}

    /** Returns the message identity that explains {@code reason}, or {@link #TEXT_UNKNOWN}. */
    static int errorTextId(String reason) {
        if (ERROR_TOO_LARGE.equals(reason)) return TEXT_TOO_LARGE;
        if (ERROR_STYLE_TAG.equals(reason)) return TEXT_STYLE_TAG;
        if (ERROR_ESCAPE_SEQUENCE.equals(reason)) return TEXT_ESCAPE_SEQUENCE;
        if (ERROR_IMPORT.equals(reason)) return TEXT_IMPORT;
        if (ERROR_EXTERNAL_URL.equals(reason)) return TEXT_EXTERNAL_URL;
        if (ERROR_EXPRESSION.equals(reason)) return TEXT_EXPRESSION;
        if (ERROR_LEGACY_BEHAVIOR.equals(reason)) return TEXT_LEGACY_BEHAVIOR;
        return TEXT_UNKNOWN;
    }

    static String clean(String value) {
        if (value == null) return "";
        String clean = value.trim();
        return clean.getBytes(StandardCharsets.UTF_8).length <= MAX_BYTES ? clean : "";
    }

    /** Returns the first rejection reason code, or an empty string when the CSS is acceptable. */
    static String error(String value) {
        String clean = value == null ? "" : value.trim();
        if (clean.getBytes(StandardCharsets.UTF_8).length > MAX_BYTES) return ERROR_TOO_LARGE;
        String lower = clean.toLowerCase(Locale.US);
        if (lower.contains("</style")) return ERROR_STYLE_TAG;
        if (lower.indexOf('\\') >= 0) return ERROR_ESCAPE_SEQUENCE;
        String compact = withoutComments(lower).replace(" ", "").replace("\n", "").replace("\r", "").replace("\t", "");
        if (compact.contains("</style")) return ERROR_STYLE_TAG;
        if (compact.contains("@import")) return ERROR_IMPORT;
        if (compact.contains("url(") || compact.contains("http:") || compact.contains("https:") || compact.contains("//"))
            return ERROR_EXTERNAL_URL;
        if (compact.contains("expression(")) return ERROR_EXPRESSION;
        if (compact.contains("behavior:") || compact.contains("-moz-binding")) return ERROR_LEGACY_BEHAVIOR;
        return "";
    }

    static boolean valid(String value) { return error(value).length() == 0; }

    private static String withoutComments(String value) {
        StringBuilder out = new StringBuilder(value.length());
        for (int i = 0; i < value.length();) {
            if (i + 1 < value.length() && value.charAt(i) == '/' && value.charAt(i + 1) == '*') {
                int end = value.indexOf("*/", i + 2);
                if (end < 0) break;
                i = end + 2;
            } else out.append(value.charAt(i++));
        }
        return out.toString();
    }
}
