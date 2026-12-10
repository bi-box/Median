// SPDX-License-Identifier: GPL-3.0-only
// Copyright (C) 2026 Median Browser contributors

package com.xinyv.median;

import java.nio.charset.StandardCharsets;
import java.util.Locale;

/** Bounds user-authored homepage markup and injects top-level link behavior. */
final class CustomHomeHtml {
    static final int MAX_LENGTH = 64 * 1024;

    private static final String HEAD_INJECTION =
            "<meta charset=\"utf-8\"><meta name=\"viewport\" content=\"width=device-width,initial-scale=1\">" +
            "<meta http-equiv=\"Content-Security-Policy\" content=\"default-src 'none'; script-src 'unsafe-inline'; style-src 'unsafe-inline'; img-src data:; connect-src 'none'; form-action http: https:\">" +
            "<base target=\"_top\"><style>html,body{background:transparent!important}</style>";

    private CustomHomeHtml() {}

    static String clean(String value) {
        if (value == null) return "";
        String clean = value.trim();
        return clean.getBytes(StandardCharsets.UTF_8).length <= MAX_LENGTH ? clean : "";
    }

    static boolean valid(String value) { return clean(value).length() > 0; }

    static String document(String value) {
        String html = clean(value);
        if (html.length() == 0) return "<!doctype html><html><head>" + HEAD_INJECTION + "</head><body></body></html>";
        String lower = html.toLowerCase(Locale.US);
        int head = lower.indexOf("<head");
        if (head >= 0) {
            int end = html.indexOf('>', head + 5);
            if (end >= 0) return html.substring(0, end + 1) + HEAD_INJECTION + html.substring(end + 1);
        }
        int root = lower.indexOf("<html");
        if (root >= 0) {
            int end = html.indexOf('>', root + 5);
            if (end >= 0) return html.substring(0, end + 1) + "<head>" + HEAD_INJECTION + "</head>" + html.substring(end + 1);
        }
        return "<!doctype html><html><head>" + HEAD_INJECTION + "</head><body>" + html + "</body></html>";
    }
}
