#!/usr/bin/env python3
"""CSS 拒绝码 ↔ 提示文案 映射检查器（r8 / W8-C，PLAN-r8 §三.6）。

被判的缺陷（REPORT-r7 §四·九 V3a P2-2）：`HomeCustomizationController.customCssErrorText()`
逐条覆盖 `CustomHomeCss.ERROR_*`，未知码静默回退到「CSS 中不能包含 </style>」——
用户被告知一个不存在的原因，且「将来加一个 ERROR_ 常量忘写分支」没有任何断言会红。

判据（三层链条，缺一层就有静默走偏的空档）：
  ① 常量层：`CustomHomeCss` 的每个 `ERROR_*` 常量在 `errorTextId()` 里都映射到**同名**的
     `TEXT_*` 消息身份（`ERROR_TOO_LARGE` ↔ `TEXT_TOO_LARGE`），且没有任何码映射到
     `TEXT_UNKNOWN`（未知只留给真正不认识的码）。
  ② 文案层：`customCssErrorText()` 对每个 `TEXT_*` 都有**显式** `case` 分支（`TEXT_STYLE_TAG`
     也显式，不许只靠兜底），分支数 == 常量数，各分支文案 key 互不相同。
  ③ 未知码层：`default` 分支引用 `settings_home_css_error_unknown`，该 key 在 values 与
     values-en 都存在，且没有被任何具体分支挪用（否则「未知」文案又会顶替具体原因）。

用法:
  python3 tools/check_css_error_map.py [--check] [--json]
  python3 tools/check_css_error_map.py \
      --css app/src/main/java/com/xinyv/median/CustomHomeCss.java \
      --controller app/src/main/java/com/xinyv/median/HomeCustomizationController.java \
      --strings app/src/main/res/values/strings.xml \
      --strings-en app/src/main/res/values-en/strings.xml
路径参数只给自证用（tools/tests/css_error_map_selftest.sh 在临时副本上注入故障）。
退出码: 0 全绿 / 1 判据不过 / 2 用法或文件非法。
"""
import argparse
import json
import os
import re
import sys

UNKNOWN_KEY = "settings_home_css_error_unknown"

ERROR_CONST = re.compile(r'static final String (ERROR_[A-Z0-9_]+)\s*=\s*"([^"]*)"')
TEXT_CONST = re.compile(r'static final int (TEXT_[A-Z0-9_]+)\s*=\s*(\d+);')
TEXT_MAP = re.compile(r'if \((ERROR_[A-Z0-9_]+)\.equals\(reason\)\) return (TEXT_[A-Z0-9_]+);')
CASE_BRANCH = re.compile(
    r'case CustomHomeCss\.(TEXT_[A-Z0-9_]+):\s*return activity\.getString\(R\.string\.([A-Za-z0-9_]+)\);')
DEFAULT_BRANCH = re.compile(r'default:\s*return activity\.getString\(R\.string\.([A-Za-z0-9_]+)\);')
STRING_KEY = re.compile(r'<string\s+name="([^"]+)"')

ERROR_TEXT_ID_SIG = "static int errorTextId(String reason) {"
CUSTOM_CSS_ERROR_TEXT_SIG = "private String customCssErrorText(String reason) {"


def body_of(text, signature, where):
    """返回 <signature> 之后到方法收尾 `\\n    }` 的方法体（找不到 → exit 2，夹具必须同源）。"""
    start = text.find(signature)
    if start < 0:
        usage("%s: 找不到 %s" % (where, signature))
    end = text.find("\n    }", start)
    if end < 0:
        usage("%s: %s 的方法体没有正常收尾" % (where, signature))
    return text[start:end]


def usage(message):
    print("error: " + message, file=sys.stderr)
    sys.exit(2)


def read(path):
    try:
        with open(path, encoding="utf-8") as f:
            return f.read()
    except OSError as e:
        usage("无法读取 %s: %s" % (path, e))


def string_keys(path):
    keys = set(STRING_KEY.findall(read(path)))
    if not keys:
        usage("%s 里没有任何 <string> 条目（aapt 阶段就会失败，不能当绿）" % path)
    return keys


