package io.github.onimaimai.hyperautotask.hook.autotask

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.text.format.DateFormat
import android.util.Base64
import android.view.ActionMode
import android.view.Menu
import android.view.MenuItem
import android.widget.Toast
import de.robv.android.xposed.XC_MethodHook
import de.robv.android.xposed.XposedBridge
import de.robv.android.xposed.XposedHelpers
import io.github.onimaimai.hyperautotask.util.HostInfo
import io.github.onimaimai.hyperautotask.util.XposedLog
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.ObjectInputStream
import java.io.ObjectOutputStream
import java.lang.reflect.Field
import java.lang.reflect.Modifier
import java.util.UUID

/**
 * 在安全服务自带的「自动任务 → 我的任务」页面里直接增强，不另起界面。
 *
 * 注入点（安全服务 13.6.5 静态确认，类名运行时解密，需等类加载后挂钩）：
 *   - MineTaskFragment$c#onCreateActionMode(ActionMode, Menu)  长按进入多选后，往菜单里追加增强项
 *   - MineTaskFragment$c#onActionItemClicked(ActionMode, MenuItem)  拦下自定义 id 并执行
 *   - TaskManagerActivity#onCreateOptionsMenu(Menu) / #onOptionsItemSelected(MenuItem)  右上角加「导入」
 *
 * 落库方式与原生保存按钮完全一致：
 *   h6.c.o0().x0(bean)  +  OperationListCollectService.v(Application.B(), bean)
 *   → 服务里 eventType 3 → m.F0().y(bean, true) 把任务注册进 remote 进程的引擎。
 *
 * 字段按「类型」查找而不是写死混淆名，尽量降低宿主小版本改名的风险。
 */
object UiEnhanceHook {

    /** 不与宿主资源 id 冲突的自定义菜单 id。 */
    private const val ID_RUN = 0x7e010001
    private const val ID_COPY = 0x7e010002
    private const val ID_ENABLE = 0x7e010003
    private const val ID_DISABLE = 0x7e010004
    private const val ID_EXPORT = 0x7e010005
    private const val ID_IMPORT = 0x7e010006
    private const val ID_ENABLE_ALL = 0x7e010007
    private const val ID_DISABLE_ALL = 0x7e010008
    private const val ID_HISTORY = 0x7e010009

    private const val EXPORT_FORMAT = "hyperautotask"
    private const val EXPORT_VERSION = 1

    private const val CALLBACK_CLASS = "${HostInfo.MINE_FRAGMENT}\$c"
    private const val TRACE_FILE = "hyperautotask_trace.jsonl"
    private const val CLICK_CLASS = "${HostInfo.MINE_FRAGMENT}\$b"

    /** 点击条目弹出的任务菜单项。 */
    private val TASK_MENU_ITEMS = arrayOf("立即运行", "创建副本", "执行记录", "添加脚本动作", "添加变量条件", "编辑")

    /** 动作行与执行记录相隔多久以内算同一次执行。 */
    private const val EXECUTE_WINDOW_MS = 10_000L
    private const val CMD_FILE = "hyperautotask_cmd.json"

    fun install(fragmentClass: Class<*>) {
        assert(fragmentClass.name == HostInfo.MINE_FRAGMENT)
        val hostLoader = fragmentClass.classLoader
        val callbackClass = runCatching { Class.forName(CALLBACK_CLASS, false, hostLoader) }.getOrNull()
        if (callbackClass == null) {
            XposedLog.w("MineTaskFragment\$c not found, UI enhance skipped")
            return
        }

        XposedBridge.hookAllMethods(
            callbackClass, "onCreateActionMode",
            object : XC_MethodHook() {
                override fun afterHookedMethod(param: MethodHookParam) {
                    runCatching {
                        val menu = param.args[1] as? Menu ?: return
                        // 宿主菜单：button1=取消 button2=全选/取消全选 2131428331=删除
                        menu.add(Menu.NONE, ID_RUN, 10, "运行")
                        menu.add(Menu.NONE, ID_COPY, 11, "复制")
                        menu.add(Menu.NONE, ID_ENABLE, 12, "批量启用")
                        menu.add(Menu.NONE, ID_DISABLE, 13, "批量停用")
                        menu.add(Menu.NONE, ID_EXPORT, 14, "导出")
                        menu.add(Menu.NONE, ID_HISTORY, 15, "执行记录")
                    }.onFailure { XposedLog.e("append action mode menu failed", it) }
                }
            },
        )

        XposedBridge.hookAllMethods(
            callbackClass, "onActionItemClicked",
            object : XC_MethodHook() {
                override fun beforeHookedMethod(param: MethodHookParam) {
                    val id = (param.args[1] as? MenuItem)?.itemId ?: return
                    val handler: ((Any, ActionMode) -> Unit)? = when (id) {
                        ID_RUN -> { f, _ -> runSelected(f) }
                        ID_COPY -> { f, _ -> copySelected(f) }
                        ID_ENABLE -> { f, _ -> setEnabledSelected(f, true) }
                        ID_DISABLE -> { f, _ -> setEnabledSelected(f, false) }
                        ID_EXPORT -> { f, _ -> exportSelected(f) }
                        ID_HISTORY -> { f, _ -> showHistoryForSelected(f) }
                        else -> null
                    }
                    if (handler == null) return
                    // 自己的 id 自己处理，不再交给宿主的 switch
                    param.result = true
                    runCatching {
                        val fragment = fragmentOf(param.thisObject, fragmentClass)
                        val mode = param.args[0] as? ActionMode
                        if (fragment == null) {
                            toast("页面未就绪，请重试")
                        } else {
                            handler(fragment, mode ?: return@runCatching)
                        }
                        mode?.finish()
                    }.onFailure {
                        XposedLog.e("action $id failed", it)
                        toast("操作失败：${it.javaClass.simpleName}")
                    }
                }
            },
        )
        // 点击条目：先弹任务菜单，而不是直接进编辑页（长按仍走宿主的多选）
        runCatching { Class.forName(CLICK_CLASS, false, hostLoader) }.getOrNull()?.let { clickClass ->
            XposedBridge.hookAllMethods(
                clickClass, "a",
                object : XC_MethodHook() {
                    override fun beforeHookedMethod(param: MethodHookParam) {
                        if (param.args.size < 2) return
                        val fragment = fragmentOf(param.thisObject, fragmentClass) ?: return
                        val position = param.args[1] as? Int ?: return
                        // 多选态下点击是「勾选」，交给宿主
                        if (isSelecting(fragment)) return
                        param.result = Unit
                        runCatching { showTaskMenu(fragment, position) }
                            .onFailure {
                                XposedLog.e("task menu failed", it)
                                toast("操作失败：${it.javaClass.simpleName}")
                            }
                    }
                },
            )
            XposedLog.i("task click menu hook installed")
        }
        XposedLog.i("UI enhance hooks installed (MineTaskFragment)")
    }

