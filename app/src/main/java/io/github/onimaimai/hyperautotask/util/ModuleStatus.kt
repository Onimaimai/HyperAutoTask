package io.github.onimaimai.hyperautotask.util

/**
 * 模块激活状态。与追踪日志走同一通道：宿主进程加载模块时，把一个标志文件写进
 * 宿主自己的 files/debug_log 目录（该目录宿主本来就有写权限，已实测），
 * App 侧用 root 读取。读取日志本身也需要 root，所以两者权限要求一致。
 */
object ModuleStatus {
    private const val FLAG = "hyperautotask_active"

    /** 由宿主进程侧调用。 */
    fun markActive(hostVersionCode: Long) {
        runCatching {
            val ctx = de.robv.android.xposed.XposedHelpers.callStaticMethod(
                de.robv.android.xposed.XposedHelpers.findClass("com.miui.securitycenter.Application", null),
                "B",
            ) as android.content.Context
            val dir = java.io.File(ctx.filesDir, "debug_log").apply { mkdirs() }
            java.io.File(dir, FLAG).writeText("host=$hostVersionCode\nat=${System.currentTimeMillis()}\n")
        }
    }

    /** App 侧：是否已激活（需 root）。 */
    fun isActive(): Boolean = RootShell.available() && RootShell.run("test -f '${HostPaths.hostDebugLogDir()}/$FLAG'")

    /** App 侧：读取激活信息。 */
    fun describe(): String {
        val out = RootShell.runAndRead("cat '${HostPaths.hostDebugLogDir()}/$FLAG' 2>/dev/null").trim()
        return if (out.isEmpty()) "" else out.lines().joinToString("  ")
    }
}
