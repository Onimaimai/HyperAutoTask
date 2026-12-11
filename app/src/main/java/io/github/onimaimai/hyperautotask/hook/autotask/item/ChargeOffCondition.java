package io.github.onimaimai.hyperautotask.hook.autotask.item;

/** 触发：拔掉电源。系统事件由模块在 :remote 进程监听，命中后唤醒宿主引擎。 */
public class ChargeOffCondition extends HatCondition {
    @Override public String e() { return "key_hat_charge_off_condition"; }
    @Override public String title() { return "拔掉电源"; }
    @Override public String summary() { return "断开充电时"; }
    @Override public String iconName() { return "auto_task_icon_battery"; }
    @Override public boolean m() { return !pluggedNow(); }
}
