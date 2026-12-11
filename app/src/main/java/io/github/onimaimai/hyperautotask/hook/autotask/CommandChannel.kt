package io.github.onimaimai.hyperautotask.hook.autotask

import android.app.AndroidAppHelper
import android.os.Handler
import android.os.Looper
import de.robv.android.xposed.XposedBridge
import de.robv.android.xposed.XC_MethodHook
import de.robv.android.xposed.XposedHelpers
import io.github.onimaimai.hyperautotask.util.HostInfo
import io.github.onimaimai.hyperautotask.util.XposedLog
import org.json.JSONObject
import java.io.File

/**
 * 指令通道：模块 App 通过 root 把一条 JSON 指令写进宿主的 files/debug_log 目录，
 * 宿主进程里的本模块轮询读取，读到后删除并执行。
 *
 * 这样手动运行、启用、停用都发生在宿主进程内部，直接走引擎自己的入口，
 * 与宿主界面上的操作等价；模块 App 不需要直接改数据库。
 *
 * 指令格式：{"cmd":"run|enable|disable","uuid":"<task_uuid>"}
 */
object CommandChannel {
    private const val FILE_NAME = "hyperautotask_cmd.json"

    /** 超过这个时间的指令视为残留（宿主当时没在运行模块），直接丢弃，避免误执行。 */
    private const val MAX_AGE_MS = 30_000L

    private const val POLL_INTERVAL_MS = 1000L

    private var dbHelperClass: Class<*>? = null

    fun install(engine: Class<*>) {
        assert(engine.name == HostInfo.ENGINE_CLASS)
        installRunTrace(engine)
        val app = AndroidAppHelper.currentApplication()
        val dir = File(app.filesDir, "debug_log").apply { mkdirs() }
        val handler = Handler(Looper.getMainLooper())
        handler.post(object : Runnable {
            override fun run() {
                runCatching { pollOnce(engine, dir) }
                    .onFailure { XposedLog.e("command poll failed", it) }
                handler.postDelayed(this, POLL_INTERVAL_MS)
            }
        })
        XposedLog.i("command channel installed, dir=${dir.absolutePath}")
    }

    private fun pollOnce(engine: Class<*>, dir: File) {
        val file = File(dir, FILE_NAME)
        if (!file.exists()) return
        val modifiedAt = file.lastModified()
        val text = runCatching { file.readText() }.getOrDefault("")
        runCatching { file.delete() }.onFailure { XposedLog.w("command file delete failed: ${it.message}") }
        if (text.isBlank()) return
        if (System.currentTimeMillis() - modifiedAt > MAX_AGE_MS) {
            XposedLog.w("stale command dropped")
            return
        }
        val o = runCatching { JSONObject(text) }.getOrNull() ?: run {
            XposedLog.w("bad command json")
            return
        }
        val cmd = o.optString("cmd")
        val uuid = o.optString("uuid")
        if (uuid.isBlank()) return
        try {
            when (cmd) {
                "run" -> runTask(engine, uuid)
                "enable" -> setEnabled(engine, uuid, true)
                "disable" -> setEnabled(engine, uuid, false)
                else -> XposedLog.w("unknown command: $cmd")
            }
        } catch (t: Throwable) {
            XposedLog.e("command $cmd failed uuid=$uuid", t)
        }
    }

    private var engineClass: Class<*>? = null

    fun installRunTrace(engine: Class<*>) {
        if (engineClass != null) return
        engineClass = engine
        // 引擎每次真正执行动作（n0）时记一条带 uuid 的记录；
        // 宿主自己的 [EXECUTED] 流水不带任务名，按任务查看记录时无法归属。
        XposedBridge.hookAllMethods(
            engine, "n0",
            object : XC_MethodHook() {
                override fun afterHookedMethod(param: MethodHookParam) {
                    if (param.hasThrowable()) return
                    val bean = param.args[0] ?: return
                    TraceStore.record(
                        TraceStore.Event("run", "uuid=${uuidOf(bean)} | 执行「${titleOf(bean)}」"),
                    )
                }
            },
        )
        XposedLog.i("run trace installed")
    }

    private fun manager(engine: Class<*>): Any = XposedHelpers.callStaticMethod(engine, "F0")

    private fun beanOf(mgr: Any, uuid: String): Any? {
        val map = XposedHelpers.getObjectField(mgr, "q") as? Map<*, *> ?: return null
        return map[uuid]
    }

    private fun titleOf(bean: Any): String =
        runCatching { XposedHelpers.callMethod(bean, "m") as? String }.getOrNull() ?: "?"

    private fun uuidOf(bean: Any): String =
        runCatching { XposedHelpers.callMethod(bean, "n") as? String }.getOrNull() ?: ""

    /** 立即执行一次：走引擎的 n0(r)，与触发条件满足时是同一条路径（已处于执行态的任务会被重置）。 */
    private fun runTask(engine: Class<*>, uuid: String) {
        val mgr = manager(engine)
        val bean = beanOf(mgr, uuid) ?: run {
            XposedLog.w("manual run: task not loaded uuid=$uuid")
            return
        }
        XposedLog.i("manual run uuid=$uuid")
        TraceStore.record(TraceStore.Event("manual", "uuid=$uuid | 手动运行「${titleOf(bean)}」"))
        XposedHelpers.callMethod(mgr, "n0", bean)
    }

    /**
     * 启用 / 停用：D(uuid, z) 负责重新注册或注销任务，R0(r) 把开关写回数据库。
     * 只调 D 不写库的话，重启后开关会恢复原状。
     */
    private fun setEnabled(engine: Class<*>, uuid: String, enabled: Boolean) {
        val mgr = manager(engine)
        if (beanOf(mgr, uuid) == null) {
            XposedLog.w("enable=$enabled: task not loaded uuid=$uuid")
            return
        }
        XposedHelpers.callMethod(mgr, "D", uuid, enabled)
        val bean = beanOf(mgr, uuid)
        if (bean != null) {
            val helper = dbHelper(engine)?.let { XposedHelpers.callStaticMethod(it, "o0") }
            if (helper != null) {
                XposedHelpers.callMethod(helper, "R0", bean)
            } else {
                XposedLog.w("db helper unavailable, enable state not persisted")
            }
        }
        XposedLog.i("manual ${if (enabled) "enable" else "disable"} uuid=$uuid")
        TraceStore.record(TraceStore.Event("state", "手动${if (enabled) "启用" else "停用"}任务「${bean?.let(::titleOf) ?: uuid}」"))
    }

    private fun dbHelper(engine: Class<*>): Class<*>? {
        dbHelperClass?.let { return it }
        return runCatching { Class.forName(HostInfo.DB_HELPER_CLASS, false, engine.classLoader) }
            .getOrNull()
            ?.also { dbHelperClass = it }
    }
}