    private fun isSelecting(fragment: Any): Boolean =
        runCatching { XposedHelpers.callMethod(adapterOf(fragment), "q") as? Boolean }.getOrNull() == true

    /**
     * 点击单个任务弹出的菜单。条目索引即 fragment 任务列表的下标（宿主 adapter 用 getLayoutPosition 传入）。
     * 「编辑」走宿主原有逻辑：直接调用被拦下的原方法。
     */
    private fun showTaskMenu(fragment: Any, position: Int) {
        val list = tasksOf(fragment)
        if (position !in list.indices) return
        val bean = list[position] ?: return
        val activity = fragmentActivity(fragment)
        val loader = activity.classLoader
        val builderClass = Class.forName("miuix.appcompat.app.AlertDialog\$Builder", false, loader)
        val listenerClass = Class.forName("android.content.DialogInterface\$OnClickListener", false, loader)
        val builder = XposedHelpers.newInstance(builderClass, activity)
        XposedHelpers.callMethod(builder, "setTitle", titleOf(bean))
        val listener = java.lang.reflect.Proxy.newProxyInstance(loader, arrayOf(listenerClass)) { _, _, args ->
            val which = args.getOrNull(1) as? Int ?: -1
            mainHandler.post {
                runCatching {
                    when (which) {
                        0 -> runOne(fragment, bean)
                        1 -> duplicateOne(fragment, bean)
                        2 -> showHistory(fragment, bean)
                        3 -> promptScript(fragment, bean, isResult = true)
                        4 -> promptScript(fragment, bean, isResult = false)
                        5 -> openEditor(fragment, position)
                    }
                }.onFailure {
                    XposedLog.e("task menu action $which failed", it)
                    toast("操作失败：${it.javaClass.simpleName}")
                }
            }
            null
        }
        val setter = builderClass.methods.firstOrNull {
            it.name == "setItems" && it.parameterTypes.size == 2 &&
                it.parameterTypes[0] == Array<CharSequence>::class.java &&
                it.parameterTypes[1] == listenerClass
        } ?: throw IllegalStateException("setItems(CharSequence[], OnClickListener) not found")
        setter.invoke(builder, TASK_MENU_ITEMS.map { it as CharSequence }.toTypedArray(), listener)
        val dialog = XposedHelpers.callMethod(builder, "create")
        XposedHelpers.callMethod(dialog, "show")
        dialog.dumpTree("task menu")
    }

    // ---------------------------------------------------------------- 脚本动作 / 变量条件

