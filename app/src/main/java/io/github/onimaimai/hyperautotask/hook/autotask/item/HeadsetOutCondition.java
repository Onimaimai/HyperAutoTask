package io.github.onimaimai.hyperautotask.hook.autotask.item;

/** 触发：耳机拔出。系统事件由模块在 :remote 进程监听，命中后唤醒宿主引擎。 */
public class HeadsetOutCondition extends HatCondition {
    @Override public String e() { return "key_hat_headset_out_condition"; }
    @Override public String title() { return "耳机拔出"; }
    @Override public String summary() { return "拔掉有线耳机时"; }
    @Override public String iconName() { return "auto_task_icon_headset"; }
    @Override public boolean m() { return !headsetNow(); }
}
