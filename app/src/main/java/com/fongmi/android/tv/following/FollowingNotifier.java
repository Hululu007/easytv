package com.fongmi.android.tv.following;

import android.Manifest;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;

import androidx.core.app.NotificationChannelCompat;
import androidx.core.app.NotificationCompat;
import androidx.core.app.NotificationManagerCompat;
import androidx.core.content.ContextCompat;

import com.fongmi.android.tv.App;
import com.fongmi.android.tv.R;
import com.fongmi.android.tv.ui.activity.FollowingActivity;
import com.fongmi.android.tv.core.AppContext;

public final class FollowingNotifier {

    public static final String CHANNEL_ID = "webhtv.following.updates";

    private FollowingNotifier() {
    }

    public static void createChannel() {
        NotificationManagerCompat manager = NotificationManagerCompat.from(AppContext.current().context());
        manager.createNotificationChannel(new NotificationChannelCompat.Builder(CHANNEL_ID, NotificationManagerCompat.IMPORTANCE_DEFAULT)
                .setName(AppContext.current().context().getString(R.string.following_channel_name))
                .setDescription(AppContext.current().context().getString(R.string.following_channel_description))
                .build());
    }

    public static boolean canNotify() {
        return FollowingSettings.isEnabled() && FollowingSettings.isNotificationsEnabled()
                && ContextCompat.checkSelfPermission(AppContext.current().context(), Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
                && NotificationManagerCompat.from(AppContext.current().context()).areNotificationsEnabled();
    }

    public static boolean notifyUpdate(Following item, FollowingSource source) {
        // Keep the database-derived site state fresh while the user is already looking at the app;
        // defer the system notification until the next background check.
        if (App.activity() != null) return false;
        if (item == null || !FollowingUpdatePolicy.shouldNotify(item) || !canNotify()) return false;
        createChannel();
        Intent intent = FollowingActivity.intent(AppContext.current().context(), item.identityKey);
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        PendingIntent pending = PendingIntent.getActivity(AppContext.current().context(), item.identityKey.hashCode(), intent,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        String text = AppContext.current().context().getString(R.string.following_notification_text,
                FollowingUpdatePolicy.releasedEpisode(item),
                source == null ? 0 : source.playableEpisode);
        NotificationCompat.Builder builder = new NotificationCompat.Builder(AppContext.current().context(), CHANNEL_ID)
                .setSmallIcon(R.drawable.ic_home_following)
                .setContentTitle(AppContext.current().context().getString(R.string.following_notification_title, item.vodName))
                .setContentText(text)
                .setStyle(new NotificationCompat.BigTextStyle().bigText(text))
                .setAutoCancel(true)
                .setContentIntent(pending)
                .setPriority(NotificationCompat.PRIORITY_DEFAULT);
        NotificationManagerCompat.from(AppContext.current().context()).notify(item.identityKey.hashCode(), builder.build());
        FollowingUpdatePolicy.markNotified(item, System.currentTimeMillis());
        return true;
    }
}
