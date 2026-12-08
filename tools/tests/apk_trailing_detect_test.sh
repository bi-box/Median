#!/usr/bin/env bash
# check_apk_trailing.py 的自证：正常 APK 必须 PASS，人工注入 400 KB 残余必须 FAIL。
# 没有 APK 时诚实 SKIP（exit 2）——本脚本在 gate.sh build 步之后跑，CI 静态门不跑它。
set -uo pipefail
ROOT="$(cd "$(dirname "$0")/../.." && pwd)"
cd "$ROOT"
APK=${1:-app/build/outputs/apk/debug/app-debug.apk}
[[ -f $APK ]] || { echo "SKIP [APK-TRAILING] 没有 $APK"; exit 2; }

if ! python3 tools/check_apk_trailing.py "$APK" >/dev/null; then
  echo "FAIL [APK-TRAILING-01] 正常 APK 被判成有残余" >&2; exit 1
fi

TMP=$(mktemp -d); trap 'rm -rf "$TMP"' EXIT
python3 - "$APK" "$TMP/injected.apk" <<'PY'
import struct, sys
src, dst = sys.argv[1], sys.argv[2]
data = open(src, "rb").read()
eocd = data.rfind(b"PK\x05\x06")
_, _, _, _, _, _cd_size, cd_off, _clen = struct.unpack("<IHHHHIIH", data[eocd:eocd + 22])
out = bytearray(data[:cd_off] + bytes(400000) + data[cd_off:])
# 残留真实形态是「旧条目字节留在最后一个条目与中央目录之间」，CD offset 正确指向新位置。
struct.pack_into("<I", out, eocd + 400000 + 16, cd_off + 400000)
open(dst, "wb").write(bytes(out))
PY
if python3 tools/check_apk_trailing.py "$TMP/injected.apk" >/dev/null 2>&1; then
  echo "FAIL [APK-TRAILING-02] 注入 400 KB 残余后检测器仍判 PASS（零判别力）" >&2; exit 1
fi
echo "APK trailing-residual detector passed (normal PASS / 400 KB residual FAIL)"
