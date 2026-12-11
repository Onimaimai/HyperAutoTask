package io.github.onimaimai.hyperautotask.util

/**
 * 宿主版本信息。自动任务模块在安全服务里随系统更新频繁变动，
 * 所有 hook 在安装前都应核对版本，避免把旧版 hook 打到新宿主上。
 */
object HostInfo {
    const val SECURITY_CENTER = "com.miui.securitycenter"

    /** 自动任务管理页（安全服务 13.6.5 静态确认，manifest 中声明为 exported=false 但同 uid 系统应用可拉起） */
    const val AUTOTASK_ACTIVITY = "com.miui.powercenter.autotask.AutoTaskManageActivity"

    /** 自动任务引擎所在进程（AndroidManifest 中 provider/receiver 声明的 process）。 */
    const val PROCESS_REMOTE = "com.miui.securitycenter.remote"

    /** 新版自动任务引擎 NewAutoTaskManager。 */
    const val ENGINE_CLASS = "h6.m"

    /** 新版自动任务数据库帮助类 NewAutoTaskDBHelper。 */
    const val DB_HELPER_CLASS = "h6.c"

    /** 宿主持久化日志器，#a(String) 为写入入口 */
    const val LOGGER_CLASS = "hj.a"

    /** 「我的任务」列表页 Fragment（宿主明文类名，Manifest 里可查到）。 */
    const val MINE_FRAGMENT = "com.miui.autotask.fragment.MineTaskFragment"

    /** 自动任务总页面 Activity，右上角菜单在此注入。 */
    const val TASK_MANAGER_ACTIVITY = "com.miui.autotask.activity.TaskManagerActivity"

    /** 任务实体类。 */
    const val TASK_BEAN_CLASS = "com.miui.autotask.bean.r"

    /** 已在静态分析中确认可用的最低宿主版本（含）。 */
    const val MIN_HOST_VERSION_CODE = 40001365L
}
