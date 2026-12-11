package io.github.onimaimai.hyperautotask.hook.autotask.item;

/** 触发：开启飞行模式。系统事件由模块在 :remote 进程监听，命中后唤醒宿主引擎。 */
public class AirplaneOnCondition extends HatCondition {
    @Override public String e() { return "key_hat_airplane_on_condition"; }
    @Override public String title() { return "开启飞行模式"; }
    @Override public String summary() { return "进入飞行模式时"; }
    @Override public String iconName() { return "auto_task_icon_airplane"; }
    @Override public boolean m() { return airplaneMode() == 1; }
}
