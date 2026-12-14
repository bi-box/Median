#!/usr/bin/env python3
# E-19 判据工具：检测 Java 源码里「字符串字面量中的裸 CJK」。
# 只判字符串字面量：行注释 //、块注释 /* */、字符常量 'x'、\uXXXX 转义都不算；
# 跨行拼接（"a" + 换行 "中文"）按行判，第二行的 "中文" 会被抓出。
# 用法：
#   check_cjk_literals.py --check --allowlist tools/cjk_allowlist.txt --files A.java B.java
#   check_cjk_literals.py --list --files A.java
# 退出码：0 干净 / 1 有未登记字面量 / 2 用法或 allowlist 非法（无理由行）。
import argparse
import re
import sys

# CJK 统一表意文字 + 扩展 A + 兼容表意（含中文标点不在此列；文案核对以汉字为准）
CJK = re.compile(r'[\u3400-\u4dbf\u4e00-\u9fff\uf900-\ufaff]')
STRING = re.compile(r'"((?:[^"\\]|\\.)*)"')
ALLOWLINE = re.compile(r'^(\S+?)(?::(\d+))?\s*#\s*(.+)$')


def find_literals(path):
    """返回 [(line_no, literal_content)]：该文件字符串字面量里含 CJK 的条目。

    单遍字符扫描（2026-12-10 重写）：注释/字符串/字符常量三态在**同一台状态机**里判，
    不再先按行做 `/*` 预切。旧实现在 `intent.setType("*/*")`、`Accept: */*` 这类行上
    会把字符串里的 `/`+`*` 当成块注释开头，此后一直处于 in_block，直到遇到下一个 `*/`
    才恢复——中间整段字符串被跳过（实测 MainActivity 有 4 个区段、87 行含 CJK 的字面量漏判，
    导致 E-19 基线 643 偏小）。字符串里的 `/*`、`*/`、`//` 一律不是注释。
    Java 15 的文本块（三个双引号包裹）按字符串处理。
    """
    hits = []
    try:
        with open(path, encoding="utf-8", errors="replace") as f:
            text = f.read()
    except OSError as e:
        print("error: 无法读取 %s: %s" % (path, e), file=sys.stderr)
        sys.exit(2)
    i, n = 0, len(text)
    line = 1
    buf = []
    in_str = False
    in_textblock = False      # Java 15 文本块：换行不结束字符串，只有 """ 结束
    in_char = False
    in_block = False
    in_line_comment = False
    while i < n:
        c = text[i]
        if c == '\n':
            if in_textblock:
                buf.append('\n')      # 文本块里的换行是内容，不是字符串结束
                line += 1
                i += 1
                continue
            if in_str:            # 未闭合字符串跨行（非法 Java，但保守按有内容处理）
                hits.append((line, ''.join(buf)))
                buf = []
                in_str = False
            in_char = False
            in_line_comment = False
            line += 1
            i += 1
            continue
        if in_line_comment:
            i += 1
            continue
        if in_block:
            if c == '*' and i + 1 < n and text[i + 1] == '/':
                in_block = False
                i += 2
                continue
            i += 1
            continue
        if in_str:
            if c == '\\' and i + 1 < n:
                # 转义：只保留转义序列占位，避免 \u4e2d 被当成汉字
                nxt = text[i + 1]
                if nxt == 'u' and i + 5 < n:   # \uXXXX：不是字面汉字
                    buf.append(' ')
                else:
                    buf.append(nxt)
                i += 2
                continue
            if c == '"':
                if in_textblock:
                    if text.startswith('\"\"\"', i):
                        i += 3
                        in_textblock = False
                    else:
                        buf.append(c)
                        i += 1
                        continue
                elif text.startswith('\"\"\"', i):
                    i += 3
                else:
                    i += 1
                hits.append((line, ''.join(buf)))
                buf = []
                in_str = False
                continue
            buf.append(c)
            i += 1
            continue
        if in_char:
            if c == '\\' and i + 1 < n:
                i += 2
                continue
            if c == "'":
                in_char = False
            i += 1
            continue
        if c == '/' and i + 1 < n:
            if text[i + 1] == '/':
                in_line_comment = True
                i += 2
                continue
            if text[i + 1] == '*':
                in_block = True
                i += 2
                continue
        if c == '"':
            if text.startswith('\"\"\"', i):
                in_str = True
                in_textblock = True
                i += 3
                continue
            in_str = True
            i += 1
            continue
        if c == "'":
            in_char = True
            i += 1
            continue
        i += 1
    if in_str:  # EOF 时仍未闭合：保守按有内容处理
        hits.append((line, ''.join(buf)))
    return [(no, content) for no, content in hits if CJK.search(content)]


