package io.github.onimaimai.hyperautotask.util

import io.github.onimaimai.hyperautotask.hook.autotask.TraceStore
import org.json.JSONObject

/**
 * 通过 su 执行命令。模块 App 自身没有权限读宿主（system uid）的文件，需要 root。
 */
object RootShell {
    fun available(): Boolean = run("id")

    fun run(cmd: String): Boolean = runCatching {
        val p = ProcessBuilder("su", "-c", cmd).redirectErrorStream(true).start()
        p.inputStream.bufferedReader().readText()
        p.waitFor() == 0
    }.getOrDefault(false)

    fun runAndRead(cmd: String): String = runCatching {
        val p = ProcessBuilder("su", "-c", cmd).redirectErrorStream(true).start()
        val out = p.inputStream.bufferedReader().readText()
        p.waitFor()
        out
    }.getOrDefault("")

    /** 用 root 读取追踪日志，解析为事件列表（最新在前）。 */
    fun readTrace(limit: Int = 300): List<TraceStore.Event> {
        val text = runAndRead("cat '${TraceStore.hostTraceFile().absolutePath}' 2>/dev/null")
        if (text.isBlank()) return emptyList()
        return text.lineSequence().toList().asReversed().mapNotNull { line ->
            runCatching {
                val o = JSONObject(line)
                TraceStore.Event(o.optString("type"), o.optString("detail"), o.optLong("t"))
            }.getOrNull()
        }.take(limit)
    }
}
