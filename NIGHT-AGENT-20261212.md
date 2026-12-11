# NIGHT-AGENT-20261212 — 字节大小文案的边界取整（Median）

工作目录 `/home/xuqianhui1001/projects/Median`，分支 `main`，开工 HEAD `83bce9a`（2.8.1 / versionCode 111），工作树干净。
本轮按任务口径**只做本地 commit**（不 push、不发版，见「没做的」）。

## 一、选型：为什么是这一项

读过的「下一步」材料：

| 文件 | 结论 |
|---|---|
| `AGENTS.md` | 发版/签名/设备口径；设备动作与发版都不在本轮范围（任务禁止 push，且无设备授权） |
| `README.md` | 功能面清单（下载中心、存储面板、主页等），无待办 |
| `.pi/plans/median-fe-r1/NEXT-ROUND.md` | r13 候选 1（设备面三项）/ 2（门禁合并压时间）/ 3（CSS 码↔资源 pin）/ 4（记录项）/ 5（上游 issue，等 review） |
| `.pi/plans/median-fe-r1/REPORT-r12.md` §五 | 明确列出「设备面三项未做」及其前置 |
| `BACKLOG-r7.md` §二 | 记录项（G-15、A-05 第三态夹具、D7 暖设备、chars 额度、CSS 码 pin） |
| `BACKLOG-r6.md` §一 | 存量 P1/P2 已基本闭环 |

r13 候选里候选 1/3/4 全部要真机租约，候选 2 是门禁重构（不是产品改动），候选 5 等维护者。
⇒ 产品面**已无登记中的已知缺陷**；于是按「范围最小 + 可自测 + 必须是真 bug」自己在代码里找了一条：

**`ByteFormat.humanBytes()` 先按精确值选单位、再用 `%.1f` 渲染，导致单位边界附近打印出「下一单位已经覆盖」的数字。**

`grep` 证据（修前，见 §二）：`ByteFormat` 被 `MainActivity`（主页存储占用）、`DownloadCenterActivity`（大小/速度/ETA 行）、
`AdaptiveDownloadService`（通知）三处调用；`StoragePolicy.format()` 是同一算法的第二份拷贝，用于存储占用面板。
两个函数都**没有任何自测**（`grep -rl ByteFormat tools/` 零命中）。

## 二、缺陷复现（修之前的实测输出）

```console
$ mkdir -p /tmp/bfprobe && javac -encoding UTF-8 --release 17 -d /tmp/bfprobe \
    app/src/main/java/com/xinyv/median/ByteFormat.java /tmp/ByteFormatProbe.java \
  && java -cp /tmp/bfprobe ByteFormatProbe
1048570 -> 1024.0 KB
1048575 -> 1024.0 KB
1073741820 -> 1024.0 MB
```

1 048 570 B 是 1023.99 KB，`%.1f` 四舍五入后成了 `1024.0 KB`；差 1 B 就到 1 GiB 的值打印成 `1024.0 MB`。
用户看到的是一个"不存在"的读数，且同一毫秒的数字与下载中心其它位置（GB 口径）对不上。

先写自测、让它先红（这就是判据自证的阴性控制）：

```console
$ javac --release 17 -d /tmp/bfpre app/src/main/java/com/xinyv/median/ByteFormat.java tools/tests/ByteFormatSelfTest.java \
  && java -cp /tmp/bfpre com.xinyv.median.ByteFormatSelfTest
Exception in thread "main" java.lang.AssertionError: rounds up across the KB/MB boundary: expected "1.0 MB" but was "1024.0 KB"
rc=1
```

## 三、改了什么

