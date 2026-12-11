package io.github.onimaimai.hyperautotask.hook.autotask

import dalvik.system.InMemoryDexClassLoader
import de.robv.android.xposed.XC_MethodHook
import de.robv.android.xposed.XposedBridge
import de.robv.android.xposed.XposedHelpers
import io.github.onimaimai.hyperautotask.util.HostInfo
import io.github.onimaimai.hyperautotask.util.XposedLog
import java.io.File
import java.nio.ByteBuffer
import java.util.zip.ZipFile

/**
 * 把模块自带的脚本动作 / 条件类注入宿主。
 *
 * 为什么要重定义：ScriptResultItem 编译时继承的是 src/stub 里的 TaskItem 桩，
 * 桩不打包进 APK，所以模块自己的 ClassLoader 根本加载不了这个类（父类缺失）。
 * 用 InMemoryDexClassLoader(模块 dex, parent = 宿主 loader) 再加载一遍：
 *   - com.miui.autotask.taskitem.TaskItem 在模块 dex 里不存在 → 从宿主解析 → 父类正确
 *   - io.github.onimaimai…ScriptSupport 等辅助类随同一个 loader 加载，类空间一致
 *
 * 然后挂钩 m6.h2#h(String)：宿主读库时用它把 key 翻译成 Class，再交给 Gson。
 * 对模块自己的两个 key 返回重定义后的类，其余交还宿主。
 *
 * 注意：宿主的类名在运行时才解密，所以这里必须等 m6.h2 加载后再挂钩（见 HyperAutoTaskModule#installWhenLoaded）。
 */
object ScriptItemHook {
    const val RESULT_KEY = "key_hat_script_result_item"
    const val CONDITION_KEY = "key_hat_script_condition_item"

    private const val ITEM_PKG = "io.github.onimaimai.hyperautotask.hook.autotask.item"
    const val RESULT_CLASS = "$ITEM_PKG.ScriptResultItem"
    const val CONDITION_CLASS = "$ITEM_PKG.ScriptConditionItem"
    const val SUPPORT_CLASS = "$ITEM_PKG.ScriptSupport"

    const val KEY_MAPPER_CLASS = "m6.h2"

    /** 重定义后的 Class，由宿主 loader 树承载；UI 侧 new 实例必须用它们，不能用模块 loader 的同名类。 */
    @Volatile var resultClass: Class<*>? = null
        private set
    @Volatile var conditionClass: Class<*>? = null
        private set

    fun install(hostLoader: ClassLoader, moduleApk: String) {
        if (resultClass != null) return
        val loader = InMemoryDexClassLoader(loadDex(moduleApk), hostLoader)
        val r = Class.forName(RESULT_CLASS, true, loader)
        val c = Class.forName(CONDITION_CLASS, true, loader)
        resultClass = r
        conditionClass = c
        XposedLog.i("script items loaded: result=${r.superclass?.name} condition=${c.superclass?.name}")

        val h2 = Class.forName(KEY_MAPPER_CLASS, false, hostLoader)
        XposedBridge.hookAllMethods(
            h2, "h",
            object : XC_MethodHook() {
                override fun beforeHookedMethod(param: MethodHookParam) {
                    val key = param.args[0] as? String ?: return
                    when (key) {
                        RESULT_KEY -> param.result = resultClass
                        CONDITION_KEY -> param.result = conditionClass
                    }
                }
            },
        )
        XposedLog.i("h2.h hook installed")
    }

    /** UI 侧新建脚本动作实例（用宿主 loader 树里的类），返回 Any 以免模块侧类型泄漏。 */
    fun newResult(cmd: String, label: String): Any {
        val cls = resultClass ?: throw IllegalStateException("script items not loaded")
        val obj = cls.getDeclaredConstructor().newInstance()
        cls.getMethod("setCmd", String::class.java).invoke(obj, cmd)
        setLabel(cls, obj, label)
        return obj
    }

    fun newCondition(expr: String, label: String): Any {
        val cls = conditionClass ?: throw IllegalStateException("script items not loaded")
        val obj = cls.getDeclaredConstructor().newInstance()
        cls.getMethod("setExpr", String::class.java).invoke(obj, expr)
        setLabel(cls, obj, label)
        return obj
    }

    private fun setLabel(cls: Class<*>, obj: Any, label: String) {
        runCatching { cls.getDeclaredField("label").apply { isAccessible = true }.set(obj, label) }
    }

    /** 从模块 APK 里取出 classes.dex。 */
    private fun loadDex(apkPath: String): ByteBuffer {
        ZipFile(apkPath).use { zip ->
            val e = zip.getEntry("classes.dex") ?: throw IllegalStateException("classes.dex missing in $apkPath")
            val bytes = zip.getInputStream(e).use { it.readBytes() }
            return ByteBuffer.wrap(bytes)
        }
    }
}
