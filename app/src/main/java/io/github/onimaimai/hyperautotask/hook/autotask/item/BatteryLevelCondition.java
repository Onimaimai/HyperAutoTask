package io.github.onimaimai.hyperautotask.hook.autotask.item;

/**
 * 触发：电量到达指定百分比（含以上）。
 * 宿主自带的「电量使用」只能表达区间且入口埋在时间条件下，这里做成独立触发条件。
 */
public class BatteryLevelCondition extends HatCondition {
    /** 目标电量百分比。 */
    private int percent = 20;

    public int getPercent() { return percent; }
    public void setPercent(int p) { percent = Math.max(1, Math.min(100, p)); }

    @Override public String e() { return "key_hat_battery_condition"; }
    @Override public String title() { return "电量到达"; }
    @Override public String summary() { return "电量到达 " + percent + "%"; }
    @Override public String iconName() { return "auto_task_icon_battery"; }

    @Override public boolean m() {
        int level = batteryLevel();
        return level >= 0 && level >= percent;
    }
}
