#!/usr/bin/env bash
# check_alert_dialog_theme.py 的自证（gate-r8 S12b）：判据必须「注入坏值即红、复原即绿」。
#
# 6 条：
#   1 真实源码基线 → 绿（只判关系：unthemed == 0 且 builders >= files，不锁文件/Builder 条数）
#   1b 合法新增一个**带主题**的 Builder → 仍绿（V9 P2-3：正确的新弹窗不许被判红），共 7 条
#   2 把 pin 清单里的 DownloadDirectory 的 Builder 主题实参去掉 → 必红，且点名该文件
#   3 把自动发现出来的 DownloadCenterActivity 的 Builder 主题实参去掉 → 必红（自动发现那条腿也有牙）
#   4 pin 清单里的文件被删/改名 → 必红（清单与源码脱节时判据不许空跑成绿）
#   5 所有浅底 Activity 都改成 setTheme(...) → 必红（「自动发现 0 个」不许静默变绿）
#   6 复原 → 绿
# 做法：`--src-dir` 指向临时副本，真实源码一个字节都不动。
# 没有 python3 时诚实 SKIP（exit 2），不伪装成绿。
set -uo pipefail
command -v python3 >/dev/null 2>&1 || { echo "SKIP [ALERT-DIALOG-THEME] 没有 python3"; exit 2; }

SRC=app/src/main/java/com/xinyv/median
DCA=DownloadCenterActivity.java
PVA=PrivateActivity.java
DD=DownloadDirectory.java
for f in "$DCA" "$PVA" "$DD"; do
  [[ -f "$SRC/$f" ]] || { echo "SKIP [ALERT-DIALOG-THEME] $SRC/$f 缺失（不在仓库根执行？）"; exit 2; }
done

