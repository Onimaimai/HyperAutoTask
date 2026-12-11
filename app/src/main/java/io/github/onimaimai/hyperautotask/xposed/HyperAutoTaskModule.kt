package io.github.onimaimai.hyperautotask.xposed

import android.app.Application
import android.content.Context
import de.robv.android.xposed.IXposedHookLoadPackage
import de.robv.android.xposed.IXposedHookZygoteInit
import de.robv.android.xposed.XC_MethodHook
import de.robv.android.xposed.XposedBridge
import de.robv.android.xposed.XposedHelpers
import de.robv.android.xposed.callbacks.XC_LoadPackage.LoadPackageParam
import io.github.onimaimai.hyperautotask.hook.autotask.CommandChannel
import io.github.onimaimai.hyperautotask.hook.autotask.EditorHook
import io.github.onimaimai.hyperautotask.hook.autotask.ExecutionTraceHook
import io.github.onimaimai.hyperautotask.hook.autotask.HostItemHook
import io.github.onimaimai.hyperautotask.hook.autotask.TriggerBridge
import io.github.onimaimai.hyperautotask.hook.autotask.TaskStateHook
import io.github.onimaimai.hyperautotask.hook.autotask.UiEnhanceHook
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
class HyperAutoTaskModule : IXposedHookLoadPackage, IXposedHookZygoteInit {

    /** 宿主读库时把 key 翻译成 Class 的入口（m6.h2#h），模块条件靠它还原。 */
    private const val KEY_MAPPER_CLASS = "m6.h2"

    /** 模块 APK 路径，由 LSPosed 在 zygote 阶段给出；模块条件需要读它里面的 classes.dex。 */
    @Volatile private var moduleApk: String? = null

    override fun initZygote(startupParam: IXposedHookZygoteInit.StartupParam) {
        moduleApk = startupParam.modulePath
    }

    override fun handleLoadPackage(lpparam: LoadPackageParam) {
        if (lpparam.packageName != HostInfo.SECURITY_CENTER) return

        // 自动任务引擎跑在 :remote 进程（运行/启停/日志），页面增强挂在主进程（自动任务页面所在进程）
        val process = currentProcessName()
        if (process != HostInfo.PROCESS_REMOTE && process != HostInfo.SECURITY_CENTER) return

        XposedHelpers.findAndHookMethod(
            Application::class.java, "attach", Context::class.java,
            object : XC_MethodHook() {
                override fun afterHookedMethod(param: MethodHookParam) {
                    val ctx = param.args[0] as Context
                    runCatching { init(ctx) }.onFailure {
                        XposedLog.e("init failed", it)
                    }
                }
            },
        )
    }

    private fun init(ctx: Context) {
        val versionCode = hostVersionCode(ctx)
        val process = currentProcessName()
        XposedLog.i("loaded into ${ctx.packageName} process=$process hostVersionCode=$versionCode")
        ModuleStatus.markActive(ctx, versionCode)

        if (versionCode < HostInfo.MIN_HOST_VERSION_CODE) {
            XposedLog.w("host versionCode=$versionCode below tested range, hooks skipped")
            return
        }

        // 宿主安装包里的类名是加密的，真正的方法表在运行时才还原，attach 阶段还查不到目标类。
        // 因此不在固定时机安装，而是监听类加载：目标类第一次被加载出来时立即挂钩。
        if (process == HostInfo.PROCESS_REMOTE) {
            installWhenLoaded(
                HostInfo.LOGGER_CLASS to { cls: Class<*> -> ExecutionTraceHook.install(cls) },
                HostInfo.DB_HELPER_CLASS to { cls: Class<*> -> TaskStateHook.install(cls) },
                // 引擎单例类加载后，开始轮询指令通道（运行 / 启用 / 停用）
                HostInfo.ENGINE_CLASS to { cls: Class<*> ->
                    CommandChannel.install(cls)
                    TriggerBridge.install(ctx, cls.classLoader)
                },
                // 读库反序列化入口：带模块触发条件的任务靠它找回类，必须在引擎首次读库前挂好
                KEY_MAPPER_CLASS to { cls: Class<*> ->
                    val apk = moduleApk
                    if (apk != null) HostItemHook.install(cls.classLoader, apk)
                },
            )
        } else {
            // 主进程：直接在宿主原版「我的任务」页面里增强，不另起界面
            installWhenLoaded(
                KEY_MAPPER_CLASS to { cls: Class<*> ->
                    val apk = moduleApk
                    if (apk != null) HostItemHook.install(cls.classLoader, apk)
                    // 原版编辑页的「添加条件」列表：追加模块的触发条件
                    EditorHook.installCatalog(cls)
                },
                // 编辑页里点击已有脚本条目时弹模块的输入框
                EditorHook.EDIT_DISPATCHER_CLASS to { cls: Class<*> -> EditorHook.installEditDialogs(cls) },
                EditorHook.ADD_CONDITION_PAGE to { cls: Class<*> -> EditorHook.installAddPages(cls.classLoader) },
                EditorHook.ADD_RESULT_PAGE to { cls: Class<*> -> EditorHook.installAddPages(cls.classLoader) },
                // UI 侧要在「我的任务」页新建脚本项，前提是脚本类已经被注入
                HostInfo.MINE_FRAGMENT to { cls: Class<*> -> UiEnhanceHook.install(cls) },
                HostInfo.TASK_MANAGER_ACTIVITY to { cls: Class<*> -> UiEnhanceHook.installActivity(cls) },
            )
        }
    }

    private fun installWhenLoaded(vararg targets: Pair<String, (Class<*>) -> Unit>) {
        val table = targets.toMap()
        val installed = java.util.concurrent.ConcurrentHashMap.newKeySet<String>()
        fun tryInstall(name: String?, cls: Class<*>) {
            val target = table[name] ?: return
            if (!installed.add(name)) return
            try {
                target(cls)
                XposedLog.i("hook installed for $name")
            } catch (t: Throwable) {
                installed.remove(name)
                XposedLog.e("hook failed for $name", t)
            }
        }
        val callback = object : XC_MethodHook() {
            override fun afterHookedMethod(param: MethodHookParam) {
                if (param.hasThrowable()) return
                val cls = param.result as? Class<*> ?: return
                tryInstall(cls.name, cls)
            }
        }
        XposedBridge.hookAllMethods(ClassLoader::class.java, "loadClass", callback)

        // 兜底：有些类不经 Java 层 loadClass（例如 native 侧直接定义），在 Application.onCreate
        // 之后再按名字直接解析一次。
        XposedHelpers.findAndHookMethod(
            Application::class.java, "onCreate",
            object : XC_MethodHook() {
                override fun afterHookedMethod(param: MethodHookParam) {
                    val loader = (param.thisObject as Application).classLoader
                    for (name in table.keys) {
                        runCatching { Class.forName(name, false, loader) }
                            .getOrNull()?.let { tryInstall(it.name, it) }
                    }
                }
            },
        )
        XposedLog.i("waiting for host classes: ${table.keys}")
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
