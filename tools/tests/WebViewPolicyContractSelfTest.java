// SPDX-License-Identifier: GPL-3.0-only
// Copyright (C) 2026 Median Browser contributors

package com.xinyv.median;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

/**
 * Asserts the WebView security defaults by their <em>effective values</em>, not by the presence of a
 * string in the file.
 *
 * <p>A previous gate only grepped for a few forbidden literals, so flipping
 * {@code setAllowFileAccessFromFileURLs(false)} to {@code true} or downgrading
 * {@code MIXED_CONTENT_NEVER_ALLOW} to a compatibility mode kept the gate green. This test parses
 * every {@code settings.<setter>(...)} call in {@code WebViewPolicy} into a setter/value map and
 * compares it with the expected table, then scans all production sources for dangerous values of
 * the file-access, mixed-content and redirect setters.
 *
 * <p>{@code WebViewPolicy} imports {@code android.webkit.WebSettings}, so it cannot be compiled on a
 * plain JVM; like {@code BrowserIconPathSelfTest} this test only reads source text.
 */
public final class WebViewPolicyContractSelfTest {

    /**
     * Every {@code settings} setter the shared policy must apply, with the exact argument text that
     * must reach {@code WebSettings}. A missing entry, a different value or an unlisted setter is a
     * failure: for this class the applied value <em>is</em> the contract.
     */
    private static final Map<String, String> EXPECTED = new LinkedHashMap<>();

    /**
     * Setters that may appear in {@code WebViewPolicy} without being pinned. Each entry needs a
     * reason: these are caller-driven or pure interaction defaults, not part of the security
     * baseline.
     */
    private static final Map<String, String> ALLOWED_EXTRAS = new LinkedHashMap<>();

    static {
        EXPECTED.put("setJavaScriptEnabled", "true");
        EXPECTED.put("setDomStorageEnabled", "true");
        EXPECTED.put("setDatabaseEnabled", "false");
        EXPECTED.put("setMixedContentMode", "WebSettings.MIXED_CONTENT_NEVER_ALLOW");
        EXPECTED.put("setSafeBrowsingEnabled", "true");
        EXPECTED.put("setAllowFileAccess", "false");
        EXPECTED.put("setAllowContentAccess", "false");
        EXPECTED.put("setAllowFileAccessFromFileURLs", "false");
        EXPECTED.put("setAllowUniversalAccessFromFileURLs", "false");
        EXPECTED.put("setSaveFormData", "false");
        EXPECTED.put("setJavaScriptCanOpenWindowsAutomatically", "false");
        EXPECTED.put("setBlockNetworkLoads", "false");

        // 缓存模式由每个 profile 的调用方传入（LOAD_DEFAULT / LOAD_NO_CACHE），不是安全基线的一部分。
        ALLOWED_EXTRAS.put("setCacheMode", "caller-selected cache profile");
        // 缩放开关只影响交互体验，不改变页面能访问到什么。
        ALLOWED_EXTRAS.put("setSupportZoom", "interaction only");
        ALLOWED_EXTRAS.put("setBuiltInZoomControls", "interaction only");
        ALLOWED_EXTRAS.put("setDisplayZoomControls", "interaction only");
    }

    private static final Pattern CALL = Pattern.compile("settings\\.(\\w+)\\(([^)]*)\\)");

    private static final Pattern FILE_ACCESS_CALL =
            Pattern.compile("\\b(setAllowFileAccess|setAllowFileAccessFromFileURLs"
                    + "|setAllowUniversalAccessFromFileURLs|setAllowContentAccess)\\s*\\(([^()]*)\\)");

    private static final Pattern MIXED_CONTENT_CALL = Pattern.compile(
            "\\bsetMixedContentMode\\s*\\(\\s*(?:WebSettings\\s*\\.\\s*)?"
                    + "(MIXED_CONTENT_ALWAYS_ALLOW|MIXED_CONTENT_COMPATIBILITY_MODE)\\b");

    private static final Pattern JAVASCRIPT_BRIDGE =
            Pattern.compile("\\baddJavascriptInterface\\s*\\(");

    private static final Pattern REDIRECT_CALL =
            Pattern.compile("\\bsetInstanceFollowRedirects\\s*\\(\\s*true\\s*\\)");

