package com.chatyue.app.reminder;

import android.app.Activity;
import android.app.NotificationManager;
import android.content.Context;
import android.content.Intent;
import android.media.AudioManager;
import android.media.MediaPlayer;
import android.media.RingtoneManager;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.PowerManager;
import android.view.Gravity;
import android.view.View;
import android.view.Window;
import android.view.WindowManager;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.lang.reflect.Method;

/**
 * 提醒弹窗 Activity —— 闹钟到点时全屏弹出，循环播放大音量铃声，
 * 带"结束"按钮；点击停止一切并消失。
 *
 * 设计要点：
 *   - 锁屏也要能弹：用 FLAG_SHOW_WHEN_LOCKED + setShowWhenLocked/setTurnScreenOn 反射
 *   - 悬浮窗：优先 TYPE_APPLICATION_OVERLAY（API 26+），不行就 TYPE_SYSTEM_ALERT
 *     （API 低版本），再不行就普通 TYPE_APPLICATION
 *   - 声音：MediaPlayer + STREAM_ALARM 流，播放系统默认闹钟 ringtone，音量拉满，循环
 */
public class ReminderDialogActivity extends Activity {

    private MediaPlayer mp;
    private PowerManager.WakeLock wl;
    private String reminderId;
    private boolean finished = false;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        Intent i = getIntent();
        reminderId = i.getStringExtra(Reminders.EXTRA_ID);
        String title = i.getStringExtra(Reminders.EXTRA_TITLE);
        String desc = i.getStringExtra(Reminders.EXTRA_DESC);
        if (title == null || title.length() == 0) title = "ChatYUE 提醒";

        // ============================================================= 窗口设置
        Window w = getWindow();
        w.addFlags(WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON
                | WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED
                | WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON
                | WindowManager.LayoutParams.FLAG_DISMISS_KEYGUARD);

        // API 27+ 的正式锁屏 API（反射，避免 target SDK 问题）
        if (Build.VERSION.SDK_INT >= 27) {
            try {
                Method m = Activity.class.getMethod("setShowWhenLocked", boolean.class);
                m.invoke(this, Boolean.TRUE);
                Method t = Activity.class.getMethod("setTurnScreenOn", boolean.class);
                t.invoke(this, Boolean.TRUE);
            } catch (Throwable ignored) {}
        }

        // 悬浮窗类型 —— 逐层尝试
        trySetWindowType();

        // 亮屏唤醒锁
        try {
            PowerManager pm = (PowerManager) getSystemService(POWER_SERVICE);
            if (pm != null) {
                wl = pm.newWakeLock(PowerManager.FULL_WAKE_LOCK
                        | PowerManager.ACQUIRE_CAUSES_WAKEUP
                        | PowerManager.ON_AFTER_RELEASE, "ChatYUE:Reminder");
                wl.acquire(60 * 1000); // 最多 1 分钟
            }
        } catch (Throwable ignored) {}

        // ============================================================= 搭建 UI
        buildUi(title, desc);

