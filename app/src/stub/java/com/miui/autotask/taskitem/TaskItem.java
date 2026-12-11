package com.miui.autotask.taskitem;

import java.io.Serializable;

/**
 * 宿主 TaskItem 的编译期桩。只在编译时提供签名，不打进 APK；
 * 运行时父类由宿主 ClassLoader 提供（见 HostItemLoader）。
 * 签名对照安全服务 13.6.5（versionCode 40001365）。
 */
public abstract class TaskItem implements Serializable {
    public int code;
    private String instanceId = "0";
    private String taskChannel = "sc";
    private String uuid;

    public boolean a() { return true; }
    public abstract int b();
    public abstract int c();
    public String d() { return instanceId; }
    public abstract String e();
    protected String f(int i) { return com.miui.securitycenter.Application.B().getResources().getString(i); }
    public abstract String g();
    public abstract String h();
    public abstract int i();
    public String j() { return uuid; }
    public boolean k() { return code == 4; }
    public abstract boolean l();
    public boolean m() { return false; }
    public void n() {}
    public void o() {}
    public void p(boolean z) { code = z ? 4 : 0; }
    public void q(String str) { instanceId = str; }
    public void r(String str) { taskChannel = str; }
    public void s(String str) { uuid = str; }
}
