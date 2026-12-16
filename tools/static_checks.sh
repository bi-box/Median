#!/usr/bin/env bash
set -euo pipefail
ROOT="$(cd "$(dirname "$0")/.." && pwd)"
cd "$ROOT"

# ---- 临时目录记账（r9/W9-S）---------------------------------------------------
# 并行后临时目录从「1 个」变成「每个自测 1 个」，逐个写 `trap ... EXIT` 会互相覆盖（只剩最后一个生效），
# 所以统一登记到一个数组，EXIT 时一次性清掉。find 对文件路径同样有效（SELFTEST_TIMINGS 也走这里）。
CLEANUP_PATHS=()
cleanup_paths() {
  local p
  for p in "${CLEANUP_PATHS[@]}"; do
    [[ -n $p && -e $p ]] && find "$p" -depth -delete 2>/dev/null
  done
  return 0
}
trap cleanup_paths EXIT

# ---- 模式（r8/W8-G 契约：PLAN-r8 §三.5）---------------------------------------
# 默认 = 全套断言；--list = 只打印将运行的步骤（含每个 SelfTest 的覆盖入口）不跑断言；
# --only <SelfTest> = 只编译+运行该自测（走下方通用路径）。未知参数 exit 2。
# r9/W9-S：自动发现的那批自测改成**并行执行**（每个自测独立 mktemp -d、失败逐条聚合）；
# 覆盖面与 `--list`/`--only` 语义逐字不变，并发度 `MAX_JOBS` 可覆盖（缺省 min(nproc,8)）。
# r10/W10-S 方案 B：手写 javac+java 块（30 组）与 node 夹具（15 个）也改成并行执行 —— 三条路径共用
# 同一个调度器 schedule_jobs，「每条作业独立 mktemp -d + 失败逐条聚合 + MAX_JOBS 可覆盖 + 打印实际并发度」
# 四条性质对三条路径一致；覆盖面与 `--list`/`--only` 语义仍然逐字不变。
# 自证见 tools/tests/static_checks_parallel_selftest.sh（三路径各一组桩，MAX_JOBS=1 必红）。
SELFTEST_SRC_DIR=app/src/main/java/com/xinyv/median
MODE=run
ONLY_SELFTEST=""
SELFTEST_SELECT_DIR="${STATIC_CHECKS_SELECT_DIR:-}"
# 内部开关（仅自证用，生产默认不设）：把手写块 / node 夹具的作业集合换成桩目录，其余路径不受影响。
SELFTEST_HAND_STUB_DIR="${STATIC_CHECKS_HAND_STUB_DIR:-}"
SELFTEST_NODE_STUB_DIR="${STATIC_CHECKS_NODE_STUB_DIR:-}"
CPUS=$(nproc 2>/dev/null || getconf _NPROCESSORS_ONLN 2>/dev/null || echo 4)
[[ $CPUS =~ ^[1-9][0-9]*$ ]] || CPUS=4
MAX_JOBS="${MAX_JOBS:-$(( CPUS < 8 ? CPUS : 8 ))}"
if ! [[ $MAX_JOBS =~ ^[1-9][0-9]*$ ]]; then
  echo "MAX_JOBS 必须是正整数（收到 MAX_JOBS=$MAX_JOBS）" >&2; exit 2
