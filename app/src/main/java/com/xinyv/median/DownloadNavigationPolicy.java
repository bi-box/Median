// SPDX-License-Identifier: GPL-3.0-only
// Copyright (C) 2026 Median Browser contributors

package com.xinyv.median;

import java.net.URI;
import java.util.Locale;

/**
 * Classifies links that WebView normally answers with a download response.
 *
 * <p>Android invokes {@code DownloadListener} only after the server response headers arrive, so a
 * release asset link leaves the page unchanged (and silent) while the request is in flight. A
 * second tap then starts a replacement main-frame navigation and cancels the first request.
 * Recognising such links before navigation lets the download start immediately through the
 * downloader, which also owns duplicate suppression for repeated taps.
 *
 * <p>Deliberately free of Android references so the gate can compile it with plain {@code javac}.
 */
final class DownloadNavigationPolicy {
    private DownloadNavigationPolicy() {}

    /** True for http(s) links whose path looks like a file download rather than a page. */
    static boolean looksLikeDownloadLink(String rawUrl) {
        if (rawUrl == null) return false;
        String trimmed = rawUrl.trim();
        if (trimmed.length() == 0) return false;
        URI uri;
        try {
            uri = new URI(trimmed);
        } catch (Exception invalid) {
            return false;
        }
        String scheme = uri.getScheme();
        if (scheme == null || !("http".equalsIgnoreCase(scheme) || "https".equalsIgnoreCase(scheme)))
            return false;
        String path = uri.getRawPath();
        if (path == null || path.length() == 0) return false;
        String lower = path.toLowerCase(Locale.US);
        if (lower.contains("/releases/download/")) return true;
        int slash = lower.lastIndexOf('/');
        String name = lower.substring(slash + 1);
        return name.endsWith(".apk") || name.endsWith(".apks") || name.endsWith(".xapk")
                || name.endsWith(".zip") || name.endsWith(".7z") || name.endsWith(".rar")
                || name.endsWith(".tar") || name.endsWith(".gz") || name.endsWith(".tgz")
                || name.endsWith(".xz") || name.endsWith(".bz2") || name.endsWith(".zst")
                || name.endsWith(".exe") || name.endsWith(".msi") || name.endsWith(".dmg")
                || name.endsWith(".pkg") || name.endsWith(".deb") || name.endsWith(".rpm")
                || name.endsWith(".iso") || name.endsWith(".img") || name.endsWith(".pdf");
    }
}
