package io.github.onimaimai.hyperautotask.ui

import android.content.Intent
import android.provider.Settings
import android.net.Uri
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.Extension
import androidx.compose.material.icons.rounded.FactCheck
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.Inbox
import androidx.compose.material.icons.rounded.RestartAlt
import androidx.compose.material.icons.rounded.Route
import androidx.compose.material.icons.rounded.ToggleOn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import io.github.onimaimai.hyperautotask.BuildConfig
import io.github.onimaimai.hyperautotask.hook.autotask.TraceStore
import io.github.onimaimai.hyperautotask.util.HostInfo
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import top.yukonga.miuix.kmp.basic.BasicComponent
import top.yukonga.miuix.kmp.basic.Button
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.CardDefaults
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.HorizontalDivider
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.IconButton
import top.yukonga.miuix.kmp.basic.MiuixScrollBehavior
import top.yukonga.miuix.kmp.basic.PullToRefresh
import top.yukonga.miuix.kmp.basic.Scaffold
import top.yukonga.miuix.kmp.basic.SmallTitle
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.basic.TopAppBar
import top.yukonga.miuix.kmp.overlay.OverlayDialog
import top.yukonga.miuix.kmp.preference.ArrowPreference
import top.yukonga.miuix.kmp.theme.MiuixTheme
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private const val REPO_URL = "https://github.com/Onimaimai/HyperAutoTask"