TMP=$(mktemp -d); trap 'rm -rf "$TMP"' EXIT
PRISTINE="$TMP/pristine"; WORK="$TMP/work"
mkdir -p "$PRISTINE" "$WORK"
cp "$SRC/$DCA" "$SRC/$PVA" "$SRC/$DD" "$PRISTINE"/
restore() { cp "$PRISTINE"/*.java "$WORK"/; }

run() { # run [期望的失败原因（空=期望绿）]
  local want="${1:-}" out rc
  out=$(python3 tools/check_alert_dialog_theme.py --check --src-dir "$WORK" 2>&1); rc=$?
  if [[ -z $want ]]; then
    [[ $rc -eq 0 ]] && { printf '%s' "$out"; return 0; }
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

# 1 基线：真实源码绿。摘要行只判**关系**，不锁文件/Builder 条数（V9 P2-3：合法新增一个带主题的
#   Builder 不许让这条自证红；把真实摘要行钉成字面量就是假阳性）。
restore
sum=$(run "" | tail -1)
[[ $sum =~ ^AlertDialog\ theme:\ ([0-9]+)\ files\ /\ ([0-9]+)\ builders\ /\ ([0-9]+)\ unthemed$ ]] \
  || { echo "FAIL 摘要行形状不是「AlertDialog theme: N files / N builders / 0 unthemed」：$sum" >&2; exit 1; }
base_files=${BASH_REMATCH[1]}; base_builders=${BASH_REMATCH[2]}
[[ ${BASH_REMATCH[3]} -eq 0 && ${base_files:-0} -gt 0 && ${base_builders:-0} -ge ${base_files:-0} ]] \
  || { echo "FAIL 基线关系不成立（要求 unthemed == 0 且 builders >= files）：$sum" >&2; exit 1; }
ok baseline "真实源码基线绿，关系成立（$sum）"

# 1b 合法新增一个带主题的 Builder → 仍绿（自证基线的是一条关系，不是个数）
restore
python3 - "$WORK/$DCA" <<'PY'
import sys
p = sys.argv[1]
text = open(p, encoding='utf-8').read()
anchor = '    @Override protected void onCreate('
assert anchor in text, '夹具锚点缺失：DownloadCenterActivity 的 onCreate'
probe = ('    void probeThemed() { new AlertDialog.Builder(this, dark ? R.style.MedianAlertDialogDark'
         ' : R.style.MedianAlertDialogLight).setTitle("probe").show(); }\n')
open(p, 'w', encoding='utf-8').write(text.replace(anchor, probe + anchor, 1))
PY
sum1b=$(run "" | tail -1)
[[ $sum1b =~ ^AlertDialog\ theme:\ ([0-9]+)\ files\ /\ ([0-9]+)\ builders\ /\ ([0-9]+)\ unthemed$ ]] \
  || { echo "FAIL 新增带主题 Builder 后摘要行形状变了：$sum1b" >&2; exit 1; }
[[ ${BASH_REMATCH[2]} -eq $((base_builders + 1)) && ${BASH_REMATCH[3]} -eq 0 ]] \
  || { echo "FAIL 新增带主题 Builder 应仍绿且计数 +1（$base_builders → $((base_builders + 1))）：$sum1b" >&2; exit 1; }
ok new-themed "合法新增一个带主题 Builder → 仍绿（Builder $base_builders → ${BASH_REMATCH[2]}，不锁个数）"

# 2 pin 清单里的 DownloadDirectory 去主题 → 必红（这就是 r7 交付时漏掉的那一处）
restore
python3 - "$WORK/$DD" <<'PY'
import sys
p = sys.argv[1]
text = open(p, encoding='utf-8').read()
old = 'new AlertDialog.Builder(activity, dark ? R.style.MedianAlertDialogDark : R.style.MedianAlertDialogLight)'
new = 'new AlertDialog.Builder(activity)'
assert old in text, '夹具锚点缺失：DownloadDirectory 的带主题 Builder'
open(p, 'w', encoding='utf-8').write(text.replace(old, new, 1))
PY
run "$DD:[0-9]* Builder" && ok pinned-file-unthemed "DownloadDirectory 去 style → 红，点名文件行号"

# 3 自动发现出来的 Activity 去主题 → 必红（证明 auto 那条腿不是摆设）
restore
python3 - "$WORK/$DCA" <<'PY'
import sys
p = sys.argv[1]
text = open(p, encoding='utf-8').read()
old = 'new AlertDialog.Builder(this, dark ? R.style.MedianAlertDialogDark : R.style.MedianAlertDialogLight)'
new = 'new AlertDialog.Builder(this)'
assert old in text, '夹具锚点缺失：DownloadCenterActivity 的带主题 Builder'
open(p, 'w', encoding='utf-8').write(text.replace(old, new, 1))
PY
run "$DCA:[0-9]* Builder" && ok auto-file-unthemed "DownloadCenterActivity 去 style → 红（自动发现生效）"

# 4 pin 清单里的文件消失 → 必红（清单与源码脱节时必须喊，而不是少判一个文件）
restore
rm "$WORK/$DD"
run "pin 清单里的 $DD 不存在" && ok pinned-file-missing "删掉 DownloadDirectory → 红（清单不许空跑）"

# 5 所有浅底 Activity 都 setTheme → 自动发现 0 个 → 必红（不许「0 files 全绿」）
restore
python3 - "$WORK/$DCA" "$WORK/$PVA" <<'PY'
import sys
for p in sys.argv[1:]:
    text = open(p, encoding='utf-8').read()
    anchor = '    @Override protected void onCreate('
    assert anchor in text, f'夹具锚点缺失：{p} 的 onCreate'
    # 只加一个 setTheme( 调用就足以让这个文件不再算「浅底默认 Activity」
    open(p, 'w', encoding='utf-8').write(
        text.replace(anchor, '    void probeSetTheme() { setTheme(0); }\n' + anchor, 1))
PY
run "自动发现 0 个" && ok no-discovery "浅底 Activity 全部 setTheme → 红（发现 0 个不许静默绿）"

# 6 复原 → 绿
restore
out=$(run "")
ok restored "复原 → 绿（$(tail -1 <<<"$out")）"

echo "alert-dialog-theme checker passed ($pass/7 条自证全绿）"
