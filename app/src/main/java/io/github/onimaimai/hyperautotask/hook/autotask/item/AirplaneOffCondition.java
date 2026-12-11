package io.github.onimaimai.hyperautotask.hook.autotask.item;

/** 触发：退出飞行模式。系统事件由模块在 :remote 进程监听，命中后唤醒宿主引擎。 */
public class AirplaneOffCondition extends HatCondition {
    @Override public String e() { return "key_hat_airplane_off_condition"; }
    @Override public String title() { return "退出飞行模式"; }
    @Override public String summary() { return "离开飞行模式时"; }
    @Override public String iconName() { return "auto_task_icon_network"; }
    @Override public boolean m() { return airplaneMode() == 0; }
}