@Composable
fun MainScreen() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val colors = MiuixTheme.colorScheme

    var state by remember { mutableStateOf(DashboardState()) }
    var refreshing by remember { mutableStateOf(false) }
    var showClearDialog by remember { mutableStateOf(false) }
    var showRestartDialog by remember { mutableStateOf(false) }
    val scrollBehavior = MiuixScrollBehavior()

    fun toast(msg: String) = Toast.makeText(context.applicationContext, msg, Toast.LENGTH_SHORT).show()

    fun reload() {
        scope.launch {
            val next = withContext(Dispatchers.IO) { runCatching { DashboardLoader.load(context) }.getOrNull() }
            if (next != null) state = next
            refreshing = false
        }
    }

    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { reload() }

    /** 自动任务管理页未导出，普通 App 身份拉不起（实测 SecurityException），走 root 启动；失败时退回应用详情页。 */
    fun openHost() {
        scope.launch {
            val ok = withContext(Dispatchers.IO) { DashboardLoader.openAutoTask() }
            if (!ok) {
                runCatching {
                    context.startActivity(
                        Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${HostInfo.SECURITY_CENTER}")),
                    )
                }.onFailure { toast("未找到自动任务页面") }
            }
        }
    }

    fun openRepo() {
        runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(REPO_URL))) }
            .onFailure { toast("未找到可打开链接的应用") }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = "HyperAutoTask",
                scrollBehavior = scrollBehavior,
                actions = {
                    IconButton(onClick = { refreshing = true; reload() }) {
                        Icon(imageVector = Icons.Rounded.RestartAlt, contentDescription = "刷新")
                    }
                },
            )
        },
    ) { innerPadding ->
        PullToRefresh(
            isRefreshing = refreshing,
            onRefresh = { refreshing = true; reload() },
            modifier = Modifier
                .fillMaxSize()
                .padding(top = innerPadding.calculateTopPadding())
                .nestedScroll(scrollBehavior.nestedScrollConnection),
        ) {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(start = 12.dp, end = 12.dp, top = 8.dp, bottom = 24.dp),
            ) {
                item { StatusCard(state) }

                item {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 12.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Button(
                            onClick = { openHost() },
                            modifier = Modifier.weight(1f),
                            colors = ButtonDefaults.buttonColorsPrimary(),
                        ) { Text(text = "打开自动任务", fontSize = 14.sp) }
                        Button(
                            onClick = { refreshing = true; reload() },
                            modifier = Modifier.weight(1f),
                        ) { Text(text = "刷新记录", fontSize = 14.sp) }
                    }
                }

                if (state.rootGranted && !state.active) {
                    item { InactiveGuideCard(onRestartRequest = { showRestartDialog = true }) }
                }
                if (state.rootGranted && state.active && !state.hostSupported) {
                    item { WarningCard(text = "当前安全服务版本 ${state.hostVersion} 低于已适配范围，hook 可能未生效。") }
                }
                if (!state.rootGranted && !state.loading) {
                    item { WarningCard(text = "未获得 Root 授权，无法读取模块状态与执行记录。请在超级权限中允许本应用使用 Root。") }
                }

                item {
                    SmallTitle(
                        text = if (state.events.isEmpty()) "执行记录" else "执行记录 · ${state.events.size} 条",
                        modifier = Modifier.padding(top = 12.dp),
                    )
                }

                if (state.events.isEmpty()) {
                    item { EmptyRecords(state) }
                } else {
                    items(state.events, key = { "${it.time}-${it.detail.hashCode()}" }) { event ->
                        EventCard(event)
                    }
                }

                item {
                    SmallTitle(text = "关于", modifier = Modifier.padding(top = 12.dp))
                    Card(modifier = Modifier.padding(bottom = 8.dp), insideMargin = PaddingValues(16.dp)) {
                        BasicComponent(
                            title = "版本",
                            summary = "${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE}) · GPL-3.0",
                            endActions = {
                                Icon(
                                    imageVector = Icons.AutoMirrored.Rounded.OpenInNew,
                                    contentDescription = null,
                                    tint = MiuixTheme.colorScheme.onSurfaceVariantActions,
                                )
                            },
                            onClick = { openRepo() },
                        )
                        HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp))
                        ArrowPreference(title = "开源仓库", summary = REPO_URL.removePrefix("https://"), onClick = { openRepo() })
                        HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp))
                        BasicComponent(title = "作用域", summary = HostInfo.SECURITY_CENTER, onClick = { openHost() })
                        HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp))
                        BasicComponent(
                            title = "记录文件",
                            summary = state.tracePath.ifBlank { HostInfo.SECURITY_CENTER },
                        )
                    }
                }
            }
        }
    }

    OverlayDialog(
        show = showClearDialog,
        title = "清空执行记录？",
        summary = "将删除已捕获的全部记录，此操作不可恢复。",
        onDismissRequest = { showClearDialog = false },
    ) {
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
            TextButton(text = "取消", onClick = { showClearDialog = false })
            Spacer(modifier = Modifier.width(8.dp))
            TextButton(
                text = "清空",
                colors = ButtonDefaults.textButtonColorsPrimary(),
                onClick = {
                    showClearDialog = false
                    scope.launch {
                        val ok = withContext(Dispatchers.IO) { DashboardLoader.clearTrace() }
                        toast(if (ok) "已清空" else "清空失败")
                        reload()
                    }
                },
            )
        }
    }

    OverlayDialog(
        show = showRestartDialog,
        title = "重启安全服务？",
        summary = "模块启用后需重启宿主进程才会加载。安全服务会短暂停止并在需要时自动恢复，期间可能影响骚扰拦截、省电等功能。",
        onDismissRequest = { showRestartDialog = false },
    ) {
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
            TextButton(text = "取消", onClick = { showRestartDialog = false })
            Spacer(modifier = Modifier.width(8.dp))
            TextButton(
                text = "重启",
                colors = ButtonDefaults.textButtonColorsPrimary(),
                onClick = {
                    showRestartDialog = false
                    scope.launch {
                        val ok = withContext(Dispatchers.IO) { DashboardLoader.restartHost() }
                        toast(if (ok) "安全服务已停止，稍后自动恢复" else "操作失败")
                    }
                },
            )
        }
    }
}

