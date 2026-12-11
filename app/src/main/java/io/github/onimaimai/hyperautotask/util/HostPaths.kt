package io.github.onimaimai.hyperautotask.util

import java.io.File

/**
 * 解析宿主数据目录。系统应用的 CE 存储在部分 ROM 上只挂在 /data_mirror/data_ce 下，
 * 而模块 App 自身的文件视角看不到该路径（isDirectory 为 false），直接用 File 判断会误回退。
 * 因此 App 侧统一通过 root shell 探测真实路径，探测结果按进程缓存。
 */
object HostPaths {
    private const val MIRROR_DIR = "/data_mirror/data_ce/null/0/com.miui.securitycenter"
    private const val FALLBACK_DIR = "/data/user/0/com.miui.securitycenter"

    @Volatile
    private var cachedDir: String? = null

    fun hostDebugLogDir(): File = File(hostDataDir(), "files/debug_log")

    fun hostDataDir(): File {
        cachedDir?.let { return File(it) }
        // 在 root shell 里逐个试探，谁存在用谁
        val detected = RootShell.runAndRead(
            "for d in '$MIRROR_DIR' '$FALLBACK_DIR'; do " +
                "if [ -d \"\$d\" ]; then echo \"\$d\"; break; fi; done",
        ).trim().lines().firstOrNull { it.isNotBlank() }
        return File(detected ?: FALLBACK_DIR).also { cachedDir = it.absolutePath }
    }
}
