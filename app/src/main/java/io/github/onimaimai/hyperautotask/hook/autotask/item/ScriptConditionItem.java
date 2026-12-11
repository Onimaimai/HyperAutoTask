package io.github.onimaimai.hyperautotask.hook.autotask.item;

import android.content.Context;
import android.util.Log;
import com.miui.autotask.taskitem.TaskItem;
import com.miui.securitycenter.Application;

/**
 * 模块提供的变量条件：比较一个变量与给定值，作为任务的「与」闸门。
 * 宿主评估任务时对每个条件调 m()（h6.m#i1，全部满足才执行动作）。
 *
 * expr 写法：<name> <op> <value>，op ∈ eq ne gt ge lt le，也可以只写 <name>（非空即满足）。
 * value 支持 ${other} 展开。
 */
public class ScriptConditionItem extends TaskItem {
    private static final String TAG = "HyperAutoTask";

    private String expr = "";
    private String label = "";

    public String getExpr() { return expr; }
    public void setExpr(String e) { expr = e; }

    /** 与宿主原生条目一致的彩色图标（下次刷新取灰版，列表里已用过的项自动变灰）。 */
    @Override public int b() { return ScriptSupport.hostIcon("auto_task_icon_custom_time", false); }
    @Override public int c() { return ScriptSupport.hostIcon("auto_task_icon_custom_time", false); }
    @Override public int i() { return ScriptSupport.hostIcon("auto_task_icon_custom_time", true); }
    @Override public String e() { return "key_hat_script_condition_item"; }
    @Override public boolean l() { return true; }

    @Override public String g() {
        if (label != null && !label.isEmpty()) return label;
        if (expr == null || expr.trim().isEmpty()) return "变量条件";
        return "变量条件：" + expr;
    }

    @Override public String h() { return g(); }

    @Override public boolean m() {
        Context ctx = Application.B();
        if (ctx != null) ScriptSupport.bind(ctx);
        try {
            return eval(expr);
        } catch (Throwable t) {
            Log.e(TAG, "condition failed: " + expr, t);
            return false;
        }
    }

    static boolean eval(String expression) {
        String s = expression == null ? "" : expression.trim();
        if (s.isEmpty()) return false;
        String[] p = s.split("\\s+", 3);
        String name = p[0];
        String actual = ScriptSupport.getVar(name);
        if (p.length == 1) return !actual.isEmpty();
        String op = p[1].toLowerCase();
        String expected = ScriptSupport.expand(p.length > 2 ? p[2] : "");
        switch (op) {
            case "eq": case "==": return actual.equals(expected);
            case "ne": case "!=": return !actual.equals(expected);
            case "gt": case ">":  return num(actual) > num(expected);
            case "ge": case ">=": return num(actual) >= num(expected);
            case "lt": case "<":  return num(actual) < num(expected);
            case "le": case "<=": return num(actual) <= num(expected);
            default: return false;
        }
    }

    private static double num(String s) {
        try { return Double.parseDouble(s.trim()); } catch (Exception e) { return 0; }
    }
}