    public static void main(String[] args) throws IOException {
        Path policy = Paths.get(args.length == 0 ?
                "app/src/main/java/com/xinyv/median/WebViewPolicy.java" : args[0]);
        Path javaRoot = Paths.get(args.length < 2 ?
                "app/src/main/java" : args[1]);

        try {
            int setters = checkSecureDefaults(policy);
            int files = scanUnsafeSurfaces(javaRoot);
            System.out.println("WebViewPolicy contract passed (" + setters
                    + " pinned setters; unsafe-surface scan covered " + files + " source files)");
        } catch (PolicyViolation violation) {
            System.err.println("FAIL [" + violation.id + "] " + violation.getMessage());
            System.exit(1);
        }
    }

    /** @return number of pinned setters found. */
    private static int checkSecureDefaults(Path policy) throws IOException {
        String text = Files.readString(policy, StandardCharsets.UTF_8);
        Map<String, String> actual = new LinkedHashMap<>();
        Matcher call = CALL.matcher(text);
        while (call.find()) {
            String previous = actual.put(call.group(1), normalize(call.group(2)));
            require("G04-CONTRACT", previous == null,
                    policy + ": setter " + call.group(1) + " is applied twice (conflicting order)");
        }

        List<String> diff = new ArrayList<>();
        for (Map.Entry<String, String> entry : EXPECTED.entrySet()) {
            String got = actual.get(entry.getKey());
            if (got == null) {
                diff.add("- missing    " + entry.getKey() + "(" + entry.getValue() + ")");
            } else if (!got.equals(entry.getValue())) {
                diff.add("~ mismatch   " + entry.getKey() + ": expected '" + entry.getValue()
                        + "' but found '" + got + "'");
            }
        }
        for (Map.Entry<String, String> entry : actual.entrySet()) {
            if (EXPECTED.containsKey(entry.getKey()) || ALLOWED_EXTRAS.containsKey(entry.getKey())) {
                continue;
            }
            diff.add("+ unexpected " + entry.getKey() + "(" + entry.getValue()
                    + ")  [no whitelist entry with a reason]");
        }
        require("G04-CONTRACT", diff.isEmpty(), "WebViewPolicy security defaults changed:\n  "
                + String.join("\n  ", diff));
        return actual.size();
    }

    /** @return number of scanned source files. */
    private static int scanUnsafeSurfaces(Path javaRoot) throws IOException {
        List<Path> sources;
        try (Stream<Path> walk = Files.walk(javaRoot)) {
            sources = walk.filter(path -> path.toString().endsWith(".java"))
                    .sorted()
                    .toList();
        } catch (IOException error) {
            throw new UncheckedIOException(error);
        }
        require("G04-UNSAFE-SURFACE", !sources.isEmpty(),
                javaRoot + ": no Java sources found to scan");

        List<String> violations = new ArrayList<>();
        for (Path source : sources) {
            List<String> lines = Files.readAllLines(source, StandardCharsets.UTF_8);
            for (int index = 0; index < lines.size(); index++) {
                String line = lines.get(index);
                String where = source + ":" + (index + 1) + ": " + line.strip();
                Matcher fileAccess = FILE_ACCESS_CALL.matcher(line);
                while (fileAccess.find()) {
                    if (normalize(fileAccess.group(2)).equals("true")) {
                        violations.add(where + "  -> " + fileAccess.group(1) + " must stay false");
                    }
                }
                Matcher mixed = MIXED_CONTENT_CALL.matcher(line);
                while (mixed.find()) {
                    violations.add(where + "  -> mixed content must stay MIXED_CONTENT_NEVER_ALLOW");
                }
                if (JAVASCRIPT_BRIDGE.matcher(line).find()) {
                    violations.add(where + "  -> addJavascriptInterface is not allowed");
                }
                if (REDIRECT_CALL.matcher(line).find()) {
                    violations.add(where + "  -> redirects must never be followed implicitly");
                }
            }
        }
        require("G04-UNSAFE-SURFACE", violations.isEmpty(), "Unsafe WebView surface:\n  "
                + String.join("\n  ", violations));
        return sources.size();
    }

    private static String normalize(String argument) {
        return argument.strip().replaceAll("\\s+", " ");
    }

    private static void require(String id, boolean condition, String message) {
        if (!condition) {
            throw new PolicyViolation(id, message);
        }
    }

    /** Carries the gate assertion ID so the failure reads like every other gate failure. */
    private static final class PolicyViolation extends RuntimeException {
        private final String id;

        PolicyViolation(String id, String message) {
            super(message);
            this.id = id;
        }
    }
}