def check(args):
    css = read(args.css)
    controller = read(args.controller)

    consts = dict(ERROR_CONST.findall(css))
    text_decls = dict(TEXT_CONST.findall(css))
    text_map = dict(TEXT_MAP.findall(body_of(css, ERROR_TEXT_ID_SIG, args.css)))
    branches = CASE_BRANCH.findall(body_of(controller, CUSTOM_CSS_ERROR_TEXT_SIG, args.controller))
    default = DEFAULT_BRANCH.search(body_of(controller, CUSTOM_CSS_ERROR_TEXT_SIG, args.controller))

    problems = []
    if not consts:
        problems.append("CustomHomeCss 里没有解析到任何 ERROR_* 常量（解析口径或夹具不对）")
    if "TEXT_UNKNOWN" not in text_decls:
        problems.append("CustomHomeCss 缺少 TEXT_UNKNOWN 常量（未知码没有统一出口）")
    elif text_decls["TEXT_UNKNOWN"] != "0":
        problems.append("TEXT_UNKNOWN 必须是 0（其他身份从 1 起，0 只表示「不认识这个码」）")

    # ① 常量层：ERROR_X → TEXT_X，逐个、同号、不得映射成 TEXT_UNKNOWN
    for name in sorted(consts):
        want = "TEXT_" + name[len("ERROR_"):]
        got = text_map.get(name)
        if got is None:
            problems.append("%s 在 errorTextId() 里没有映射（新加码忘了接线就会落进未知文案）" % name)
        elif got == "TEXT_UNKNOWN":
            problems.append("%s 在 errorTextId() 里映射成 TEXT_UNKNOWN（会被当成「未知原因」报给用户）" % name)
        elif got != want:
            problems.append("%s 映射到 %s，按命名约定应为 %s（常量与消息身份必须一一对应）"
                            % (name, got, want))
    extra = sorted(set(text_map) - set(consts))
    for name in extra:
        problems.append("errorTextId() 映射了不存在的常量 %s" % name)

    mapped_ids = set(text_map.values()) - {"TEXT_UNKNOWN"}
    declared_ids = set(text_decls) - {"TEXT_UNKNOWN"}
    for name in sorted(mapped_ids - declared_ids):
        problems.append("%s 被 errorTextId() 使用但没有声明" % name)
    for name in sorted(declared_ids - mapped_ids):
        problems.append("消息身份 %s 声明了但没有任何 ERROR_* 映射到它（死身份）" % name)
    ids = [text_decls[n] for n in declared_ids if n in text_decls]
    if len(set(ids)) != len(ids):
        problems.append("TEXT_* 身份值有重复（两个原因会显示同一句文案）")

    # ② 文案层：显式分支必须覆盖每个身份，且文案 key 互不相同
    branch_ids = [name for name, _ in branches]
    branch_keys = [key for _, key in branches]
    if len(set(branch_ids)) != len(branch_ids):
        problems.append("customCssErrorText() 有重复的 case 分支")
    for name in sorted(set(branch_ids) - declared_ids):
        problems.append("customCssErrorText() 分支 %s 在 CustomHomeCss 里不存在" % name)
    for name in sorted(declared_ids - set(branch_ids)):
        problems.append("customCssErrorText() 缺少 %s 的显式分支（会静默走兜底文案）" % name)
    if len(branch_keys) != len(set(branch_keys)):
        problems.append("customCssErrorText() 有两个分支给同一个文案 key（原因被混淆）")
    if len(branches) != len(consts):
        problems.append("显式映射分支数 %d != ERROR_* 常量数 %d"
                        % (len(branches), len(consts)))

    # ③ 未知码层：独立文案，两侧都在，且没有被具体分支挪用
    unknown_branches = [key for key in branch_keys if key == UNKNOWN_KEY]
    if unknown_branches:
        problems.append("%s 被具体原因分支挪用（未知文案不能再顶替具体原因）" % UNKNOWN_KEY)
    if default is None:
        problems.append("customCssErrorText() 没有 default 分支（未知码无出口）")
    elif default.group(1) != UNKNOWN_KEY:
        problems.append("customCssErrorText() 的兜底分支是 R.string.%s，应为 R.string.%s"
                        % (default.group(1), UNKNOWN_KEY))

    unknown_key = default.group(1) if default else UNKNOWN_KEY
    for label, path in (("values", args.strings), ("values-en", args.strings_en)):
        if unknown_key not in string_keys(path):
            problems.append("%s 缺少 %s（未知码的文案必须两侧都有）" % (label, unknown_key))

    unmapped = sorted(name for name in consts if name not in text_map)
    return {
        "constants": sorted(consts),
        "mapped_ids": sorted(mapped_ids),
        "branches": ["%s -> R.string.%s" % pair for pair in branches],
        "default_branch": "R.string." + unknown_key,
        "counts": {
            "constants": len(consts),
            "mapped": len(consts) - len(unmapped),
            "unmapped": len(unmapped),
        },
        "unmapped": unmapped,
        "problems": problems,
    }


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--check", action="store_true", help="跑判据（默认动作）")
    ap.add_argument("--json", action="store_true", help="以 JSON 打印结果（L0 落数字用）")
    ap.add_argument("--css", default="app/src/main/java/com/xinyv/median/CustomHomeCss.java")
    ap.add_argument("--controller",
                    default="app/src/main/java/com/xinyv/median/HomeCustomizationController.java")
    ap.add_argument("--strings", default="app/src/main/res/values/strings.xml")
    ap.add_argument("--strings-en", default="app/src/main/res/values-en/strings.xml")
    args = ap.parse_args()

    if not os.path.isfile(args.css):
        usage("找不到 %s" % args.css)
    result = check(args)
    counts = result["counts"]

    if args.json:
        print(json.dumps(result, ensure_ascii=False, indent=2))
    else:
        for problem in result["problems"]:
            print("FAIL " + problem)
        if result["unmapped"]:
            print("FAIL 未映射常量: " + " ".join(result["unmapped"]))
        print("CSS error map: %d constants / %d mapped / %d unmapped"
              % (counts["constants"], counts["mapped"], counts["unmapped"]))
    return 1 if result["problems"] else 0


if __name__ == "__main__":
    sys.exit(main())
