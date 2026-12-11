package io.github.onimaimai.hyperautotask.hook.autotask

import android.app.AndroidAppHelper
import io.github.onimaimai.hyperautotask.util.HostPaths
import io.github.onimaimai.hyperautotask.util.XposedLog
import org.json.JSONObject
import java.io.File

/**
 * 追踪事件存储：在宿主进程里把事件追加写到宿主自己的 files 目录，模块 App 读取展示。
 *
 * 为什么写宿主目录：宿主以 system_app 域运行，实测无法写 /data/local/tmp（DAC 拒绝），
 * 也无法写模块私有目录；而宿主自己的 files/debug_log 目录是它本来就在写的位置
 * （宿主自带的 PersistentLogger 把 task_flow.log 写在这里，已实测存在）。
 * 模块 App 在 root 环境下通过 [RootShell] 读取该文件。
 */
object TraceStore {
    private const val FILE_NAME = "hyperautotask_trace.jsonl"
    private const val MAX_LINES = 2000

    data class Event(val type: String, val detail: String, val time: Long = System.currentTimeMillis())

    /** 追踪文件的位置（宿主侧写入、App 侧读取共用）。 */
    fun hostTraceFile(): File = File(HostPaths.hostDebugLogDir(), FILE_NAME)

    /** 宿主 files/debug_log 目录；Application 可用时才拿得到，所以每次调用时现取而不是启动时缓存。 */
    private fun hostDir(): File? = runCatching {
        val app = AndroidAppHelper.currentApplication() ?: return null
        File(app.filesDir, "debug_log").apply { mkdirs() }
    }.getOrNull()

    /** 宿主进程侧调用：追加一条事件。 */
    fun record(event: Event) {
        val d = hostDir() ?: return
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
        }.onFailure { XposedLog.w("trace write failed: ${it.message}") }
    }

    private fun trimIfNeeded(file: File) {
        val lines = file.readLines()
        if (lines.size <= MAX_LINES) return
        file.writeText(lines.takeLast(MAX_LINES / 2).joinToString("\n", postfix = "\n"))
    }
}
