package com.chatyue.app.ui.screen;

import android.os.Build;
import android.view.View;

import com.chatyue.app.MainActivity;
import com.chatyue.app.core.Icons;
import com.chatyue.app.core.Palette;
import com.chatyue.app.iot.DeviceStore;
import com.chatyue.app.iot.DeviceTypes;
import com.chatyue.app.iot.LanScanner;
import com.chatyue.app.iot.SmartDevice;
import com.chatyue.app.ui.widget.CardList;
import com.chatyue.app.ui.widget.FieldBox;
import com.chatyue.app.ui.widget.MenuRow;
import com.chatyue.app.ui.widget.SoftButton;

import java.util.List;

/**
 * 智能设备页（经典风格）。
 * 功能：设备列表、按模板添加、局域网主机扫描、同网段提示。
 * 整套功能最低 Android 5.0（API 21），低版本只显示提示。
 */
public class SmartDevicesPage extends BasePage {

    private FieldBox fName;
    private FieldBox fHost;
    private FieldBox fPort;
    private MenuRow typeRow;
    private int typeIndex = 0;
    private CardList scanCard;
    private SoftButton scanBtn;
    private LanScanner scanner;

    public SmartDevicesPage(MainActivity a) {
        super(a, "智能设备", "AI 控制插座 / 灯 / 电饭煲等局域网设备", Icons.SERVER);
        build();
    }

