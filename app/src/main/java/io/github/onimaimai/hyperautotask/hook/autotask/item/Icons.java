package io.github.onimaimai.hyperautotask.hook.autotask.item;

import android.content.Context;

/**
 * 图标解析：宿主 drawable 按名字取。取不到时退回 framework 的 ic_menu_manage，
 * 绝不返回 0 —— 宿主用 Preference#setIcon(int)，传 0 会抛 Resources$NotFoundException 把整页打崩。
 */
final class Icons {
    private Icons() {}

    static int drawable(String name, boolean grey) {
        Context ctx = HatCondition.ctx();
        int id = 0;
        if (ctx != null) {
            try {
                id = ctx.getResources().getIdentifier(name + (grey ? "_grey" : ""), "drawable", ctx.getPackageName());
                if (id == 0 && grey) {
                    id = ctx.getResources().getIdentifier(name, "drawable", ctx.getPackageName());
                }
            } catch (Throwable ignored) {
            }
        }
        if (id == 0) {
            try {
                if (ctx != null) id = ctx.getResources().getIdentifier("ic_menu_manage", "drawable", "android");
            } catch (Throwable ignored) {
            }
        }
        return id;
    }
}
