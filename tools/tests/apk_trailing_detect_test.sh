#!/usr/bin/env bash
# check_apk_trailing.py 的自证：干净夹具必须 PASS；三种残余形态注入后必须 FAIL。
#   A: 条目之间有空洞（r6 实测形态：G-19 的旧字节被写成 classes.dex 与 classes6.dex 之间的 541,782 B）
#   B: 最后一个条目与中央目录之间残余（r1/r4 形态）
#   C: 中央目录之后残余
# 口径：**夹具自建**，不拿 app/build 里的产物当「正常样本」——r6 实测过构建产物本身就可能带残余，
# 用产物当夹具等于「拿坏样本证明检测器正常」（r6 事故：正常件 570 KB，异常件 1,160,672 B 而旧口径全 PASS）。
# 没有 python3 时诚实 SKIP（exit 2）；本脚本在 gate.sh build 步之后跑，CI 静态门不跑它。
set -uo pipefail
ROOT="$(cd "$(dirname "$0")/../.." && pwd)"
cd "$ROOT"

command -v python3 >/dev/null 2>&1 || { echo "SKIP [APK-TRAILING] 没有 python3"; exit 2; }

TMP=$(mktemp -d); trap 'rm -rf "$TMP"' EXIT

if ! python3 - "$TMP" <<'PY'
import os, struct, sys, zipfile

tmp = sys.argv[1]
clean = os.path.join(tmp, "clean.apk")

# ---- 夹具：两个条目的最小 zip（不依赖 app/build 产物）----
with zipfile.ZipFile(clean, "w", zipfile.ZIP_DEFLATED) as z:
    z.writestr("AndroidManifest.xml", b"<manifest/>" * 50)
    z.writestr("classes.dex", b"dex\n038\0" + b"\x00" * 4000)

data = open(clean, "rb").read()


def cd_entries(blob):
    eocd = blob.rfind(b"PK\x05\x06")
    _, _, _, _, _, _cd_size, cd_off, _clen = struct.unpack("<IHHHHIIH", blob[eocd:eocd + 22])
    out, pos = [], cd_off
    while pos + 46 <= len(blob) and blob[pos:pos + 4] == b"PK\x01\x02":
        name_len, extra_len, comment_len = struct.unpack("<HHH", blob[pos + 28:pos + 34])
        local = struct.unpack("<I", blob[pos + 42:pos + 46])[0]
        out.append((pos, local))
        pos += 46 + name_len + extra_len + comment_len
    return eocd, cd_off, out


def entry_end(blob, local):
    name_len, extra_len = struct.unpack("<HH", blob[local + 26:local + 30])
    comp = struct.unpack("<I", blob[local + 18:local + 22])[0]
    return local + 30 + name_len + extra_len + comp


def insert_at(blob, offset, padding):
    """在 offset 处插入 padding 字节，并修正所有之后的本地头偏移与 CD offset。"""
    eocd, cd_off, entries = cd_entries(blob)
    out = bytearray(blob[:offset] + bytes(padding) + blob[offset:])
    eocd += padding
    cd_off += padding
    for pos, local in entries:
        pos += padding
        if local >= offset:
            struct.pack_into("<I", out, pos + 42, local + padding)
    struct.pack_into("<I", out, eocd + 16, cd_off)
    return bytes(out)


# A: 条目之间开 400 KB 空洞（第二个条目整体后移）
_, _, entries = cd_entries(data)
first_end = entry_end(data, min(local for _, local in entries))
open(os.path.join(tmp, "gap.apk"), "wb").write(insert_at(data, first_end, 400000))

# B: 最后一个条目与中央目录之间残余
last_end = max(entry_end(data, local) for _, local in entries)
open(os.path.join(tmp, "before_cd.apk"), "wb").write(insert_at(data, last_end, 400000))

# C: 中央目录之后残余（EOCD 后追加，不改任何偏移）
open(os.path.join(tmp, "after_cd.apk"), "wb").write(data + bytes(400000))
PY
then
  echo "FAIL [APK-TRAILING-00] 夹具构造失败" >&2; exit 1
fi

python3 tools/check_apk_trailing.py "$TMP/clean.apk" >/dev/null \
  || { echo "FAIL [APK-TRAILING-01] 干净夹具被判成有残余（恒红，无判别力）" >&2; exit 1; }

for case in gap before_cd after_cd; do
  if python3 tools/check_apk_trailing.py "$TMP/$case.apk" >/dev/null 2>&1; then
    echo "FAIL [APK-TRAILING-02] $case 形态注入 400 KB 后检测器仍判 PASS（漏报）" >&2; exit 1
  fi
done

# 真实产物只做信息性检查：它可能本来就是坏的（G-19），不得当作 PASS/FAIL 判据。
APK=${1:-app/build/outputs/apk/debug/app-debug.apk}
if [[ -f $APK ]]; then
  python3 tools/check_apk_trailing.py "$APK" >/dev/null 2>&1 \
    && echo "info: 当前构建产物干净" \
    || echo "info: 当前构建产物带残余（不改变本自证结论；gate.sh build 的 700 KB 断言会拦住）"
fi

echo "APK trailing-residual detector passed (clean PASS / gap FAIL / before_cd FAIL / after_cd FAIL)"
