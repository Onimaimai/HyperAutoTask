package io.github.onimaimai.hyperautotask.hook.autotask.item;

import android.content.Context;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.util.HashMap;
import java.util.Map;
import org.json.JSONObject;

/**
 * 脚本动作的运行时支撑：变量存取与 ${name} 展开。
 * 变量保存在宿主 files/hyperautotask/vars.json，主进程与 :remote 进程同属一个应用，可直接读写。
 * 这个类只用 Android 自带 API 与宿主自带的 org.json，不依赖任何宿主类，
 * 因此无需重定义父类，但要和 ScriptResultItem 一起由宿主 ClassLoader 加载，保证类空间一致。
 */
public final class ScriptSupport {
    private static final String DIR = "hyperautotask";
    private static final String FILE = "vars.json";
    private static final Map<String, String> CACHE = new HashMap<>();
    private static boolean loaded = false;

    private ScriptSupport() {}

    private static File varFile(Context ctx) {
        return new File(new File(ctx.getFilesDir(), DIR), FILE);
    }

    public static synchronized String getVar(String name) {
        if (lastCtx != null) load(lastCtx);
        String v = CACHE.get(name);
        return v == null ? "" : v;
    }

    public static synchronized void setVar(String name, String value) {
        if (lastCtx == null) return;
        load(lastCtx);
        CACHE.put(name, value);
        try {
            File f = varFile(lastCtx);
            f.getParentFile().mkdirs();
            JSONObject o = new JSONObject();
            for (Map.Entry<String, String> e : CACHE.entrySet()) o.put(e.getKey(), e.getValue());
            File tmp = new File(f.getParentFile(), FILE + ".tmp");
            try (FileOutputStream os = new FileOutputStream(tmp)) {
                os.write(o.toString().getBytes("UTF-8"));
            }
            if (!tmp.renameTo(f)) { f.delete(); tmp.renameTo(f); }
        } catch (Exception e) {
            android.util.Log.e("HyperAutoTask", "save vars failed", e);
        }
    }

    public static synchronized Map<String, String> allVars() {
        if (lastCtx != null) load(lastCtx);
        return new HashMap<>(CACHE);
    }

    private static void load(Context ctx) {
        if (loaded) return;
        loaded = true;
        File f = varFile(ctx);
        if (!f.exists()) return;
        try (FileInputStream in = new FileInputStream(f)) {
            byte[] buf = new byte[(int) f.length()];
            int n = in.read(buf);
            JSONObject o = new JSONObject(new String(buf, 0, Math.max(n, 0), "UTF-8"));
            java.util.Iterator<String> it = o.keys();
            while (it.hasNext()) { String k = it.next(); CACHE.put(k, o.optString(k)); }
        } catch (Exception e) {
            android.util.Log.e("HyperAutoTask", "load vars failed", e);
        }
    }

    /** 把文本里的 ${name} 换成变量值；未定义的变量替换为空串。支持 ${name:-default}。 */
    public static String expand(String text) {
        if (text == null || !text.contains("${")) return text == null ? "" : text;
        StringBuilder sb = new StringBuilder();
        int i = 0;
        while (i < text.length()) {
            int s = text.indexOf("${", i);
            if (s < 0) { sb.append(text, i, text.length()); break; }
            sb.append(text, i, s);
            int e = text.indexOf('}', s);
            if (e < 0) { sb.append(text, s, text.length()); break; }
            String expr = text.substring(s + 2, e);
            String name = expr;
            String def = "";
            int d = expr.indexOf(":-");
            if (d >= 0) { name = expr.substring(0, d); def = expr.substring(d + 2); }
            String v = getVar(name.trim());
            sb.append(v.isEmpty() ? def : v);
            i = e + 1;
        }
        return sb.toString();
    }

    /** 所有读写都用最近一次 bind 的 Context（宿主 Application），由脚本项在执行前设置。 */
    private static volatile Context lastCtx;

    public static void bind(Context ctx) { lastCtx = ctx.getApplicationContext(); }
}
