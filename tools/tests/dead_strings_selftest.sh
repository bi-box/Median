#!/usr/bin/env bash
# check_dead_strings.py 的自证（S5）：7 条 ——
#   1 正常夹具 PASS；2 删引用必红；3 allowlist 豁免生效；4 allowlist 无理由行必红（exit 2）；
#   5 重名 key 必红；6 空 strings.xml 不得 PASS（exit 2）；7 allowlist 里不存在的 key 必红（exit 2）。
# 口径：夹具自建（mini strings.xml + mini java），不依赖真实源码——真实源码的 key 集随 lane 变化，
# 拿它当夹具会让自证跟业务漂移。没有 python3 时诚实 SKIP（exit 2）。
set -uo pipefail
command -v python3 >/dev/null 2>&1 || { echo "SKIP [DEAD-STRINGS] 没有 python3"; exit 2; }

TMP=$(mktemp -d); trap 'rm -rf "$TMP"' EXIT
mkdir -p "$TMP/java/com/x" "$TMP/res/values"
CHECK="python3 tools/check_dead_strings.py"
pass=0

make_fixture() { # make_fixture <name> <java_body> [strings_body]
  local d="$TMP/$1"; mkdir -p "$d/java/com/x" "$d/res/values"
  printf 'package com.x;\npublic class A { String s = %s; }\n' "$2" > "$d/java/com/x/A.java"
  printf '%s' "${3:-<?xml version=\"1.0\" encoding=\"utf-8\"?><resources><string name=\"live_key\">Hi</string><string name=\"app_name\">Median</string></resources>}" \
    > "$d/res/values/strings.xml"
  printf '<?xml version="1.0" encoding="utf-8"?><manifest><application android:label="@string/app_name"/></manifest>' \
    > "$d/AndroidManifest.xml"
  echo "$d"
}

run() { # run <case-id> <expect:pass|fail|error> <args...>
  local id="$1" expect="$2"; shift 2
  local out rc
  out=$($CHECK "$@" 2>&1); rc=$?
  case "$expect" in
    pass)  [[ $rc -eq 0 ]] && { echo "ok   [$id] PASS"; pass=$((pass+1)); return; } ;;
    fail)  [[ $rc -eq 1 ]] && { echo "ok   [$id] 红（exit 1）"; pass=$((pass+1)); return; } ;;
    error) [[ $rc -eq 2 ]] && { echo "ok   [$id] 非法（exit 2）"; pass=$((pass+1)); return; } ;;
  esac
  echo "FAIL [$id] 期望 $expect，实际 exit $rc：$out" >&2
  exit 1
}

D=$(make_fixture normal '"R.string.live_key"')

# 1 正常：live_key 被 Java 引用、app_name 被 Manifest 引用 → PASS
run normal-pass pass --check --strings "$D/res/values/strings.xml" --manifest "$D/AndroidManifest.xml" --java "$D/java"

# 2 删引用必红：live_key 没有任何引用
D2=$(make_fixture dead '')
run dead-red fail --check --strings "$D2/res/values/strings.xml" --manifest "$D2/AndroidManifest.xml" --java "$D2/java"

# 3 allowlist 豁免生效：同一死键 + 台账登记（带理由）→ PASS
printf 'live_key  # 自证夹具：引用在 JS 里动态拼\n' > "$TMP/allow.txt"
run allowlist-pass pass --check --strings "$D2/res/values/strings.xml" --manifest "$D2/AndroidManifest.xml" --java "$D2/java" --allowlist "$TMP/allow.txt"

# 4 allowlist 无理由行必红（exit 2，与 cjk_allowlist 同口径）
printf 'live_key\n' > "$TMP/allow_noreason.txt"
run allowlist-noreason error --check --strings "$D2/res/values/strings.xml" --manifest "$D2/AndroidManifest.xml" --java "$D2/java" --allowlist "$TMP/allow_noreason.txt"

# 5 重名 key 必红（aapt 也会报，检查器不能放行）
make_fixture dup '' '<?xml version="1.0" encoding="utf-8"?><resources><string name="dup_key">A</string>
<string name="dup_key">B</string><string name="app_name">M</string></resources>' >/dev/null
run dup-key error --check --strings "$TMP/dup/res/values/strings.xml" --manifest "$TMP/dup/AndroidManifest.xml" --java "$TMP/dup/java"

# 6 空 strings.xml 不得 PASS（exit 2）
make_fixture empty '"R.string.live_key"' '<?xml version="1.0" encoding="utf-8"?><resources></resources>' >/dev/null
run empty-strings error --check --strings "$TMP/empty/res/values/strings.xml" --manifest "$TMP/empty/AndroidManifest.xml" --java "$TMP/empty/java"

# 7 allowlist 里登记了不存在的 key 必红（台账漂移要显性失败）
printf 'ghost_key  # 不存在的 key\n' > "$TMP/allow_ghost.txt"
run allowlist-ghost error --check --strings "$D/res/values/strings.xml" --manifest "$D/AndroidManifest.xml" --java "$D/java" --allowlist "$TMP/allow_ghost.txt"

echo "dead-strings checker passed ($pass/7 自证全绿)"