@Composable
private fun Pill(text: String, container: Color, content: Color) {
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(50))
            .background(container)
            .padding(horizontal = 10.dp, vertical = 4.dp),
    ) {
        Text(text = text, fontSize = 13.sp, fontWeight = FontWeight.Medium, color = content)
    }
}

@Composable
private fun IconBox(icon: ImageVector, container: Color, content: Color, size: Int = 40) {
    Box(
        modifier = Modifier
            .size(size.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(container),
        contentAlignment = Alignment.Center,
    ) {
        Icon(imageVector = icon, contentDescription = null, tint = content, modifier = Modifier.size((size * 0.55).dp))
    }
}

@Composable
private fun StatusCard(state: DashboardState) {
    val colors = MiuixTheme.colorScheme
    val active = state.rootGranted && state.active
    val timeFmt = remember { SimpleDateFormat("MM-dd HH:mm", Locale.getDefault()) }
    val statusSummary = when {
        state.loading -> "正在读取…"
        !state.rootGranted -> "需要 Root 权限才能读取模块状态"
        active -> buildString {
            append("已注入安全服务")
            if (state.hostVersion.isNotBlank()) append(" · 宿主 ").append(state.hostVersion)
            if (state.activeAt > 0) append(" · ").append(timeFmt.format(Date(state.activeAt)))
        }
        else -> "尚未加载到安全服务进程中"
    }

    Card(modifier = Modifier.padding(top = 4.dp), insideMargin = PaddingValues(16.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconBox(
                icon = Icons.Rounded.Extension,
                container = if (active) colors.primaryContainer else colors.surfaceContainerHigh,
                content = if (active) colors.onPrimaryContainer else colors.onSurfaceVariantActions,
                size = 44,
            )
            Spacer(modifier = Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(text = "模块状态", fontSize = MiuixTheme.textStyles.headline1.fontSize, fontWeight = FontWeight.Medium)
                Spacer(modifier = Modifier.height(2.dp))
                Text(text = statusSummary, fontSize = MiuixTheme.textStyles.body2.fontSize, color = colors.onSurfaceVariantSummary)
            }
            Spacer(modifier = Modifier.width(8.dp))
            Pill(
                text = when {
                    state.loading -> "读取中"
                    !state.rootGranted -> "无 Root"
                    active -> "已激活"
                    else -> "未激活"
                },
                container = if (active) colors.primaryContainer else colors.surfaceContainerHigh,
                content = if (active) colors.onPrimaryContainer else colors.onSurfaceVariantActions,
            )
        }
        Spacer(modifier = Modifier.height(12.dp))
        HorizontalDivider()
        Spacer(modifier = Modifier.height(8.dp))
        InfoRow(label = "Root 权限", value = if (state.rootGranted) "已授权" else "未授权")
        InfoRow(label = "安全服务", value = state.hostVersion.ifBlank { "未检测到" })
        InfoRow(label = "今日记录", value = state.events.count { isToday(it.time) }.toString() + " 条", last = true)
    }
}

@Composable
private fun InfoRow(label: String, value: String, last: Boolean = false) {
    val colors = MiuixTheme.colorScheme
    Row(modifier = Modifier.padding(vertical = 6.dp)) {
        Text(text = label, fontSize = MiuixTheme.textStyles.body2.fontSize, color = colors.onSurfaceVariantSummary, modifier = Modifier.weight(1f))
        Text(text = value, fontSize = MiuixTheme.textStyles.body2.fontSize, color = colors.onSurface)
    }
    if (!last) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(0.5.dp)
                .background(colors.surfaceContainerHigh),
        )
    }
}

