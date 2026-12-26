package id.anima;

import android.content.ContentResolver;
import android.database.ContentObserver;
import android.net.Uri;
import android.provider.Settings;

/** What the head unit's own system keeps in Android's settings, such as the wire for reverse and the lamps. Each rule names a table and a key. */
final class SettingsSource extends Source {
    private final ContentObserver changes;

    SettingsSource(CarSignals hub, int number, Profile.Source s) {
        super(hub, number, s);
        changes = new ContentObserver(hub.main) {
            @Override public void onChange(boolean self) { all(); }
        };
    }

    static String read(ContentResolver r, String table, String key) {
        try {
            return table.equals("global") ? Settings.Global.getString(r, key) : table.equals("secure") ? Settings.Secure.getString(r, key) : Settings.System.getString(r, key);
        } catch (RuntimeException e) { // newer Android does not show every key to every app
            return null;
        }
    }

    @Override void start() {
        for (Rule r : what.rules) if (r.key != null) try {
            Uri u = r.table.equals("global") ? Settings.Global.getUriFor(r.key) : r.table.equals("secure") ? Settings.Secure.getUriFor(r.key) : Settings.System.getUriFor(r.key);
            hub.context.getContentResolver().registerContentObserver(u, false, changes);
        } catch (RuntimeException ignored) { }
        all();
    }

    @Override void stop() { hub.context.getContentResolver().unregisterContentObserver(changes); }

    /** A better source may have fallen silent: then these hold again. */
    @Override void tick(long now) { all(); }

    private void all() {
        boolean any = false;
        for (Rule r : what.rules) {
            String v = r.key == null ? null : read(hub.context.getContentResolver(), r.table, r.key);
            if (v == null) continue;
            any = true;
            hub.value(this, r, r.of(v), r.key, v);
        }
        hub.steady(this, any);
        is(any ? SPEAKS : WAITS, null);
    }
}
