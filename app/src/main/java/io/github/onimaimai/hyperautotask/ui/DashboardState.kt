package io.github.onimaimai.hyperautotask.ui

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import io.github.onimaimai.hyperautotask.hook.autotask.TraceStore
import io.github.onimaimai.hyperautotask.util.HostInfo
import io.github.onimaimai.hyperautotask.util.HostPaths
import io.github.onimaimai.hyperautotask.util.ModuleStatus
import io.github.onimaimai.hyperautotask.util.RootShell
import org.json.JSONObject
import java.io.File

/**
 * 首页需要的一次性快照。所有涉及 root 的读取都在 [load] 里完成，调用方需放在 IO 线程。
 */
data class DashboardState(
    val loading: Boolean = true,
    val rootGranted: Boolean = false,
    val active: Boolean = false,
    val activeAt: Long = 0L,
    val hostVersion: String = "",
    val hostVersionCode: Long = 0L,
    val events: List<TraceStore.Event> = emptyList(),
    val tracePath: String = "",
) {
    val hostSupported: Boolean get() = hostVersionCode == 0L || hostVersionCode >= HostInfo.MIN_HOST_VERSION_CODE
}

/** 任务里的一个条件或动作项。[key] 是宿主的 condition_result_key，[json] 是原始载荷。 */
data class TaskItemInfo(val key: String, val label: String, val json: String)

/** 自动任务列表里的一条任务。state 取值：0 未开始 / 2 执行中 / 3 已退出。 */
data class TaskSummary(
    val id: Long,
    val uuid: String,
    val title: String,
    val enabled: Boolean,
    val state: Int,
    val needReset: Boolean,
    val conditions: List<TaskItemInfo>,
    val actions: List<TaskItemInfo>,
    val exitConditions: List<TaskItemInfo>,
) {
    val stateLabel: String get() = when (state) {
        0 -> "未开始"
        2 -> "执行中"
        3 -> "已退出"
        else -> "未知($state)"
    }
}

/** 手动指令的投递结果。 */
data class CommandResult(val written: Boolean, val consumed: Boolean) {
    val ok: Boolean get() = written && consumed
}

object DashboardLoader {

    private const val DB_NAME = "auto_task.db"
    private const val CMD_FILE = "hyperautotask_cmd.json"

    fun load(context: Context): DashboardState {
        val pm = context.packageManager
        val hostInfo = runCatching { pm.getPackageInfo(HostInfo.SECURITY_CENTER, 0) }.getOrNull()
        val hostVersion = hostInfo?.versionName.orEmpty()
        val hostVersionCode = hostInfo?.longVersionCode ?: 0L

        val rootGranted = RootShell.available()
        if (!rootGranted) {
            return DashboardState(
                loading = false,
                rootGranted = false,
                hostVersion = hostVersion,
                hostVersionCode = hostVersionCode,
                tracePath = TraceStore.hostTraceFile().absolutePath,
            )
        }

        val active = ModuleStatus.isActive()
        val activeAt = if (active) parseActiveAt(ModuleStatus.describe()) else 0L
        val events = RootShell.readTrace()
        return DashboardState(
            loading = false,
            rootGranted = true,
            active = active,
            activeAt = activeAt,
            hostVersion = hostVersion,
            hostVersionCode = hostVersionCode,
            events = events,
            tracePath = TraceStore.hostTraceFile().absolutePath,
        )
    }

    fun clearTrace(): Boolean = RootShell.run("rm -f '${TraceStore.hostTraceFile().absolutePath}'")

    /** 自动任务管理页未导出，普通 App 身份会被拒绝；模块已依赖 root，直接用 root 拉起。 */
    fun openAutoTask(): Boolean = RootShell.run(
        "am start -n ${HostInfo.SECURITY_CENTER}/${HostInfo.AUTOTASK_ACTIVITY}",
    )

    fun restartHost(): Boolean = RootShell.run("am force-stop ${HostInfo.SECURITY_CENTER}")

    private fun parseActiveAt(info: String): Long =
        info.lineSequence().firstOrNull { it.startsWith("at=") }?.removePrefix("at=")?.trim()?.toLongOrNull() ?: 0L