def strip_regex_delims(pat):
    """兼容 /regex/ 与 ~regex~ 包裹：剥掉首尾同字符分隔符再 compile。"""
    if len(pat) >= 2 and pat[0] == pat[-1] and pat[0] in '/~':
        return pat[1:-1]
    return pat


def load_allowlist(path):
    """返回 ([(path, line_no|None, regex)], 错误列表)。无理由行视为非法。

    三种形式（优先级：行号 > 正则 > 整文件）：
      path:123      # 理由   —— 冒号后全是数字才当行号
      path:/regex/  # 理由   —— 正则（/…/ 或 ~…~ 包裹均可，也可裸写）
      path          # 理由   —— 整文件登记（无冒号，等价于 regex '.*'）
    """
    rules, errors = [], []
    try:
        with open(path, encoding="utf-8") as f:
            for no, raw in enumerate(f, 1):
                s = raw.strip()
                if not s or s.startswith('#'):
                    continue
                m = ALLOWLINE.match(s)
                if not m:
                    errors.append("%s:%d 无理由注释（格式：path[:line|/regex/] 或 path  # 理由）" % (path, no))
                    continue
                key = m.group(1)
                if m.group(2) is not None:
                    rules.append((key, int(m.group(2)), None))
                elif ':' not in key:  # 整文件登记
                    rules.append((key, None, re.compile('.*')))
                else:
                    rpath, pat = key.split(':', 1)
                    if pat.isdigit():  # 冒号后全是数字才是行号；含数字的正则不会误入此支
                        rules.append((rpath, int(pat), None))
                    else:
                        try:
                            rules.append((rpath, None, re.compile(strip_regex_delims(pat))))
                        except re.error as e:
                            errors.append("%s:%d 正则非法（%s）: %s" % (path, no, pat, e))
    except OSError as e:
        errors.append("无法读取 allowlist %s: %s" % (path, e))
    return rules, errors


def allowed(rules, filepath, line_no, content):
    for rpath, rline, rx in rules:
        if filepath != rpath and not filepath.endswith('/' + rpath):
            continue
        if rline is not None:
            if rline == line_no:
                return True
        elif rx is not None and rx.search(content):
            return True
    return False


def main():
    ap = argparse.ArgumentParser(description="E-19：Java 字符串字面量裸 CJK 检查")
    ap.add_argument('--check', action='store_true', help="有未登记字面量 → exit 1")
    ap.add_argument('--list', action='store_true', help="输出 path:line: 内容")
    ap.add_argument('--files', nargs='+', required=True)
    ap.add_argument('--allowlist')
    args = ap.parse_args()
    if not (args.check or args.list):
        ap.error("需要 --check 或 --list")

    rules = []
    if args.allowlist:
        rules, errors = load_allowlist(args.allowlist)
        for e in errors:
            print("allowlist 非法: " + e, file=sys.stderr)
        if errors:
            sys.exit(2)

    bad = 0
    for path in args.files:
        for no, content in find_literals(path):
            if args.list:
                # 盘点模式只输出 path:line: 内容（V1 P2-2：以前还会再打一行「未登记」，
                # 让盘点输出看起来像报错，容易误读）。是否放行由 --check 判。
                print("%s:%d: %s" % (path, no, content))
                continue
            if not allowed(rules, path, no, content):
                bad += 1
                print("%s:%d: 未登记的中文字面量: %s" % (path, no, content))
    if args.check:
        sys.exit(1 if bad else 0)
    sys.exit(0)


if __name__ == '__main__':
    main()
