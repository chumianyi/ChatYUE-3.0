package com.chatyue.app.ui.screen;

import android.view.View;

import com.chatyue.app.MainActivity;
import com.chatyue.app.adb.AdbActions;
import com.chatyue.app.adb.AdbClient;
import com.chatyue.app.adb.AdbDevice;
import com.chatyue.app.adb.AdbStore;
import com.chatyue.app.core.Icons;
import com.chatyue.app.core.Palette;
import com.chatyue.app.ui.widget.CardList;
import com.chatyue.app.ui.widget.FieldBox;
import com.chatyue.app.ui.widget.MenuRow;

/**
 * 单台远程安卓设备的遥控面板。
 * 快捷按键 + 点击/滑动/输入/启动应用/原始 shell，全部走 ADB。
 */
public class AdbDeviceDetailPage extends BasePage {

    private final String deviceId;
    private AdbDevice device;
    private FieldBox fTap;
    private FieldBox fSwipe;
    private FieldBox fText;
    private FieldBox fLaunch;
    private FieldBox fShell;

    public AdbDeviceDetailPage(MainActivity a, String deviceId) {
        super(a, "远程控制", "ADB shell 无线通道", Icons.TERMINAL);
        this.deviceId = deviceId;
        build();
    }

    private AdbDevice reload() {
        for (AdbDevice d : AdbStore.all(act)) {
            if (d.id.equals(deviceId)) return d;
        }
        return null;
    }

    private void build() {
        resetContent();
        device = reload();
        if (device == null) {
            heading("设备已被删除", "");
            return;
        }

        heading(device.alias, device.host + ":" + device.connectPort
                + (device.useTls ? " · TLS" : " · 明文"));

        // ------------------------------------------------------------ 连接
        section("连接");
        CardList conn = newCard(0);
        MenuRow test = new MenuRow(act, MenuRow.STYLE_CARD);
        test.position(true, true);
        test.icon(Icons.REFRESH, Palette.PINK_SOFT, Palette.PINK_DEEP);
        test.title("测试连接");
        test.desc("读取系统版本和机型");
        test.chevron(true);
        test.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                act.toast("正在连接…");
                new Thread(new Runnable() {
                    public void run() {
                        final String s = AdbClient.test(act, device);
                        device.lastStatus = s;
                        AdbStore.update(act, device);
                        act.runOnUiThread(new Runnable() {
                            public void run() {
                                act.toast(s);
                                build();
                            }
                        });
                    }
                }).start();
            }
        });
        conn.addRow(test);
        if (device.lastStatus != null && device.lastStatus.length() > 0) {
            note("最近状态：" + device.lastStatus);
        }

        // ------------------------------------------------------------ 快捷按键
        section("快捷按键");
        CardList keys = newCard(0);
        String[][] keyDefs = new String[][]{
                {"主页 Home", "home"},
                {"返回 Back", "back"},
                {"最近任务", "recents"},
                {"电源 Power", "power"},
                {"音量 +", "volume_up"},
                {"音量 -", "volume_down"},
                {"回车 Enter", "enter"},
        };
        for (int i = 0; i < keyDefs.length; i++) {
            final String label = keyDefs[i][0];
            final String key = keyDefs[i][1];
            MenuRow r = new MenuRow(act, MenuRow.STYLE_CARD);
            r.position(i == 0, i == keyDefs.length - 1);
            r.icon(Icons.DOT, Palette.PINK_SOFT, Palette.PINK_DEEP);
            r.title(label);
            r.chevron(true);
            r.setOnClickListener(new View.OnClickListener() {
                public void onClick(View v) {
                    dispatch("key", key);
                }
            });
            keys.addRow(r);
        }

        // ------------------------------------------------------------ 触控/输入
        section("触控与输入");
        fTap = field("点击坐标", "x|y，例如 540|960", "", 1);
        ghostButton("执行点击", new View.OnClickListener() {
            public void onClick(View v) {
                dispatch("tap", fTap.text());
            }
        });
        fSwipe = field("滑动", "x1|y1|x2|y2|时长ms，例如 540|1500|540|500|300", "", 1);
        ghostButton("执行滑动", new View.OnClickListener() {
            public void onClick(View v) {
                dispatch("swipe", fSwipe.text());
            }
        });
        fText = field("输入文字", "会自动编码空格与特殊字符", "", 1);
        ghostButton("执行输入", new View.OnClickListener() {
            public void onClick(View v) {
                dispatch("text", fText.text());
            }
        });
        fLaunch = field("启动应用（包名）", "例如 com.tencent.mm", "", 1);
        ghostButton("启动", new View.OnClickListener() {
            public void onClick(View v) {
                dispatch("launch", fLaunch.text());
            }
        });

        // ------------------------------------------------------------ 原始 shell
        section("原始 Shell");
        fShell = field("adb shell 命令", "例如 dumpsys battery", "", 1);
        primaryButton("执行命令", new View.OnClickListener() {
            public void onClick(View v) {
                dispatch("shell", fShell.text());
            }
        });
        note("AI 对话里可直接说「让卧室手机回到桌面」「给卧室手机打开微信」，"
                + "AI 会自动选设备并下发对应动作。");

        // ------------------------------------------------------------ 删除
        section("管理");
        CardList danger = newCard(0);
        MenuRow del = new MenuRow(act, MenuRow.STYLE_CARD);
        del.position(true, true);
        del.icon(Icons.TRASH, Palette.PINK_SOFT, Palette.PINK_DEEP);
        del.title("删除设备");
        del.danger(true);
        del.chevron(true);
        del.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                AdbStore.remove(act, deviceId);
                act.toast("已删除 " + device.alias);
                act.pop();
            }
        });
        danger.addRow(del);
    }

    private void dispatch(final String action, final String args) {
        if (args == null || args.trim().length() == 0) {
            act.toast("参数为空");
            return;
        }
        final AdbDevice d = device;
        act.toast("正在下发…");
        new Thread(new Runnable() {
            public void run() {
                final AdbActions.Outcome o = AdbActions.dispatch(act, d, action, args);
                act.runOnUiThread(new Runnable() {
                    public void run() {
                        act.toast(o.ok ? o.message : "失败：" + o.message);
                    }
                });
            }
        }).start();
    }

    @Override
    public void onPageShown() {
        build();
    }
}
