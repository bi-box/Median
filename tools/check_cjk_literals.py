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


def strip_non_strings(line):
    """把一行里不属于字符串字面量的部分替换成空格，返回剩余的「字符串内容」片段列表。

    处理 // 行注释、'x' 字符常量、\" 转义。块注释由调用方按跨行状态处理。
    """
    out = []
    i, n = 0, len(line)
    in_str = False
    buf = []
    while i < n:
        c = line[i]
        if in_str:
            if c == '\\' and i + 1 < n:
                buf.append(line[i:i + 2]); i += 2; continue
            if c == '"':
                out.append(''.join(buf)); buf = []; in_str = False; i += 1; continue
            buf.append(c); i += 1; continue
        if c == '"':
            in_str = True; i += 1; continue
        if c == "'":  # 字符常量：跳过内容（含 \' 转义）
            i += 1
            while i < n:
                if line[i] == '\\':
                    i += 2; continue
                if line[i] == "'":
                    i += 1; break
                i += 1
            continue
        if c == '/' and i + 1 < n and line[i + 1] == '/':
            break  # 行注释：剩余全跳过
        i += 1
    if in_str:  # 未闭合字符串（不该出现在合法 Java 里）：保守按有内容处理
        out.append(''.join(buf))
    return out


def find_literals(path):
    """返回 [(line_no, literal_content)]：该文件字符串字面量里含 CJK 的条目。"""
    hits = []
    try:
        with open(path, encoding="utf-8", errors="replace") as f:
            lines = f.read().splitlines()
    except OSError as e:
        print("error: 无法读取 %s: %s" % (path, e), file=sys.stderr)
        sys.exit(2)
    in_block = False
    for no, line in enumerate(lines, 1):
        if in_block:
            end = line.find('*/')
            if end < 0:
                continue
            line = line[end + 2:]
            in_block = False
        # 去掉本行内完整闭合的 /* */（跨行块注释开头交由 in_block 处理）
        while True:
            start = line.find('/*')
            if start < 0:
                break
            end = line.find('*/', start + 2)
            if end < 0:
                line = line[:start]
                in_block = True
                break
            line = line[:start] + line[end + 2:]
        for content in strip_non_strings(line):
            if CJK.search(content):
                hits.append((no, content))
    return hits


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