| 文件 | 改动 |
|---|---|
| `app/src/main/java/com/xinyv/median/ByteFormat.java` | `humanBytes()` 改成**先按目标精度取整、再由取整结果选单位**：KB/MB 以「十分之一」为单位取整（`Math.round(bytes / 1024 * 10)`），只有 `< 10240` 才留在该单位；GB 以百分之一为单位。渲染改整数拼接（新增私有 `decimal(value, scale)`），不再走 `String.format`/`Locale`（`Locale` import 随之删除）。`humanSpeed()` 不变（就是 `humanBytes + "/s"`）。 |
| `app/src/main/java/com/xinyv/median/StoragePolicy.java` | `format()` 的重复实现删掉，改为 `return ByteFormat.humanBytes(bytes);`——存储占用面板和下载面从此同一口径（同一处边界 bug 一起修好）。`Locale` 仍被 `sizeOfNamedCaches()` 使用，保留。 |
| `tools/tests/ByteFormatSelfTest.java`（新增，39 行） | 17 条断言：单位边界 0 B/负数/1 B/1023 B/1 KB/最后整 KB/一位小数/`1 048 570 B → 1.0 MB`（回归点）/差 1 B 到 1 MB/1 MB/最后整 MB/`1 073 741 820 B → 1.00 GB`（回归点）/1 GB/两位小数，以及 `humanSpeed` 的三条。文件名带 `SelfTest` ⇒ 被 `tools/static_checks.sh` 的**自动发现**接走，不需手工接线。 |

行为变化只有两处、都是"读数不再是 1024.x"：KB→MB 与 MB→GB 的边界；其余所有取值逐字不变（见下表定点比对）。

## 四、验证命令与结果

| # | 命令 | 结果 |
|---|---|---|
| 1 | `javac --release 17 -d /tmp/bfpre ByteFormat.java tools/tests/ByteFormatSelfTest.java && java -cp /tmp/bfpre com.xinyv.median.ByteFormatSelfTest`（**修前**） | **红**（rc=1，`expected "1.0 MB" but was "1024.0 KB"`）← 阴性控制 |
| 2 | 同上（**修后**，`/tmp/bfpost`） | **绿** `ByteFormat self-test passed` rc=0 |
| 3 | `bash tools/static_checks.sh --only ByteFormatSelfTest` | `ok ByteFormatSelfTest（自动发现） ByteFormat self-test passed` rc=0 |
| 4 | `bash tools/static_checks.sh --list \| grep ByteFormatSelfTest` | 列在第 15 行，`→ auto(自动发现)`：确认已接线（不是只在我手敲的命令里绿） |
| 5 | `StoragePolicy` 离线编译 + 定点探针（用 3 个 Android 桩类：`android.content.Context` / `android.content.pm.ApplicationInfo`，桩只放 `/tmp/spcheck`，不进仓） | 编译通过；`0→0 B`、`1023→1023 B`、`1024→1.0 KB`、`1048570→1.0 MB`、`1073741820→1.00 GB`、`1610612736→1.50 GB`，与 `ByteFormat` 逐字一致 |
| 6 | `python3 tools/check_cjk_literals.py --check --files ByteFormat.java StoragePolicy.java` | rc=0（本轮只加中文注释/文档，没有新增裸中文字面量） |
| 7 | `bash tools/static_checks.sh`（全量，`PATH=/usr/bin:$PATH`） | **环境不全，未跑完**：前 66 行全绿（`Java syntax sanity passed for 111 files`、15 个 node 夹具、各 selftest），随后 `FAIL [ENV-02] 缺少 javac: /home/xuqianhui/android-dev/jdk17/bin/javac` 退出。见 §五 |
| 8 | `git status --short` / `git show --stat HEAD` | 工作树干净，`880b8b6` 三文件 +62/−14 |

全量 static_checks 的两条**环境**障碍（与本次改动无关，基线同样存在）：

- `~/.pi/agent/bin/rg` 是坏二进制（`无法执行二进制文件: 可执行文件格式错误`），全量跑必须 `PATH=/usr/bin:$PATH` 才走到后面；
- 脚本硬编码 `JAVA_HOME=/home/xuqianhui/android-dev/jdk17`，本机该目录不存在（也没有 `ANDROID_HOME`/`android-36` 的 `android.jar`）⇒ `ENV-02` 直接退出，`lint`/`assemble` 这类编译档同理跑不了。

## 五、没做的（诚实标注）

