# 贡献指南

感谢你对 HyperAutoTask 的兴趣。

## 提交问题

提交 Issue 前，请确认：

- 已阅读 README 的系统要求，并确认模块在 LSPosed 中已启用且作用域包含「安全服务」。
- 附上：手机型号、HyperOS 版本、安全服务版本（设置 → 应用管理 → 安全服务）、模块版本。
- 带上可复现步骤；涉及执行异常时，请附上模块界面里的执行记录截图或 LSPosed 日志。

## 提交代码

- 开发前先开 Issue 讨论较大改动，避免返工。
- 一个 PR 只做一件事；标题与描述说明动机与验证方式。
- 新增 hook 必须遵循以下原则：
  1. **不得让宿主崩溃**：每个 hook 独立 try/catch，失败只记录日志。
  2. **只注入必要进程**：自动任务引擎在 `com.miui.securitycenter.remote`，不要在 UI 进程安装 hook。
  3. **版本可降级**：适配新版本时保留对旧版本的判断，或明确标注最低支持版本。
  4. **更新技术笔记**：涉及新类名/方法签名时同步更新 `docs/technical-notes.md`。
- 代码风格遵循 Kotlin 官方规范；资源需同时提供 `values` 与 `values-zh-rCN`。

## 适配新版本安全服务

1. 取出新版 `MIUISecurityCenter.apk`，用 jadx 反编译 `classes2.dex` 与 `classes3.dex`。
2. 核对 `docs/technical-notes.md` 中的类名与方法签名是否仍然有效。
3. 若类名（如 `h6.m`、`hj.a`）因混淆变化，更新 `HostInfo` 常量与文档。
4. 在真机上验证：模块加载日志、触发一次任务、界面出现记录。
5. 更新 `MIN_HOST_VERSION_CODE` 与 README 的适配版本。

## 许可

提交 PR 即表示你同意代码以 GPL-3.0 许可发布。
