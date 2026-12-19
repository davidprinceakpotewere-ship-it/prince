package com.stjoseph.phone;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

/** Runs the periodic GitHub update check even when the app is closed. */
public class UpdateCheckerReceiver extends BroadcastReceiver {
    @Override
    public void onReceive(final Context context, Intent intent) {
        final PendingResult result = goAsync();
        new Thread(() -> {
            try {
                UpdateUtil.checkAndNotify(context);
            } catch (Exception ignored) {
            } finally {
                result.finish();
            }
        }, "sj-update-check").start();
    }
}