    /**
     * 弹输入框，把一条脚本动作或变量条件追加到该任务，然后走与「保存」一致的落库路径。
     * 新实例必须来自 ScriptItemHook 持有的（宿主 loader 树里的）类，否则 Gson 还原时对不上。
     */
    private fun promptScript(fragment: Any, bean: Any, isResult: Boolean) {
        if (ScriptItemHook.resultClass == null) {
            toast("脚本能力尚未就绪，请稍后重试")
            return
        }
        val activity = fragmentActivity(fragment)
        val input = android.widget.EditText(activity).apply {
            hint = if (isResult) "toast:你好\nsetvar:mode=work\nbroadcast:com.x.Y;k=v" else "mode eq work"
            minHeight = 300
            setPadding(60, 30, 60, 30)
        }
        val vars: Map<String, String> = runCatching {
            val sup = Class.forName(ScriptItemHook.SUPPORT_CLASS, false, ScriptItemHook.resultClass!!.classLoader)
            @Suppress("UNCHECKED_CAST")
            (XposedHelpers.callStaticMethod(sup, "allVars") as? Map<String, String>).orEmpty()
        }.getOrDefault(emptyMap())
        val help = buildString {
            append(if (isResult) "每行一条指令：\n" else "比较变量：<名> <eq|ne|gt|ge|lt|le> <值>\n")
            if (vars.isNotEmpty()) {
                append("\n当前变量：")
                append(vars.entries.joinToString("  ") { "${it.key}=${it.value}" })
            } else {
                append("\n（暂无变量，可用 setvar:名=值 创建）")
            }
        }
        showInputDialog(activity, if (isResult) "添加脚本动作「${titleOf(bean)}」" else "添加变量条件「${titleOf(bean)}」", help, input) { text ->
            val text = text.trim()
            if (text.isEmpty()) return@showInputDialog
            val item = if (isResult) ScriptItemHook.newResult(text, "") else ScriptItemHook.newCondition(text, "")
            val getter = if (isResult) "a" else "b"
            val setter = if (isResult) "s" else "t"
            @Suppress("UNCHECKED_CAST")
            val list = ArrayList(XposedHelpers.callMethod(bean, getter) as List<Any?>)
            list.add(item)
            XposedHelpers.callMethod(bean, setter, list)
            saveTask(hostContext(fragment.javaClass.classLoader), bean)
            XposedLog.i("script ${if (isResult) "result" else "condition"} added to ${titleOf(bean)}: ${text.replace('\n', ' ')}")
            toast("已添加，任务已重新保存")
        }
    }

    /** 带输入框与说明文字的对话框；「添加」时回调输入内容。 */
    private fun showInputDialog(activity: android.app.Activity, title: String, message: String, input: android.widget.EditText, onOk: (String) -> Unit) {
        val loader = activity.classLoader
        val builderClass = Class.forName("miuix.appcompat.app.AlertDialog\$Builder", false, loader)
        val listenerClass = Class.forName("android.content.DialogInterface\$OnClickListener", false, loader)
        val okListener = java.lang.reflect.Proxy.newProxyInstance(loader, arrayOf(listenerClass)) { _, _, _ ->
            val text = input.text?.toString().orEmpty()
            mainHandler.post {
                runCatching { onOk(text) }
                    .onFailure { XposedLog.e("script input failed", it); toast("操作失败：${it.javaClass.simpleName}") }
            }
            null
        }
        val cancelListener = java.lang.reflect.Proxy.newProxyInstance(loader, arrayOf(listenerClass)) { _, _, _ -> null }
        val builder = XposedHelpers.newInstance(builderClass, activity)
        XposedHelpers.callMethod(builder, "setTitle", title)
        XposedHelpers.callMethod(builder, "setMessage", message)
        // miuix 的 setView 重载不唯一，按参数里含 View 的那个匹配
        val viewSetter = builderClass.methods.firstOrNull { m ->
            m.name == "setView" && m.parameterTypes.size == 1 && android.view.View::class.java.isAssignableFrom(m.parameterTypes[0])
        } ?: throw IllegalStateException("setView(View) not found")
        viewSetter.invoke(builder, input)
        fun setButton(name: String, text: String, l: Any) {
            builderClass.methods.firstOrNull {
                it.name == name && it.parameterTypes.size == 2 &&
                    CharSequence::class.java.isAssignableFrom(it.parameterTypes[0]) && it.parameterTypes[1] == listenerClass
            }?.invoke(builder, text, l) ?: throw IllegalStateException("$name(CharSequence, OnClickListener) not found")
        }
        setButton("setPositiveButton", "添加", okListener)
        setButton("setNegativeButton", "取消", cancelListener)
        XposedHelpers.callMethod(builder, "show")
    }

    /** 调试：把对话框里所有带文字的控件及其屏幕坐标写进模块日志，便于无帧时核对布局。 */
    private fun Any.dumpTree(tag: String) {
        mainHandler.postDelayed({
            runCatching {
                val root = XposedHelpers.callMethod(this, "getWindow")?.let { XposedHelpers.callMethod(it, "getDecorView") } as? android.view.View
                    ?: return@postDelayed
                val out = StringBuilder("$tag:")
                fun walk(v: android.view.View) {
                    if (v is android.widget.TextView && v.text.isNotBlank()) {
                        val loc = IntArray(2); v.getLocationOnScreen(loc)
                        out.append(" [${v.text}]=(${loc[0] + v.width / 2},${loc[1] + v.height / 2})")
                    }
                    if (v is android.view.ViewGroup) for (i in 0 until v.childCount) walk(v.getChildAt(i))
                }
                walk(root)
                XposedLog.i(out.toString())
            }.onFailure { XposedLog.w("dumpTree failed: ${it.message}") }
        }, 600L)
    }

