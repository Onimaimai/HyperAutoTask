package io.github.onimaimai.hyperautotask.xposed

import android.app.Application
import android.content.Context
import de.robv.android.xposed.IXposedHookLoadPackage
import de.robv.android.xposed.XC_MethodHook
import de.robv.android.xposed.XposedHelpers
import de.robv.android.xposed.callbacks.XC_LoadPackage.LoadPackageParam
import io.github.onimaimai.hyperautotask.hook.autotask.ExecutionTraceHook
import io.github.onimaimai.hyperautotask.hook.autotask.TaskStateHook
import io.github.onimaimai.hyperautotask.util.HostInfo
import io.github.onimaimai.hyperautotask.util.ModuleStatus
import io.github.onimaimai.hyperautotask.util.XposedLog

/**
 * 模块入口。只对安全服务的自动任务进程生效，其它进程直接返回。
 *
 * 注意：handleLoadPackage 触发时宿主的 Application 尚未 attach，
 * AndroidAppHelper.currentApplication() 为 null，直接读版本号会得到 0。
 * 因此这里只做进程过滤，真正初始化推迟到 Application.attach 之后。
 */
class HyperAutoTaskModule : IXposedHookLoadPackage {

    override fun handleLoadPackage(lpparam: LoadPackageParam) {
        if (lpparam.packageName != HostInfo.SECURITY_CENTER) return

        // 自动任务引擎跑在 :remote 进程，UI 进程不做任何 hook
        if (currentProcessName() != HostInfo.PROCESS_REMOTE) return

        XposedHelpers.findAndHookMethod(
            Application::class.java, "attach", Context::class.java,
            object : XC_MethodHook() {
                override fun afterHookedMethod(param: MethodHookParam) {
                    val ctx = param.args[0] as Context
                    runCatching { init(ctx, param.appInfo?.sourceDir) }.onFailure {
                        XposedLog.e("init failed", it)
                    }
                }
            },
        )
    }

    private fun init(ctx: Context) {
        val loader = ctx.classLoader
        val versionCode = hostVersionCode(ctx)
        XposedLog.i("loaded into ${ctx.packageName} process=${currentProcessName()} hostVersionCode=$versionCode")
        ModuleStatus.markActive(ctx, versionCode)

        if (versionCode < HostInfo.MIN_HOST_VERSION_CODE) {
            XposedLog.w("host versionCode=$versionCode below tested range, hooks skipped")
            return
        }

        val hooks: List<Pair<String, () -> Unit>> = listOf(
            "ExecutionTrace" to { ExecutionTraceHook.install(loader) },
            "TaskState" to { TaskStateHook.install(loader) },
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

    private fun hostVersionCode(ctx: Context): Long = runCatching {
        ctx.packageManager.getPackageInfo(ctx.packageName, 0).longVersionCode
    }.getOrDefault(0L)

    private fun currentProcessName(): String = runCatching {
        val thread = Class.forName("android.app.ActivityThread")
        val current = thread.getMethod("currentActivityThread").invoke(null)
        thread.getMethod("getProcessName").invoke(current) as? String
    }.getOrNull() ?: ""
}
