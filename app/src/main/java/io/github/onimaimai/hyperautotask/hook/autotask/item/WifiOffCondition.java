package io.github.onimaimai.hyperautotask.hook.autotask.item;

/** 触发：断开 Wi-Fi。系统事件由模块在 :remote 进程监听，命中后唤醒宿主引擎。 */
public class WifiOffCondition extends HatCondition {
    @Override public String e() { return "key_hat_wifi_off_condition"; }
    @Override public String title() { return "断开 Wi-Fi"; }
    @Override public String summary() { return "Wi-Fi 断开时"; }
    @Override public String iconName() { return "auto_task_icon_disconnect_wlan"; }
    @Override public boolean m() { return !wifiOn(); }
}