    /** 「编辑」：复现宿主点击条目的原逻辑（带 taskBean 打开 NewTaskActivity，等结果）。 */
    private fun openEditor(fragment: Any, position: Int) {
        val activity = fragmentActivity(fragment)
        val loader = activity.classLoader
        val bean = tasksOf(fragment).getOrNull(position) ?: return
        val intent = android.content.Intent(activity, Class.forName("com.miui.autotask.activity.NewTaskActivity", false, loader))
        intent.putExtra("taskBean", bean as java.io.Serializable)
        // 记录正在编辑的下标，宿主 onActivityResult(211) 用它回填
        XposedHelpers.setIntField(fragment, "i", position)
        XposedHelpers.callMethod(activity, "startActivityForResult", intent, 211)
    }

    private fun runOne(fragment: Any, bean: Any) {
        val uuid = uuidOf(bean)
        if (uuid.isBlank()) return toast("该任务无法运行")
        val dir = File(hostContext(fragment.javaClass.classLoader).filesDir, "debug_log").apply { mkdirs() }
        runCatching { writeCommand(dir, "run", uuid) }
            .onSuccess {
                XposedLog.i("run command sent title=${titleOf(bean)}")
                toast("正在运行「${titleOf(bean)}」")
            }
            .onFailure { XposedLog.e("send run failed", it) }
    }

    private fun duplicateOne(fragment: Any, bean: Any) {
        val ctx = hostContext(fragment.javaClass.classLoader)
        val copy = deepCopy(bean) ?: return toast("复制失败")
        XposedHelpers.callMethod(copy, "F", UUID.randomUUID().toString())
        XposedHelpers.callMethod(copy, "E", titleOf(bean) + " 副本")
        XposedHelpers.callMethod(copy, "v", false)
        saveTask(ctx, copy)
        tasksOf(fragment).add(0, copy)
        notifyListChanged(fragment)
        toast("已创建副本（默认停用）")
    }

    fun installActivity(activityClass: Class<*>) {
        assert(activityClass.name == HostInfo.TASK_MANAGER_ACTIVITY)
        XposedBridge.hookAllMethods(
            activityClass, "onCreateOptionsMenu",
            object : XC_MethodHook() {
                override fun afterHookedMethod(param: MethodHookParam) {
                    val menu = param.args[0] as? Menu ?: return
                    runCatching {
                        menu.add(Menu.NONE, ID_ENABLE_ALL, 20, "全部启用")
                        menu.add(Menu.NONE, ID_DISABLE_ALL, 21, "全部停用")
                        menu.add(Menu.NONE, ID_IMPORT, 22, "导入")
                        // 调试：确认菜单项加到了哪个 Menu 对象里，以及它们是否会被显示
                        val dump = (0 until menu.size()).joinToString(" ") { i ->
                            val mi = menu.getItem(i)
                            "${i}:${mi.title}(0x${Integer.toHexString(mi.itemId)},${if (mi.isVisible) "vis" else "hid"},${if (mi.isActionViewExpanded) "exp" else "-"})"
                        }
                        XposedLog.i("options menu now: $dump")
                    }.onFailure { XposedLog.e("append options menu failed", it) }
                }
            },
        )
        XposedBridge.hookAllMethods(
            activityClass, "onOptionsItemSelected",
            object : XC_MethodHook() {
                override fun beforeHookedMethod(param: MethodHookParam) {
                    val item = param.args[0] as? MenuItem ?: return
                    val id = item.itemId
                    if (id != ID_IMPORT && id != ID_ENABLE_ALL && id != ID_DISABLE_ALL) return
                    param.result = true
                    val activity = param.thisObject as? android.app.Activity ?: return
                    runCatching {
                        if (id == ID_IMPORT) {
                            importFromClipboard(activity)
                        } else {
                            // 「我的任务」页在 ViewPager 的第 2 个位置
                            val pager = mineFragmentOf(activity)
                            if (pager == null) {
                                toast("请先切到「我的任务」页")
                            } else {
                                setEnabledAll(pager, id == ID_ENABLE_ALL)
                            }
                        }
                    }.onFailure {
                        XposedLog.e("options action $id failed", it)
                        toast("操作失败：${it.javaClass.simpleName}")
                    }
                }
            },
        )
        XposedLog.i("UI enhance hooks installed (TaskManagerActivity)")
    }

    // ---------------------------------------------------------------- 页面与数据访问

    private fun fragmentOf(callback: Any, fragmentClass: Class<*>): Any? {
        runCatching { XposedHelpers.getObjectField(callback, "this$0") }.getOrNull()?.let { return it }
        // 兜底：遍历字段找 Fragment 类型的实例
        for (f in callback.javaClass.declaredFields) {
            if (Modifier.isStatic(f.modifiers)) continue
            if (fragmentClass.isAssignableFrom(f.type)) {
                f.isAccessible = true
                return f.get(callback)
            }
        }
        return null
    }

    private fun fieldOfType(cls: Class<*>, type: Class<*>): Field? =
        cls.declaredFields.firstOrNull { !Modifier.isStatic(it.modifiers) && type.isAssignableFrom(it.type) }
            ?.apply { isAccessible = true }

