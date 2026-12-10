#!/usr/bin/env python3
"""apk_size_baseline.json 的唯一合法重算入口（r7 批 1 裁定 §4）。

先干净重建（gradlew clean assembleDebug 或 bash .pi/plans/median-fe-r1/infra/build.sh apk），
再跑本工具：
  python3 tools/apk_size_baseline.py                  # 只打印当前分项（不写）
  python3 tools/apk_size_baseline.py --write          # 重算并写回 apk_size_baseline.json
写回保留原 JSON 的 tol / strings_xml / apk 字段与 _comment 首行结构，更新三个 baseline
数值与 arsc 的 strings_count / chars（2026-12-10 起 arsc 判据按**字符数**而不是条数算，
见 tools/check_apk_size.py 的 docstring），并在 _comment 末尾追加重算时间戳。收口 commit 惯例：
  chore(gate): 重算 APK 体积分项基线
"""
import argparse
import datetime
import json
import re
import struct
import sys

BASELINE = "tools/apk_size_baseline.json"


BODY = re.compile(r"<string\b[^>]*>(.*?)</string>", re.S)


def chars_and_count(strings_xml):
    """返回 (key 条数, values/ + values-en/ 全部 <string> 文本体的字符总数)。"""
    import glob
    import os
    d = os.path.dirname(strings_xml)
    dirs = [d, os.path.join(os.path.dirname(d.rstrip("/")), "values-en")]
    count = 0
    chars = 0
    for one in dirs:
        if not os.path.isdir(one):
            continue
        for f in sorted(glob.glob(os.path.join(one, "*.xml"))):
            with open(f, encoding="utf-8") as fh:
                text = fh.read()
            count += len(re.findall(r'<string\s+name="', text))
            chars += sum(len(m.group(1)) for m in BODY.finditer(text))
    return count, chars


def section_sizes(apk):
    data = open(apk, "rb").read()
    eocd = data.rfind(b"PK\x05\x06")
    if eocd < 0:
        sys.exit("error: 找不到 EOCD（不是 zip/apk？）")
    _, _, _, _, _, _, cd_offset, _ = struct.unpack("<IHHHHIIH", data[eocd:eocd + 22])
    arsc = dex = other = 0
    pos = cd_offset
    while pos + 46 <= len(data) and data[pos:pos + 4] == b"PK\x01\x02":
        name_len, extra_len, comment_len = struct.unpack("<HHH", data[pos + 28:pos + 34])
        csize, _ = struct.unpack("<II", data[pos + 20:pos + 28])
        name = data[pos + 46:pos + 46 + name_len].decode("utf-8", "replace")
        if name == "resources.arsc":
            arsc += csize
        elif name.startswith("classes") and name.endswith(".dex"):
            dex += csize
        else:
            other += csize
        pos += 46 + name_len + extra_len + comment_len
    if pos == cd_offset:
        sys.exit("error: 中央目录解析不出任何条目")
    return {"resources.arsc": arsc, "dex_total": dex, "other": other}


def main():
    ap = argparse.ArgumentParser(description="重算 APK 体积分项基线")
    ap.add_argument('--write', action='store_true', help="写回 apk_size_baseline.json")
    ap.add_argument('--baseline', default=BASELINE)
    args = ap.parse_args()
    try:
        with open(args.baseline, encoding="utf-8") as f:
            doc = json.load(f)
    except (OSError, ValueError) as e:
        sys.exit("error: 读 %s 失败: %s" % (args.baseline, e))
    apk = doc.get("apk", "app/build/outputs/apk/debug/app-debug.apk")
    sizes = section_sizes(apk)
    strings_path = doc.get("strings_xml", "app/src/main/res/values/strings.xml")
    n_strings, n_chars = chars_and_count(strings_path)
    for item, value in sizes.items():
        print("%s: %d B" % (item, value))
    print("strings: %d 条 / %d 字符（values + values-en）" % (n_strings, n_chars))
    if not args.write:
        print("（--write 才写回）")
        return
    doc["baseline"]["resources.arsc"]["baseline"] = sizes["resources.arsc"]
    # 只写 chars：arsc 判据按字符算，strings_count 无消费方（V2 P2-4），留着会误导。
    doc["baseline"]["resources.arsc"].pop("strings_count", None)
    doc["baseline"]["resources.arsc"]["chars"] = n_chars
    doc["baseline"]["dex_total"]["baseline"] = sizes["dex_total"]
    doc["baseline"]["other"]["baseline"] = sizes["other"]
    stamp = datetime.date.today().isoformat()
    comment = [c for c in doc.get("_comment", []) if not c.startswith("    最近重算")]
    comment.append("    最近重算：%s（tools/apk_size_baseline.py --write，apk=%d B）"
                   % (stamp, sum(sizes.values())))
    doc["_comment"] = comment
    with open(args.baseline, "w", encoding="utf-8") as f:
        json.dump(doc, f, ensure_ascii=False, indent=2)
        f.write("\n")
    print("已写回 %s（commit 惯例：chore(gate): 重算 APK 体积分项基线）" % args.baseline)


if __name__ == "__main__":
    main()
