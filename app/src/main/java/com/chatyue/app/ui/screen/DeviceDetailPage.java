package com.chatyue.app.ui.screen;

import android.view.View;

import com.chatyue.app.MainActivity;
import com.chatyue.app.core.Icons;
import com.chatyue.app.core.Palette;
import com.chatyue.app.iot.DeviceController;
import com.chatyue.app.iot.DeviceStore;
import com.chatyue.app.iot.DeviceTypes;
import com.chatyue.app.iot.SmartDevice;
import com.chatyue.app.ui.widget.CardList;
import com.chatyue.app.ui.widget.FieldBox;
import com.chatyue.app.ui.widget.MenuRow;

/**
 * 单台智能设备的详情 / 控制面板。
 * 所有 HTTP 调用放后台线程，结果用 toast 回传。
 */
public class DeviceDetailPage extends BasePage {

    private final String deviceId;
    private SmartDevice device;
    private FieldBox fValue;

    public DeviceDetailPage(MainActivity a, String deviceId) {
        super(a, "设备控制", "局域网 HTTP 直连", Icons.SERVER);
        this.deviceId = deviceId;
        build();
    }

    private SmartDevice reload() {
        for (SmartDevice d : DeviceStore.all(act)) {
            if (d.id.equals(deviceId)) return d;
        }
        return null;
    }

    private void build() {
        resetContent();
        device = reload();
        if (device == null) {
            heading("设备已被删除", "");
            note("返回上一页看看。");
            return;
        }

        heading(device.name, DeviceTypes.labelOf(device.type) + "\n"
                + device.baseUrl());

        // ------------------------------------------------------------ 快捷开关
        section("快捷控制");
        CardList c = newCard(0);
        MenuRow onRow = new MenuRow(act, MenuRow.STYLE_CARD);
        onRow.position(true, false);
        onRow.icon(Icons.CHECK, Palette.PINK_SOFT, Palette.PINK_DEEP);
        onRow.title("打开 / 开机");
        onRow.desc("执行名称含「开」的动作");
        onRow.chevron(true);
        onRow.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                invoke("on", null);
            }
        });
        c.addRow(onRow);

        MenuRow offRow = new MenuRow(act, MenuRow.STYLE_CARD);
        offRow.position(false, false);
        offRow.icon(Icons.CLOSE, Palette.PINK_SOFT, Palette.PINK_DEEP);
        offRow.title("关闭 / 关机");
        offRow.desc("执行名称含「关 / 停」的动作");
        offRow.chevron(true);
        offRow.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                invoke("off", null);
            }
        });
        c.addRow(offRow);

        MenuRow statusRow = new MenuRow(act, MenuRow.STYLE_CARD);
        statusRow.position(false, true);
        statusRow.icon(Icons.REFRESH, Palette.PINK_SOFT, Palette.PINK_DEEP);
        statusRow.title("查询状态");
        statusRow.chevron(true);
        statusRow.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                invoke("状态", null);
            }
        });
        c.addRow(statusRow);

        // ------------------------------------------------------------ 带参数
        section("带参数动作（亮度 / 温度 / 模式等）");
        fValue = field("参数值", "例如 80、cool、30 分钟", "", 1);
        ghostButton("用该参数执行下一个点选的动作", null);

        // ------------------------------------------------------------ 全部动作
        section("全部动作（" + device.actions.size() + "）");
        CardList ac = newCard(0);
        for (int i = 0; i < device.actions.size(); i++) {
            final SmartDevice.Action action = device.actions.get(i);
            MenuRow r = new MenuRow(act, MenuRow.STYLE_CARD);
            r.position(i == 0, i == device.actions.size() - 1);
            r.icon(Icons.DOT, Palette.PINK_SOFT, Palette.PINK_DEEP);
            r.title(action.name);
            r.desc(action.method + " " + action.path
                    + (action.body != null && action.body.length() > 0 ? "  body=" + action.body : ""));
            r.chevron(true);
            r.setOnClickListener(new View.OnClickListener() {
                public void onClick(View v) {
                    String value = fValue.text();
                    invoke(action.name, value.length() == 0 ? null : value);
                }
            });
            ac.addRow(r);
        }

        note("AI 在对话里也能控制这台设备，直接说「把客厅插座关掉」即可。");

        // ------------------------------------------------------------ 危险区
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
                DeviceStore.remove(act, deviceId);
                act.toast("已删除 " + device.name);
                act.pop();
            }
        });
        danger.addRow(del);
    }

    /** 后台执行 HTTP 动作。 */
    private void invoke(final String actionName, final String value) {
        final SmartDevice d = device;
        act.toast("正在执行：" + actionName);
        new Thread(new Runnable() {
            public void run() {
                final DeviceController.ExecResult r = DeviceController.invoke(d, actionName, value);
                act.runOnUiThread(new Runnable() {
                    public void run() {
                        act.toast(r.ok ? r.message : "失败：" + r.message);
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
