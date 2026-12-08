// SPDX-License-Identifier: GPL-3.0-only
// Copyright (C) 2026 Median Browser contributors

package com.xinyv.median;

/**
 * Local "page could not be loaded" screen.
 *
 * <p>Before this existed the WebView's own Chromium error page was the only feedback: English text,
 * no retry, and on an SSL failure nothing at all. This is a locally generated page (no network
 * request) that speaks through the same {@code window.prompt} channel as the start page, so the host
 * can react to its buttons without exposing a JavaScript interface.
 */
final class ErrorPage {

    private ErrorPage() {}

    /** Buttons the page can send back through the prompt channel. */
    static final String ACTION_RETRY = "retry";
    static final String ACTION_BACK = "back";
    static final String ACTION_HOME = "home";
    static final String ACTION_COPY = "copy";

    static String html(String token, boolean dark, String failedUrl, int errorCode, String description,
                       boolean sslFailure) {
        String background = dark ? "#0a0d12" : "#fcfcfd";
        String card = dark ? "#161d2b" : "#ffffff";
        String text = dark ? "#f0f1f3" : "#0a0d12";
        String muted = dark ? "#9ca3af" : "#5f6673";
        String accent = dark ? "#60a5fa" : "#3b82f6";
        String border = dark ? "#2a3446" : "#e5e8ec";
        String danger = dark ? "#f87171" : "#be302a";
        String host = hostOf(failedUrl);
        String title = sslFailure ? "连接不安全" : "无法打开这个网页";
        String reason = sslFailure
                ? "这个网站的安全证书无法验证。为了不把密码或数据交给陌生服务器，Median 已停止加载。"
                : explain(errorCode, description);
        String retry = sslFailure ? "" : "<button id=retry>重试</button>";
        String copy = failedUrl == null || failedUrl.length() == 0 ? "" : "<button id=copy class=secondary>复制网址</button>";

        return "<!doctype html><html><head><meta charset=utf-8>"
                + "<meta name=viewport content='width=device-width,initial-scale=1,viewport-fit=cover'>"
                + "<style>*{box-sizing:border-box}"
                + "body{margin:0;min-height:100vh;display:flex;align-items:center;justify-content:center;padding:28px 20px;"
                + "background:" + background + ";color:" + text + ";font:15px/1.5 system-ui,-apple-system,'Segoe UI',Roboto,sans-serif}"
                + "main{width:100%;max-width:460px}"
                + ".mark{width:56px;height:56px;border-radius:18px;display:grid;place-items:center;margin-bottom:20px;"
                + "background:" + card + ";border:1px solid " + border + ";color:" + (sslFailure ? danger : muted) + ";font-size:26px}"
                + "h1{font-size:23px;line-height:1.25;margin:0 0 10px;font-weight:650}"
                + "p.reason{margin:0 0 18px;color:" + muted + "}"
                + ".host{display:block;margin:0 0 6px;font-weight:600;color:" + text + ";word-break:break-all}"
                + ".meta{color:" + muted + ";font-size:12px;word-break:break-all;margin-bottom:24px}"
                + ".actions{display:grid;gap:10px}"
                + "button{width:100%;border:0;border-radius:16px;padding:14px 16px;font:600 15px system-ui,sans-serif;"
                + "background:" + accent + ";color:#fff}"
                + "button.secondary{background:" + card + ";color:" + text + ";border:1px solid " + border + "}"
                + "button:active{transform:scale(.985)}"
                + "</style></head><body><main>"
                + "<div class=mark>" + (sslFailure ? "&#9888;" : "&#9888;") + "</div>"
                + "<h1>" + escape(title) + "</h1>"
                + "<p class=reason>" + escape(reason) + "</p>"
                + "<span class=host>" + escape(host) + "</span>"
                + "<div class=meta>" + escape(shortUrl(failedUrl)) + (errorCode == 0 ? "" : " · 错误码 " + errorCode) + "</div>"
                + "<div class=actions>" + retry
                + "<button id=back class=secondary>返回上一页</button>"
                + "<button id=home class=secondary>回到主页</button>"
                + copy + "</div></main><script>"
                + "'use strict';var T=" + quote(token) + ";"
                + "function send(a){try{window.prompt(T,a);}catch(e){}}"
                + "var r=document.getElementById('retry');if(r)r.onclick=function(){send('retry');};"
                + "document.getElementById('back').onclick=function(){send('back');};"
                + "document.getElementById('home').onclick=function(){send('home');};"
                + "var c=document.getElementById('copy');if(c)c.onclick=function(){send('copy');};"
                + "</script></body></html>";
    }

