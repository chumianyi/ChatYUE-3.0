package com.chatyue.app.ui.screen;

import android.net.Uri;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.view.View;
import android.widget.FrameLayout;

import com.chatyue.app.MainActivity;
import com.chatyue.app.core.Icons;
import com.chatyue.app.core.Palette;
import com.chatyue.app.core.Ui;
import com.chatyue.app.data.Account;
import com.chatyue.app.data.Providers;
import com.chatyue.app.ui.overlay.Dialog;
import com.chatyue.app.ui.widget.CardList;
import com.chatyue.app.ui.widget.MenuRow;

import java.util.Random;

/**
 * 5.1 登录页（开放平台标准授权流程）：
 * - 未登录：全屏 WebView 打开 /auth 授权页，shouldOverrideUrlLoading 拦截
 *   chatyue://oauth 回调，解析 key + 用户 JSON 后落库并回到账户卡片。
 *   顶栏右上角刷新按钮可在流程卡住时重新发起授权。
 * - 已登录：BasePage 标准卡片（额度 / 签到 / API Key / 退出）。
 */
public class AccountPage extends BasePage {

    private WebView web;
    private final String state;

    public AccountPage(MainActivity a) {
        // 四参：title, subtitle, rightIcon（未登录时作为「重新发起授权」按钮）
        super(a, "登录 ChatYUE", null, Icons.REFRESH);
        state = "cy-" + System.currentTimeMillis() + "-" + new Random().nextInt(65535);
        if (bar.right != null) bar.right.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                if (web != null) web.loadUrl(Account.authUrl(state));
            }
        });

        if (Account.loggedIn(act)) {
            buildAccountCard();
        } else {
            // 拿掉 BasePage 的 ScrollView 骨架，WebView 自己全屏铺
            removeView(scroll);

            web = new WebView(act);
            WebSettings s = web.getSettings();
            s.setJavaScriptEnabled(true);
            s.setJavaScriptCanOpenWindowsAutomatically(true);
            s.setDomStorageEnabled(true);
            s.setDatabaseEnabled(true);
            s.setUseWideViewPort(true);
            s.setLoadWithOverviewMode(true);
            web.setWebViewClient(new WebViewClient() {
                // 只重写 String 版本：minSdk 3 全版本可用，API 21+ 新签名默认会转调它
                public boolean shouldOverrideUrlLoading(WebView v, String url) {
                    if (url != null && url.startsWith(Account.CALLBACK_SCHEME)) {
                        handleAuthCallback(url);
                        return true;
                    }
                    return false;
                }
            });

            // 从顶栏下面开始铺到底，WebView 自己滚
            FrameLayout.LayoutParams wlp = new FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.FILL_PARENT,
                    FrameLayout.LayoutParams.FILL_PARENT);
            wlp.topMargin = Ui.dp(66);
            web.setLayoutParams(wlp);
            addView(web);

            web.loadUrl(Account.authUrl(state));
        }
    }

    /** 授权回调：校验 state -> 落库 key/user -> 清历史栈 -> 重开账户页。 */
    private void handleAuthCallback(String url) {
        final Uri uri;
        try {
            uri = Uri.parse(url);
        } catch (Exception e) {
            act.toast("授权回调解析失败");
            return;
        }
        String cbState = uri.getQueryParameter("state");
        if (cbState != null && cbState.length() > 0 && !state.equals(cbState)) {
            act.toast("授权状态校验失败，请重新发起授权");
            return;
        }
        String err = Account.handleCallback(act, uri);
        if (err != null) {
            act.toast(err);
            return;
        }
        // 回调 URL 里带了 key，立刻清掉 WebView 历史栈，避免泄露
        if (web != null) {
            try {
                web.stopLoading();
                web.loadUrl("about:blank");
                web.clearHistory();
            } catch (Exception ignored) {
            }
        }
        act.toast("授权成功，正在同步账户…");
        Account.refreshInfo(act, new Account.Callback() {
            public void onResult(boolean ok, String message) {
                act.toast(ok ? "登录成功" : message);
                act.pop();
                act.openAccount();
            }
        });
    }

    private void buildAccountCard() {
        resetContent();
        heading("已登录", Account.nickname(act).length() > 0
                ? "欢迎回来，" + Account.nickname(act) : "已通过开放平台授权");

        section("账户");
        CardList c = newCard(6);

        MenuRow quota = new MenuRow(act, MenuRow.STYLE_CARD);
        quota.position(true, false);
        quota.icon(Icons.SPARKLE, Palette.PINK_SOFT, Palette.PINK_DEEP);
        quota.title("额度 / 余额");
        quota.desc(Account.quota(act).length() > 0 ? Account.quota(act) : "点击右侧刷新");
        quota.chevron(true);
        quota.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                Account.refreshInfo(act, new Account.Callback() {
                    public void onResult(boolean ok, String message) {
                        act.toast(message);
                        buildAccountCard();
                    }
                });
            }
        });
        c.addRow(quota);

        MenuRow checkin = new MenuRow(act, MenuRow.STYLE_CARD);
        checkin.position(false, false);
        checkin.divider(true);
        checkin.icon(Icons.CHECK, Palette.PINK_SOFT, Palette.PINK_DEEP);
        checkin.title("每日签到");
        checkin.desc("签到领取额度 / 奖励");
        checkin.chevron(true);
        checkin.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                Account.checkin(act, new Account.Callback() {
                    public void onResult(boolean ok, String message) {
                        act.toast(message);
                        buildAccountCard();
                    }
                });
            }
        });
        c.addRow(checkin);

        MenuRow skRow = new MenuRow(act, MenuRow.STYLE_CARD);
        skRow.position(false, true);
        skRow.icon(Icons.LOCK, Palette.PINK_SOFT, Palette.PINK_DEEP);
        skRow.title("API Key");
        String curSk = Account.sk(act);
        skRow.desc(curSk != null && curSk.length() > 0
                ? "授权已下发（" + Providers.maskKey(curSk) + "）" : "未接入，ChatYUE 用默认 key");
        skRow.chevron(true);
        skRow.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) { inputSk(); }
        });
        c.addRow(skRow);

        note("授权登录后 API Key 仅保存在本机，用于调用对话、用户信息与签到接口。");

        section("操作");
        primaryButton("刷新账户信息", new View.OnClickListener() {
            public void onClick(View v) {
                Account.refreshInfo(act, new Account.Callback() {
                    public void onResult(boolean ok, String message) {
                        act.toast(message);
                        buildAccountCard();
                    }
                });
            }
        });
        ghostButton("退出登录", new View.OnClickListener() {
            public void onClick(View v) {
                Dialog.confirm(act.root().overlay, "退出登录",
                        "会清空本机保存的 API Key 和账户资料。本地缓存的聊天数据不会受影响。",
                        "退出", new Runnable() {
                            public void run() {
                                Account.logout(act);
                                act.toast("已退出登录");
                                act.pop();
                                act.openAccount();
                            }
                        });
            }
        });
    }

    private void inputSk() {
        String cur = Account.sk(act);
        Dialog.input(act.root().overlay, "粘贴你的 API Key",
                "授权登录会自动下发；也可以手动粘贴 sk，填入即可接入你自己的额度",
                cur == null ? "" : cur,
                new Dialog.InputCallback() {
                    public void onInput(String text) {
                        String v = text == null ? "" : text.trim();
                        Account.setSk(act, v);
                        act.toast(v.length() > 0 ? "已接入你的 sk" : "已清除 sk，回到默认 key");
                        buildAccountCard();
                    }
                });
    }

    @Override
    public void onPageShown() {
        if (Account.loggedIn(act)) buildAccountCard();
    }
}
