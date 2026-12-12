// SPDX-License-Identifier: GPL-3.0-only
// Copyright (C) 2026 Median Browser contributors

package com.xinyv.median;

import org.json.JSONObject;

import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.regex.Pattern;

/** Fully local start page: zero startup network requests and a token-authenticated command channel. */
final class HomePage {
    static final class Shortcut {
        final boolean folder;
        final String id;
        final String title;
        final String url;
        final long createdAt;

        Shortcut(boolean folder, String id, String title, String url, long createdAt) {
            this.folder = folder;
            this.id = id == null ? "" : id;
            this.title = title == null ? "" : title;
            this.url = url == null ? "" : url;
            this.createdAt = createdAt;
        }
    }

    /** 一个屏幕（4 列 × 3 行）不滑动就能放下的格数；书签超过它才需要「全部书签」出口。 */
    private static final int MAX_SHORTCUTS = 12;

    /**
     * 引擎 id 会拼进主页脚本；导入的备份能把任意字符串塞进 id（SearchEngineStore.replaceFromJson
     * 直接读 optString("id")），所以只放行内置/生成规则用到的字符集，其余回落到内置引擎。
     * 这是 JSONObject.quote 之外的第二道防线：即便将来又有人直接拼字符串，非法 id 也进不来。
     */
    private static final Pattern SAFE_ENGINE_ID = Pattern.compile("[A-Za-z0-9:_-]{1,64}");

