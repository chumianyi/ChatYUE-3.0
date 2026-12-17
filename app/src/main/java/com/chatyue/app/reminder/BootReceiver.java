package com.chatyue.app.reminder;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

/**
 * 开机 / 升级后重建所有还没到期的提醒闹钟。
 * 只调用 Reminders.rebuildAll() —— 它会遍历 JSON 列表重新挂 PendingIntent。
 */
public class BootReceiver extends BroadcastReceiver {
    @Override
    public void onReceive(Context ctx, Intent intent) {
        String a = intent == null ? "" : intent.getAction();
        if (Intent.ACTION_BOOT_COMPLETED.equals(a)
                || "android.intent.action.LOCKED_BOOT_COMPLETED".equals(a)
                || Intent.ACTION_MY_PACKAGE_REPLACED.equals(a)) {
            Reminders.rebuildAll(ctx);
        }
    }
}
