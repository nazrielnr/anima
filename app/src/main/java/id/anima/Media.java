package id.anima;

import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.PackageManager;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.media.MediaMetadata;
import android.media.session.MediaController;
import android.media.session.MediaSessionManager;
import android.media.session.PlaybackState;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.util.Log;
import android.view.KeyEvent;

import java.io.InputStream;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** Follows whichever app is playing (radio, Bluetooth, Spotify and so on) and passes on the buttons. */
final class Media {
    interface Listener { void onMedia(); }
    interface Opener { void open(Intent i); }

    /** Players that head units bring along and that do not say what they are; all others are found by the service that a car asks for. */
    private static final String[][] KNOWN = {{"Bluetooth", "com.nwd.bt.music"}, {"Radio", "com.nwd.radio"}, {"Musik", "com.nwd.android.music.ui"},
            {"Musik", "com.microntek.music"}, {"Radio", "com.microntek.radio"}, {"Bluetooth", "com.microntek.bluetooth"}, {"Musik", "com.syu.music"}, {"Radio", "com.syu.radio"}, {"Bluetooth", "com.syu.bt"},
            {"YT Music", "com.google.android.apps.youtube.music"}, {"Spotify", "com.spotify.music"}};
    /** So many of them stand on the card. */
    private static final int OFFERED = 3;

    /** An app that plays something. */
    static final class Source {
        final String name, packageName;
        final Bitmap icon;
        final Intent start;
        Source(String name, String packageName, Bitmap icon, Intent start) {
            this.name = name;
            this.packageName = packageName;
            this.icon = icon;
            this.start = start;
        }
    }

    /** One more button of the player that is playing: its own like, shuffle and so on. */
    static final class Extra {
        final String id;
        final Bitmap icon;
        Extra(String id, Bitmap icon) {
            this.id = id;
            this.icon = icon;
        }
    }

    final List<Source> sources = new ArrayList<>();
    /** What comes next as the player tells it, and which of them plays now. */
    List<android.media.session.MediaSession.QueueItem> queue = Collections.emptyList();
    long playing = android.media.session.MediaSession.QueueItem.UNKNOWN_ID;
    List<Extra> extras = Collections.emptyList();
    private String extrasOf = "";
    /** The head unit's own players tell in these messages what they play; some of them have no media session. */
    private static final String PLAYS = "com.nwd.action.send_media_play_info", TIME = "com.nwd.action.send_media_play_time", PHONE = "com.bt.ACTION_AVRCP_MUSIC_ID3";
    /** A key of the head unit, as from its front: it reaches whatever plays, radio and phone too. */
    private static final String KEY = "com.nwd.action.ACTION_KEY_VALUE";
    private static final byte KEY_NEXT = 5, KEY_PREVIOUS = 6, KEY_TOGGLE = 7;

    private final Context context;
    private final CarState state;
    private final Listener listener;
    private final Opener opener;
    private final MediaSessionManager sessions;
    private final ComponentName ears;
    private final Handler main = new Handler(Looper.getMainLooper());
    private MediaController current;
    private String artUri;
    private long base, baseAt;
    private float rate;

    /** What a player without a session has told last. */
    private String unitTitle, unitArtist;
    private long unitAt, unitPosition, unitDuration;
    private static final long TOLD_MS = 4000;
    private final BroadcastReceiver unit = new BroadcastReceiver() {
        @Override public void onReceive(Context c, Intent i) {
            if (TIME.equals(i.getAction())) {
                unitPosition = i.getLongExtra("extra_meida_duration", 0); // spelled like this there
                unitDuration = i.getLongExtra("extra_media_total_time", 0);
                unitAt = SystemClock.elapsedRealtime();
            } else {
                boolean phone = PHONE.equals(i.getAction());
                unitTitle = i.getStringExtra(phone ? "extra_avrcp_id3_title" : "extra_media_name");
                unitArtist = i.getStringExtra(phone ? "extra_avrcp_id3_artist" : "extra_media_artist");
                unitPosition = unitDuration = 0;
            }
            if (current == null) read();
        }
    };

