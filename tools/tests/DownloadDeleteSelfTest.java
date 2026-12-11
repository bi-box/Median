package com.xinyv.median;

/** Named scenarios for the download centre's delete-file decision (pure, no Android runtime). */
public final class DownloadDeleteSelfTest {
    private static final String ROOT = "/storage/emulated/0/Android/data/com.xinyv.median/files/Download/published";

    public static void main(String[] args) {
        deleteAdaptiveFileUri();
        deleteAdaptiveContentUri();
        deleteLegacyManager();
        deleteNotCompletedUnavailable();
        deletePathEscapeRejected();
        System.out.println("DownloadDeleteSelfTest passed");
    }

    /** API 26-28 style app download: file:// inside the app download directory. */
    private static void deleteAdaptiveFileUri() {
        String localUri = "file://" + ROOT + "/report.pdf";
        assertEquals(DownloadDeletePolicy.Action.DELETE_VIA_FILE,
                DownloadDeletePolicy.decide(true, DownloadDeletePolicy.STATUS_COMPLETED, localUri),
                "DELETE_ADAPTIVE_FILE_URI decide");
        assertEquals(DownloadDeletePolicy.Action.DELETE_VIA_FILE,
                DownloadDeletePolicy.decide(true, DownloadDeletePolicy.STATUS_COMPLETED, localUri, ROOT),
                "DELETE_ADAPTIVE_FILE_URI contained path must stay deletable");
        assertEquals(ROOT + "/report.pdf", DownloadDeletePolicy.pathOf(localUri), "DELETE_ADAPTIVE_FILE_URI path");
        assertEquals(DownloadDeletePolicy.Action.UNAVAILABLE,
                DownloadDeletePolicy.decide(true, "downloading", localUri, ROOT),
                "DELETE_ADAPTIVE_FILE_URI in-flight task must not delete bytes");
        System.out.println("passed DELETE_ADAPTIVE_FILE_URI");
    }

    /** API 29+ public download: content:// MediaStore row. */
    private static void deleteAdaptiveContentUri() {
        String localUri = "content://media/external/downloads/1024";
        assertEquals(DownloadDeletePolicy.Action.DELETE_VIA_CONTENT_URI,
                DownloadDeletePolicy.decide(true, DownloadDeletePolicy.STATUS_COMPLETED, localUri),
                "DELETE_ADAPTIVE_CONTENT_URI decide");
        assertEquals(DownloadDeletePolicy.Action.DELETE_VIA_CONTENT_URI,
                DownloadDeletePolicy.decide(true, DownloadDeletePolicy.STATUS_COMPLETED, localUri, ROOT),
                "DELETE_ADAPTIVE_CONTENT_URI containment must not veto a MediaStore row");
        assertEquals("content", DownloadDeletePolicy.schemeOf(localUri), "DELETE_ADAPTIVE_CONTENT_URI scheme");
        assertEquals("", DownloadDeletePolicy.pathOf(localUri), "DELETE_ADAPTIVE_CONTENT_URI has no filesystem path");
        assertEquals(DownloadDeletePolicy.Action.UNAVAILABLE,
                DownloadDeletePolicy.decide(true, DownloadDeletePolicy.STATUS_COMPLETED, ""),
                "DELETE_ADAPTIVE_CONTENT_URI completed record without a location is unavailable");
        System.out.println("passed DELETE_ADAPTIVE_CONTENT_URI");
    }

    /** Legacy DownloadManager task: remove() deletes the file and the system record together. */
    private static void deleteLegacyManager() {
        assertEquals(DownloadDeletePolicy.Action.DELETE_VIA_DOWNLOAD_MANAGER,
                DownloadDeletePolicy.decide(false, DownloadDeletePolicy.STATUS_COMPLETED, ""),
                "DELETE_LEGACY_MANAGER completed system task");
        assertEquals(DownloadDeletePolicy.Action.DELETE_VIA_DOWNLOAD_MANAGER,
                DownloadDeletePolicy.decide(false, DownloadDeletePolicy.STATUS_COMPLETED,
                        "content://media/external/downloads/7", ROOT),
                "DELETE_LEGACY_MANAGER ignores the localUri of a system task");
        System.out.println("passed DELETE_LEGACY_MANAGER");
    }

