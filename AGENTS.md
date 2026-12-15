# AGENTS.md

## 项目范围

- 本项目是 Android 手机端应用“蝙蝠加友”，包名 `com.batchadd.mobile`，源码位于 `android/`。
- 根目录的 Windows + USB 原型、`app/`、`assets/`、`run.py`、`build.py` 等属于历史目录，已被 `.gitignore` 忽略，不在 Android 任务范围内。
- 公开仓库为 `changjun-zheng/bat-add`，Release APK 附件使用英文文件名 `BatchAdd-vX.Y.Z.apk`。

## 架构

- `HomeActivity.java`：Material 3 三页主界面，负责任务列表、运行控制、设置、无障碍引导和检查更新。
- `AddAccessibilityService.java`：无障碍自动化核心流程；只做页面识别、输入、点击和等待，不绕过平台安全验证。
- `BatChatTarget.java`：优先匹配官方包名 `www.batchat.feifu` / `com.woyue.batchat`，兜底按应用名“蝙蝠聊天 / 蝙蝠”或包名包含 `batchat` 查找。
- `AccessibilityGuide.java`：按手机品牌生成无障碍开启步骤，负责跳转系统无障碍设置和应用信息页。
- `IdFileParser.java`：解析 TXT、CSV、XLSX、DOCX，限制文件大小和解压体积，导入前必须展示预览。
- `TaskStore.java` / `AutomationBus.java`：本地任务持久化和运行状态分发。
- `UpdateManager.java`：读取 GitHub Latest Release、下载 APK、校验 SHA-256 / 包名 / versionCode，并调起系统安装器。

## 构建与检查

要求 JDK 17+ 和 Android SDK 35。优先使用项目 Gradle Wrapper：

```powershell
cd android
.\gradlew.bat :app:testDebugUnitTest :app:lintDebug :app:assembleDebug :app:assembleRelease --no-daemon --console=plain
```

Linux/macOS 使用 `./gradlew`。修改 Android 代码或资源后，至少运行与 CI 相同的上述检查；当前没有单元测试，`testDebugUnitTest` 可能显示 `NO-SOURCE`。不要把 `android/app/build/`、APK、截图或本地发布目录提交到仓库。

## 交互与安全约束

- 无障碍服务不能被普通 Android 应用自动开启；不得通过 ADB、root、漏洞或伪造系统流程绕过用户的明确确认，只能提供准确引导和系统设置跳转。
- 遇到验证码、滑块、安全验证或平台风控时，自动暂停并等待人工处理；禁止实现绕过逻辑。
- 搜索结果必须与目标蝙蝠 ID 完全一致才可进入资料页和发送申请。
- 不要搜索随机真实用户或向其批量发送好友申请；测试只能使用用户明确提供的受控账号、无效 ID 或演练模式。
- 运行日志只用于内部诊断，不在应用主界面展示。
- 所有界面文案使用中文，保持 Material 3 浅色风格、明确的禁用态和友好的空状态。

## 更新与发布

- 发版前同时提升 `versionCode` 和 `versionName`；更新器按 `versionName` 判断提示，按 `versionCode` 校验安装包。
- 所有正式版本必须使用同一个固定签名密钥，否则 Android 会阻止覆盖安装；不得把 keystore、密码或签名配置提交到公开仓库。
- 当前 `build.gradle` 仍使用 debug 签名，仅适合测试分发。切换到正式签名或修改 CI/CD 密钥前必须先征得用户确认。
- GitHub Actions 只负责构建、lint、测试和上传校验产物，不自动创建公开 Release；公开发布需用户明确确认。
- 不自动执行 `git commit` 或 `git push`，除非用户明确要求。