    private final MediaSessionManager.OnActiveSessionsChangedListener changed = this::pick;
    private final MediaController.Callback callback = new MediaController.Callback() {
        @Override public void onPlaybackStateChanged(PlaybackState s) { read(); }
        @Override public void onMetadataChanged(MediaMetadata m) { read(); }
        @Override public void onQueueChanged(List<android.media.session.MediaSession.QueueItem> q) { read(); }
        @Override public void onSessionDestroyed() { refresh(); }
    };

    Media(Context c, CarState s, Listener l, Opener opener) {
        this.opener = opener;
        context = c;
        state = s;
        listener = l;
        sessions = (MediaSessionManager) c.getSystemService(Context.MEDIA_SESSION_SERVICE);
        ears = new ComponentName(c, Ears.class);
        findSources();
    }

    /** All that can play music here: package and name. */
    static List<String[]> players(Context c) {
        PackageManager pm = c.getPackageManager();
        List<String[]> out = new java.util.ArrayList<>();
        for (java.util.Map.Entry<String, String> e : packages(pm, "").entrySet()) if (pm.getLaunchIntentForPackage(e.getKey()) != null) out.add(new String[]{e.getKey(), e.getValue() == null ? name(c, e.getKey()) : Lang.t(e.getValue())});
        return out;
    }

    static String name(Context c, String app) {
        try {
            return c.getPackageManager().getApplicationLabel(c.getPackageManager().getApplicationInfo(app, 0)).toString();
        } catch (PackageManager.NameNotFoundException gone) {
            return app;
        }
    }

    /** The one that the user has chosen, as it was when the players were looked for. */
    private String first;

    /** Looks for them again if the user has chosen another one. */
    void prefer() { if (!Prefs.text(context, Prefs.PLAYER, "").equals(first)) findSources(); }

    /** Finds the players: the one that the user likes best first, then those of the unit, then all others. */
    void findSources() {
        PackageManager pm = context.getPackageManager();
        java.util.LinkedHashMap<String, String> all = packages(pm, first = Prefs.text(context, Prefs.PLAYER, ""));
        sources.clear();
        for (java.util.Map.Entry<String, String> e : all.entrySet()) {
            Intent i = pm.getLaunchIntentForPackage(e.getKey());
            if (i == null) continue;
            try {
                String name = e.getValue() != null ? Lang.t(e.getValue()) : pm.getApplicationLabel(pm.getApplicationInfo(e.getKey(), 0)).toString();
                sources.add(new Source(name, e.getKey(), AppsView.icon(pm.getApplicationIcon(e.getKey())), i));
            } catch (PackageManager.NameNotFoundException gone) {
                Log.w(HomeActivity.TAG, "player: " + gone);
            }
        }
        int n = Math.min(OFFERED, sources.size());
        state.sourceName = new String[n];
        state.sourceIcon = new Bitmap[n];
        for (int i = 0; i < n; i++) {
            state.sourceName[i] = sources.get(i).name;
            state.sourceIcon[i] = sources.get(i).icon;
        }
    }

    private static java.util.LinkedHashMap<String, String> packages(PackageManager pm, String first) {
        java.util.LinkedHashMap<String, String> all = new java.util.LinkedHashMap<>();
        if (!first.isEmpty()) all.put(first, null);
        for (String[] k : KNOWN) all.put(k[1], k[0]);
        for (android.content.pm.ResolveInfo i : pm.queryIntentServices(new Intent("android.media.browse.MediaBrowserService"), 0)) if (!all.containsKey(i.serviceInfo.packageName)) all.put(i.serviceInfo.packageName, null);
        return all;
    }

    void openSource(int i) { if (i < sources.size()) opener.open(new Intent(sources.get(i).start)); }

    /** Songs of the demo, while the car is a played one and no player of the unit has anything to tell. */
    private FakeMusic fake;

    void play(boolean on) {
        if (on == (fake != null)) return;
        fake = on ? new FakeMusic(state) : null;
        state.playing = on;
        if (!on) state.art = null;
        read();
    }

    private boolean faked() { return fake != null && current == null && unitTitle == null; }

    /** The app that plays, or null. */
    String player() { return current == null ? null : current.getPackageName(); }

    boolean seeks() { return faked() || current != null && state.duration > 0 && current.getPlaybackState() != null && (current.getPlaybackState().getActions() & PlaybackState.ACTION_SEEK_TO) != 0; }

