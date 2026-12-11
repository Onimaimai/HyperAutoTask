package io.github.onimaimai.hyperautotask.hook.autotask

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Build
import de.robv.android.xposed.XposedHelpers
import io.github.onimaimai.hyperautotask.util.XposedLog

/**
 * 让模块新增的触发条件真正「独立触发」。
 *
 * 宿主引擎只在原生条件被系统事件唤醒时才会评估任务（h6.m 的条件注册是 key 的硬编码 switch，
 * 模块没法往里加分支）。所以在 :remote 进程里，模块自己监听系统广播：
 *   屏幕点亮 / 屏幕熄灭 / 解锁 / 电量变化 / 接拔电源 / 耳机插拔 / Wi-Fi 连接断开 / 飞行模式
 * 命中后用 h6.m#c0(uuid, false) 唤醒宿主引擎——这正是原生条件满足时的入口。
 * 引擎随后照常执行 i1() 逐条评估任务的「与」条件，所以模块条件的 m() 必须返回真实状态。
 */
object TriggerBridge {
    private const val ENGINE_CLASS = "h6.m"
    private const val ENGINE_FIELD_TASKS = "q"

    /** Android 没给 Wi-Fi 状态变化提供常量（WifiManager 里的值），这里直接用字符串。 */
    private const val ACTION_WIFI_NETWORK_STATE = "android.net.wifi.STATE_CHANGE"

    /** 同一任务同一条件的去抖窗口（宿主自己还有 20 秒 5 次的防抖）。 */
    private const val DEBOUNCE_MS = 3_000L

    private data class Kind(val key: String, val action: String, val label: String)

    private val KINDS = listOf(
        Kind(HostItemHook.SCREEN_ON_KEY, Intent.ACTION_SCREEN_ON, "屏幕点亮"),
        Kind(HostItemHook.SCREEN_OFF_KEY, Intent.ACTION_SCREEN_OFF, "屏幕熄灭"),
        Kind(HostItemHook.UNLOCK_KEY, Intent.ACTION_USER_PRESENT, "解锁屏幕"),
        Kind(HostItemHook.BATTERY_KEY, Intent.ACTION_BATTERY_CHANGED, "电量变化"),
        Kind(HostItemHook.CHARGE_ON_KEY, Intent.ACTION_POWER_CONNECTED, "接通电源"),
        Kind(HostItemHook.CHARGE_OFF_KEY, Intent.ACTION_POWER_DISCONNECTED, "拔掉电源"),
        Kind(HostItemHook.HEADSET_IN_KEY, Intent.ACTION_HEADSET_PLUG, "耳机插入"),
        Kind(HostItemHook.HEADSET_OUT_KEY, Intent.ACTION_HEADSET_PLUG, "耳机拔出"),
        Kind(HostItemHook.WIFI_ON_KEY, ACTION_WIFI_NETWORK_STATE, "连接 Wi-Fi"),
        Kind(HostItemHook.WIFI_OFF_KEY, ACTION_WIFI_NETWORK_STATE, "断开 Wi-Fi"),
        Kind(HostItemHook.AIRPLANE_ON_KEY, Intent.ACTION_AIRPLANE_MODE_CHANGED, "开启飞行模式"),
        Kind(HostItemHook.AIRPLANE_OFF_KEY, Intent.ACTION_AIRPLANE_MODE_CHANGED, "退出飞行模式"),
    )

    /** 每个广播对应哪些条件 key，同一个广播挂多个条件（例如耳机插拔、Wi-Fi 连断）。 */
    private val keysByAction: Map<String, List<String>> = KINDS.groupBy { it.action }
        .mapValues { entry -> entry.value.map { it.key } }

    private val lastTrigger = HashMap<String, Long>()
    private var registered = false

    @Volatile private var engineClass: Class<*>? = null

    /** 在 :remote 进程的 Application 上注册监听。引擎类加载后由 HyperAutoTaskModule 调用。 */
    fun install(ctx: Context, loader: ClassLoader) {
        engineClass = runCatching { Class.forName(ENGINE_CLASS, false, loader) }.getOrNull()
        if (engineClass == null) {
            XposedLog.w("engine class not found, trigger bridge skipped")
            return
        }
        if (registered) return
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context?, intent: Intent?) {
                val action = intent?.action ?: return
                val keys = keysByAction[action] ?: return
                XposedLog.i("trigger event: $action")
                runCatching { sweep(action, keys.toSet()) }
                    .onFailure { XposedLog.e("trigger sweep failed", it) }
            }
        }
        val filter = IntentFilter().apply { KINDS.forEach { addAction(it.action) } }
        val ok = runCatching {
            if (Build.VERSION.SDK_INT >= 33) {
                // 系统广播用 NOT_EXPORTED 即可收到（值 4 == Context.RECEIVER_NOT_EXPORTED）
                ctx.registerReceiver(receiver, filter, 4)
            } else {
                @Suppress("UnspecifiedRegisterReceiverFlag")
                ctx.registerReceiver(receiver, filter)
            }
        }.isSuccess
        registered = ok
        XposedLog.i("trigger bridge ${if (ok) "installed" else "register failed"}: ${KINDS.map { it.label }}")
    }

    /** 某个系统事件发生后，找出「带这个条件且此刻成立」的任务，唤醒引擎。 */
    private fun sweep(action: String, keys: Set<String>) {
        val engine = engineInstance() ?: return
        val tasks = runCatching { XposedHelpers.getObjectField(engine, ENGINE_FIELD_TASKS) }.getOrNull()
            as? Map<*, *> ?: return
        var fired = 0
        for (bean in tasks.values.toList()) {
            if (bean == null) continue
            if (runCatching { XposedHelpers.callMethod(bean, "o") as? Boolean }.getOrNull() != true) continue
            val uuid = runCatching { XposedHelpers.callMethod(bean, "n") as? String }.getOrNull() ?: continue
            @Suppress("UNCHECKED_CAST")
            val conditions = runCatching { XposedHelpers.callMethod(bean, "b") as? List<Any?> }.getOrNull()
                ?: continue
            val hit = conditions.any { cond ->
                cond != null && keyOf(cond) in keys &&
                    runCatching { XposedHelpers.callMethod(cond, "m") as? Boolean }.getOrNull() == true
            }
            if (!hit) continue
            if (!debounce(uuid, action)) continue
            runCatching { XposedHelpers.callMethod(engine, "c0", uuid, false) }
                .onFailure { XposedLog.e("wake engine failed for $uuid", it) }
            fired++
        }
        if (fired > 0) XposedLog.i("$action -> woke $fired task(s)")
    }

    private fun keyOf(item: Any): String? =
        runCatching { XposedHelpers.callMethod(item, "e") as? String }.getOrNull()

    private fun debounce(uuid: String, action: String): Boolean {
        val id = "$uuid|$action"
        val now = System.currentTimeMillis()
        synchronized(lastTrigger) {
            val last = lastTrigger[id] ?: 0L
            if (now - last < DEBOUNCE_MS) return false
            lastTrigger[id] = now
            return true
        }
    }

    private fun engineInstance(): Any? = runCatching {
        engineClass?.getMethod("F0")?.invoke(null)
    }.getOrNull()
}
