# HyperAutoTask

> 针对 HyperOS「安全服务」自动任务功能的 LSPosed 优化模块：补全执行日志、开放任务数据、增强自动化能力。

![Build](https://github.com/Onimaimai/HyperAutoTask/actions/workflows/build.yml/badge.svg)
![License](https://img.shields.io/badge/license-GPL--3.0-blue)

## 它解决什么问题

HyperOS 的「自动任务」是一个实用但偏黑盒的功能：任务触发后，除了通知栏的提示，你无法知道：

- 任务**为什么没有触发**——是条件没满足，还是根本没被评估？
- 任务**什么时候执行过**、执行了哪个动作？
- 某个任务是否在**反复触发**（例如 WiFi 断连导致连续执行）？

系统其实在 `files/debug_log/task_flow.log` 里记录了很完整的流水，但普通用户没有 root + adb 就看不到。**HyperAutoTask 把这些信息带到明面上，并在此之上逐步补全自动任务本应具备的开放能力。**

## 功能

### v1.2.0

- **记录可读化**：执行记录按「任务 / 条件 / 结果 / 动作」拆解展示。
- 修复部分设备上模块已激活却显示「未激活」的问题。

### v1.1.0

- **Miuix 界面**：基于 [Miuix](https://github.com/miuix-kotlin-multiplatform/miuix) 重写，支持 Monet 取色、深浅色、折叠大标题与下拉刷新。
- **激活引导**：模块未激活时给出分步指引，并可一键重启安全服务使模块生效。
- 修复模块不出现在 LSPosed 模块列表的问题。

### v1.0.0

- **执行记录**：在模块界面直接查看自动任务的条件评估、动作执行流水，无需 adb。
- **任务状态变更**：记录任务被启用/禁用、进入执行态/退出态的时间点。
- **激活状态自检**：一眼确认模块是否已加载进宿主、宿主版本是否在适配范围内。

### Roadmap

- [ ] 任务导出 / 导入（JSON），便于备份与跨设备迁移
- [ ] 任务复制
- [ ] 执行记录按任务筛选、导出
- [ ] 自定义动作：执行任意 Intent / 快捷指令
- [ ] 条件增强：更多触发源（通知、传感器、时间表达式等）
- [ ] 调试模式：条件不满足时提示具体是哪一项

## 系统要求

- Android 10+
- HyperOS（已在安全服务 `13.6.5-261003.0.1` / versionCode `40001365` 上完成适配与验证）
- LSPosed（Zygisk 或 Riru 均可）
- Root（模块界面读取宿主日志时需要）

## 安装

1. 从 [Releases](https://github.com/Onimaimai/HyperAutoTask/releases) 下载最新 APK 并安装。
2. 在 LSPosed 中启用 HyperAutoTask，作用域**只勾选「安全服务」**。
3. 强制停止「安全服务」或重启手机。
4. 打开 HyperAutoTask，确认状态显示「已激活」。

## 使用

打开模块即可看到最近的执行记录。点「打开自动任务」可直接进入系统的自动任务管理页。

记录为空时，请先在系统里触发一次任意自动任务。

## 工作原理

模块只注入安全服务的 `:remote` 进程（自动任务引擎所在进程），不触碰 UI 进程与系统框架：

- 镜像宿主持久化日志器写入的 `task_flow.log`，获得条件评估与动作执行事件。
- 拦截数据库帮助类更新任务开关与状态的调用，获得状态变更事件。

事件写入宿主 `files/debug_log/hyperautotask_trace.jsonl`，模块界面通过 root 读取。

技术细节与静态分析依据见 [docs/technical-notes.md](docs/technical-notes.md)。

## 构建

```bash
./gradlew assembleRelease
```

发布签名通过项目根目录的 `signing.properties` 或环境变量 `SIGNING_*` 提供；未配置时使用 debug 签名。参考 [signing.properties.example](signing.properties.example)。

CI 在每次推送与 PR 时构建；推送 `v*` 标签会自动创建 GitHub Release 并附上 APK 与 SHA256。

## 参与贡献

欢迎 Issue 与 PR。提交前请阅读 [CONTRIBUTING.md](CONTRIBUTING.md)。适配新版本安全服务时，请同步更新 `docs/technical-notes.md` 中的类名与签名。

## License

[GPL-3.0](LICENSE)

## 致谢

- [LSPosed](https://github.com/LSPosed/LSPosed) — 框架
- [HyperCeiler](https://github.com/ReChronoRain/HyperCeiler) — HyperOS 模块工程实践参考
- [KernelSU](https://github.com/tiann/KernelSU) — 文档与发布规范参考
