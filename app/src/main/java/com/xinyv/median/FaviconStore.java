// SPDX-License-Identifier: GPL-3.0-only
// Copyright (C) 2026 Median Browser contributors

package com.xinyv.median;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.os.SystemClock;
import android.util.AtomicFile;
import android.util.Log;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/** Tiny persistent favicon cache populated from WebView and a bounded lazy HTTPS fallback. */
final class FaviconStore {
    private static final String TAG = "FaviconStore";
    private static final int MAX_ICON_BYTES = 64 * 1024;
    private static final int MAX_ICON_DIMENSION = 64;
    /** 目录里最多留几张图标；超出按 LRU 淘汰（隐私面：缓存多少站点就有多少访问痕迹落盘）。 */
    static final int MAX_STORED_ICONS = 200;
    /** 目录总量上限；单图 ≤ 64 KB ⇒ 200 张最多约 12.8 MB，总量上限是更强的那条闸。 */
    static final long MAX_TOTAL_BYTES = 4L * 1024L * 1024L;
    /** 失败过的站点在进程内冷却，避免每一次主页重绘都重试同一批死链。 */
    private static final long FAILURE_BACKOFF_MS = 30L * 60L * 1000L;
    private static final int CONNECT_TIMEOUT_MS = 1500;
    private static final int READ_TIMEOUT_MS = 2500;
    /** 传输层失败（≠站点没有图标）不记失败标记：冷启首个请求超时很常见，下次重绘要能再试。 */
    private static final int FETCH_STORED = 0;
    private static final int FETCH_ABSENT = 1;
    private static final int FETCH_NETWORK_FAILED = 2;
    private static final List<String> ICON_PATHS = Collections.unmodifiableList(
            Arrays.asList("/favicon.ico", "/favicon.png", "/apple-touch-icon.png"));
    private final File directory;
    private final Map<String, Long> failedAtByHost = new HashMap<String, Long>();

    FaviconStore(Context context) {
        // Favicons are tiny and user-visible; cacheDir can be evicted between launches.
        this(new File(context.getFilesDir(), "favicons"));
    }

    /** 直接指定目录：只为离线自测 clear()/修剪用（Android 侧走上面的 Context 构造器）。 */
    FaviconStore(File directory) {
        this.directory = directory;
    }

    boolean put(String host, Bitmap icon) {
        String key = key(host);
        if (key.length() == 0 || icon == null) return false;
        if (!directory.isDirectory() && !directory.mkdirs() && !directory.isDirectory()) return false;
        Bitmap source = icon;
        if (icon.getWidth() > MAX_ICON_DIMENSION || icon.getHeight() > MAX_ICON_DIMENSION) {
            float ratio = Math.min(MAX_ICON_DIMENSION / (float) icon.getWidth(),
                    MAX_ICON_DIMENSION / (float) icon.getHeight());
            int width = Math.max(1, Math.round(icon.getWidth() * ratio));
            int height = Math.max(1, Math.round(icon.getHeight() * ratio));
            try {
                source = Bitmap.createScaledBitmap(icon, width, height, true);
            } catch (RuntimeException ignored) { return false; }
        }
        FileOutputStream output = null;
        AtomicFile atomic = null;
        try {
            File target = new File(directory, key + ".png");
            atomic = new AtomicFile(target);
            output = atomic.startWrite();
            if (!source.compress(Bitmap.CompressFormat.PNG, 100, output)) {
                atomic.failWrite(output);
                output = null;
                return false;
            }
            atomic.finishWrite(output);
            output = null;
            // 修剪失败（目录不可读、删不动）不影响 put 的返回值：图标已经落盘可用。
            try {
                trimToLimits();
            } catch (RuntimeException ignored) {
                if (BuildConfig.DEBUG) Log.w(TAG, "修剪 favicon 缓存失败", ignored);
            }
            return true;
        } catch (Exception ignored) {
            if (atomic != null && output != null) atomic.failWrite(output);
        } finally {
            if (source != icon) source.recycle();
        }
        return false;
    }

    /**
     * 删掉整个 favicons/ 目录：两条「清理浏览器数据」路径（清除数据对话框 / 退出清理）共用。
     * 目录本来不存在、或个别文件删不掉时也照样返回（幂等，绝不因为一个删不掉的文件卡住清理）。
     */
    void clear() {
        deleteTree(directory);
        synchronized (failedAtByHost) { failedAtByHost.clear(); }
    }

