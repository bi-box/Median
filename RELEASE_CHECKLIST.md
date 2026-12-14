# Release checklist — Google Play + GitHub

> 本仓库实际发布路径（2026-12 起）：**只在 fork `xiaquwan1001/Median` 发 GitHub Release**（用户明确：上游只提 issue/PR，不在上游发版）。Play 相关条目保持原样，作为上游维护者使用时的清单。

## 0. Fork 发布路径（本机）

- 版本真源：`app/build.gradle` 的 `medianVersionCode` / `medianVersionName`（打包脚本 sed 取值，gate 只断言三处一致）。
- 签名：keystore `~/release.keystore`，alias `mykey`，密码在 GNOME login keyring 的 `app=android-release type=storepass|keypass`。
  **无图形会话时 keyring 是锁着的**（`secret-tool: Cannot get secret of a locked object`）⇒ 发版前先确认 `secret-tool lookup app=android-release type=storepass` 能返回；不能就先把 `MEDIAN_STOREPASS`/`MEDIAN_KEYPASS` 放进 `~/.config/pi-auto/tokens.env`（`pi-cred` 通道）。
- GitHub 操作一律 `export GH_TOKEN=$(sed -n 's/^GH_TOKEN=//p' ~/.config/pi-auto/tokens.env | head -1)`（`gh` 走 HTTPS 会碰 keyring 阻塞）；`git push` 走 SSH `fork` remote。
- 发版前确认 fork 上的 `Signed release` workflow 是 `disabled_manually`（否则 tag 会触发出一次失败运行）。
- 签名事实（必须记住）：fork 的 2.5.0 / 2.5.1 用自家钥匙 `CN=Xu Qianhui` / `a40fefb9…`，与官方 2.4.0 的 `CN=Median Browser Release` / `80daf48c…` **不同** ⇒ fork 包之间可覆盖升级，**从官方 2.4.0 升级需先卸载**（会清应用数据）。Release notes 首段必须写这一条。
- 产物：`MedianBrowser-<ver>.apk`、`-<ver>.aab`（可选）、`-<ver>-mapping.txt`、`SHA256SUMS.txt`；发布后从 Release 下载回来复验 sha256 与 `apksigner verify --print-certs`。


## 1. Identity and legal

- [ ] 确认应用名、applicationId `com.xinyv.median.compat`、开发者名称和商标不会与他人冲突。
- [x] 源码许可证已确认为 GNU GPL v3.0，`LICENSE` 为完整条款文本；发布物需随附源码或提供源码获取方式。
- [ ] 将 `PRIVACY_POLICY.md` 发布到永久公开 HTTPS URL，并确认商店开发者联系邮箱有效。
- [ ] 完成 Google Play 内容分级、目标受众、广告声明、应用访问权限、Data Safety，以及 dataSync 前台服务用途声明。

## 2. Signing

- [ ] 在离线或受控环境生成强密码上传密钥；不要使用仓库、聊天记录或 CI 日志保存明文密码。
- [ ] 启用 Play App Signing，并安全备份上传密钥与恢复资料。
- [ ] 在 GitHub Actions Secrets 配置 `MEDIAN_KEYSTORE_BASE64`、`MEDIAN_STOREPASS`、`MEDIAN_KEY_ALIAS`、`MEDIAN_KEYPASS`。
- [ ] 确认签名证书 SHA-256 指纹并写入私有发布记录。

## 3. Build gates

- [ ] `./tools/static_checks.sh` 通过。
- [ ] `./tools/verify.sh` 在有 Android SDK 的干净环境通过。
- [ ] Release AAB 和 APK 均由同一 tag、同一 commit、同一密钥生成。
- [ ] 检查 R8 mapping、native symbols（如未来加入 native 库）和 `SHA256SUMS.txt` 的归档。
- [ ] 从 GitHub Release 下载产物并复验 SHA-256，不只测试本机构建。

## 4. Device and website matrix

至少覆盖：

- [ ] Android 8/9、10/11、12/13、14、15、16；低内存和主流厂商系统。
- [ ] 当前稳定 System WebView、一个较旧但仍受支持的 WebView、WebView 更新前后升级。
- [ ] 冷启动、热启动、20/50 标签、进程被杀恢复、旋转、分屏、深色模式和大字体。
- [ ] HTTP、HTTPS、证书错误、重定向环、下载重定向、登录态下载、超大文件、无 Range 服务器、断网/切网/磁盘不足。
- [ ] 摄像头、麦克风、位置、文件选择、外部 Intent、弹窗、多窗口、全屏视频和画中画。
- [ ] 隐私窗口与普通窗口数据隔离；不支持隔离的设备必须明确拒绝。
- [ ] 用户脚本权限、`@connect`、私网阻断、重定向、菜单命令、剪贴板和下载。
- [ ] 密码保存/读取/删除、生物认证取消、系统锁屏变化、备份导入错误密码和损坏文件。

## 5. Play Console

- [ ] 上传 AAB 到 Internal testing，解决所有预发布报告崩溃、ANR、安全和兼容警告。
- [ ] 完成适用于账号类型的封闭测试要求，不直接跳到 Production。
- [ ] 上传至少手机截图、512×512 图标、1024×500 feature graphic，并检查所有素材没有侵权内容。
- [ ] 商店文案不使用“最安全”“最快”“超过 Via”等无法证明的绝对表述。
- [ ] 先小比例 staged rollout；监控 crash-free users、ANR、评分和关键兼容问题后再扩大。

## 6. GitHub

- [ ] tag 必须与 `app/build.gradle` 的 versionName 完全一致，如 `v2.1.11`。
- [ ] GitHub Release 同时提供签名 APK、AAB（可选，仅供 Play 上传）、SHA256SUMS、变更日志和已知问题。
- [ ] 开启 Private Vulnerability Reporting、Dependabot 和 branch protection。
- [ ] 不上传 keystore、密码、Play service account JSON、用户数据、构建缓存或测试站点凭据。
