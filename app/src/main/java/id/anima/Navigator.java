package id.anima;

import android.content.Context;
import android.content.SharedPreferences;
import android.content.res.AssetManager;
import android.location.Location;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.Looper;
import android.os.SystemClock;
import android.util.Log;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.Calendar;
import java.util.List;
import java.util.Locale;

/** The navigation: finds places and ways, follows the drive, speaks, and keeps NavState up to date. */
final class Navigator {
    interface Listener {
        /** Something on the cards changed. */
        void onNavigation();
        /** Another destination or way to draw, or null for none. whole: show all of it. */
        void onRoute(NavState.Place to, Route r, boolean whole);
        /** Name of the road at a place, from the map on screen, or null. */
        String road(double lat, double lon);
    }

    private static final long RESUME_MS = 3 * 3600_000L, TYPING_MS = 600, AGAIN_MS = 6000;

    final NavState state = new NavState();
    private final CarState car;
    private final Listener listener;
    private final AssetManager assets;
    private final Places places;
    private final Voice voice;
    private final SharedPreferences learned;
    private final Handler main = new Handler(Looper.getMainLooper()), ways, web;
    private final File files;
    private final Router router;
    private Route route;
    private Guide guide;
    private Location at;
    private int planning, searching;
    private long plannedAt, namedAt;
    /** Real driving time against the router's, learned from each drive. */
    private float pace;
    /** Seconds the router gave for what has been driven since startedAt, and for the rest of this route. */
    private float planned, rest = Float.NaN;
    private long startedAt;
    /** waiting: for a first position; lost: away from the route, a new one is being looked for. */
    private boolean waiting, lost, opening;
    /** The turn whose picture the user has put away. */
    private Route.Step hidden;

    Navigator(Context c, CarState car, Listener l) {
        this.car = car;
        assets = c.getAssets();
        listener = l;
        places = new Places(c);
        voice = new Voice(c);
        learned = c.getSharedPreferences("navigation", Context.MODE_PRIVATE);
        for (Shortcut s : Shortcut.values()) if (s.own()) state.own[s.ordinal()] = places.own(s) != null;
        pace = learned.getFloat("pace", 1);
        state.muted = learned.getBoolean("muted", false);
        state.noToll = learned.getBoolean("noToll", false);
        files = new File(c.getFilesDir(), "nav");
        ways = thread("ways");
        web = thread("search");
        File roads = new File(files, "roads");
        router = new Router(new File(files, "mobil.brf"), roads);
        ways.post(() -> {
            roads.mkdirs();
            Atlas.unpack(c);
            for (String f : new String[]{"mobil.brf", "lookups.dat"})
                try (InputStream in = c.getAssets().open("nav/" + f); OutputStream out = new FileOutputStream(new File(files, f))) {
                    copy(in, out);
                } catch (IOException e) {
                    Log.e(HomeActivity.TAG, "navigation files", e);
                }
        });
    }

    private static Handler thread(String name) {
        HandlerThread t = new HandlerThread(name, android.os.Process.THREAD_PRIORITY_DEFAULT);
        t.start();
        return new Handler(t.getLooper());
    }

    boolean driving() { return state.mode == NavState.DRIVING; }
    Route route() { return route; }
    /** Latitude and longitude of the place on the route so many metres ahead of the car. */
    double[] ahead(float metres) {
        float to = Math.min(guide.done + metres, route.length());
        int i = Math.min(route.before(to), route.size() - 2);
        float part = route.at[i + 1] - route.at[i], k = part <= 0 ? 0 : (to - route.at[i]) / part;
        return new double[]{route.lat[i] + (route.lat[i + 1] - route.lat[i]) * k, route.lon[i] + (route.lon[i + 1] - route.lon[i]) * k};
    }
    float bearing() { return guide.bearing; }
    /** Metres of the route that lie behind. */
    float done() { return guide == null ? 0 : guide.done; }

    private double hereLat() { return at == null ? Double.NaN : at.getLatitude(); }
    private double hereLon() { return at == null ? Double.NaN : at.getLongitude(); }

    // ---- choosing a place

    void open() {
        state.kind = null;
        mode(NavState.SEARCH);
        type("");
    }

