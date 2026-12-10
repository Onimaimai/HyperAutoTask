package io.github.onimaimai.hyperautotask.util

import android.util.Log
import de.robv.android.xposed.XposedBridge

/**
 * 统一日志出口：同时写 Xposed 日志与 logcat。
 * 宿主进程崩溃时，logcat 里能留下最后一条线索。
 */
object XposedLog {
    private const val TAG = "HyperAutoTask"

    fun d(msg: String) {
        XposedBridge.log("[$TAG] $msg")
        Log.d(TAG, msg)
    }

    fun i(msg: String) {
        XposedBridge.log("[$TAG] $msg")
        Log.i(TAG, msg)
    }

    fun w(msg: String) {
        XposedBridge.log("[$TAG] $msg")
        Log.w(TAG, msg)
    }

    fun e(msg: String, t: Throwable? = null) {
        XposedBridge.log("[$TAG] $msg${t?.let { " :: ${it.javaClass.simpleName}: ${it.message}" } ?: ""}")
        Log.e(TAG, msg, t)
    }

    fun e(t: Throwable) {
        XposedBridge.log(t)
        Log.e(TAG, "unhandled", t)
    }
}
