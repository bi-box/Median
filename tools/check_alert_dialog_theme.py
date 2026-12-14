#!/usr/bin/env python3
"""AlertDialog theme pin (gate-r8 S12a): every dialog on a light-default screen must pin a theme.

Why: `values/styles.xml` keeps the platform `alertDialogTheme` (Light) for `@style/AppTheme`, while
MainActivity overrides the theme at runtime (`setTheme`, `AppThemeDark`). A bare
`new AlertDialog.Builder(activity)` therefore renders a white dialog on the dark download centre —
that is the P1 users reported (r7 M9 fixed 7 call sites by hand and the 8th, `DownloadDirectory`,
was only found by review). Nothing in the gate looked at this, so it could regress the same way.

Two sources of "light-default screen" targets:

* auto — a file declaring `class X extends Activity` / `extends AppCompatActivity` that never calls
  `setTheme(`: it inherits the application Light `@style/AppTheme`, so a bare Builder is wrong.
  MainActivity is excluded by construction (it calls setTheme for the dark theme);
  HomeCustomizationController is not an Activity and only ever receives MainActivity's context,
  whose resolved theme is already dark.
* pin list — non-Activity helper files that build dialogs for a light-default host. Hard-coded on
  purpose (one place, with the reason), and it may only shrink: adding an entry needs a written
  reason in the lane report.

Criterion: in every target file, each `new AlertDialog.Builder(` call must have a theme argument
(`Builder(x, R.style.…)`): the first argument is the host, the second must reference an `R.style.`
resource. Output summary line (consumed by gate-r8 S12a):

    AlertDialog theme: N files / M builders / 0 unthemed

Exit 0 = clean, 1 = unthemed builder(s) or an undiscoverable pin target, 2 = usage/root missing.
"""

from __future__ import annotations

import argparse
import re
import sys
from pathlib import Path

SRC_DIR = "app/src/main/java/com/xinyv/median"

# 清单只减不增：新增条目必须在 lane 报告里写理由（与 tools/*baseline 同口径）。
PINNED_FILES = {
    "DownloadDirectory.java": "下载中心的弹窗工具（不 setTheme 的浅底 DownloadCenterActivity 是宿主）",
}

ACTIVITY_CLASS = re.compile(r"\bclass\s+[A-Za-z0-9_]+\s+extends\s+(?:AppCompat)?Activity\b")
BUILDER = re.compile(r"\bnew\s+AlertDialog\.Builder\(")


def code_lines(text: str) -> list[str]:
    """Lines with `//`-comment tails kept intact (only used to tell "this match is commented out")."""
    return text.splitlines()


def is_commented_out(text: str, index: int) -> bool:
    """True when the match at `index` sits inside a `//` or block comment."""
    line_start = text.rfind("\n", 0, index) + 1
    prefix = text[line_start:index]
    if "//" in prefix:
        return True
    # 块注释：数一下本行之前（含本行）未闭合的 /* 个数
    opened = text.count("/*", 0, index) - text.count("*/", 0, index)
    return opened > 0


def builder_args(text: str, open_paren: int) -> list[str] | None:
    """Split the argument list of the call whose `(` is at `open_paren`; None when unbalanced."""
    depth = 0
    start = open_paren + 1
    args: list[str] = []
    i = open_paren
    while i < len(text):
        ch = text[i]
        if ch in "([{":
            depth += 1
        elif ch in ")]}":
            depth -= 1
            if depth == 0:
                args.append(text[start:i].strip())
                return [a for a in args if a != ""]
        elif ch == "," and depth == 1:
            args.append(text[start:i].strip())
            start = i + 1
        i += 1
    return None


def screen_targets(root: Path) -> list[tuple[Path, str]]:
    """(file, reason) for every light-default screen that builds dialogs itself."""
    targets: list[tuple[Path, str]] = []
    for path in sorted(root.glob("*.java")):
        text = path.read_text(encoding="utf-8")
        if not ACTIVITY_CLASS.search(text):
            continue
        if "setTheme(" in text:  # 自己决定主题的宿主（MainActivity 的 dark 主题）
            continue
        targets.append((path, "auto: extends Activity 且无 setTheme（继承 application 的 Light AppTheme）"))
    for name, reason in PINNED_FILES.items():
        path = root / name
        if not path.is_file():
            continue
        targets.append((path, f"pin 清单: {reason}"))
    return targets


def check(src_dir: str) -> int:
    root = Path(src_dir)
    if not root.is_dir():
        print(f"FAIL 源码目录不存在: {root}", file=sys.stderr)
        return 2
    targets = screen_targets(root)
    auto = [t for t in targets if t[1].startswith("auto:")]
    if not auto:
        # 自动发现一个都没找到 = 发现逻辑坏了（或 Activity 全改了主题），不能静默变成「0 files 全绿」
        print(f"FAIL 自动发现 0 个「浅底默认 Activity」（{root} 下没有 extends Activity 且无 setTheme 的类）",
              file=sys.stderr)
        return 1
    missing = [name for name in PINNED_FILES if not (root / name).is_file()]
    for name in missing:
        print(f"FAIL pin 清单里的 {name} 不存在（清单与源码脱节，判据对它是空跑）", file=sys.stderr)

    files = 0
    builders = 0
    unthemed: list[str] = []
    for path, reason in targets:
        text = path.read_text(encoding="utf-8")
        n_here = 0
        for match in BUILDER.finditer(text):
            if is_commented_out(text, match.start()):
                continue
            builders += 1
            n_here += 1
            args = builder_args(text, match.end() - 1)
            line = text.count("\n", 0, match.start()) + 1
            if args is None:
                unthemed.append(f"{path.name}:{line} Builder(...) 参数括号不配平（无法判定主题实参）")
            elif len(args) < 2 or not re.search(r"\bR\.style\.", args[1]):
                unthemed.append(f"{path.name}:{line} Builder({', '.join(args)}) 缺主题实参"
                                f"（应为 Builder(x, R.style.MedianAlertDialog{{Dark,Light}}…)）")
        if n_here:
            files += 1
            print(f"target {path.name:32s} builders={n_here}  ({reason})")

    for line in unthemed:
        print(f"FAIL {line}", file=sys.stderr)
    print(f"AlertDialog theme: {files} files / {builders} builders / {len(unthemed)} unthemed")
    return 0 if not unthemed and not missing else 1


def main(argv: list[str]) -> int:
    parser = argparse.ArgumentParser(description="AlertDialog theme pin")
    parser.add_argument("--check", action="store_true", help="校验（默认行为）")
    parser.add_argument("--src-dir", default=SRC_DIR, help=f"源码目录（默认 {SRC_DIR}）")
    args = parser.parse_args(argv)
    return check(args.src_dir)


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
