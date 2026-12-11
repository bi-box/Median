#!/usr/bin/env bash
# 自证 tools/static_checks.sh 的自动发现自测「真并行、且没少跑」（PLAN-r9 §三.5 / §五 W9-S）。
#
# 判据（三条，都是判据不是口号）：
#   ① 桩计数 4/4：4 个 sleep 1 的桩每个都打印一行 STUB-RAN → 并行没有漏跑；
#   ② 并行墙钟 < 串行墙钟 × 0.75 → 并行确实更快（两组数字都打印出来）；
#   ③ 失败聚合：故意让 1 个桩失败 → 整体返回非 0，且另外 3 个桩仍跑完（失败行逐条可见）。
#
# 走的是**生产同一条并行路径**：STATIC_CHECKS_SELECT_DIR=<桩目录> 只替换「自动发现集合」，
# 并发池 / 每个自测独立 mktemp -d / 失败聚合全是 tools/static_checks.sh 自己的代码；
# 本脚本没有第二份并行逻辑，也没有改生产默认行为（不设该变量时 static_checks 行为逐字不变）。
#
# 反证（判别力）：MAX_JOBS=1 bash tools/tests/static_checks_parallel_selftest.sh → 必须红。
# 并发度取自外部 MAX_JOBS（缺省 4），本脚本不写死它，否则反证入口会被自己的默认值吃掉。
set -uo pipefail
ROOT="$(cd "$(dirname "$0")/../.." && pwd)"
cd "$ROOT"

STUB_DIR="$ROOT/tools/tests/parallel_stub"
JOBS="${MAX_JOBS:-4}"
SELF=tools/static_checks.sh

fail() { echo "FAIL parallel-selftest: $*" >&2; exit 1; }
now_ms() { date +%s%N; }
stub_count() {  # $1=日志：数「真跑过」的桩个数（每个桩打印 STUB-RAN <类名>，去重后计数，重复输出不重复算）
  grep -o 'STUB-RAN StubSleep[A-Za-z]*' "$1" 2>/dev/null | sort -u | wc -l
}

for dep in javac java rg python3; do
  command -v "$dep" >/dev/null 2>&1 || fail "缺依赖 $dep（export JAVA_HOME=<jdk17> 并把 \$JAVA_HOME/bin 放进 PATH）"
done
[[ -d $STUB_DIR ]] || fail "缺桩目录 $STUB_DIR"
[[ -f $SELF ]] || fail "缺 $SELF"

WORK=$(mktemp -d)
trap 'find "$WORK" -depth -delete 2>/dev/null' EXIT
serial_log=$WORK/serial.log
parallel_log=$WORK/parallel.log
fail_log=$WORK/fail.log

run_stubs() {  # $1=输出文件 $2=MAX_JOBS：走生产并行路径跑桩，返回它的退出码
  STATIC_CHECKS_SELECT_DIR="$STUB_DIR" MAX_JOBS="$2" bash "$SELF" >"$1" 2>&1
}

echo "== static_checks 并行自证（桩 $(ls "$STUB_DIR"/*.java | wc -l) 个，每次 sleep 1；并发度 MAX_JOBS=$JOBS）"

tic=$(now_ms); run_stubs "$serial_log" 1; rc_serial=$?; tac=$(now_ms)
serial_ms=$(( (tac - tic) / 1000000 ))
tic=$(now_ms); run_stubs "$parallel_log" "$JOBS"; rc_parallel=$?; tac=$(now_ms)
parallel_ms=$(( (tac - tic) / 1000000 ))
n_serial=$(stub_count "$serial_log")
n_parallel=$(stub_count "$parallel_log")
stubs_total=$(ls "$STUB_DIR"/*.java | wc -l)

echo "串行 MAX_JOBS=1 ：rc=$rc_serial 墙钟 $(awk -v m="$serial_ms" 'BEGIN{printf "%.1f", m/1000}') s 桩 $n_serial/$stubs_total"
echo "并行 MAX_JOBS=$JOBS ：rc=$rc_parallel 墙钟 $(awk -v m="$parallel_ms" 'BEGIN{printf "%.1f", m/1000}') s 桩 $n_parallel/$stubs_total"
grep -E '^== 自动发现自测并行执行|^== 自动发现耗时汇总' "$parallel_log" | sed 's/^/   /'

[[ $rc_serial -eq 0 ]] || fail "串行基线就不是 0（rc=$rc_serial，见 $serial_log）"
[[ $rc_parallel -eq 0 ]] || fail "并行跑桩失败（rc=$rc_parallel，见 $parallel_log）"
[[ $n_serial -eq $stubs_total ]] || fail "串行只跑了 $n_serial/$stubs_total 个桩（基线不可信）"
[[ $n_parallel -eq $stubs_total ]] || fail "并行只跑了 $n_parallel/$stubs_total 个桩（并行把自测漏掉了）"
(( parallel_ms * 4 < serial_ms * 3 )) \
  || fail "并行墙钟比串行快不到 25%（并行 $parallel_ms ms / 串行 $serial_ms ms，MAX_JOBS=$JOBS）"

# 失败聚合：让 StubSleepFour 退出 1，断言整体非 0、其余桩仍跑完、失败行逐条可见。
STATIC_CHECKS_SELFTEST_STUB_FAIL=1 STATIC_CHECKS_SELECT_DIR="$STUB_DIR" MAX_JOBS="$JOBS" \
  bash "$SELF" >"$fail_log" 2>&1
rc_fail=$?
n_fail=$(stub_count "$fail_log")
fail_line=$(grep -m1 '^FAIL  StubSleepFour' "$fail_log" | cut -c1-80)
echo "注入 1 个桩失败：rc=$rc_fail 桩 $n_fail/$stubs_total 失败行「${fail_line:-无}」"
[[ $rc_fail -ne 0 ]] || fail "有桩失败但 static_checks 仍返回 0（失败没聚合上来）"
[[ $n_fail -eq $stubs_total ]] || fail "一个桩失败后只有 $n_fail/$stubs_total 个桩跑完（失败把别的自测带停了）"
grep -q "^FAIL  StubSleepFour" "$fail_log" || fail "失败行不是 \`FAIL  <名> …\` 形态（gate 靠它判红）"
grep -qE '^FAIL \[SELFTEST-AUTO\] 1/' "$fail_log" || fail "缺 SELFTEST-AUTO 聚合行"

# 生产默认行为不变：桩不进自动发现（不带 SelfTest 后缀、只在 SELECT_DIR 指向时才被选中）。
if bash "$SELF" --list 2>/dev/null | grep -q 'StubSleep'; then
  fail "桩混进了生产 --list（自动发现口径被改宽了）"
fi

awk -v s="$serial_ms" -v p="$parallel_ms" -v n="$n_parallel" -v t="$stubs_total" \
  'BEGIN{printf "parallel-selftest passed (serial=%.1fs parallel=%.1fs stubs=%d/%d)\n", s/1000, p/1000, n, t}'
