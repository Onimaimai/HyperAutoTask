package io.github.onimaimai.hyperautotask.ui

import android.content.Context
import io.github.onimaimai.hyperautotask.hook.autotask.TraceStore
import io.github.onimaimai.hyperautotask.util.HostInfo
import io.github.onimaimai.hyperautotask.util.HostPaths
import io.github.onimaimai.hyperautotask.util.ModuleStatus
import io.github.onimaimai.hyperautotask.util.RootShell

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

object DashboardLoader {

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
}
