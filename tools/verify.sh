#!/usr/bin/env bash
set -euo pipefail
ROOT="$(cd "$(dirname "$0")/.." && pwd)"
cd "$ROOT"
bash tools/static_checks.sh
bash gradlew --no-daemon clean lintDebug lintRelease testDebugUnitTest assembleDebug assembleRelease bundleRelease assembleDebugAndroidTest "$@"
# G-19 兜底：AGP 增量打包会把被替换的大 dex 旧字节写成「条目间空洞」（inner_gap，~544 KB），
# 内容正确所以 apksigner/lint 全绿，只有按 zip 结构解析才看得见（见 findings/r5-G19-forensics.md
# 及其勘误）。本步是「产物完整性」门禁，不是构建成功判据：检测器任一残余 > 64 KB 即 FAIL，
# 失败时按 gate.sh build 的同一配方清三处中间件重建一次，仍 FAIL 则让 set -e 直接失败。
# release 产物（build.sh --release / AAB）不在本轮口径内。
APK=app/build/outputs/apk/debug/app-debug.apk
if ! python3 tools/check_apk_trailing.py "$APK"; then
  echo '==> debug APK 带残余载荷，清中间件重建一次'
  rm -rf app/build/outputs/apk/debug app/build/intermediates/dex \
         app/build/intermediates/packaged_manifests app/build/intermediates/merged_manifest
  bash gradlew --no-daemon assembleDebug "$@"
  python3 tools/check_apk_trailing.py "$APK"
fi
sha256sum app/build/outputs/apk/debug/app-debug.apk app/build/outputs/bundle/release/app-release.aab
echo 'Verification passed.'
