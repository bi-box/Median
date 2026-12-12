#!/usr/bin/env bash
# 自证 tools/static_checks.sh 的三条执行路径都「真并行、没少跑、各跑在自己的目录里」
# （PLAN-r9 §三.5 的自动发现 → PLAN-r10 §三.5/§五 W10-S 方案 B：手写块 + node 夹具也并行）。
#
# 三条路径（走的是**生产同一份调度器** schedule_jobs，本脚本里没有第二份并行逻辑）：
#   auto = 自动发现自测（STATIC_CHECKS_SELECT_DIR）
#   hand = 手写 javac+java 块 30 组（STATIC_CHECKS_HAND_STUB_DIR）
#   node = node 行为夹具 15 个（STATIC_CHECKS_NODE_STUB_DIR）
#
# 每条路径的判据（缺一条即红）：
#   ① 桩计数全绿：每个桩都打印一行 STUB-RAN → 并行没漏跑（去重计数 = 桩个数）；
#   ② 独立临时目录：每个桩打印的 STUB-TMP 去重后 = 桩个数 → 不是共用固定目录；
#   ③ **执行区间相交**（结构证据，不再拿墙钟做判据 —— 同机其它 lane 在编译时墙钟不稳）：
#      每个桩把自己的 [开始毫秒, 结束毫秒] 写进日志，扫描线算最大重叠层数；
#      并行跑必须最大重叠 ≥ 2，串行（MAX_JOBS=1）基线必须 = 1；墙钟只打印。
#   ④ 失败聚合：注入 1 个桩失败 → 整体返回非 0，其余桩仍跑完，`FAIL  <名>` 与 `FAIL [<聚合 ID>] 1/n` 逐条可见。
#
# 成功时最后一行是 `parallel-selftest passed (paths=3/3 …)`；gate-r10.sh 的 S3b 按 `paths=3/3` 判绿。
#
# 反证（判别力）：`MAX_JOBS=1 bash tools/tests/static_checks_parallel_selftest.sh` → 必须红（gate S3c 就这么跑）。
# 单独反证某条路径：`--path auto|hand|node`（此时最后一行是 paths=1/3）。
# 并发度取自外部 MAX_JOBS（缺省 4），本脚本不写死它，否则反证入口会被自己的默认值吃掉。
set -uo pipefail
ROOT="$(cd "$(dirname "$0")/../.." && pwd)"
cd "$ROOT"

STUB_DIR="$ROOT/tools/tests/parallel_stub"
JOBS="${MAX_JOBS:-4}"
SELF="${STATIC_CHECKS_SELF:-tools/static_checks.sh}"   # 缺省验生产脚本；原子替换前用它指向候选 .new（PLAN-r10 §三.5）
ALL_PATHS=(auto hand node)

fail() { echo "FAIL parallel-selftest: $*" >&2; exit 1; }
now_ms() { date +%s%N; }
ms_s() { awk -v m="$1" 'BEGIN{printf "%.1f", m/1000}'; }
# 数「真跑过」的桩个数（每个桩打印 STUB-RAN <名>，去重后计数，重复输出不重复算）
stub_count() { grep -oE 'STUB-RAN [A-Za-z0-9]+' "$1" 2>/dev/null | sort -u | wc -l; }
# 数「不同的作业临时目录」个数（调度器把每个作业的 mktemp -d 导出成 TMP，桩再打出来）
tmp_count() { grep -oE 'STUB-TMP [^ ]+' "$1" 2>/dev/null | sort -u | wc -l; }
# 结构证据：每个桩把自己的 [开始毫秒, 结束毫秒] 写进 $STATIC_CHECKS_STUB_SPAN_LOG。
# max_concurrent = 扫描线最大重叠层数（同一毫秒内先算结束再算开始 ⇒ 首尾相接不算重叠）。
span_count() { awk 'NF==3' "$1" 2>/dev/null | wc -l; }
max_concurrent() {
  awk 'NF==3 {print $2, 1; print $3, -1}' "$1" 2>/dev/null \
    | sort -k1,1n -k2,2n \
    | awk '{c += $2; if (c > m) m = c} END {print m + 0}'
}

PATH_LABEL_auto="自动发现自测"
PATH_LABEL_hand="手写 javac+java 块"
PATH_LABEL_node="node 行为夹具"
# 三条路径的表头（打印的是实际并发度，不是配置值）：自动发现那条是 r9 的原文（内测与标签间无空格）
PATH_MARKER_auto="== 自动发现自测并行执行：并发度 MAX_JOBS="
PATH_MARKER_hand="== 手写 javac+java 块 并行执行：并发度 MAX_JOBS="
PATH_MARKER_node="== node 行为夹具 并行执行：并发度 MAX_JOBS="
PATH_TAG_auto=SELFTEST-AUTO
PATH_TAG_hand=SELFTEST-HAND
PATH_TAG_node=SELFTEST-NODE
PATH_FAILSTUB_auto=StubSleepFour
PATH_FAILSTUB_hand=StubSleepFour
PATH_FAILSTUB_node=StubNodeSleepFour

