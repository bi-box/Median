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