    private void mode(int m) {
        state.mode = m;
        car.map = m == NavState.IDLE ? CarState.MAP_FREE : m == NavState.DRIVING ? CarState.MAP_ROUTE : CarState.MAP_NEEDED;
        if (m != NavState.SEARCH) state.kind = null;
    }

    /** One of the shortcuts: the way home, or what there is nearby. */
    void shortcut(Shortcut s) {
        NavState.Place mine = s.own() ? places.own(s) : null;
        if (mine != null) go(mine);
        else if (s.own()) set(s);
        else near(s);
    }

    /** Lets the user choose the place behind their own shortcut, also once it has one. */
    void set(Shortcut s) {
        state.kind = s;
        mode(NavState.SEARCH);
        type("");
    }

    private void near(Shortcut s) {
        state.kind = s;
        mode(NavState.SEARCH);
        state.query = "";
        state.found.clear();
        state.trouble = at == null ? Lang.t("Menunggu sinyal GPS…") : null;
        state.busy = at != null;
        int id = ++searching;
        listener.onNavigation();
        if (at == null) return;
        double lat = hereLat(), lon = hereLon();
        web.post(() -> {
            List<NavState.Place> got = null;
            try {
                got = Places.near(s, lat, lon);
                Log.i(HomeActivity.TAG, s + ": " + got.size() + " places");
            } catch (Exception e) {
                Log.w(HomeActivity.TAG, "nearby: " + e);
            }
            List<NavState.Place> found = got;
            main.post(() -> {
                if (id != searching || state.mode != NavState.SEARCH) return;
                state.busy = false;
                if (found == null) state.trouble = Lang.t("Pencarian butuh internet. Coba lagi sebentar.");
                else if (found.isEmpty()) state.trouble = Lang.f("Belum ada data %s di sekitar sini.", Lang.t(s.label()).toLowerCase(Lang.locale()));
                else state.found.addAll(found);
                listener.onNavigation();
            });
        });
    }

    /** A place the user has pressed on the map. */
    void go(double lat, double lon) {
        if (driving()) return; // not by accident on the road
        String road = listener.road(lat, lon);
        go(Places.place(Lang.t("Titik di peta"), road == null ? "" : road, lat, lon));
    }

    void go(NavState.Place to) {
        searching++;
        state.busy = false;
        state.goal = to;
        mode(NavState.PREVIEW);
        plan();
    }

    void type(String words) {
        state.query = words;
        state.trouble = null;
        state.found.clear();
        if (state.setting() && at != null && words.isEmpty()) {
            NavState.Place here = Places.place(Lang.t("Lokasi sekarang"), Lang.t("Pakai tempat mobil berada"), hereLat(), hereLon());
            here.away = 0;
            state.found.add(here);
        }
        state.found.addAll(places.known(words, hereLat(), hereLon()));
        int id = ++searching;
        state.busy = words.trim().length() > 2;
        listener.onNavigation();
        if (!state.busy) return;
        web.postDelayed(() -> { if (id == searching) search(words, id); }, TYPING_MS);
    }

    private void search(String words, int id) {
        List<NavState.Place> got = null;
        try {
            long t = SystemClock.elapsedRealtime();
            got = Places.search(words, hereLat(), hereLon());
            Log.i(HomeActivity.TAG, "search: " + got.size() + " places in " + (SystemClock.elapsedRealtime() - t) + " ms");
        } catch (Exception e) {
            Log.w(HomeActivity.TAG, "search: " + e);
        }
        List<NavState.Place> found = got;
        main.post(() -> {
            if (id != searching || state.mode != NavState.SEARCH) return;
            state.busy = false;
            if (found == null) {
                if (state.found.isEmpty()) state.trouble = Lang.t("Pencarian butuh internet. Coba lagi sebentar.");
            } else for (NavState.Place p : found) {
                boolean twice = false;
                for (NavState.Place o : state.found) twice |= Route.distance(o.lat, o.lon, p.lat, p.lon) < 40;
                if (!twice) state.found.add(p);
            }
            listener.onNavigation();
        });
    }

    void pick(int i) {
        if (i >= state.found.size()) return;
        NavState.Place p = state.found.get(i);
        if (!state.setting()) {
            go(p);
            return;
        }
        Shortcut s = state.kind;
        places.own(s, Places.place(Lang.t(s.label), p.name, p.lat, p.lon));
        state.own[s.ordinal()] = true;
        close();
    }

