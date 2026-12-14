#!/usr/bin/env bash
# HomePage 内联脚本的语法门（V1b REVIEW-r4-b 的 P1：HomePage 的 <script> 此前没有任何语法检查，
# 而 QrScannerPage 的脚本有 `node --check` ⇒ 一段写坏的主页脚本可以让启动页在真机上静默失效）。
#
# 做法：用最小 stub 编译 HomePage + 同包依赖，跑 HomePageHtmlSelfTest 把生成的 <script> 落盘，
# 再 `node --check`。stub 只覆盖自测用到的那几个 API（Bookmark/Engine/JSONObject），
# 不引入任何运行时依赖，CI 与干净 clone 都能跑（不需要 gradle 缓存）。
set -euo pipefail
ROOT="$(cd "$(dirname "$0")/../.." && pwd)"
cd "$ROOT"
JAVA_HOME="${JAVA_HOME:-/home/xuqianhui/android-dev/jdk17}"
JAVAC="$JAVA_HOME/bin/javac"
JAVA="$JAVA_HOME/bin/java"
[[ -x $JAVAC ]] || { echo "FAIL [ENV-02] 缺少 javac: $JAVAC" >&2; exit 1; }
command -v node >/dev/null || { echo "FAIL [ENV-03] 缺少 node" >&2; exit 1; }

TMP="$(mktemp -d)"
trap 'find "$TMP" -depth -delete' EXIT
SRC=app/src/main/java/com/xinyv/median

cp "$SRC/HomePage.java" "$SRC/HomePageConfig.java" "$SRC/LogoMarkup.java" \
   "$SRC/CustomHomeCss.java" "$SRC/CustomHomeHtml.java" "$SRC/UiText.java" "$SRC/ErrorText.java" \
   tools/tests/HomePageHtmlSelfTest.java "$TMP/"

mkdir -p "$TMP/org/json"
cat > "$TMP/org/json/JSONObject.java" <<'JAVA'
package org.json;
/** Minimal stub: the home page only needs literal quoting. */
public class JSONObject {
    public static String quote(String value) {
        StringBuilder out = new StringBuilder(value.length() + 2).append('"');
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            if (c == '"' || c == '\\') out.append('\\').append(c);
            else if (c == '\n') out.append("\\n");
            else if (c < 0x20) out.append(String.format("\\u%04x", (int) c));
            else out.append(c);
        }
        return out.append('"').toString();
    }
}
JAVA

cat > "$TMP/BrowserDataStore.java" <<'JAVA'
package com.xinyv.median;
/** Minimal stub for the self test: only the bookmark shape the home page reads. */
public class BrowserDataStore {
    public static final class Bookmark {
        public final String title;
        public final String url;
        public final long createdAt;
        public Bookmark(String title, String url, long createdAt) {
            this.title = title;
            this.url = url;
            this.createdAt = createdAt;
        }
    }
}
JAVA

cat > "$TMP/SearchEngineStore.java" <<'JAVA'
package com.xinyv.median;
/** Minimal stub for the self test: only the engine shape the home page reads. */
public class SearchEngineStore {
    static boolean isBuiltIn(String id) {
        return "google".equals(id) || "bing".equals(id) || "baidu".equals(id) || "duckduckgo".equals(id);
    }
    public static final class Engine {
        public final String id;
        public final String name;
        public final String template;
        public Engine(String id, String name, String template) {
            this.id = id;
            this.name = name;
            this.template = template;
        }
    }
}
JAVA

"$JAVAC" -encoding UTF-8 --release 17 -d "$TMP/out" $(find "$TMP" -name '*.java') 2>&1 | head -20
"$JAVA" -cp "$TMP/out" com.xinyv.median.HomePageHtmlSelfTest "$TMP/home-script.js" >/dev/null
[[ -s "$TMP/home-script.js" ]] || { echo "FAIL [HOMEPAGE-JS-01] 自测没能导出主页脚本" >&2; exit 1; }
if ! node --check "$TMP/home-script.js" >/dev/null 2>"$TMP/node.err"; then
  echo "FAIL [HOMEPAGE-JS-01] 主页内联脚本语法错误：" >&2
  head -5 "$TMP/node.err" >&2
  exit 1
fi
echo "Home page inline JavaScript syntax passed ($(wc -c < "$TMP/home-script.js") bytes)"