    @Suppress("UNCHECKED_CAST")
    private fun tasksOf(fragment: Any): MutableList<Any?> {
        val field = fieldOfType(fragment.javaClass, List::class.java)
            ?: throw IllegalStateException("task list field not found")
        return field.get(fragment) as MutableList<Any?>
    }

    private fun recyclerClass(loader: ClassLoader): Class<*>? =
        runCatching { Class.forName("miuix.recyclerview.widget.RecyclerView", false, loader) }.getOrNull()
            ?: runCatching { Class.forName("androidx.recyclerview.widget.RecyclerView", false, loader) }.getOrNull()

    private fun adapterOf(fragment: Any): Any? {
        val rvType = recyclerClass(fragment.javaClass.classLoader) ?: throw IllegalStateException("RecyclerView class not found")
        val rvField = fieldOfType(fragment.javaClass, rvType) ?: throw IllegalStateException("recycler field not found")
        val rv = rvField.get(fragment) ?: return null
        return XposedHelpers.callMethod(rv, "getAdapter")
    }

    private fun selectedTasks(fragment: Any): List<Any> =
        tasksOf(fragment).filterNotNull().filter { task ->
            runCatching { XposedHelpers.callMethod(task, "r") as? Boolean }.getOrNull() == true
        }

    private fun titleOf(task: Any): String =
        runCatching { XposedHelpers.callMethod(task, "m") as? String }.getOrNull() ?: "?"

    private fun uuidOf(task: Any): String =
        runCatching { XposedHelpers.callMethod(task, "n") as? String }.getOrNull() ?: ""

    /** 持久化的开关值：o() 即 c == 1。r() 只是多选态里的勾选标记。 */
    private fun isEnabled(task: Any): Boolean =
        runCatching { XposedHelpers.callMethod(task, "o") as? Boolean }.getOrNull() == true

    private fun hostContext(loader: ClassLoader): Context =
        XposedHelpers.callStaticMethod(
            Class.forName("com.miui.securitycenter.Application", false, loader), "B",
        ) as Context

    private fun toast(msg: String) {
        XposedLog.i("toast: $msg")
        runCatching { Toast.makeText(toastContext, msg, Toast.LENGTH_SHORT).show() }
    }

    private val toastContext: Context? by lazy {
        runCatching {
            val at = Class.forName("android.app.ActivityThread")
            XposedHelpers.callStaticMethod(at, "currentApplication") as? Context
        }.getOrNull()
    }

    private val mainHandler by lazy { android.os.Handler(android.os.Looper.getMainLooper()) }

    private fun notifyListChanged(fragment: Any) {
        runCatching { XposedHelpers.callMethod(adapterOf(fragment), "notifyDataSetChanged") }
        // 列表内容变了，让宿主自己重新读一次库（D0 → M0(callback)），保持与库一致
        mainHandler.postDelayed({
            runCatching { XposedHelpers.callMethod(fragment, "D0") }
                .onFailure { XposedLog.w("refresh after change failed: ${it.message}") }
        }, 400L)
    }

    // ---------------------------------------------------------------- 动作

    /** 立即运行：借 remote 进程已有的指令通道（每秒轮询），与触发条件满足时是同一条执行路径。 */
    private fun runSelected(fragment: Any) {
        val tasks = selectedTasks(fragment)
        if (tasks.isEmpty()) return toast("请先选择任务")
        val dir = File(hostContext(fragment.javaClass.classLoader).filesDir, "debug_log").apply { mkdirs() }
        var sent = 0
        for (t in tasks) {
            val uuid = uuidOf(t)
            if (uuid.isBlank()) continue
            val title = titleOf(t)
            // 通道一次只带一条指令，逐条写入，间隔 1.5s 避免被 remote 进程漏读
            mainHandler.postDelayed({
                runCatching { writeCommand(dir, "run", uuid) }
                    .onSuccess { XposedLog.i("run command sent title=$title") }
                    .onFailure { XposedLog.e("send run failed", it) }
            }, 1500L * sent)
            sent++
        }
        toast(if (sent == 1) "正在运行「${titleOf(tasks[0])}」" else "已发送 $sent 个任务的运行指令")
    }

    /** 复制：Java 序列化做深拷贝（任务 bean 与其中的 TaskItem 都是 Serializable），换新 uuid，副本默认停用。 */
    private fun copySelected(fragment: Any) {
        val tasks = selectedTasks(fragment)
        if (tasks.isEmpty()) return toast("请先选择任务")
        val ctx = hostContext(fragment.javaClass.classLoader)
        val list = tasksOf(fragment)
        var copied = 0
        for (src in tasks) {
            val copy = deepCopy(src) ?: continue
            XposedHelpers.callMethod(copy, "F", UUID.randomUUID().toString())
            XposedHelpers.callMethod(copy, "E", titleOf(src) + " 副本")
            // 开关值来自 v(z) 写入的 int 字段（c()），不是 r() 返回的多选标记 b；写库 x0(r) 读的是前者
            XposedHelpers.callMethod(copy, "v", false)
            saveTask(ctx, copy)
            list.add(0, copy)
            copied++
        }
        notifyListChanged(fragment)
        toast(if (copied == 1) "已复制 1 个任务（副本默认停用）" else "已复制 $copied 个任务（副本默认停用）")
    }