    private static final String BASE_CSS =
            "*{box-sizing:border-box;-webkit-tap-highlight-color:transparent}" +
            // 关键字号一律 rem（1rem = 16px）：WebView 的 textZoom 只按根字号缩放相对单位，
            // 原来写 px 时系统/站点字体放大对主页完全无效（D-08）。显式声明根字号让 rem 可预期。
            "html,body{margin:0;min-height:100%;font-size:16px;font-family:-apple-system,BlinkMacSystemFont,'Segoe UI',Roboto,Arial,sans-serif;background:var(--bg);color:var(--fg)}" +
            "body{display:flex;justify-content:center;overflow-x:hidden}" +
            ".wall,.shade{position:fixed;z-index:0;top:0;right:0;bottom:0;left:0;pointer-events:none}" +
            ".wall{background-position:center;background-repeat:no-repeat;background-size:var(--fit);transform:scale(var(--scale));filter:blur(var(--blur))}" +
            ".shade{background:rgba(0,0,0,var(--dim))}" +
            ".wrap{position:relative;z-index:1;width:100%;max-width:680px;padding:10vh 20px 44px;text-align:center;opacity:0;transform:translateY(10px);animation:enter .38s cubic-bezier(.2,0,0,1) forwards}" +
            ".wrap.compact{padding-top:4.5vh}.logo-gradient{display:inline-block;background:var(--logo-gradient);-webkit-background-clip:text;background-clip:text;color:transparent;-webkit-text-fill-color:transparent}" +
            ".logo-space{display:inline-block;height:1px;letter-spacing:0}" +
            ".logo{object-fit:contain;margin:0 auto;filter:drop-shadow(0 2px 12px rgba(0,0,0,.32))}" +
            ".subtitle{min-height:1.25rem;margin:0 0 18px;color:var(--secondary);font-size:.875rem;text-shadow:var(--shadow)}" +
            ".clock{margin:0 0 16px;text-shadow:0 2px 12px rgba(0,0,0,.35)}.time{font-size:2.1875rem;font-weight:650;letter-spacing:-1px}.date{font-size:.75rem;color:var(--secondary);margin-top:2px}" +
            ".search{min-height:54px;transform:translateZ(0);border:1px solid var(--border);border-radius:28px;display:flex;align-items:center;padding:0 18px;background:var(--search-bg);box-shadow:0 2px 10px rgba(0,0,0,.16);transition:box-shadow .18s,transform .16s;-webkit-backdrop-filter:blur(14px);backdrop-filter:blur(14px)}" +
            ".search:focus-within{transform:scale(1.009);box-shadow:0 4px 16px rgba(0,0,0,.22)}" +
            ".mag{width:15px;height:15px;border:2px solid var(--search-muted);border-radius:50%;position:relative;flex:none;margin:0 15px 0 2px}.mag:after{content:'';position:absolute;width:7px;height:2px;background:var(--search-muted);right:-6px;bottom:-3px;transform:rotate(45deg);border-radius:2px}" +
            ".search input{border:0;outline:0;font-size:1.0625rem;flex:1;min-width:0;background:transparent;color:var(--search-text)}.search input::placeholder{color:var(--search-muted)}" +
            ".engines{display:flex;justify-content:center;margin-top:15px;flex-wrap:wrap}.chip{border:0;background:transparent;border-radius:18px;padding:8px 14px;margin:3px;font-size:.8125rem;color:var(--secondary)}.chip:active{transform:scale(.9)}.chip.active{background:var(--accent);font-weight:650;color:#fff}" +
            ".shortcuts{display:grid;gap:16px 8px;margin:28px auto 0;max-width:440px}.shortcut{text-decoration:none;color:var(--fg);min-width:0;display:flex;flex-direction:column;align-items:center}" +
            // 图标格用 min-height 而非固定 height：字号随 textZoom 放大时格子跟着长高，不会被压变形。
            ".tile{display:grid;place-items:center;width:50px;min-height:50px;padding:6px 2px;border-radius:var(--tile-radius);background:var(--surface);font-size:1.1875rem;font-weight:650;box-shadow:0 1px 5px rgba(0,0,0,.13);transition:transform .14s;-webkit-backdrop-filter:blur(10px);backdrop-filter:blur(10px)}" +
            ".tile{position:relative}.favicon,.fallback{grid-area:1/1}.favicon{width:30px;height:30px;object-fit:contain;border-radius:7px}.fallback{font-size:1.1875rem;line-height:1}.fallback[hidden]{display:none}.folder-mark{position:relative;width:29px;height:21px;border:2px solid var(--secondary);border-radius:4px}.folder-mark:before{content:'';position:absolute;left:2px;top:-7px;width:12px;height:7px;border:2px solid var(--secondary);border-bottom:0;border-radius:4px 4px 0 0}" +
            ".shortcut:active .tile{transform:scale(.86)}.label{width:100%;overflow:hidden;text-overflow:ellipsis;white-space:nowrap;margin-top:7px;font-size:.75rem;text-shadow:var(--label-shadow)}" +
            ".empty{grid-column:1/-1;border:1px dashed var(--border);background:transparent;color:var(--secondary);border-radius:16px;padding:16px;font-size:.8125rem}.corner{position:fixed;z-index:2;top:16px;left:18px;font-size:.8125rem;font-weight:650;color:var(--secondary);text-shadow:var(--corner-shadow)}" +
            ".more-mark{width:9px;height:9px;border-right:2px solid var(--secondary);border-bottom:2px solid var(--secondary);transform:rotate(-45deg)}" +
            // 视觉隐藏但读屏可读：主页输入框需要一个与顶栏地址栏不同的可读名称。
            ".sr-only{position:absolute;width:1px;height:1px;margin:-1px;padding:0;overflow:hidden;clip:rect(0,0,0,0);white-space:nowrap;border:0}" +
            ".custom-home{position:fixed;z-index:1;inset:0;width:100%;height:100%;border:0;background:transparent}" +
            "@keyframes enter{to{opacity:1;transform:none}}@media(prefers-reduced-motion:reduce){.wrap{animation:none;opacity:1;transform:none}.search,.tile{transition:none}}@media(max-height:600px){.wrap{padding-top:5vh}.wrap.compact{padding-top:2vh}.shortcuts{margin-top:18px}}";