        // ============================================================= 播放铃声
        playAlarmTone();
    }

    /** 逐层尝试设置悬浮窗 type */
    private void trySetWindowType() {
        try {
            // 1. API 26+ TYPE_APPLICATION_OVERLAY —— 需要 SYSTEM_ALERT_WINDOW
            if (Build.VERSION.SDK_INT >= 26 && Reminders.canDrawOverlays(this)) {
                setWindowType(2038); // TYPE_APPLICATION_OVERLAY
                return;
            }
            // 2. 旧版本 TYPE_SYSTEM_ALERT（2003）
            setWindowType(2003); // TYPE_SYSTEM_ALERT
        } catch (Throwable t) {
            // 退成默认
        }
    }

    private void setWindowType(int type) throws Exception {
        Window w = getWindow();
        WindowManager.LayoutParams lp = w.getAttributes();
        java.lang.reflect.Field typeField = WindowManager.LayoutParams.class.getField("type");
        typeField.setInt(lp, type);
        w.setAttributes(lp);
    }

    private void buildUi(String title, String desc) {
        requestWindowFeature(Window.FEATURE_NO_TITLE);
        // 全屏无状态栏
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_FULLSCREEN);

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setGravity(Gravity.CENTER);
        root.setBackgroundColor(0xFF1A1A2E);
        root.setPadding(dp(32), dp(40), dp(32), dp(40));

        // 顶部标识：纯文字，不使用 emoji
        TextView icon = new TextView(this);
        icon.setText("提醒");
        icon.setTextSize(34f);
        icon.setTextColor(0xFFFFFFFF);
        icon.setGravity(Gravity.CENTER);
        root.addView(icon, lp(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT));

        // 标题
        TextView ttl = new TextView(this);
        ttl.setText(title);
        ttl.setTextColor(0xFFFFFFFF);
        ttl.setTextSize(26f);
        ttl.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams tlp = lp(LinearLayout.LayoutParams.FILL_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        tlp.topMargin = dp(24);
        root.addView(ttl, tlp);

        // 描述
        TextView dsc = new TextView(this);
        dsc.setText(desc.length() > 0 ? desc : "到时间啦！");
        dsc.setTextColor(0xFFCCCCCC);
        dsc.setTextSize(16f);
        dsc.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams dlp = lp(LinearLayout.LayoutParams.FILL_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        dlp.topMargin = dp(12);
        root.addView(dsc, dlp);

        // 结束按钮（大大的）
        TextView btn = new TextView(this);
        btn.setText("结束");
        btn.setTextColor(0xFFFFFFFF);
        btn.setTextSize(22f);
        btn.setGravity(Gravity.CENTER);
        btn.setBackgroundColor(0xFFE2658F);
        LinearLayout.LayoutParams blp = lp(dp(160), dp(64));
        blp.topMargin = dp(48);
        btn.setLayoutParams(blp);
        btn.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                finishAlarm();
            }
        });
        root.addView(btn, blp);

        setContentView(root);
    }

    private void playAlarmTone() {
        try {
            Uri ring = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM);
            if (ring == null) ring = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION);
            if (ring == null) ring = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE);
            if (ring == null) return;

            mp = new MediaPlayer();
            mp.setAudioStreamType(AudioManager.STREAM_ALARM);
            mp.setDataSource(this, ring);
            mp.setLooping(true);
            AudioManager am = (AudioManager) getSystemService(AUDIO_SERVICE);
            if (am != null) {
                // 把闹钟流音量拉满（不影响其他流）
                int max = am.getStreamMaxVolume(AudioManager.STREAM_ALARM);
                am.setStreamVolume(AudioManager.STREAM_ALARM, max, 0);
            }
            mp.prepare();
            mp.start();
        } catch (Throwable t) {
            // fallback：用通知声音
            try {
                Uri ring2 = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION);
                if (ring2 == null) return;
                mp = new MediaPlayer();
                mp.setAudioStreamType(AudioManager.STREAM_ALARM);
                mp.setDataSource(this, ring2);
                mp.setLooping(true);
                mp.prepare();
                mp.start();
            } catch (Throwable ignored) {}
        }
    }

    private void finishAlarm() {
        if (finished) return;
        finished = true;

        // 停声音
        if (mp != null) {
            try { mp.stop(); mp.release(); } catch (Throwable ignored) {}
            mp = null;
        }
        // 释放 wakelock
        if (wl != null) {
            try { wl.release(); } catch (Throwable ignored) {}
            wl = null;
        }
        // 取消通知
        if (reminderId != null) {
            try {
                NotificationManager nm = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
                if (nm != null) {
                    int nid = AlarmReceiver.NOTIFY_BASE_ID
                            + Math.abs(reminderId.hashCode() % 99991);
                    nm.cancel(nid);
                }
            } catch (Throwable ignored) {}
        }
        // 关掉窗口
        finish();
        // 点一下 Home，回到桌面
        try {
            Intent home = new Intent(Intent.ACTION_MAIN);
            home.addCategory(Intent.CATEGORY_HOME);
            home.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            startActivity(home);
        } catch (Throwable ignored) {}
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        finishAlarm();
    }

    @Override
    public void onBackPressed() {
        finishAlarm();
    }

    // ============================================================= 工具

    private int dp(int v) {
        return (int) (v * getResources().getDisplayMetrics().density);
    }

    private LinearLayout.LayoutParams lp(int w, int h) {
        return new LinearLayout.LayoutParams(w, h);
    }
}