    InputStream open(String host) {
        File file = fileFor(host);
        if (file == null) return null;
        try {
            return file.isFile() && file.length() > 0L && file.length() <= MAX_ICON_BYTES
                    ? new FileInputStream(file) : null;
        } catch (Exception ignored) { return null; }
    }

    boolean has(String host) {
        File file = fileFor(host);
        if (file == null) return false;
        try {
            return file.isFile() && file.length() > 0L && file.length() <= MAX_ICON_BYTES;
        } catch (RuntimeException ignored) { return false; }
    }

    /**
     * 图标的版本位（文件 mtime）：主页把 {@code /favicon?host=X&v=<版本>} 写进 HTML，
     * 图标重写后 URL 随之改变，Blink 里「先失败/旧图」的同一 URL 缓存不会挡住新图。
     * 没有可用文件时返回 0，调用方据此不加版本参数。
     */
    long version(String host) {
        File file = fileFor(host);
        if (file == null) return 0L;
        try {
            return file.isFile() && file.length() > 0L && file.length() <= MAX_ICON_BYTES
                    ? file.lastModified() : 0L;
        } catch (RuntimeException ignored) { return 0L; }
    }

    /** 惰性抓取的候选路径顺序；只用 HTTPS，不做任何重定向降级。 */
    static List<String> iconPaths() {
        return ICON_PATHS;
    }

    /** 冷却期内不再重试；failedAt 在未来（时钟回跳/进程内计时重置）时按已过期处理。 */
    static boolean withinFailureBackoff(long failedAt, long now) {
        long age = now - failedAt;
        return failedAt > 0L && age >= 0L && age < FAILURE_BACKOFF_MS;
    }

    private boolean backedOff(String host) {
        synchronized (failedAtByHost) {
            Long failedAt = failedAtByHost.get(host);
            if (failedAt == null) return false;
            if (withinFailureBackoff(failedAt.longValue(), SystemClock.elapsedRealtime())) return true;
            failedAtByHost.remove(host);
            return false;
        }
    }

    private void recordFailure(String host) {
        synchronized (failedAtByHost) {
            failedAtByHost.put(host, Long.valueOf(SystemClock.elapsedRealtime()));
        }
    }

    /** Fetches one missing icon without following untrusted/local redirects or reading unbounded data. */
    boolean fetchAndStore(String host) {
        String normalized = normalizeHost(host);
        if (normalized.length() == 0) return false;
        if (has(normalized)) return true;
        if (backedOff(normalized)) return false;
        boolean sawAbsent = false;
        for (String path : ICON_PATHS) {
            int result = fetchPath(normalized, path);
            if (result == FETCH_STORED) return true;
            if (result == FETCH_NETWORK_FAILED) {
                // 一次传输层失败常常只是冷启/弱网，立刻再试一次；仍失败就留给下次主页重绘。
                if (fetchPath(normalized, path) == FETCH_STORED) return true;
                return false;
            }
            sawAbsent = true;  // 这条路径确实没有图标，试下一条
        }
        // 站点可达但三个候选路径都没有图：这才是需要冷却的「真的没有图标」。
        if (sawAbsent) recordFailure(normalized);
        return false;
    }

    /** 抓单个候选路径：STORED = 已落盘，ABSENT = 该路径没有可用图标，NETWORK_FAILED = 传输层失败。 */
    private int fetchPath(String normalized, String path) {
        HttpURLConnection connection = null;
        try {
            URL endpoint = new URL("https", normalized, -1, path);
            connection = NetworkSecurity.openPublicHttpsGetFollowingRedirects(endpoint,
                    CONNECT_TIMEOUT_MS, READ_TIMEOUT_MS, null);
            int status = connection.getResponseCode();
            if (status == 404 || status == 403 || status == 410) return FETCH_ABSENT;
            if (status < 200 || status >= 300) return FETCH_NETWORK_FAILED;
            long declared = connection.getContentLengthLong();
            if (declared > MAX_ICON_BYTES) return FETCH_ABSENT;
            byte[] bytes = NetworkSecurity.readBounded(connection.getInputStream(), MAX_ICON_BYTES, "");
            Bitmap icon = BitmapFactory.decodeByteArray(bytes, 0, bytes.length);
            if (icon == null) return FETCH_ABSENT;
            try {
                return put(normalized, icon) ? FETCH_STORED : FETCH_ABSENT;
            } finally { icon.recycle(); }
        } catch (IOException transientFailure) {
            return FETCH_NETWORK_FAILED;
        } catch (Exception ignored) {
            return FETCH_ABSENT;
        } finally {
            if (connection != null) connection.disconnect();
        }
    }

