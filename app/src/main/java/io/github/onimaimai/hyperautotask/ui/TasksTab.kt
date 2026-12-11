package io.github.onimaimai.hyperautotask.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Inbox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import top.yukonga.miuix.kmp.basic.Button
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.CardDefaults
import top.yukonga.miuix.kmp.basic.HorizontalDivider
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.SmallTitle
import top.yukonga.miuix.kmp.basic.Switch
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.overlay.OverlayDialog
import top.yukonga.miuix.kmp.theme.MiuixTheme

/**
 * 「任务」页：自动任务列表，可启停、手动运行、查看详情。
 * 下拉刷新由外层 [MainScreen] 统一承载，这里通过 [refreshing] / [reload] 与之联动。
 */
@Composable
fun TasksTab(
    state: DashboardState,
    refreshing: Boolean,
    onRefreshingChange: (Boolean) -> Unit,
    reloadSignal: Int = 0,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val colors = MiuixTheme.colorScheme

    var loaded by remember { mutableStateOf(false) }
    var loadError by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var tasks by remember { mutableStateOf<List<TaskSummary>>(emptyList()) }
    var detail by remember { mutableStateOf<TaskSummary?>(null) }
    val active = state.rootGranted && state.active

    fun reload() {
        onRefreshingChange(true)
        scope.launch {
            val result = withContext(Dispatchers.IO) { runCatching { DashboardLoader.loadTasks(context) } }
            result.onSuccess { tasks = it; loadError = false }.onFailure { loadError = true }
            loaded = true
            onRefreshingChange(false)
        }
    }

    // 模块状态读出来之后再取任务；每次回到激活状态时也重新读一次
    LaunchedEffect(active) { if (active) reload() }
    // 外层下拉刷新通过递增的信号触发重读；信号为 0 的首次组合已由上面那条处理
    LaunchedEffect(reloadSignal) { if (active && reloadSignal > 0) reload() }

    fun send(cmd: String, uuid: String, verb: String) {
        busy = true
        scope.launch {
            val result = withContext(Dispatchers.IO) { runCatching { DashboardLoader.sendTaskCommand(cmd, uuid) } }
            val r = result.getOrNull()
            message = when {
                result.isFailure -> "${verb}失败：${result.exceptionOrNull()?.message ?: "指令写入出错"}"
                r?.consumed == true -> "已发送${verb}指令，宿主已接收"
                r?.written == true -> "指令已写入，但宿主未接收（模块是否已注入？）"
                else -> "${verb}失败：无法写入指令文件"
            }
            busy = false
            if (r?.consumed == true) delay(600)
            reload()
        }
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 12.dp, end = 12.dp, top = 8.dp, bottom = 24.dp),
    ) {
        if (!loaded || state.loading) {
            item { Hint(text = "正在读取任务…") }
            return@LazyColumn
        }
        if (!state.rootGranted) {
            item { WarningCard(text = "未获得 Root 授权，无法读取自动任务。请在超级权限中允许本应用使用 Root。") }
            return@LazyColumn
        }
        if (!state.active) {
            item { EmptyTasks(text = "模块尚未加载到安全服务进程，激活后才能读取与操作任务。") }
            return@LazyColumn
        }

        item { SmallTitle(text = if (tasks.isEmpty()) "自动任务" else "自动任务 · ${tasks.size} 个") }
        if (loadError) {
            item { WarningCard(text = "读取任务数据库失败，请下拉重试。") }
        } else if (tasks.isEmpty() && !refreshing) {
            item { EmptyTasks(text = "还没有自动任务，可回到「记录」页点「打开自动任务」新建。") }
        }
        items(tasks, key = { it.id }) { task ->
            TaskCard(
                task = task,
                busy = busy,
                canOperate = active,
                onToggle = { on -> send(if (on) "enable" else "disable", task.uuid, if (on) "启用" else "停用") },
                onRun = { send("run", task.uuid, "运行") },
                onDetail = { detail = task },
            )
        }
        if (message.isNotBlank()) {
            item { Hint(text = message) }
        }
    }

    val current = detail
    if (current != null) {
        OverlayDialog(
            show = true,
            title = current.title,
            summary = buildString {
                append(if (current.enabled) "已启用" else "已停用")
                append(" · ").append(current.stateLabel)
                if (current.needReset) append(" · 支持重置")
            },
            onDismissRequest = { detail = null },
        ) {
            Column(modifier = Modifier.fillMaxWidth()) {
                SmallTitle(text = "条件", modifier = Modifier.padding(top = 4.dp))
                ItemList(current.conditions, "无条件")
                if (current.exitConditions.isNotEmpty()) {
                    SmallTitle(text = "退出条件")
                    ItemList(current.exitConditions, "无条件")
                }
                SmallTitle(text = "动作")
                ItemList(current.actions, "无动作")
                Spacer(modifier = Modifier.height(12.dp))
                Button(
                    onClick = {
                        detail = null
                        send("run", current.uuid, "运行")
                    },
                    modifier = Modifier.fillMaxWidth(),
                    enabled = active && !busy,
                    colors = ButtonDefaults.buttonColorsPrimary(),
                ) { Text(text = "立即运行", fontSize = 14.sp) }
            }
        }
    }
}

