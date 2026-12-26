package id.anima;

import android.content.Context;
import android.provider.Settings;
import android.service.notification.NotificationListenerService;

/** Does nothing by itself: only an app with such a service, once it is allowed, may see which app plays music (see Media). */
public final class Ears extends NotificationListenerService {
    static boolean allowed(Context c) {
        String all = Settings.Secure.getString(c.getContentResolver(), "enabled_notification_listeners");
        return all != null && (":" + all).contains(":" + c.getPackageName() + "/");
    }
}
