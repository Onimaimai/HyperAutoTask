package io.github.onimaimai.hyperautotask.hook.autotask.item;

/** 触发：接通电源。系统事件由模块在 :remote 进程监听，命中后唤醒宿主引擎。 */
public class ChargeOnCondition extends HatCondition {
    @Override public String e() { return "key_hat_charge_on_condition"; }
    @Override public String title() { return "接通电源"; }
    @Override public String summary() { return "接上充电器时"; }
    @Override public String iconName() { return "auto_task_icon_charge"; }
    @Override public boolean m() { return pluggedNow(); }
}
