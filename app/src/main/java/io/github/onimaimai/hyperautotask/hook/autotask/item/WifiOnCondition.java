package io.github.onimaimai.hyperautotask.hook.autotask.item;

/** 触发：连接 Wi-Fi。系统事件由模块在 :remote 进程监听，命中后唤醒宿主引擎。 */
public class WifiOnCondition extends HatCondition {
    @Override public String e() { return "key_hat_wifi_on_condition"; }
    @Override public String title() { return "连接 Wi-Fi"; }
    @Override public String summary() { return "连上 Wi-Fi 时"; }
    @Override public String iconName() { return "auto_task_icon_connect_wlan"; }
    @Override public boolean m() { return wifiOn(); }
}
