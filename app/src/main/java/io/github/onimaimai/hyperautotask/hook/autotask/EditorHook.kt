package io.github.onimaimai.hyperautotask.hook.autotask

import android.app.Activity
import android.content.Context
import android.content.Intent
import de.robv.android.xposed.XC_MethodHook
import de.robv.android.xposed.XposedBridge
import de.robv.android.xposed.XposedHelpers
import io.github.onimaimai.hyperautotask.util.XposedLog

/**
 * 把模块的脚本动作 / 变量条件接进宿主原版的任务编辑页。
 *
 * 宿主流程（安全服务 13.6.5，静态确认）：
 *   编辑页 NewTaskFragment 点「添加条件 / 添加结果」
 *     → AddConditionFragment.Q0() / AddResultFragment.s1() 按 h2.j() / h2.A(ctx) 返回的
 *       「分类 key → item key 列表」map 渲染分组，每个条目用 h2.B(key) 新建实例取标题和图标
 *     → 点击条目走 AddConditionFragment.n1(item) / AddResultFragment.r2(item)，按 key 的 switch 弹配置界面
 *     → 配置完成后 setResult(RESULT_OK, intent.putExtra("taskItem", item)) + finish()
 *       → NewTaskFragment.onActivityResult(104 条件 / 103 结果) → RecyclerViewPreference.B() 加进列表
 *   已有条目再点击 → f2.F0(条件) / f2.G0(结果)：直接修改 item，再刷新该行
 *
 * 模块做的事：
 *   1. h2.A / h2.j：把两个自定义 key 追加到现有分类末尾。宿主对分类 key 做 findPreference，
 *      没有 PreferenceCategory 的分类不会显示，所以只能挂到现有分组上。
 *   2. h2.B：对自定义 key 返回模块实例。
 *   3. n1 / r2：自定义 key 时弹输入框，确认后按宿主约定回传。
 *   4. F0 / G0：自定义 key 时弹输入框，改完刷新条目。
 */
object EditorHook {
    private const val RESULT_CATEGORY = "key_function_result_category"
    private const val CONDITION_CATEGORY = "key_event_condition_category"

    const val EDIT_DISPATCHER_CLASS = "m6.f2"
    const val ADD_CONDITION_PAGE = "com.miui.autotask.fragment.AddConditionFragment"
    const val ADD_RESULT_PAGE = "com.miui.autotask.fragment.AddResultFragment"

    /** h2 的分类 map 与实例工厂。 */
    fun installCatalog(h2: Class<*>) {
        hookCategoryMap(h2, "A", ScriptItemHook.RESULT_KEY, RESULT_CATEGORY) {
            ScriptItemHook.resultClass != null
        }
        hookCategoryMap(h2, "j", ScriptItemHook.CONDITION_KEY, CONDITION_CATEGORY) {
            ScriptItemHook.conditionClass != null
        }
        XposedBridge.hookAllMethods(
            h2, "B",
            object : XC_MethodHook() {
                override fun beforeHookedMethod(param: MethodHookParam) {
                    val item = runCatching {
                        when (param.args.getOrNull(0)) {
                            ScriptItemHook.RESULT_KEY -> ScriptItemHook.newResult("", "")
                            ScriptItemHook.CONDITION_KEY -> ScriptItemHook.newCondition("", "")
                            else -> null
                        }
                    }.getOrNull()
                    if (item != null) param.result = item
                }
            },
        )
        installIconGuard(h2.classLoader)
        installKeyFreeList(h2)
        XposedLog.i("editor hooks installed (h2.A/j/B)")
    }

    /**
     * 宿主的 h2.K(list) 把「任务里已经用过的 key」展开成 unableKeyList，添加页据此把条目置灰。
     * 脚本动作 / 变量条件本来就允许放多条，这里把自己的 key 摘掉，避免加过一条以后就再也加不了。
     */
    private fun installKeyFreeList(h2: Class<*>) {
        val ours = setOf(ScriptItemHook.RESULT_KEY, ScriptItemHook.CONDITION_KEY)
        XposedBridge.hookAllMethods(
            h2, "K",
            object : XC_MethodHook() {
                @Suppress("UNCHECKED_CAST")
                override fun afterHookedMethod(param: MethodHookParam) {
                    val list = param.result as? MutableList<Any?> ?: return
                    runCatching { list.removeAll(ours) }
                }
            },
        )
    }