    /** 批量启用 / 停用：与列表上拨动开关完全相同的三个调用。 */
    private fun setEnabledSelected(fragment: Any, enabled: Boolean) {
        val tasks = selectedTasks(fragment)
        if (tasks.isEmpty()) return toast("请先选择任务")
        applyEnabled(fragment, tasks, enabled)
        toast("已${if (enabled) "启用" else "停用"} ${tasks.size} 个任务")
    }

    /** 与列表上拨动开关完全相同的三个调用：改内存值、写库、通知引擎重新注册。 */
    private fun applyEnabled(fragment: Any, tasks: List<Any>, enabled: Boolean) {
        val loader = fragment.javaClass.classLoader
        val ctx = hostContext(loader)
        val helper = XposedHelpers.callStaticMethod(Class.forName(HostInfo.DB_HELPER_CLASS, false, loader), "o0")
        val opsClass = Class.forName("com.miui.ai.service.OperationListCollectService", false, loader)
        for (t in tasks) {
            XposedHelpers.callMethod(t, "v", enabled)
            XposedHelpers.callMethod(helper, "Q0", t)
            XposedHelpers.callStaticMethod(opsClass, "z", ctx, uuidOf(t), enabled)
        }
        notifyListChanged(fragment)
    }

    private fun exportSelected(fragment: Any) {
        val tasks = selectedTasks(fragment)
        if (tasks.isEmpty()) return toast("请先选择任务")
        val ctx = hostContext(fragment.javaClass.classLoader)
        val arr = JSONArray()
        for (t in tasks) {
            arr.put(
                JSONObject()
                    .put("title", titleOf(t))
                    .put("enabled", isEnabled(t))
                    .put("bean", encodeBean(t)),
            )
        }
        val json = JSONObject()
            .put("format", EXPORT_FORMAT)
            .put("version", EXPORT_VERSION)
            .put("exported", System.currentTimeMillis())
            .put("tasks", arr)
            .toString()
        val dir = File(ctx.filesDir, "hyperautotask_export").apply { mkdirs() }
        val file = File(dir, "autotask_${System.currentTimeMillis()}.json")
        runCatching { file.writeText(json) }.onFailure { XposedLog.w("export file write failed: ${it.message}") }
        val cm = ctx.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
        cm?.setPrimaryClip(ClipData.newPlainText("HyperAutoTask", json))
        toast("已导出 ${tasks.size} 个任务到剪贴板" + if (file.exists()) "，并保存到 ${file.name}" else "")
    }

    private fun importFromClipboard(activity: android.app.Activity) {
        val cm = activity.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
        val text = cm?.primaryClip?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.coerceToText(activity)?.toString()
        if (text.isNullOrBlank()) return toast("剪贴板为空")
        val o = runCatching { JSONObject(text) }.getOrNull() ?: return toast("剪贴板不是 HyperAutoTask 导出内容")
        if (o.optString("format") != EXPORT_FORMAT) return toast("剪贴板不是 HyperAutoTask 导出内容")
        val arr = o.optJSONArray("tasks") ?: return toast("导出内容里没有任务")
        var imported = 0
        for (i in 0 until arr.length()) {
            val item = arr.optJSONObject(i) ?: continue
            val bean = decodeBean(item.optString("bean"), activity.classLoader) ?: continue
            XposedHelpers.callMethod(bean, "F", UUID.randomUUID().toString())
            XposedHelpers.callMethod(bean, "v", item.optBoolean("enabled", false))
            saveTask(activity, bean)
            imported++
        }
        toast(if (imported > 0) "已导入 $imported 个任务，切回「我的任务」即可看到" else "没有可导入的任务")
    }

    // ---------------------------------------------------------------- 本轮新增：全部启停 / 执行记录

    /** 从 Activity 里找到「我的任务」页：它是 ViewPager 里 tag=MineTaskFragment 的那一个。 */
    /**
     * 从 Activity 里找到「我的任务」页。宿主用 ActionBar 的 FragmentViewPagerMode 挂载两个 tab，
     * 实际 tag 不是类名（实测 findFragmentByTag("MineTaskFragment") 返回 null），所以遍历已添加的 Fragment 按类型找。
     */
    private fun mineFragmentOf(activity: android.app.Activity): Any? = runCatching {
        val fm = XposedHelpers.callMethod(activity, "getSupportFragmentManager")
        val mineClass = Class.forName(HostInfo.MINE_FRAGMENT, false, activity.classLoader)
        @Suppress("UNCHECKED_CAST")
        val added = XposedHelpers.callMethod(fm, "getFragments") as? List<Any?> ?: emptyList()
        added.firstOrNull { it != null && mineClass.isInstance(it) }
    }.getOrNull()

