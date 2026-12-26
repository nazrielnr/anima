package id.anima;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.os.Build;
import android.os.Bundle;

import java.util.HashSet;
import java.util.Set;

/**
 * Messages that the head unit sends to all apps. Each rule names the action and the extra; an extra made of bytes is read like a message of a CAN box.
 * Option: listen (further actions, which no rule asks for yet, for those who look for signals).
 */
final class BroadcastSource extends Source {
    private boolean listens;

    BroadcastSource(CarSignals hub, int number, Profile.Source s) { super(hub, number, s); }

    private final BroadcastReceiver ear = new BroadcastReceiver() {
        @Override public void onReceive(Context c, Intent i) {
            Bundle all = i.getExtras();
            if (all == null) return;
            Set<String> bytes = new HashSet<>();
            unasked(i.getAction(), all);
            for (Rule r : what.rules) {
                if (!i.getAction().equals(r.action) || r.key == null) continue;
                Object v;
                try {
                    v = all.get(r.key);
                } catch (RuntimeException e) { // of a class that this app does not have
                    continue;
                }
                if (v instanceof byte[]) {
                    if (bytes.add(r.key)) hub.bytes(BroadcastSource.this, -1, (byte[]) v);
                } else if (v != null) hub.value(BroadcastSource.this, r, v instanceof Boolean ? r.of((Boolean) v ? 1 : 0) : v instanceof Number ? r.of(((Number) v).doubleValue()) : r.of(v.toString()), r.action + " " + r.key, v.toString());
            }
        }
    };

    private void unasked(String action, Bundle all) {
        if (!wanted.contains(action)) return;
        try {
            for (String key : all.keySet()) {
                boolean asked = false;
                for (Rule r : what.rules) asked |= action.equals(r.action) && key.equals(r.key);
                Object v = all.get(key);
                if (asked || v == null) continue;
                if (v instanceof byte[]) hub.bytes(this, -1, (byte[]) v);
                else hub.unasked(this, action + " " + key, v.toString());
            }
        } catch (RuntimeException ignored) { // it holds something of a class that this app does not have
        }
    }

    /** What is listened to although no rule asks for it. */
    private final Set<String> wanted = new HashSet<>();

    @Override void start() {
        IntentFilter f = new IntentFilter();
        org.json.JSONArray more = what.options.optJSONArray("listen");
        for (int i = 0; more != null && i < more.length(); i++) {
            wanted.add(more.optString(i));
            f.addAction(more.optString(i));
        }
        for (Rule r : what.rules) if (r.action != null && !f.hasAction(r.action)) f.addAction(r.action);
        if (f.countActions() == 0) return;
        if (Build.VERSION.SDK_INT >= 33) hub.context.registerReceiver(ear, f, Context.RECEIVER_EXPORTED);
        else hub.context.registerReceiver(ear, f);
        listens = true;
    }

    @Override void stop() {
        if (listens) hub.context.unregisterReceiver(ear);
        listens = false;
    }
}