    private void build() {
        resetContent();

        if (Build.VERSION.SDK_INT < 21) {
            heading("智能设备", "需要 Android 5.0 以上系统");
            note("当前系统版本过低，智能设备控制不可用。升级到 Android 5.0（API 21）及以上即可使用。");
            return;
        }

        heading("智能设备", "同一 WiFi 下的 HTTP 可控设备，AI 可直接帮你开关");

        // ------------------------------------------------------------ 已添加
        section("已添加设备");
        List<SmartDevice> devices = DeviceStore.all(act);
        if (devices.isEmpty()) {
            note("还没有设备，在下方添加第一台。");
        } else {
            CardList c = newCard(0);
            for (int i = 0; i < devices.size(); i++) {
                final SmartDevice d = devices.get(i);
                MenuRow r = new MenuRow(act, MenuRow.STYLE_CARD);
                r.position(i == 0, i == devices.size() - 1);
                r.divider(i < devices.size() - 1);
                r.icon(Icons.SERVER, Palette.PINK_SOFT, Palette.PINK_DEEP);
                r.title(d.name);
                r.desc(DeviceTypes.labelOf(d.type) + " · " + d.host + ":" + d.port
                        + " · " + d.actions.size() + " 个动作");
                r.chevron(true);
                r.setOnClickListener(new View.OnClickListener() {
                    public void onClick(View v) {
                        act.push(new DeviceDetailPage(act, d.id));
                    }
                });
                c.addRow(r);
            }
        }

        // ------------------------------------------------------------ 添加
        section("添加设备");
        final List<DeviceTypes.Type> types = DeviceTypes.all();

        typeRow = new MenuRow(act, MenuRow.STYLE_CARD);
        typeRow.position(true, false);
        typeRow.icon(Icons.PALETTE, Palette.PINK_SOFT, Palette.PINK_DEEP);
        typeRow.title("设备类型");
        typeRow.value(types.get(0).label);
        typeRow.chevron(true);
        typeRow.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                typeIndex = (typeIndex + 1) % types.size();
                DeviceTypes.Type t = types.get(typeIndex);
                typeRow.value(t.label);
            }
        });
        CardList addCard = newCard(0);
        addCard.addRow(typeRow);
        note("点类型行可循环切换；不同类型自带不同的默认动作模板。");

        fName = field("设备名称（AI 用这个名字识别它）", "例如：客厅插座", "", 1);
        fHost = field("设备 IP 地址", "例如 192.168.1.20", "", 1);
        fPort = field("端口", "80", "80", 1);

        primaryButton("添加设备", new View.OnClickListener() {
            public void onClick(View v) {
                addDevice(types.get(typeIndex));
            }
        });

        // ------------------------------------------------------------ 扫描
        section("局域网扫描");
        scanCard = newCard(0);
        MenuRow scanHint = new MenuRow(act, MenuRow.STYLE_CARD);
        scanHint.position(true, true);
        scanHint.icon(Icons.SEARCH, Palette.PINK_SOFT, Palette.PINK_DEEP);
        scanHint.title("扫描当前 WiFi 网段");
        String prefix = LanScanner.currentSubnetPrefix(act);
        scanHint.desc(prefix == null ? "未连接 WiFi，无法扫描" : "当前网段：" + prefix + ".1 ~ 254");
        scanHint.chevron(false);
        scanCard.addRow(scanHint);

        scanBtn = ghostButton("开始扫描（80 / 8080 / 81 端口）", new View.OnClickListener() {
            public void onClick(View v) {
                startScan();
            }
        });

        note("支持 Shelly 插座原生协议，以及 ESPHome / HomeAssistant / 自制 ESP 固件等"
                + "一切提供 HTTP 接口的设备。设备和手机必须在同一个 WiFi。");
    }

    private void addDevice(DeviceTypes.Type t) {
        String name = fName.text();
        String host = fHost.text();
        String portStr = fPort.text();
        if (name.length() == 0 || host.length() == 0) {
            act.toast("名称和 IP 不能为空");
            return;
        }
        int port = 80;
        try {
            port = Integer.parseInt(portStr.length() == 0 ? "80" : portStr);
        } catch (Exception e) {
            act.toast("端口格式不对");
            return;
        }
        SmartDevice d = new SmartDevice();
        d.name = name;
        d.host = host;
        d.port = port;
        d.type = t.key;
        d.actions = DeviceTypes.defaultActions(t.key);
        DeviceStore.add(act, d);
        act.toast("已添加：" + name);
        build();
    }

    private void startScan() {
        if (scanner != null) {
            scanner.cancel();
        }
        scanner = new LanScanner();
        // 重建扫描结果区（注意：要清内部 column，不能把 column 本身删掉）
        scanCard.column().removeAllViews();
        MenuRow scanning = new MenuRow(act, MenuRow.STYLE_CARD);
        scanning.position(true, true);
        scanning.icon(Icons.WAIT, Palette.PINK_SOFT, Palette.PINK_DEEP);
        scanning.title("扫描中… 0/254");
        scanning.chevron(false);
        scanCard.addRow(scanning);
        scanBtn.setText("扫描进行中，点此取消");

        final MenuRow progressRow = scanning;
        boolean ok = scanner.start(act, new LanScanner.Callback() {
            public void onProgress(int done, int total) {
                progressRow.title("扫描中… " + done + "/" + total);
            }

            public void onFound(final String ip, int port) {
                final MenuRow r = new MenuRow(act, MenuRow.STYLE_CARD);
                r.position(false, false);
                r.icon(Icons.GLOBE, Palette.PINK_SOFT, Palette.PINK_DEEP);
                r.title(ip + ":" + port);
                r.desc("点击填入 IP");
                r.chevron(true);
                r.setOnClickListener(new View.OnClickListener() {
                    public void onClick(View v) {
                        fHost.edit.setText(ip);
                        fPort.edit.setText(String.valueOf(port));
                        act.toast("已填入 " + ip);
                    }
                });
                scanCard.addRow(r);
            }

            public void onComplete(List<String> hosts) {
                progressRow.title("扫描完成，发现 " + hosts.size() + " 台主机");
                scanBtn.setText("重新扫描");
                if (hosts.isEmpty()) {
                    act.toast("没发现开放 HTTP 端口的主机");
                }
            }
        });
        if (!ok) {
            act.toast("当前未连接 WiFi，无法扫描");
            build();
        }
    }

    @Override
    public void onPageShown() {
        build();
    }
}