fi
selftests() {  # 全部自测名（不含 .java），按名排序
  if [[ -n $SELFTEST_SELECT_DIR ]]; then  # 自证入口：只跑桩目录里的类（生产默认不走这条分支）
    ls "$SELFTEST_SELECT_DIR"/*.java 2>/dev/null | xargs -r -n1 basename | sed 's/\.java$//' | sort
    return
  fi
  ls tools/tests/*SelfTest.java 2>/dev/null | xargs -r -n1 basename | sed 's/\.java$//' | sort
}
selftest_source_path() {  # $1=自测名 → 源码路径（生产= tools/tests/<名>.java；自证= 桩目录）
  local name=$1
  if [[ -f tools/tests/$name.java ]]; then echo "tools/tests/$name.java"; return 0; fi
  if [[ -n $SELFTEST_SELECT_DIR && -f $SELFTEST_SELECT_DIR/$name.java ]]; then
    echo "$SELFTEST_SELECT_DIR/$name.java"; return 0
  fi
  return 1
}
invoked_harnesses() {  # 本脚本转调的 node/bash 夹具（它们内部编译+运行某些 SelfTest）
  grep -oE '(^|[[:space:]])(node|bash)[[:space:]]+tools/tests/[A-Za-z0-9_.-]+' "$0" \
    | grep -oE 'tools/tests/[A-Za-z0-9_.-]+' | sort -u
}
selftest_known_broken() {  # $1=自测名 → 已知失效原因（空串=不是已知失效）
  # 只放「自动发现新暴露出来的、修它不在本 lane 文件面的」夹具；每条必须写清为什么，
  # 且只降级成 SKIP（显式打印、可见），绝不静默不跑。
  case ${1:-} in
  esac
}
selftest_runner() {  # $1=自测名 → 覆盖它的入口（本脚本手写块 / node-bash 夹具 / auto 通用路径）
  local name=$1 harness
  if grep -q "tools/tests/$name.java" "$0"; then echo "static_checks(手写块)"; return; fi
  while read -r harness; do
    [[ -f $harness ]] || continue
    if grep -q -- "$name" "$harness"; then echo "$harness"; return; fi
  done <<< "$(invoked_harnesses)"
  if [[ -n $(selftest_known_broken "$name") ]]; then echo "auto(自动发现·已知失效)"; return; fi
  echo "auto(自动发现)"
}

case "${1:-}" in
  "") ;;
  --list) MODE=list ;;
  --only)
    MODE=only; ONLY_SELFTEST="${2:-}"
    if [[ -z $ONLY_SELFTEST ]]; then
      echo "usage: tools/static_checks.sh [--list | --only <SelfTest>]" >&2; exit 2
    fi
    # G1b：`grep -q` 命中即退 → 上游 `selftests` 收 SIGPIPE(141)，pipefail 下会把合法输入判成失败。
    # `grep -c` 读完全部输入，判定语义不变（0 行匹配 ⇒ 非 0）。
    if ! selftests | grep -cx -- "$ONLY_SELFTEST" >/dev/null; then
      echo "unknown SelfTest: $ONLY_SELFTEST（tools/static_checks.sh --list 看全量）" >&2; exit 2
    fi
    ;;
  *) echo "usage: tools/static_checks.sh [--list | --only <SelfTest>]" >&2; exit 2 ;;
esac

# r9/W9-S 自证入口（内部开关，生产默认不设）：STATIC_CHECKS_SELECT_DIR=<桩目录> 把「自动发现集合」
# 换成该目录下的类，并只跑并行执行那一段 —— 让 tools/tests/static_checks_parallel_selftest.sh 断言的
# 是**生产同一条并行路径**，不是自证脚本里另写一份并行逻辑。不设该变量时行为逐字不变。
if [[ -n $SELFTEST_SELECT_DIR ]]; then
  [[ -d $SELFTEST_SELECT_DIR ]] || { echo "STATIC_CHECKS_SELECT_DIR 不是目录：$SELFTEST_SELECT_DIR" >&2; exit 2; }
  if [[ $MODE == run ]]; then MODE=selftests-only; fi
fi
# r10/W10-S 自证入口（同一条纪律）：手写块 / node 夹具各有一个桩目录开关，只与本路径隔离，
# 走的是生产同一条 run_fixed_jobs → schedule_jobs（不复制并行逻辑、不改生产缺省行为）。
if [[ -n $SELFTEST_HAND_STUB_DIR ]]; then
  [[ -d $SELFTEST_HAND_STUB_DIR ]] || { echo "STATIC_CHECKS_HAND_STUB_DIR 不是目录：$SELFTEST_HAND_STUB_DIR" >&2; exit 2; }
  if [[ $MODE == run ]]; then MODE=hand-only; fi
fi
if [[ -n $SELFTEST_NODE_STUB_DIR ]]; then
  [[ -d $SELFTEST_NODE_STUB_DIR ]] || { echo "STATIC_CHECKS_NODE_STUB_DIR 不是目录：$SELFTEST_NODE_STUB_DIR" >&2; exit 2; }
  if [[ $MODE == run ]]; then MODE=node-only; fi
fi

# 依赖缺失要立刻说清楚：曾出现过在无 ripgrep 的环境里跑出 200 条
# 「missing pattern」假红（ANDROID CI 曾因此失败却看不出是缺 rg）。
for dep in rg python3; do
  command -v "$dep" >/dev/null 2>&1 || { echo "FAIL [ENV-01] 缺少依赖 $dep（先装：apt-get install -y ripgrep）" >&2; exit 1; }
done

# ---- 门禁断言分类工具（G-04/G-05） -------------------------------------------
# 每条断言都带一个可读 ID；任何一条失败都会打印 ID + 文件 + 缺失内容，不再静默退出。
# GATE_STRICT=1 时连“实现快照”一起校验；默认只跑行为契约，避免重构假红。
GATE_STRICT="${GATE_STRICT:-0}"
strict_checks=0
impl_skipped=0

fail() {  # fail <ID> <说明>
  echo "FAIL [$1] $2" >&2
  exit 1
}

# ---- 通用自测运行器（自动发现用；--only 也走它）-------------------------------
# 分三层尝试，避免维护「每个夹具要哪几个生产源码」的手工清单：
#   ① 只编译「同名纯函数类 + 测试」（UiTextSelfTest → UiText.java）；
#   ② 编译失败就补上「测试源码里出现过的同包生产类」（MediaGateSelfTest 不满足同名规则）；
#   ③ 还失败就补 android.jar + 由引用现生成的 R/BuildConfig（BookmarkFolderStoreSelfTest 这类
#      依赖 Context/R 的纯逻辑类）。三层都失败才算 FAIL，不会静默跳过。
selftest_inferred_sources() {  # $1=自测名 $2=自测源码路径：被引用的同包生产类（去注释 + 传递闭包，带上限）
  python3 - "$1" "$SELFTEST_SRC_DIR" "$2" <<'PY'
import os, re, sys
name, src_dir, test_src = sys.argv[1], sys.argv[2], sys.argv[3]
base = name[:-len("SelfTest")] if name.endswith("SelfTest") else name
available = {f[:-5] for f in os.listdir(src_dir) if f.endswith(".java")}
CAP = 40


def code_only(text):
    """去注释再抽标识符：javadoc 里提一句某类名不应该把它拖进编译集
    （CssErrorMapSelfTest 只在注释里提 HomeCustomizationController，拖进来就是 88 个源文件）。"""
    text = re.sub(r"/\*.*?\*/", "", text, flags=re.S)
    return re.sub(r"//[^\n]*", "", text)


def referenced(path):
    try:
        text = code_only(open(path, encoding="utf-8").read())
    except OSError:
        return set()
    return set(re.findall(r"\b[A-Z][A-Za-z0-9_]*\b", text)) & available


selected = {base} & available
selected |= referenced(test_src)
while True:
    added = set()
    for cls in sorted(selected):
        added |= referenced(os.path.join(src_dir, cls + ".java"))
    grown = added - selected
    if not grown or len(selected | grown) > CAP:
        break
    selected |= grown
for word in sorted(selected):
    print(os.path.join(src_dir, word + ".java"))
PY
}
write_android_stubs() {  # $1=输出目录，其余=参与编译的源码：按其中的 R.<type>.<name> 引用生成最小 R/BuildConfig
  local dir=$1; shift
  mkdir -p "$dir/com/xinyv/median"
  python3 - "$dir" "$@" <<'PY'
import re, sys
from pathlib import Path
out, sources = Path(sys.argv[1]), sys.argv[2:]
fields = {}
for path in sources:
    try:
        text = Path(path).read_text(encoding="utf-8")
    except OSError:
        continue
    for kind, name in re.findall(r"\bR\.([a-z]+)\.([A-Za-z0-9_]+)", text):
        fields.setdefault(kind, set()).add(name)
lines = ["package com.xinyv.median;", "", "public final class R {"]
for kind in sorted(fields):
    lines.append(f"    public static final class {kind} {{")
    for name in sorted(fields[kind]):
        lines.append(f"        public static final int {name} = 0;")
    lines.append("    }")
lines.append("}")
(out / "com/xinyv/median/R.java").write_text("\n".join(lines) + "\n", encoding="utf-8")
(out / "com/xinyv/median/BuildConfig.java").write_text(
    "package com.xinyv.median;\n\npublic final class BuildConfig {\n"
    "    public static final boolean DEBUG = false;\n"
    "    public static final String APPLICATION_ID = \"com.xinyv.median.compat\";\n"
    "    public static final int VERSION_CODE = 0;\n"
    "    public static final String VERSION_NAME = \"0.0\";\n"
    "    public static final String BUILD_TYPE = \"release\";\n"
    "    public static final String FLAVOR = \"\";\n"
    "}\n", encoding="utf-8")
PY
}
run_selftest_generic() {  # $1=自测名（不含 .java）：每个自测独占一个 mktemp -d，跑完即删（并行下互不覆盖）
  local name=$1 dir rc=0
  dir=$(mktemp -d) || { echo "FAIL  $name 建不了临时目录（mktemp -d）" >&2; return 1; }
  run_selftest_generic_in "$dir" "$name" || rc=$?
  find "$dir" -depth -delete 2>/dev/null || true
  return $rc
}
run_selftest_generic_in() {  # $1=本次调用独占的临时目录 $2=自测名（不含 .java）：编译+运行，带三层回退
  local dir=$1 name=$2 base=${2%SelfTest}
  local out="$dir/selftest" log="$dir/selftest.log"
  local -a srcs=() extra=() args=() stubs=()
  local android_sdk="${ANDROID_SDK_ROOT:-${ANDROID_HOME:-}}"
  local android_jar="$android_sdk/platforms/android-36/android.jar"
  local test_src
  test_src=$(selftest_source_path "$name") || { echo "FAIL  $name 找不到自测源码（tools/tests/$name.java 不存在）" >&2; return 1; }
  mkdir -p "$out"
  [[ -f $SELFTEST_SRC_DIR/$base.java ]] && srcs+=("$SELFTEST_SRC_DIR/$base.java")
  mapfile -t extra < <(selftest_inferred_sources "$name" "$test_src")
  local compile_set=("${srcs[@]}" "${extra[@]}" "$test_src")
  case $name in
    DownloadFileTypesSelfTest)
      # 唯一带参数的通用自测：要一个真 APK 验「.bin 内容其实是 APK 会改名 .apk」
      args=(app/build/outputs/apk/debug/app-debug.apk)
      if [[ ! -f ${args[0]} ]]; then
        echo "SKIP  $name 需要 ${args[0]}（先跑 infra/build.sh apk）——不当作通过"
        return 0
      fi ;;
  esac
  if javac -encoding UTF-8 --release 17 -d "$out" "${srcs[@]}" "$test_src" 2>"$log"; then :
  elif javac -encoding UTF-8 --release 17 -d "$out" "${compile_set[@]}" 2>"$log"; then :
  elif [[ -f $android_jar ]] \
       && write_android_stubs "$dir/stubs" "${compile_set[@]}" \
       && mapfile -t stubs < <(ls "$dir/stubs/com/xinyv/median"/*.java) \
       && javac -encoding UTF-8 --release 17 -cp "$android_jar" -d "$out" \
            "${stubs[@]}" "${compile_set[@]}" 2>"$log"; then :
  else
    echo "FAIL  $name 编译失败（自动发现的通用路径）：$(head -2 "$log" | tr '\n' ' ')" >&2
    if [[ ! -f $android_jar ]]; then
      echo "      缺 $android_jar（ANDROID_SDK_ROOT 未设/无 android-36）时，依赖 R/BuildConfig 的自测无法离线编译" >&2
    fi
    return 1
  fi
  # 装配 R/BuildConfig 的分层会连带需要 android.jar 的运行期类（org.json 等不是 JDK 的一部分）
  local -a run_cp=("$out")
  [[ -n ${stubs[0]:-} ]] && run_cp=("$android_jar" "$out")
  if timeout -k 10 300 java -cp "$(IFS=:; echo "${run_cp[*]}")" "com.xinyv.median.$name" "${args[@]}" >"$log" 2>&1; then
    echo "ok    $name（自动发现） $(tail -1 "$log" | cut -c1-100)"
  else
    echo "FAIL  $name 运行失败（自动发现的通用路径）：$(tail -2 "$log" | tr '\n' ' ')" >&2
    return 1
  fi
}

# 自测耗时账（r8 批2 T8）：每次真跑把每个自动发现自测的耗时（毫秒）记到这张表，
# `--list` 再按它标出「占自动发现总耗时多少 / ≥5 s 的慢自测」。为什么落盘：算 S12 auto 的真实成本时
# 要能区分「夹具慢」与「夹具多」，而只打印总数看不出是哪几条。文件缺失（新机器/清了 /tmp）时
# `--list` 说「耗时未知」并告诉你重跑一次，不编一个数字。
SELFTEST_TIMINGS=${STATIC_CHECKS_TIMINGS:-/tmp/static_checks-timings.tsv}

# r9/W9-S：并行只改执行方式，不改覆盖面 ——
#   ① 集合还是「没有手写块、也没有 node/bash 夹具覆盖」那一批（selftests() 的 61/62 个里选出来的）；
#   ② 每个自测跑在自己的 mktemp -d 里（run_selftest_generic 自己建/自己删），并行时 javac -d 不会互相覆盖；
#   ③ 失败逐条收集 + 最后一条 SELFTEST-AUTO 聚合，任一条失败整体非 0（不是 wait 完就 echo ok）；
#   ④ 并发度 MAX_JOBS 可覆盖，缺省 min(nproc,8)。
# r10/W10-S：②③④ 的调度部分抽成 schedule_jobs，三条路径共用（本函数只负责名单与输出）。
autodiscovered_selftests() {  # 每行一个自测名；已知失效的当场打印 SKIP 并排除（必须走 stderr：stdout 是名单）
  local name runner broken
  while read -r name; do
    [[ -n $name ]] || continue
    runner=$(selftest_runner "$name")
    [[ $runner == auto* ]] || continue
    broken=$(selftest_known_broken "$name")
    if [[ -n $broken ]]; then echo "SKIP  $name 已知失效：$broken" >&2; continue; fi
    echo "$name"
  done <<< "$(selftests)"
}
ms_to_s() {  # $1=毫秒 → 一位小数的秒
  awk -v m="$1" 'BEGIN{printf "%.1f", m/1000}'
}
discover_selftests() {  # 并行跑全部自动发现的自测（并发度打印一行；万一失败聚合后再退 1）
  local -a names=()
  local total name rc ms failed=0 wall_ms tic tac total_ms=0 slowest_ms=0 slowest="-"
  local results
  mapfile -t names < <(autodiscovered_selftests)
  total=${#names[@]}
  : > "$SELFTEST_TIMINGS"
  if [[ $total -eq 0 ]]; then
    echo "== 自动发现自测：0 个（全部由手写块 / node-bash 夹具覆盖）"
    return 0
  fi
  echo "== 自动发现自测并行执行：并发度 MAX_JOBS=$MAX_JOBS（nproc=$CPUS，缺省上限 8；MAX_JOBS 可覆盖），本批 $total 个"
  results=$(mktemp -d)
  CLEANUP_PATHS+=("$results")
  tic=$(date +%s%N)
  schedule_jobs "$results" run_selftest_generic "${names[@]}"
  tac=$(date +%s%N)
  wall_ms=$(( (tac - tic) / 1000000 ))
  # 汇总按名单顺序输出（并行完成顺序不可重现；失败行保持 `FAIL  <名> ...` 形态，gate 靠它判红）
  for name in "${names[@]}"; do
    rc=$(cat "$results/$name.rc" 2>/dev/null || echo 1)
    ms=$(cat "$results/$name.ms" 2>/dev/null || echo 0)
    [[ $rc == 0 ]] || failed=$((failed + 1))
    printf '%s\t%s\n' "$name" "$ms" >> "$SELFTEST_TIMINGS"
    total_ms=$((total_ms + ms))
    if [[ $ms -gt $slowest_ms ]]; then slowest_ms=$ms; slowest=$name; fi
    if [[ $rc == 0 ]]; then cat "$results/$name.out"; else cat "$results/$name.out" >&2; fi
  done
  echo "== 自动发现耗时汇总：$total 个 / 并发度 $MAX_JOBS / 墙钟 $(ms_to_s "$wall_ms") s（逐个耗时合计 $(ms_to_s "$total_ms") s，最慢 $slowest $(ms_to_s "$slowest_ms") s，省下 $(awk -v w="$wall_ms" -v t="$total_ms" 'BEGIN{printf "%.1f", (w > 0 ? t/w : 0)}')×）"
  [[ $failed -eq 0 ]] || fail "SELFTEST-AUTO" "$failed/$total 个自动发现的自测失败（逐条见上方 FAIL 行；新增夹具不接线也会跑：这条失败不是「没接线」而是真红）"
}

# ---- 并行调度核心（r10/W10-S 方案 B）-------------------------------------------
# 三条执行路径（自动发现 / 手写 javac+java 块 / node 夹具）共用这一个调度器，不再各写一份：
#   ① 每个作业一个子 shell + 一个独立 mktemp -d（导出成 $TMP 给作业用）。并行时 javac -d 与中间产物
#      （生成的 .js、class 文件）不得互相覆盖 —— 原来手写块 30 组共用同一个 $TMP 就是并行的硬阻塞；
#   ② 并发度 MAX_JOBS（缺省 min(nproc,8)），用 `wait -n` 维持窗口，不一次性 fork 全部作业；
#   ③ 结果落 $1/<作业名>.{out,rc,ms}；失败不吞（调用方逐条聚合后决定退出码）。
schedule_jobs() {  # $1=结果目录 $2=作业执行函数名 $3...=作业名
  local dir=$1 runner=$2; shift 2
  local name pending=0 job_tic job_rc job_tac
  for name in "$@"; do
    (
      set +e
      TMP=$(mktemp -d)
      export TMP
      job_tic=$(date +%s%N)
      ( set -e; "$runner" "$name" ) >"$dir/$name.out" 2>&1
      job_rc=$?
      job_tac=$(date +%s%N)
      find "$TMP" -depth -delete 2>/dev/null
      printf '%s\n' "$job_rc" >"$dir/$name.rc"
      printf '%s\n' "$(( (job_tac - job_tic) / 1000000 ))" >"$dir/$name.ms"
    ) </dev/null &
    pending=$((pending + 1))
    if [[ $pending -ge $MAX_JOBS ]]; then wait -n || true; pending=$((pending - 1)); fi
  done
  wait || true
}

# 固定步骤（手写块 / node 夹具）的批次执行：调度走 schedule_jobs，这里只负责表头、逐条结果与汇总。
# 任一条失败就聚合出一行 `FAIL [<聚合 ID>] n/total …` 并以非 0 退出（不是 wait 完就 echo ok）。
run_fixed_jobs() {  # $1=聚合 ID $2=人读标签 $3=作业执行函数名 $4...=作业名
  local tag=$1 label=$2 runner=$3; shift 3
  local -a names=("$@")
  local total=${#names[@]} name rc ms failed=0 wall_ms tic tac total_ms=0 slowest_ms=0 slowest="-"
  local results
  if [[ $total -eq 0 ]]; then echo "== $label：0 个作业"; return 0; fi
  echo "== $label 并行执行：并发度 MAX_JOBS=$MAX_JOBS（nproc=$CPUS，缺省上限 8；MAX_JOBS 可覆盖），本批 $total 个"
  results=$(mktemp -d)
  CLEANUP_PATHS+=("$results")
  tic=$(date +%s%N)
  schedule_jobs "$results" "$runner" "${names[@]}"
  tac=$(date +%s%N)
  wall_ms=$(( (tac - tic) / 1000000 ))
  for name in "${names[@]}"; do  # 汇总按名单顺序（并行完成顺序不可重现）
    rc=$(cat "$results/$name.rc" 2>/dev/null || echo 1)
    ms=$(cat "$results/$name.ms" 2>/dev/null || echo 0)
    [[ $rc == 0 ]] || failed=$((failed + 1))
    total_ms=$((total_ms + ms))
    if [[ $ms -gt $slowest_ms ]]; then slowest_ms=$ms; slowest=$name; fi
    if [[ $rc == 0 ]]; then
      cat "$results/$name.out"
    else
      { echo "FAIL  $name（$label） rc=$rc"; sed 's/^/      /' "$results/$name.out"; } >&2
    fi
  done
  echo "== $label 耗时汇总：$total 个 / 并发度 $MAX_JOBS / 墙钟 $(ms_to_s "$wall_ms") s（逐个耗时合计 $(ms_to_s "$total_ms") s，最慢 $slowest $(ms_to_s "$slowest_ms") s，省下 $(awk -v w="$wall_ms" -v t="$total_ms" 'BEGIN{printf "%.1f", (w > 0 ? t/w : 0)}')×）"
  [[ $failed -eq 0 ]] || fail "$tag" "$failed/$total 个 $label 作业失败（逐条见上方 FAIL 行）"
}

# 自证桩（仅自证模式用）：手写块路径的作业形状 =「javac 一组 + java 跑它」，node 路径 =「node 跑一个夹具」。
# 桩名不带 SelfTest 后缀 ⇒ 永远不会进生产自动发现集合（与 r9 的桩同一纪律）。
hand_stub_names() { ls "$SELFTEST_HAND_STUB_DIR"/*.java 2>/dev/null | xargs -r -n1 basename | sed 's/\.java$//' | sort; }
hand_stub_job() {  # $1=桩类名
  javac -encoding UTF-8 --release 17 -d "$TMP" "$SELFTEST_HAND_STUB_DIR/$1.java"
  java -cp "$TMP" "com.xinyv.median.$1"
}
node_stub_names() { ls "$SELFTEST_NODE_STUB_DIR"/*.js 2>/dev/null | xargs -r -n1 basename | sed 's/\.js$//' | sort; }
node_stub_job() {  # $1=桩脚本名（不含 .js）
  node "$SELFTEST_NODE_STUB_DIR/$1.js"
}

# ---- node 夹具（15 个，原来串行 379-413 行）-----------------------------------
# 每个夹具是一个作业：各自独立 $TMP、独立进程；connection_hints_script 这一条自带 javac 前置（它的
# class 目录也从 mktemp 改成本次作业的 $TMP，并行下不会与别人撞）。命令与判定语义逐字未变。
node_job_names() {
  cat <<'EOF'
startup_script_registration_behavior_test
startup_compat_behavior_test
webview_startup_behavior_test
startup_data_loader_behavior_test
adblock_startup_behavior_test
main_connection_hints_behavior_test
home_customization_behavior_test
home_history_behavior_test
userscript_network_behavior_test
release_performance_behavior_test
bounded_file_reader_test
cookie_flush_behavior_test
connection_hints_script_behavior_test
main_media_capture_behavior_test
request_interception_behavior_test
EOF
}
node_job() {  # $1=夹具名（见 node_job_names）
  case $1 in
  startup_script_registration_behavior_test)
    node tools/tests/startup_script_registration_behavior_test.js --jdk "${JAVA_HOME:-}" ;;
  startup_compat_behavior_test)
    node tools/tests/startup_compat_behavior_test.js --jdk "${JAVA_HOME:-}" ;;
  webview_startup_behavior_test)
    node tools/tests/webview_startup_behavior_test.js --jdk "${JAVA_HOME:-}" ;;
  startup_data_loader_behavior_test)
    node tools/tests/startup_data_loader_behavior_test.js --jdk "${JAVA_HOME:-}" ;;
  adblock_startup_behavior_test)
    node tools/tests/adblock_startup_behavior_test.js --jdk "${JAVA_HOME:-}" ;;
  main_connection_hints_behavior_test)
    node tools/tests/main_connection_hints_behavior_test.js --jdk "${JAVA_HOME:-}" ;;
  home_customization_behavior_test)
    node tools/tests/home_customization_behavior_test.js --jdk "${JAVA_HOME:-}" ;;
  home_history_behavior_test)
    node tools/tests/home_history_behavior_test.js --jdk "${JAVA_HOME:-}" ;;
  userscript_network_behavior_test)
    node tools/tests/userscript_network_behavior_test.js --jdk "${JAVA_HOME:-}" ;;
  release_performance_behavior_test)
    node tools/tests/release_performance_behavior_test.js --jdk "${JAVA_HOME:-}" ;;
  bounded_file_reader_test)
    node tools/tests/bounded_file_reader_test.js ;;
  cookie_flush_behavior_test)
    node tools/tests/cookie_flush_behavior_test.js --jdk "${JAVA_HOME:-}" ;;
  connection_hints_script_behavior_test)
    # 传可执行文件路径（不是 --jdk 选项）：JAVA_HOME 未设时退回 PATH 上的 java。
    local hints_java="${JAVA_HOME:+$JAVA_HOME/bin/java}"
    javac -encoding UTF-8 --release 17 -d "$TMP" \
      app/src/main/java/com/xinyv/median/ConnectionHintsScript.java \
      tools/tests/ConnectionHintsScriptDump.java
    node tools/tests/connection_hints_script_behavior_test.js "${hints_java:-java}" "$TMP" ;;
  main_media_capture_behavior_test)
    node tools/tests/main_media_capture_behavior_test.js --jdk "${JAVA_HOME:-}" ;;
  request_interception_behavior_test)
    node tools/tests/request_interception_behavior_test.js --jdk "${JAVA_HOME:-}" ;;
  *) echo "unknown node job: $1" >&2; return 2 ;;
  esac
}

# ---- 手写 javac+java 块（30 组，原来串行 927-1090 行）-------------------------
# 30 组原来是「共用同一个 $TMP 串行跑」。现在每组是一个作业，由 run_fixed_jobs 并行调度，每组在自己的
# mktemp -d（$TMP）里编译 / 生成中间产物 —— javac -d 不再互相覆盖，失败逐条聚合。
# 命令、顺序依赖与判定语义逐字保留：一组一个 case 分支（不是重写断言）。
hand_job_names() {
  cat <<'EOF'
UiText
SessionIndexPolicy
UrlStoragePolicy
InternalNavigationPolicy
StartupNavigationPolicy
EdgeNavigationPolicy
NavigationGestureGuard
MainFrameNavigationContext
StartupReadiness
InitialNavigationGuard
ScriptTabStateStore
MediaResourceSniffer
MediaProbeScript
UiScript
CredentialAutofill
MediaManifestParser
UserScriptInstallPolicy
NetworkSecurity
DownloadRetryPolicy
OmniboxInput
HomeOpenPolicy
CustomHomeCss
CustomHomeHtml
HomePageConfigLogoMarkup
ThemeContrast
ThemeMode
AddressBarSync
ErrorPageUrlSync
BrowserIconPath
WebViewPolicyContract
EOF
}
hand_job() {  # $1=组名（见 hand_job_names）
  case $1 in
  UiText)
    javac -encoding UTF-8 --release 17 -d "$TMP" \
      app/src/main/java/com/xinyv/median/UiText.java \
      tools/tests/UiTextSelfTest.java
    java -cp "$TMP" com.xinyv.median.UiTextSelfTest ;;
  SessionIndexPolicy)
    javac -encoding UTF-8 --release 17 -d "$TMP" \
      app/src/main/java/com/xinyv/median/SessionIndexPolicy.java \
      tools/tests/SessionIndexPolicySelfTest.java
    java -cp "$TMP" com.xinyv.median.SessionIndexPolicySelfTest ;;
  UrlStoragePolicy)
    javac -encoding UTF-8 --release 17 -d "$TMP" \
      app/src/main/java/com/xinyv/median/UrlStoragePolicy.java \
      tools/tests/UrlStoragePolicySelfTest.java
    java -cp "$TMP" com.xinyv.median.UrlStoragePolicySelfTest ;;
  InternalNavigationPolicy)
    javac -encoding UTF-8 --release 17 -d "$TMP" \
      app/src/main/java/com/xinyv/median/InternalNavigationPolicy.java \
      tools/tests/InternalNavigationPolicySelfTest.java
    java -cp "$TMP" com.xinyv.median.InternalNavigationPolicySelfTest ;;
  StartupNavigationPolicy)
    javac -encoding UTF-8 --release 17 -d "$TMP" \
      app/src/main/java/com/xinyv/median/StartupNavigationPolicy.java \
      tools/tests/StartupNavigationPolicySelfTest.java
    java -cp "$TMP" com.xinyv.median.StartupNavigationPolicySelfTest ;;
  EdgeNavigationPolicy)
    javac -encoding UTF-8 --release 17 -d "$TMP" \
      app/src/main/java/com/xinyv/median/EdgeNavigationPolicy.java \
      tools/tests/EdgeNavigationPolicySelfTest.java
    java -cp "$TMP" com.xinyv.median.EdgeNavigationPolicySelfTest ;;
  NavigationGestureGuard)
    javac -encoding UTF-8 --release 17 -d "$TMP" \
      app/src/main/java/com/xinyv/median/NavigationGestureGuard.java \
      tools/tests/NavigationGestureGuardSelfTest.java
    java -cp "$TMP" com.xinyv.median.NavigationGestureGuardSelfTest ;;
  MainFrameNavigationContext)
    javac -encoding UTF-8 --release 17 -d "$TMP" \
      app/src/main/java/com/xinyv/median/MainFrameNavigationContext.java \
      tools/tests/MainFrameNavigationContextSelfTest.java
    java -cp "$TMP" com.xinyv.median.MainFrameNavigationContextSelfTest ;;
  StartupReadiness)
    javac -encoding UTF-8 --release 17 -d "$TMP" \
      app/src/main/java/com/xinyv/median/StartupReadiness.java \
      tools/tests/StartupReadinessSelfTest.java
    java -cp "$TMP" com.xinyv.median.StartupReadinessSelfTest ;;
  InitialNavigationGuard)
    javac -encoding UTF-8 --release 17 -d "$TMP" \
      app/src/main/java/com/xinyv/median/InitialNavigationGuard.java \
      tools/tests/InitialNavigationGuardSelfTest.java
    java -cp "$TMP" com.xinyv.median.InitialNavigationGuardSelfTest ;;
  ScriptTabStateStore)
    javac -encoding UTF-8 --release 17 -d "$TMP" \
      app/src/main/java/com/xinyv/median/ScriptTabStateStore.java \
      tools/tests/ScriptTabStateStoreSelfTest.java
    java -cp "$TMP" com.xinyv.median.ScriptTabStateStoreSelfTest ;;
  MediaResourceSniffer)
    javac -encoding UTF-8 --release 17 -d "$TMP" \
      app/src/main/java/com/xinyv/median/MediaResourceSniffer.java \
      tools/tests/MediaResourceSnifferSelfTest.java
    java -cp "$TMP" com.xinyv.median.MediaResourceSnifferSelfTest ;;
  MediaProbeScript)
    javac -encoding UTF-8 --release 17 -d "$TMP" \
      app/src/main/java/com/xinyv/median/MediaProbeScript.java \
      tools/tests/MediaProbeScriptSelfTest.java
    java -cp "$TMP" com.xinyv.median.MediaProbeScriptSelfTest
    java -cp "$TMP" com.xinyv.median.MediaProbeScriptSelfTest install > "$TMP/media-install.js"
    java -cp "$TMP" com.xinyv.median.MediaProbeScriptSelfTest build > "$TMP/media-probe.js"
    node --check "$TMP/media-install.js" >/dev/null
    node --check "$TMP/media-probe.js" >/dev/null
    node tools/tests/media_probe_behavior_test.js "$TMP/media-install.js" "$TMP/media-probe.js"
    echo 'Generated media probe JavaScript syntax passed' ;;
  UiScript)
    javac -encoding UTF-8 --release 17 -d "$TMP" \
      app/src/main/java/com/xinyv/median/AdPickerScript.java \
      app/src/main/java/com/xinyv/median/QrScannerPage.java \
      tools/tests/UiScriptSelfTest.java
    java -cp "$TMP" com.xinyv.median.UiScriptSelfTest ad > "$TMP/ad-picker.js"
    java -cp "$TMP" com.xinyv.median.UiScriptSelfTest ad-hide > "$TMP/ad-hide.js"
    java -cp "$TMP" com.xinyv.median.UiScriptSelfTest ad-validate > "$TMP/ad-validate.js"
    java -cp "$TMP" com.xinyv.median.UiScriptSelfTest ad-validate-picked > "$TMP/ad-validate-picked.js"
    java -cp "$TMP" com.xinyv.median.UiScriptSelfTest ad-hide-picked > "$TMP/ad-hide-picked.js"
    java -cp "$TMP" com.xinyv.median.UiScriptSelfTest qr > "$TMP/qr-scanner.js"
    node --check "$TMP/ad-picker.js" >/dev/null
    node --check "$TMP/ad-hide.js" >/dev/null
    node --check "$TMP/ad-validate.js" >/dev/null
    node --check "$TMP/ad-validate-picked.js" >/dev/null
    node --check "$TMP/ad-hide-picked.js" >/dev/null
    node tools/tests/ad_picker_behavior_test.js "$TMP/ad-picker.js" "$TMP/ad-hide.js" "$TMP/ad-validate-picked.js" "$TMP/ad-hide-picked.js"
    node --check "$TMP/qr-scanner.js" >/dev/null
    echo 'Generated ad picker and QR scanner JavaScript syntax passed' ;;
  CredentialAutofill)
    javac -encoding UTF-8 --release 17 -d "$TMP" \
      app/src/main/java/com/xinyv/median/CredentialAutofill.java \
      tools/tests/CredentialAutofillSelfTest.java
    java -cp "$TMP" com.xinyv.median.CredentialAutofillSelfTest
    java -cp "$TMP" com.xinyv.median.CredentialAutofillSelfTest detect > "$TMP/credential-detect.js"
    java -cp "$TMP" com.xinyv.median.CredentialAutofillSelfTest fill > "$TMP/credential-fill.js"
    java -cp "$TMP" com.xinyv.median.CredentialAutofillSelfTest fill-overwrite > "$TMP/credential-overwrite.js"
    java -cp "$TMP" com.xinyv.median.CredentialAutofillSelfTest capture > "$TMP/credential-capture.js"
    java -cp "$TMP" com.xinyv.median.CredentialAutofillSelfTest fields > "$TMP/credential-fields.js"
    node --check "$TMP/credential-detect.js" >/dev/null
    node --check "$TMP/credential-fill.js" >/dev/null
    node --check "$TMP/credential-overwrite.js" >/dev/null
    node --check "$TMP/credential-capture.js" >/dev/null
    node --check "$TMP/credential-fields.js" >/dev/null
    node tools/tests/credential_autofill_behavior_test.js \
      "$TMP/credential-detect.js" "$TMP/credential-fill.js" "$TMP/credential-capture.js" \
      "$TMP/credential-overwrite.js" "$TMP/credential-fields.js" ;;
  MediaManifestParser)
    javac -encoding UTF-8 --release 17 -d "$TMP" \
      app/src/main/java/com/xinyv/median/NetworkSecurity.java \
      app/src/main/java/com/xinyv/median/MediaManifestParser.java \
      tools/tests/MediaManifestParserSelfTest.java
    java -cp "$TMP" com.xinyv.median.MediaManifestParserSelfTest ;;
  UserScriptInstallPolicy)
    javac -encoding UTF-8 --release 17 -d "$TMP" \
      app/src/main/java/com/xinyv/median/UserScriptInstallPolicy.java \
      tools/tests/UserScriptInstallPolicySelfTest.java
    java -cp "$TMP" com.xinyv.median.UserScriptInstallPolicySelfTest ;;
  NetworkSecurity)
    javac -encoding UTF-8 --release 17 -d "$TMP" \
      app/src/main/java/com/xinyv/median/NetworkSecurity.java \
      tools/tests/NetworkSecuritySelfTest.java
    java -cp "$TMP" com.xinyv.median.NetworkSecuritySelfTest ;;
  DownloadRetryPolicy)
    javac -encoding UTF-8 --release 17 -d "$TMP" \
      app/src/main/java/com/xinyv/median/DownloadRetryPolicy.java \
      tools/tests/DownloadRetryPolicySelfTest.java
    java -cp "$TMP" com.xinyv.median.DownloadRetryPolicySelfTest ;;
  OmniboxInput)
    javac -encoding UTF-8 --release 17 -d "$TMP" \
      app/src/main/java/com/xinyv/median/OmniboxInput.java \
      tools/tests/OmniboxInputSelfTest.java
    java -cp "$TMP" com.xinyv.median.OmniboxInputSelfTest ;;
  HomeOpenPolicy)
    javac -encoding UTF-8 --release 17 -d "$TMP" \
      app/src/main/java/com/xinyv/median/HomeOpenPolicy.java \
      tools/tests/HomeOpenPolicySelfTest.java
    java -cp "$TMP" com.xinyv.median.HomeOpenPolicySelfTest ;;
  CustomHomeCss)
    javac -encoding UTF-8 --release 17 -d "$TMP" \
      app/src/main/java/com/xinyv/median/CustomHomeCss.java \
      tools/tests/CustomHomeCssSelfTest.java
    java -cp "$TMP" com.xinyv.median.CustomHomeCssSelfTest ;;
  CustomHomeHtml)
    javac -encoding UTF-8 --release 17 -d "$TMP" \
      app/src/main/java/com/xinyv/median/CustomHomeHtml.java \
      tools/tests/CustomHomeHtmlSelfTest.java
    java -cp "$TMP" com.xinyv.median.CustomHomeHtmlSelfTest ;;
  HomePageConfigLogoMarkup)
    javac -encoding UTF-8 --release 17 -d "$TMP" \
      app/src/main/java/com/xinyv/median/LogoMarkup.java \
      app/src/main/java/com/xinyv/median/CustomHomeCss.java \
      app/src/main/java/com/xinyv/median/HomePageConfig.java \
      tools/tests/HomePageConfigSelfTest.java \
      tools/tests/LogoMarkupSelfTest.java
    java -cp "$TMP" com.xinyv.median.HomePageConfigSelfTest
    java -cp "$TMP" com.xinyv.median.LogoMarkupSelfTest ;;
  ThemeContrast)
    javac -encoding UTF-8 --release 17 -d "$TMP" \
      app/src/main/java/com/xinyv/median/Theme.java \
      tools/tests/ThemeContrastSelfTest.java
    java -cp "$TMP" com.xinyv.median.ThemeContrastSelfTest ;;
  ThemeMode)
    # r2/E-10：三态主题（跟随系统/浅/深）的解析与迁移是纯函数，直接断言期望值
    javac -encoding UTF-8 --release 17 -d "$TMP" \
      app/src/main/java/com/xinyv/median/ThemeMode.java \
      tools/tests/ThemeModeSelfTest.java
    java -cp "$TMP" com.xinyv.median.ThemeModeSelfTest ;;
  AddressBarSync)
    # r2/A-05：地址标"获焦未编辑必须同步 / 编辑中不得覆盖"的策略也是纯函数
    javac -encoding UTF-8 --release 17 -d "$TMP" \
      app/src/main/java/com/xinyv/median/AddressBarSync.java \
      tools/tests/AddressBarSyncSelfTest.java
    java -cp "$TMP" com.xinyv.median.AddressBarSyncSelfTest ;;
  ErrorPageUrlSync)
    # r7/A-05b：错误页回到前台时地址标必须显示失败的 URL（不是它前面那条），也是纯函数
    javac -encoding UTF-8 --release 17 -d "$TMP" \
      app/src/main/java/com/xinyv/median/ErrorPageUrlSync.java \
      tools/tests/ErrorPageUrlSyncSelfTest.java
    java -cp "$TMP" com.xinyv.median.ErrorPageUrlSyncSelfTest \
      || fail "A05B-01" 'Error page address bar policy regressed (ERROR_PAGE_SHOWS_FAILED_URL / BACK_FROM_ERROR_PAGE_KEEPS_FAILED_URL in tools/tests/ErrorPageUrlSyncSelfTest.java)' ;;
  BrowserIconPath)
    # 只编译测试本身：它直接读 BrowserIconView.java 源码校验图标编码表（该类依赖 android.view.View）
    javac -encoding UTF-8 --release 17 -d "$TMP" tools/tests/BrowserIconPathSelfTest.java
    java -cp "$TMP" com.xinyv.median.BrowserIconPathSelfTest ;;
  WebViewPolicyContract)
    # G-04：断言 WebViewPolicy 实际生效的 setter 取值，并扫描全仓危险取值（只读源码，不依赖 android.jar）
    javac -encoding UTF-8 --release 17 -d "$TMP" tools/tests/WebViewPolicyContractSelfTest.java
    java -cp "$TMP" com.xinyv.median.WebViewPolicyContractSelfTest \
      || fail "G04-01" 'WebViewPolicy security defaults or an unsafe WebView surface regressed (see FAIL [G04-*] above)' ;;
  *) echo "unknown hand job: $1" >&2; return 2 ;;
  esac
}

if [[ $MODE == list ]]; then
  echo "== static_checks 步骤清单（$(date -Is)）=="
  echo "固定步骤: java_syntax_sanity / AndroidManifest+XML parse / 15 个 node 行为夹具（并行）/ GUARD-01..37 / APPBUILD / MAINACTIVITY / 手写 javac+java 块（30 组，并行）"
  # 上次真跑的耗时（毫秒）：只有 auto 路径会写（手写块 / node 夹具并行时也打印各自的耗时汇总行）
  declare -A _ms=()
  _total=0; _slow=0
  if [[ -f $SELFTEST_TIMINGS ]]; then
    while IFS=$'\t' read -r _n _m; do
      [[ -n ${_n:-} && -n ${_m:-} ]] || continue
      _ms[$_n]=$_m; _total=$((_total + _m))
      [[ $_m -ge 5000 ]] && _slow=$((_slow + 1))
    done < "$SELFTEST_TIMINGS"
  fi
  while read -r name; do
    if [[ -n ${_ms[$name]:-} ]]; then
      note=$(awk -v m="${_ms[$name]}" -v tot="$_total" 'BEGIN{printf "%.1f s / %.0f%%", m/1000, (tot > 0 ? 100*m/tot : 0)}')
      [[ ${_ms[$name]} -ge 5000 ]] && note="$note ⚠慢"
    else
      note="耗时未知（auto 上次没跑：rm $SELFTEST_TIMINGS 后再跑一次）"
    fi
    printf 'SelfTest %-42s %-24s → %s\n' "$name" "[$note]" "$(selftest_runner "$name")"
  done <<< "$(selftests)"
  echo "---- SelfTest 总数 $(selftests | wc -l) ----"
  if [[ $_total -gt 0 ]]; then
    echo "---- 上次自动发现耗时合计 $(awk -v t="$_total" 'BEGIN{printf "%.1f", t/1000}') s（≥5 s 的慢自测 $_slow 个；手写块/node 夹具不含在内）----"
  else
    echo "---- 上次自动发现耗时：无记录（$SELFTEST_TIMINGS 不存在或被清空）----"
  fi
  exit 0
fi

# 自证专用（内部）：STATIC_CHECKS_SELECT_DIR 已把自动发现集合换成桩目录，这里只跑并行执行那段。
# 放在函数定义之后（run_selftest_generic / discover_selftests 已就位），且在用本脚本其它固定步骤前面 ——
# 自证要测的就是并行路径本身，不是又一个 40 s 的全量跑。
if [[ $MODE == selftests-only ]]; then
  SELFTEST_TIMINGS="$(mktemp)"
  CLEANUP_PATHS+=("$SELFTEST_TIMINGS")
  discover_selftests
  exit 0
fi
# 自证专用（内部）：手写块 / node 夹具两个桩入口，同样只跑本路径的并行批次。
if [[ $MODE == hand-only ]]; then
  run_fixed_jobs SELFTEST-HAND "手写 javac+java 块" hand_stub_job $(hand_stub_names)
  exit 0
fi
if [[ $MODE == node-only ]]; then
  run_fixed_jobs SELFTEST-NODE "node 行为夹具" node_stub_job $(node_stub_names)
  exit 0
fi

if [[ $MODE == only ]]; then
  # 真单点：只编译+运行这一个自测（它用自己的 mktemp -d，不碰别的自测，也不进并行池）。
  run_selftest_generic "$ONLY_SELFTEST" || exit 1
  exit 0
fi

# 行为契约：安全/权限/数据格式/协议常量/构建必需项，任何重构之后都必须仍然成立。
require_text() {  # require_text <ID> <needle> <file>
  rg -Fq -- "$2" "$3" || fail "$1" "missing literal in $3: '$2'"
  strict_checks=$((strict_checks + 1))
}

require_regex() {  # require_regex <ID> <pattern> <file>
  rg -q -- "$2" "$3" || fail "$1" "missing pattern in $3: /$2/"
  strict_checks=$((strict_checks + 1))
}

# 实现快照：UI 文案/局部实现形状/纯样式尺寸。默认跳过，只有 GATE_STRICT=1 才校验；理由必填。
pin_impl() {  # pin_impl <ID> <needle> <file>
  if [[ $GATE_STRICT == 1 ]]; then
    require_text "$1" "$2" "$3"
  else
    impl_skipped=$((impl_skipped + 1))
  fi
}

python3 tools/java_syntax_sanity.py
python3 - <<'PY'
from pathlib import Path
import xml.etree.ElementTree as ET
for p in Path('app/src/main').rglob('*.xml'):
    ET.parse(p)
print('Android XML parse passed')
PY

# G-10：bounded_file_reader / cookie_flush 与 connection_hints_script（自带 javac 前置）等 5 个行为测试
# 原先没有任何门禁入口（“僵尸覆盖率”），现全部并入默认门禁；两个基准（media_probe_performance.js /
# rule_compile_benchmark.js）刻意不入默认门：前者是宿主侧耗时对比、后者需要冻结的历史引擎源码，
# 见 tools/tests/benchmarks.sh。r10/W10-S：这 15 个夹具改成本批次并行跑（每条独立 $TMP）。
run_fixed_jobs SELFTEST-NODE "node 行为夹具" node_job $(node_job_names)

if rg -n 'addJavascriptInterface|MIXED_CONTENT_ALWAYS_ALLOW|setAllowFileAccess\(true\)|setAllowUniversalAccessFromFileURLs\(true\)|setInstanceFollowRedirects\(true\)' app/src/main; then
  fail "GUARD-01" 'Unsafe WebView or redirect surface found.'
fi
# r10/W10-S（V10a P2-4）：扫描面加 scratch 后缀排除 —— 并行 lane 会在工作区里留 `tools/static_checks.sh.new`
# 这类候选副本（本身就是本脚本的副本，自然带着这些字串），不排除就会把全量跑打成假红（实测 WALL≈13 s RC=1）。
# 不改成 `git ls-files` 是有意的：那样会漏扫尚未 git add 的新源码（真正的新缺陷恰恰在未跟踪文件里）。
SCRATCH_GLOBS=(--glob '!*.new' --glob '!*.bak' --glob '!*.bak-*' --glob '!*.orig' --glob '!*.rej')
if rg -n 'median-debug|STOREPASS:-android|versionName=.1\.3\.|Median Browser 1\.2' --glob '!CHANGELOG.md' --glob '!UPGRADE_NOTES.md' --glob '!tools/static_checks.sh' --glob '!out/**' --glob '!_oldsource/**' "${SCRATCH_GLOBS[@]}" .; then
  fail "GUARD-02" 'Stale release/debug metadata found.'
fi
# GUARD-03 的命中形状是 `*.p12` / `gradle.local.properties`，scratch 副本（`x.p12.new` / `*.new`）不会命中，
# 所以这里不额外剪枝；真出现跟踪目录里的 .p12 仍然是硬红。
# G1b：这条原来的写法是「find … -print 管道接 grep -q .」—— grep 命中即退 ⇒ find 收 SIGPIPE(141) ⇒ pipefail 下假红；
# 现在改成管道接 grep -c . >/dev/null（读完全部输入），判据仍是「find 有计划外输出 ⇒ 红」。
if [[ -e gradle.local.properties ]] \
   || find . -path './out' -prune -o -path './_oldsource' -prune -o -name '*.p12' -print | grep -c . >/dev/null; then
  fail "GUARD-03" 'Release signing material must stay outside the source delivery tree.'
fi
if rg -n '^[[:space:]]*MEDIAN_(KEYSTORE|STOREPASS|KEY_ALIAS|KEYPASS)=' gradle.properties gradle.local.properties 2>/dev/null; then
  fail "GUARD-04" 'Signing secrets must be supplied through the environment or an external private file.'
fi
# G-11：versionCode/versionName 的唯一真源是 app/build.gradle。这里不 pin 具体数字，
# 只断言“两处定义存在 + 两个打包脚本从同一真源取值且没有写死默认值”（三处一致）。
require_regex 'APPBUILD-01' 'medianVersionCode = [0-9]+' app/build.gradle
require_regex 'APPBUILD-02' "medianVersionName = '[^']+'" app/build.gradle
python3 - <<'PY'
import re
from pathlib import Path
gradle = Path('app/build.gradle').read_text(encoding='utf-8')
code = re.search(r'medianVersionCode = (\d+)', gradle)
name = re.search(r"medianVersionName = '([^']+)'", gradle)
assert code and name, 'app/build.gradle must define medianVersionCode and medianVersionName'
for script in ('tools/build_500kb_apk.sh', 'tools/build_signed_update.sh'):
    text = Path(script).read_text(encoding='utf-8')
    assert 'app/build.gradle' in text, f'{script} must derive the version from app/build.gradle'
    assert re.search(r'\$\{VERSION_CODE:-[0-9]', text) is None, f'{script} still pins VERSION_CODE'
    assert re.search(r'\$\{VERSION_NAME:-[0-9]', text) is None, f'{script} still pins VERSION_NAME'
print(f'Version single source ok: versionCode={code.group(1)} versionName={name.group(1)}')
PY
require_text 'APPBUILD-03' "getOrElse('com.xinyv.median.compat')" app/build.gradle
require_regex 'APPBUILD-04' 'targetSdk 36' app/build.gradle
if rg -n '^[[:space:]]*implementation[[:space:]]' app/build.gradle; then
  fail "GUARD-05" 'Unexpected production runtime dependency found; the focused WebKit slice must remain self-contained.'
fi
require_text 'MAINACTIVITY-01' 'WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)' app/src/main/java/com/xinyv/median/MainActivity.java
require_text 'MAINACTIVITY-02' 'WebViewCompat.addDocumentStartJavaScript' app/src/main/java/com/xinyv/median/MainActivity.java
require_text 'MAINACTIVITY-03' 'applyDarkMode(target, settings);' app/src/main/java/com/xinyv/median/MainActivity.java
require_text 'MAINACTIVITY-04' 'WebSettingsCompat.setAlgorithmicDarkeningAllowed(settings, enabled)' app/src/main/java/com/xinyv/median/MainActivity.java
require_text 'WEBVIEWFEATURE-01' 'public static final String ALGORITHMIC_DARKENING = "ALGORITHMIC_DARKENING"' app/src/main/java/androidx/webkit/WebViewFeature.java
require_text 'WEBVIEWPROVIDERFACTORYBOUNDARYINTERFACE-01' 'InvocationHandler getWebkitToCompatConverter()' app/src/main/java/org/chromium/support_lib_boundary/WebViewProviderFactoryBoundaryInterface.java
require_text 'WEBKITTOCOMPATCONVERTERBOUNDARYINTERFACE-01' 'InvocationHandler convertSettings(WebSettings webSettings)' app/src/main/java/org/chromium/support_lib_boundary/WebkitToCompatConverterBoundaryInterface.java
require_text 'WEBSETTINGSBOUNDARYINTERFACE-01' 'void setAlgorithmicDarkeningAllowed(boolean allow)' app/src/main/java/org/chromium/support_lib_boundary/WebSettingsBoundaryInterface.java
pin_impl 'STYLES-01' '<style name="AppThemeDark"' app/src/main/res/values/styles.xml  # impl: res 样式命名，样式可重命名/迁移
pin_impl 'STYLES-02' '<item name="android:isLightTheme">true</item>' app/src/main/res/values-v29/styles.xml  # impl: 纯样式：浅色主题标记
pin_impl 'STYLES-03' '<item name="android:isLightTheme">false</item>' app/src/main/res/values-v29/styles.xml  # impl: 纯样式：深色主题标记
pin_impl 'MAINACTIVITY-05' 'overlays.refreshTheme();' app/src/main/java/com/xinyv/median/MainActivity.java  # impl: 内部方法名与调用点
require_text 'MAINACTIVITY-06' 'WebSettingsCompat.setAlgorithmicDarkeningAllowed(settings, false)' app/src/main/java/com/xinyv/median/MainActivity.java
require_text 'MAINACTIVITY-07' 'source.evaluateJavascript(AdPickerScript.hide(selector, requirePickedIdentity), new ValueCallback<String>()' app/src/main/java/com/xinyv/median/MainActivity.java
require_text 'MAINACTIVITY-08' 'uiHandler.postDelayed(vaultLock, VAULT_UNLOCK_WINDOW_MS)' app/src/main/java/com/xinyv/median/MainActivity.java
require_text 'PASSWORDVAULT-01' 'void lock()' app/src/main/java/com/xinyv/median/PasswordVault.java
require_text 'EDGENAVIGATIONCONTROLLER-01' 'action == MotionEvent.ACTION_POINTER_DOWN' app/src/main/java/com/xinyv/median/EdgeNavigationController.java
pin_impl 'HOMEPAGE-01' '.search input{border:0;outline:0;font-size:1.0625rem;flex:1;min-width:0;background:transparent' app/src/main/java/com/xinyv/median/HomePage.java  # impl: 纯样式：首页搜索框 CSS 片段（字号用 rem 才能跟随 textZoom，D-08）
require_text 'MAINACTIVITY-09' 'InternalNavigationPolicy.canHandleCommand' app/src/main/java/com/xinyv/median/MainActivity.java
require_text 'MAINACTIVITY-10' 'InternalNavigationPolicy.shouldClearHomeTrust' app/src/main/java/com/xinyv/median/MainActivity.java
if rg -n '网页无权调用浏览器内部功能|proceduralScriptForHost|AggressivePerformanceController|PerformanceHintManager|preferredRefreshRate|THREAD_PRIORITY_DISPLAY' app/src/main/java/com/xinyv/median; then
  fail "GUARD-06" 'Intrusive internal-command errors or continuous/aggressive page work returned.'
fi
if rg -n 'MutationObserver' app/src/main/java/com/xinyv/median --glob '!ConnectionPreconnectScript.java'; then
  fail "GUARD-07" 'Page mutation observers are limited to the bounded document-head connection hint.'
fi
python3 - <<'PY'
from pathlib import Path
import json
import re

source = Path('app/src/main/java/com/xinyv/median/ConnectionPreconnectScript.java').read_text(encoding='utf-8')
literals = re.findall(r'"(?:\\.|[^"\\])*"', source)
script = ''.join(json.loads(value) for value in literals)
# Lock the entire observer callback and teardown, not just the observer's file location.
# It can only await document.head, disconnects before adding at most four hints,
# and always expires after two seconds even if the head never appears.
bounded_suffix = (
    '],m=null,t=0;function stop(){if(m)m.disconnect();if(t)clearTimeout(t);}'
    'function add(){var h=document.head;if(!h)return false;stop();'
    "for(var i=0;i<a.length;i++){if(s.length>=4||s.indexOf(a[i])>=0)continue;s.push(a[i]);var p=document.createElement('link');"
    "p.rel='preconnect';p.href=a[i];p.setAttribute('data-median-connection','');h.appendChild(p);"
    "var d=document.createElement('link');d.rel='dns-prefetch';d.href=a[i];h.appendChild(d);}return true;}"
    'if(!add()){m=new MutationObserver(add);m.observe(document,{childList:true,subtree:true});'
    't=setTimeout(stop,2000);}}catch(_){}})();'
)
assert script.endswith(bounded_suffix), 'Connection hints must retain the bounded head-only observer and complete teardown'
assert source.count('MutationObserver') == 1 and script.count('.observe(') == 1, 'Only one document-head observer is allowed'
assert script.count('setTimeout(') == 1 and script.count('document.head') == 1, 'Connection hints must have only their single head wait and two-second timeout'
print('Bounded document-head connection observer constraints passed')
PY
# Manual picking has bounded style reads (32 normally, 132 for explicit tile groups); background scans stay banned.
if rg -n 'getComputedStyle' app/src/main/java/com/xinyv/median --glob '!AdPickerScript.java'; then
  fail "GUARD-08" 'Computed styles must only be read by the bounded manual element picker.'
fi
require_text 'ADPICKERSCRIPT-01' 'styleReads.length>=(limit||32)' app/src/main/java/com/xinyv/median/AdPickerScript.java
if [ -e app/src/main/java/com/xinyv/median/PageDarkening.java ] ||
   rg -n 'PageDarkening|darkScriptHandlers|installDocumentStartDarkMode|applyPageDarkFallback|getComputedStyle' \
      app/src/main/java/com/xinyv/median/MainActivity.java; then
  fail "GUARD-09" 'DOM-scanning dark mode must remain completely removed.'
fi
python3 - <<'PY'
from pathlib import Path
text = Path('app/src/main/java/com/xinyv/median/MainActivity.java').read_text(encoding='utf-8')
on_create = text.index('protected void onCreate(Bundle state)')
on_create_end = text.index('private void initializeInitialWebView()', on_create)
startup = text[on_create:on_create_end]
assert startup.index('setTheme(') < startup.index('super.onCreate(state)'), 'Dark theme must be selected before Activity creation'
assert startup.index('beginStartupLoad(state, getIntent())') < startup.index('buildUi()'), 'Disk decoding must overlap UI and WebView construction'
assert startup.index('postAfterUiTransition(new Runnable()') < startup.index('initializeInitialWebView();'), 'WebView creation must follow the native first-frame post'
assert startup.index('beginWebViewStartup();') < startup.index('buildUi()'), 'Provider preparation must overlap native UI construction'
assert 'WebViewStartupCompat.startUpWebView(webViewStartupExecutor' in startup, 'Provider startup must use its dedicated executor'
initial_start = text.index('private void initializeInitialWebView()')
initial_end = text.index('private void beginStartupLoad(', initial_start)
initial = text[initial_start:initial_end]
assert 'showHome()' not in initial and '.loadUrl(' not in initial and 'loadDataWithBaseURL' not in initial, 'Initial WebView construction must not race a placeholder navigation'
complete_start = text.index('private void completeStartup(')
complete_end = text.index('private void scheduleDeferredStartupWork()', complete_start)
complete = text[complete_start:complete_end]
assert complete.count('loadInput(') == 1 and 'webView.loadUrl(' not in complete, 'Startup completion must issue at most one direct navigation'
gate_start = text.index('private void maybeCompleteStartup()')
gate_end = text.index('private void completeStartup(', gate_start)
gate = text[gate_start:gate_end]
assert 'startupReadiness.claimPost()' in gate and 'postAfterUiTransition' in gate and 'startupReadiness.begin()' in gate, 'Cold start must wait for resumed first-frame dispatch'
transition_start = text.index('private void postAfterUiTransition(')
transition_end = text.index('private void showSearchEngineDialog()', transition_start)
transition = text[transition_start:transition_end]
assert 'addOnAttachStateChangeListener' in transition and 'postOnAnimation' in transition, 'Cold start must cross view attachment and a real frame'
prepare_start = text.index('private void prepareNetworkDestination(')
prepare_end = text.index('private void loadNetworkUrl(', prepare_start)
prepare = text[prepare_start:prepare_end]
assert prepare.index('applyPageAccessPolicy') < prepare.index('applySiteSettings'), 'Destination network access must be restored before site policy'
legacy_start = text.index('public boolean shouldOverrideUrlLoading(WebView view, String url)')
modern_start = text.index('public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest request)', legacy_start)
intercept_start = text.index('public WebResourceResponse shouldInterceptRequest', modern_start)
for callback in (text[legacy_start:modern_start], text[modern_start:intercept_start]):
    assert callback.index('shouldBlockPageNavigation(') < callback.index('if (view != webView)') < callback.index('prepareNetworkDestination('), 'Navigation rules must use the source host and also protect background tabs'
    assert callback.index('rememberMainFrameNavigation(') < callback.index('prepareNetworkDestination('), 'The accepted main-frame request must retain its source before destination settings change'
modern = text[modern_start:intercept_start]
assert modern.index('!request.isForMainFrame()') < modern.index('shouldBlockPageNavigation('), 'Subframes must not enter main-frame navigation protection'
navigation_start = text.index('private boolean shouldBlockPageNavigation(')
navigation_end = text.index('private boolean handleNavigation(', navigation_start)
navigation = text[navigation_start:navigation_end]
assert 'adBlock.shouldBlock(target, sourceHost, "text/html", true)' in navigation, 'Navigation rules must use document type and the initiating host'
assert navigation.index('guard.shouldBlockNavigation(') < navigation.index('adBlock.isExplicitlyAllowed(target, sourceHost, "text/html", true)'), 'The drag heuristic must honor scoped document allow rules without checking them on every normal navigation'
history_start = text.index('public void doUpdateVisitedHistory(')
history_end = text.index('public boolean onRenderProcessGone(', history_start)
assert 'rememberNavigationSourceDocument(view, url)' in text[history_start:history_end], 'SPA URL updates must preserve the gesture on the same document'
request_start = text.index('private WebResourceResponse interceptRequest(WebView source, WebResourceRequest request)')
request_end = text.index('private boolean cachedAdBlockActive(', request_start)
request = text[request_start:request_end]
assert 'boolean mainFrame = request.isForMainFrame();' in request, 'Request policy must use the actual main-frame flag'
assert 'MainFrameNavigationContext.Snapshot initiating = mainFrame &&' in request and 'navigationContext != null && requestUri != null' in request and '? navigationContext.take(requestUri.toString(), true) : null;' in request, 'Only an exact matching modern main frame may consume initiating policy'
assert 'initiating.sourceHost' in request and 'initiating.protectionEnabled && adBlockEnabled' in request, 'Main-frame rules must retain both source domain and source filtering state'
assert 'adBlock.shouldBlock(requestUri, ruleHost, accept, mainFrame)' in request, 'Request rules must use the retained initiating host and actual main-frame flag'
assert 'source.getUrl(' not in request and 'source.evaluateJavascript(' not in request, 'Request-thread fallback must use cached state without calling WebView UI methods'
assert 'gestureGuard.shouldBlockNavigation(' in request and 'adBlock.isExplicitlyAllowed(requestUri, ruleHost, "text/html", true)' in request, 'Main-frame requests missing override callbacks must apply touch protection and document exceptions'
assert text.count('target.reload();') == 1 and text.count('target.goForward();') == 1, 'Native reload/forward must clear pending main-frame source context through their wrappers'
back_start = text.index('private void goBackHistorySteps(')
back_end = text.index('private boolean goBackToPreviousDocument(', back_start)
back_handler = text[back_start:back_end]
assert 'clearMainFrameNavigation(target);' in back_handler and 'prepareHistoryConnectionHints(target, -steps);' in back_handler and 'target.goBackOrForward(-steps);' in back_handler, 'Back history steps must reset main-frame navigation and preconnect hints'
assert 'goBackHistorySteps(target, 1);' in text[text.index('private void goBackWebView('):back_start], 'Back tap must use the guarded history wrapper'
assert 'goBackHistorySteps(target, steps);' in text[text.index('private boolean goBackToPreviousDocument('):text.index('private int errorPageBackSteps(', back_start)], 'Error-page back must use the guarded history wrapper'
assert 'watchInitialNetworkNavigation(target, url);' in text and '.acknowledge(url)' in text, 'First network navigation must have progress-qualified recovery'
page_start = text[text.index('public void onPageStarted(WebView view, String url'):text.index('public void onPageCommitVisible(WebView view, String url')]
assert page_start.index('gestureGuard.hasRecentDrag(') < page_start.index('gestureGuard.onNavigationAccepted(') < page_start.index('gestureGuard.onPageStarted(') < page_start.index('rememberNavigationSourceDocument(view, url)'), 'A verified drag must survive providers starting POST before the request callback'
assert 'acknowledgeInitialNavigation' not in page_start, 'onPageStarted may fire at the stuck 10-percent state'
assert 'newProgress > 10' in text and 'onPageCommitVisible' in text, 'Initial navigation may retire only after real progress or commit'
assert 'homeToken != null && homeToken.equals(message)' in text, 'Homepage commands must use an already-issued token-authenticated prompt channel'
prompt_start = text.index('public boolean onJsPrompt(')
prompt_end = text.index('public void onShowCustomView(', prompt_start)
prompt = text[prompt_start:prompt_end]
assert 'isHomeUrl(view.getUrl())' in prompt and 'view.post(new Runnable()' in prompt, 'Homepage command must be validated and deferred until the prompt callback returns'
assert prompt.index('result.confirm("")') < prompt.index('view.post(new Runnable()'), 'Prompt must be resolved before command dispatch'
refresh_start = text.index('refreshButton.setOnClickListener(')
refresh_end = text.index('refreshButton.setOnLongClickListener(', refresh_start)
refresh = text[refresh_start:refresh_end]
assert refresh.index('renderedHomeKeys.remove(webView)') < refresh.index('showHome()'), 'Homepage refresh must bypass the rendered-page cache'
offline_start = text.index('private void prepareOfflineDestination(')
offline_end = text.index('private void prepareNetworkDestination(', offline_start)
offline = text[offline_start:offline_end]
assert 'appliedSiteSettings.remove(target)' in offline and 'setJavaScriptEnabled(false)' in offline, 'Offline state must invalidate the cached online site policy'
home_start = text.index('private void prepareHomeDestination(')
home_end = offline_start
home = text[home_start:home_end]
assert 'setJavaScriptEnabled(true)' in home and 'setBlockNetworkImage(false)' in home, 'Homepage state must recover from restrictive page settings'
assert 'setAlgorithmicDarkeningAllowed(settings, false)' in home, 'Internal pages must explicitly clear native page darkening'
performance_start = text.index('private void applyPerformanceMode(WebView target)')
performance_end = text.index('private void applyDesktopMode()', performance_start)
assert 'setBlockNetworkLoads' not in text[performance_start:performance_end], 'Performance tuning must not mutate page access policy'
native_start = text.index('private void applyDarkMode(WebView target)')
native_end = text.index('private boolean darkModeEnabled(WebView target)', native_start)
native = text[native_start:native_end]
assert 'WebSettingsCompat.setAlgorithmicDarkeningAllowed' in native, 'Native WebView darkening missing'
assert 'evaluateJavascript' not in native and 'loadUrl(' not in native, 'Dark toggles must not inject or reload page scripts'
policy_start = native_end
policy_end = text.index('private boolean isMediaCompatibilityHost', policy_start)
assert 'isMediaCompatibilityHost' not in text[policy_start:policy_end], 'Dark mode must not exempt YouTube or media hosts'
PY
require_regex 'WEBVIEWFEATURE-02' 'DOCUMENT_START_SCRIPT:1' app/src/main/java/androidx/webkit/WebViewFeature.java
require_regex 'WEBVIEWGLUECOMMUNICATOR-01' 'org.chromium.support_lib_glue.SupportLibReflectionUtil' app/src/main/java/androidx/webkit/internal/WebViewGlueCommunicator.java
require_regex 'WEBVIEWCOMPAT-01' 'class WebViewCompat' app/src/main/java/androidx/webkit/WebViewCompat.java
require_regex 'WEBVIEWFEATURE-03' 'class WebViewFeature' app/src/main/java/androidx/webkit/WebViewFeature.java
require_regex 'WEBVIEWPROVIDERFACTORYBOUNDARYINTERFACE-02' 'interface WebViewProviderFactoryBoundaryInterface' app/src/main/java/org/chromium/support_lib_boundary/WebViewProviderFactoryBoundaryInterface.java
require_regex 'MANIFEST-01' 'android:allowBackup="false"' app/src/main/AndroidManifest.xml
require_regex 'MANIFEST-02' 'android:exported="false"' app/src/main/AndroidManifest.xml
require_regex 'MANIFEST-03' 'android.permission.REQUEST_INSTALL_PACKAGES' app/src/main/AndroidManifest.xml
require_text 'MANIFEST-04' 'android:authorities="${applicationId}.downloads"' app/src/main/AndroidManifest.xml
require_regex 'GRADLEW-01' 'EXPECTED_SHA256=b2e9488498a2495d12f499d55c9a16fc48b1961ef051d384e13276e333de9f9b' gradlew
python3 - <<'PY'
from pathlib import Path
import re
# PR #49 指出 Gradle 版本/SHA 写在 gradlew、gradlew.bat、wrapper properties 三处，升版本必然漏改一处。
# 这里锁住单一事实：gradlew 的 VERSION/SHA256 必须与 wrapper properties、gradlew.bat 逐字一致。
props = Path('gradle/wrapper/gradle-wrapper.properties').read_text(encoding='utf-8')
sh = Path('gradlew').read_text(encoding='utf-8')
bat = Path('gradlew.bat').read_text(encoding='utf-8')
version = re.search(r'^VERSION=(\S+)$', sh, re.M).group(1)
sha = re.search(r'^EXPECTED_SHA256=([0-9a-f]{64})$', sh, re.M).group(1)
assert f'distributionUrl=https\\://services.gradle.org/distributions/gradle-{version}-bin.zip' in props, 'gradlew VERSION != wrapper distributionUrl'
assert f'distributionSha256Sum={sha}' in props, 'gradlew EXPECTED_SHA256 != wrapper distributionSha256Sum'
assert re.search(r'set "VERSION=(\S+)"', bat).group(1) == version, 'gradlew.bat VERSION != gradlew VERSION'
assert re.search(r'set "EXPECTED_SHA256=([0-9a-f]{64})"', bat).group(1) == sha, 'gradlew.bat EXPECTED_SHA256 != gradlew EXPECTED_SHA256'
PY
require_text 'OFFLINECONTENTPROVIDER-01' 'BuildConfig.APPLICATION_ID + ".offline"' app/src/main/java/com/xinyv/median/OfflineContentProvider.java
require_text 'MANIFEST-05' 'android:taskAffinity="${applicationId}.private"' app/src/main/AndroidManifest.xml
require_text 'USERSCRIPTNETWORK-01' 'NetworkSecurity.isCredentialHeader(name)' app/src/main/java/com/xinyv/median/UserScriptNetwork.java
require_text 'ADAPTIVEDOWNLOADSERVICE-01' 'NetworkSecurity.isCredentialHeader(name)' app/src/main/java/com/xinyv/median/AdaptiveDownloadService.java
require_text 'ADAPTIVEDOWNLOADSERVICE-02' 'parseContentRange(connection.getHeaderField("Content-Range"))' app/src/main/java/com/xinyv/median/AdaptiveDownloadService.java
require_text 'MAINACTIVITY-11' 'sameSecureOrigin(pendingPermissionOrigin, webView.getUrl())' app/src/main/java/com/xinyv/median/WebPermissionController.java
require_text 'USERSCRIPTSTORE-01' "String(location.hostname||'').toLowerCase()==='median.invalid'" app/src/main/java/com/xinyv/median/UserScriptStore.java
require_text 'MAINACTIVITY-12' 'coldTabStateLimit(performanceMode)' app/src/main/java/com/xinyv/median/MainActivity.java
require_text 'MAINACTIVITY-13' 'WebViewPolicy.applySecureDefaults(settings, WebSettings.LOAD_DEFAULT)' app/src/main/java/com/xinyv/median/MainActivity.java
require_text 'PRIVATEACTIVITY-01' 'WebViewPolicy.applySecureDefaults(settings, WebSettings.LOAD_NO_CACHE)' app/src/main/java/com/xinyv/median/PrivateActivity.java
require_text 'WEBVIEWPOLICY-01' 'settings.setBlockNetworkLoads(false)' app/src/main/java/com/xinyv/median/WebViewPolicy.java
pin_impl 'MAINACTIVITY-14' 'final BaseAdapter tabAdapter' app/src/main/java/com/xinyv/median/MainActivity.java  # impl: 局部变量声明形状
if rg -n 'spareWebView|scheduleWebViewPrewarm|allowPrewarmedWebView' app/src/main/java/com/xinyv/median; then
  fail "GUARD-10" 'Disabled speculative WebView prewarming must stay removed.'
fi
require_text 'BROWSERDATASTORE-01' 'if (!changed) return' app/src/main/java/com/xinyv/median/BrowserDataStore.java
require_text 'BROWSERDATASTORE-02' 'if (!dirty) return' app/src/main/java/com/xinyv/median/BrowserDataStore.java
require_text 'BROWSERDATASTORE-03' 'bookmarkSnapshot = new ArrayList<Bookmark>(bookmarks)' app/src/main/java/com/xinyv/median/BrowserDataStore.java
require_text 'BROWSERDATASTORE-04' 'sameNormalizedUrl(item.url, normalized)' app/src/main/java/com/xinyv/median/BrowserDataStore.java
require_text 'BROWSERDATASTORE-05' 'io.postDelayed(writer, WRITE_RETRY_MS)' app/src/main/java/com/xinyv/median/BrowserDataStore.java
require_text 'USERSCRIPTSTORE-02' 'matchCache.put(url, stable)' app/src/main/java/com/xinyv/median/UserScriptStore.java
require_text 'SCRIPTVALUESTORE-01' 'LinkedHashMap<String, JSONObject> cache' app/src/main/java/com/xinyv/median/ScriptValueStore.java
require_text 'MAINACTIVITY-15' 'OmniboxInput.looksLikeWebAddress(text)' app/src/main/java/com/xinyv/median/MainActivity.java
require_text 'PRIVATEACTIVITY-02' 'OmniboxInput.looksLikeWebAddress(value)' app/src/main/java/com/xinyv/median/PrivateActivity.java
pin_impl 'MAINACTIVITY-16' 'row.setForeground(null)' app/src/main/java/com/xinyv/median/MainActivity.java  # impl: 纯样式：行前景复位
# 行高基数 48/60dp 仍在（现在会按 fontScale 增长，故只 pin 基数表达式）
pin_impl 'MAINACTIVITY-17' 'detailText.length() == 0 ? 48 : 60' app/src/main/java/com/xinyv/median/MainActivity.java  # impl: 行高尺寸常量
if rg -n 'sheetCard|row\.setBackground\(roundRect' app/src/main/java/com/xinyv/median/MainActivity.java; then
  fail "GUARD-11" 'Action-sheet rows must stay flat, compact and theme-safe.'
fi
pin_impl 'MAINACTIVITY-18' 'button.setBackground(null)' app/src/main/java/com/xinyv/median/MainActivity.java  # impl: 纯样式：按钮背景复位
if rg -n 'selectableItemBackground|selectableBorderless' app/src/main/java/com/xinyv/median/MainActivity.java; then
  fail "GUARD-12" 'Theme-bound selectable drawables must stay out of runtime chrome.'
fi
pin_impl 'MAINACTIVITY-19' 'showHomeCustomization()' app/src/main/java/com/xinyv/median/MainActivity.java  # impl: 私有方法名
pin_impl 'MAINACTIVITY-20' 'private void showBrowsingSettings()' app/src/main/java/com/xinyv/median/MainActivity.java  # impl: 私有方法名
pin_impl 'MAINACTIVITY-21' 'private void showExtensionSettings()' app/src/main/java/com/xinyv/median/MainActivity.java  # impl: 私有方法名
pin_impl 'MAINACTIVITY-22' 'private void showPrivacyDataSettings()' app/src/main/java/com/xinyv/median/MainActivity.java  # impl: 私有方法名
# r6 / E-19b：主题行文案已外置（res `menu_item_theme`），原来 pin 中文串会随外置恒红。
# 改成 pin「资源 key + 三态标签」的用法形状：既保住 r2「主题是三态」这条语义，又不 pin 文案本身。
pin_impl 'MAINACTIVITY-23' 'getString(R.string.menu_item_theme, ThemeMode.label(themeMode))' app/src/main/java/com/xinyv/median/MainActivity.java  # impl: UI 文案资源用法（r2 起主题为三态）
pin_impl 'MAINACTIVITY-23b' '<string name="menu_item_theme">主题' app/src/main/res/values/strings.xml  # impl: 主题行资源文案（key→文案，与 23 合起来才等于原断言）
pin_impl 'MAINACTIVITY-24' 'private void applyThemeMode(String mode, boolean persist)' app/src/main/java/com/xinyv/median/MainActivity.java  # impl: 私有方法名（r2 起三态主题）
pin_impl 'MAINACTIVITY-25' 'private void startAdPicker()' app/src/main/java/com/xinyv/median/MainActivity.java  # impl: 私有方法名
require_text 'ADPICKERSCRIPT-02' "listen('touchstart',touchStart)" app/src/main/java/com/xinyv/median/AdPickerScript.java
require_text 'ADPICKERSCRIPT-03' "listen('touchend',touchEnd)" app/src/main/java/com/xinyv/median/AdPickerScript.java
require_text 'MAINACTIVITY-26' 'AdPickerScript.validate(selector, requirePickedIdentity)' app/src/main/java/com/xinyv/median/MainActivity.java
require_text 'ADPICKERSCRIPT-04' 'confirmButton.onclick' app/src/main/java/com/xinyv/median/AdPickerScript.java
pin_impl 'ADPICKERSCRIPT-05' '手动输入' app/src/main/java/com/xinyv/median/AdPickerScript.java  # impl: UI 文案
pin_impl 'MAINACTIVITY-27' 'private void startQrScan()' app/src/main/java/com/xinyv/median/MainActivity.java  # impl: 私有方法名
if rg -n 'int riskScore|String riskSummary|analyzeRisk|boolean quarantined|String disabledReason' app/src/main/java/com/xinyv/median; then
  fail "GUARD-13" 'Obsolete userscript risk scoring or quarantine code found.'
fi
pin_impl 'OVERLAYCONTROLLER-01' 'void navigateBack()' app/src/main/java/com/xinyv/median/OverlayController.java  # impl: 方法名
pin_impl 'OVERLAYCONTROLLER-02' 'void dismissForNavigation()' app/src/main/java/com/xinyv/median/OverlayController.java  # impl: 方法名
pin_impl 'OVERLAYCONTROLLER-03' 'if (dismissingView != removing) return;' app/src/main/java/com/xinyv/median/OverlayController.java  # impl: C-06 迟到的关闭动画不得移除新 overlay
if rg -n 'activeOverlay|overlayDismissInProgress|overlayDismissingView|overlayDismissingPanel|overlayDismissCompletion|activeOverlayPanel|activeOverlaySheet|overlayDismissForNavigation|navigateOverlayBack' app/src/main/java/com/xinyv/median/MainActivity.java; then
  fail "GUARD-38" 'Overlay state and lifecycle must stay in OverlayController.'
fi
pin_impl 'MAINACTIVITY-30' 'SHEET_ROW_TOGGLE_ON' app/src/main/java/com/xinyv/median/MainActivity.java  # impl: 纯样式：开关色常量名
require_text 'BACKGROUNDEXECUTOR-01' 'new ArrayBlockingQueue<Runnable>' app/src/main/java/com/xinyv/median/BackgroundExecutor.java
if rg -n 'CallerRunsPolicy|new LinkedBlockingQueue<Runnable>()' app/src/main/java/com/xinyv/median/MainActivity.java; then
  fail "GUARD-14" 'Background queues must stay bounded and never fall back to the UI caller.'
fi
require_text 'BACKGROUNDEXECUTOR-02' 'new ThreadPoolExecutor.DiscardOldestPolicy()' app/src/main/java/com/xinyv/median/BackgroundExecutor.java
pin_impl 'MAINACTIVITY-31' 'private boolean executeTask(ExecutorService executor, Runnable task)' app/src/main/java/com/xinyv/median/MainActivity.java  # impl: 私有方法签名
pin_impl 'MAINACTIVITY-32' 'private void beginStartupLoad' app/src/main/java/com/xinyv/median/MainActivity.java  # impl: 私有方法名
pin_impl 'MAINACTIVITY-33' 'startupExecutor = BackgroundExecutor.create(2, 8, "median-startup", false)' app/src/main/java/com/xinyv/median/MainActivity.java  # impl: 线程池容量与线程名调参
pin_impl 'STARTUPDATALOADER-01' 'private int remaining = 2;' app/src/main/java/com/xinyv/median/StartupDataLoader.java  # impl: 字段声明与初值
pin_impl 'MAINACTIVITY-34' 'startupDataLoader = new StartupDataLoader(' app/src/main/java/com/xinyv/median/MainActivity.java  # impl: 内部装配语句
require_text 'MAINACTIVITY-35' 'startupDataLoader.close();' app/src/main/java/com/xinyv/median/MainActivity.java
pin_impl 'MAINACTIVITY-36' 'startupScriptPayloads = load.scriptPayloads' app/src/main/java/com/xinyv/median/MainActivity.java  # impl: 内部赋值语句
pin_impl 'MAINACTIVITY-37' 'initializeInitialWebView();' app/src/main/java/com/xinyv/median/MainActivity.java  # impl: 内部调用点（先后顺序由下方 Python 生命周期断言保证）
if rg -n 'startUpWebView\((scriptExecutor|startupExecutor)' app/src/main/java/com/xinyv/median/MainActivity.java; then
  fail "GUARD-15" 'Provider startup must not share the script queue or the short-lived disk decoder.'
fi
if rg -n 'warmLocalIndexes' app/src/main/java/com/xinyv/median; then
  fail "GUARD-16" 'Optional download/offline indexes must remain lazy.'
fi
if rg -n 'webViewStartupFallback|webViewStartupComplete|WebViewCompat.startUpWebView' app/src/main/java/com/xinyv/median/PrivateActivity.java; then
  fail "GUARD-17" 'Private browsing startup must not wait on optional asynchronous WebView startup.'
fi
pin_impl 'PRIVATEACTIVITY-03' 'startupExecutor = BackgroundExecutor.create(1, 4, "median-private-startup", false)' app/src/main/java/com/xinyv/median/PrivateActivity.java  # impl: 线程池容量与线程名调参
pin_impl 'PRIVATEACTIVITY-04' '@Override public void run() { initializePrivateWebView(); }' app/src/main/java/com/xinyv/median/PrivateActivity.java  # impl: 匿名类语句形状
require_text 'PRIVATEACTIVITY-05' 'completedExecutor.shutdown();' app/src/main/java/com/xinyv/median/PrivateActivity.java
require_text 'PRIVATEACTIVITY-06' '!cookieResetComplete || !filterRulesReady' app/src/main/java/com/xinyv/median/PrivateActivity.java
require_text 'PRIVATEACTIVITY-07' 'startupReadiness.claimPost()' app/src/main/java/com/xinyv/median/PrivateActivity.java
require_text 'PRIVATEACTIVITY-08' 'postAfterAttachedFrame(complete)' app/src/main/java/com/xinyv/median/PrivateActivity.java
require_text 'PRIVATEACTIVITY-09' 'addOnAttachStateChangeListener' app/src/main/java/com/xinyv/median/PrivateActivity.java
require_text 'PRIVATEACTIVITY-10' 'initialNavigationGuard.acknowledge(url)' app/src/main/java/com/xinyv/median/PrivateActivity.java
require_text 'PRIVATEACTIVITY-11' 'scheduleInitialNavigationRetry(webView, pendingNavigation, 250L)' app/src/main/java/com/xinyv/median/PrivateActivity.java
if rg -n 'filterCompileThread|new Thread\(' app/src/main/java/com/xinyv/median/PrivateActivity.java ||
   [ "$(rg -c 'new Thread\(' app/src/main/java/com/xinyv/median/BackgroundExecutor.java)" -ne 1 ]; then
  fail "GUARD-18" 'Private startup work must stay behind its single bounded-executor ThreadFactory.'
fi
require_text 'WEBVIEWSTARTUPCOMPAT-01' 'ASYNC_WEBVIEW_STARTUP_V2' app/src/main/java/androidx/webkit/WebViewStartupCompat.java
pin_impl 'MAINACTIVITY-38' 'renderedHomeKeys.put(webView, renderKey)' app/src/main/java/com/xinyv/median/MainActivity.java  # impl: 内部缓存写入语句
pin_impl 'MAINACTIVITY-39' 'registerPredictiveBack()' app/src/main/java/com/xinyv/median/MainActivity.java  # impl: 私有方法名
pin_impl 'MAINACTIVITY-40' 'private boolean isCurrentPageCallback(WebView source, long sequence)' app/src/main/java/com/xinyv/median/MainActivity.java  # impl: 私有方法签名
require_text 'PAGEASSISTANT-01' 'requestGeneration != speechGeneration' app/src/main/java/com/xinyv/median/PageAssistant.java
require_text 'USERSCRIPTSTORE-03' 'handler.postDelayed(writer, WRITE_DELAY_MS)' app/src/main/java/com/xinyv/median/UserScriptStore.java
{ [ "$(rg -l 'LocalDataIo.acquire\(\)' app/src/main/java/com/xinyv/median/{BrowserDataStore,SiteSettingsStore,UserScriptStore}.java | wc -l)" -eq 3 ] || fail "STORE-01" 'LocalDataIo.acquire() must be used by exactly the three shared-handler stores (BrowserDataStore/SiteSettingsStore/UserScriptStore).'; }
if rg -q 'HandlerThread' app/src/main/java/com/xinyv/median/{BrowserDataStore,SiteSettingsStore,UserScriptStore}.java; then
  fail "STORE-02" 'Store classes must share LocalDataIo instead of owning a HandlerThread.'
fi
pin_impl 'FILTERSUBSCRIPTIONSTORE-01' 'BackgroundExecutor.create(1, 1, "median-filter", false)' app/src/main/java/com/xinyv/median/FilterSubscriptionStore.java  # impl: 线程池容量与线程名调参
pin_impl 'PASSWORDVAULT-02' 'BackgroundExecutor.create(1, 32, "median-vault", false)' app/src/main/java/com/xinyv/median/PasswordVault.java  # impl: 线程池容量与线程名调参
require_text 'BACKGROUNDEXECUTOR-03' 'THREAD_STACK_BYTES = 512L * 1024L' app/src/main/java/com/xinyv/median/BackgroundExecutor.java
if rg -n 'Executors\.newFixedThreadPool|Executors\.newCachedThreadPool' \
    app/src/main/java/com/xinyv/median/FilterSubscriptionStore.java \
    app/src/main/java/com/xinyv/median/PasswordVault.java; then
  fail "GUARD-19" 'Optional service queues must remain bounded.'
fi
if rg -n 'WifiManager|WifiLock|ACCESS_WIFI_STATE' app/src/main/java/com/xinyv/median/MainActivity.java app/src/main/AndroidManifest.xml; then
  fail "GUARD-20" 'Foreground browsing must not hold a Wi-Fi performance lock.'
fi
require_text 'SITESETTINGSSTORE-01' 'handler.postDelayed(writer, WRITE_DELAY_MS)' app/src/main/java/com/xinyv/median/SiteSettingsStore.java
pin_impl 'MOTION-01' 'bar.setProgress(to, true)' app/src/main/java/com/xinyv/median/Motion.java  # impl: 动画参数
pin_impl 'MAINACTIVITY-41' 'homeCustomization().show(backAction)' app/src/main/java/com/xinyv/median/MainActivity.java  # impl: 内部调用形状
pin_impl 'HOMECUSTOMIZATIONCONTROLLER-01' 'showHomeCustomizationPanel()' app/src/main/java/com/xinyv/median/HomeCustomizationController.java  # impl: 私有方法名
if rg -Fq 'if (!isHomeUrl(currentPageUrl)) showHome();' app/src/main/java/com/xinyv/median/MainActivity.java; then
  fail "GUARD-21" 'Opening homepage settings must not replace the current browsing page.'
fi
require_text 'BROWSERICONVIEW-01' 'SETTINGS = 19' app/src/main/java/com/xinyv/median/BrowserIconView.java
pin_impl 'IC_LAUNCHER_FOREGROUND-01' 'android:strokeLineCap="round"' app/src/main/res/drawable/ic_launcher_foreground.xml  # impl: 纯样式：图标描边端点
pin_impl 'LAUNCHER_COLORS-01' '<color name="launcher_background">#181A1F</color>' app/src/main/res/values/launcher_colors.xml  # impl: 纯样式：启动图标底色
pin_impl 'IC_LAUNCHER_FOREGROUND-02' 'android:strokeColor="#E7E9ED"' app/src/main/res/drawable/ic_launcher_foreground.xml  # impl: 纯样式：图标描边色
pin_impl 'IC_LAUNCHER_FOREGROUND-03' 'android:strokeColor="#7D8590"' app/src/main/res/drawable/ic_launcher_foreground.xml  # impl: 纯样式：图标描边色
pin_impl 'IC_LAUNCHER_FOREGROUND-04' 'android:pathData="M31,28L84,43L41,81Z"' app/src/main/res/drawable/ic_launcher_foreground.xml  # impl: 纯样式：图标路径数据
pin_impl 'IC_LAUNCHER_FOREGROUND-05' 'android:pathData="M31,28L62.5,62"' app/src/main/res/drawable/ic_launcher_foreground.xml  # impl: 纯样式：图标路径数据
pin_impl 'IC_LAUNCHER-01' '<monochrome android:drawable="@drawable/ic_launcher_foreground" />' app/src/main/res/mipmap-anydpi-v33/ic_launcher.xml  # impl: 纯样式：图标资源引用
require_text 'MAINACTIVITY-42' 'scriptStore.buildDocumentStartPayloads(token)' app/src/main/java/com/xinyv/median/MainActivity.java
require_text 'ADBLOCKENGINE-01' 'MAX_LINES = 1100000' app/src/main/java/com/xinyv/median/AdBlockEngine.java
require_text 'ADBLOCKENGINE-02' 'MAX_PACKED_DOMAIN_RULES = 1000000' app/src/main/java/com/xinyv/median/AdBlockEngine.java
require_text 'ADBLOCKENGINE-03' 'class PackedDomainSet' app/src/main/java/com/xinyv/median/AdBlockEngine.java
require_text 'DEFLATE-01' 'for compression_level in range(6, 10)' tools/deflate_raw.py
require_text 'DEFLATE-02' 'for memory_level in range(5, 10)' tools/deflate_raw.py
require_text 'DEFLATE-03' 'for compression_level in range(10, 13)' tools/deflate_raw.py
require_text 'DEFLATE-04' 'zopfli_candidate(payload, consider)' tools/deflate_raw.py
require_text 'BUILD500KB-02' '--verity-enabled false' tools/build_500kb_apk.sh
if rg -n 'buildDocumentStartScripts|recordExecutionResult|lastCostMs|__mreport' app/src/main/java/com/xinyv/median; then
  fail "GUARD-22" 'Per-script document registration or execution telemetry returned.'
fi
if rg -n 'pathData="M35,69V40L54,61L73,40V69"|strokeColor="#2DD4FF"|M27,73V47C27,38' app/src/main/res/drawable/ic_launcher*.xml; then
  fail "GUARD-23" 'Legacy letter or terminal launcher artwork found.'
fi
require_text 'MAINACTIVITY-43' 'interceptHomeAsset(source, requestUri)' app/src/main/java/com/xinyv/median/MainActivity.java
require_text 'MAINACTIVITY-44' 'HomeOpenPolicy.restoresLast' app/src/main/java/com/xinyv/median/MainActivity.java
pin_impl 'MAINACTIVITY-45' 'tab.url = configuredHomeUrl()' app/src/main/java/com/xinyv/median/MainActivity.java  # impl: 内部赋值语句
require_text 'MAINACTIVITY-46' 'home-custom' app/src/main/java/com/xinyv/median/MainActivity.java
require_text 'HOMEPAGE-02' "sandbox='allow-scripts allow-forms allow-popups allow-popups-to-escape-sandbox allow-top-navigation-by-user-activation'" app/src/main/java/com/xinyv/median/HomePage.java
require_text 'CUSTOMHOMEHTML-01' "connect-src 'none'" app/src/main/java/com/xinyv/median/CustomHomeHtml.java
require_text 'MAINACTIVITY-47' 'customHomeViews.contains(source) && !mainFrame && requestUri != null' app/src/main/java/com/xinyv/median/MainActivity.java
if rg -n 'allow-same-origin' app/src/main/java/com/xinyv/median/HomePage.java; then
  fail "GUARD-24" 'Custom homepage scripts must remain isolated from the trusted home origin.'
fi
require_text 'HOMEIMAGESTORE-01' 'WALLPAPER_MAX_DIMENSION = 2048' app/src/main/java/com/xinyv/median/HomeImageStore.java
pin_impl 'HOMEPAGE-03' 'LogoMarkup.renderPreset(options.logoStyle' app/src/main/java/com/xinyv/median/HomePage.java  # impl: 内部渲染调用形状
require_text 'LOGOMARKUP-01' 'MAX_VISIBLE_CODE_POINTS = 48' app/src/main/java/com/xinyv/median/LogoMarkup.java
pin_impl 'HOMEPAGE-04' 'options.logoLetterSpacing' app/src/main/java/com/xinyv/median/HomePage.java  # impl: 内部字段引用
require_text 'MAINACTIVITY-48' 'home_logo_gradient_angle' app/src/main/java/com/xinyv/median/MainActivity.java
require_text 'HOMEPAGE-05' "default-src 'none'; style-src 'unsafe-inline'; script-src 'unsafe-inline'; img-src 'self' data:" app/src/main/java/com/xinyv/median/HomePage.java
pin_impl 'HOMECUSTOMIZATIONCONTROLLER-02' 'CustomHomeCss.error(raw)' app/src/main/java/com/xinyv/median/HomeCustomizationController.java  # impl: 内部调用形状
pin_impl 'LOGOMARKUP-02' "class='logo-space'" app/src/main/java/com/xinyv/median/LogoMarkup.java  # impl: HTML 结构类名
if rg -n 'data:image/|Base64.*home.wallpaper|home.wallpaper.*Base64' app/src/main/java/com/xinyv/median; then
  fail "GUARD-25" 'Home images must be streamed locally instead of embedded into every HTML page.'
fi
require_text 'ADBLOCKENGINE-04' 'if (rule.thirdParty || rule.firstParty)' app/src/main/java/com/xinyv/median/AdBlockEngine.java
require_text 'ADBLOCKENGINE-05' 'RULE_MATCH_SCRATCH' app/src/main/java/com/xinyv/median/AdBlockEngine.java
require_text 'ADBLOCKENGINE-06' 'Set<String> includeDomains;' app/src/main/java/com/xinyv/median/AdBlockEngine.java
require_text 'ADBLOCKENGINE-07' 'rule.includeDomains != null' app/src/main/java/com/xinyv/median/AdBlockEngine.java
pin_impl 'MAINACTIVITY-49' 'private final ScriptTabStateStore scriptTabValues' app/src/main/java/com/xinyv/median/MainActivity.java  # impl: 字段声明形状
pin_impl 'MAINACTIVITY-50' 'scriptTabIds.put(view, scriptTabId(tab));' app/src/main/java/com/xinyv/median/MainActivity.java  # impl: 内部映射写入语句
pin_impl 'MAINACTIVITY-51' 'scriptTabValues.removeTab(tab.scriptTabId);' app/src/main/java/com/xinyv/median/MainActivity.java  # impl: 内部清理语句
require_text 'MAINACTIVITY-52' 'singleRendererSwap' app/src/main/java/com/xinyv/median/MainActivity.java
pin_impl 'MAINACTIVITY-53' 'private void makeRoomForRenderer()' app/src/main/java/com/xinyv/median/MainActivity.java  # impl: 私有方法名（顺序由下方 Python 断言保证）
python3 - <<'PY'
from pathlib import Path
text = Path('app/src/main/java/com/xinyv/median/MainActivity.java').read_text(encoding='utf-8')
start = text.index('private void activateTab(int index)')
end = text.index('private void closeCurrentTab()', start)
switch = text[start:end]
assert switch.index('makeRoomForRenderer();') < switch.index('acquireWebView()'), 'Cold tab allocation must release an older renderer before creating a new one'
PY
pin_impl 'MAINACTIVITY-54' 'releaseInactiveTabStates();' app/src/main/java/com/xinyv/median/MainActivity.java  # impl: 内部调用语句
require_text 'ADBLOCKENGINE-08' 'seen.add(selector)' app/src/main/java/com/xinyv/median/AdBlockEngine.java
if rg -n 'target\.contains\(selector\)' app/src/main/java/com/xinyv/median/AdBlockEngine.java; then
  fail "GUARD-26" 'Cosmetic selector de-duplication must remain hash-based.'
fi
require_text 'FILTERSUBSCRIPTIONSTORE-02' 'updateInFlight.compareAndSet(false, true)' app/src/main/java/com/xinyv/median/FilterSubscriptionStore.java
require_text 'FILTERSUBSCRIPTIONSTORE-03' 'manualUpdatePending.set(true)' app/src/main/java/com/xinyv/median/FilterSubscriptionStore.java
require_text 'FILTERSUBSCRIPTIONSTORE-04' 'collectUpdateTargets(runAutomatic)' app/src/main/java/com/xinyv/median/FilterSubscriptionStore.java
require_text 'MAINACTIVITY-55' 'cosmeticInjected.putIfAbsent(source, ticket)' app/src/main/java/com/xinyv/median/MainActivity.java
pin_impl 'MAINACTIVITY-56' 'services = new BrowserServices(this)' app/src/main/java/com/xinyv/median/MainActivity.java  # impl: 内部装配语句
require_text 'BOOKMARKFOLDERSTORE-01' 'class BookmarkFolderStore' app/src/main/java/com/xinyv/median/BookmarkFolderStore.java
require_text 'BOOKMARKFOLDERSTORE-02' 'return UrlStoragePolicy.normalize(value);' app/src/main/java/com/xinyv/median/BookmarkFolderStore.java
pin_impl 'MAINACTIVITY-57' 'bookmarkFolders.path(folderId)' app/src/main/java/com/xinyv/median/MainActivity.java  # impl: 内部调用形状
pin_impl 'MAINACTIVITY-58' 'showBookmarkEditor(null, "", "", folderId)' app/src/main/java/com/xinyv/median/MainActivity.java  # impl: 内部调用形状
require_text 'HOMEPAGE-06' "median://folder?id=" app/src/main/java/com/xinyv/median/HomePage.java
require_text 'HOMEPAGE-07' "median://folders" app/src/main/java/com/xinyv/median/HomePage.java
require_text 'MAINACTIVITY-59' 'root.put("bookmarkFolders"' app/src/main/java/com/xinyv/median/MainActivity.java
require_text 'ADAPTIVEDOWNLOADSERVICE-03' 'DownloadFileTypes.correctCompletedApk' app/src/main/java/com/xinyv/median/AdaptiveDownloadService.java
require_text 'DOWNLOADCENTERACTIVITY-01' 'DownloadFileTypes.mimeForOpen' app/src/main/java/com/xinyv/median/DownloadCenterActivity.java
require_text 'DOWNLOADRETRYPOLICY-01' 'class DownloadRetryPolicy' app/src/main/java/com/xinyv/median/DownloadRetryPolicy.java
require_text 'MAINACTIVITY-60' 'findBlockingDuplicate(url, 15000L)' app/src/main/java/com/xinyv/median/MainActivity.java
require_text 'ADAPTIVEDOWNLOADSERVICE-04' 'CookieManager.getInstance().getCookie(current.toString())' app/src/main/java/com/xinyv/median/AdaptiveDownloadService.java
require_text 'ADAPTIVEDOWNLOADSERVICE-05' 'storeResponseCookies(current, connection)' app/src/main/java/com/xinyv/median/AdaptiveDownloadService.java
require_text 'ADAPTIVEDOWNLOADSERVICE-06' 'control.attach(connection)' app/src/main/java/com/xinyv/median/AdaptiveDownloadService.java
require_text 'ADAPTIVEDOWNLOADSERVICE-07' 'TASK_EXECUTOR.allowCoreThreadTimeOut(true)' app/src/main/java/com/xinyv/median/AdaptiveDownloadService.java
require_text 'ADAPTIVEDOWNLOADSERVICE-08' 'new LinkedBlockingQueue<Runnable>(48)' app/src/main/java/com/xinyv/median/AdaptiveDownloadService.java
require_text 'ADAPTIVEDOWNLOADSERVICE-09' 'wakeLock.acquire(WAKE_LOCK_TIMEOUT_MS)' app/src/main/java/com/xinyv/median/AdaptiveDownloadService.java
require_text 'ADAPTIVEDOWNLOADSERVICE-10' 'locks.renewIfDue(now)' app/src/main/java/com/xinyv/median/AdaptiveDownloadService.java
require_text 'ADAPTIVEDOWNLOADSERVICE-11' 'new AtomicFile(file).openRead()' app/src/main/java/com/xinyv/median/AdaptiveDownloadService.java
require_text 'ADAPTIVEDOWNLOADSERVICE-12' 'atomic = new AtomicFile(file)' app/src/main/java/com/xinyv/median/AdaptiveDownloadService.java
if rg -n 'wakeLock\.acquire\(\)' app/src/main/java/com/xinyv/median/AdaptiveDownloadService.java; then
  fail "GUARD-27" 'Download wake locks must always have a bounded timeout.'
fi
require_text 'ADAPTIVEDOWNLOADSERVICE-13' 'return START_REDELIVER_INTENT' app/src/main/java/com/xinyv/median/AdaptiveDownloadService.java
pin_impl 'DOWNLOADSTORE-01' 'private static final ArrayList<Item> items' app/src/main/java/com/xinyv/median/DownloadStore.java  # impl: 内存索引容器声明形状
require_text 'DOWNLOADSTORE-02' 'TELEMETRY_WRITE_INTERVAL_MS = 5000L' app/src/main/java/com/xinyv/median/DownloadStore.java
require_text 'PRIVATEACTIVITY-12' 'ensurePrivateDataDirectory()' app/src/main/java/com/xinyv/median/PrivateActivity.java
if [ "$(rg -c 'loadLocked\(' app/src/main/java/com/xinyv/median/DownloadStore.java)" -ne 2 ]; then
  fail "GUARD-28" 'DownloadStore must not reparse the full JSON index on every operation.'
fi
require_text 'DOWNLOADCENTERACTIVITY-02' 'AdaptiveDownloadService.isTaskScheduled(item.id)' app/src/main/java/com/xinyv/median/DownloadCenterActivity.java
pin_impl 'DOWNLOADCENTERACTIVITY-03' 'extends BaseAdapter' app/src/main/java/com/xinyv/median/DownloadCenterActivity.java  # impl: Adapter 基类选择
require_text 'DOWNLOADCENTERACTIVITY-04' 'store.removeAll(ids)' app/src/main/java/com/xinyv/median/DownloadCenterActivity.java
require_text 'DOWNLOADCENTERACTIVITY-05' 'DownloadCenterPolicy.canResume(status)' app/src/main/java/com/xinyv/median/DownloadCenterActivity.java
require_text 'MAINACTIVITY-61' 'enqueueDownload(target, url, userAgent, contentDisposition, mimetype, contentLength)' app/src/main/java/com/xinyv/median/MainActivity.java
require_text 'ADAPTIVEDOWNLOADSERVICE-14' 'EXTRA_TOTAL_BYTES' app/src/main/java/com/xinyv/median/AdaptiveDownloadService.java
require_text 'DOWNLOADSTORE-03' 'DownloadCenterPolicy.resolvedTotal(item.totalBytes, totalBytes)' app/src/main/java/com/xinyv/median/DownloadStore.java
require_text 'DOWNLOADCENTERACTIVITY-06' 'DownloadCenterPolicy.progressPermille(current, total)' app/src/main/java/com/xinyv/median/DownloadCenterActivity.java
require_text 'ADAPTIVEDOWNLOADSERVICE-15' 'responseTotal(connection, cursor, contentRange)' app/src/main/java/com/xinyv/median/AdaptiveDownloadService.java
require_text 'MAINACTIVITY-62' 'services.downloads().addAdaptive' app/src/main/java/com/xinyv/median/MainActivity.java
if [ -e app/src/main/java/com/xinyv/median/DownloadMemoryPolicy.java ]; then
  fail "GUARD-29" 'Unused download diagnostics and mode planner returned.'
fi
require_text 'ADAPTIVEDOWNLOADSERVICE-16' 'DownloadState.create(task)' app/src/main/java/com/xinyv/median/AdaptiveDownloadService.java
require_text 'ADAPTIVEDOWNLOADSERVICE-17' 'connection = open(task, task.url, range' app/src/main/java/com/xinyv/median/AdaptiveDownloadService.java
if rg -n 'private Probe probe|bytes=0-0' app/src/main/java/com/xinyv/median/AdaptiveDownloadService.java; then
  fail "GUARD-30" 'Downloads must not spend a separate one-byte probe request before the real transfer.'
fi
require_text 'ADAPTIVEDOWNLOADSERVICE-18' 'private static final int TASK_THREADS = Math.max(1, Math.min(2' app/src/main/java/com/xinyv/median/AdaptiveDownloadService.java
require_text 'ADAPTIVEDOWNLOADSERVICE-19' 'publishToAppDownloads' app/src/main/java/com/xinyv/median/AdaptiveDownloadService.java
require_text 'ADAPTIVEDOWNLOADSERVICE-20' 'DownloadContentProvider.uriFor' app/src/main/java/com/xinyv/median/AdaptiveDownloadService.java
if rg -n 'new DownloadManager\.Request|enqueueSystemDownload|addSystem\(' app/src/main/java/com/xinyv/median; then
  fail "GUARD-31" 'New downloads must not use Android DownloadManager.'
fi
if rg -n 'videoplayback|getPlayerResponse|streamingData|isGoogleVideoUrl|youtubeQueryRange|networkObserved|YouTube 完整视频|YouTube 媒体轨|SABR|UMP' app/src/main/java/com/xinyv/median; then
  fail "GUARD-32" 'YouTube-specific sniffing/downloading code must remain removed in the classic build.'
fi
if rg -n 'new (FilterSubscriptionStore|DownloadStore|OfflinePageStore|PageAssistant|PasswordVault|PerformanceMonitor)\(' app/src/main/java/com/xinyv/median/MainActivity.java; then
  fail "GUARD-33" 'Optional browser services must remain off the startup path.'
fi
if rg -n 'new Thread\(' app/src/main/java/com/xinyv/median/MainActivity.java; then
  fail "GUARD-34" 'MainActivity may create threads only through the shared bounded-executor ThreadFactory.'
fi
require_text 'MAINACTIVITY-63' 'loadInput(query);' app/src/main/java/com/xinyv/median/MainActivity.java
require_text 'MAINACTIVITY-64' 'loadInput(uri.getQueryParameter("url"));' app/src/main/java/com/xinyv/median/MainActivity.java
require_text 'HOMEPAGE-08' 'prompt(t,u)' app/src/main/java/com/xinyv/median/HomePage.java
pin_impl 'PRIVATEACTIVITY-13' 'private String homeToken()' app/src/main/java/com/xinyv/median/PrivateActivity.java  # impl: 私有方法签名
if rg -n 'HOME_TOKEN = UrlCleaner\.randomToken\(\)' app/src/main/java/com/xinyv/median/{MainActivity,PrivateActivity}.java; then
  fail "GUARD-35" 'Homepage entropy initialization must stay outside Activity class loading.'
fi
require_text 'URLCLEANER-01' 'private static final class SecureRandomHolder' app/src/main/java/com/xinyv/median/UrlCleaner.java
python3 - <<'PY'
from pathlib import Path
text = Path('app/src/main/java/com/xinyv/median/PrivateActivity.java').read_text(encoding='utf-8')
start = text.index('onJsPrompt(final WebView view')
end = text.index('onProgressChanged(WebView view', start)
prompt = text[start:end]
assert 'isHome(view.getUrl())' in prompt and 'view.post(new Runnable()' in prompt
assert prompt.index('result.confirm("")') < prompt.index('view.post(new Runnable()')
PY
pin_impl 'MAINACTIVITY-65' 'private static final long INITIAL_NAVIGATION_ACK_MS = 1400L' app/src/main/java/com/xinyv/median/MainActivity.java  # impl: 超时调参
pin_impl 'PRIVATEACTIVITY-14' 'private static final long INITIAL_NAVIGATION_ACK_MS = 450L' app/src/main/java/com/xinyv/median/PrivateActivity.java  # impl: 超时调参
pin_impl 'MAINACTIVITY-66' 'applyPerformanceMode(webView);' app/src/main/java/com/xinyv/median/MainActivity.java  # impl: 内部调用语句
pin_impl 'MAINACTIVITY-67' 'if (webView.isAttachedToWindow()) launch.run();' app/src/main/java/com/xinyv/median/MainActivity.java  # impl: 单行实现细节
pin_impl 'MAINACTIVITY-68' 'prepareNetworkDestination(target, url, host);' app/src/main/java/com/xinyv/median/MainActivity.java  # impl: 内部调用语句
pin_impl 'MAINACTIVITY-69' 'currentPageHost = startedHost;' app/src/main/java/com/xinyv/median/MainActivity.java  # impl: 内部赋值语句
python3 - <<'PY'
from pathlib import Path

root = Path('app/src/main/java/com/xinyv/median')
for name in ('BrowserDataStore', 'SiteSettingsStore', 'UserScriptStore'):
    text = (root / f'{name}.java').read_text(encoding='utf-8')
    start = text.index(f'{name}(Context context)')
    end = text.index('\n    }', start)
    assert 'LocalDataIo.acquire()' not in text[start:end], f'{name} recreated startup I/O acquisition'
    assert 'private Handler io;' in text and 'private Handler ioLocked()' in text

main = (root / 'MainActivity.java').read_text(encoding='utf-8')
start = main.index('private void watchInitialNetworkNavigation(')
end = main.index('private void scheduleInitialNavigationRetry(', start)
assert 'NetworkSecurity.parseHttpUrl' not in main[start:end], 'first navigation URL is parsed twice'
PY
if rg -n 'acknowledgeProgress' app/src/main/java/com/xinyv/median tools/tests; then
  fail "GUARD-36" 'A queued progress value must not acknowledge the initial HTTP(S) main-frame load.'
fi
require_text 'BACKGROUNDEXECUTOR-04' 'ThreadFactory factory = new ThreadFactory()' app/src/main/java/com/xinyv/median/BackgroundExecutor.java
pin_impl 'MAINACTIVITY-70' 'R.string.menu_bookmarks_folder_delete_current' app/src/main/java/com/xinyv/median/MainActivity.java  # impl: 文案已外置（r7/E-19c），pin 引用；文案在 STRINGS-70
pin_impl 'STRINGS-70' 'name="menu_bookmarks_folder_delete_current"' app/src/main/res/values/strings.xml  # impl: 资源 key 存在
pin_impl 'MAINACTIVITY-71' 'confirmDeleteBookmarkFolder(current, false)' app/src/main/java/com/xinyv/median/MainActivity.java  # impl: 内部调用形状
# r7 / E-19c：该文案已外置到 res（menu_script_row_paste）。pin 中文串会随外置恒红（r6 同款教训），
# 改成 pin「Java 里引用该 key」+「strings.xml 里有该 key」，语义仍是「这一行 UI 入口存在且文案取资源」。
pin_impl 'MAINACTIVITY-72' 'R.string.menu_script_row_paste' app/src/main/java/com/xinyv/median/MainActivity.java  # impl: 文案已外置
pin_impl 'STRINGS-72' 'name="menu_script_row_paste"' app/src/main/res/values/strings.xml  # impl: 资源 key 存在
require_text 'MAINACTIVITY-73' 'UserScriptInstallPolicy.MAX_FETCH_ATTEMPTS' app/src/main/java/com/xinyv/median/MainActivity.java
if rg -n 'STOREPASS.*android|KEYPASS.*android|median-debug\.p12|keytool.*-storepass android' --glob '!CHANGELOG.md' --glob '!UPGRADE_NOTES.md' --glob '!tools/static_checks.sh' --glob '!out/**' --glob '!_oldsource/**' "${SCRATCH_GLOBS[@]}" .; then
  fail "GUARD-37" 'Weak or auto-generated release signing material found.'
fi
bash -n build.sh tools/build_500kb_apk.sh tools/verify.sh tools/verify_release_tag.sh tools/tests/userscript_js_syntax_test.sh
# HomePage 的内联脚本此前没有任何语法门（V1b P1）：主页脚本写坏 → 启动页在真机上静默失效。
bash tools/tests/home_page_script_syntax_test.sh
node --check tools/tests/homepage_behavior_test.js
sh -n gradlew

# r10/W10-S：手写 30 组改成本批次并行跑（每组一个作业、各自独立 $TMP；失败逐条聚合）。
# 组定义在文件前部的 hand_job_names / hand_job（为的是自证入口能在固定步骤前只跑这一路径）。
run_fixed_jobs SELFTEST-HAND "手写 javac+java 块" hand_job $(hand_job_names)
# 这个夹具自己读全仓 *.js / *.sh 做语法校验（只读、无中间产物）：不在 30 组内，保持串行。
bash tools/tests/userscript_js_syntax_test.sh

# r8/W8-G：新增 tools/tests/*SelfTest.java 不手写接线也会被跑到（不再「忘接线 = 静默不跑」）。
# 手写块与 node/bash 夹具已覆盖的保持原样，剩下的走 run_selftest_generic。
discover_selftests

if git rev-parse --is-inside-work-tree >/dev/null 2>&1; then
  git diff --check
fi
echo "Static checks passed. (strict assertions: ${strict_checks}; impl pins skipped: ${impl_skipped}; GATE_STRICT=1 to run)"
