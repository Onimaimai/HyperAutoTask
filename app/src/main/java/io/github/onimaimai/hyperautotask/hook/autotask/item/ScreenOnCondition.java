package io.github.onimaimai.hyperautotask.hook.autotask.item;

/** 触发：屏幕点亮。宿主没有这个条件，由模块监听 ACTION_SCREEN_ON 后触发。 */
public class ScreenOnCondition extends HatCondition {
    @Override public String e() { return "key_hat_screen_on_condition"; }
    @Override public String title() { return "屏幕点亮"; }
    @Override public String summary() { return "屏幕亮起时"; }
    @Override public String iconName() { return "auto_task_icon_screen_display"; }
    @Override public boolean m() { return screenOn(); }
}
