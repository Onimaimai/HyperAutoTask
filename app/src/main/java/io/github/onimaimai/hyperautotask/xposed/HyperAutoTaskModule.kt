package io.github.onimaimai.hyperautotask.xposed

import de.robv.android.xposed.IXposedHookLoadPackage
import de.robv.android.xposed.callbacks.XC_LoadPackage.LoadPackageParam
import io.github.onimaimai.hyperautotask.hook.autotask.ExecutionTraceHook
import io.github.onimaimai.hyperautotask.hook.autotask.TaskStateHook
import io.github.onimaimai.hyperautotask.util.HostInfo
import io.github.onimaimai.hyperautotask.util.ModuleStatus
import io.github.onimaimai.hyperautotask.util.XposedLog

/**
 * 模块入口。只对安全服务的自动任务进程生效，其它进程直接返回。
 */
class HyperAutoTaskModule : IXposedHookLoadPackage {
    override fun handleLoadPackage(lpparam: LoadPackageParam) {
        if (lpparam.packageName != HostInfo.SECURITY_CENTER) return

        val process = currentProcessName()
        // 自动任务引擎跑在 :remote 进程，UI 进程不做任何 hook
        if (process != HostInfo.PROCESS_REMOTE) return

        val versionCode = hostVersionCode(lpparam)
        XposedLog.i("loaded into ${lpparam.packageName} process=$process hostVersionCode=$versionCode")
        ModuleStatus.markActive(versionCode)

        if (versionCode < HostInfo.MIN_HOST_VERSION_CODE) {
            XposedLog.w("host versionCode=$versionCode below tested range, hooks skipped")
            return
        }

        val hooks: List<Pair<String, () -> Unit>> = listOf(
            "ExecutionTrace" to { ExecutionTraceHook.install() },
            "TaskState" to { TaskStateHook.install() },
        )
        for ((name, installer) in hooks) {
            try {
                installer()
            } catch (t: Throwable) {
                // 单个 hook 失败不能影响宿主和其它 hook
                XposedLog.e("hook failed: $name", t)
            }
        }
    }

    private fun hostVersionCode(lpparam: LoadPackageParam): Long = runCatching {
        val info = lpparam.appInfo ?: return@runCatching 0L
        val pm = info.javaClass.getMethod("getPackageManager").invoke(info) as android.content.pm.PackageManager
        pm.getPackageInfo(lpparam.packageName, 0).longVersionCode
    }.getOrDefault(0L)

    private fun currentProcessName(): String = runCatching {
        val thread = Class.forName("android.app.ActivityThread")
        val current = thread.getMethod("currentActivityThread").invoke(null)
        thread.getMethod("getProcessName").invoke(current) as? String
    }.getOrNull() ?: ""
}