    /**
     * 读取自动任务列表。宿主数据库属于 system uid，模块 App 读不到，所以先用 root 把数据库
     * （以及可能存在的 -wal）复制到自己的缓存目录，再以只读方式打开副本，不触碰原库。
     * 需在 IO 线程调用；读取失败时抛出异常，由调用方决定如何提示。
     */
    fun loadTasks(context: Context): List<TaskSummary> {
        val cacheDir = context.cacheDir
        val dbCopy = File(cacheDir, "hyperautotask_ro.db")
        // 先清掉上一次的副本；残留的 -wal 会被当成新库的内容，必须一并删除。
        for (suffix in listOf("", "-wal", "-shm", "-journal")) {
            File(cacheDir, dbCopy.name + suffix).delete()
        }
        val src = File(File(HostPaths.hostDataDir(), "databases"), DB_NAME).absolutePath
        val copied = RootShell.run(
            "cat '$src' > '${dbCopy.absolutePath}' && chmod 644 '${dbCopy.absolutePath}'",
        )
        if (!copied || dbCopy.length() == 0L) {
            dbCopy.delete()
            error("复制任务数据库失败")
        }
        // WAL 里有尚未 checkpoint 的改动（例如刚切换的开关），存在时一起带走。
        RootShell.run(
            "if [ -f '$src-wal' ]; then cat '$src-wal' > '${dbCopy.absolutePath}-wal' && chmod 644 '${dbCopy.absolutePath}-wal'; fi",
        )

        val items = mutableMapOf<String, MutableMap<String, MutableList<TaskItemInfo>>>()
        val tasks = mutableListOf<TaskSummary>()
        val db = SQLiteDatabase.openDatabase(dbCopy.absolutePath, null, SQLiteDatabase.OPEN_READONLY)
        try {
            db.rawQuery(
                "SELECT task_uuid, condition_result_type, condition_result_key, condition_result_json " +
                    "FROM task_condition_and_result_table ORDER BY id",
                arrayOf<String>(),
            ).use { cursor ->
                while (cursor.moveToNext()) {
                    val uuid = cursor.getString(0) ?: continue
                    val type = cursor.getString(1) ?: continue
                    val key = cursor.getString(2).orEmpty()
                    val json = cursor.getString(3).orEmpty()
                    val bucket = items.getOrPut(uuid) { mutableMapOf() }
                    bucket.getOrPut(type) { mutableListOf() }.add(TaskItemInfo(key, itemLabel(key, json), json))
                }
            }
            db.rawQuery(
                "SELECT id, task_uuid, task_enable, task_title, task_need_reset, task_state FROM auto_task_table ORDER BY id",
                arrayOf<String>(),
            ).use { cursor ->
                while (cursor.moveToNext()) {
                    val uuid = cursor.getString(1) ?: continue
                    val bucket = items[uuid].orEmpty()
                    tasks.add(
                        TaskSummary(
                            id = cursor.getLong(0),
                            uuid = uuid,
                            title = cursor.getString(3).orEmpty().ifBlank { "未命名任务" },
                            enabled = cursor.getInt(2) == 1,
                            state = cursor.getInt(5),
                            needReset = cursor.getInt(4) == 1,
                            conditions = bucket["taskCondition"].orEmpty().toList(),
                            actions = bucket["taskAction"].orEmpty().toList(),
                            exitConditions = bucket["taskExitCondition"].orEmpty().toList(),
                        ),
                    )
                }
            }
        } finally {
            runCatching { db.close() }
            for (suffix in listOf("", "-wal", "-shm", "-journal")) {
                File(cacheDir, dbCopy.name + suffix).delete()
            }
        }
        return tasks
    }

    /**
     * 向宿主进程投递一条指令（run / enable / disable）。
     *
     * 指令文件放在宿主的 files/debug_log 下：宿主进程内的模块每秒检查一次，读到后删除并执行。
     * App 侧写入后再轮询文件是否消失，以此判断宿主是否已接收。需在 IO 线程调用。
     */
    fun sendTaskCommand(cmd: String, uuid: String): CommandResult {
        require(cmd == "run" || cmd == "enable" || cmd == "disable") { "unknown cmd" }
        require(uuid.all { it.isLetterOrDigit() || it == '-' }) { "bad uuid" }
        val dir = HostPaths.hostDebugLogDir().absolutePath
        val target = "$dir/$CMD_FILE"
        val tmp = "$dir/$CMD_FILE.${System.nanoTime()}.tmp"
        val payload = JSONObject().apply { put("cmd", cmd); put("uuid", uuid) }.toString()
        // 载荷里只有双引号，外层用单引号包裹即可安全传给 shell。
        val written = RootShell.run(
            "printf '%s' '$payload' > '$tmp' && mv -f '$tmp' '$target' && chmod 666 '$target'",
        )
        if (!written) return CommandResult(written = false, consumed = false)
        repeat(6) {
            if (RootShell.run("test ! -f '$target'")) return CommandResult(written = true, consumed = true)
            runCatching { Thread.sleep(500) }
        }
        return CommandResult(written = true, consumed = false)
    }

