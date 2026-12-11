package io.github.onimaimai.hyperautotask.hook.autotask.item;

import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.media.AudioDeviceInfo;
import android.media.AudioManager;
import android.net.ConnectivityManager;
import android.net.NetworkCapabilities;
import android.os.BatteryManager;
import android.os.PowerManager;
import android.provider.Settings;
import android.app.KeyguardManager;
import com.miui.autotask.taskitem.TaskItem;
import com.miui.securitycenter.Application;

/**
 * 模块新增的触发条件基类。
 *
 * 这些条件由模块自己在 :remote 进程里监听系统事件后调用宿主引擎（h6.m#c0）触发，
 * 语义与原生条件一致：引擎执行前仍会用 m() 逐条判断「与」条件。
 */
public abstract class HatCondition extends TaskItem {

    /** 列表里的标题。 */
    public abstract String title();

    /** 一行说明，会显示在任务详情里。 */
    public abstract String summary();

    /** 宿主 drawable 名字，用于取图标。 */
    public abstract String iconName();

    @Override public int b() { return Icons.drawable(iconName(), false); }
    @Override public int c() { return Icons.drawable(iconName(), false); }
    @Override public int i() { return Icons.drawable(iconName(), true); }
    @Override public String g() { return summary(); }
    @Override public String h() { return title(); }
    @Override public boolean l() { return true; }

    /** 当前系统状态是否满足该条件。 */
    @Override public abstract boolean m();

    // ------------------------------------------------------------ 条件实现用到的系统状态

    static Context ctx() { return Application.B(); }

    static boolean screenOn() {
        try {
            PowerManager pm = (PowerManager) ctx().getSystemService(Context.POWER_SERVICE);
            return pm != null && pm.isInteractive();
        } catch (Throwable t) {
            return false;
        }
    }

    static boolean deviceUnlocked() {
        try {
            KeyguardManager km = (KeyguardManager) ctx().getSystemService(Context.KEYGUARD_SERVICE);
            boolean locked = km != null && km.isKeyguardLocked();
            return screenOn() && !locked;
        } catch (Throwable t) {
            return false;
        }
    }

    static int batteryLevel() {
        try {
            Intent intent = ctx().registerReceiver(null, new IntentFilter(Intent.ACTION_BATTERY_CHANGED));
            if (intent == null) return -1;
            int level = intent.getIntExtra(BatteryManager.EXTRA_LEVEL, -1);
            int scale = intent.getIntExtra(BatteryManager.EXTRA_SCALE, 100);
            if (level < 0 || scale <= 0) return -1;
            return level * 100 / scale;
        } catch (Throwable t) {
            return -1;
        }
    }

    /** 是否接着外部电源（充电器 / USB / 无线充电座）。 */
    static boolean pluggedNow() {
        try {
            Intent intent = ctx().registerReceiver(null, new IntentFilter(Intent.ACTION_BATTERY_CHANGED));
            if (intent == null) return false;
            return intent.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) != 0;
        } catch (Throwable t) {
            return false;
        }
    }

    /** 是否插着有线耳机。优先读粘性广播（宿主自己也这么读），取不到再问 AudioManager。 */
    static boolean headsetNow() {
        try {
            Intent intent = ctx().registerReceiver(null, new IntentFilter(Intent.ACTION_HEADSET_PLUG));
            if (intent != null) return intent.getIntExtra("state", 0) == 1;
        } catch (Throwable ignored) {
        }
        try {
            AudioManager am = (AudioManager) ctx().getSystemService(Context.AUDIO_SERVICE);
            if (am != null) {
                for (AudioDeviceInfo device : am.getDevices(AudioManager.GET_DEVICES_OUTPUTS)) {
                    int type = device.getType();
                    if (type == AudioDeviceInfo.TYPE_WIRED_HEADSET
                            || type == AudioDeviceInfo.TYPE_WIRED_HEADPHONES
                            || type == AudioDeviceInfo.TYPE_USB_HEADSET) {
                        return true;
                    }
                }
            }
        } catch (Throwable ignored) {
        }
        return false;
    }

    /** 当前默认网络是否走 Wi-Fi。 */
    static boolean wifiOn() {
        try {
            ConnectivityManager cm = (ConnectivityManager) ctx().getSystemService(Context.CONNECTIVITY_SERVICE);
            if (cm == null) return false;
            NetworkCapabilities caps = cm.getNetworkCapabilities(cm.getActiveNetwork());
            return caps != null && caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI);
        } catch (Throwable t) {
            return false;
        }
    }

    /** 飞行模式是否开启（1 开 / 0 关，读不到按关闭处理）。 */
    static int airplaneMode() {
        try {
            return Settings.Global.getInt(ctx().getContentResolver(), Settings.Global.AIRPLANE_MODE_ON, 0);
        } catch (Throwable t) {
            return 0;
        }
    }
}