stub_dir_for() {  # $1=路径 → 桩目录
  case $1 in
  auto | hand) echo "$STUB_DIR" ;;
  node) echo "$STUB_DIR/node" ;;
  *) fail "未知路径 $1" ;;
  esac
}
stub_files_for() {  # $1=路径 → 桩文件清单（用来数个数）
  local d
  d=$(stub_dir_for "$1")
  case $1 in
  node) ls "$d"/*.js 2>/dev/null ;;
  *) ls "$d"/*.java 2>/dev/null ;;
  esac
}
run_path() {  # $1=路径 $2=MAX_JOBS $3=日志 $4=区间日志 → static_checks 的退出码
  local d
  d=$(stub_dir_for "$1")
  case $1 in
  auto) STATIC_CHECKS_STUB_SPAN_LOG="$4" STATIC_CHECKS_SELECT_DIR="$d" MAX_JOBS="$2" bash "$SELF" >"$3" 2>&1 ;;
  hand) STATIC_CHECKS_STUB_SPAN_LOG="$4" STATIC_CHECKS_HAND_STUB_DIR="$d" MAX_JOBS="$2" bash "$SELF" >"$3" 2>&1 ;;
  node) STATIC_CHECKS_STUB_SPAN_LOG="$4" STATIC_CHECKS_NODE_STUB_DIR="$d" MAX_JOBS="$2" bash "$SELF" >"$3" 2>&1 ;;
  esac
}
run_path_fail() {  # $1=路径 $2=MAX_JOBS $3=日志 $4=区间日志：注入 1 个桩失败 → 退出码
  local d
  d=$(stub_dir_for "$1")
  case $1 in
  auto) STATIC_CHECKS_STUB_SPAN_LOG="$4" STATIC_CHECKS_SELFTEST_STUB_FAIL=1 STATIC_CHECKS_SELECT_DIR="$d" MAX_JOBS="$2" bash "$SELF" >"$3" 2>&1 ;;
  hand) STATIC_CHECKS_STUB_SPAN_LOG="$4" STATIC_CHECKS_SELFTEST_STUB_FAIL=1 STATIC_CHECKS_HAND_STUB_DIR="$d" MAX_JOBS="$2" bash "$SELF" >"$3" 2>&1 ;;
  node) STATIC_CHECKS_STUB_SPAN_LOG="$4" STATIC_CHECKS_SELFTEST_STUB_FAIL=1 STATIC_CHECKS_NODE_STUB_DIR="$d" MAX_JOBS="$2" bash "$SELF" >"$3" 2>&1 ;;
  esac
}

for dep in javac java node rg python3; do
  command -v "$dep" >/dev/null 2>&1 || fail "缺依赖 $dep（export JAVA_HOME=<jdk17> 并把 \$JAVA_HOME/bin 放进 PATH）"
done
[[ -d $STUB_DIR ]] || fail "缺桩目录 $STUB_DIR"
[[ -f $SELF ]] || fail "缺 $SELF"

PATHS=("${ALL_PATHS[@]}")
if [[ ${1:-} == --path ]]; then
  case ${2:-} in
  auto | hand | node) PATHS=("$2") ;;
  *) fail "usage: $0 [--path auto|hand|node]" ;;
  esac
elif [[ -n ${1:-} ]]; then
  fail "usage: $0 [--path auto|hand|node]"
fi

WORK=$(mktemp -d)
trap 'find "$WORK" -depth -delete 2>/dev/null' EXIT

echo "== static_checks 并行自证（三路径：自动发现 / 手写块 / node 夹具；并发度 MAX_JOBS=$JOBS）"

summary=()
verified=0
for path in "${PATHS[@]}"; do
  label_var=PATH_LABEL_$path; label=${!label_var}
  marker_var=PATH_MARKER_$path; marker=${!marker_var}
  tag_var=PATH_TAG_$path; tag=${!tag_var}
  fstub_var=PATH_FAILSTUB_$path; fstub=${!fstub_var}
  mapfile -t files < <(stub_files_for "$path")
  total=${#files[@]}
  [[ $total -gt 0 ]] || fail "[$path] 桩目录里没有桩（$(stub_dir_for "$path")）"
  serial_log=$WORK/$path-serial.log
  parallel_log=$WORK/$path-parallel.log
  fail_log=$WORK/$path-fail.log
  serial_span=$WORK/$path-serial.span
  parallel_span=$WORK/$path-parallel.span
  fail_span=$WORK/$path-fail.span

  echo "-- 路径 $path（$label）：桩 $total 个，每次 sleep 1"
  tic=$(now_ms); run_path "$path" 1 "$serial_log" "$serial_span"; rc_serial=$?; tac=$(now_ms)
  serial_ms=$(( (tac - tic) / 1000000 ))
  tic=$(now_ms); run_path "$path" "$JOBS" "$parallel_log" "$parallel_span"; rc_parallel=$?; tac=$(now_ms)
  parallel_ms=$(( (tac - tic) / 1000000 ))
  n_serial=$(stub_count "$serial_log")
  n_parallel=$(stub_count "$parallel_log")
  d_serial=$(tmp_count "$serial_log")
  d_parallel=$(tmp_count "$parallel_log")
  s_serial=$(span_count "$serial_span")
  s_parallel=$(span_count "$parallel_span")
  c_serial=$(max_concurrent "$serial_span")
  c_parallel=$(max_concurrent "$parallel_span")

  # 墙钟只打印、不判（宿主侧并发时不稳）；判据看下面的区间重叠。
  echo "   串行 MAX_JOBS=1    ：rc=$rc_serial 桩 $n_serial/$total 独立目录 $d_serial 区间 $s_serial/$total 最大重叠 $c_serial 墙钟 $(ms_s "$serial_ms") s（墙钟只打印）"
  echo "   并行 MAX_JOBS=$JOBS ：rc=$rc_parallel 桩 $n_parallel/$total 独立目录 $d_parallel 区间 $s_parallel/$total 最大重叠 $c_parallel 墙钟 $(ms_s "$parallel_ms") s（墙钟只打印）"
  grep -F -- "$marker" "$parallel_log" | sed 's/^/     /'
  grep -E '^== .*耗时汇总' "$parallel_log" | sed 's/^/     /'

  [[ $rc_serial -eq 0 ]] || fail "[$path] 串行基线就不是 0（rc=$rc_serial，见 $serial_log）"
  [[ $rc_parallel -eq 0 ]] || fail "[$path] 并行跑桩失败（rc=$rc_parallel，见 $parallel_log）"
  grep -qF -- "$marker" "$parallel_log" \
    || fail "[$path] 并行日志里没有本路径的表头（生产路径没被走到）：$marker"
  [[ $n_serial -eq $total ]] || fail "[$path] 串行只跑了 $n_serial/$total 个桩（基线不可信）"
  [[ $n_parallel -eq $total ]] || fail "[$path] 并行只跑了 $n_parallel/$total 个桩（并行把作业漏掉了）"
  [[ $d_parallel -eq $total ]] || fail "[$path] 并行只有 $d_parallel/$total 个不同临时目录（作业在共用目录，不能并行）"
  [[ $s_serial -eq $total && $s_parallel -eq $total ]] \
    || fail "[$path] 区间记录不全（串行 $s_serial/$total，并行 $s_parallel/$total；桩没写 $STATIC_CHECKS_STUB_SPAN_LOG）"
  # 结构性判据（不依赖墙钟，同机别的 lane 在编译也不影响）：执行区间真的重叠 ⇒ 真的同时在跑。
  [[ $c_serial -eq 1 ]] || fail "[$path] 串行 MAX_JOBS=1 时最大重叠是 $c_serial（串行基线不可信：区间就不该重叠）"
  [[ $c_parallel -ge 2 ]] || fail "[$path] 并行时执行区间零重叠（最大重叠 $c_parallel，MAX_JOBS=$JOBS）：作业实际在串行跑"

  # 失败聚合：注入 1 个桩失败，断言整体非 0、其余桩仍跑完、失败行与聚合行逐条可见。
  tic=$(now_ms); run_path_fail "$path" "$JOBS" "$fail_log" "$fail_span"; rc_fail=$?; tac=$(now_ms)
  n_fail=$(stub_count "$fail_log")
  fail_line=$(grep -m1 "^FAIL  $fstub" "$fail_log" | cut -c1-80)
  agg_line=$(grep -m1 "^FAIL \[$tag\] 1/" "$fail_log" | cut -c1-80)
  echo "   注入 1 个桩失败    ：rc=$rc_fail 桩 $n_fail/$total 最大重叠 $(max_concurrent "$fail_span") 墙钟 $(ms_s $(( (tac - tic) / 1000000 ))) s 失败行「${fail_line:-无}」聚合行「${agg_line:-无}」"
  [[ $rc_fail -ne 0 ]] || fail "[$path] 有桩失败但 static_checks 仍返回 0（失败没聚合上来）"
  [[ $n_fail -eq $total ]] || fail "[$path] 一个桩失败后只有 $n_fail/$total 个桩跑完（失败把别的作业带停了）"
  grep -q "^FAIL  $fstub" "$fail_log" || fail "[$path] 失败行不是 \`FAIL  <名> …\` 形态（gate 靠它判红）"
  grep -qE "^FAIL \[$tag\] 1/" "$fail_log" || fail "[$path] 缺 $tag 聚合行"

  summary+=("$path=重叠$c_parallel/$total")
  verified=$((verified + 1))
done

# 生产默认行为不变：桩不进自动发现集合（不带 SelfTest 后缀，且 node 桩不在 tools/tests/*.js 夹具面里）。
if bash "$SELF" --list 2>/dev/null | grep -qE 'StubSleep|StubNodeSleep'; then
  fail "桩混进了生产 --list（自动发现口径被改宽了）"
fi

echo "parallel-selftest passed (paths=$verified/${#ALL_PATHS[@]} ${summary[*]} MAX_JOBS=$JOBS)"
