# Median（本仓项目规则）

Java/Android 浏览器，零第三方 UI 依赖（纯程序化 View）。轮次计划/门禁/报告在 `.pi/plans/median-fe-r1/`（`.pi/` 不进 git，但它是唯一事实源）。

1. **每次收尾必须推送并发布 fork 版本**（不等提醒）：`git push fork main` + tag `vX.Y.Z` + `gh release create`（附 APK/AAB/mapping/SHA256SUMS）。
   - 发版提交口径：`chore(release): X.Y.Z / versionCode N`（唯一真源 `app/build.gradle` 的 `medianVersionCode/medianVersionName`）+ `CHANGELOG.md` 新节 + `fastlane/metadata/android/{zh-CN,en-US}/changelogs/N.txt`。
   - 签名：keystore `~/release.keystore`（alias `mykey`），密码在 keyring（`secret-tool lookup app android-release type storepass|keypass`）；`./build.sh --release` 需要 `MEDIAN_KEYSTORE/MEDIAN_STOREPASS/MEDIAN_KEY_ALIAS/MEDIAN_KEYPASS`。
   - 验收：`apksigner verify --print-certs` 证书 SHA-256 = `a40fefb9…cbcdee2`（`CN=Xu Qianhui`）、`aapt2 dump badging` 版本号对、`check_apk_trailing.py` PASS、从 Release 下载回来 `sha256sum -c SHA256SUMS.txt` 全 OK。
   - 上游（`origin` = bi-box/Median）**只提 issue/PR，不直接发版**。
2. 发版/收尾流程细节与踩过的坑：`.pi/plans/median-fe-r1/RELEASE-2.5.1.md`、`REPORT-r7.md`、`BACKLOG-r7.md`。
3. 设备唯一 = 真机 P40 Pro `MDX5T20730009849`（模拟器退役）；跑设备门禁前读 `.pi/plans/median-fe-r1/DEVICE.md`。设备前必须拿按次租约（优先 `slots run <项目>:<任务> --dev -- <cmd>`；手写 `dev-lease take` 时它绑调用者进程、进程退出即释放），构建前 `slots run --jobs N -- <cmd>`（手写 `build-slot take` 必须收工带 id `drop`）。
