package io.github.onimaimai.hyperautotask.hook.autotask

import de.robv.android.xposed.XC_MethodHook
import de.robv.android.xposed.XposedHelpers
import io.github.onimaimai.hyperautotask.util.XposedLog

/**
 * 任务执行追踪：镜像宿主自己写的任务流水日志，供模块界面展示。
 *
 * 宿主的 PersistentLogger（hj.a）会把自动任务的关键事件写入 files/debug_log/task_flow.log，
 * 格式如：
 *   [CHECK] uuid=… class=WlanDisconnectSpecifiedConditionItem met=true | 与元断开连接 | 打开锁车
 *   [EXECUTED] StartActivityResultItem pkg=com.byd.lite.lock delay=500
 * 这份日志信息完整，但只能 root 后 adb 读取。本 hook 在它落盘的同时把每行镜像到模块日志。
 *
 * hook 点（安全服务 13.6.5 静态确认）：hj.a#a(String) 为持久化写入入口，实例字段 a 为 logger 名。
 */
object ExecutionTraceHook {
    private const val LOGGER_CLASS = "hj.a"
    private const val FLOW_LOG_NAME = "task_flow.log"

    fun install(classLoader: ClassLoader) {
        val logger = XposedHelpers.findClass(LOGGER_CLASS, null)

        XposedHelpers.findAndHookMethod(
            logger, "a", String::class.java,
            object : XC_MethodHook() {
                override fun beforeHookedMethod(param: MethodHookParam) {
                    val line = param.args[0] as? String ?: return
                    val name = runCatching { XposedHelpers.getObjectField(param.thisObject, "a") as? String }.getOrNull()
                    if (name != FLOW_LOG_NAME) return

                    val type = when {
                        line.startsWith("[EXECUTED]") -> "execute"
                        line.startsWith("[CHECK]") -> "check"
                        else -> "flow"
                    }
                    TraceStore.record(TraceStore.Event(type, line))
                }
            },
        )
        XposedLog.i("ExecutionTrace hook installed")
    }
}
