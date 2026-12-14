#!/usr/bin/env bash
# cjk_literals_selftest.sh — check_cjk_literals.py 判别力自证（E-19 / gate-r6 S3 同源口径）。
# 全绿 = 检查器不是恒绿也不是恒红。任何一项失败 exit 1。
set -u
cd "$(dirname "$0")/../.."
CHK=tools/check_cjk_literals.py
pass=0; fail=0
ok()  { echo "PASS  $*"; pass=$((pass+1)); }
bad() { echo "FAIL  $*"; fail=$((fail+1)); }
td=$(mktemp -d); trap 'rm -rf "$td"' EXIT

printf 'class A { String s = "\xe4\xbd\xa0\xe5\xa5\xbd"; }\n' > "$td/A.java"     # String s = "你好";
printf 'class B { String s = "hello"; }\n' > "$td/B.java"
cat > "$td/C.java" <<'EOF'   # 注释中文/字符常量/跨行拼接/\u 转义
class C { /* 中文 */ // 中文
  char c = '中';
  String s = "a" +
    "中文";
  String t = "\u4e2d\u6587";
}
EOF
printf 'A.java:1  # 台账理由（路径按后缀匹配）\n' > "$td/allow.txt"

# 1 坏样本红
if python3 "$CHK" --check --files "$td/A.java" >/dev/null 2>&1; then
  bad "坏样本（含中文字面量）判绿"
else ok "坏样本红"; fi
# 2 好样本绿
if python3 "$CHK" --check --files "$td/B.java" >/dev/null 2>&1; then
  ok "好样本绿"
else bad "好样本也红（恒红）"; fi
# 3 注释里的中文不误报；字符常量不误报；\uXXXX 转义不误报；跨行拼接第二行要抓出
if python3 "$CHK" --check --files "$td/C.java" >/dev/null 2>&1; then
  bad "注释/字符常量/\\u 转义被误报，或跨行拼接没抓到"
else ok "注释/字符常量/转义不误报，跨行拼接能抓到"; fi
if python3 "$CHK" --list --files "$td/C.java" 2>/dev/null | grep -q 'C.java:4'; then
  ok "--list 定位到跨行拼接第二行（C.java:4）"
else bad "--list 没定位到跨行拼接第二行"; fi
# 4 allowlist 带理由放行（path:line）
if python3 "$CHK" --check --allowlist "$td/allow.txt" --files "$td/A.java" >/dev/null 2>&1; then
  ok "allowlist 带理由放行"
else bad "allowlist 带理由没放行"; fi
# 5 allowlist 不带理由变红（台账非法 → 非零退出）
printf 'A.java:1\n' > "$td/allow_bad.txt"
if python3 "$CHK" --check --allowlist "$td/allow_bad.txt" --files "$td/A.java" >/dev/null 2>&1; then
  bad "allowlist 无理由行未被判非法"
else ok "allowlist 无理由行判非法（红）"; fi
# 6 allowlist regex 放行
printf '%s\n' 'A.java:你+  # 正则理由' > "$td/allow_rx.txt"
if python3 "$CHK" --check --allowlist "$td/allow_rx.txt" --files "$td/A.java" >/dev/null 2>&1; then
  ok "allowlist 正则放行"
else bad "allowlist 正则没放行"; fi

# 7 斜杠包裹正则放行（/…/ 与 ~…~）；不带分隔符的裸正则已由用例 6 覆盖
printf '%s\n' 'A.java:/你+/  # 斜杠正则理由' > "$td/allow_slash.txt"
printf '%s\n' 'A.java:~你+~  # 波浪正则理由' > "$td/allow_wave.txt"
if python3 "$CHK" --check --allowlist "$td/allow_slash.txt" --files "$td/A.java" >/dev/null 2>&1 \
   && python3 "$CHK" --check --allowlist "$td/allow_wave.txt" --files "$td/A.java" >/dev/null 2>&1; then
  ok "斜杠/波浪包裹正则放行"
else bad "斜杠或波浪包裹正则没放行（被当成字面含分隔符）"; fi
# 8 整文件形式放行（path 无冒号）；且只对该文件放行，别的内容仍报
printf '%s\n' 'A.java  # 整文件理由' > "$td/allow_file.txt"
printf 'class D { String s = "\xe4\xb8\x96\xe7\x95\x8c"; }\n' > "$td/D.java"   # "世界"
if python3 "$CHK" --check --allowlist "$td/allow_file.txt" --files "$td/A.java" >/dev/null 2>&1 \
   && ! python3 "$CHK" --check --allowlist "$td/allow_file.txt" --files "$td/D.java" >/dev/null 2>&1; then
  ok "整文件形式放行且不外溢到别的文件"
