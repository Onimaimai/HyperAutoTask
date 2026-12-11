package io.github.onimaimai.hyperautotask.hook.autotask.item;

/** 触发：屏幕熄灭。 */
public class ScreenOffCondition extends HatCondition {
    @Override public String e() { return "key_hat_screen_off_condition"; }
    @Override public String title() { return "屏幕熄灭"; }
    @Override public String summary() { return "屏幕熄灭时"; }
    @Override public String iconName() { return "auto_task_icon_dark"; }
    @Override public boolean m() { return !screenOn(); }
}
