package io.github.onimaimai.hyperautotask.hook.autotask

import de.robv.android.xposed.XC_MethodHook
import de.robv.android.xposed.XposedHelpers
import io.github.onimaimai.hyperautotask.util.HostInfo
import io.github.onimaimai.hyperautotask.util.XposedLog

/**
 * 任务状态追踪：记录任务被启用/禁用、进入执行态/结束态的时间点。
 *
 * hook 点（静态确认）：
 *   - h6.c#R0(r)  更新 task_enable 列（开关任务）
 *   - h6.c#X0(r)  更新 task_state 列（执行态变化：0 未开始 / 2 执行中 / 3 已退出）
 */
object TaskStateHook {
    fun install(classLoader: ClassLoader) {
        val dbHelper = XposedHelpers.findClass(HostInfo.DB_HELPER_CLASS, null)
        val taskBean = XposedHelpers.findClass(HostInfo.TASK_BEAN_CLASS, null)

        fun titleOf(task: Any?): String =
            runCatching { XposedHelpers.callMethod(task, "m") as? String }.getOrNull() ?: "?"

        fun stateOf(task: Any?): Int =
            runCatching { XposedHelpers.callMethod(task, "l") as? Int }.getOrNull() ?: -1

        XposedHelpers.findAndHookMethod(
            dbHelper, "R0", taskBean,
            object : XC_MethodHook() {
                override fun beforeHookedMethod(param: MethodHookParam) {
                    val task = param.args[0] ?: return
                    val enabled = runCatching { XposedHelpers.callMethod(task, "c") as? Int }.getOrNull()
                    TraceStore.record(TraceStore.Event("state", "「${titleOf(task)}」启用状态 → ${if (enabled == 1) "开启" else "关闭"}"))
                }
            },
        )

        XposedHelpers.findAndHookMethod(
            dbHelper, "X0", taskBean,
            object : XC_MethodHook() {
                override fun beforeHookedMethod(param: MethodHookParam) {
                    val task = param.args[0] ?: return
                    val state = stateOf(task)
                    val label = when (state) {
                        0 -> "未开始"
                        2 -> "执行中"
                        3 -> "已退出"
                        else -> "未知($state)"
                    }
                    TraceStore.record(TraceStore.Event("state", "「${titleOf(task)}」状态 → $label"))
                }
            },
        )
        XposedLog.i("TaskState hooks installed")
    }
}