    void toggleToll() { noToll(!state.noToll); }

    /** Home or work, or null; and setting it, null: it goes. */
    NavState.Place own(Shortcut s) { return places.own(s); }
    void own(Shortcut s, NavState.Place p) {
        places.own(s, p);
        state.own[s.ordinal()] = p != null;
        listener.onNavigation();
    }

    void noToll(boolean on) {
        if (state.noToll == on) return;
        state.noToll = on;
        learned.edit().putBoolean("noToll", state.noToll).apply();
        if (state.mode == NavState.PREVIEW || driving()) plan();
    }

    void close() {
        searching++;
        planning++;
        router.cancel();
        voice.stop();
        if (driving()) places.running(null);
        mode(NavState.IDLE);
        state.arrived = state.hasRoute = state.busy = waiting = lost = false;
        state.trouble = null;
        route = null;
        guide = null;
        state.junction = null;
        state.at = hidden = null;
        state.found.clear();
        listener.onNavigation();
        listener.onRoute(null, null, false);
    }

    // ---- the way there

    private void plan() {
        state.hasRoute = false;
        state.trouble = null;
        route = null;
        listener.onNavigation();
        listener.onRoute(state.goal, null, true);
        find(false);
    }

    /** again: the car has left the route. */
    private void find(boolean again) {
        int id = ++planning;
        router.cancel();
        waiting = at == null;
        if (waiting) {
            state.trouble = Lang.t("Menunggu sinyal GPS…");
            listener.onNavigation();
            return;
        }
        plannedAt = SystemClock.elapsedRealtime();
        double lat = at.getLatitude(), lon = at.getLongitude();
        float heading = at.hasBearing() && at.getSpeed() > 2.5f ? at.getBearing() : -1;
        NavState.Place to = state.goal;
        boolean noToll = state.noToll;
        Route old = route;
        float left = again && guide != null ? guide.left() : 0, done = again && guide != null ? guide.done : 0;
        ways.post(() -> {
            if (id != planning) return;
            // A long search is no help at a missed turn: first the way back to the old route.
            if (left > 30_000) {
                int join = old.before(done + 12_000);
                try {
                    Route r = signed(router.find(lat, lon, old.lat[join], old.lon[join], heading, noToll)).join(old, join);
                    main.post(() -> found(id, r, true));
                } catch (Router.Failed e) {
                    Log.w(HomeActivity.TAG, "way back: " + e.getMessage());
                }
                if (id != planning) return;
            }
            for (int tries = 0; ; tries++) {
                try {
                    long t = SystemClock.elapsedRealtime();
                    Route r = signed(router.find(lat, lon, to.lat, to.lon, heading, noToll));
                    Log.i(HomeActivity.TAG, "way: " + Math.round(r.length() / 1000) + " km found in " + (SystemClock.elapsedRealtime() - t) + " ms");
                    main.post(() -> found(id, r, again));
                    return;
                } catch (Router.Failed e) {
                    if (id != planning) return;
                    Log.w(HomeActivity.TAG, "way: " + e.getMessage() + " " + e.missing);
                    if (e.missing != null && tries < 2 && fetch(e.missing, id)) continue;
                    main.post(() -> failed(id, Lang.t(e.missing != null ? "Data jalan daerah ini belum terunduh" : "Tidak ada jalan ke sana")));
                    return;
                }
            }
        });
    }

    /** With what the road signs along it say. */
    private Route signed(Route r) {
        try {
            Signs.fill(r, new File(files, "packs"));
        } catch (RuntimeException e) {
            Log.w(HomeActivity.TAG, "signs: " + e); // the way is good without them
        }
        return r;
    }

    private void found(int id, Route r, boolean again) {
        if (id != planning) return;
        route = r;
        lost = false;
        state.trouble = null;
        state.hasRoute = true;
        state.hasToll = r.toll;
        if (driving()) {
            rest = Float.NaN;
            guide = new Guide(r);
            listener.onRoute(state.goal, r, false);
            if (at != null) locate(at);
        } else {
            guide = null;
            numbers(r.length(), r.seconds());
            listener.onRoute(state.goal, r, true);
        }
        listener.onNavigation();
    }