    // 引擎 id 由 JSONObject.quote 生成合法 JS 字符串字面量后前置到本脚本，因此这里以 ; 起句。
    private static final String PAGE_SCRIPT =
            ";var d=document,lp=0,t=d.querySelector('[name=median-home-token]').content;" +
            "function m(u){prompt(t,u);return false}" +
            "function draw(){var a=d.querySelectorAll('.chip'),i,x,on;for(i=0;i<a.length;i++){x=a[i];on=x.getAttribute('data-e')===e;x.classList.toggle('active',on);x.setAttribute&&x.setAttribute('aria-pressed',on?'true':'false')}}" +
            "var a=d.querySelectorAll('.chip'),i;for(i=0;i<a.length;i++)a[i].onclick=function(v){v.preventDefault();e=this.getAttribute('data-e');draw();m('median://engine?name='+encodeURIComponent(e))};" +
            "a=d.querySelectorAll('a[href^=\"median:\"]');for(i=0;i<a.length;i++)a[i].onclick=function(v){v.preventDefault();if(lp){lp=0;return false}m(this.getAttribute('href'))};" +
            "var f=d.getElementById('form');if(f)f.onsubmit=function(v){v.preventDefault();var q=d.getElementById('q').value.trim();if(q)m('median://search?engine='+encodeURIComponent(e)+'&q='+encodeURIComponent(q))};" +
            "var c=d.getElementById('clock');if(c){function tick(){var x=new Date();c.textContent=x.getHours()+':'+('0'+x.getMinutes()).slice(-2);try{d.getElementById('date').textContent=x.toLocaleDateString(undefined,{month:'long',day:'numeric',weekday:'short'})}catch(y){d.getElementById('date').textContent=x.toLocaleDateString()}}tick();setInterval(tick,30000)}" +
            "var b=d.querySelector('.brand'),hold;if(b){b.style.userSelect='none';b.onpointerdown=function(){hold=setTimeout(function(){m('median://folders')},520)};b.onpointerup=b.onpointercancel=b.onpointerleave=function(){clearTimeout(hold)};b.oncontextmenu=function(v){v.preventDefault();m('median://folders')}}" +
            // 快捷项长按 = 排序菜单（D-10），与 brand 同一个 520ms 手势语言；data-actions 由宿主
            // 生成，没有该属性的格子（「全部书签」/空态按钮）不参与。长按命中后置 lp，让紧随的
            // click 不把 median://open 再走一遍（brand 是 div 无 href，链接格子必须自己拦）。
            "d.addEventListener('pointerdown',function(){lp=0},true);" +
            "var sa=d.querySelectorAll('[data-actions]'),si,sh;for(si=0;si<sa.length;si++){(function(x){x.style.userSelect='none';x.onpointerdown=function(){sh=setTimeout(function(){lp=1;m(x.getAttribute('data-actions'))},520)};x.onpointerup=x.onpointercancel=x.onpointerleave=function(){clearTimeout(sh)};x.oncontextmenu=function(v){v.preventDefault();lp=1;m(x.getAttribute('data-actions'))}})(sa[si])}" +
            "draw()";

    static String html(String selectedEngine, List<BrowserDataStore.Bookmark> bookmarks, boolean dark, String trustToken) {
        return html(selectedEngine, bookmarks, dark, trustToken, HomePageConfig.defaults(),
                java.util.Collections.<SearchEngineStore.Engine>emptyList());
    }

    static String html(String selectedEngine, List<BrowserDataStore.Bookmark> bookmarks, boolean dark,
                       String trustToken, HomePageConfig options) {
        return html(selectedEngine, bookmarks, dark, trustToken, options,
                java.util.Collections.<SearchEngineStore.Engine>emptyList());
    }

    static String html(String selectedEngine, List<BrowserDataStore.Bookmark> bookmarks, boolean dark,
                       String trustToken, HomePageConfig options, List<SearchEngineStore.Engine> customEngines) {
        return html(selectedEngine, bookmarks, dark, trustToken, options, customEngines,
                bookmarkShortcuts(bookmarks));
    }

