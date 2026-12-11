package com.xinyv.median;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** 主页图标的纯函数契约：候选抓取路径、失败冷却、URL 版本位（含 HomePage 接线）。 */
public final class FaviconSelfTest {
    public static void main(String[] args) {
        List<String> paths = FaviconStore.iconPaths();
        require(paths.size() >= 2, "惰性抓取至少要有一个回退路径");
        require("/favicon.ico".equals(paths.get(0)), "首选路径必须仍是 /favicon.ico");
        require(paths.contains("/favicon.png") && paths.contains("/apple-touch-icon.png"),
                "缺少 /favicon.png 或 /apple-touch-icon.png 回退");
        for (String path : paths) {
            require(path.startsWith("/") && path.indexOf(':') < 0,
                    "候选路径必须是 https 站点内的绝对路径：" + path);
        }

        require("".equals(HomePage.faviconVersionSuffix(0L)), "没有图标时不应加版本参数");
        require("".equals(HomePage.faviconVersionSuffix(-1L)), "负版本不应加版本参数");
        require("&v=1796968939959".equals(HomePage.faviconVersionSuffix(1796968939959L)),
                "版本参数必须带上 mtime");

        long now = 1796968939959L;
        require(!FaviconStore.withinFailureBackoff(0L, now), "没失败过就不该冷却");
        require(FaviconStore.withinFailureBackoff(now, now + 1000L), "刚失败要冷却");
        require(!FaviconStore.withinFailureBackoff(now, now + 30L * 60L * 1000L),
                "冷却必须有上限，不能让死链永久不再重试");
        require(!FaviconStore.withinFailureBackoff(now, now - 1000L), "时钟回跳不能永久冷却");

        Map<String, Long> versions = new HashMap<String, Long>();
        versions.put("example.com", Long.valueOf(4242L));
        String page = HomePage.html("google", Collections.<BrowserDataStore.Bookmark>emptyList(), false,
                "token", HomePageConfig.defaults(), Collections.<SearchEngineStore.Engine>emptyList(),
                Arrays.asList(new HomePage.Shortcut(false, "", "Example", "https://example.com/", 1L),
                        new HomePage.Shortcut(false, "", "Other", "https://other.test/", 2L)),
                versions);
        require(page.contains("src='/favicon?host=example.com&v=4242'"),
                "主页图标 URL 缺少版本位：" + slice(page, "/favicon?host=example.com"));
        require(page.contains("src='/favicon?host=other.test'"),
                "没有图标的站点不该凭空多出版本参数");

        checkEvictOldestByLru();
        checkTotalBytesBudget();
        checkClearRemovesAll();
        checkEvictStableOrderOnTie();

        System.out.println("FaviconSelfTest passed");
    }

    /** FAVICON_EVICT_OLDEST_BY_LRU：条数超限时先扔 lastModified 最旧的那枚。 */
    private static void checkEvictOldestByLru() {
        String scenario = "FAVICON_EVICT_OLDEST_BY_LRU";
        List<FaviconStore.IconEntry> entries = Arrays.asList(
                entry("new.png", 100L, 3_000L),
                entry("old.png", 100L, 1_000L),
                entry("mid.png", 100L, 2_000L));
        require(FaviconStore.MAX_STORED_ICONS == 200, scenario + "：条数上限应是 200");
        require(FaviconStore.MAX_TOTAL_BYTES == 4L * 1024L * 1024L, scenario + "：总量上限应是 4 MB");
        List<String> one = FaviconStore.evictionPlan(entries, 1, Long.MAX_VALUE);
        require(Arrays.asList("old.png", "mid.png").equals(one),
                scenario + "：上限 1 张时先淘汰最旧的两枚，实际 " + one);
        List<String> two = FaviconStore.evictionPlan(entries, 2, Long.MAX_VALUE);
        require(Collections.singletonList("old.png").equals(two),
                scenario + "：上限 2 张时只淘洿最旧的一枚，实际 " + two);
        require(FaviconStore.evictionPlan(entries, 3, Long.MAX_VALUE).isEmpty(),
                scenario + "：没超限就不该删任何图标");
        System.out.println(scenario + " ok（上限 1 → " + one + "，上限 2 → " + two + "）");
    }

