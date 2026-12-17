package com.chatyue.app.ui.screen;

import android.Manifest;
import android.os.Build;
import android.view.View;

import com.chatyue.app.MainActivity;
import com.chatyue.app.core.Icons;
import com.chatyue.app.core.Palette;
import com.chatyue.app.tool.Permissions;
import com.chatyue.app.ui.widget.CardList;
import com.chatyue.app.ui.widget.MenuRow;

/**
 * 经典风格 —— 手机权限管理页（继承 BasePage）。
 * 每权限一行：图标 + 标题 + 状态 + 右侧按钮（请求 / 跳系统设置）。
 * 5001 请求码，回到 MainActivity.onRequestPermissionsResult 后 onPageShown() 自动刷新。
 */
public class PermissionsPage extends BasePage {

    private static final int RC_ALL = 5001;

    public PermissionsPage(MainActivity a) {
        super(a, "手机权限管理", "AI 调手机能力需要这些权限", Icons.PALETTE);
        if (bar.right != null) bar.right.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                Permissions.requestAll(act, RC_ALL);
                act.toast("已弹出系统请求，请逐个点允许");
            }
        });
        build();
    }

    private void build() {
        resetContent();

        int[] sum = Permissions.summary(act);
        heading("已授权 " + sum[0] + " / " + sum[1],
                "没授权也能正常聊天，AI 调手机能力（拨号、建日历、设闹钟）会被跳过");

        section("运行时权限");
        buildRuntimeCard();

        section("特殊权限");
        buildSpecialCard();

        section("一键全部授权");
        primaryButton("一次性弹出所有系统请求", new View.OnClickListener() {
            public void onClick(View v) {
                Permissions.requestAll(act, RC_ALL);
                act.toast("已请求全部运行时权限");
            }
        });

        note("精确闹钟和自启动不属于 Android 运行时权限，"
                + "只能跳到厂商设置页手动开启。");
    }

    private void buildRuntimeCard() {
        CardList c = newCard(0);
        String[] perms = Permissions.RUNTIME;
        int count = 0;
        for (String p : perms) {
            if (Permissions.POST_NOTIFICATIONS.equals(p)
                    && Build.VERSION.SDK_INT < 33) continue;
            count++;
        }
        int idx = 0;
        for (final String p : perms) {
            if (Permissions.POST_NOTIFICATIONS.equals(p)
                    && Build.VERSION.SDK_INT < 33) continue;
            idx++;
            final boolean ok = Permissions.granted(act, p);
            MenuRow r = new MenuRow(act, MenuRow.STYLE_CARD);
            r.position(idx == 1, idx == count);
            r.divider(idx < count);
            r.icon(Icons.PERMISSIONS, Palette.PINK_SOFT, Palette.PINK_DEEP);
            r.title(Permissions.label(p));
            r.desc(ok ? "已授权" : "未授权 — 点此请求");
            r.chevron(true);
            r.setOnClickListener(new View.OnClickListener() {
                public void onClick(View v) {
                    if (Permissions.granted(act, p)) {
                        Permissions.jumpAppSettings(act);
                    } else {
                        Permissions.request(act, p, RC_ALL);
                        act.toast("已请求：" + Permissions.label(p));
                    }
                }
            });
            c.addRow(r);
        }
    }

    private void buildSpecialCard() {
        CardList c = newCard(0);
        int total = 2 + (Build.VERSION.SDK_INT >= 31 ? 1 : 0);
        int idx = 0;

        // 精确闹钟（Android 12+）—— 第一项
        if (Build.VERSION.SDK_INT >= 31) {
            idx++;
            boolean eok = Permissions.canScheduleExact(act);
            final boolean capturedOk = eok;
            MenuRow r = new MenuRow(act, MenuRow.STYLE_CARD);
            r.position(idx == 1, idx == total);
            r.divider(idx < total);
            r.icon(Icons.WAIT, Palette.PINK_SOFT, Palette.PINK_DEEP);
            r.title("精确闹钟");
            r.desc(capturedOk ? "已开启" : "需要跳到系统设置手动开启");
            r.chevron(true);
            r.setOnClickListener(new View.OnClickListener() {
                public void onClick(View v) {
                    Permissions.jumpExactAlarm(act);
                }
            });
            c.addRow(r);
        }

        // 自启动 —— 第二项或第一项
        idx++;
        MenuRow autoRow = new MenuRow(act, MenuRow.STYLE_CARD);
        autoRow.position(idx == 1, idx == total);
        autoRow.divider(idx < total);
        autoRow.icon(Icons.HOME, Palette.PINK_SOFT, Palette.PINK_DEEP);
        autoRow.title("自启动权限");
        autoRow.desc("小米/华为/OPPO/VIVO/三星 —— 保持后台存活");
        autoRow.chevron(true);
        autoRow.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                Permissions.jumpAutoStart(act);
            }
        });
        c.addRow(autoRow);

        // 通知 —— 最后一项
        idx++;
        MenuRow notifRow = new MenuRow(act, MenuRow.STYLE_CARD);
        notifRow.position(idx == 1, idx == total);
        notifRow.divider(idx < total);
        notifRow.icon(Icons.DOT, Palette.PINK_SOFT, Palette.PINK_DEEP);
        notifRow.title("通知设置");
        notifRow.desc("消息提醒、后台保活");
        notifRow.chevron(true);
        notifRow.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                Permissions.jumpNotificationSettings(act);
            }
        });
        c.addRow(notifRow);
    }

    @Override
    public void onPageShown() {
        // 从权限请求或系统设置返回 —— 重建整页以刷新授权状态
        build();
    }
}
