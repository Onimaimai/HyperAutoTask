# 技术笔记

本文件记录 HyperAutoTask 对安全服务「自动任务」的静态分析结论与 hook 依据。
所有类名、方法签名均来自反编译与真机数据验证，**适配新版本时请先重新核对本文件**。

## 适配基线

| 项 | 值 |
|---|---|
| 宿主包名 | `com.miui.securitycenter` |
| 验证版本 | `13.6.5-261003.0.1`（versionCode `40001365`） |
| 自动任务引擎进程 | `com.miui.securitycenter.remote` |
| dex 位置 | 引擎与数据库在 `classes2.dex`；日志器在 `classes3.dex` |

## 代码结构

自动任务在安全服务内有两套实现，UI 入口按系统版本分流：

| 包 | 说明 |
|---|---|
| `com.miui.powercenter.autotask` | 旧版实现（Android 9 及以下），数据库 `power_auto_task.db` |
| `com.miui.autotask.*` | 新版 UI 与任务项（Android 10+） |
| `h6.m` | 新版执行引擎，日志 TAG `NewAutoTaskManager` |
| `h6.c` | 新版数据库帮助类，TAG `NewAutoTaskDBHelper` |

模块只针对新版实现。

## 数据模型

数据库 `auto_task.db`（version 6）：

```sql
CREATE TABLE auto_task_table(
  id INTEGER PRIMARY KEY AUTOINCREMENT,
  task_uuid TEXT NOT NULL,
  task_enable INTEGER NOT NULL,
  task_title TEXT NOT NULL,
  task_reminder INTEGER NOT NULL,
  task_rule_name TEXT,
  task_need_reset INTEGER,
  task_state INTEGER);

CREATE TABLE task_condition_and_result_table(
  id INTEGER PRIMARY KEY AUTOINCREMENT,
  task_uuid TEXT NOT NULL,
  condition_result_type TEXT NOT NULL,   -- taskCondition / taskAction / taskExitCondition
  condition_result_key TEXT NOT NULL,    -- key_*_condition_item / key_*_result_item
  instance_id TEXT DEFAULT 0,
  condition_result_json TEXT NOT NULL DEFAULT 0);
```

`task_state`：`0` 未开始，`2` 执行中，`3` 已退出。

任务项以 Gson 序列化，`@SerializedName` 使用短名（`a`=uuid，`b`=code，`c`=…），基类 `com.miui.autotask.taskitem.TaskItem`。

### 条件项（部分）

`key_custom_time_condition_item`、`key_wlan_connect_specified_condition_item`、`key_wlan_disconnect_specified_condition_item`、`key_bluetooth_connect_device_condition_item`、`key_charge_condition_item`、`key_battery_condition_item`、`key_start_activity_condition_item`、`key_leave_activity_condition_item`、`key_app_use_condition_item`、`key_lock_screen_condition_item`、`key_headset_condition_item`、`key_nfc_condition_item`、`key_incall_condition_item`、`key_location_condition_item`、`key_to_somewhere_condition_item` 等。

### 动作项（部分）

`key_start_activity_result_item`、`key_switch_result_item`（关机等）、`key_screen_brightness_result_item`、`key_airplan_result_item`、`key_bluetooth_result_item`、`key_wlan_result_item`、`key_hotspot_result_item`、`key_mute_result_item`、`key_disturb_result_item`、`key_flashlight_result_item`、`key_nfc_result_item`、`key_lock_screen_result_item`、`key_adjust_volume_result_item`、`key_dark_result_item`、`key_eye_care_result_item`、`key_auto_brightness_result_item`、`key_rotate_off_result_item`、`key_typeface_result_item` 等。

## 执行引擎要点

- `h6.m#i1(r)`：遍历任务所有条件项调用 `TaskItem.m()`，全部满足才允许执行。
- `h6.m#Q0(ConcurrentHashMap)`：条件评估主循环，对每个条件项计算 `m()` 并写 `[CHECK]` 日志。
- `h6.m#n0(r)`：动作执行入口，遍历 `r.a()` 调用 `TaskItem.n()` 并写 `[EXECUTED]` 日志。
- `h6.m#f0(r, int)`：任务结束入口。
- `h6.m#b0`（静态 HashSet）：前台应用包名忽略名单（`com.android.bluetooth`、`android`、`com.miui.voiceassist`、`com.lbe.security.miui`），这些包不计入"应用使用"条件。

## 日志器

`hj.a`（TAG `PersistentLogger`）是安全服务的持久化日志器：

- 目录：`<宿主 filesDir>/debug_log/`
- 单文件超过 2 MiB 轮转为 `.1`/`.2`
- 每天清理一次 7 天前的文件
- 自动任务使用两个实例：`task_flow.log`（37 处）、`task_data.log`（3 处）

`task_flow.log` 的典型行：

```
[CHECK] uuid=… class=WlanDisconnectSpecifiedConditionItem met=true | 与元断开连接 | 打开锁车
[EXECUTED] StartActivityResultItem pkg=com.byd.lite.lock delay=500
```

## Hook 点

| Hook | 目标 | 用途 |
|---|---|---|
| `ExecutionTraceHook` | `hj.a#a(String)`，仅当实例字段 `a == "task_flow.log"` | 镜像执行流水 |
| `TaskStateHook` | `h6.c#R0(r)` / `h6.c#X0(r)` | 任务开关、状态变更 |

## 环境事实（真机实测）

- 宿主进程 SELinux 域为 `u:r:system_app:s0`，**无法写入** `/data/local/tmp` 与模块私有目录；可写宿主自己的 `files/`。
- 宿主 CE 数据目录在解锁后可能位于 `/data_mirror/data_ce/null/0/com.miui.securitycenter`，而非 `/data/user/0/…`，解析时需回退。
- 自动任务模块内未发现 Xposed / Frida 检测代码（仅 grep 级别确认，未逆向 native 库）。

## 已排除的假设

- **任务数量上限**：在 13.6.5 的 UI 与引擎中均未发现数量上限检查（`MineTaskFragment`、`NewTaskActivity`、`h6.m` 已核对）。
- `NewTaskActivity` 的对话框 `J0()` 是「舍弃修改」确认，不是数量限制。
