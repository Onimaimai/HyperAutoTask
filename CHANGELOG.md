# Changelog

本文件记录每个版本的变更。格式参考 [Keep a Changelog](https://keepachangelog.com/zh-CN/1.1.0/)，版本号遵循 [Semantic Versioning](https://semver.org/lang/zh-CN/)。

## [1.2.1] - 2026-12-11

### Fixed
- 「打开自动任务」提示「未找到安全服务」：安全服务无桌面入口，自动任务页又未导出；改为通过 root 直接拉起该页面，失败时退回应用详情页。
- 条件检查卡片出现空的「类型：」行。

### Changed
- 常见动作类名显示为可读名称（如「启动应用」），原始类名保留在详情行。

## [1.2.0] - 2026-12-11

### Fixed
- 模块显示「未激活」：宿主数据目录只挂在 `/data_mirror/data_ce` 下的设备读不到激活标记，改为用 root 探测真实路径。

### Changed
- 执行记录卡片改为结构化展示：任务名、条件、是否满足、动作目标，不再直接显示原始流水行。

## [1.1.0] - 2026-12-11

### Fixed
- 模块未被 LSPosed 识别：补齐 `xposedmodule` / `xposeddescription` / `xposedminversion` / `xposedscope` meta-data 与默认作用域数组，并加入 `META-INF/xposed/java_init.list`。

### Changed
- 界面使用 Miuix 重写：Monet 取色、折叠大标题、下拉刷新、模块状态卡、未激活引导、执行记录卡片与关于页。
- 编译链切换到 Kotlin 2.4.20 + Compose，compileSdk 37。

## [Unreleased]

### Planned
- 任务导出 / 导入
- 执行记录按任务筛选

## [1.0.0] - 2026-12-11

### Added
- 执行记录：在模块界面查看自动任务条件评估与动作执行流水。
- 任务状态变更记录：启用/禁用、进入执行态/退出态。
- 激活状态自检与宿主版本检查。
- GitHub Actions：推送构建、标签自动发版并附 SHA256。
