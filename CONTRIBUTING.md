# Contributing

在项目明确采用开源许可证和贡献者条款之前，仓库不接受第三方代码合并。安全问题请按 `SECURITY.md` 私下报告。

维护者提交应满足：小范围变更、解释威胁模型、补充测试、通过 `bash tools/verify.sh`，并附真机/WebView 版本信息。任何新增网络 SDK、后台服务、权限、数据上传或脚本权限都必须同步更新隐私政策、Data Safety 工作表和发布清单。

## 构建环境

- **JDK 17**（实测基线 `openjdk 17.0.2`）。`app/build.gradle` 按 Java 17 编译，换 JDK 大版本前先确认 AGP 的最低/最高支持。当前 AGP **8.10.1**（compileSdk 36 要求 ≥ 8.9.1，见 `build.gradle` 注释）。
- **Android SDK 36**：`sdkmanager 'platforms;android-36' 'build-tools;35.0.0' 'platform-tools'`（与 `.github/workflows/*.yml` 里的安装片段一致；`app/build.gradle` **不再声明** `buildToolsVersion`，版本由 AGP 决定——AGP 8.10.1 的默认值就是 35.0.0，升 AGP 时要同步这三个 workflow 的 `sdkmanager` 版本）。
- **不要用 `./gradlew`**：仓库里的 `gradlew` 是自研 bootstrap 脚本，`git` 里的执行位不保证传给干净 clone，统一用 `bash ./gradlew <task>`。
- **JVM 参数已固定**：`gradle.properties` 的 `org.gradle.jvmargs` 带 `-XX:-UseContainerSupport`。原因是 JDK 17.0.2 的 cgroup v2 探测会抛 `CgroupInfo` NPE，让 `:app:validateSigningDebug` 在装配阶段失败（本机 `/sys/fs/cgroup` 为 `cgroup2fs`）。删掉该参数前请先在本机复现验证。

## 新增用户可见文案（E-19）

用户可见文案一律进 `app/src/main/res/values/strings.xml`：

1. **键名规范**：`<域>_<对象>_<用途>`，段间下划线、全小写下划线；域 ∈ {chrome, menu, settings, home, downloads, private, error, scanner, a11y}；禁止数字后缀（`_2`）——重复文案必须复用同一 key。
2. **Java 里不得新增裸中文字面量**：字符串字面量出现 CJK 即为违规（行注释、块注释、字符常量、`\uXXXX` 转义不算）。
3. **例外**必须登记进 `tools/cjk_allowlist.txt`（每行 `path:line` 或 `path:regex` + `# 理由`，无理由行视为非法）。
4. **提交前必跑**：`bash tools/check_cjk_literals.py --check --allowlist tools/cjk_allowlist.txt --files <改动文件>`，exit 0 才能提交；判别力自证见 `bash tools/tests/cjk_literals_selftest.sh`。