    /** 淘汰决策的输入项：文件名、字节数、最后修改时间。不依赖 Android/文件系统。 */
    static final class IconEntry {
        final String name;
        final long bytes;
        final long lastModified;

        IconEntry(String name, long bytes, long lastModified) {
            this.name = name == null ? "" : name;
            this.bytes = bytes;
            this.lastModified = lastModified;
        }
    }

    /**
     * 双上限淘汰计划（纯函数）：LRU 口径 = lastModified 最旧优先；同 mtime 按文件名升序，保证结果可复现。
     * 返回要删除的文件名，按「先删谁」排序；空列表 = 不需要修剪。
     */
    static List<String> evictionPlan(List<IconEntry> entries, int maxIcons, long maxTotalBytes) {
        List<String> plan = new ArrayList<String>();
        if (entries == null || entries.isEmpty()) return plan;
        List<IconEntry> ordered = new ArrayList<IconEntry>(entries);
        Collections.sort(ordered, new Comparator<IconEntry>() {
            @Override public int compare(IconEntry left, IconEntry right) {
                if (left.lastModified != right.lastModified) {
                    return left.lastModified < right.lastModified ? -1 : 1;
                }
                return left.name.compareTo(right.name);
            }
        });
        long total = 0L;
        for (IconEntry entry : ordered) total += Math.max(0L, entry.bytes);
        int count = ordered.size();
        for (IconEntry entry : ordered) {
            if (count <= maxIcons && total <= maxTotalBytes) break;
            plan.add(entry.name);
            count--;
            total -= Math.max(0L, entry.bytes);
        }
        return plan;
    }

    /** 按双上限修剪落盘目录；被淘汰的 key 同步从进程内失败冷却表里移除。 */
    private void trimToLimits() {
        File[] files = directory.listFiles();
        if (files == null || files.length == 0) return;
        List<IconEntry> entries = new ArrayList<IconEntry>();
        for (File file : files) {
            if (file == null || !file.isFile() || !file.getName().endsWith(".png")) continue;
            entries.add(new IconEntry(file.getName(), file.length(), file.lastModified()));
        }
        List<String> plan = evictionPlan(entries, MAX_STORED_ICONS, MAX_TOTAL_BYTES);
        if (plan.isEmpty()) return;
        Set<String> evicted = new HashSet<String>();
        for (String name : plan) {
            File target = new File(directory, name);
            if (target.delete() || !target.exists()) evicted.add(name);
        }
        forgetFailures(evicted);
    }

    private void forgetFailures(Set<String> evictedFileNames) {
        if (evictedFileNames.isEmpty()) return;
        synchronized (failedAtByHost) {
            Iterator<String> hosts = failedAtByHost.keySet().iterator();
            while (hosts.hasNext()) {
                String host = hosts.next();
                if (evictedFileNames.contains(key(host) + ".png")) hosts.remove();
            }
        }
    }

    private static void deleteTree(File target) {
        if (target == null) return;
        try {
            File[] children = target.listFiles();
            if (children != null) {
                for (File child : children) if (child != null) deleteTree(child);
            }
            target.delete();
        } catch (RuntimeException ignored) {
            if (BuildConfig.DEBUG) Log.w(TAG, "删除 favicon 缓存目录项失败", ignored);
        }
    }

    private static String key(String host) {
        String value = normalizeHost(host);
        return value.length() == 0 ? "" : UrlCleaner.stableId(value);
    }

    private File fileFor(String host) {
        String value = key(host);
        return value.length() == 0 ? null : new File(directory, value + ".png");
    }

    private static String normalizeHost(String host) {
        String value = host == null ? "" : host.trim().toLowerCase(Locale.US);
        if (value.length() < 3 || value.length() > 253 || value.indexOf('.') <= 0 ||
                value.indexOf('/') >= 0) return "";
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            if (!(c >= 'a' && c <= 'z') && !(c >= '0' && c <= '9') && c != '.' && c != '-' && c != '_') return "";
        }
        return value;
    }
}
