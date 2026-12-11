package io.github.onimaimai.hyperautotask.hook.autotask

import android.app.Activity
import android.content.DialogInterface
import de.robv.android.xposed.XC_MethodHook
import de.robv.android.xposed.XposedBridge
import de.robv.android.xposed.XposedHelpers
import io.github.onimaimai.hyperautotask.util.XposedLog

/**
 * 把模块新增的触发条件接进宿主原版的任务编辑页，形态与原生条件完全一致：
 * 列表里一行「标题 + 图标」，点进去按条件类型弹配置（或直接添加）。
 *
 * 宿主流程（安全服务 13.6.5，静态确认）：
 *   AddConditionFragment.Q0() 遍历 h2.j() 的「分类 key → item key 列表」渲染分组，
 *   每个条目用 h2.B(key) 建实例取 h() 标题、c()/i() 图标；
 *   点击走 n1(item)（按 key 的 switch，未知 key 什么都不做）；
 *   配置完成由 AddBaseFragment.t0(item) 回传 result。
 *   任务里已有条目再点走 f2.F0(ctx, item, callback, pos)，回调 c#a(int) 刷新那一行。
 */
object EditorHook {
    private const val EVENT_CATEGORY = "key_event_condition_category"

    const val EDIT_DISPATCHER_CLASS = "m6.f2"
    const val ADD_CONDITION_PAGE = "com.miui.autotask.fragment.AddConditionFragment"
    const val ADD_RESULT_PAGE = "com.miui.autotask.fragment.AddResultFragment"

    private val PERCENTS = intArrayOf(10, 20, 30, 40, 50, 60, 70, 80, 90, 100)

    /** h2 的分类 map、实例工厂与图标保命钩子。 */
    fun installCatalog(h2: Class<*>) {
        hookCategoryMap(h2)

        XposedBridge.hookAllMethods(
            h2, "B",
            object : XC_MethodHook() {
                override fun beforeHookedMethod(param: MethodHookParam) {
                    val key = param.args.getOrNull(0) as? String ?: return
                    HostItemHook.newCondition(key)?.let { param.result = it }
                }
            },
        )

        installIconGuard(h2.classLoader)
        XposedLog.i("editor hooks installed (categories/B/icon guard)")
    }

    private fun hookCategoryMap(h2: Class<*>) {
        XposedBridge.hookAllMethods(
            h2, "j",
            object : XC_MethodHook() {
                @Suppress("UNCHECKED_CAST")
                override fun afterHookedMethod(param: MethodHookParam) {
                    // 条件类没加载成功就绝不把 key 塞进列表：宿主 h2.B 造不出实例会空指针，整页崩。
                    if (!HostItemHook.isReady()) return
                    val map = param.result as? Map<String, MutableList<String>> ?: return
                    val list = map[EVENT_CATEGORY] ?: return
                    var added = 0
                    runCatching {
                        for (key in HostItemHook.ALL_KEYS) if (!list.contains(key)) { list.add(key); added++ }
                    }.onFailure { XposedLog.w("append trigger conditions failed: ${it.javaClass.simpleName}") }
                    if (added > 0) XposedLog.i("trigger conditions appended: $added / total ${list.size}")
                }
            },
        )
    }

    /**
     * 保命钩子：宿主用 androidx Preference#setIcon(int)，实现里直接 getDrawable(id)，
     * 传 0 会抛 Resources$NotFoundException 把「添加条件」整页打崩。任何来源的 0 都拦掉。
     */
    private fun installIconGuard(loader: ClassLoader) {
        val cls = runCatching { Class.forName("androidx.preference.Preference", false, loader) }.getOrNull()
            ?: return XposedLog.w("androidx.preference.Preference not found, icon guard skipped")
        var patched = 0
        for (m in cls.declaredMethods) {
            if (m.name != "setIcon" || m.parameterTypes.size != 1) continue
            if (m.parameterTypes[0] != Int::class.javaPrimitiveType) continue
            XposedBridge.hookMethod(
                m,
                object : XC_MethodHook() {
                    override fun beforeHookedMethod(param: MethodHookParam) {
                        if ((param.args.getOrNull(0) as? Int) == 0) param.result = null
                    }
                },
            )
            patched++
        }
        XposedLog.i("icon guard installed on $patched setIcon(int)")
    }