    void seek(long ms) {
        if (faked()) fake.seek(ms);
        if (current == null) return;
        current.getTransportControls().seekTo(ms);
        base = state.position = ms;
        baseAt = SystemClock.elapsedRealtime();
    }

    void skipTo(long id) {
        if (faked()) {
            fake.go((int) id);
            read();
        } else if (current != null) current.getTransportControls().skipToQueueItem(id);
    }

    void extra(Extra e) { if (current != null) current.getTransportControls().sendCustomAction(e.id, null); }

    /** The further buttons that the player offers, with its own signs. */
    private void extras(PlaybackState s) {
        StringBuilder of = new StringBuilder();
        if (s != null) for (PlaybackState.CustomAction a : s.getCustomActions()) of.append(a.getAction()).append(a.getIcon()).append(' ');
        if (extrasOf.equals(of.toString())) return;
        extrasOf = of.toString();
        List<Extra> out = new ArrayList<>();
        if (s != null) for (PlaybackState.CustomAction a : s.getCustomActions()) try {
            android.graphics.drawable.Drawable d = context.getPackageManager().getResourcesForApplication(current.getPackageName()).getDrawable(a.getIcon(), null);
            Bitmap b = Bitmap.createBitmap(72, 72, Bitmap.Config.ARGB_8888);
            d.setBounds(0, 0, 72, 72);
            d.draw(new android.graphics.Canvas(b));
            if (out.size() < 4) out.add(new Extra(a.getAction(), b));
        } catch (PackageManager.NameNotFoundException | RuntimeException e) {
            Log.w(HomeActivity.TAG, "player's button: " + e);
        }
        extras = out;
    }

    void start() {
        IntentFilter f = new IntentFilter(PLAYS);
        f.addAction(TIME);
        f.addAction(PHONE);
        context.registerReceiver(unit, f);
        try {
            sessions.addOnActiveSessionsChangedListener(changed, ears);
        } catch (SecurityException e) {
            Log.w(HomeActivity.TAG, "media sessions: " + e);
            read();
            return;
        }
        refresh();
    }

    void stop() {
        context.unregisterReceiver(unit);
        sessions.removeOnActiveSessionsChangedListener(changed);
        use(null);
    }

    private void refresh() {
        try { pick(sessions.getActiveSessions(ears)); } catch (SecurityException e) { Log.w(HomeActivity.TAG, "media: " + e); }
    }

    /** The one that plays wins; otherwise the last one stays instead of jumping to another app. */
    private void pick(List<MediaController> all) {
        MediaController best = null;
        boolean kept = false;
        for (MediaController c : all == null ? Collections.<MediaController>emptyList() : all) {
            if (playing(c)) { best = c; break; }
            if (current != null && c.getSessionToken().equals(current.getSessionToken())) { best = c; kept = true; }
            else if (!kept && best == null && c.getMetadata() != null) best = c;
        }
        use(best);
        read();
    }

    private void use(MediaController c) {
        if (current != null) current.unregisterCallback(callback);
        current = c;
        if (c != null) c.registerCallback(callback, main);
    }

    private static boolean playing(MediaController c) {
        PlaybackState s = c.getPlaybackState();
        return s != null && s.getState() == PlaybackState.STATE_PLAYING;
    }

    private void read() {
        if (faked()) {
            fake.tell();
            queue = fake.queue;
            playing = fake.now;
            extras(null);
            listener.onMedia();
            return;
        }
        if (current == null) {
            state.title = unitTitle;
            state.artist = unitArtist;
            state.album = null;
            queue = Collections.emptyList();
            extras(null);
            state.duration = unitDuration;
            state.position = unitPosition;
            state.playing = unitTitle != null && SystemClock.elapsedRealtime() - unitAt < TOLD_MS;
            art(null);
            listener.onMedia();
            return;
        }
        MediaMetadata m = current.getMetadata();
        state.title = text(m, MediaMetadata.METADATA_KEY_DISPLAY_TITLE, MediaMetadata.METADATA_KEY_TITLE);
        state.artist = text(m, MediaMetadata.METADATA_KEY_ARTIST, MediaMetadata.METADATA_KEY_DISPLAY_SUBTITLE);
        state.duration = m == null ? 0 : m.getLong(MediaMetadata.METADATA_KEY_DURATION);
        state.playing = playing(current);
        state.album = text(m, MediaMetadata.METADATA_KEY_ALBUM);
        PlaybackState s = current.getPlaybackState();
        queue = current.getQueue() == null ? Collections.<android.media.session.MediaSession.QueueItem>emptyList() : current.getQueue();
        playing = s == null ? -1 : s.getActiveQueueItemId();
        extras(s);
        base = state.position = s == null ? 0 : Math.max(0, s.getPosition());
        baseAt = s == null || s.getLastPositionUpdateTime() == 0 ? SystemClock.elapsedRealtime() : s.getLastPositionUpdateTime();
        rate = s == null ? 0 : s.getPlaybackSpeed();
        advance();
        art(m);
        listener.onMedia();
    }

