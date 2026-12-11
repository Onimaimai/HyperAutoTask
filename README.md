# HyperAutoTask

> 针对 HyperOS「安全服务」自动任务功能的 LSPosed 优化模块：直接在系统自带的自动任务页面里，补上它本该有的能力。

![Build](https://github.com/Onimaimai/HyperAutoTask/actions/workflows/build.yml/badge.svg)
![License](https://img.shields.io/badge/license-GPL--3.0-blue)

## 它解决什么问题

HyperOS 的「自动任务」是一个实用但偏黑盒的功能：任务触发后，除了通知栏的提示，你无法知道：

- 任务**为什么没有触发**——是条件没满足，还是根本没被评估？
- 任务**什么时候执行过**、执行了哪个动作？
- 某个任务是否在**反复触发**（例如 WiFi 断连导致连续执行）？

系统其实在 `files/debug_log/task_flow.log` 里记录了很完整的流水，但普通用户没有 root + adb 就看不到。**HyperAutoTask 把这些信息带到明面上，并在此之上逐步补全自动任务本应具备的开放能力。**

## 功能

### v1.4.0 — 直接增强系统自带的「自动任务」页面

不另起界面。打开系统「自动任务 → 我的任务」，长按任意任务进入多选，底部菜单会多出几项：

| 操作 | 位置 | 说明 |
| --- | --- | --- |
| 运行 | 多选菜单 | 不等条件满足，立即执行一次选中的任务 |
| 复制 | 多选菜单 | 以选中任务为模板生成新任务，条件、动作、退出条件完整拷贝；副本默认停用 |
| 批量启用 / 批量停用 | 多选菜单 | 一次切换多个任务的开关 |
| 导出 | 多选菜单 | 把选中任务导出为 JSON，写入剪贴板并保存到宿主文件目录 |
| 导入 | 页面右上角菜单 | 从剪贴板读回导出的任务并恢复（新 uuid，开关按导出时状态） |

落库与注册走宿主自己的保存路径（`h6.c#x0` + `OperationListCollectService.v`），与手动新建任务完全等价，不需要改数据库。

### v1.3.0

- 模块内任务列表 / 详情 / 手动运行（实验性；v1.4.0 起页面内增强取代了这个方向）。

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

- [x] 任务导出 / 导入（v1.4.0，剪贴板 + 文件）
- [x] 任务复制（v1.4.0）
- [ ] 导出文件改为可分享的标准文件（系统分享面板），导入支持选文件
- [ ] 条目侧滑菜单：运行 / 复制 / 编辑，免去长按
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

**日常用系统自己的页面**：安全服务 → 自动任务 → 我的任务。

- 长按任务 → 多选 → 底部菜单：运行 / 复制 / 批量启用 / 批量停用 / 导出（放不下的收在「更多」里）。
- 右上角「⋯」→ 导入：先把导出的 JSON 复制到剪贴板，再点它。

模块 App 本身只做三件事：确认是否已激活、查看执行记录、一键打开自动任务页面。

## 工作原理

模块注入安全服务的两个进程，都不修改系统框架：

- **主进程（自动任务页面所在）**：等页面类加载后挂钩 `MineTaskFragment` 的多选回调与 `TaskManagerActivity` 的菜单，往原生菜单里追加条目；点击后调用宿主自己的保存、开关与注册入口。
- **`:remote` 进程（自动任务引擎）**：镜像宿主持久化日志器写入的 `task_flow.log`，拦截数据库帮助类的开关与状态更新，得到执行记录；并每秒轮询指令文件，「运行」就是通过它交给引擎的。

执行记录写入宿主 `files/debug_log/hyperautotask_trace.jsonl`，模块界面通过 root 读取。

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
