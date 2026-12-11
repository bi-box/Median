#!/usr/bin/env bash
# check_css_error_map.py 的自证（gate-r8 S6c）：判据必须「注入坏值即红、复原即绿」。
#
# 6 条：
#   1 真实源码基线 → 绿（7/7/0）
#   2 注入 `ERROR_PROBE` 常量但不接线 → 必红，且红的原因必须点名 ERROR_PROBE
#   3 把 `ERROR_PROBE` 三层接线补全 → 绿（证明第 2 条红的是「漏映射」，不是「多了个常量」）
#   4 删 `TEXT_STYLE_TAG` 的显式分支 → 必红（不许靠 default 兜底顶替一个具体原因）
#   5 把 default 改回 `settings_home_css_error_style_tag`（r7 的原缺陷）→ 必红
#   6 复原 → 绿
# 做法：判据的路径参数化，改的都是临时副本，真实源码一个字节都不动。
# 没有 python3 时诚实 SKIP（exit 2），不伪装成绿。
set -uo pipefail
command -v python3 >/dev/null 2>&1 || { echo "SKIP [CSS-ERROR-MAP] 没有 python3"; exit 2; }

CSS=app/src/main/java/com/xinyv/median/CustomHomeCss.java
CTRL=app/src/main/java/com/xinyv/median/HomeCustomizationController.java
VALUES=app/src/main/res/values/strings.xml
VALUES_EN=app/src/main/res/values-en/strings.xml
[[ -f $CSS && -f $CTRL && -f $VALUES && -f $VALUES_EN ]] \
  || { echo "SKIP [CSS-ERROR-MAP] 源码或资源文件缺失（不在仓库根执行？）"; exit 2; }

TMP=$(mktemp -d); trap 'rm -rf "$TMP"' EXIT
PRISTINE="$TMP/pristine"; WORK="$TMP/work"
mkdir -p "$PRISTINE" "$WORK"
cp "$CSS" "$PRISTINE/CustomHomeCss.java"
cp "$CTRL" "$PRISTINE/HomeCustomizationController.java"
cp "$VALUES" "$PRISTINE/values.xml"
cp "$VALUES_EN" "$PRISTINE/values-en.xml"