    static String html(String selectedEngine, List<BrowserDataStore.Bookmark> bookmarks, boolean dark,
                       String trustToken, HomePageConfig options, List<SearchEngineStore.Engine> customEngines,
                       List<Shortcut> homeShortcuts) {
        return html(selectedEngine, bookmarks, dark, trustToken, options, customEngines, homeShortcuts,
                java.util.Collections.<String, Long>emptyMap());
    }

    /**
     * faviconVersions = host → 图标文件版本（mtime，见 FaviconStore.version）。没有版本位的
     * /favicon 在「先 404 后有图」时会被 Blink 里那条失败记录挡住，主页就停在占位字母上。
     */
    static String html(String selectedEngine, List<BrowserDataStore.Bookmark> bookmarks, boolean dark,
                       String trustToken, HomePageConfig options, List<SearchEngineStore.Engine> customEngines,
                       List<Shortcut> homeShortcuts, java.util.Map<String, Long> faviconVersions) {
        if (options == null) options = HomePageConfig.defaults();
        String engine = selectedEngineId(selectedEngine, customEngines);
        boolean wallpaper = options.hasWallpaper;
        String background = dark ? "#111315" : "#fff";
        String foreground = wallpaper ? "#fff" : (dark ? "#edf0f2" : "#202124");
        String secondary = wallpaper ? "rgba(255,255,255,.82)" : (dark ? "#aeb4ba" : "#5f6368");
        String surface = wallpaper ? "rgba(255,255,255,.20)" : (dark ? "#202327" : "#f1f3f4");
        String border = wallpaper ? "rgba(255,255,255,.28)" : (dark ? "#34383d" : "#dfe1e5");
        boolean glass = "glass".equals(options.searchStyle);
        String searchBackground = wallpaper && glass ? "rgba(18,20,24,.38)" :
                (wallpaper ? "rgba(255,255,255,.94)" : (glass ? (dark ? "rgba(42,45,50,.72)" : "rgba(255,255,255,.72)") : background));
        String searchText = wallpaper && !glass ? "#202124" : foreground;
        String searchMuted = wallpaper && !glass ? "#5f6368" : secondary;
        String tileRadius = "circle".equals(options.tileShape) ? "50%" : ("square".equals(options.tileShape) ? "8px" : "16px");
        StringBuilder shortcuts = new StringBuilder();
        int total = homeShortcuts == null ? 0 : homeShortcuts.size();
        int count = options.showShortcuts ? Math.min(MAX_SHORTCUTS, total) : 0;
        if (options.showShortcuts) {
            for (int i = 0; i < count; i++) {
                Shortcut item = homeShortcuts.get(i);
                String rawTitle = item.title.trim().length() == 0 ? (item.folder ? "文件夹" : host(item.url)) : item.title.trim();
                String title = UiText.ellipsize(rawTitle, 18);
                // 图标格里的 favicon 是 alt='' 的装饰图，读屏需要链接自带名称（用完整标题，不用被省略号截断的）。
                // 前缀「快捷方式：」标明这是主页快捷格而不是普通链接：长按菜单对读屏用户不可达，
                // 名称里必须先说清这一格是什么（D-10）。
                String label = escape("快捷方式：" + rawTitle);
                // 长按 = 快捷项菜单（D-10）。命令仍走 prompt 的 token 通道，宿主只接受已存在的快捷项。
                String actions = item.folder
                        ? "median://shortcut-actions?folder=" + percentEncode(item.id)
                        : "median://shortcut-actions?url=" + percentEncode(item.url);
                if (item.folder) {
                    shortcuts.append("<a class='shortcut' href='median://folder?id=")
                            .append(percentEncode(item.id)).append("' data-actions='").append(escape(actions))
                            .append("' aria-label='").append(label)
                            .append("'><span class='tile'><span class='folder-mark'></span></span><span class='label'>")
                            .append(escape(title)).append("</span></a>");
                } else {
                    String letter = UiText.firstCodePoint(title, "•").toUpperCase(java.util.Locale.getDefault());
                    String shortcutHost = faviconHostForUrl(item.url);
                    shortcuts.append("<a class='shortcut' href='median://open?url=")
                            .append(percentEncode(item.url)).append("' data-actions='").append(escape(actions))
                            .append("' aria-label='").append(label)
                            .append("'><span class='tile'><img class='favicon' src='/favicon?host=")
                            .append(percentEncode(shortcutHost))
                            .append(faviconVersionSuffix(faviconVersions, shortcutHost))
                            .append("' data-favicon-host='")
                            .append(escape(shortcutHost)).append("' alt='' onload=\"this.nextElementSibling.hidden=true\" onerror=\"this.hidden=true;this.nextElementSibling.hidden=false\">")
                            .append("<span class='fallback'>").append(escape(letter)).append("</span></span><span class='label'>")
                            .append(escape(title)).append("</span></a>");
                }
            }
            // D-09：空态按钮直通「新建书签」编辑器（宿主侧 handleNavigation 认 bookmark-new），
            // 不再先落列表页再让用户点第二次；溢出格的「全部书签」仍走 list。
            if (count == 0) shortcuts.append("<button class='empty' onclick=\"return m('median://bookmark-new')\">添加常用书签</button>");
            // 第 13 个书签起首屏就看不到了，此前唯一补偿是长按 logo 520ms 的隐藏手势（无从发现）。
            // 书签数不超过一屏格数时，空态按钮已经覆盖「全部书签」，这里不再多占一格。
            else if (total > count) shortcuts.append("<a class='shortcut' href='median://bookmarks' aria-label='全部书签'><span class='tile'><span class='more-mark'></span></span><span class='label'>全部书签</span></a>");
        }

        StringBuilder page = new StringBuilder(8200 + shortcuts.length());
        page.append("<!doctype html><html><head><meta charset='utf-8'><meta name='viewport' content='width=device-width,initial-scale=1'>")
                .append("<meta http-equiv='Content-Security-Policy' content=\"default-src 'none'; style-src 'unsafe-inline'; script-src 'unsafe-inline'; img-src 'self' data:; frame-src 'self'; connect-src 'none'; form-action 'none'; base-uri 'none'\">")
                .append("<meta name='median-home-token' content='").append(escape(trustToken)).append("'><meta name='color-scheme' content='")
                .append(dark ? "dark" : "light").append("'><style>:root{--bg:")
                .append(background).append(";--fg:").append(foreground).append(";--secondary:").append(secondary)
                .append(";--surface:").append(surface).append(";--border:").append(border)
                .append(";--search-bg:").append(searchBackground).append(";--search-text:").append(searchText)
                .append(";--search-muted:").append(searchMuted).append(";--accent:").append(options.accentColor())
                .append(";--tile-radius:").append(tileRadius).append(";--fit:").append(options.wallpaperFit)
                .append(";--scale:").append(options.wallpaperBlur > 0 ? "1.035" : "1")
                .append(";--blur:").append(options.wallpaperBlur).append("px;--dim:").append(options.wallpaperDim / 100.0f)
                .append(";--shadow:").append(wallpaper ? "0 1px 6px rgba(0,0,0,.45)" : "none")
                .append(";--label-shadow:").append(wallpaper ? "0 1px 5px rgba(0,0,0,.55)" : "none")
                .append(";--corner-shadow:").append(wallpaper ? "0 1px 6px rgba(0,0,0,.55)" : "none").append("}")
                .append(".brand{font-size:").append(options.logoFontSize).append("px;font-weight:")
                .append(options.logoFontWeight).append(";letter-spacing:").append(options.logoLetterSpacing)
                .append("px;white-space:pre-wrap;margin:0 0 10px;text-shadow:")
                .append(wallpaper ? "0 2px 14px rgba(0,0,0,.45)" : "none").append("}")
                .append(".logo{display:block;width:").append(options.logoImageWidth).append("px;height:")
                .append(options.logoImageHeight).append("px;border-radius:").append(options.logoImageRadius).append("%}")
                .append(".shortcuts{grid-template-columns:repeat(").append(options.shortcutColumns).append(",1fr)}")
                .append(BASE_CSS)
                .append(options.customCss).append("</style></head><body>");
        if (wallpaper) page.append("<div class='wall' style=\"background-image:url('/home-wallpaper?v=").append(options.wallpaperVersion).append("')\"></div><div class='shade'></div>");
        if (options.customHtmlEnabled) {
            page.append("<iframe class='custom-home' title='自定义主页' sandbox='allow-scripts allow-forms allow-popups allow-popups-to-escape-sandbox allow-top-navigation-by-user-activation' src='/home-custom?v=")
                    .append(options.customHtmlVersion).append("'></iframe></body></html>");
            return page.toString();
        }
        if (options.showCornerBrand) page.append("<div class='corner'>").append(escape(options.title)).append("</div>");
        page.append("<main class='wrap ").append(escape(options.layout)).append("'>");
        if (options.showClock) page.append("<div class='clock'><div class='time' id='clock'>--:--</div><div class='date' id='date'></div></div>");
        if ("image".equals(options.logoMode) && options.hasLogo)
            page.append("<div class='brand'><img class='logo' src='/home-logo?v=").append(options.logoVersion).append("' alt=''></div>");
        else if (!"none".equals(options.logoMode))
            page.append("<div class='brand' aria-label='").append(escape(options.title)).append("'>")
                    .append(LogoMarkup.renderPreset(options.logoStyle, options.title, options.logoCode,
                            options.logoGradientAngle)).append("</div>");
        if (options.subtitle.length() > 0) page.append("<div class='subtitle'>").append(escape(options.subtitle)).append("</div>");
        else page.append("<div class='subtitle'></div>");
        if (options.showSearch) {
            // 顶栏地址栏的 placeholder 也是「搜索或输入网址」，两处同名会让首屏出现两个分不清的输入框；
            // 页内这个带引擎 chips，所以给出「在主页搜索」短 placeholder + sr-only 标签，读屏可区分两者。
            page.append("<form id='form'><label class='sr-only' for='q'>主页搜索框</label>")
                    .append("<div class='search'><span class='mag'></span><input id='q' aria-label='主页搜索框' autocomplete='off' enterkeyhint='search' placeholder='在主页搜索'></div></form>");
            if (options.showEngines) {
                page.append("<div class='engines'>")
                        .append(engineChip("google", "Google", engine))
                        .append(engineChip("baidu", "百度", engine))
                        .append(engineChip("bing", "Bing", engine));
                if (customEngines != null) for (SearchEngineStore.Engine item : customEngines)
                    page.append(engineChip(item.id, item.name, engine));
                page.append("</div>");
            }
        }
        if (options.showShortcuts) page.append("<div class='shortcuts'>").append(shortcuts).append("</div>");
        page.append("</main><script>var e=").append(jsStringLiteral(engine)).append(PAGE_SCRIPT)
                .append("</script></body></html>");
        return page.toString();
    }