    /** FAVICON_TOTAL_BYTES_BUDGET：总量超限时同样按 LRU 删到预算内，单图过大时也会被删。 */
    private static void checkTotalBytesBudget() {
        String scenario = "FAVICON_TOTAL_BYTES_BUDGET";
        List<FaviconStore.IconEntry> entries = Arrays.asList(
                entry("d.png", 1_000_000L, 4_000L),
                entry("b.png", 1_000_000L, 2_000L),
                entry("c.png", 1_000_000L, 3_000L),
                entry("a.png", 1_000_000L, 1_000L));
        List<String> plan = FaviconStore.evictionPlan(entries, 200, 2_500_000L);
        require(Arrays.asList("a.png", "b.png").equals(plan),
                scenario + "：4 MB / 预算 2.5 MB 应删最旧的两枚，实际 " + plan);
        require(remainingWithin(entries, plan, 200, 2_500_000L),
                scenario + "：修剪后仍有超预算的图标，实际 " + plan);
        List<FaviconStore.IconEntry> huge = Collections.singletonList(entry("huge.png", 5_000_000L, 9_000L));
        require(Collections.singletonList("huge.png").equals(
                        FaviconStore.evictionPlan(huge, 200, FaviconStore.MAX_TOTAL_BYTES)),
                scenario + "：单图超过总量上限时必须被删");
        require(FaviconStore.evictionPlan(entries, 200, 4_000_000L).isEmpty(),
                scenario + "：刚好卡在预算上（相等）不该删");
        System.out.println(scenario + " ok（预算 2.5 MB → " + plan + "；5 MB 单图 → 删）");
    }

    /** FAVICON_CLEAR_REMOVES_ALL：clear() 删掉整个目录（含子目录），且重复调用幂等。 */
    private static void checkClearRemovesAll() {
        String scenario = "FAVICON_CLEAR_REMOVES_ALL";
        Path root = null;
        try {
            root = Files.createTempDirectory("median-favicon-clear");
            Path favicons = root.resolve("favicons");
            Path nested = favicons.resolve("nested");
            Files.createDirectories(nested);
            for (String name : new String[] {"a.png", "b.png", "c.png"}) {
                Files.write(favicons.resolve(name), new byte[] {1, 2, 3});
            }
            Files.write(nested.resolve("stray.png"), new byte[] {4});
            FaviconStore store = new FaviconStore(favicons.toFile());
            store.clear();
            require(!Files.exists(favicons),
                    scenario + "：clear() 之后 favicons/ 目录必须整个消失");
            require(countEntries(favicons.toFile()) == 0, scenario + "：目录里还留着文件");
            store.clear();
            require(!Files.exists(favicons),
                    scenario + "：第二次 clear() 必须幂等（目录不存在也不报错）");
            System.out.println(scenario + " ok（3 个图标 + 1 个子目录 → 目录消失，重调仍幂等）");
        } catch (IOException failure) {
            throw new AssertionError(scenario + "：自测自己建/删临时目录失败：" + failure);
        } finally {
            if (root != null) deleteTree(root.toFile());
        }
    }

    /** FAVICON_EVICT_STABLE_ORDER_ON_TIE：同 mtime 时按文件名稳定排序，输入顺序不影响结果。 */
    private static void checkEvictStableOrderOnTie() {
        String scenario = "FAVICON_EVICT_STABLE_ORDER_ON_TIE";
        List<FaviconStore.IconEntry> scrambled = Arrays.asList(
                entry("ccc.png", 10L, 7_000L),
                entry("aaa.png", 10L, 7_000L),
                entry("bbb.png", 10L, 7_000L));
        List<String> plan = FaviconStore.evictionPlan(scrambled, 1, Long.MAX_VALUE);
        require(Arrays.asList("aaa.png", "bbb.png").equals(plan),
                scenario + "：同 mtime 应按文件名升序淘汰，实际 " + plan);
        List<FaviconStore.IconEntry> reversed = Arrays.asList(
                entry("bbb.png", 10L, 7_000L),
                entry("ccc.png", 10L, 7_000L),
                entry("aaa.png", 10L, 7_000L));
        require(plan.equals(FaviconStore.evictionPlan(reversed, 1, Long.MAX_VALUE)),
                scenario + "：输入顺序不应改变淘汰结果（不可复现）");
        System.out.println(scenario + " ok（三种顺序同为 " + plan + "）");
    }

    private static FaviconStore.IconEntry entry(String name, long bytes, long lastModified) {
        return new FaviconStore.IconEntry(name, bytes, lastModified);
    }

    private static boolean remainingWithin(List<FaviconStore.IconEntry> entries, List<String> plan,
            int maxIcons, long maxTotalBytes) {
        List<FaviconStore.IconEntry> kept = new ArrayList<FaviconStore.IconEntry>();
        long total = 0L;
        for (FaviconStore.IconEntry one : entries) {
            if (plan.contains(one.name)) continue;
            kept.add(one);
            total += one.bytes;
        }
        return kept.size() <= maxIcons && total <= maxTotalBytes;
    }

    private static int countEntries(File directory) {
        File[] children = directory.listFiles();
        if (children == null) return 0;
        int total = 0;
        for (File child : children) {
            total += child != null && child.isDirectory() ? countEntries(child) : 1;
        }
        return total;
    }

    private static void deleteTree(File target) {
        File[] children = target.listFiles();
        if (children != null) for (File child : children) if (child != null) deleteTree(child);
        target.delete();
    }

    private static String slice(String text, String needle) {
        int at = text.indexOf(needle);
        return at < 0 ? "（未出现）" : text.substring(at, Math.min(text.length(), at + 80));
    }

    private static void require(boolean value, String message) {
        if (!value) throw new AssertionError(message);
    }
}