@Composable
private fun InactiveGuideCard(onRestartRequest: () -> Unit) {
    val colors = MiuixTheme.colorScheme
    Card(modifier = Modifier.padding(top = 12.dp), insideMargin = PaddingValues(16.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconBox(icon = Icons.Rounded.ErrorOutline, container = colors.errorContainer, content = colors.onErrorContainer, size = 36)
            Spacer(modifier = Modifier.width(12.dp))
            Text(
                text = "模块未激活",
                fontSize = MiuixTheme.textStyles.headline1.fontSize,
                fontWeight = FontWeight.Medium,
                color = colors.onErrorContainer,
            )
        }
        Spacer(modifier = Modifier.height(10.dp))
        GuideStep(index = 1, text = "在 LSPosed 的「模块」页启用 HyperAutoTask")
        GuideStep(index = 2, text = "在模块作用域中勾选「安全服务」")
        GuideStep(index = 3, text = "重启安全服务，或直接重启手机")
        Spacer(modifier = Modifier.height(8.dp))
        Button(onClick = onRestartRequest, modifier = Modifier.fillMaxWidth(), colors = ButtonDefaults.buttonColorsPrimary()) {
            Icon(imageVector = Icons.Rounded.RestartAlt, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(modifier = Modifier.width(6.dp))
            Text(text = "重启安全服务", fontSize = 14.sp)
        }
    }
}

@Composable
private fun GuideStep(index: Int, text: String) {
    val colors = MiuixTheme.colorScheme
    Row(modifier = Modifier.padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(
            modifier = Modifier
                .size(20.dp)
                .clip(RoundedCornerShape(50))
                .background(colors.onSurfaceVariantSummary),
            contentAlignment = Alignment.Center,
        ) {
            Text(text = index.toString(), fontSize = 12.sp, color = colors.surface, fontWeight = FontWeight.Medium)
        }
        Spacer(modifier = Modifier.width(10.dp))
        Text(text = text, fontSize = MiuixTheme.textStyles.body2.fontSize, color = colors.onSurface)
    }
}

@Composable
private fun WarningCard(text: String) {
    val colors = MiuixTheme.colorScheme
    Card(modifier = Modifier.padding(top = 12.dp), insideMargin = PaddingValues(16.dp), colors = CardDefaults.defaultColors(color = colors.errorContainer, contentColor = colors.onErrorContainer)) {
        Text(text = text, fontSize = MiuixTheme.textStyles.body2.fontSize, color = colors.onErrorContainer)
    }
}

@Composable
private fun EmptyRecords(state: DashboardState) {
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
            text = if (state.active) "暂无记录" else "模块激活后触发一次自动任务即可看到记录",
            fontSize = MiuixTheme.textStyles.body2.fontSize,
            color = colors.onSurfaceVariantSummary,
            textAlign = TextAlign.Center,
        )
    }
}

private data class EventStyle(val label: String, val icon: ImageVector, val container: Color, val content: Color)

@Composable
private fun styleOf(type: String): EventStyle {
    val c = MiuixTheme.colorScheme
    return when (type) {
        "execute" -> EventStyle("已执行", Icons.Rounded.Bolt, c.primaryContainer, c.onPrimaryContainer)
        "check" -> EventStyle("条件检查", Icons.Rounded.FactCheck, c.secondaryContainer, c.onSecondaryContainer)
        "state" -> EventStyle("状态变更", Icons.Rounded.ToggleOn, c.tertiaryContainer, c.onTertiaryContainer)
        else -> EventStyle("流程", Icons.Rounded.Route, c.surfaceContainerHigh, c.onSurfaceContainerVariant)
    }
}

/** 把宿主流水行拆成结构化字段。格式（安全服务 13.6.5）：
 *  [CHECK] uuid=… class=XxxItem met=true | 条件描述 | 任务名
 *  [EXECUTED] 动作描述
 *  [EXECUTED] StartActivityResultItem pkg=… delay=…
 */
private data class ParsedEvent(val title: String, val lines: List<String>)

private fun pkgOf(body: String): String? = Regex("pkg=(\\S+)").find(body)?.groupValues?.get(1)