    private void failed(int id, String why) {
        if (id != planning) return;
        state.trouble = why;
        listener.onNavigation();
    }

    /** Loads the road data of another area, about 40 MB, once. */
    private boolean fetch(String name, int id) {
        int[] shown = {-1};
        try {
            Fetch.file(Atlas.ROAD_DATA + name, new File(files, "roads/" + name), null, (n, all) -> {
                int percent = all <= 0 ? 0 : (int) (n * 100 / all);
                if (percent != shown[0]) {
                    shown[0] = percent;
                    main.post(() -> failed(id, Lang.f("Mengunduh data jalan… %d%%", percent)));
                }
                return id == planning;
            });
            return id == planning;
        } catch (IOException e) {
            Log.w(HomeActivity.TAG, "road data: " + e);
            return false;
        }
    }

    private static void copy(InputStream in, OutputStream out) throws IOException {
        byte[] b = new byte[65536];
        for (int n; (n = in.read(b)) > 0; ) out.write(b, 0, n);
    }

    // ---- on the road

    void start() {
        if (route == null) return;
        places.remember(state.goal);
        places.running(state.goal);
        begin();
        guide = new Guide(route);
        rest = Float.NaN;
        listener.onNavigation();
        listener.onRoute(state.goal, route, false);
        opening = true;
        if (at != null) locate(at);
        if (opening) say(); // nothing to turn at yet
        opening = false;
    }

    private void begin() {
        mode(NavState.DRIVING);
        state.arrived = false;
        state.trouble = null;
        state.share = state.next = 0;
        startedAt = SystemClock.elapsedRealtime();
        planned = 0;
    }

    /** Goes on with a drive that a restart has interrupted. */
    void resume() {
        NavState.Place p = places.running(RESUME_MS);
        if (p == null || state.mode != NavState.IDLE) return;
        state.goal = p;
        begin();
        state.trouble = Lang.t("Melanjutkan rute…");
        listener.onNavigation();
        listener.onRoute(p, null, false);
        find(false);
    }

    /** The screen is gone for good; a running drive is remembered and goes on with the next start. */
    void quit() {
        planning++;
        router.cancel();
        main.removeCallbacksAndMessages(null);
        voice.quit();
        ways.getLooper().quitSafely();
        web.getLooper().quitSafely();
    }

    void mute() { muted(!state.muted); }

    void muted(boolean on) {
        state.muted = on;
        learned.edit().putBoolean("muted", state.muted).apply();
        if (state.muted) voice.stop();
        listener.onNavigation();
    }

    /** The greeting and a turn that comes at once are one announcement, or the second would cut off the first. */
    private void say(String... clips) {
        if (opening) {
            String[] with = new String[clips.length + 1];
            with[0] = "mulai";
            System.arraycopy(clips, 0, with, 1, clips.length);
            clips = with;
            opening = false;
        }
        if (!state.muted) voice.say(clips);
    }

    /** Takes a new GPS position. True if the car is on the route: then lat(), lon(), bearing() are its place on it. */
    boolean locate(Location l) {
        at = l;
        if (Rehearsal.NAME.equals(l.getProvider())) startedAt = 0; // nothing to learn from
        if (waiting) find(false);
        if (!driving() || state.arrived) return false;
        if (guide == null) {
            // Going on after a restart did not work, perhaps for want of a network: try again now and then.
            if (state.trouble != null && SystemClock.elapsedRealtime() - plannedAt > 150_000) find(false);
            return false;
        }
        int what = guide.update(l.getLatitude(), l.getLongitude(), l.hasBearing() ? l.getBearing() : -1, l.getSpeed() * 3.6f, l.hasAccuracy() ? l.getAccuracy() : 0);
        if ((what & Guide.ARRIVED) != 0) {
            arrive();
            return true;
        }
        if ((what & Guide.OFF) != 0) {
            if (SystemClock.elapsedRealtime() - plannedAt > AGAIN_MS) {
                if (!lost) say("hitung_ulang");
                lost = true;
                state.trouble = Lang.t("Menghitung ulang…");
                listener.onNavigation();
                find(true);
            }
            return false;
        }
        if (lost) {
            if (!guide.onRoute()) return false;
            lost = false; // back on the old route before a new one was found
            planning++;
            router.cancel();
            state.trouble = null;
        }
        Route.Step s = route.steps[guide.step];
        // At the end, arrive() has the last word.
        if ((what & Guide.SPEAK) != 0 && !(s.turn == Route.ARRIVE && guide.spoken == Guide.NOW)) say(Words.clip(s, guide.spoken, guide.toTurn()));
        name(s);
        state.speed = l.getSpeed();
        picture(s);
        show();
        return guide.onRoute();
    }

