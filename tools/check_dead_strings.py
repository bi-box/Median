#!/usr/bin/env python3
"""死字符串键检查器（S5）：values/strings.xml 里每个 key 必须至少被引用一次。

引用口径（两者都算，取并集）：
  1. Java 源（app/src/main/java/**，含 JS 模板串/字符串拼接）里的 R.string.<key>；
  2. "<key>" 形式的字符串字面量（覆盖 JS 里 name->key 的间接引用与测试桩）；
  3. app/src/main/AndroidManifest.xml 里的 @string/<key>
     —— 不包含它的话 app_name（只在 Manifest 用）会误报；把 Manifest 算进来源后，
        allowlist 就可以留给「真正的动态引用」例外，而不是给 Manifest 专用 key 开洞。

allowlist（--allowlist）：每行 `key  # 理由`，理由必填（无理由行 → exit 2），# 起注释。
退出码：0 无死键 / 1 有死键或重名 key / 2 用法或文件非法。
注意：strings.xml 完全没有 <string> 条目（空文件/解析失败）按 exit 2 处理，**不得 PASS**
——空资源文件意味着 aapt 阶段就会构建失败，这里宁可诚实报错。
"""
import argparse
import glob
import re
import sys

STRING_LINE = re.compile(r'<string\s+name="([^"]+)"')
ALLOWLINE = re.compile(r'^(\S+)\s*#\s*(.+)$')


def fail(msg):
    print("error: " + msg, file=sys.stderr)
    sys.exit(2)


def load_strings(path):
    """返回 ({key: line_no}, 错误列表)。重名 key 是硬错误（aapt 也会报）。"""
    keys, errors, seen = {}, [], {}
    try:
        with open(path, encoding="utf-8") as f:
            for no, line in enumerate(f, 1):
                m = STRING_LINE.search(line)
                if not m:
                    continue
                name = m.group(1)
                if name in seen:
                    errors.append("重名 key %s：第 %d 行与第 %d 行" % (name, seen[name], no))
                else:
                    seen[name] = no
                keys[name] = no
    except OSError as e:
        fail("无法读取 %s: %s" % (path, e))
    return keys, errors


def load_allowlist(path):
    rules = []
    try:
        with open(path, encoding="utf-8") as f:
            for no, raw in enumerate(f, 1):
                s = raw.strip()
                if not s or s.startswith('#'):
                    continue
                m = ALLOWLINE.match(s)
                if not m:
                    print("allowlist 非法: %s:%d 无理由注释（格式：key  # 理由）" % (path, no),
                          file=sys.stderr)
                    sys.exit(2)
                rules.append(m.group(1))
    except OSError as e:
        fail("无法读取 allowlist %s: %s" % (path, e))
    return rules


def main():
    ap = argparse.ArgumentParser(description="S5：死字符串键检查")
    ap.add_argument('--check', action='store_true', help="有死键 → exit 1")
    ap.add_argument('--strings', default='app/src/main/res/values/strings.xml')
    ap.add_argument('--manifest', default='app/src/main/AndroidManifest.xml')
    ap.add_argument('--java', default='app/src/main/java')
    ap.add_argument('--allowlist', help="key  # 理由 台账")
    args = ap.parse_args()

    keys, errors = load_strings(args.strings)
    for e in errors:
        print("error: " + e, file=sys.stderr)
    if errors:
        sys.exit(2)
    if not keys:
        # 空文件不得 PASS：真源为空说明资源层被意外清空（aapt 必炸），诚实报错。
        fail("%s 里没有 <string> 条目（空资源文件不判 PASS）" % args.strings)

    java_files = glob.glob(args.java + "/**/*.java", recursive=True)
    blob = []
    for path in java_files + [args.manifest]:
        try:
            blob.append(open(path, encoding="utf-8", errors="replace").read())
        except OSError as e:
            fail("无法读取 %s: %s" % (path, e))
    text = "\n".join(blob)

    dead = []
    for key in sorted(keys):
        if "R.string." + key in text or '"%s"' % key in text or "@string/%s" % key in text:
            continue
        dead.append(key)

    allowed = set(load_allowlist(args.allowlist)) if args.allowlist else set()
    unknown = sorted(allowed - set(keys))
    for k in unknown:
        print("allowlist 里的 key 在 %s 不存在: %s" % (args.strings, k), file=sys.stderr)
    if unknown:
        sys.exit(2)

    hits = [k for k in dead if k not in allowed]
    if args.check:
        for k in hits:
            print("死键: %s（%s:%d 无任何引用）" % (k, args.strings, keys[k]))
        print("死键 %d / 总 key %d（allowlist 豁免 %d）"
              % (len(hits), len(keys), len(dead) - len(hits)))
        sys.exit(1 if hits else 0)
    for k in dead:
        print("%s:%d: 死键 %s" % (args.strings, keys[k], k))
    sys.exit(0)


if __name__ == "__main__":
    main()