| 项 | 为什么没做 |
|---|---|
| push / tag / GitHub Release | 本轮任务明确禁止 push（与仓里 `AGENTS.md` 规则 1「每次收尾必须发版」冲突，本轮按任务口径执行）；因此 **`medianVersionCode` 仍 111、`CHANGELOG.md` 与 fastlane changelog 不动**（不进 CHANGELOG 的理由：仓里 CHANGELOG 是「每个已发布版本一节」的格式，没有未发版条目） |
| gradle 编译 / `lintRelease` / APK 体积与签名校验 | 本机无 Android SDK 与 `android-dev/jdk17`（§四第 7 条），签名与产物验收属发版动作，本轮不发版 |
| 真机回归（P40 Pro） | 无按次设备租约、且设备动作需用户点头；本轮改动是纯文案函数，已有离线定点比对 |
| r13 候选 1（`infra/e2e_stale_cancel.py`、DA1 连跑、英文 360 dp） | 需真机租约，超出本轮「最小可自测」范围 |
| r13 候选 2（合并 r11/r10 判据压墙钟） | 属门禁重构，不是产品改动，且需改 ID 快照与评审，3 h 内风险不划算 |
| r13 候选 3（CSS 码↔资源 pin） | **已经做了**：`tools/check_css_error_map.py` 现存且实跑 rc=0（`7 constants / 7 mapped / 0 unmapped`），BACKLOG 那行是过期条目（本轮未改，仅记录） |
| 顺手发现的第二个疑似缺口：陈旧 `ACTION_RESUME` | `AdaptiveDownloadService.onStartCommand()` 对 `ACTION_RESUME`/`ACTION_DOWNLOAD` 只挡 `null` 与 `cancelled`，**没有**像 `DownloadPausePolicy`/`DownloadCancelPolicy` 那样挡终态：一条已完成记录收到过期/重复的 resume 会先 `startForegroundCompat("准备下载")`（72xx 进度通知重绘）再被 `runTask()` 的 completed 守卫立刻返回。用户可见性=瞬时闪一下，**且没有真机就证明不了可复现路径**（paused 通知上有 resume 按钮、完成态没有）⇒ 本轮只记录，不进代码（要动它得同时想清楚重复 resume 的 FGS 时序） |

## 六、本地产物

```
880b8b6 fix(download): 字节大小先按精度取整再选单位，不再打印 1024.0 KB
        app/src/main/java/com/xinyv/median/ByteFormat.java    (+21/−6)
        app/src/main/java/com/xinyv/median/StoragePolicy.java (+2/−8)
        tools/tests/ByteFormatSelfTest.java                   (+39，新)
```

---

# 第二轮（同日）：过期 start/resume 把已完成记录拉回前台

工作目录 `/home/xuqianhui1001/projects/Median`，分支 `main`，开工 HEAD `9b844a6`，工作树干净。
口径同第一轮：**只做本地 commit**（不 push、不发版）。

> 任务里写的「Flutter 客户端」与实际不符：本仓是 Java/Android（`app/src/main/java/...`，System WebView），
> 没有任何 Dart 代码。本轮按仓内真实技术栈执行。

## 一、选型：为什么是这一项

| 材料 | 结论 |
|---|---|
| `AGENTS.md` / `README.md` | 无待办；发版/设备口径不在本轮范围 |
| `.pi/plans/median-fe-r1/NEXT-ROUND.md` | r13 候选 1/3/4 都要真机租约，候选 2 是门禁重构，候选 5 等维护者 |
| 第一轮报告 §五末行 | 自己登记的「顺手发现的第二个疑似缺口：陈旧 `ACTION_RESUME`」 |
| `DownloadPausePolicy` / `DownloadCancelPolicy` | 陈旧 **pause / cancel** 各自已有纯函数判定表；**start / resume** 这条腿没有 |

于是接第一轮留下的那条：`AdaptiveDownloadService.onStartCommand` 对 `ACTION_DOWNLOAD` /
`ACTION_RESUME` 只挡 `current == null` 与 `status == cancelled`，**不挡 completed**。

## 二、缺陷与影响（读代码 + 实测口径）

1. 通知栏的「继续」按钮来自 `buildNotification(..., resumable=true)`（失败横幅 line 476 也带它），
   以及 `START_REDELIVER_INTENT` 重放的原始 intent —— 两者都可能点名一条**已完成**记录；
   完成横幅（82xx）只有「打开/分享」，`DownloadCenterActivity` 的继续/重试按钮也只出现在
   `canResume(status)`（paused/failed）行上 ⇒ completed 收到 start/resume **只可能是陈旧请求**。