    /** 全部启用 / 全部停用：作用于列表里的全部任务，调用与单个开关完全相同。 */
    private fun setEnabledAll(fragment: Any, enabled: Boolean) {
        val tasks = tasksOf(fragment).filterNotNull().filter { uuidOf(it).isNotBlank() }
        if (tasks.isEmpty()) {
            toast("没有可操作的任务")
            return
        }
        applyEnabled(fragment, tasks, enabled)
        toast("已${if (enabled) "启用" else "停用"}全部 ${tasks.size} 个任务")
    }

    private fun showHistoryForSelected(fragment: Any) {
        val tasks = selectedTasks(fragment)
        if (tasks.isEmpty()) {
            toast("请先选择任务")
            return
        }
        // 多选时取第一个选中的任务
        showHistory(fragment, tasks[0])
    }

    /**
     * 按任务查看执行记录。记录文件在宿主 files/debug_log 下，由 :remote 进程的模块写入，
     * UI 进程与它同属一个应用，可直接读。
     * 归属规则：带 uuid= 的记录按 uuid 精确匹配；旧的不带 uuid 的 [CHECK] 行按任务名匹配。
     */
    private fun showHistory(fragment: Any, task: Any?) {
        val activity = fragmentActivity(fragment)
        val uuid = task?.let { uuidOf(it) }
        val title = task?.let { titleOf(it) }
        val loader = fragment.javaClass.classLoader
        val ctx = hostContext(loader)
        val lines = runCatching { readRecentTrace(ctx, 400) }.getOrDefault(emptyList())
        if (lines.isEmpty()) {
            showDialog(activity, "执行记录", "暂无记录")
            return
        }
        // 把每行解析成 (时间, 文本)，按时间正序
        data class Row(val t: Long, val text: String, val uuidInLine: String)
        val rows = lines.map { json ->
            val o = runCatching { JSONObject(json) }.getOrNull()
            val detail = o?.optString("detail") ?: json
            val m = Regex("uuid=([0-9a-fA-F-]{36})").find(detail)
            Row(o?.optLong("t", 0L) ?: 0L, detail, m?.groupValues?.get(1) ?: "")
        }.sortedBy { it.t }
        val picked = ArrayList<Row>()
        if (uuid.isNullOrBlank()) {
            picked.addAll(rows)
        } else {
            // 不带 uuid 的 [EXECUTED] 动作行归属到时间上最近的一条带 uuid 记录。
            // 引擎先执行动作、后走完 n0，所以动作行可能比同一次执行的 run 记录早几毫秒，
            // 不能只往前找。超过这个时间差就不算同一次执行。
            val anchorIndexes = rows.indices.filter { rows[it].uuidInLine.isNotBlank() }
            for (i in rows.indices) {
                val r = rows[i]
                val owner = if (r.uuidInLine.isNotBlank()) {
                    r.uuidInLine
                } else {
                    val nearest = anchorIndexes.minByOrNull { kotlin.math.abs(rows[it].t - r.t) }
                    if (nearest != null && kotlin.math.abs(rows[nearest].t - r.t) <= EXECUTE_WINDOW_MS) {
                        rows[nearest].uuidInLine
                    } else {
                        ""
                    }
                }
                if (owner == uuid) picked.add(r)
            }
        }
        val shown = picked.takeLast(30)
        val body = if (shown.isEmpty()) "暂无记录" else shown.joinToString("\n\n") { prettyTraceLine(it.text, it.t) }
        XposedLog.i("history title=${title ?: "?"} uuid=$uuid total=${rows.size} matched=${picked.size}")
        shown.takeLast(6).forEach { XposedLog.i("history row: ${prettyTraceLine(it.text, it.t)}") }
        val more = picked.size - shown.size
        showDialog(activity, "执行记录「${title ?: "未命名任务"}」" + (if (more > 0) "（最近 ${shown.size} 条，共 ${picked.size} 条）" else ""), body)
    }

    /** 从后往前读最近的若干行，再按时间正序返回。 */
    private fun readRecentTrace(ctx: Context, limit: Int): List<String> {
        val file = File(ctx.filesDir, "debug_log").resolve(TRACE_FILE)
        if (!file.exists()) return emptyList()
        val out = ArrayList<String>()
        file.bufferedReader().use { r ->
            var line = r.readLine()
            while (line != null) {
                if (line.isNotBlank()) out.add(line)
                line = r.readLine()
            }
        }
        return out.takeLast(limit).reversed()
    }

