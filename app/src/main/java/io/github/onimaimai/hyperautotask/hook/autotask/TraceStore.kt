package io.github.onimaimai.hyperautotask.hook.autotask

import io.github.onimaimai.hyperautotask.util.HostPaths
import org.json.JSONObject
import java.io.File

/**
 * 追踪事件存储：在宿主进程里把事件追加写到宿主自己的 files 目录，模块 App 读取展示。
 *
 * 为什么写宿主目录：宿主以 system_app 域运行，实测无法写 /data/local/tmp（DAC 拒绝），
 * 也无法写模块私有目录；而宿主自己的 files/debug_log 目录是它本来就在写的位置
 * （宿主自带的 PersistentLogger 把 task_flow.log 写在这里，已实测存在）。
 * 模块 App 在 root 环境下读取该文件。
 */
object TraceStore {
    private const val FILE_NAME = "hyperautotask_trace.jsonl"
    private const val MAX_LINES = 2000

    data class Event(val type: String, val detail: String, val time: Long = System.currentTimeMillis())

    private val dir: File? by lazy {
        runCatching {
            // 宿主的 Application 单例（com.miui.securitycenter.Application.B()），已在 13.6.5 静态确认
            val app = de.robv.android.xposed.XposedHelpers.callStaticMethod(
                de.robv.android.xposed.XposedHelpers.findClass("com.miui.securitycenter.Application", null),
                "B",
            ) as android.content.Context
            File(app.filesDir, "debug_log").apply { mkdirs() }
        }.getOrNull()
    }

    fun record(event: Event) {
        val d = dir ?: return
        runCatching {
            val file = File(d, FILE_NAME)
            synchronized(this) {
                file.appendText(
                    JSONObject().apply {
                        put("t", event.time)
                        put("type", event.type)
                        put("detail", event.detail)
                    }.toString() + "\n",
                )
                trimIfNeeded(file)
            }
        }.onFailure { io.github.onimaimai.hyperautotask.util.XposedLog.w("trace write failed: ${it.message}") }
    }

    private fun trimIfNeeded(file: File) {
        val lines = file.readLines()
        if (lines.size <= MAX_LINES) return
        file.writeText(lines.takeLast(MAX_LINES / 2).joinToString("\n", postfix = "\n"))
    }

    companion object {
        fun hostTraceFile(): File = File(HostPaths.hostDebugLogDir(), FILE_NAME)

        /** 供模块 App 调用：读取最近事件（最新在前）。需 root。 */
        fun loadRecent(limit: Int = 200): List<Event> {
            val file = hostTraceFile()
            if (!file.exists()) return emptyList()
            return runCatching {
                file.readLines().asReversed().mapNotNull { line ->
                    runCatching {
                        val o = JSONObject(line)
                        Event(o.optString("type"), o.optString("detail"), o.optLong("t"))
                    }.getOrNull()
                }.take(limit)
            }.getOrDefault(emptyList())
        }

        /** 供模块 App 调用：清空。需 root。 */
        fun clear() {
            runCatching { hostTraceFile().delete() }
        }
    }
}
