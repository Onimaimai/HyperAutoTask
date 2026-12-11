package io.github.onimaimai.hyperautotask.hook.autotask.item;

/** 触发：解锁进入桌面。 */
public class UnlockCondition extends HatCondition {
    @Override public String e() { return "key_hat_unlock_condition"; }
    @Override public String title() { return "解锁屏幕"; }
    @Override public String summary() { return "解锁进入桌面时"; }
    @Override public String iconName() { return "auto_task_icon_lock_screen"; }
    @Override public boolean m() { return deviceUnlocked(); }
}
