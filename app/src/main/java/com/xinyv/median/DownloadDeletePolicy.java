// SPDX-License-Identifier: GPL-3.0-only
// Copyright (C) 2026 Median Browser contributors

package com.xinyv.median;

import java.util.Locale;

/**
 * Pure rules for removing a finished download's bytes from disk. No Android type is touched here:
 * the download centre feeds in the record's fields and performs the action this class picks.
 */
final class DownloadDeletePolicy {
    private DownloadDeletePolicy() {}

    /** Mirrors {@link DownloadStore#STATUS_COMPLETED} without pulling Android into this class. */
    static final String STATUS_COMPLETED = "completed";

    enum Action {
        /** MediaStore row (API 29+ public Download/Median), removed through ContentResolver. */
        DELETE_VIA_CONTENT_URI,
        /** Plain file:// target inside the app download directory. */
        DELETE_VIA_FILE,
        /** Legacy DownloadManager task: remove() drops both the file and the system record. */
        DELETE_VIA_DOWNLOAD_MANAGER,
        /** Nothing may be deleted: the row is not finished or has no usable location. */
        UNAVAILABLE
    }

    /** Which channel may delete this record's bytes, ignoring path containment. */
    static Action decide(boolean adaptive, String status, String localUri) {
        if (!STATUS_COMPLETED.equals(value(status))) return Action.UNAVAILABLE;
        if (!adaptive) return Action.DELETE_VIA_DOWNLOAD_MANAGER;
        String scheme = schemeOf(localUri);
        if ("content".equals(scheme)) return Action.DELETE_VIA_CONTENT_URI;
        if ("file".equals(scheme)) return Action.DELETE_VIA_FILE;
        return Action.UNAVAILABLE;
    }

    /**
     * Containment-aware variant used by the download centre: a file:// URI that resolves outside
     * {@code downloadsRoot} is reported UNAVAILABLE instead of reaching File.delete().
     */
    static Action decide(boolean adaptive, String status, String localUri, String downloadsRoot) {
        Action action = decide(adaptive, status, localUri);
        if (action != Action.DELETE_VIA_FILE) return action;
        return isInsideDirectory(pathOf(localUri), downloadsRoot) ? action : Action.UNAVAILABLE;
    }

    /** Scheme of a raw URI string ("content", "file", …) without android.net.Uri. */
    static String schemeOf(String localUri) {
        String uri = value(localUri).trim();
        int colon = uri.indexOf(':');
        if (colon <= 0) return "";
        return uri.substring(0, colon).toLowerCase(Locale.ROOT);
    }

    /** Absolute filesystem path of a file:// URI, or "" when the URI is not a local file. */
    static String pathOf(String localUri) {
        String uri = value(localUri).trim();
        if (!"file".equals(schemeOf(uri))) return "";
        String rest = uri.substring(uri.indexOf(':') + 1);
        int cut = rest.indexOf('?');
        if (cut >= 0) rest = rest.substring(0, cut);
        cut = rest.indexOf('#');
        if (cut >= 0) rest = rest.substring(0, cut);
        int start = 0;
        while (start < rest.length() && rest.charAt(start) == '/') start++;
        if (start == 0) return "";
        return "/" + rest.substring(start);
    }

    /**
     * True only when {@code path} is a strict descendant of {@code rootPath}: the directory itself
     * is not a delete target. A ".." segment rejects the whole path instead of being resolved, so a
     * path that merely looks contained after normalisation can never be deleted.
     */
    static boolean isInsideDirectory(String path, String rootPath) {
        String file = normalize(path);
        String root = normalize(rootPath);
        if (file.length() == 0 || root.length() == 0) return false;
        return file.startsWith(root.endsWith("/") ? root : root + "/");
    }

    private static String normalize(String raw) {
        String path = value(raw).trim();
        if (!path.startsWith("/")) return "";
        StringBuilder out = new StringBuilder();
        for (String segment : path.split("/")) {
            if (segment.length() == 0 || ".".equals(segment)) continue;
            if ("..".equals(segment)) return "";
            if (out.length() > 0) out.append('/');
            out.append(segment);
        }
        return "/" + out;
    }

    private static String value(String text) { return text == null ? "" : text; }
}