    /** Only a finished row may delete bytes; every other state keeps its cancel/retry actions. */
    private static void deleteNotCompletedUnavailable() {
        String[] states = { "pending", "waiting", "downloading", "paused", "failed", "cancelled", "", null };
        for (String state : states) {
            assertEquals(DownloadDeletePolicy.Action.UNAVAILABLE,
                    DownloadDeletePolicy.decide(true, state, "content://media/external/downloads/9"),
                    "DELETE_NOT_COMPLETED_UNAVAILABLE adaptive " + state);
            assertEquals(DownloadDeletePolicy.Action.UNAVAILABLE,
                    DownloadDeletePolicy.decide(false, state, ""),
                    "DELETE_NOT_COMPLETED_UNAVAILABLE system " + state);
        }
        assertEquals(DownloadDeletePolicy.Action.UNAVAILABLE,
                DownloadDeletePolicy.decide(true, DownloadDeletePolicy.STATUS_COMPLETED, "https://example.com/a.bin"),
                "DELETE_NOT_COMPLETED_UNAVAILABLE remote URI carries no bytes to delete");
        System.out.println("passed DELETE_NOT_COMPLETED_UNAVAILABLE");
    }

    /** A file:// URI that escapes the app download directory must never reach File.delete(). */
    private static void deletePathEscapeRejected() {
        String[] escaping = {
                "file://" + ROOT + "/../../databases/median_browser_v2.xml",
                "file://" + ROOT + "/./../../shared_prefs/x.xml",
                "file:///data/data/com.xinyv.median/files/Download/published/report.pdf",
                "file:///sdcard/Download/Median/report.pdf",
                "file://" + ROOT
        };
        for (String uri : escaping) {
            assertEquals(DownloadDeletePolicy.Action.UNAVAILABLE,
                    DownloadDeletePolicy.decide(true, DownloadDeletePolicy.STATUS_COMPLETED, uri, ROOT),
                    "DELETE_PATH_ESCAPE_REJECTED " + uri);
        }
        assertFalse(DownloadDeletePolicy.isInsideDirectory(ROOT, ROOT),
                "DELETE_PATH_ESCAPE_REJECTED directory itself is not a delete target");
        assertFalse(DownloadDeletePolicy.isInsideDirectory(ROOT + "/../secret.bin", ROOT),
                "DELETE_PATH_ESCAPE_REJECTED parent segment");
        assertFalse(DownloadDeletePolicy.isInsideDirectory("/sdcard/Download/report.pdf", ROOT),
                "DELETE_PATH_ESCAPE_REJECTED sibling directory");
        assertFalse(DownloadDeletePolicy.isInsideDirectory(ROOT + "-other/report.pdf", ROOT),
                "DELETE_PATH_ESCAPE_REJECTED prefix-only match");
        assertFalse(DownloadDeletePolicy.isInsideDirectory("relative/report.pdf", ROOT),
                "DELETE_PATH_ESCAPE_REJECTED relative path");
        assertFalse(DownloadDeletePolicy.isInsideDirectory(ROOT + "/report.pdf", ""),
                "DELETE_PATH_ESCAPE_REJECTED unknown root");
        assertTrue(DownloadDeletePolicy.isInsideDirectory(ROOT + "/report.pdf", ROOT), "DELETE_PATH_ESCAPE_REJECTED child allowed");
        assertTrue(DownloadDeletePolicy.isInsideDirectory(ROOT + "/nested/report.pdf", ROOT + "/"),
                "DELETE_PATH_ESCAPE_REJECTED nested child allowed");
        System.out.println("passed DELETE_PATH_ESCAPE_REJECTED");
    }

    private static void assertTrue(boolean value, String message) {
        if (!value) throw new AssertionError(message);
    }

    private static void assertFalse(boolean value, String message) { assertTrue(!value, message); }

    private static void assertEquals(DownloadDeletePolicy.Action expected, DownloadDeletePolicy.Action actual,
                                     String message) {
        if (expected != actual) throw new AssertionError(message + ": expected " + expected + ", got " + actual);
    }

    private static void assertEquals(String expected, String actual, String message) {
        if (!expected.equals(actual)) throw new AssertionError(message + ": expected " + expected + ", got " + actual);
    }
}
