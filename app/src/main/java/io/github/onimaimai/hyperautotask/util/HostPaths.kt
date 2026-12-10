package io.github.onimaimai.hyperautotask.util

import java.io.File

/**
 * 解析宿主数据目录。系统应用在解锁前的 CE 存储可能挂在 /data_mirror/data_ce 下，
 * 不同 ROM/版本路径不一致，所以优先用系统提供的 dataDir，再回退到几个已知位置。
 */
object HostPaths {
    fun hostDebugLogDir(): File = File(hostDataDir(), "files/debug_log")

    fun hostDataDir(): File {
        val candidates = listOf(
            "/data/user/0/com.miui.securitycenter",
            "/data/data/com.miui.securitycenter",
            "/data_mirror/data_ce/null/0/com.miui.securitycenter",
        )
        return candidates.firstOrNull { File(it).isDirectory }?.let { File(it) }
            ?: File("/data/user/0/com.miui.securitycenter")
    }
}