    /** 引擎 chips 是切换按钮而非普通按钮：选中态除了改 class，还必须落到 aria-pressed，否则读屏听不到当前引擎。 */
    private static String engineChip(String id, String name, String selected) {
        // aria-pressed 放在 data-e 之前，保持既有的 "data-e='id'>名称" markup 约定不变。
        return "<button class='chip' aria-pressed='" + (id.equals(selected) ? "true" : "false")
                + "' data-e='" + escape(id) + "'>" + escape(name) + "</button>";
    }

    private static List<Shortcut> bookmarkShortcuts(List<BrowserDataStore.Bookmark> bookmarks) {
        java.util.ArrayList<Shortcut> result = new java.util.ArrayList<Shortcut>();
        if (bookmarks != null) for (BrowserDataStore.Bookmark item : bookmarks)
            result.add(new Shortcut(false, "", item.title, item.url, item.createdAt));
        return result;
    }

    private static String host(String url) {
        try {
            String value = new URI(url).getHost();
            if (value == null) return "书签";
            return value.startsWith("www.") ? value.substring(4) : value;
        } catch (Exception ignored) { return "书签"; }
    }

    /**
     * /favicon 的版本位（图标文件 mtime，见 FaviconStore.version）。没有可用文件时返回空串，
     * 调用方据此不加参数；有版本时图标重写会换 URL，绕开 Blink 里同一个 URL 的「失败/旧图」记录。
     */
    static String faviconVersionSuffix(long version) {
        return version > 0L ? "&v=" + version : "";
    }