restore() { cp "$PRISTINE"/*.java "$PRISTINE"/*.xml "$WORK"/; }

run() { # run [期望的失败原因（空=期望绿）]
  local want="${1:-}" out rc
  out=$(python3 tools/check_css_error_map.py --check \
          --css "$WORK/CustomHomeCss.java" --controller "$WORK/HomeCustomizationController.java" \
          --strings "$WORK/values.xml" --strings-en "$WORK/values-en.xml" 2>&1); rc=$?
  if [[ -z $want ]]; then
    [[ $rc -eq 0 ]] && return 0
    echo "FAIL 期望绿，实际 exit $rc：$out" >&2; exit 1
  fi
  if [[ $rc -ne 1 ]]; then echo "FAIL 期望红（exit 1），实际 exit $rc：$out" >&2; exit 1; fi
  if ! grep -q "$want" <<<"$out"; then
    echo "FAIL 红了但不是因为「$want」：$out" >&2; exit 1
  fi
  return 0
}
pass=0
ok() { echo "ok   [$1] $2"; pass=$((pass + 1)); }

# 1 基线：真实源码必须绿，摘要行形状是 gate-r8 S6a 的取数口径
restore
out=$(python3 tools/check_css_error_map.py --check \
        --css "$WORK/CustomHomeCss.java" --controller "$WORK/HomeCustomizationController.java" \
        --strings "$WORK/values.xml" --strings-en "$WORK/values-en.xml")
[[ $(tail -1 <<<"$out") == "CSS error map: 7 constants / 7 mapped / 0 unmapped" ]] \
  || { echo "FAIL 摘要行不是「CSS error map: 7 constants / 7 mapped / 0 unmapped」：$out" >&2; exit 1; }
ok baseline "真实源码基线绿（$(tail -1 <<<"$out")）"

# 2 注入未接线的 ERROR_PROBE → 必红（这就是「将来加码忘映射」的形态）
restore
python3 - "$WORK/CustomHomeCss.java" <<'PY'
import sys
p = sys.argv[1]
text = open(p, encoding='utf-8').read()
anchor = '    static final String ERROR_LEGACY_BEHAVIOR = "legacy_behavior";\n'
assert anchor in text, '夹具锚点缺失：ERROR_LEGACY_BEHAVIOR'
open(p, 'w', encoding='utf-8').write(
    text.replace(anchor, anchor + '    static final String ERROR_PROBE = "probe";\n'))
PY
run ERROR_PROBE && ok probe-unmapped "注入 ERROR_PROBE 未接线 → 红，且点名 ERROR_PROBE"

# 3 把 ERROR_PROBE 三层接线补全 → 绿（证明判据判的是「一致性」而不是「常量个数」）
python3 - "$WORK/CustomHomeCss.java" "$WORK/HomeCustomizationController.java" <<'PY'
import sys
css, ctrl = sys.argv[1], sys.argv[2]
text = open(css, encoding='utf-8').read()
text = text.replace('    static final int TEXT_LEGACY_BEHAVIOR = 7;\n',
                    '    static final int TEXT_LEGACY_BEHAVIOR = 7;\n    static final int TEXT_PROBE = 8;\n')
text = text.replace('        if (ERROR_LEGACY_BEHAVIOR.equals(reason)) return TEXT_LEGACY_BEHAVIOR;\n',
                    '        if (ERROR_LEGACY_BEHAVIOR.equals(reason)) return TEXT_LEGACY_BEHAVIOR;\n'
                    '        if (ERROR_PROBE.equals(reason)) return TEXT_PROBE;\n')
open(css, 'w', encoding='utf-8').write(text)
body = open(ctrl, encoding='utf-8').read()
anchor = '            case CustomHomeCss.TEXT_LEGACY_BEHAVIOR: return activity.getString(R.string.settings_home_css_error_legacy_behavior);\n'
assert anchor in body, '夹具锚点缺失：TEXT_LEGACY_BEHAVIOR 分支'
open(ctrl, 'w', encoding='utf-8').write(body.replace(
    anchor, anchor + '            case CustomHomeCss.TEXT_PROBE: return activity.getString(R.string.settings_home_css_error_probe);\n'))
PY
run "" && ok probe-wired "ERROR_PROBE 三层接线补全 → 绿（判据只看一致性，不锁常量数）"

# 4 删 TEXT_STYLE_TAG 的显式分支 → 必红（不许靠 default 顶替一个具体原因）
restore
python3 - "$WORK/HomeCustomizationController.java" <<'PY'
import sys
p = sys.argv[1]
line = ('            case CustomHomeCss.TEXT_STYLE_TAG: '
        'return activity.getString(R.string.settings_home_css_error_style_tag);\n')
text = open(p, encoding='utf-8').read()
assert line in text, '夹具锚点缺失：TEXT_STYLE_TAG 显式分支'
open(p, 'w', encoding='utf-8').write(text.replace(line, ''))
PY
run TEXT_STYLE_TAG && ok style-tag-branch "删 TEXT_STYLE_TAG 显式分支 → 红"

# 5 把未知码兜底改回 style_tag（r7 的原缺陷）→ 必红
restore
python3 - "$WORK/HomeCustomizationController.java" <<'PY'
import sys
p = sys.argv[1]
text = open(p, encoding='utf-8').read()
old = 'default: return activity.getString(R.string.settings_home_css_error_unknown);'
new = 'default: return activity.getString(R.string.settings_home_css_error_style_tag);'
assert old in text, '夹具锚点缺失：default 未知码分支'
open(p, 'w', encoding='utf-8').write(text.replace(old, new))
PY
run settings_home_css_error_unknown && ok unknown-fallback "未知码兜底改回 </style> 文案 → 红"

# 6 复原 → 绿
restore
run "" && ok restored "复原 → 绿"

echo "css-error-map checker passed ($pass/6 自证全绿)"