    /** 把宿主的 condition_result_key 转成可读名称；能从载荷里取到细节的（Wi‑Fi 名、包名）附在后面。 */
    fun itemLabel(key: String, json: String): String {
        val name = key.removePrefix("key_")
        val o = runCatching { JSONObject(json) }.getOrNull()
        fun detail(): String? = runCatching {
            when (name) {
                "wlan_connect_specified_condition_item", "wlan_disconnect_specified_condition_item" ->
                    o?.optString("c")?.takeIf { it.isNotBlank() }?.let { "「$it」" }
                "start_activity_result_item" -> o?.optJSONArray("c")?.let { arr ->
                    (0 until arr.length()).mapNotNull { arr.optString(it).takeIf(String::isNotBlank) }
                        .distinct().joinToString("、").ifBlank { null }
                }
                else -> null
            }
        }.getOrNull()
        // key 是类名的 snake_case 形式，兜底时还原成类名，便于对照宿主代码
        val fallback: String = name.split('_').joinToString("") { part -> part.replaceFirstChar { it.titlecase() } }
        val base: String = LABELS[name] ?: fallback
        val extra: String? = detail()
        return if (extra.isNullOrBlank()) base else "$base $extra"
    }

    private val LABELS: Map<String, String> = mapOf(
        // 条件
        "wlan_condition_item" to "WLAN",
        "wlan_connect_specified_condition_item" to "连接指定 Wi‑Fi",
        "wlan_disconnect_specified_condition_item" to "与指定 Wi‑Fi 断开连接",
        "custom_time_condition_item" to "时间",
        "start_activity_condition_item" to "打开应用",
        "leave_activity_condition_item" to "退出应用",
        "battery_condition_item" to "电量",
        "charge_condition_item" to "充电",
        "lock_screen_condition_item" to "锁屏",
        "nfc_condition_item" to "NFC",
        "bluetooth_condition_item" to "蓝牙",
        "bluetooth_connect_device_condition_item" to "连接指定蓝牙设备",
        "bluetooth_disconnect_device_condition_item" to "断开指定蓝牙设备",
        "headset_condition_item" to "连接耳机",
        "location_condition_item" to "定位",
        "to_somewhere_condition_item" to "到达某地",
        "leave_condition_item" to "离开某地",
        "app_use_condition_item" to "应用使用时长",
        "incall_condition_item" to "通话中",
        "mute_condition_item" to "静音",
        "hotspot_condition_item" to "热点",
        "meeting_condition_item" to "会议",
        "condition_list" to "条件组合",
        // 动作
        "start_activity_result_item" to "启动应用",
        "flashlight_result_item" to "手电筒",
        "wlan_result_item" to "WLAN",
        "bluetooth_result_item" to "蓝牙",
        "airplan_result_item" to "飞行模式",
        "nfc_result_item" to "NFC",
        "hotspot_result_item" to "热点",
        "location_result_item" to "定位",
        "lock_screen_result_item" to "锁屏",
        "screen_brightness_result_item" to "屏幕亮度",
        "screen_display_result_item" to "屏幕显示",
        "auto_brightness_result_item" to "自动亮度",
        "rotate_off_result_item" to "自动旋转",
        "dark_result_item" to "深色模式",
        "typeface_result_item" to "字体",
        "eye_care_result_item" to "护眼模式",
        "adjust_volume_result_item" to "音量",
        "dial_tone_result_item" to "拨号音",
        "mute_result_item" to "静音",
        "disturb_result_item" to "勿扰",
        "save_battery_result_item" to "省电模式",
        "network_result_item" to "移动数据",
        "touch_result_item" to "触摸",
        "twinkle_result_item" to "呼吸灯",
        "switch_result_item" to "开关",
        "drive_result_item" to "驾驶模式",
        "result_list" to "动作组合",
    )
}