    /** The picture of the turn comes when it is spoken about and stays until the car has passed it. */
    private void picture(Route.Step s) {
        if (state.at != s) {
            state.at = s;
            state.junction = null;
        }
        if (state.junction != null || s == hidden || Guide.due(guide.toTurn(), state.speed * 3.6f) < Junction.from(s)) return;
        Junction j = new Junction(route, guide.step);
        // A picture that would confuse or say no more than the arrow stays away; decided once, so it does not come and go.
        if (j.worth >= Junction.SHOW) state.junction = j;
        else hidden = s;
    }

    /** Puts the picture away until the next turn. */
    void hidePicture() {
        hidden = state.at;
        state.junction = null;
        listener.onNavigation();
    }

    private void show() {
        float left = guide.secondsLeft();
        if (left < rest) planned += rest - left;
        rest = left;
        numbers(guide.left(), left);
        Route.Step s = route.steps[guide.step];
        state.turn = s.turn;
        state.exit = s.exit;
        state.toTurn = guide.toTurn();
        state.instruction = Words.turn(s);
        state.road = Words.onto(s);
        state.share = route.length() <= 0 ? 0 : guide.done / route.length();
        state.next = 0;
        for (int i = guide.step + 1; i < route.steps.length && state.next < NavState.AHEAD; i++) {
            Route.Step n = route.steps[i];
            state.nextTurn[state.next] = n.turn;
            state.nextExit[state.next] = n.exit;
            state.nextText[state.next] = n.road == null && n.sign == null ? Words.turn(n) : n.sign == null ? Words.onto(n) : Words.turn(n) + ", " + Words.onto(n);
            state.nextMetres[state.next++] = n.at - route.steps[i - 1].at;
        }
        Route.Step after = guide.step + 1 < route.steps.length ? route.steps[guide.step + 1] : null;
        state.then = after != null && after.at - s.at < 180 && state.toTurn < 1000 ? after.turn : -1;
        if (state.then >= 0) {
            String what = Words.turn(after);
            state.thenText = what.substring(0, 1).toLowerCase(Lang.locale()) + what.substring(1);
            state.thenRoad = Words.onto(after);
            state.thenExit = after.exit;
            state.thenMetres = after.at - s.at;
        }
        listener.onNavigation();
    }

    private void numbers(float metres, float seconds) {
        state.metres = metres;
        state.seconds = seconds * pace;
        Calendar c = Calendar.getInstance();
        c.add(Calendar.SECOND, Math.round(state.seconds));
        state.arrival = Units.clock(c.get(Calendar.HOUR_OF_DAY), c.get(Calendar.MINUTE));
    }

    /** The road data has no names, but the map has: look them up as soon as the crossing is near enough to be loaded. */
    private void name(Route.Step s) {
        long now = SystemClock.elapsedRealtime();
        if (s.road != null || s.turn == Route.ARRIVE || s.turn == Route.ROUNDABOUT || guide.toTurn() > 1200 || now - namedAt < 2000) return;
        namedAt = now;
        int i = Math.min(route.before(s.at + 30), route.size() - 2);
        s.road = listener.road((route.lat[i] + route.lat[i + 1]) / 2, (route.lon[i] + route.lon[i + 1]) / 2);
    }

    private void arrive() {
        state.arrived = true;
        state.junction = null;
        places.running(null);
        say("sampai");
        float real = (SystemClock.elapsedRealtime() - startedAt) / 1000f;
        if (startedAt > 0 && planned > 420) {
            pace = Mat.clamp(pace * .7f + .3f * real / planned, .75f, 2);
            learned.edit().putFloat("pace", pace).apply();
        }
        numbers(0, 0);
        state.share = 1;
        state.next = 0;
        listener.onNavigation();
        int id = planning;
        main.postDelayed(() -> { if (id == planning && state.arrived) close(); }, 20_000);
    }
}