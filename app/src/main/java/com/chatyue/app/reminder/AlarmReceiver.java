package com.chatyue.app.reminder;

import android.app.Notification;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.media.RingtoneManager;
import android.net.Uri;
import android.os.Build;

/**
 * 闹钟触发广播接收器。只做一件事：把提醒从静默的 PendingIntent 变成
 * 用户能感知的通知 + 弹窗 Activity。之后从持久化列表里移除这条已到期提醒。
 */
public class AlarmReceiver extends BroadcastReceiver {

    public static final String CHANNEL_ID = "chatyue_reminder";
    public static final int NOTIFY_BASE_ID = 50000;

    @Override
    public void onReceive(Context ctx, Intent intent) {
        String id = intent.getStringExtra(Reminders.EXTRA_ID);
        String title = intent.getStringExtra(Reminders.EXTRA_TITLE);
        String desc = intent.getStringExtra(Reminders.EXTRA_DESC);

        if (id == null) return;
        if (title == null || title.length() == 0) title = "ChatYUE 提醒";

        // 1. 发通知
        NotificationManager nm = (NotificationManager) ctx.getSystemService(Context.NOTIFICATION_SERVICE);
        if (nm != null) {
            ensureChannel(ctx, nm);
            Intent dialog = new Intent(ctx, ReminderDialogActivity.class);
            dialog.setFlags(Intent.FLAG_ACTIVITY_NEW_TASK
                    | Intent.FLAG_ACTIVITY_CLEAR_TOP
                    | Intent.FLAG_ACTIVITY_SINGLE_TOP);
            dialog.putExtra(Reminders.EXTRA_ID, id);
            dialog.putExtra(Reminders.EXTRA_TITLE, title);
            dialog.putExtra(Reminders.EXTRA_DESC, desc);
            dialog.setData(Uri.parse("chatyue://reminder/dialog/" + id));

            int flags = PendingIntent.FLAG_UPDATE_CURRENT;
            if (Build.VERSION.SDK_INT >= 23) flags |= PendingIntent.FLAG_IMMUTABLE;
            PendingIntent pi = PendingIntent.getActivity(ctx,
                    Reminders.reqCode(id), dialog, flags);

            Notification.Builder nb = new Notification.Builder(ctx, CHANNEL_ID)
                    .setSmallIcon(android.R.drawable.ic_lock_idle_alarm)
                    .setContentTitle(title)
                    .setContentText(desc.length() > 0 ? desc : "点击查看")
                    .setStyle(new Notification.BigTextStyle().bigText(desc.length() > 0 ? desc : "到时间啦！"))
                    .setPriority(Notification.PRIORITY_MAX)
                    .setCategory(Notification.CATEGORY_ALARM)
                    .setAutoCancel(false)
                    .setOngoing(true)
                    .setFullScreenIntent(pi, true)
                    .setContentIntent(pi);
            if (Build.VERSION.SDK_INT >= 21) {
                nb.setVibrate(new long[]{0, 500, 200, 500, 200, 500});
            }
            Notification n = nb.build();
            int nid = NOTIFY_BASE_ID + Math.abs(id.hashCode() % 99991);
            nm.notify(nid, n);
        }

        // 2. 立即尝试拉起弹窗 Activity（锁屏也要弹）
        try {
            Intent dialog = new Intent(ctx, ReminderDialogActivity.class);
            dialog.setFlags(Intent.FLAG_ACTIVITY_NEW_TASK
                    | Intent.FLAG_ACTIVITY_CLEAR_TOP
                    | Intent.FLAG_ACTIVITY_SINGLE_TOP);
            dialog.putExtra(Reminders.EXTRA_ID, id);
            dialog.putExtra(Reminders.EXTRA_TITLE, title);
            dialog.putExtra(Reminders.EXTRA_DESC, desc);
            dialog.setData(Uri.parse("chatyue://reminder/dialog/" + id));
            ctx.startActivity(dialog);
        } catch (Throwable ignored) {}

        // 3. 从持久化列表移除
        Reminders.fire(ctx, id);
    }

    /** Android 8+ 必须创建通知渠道；API 26 之前走空实现 */
    public static void ensureChannel(Context ctx, NotificationManager nm) {
        if (Build.VERSION.SDK_INT < 26) return;
        try {
            android.app.NotificationChannel ch = nm.getNotificationChannel(CHANNEL_ID);
            if (ch != null) return;
            ch = new android.app.NotificationChannel(CHANNEL_ID,
                    "ChatYUE 提醒",
                    android.app.NotificationManager.IMPORTANCE_HIGH);
            ch.setDescription("AI 为你设置的定时提醒到点时会弹出通知和弹窗");
            ch.enableVibration(true);
            ch.setVibrationPattern(new long[]{0, 500, 200, 500, 200, 500});
            Uri sound = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM);
            if (sound != null) ch.setSound(sound, new android.media.AudioAttributes.Builder()
                    .setUsage(android.media.AudioAttributes.USAGE_ALARM)
                    .setContentType(android.media.AudioAttributes.CONTENT_TYPE_SONIFICATION)
                    .build());
            ch.setShowBadge(true);
            nm.createNotificationChannel(ch);
        } catch (Throwable ignored) {}
    }
}