2. 走到 line 244 `startForegroundCompat(buildNotification(... "准备下载" ...))`：72xx 进度通知被重新
   弹到 LOW 频道上，紧挨着真正的完成横幅；随后 `runTask` 的 completed 守卫立刻返回
   （`completed = true; return;`），前台再被撤掉 ⇒ 用户看到一次「在准备下载」的闪烁。
3. Android 15 起 `dataSync` 前台服务有 6 小时共享额度（本类 `onTimeout()` 就是为它写的），
   一次 no-op 也在花额度。
4. 最坏情形：`startForeground` 被系统拒绝（后台启动限制）时，line 247–251 的 catch 会
   `store.updateAdaptive(id, STATUS_FAILED, "background_blocked", …)` —— **把一条已完成记录改写成失败**，
   完成横幅与它的 localUri 语义一起被抹掉。

复现无法离屏做（要真机 + 通知栏陈旧 action），所以判据建在**纯函数 + 接线位置**两侧（见 §四）。

## 三、改了什么

| 文件 | 改动 |
|---|---|
| `app/src/main/java/com/xinyv/median/DownloadStartPolicy.java`（新，49 行） | 纯判定表：`completed` / `cancelled` → `SKIP`，其余（`failed` / `paused` / `pending` / `waiting` / `downloading` / 未知 / null）→ `START`。注释写清两件易错事：(a) `failed` **故意不跳**——失败横幅的「继续」是真重试；(b) `cancelled` 的 `SKIP` 只表达「runTask 不会干活」，不替代更早分支里的 `deletePartialFiles`。 |
| `app/src/main/java/com/xinyv/median/AdaptiveDownloadService.java`（+9） | start/resume 分支在 `startForegroundCompat` **之前**加守卫：`DownloadStartPolicy.decide(current.status) == SKIP` → `stopSelfResult` + `START_NOT_STICKY`，不发任何通知。 |
| `tools/tests/DownloadStartPolicySelfTest.java`（新，44 行） | 12 条断言：completed/cancelled→SKIP；failed/paused/pending/waiting/downloading/空串/未知/null→START。文件名叫 `*SelfTest` ⇒ 被 `tools/static_checks.sh` **自动发现**接走（66 → 67 个）。 |
| `tools/emptycatch_allowlist.txt`（3 行号） | 见 §四第 5 条：台账在 HEAD 已漂 38 行（在 S11 ±40 窗口内），我插入 9 行后越窗变红；用仓里的 `infra/resync_emptycatch.py --write --check` 修正（1318→1365 / 1517→1564 / 1560→1607），理由与注释不动。 |

行为变化只有一条、且只在陈旧路径上：**completed（与早已被更早分支拦下的 cancelled）不再进前台**。
正常下载、暂停后继续、失败后重试（含失败横幅的「继续」）全部逐字不变。

## 四、验证命令与结果

