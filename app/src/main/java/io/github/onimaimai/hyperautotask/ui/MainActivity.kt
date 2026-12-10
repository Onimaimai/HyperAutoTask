package io.github.onimaimai.hyperautotask.ui

import android.os.Bundle
import android.widget.Button
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import io.github.onimaimai.hyperautotask.R
import io.github.onimaimai.hyperautotask.hook.autotask.TraceStore
import io.github.onimaimai.hyperautotask.util.HostPaths
import io.github.onimaimai.hyperautotask.util.RootShell
import io.github.onimaimai.hyperautotask.util.ModuleStatus
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class MainActivity : AppCompatActivity() {
    private lateinit var statusView: TextView
    private lateinit var logView: TextView
    private val timeFmt = SimpleDateFormat("MM-dd HH:mm:ss", Locale.getDefault())

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)
        setSupportActionBar(findViewById(R.id.toolbar))

        statusView = findViewById(R.id.status)
        logView = findViewById(R.id.log)

        findViewById<Button>(R.id.btn_refresh).setOnClickListener { refresh() }
        findViewById<Button>(R.id.btn_clear).setOnClickListener { clear() }
        findViewById<Button>(R.id.btn_open_host).setOnClickListener { openHost() }
    }

    override fun onResume() {
        super.onResume()
        refresh()
    }

    private fun refresh() {
        val rootOk = RootShell.available()
        statusView.text = buildString {
            append("模块：")
            append(if (ModuleStatus.isActive()) "已激活" else "未激活（在 LSPosed 启用模块并勾选「安全服务」后重启该应用）")
            ModuleStatus.describe().takeIf { it.isNotBlank() }?.let { append('\n').append(it) }
            append('\n')
            append("Root：").append(if (rootOk) "可用" else "不可用（读取日志需要 Root）")
            append('\n')
            append("日志目录：").append(HostPaths.hostDebugLogDir().absolutePath)
        }

        if (!rootOk) {
            logView.text = "需要 Root 权限才能读取宿主日志。"
            return
        }
        val events = RootShell.readTrace()
        logView.text = if (events.isEmpty()) {
            "暂无记录。\n模块激活后触发一次自动任务即可看到事件。"
        } else {
            buildString {
                for (e in events) {
                    append(timeFmt.format(Date(e.time))).append("  [").append(e.type).append("]  ")
                    append(e.detail).append("\n\n")
                }
            }
        }
    }

    private fun clear() {
        RootShell.run("rm -f '${TraceStore.hostTraceFile().absolutePath}'")
        Toast.makeText(this, "已清空", Toast.LENGTH_SHORT).show()
        refresh()
    }

    private fun openHost() {
        val intent = packageManager.getLaunchIntentForPackage("com.miui.securitycenter")
        if (intent != null) {
            startActivity(intent)
        } else {
            Toast.makeText(this, "未找到安全服务", Toast.LENGTH_SHORT).show()
        }
    }
}
