# Xposed 入口类必须保留，框架通过类名反射加载
-keep class io.github.onimaimai.hyperautotask.xposed.** { *; }
-keep class io.github.onimaimai.hyperautotask.hook.** { *; }

# Gson 反序列化宿主类时需要保留字段名
-keepattributes Signature, *Annotation*, InnerClasses, EnclosingMethod
-keep class com.miui.autotask.bean.** { *; }
-keep class com.miui.autotask.taskitem.** { *; }
-keep class h6.** { *; }

-dontwarn de.robv.android.xposed.**
-dontwarn org.lsposed.**
