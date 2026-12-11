package com.xinyv.median;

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
        System.out.println("FaviconSelfTest passed");
    }

    private static String slice(String text, String needle) {
        int at = text.indexOf(needle);
        return at < 0 ? "（未出现）" : text.substring(at, Math.min(text.length(), at + 80));
    }

    private static void require(boolean value, String message) {
        if (!value) throw new AssertionError(message);
    }
}
