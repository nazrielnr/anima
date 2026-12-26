package id.anima;

import android.accessibilityservice.AccessibilityService;
import android.content.ComponentName;
import android.content.Context;
import android.provider.Settings;
import android.view.KeyEvent;
import android.view.accessibility.AccessibilityEvent;

/** Hears the keys of the steering wheel while another app is in front, if the user has switched it on in Android's settings. It sees nothing but keys. */
public final class KeyService extends AccessibilityService {
    static boolean on(Context c) {
        String all = Settings.Secure.getString(c.getContentResolver(), Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES);
        return all != null && all.contains(new ComponentName(c, KeyService.class).flattenToString());
    }

    @Override protected boolean onKeyEvent(KeyEvent e) { return Buttons.now != null && Buttons.now.key(e); }
    @Override public void onAccessibilityEvent(AccessibilityEvent e) { }
    @Override public void onInterrupt() { }
}
