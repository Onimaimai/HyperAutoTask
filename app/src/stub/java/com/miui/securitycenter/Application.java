package com.miui.securitycenter;

/** 宿主 Application 的编译期桩，不打进 APK。 */
public class Application extends android.app.Application {
    public static Application B() { throw new IllegalStateException("stub"); }
}
