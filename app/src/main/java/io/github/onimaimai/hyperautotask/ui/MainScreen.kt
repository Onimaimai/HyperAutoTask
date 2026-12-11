package io.github.onimaimai.hyperautotask.ui

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.RestartAlt
import androidx.compose.material.icons.rounded.TaskAlt
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.IconButton
import top.yukonga.miuix.kmp.basic.MiuixScrollBehavior
import top.yukonga.miuix.kmp.basic.NavigationBar
import top.yukonga.miuix.kmp.basic.NavigationBarItem
import top.yukonga.miuix.kmp.basic.PullToRefresh
import top.yukonga.miuix.kmp.basic.Scaffold
import top.yukonga.miuix.kmp.basic.TopAppBar

private const val TAB_RECORDS = 0
private const val TAB_TASKS = 1

/** 应用首页：顶部标题栏 + 底部两个页签（记录 / 任务）。 */
@Composable
fun MainScreen() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val scrollBehavior = MiuixScrollBehavior()

    var state by remember { mutableStateOf(DashboardState()) }
    var refreshing by remember { mutableStateOf(false) }
    var tab by remember { mutableIntStateOf(TAB_RECORDS) }
    var tasksRefreshing by remember { mutableStateOf(false) }
    var tasksReload by remember { mutableIntStateOf(0) }

    fun reload() {
        scope.launch {
            val next = withContext(Dispatchers.IO) { runCatching { DashboardLoader.load(context) }.getOrNull() }
            if (next != null) state = next
            refreshing = false
        }
    }

    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { reload() }

    fun onRefresh() {
        // 下拉刷新只刷新当前页签：记录页重读日志，任务页由 TasksTab 自己重读数据库
        if (tab == TAB_RECORDS) {
            refreshing = true
            reload()
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = if (tab == TAB_TASKS) "自动任务" else "HyperAutoTask",
                scrollBehavior = scrollBehavior,
                actions = {
                    if (tab == TAB_RECORDS) {
                        IconButton(onClick = { refreshing = true; reload() }) {
                            Icon(imageVector = Icons.Rounded.RestartAlt, contentDescription = "刷新")
                        }
                    }
                },
            )
        },
        bottomBar = {
            NavigationBar {
                NavigationBarItem(
                    selected = tab == TAB_RECORDS,
                    onClick = { tab = TAB_RECORDS },
                    icon = Icons.Rounded.History,
                    label = "记录",
                )
                NavigationBarItem(
                    selected = tab == TAB_TASKS,
                    onClick = { tab = TAB_TASKS },
                    icon = Icons.Rounded.TaskAlt,
                    label = "任务",
                )
            }
        },
    ) { innerPadding ->
        val listModifier = Modifier
            .fillMaxSize()
            .padding(top = innerPadding.calculateTopPadding(), bottom = innerPadding.calculateBottomPadding())
            .nestedScroll(scrollBehavior.nestedScrollConnection)
        if (tab == TAB_TASKS) {
            PullToRefresh(
                isRefreshing = tasksRefreshing,
                onRefresh = { tasksRefreshing = true; tasksReload++ },
                modifier = listModifier,
            ) {
                TasksTab(
                    state = state,
                    refreshing = tasksRefreshing,
                    onRefreshingChange = { tasksRefreshing = it },
                    reloadSignal = tasksReload,
                )
            }
        } else {
            PullToRefresh(
                isRefreshing = refreshing,
                onRefresh = { onRefresh() },
                modifier = listModifier,
            ) {
                RecordsTab(state)
            }
        }
    }
}