@Composable
private fun ItemList(items: List<TaskItemInfo>, emptyText: String) {
    if (items.isEmpty()) {
        Hint(text = emptyText, modifier = Modifier.padding(start = 16.dp, top = 4.dp, bottom = 4.dp))
    }
    for (item in items) ItemRow(item)
}

@Composable
private fun TaskCard(
    task: TaskSummary,
    busy: Boolean,
    canOperate: Boolean,
    onToggle: (Boolean) -> Unit,
    onRun: () -> Unit,
    onDetail: () -> Unit,
) {
    val colors = MiuixTheme.colorScheme
    val condition = task.conditions.ifEmpty { task.exitConditions }.joinToString("、") { it.label }.ifBlank { "无条件" }
    val action = task.actions.joinToString("、") { it.label }.ifBlank { "无动作" }
    Card(
        modifier = Modifier.padding(top = 8.dp),
        insideMargin = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
        onClick = onDetail,
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = task.title,
                fontSize = MiuixTheme.textStyles.headline1.fontSize,
                fontWeight = FontWeight.Medium,
                color = colors.onSurface,
                modifier = Modifier.weight(1f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(modifier = Modifier.width(8.dp))
            Switch(checked = task.enabled, onCheckedChange = onToggle, enabled = canOperate && !busy)
        }
        Spacer(modifier = Modifier.height(4.dp))
        Text(
            text = "$condition › $action",
            fontSize = MiuixTheme.textStyles.body2.fontSize,
            color = colors.onSurfaceVariantSummary,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
        if (task.state != 0) {
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = "状态：${task.stateLabel}",
                fontSize = MiuixTheme.textStyles.footnote1.fontSize,
                color = colors.primary,
            )
        }
        HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp))
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
            TextButton(
                text = "运行",
                onClick = onRun,
                enabled = canOperate && !busy,
                colors = ButtonDefaults.textButtonColorsPrimary(),
            )
            Spacer(modifier = Modifier.width(8.dp))
            TextButton(text = "详情", onClick = onDetail, enabled = canOperate)
        }
    }
}

@Composable
private fun ItemRow(item: TaskItemInfo) {
    val colors = MiuixTheme.colorScheme
    Card(
        modifier = Modifier.padding(bottom = 8.dp),
        insideMargin = PaddingValues(horizontal = 16.dp, vertical = 10.dp),
        colors = CardDefaults.defaultColors(color = colors.surfaceContainerHigh),
    ) {
        Text(
            text = item.label,
            fontSize = MiuixTheme.textStyles.body1.fontSize,
            fontWeight = FontWeight.Medium,
            color = colors.onSurface,
        )
        val pretty = prettyJson(item.json)
        if (pretty.isNotBlank() && pretty != "{}") {
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = pretty,
                fontSize = MiuixTheme.textStyles.footnote1.fontSize,
                color = colors.onSurfaceVariantSummary,
                maxLines = 4,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun Hint(text: String, modifier: Modifier = Modifier) {
    Text(
        text = text,
        fontSize = MiuixTheme.textStyles.body2.fontSize,
        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
        modifier = modifier.padding(vertical = 12.dp),
    )
}

/** 原始载荷尽量缩进展示；不是合法 JSON 时原样返回。 */
private fun prettyJson(json: String): String = runCatching { JSONObject(json).toString(2) }.getOrDefault(json)

@Composable
private fun EmptyTasks(text: String) {
    val colors = MiuixTheme.colorScheme
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 36.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Icon(
            imageVector = Icons.Rounded.Inbox,
            contentDescription = null,
            tint = colors.disabledOnSurface,
            modifier = Modifier.size(48.dp),
        )
        Spacer(modifier = Modifier.height(12.dp))
        Text(
            text = text,
            fontSize = MiuixTheme.textStyles.body2.fontSize,
            color = colors.onSurfaceVariantSummary,
            textAlign = TextAlign.Center,
        )
    }
}
