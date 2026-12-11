package io.github.onimaimai.hyperautotask.hook.autotask.item;

/** 触发：耳机插入。系统事件由模块在 :remote 进程监听，命中后唤醒宿主引擎。 */
public class HeadsetInCondition extends HatCondition {
    @Override public String e() { return "key_hat_headset_in_condition"; }
    @Override public String title() { return "耳机插入"; }
    @Override public String summary() { return "插上有线耳机时"; }
    @Override public String iconName() { return "auto_task_icon_headset"; }
    @Override public boolean m() { return headsetNow(); }
}