    /** 已经挂过 hook 的「类#方法」，防止两个添加页各自触发一次时重复叠加钩子。 */
    private val hookedPages = java.util.concurrent.ConcurrentHashMap.newKeySet<String>()

    /** 添加页点击：条件页 n1(item)。结果页不需要（模块没有自定义动作）。 */
    fun installAddPages(loader: ClassLoader) {
        hookAddPage(loader, ADD_CONDITION_PAGE, "n1")
    }

    private fun hookAddPage(loader: ClassLoader, className: String, method: String) {
        if (!hookedPages.add("$className#$method")) return
        val cls = runCatching { Class.forName(className, false, loader) }
            .onFailure { hookedPages.remove("$className#$method") }
            .getOrNull() ?: return
        XposedBridge.hookAllMethods(
            cls, method,
            object : XC_MethodHook() {
                override fun beforeHookedMethod(param: MethodHookParam) {
                    val item = param.args.getOrNull(0) ?: return
                    val key = keyOf(item) ?: return
                    if (key !in HostItemHook.ALL_KEYS) return
                    param.result = null
                    runCatching { configure(param.thisObject, item, key) { finishNew(param.thisObject, item) } }
                        .onFailure { XposedLog.e("add condition prompt failed", it) }
                }
            },
        )
        XposedLog.i("add page hook installed: $className#$method")
    }

    private fun finishNew(fragment: Any, item: Any) {
        runCatching { XposedHelpers.callMethod(fragment, "t0", item) }
            .onFailure { XposedLog.e("finish add condition failed", it) }
    }

    /** 修改已有条件：F0(ctx, item, callback, pos)，回调 c#a(int) 让宿主刷新该行。 */
    fun installEditDialogs(f2: Class<*>) {
        XposedBridge.hookAllMethods(
            f2, "F0",
            object : XC_MethodHook() {
                override fun beforeHookedMethod(param: MethodHookParam) {
                    val item = param.args.getOrNull(1) ?: return
                    val key = keyOf(item) ?: return
                    if (key !in HostItemHook.ALL_KEYS) return
                    param.result = null
                    val position = param.args.getOrNull(3) as? Int ?: return
                    runCatching {
                        val context = param.args[0]
                        val activity = context as? Activity
                            ?: runCatching { XposedHelpers.callMethod(context, "getActivity") as? Activity }.getOrNull()
                            ?: return
                        configure(activity, item, key) {
                            runCatching { XposedHelpers.callMethod(param.args[2], "a", position) }
                        }
                    }.onFailure { XposedLog.e("edit condition prompt failed", it) }
                }
            },
        )
        XposedLog.i("editor hooks installed (f2.F0)")
    }

    /**
     * 按条件类型弹配置；无参数的条件直接返回（宿主原生「锁屏」这类也是这样一键添加）。
     * onDone 在配置完成后调用。
     */
    private fun configure(owner: Any, item: Any, key: String, onDone: () -> Unit) {
        if (key != HostItemHook.BATTERY_KEY) {
            onDone()
            return
        }
        val activity = owner as? Activity
            ?: runCatching { XposedHelpers.callMethod(owner, "getActivity") as? Activity }.getOrNull()
            ?: return
        val current = runCatching { XposedHelpers.callMethod(item, "getPercent") as? Int }.getOrNull() ?: 20
        val labels = PERCENTS.map { "$it%" }.toTypedArray()
        val checked = PERCENTS.indexOf(current).coerceAtLeast(0)
        android.app.AlertDialog.Builder(activity)
            .setTitle("电量到达")
            .setSingleChoiceItems(labels, checked, null)
            .setPositiveButton("确定") { dialog, _ ->
                val which = (dialog as android.app.AlertDialog).listView.checkedItemPosition.coerceAtLeast(0)
                runCatching { XposedHelpers.callMethod(item, "setPercent", PERCENTS[which]) }
                    .onFailure { XposedLog.e("set percent failed", it) }
                dialog.dismiss()
                onDone()
            }
            .setNegativeButton("取消", null)
            .show()
    }

    private fun keyOf(item: Any): String? =
        runCatching { XposedHelpers.callMethod(item, "e") as? String }.getOrNull()
}