    private fun prettyTraceLine(detail0: String, time: Long): String {
        val timeText = runCatching { DateFormat.format("MM-dd HH:mm:ss", time).toString() }.getOrDefault("")
        // 本模块自己写的记录：uuid=… | 执行「x」 / uuid=… | 手动运行「x」
        Regex("^uuid=[0-9a-fA-F-]{36} \\| (.*)$").find(detail0)?.let { m ->
            return "[$timeText] ${m.groupValues[1]}"
        }
        // 宿主动作行：[EXECUTED] StartActivityResultItem pkg=… delay=…
        if (detail0.startsWith("[EXECUTED] ")) {
            val rest = detail0.removePrefix("[EXECUTED] ")
            val kind = rest.substringBefore(' ')
            val pkg = Regex("pkg=([^ ]+)").find(rest)?.groupValues?.get(1)
            val target = pkg?.let { " → $it" } ?: ""
            return "[$timeText] 执行动作：${actionLabel(kind)}$target"
        }
        // 宿主条件行：[CHECK] uuid=… class=X met=true | 条件描述 | 任务名
        if (detail0.startsWith("[CHECK] ")) {
            val met = Regex("met=(true|false)").find(detail0)?.groupValues?.get(1)
            val parts = detail0.substringAfter(" | ").split(" | ")
            val cond = parts.getOrNull(0) ?: ""
            val result = when (met) { "true" -> "条件满足"; "false" -> "条件未满足"; else -> "条件检查" }
            return "[$timeText] $result：$cond"
        }
        return "[$timeText] $detail0"
    }

    /** 把宿主的动作类名翻译成用户看得懂的说法。 */
    private fun actionLabel(kind: String): String = when {
        kind.startsWith("StartActivity") -> "打开应用"
        kind.startsWith("StartService") -> "启动服务"
        kind.startsWith("Broadcast") -> "发送广播"
        kind.startsWith("Open") -> "打开"
        else -> kind
    }

    private fun showDialog(activity: android.app.Activity, title: String, message: String) {
        val loader = activity.classLoader
        val builderClass = Class.forName("miuix.appcompat.app.AlertDialog\$Builder", false, loader)
        val builder = XposedHelpers.newInstance(builderClass, activity)
        XposedHelpers.callMethod(builder, "setTitle", title)
        XposedHelpers.callMethod(builder, "setMessage", message)
        XposedHelpers.callMethod(builder, "setCancelable", true)
        val listenerClass = Class.forName("android.content.DialogInterface\$OnClickListener", false, loader)
        val listener = java.lang.reflect.Proxy.newProxyInstance(loader, arrayOf(listenerClass)) { _, _, _ -> null }
        // 找到 (CharSequence, OnClickListener) 这个重载，避免命中 int 版本
        val setter = builderClass.methods.firstOrNull {
            it.name == "setNegativeButton" && it.parameterTypes.size == 2 &&
                CharSequence::class.java.isAssignableFrom(it.parameterTypes[0]) &&
                it.parameterTypes[1] == listenerClass
        } ?: throw IllegalStateException("setNegativeButton(CharSequence, OnClickListener) not found")
        setter.invoke(builder, "关闭", listener)
        XposedHelpers.callMethod(builder, "show")
    }

    private fun fragmentActivity(fragment: Any): android.app.Activity =
        XposedHelpers.callMethod(fragment, "getActivity") as? android.app.Activity
            ?: throw IllegalStateException("fragment not attached")

    // ---------------------------------------------------------------- 持久化

    /** 与 NewTaskFragment 的保存按钮一致：先写库，再通过服务把 bean 注册进 remote 引擎。 */
    private fun saveTask(ctx: Context, bean: Any) {
        val loader = bean.javaClass.classLoader
        val helper = XposedHelpers.callStaticMethod(Class.forName(HostInfo.DB_HELPER_CLASS, false, loader), "o0")
        XposedHelpers.callMethod(helper, "x0", bean)
        val opsClass = Class.forName("com.miui.ai.service.OperationListCollectService", false, loader)
        XposedHelpers.callStaticMethod(opsClass, "v", ctx, bean)
        XposedLog.i("task saved title=${titleOf(bean)}")
    }

    private fun writeCommand(dir: File, cmd: String, uuid: String) {
        val json = JSONObject().put("cmd", cmd).put("uuid", uuid).toString()
        val target = File(dir, CMD_FILE)
        val tmp = File(dir, "$CMD_FILE.tmp")
        tmp.writeText(json)
        if (!tmp.renameTo(target)) {
            target.writeText(json)
            tmp.delete()
        }
    }

    private fun deepCopy(bean: Any): Any? = runCatching { decodeBean(encodeBean(bean), bean.javaClass.classLoader) }
        .onFailure { XposedLog.e("deep copy failed", it) }
        .getOrNull()

    private fun encodeBean(bean: Any): String {
        val bos = ByteArrayOutputStream()
        ObjectOutputStream(bos).use { it.writeObject(bean) }
        return Base64.encodeToString(bos.toByteArray(), Base64.NO_WRAP)
    }

    /** 反序列化必须用宿主的 ClassLoader 解析类，否则模块里找不到 com.miui.autotask.*。 */
    private fun decodeBean(b64: String, loader: ClassLoader): Any? = runCatching {
        val bytes = Base64.decode(b64, Base64.NO_WRAP)
        val stream = object : ObjectInputStream(ByteArrayInputStream(bytes)) {
            override fun resolveClass(desc: java.io.ObjectStreamClass): Class<*> =
                Class.forName(desc.name, false, loader)
        }
        stream.use { it.readObject() }
    }.onFailure { XposedLog.e("decode bean failed", it) }.getOrNull()
}