    static String faviconVersionSuffix(java.util.Map<String, Long> versions, String host) {
        Long version = versions == null || host == null ? null : versions.get(host);
        return faviconVersionSuffix(version == null ? 0L : version.longValue());
    }

    static String faviconHostForUrl(String url) {
        try {
            String value = new URI(url).getHost();
            return value == null ? "" : value.toLowerCase(java.util.Locale.US);
        } catch (Exception ignored) { return ""; }
    }

    private static String percentEncode(String value) {
        if (value == null || value.length() == 0) return "";
        byte[] bytes = value.getBytes(StandardCharsets.UTF_8);
        char[] hex = "0123456789ABCDEF".toCharArray();
        StringBuilder encoded = new StringBuilder(bytes.length + 16);
        for (byte raw : bytes) {
            int b = raw & 0xff;
            if ((b >= 'a' && b <= 'z') || (b >= 'A' && b <= 'Z') ||
                    (b >= '0' && b <= '9') || b == '-' || b == '_' || b == '.' || b == '~') {
                encoded.append((char) b);
            } else {
                encoded.append('%').append(hex[b >>> 4]).append(hex[b & 15]);
            }
        }
        return encoded.toString();
    }

    private static String selectedEngineId(String selected, List<SearchEngineStore.Engine> custom) {
        if (SearchEngineStore.isBuiltIn(selected)) return selected;
        if (custom != null) for (SearchEngineStore.Engine item : custom)
            if (item.id.equals(selected) && safeEngineId(item.id)) return selected;
        return "google";
    }