| # | 命令 | 结果 |
|---|---|---|
| 1 | `tools/static_checks.sh --only DownloadStartPolicySelfTest`（`PATH=/usr/bin:$PATH`） | **绿** `ok DownloadStartPolicySelfTest（自动发现） DownloadStartPolicy self-test passed` rc=0 |
| 2 | 双侧变异自证（`/tmp/dlstart_mutation.sh`，临时目录里改 `decide()` 后重编重跑） | **两侧都红**：变异 1「只挡 cancelled」（= 修之前的行为）→ `已完成记录不重启 worker: expected 0 but was 1`；变异 2「终态一律跳过」→ `失败横幅上的继续=真重试: expected 1 but was 0`。说明判据有判别力，不是「现在绿」 |
| 3 | `python3 tools/java_syntax_sanity.py` | `Java syntax sanity passed for 112 files` rc=0（原 111，新增政策类被自动纳入） |
| 4 | 接线核对（`/tmp/dlstart_wiring.py`，注释/字符串感知，gate-r12 H1 同口径） | `ok 守卫 line 242 位于启动分支（line 248）之前，startForegroundCompat 在 line 254（守卫之后）`、`ok decide 调用点 1 处` rc=0。**阴性控制**（内存里删掉守卫块重跑）→ `FAIL DownloadStartPolicy.decide 调用点 0 处（应为 1）` rc=1 ⇒ 纯函数不是装饰 |
| 5 | `bash .pi/plans/median-fe-r1/gate-r12.sh fast` | 修前（首次跑）：`FAIL R0 … S11 台账校验失败 台账失实 2 条：AdaptiveDownloadService.java:1318 / 1517` ← **本次插入触发的真红**；`H1..H6 全 PASS`、`---- PASS=6 FAIL=1 ----`。resync 台账后重跑：S11 那条消失，`---- PASS=6 FAIL=1 ----` 只剩环境项（见下） |
| 6 | 基线对照：`git stash push -u` 后跑同一条 `gate-r12.sh fast`，再 `git stash pop` | 基线同样 `FAIL R0 … FaviconSelfTest / S3a(SelfTest 66/66, strict=空, rc=1) / StaleCancelSelfTest`、`---- PASS=6 FAIL=1 ----` ⇒ **R0 的红与本次改动无关**，是缺 `android.jar` 的环境问题 |
| 7 | `PATH=/usr/bin:$PATH JAVA_HOME=/usr/lib/jvm/java-21-openjdk-arm64 bash tools/static_checks.sh`（全量） | **FAIL 7/21**，且全部是同一原因：`程序包 android.content / android.util / android.app 不存在`（本机无 `ANDROID_SDK_ROOT/platforms/android-36/android.jar`，`/home/xuqianhui/android-dev` 不存在）。我的 `DownloadStartPolicySelfTest` 在这批里是 `ok`；基线 7 条同样红（同一份日志里 21 个自测共用同一 android.jar 判定） |
| 8 | `python3 tools/check_cjk_literals.py --check --files <改动两个 .java>` | rc=1，12 条「未登记的中文字面量」**全部是存量**（728/915/957/… 行）。把 `HEAD` 版服务文件单独跑同一检查也是同样的 12 条 ⇒ 本轮只加中文注释，没有新增裸中文字面量 |
| 9 | `git status --short` / `git log --oneline -2` | 工作树干净，`4bfb9f7 fix(download): 过期 start/resume 不再把已完成记录拉回前台` |

## 五、没做的（诚实标注）

| 项 | 为什么没做 |
|---|---|
| push / tag / GitHub Release | 任务明确禁止 push（与仓 `AGENTS.md` 规则 1 冲突，按任务口径执行）；`medianVersionCode` 仍 111，`CHANGELOG.md`/fastlane 不动（仓里 CHANGELOG 是「每个已发布版本一节」） |
| 真机复现（点通知栏陈旧「继续」） | 无按次设备租约，且设备动作需用户点头；且陈旧 action 本身没有稳定制造手段（要在通知栏里留住旧按钮），离线判据已覆盖判定与接线 |
| gradle 编译 / `lintRelease` / APK 校验 | 本机无 Android SDK（§四第 7 条）⇒ `build-lite`、`B1`、`ST1` 都跑不了 |
| `gate-r12.sh fast` 转绿 | 红的三条（F1b / S3a strict / C4）都是缺 `android.jar`，基线同样红（§四第 6 条），不是本轮能修的 |
| 同类第二处：`DownloadCenterActivity.sendService()` 在 ACTION_RESUME 时**先**把记录改写成 `PENDING` 再起服务 | 只用 `canResume(status)`（paused/failed）的按钮才会走到它，今天不可达；但若将来有别的入口用 ACTION_RESUME 点已完成记录，改写在服务守卫**之前**发生，守卫就看不到了。本轮只记录：要修得同时决定「UI 侧该不该先改状态」 |
| `CONTROLS.putIfAbsent` 命中时 `return START_NOT_STICKY` 却不撤刚起的前台通知 | 与本轮不是同一个洞（重复 start 一个正在下载的记录），改动要连带想 FGS 时序；记录项 |
| r13 候选 1/2/4 | 需真机租约或属门禁重构，超出「1 个最小可自测改进」范围 |

## 六、本轮产物

```
4bfb9f7 fix(download): 过期 start/resume 不再把已完成记录拉回前台
        app/src/main/java/com/xinyv/median/DownloadStartPolicy.java     (+49，新)
        app/src/main/java/com/xinyv/median/AdaptiveDownloadService.java (+9)
        tools/tests/DownloadStartPolicySelfTest.java                    (+44，新)
        tools/emptycatch_allowlist.txt                                  (3 行号 resync)
```