    /** Moves the progress line on; called about once a second while something plays. */
    void advance() {
        if (faked()) {
            int was = fake.now;
            fake.advance();
            if (was != fake.now) read();
        } else if (current == null) state.playing &= SystemClock.elapsedRealtime() - unitAt < TOLD_MS;
        else if (state.playing) state.position = base + (long) ((SystemClock.elapsedRealtime() - baseAt) * rate);
    }

    private void art(MediaMetadata m) {
        Bitmap b = null;
        String uri = null;
        if (m != null) {
            for (String k : new String[]{MediaMetadata.METADATA_KEY_ALBUM_ART, MediaMetadata.METADATA_KEY_ART, MediaMetadata.METADATA_KEY_DISPLAY_ICON})
                if (b == null) b = m.getBitmap(k);
            if (b == null) uri = text(m, MediaMetadata.METADATA_KEY_ALBUM_ART_URI, MediaMetadata.METADATA_KEY_ART_URI);
        }
        if (uri != null && uri.equals(artUri)) return;
        artUri = uri;
        state.art = b;
        // Only pictures another app offers on this device; nothing is fetched from the internet here.
        if (uri == null || !uri.startsWith("content:")) return;
        String wanted = uri;
        new Thread(() -> {
            try (InputStream in = context.getContentResolver().openInputStream(Uri.parse(wanted))) {
                Bitmap loaded = BitmapFactory.decodeStream(in);
                main.post(() -> {
                    if (!wanted.equals(artUri)) return;
                    state.art = loaded;
                    listener.onMedia();
                });
            } catch (Exception e) {
                Log.w(HomeActivity.TAG, "album art: " + e);
            }
        }, "album-art").start();
    }

    private static String text(MediaMetadata m, String... keys) {
        if (m == null) return null;
        for (String k : keys) {
            CharSequence t = m.getText(k);
            if (t != null && t.length() > 0) return t.toString();
        }
        return null;
    }

    void toggle() { key(state.playing ? KeyEvent.KEYCODE_MEDIA_PAUSE : KeyEvent.KEYCODE_MEDIA_PLAY, KEY_TOGGLE); }
    void next() { key(KeyEvent.KEYCODE_MEDIA_NEXT, KEY_NEXT); }
    void previous() { key(KeyEvent.KEYCODE_MEDIA_PREVIOUS, KEY_PREVIOUS); }

    private void key(int code, byte unitKey) {
        if (faked()) {
            if (unitKey == KEY_TOGGLE) fake.toggle();
            else fake.go(fake.now + (unitKey == KEY_NEXT ? 1 : -1));
            read();
            return;
        }
        if (current == null) {
            context.sendBroadcast(new Intent(KEY).putExtra("extra_key_value", unitKey));
            return;
        }
        for (int action : new int[]{KeyEvent.ACTION_DOWN, KeyEvent.ACTION_UP}) current.dispatchMediaButtonEvent(new KeyEvent(action, code));
    }

    /** Opens the app that is playing. */
    void open() {
        if (current == null) {
            if (!sources.isEmpty()) openSource(0);
            return;
        }
        Intent i = context.getPackageManager().getLaunchIntentForPackage(current.getPackageName());
        PendingIntent p = current.getSessionActivity();
        if (i != null) opener.open(i);
        else try {
            if (p != null) p.send();
        } catch (PendingIntent.CanceledException e) {
            Log.w(HomeActivity.TAG, "open player: " + e);
        }
    }
}