private fun parseEvent(event: TraceStore.Event): ParsedEvent {
    val raw = event.detail.trim()
    val body = raw.removePrefix("[EXECUTED]").removePrefix("[CHECK]").trim()
    if (raw.startsWith("[CHECK]") && body.contains('|')) {
        val parts = body.split('|').map { it.trim() }
        val head = parts.getOrNull(0).orEmpty()
        val task = parts.lastOrNull().orEmpty()
        val cond = parts.getOrNull(1)?.takeIf { parts.size >= 3 } ?: ""
        val met = Regex("met=(true|false)").find(head)?.groupValues?.get(1)
        val cls = Regex("class=(\\S+)").find(head)?.groupValues?.get(1)?.removeSuffix("Item")
        val lines = buildList {
            if (cond.isNotBlank()) add("条件：$cond")
            met?.let { add("结果：" + if (it == "true") "满足" else "不满足") }
            if (!cls.isNullOrBlank() && cls != cond) add("类型：$cls")
        }
        return ParsedEvent(if (task.isNotBlank()) "「$task」" else "条件检查", lines)
    }
    if (raw.startsWith("[EXECUTED]")) {
        val action = body.substringBefore(' ').ifBlank { body }
        // 宿主动作类名 → 可读名称；未收录的保留原名
        val readable = when {
            action.startsWith("StartActivity") -> if (pkgOf(body) != null) "启动应用" else "打开页面"
            action.startsWith("StartService") -> "启动服务"
            action.startsWith("StartActivityResult") -> "启动应用"
            else -> null
        }
        val cls = body.split(' ').firstOrNull { it.startsWith("class=") }?.removePrefix("class=")?.removeSuffix("Item")
        val pkg = Regex("pkg=(\\S+)").find(body)?.groupValues?.get(1)
        val extra = body.replaceFirst(action, "").replace(Regex("\\s*(class|pkg|delay|met)=\\S+"), "").trim()
        val lines = buildList {
            if (cls != null && cls != action) add("动作：$cls")
            pkg?.let { add("目标：$it") }
            if (extra.isNotBlank() && extra != action) add("详情：$extra")
        }
        return ParsedEvent(readable ?: action.ifBlank { "执行动作" }, lines)
    }
    return ParsedEvent(body.substringBefore('\n').take(40), body.lines().drop(1).filter { it.isNotBlank() })
}

@Composable
private fun EventCard(event: TraceStore.Event) {
    val style = styleOf(event.type)
    val parsed = remember(event.detail) { parseEvent(event) }
    val colors = MiuixTheme.colorScheme
    val timeFmt = remember { SimpleDateFormat("MM-dd HH:mm:ss", Locale.getDefault()) }
    Card(modifier = Modifier.padding(bottom = 8.dp), insideMargin = PaddingValues(horizontal = 16.dp, vertical = 12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconBox(icon = style.icon, container = style.container, content = style.content, size = 32)
            Spacer(modifier = Modifier.width(10.dp))
            Text(
                text = parsed.title,
                fontSize = MiuixTheme.textStyles.headline1.fontSize,
                fontWeight = FontWeight.Medium,
                color = colors.onSurfaceContainer,
                modifier = Modifier.weight(1f),
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(modifier = Modifier.width(8.dp))
            Pill(text = style.label, container = style.container, content = style.content)
        }
        Spacer(modifier = Modifier.height(6.dp))
        Text(
            text = timeFmt.format(Date(event.time)),
            fontSize = MiuixTheme.textStyles.footnote1.fontSize,
            color = colors.onSurfaceVariantSummary,
        )
        for (line in parsed.lines) {
            Spacer(modifier = Modifier.height(4.dp))
            Text(text = line, fontSize = MiuixTheme.textStyles.body2.fontSize, color = colors.onSurfaceContainerVariant)
        }
    }
}

private fun isToday(time: Long): Boolean {
    val now = System.currentTimeMillis()
    return SimpleDateFormat("yyyyMMdd", Locale.getDefault()).format(Date(time)) ==
        SimpleDateFormat("yyyyMMdd", Locale.getDefault()).format(Date(now))
}