    /**
     * 保命钩子：宿主用 androidx Preference#setIcon(int)，该实现直接 getDrawable(id)，
     * 传 0 会抛 Resources$NotFoundException 把「添加条件 / 添加结果」页面整页打崩。
     * 任何来源的 0（模块自己的、宿主老版本自带的）都在这里拦掉，不要再让页面闪退。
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

    private fun hookCategoryMap(
        h2: Class<*>,
        method: String,
        key: String,
        category: String,
        ready: () -> Boolean,
    ) {
        XposedBridge.hookAllMethods(
            h2, method,
            object : XC_MethodHook() {
                override fun afterHookedMethod(param: MethodHookParam) {
                    // 脚本项类没加载成功时绝不能把 key 塞进列表：宿主的 h2.B 造不出实例会空指针，
                    // 整个添加页一样会崩。宁可这一版没有入口，也不能崩页面。
                    if (!ready()) return
                    @Suppress("UNCHECKED_CAST")
                    val map = param.result as? Map<String, MutableList<String>> ?: return
                    val list = map[category] ?: return
                    runCatching { if (!list.contains(key)) list.add(key) }
                        .onFailure { XposedLog.w("append $key to $category failed: ${it.javaClass.simpleName}") }
                }
            },
        )
    }

    /** 已经挂过 hook 的「类#方法」，防止两个添加页各自触发一次时重复叠加钩子（会弹两次输入框）。 */
    private val hookedPages = java.util.concurrent.ConcurrentHashMap.newKeySet<String>()

    /** 添加页点击：条件 n1(item)、结果 r2(item)。 */
    fun installAddPages(loader: ClassLoader) {
        hookAddPage(loader, ADD_CONDITION_PAGE, "n1", isCondition = true)
        hookAddPage(loader, ADD_RESULT_PAGE, "r2", isCondition = false)
    }

    private fun hookAddPage(loader: ClassLoader, className: String, method: String, isCondition: Boolean) {
        if (!hookedPages.add("$className#$method")) return
        val cls = runCatching { Class.forName(className, false, loader) }
            .onFailure { hookedPages.remove("$className#$method") }
            .getOrNull() ?: return
        XposedBridge.hookAllMethods(
            cls, method,
            object : XC_MethodHook() {
                override fun beforeHookedMethod(param: MethodHookParam) {
                    val item = param.args.getOrNull(0) ?: return
                    if (keyOf(item) != (if (isCondition) ScriptItemHook.CONDITION_KEY else ScriptItemHook.RESULT_KEY)) return
                    param.result = null
                    runCatching { promptNew(param.thisObject, item, isCondition) }
                        .onFailure { XposedLog.e("add page prompt failed", it) }
                }
            },
        )
        XposedLog.i("add page hook installed: $className#$method")
    }

    private fun promptNew(fragment: Any, item: Any, isCondition: Boolean) {
        val activity = XposedHelpers.callMethod(fragment, "getActivity") as? Activity ?: return
        UiEnhanceHook.promptScript(activity, isCondition, "") { text ->
            writeScript(item, text, isCondition)
            val intent = Intent().putExtra("taskItem", item as java.io.Serializable)
            activity.setResult(Activity.RESULT_OK, intent)
            activity.finish()
        }
    }

    /** 修改已有条目：F0(ctx, item, callback, pos) 条件；G0(ctx, item, adapter, pos) 结果。 */
    fun installEditDialogs(f2: Class<*>) {
        XposedBridge.hookAllMethods(
            f2, "F0",
            object : XC_MethodHook() {
                override fun beforeHookedMethod(param: MethodHookParam) {
                    val item = param.args.getOrNull(1) ?: return
                    if (keyOf(item) != ScriptItemHook.CONDITION_KEY) return
                    param.result = null
                    runCatching { promptEdit(param, isCondition = true) }
                        .onFailure { XposedLog.e("edit prompt failed", it) }
                }
            },
        )
        XposedBridge.hookAllMethods(
            f2, "G0",
            object : XC_MethodHook() {
                override fun beforeHookedMethod(param: MethodHookParam) {
                    val item = param.args.getOrNull(1) ?: return
                    if (keyOf(item) != ScriptItemHook.RESULT_KEY) return
                    param.result = null
                    runCatching { promptEdit(param, isCondition = false) }
                        .onFailure { XposedLog.e("edit prompt failed", it) }
                }
            },
        )
        XposedLog.i("editor hooks installed (f2.F0/G0)")
    }

    private fun promptEdit(param: XC_MethodHook.MethodHookParam, isCondition: Boolean) {
        val context = param.args[0] as? Context ?: return
        val item = param.args[1] ?: return
        val position = param.args.getOrNull(3) as? Int ?: return
        val activity = context as? Activity
            ?: runCatching { XposedHelpers.callMethod(context, "getActivity") as? Activity }.getOrNull()
            ?: return
        val current = readScript(item, isCondition)
        UiEnhanceHook.promptScript(activity, isCondition, current) { text ->
            writeScript(item, text, isCondition)
            if (isCondition) {
                // 条件：回调接口 c#a(int)
                XposedHelpers.callMethod(param.args[2], "a", position)
            } else {
                // 结果：传入的是列表适配器，直接刷新该行
                XposedHelpers.callMethod(param.args[2], "notifyItemChanged", position)
            }
        }
    }

    private fun keyOf(item: Any): String? =
        runCatching { XposedHelpers.callMethod(item, "e") as? String }.getOrNull()

    private fun readScript(item: Any, isCondition: Boolean): String =
        runCatching { XposedHelpers.callMethod(item, if (isCondition) "getExpr" else "getCmd") as? String }.getOrNull() ?: ""

    private fun writeScript(item: Any, text: String, isCondition: Boolean) {
        XposedHelpers.callMethod(item, if (isCondition) "setExpr" else "setCmd", text)
    }
}
