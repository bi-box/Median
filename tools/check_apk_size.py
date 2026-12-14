#!/usr/bin/env python3
"""APK 分项体积判据（G-19 兜底，替代 gate.sh 里 700 KB 绝对线）。

把 APK 按中央目录 csize 分成三项，与 tools/apk_size_baseline.json 逐项比：
  resources.arsc / dex_total(Σ classes*.dex) / other(其余条目 csize 之和)

判定式（r7 批 1 裁定 + 2026-12-10 二次校准，PLAN-r7 §三.9）：
  resources.arsc:  now <= baseline + max(0, now_chars - chars) * 3.5 * (1 + tol)
      —— arsc 的增长必须由「新增的文案字符数」解释。**按字符而不是按条数**：
         2026-12-10 实测（737 keys/110,564 B 基线 → 1069 keys/163,532 B）每条 key 名义增量
         159 B，但同样 332 条如果文案短就远不到这个数 —— 真正的驱动量是字符总数
         （527 条中文/英文键的实测比值 = 3.286 B/字符 ≈ UTF-16 + 字符串池对齐开销），
         按条数的 90 B/key 模型会把「长文案」判成未解释膨胀（假红）。
         chars = 基线时 values/ + values-en/ 下全部 <string> 文本体的字符总数。
         未解释的 arsc 增长会红，不会被均匀百分比 tol 吸收。
  dex_total/other: now <= baseline * (1 + tol)，tol 0.03。
  体积变小不判红，只打印（收口时用 apk_size_baseline.py --write 重算基线）。

「条目未压缩 / 条目间空洞 / 尾部残余」不在本工具口径内——那是 check_apk_trailing.py 的活，
两者在 gate.sh build / verify.sh 里配套使用。

用法: check_apk_size.py --baseline tools/apk_size_baseline.json [--apk <apk>]
      （--apk 缺省时用 baseline JSON 里的 "apk" 字段）
退出码：0 全部带内 / 1 任一分项超限 / 2 用法或解析错误
"""
import argparse
import glob
import json
import os
import re
import struct
import sys

ARSC_BYTES_PER_CHAR = 3.5  # B / 新增文案字符（实测 3.286，取 3.5 留余量；见模块 docstring）


def section_sizes(apk):
    """按中央目录把 csize 分成 (arsc, dex_total, other)。"""
    data = open(apk, "rb").read()
    eocd = data.rfind(b"PK\x05\x06")
    if eocd < 0:
        raise ValueError("找不到 EOCD（不是 zip/apk？）")
    _, _, _, _, _, _, cd_offset, _ = struct.unpack("<IHHHHIIH", data[eocd:eocd + 22])
    arsc = dex = other = 0
    pos = cd_offset
    while pos + 46 <= len(data) and data[pos:pos + 4] == b"PK\x01\x02":
        name_len, extra_len, comment_len = struct.unpack("<HHH", data[pos + 28:pos + 34])
        csize, _usize = struct.unpack("<II", data[pos + 20:pos + 28])
        name = data[pos + 46:pos + 46 + name_len].decode("utf-8", "replace")
        if name == "resources.arsc":
            arsc += csize
        elif name.startswith("classes") and name.endswith(".dex"):
            dex += csize
        else:
            other += csize
        pos += 46 + name_len + extra_len + comment_len
    if pos == cd_offset:
        raise ValueError("中央目录解析不出任何条目")
    return {"resources.arsc": arsc, "dex_total": dex, "other": other}


BODY = re.compile(r"<string\b[^>]*>(.*?)</string>", re.S)


def chars_count(path):
    """日 values/ 与 values-en/ 下全部 <string> 文本体的字符总数（基线 char 数的唯一口径）。"""
    if not os.path.isdir(path):
        dirs = [path]
    else:
        dirs = [path, os.path.join(os.path.dirname(path.rstrip("/")), "values-en")]
    total = 0
    for d in dirs:
        if not os.path.isdir(d):
            continue
        for f in sorted(glob.glob(os.path.join(d, "*.xml"))):
            with open(f, encoding="utf-8") as fh:
                total += sum(len(m.group(1)) for m in BODY.finditer(fh.read()))
    return total


def main():
    ap = argparse.ArgumentParser(description="APK 分项体积判据")
    ap.add_argument("--baseline", required=True, help="apk_size_baseline.json")
    ap.add_argument("--apk", help="待检 APK（缺省用 baseline 里的 apk 字段）")
    args = ap.parse_args()
    try:
        with open(args.baseline, encoding="utf-8") as f:
            doc = json.load(f)
    except (OSError, ValueError) as e:
        print("error: 读 baseline 失败: %s" % e, file=sys.stderr)
        return 2
    apk = args.apk or doc.get("apk")
    if not apk:
        print("error: baseline 里没有 apk 字段，也没给 --apk", file=sys.stderr)
        return 2
    try:
        now = section_sizes(apk)
    except (OSError, ValueError) as e:
        print("error: %s: %s" % (apk, e), file=sys.stderr)
        return 2
    strings_dir = doc.get("strings_dir") or os.path.dirname(doc.get("strings_xml", "app/src/main/res/values/strings.xml"))
    now_chars = chars_count(strings_dir)
    base_chars = doc["baseline"]["resources.arsc"].get("chars", now_chars)

    bad = 0
    for item, spec in doc["baseline"].items():
        base, tol = spec["baseline"], spec["tol"]
        n = now.get(item, 0)
        if item == "resources.arsc":
            # 增长必须由新增文案字符解释；tol 只放大「已解释」部分，baseline 本身严格比对
            # （把 baseline 改小 1 B 也要红——r7 批 1 裁定 §3）
            explained = int(max(0, now_chars - base_chars) * ARSC_BYTES_PER_CHAR)
            limit = base + int(explained * (1 + tol))
            note = "（文案 %d 字符，delta %+d，已解释增长 %d B）" % (
                now_chars, now_chars - base_chars, explained)
        else:
            limit = base * (1 + tol)
            note = ""
        if n > limit:
            print("FAIL %s: %d B > %d B（baseline %d × 判定式%s）" % (item, n, limit, base, note))
            bad = 1
        elif n < base:
            print("info %s: %d B < baseline %d B（变小不判红，收口时 tools/apk_size_baseline.py --write 重算）"
                  % (item, n, base))
        else:
            print("PASS %s: %d B ≤ %d B（余量 %d B）%s" % (item, n, limit, limit - n, note))
    if bad:
        print("提示：strings.xml 有意增长后，用 python3 tools/apk_size_baseline.py --write 重算基线",
              file=sys.stderr)
    return bad


if __name__ == "__main__":
    sys.exit(main())
