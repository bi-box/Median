#!/usr/bin/env bash
# 显式基准入口（G-10）。两个基准测试刻意不入默认门禁（tools/static_checks.sh）：
#   - media_probe_performance.js：宿主侧 JS 耗时对比，数字随机器/负载浮动，做门禁会假红。
#   - rule_compile_benchmark.js：需要一份冻结的历史 AdBlockEngine.java 才有"前后"可比性。
# 用法：
#   bash tools/tests/benchmarks.sh
#   bash tools/tests/benchmarks.sh --media-before OLD_collect_script.js --rule-before OLD_ENGINE.java
set -euo pipefail
ROOT="$(cd "$(dirname "$0")/../.." && pwd)"
cd "$ROOT"

MEDIA_BEFORE=""
RULE_BEFORE=""
while [[ $# -gt 0 ]]; do
  case "$1" in
    --media-before) MEDIA_BEFORE="${2:?--media-before needs a frozen generated collector script}"; shift 2 ;;
    --rule-before) RULE_BEFORE="${2:?--rule-before needs a frozen AdBlockEngine.java path}"; shift 2 ;;
    *) echo "usage: bash tools/tests/benchmarks.sh [--media-before OLD.js] [--rule-before OLD_ENGINE.java]" >&2; exit 2 ;;
  esac
done

# 与 static_checks.sh 一致：JAVA_HOME 未设时退回 PATH 上的 javac/java。
JAVA_BIN="${JAVA_HOME:+$JAVA_HOME/bin/java}"
JAVAC_BIN="${JAVA_HOME:+$JAVA_HOME/bin/javac}"

TMP="$(mktemp -d)"
trap 'find "$TMP" -depth -delete' EXIT
"${JAVAC_BIN:-javac}" -encoding UTF-8 --release 17 -d "$TMP" \
  app/src/main/java/com/xinyv/median/MediaProbeScript.java \
  tools/tests/MediaProbeScriptSelfTest.java
"${JAVA_BIN:-java}" -cp "$TMP" com.xinyv.median.MediaProbeScriptSelfTest install > "$TMP/media-install.js"

echo "== media probe performance =="
if [[ -n "$MEDIA_BEFORE" ]]; then
  node tools/tests/media_probe_performance.js "$MEDIA_BEFORE" "$TMP/media-install.js"
else
  # 没有冻结的旧 collector 时，用当前 collector 自比较：输出的 before/after 是同一份 payload，
  # 只作为吞吐基线（噪声地板），不是回归差值。
  echo "note: no --media-before given, comparing the current collector against itself (baseline only)"
  node tools/tests/media_probe_performance.js "$TMP/media-install.js" "$TMP/media-install.js"
fi

if [[ -n "$RULE_BEFORE" ]]; then
  echo "== rule compile benchmark =="
  node tools/tests/rule_compile_benchmark.js --before "$RULE_BEFORE" --jdk "${JAVA_HOME:-}"
else
  echo "SKIP rule_compile_benchmark (supply --rule-before <frozen AdBlockEngine.java> for a paired run)"
fi
