package tv.iqtvlite.legacy;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

/**
 * 开机自启广播接收器（仅当用户在设置中开启「开机自启」时拉起播放页）。
 */
public final class LegacyBootReceiver extends BroadcastReceiver {
    @Override
    public void onReceive(Context context, Intent intent) {
        if (context == null || intent == null) return;
        String action = intent.getAction();
        if (Intent.ACTION_BOOT_COMPLETED.equals(action) && LegacyPrefs.isAutoStartOnBoot(context)) {
            Intent launch = new Intent(context, LegacyPlayerActivity.class);
            launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
            context.startActivity(launch);
        }
    }
}
