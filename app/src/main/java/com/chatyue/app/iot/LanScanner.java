package com.chatyue.app.iot;

import android.content.Context;
import android.net.wifi.WifiManager;
import android.os.Handler;
import android.os.Looper;

import java.net.InetSocketAddress;
import java.net.Socket;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * 局域网设备扫描 —— 基于 WiFi DhcpInfo 推导 /24 网段，
 * 用线程池对 1~254 号主机做常见 HTTP 端口 TCP 握手探测。
 *
 * 经验对齐：
 *   - 只扫当前 WiFi 同网段，不做跨网段猜测；
 *   - 配对/连接端口分开建模（这里只负责"发现主机"）；
 *   - 结果通过主线程 Handler 回调，UI 可直接刷新。
 */
public class LanScanner {

    public interface Callback {
        void onProgress(int done, int total);

        void onFound(String ip, int port);

        void onComplete(List<String> hosts);
    }

    private static final int[] PORTS = new int[]{80, 8080, 81};
    private static final int TIMEOUT_MS = 450;

    private ExecutorService pool;
    private final List<Future<?>> futures = new ArrayList<Future<?>>();
    private volatile boolean cancelled = false;
    private final Handler main = new Handler(Looper.getMainLooper());

    /** 启动扫描（异步）。返回 false 表示当前不在 WiFi 环境。 */
    public boolean start(Context ctx, final Callback cb) {
        String prefix = currentSubnetPrefix(ctx);
        if (prefix == null) return false;

        cancelled = false;
        pool = Executors.newFixedThreadPool(24);
        final List<String> found = new ArrayList<String>();
        final AtomicInteger done = new AtomicInteger(0);
        final int total = 254;

        for (int i = 1; i <= 254; i++) {
            final String ip = prefix + "." + i;
            futures.add(pool.submit(new Runnable() {
                public void run() {
                    if (cancelled) return;
                    for (int port : PORTS) {
                        if (cancelled) return;
                        Socket s = null;
                        try {
                            s = new Socket();
                            s.connect(new InetSocketAddress(ip, port), TIMEOUT_MS);
                            final String host = ip + ":" + port;
                            synchronized (found) {
                                found.add(host);
                            }
                            main.post(new Runnable() {
                                public void run() {
                                    if (!cancelled) cb.onFound(ip, port);
                                }
                            });
                            break; // 该主机只要有一个端口通就算发现
                        } catch (Throwable ignored) {
                        } finally {
                            if (s != null) try {
                                s.close();
                            } catch (Throwable ignored) {
                            }
                        }
                    }
                    final int d = done.incrementAndGet();
                    main.post(new Runnable() {
                        public void run() {
                            if (!cancelled) cb.onProgress(d, total);
                        }
                    });
                }
            }));
        }

        pool.submit(new Runnable() {
            public void run() {
                for (Future<?> f : futures) {
                    try {
                        f.get();
                    } catch (Throwable ignored) {
                    }
                }
                main.post(new Runnable() {
                    public void run() {
                        if (!cancelled) cb.onComplete(new ArrayList<String>(found));
                    }
                });
            }
        });
        return true;
    }

    public void cancel() {
        cancelled = true;
        if (pool != null) pool.shutdownNow();
    }

    /** 返回当前 WiFi 的 /24 前缀，如 "192.168.1"；非 WiFi 环境返回 null。 */
    public static String currentSubnetPrefix(Context ctx) {
        try {
            WifiManager wm = (WifiManager) ctx.getApplicationContext()
                    .getSystemService(Context.WIFI_SERVICE);
            if (wm == null) return null;
            android.net.DhcpInfo info = wm.getDhcpInfo();
            if (info == null || info.ipAddress == 0) return null;
            int ip = info.ipAddress; // 小端序
            int a = ip & 0xff;
            int b = (ip >> 8) & 0xff;
            int c = (ip >> 16) & 0xff;
            return a + "." + b + "." + c;
        } catch (Throwable t) {
            return null;
        }
    }
}
