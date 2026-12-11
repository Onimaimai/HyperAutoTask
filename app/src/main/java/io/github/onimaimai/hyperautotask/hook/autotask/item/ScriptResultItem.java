package io.github.onimaimai.hyperautotask.hook.autotask.item;

import android.content.Context;
import android.content.Intent;
import android.util.Log;
import android.widget.Toast;
import com.miui.autotask.taskitem.TaskItem;
import com.miui.securitycenter.Application;

/**
 * 模块提供的脚本动作：一条动作 = 一条指令。
 *
 * 这个类编译时继承的是 src/stub 里的桩，运行时由 HostItemLoader 用宿主 ClassLoader
 * 重新定义，使父类绑定到宿主真正的 TaskItem。宿主写库时调用 e() 作为 key，
 * 读库时经 m6.h2.h(key) 找回这个类，再由 Gson 还原下面的字段。
 *
 * 指令格式（cmd）：
 *   toast:<文字>            弹 Toast
 *   setvar:<名>=<值>        写变量（持久化到宿主 files/hyperautotask/vars.json）
 *   broadcast:<action>[;<k>=<v>]...   发送广播，可带字符串 Extra
 */
public class ScriptResultItem extends TaskItem {
    private static final String TAG = "HyperAutoTask";

    /** 指令原文，一行一条。 */
    private String cmd = "";
    /** 用户给这条动作起的名字，用于列表展示。 */
    private String label = "";

    public String getCmd() { return cmd; }
    public void setCmd(String c) { cmd = c; }

    /** 与宿主原生条目一致的彩色图标（下次刷新取灰版，列表里已用过的项自动变灰）。 */
    @Override public int b() { return ScriptSupport.hostIcon("auto_task_icon_start_activity", false); }
    @Override public int c() { return ScriptSupport.hostIcon("auto_task_icon_start_activity", false); }
    @Override public int i() { return ScriptSupport.hostIcon("auto_task_icon_start_activity", true); }
    @Override public String e() { return "key_hat_script_result_item"; }
    @Override public boolean l() { return true; }

    @Override public String g() {
        if (label != null && !label.isEmpty()) return label;
        if (cmd == null || cmd.trim().isEmpty()) return "脚本动作";
        return "脚本动作：" + describe(cmd);
    }

    @Override public String h() { return g(); }

    @Override public void n() { exec(cmd, true); }

    @Override public void o() { exec(cmd, false); }

    /** 反向动作（任务退出时）只执行标记了 reverse 的指令，默认不执行。 */
    private void exec(String command, boolean forward) {
        Context ctx = Application.B();
        if (ctx != null) ScriptSupport.bind(ctx);
        if (command == null) return;
        for (String raw : command.split("\n")) {
            String line = raw.trim();
            if (line.isEmpty() || line.startsWith("#")) continue;
            try {
                runOne(ctx, line, forward);
            } catch (Throwable t) {
                Log.e(TAG, "script failed: " + line, t);
            }
        }
    }

    private void runOne(Context ctx, String line, boolean forward) throws Exception {
        int colon = line.indexOf(':');
        String verb = colon < 0 ? line : line.substring(0, colon);
        String arg = colon < 0 ? "" : line.substring(colon + 1);
        switch (verb) {
            case "toast": {
                if (!forward) return;
                final String text = ScriptSupport.expand(arg);
                new android.os.Handler(android.os.Looper.getMainLooper()).post(() ->
                    Toast.makeText(ctx, text, Toast.LENGTH_SHORT).show());
                break;
            }
            case "setvar": {
                if (!forward) return;
                int eq = arg.indexOf('=');
                if (eq <= 0) throw new IllegalArgumentException("setvar needs name=value");
                String name = arg.substring(0, eq).trim();
                String value = ScriptSupport.expand(arg.substring(eq + 1));
                ScriptSupport.setVar(name, value);
                break;
            }
            case "broadcast": {
                String[] parts = arg.split(";");
                Intent intent = new Intent(parts[0].trim());
                for (int i = 1; i < parts.length; i++) {
                    String kv = parts[i];
                    int eq = kv.indexOf('=');
                    if (eq <= 0) continue;
                    intent.putExtra(kv.substring(0, eq).trim(), ScriptSupport.expand(kv.substring(eq + 1)));
                }
                intent.addFlags(Intent.FLAG_INCLUDE_STOPPED_PACKAGES);
                ctx.sendBroadcast(intent);
                break;
            }
            default:
                throw new IllegalArgumentException("unknown verb: " + verb);
        }
    }

    /** 列表里显示的一句话摘要。 */
    public static String describe(String command) {
        if (command == null || command.isEmpty()) return "（空脚本）";
        String first = command.split("\n")[0].trim();
        int colon = first.indexOf(':');
        String verb = colon < 0 ? first : first.substring(0, colon);
        switch (verb) {
            case "toast": return "显示提示：" + first.substring(colon + 1);
            case "setvar": return "设置变量：" + first.substring(colon + 1);
            case "broadcast": return "发送广播：" + first.substring(colon + 1);
            default: return first;
        }
    }
}
