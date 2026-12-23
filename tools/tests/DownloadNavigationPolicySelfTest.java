package com.xinyv.median;

/** Pins the pre-navigation download-link classifier used to avoid silent/duplicate taps. */
public final class DownloadNavigationPolicySelfTest {
    public static void main(String[] args) {
        check(true, DownloadNavigationPolicy.looksLikeDownloadLink(
                "https://github.com/bi-box/Median/releases/download/v2.4.0/MedianBrowser-2.4.0.apk"),
                "GitHub release asset");
        check(true, DownloadNavigationPolicy.looksLikeDownloadLink(
                "https://example.com/releases/download/1/file-without-extension"),
                "release download path without extension");
        check(true, DownloadNavigationPolicy.looksLikeDownloadLink(
                "https://example.com/Archive.ZIP?token=abc"), "uppercase extension with query");
        check(true, DownloadNavigationPolicy.looksLikeDownloadLink(
                "https://example.com/build/Median.APK#latest"), "fragment after extension");
        check(true, DownloadNavigationPolicy.looksLikeDownloadLink(
                "https://example.com/docs/manual.pdf"), "PDF download");
        check(false, DownloadNavigationPolicy.looksLikeDownloadLink(
                "https://github.com/bi-box/Median/releases/tag/v2.4.0"), "release page is not a download");
        check(false, DownloadNavigationPolicy.looksLikeDownloadLink(
                "https://github.com/bi-box/Median"), "repository page is not a download");
        check(false, DownloadNavigationPolicy.looksLikeDownloadLink(
                "https://example.com/download?id=1"), "extensionless non-release path stays with WebView");
        check(false, DownloadNavigationPolicy.looksLikeDownloadLink("median://settings"), "internal scheme");
        check(false, DownloadNavigationPolicy.looksLikeDownloadLink("not a url"), "invalid URL");
        check(false, DownloadNavigationPolicy.looksLikeDownloadLink(""), "empty URL");
        check(false, DownloadNavigationPolicy.looksLikeDownloadLink(null), "null URL");

        System.out.println("DownloadNavigationPolicy self-test passed");
    }

    private static void check(boolean expected, boolean actual, String label) {
        if (expected != actual)
            throw new AssertionError(label + ": expected " + expected + " but was " + actual);
    }
}
