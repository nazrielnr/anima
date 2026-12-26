package id.anima;

import android.app.Activity;
import android.app.Application;
import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Typeface;
import android.graphics.drawable.AdaptiveIconDrawable;
import android.graphics.drawable.BitmapDrawable;
import android.graphics.drawable.ColorDrawable;
import android.location.Location;
import android.os.Looper;
import android.view.View;
import android.widget.FrameLayout;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;

import static org.robolectric.Shadows.shadowOf;

/**
 * Draws the panels and rooms with the launcher's own code into PNG files in app/build/preview, without a device:
 * ./gradlew testDebugUnitTest -Panima.preview --tests id.anima.Preview
 * The car, the map and other apps are not drawn; what is shown of the apps and players is made up.
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34, application = Application.class, qualifiers = "in-rID-w3000dp-h1400dp-land-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
public class Preview {
    /** A panel as it stands beside the car on a screen of 1024 x 600 with the dock: its size in units of the layout, and pixels for one. */
    private static final int WIDE = 848, NARROW = 520, HIGH = 640;
    private static final float SCALE = .9f;
    private static final File OUT = new File("build/preview");

    private Activity activity;
    private FrameLayout root;
    private final CarState state = new CarState();
    private Theme theme;
    private List<AppsView.App> apps;

    @Test public void all() throws Exception {
        OUT.mkdirs();
        activity = Robolectric.buildActivity(Activity.class).setup().get();
        root = new FrameLayout(activity);
        activity.setContentView(root);
        Prefs.of(activity).edit().putString(Prefs.LANGUAGE, "id").putString(Prefs.SPEED, "kmh").putString(Prefs.HEAT, "c")
                .putString(Prefs.VOLUME, "l").putString(Prefs.CLOCK, "24").putBoolean(Prefs.DEMO, true).commit();
        Theme.regular = Typeface.createFromAsset(activity.getAssets(), "fonts/Geist-Regular.ttf");
        Theme.medium = Typeface.createFromAsset(activity.getAssets(), "fonts/Geist-Medium.ttf");
        Theme.scale = SCALE;
        Settle.all(activity);
        Settle.car(activity, Garage.now(activity));
        FakeCar.park(state);
        state.volume = 6;
        state.volumeMax = 15;
        apps = apps();

        for (boolean night : new boolean[]{true, false}) {
            theme = night ? Theme.dark() : Theme.day();
            String mode = night ? "night" : "day";
            settings(mode, night);
            drawer(mode);
            music(mode, night);
            climate(mode, night);
        }
    }

    // ---- settings

    private void settings(String mode, boolean night) throws Exception {
        SettingsView v = new SettingsView(activity, theme, host(), frame());
        String[] pages = night ? new String[]{"car", "sensors", "sensors/help", "sensors/profile", "car/catalog", "car/catalog/make/toyota", "car/catalog/make/chevrolet", "car/catalog/type/toyota/avanza", "car/catalog/type/toyota/fortuner", "car/catalog/type/chevrolet/trax", "car/catalog/none", "look", "cards", "bars", "power", "map", "country", "country/list", "units", "camera", "buttons", "apps", "about", "about/licences", "look/splash", "car/model", "cards/add"}
                : new String[]{"car", "look", "apps"};
        add(v, WIDE, HIGH);
        MapStore maps = bare(MapStore.class); // the real one needs the map's native code
        set(maps, "areas", new ArrayList<MapStore.Area>());
        set(get(v, "countries"), "maps", maps);
        for (String page : pages) {
            v.show((String) null);
            v.show(page);
            if (page.startsWith("car/catalog")) cars(v);
            panel(v, mode + "-settings-" + page.replace('/', '-'), WIDE);
        }
        v.show((String) null);
        v.show("look");
        v.ui.open = Prefs.THEME;
        panel(v, mode + "-settings-menu", WIDE);
        v.ui.open = null;
        v.show("look");
        panel(v, mode + "-settings-beside", Panes.PANEL);
        panel(v, mode + "-settings-narrow", NARROW);
        v.show("car");
        panel(v, mode + "-settings-narrowest", Panes.LEAST);
        root.removeAllViews();
    }

    private SettingsView.Host host() {
        CarSignals signals = new CarSignals(activity, state, new ArrayList<>(), false, shown -> { });
        Buttons buttons = new Buttons(activity, what -> { });
        Navigator navigator = new Navigator(activity, state, new Navigator.Listener() {
            @Override public void onNavigation() { }
            @Override public void onRoute(NavState.Place to, Route r, boolean whole) { }
            @Override public String road(double lat, double lon) { return null; }
        });
        MapPane map = bare(MapPane.class); // only asked how it shows the map
        return new SettingsView.Host() {
            @Override public CarState state() { return state; }
            @Override public CarSignals signals() { return signals; }
            @Override public Buttons buttons() { return buttons; }
            @Override public Navigator navigator() { return navigator; }
            @Override public MapPane map() { return map; }
            @Override public Location place() { return null; }
            @Override public List<AppsView.App> apps() { return apps; }
            @Override public void apply(int what) { }
            @Override public void choose(int what) { }
            @Override public void start(Intent i) { }
            @Override public void replaySplash() { }
            @Override public void allow(String permission) { }
            @Override public void turning(int side) { }
            @Override public void parking(int eye) { }
        };
    }

    // ---- the list of apps

    private void drawer(String mode) throws Exception {
        AppsView v = new AppsView(activity, theme, new AppsView.Host() {
            @Override public void open(Intent i, GuestView.Put put, boolean whole) { }
            @Override public void map(GuestView.Put put, boolean whole) { }
            @Override public void settings(String page) { }
            @Override public Panes panes() { return new Panes(); }
            @Override public CarScene.Frame frame() { return new CarScene.Frame(); }
            @Override public float room() { return WIDE; }
            @Override public void loaded() { }
            @Override public void loadedCards() { }
            @Override public void lifted(boolean on) { }
        }, frame());
        set(v, "all", apps);
        set(v, "often", apps.subList(0, 4));
        set(v, "marked", new HashSet<>(Arrays.asList(apps.get(1).key(), apps.get(4).key(), apps.get(7).key())));
        add(v, WIDE, HIGH);
        v.show();
        v.field.setHint(Lang.t("Cari aplikasi"));
        panel(v, mode + "-apps", WIDE);
        set(v, "menu", apps.get(4));
        set(v, "menuX", 300f);
        set(v, "menuY", 250f);
        panel(v, mode + "-apps-menu", WIDE);
        set(v, "menu", null);
        panel(v, mode + "-apps-beside", Panes.PANEL);
        panel(v, mode + "-apps-narrow", NARROW);
        root.removeAllViews();
    }

    private List<AppsView.App> apps() {
        String[][] made = {{"Bluetooth", "1565c0"}, {"Spotify", "1db954"}, {"Radio", "8e24aa"}, {"Chrome", "f9ab00"}, {"Waze", "33ccff"}, {"WhatsApp", "25d366"},
                {"YouTube", "e62117"}, {"Google Maps", "34a853"}, {"Berkas", "5f6368"}, {"Kalkulator", "455a64"}, {"Pengelola Unduhan", "00897b"}, {"Telepon", "2e7d32"}};
        List<AppsView.App> all = new ArrayList<>();
        for (int i = 0; i < made.length; i++) {
            Bitmap letter = Bitmap.createBitmap(216, 216, Bitmap.Config.ARGB_8888);
            Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
            p.setColor(Color.WHITE);
            p.setTextAlign(Paint.Align.CENTER);
            p.setTypeface(Typeface.DEFAULT_BOLD);
            p.setTextSize(88);
            new Canvas(letter).drawText(made[i][0].substring(0, 1), 108, 139, p);
            Bitmap icon = AppsView.icon(new AdaptiveIconDrawable(new ColorDrawable(0xff000000 | Integer.parseInt(made[i][1], 16)), new BitmapDrawable(activity.getResources(), letter)));
            AppsView.App a = new AppsView.App(made[i][0], "made." + i, "Main", icon, i < 3, i % 3 == 0 ? 2 : i % 3 == 1 ? 3 : 5);
            all.add(a);
        }
        all.add(new AppsView.App(Lang.t("Peta"), AppsView.MAP, "", AppIcon.map(), true, 2));
        for (String id : Rooms.ID) all.add(new AppsView.App(Rooms.name(id), id, "", Rooms.sign(id), true, id.equals(Rooms.MUSIC) ? 3 : 5));
        all.add(new AppsView.App("Dashcam", Dashcam.APP, "", GuestView.camera(), true, 5));
        all.sort((a, b) -> a.name.compareToIgnoreCase(b.name));
        return all;
    }

    // ---- the rooms

    private Room.Host roomHost(Media media) {
        return new Room.Host() {
            @Override public CarState state() { return state; }
            @Override public CarScene.Frame frame() { return new CarScene.Frame(); }
            @Override public Media media() { return media; }
            @Override public void touched(Room r) { }
            @Override public void wake() { }
            @Override public void volume(int to) { }
            @Override public void open(Intent i) { }
            @Override public void settings(String page) { }
            @Override public void eyes(Eyes.Eye[] all) { }
            @Override public boolean climateApp(boolean open) { return false; }
        };
    }

    private void music(String mode, boolean night) throws Exception {
        Media media = new Media(activity, state, () -> { }, i -> { });
        for (int i = 1; i <= 3; i++) media.sources.add(new Media.Source(apps.get(i).name, i == 1 ? activity.getPackageName() : "made.player" + i, apps.get(i).icon, new Intent()));
        media.play(true);
        set(media, "current", new android.media.session.MediaSession(activity, "made").getController()); // so that one of them is the one that plays
        state.art = sunset();
        player(media, mode + "-music", WIDE, night, false, false);
        player(media, mode + "-music-wide", 1100, night, false, false);
        player(media, mode + "-music-queue", WIDE, night, true, false);
        player(media, mode + "-music-wide-queue", 1100, night, true, false);
        player(media, mode + "-music-players", WIDE, night, false, true);
        state.title = state.artist = state.album = null;
        player(media, mode + "-music-silent", WIDE, night, false, false);
        set(media, "current", null);
        media.play(false);
    }

    private void player(Media media, String name, int units, boolean night, boolean queue, boolean players) throws Exception {
        MusicRoom r = new MusicRoom(activity, theme, roomHost(media));
        set(r, "coming", queue);
        set(r, "picking", players);
        room(r, name, units, night);
    }

    /** A cover in colours. */
    private static Bitmap sunset() {
        Bitmap b = Bitmap.createBitmap(480, 480, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(b);
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        p.setShader(new android.graphics.LinearGradient(0, 0, 0, 480, new int[]{0xff2b1b5e, 0xffc2416b, 0xfff29e4c}, null, android.graphics.Shader.TileMode.CLAMP));
        c.drawPaint(p);
        p.setShader(null);
        p.setColor(0xffffe2a8);
        c.drawCircle(240, 300, 90, p);
        p.setColor(0xff14102e);
        c.drawRect(0, 350, 480, 480, p);
        return b;
    }

    private void climate(String mode, boolean night) throws Exception {
        room(new ClimateRoom(activity, theme, roomHost(null)), mode + "-climate", WIDE, night);
    }

    private void room(Room r, String name, int units, boolean night) throws IOException {
        int w = Math.round(units * SCALE), h = Math.round(HIGH * SCALE);
        root.addView(r, new FrameLayout.LayoutParams(w, h));
        r.frame(0, 0, w, h, w, true);
        idle();
        Bitmap b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(b);
        c.drawColor(GuestPainter.ground(night));
        r.draw(c);
        save(b, name);
        root.removeView(r);
    }

    // ---- shared

    private static SidePanel.Frame frame() {
        return new SidePanel.Frame() {
            @Override public void came(SidePanel p) { }
            @Override public void went(SidePanel p) { }
            @Override public void touched(SidePanel p) { }
            @Override public void moved() { }
        };
    }

    private void add(SidePanel p, int w, int h) { root.addView(p, new FrameLayout.LayoutParams(w, h)); }

    private void panel(SidePanel p, String name, int w) throws IOException {
        p.setLayoutParams(new FrameLayout.LayoutParams(w, HIGH));
        p.frame(0, 0, w, HIGH, w, true, false);
        p.still();
        idle();
        Bitmap b = Bitmap.createBitmap(Math.round(w * SCALE), Math.round(HIGH * SCALE), Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(b);
        c.drawColor(GuestPainter.ground(theme.night));
        c.scale(SCALE, SCALE);
        p.draw(c); // the first time places what is typed into
        idle();
        p.draw(c);
        save(b, name);
    }

    /** The head units' lists are read on a thread of their own; wait until it is done. */
    private void cars(SettingsView v) throws Exception {
        panel(v, "cars-wait", WIDE);
        Object page = get(v, "showroom");
        for (int i = 0; i < 300 && (Boolean) get(page, "reading"); i++) {
            Thread.sleep(100);
            idle();
        }
        new File(OUT, "cars-wait.png").delete();
    }

    private static void idle() { shadowOf(Looper.getMainLooper()).idle(); }

    private static void save(Bitmap b, String name) throws IOException {
        try (FileOutputStream out = new FileOutputStream(new File(OUT, name + ".png"))) {
            b.compress(Bitmap.CompressFormat.PNG, 100, out);
        }
    }

    private static void set(Object on, String field, Object value) throws ReflectiveOperationException {
        Field f = on.getClass().getDeclaredField(field);
        f.setAccessible(true);
        f.set(on, value);
    }

    private static Object get(Object from, String field) throws ReflectiveOperationException {
        Field f = from.getClass().getDeclaredField(field);
        f.setAccessible(true);
        return f.get(from);
    }

    /** One of a class whose constructor needs a device; all its fields are empty. */
    private static <T> T bare(Class<T> type) {
        try {
            Class<?> unsafe = Class.forName("sun.misc.Unsafe");
            Field f = unsafe.getDeclaredField("theUnsafe");
            f.setAccessible(true);
            return type.cast(unsafe.getMethod("allocateInstance", Class.class).invoke(f.get(null), type));
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(e);
        }
    }
}