else bad "整文件形式没放行，或外溢放行了别的文件"; fi
# 9 含数字的正则不被误判为行号（冒号后全是数字才当行号）
printf 'class E { String s = "R6-Seed-2"; String t = "\xe9\xa1\xb5\xe9\x9d\xa2"; }\n' > "$td/E.java"   # "页面"
printf '%s\n' 'E.java:/R6-Seed-\\d+/  # 含数字的正则理由' > "$td/allow_num.txt"
if python3 "$CHK" --check --allowlist "$td/allow_num.txt" --files "$td/E.java" 2>/dev/null | grep -q '未登记'; then
  ok "含数字的正则按正则生效（R6-Seed-2 放行，页面仍报）"
else bad "含数字正则被误判成行号或全文件放行"; fi

# 8 字符串里的 `/*` 不得把后续整段当块注释（2026-12-10 修：旧实现在这里吞掉 87 行）
cat > "$td/D.java" <<'EOF2'
class D {
  void f() { intent.setType("*/*"); }
  String a = "中文一";
  String b = "Accept: */* 中文二";
  String c = "a*/*b 中文三";
}
EOF2
n=$(python3 "$CHK" --list --files "$td/D.java" 2>/dev/null | grep -c 'D.java:')
if [[ $n -eq 3 ]]; then ok "字符串里的 /* 不再吞行（D.java 命中 3 条）"
else bad "字符串里的 /* 仍吞行（D.java 命中 $n 条，应为 3）"; fi
# 9 真块注释里的中文仍不误报；转义 \\u4e2d 不算；字符常量不算
cat > "$td/E.java" <<'EOF2'
class E {
  /* 真块注释 中文 */
  String e = "\u4e2d\u6587";
  char c = '中';
  String s = "唯一中文";
}
EOF2
n=$(python3 "$CHK" --list --files "$td/E.java" 2>/dev/null | grep -c 'E.java:')
if [[ $n -eq 1 ]]; then ok "块注释/\\u 转义/字符常量仍不误报（E.java 命中 1 条）"
else bad "块注释/转义/字符常量误报或漏报（E.java 命中 $n 条，应为 1）"; fi
# 10 `//`/`*/` 出现在字符串里也不算注释
cat > "$td/F.java" <<'EOF2'
class F {
  String a = "// 不是注释 中文一";
  String b = "*/ 也不是 中文二";
}
EOF2
n=$(python3 "$CHK" --list --files "$td/F.java" 2>/dev/null | grep -c 'F.java:')
if [[ $n -eq 2 ]]; then ok "字符串里的 // 与 */ 不算注释（F.java 命中 2 条）"
else bad "字符串里的 // 与 */ 被当注释（F.java 命中 $n 条，应为 2）"; fi

# 11 Java 15 文本块（2026-12-10 V2 P2-2：之前换行就把 in_str 清掉，文本块正文全部漏判）
cat > "$td/G.java" <<'EOF2'
class G {
  String tb = """
     第一行中文
     第二行 "引号" 中文
     """;
  String plain = "普通中文";
}
EOF2
if python3 "$CHK" --list --files "$td/G.java" 2>/dev/null | grep -q '第一行中文'; then ok "文本块正文被抓到"
else bad "文本块正文漏判（换行不该结束字符串）"; fi
n=$(python3 "$CHK" --list --files "$td/G.java" 2>/dev/null | grep -c 'G.java:')
if [[ $n -eq 2 ]]; then ok "文本块 + 普通字符串各 1 条（G.java 命中 2）"
else bad "文本块口径异常（G.java 命中 $n，应为 2）"; fi
# 12 文本块里没有中文时不得误报，且其后的普通字符串仍要抓到
cat > "$td/H.java" <<'EOF2'
class H {
  String tb = """
     no cjk here
     """;
  String after = "后面中文";
}
EOF2
n=$(python3 "$CHK" --list --files "$td/H.java" 2>/dev/null | grep -c 'H.java:')
if [[ $n -eq 1 ]]; then ok "无中文文本块不误报、其后字符串仍抓（H.java 命中 1）"
else bad "文本块后续解析错位（H.java 命中 $n，应为 1）"; fi

echo "---- PASS=$pass FAIL=$fail ----"
[[ $fail -gt 0 ]] && exit 1
exit 0