    private static boolean safeEngineId(String id) {
        return id != null && SAFE_ENGINE_ID.matcher(id).matches();
    }

    /**
     * 引擎 id 要成为主页脚本里的字符串字面量。JSONObject.quote 是平台自带的正确实现，
     * 但 tools/ 下的本地 javac 自测跑在 android.jar stub 上（org.json 会抛 Stub!），
     * 那种环境下回落到等价的本地实现，保证同一份 HTML 生成逻辑在自测里也能跑。
     */
    static String jsStringLiteral(String value) {
        String text = value == null ? "" : value;
        try {
            return JSONObject.quote(text);
        } catch (RuntimeException | LinkageError stubEnvironment) {
            return quoteJsLocally(text);
        }
    }

    private static String quoteJsLocally(String text) {
        StringBuilder out = new StringBuilder(text.length() + 2).append('"');
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (c == '"' || c == '\\') out.append('\\').append(c);
            // '<' 单独转义：即便将来有人放宽 id 校验，也不会拼出提前闭合的 </script>。
            else if (c == '<') out.append("\\u003c");
            else if (c < 0x20 || c == 0x7f) out.append("\\u00")
                    .append(Character.forDigit((c >> 4) & 0xf, 16)).append(Character.forDigit(c & 0xf, 16));
            else out.append(c);
        }
        return out.append('"').toString();
    }

    private static String escape(String value) {
        if (value == null) return "";
        return value.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
                .replace("\"", "&quot;").replace("'", "&#39;");
    }

    private HomePage() {}
}
