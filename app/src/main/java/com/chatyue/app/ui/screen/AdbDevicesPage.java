package com.chatyue.app.ui.screen;

import android.os.Build;
import android.view.View;

import com.chatyue.app.MainActivity;
import com.chatyue.app.adb.AdbDevice;
import com.chatyue.app.adb.AdbPairing;
import com.chatyue.app.adb.AdbStore;
import com.chatyue.app.core.Icons;
import com.chatyue.app.core.Palette;
import com.chatyue.app.ui.widget.CardList;
import com.chatyue.app.ui.widget.FieldBox;
import com.chatyue.app.ui.widget.MenuRow;
import com.chatyue.app.ui.widget.Toggle;

import java.util.List;

/**
 * 无线调试设备页（经典风格）。
 *
 * 分两步向导（经验对齐：配对端口 ≠ 连接端口，必须让用户明确区分）：
 *   1. 配对：目标机 Android 11+ → 开发者选项 → 无线调试 →「使用配对码配对设备」
 *      填弹窗上显示的 IP:配对端口 + 6 位配对码
 *   2. 连接：回到无线调试主界面，填「IP 地址和端口」里的连接端口
 * 本功能最低 Android 5.0 使用；被连接的目标机必须 Android 11+。
 */
public class AdbDevicesPage extends BasePage {

    private FieldBox fPairHost;
    private FieldBox fPairPort;
    private FieldBox fPairCode;
    private FieldBox fAlias;
    private FieldBox fHost;
    private FieldBox fPort;
    private boolean useTls = true;

    public AdbDevicesPage(MainActivity a) {
        super(a, "无线调试", "AI 远程控制另一台安卓 11+ 设备", Icons.TERMINAL);
        build();
    }

    private void build() {
        resetContent();

        heading("无线调试", "通过 WiFi 连接并控制另一台安卓设备");

        if (Build.VERSION.SDK_INT < 21) {
            note("当前系统低于 Android 5.0，无线调试功能不可用。");
            return;
        }

        // ------------------------------------------------------------ 向导
        section("配对前在目标手机上操作");
        note("1. 设置 → 关于手机 → 连续点 7 次版本号，开启开发者选项\n"
                + "2. 系统 → 开发者选项 → 打开「无线调试」（需 Android 11 以上）\n"
                + "3. 点「使用配对码配对设备」，屏幕会显示 IP、配对端口和 6 位配对码\n"
                + "4. 配对码有效期很短，弹出后尽快回到本页完成配对");

        // ------------------------------------------------------------ 1. 配对
        section("1. 配对新设备（Android 11+）");
        boolean paired = AdbStore.hasPairedIdentity(act);
        note(paired ? "本机已有配对身份，可配对更多设备或直接连接已授权设备"
                : "尚未配对，先完成一次配对才能控制 Android 11+ 设备");

        fPairHost = field("配对 IP", "例如 192.168.31.88", "", 1);
        fPairPort = field("配对端口（弹窗上的端口，不是连接端口）", "例如 37231", "", 1);
        fPairCode = field("6 位配对码", "例如 482913", "", 1);

        primaryButton("开始配对", new View.OnClickListener() {
            public void onClick(View v) {
                doPair();
            }
        });

        // ------------------------------------------------------------ 2. 连接
        section("2. 添加 / 连接设备");
        fAlias = field("设备别名（AI 用它指定设备）", "例如：卧室手机", "", 1);
        fHost = field("连接 IP", "例如 192.168.31.88", "", 1);
        fPort = field("连接端口（无线调试主界面显示的端口）", "例如 37127", "", 1);

        CardList tlsCard = newCard(0);
        toggleRow(Icons.LOCK, "TLS 加密连接", "Android 11+ 配对后保持开启；老设备关闭",
                useTls, new Toggle.Listener() {
                    public void onToggle(boolean on) {
                        useTls = on;
                    }
                });

        primaryButton("保存并测试连接", new View.OnClickListener() {
            public void onClick(View v) {
                doConnect();
            }
        });

        // ------------------------------------------------------------ 设备列表
        section("已保存设备");
        List<AdbDevice> devices = AdbStore.all(act);
        if (devices.isEmpty()) {
            note("还没有设备。");
        } else {
            CardList c = newCard(0);
            for (int i = 0; i < devices.size(); i++) {
                final AdbDevice d = devices.get(i);
                MenuRow r = new MenuRow(act, MenuRow.STYLE_CARD);
                r.position(i == 0, i == devices.size() - 1);
                r.icon(Icons.TERMINAL, Palette.PINK_SOFT, Palette.PINK_DEEP);
                r.title(d.alias);
                r.desc(d.host + ":" + d.connectPort + (d.useTls ? " · TLS" : " · 明文")
                        + (d.lastStatus != null && d.lastStatus.length() > 0
                        ? "\n" + d.lastStatus : ""));
                r.chevron(true);
                r.setOnClickListener(new View.OnClickListener() {
                    public void onClick(View v) {
                        act.push(new AdbDeviceDetailPage(act, d.id));
                    }
                });
                c.addRow(r);
            }
        }

        note("安全说明：配对密钥仅保存在本机应用私有目录；"
                + "AI 的所有操作都通过标准 ADB shell 执行，和电脑端 adb 权限相同。");
    }

    private void doPair() {
        final String host = fPairHost.text();
        final String portStr = fPairPort.text();
        final String code = fPairCode.text();
        if (host.length() == 0 || portStr.length() == 0 || code.length() == 0) {
            act.toast("IP、配对端口、配对码都要填");
            return;
        }
        final int port;
        try {
            port = Integer.parseInt(portStr);
        } catch (Exception e) {
            act.toast("配对端口格式不对");
            return;
        }
        act.toast("正在配对…");
        new Thread(new Runnable() {
            public void run() {
                final String err = AdbPairing.pair(act, host, port, code);
                act.runOnUiThread(new Runnable() {
                    public void run() {
                        if (err == null) {
                            act.toast("配对成功，身份已保存");
                            build();
                        } else {
                            act.toast(err);
                        }
                    }
                });
            }
        }).start();
    }

    private void doConnect() {
        final String alias = fAlias.text();
        final String host = fHost.text();
        final String portStr = fPort.text();
        if (alias.length() == 0 || host.length() == 0 || portStr.length() == 0) {
            act.toast("别名、IP、连接端口都要填");
            return;
        }
        final int port;
        try {
            port = Integer.parseInt(portStr);
        } catch (Exception e) {
            act.toast("连接端口格式不对");
            return;
        }
        final AdbDevice d = new AdbDevice();
        d.alias = alias;
        d.host = host;
        d.connectPort = port;
        d.useTls = useTls;
        act.toast("正在测试连接…");
        new Thread(new Runnable() {
            public void run() {
                final String status = com.chatyue.app.adb.AdbClient.test(act, d);
                d.lastStatus = status;
                AdbStore.add(act, d);
                act.runOnUiThread(new Runnable() {
                    public void run() {
                        act.toast(status);
                        build();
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
