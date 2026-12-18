# AGENTS.md

## 项目定位

Lull 是面向 X（`com.twitter.android`）的 Kotlin Xposed 模块，基于 `libxposed/api` 102 与 DexKit。不要使用旧版 `de.robv.android.xposed` API。

## Hook 与架构约束

- `libxposed/api` 102 与 `DexKit` 较新，编写或修改相关代码前先查阅本地依赖源码/字节码（Gradle 缓存或 `references/`）及项目现有用法，不要凭记忆猜测 API 签名。
- 目标分析使用未 `--deobf` 的 jadx 输出；通过业务锚点与类型签名定位，不硬编码易变的混淆短名，修改定位契约时递增对应 resolver 的 `revision`。
- 注重软件工程的品味与设计：保持清晰的模块边界与单一职责，做克制、恰当的抽象，避免过度设计或补丁式堆砌。
- 保持清晰的目录结构与文件粒度：按功能域组织包和目录，单文件聚焦单一职责、避免过度膨胀，不写 `Utils`/`Helper` 这类大杂烩文件。
- 保持模块轻量与代码整洁：克制引入不必要的依赖，及时清理死代码和冗余资源，关注 APK 体积。
- 本地研究资料和临时 APK 放 `references/`（已忽略），不要提交任何反编译产物或第三方大段源码。

## 真机调试与验证

- 修改代码后运行 `./gradlew :app:assembleDebug :app:lintDebug`。
- 调试机已授予 ADB root 权限并启用核心破解，无视签名校验，debug / release 等任意 APK 均可直接覆盖安装；建议用 `adb push` + root `pm install -r` 安装（避免系统流式安装弹窗卡住），改完代码构建后可直接安装到真机，并重启 `com.twitter.android` 结合 logcat 与 `/data/adb/lspd/log/` 中的 LSPosed 日志验证。
- 若 ADB 设备离线（通常表示手机已拔掉），需要真机上下文或验证时不要猜测实现，应暂停并提示用户重新连接。
