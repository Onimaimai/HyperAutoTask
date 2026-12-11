package io.github.onimaimai.hyperautotask.hook.autotask

import dalvik.system.InMemoryDexClassLoader
import de.robv.android.xposed.XC_MethodHook
import de.robv.android.xposed.XposedBridge
import io.github.onimaimai.hyperautotask.util.XposedLog
import java.nio.ByteBuffer
import java.util.zip.ZipFile

/**
 * 把模块新增的触发条件类注入宿主。
 *
 * 为什么要重定义：这些类编译时继承的是 src/stub 里的 TaskItem 桩，桩不打包进 APK，
 * 模块自己的 ClassLoader 根本加载不了（父类缺失）。用
 * InMemoryDexClassLoader(模块 dex, parent = 宿主 loader) 再加载一遍，
 * com.miui.autotask.taskitem.TaskItem 就从宿主解析，父类正确。
 *
 * 然后挂钩 m6.h2#h(String)：宿主读库时用它把 key 翻译成 Class 再交给 Gson。
 */
object HostItemHook {
    const val SCREEN_ON_KEY = "key_hat_screen_on_condition"
    const val SCREEN_OFF_KEY = "key_hat_screen_off_condition"
    const val UNLOCK_KEY = "key_hat_unlock_condition"
    const val BATTERY_KEY = "key_hat_battery_condition"
    const val CHARGE_ON_KEY = "key_hat_charge_on_condition"
    const val CHARGE_OFF_KEY = "key_hat_charge_off_condition"
    const val HEADSET_IN_KEY = "key_hat_headset_in_condition"
    const val HEADSET_OUT_KEY = "key_hat_headset_out_condition"
    const val WIFI_ON_KEY = "key_hat_wifi_on_condition"
    const val WIFI_OFF_KEY = "key_hat_wifi_off_condition"
    const val AIRPLANE_ON_KEY = "key_hat_airplane_on_condition"
    const val AIRPLANE_OFF_KEY = "key_hat_airplane_off_condition"

    val ALL_KEYS = listOf(
        SCREEN_ON_KEY, SCREEN_OFF_KEY, UNLOCK_KEY, BATTERY_KEY,
        CHARGE_ON_KEY, CHARGE_OFF_KEY, HEADSET_IN_KEY, HEADSET_OUT_KEY,
        WIFI_ON_KEY, WIFI_OFF_KEY, AIRPLANE_ON_KEY, AIRPLANE_OFF_KEY,
    )

    private const val PKG = "io.github.onimaimai.hyperautotask.hook.autotask.item"

    private val keyToClass = linkedMapOf<String, String>(
        SCREEN_ON_KEY to "$PKG.ScreenOnCondition",
        SCREEN_OFF_KEY to "$PKG.ScreenOffCondition",
        UNLOCK_KEY to "$PKG.UnlockCondition",
        BATTERY_KEY to "$PKG.BatteryLevelCondition",
        CHARGE_ON_KEY to "$PKG.ChargeOnCondition",
        CHARGE_OFF_KEY to "$PKG.ChargeOffCondition",
        HEADSET_IN_KEY to "$PKG.HeadsetInCondition",
        HEADSET_OUT_KEY to "$PKG.HeadsetOutCondition",
        WIFI_ON_KEY to "$PKG.WifiOnCondition",
        WIFI_OFF_KEY to "$PKG.WifiOffCondition",
        AIRPLANE_ON_KEY to "$PKG.AirplaneOnCondition",
        AIRPLANE_OFF_KEY to "$PKG.AirplaneOffCondition",
    )

    /** key → 重定义后的 Class（挂在宿主 loader 树下）。 */
    @Volatile
    private var loaded: Map<String, Class<*>> = emptyMap()

    fun isReady(): Boolean = loaded.isNotEmpty()

    fun classOf(key: String): Class<*>? = loaded[key]

    fun install(hostLoader: ClassLoader, moduleApk: String) {
        if (loaded.isNotEmpty()) return
        val loader = InMemoryDexClassLoader(loadDex(moduleApk), hostLoader)
        val map = LinkedHashMap<String, Class<*>>()
        for ((key, name) in keyToClass) {
            map[key] = Class.forName(name, true, loader)
        }
        loaded = map
        XposedLog.i("trigger conditions loaded: ${map.mapValues { it.value.superclass?.name }}")

        val mapper = runCatching { Class.forName("m6.h2", false, hostLoader) }.getOrNull() ?: return
        XposedBridge.hookAllMethods(
            mapper, "h",
            object : XC_MethodHook() {
                override fun beforeHookedMethod(param: MethodHookParam) {
                    val key = param.args.getOrNull(0) as? String ?: return
                    val cls = loaded[key] ?: return
                    param.result = cls
                }
            },
        )
        XposedLog.i("h2.h hook installed (trigger conditions)")
    }

    /** 新建一个条件实例（UI 侧用，必须用宿主 loader 树里的类）。未就绪返回 null，不抛异常。 */
    fun newCondition(key: String): Any? =
        runCatching { loaded[key]?.getDeclaredConstructor()?.newInstance() }.getOrNull()

    private fun loadDex(apkPath: String): ByteBuffer {
        ZipFile(apkPath).use { zip ->
            val e = zip.getEntry("classes.dex") ?: throw IllegalStateException("classes.dex missing in $apkPath")
            val bytes = zip.getInputStream(e).use { it.readBytes() }
            return ByteBuffer.wrap(bytes)
        }
    }
}