    /** Human-readable cause; the Chromium codes are stable public constants. */
    static String explain(int errorCode, String description) {
        switch (errorCode) {
            case android.webkit.WebViewClient.ERROR_HOST_LOOKUP:
                return "找不到这个网站的服务器地址。请检查网址是否拼写正确，或稍后再试。";
            case android.webkit.WebViewClient.ERROR_CONNECT:
                return "无法与服务器建立连接。它可能暂时不可用，或网络正被拦截。";
            case android.webkit.WebViewClient.ERROR_TIMEOUT:
                return "服务器响应时间太长。网络较慢或被限制时会出现这种情况。";
            case android.webkit.WebViewClient.ERROR_IO:
                return "连接在传输过程中中断。";
            case android.webkit.WebViewClient.ERROR_UNSUPPORTED_SCHEME:
                return "这个链接使用的协议不受支持。";
            case android.webkit.WebViewClient.ERROR_REDIRECT_LOOP:
                return "这个网页发生了重定向循环。";
            default:
                break;
        }
        // Chromium's net:: error names arrive through the description field on most providers.
        String detail = description == null ? "" : description.trim();
        if (detail.contains("ERR_INTERNET_DISCONNECTED") || detail.contains("ERR_NAME_NOT_RESOLVED")) {
            return "设备似乎没有可用的网络连接。连上网络后可以重试。";
        }
        if (detail.contains("ERR_CONNECTION_CLOSED") || detail.contains("ERR_CONNECTION_RESET")) {
            return "服务器或中间网络提前关闭了连接。";
        }
        if (detail.contains("ERR_CACHE_MISS")) return "这个页面需要重新请求服务器。";
        return "加载过程中网络请求失败，可能是网络不稳定、网站不可用或被拦截。";
    }

    private static String shortUrl(String url) {
        if (url == null) return "";
        return url.length() <= 160 ? url : url.substring(0, 159) + "…";
    }

    private static String hostOf(String url) {
        try {
            String host = android.net.Uri.parse(url == null ? "" : url).getHost();
            return host == null ? (url == null ? "" : url) : host;
        } catch (RuntimeException ignored) {
            return url == null ? "" : url;
        }
    }

    private static String escape(String value) {
        if (value == null) return "";
        StringBuilder out = new StringBuilder(value.length() + 16);
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            switch (c) {
                case '&': out.append("&amp;"); break;
                case '<': out.append("&lt;"); break;
                case '>': out.append("&gt;"); break;
                case '"': out.append("&quot;"); break;
                case '\'': out.append("&#39;"); break;
                default: out.append(c);
            }
        }
        return out.toString();
    }

    private static String quote(String value) {
        String input = value == null ? "" : value;
        StringBuilder out = new StringBuilder(input.length() + 2).append('"');
        for (int i = 0; i < input.length(); i++) {
            char c = input.charAt(i);
            if (c == '"' || c == '\\') out.append('\\').append(c);
            else if (c == '\n') out.append("\\n");
            else if (c == '\r') out.append("\\r");
            else if (c < 0x20 || c == '\u2028' || c == '\u2029') {
                String hex = Integer.toHexString(c);
                out.append("\\u");
                for (int pad = hex.length(); pad < 4; pad++) out.append('0');
                out.append(hex);
            } else out.append(c);
        }
        return out.append('"').toString();
    }
}
