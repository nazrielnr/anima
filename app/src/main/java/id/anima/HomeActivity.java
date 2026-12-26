package id.anima;

import android.app.Activity;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.location.Location;
import android.location.LocationListener;
import android.location.LocationManager;
import android.os.Bundle;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.Looper;
import android.os.SystemClock;
import android.provider.Settings;
import android.util.Log;
import android.view.Choreographer;
import android.view.View;
import android.view.WindowManager;
import android.widget.FrameLayout;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;

/** The one screen: car at the bottom, map over it, panel and cards on top. */
public final class HomeActivity extends Activity implements HudView.Actions, NavView.Actions, MapPane.Listener, Navigator.Listener, Choreographer.FrameCallback, LocationListener {
    static final String TAG = "Anima";
    /** The unit's app for calls, where phones are paired with its own Bluetooth. */
    private static final String PHONE = "com.nwd.android.phone";
    private static final long HALF_RATE_NS = 30_000_000;
    private Tuner tuner;
    /** The settings as they were read; another number: they have been changed since. */
    private int settled;
    /** How long the unit's status bar stays once it has been pulled in. */
    private static final long UNITS_BAR_MS = 2500;
    /** Seconds after which another light is believed: not at every bridge. */
    private static final int LIGHT_HOLDS = 3;
    /** After the start, when the opening is over: the helper for other apps. */
    private static final long HELPER_MS = 6000;
    /** In an intent that adb has sent with something to do: it was not the home key. */
    private static final String TOLD = "told";
    /** The unit tells all apps of each key. */
    private static final String KEYS = "com.nwd.action.ACTION_OS_KEY_VALUE", KEY = "extra_key_name", HOME_KEY = "KEY_HOME";

    private final CarState state = new CarState();
    private final Stage stage = new Stage();
    private final Handler main = new Handler(Looper.getMainLooper());
    private CarView car;
    private MapPane map;
    /** Everything that is drawn in the measure of the layout, see Theme.scale. */
    private FrameLayout layout;
    private HudView hud;
    private NavView cards;
    private GuestView guests;
    private Navigator nav;
    private CarSignals signals;
    private Media media;
    private Weather weather;
    private Links links;
    private Volume volume;
    private QuickView quick;
    private AppsView apps;
    private SettingsView settings;
    /** The minute that the status bar shows. */
    private long minute;
    private LocationManager places;
    private Location last;
    /** When GPS last said something; after BLIND_MS without it the car's own speed and steering wheel go on alone. */
    private long seenAt;
    private static final int BLIND_MS = 1500;
    /** Metres: the unit's GPS always says 6, whatever its signal. */
    private static final float ROUGHLY = 12;
    /** Metres to the east and north by which the arrow is moved onto the road, and where that is going; see Lanes.Plan. */
    private float east, north, eastTo, northTo;
    private Rehearsal rehearsal;
    private boolean visible, scheduled, listening, repaint = true;
    /** Over the launcher until the 3D car is ready, then null. */
    private SplashView opening;
    private Safety safety;
    /** All of it is there; and it has been seen without the opening. */
    private boolean made, seen;
    /** Finds out on which road the car is, on its own thread; null until there is road data. */
    private Lanes lanes;
    private HandlerThread laneThread;
    private Handler laneWork;
    private boolean lanesBusy;
    private SignPainter boards;
    /** The buttons on the map are drawn for a route. */
    private boolean routed;
    /** No car here, so adb may set the signals. */
    private boolean fake;
    /** Then a route that has been started is driven, too; else null. */
    private FakeDrive drive;
    private int mode = Stage.REST, shownSpeed = -1, lightFor;
    private long lastFrame;

    @Override protected void onCreate(Bundle saved) {
        super.onCreate(saved);
        if (Safety.isHome(this) && !getIntent().hasCategory(Intent.CATEGORY_HOME)) { // from a list of apps: a second one would come beside the home screen
            Intent told = Safety.homeKey().putExtras(getIntent()).putExtra(TOLD, getIntent().getExtras() != null);
            if (Intent.ACTION_VIEW.equals(getIntent().getAction()) && getIntent().getData() != null) // the file goes along, and the right to read it
                told = new Intent(Intent.ACTION_VIEW, getIntent().getData()).setClassName(this, "id.anima.Home").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_GRANT_READ_URI_PERMISSION);
            startActivity(told);
            finish();
            return;
        }
        safety = new Safety(this);
        if (!safety.begin()) {
            startActivity(Safety.homeKey());
            finish();
            return;
        }
        Settle.all(this);
        settled = Settle.changes;
        fake = FakeCar.wanted(this, getIntent());
        Garage.mend(this);
        Profile profile = Garage.now(this);
        Settle.car(this, profile);
        bar();
        tuner = new Tuner(this, () -> main.post(this::tuned));
        setRequestedOrientation(Settle.orientation(this));
        Theme.regular = Typeface.createFromAsset(getAssets(), "fonts/Geist-Regular.ttf");
        Theme.medium = Typeface.createFromAsset(getAssets(), "fonts/Geist-Medium.ttf");
        stage.night = dark();

        FrameLayout root = new FrameLayout(this);
        car = car();
        map = new MapPane(this, stage.night, this);
        hud = new HudView(this, state, stage, theme(), map.glass, this);
        root.addView(car);
        root.addView(map);
        root.addView(guests = new GuestView(this, stage.night, stage.panes, rooms, new GuestView.Listener() {
            @Override public void onLook(String id) { look(id, true); }
            @Override public void onGuests(int what) { guests(what); }
        }));
        root.addView(condition = new CarRoom(this, theme(), rooms, stage, this::plain));
        root.addView(park = new ParkRoom(this, theme(), rooms, stage, this::plain));
        condition.setVisibility(View.GONE);
        park.setVisibility(View.GONE);
        guests.flip = map.flip = stage.frame.flip = Settle.left(this);
        layout = new FrameLayout(this);
        layout.setPivotX(0);
        layout.setPivotY(0);
        root.addView(layout, new FrameLayout.LayoutParams(0, 0));
        nav = new Navigator(this, state, this);
        cards = new NavView(this, nav, stage, theme(), map.glass, this);
        layout.addView(hud);
        layout.addView(cards, new FrameLayout.LayoutParams(0, 0));
        layout.addView(quick = new QuickView(this, state, theme(), map.glass, new QuickView.Actions() {
            @Override public void wifi(boolean on) { links.wifi(on); }
            @Override public void bluetooth(boolean on) { links.bluetooth(on); }
            @Override public void page(boolean bluetooth) {
                Intent phone = state.blueSwitch ? null : getPackageManager().getLaunchIntentForPackage(PHONE);
                page(!bluetooth ? new Intent(Settings.ACTION_WIFI_SETTINGS) : phone != null ? phone : new Intent(Settings.ACTION_BLUETOOTH_SETTINGS));
            }
            @Override public void volume(int to) {
                volume.set(to);
                hud.invalidate();
            }
            @Override public void mute() {
                volume.mute();
                hud.invalidate();
            }
            private void page(Intent i) {
                quick.close();
                guests.open(i);
            }
        }));
        layout.addView(apps = new AppsView(this, theme(), new AppsView.Host() {
            @Override public void open(Intent i, GuestView.Put put, boolean whole) {
                if (Rooms.look(GuestView.id(i))) {
                    apps.close();
                    look(GuestView.id(i), true);
                    return;
                }
                plain();
                if (stage.splitTo == Stage.HOME) stage.choose(Stage.BOTH);
                guests.open(i, put);
                if (whole) stage.choose(Stage.MAP);
                wake();
            }
            @Override public void map(GuestView.Put put, boolean whole) {
                plain();
                guests.map(put);
                stage.choose(whole ? Stage.MAP : Math.max(stage.splitTo, Stage.BOTH));
                wake();
            }
            @Override public void settings(String page) { HomeActivity.this.settings(page); }
            @Override public Panes panes() { return stage.panes; }
            @Override public CarScene.Frame frame() { return stage.frame; }
            @Override public float room() { return stage.room(); }
            @Override public void loaded() {
                hud.favourites(apps.favourites());
                if (dock != null) dock.invalidate();
            }
            @Override public void loadedCards() { wake(); }
            @Override public void lifted(boolean on) {
                if (on) leave(Panes.APPS, false);
                else came(apps);
            }
        }, panels), 0);
        layout.addView(settings = new SettingsView(this, theme(), host, panels), 1); // below what is drawn over the car, like all views beside it
        guests.panel(Panes.APPS, apps);
        guests.panel(Panes.SETTINGS, settings);
        if (saved == null && !Prefs.text(this, Prefs.SPLASH, "auto").equals("off")) layout.addView(opening = new SplashView(this, stage.night, hud::bar, () -> {
            opening = null;
            if (dock != null) dock.animate().alpha(1).setDuration(300).start();
            getWindow().setBackgroundDrawable(new ColorDrawable(Color.BLACK)); // nothing of it is seen from now on
            wake(); // the next picture tells the safety that all is well
            welcome();
        }));
        else if (saved == null) root.post(this::welcome);
        if (fake && opening != null && getIntent().getBooleanExtra("still", false)) opening.skip(); // for pictures taken by adb
        cards.setInset(Screen.bar);
        stage.tucked = ui().getBoolean("tucked", false);
        stage.tuck = stage.tucked ? 1 : 0;
        stage.chosen = ui().getInt("edge", 0);
        root.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) -> size(r - l, b - t));
        getWindow().clearFlags(WindowManager.LayoutParams.FLAG_FULLSCREEN); // from the theme, only for the window that the system shows first
        whole = new FrameLayout(this);
        whole.setBackgroundColor(stage.night ? Edges.NIGHT_BAR : Edges.DAY_BAR);
        whole.addView(this.root = root);
        dock(Prefs.on(this, Prefs.DOCK, false));
        setContentView(whole);
        turns = new TurnCard(this, root, stage, new TurnCard.Host() {
            @Override public void again() { around(); }
            @Override public void wake() { HomeActivity.this.wake(); }
            @Override public CarState state() { return state; }
        });
        getWindow().getDecorView().setOnSystemUiVisibilityChangeListener(v -> unitsBar((v & View.SYSTEM_UI_FLAG_FULLSCREEN) == 0));
        bars();

        paint();
        signals = signals(profile);
        if (fake) {
            fake();
        } else {
            signals.start();
        }
        model = model();
        Bench.now = bench;
        media = new Media(this, state, this::changed, guests::open);
        if (fake) media.play(!"no".equals(getIntent().getStringExtra("song")));
        weather = new Weather(state, this::changed);
        laneThread = new HandlerThread("lanes", android.os.Process.THREAD_PRIORITY_BACKGROUND);
        laneThread.start();
        laneWork = new Handler(laneThread.getLooper());
        links = new Links(this, state, this::changed);
        buttons = new Buttons(this, this::act);
        buttons.load(profile);
        buttons.start();
        volume = new Volume(this, state, this::changed);
        volume.start();
        places = (LocationManager) getSystemService(Context.LOCATION_SERVICE);
        if (!fake) main.postDelayed(guests::prepare, HELPER_MS);
        main.postDelayed(apps::load, dock == null && !Deck.cards.contains(Deck.APPS) ? HELPER_MS : 600);
        made = true;
        if (saved == null) file(getIntent());
    }

    /** One that a file manager hands over: a profile, a 3D model or a country pack. */
    private void file(Intent i) {
        if (!Intent.ACTION_VIEW.equals(i.getAction()) || i.getData() == null) return;
        int kind = Take.kind(this, i.getData());
        settings(kind == Take.COUNTRY ? SettingsView.COUNTRY : SettingsView.CAR);
        if (kind != 0) take(kind, i.getData());
    }

    // ---- what the settings change

    private Dock dock;

    /** How high the bar at the top is: ours, or Android's, with a row of ours below it unless a dock says the same. */
    private void bar() {
        boolean theirs = Prefs.text(this, Prefs.STATUS, "anima").equals("android");
        StatusPainter.below = theirs;
        StatusPainter.away = theirs && Prefs.on(this, Prefs.DOCK, false);
        Screen.bar = StatusPainter.HEIGHT;
    }

    /** Android's bar in pixels, if it stays on the screen. */
    private int theirs() {
        if (!StatusPainter.below) return 0;
        int id = getResources().getIdentifier("status_bar_height", "dimen", "android");
        return id == 0 ? 0 : getResources().getDimensionPixelSize(id);
    }

    /** The whole window: the screen of the launcher, and below it the dock if there is one. */
    private FrameLayout whole;
    private FrameLayout root;

    private void dock(boolean on) {
        if (on == (dock != null)) return;
        if (!on) {
            whole.removeView(dock);
            root.removeView(foot);
            dock = null;
            foot = null;
            below = 0;
            Theme.scale = 0; // measured anew
            size(root.getWidth(), root.getHeight());
            return;
        }
        dock = new Dock(this, state, theme(), new Dock.Actions() {
            @Override public void act(String what) { HomeActivity.this.act(what); }
            @Override public void open(AppsView.App a) { apps.start(a); }
            @Override public java.util.List<AppsView.App> all() { return apps.all(); }
        });
        if (opening != null) dock.setAlpha(0);
        root.addView(foot = new Foot(this, map.glass), root.indexOfChild(map) + 1);
        whole.addView(dock, new FrameLayout.LayoutParams(-1, 1, android.view.Gravity.BOTTOM));
        Theme.scale = 0;
        size(root.getWidth(), root.getHeight());
    }

    /** Between map and apps while there is a dock. */
    private Foot foot;
    private final float[] mapFoot = new float[2];
    /** So many pixels at the foot belong to the dock: map and car go on below it, all else ends above. */
    private int below;

    private void dockHigh(int w, int h) {
        if (dock == null) return;
        dock.scale = Screen.of(w, h, Settle.size(this)).scale;
        below = Math.round(Dock.HEIGHT * dock.scale);
        if (dock.getLayoutParams().height == below) return;
        dock.getLayoutParams().height = below;
        main.post(() -> { if (dock != null) dock.requestLayout(); });
    }

    // ---- what a key of the steering wheel or a place in the dock does

    private Buttons buttons;

    private void act(String what) {
        switch (what) {
            case Act.HOME: home(); break;
            case Act.BACK: onBackPressed(); break;
            case Act.MAP: guest(GuestPainter.MAP, false); break;
            case Act.APPS: apps(false); break;
            case Act.SETTINGS:
                if (settings.open()) settings.close();
                else settings(null);
                break;
            case Act.MUSIC: media.toggle(); break;
            case Act.NEXT: media.next(); break;
            case Act.PREVIOUS: media.previous(); break;
            case Act.LOUDER: louder(1); break;
            case Act.SOFTER: louder(-1); break;
            case Act.MUTE: louder(0); break;
            case Act.PLAYER: own(Rooms.MUSIC); break;
            case Act.CLIMATE: own(Rooms.CLIMATE); break;
            case Act.CONDITION: own(Rooms.CAR); break;
            case Act.DASHCAM: openDashcam(); break;
            case Act.PARKING: parking(); break;
            case Act.NIGHT:
                Prefs.of(this).edit().putString(Prefs.THEME, stage.night ? "day" : "night").commit();
                apply(SettingsView.LOOK);
                break;
            case Act.GO_HOME: case Act.GO_WORK: nav.shortcut(what.equals(Act.GO_WORK) ? Shortcut.WORK : Shortcut.HOME); break;
            case Act.VOICE:
                try {
                    startActivity(new Intent(Intent.ACTION_VOICE_COMMAND).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
                } catch (RuntimeException e) {
                    Log.w(TAG, "voice: " + e);
                }
                break;
            default:
                if (what.startsWith(Act.APP)) for (AppsView.App a : apps.all()) if (what.equals(Act.APP + a.key())) apps.start(a);
        }
    }

    /** One of the launcher's own views comes beside what is seen if there is room for it, else in its place; once more, and it goes again. */
    private void own(String id) {
        if (Rooms.look(id)) {
            look(id, !(id.equals(Rooms.CAR) ? stage.look == Stage.CONDITION : park.open));
            return;
        }
        plain();
        int view = guests.view(id);
        if (stage.splitTo != Stage.HOME && stage.panes.has(view)) {
            guests.away(view);
            return;
        }
        if (stage.splitTo == Stage.HOME) stage.choose(Stage.BOTH);
        guests.open(Rooms.intent(id), stage.panes.count < Panes.beside && !stage.frame.tall ? GuestView.Put.BESIDE : GuestView.Put.THERE);
        wake();
    }

    /** The launcher's own views that lie over the car itself: it is one and the same car that turns for them, see Stage.look. */
    private CarRoom condition;
    private ParkRoom park;

    private void look(String id, boolean on) {
        if (!on) {
            plain();
            return;
        }
        apps.close(); // what was looked for in it has been found
        if (id.equals(Rooms.CAR)) {
            park.close();
            stage.look(Stage.CONDITION, true);
        } else park.open(true);
        changed();
    }

    /** The car is seen as always again. */
    private void plain() {
        if (park.open) park.close();
        else if (stage.look != Stage.PLAIN) stage.look(Stage.PLAIN, false);
        else return;
        changed();
    }

    /** by 0: silent, or loud again. */
    private void louder(int by) {
        if (by == 0) volume.mute();
        else volume.set(state.volume + by);
        changed();
    }

    @Override public boolean dispatchKeyEvent(android.view.KeyEvent e) {
        return !KeyService.on(this) && buttons != null && buttons.key(e) || super.dispatchKeyEvent(e); // else it has heard the key already
    }

    /** What the launcher's own views beside the car need. */
    private final Room.Host rooms = new Room.Host() {
        @Override public CarState state() { return state; }
        @Override public CarScene.Frame frame() { return stage.frame; }
        @Override public Media media() { return media; }
        @Override public void touched(Room r) { guests.touched(r); }
        @Override public void wake() { HomeActivity.this.wake(); }
        @Override public void volume(int to) {
            if (to < 0) volume.mute();
            else volume.set(to);
            changed();
        }
        @Override public void open(Intent i) { guests.open(i); }
        @Override public void settings(String page) { HomeActivity.this.settings(page); }
        @Override public void eyes(Eyes.Eye[] all) { if (!fake) Prefs.of(HomeActivity.this).edit().putString(Prefs.EYES, Eyes.write(all)).apply(); }
        @Override public boolean climateApp(boolean open) {
            String key = Prefs.text(HomeActivity.this, Prefs.CLIMATE, "");
            if (open) for (AppsView.App a : apps.all()) if (a.key().equals(key)) apps.start(a);
            return !key.isEmpty();
        }
    };

    private CarView car() {
        return new CarView(this, tuner, parts -> {
            stage.node = parts;
            changed(); // doors that are open already have to be drawn open
            if (opening != null) opening.ready();
        });
    }

    private final Bench.Host bench = new Bench.Host() {
        @Override public CarSignals signals() { return signals; }
        @Override public CarState state() { return state; }
        @Override public void apply(int what) { HomeActivity.this.apply(what); }
    };

    private final SettingsView.Host host = new SettingsView.Host() {
        @Override public CarState state() { return state; }
        @Override public CarSignals signals() { return signals; }
        @Override public Buttons buttons() { return buttons; }
        @Override public Navigator navigator() { return nav; }
        @Override public MapPane map() { return map; }
        @Override public Location place() { return last; }
        @Override public java.util.List<AppsView.App> apps() {
            if (apps.all().isEmpty()) apps.load();
            return apps.all();
        }
        @Override public void apply(int what) { HomeActivity.this.apply(what); }
        @Override public void choose(int what) {
            try {
                startActivityForResult(Intent.createChooser(Take.ask(what), null), what);
            } catch (RuntimeException e) {
                settings.say(Lang.t("Tidak ada aplikasi untuk memilih berkas."));
            }
        }
        @Override public void start(Intent i) {
            try {
                startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            } catch (RuntimeException e) {
                settings.say(Lang.t("Head unit ini tidak punya halaman itu."));
            }
        }
        @Override public void allow(String permission) { requestPermissions(new String[]{permission}, 1); }
        @Override public void turning(int side) {
            turns.rehearse(side);
            around();
        }
        @Override public void parking(int eye) {
            park.open(true); // over the settings, which are there again after it
            park.lay(eye);
            changed();
        }
        @Override public void replaySplash() {
            settings.close();
            if (opening != null) return;
            layout.addView(opening = new SplashView(HomeActivity.this, stage.night, hud::bar, () -> opening = null));
            opening.ready();
        }
    };

    /** Puts what has been changed into force while everything goes on: no view is thrown away, so nothing blinks and no app beside the car starts anew. */
    private void apply(int what) {
        settled = Settle.changes;
        boolean all = (what & SettingsView.ALL) != 0;
        Profile profile = Garage.now(this);
        Settle.all(this);
        Settle.car(this, profile);
        paint();
        if (Prefs.on(this, Prefs.DEMO, false) != fake) play(!fake, profile);
        else if ((what & SettingsView.SOURCES) != 0 || all) hear(profile);
        if (!model().equals(model)) car.change();
        model = model();
        media.prefer();
        buttons.load(profile);
        Control.demo = fake ? state : null;
        if ((what & SettingsView.QUALITY) != 0 || all) tuner.chosen();
        if (all) car.measure();
        if ((what & SettingsView.LAYOUT) != 0 || all) arrange();
        lightFor = LIGHT_HOLDS;
        light();
        themes();
        hud.deck();
        cards.changed();
        changed();
    }

    /** Which model is shown. */
    private String model;

    private void themes() {
        hud.setTheme(theme());
        cards.setTheme(theme());
        quick.setTheme(theme());
        apps.setTheme(theme());
        settings.setTheme(theme());
        guests.setTheme(theme());
        condition.setTheme(theme());
        park.setTheme(theme());
        if (dock != null) dock.setTheme(theme());
        whole.setBackgroundColor(stage.night ? Edges.NIGHT_BAR : Edges.DAY_BAR);
    }

    /** Where things stand: the driver's side, the bars at the top and below, how large all is. */
    private void arrange() {
        bar();
        if (getRequestedOrientation() != Settle.orientation(this)) setRequestedOrientation(Settle.orientation(this));
        boolean flip = Settle.left(this);
        if (flip != stage.frame.flip) {
            guests.flip = stage.frame.flip = flip;
            map.setFlip(flip);
        }
        dock(Prefs.on(this, Prefs.DOCK, false));
        bars();
        Theme.scale = 0; // measured anew
        size(root.getWidth(), root.getHeight());
        guests.requestLayout();
    }

    /** From here on the car is another one, or is listened to in another way. */
    private void hear(Profile profile) {
        if (fake) return;
        signals.stop();
        state.forget();
        signals = signals(profile);
        signals.start();
    }

    /** on: a played car takes the place of the real one. */
    private void play(boolean on, Profile profile) {
        media.stop();
        media.start();
        if (on) {
            listen(false);
            signals.stop();
            state.forget();
            fake = true;
            signals = signals(profile);
            fake();
        } else {
            drive.quit();
            drive = null;
            fake = false;
            media.play(false);
            state.forget();
            signals = signals(profile);
            signals.start();
            last = null;
            listen(true);
        }
    }

    private void fake() {
        Control.demo = state;
        FakeCar.park(state);
        FakeCar.apply(getIntent(), state);
        if (media != null) media.play(!"no".equals(getIntent().getStringExtra("song")));
        last = FakeCar.place(getIntent(), FakeCar.HOME);
        drive = new FakeDrive(nav, state, new FakeDrive.Listener() {
            @Override public void onPlace(Location l) { onLocationChanged(l); }
            @Override public void onCar(boolean shown) {
                if (shown) changed();
                else wake();
            }
        });
    }

    /** The name of the model that is wanted now, and how it is turned. */
    private String model() {
        String own = Prefs.text(this, Prefs.MODEL, "");
        return (own.isEmpty() ? Vehicle.now.model : own) + "@" + Prefs.of(this).getInt(Prefs.MODEL_TURN, 0);
    }

    private void paint() {
        for (int i = 0; i < 3; i++) stage.frame.paint[i] = (Vehicle.now.paint >> 16 - 8 * i & 255) / 255f;
        repaint = true;
    }

    private CarSignals signals(Profile profile) {
        CarSignals s = new CarSignals(this, state, Garage.sources(this, profile), false, shown -> {
            if (opening != null && state.driving) opening.skip();
            if (shown) changed();
            else wake();
        });
        if (!fake) s.remember(getSharedPreferences("car", MODE_PRIVATE));
        return s;
    }

    @Override protected void onActivityResult(int what, int result, Intent i) {
        if (result == RESULT_OK && i != null && i.getData() != null) take(what, i.getData());
    }

    private void take(int what, android.net.Uri u) {
        new Thread(() -> {
            String said;
            boolean done = false;
            try {
                said = Take.in(this, what, u);
                done = true;
            } catch (IOException | RuntimeException e) {
                said = Lang.f("Gagal: %s", e.getMessage());
            }
            String says = said;
            boolean ok = done;
            main.post(() -> {
                if (isDestroyed()) return;
                settings.taken();
                settings.say(says);
                if (ok) apply(SettingsView.LOOK | SettingsView.SOURCES);
            });
        }, "take").start();
    }

    @Override public void openApp(int i) {
        java.util.List<AppsView.App> all = apps.favourites();
        if (i < all.size()) apps.start(all.get(i));
    }
    @Override public void editCards() { settings(SettingsView.CARDS); }

    private void openDashcam() {
        String own = Prefs.text(this, Prefs.DASHCAM, "own");
        if (own.equals("own")) guests.open(Dashcam.intent());
        else for (AppsView.App a : apps.all()) if (a.key().equals(own)) apps.start(a);
    }

    /** The key for it: the launcher's view, or the app of the unit. */
    private void parking() {
        if (!Prefs.text(this, Prefs.PARK, "own").equals("unit")) {
            own(Rooms.PARKING);
            return;
        }
        String key = Prefs.text(this, Prefs.PARK_APP, "");
        for (AppsView.App a : apps.all()) if (a.key().equals(key)) apps.start(a);
    }

    private TurnCard turns;
    private final ParkWatch parks = new ParkWatch();
    private final Beeper beeper = new Beeper();
    private final Runnable around = this::around;
    private static final long AROUND_MS = 150;

    /** What the cameras and sensors around the car call for. */
    private void around() {
        if (turns == null) return;
        if (visible && park.open) park.look();
        boolean again = turns.look(visible, visible && park.open);
        if (visible) {
            boolean own = Prefs.text(this, Prefs.PARK, "own").equals("own") && (Eyes.any() || Park.known(state)), seen = park.open;
            int what = parks.look(state, own && Prefs.on(this, Prefs.PARK_REVERSE, true), own && Prefs.on(this, Prefs.PARK_NEAR, true), seen, SystemClock.elapsedRealtime());
            if (what > 0) park.open(false);
            else if (what < 0) park.close();
            if (what != 0) wake();
            again |= parks.waits();
            float front = Park.nearest(state, Park.FRONT), rear = Park.nearest(state, Park.REAR);
            beeper.set(own && state.lever != CarState.PARK && Prefs.on(this, Prefs.PARK_BEEP, false) && (seen || state.reverse) ? Park.beat(Park.nearest(state, -1)) : -1, !(front < rear));
        } else beeper.set(-1, false);
        main.removeCallbacks(around);
        if (again) main.postDelayed(around, AROUND_MS);
    }

    private SharedPreferences ui() { return getSharedPreferences("ui", MODE_PRIVATE); }

    private void size(int w, int h) {
        if (w == 0 || h == 0) return;
        dockHigh(w, h);
        h -= below;
        Screen s = Screen.of(w, h, Settle.size(this));
        if (stage.frame.width == s.width && stage.frame.height == s.height && Theme.scale == s.scale) return;
        Log.i(TAG, "screen " + w + "x" + h + ", laid out as " + s.width + "x" + s.height + (s.tall ? ", upright" : ""));
        Theme.scale = s.scale;
        Screen.bar = Math.round((StatusPainter.away ? 0 : StatusPainter.HEIGHT) + theirs() / s.scale);
        stage.resize(s);
        cards.setInset(Screen.bar);
        int bar = Math.round(Screen.bar * s.scale), high = h, foot = below;
        main.post(() -> { // not in the middle of a layout
            layout.setScaleX(s.scale);
            layout.setScaleY(s.scale);
            layout.setLayoutParams(new FrameLayout.LayoutParams(s.width, (int) Math.ceil((high + foot) / s.scale)));
            car.setBelow(foot);
            map.setBelow(foot);
            cards.setLayoutParams(new FrameLayout.LayoutParams(s.width, 2 * s.height)); // see NavView.fit
            map.setInset(bar);
            guests.setInset(bar);
            condition.frame(0, 0, w, high, w, false);
            park.frame(0, 0, w, high, w, false);
            changed();
        });
        changed();
    }

    @Override protected void onStart() {
        super.onStart();
        tuner.start();
        safety.opens();
        visible = true;
        registerReceiver(keys, new IntentFilter(KEYS));
        map.onStart();
        car.onResume();
        media.start();
        if (!fake) try {
            for (String provider : places.getAllProviders()) {
                Location l = places.getLastKnownLocation(provider);
                if (l != null && (last == null || l.getTime() > last.getTime())) last = l;
            }
        } catch (SecurityException e) {
            Log.w(TAG, "place: " + e);
        }
        if (last != null) {
            signals.at(last.getLatitude(), last.getLongitude());
            locate(last);
        }
        if (settled != Settle.changes) apply(SettingsView.ALL); // changed by something else, such as a file that was opened
        nav.resume();
        listen(true);
        tick.run();
        changed();
    }

    @Override protected void onStop() {
        visible = false;
        tuner.stop();
        unregisterReceiver(keys);
        safety.leaves();
        quick.close();
        apps.close();
        settings.close();
        main.removeCallbacks(tick);
        if (!nav.driving()) listen(false); // directions go on behind another app
        media.stop();
        car.onPause();
        map.onStop();
        super.onStop();
    }

    private void listen(boolean on) {
        if (listening == on) return;
        listening = on;
        if (fake) return; // the place comes from adb
        if (!on) places.removeUpdates(this);
        else try {
            if (places.getAllProviders().contains(LocationManager.GPS_PROVIDER)) places.requestLocationUpdates(LocationManager.GPS_PROVIDER, 1000, 0, this);
        } catch (SecurityException e) {
            Log.w(TAG, "GPS: " + e);
        }
    }

    @Override protected void onDestroy() {
        if (!made) { // see onCreate
            super.onDestroy();
            return;
        }
        main.removeCallbacksAndMessages(null);
        if (Bench.now == bench) Bench.now = null;
        listen(false);
        nav.quit();
        laneThread.quit();
        if (!fake) signals.stop();
        else drive.quit();
        volume.stop();
        beeper.set(-1, false);
        buttons.stop();
        guests.quit();
        map.onDestroy();
        super.onDestroy();
    }

    /** Most head units do not know day and night themselves: the car's lamps tell, and the clock. */
    private boolean dark() { return Settle.dark(this, state.smallLamps || state.headlight); } // Android's own setting follows this one, see GuestView

    /** What the graphics chip has to do has changed while all goes on. */
    private void tuned() {
        if (car.samples != Quality.now.samples) { // the one thing that the graphics chip fixes once and for all: only the picture of the car comes anew
            CarView old = car;
            root.addView(car = car(), root.indexOfChild(old));
            root.removeView(old);
            car.setBelow(below);
            if (visible) car.onResume();
        }
        car.resize();
        map.tuned();
        changed();
    }

    private void light() {
        if (dark() == stage.night) lightFor = 0;
        else if (++lightFor >= LIGHT_HOLDS) {
            lightFor = 0;
            stage.night = !stage.night;
            map.setNight(stage.night);
            guests.setNight(stage.night);
            themes();
            bars();
            if (opening != null) opening.setNight(stage.night);
            changed();
        }
    }

    /** Our own status bar takes the place of the unit's. That one comes with a swipe from the top; ours is away then, and takes its place back after a moment. */
    /** The very first time: which car is it. */
    private void welcome() {
        if (fake || Prefs.of(this).getBoolean(Prefs.READY, false)) return;
        Prefs.of(this).edit().putBoolean(Prefs.READY, true).apply();
        if (Garage.chosen(this).equals("generic")) settings.show("car/catalog");
    }

    private void bars() {
        main.removeCallbacks(ours);
        getWindow().setStatusBarColor(0);
        int how = View.SYSTEM_UI_FLAG_LAYOUT_STABLE | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN;
        if (!StatusPainter.below) how |= View.SYSTEM_UI_FLAG_FULLSCREEN | View.SYSTEM_UI_FLAG_IMMERSIVE;
        else if (!stage.night) how |= View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR;
        if (!Prefs.on(this, Prefs.KEYS, false)) how |= View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION | View.SYSTEM_UI_FLAG_IMMERSIVE;
        else {
            getWindow().setNavigationBarColor(stage.night ? Edges.NIGHT_BAR : Edges.DAY_BAR);
            if (!stage.night && android.os.Build.VERSION.SDK_INT >= 26) how |= View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR;
        }
        getWindow().getDecorView().setSystemUiVisibility(how);
    }

    private final Runnable ours = this::bars;

    private void unitsBar(boolean there) {
        if (StatusPainter.below) return; // it belongs there
        hud.setUnitsBar(there);
        main.removeCallbacks(ours);
        if (there) main.postDelayed(ours, UNITS_BAR_MS);
    }

    /** A keyboard or a dialog may have brought the unit's bar back. */
    @Override public void onWindowFocusChanged(boolean on) {
        super.onWindowFocusChanged(on);
        if (on) bars();
    }

    private Theme theme() { return stage.night ? Theme.dark() : Theme.day(); }

    /** Once a second: song progress, clock, light and connections and, when due, the weather. */
    private final Runnable tick = new Runnable() {
        @Override public void run() {
            if (state.playing) {
                media.advance();
                hud.invalidate();
            }
            links.update(quick.open());
            guests.look();
            volume.update();
            light();
            if (minute != (minute = System.currentTimeMillis() / 60_000)) hud.invalidate();
            History.step(state, SystemClock.elapsedRealtime());
            if (dock != null) dock.invalidate();
            if (settings.open()) settings.body.invalidate();
            if (apps.open()) apps.body.invalidate();
            if (!fake && last != null && SystemClock.elapsedRealtime() - seenAt > BLIND_MS && signals.track.kmh > 1) place(last); // a tunnel
            if (last != null) weather.update(last.getLatitude(), last.getLongitude());
            main.postDelayed(this, 1000);
        }
    };

    private void changed() {
        repaint = true;
        if (quick.open()) quick.invalidate();
        guests.changed();
        if (buttons != null) buttons.look(state);
        around();
        wake();
    }

    @Override public void wake() {
        if (scheduled || !visible) return;
        scheduled = true;
        Choreographer.getInstance().postFrameCallback(this);
    }

    @Override public void doFrame(long ns) {
        scheduled = false;
        if (!visible || stage.frame.width == 0) return;
        // With only the road rolling by, every second picture has to be enough for a graphics chip that cannot do more.
        long least = Quality.now.fps >= 60 ? 12_000_000 : 1_000_000_000L / Quality.now.fps - 5_000_000; // a display of 120 pictures a second need not have them all
        if (mode == Stage.ROAD_ONLY && !repaint && (ns - lastFrame < least || ns - lastFrame < HALF_RATE_NS && !car.keepsUp())) {
            wake();
            return;
        }
        float dt = mode == Stage.REST ? 1 / 60f : (ns - lastFrame) / 1e9f;
        lastFrame = ns;
        int before = mode;
        if (stage.guest && !stage.panes.apps()) stage.alone(true); // what was chosen in a panel has opened somewhere else
        mode = stage.step(dt, state, SystemClock.elapsedRealtime());
        CarScene.Frame f = stage.frame;
        panels();
        if (stage.guest && stage.split == 0 && stage.splitTo == Stage.HOME && !stage.whole() && !stage.panes.map()) guests.alone(Panes.MAP); // pushed aside
        int edge = f.tall ? f.deep > 0 ? Math.round(f.width * Theme.scale) : 0 : Math.round((f.left + f.slip) * Theme.scale), foot = Math.round((f.tall ? f.bar + f.deep : f.height) * Theme.scale);
        boolean rests = stage.rests();
        guests.place(edge, Math.max(edge, f.room * Theme.scale), stage.room() * Theme.scale, foot, rests);
        // The 3D picture is the heaviest part of the screen: not again while typing or for a new number on a card.
        if (mode != Stage.REST || before != Stage.REST || repaint) car.show(stage.frame);
        boolean lies = stage.doing > 0 || stage.look == Stage.CONDITION;
        if ((condition.getVisibility() == View.VISIBLE) != lies) condition.setVisibility(lies ? View.VISIBLE : View.GONE);
        if (lies && (mode != Stage.REST || before != Stage.REST || repaint)) condition.invalidate();
        park.step(repaint || mode != Stage.REST || before != Stage.REST);
        turns.step(dt);
        float cover = 1 - stage.veiled, corner = (1 - stage.alone()) * cover;
        if (map.getAlpha() != corner) map.setAlpha(corner);
        for (int n = Panes.APPS; n <= Panes.SETTINGS; n++) if (panel(n).getAlpha() != cover) panel(n).setAlpha(cover);
        boolean mapped = stage.panes.sees(Panes.MAP) >= 0;
        map.cover(!mapped && stage.split >= 1);
        float clear = (1 - stage.inside) * cover * (1 - stage.lone * Mat.clamp(1 - stage.split, 0, 1));
        if (cards.getAlpha() != clear) {
            cards.setAlpha(clear);
            cards.setVisibility(clear == 0 ? View.INVISIBLE : View.VISIBLE);
        }
        map.layout(stage.split, edge, mapped ? Math.round(f.mapFrom * Theme.scale) : 0, mapped ? Math.round(f.map * Theme.scale) : 0, f.pushed() * Theme.scale, foot, f.mapWide * Theme.scale, rests, f.drive);
        limits();
        cards.fit();
        int speed = Float.isNaN(stage.speed) ? -1 : Math.round(stage.speed);
        if (repaint || stage.panelMoved || speed != shownSpeed) hud.invalidate();
        if (stage.panelMoved) cards.invalidate();
        if (this.foot != null) {
            boolean sees = map.atFoot(mapFoot);
            this.foot.look(mapFoot[0], mapFoot[1], sees ? map.glass.there * corner : 0, stage.night);
            if (stage.panelMoved) this.foot.invalidate(); // the map behind it has moved
        }
        shownSpeed = speed;
        repaint = false;
        if (!seen && opening == null) {
            seen = true;
            main.postDelayed(safety::opened, Safety.GOOD_MS);
        }
        if (mode != Stage.REST) wake();
    }

    @Override protected void onNewIntent(Intent i) {
        if (i.hasCategory(Intent.CATEGORY_HOME) && !i.getBooleanExtra(TOLD, false)) home();
        String wanted = i.getStringExtra("open"); // adb: am start -n id.anima/.HomeActivity --es open PACKAGE
        Intent app = wanted == null ? null : wanted.equals(Dashcam.APP) ? Dashcam.intent() : Rooms.index(wanted) >= 0 ? Rooms.intent(wanted) : getPackageManager().getLaunchIntentForPackage(wanted);
        boolean beside = i.getBooleanExtra("beside", false); // --ez beside true: as if chosen from the list after a touch on the sign for it
        if (app != null) guests.open(app, beside ? GuestView.Put.BESIDE : GuestView.Put.THERE);
        file(i);
        if (i.hasExtra("choose")) choose(i.getStringExtra("choose")); // --es choose PACKAGE: as if touched in the drawer
        storm(i);
        String dash = i.getStringExtra("dash"); // in the dashcam's window, see DashView.rehearse
        if (dash != null) guests.dash(dash);
        int touched = i.getIntExtra("guest", GuestPainter.NONE); // --ei guest N: as a touch on the row in the status bar
        if (touched != GuestPainter.NONE) guest(touched, beside);
        if (i.getBooleanExtra("apps", false)) apps(); // --ez apps true; then --ei lift N opens the menu of the N-th app, with --ef x X --ef y Y a finger holds it there
        if (i.hasExtra("lift")) apps.rehearse(i.getIntExtra("lift", 0), i.getFloatExtra("x", -1), i.getFloatExtra("y", -1));
        if (i.hasExtra("settings")) settings(i.getStringExtra("settings")); // --es settings PAGE
        float edge = i.getFloatExtra("edge", -1); // --ef edge X: as if it had been pulled there, in the measure of the layout; with --ei border N one between two views; --ez hold true: the finger stays there
        if (edge >= 0) {
            int border = i.getIntExtra("border", 0);
            boolean hold = i.getBooleanExtra("hold", false);
            if (border > 0 && border < stage.panes.count) {
                stage.pullBorder(border, edge);
                if (!hold) pushed(stage.letGoBorder(0));
            } else {
                stage.pull(edge);
                if (hold) {
                    wake();
                    return;
                }
                stage.letGo(0);
                sized();
            }
        }
        if (fake) {
            String sim = i.getStringExtra("sim");
            if (sim != null) drive.set(sim);
            if (i.hasExtra("song")) media.play(!"no".equals(i.getStringExtra("song")));
            if (FakeCar.apply(i, state)) {
                drive.leave();
                changed();
            }
            Location l = FakeCar.place(i, null);
            if (l != null) onLocationChanged(l);
        }
        float part = i.getFloatExtra("rehearse", -1);
        if (part < 0 || !nav.driving() || nav.route() == null) return;
        if (drive != null) drive.leave();
        rehearsal = new Rehearsal(nav, state, Math.min(part, 1), i.getBooleanExtra("astray", false), this::locate);
    }

    /** Only while adb tries out all that can be opened and pulled, see Storm. */
    private Storm storm;

    /** As a touch on it in the drawer. */
    private void choose(String id) {
        for (AppsView.App a : apps.all()) if (a.packageName.equals(id)) {
            apps.start(a);
            return;
        }
    }

    private void storm(Intent i) {
        int rounds = i.getIntExtra("storm", 0);
        if (!BuildConfig.DEBUG || !fake || rounds <= 0 || storm != null && !storm.over) return;
        storm = new Storm(new Storm.Home() {
            @Override public Stage stage() { return stage; }
            @Override public void open(Intent i, GuestView.Put put) { guests.open(i, put); }
            @Override public void choose(String id) { HomeActivity.this.choose(id); }
            @Override public void drawer(boolean beside) { apps(beside); }
            @Override public void settings(String page) { HomeActivity.this.settings(page); }
            @Override public void touch(int what) { guest(what); }
            @Override public int tabs() { return guests.tabs.size(); }
            @Override public void home() { HomeActivity.this.home(); }
            @Override public void back() { onBackPressed(); }
            @Override public void car(Intent as) {
                FakeCar.apply(as, state);
                changed();
            }
            @Override public String moves() { return stage.rests() && !apps.moving() && !settings.moving() ? null : stage.moves() + (apps.moving() ? " drawer" : "") + (settings.moving() ? " settings" : "") + (visible ? "" : " unseen") + (scheduled ? "" : " asleep"); }
            @Override public String wrong() { return HomeActivity.this.wrong(); }
        }, getWindow().getDecorView(), rounds, i.getIntExtra("seed", 1), i.getStringExtra("with"));
    }

    /** Whether what stands on the screen is what is wanted there, once all has come to rest: what is wrong, or null. */
    private String wrong() {
        Panes p = stage.panes;
        boolean beside = stage.split > 0, mapped = !beside || p.map(), bare = mapped && stage.veiled == 0 && (stage.lone == 0 || beside);
        StringBuilder s = new StringBuilder();
        if (stage.guest != p.apps()) s.append("guest ").append(stage.guest).append("; ");
        String m = stage.veiled > 0 || stage.alone() > 0 ? null : map.wrong(mapped);
        if (m != null) s.append(m).append("; ");
        if (cards.getAlpha() != (bare ? 1 : 0) || (cards.getVisibility() == View.VISIBLE) != bare) s.append("the map's cards ").append(cards.getAlpha()).append("; ");
        String g = stage.film != Stage.NO_FILM ? null : guests.wrong(beside); // behind a camera they lie as they will afterwards
        if (g != null) s.append(g).append("; ");
        CarScene.Frame f = stage.frame;
        boolean above = stage.look == Stage.ABOVE, film = stage.film != Stage.NO_FILM;
        if (!park.open && (above || film)) s.append("parking view gone, but not its look; ");
        if ((park.getVisibility() == View.VISIBLE) != park.open) s.append("parking view ").append(park.open ? "hidden; " : "still there; ");
        if (f.above != (above ? 1 : 0) || stage.around != (above ? 1 : 0)) s.append("from above ").append(f.above).append(' ').append(stage.around).append("; ");
        if (stage.filmed != (film ? 1 : 0)) s.append("picture ").append(stage.filmed).append("; ");
        if ((condition.getVisibility() == View.VISIBLE) != (stage.look == Stage.CONDITION)) s.append("condition ").append(stage.doing).append("; ");
        if (stage.peeks != (stage.peek ? 1 : 0) || f.inset < f.bar || !stage.peek && !f.tall && f.inset != f.bar) s.append("card above the car ").append(stage.peeks).append(' ').append(f.inset).append("; ");
        for (int n = Panes.APPS; n <= Panes.SETTINGS; n++) {
            SidePanel a = panel(n);
            boolean there = p.has(n) && beside;
            if (stage.whole() && !beside && p.has(n) && a.open()) continue; // it waits until the car has been looked at
            if (a.open() != there || (a.getVisibility() == View.VISIBLE) != there || there && a.body.getAlpha() != 1) s.append("panel ").append(n).append(a.open() ? " open" : " shut").append(", seen ").append(a.getVisibility() == View.VISIBLE).append(' ').append(a.body.getAlpha()).append("; ");
        }
        if (s.length() == 0) return null;
        return s.append("wanted ").append(java.util.Arrays.toString(java.util.Arrays.copyOf(p.view, p.count))).append(" seen ").append(java.util.Arrays.toString(java.util.Arrays.copyOf(p.seen, p.shown))).append(" split ").append(stage.split).toString();
    }

    private void locate(Location l) {
        if (nav.locate(l)) map.locate(nav, l.getSpeed() * 3.6f);
        else {
            east += (eastTo - east) * .4f;
            north += (northTo - north) * .4f;
            Location on = new Location(l);
            on.setLatitude(l.getLatitude() + north / 111_195);
            on.setLongitude(l.getLongitude() + east / 111_195 / Math.cos(Math.toRadians(l.getLatitude())));
            map.locate(on);
        }
        lanes(l);
    }

    /** Shows the car where it is now, not where GPS saw it seconds ago. l: what GPS said last. */
    private void place(Location l) {
        Track t = signals.track;
        if (t.at(SystemClock.elapsedRealtime())) {
            l = new Location(l);
            l.setLatitude(t.lat);
            l.setLongitude(t.lon);
            l.setBearing(t.heading);
            l.setSpeed(Math.abs(t.kmh) / 3.6f);
            l.setAccuracy(Math.max(l.getAccuracy(), ROUGHLY) + t.blind * .03f);
        } else if (l == last && SystemClock.elapsedRealtime() - seenAt > BLIND_MS) return; // nothing new
        locate(l);
    }

    /** Works out what the road under the car looks like. Without road data or a sure answer it stays the plain one. */
    private void lanes(Location l) {
        if (!stage.road || !visible || lanesBusy || !Quality.now.road) return;
        lanesBusy = true;
        double lat = l.getLatitude(), lon = l.getLongitude();
        float kmh = l.getSpeed() * 3.6f, heading = l.hasBearing() && kmh > 7 ? l.getBearing() : -1, accuracy = l.hasAccuracy() ? l.getAccuracy() : 0, at = stage.frame.lay.driven, done = nav.done();
        Route r = nav.driving() ? nav.route() : null;
        laneWork.post(() -> {
            Lanes.Plan p = null;
            try {
                p = plan(lat, lon, heading, kmh, accuracy, r, done);
            } catch (IOException | RuntimeException e) {
                Log.w(TAG, "lanes: " + e);
            }
            Lanes.Plan plan = p;
            main.post(() -> {
                lanesBusy = false;
                stage.frame.lay.plan(plan, stage.frame.drive < .5f, at);
                float[] left = plan == null ? new float[2] : fake ? new float[]{plan.east, plan.north} : signals.track.road(plan.east, plan.north);
                eastTo = left[0];
                northTo = left[1];
                wake();
            });
        });
    }

    /** Country.changes when the road was set up. */
    private int roadsOf;

    private Lanes.Plan plan(double lat, double lon, float heading, float kmh, float accuracy, Route r, float done) throws IOException {
        File nav = new File(getFilesDir(), "nav"), rules = new File(nav, "mobil.brf");
        if (lanes == null || roadsOf != Country.changes) {
            if (!new File(nav, "roads/" + Router.file(lat, lon)).exists() || !rules.exists()) return null;
            lanes = new Lanes(new Land(rules, new File(nav, "roads")), !Country.now.left);
            boards = new SignPainter();
            roadsOf = Country.changes;
        }
        lanes.know(new File(nav, "packs"), lat, lon);
        long was = lanes.took;
        Lanes.Plan p = lanes.update(lat, lon, heading, kmh, accuracy, r, done);
        if (lanes.took != was) Log.i(TAG, "lanes: roads read in " + lanes.took + " ms");
        if (p != null) boards.paint(p);
        return p;
    }

    @Override public void onLocationChanged(Location l) {
        last = l;
        if (rehearsal != null && rehearsal.running) return;
        if (fake) {
            locate(l);
            return;
        }
        long now = SystemClock.elapsedRealtime();
        seenAt = now;
        signals.at(l.getLatitude(), l.getLongitude());
        if (l.hasSpeed()) signals.gps(l.getSpeed() * 3.6f);
        if (l.hasAltitude()) state.altitude = (float) l.getAltitude();
        if (l.hasBearing() && l.getSpeed() > 1.5f) state.heading = l.getBearing();
        signals.track.gps(l.getLatitude(), l.getLongitude(), l.getSpeed() * 3.6f, l.hasBearing() ? l.getBearing() : -1, now);
        place(l);
        // Lets a drive prove the box's speed: both numbers side by side, without the place.
        if (l.getSpeed() > 5 && l.getTime() / 1000 % 10 == 0) Log.i(TAG, "speed gps=" + Math.round(l.getSpeed() * 3.6f) + " car=" + signals.own());
    }
    @Override public void onStatusChanged(String provider, int status, Bundle extras) { }
    @Override public void onProviderEnabled(String provider) { }
    @Override public void onProviderDisabled(String provider) { }

    @Override public void quick(float x) {
        links.update(true);
        CarScene.Frame f = stage.frame;
        boolean onMap = stage.panes.map() && stage.split >= 1 && x < f.map && f.map > 700;
        float to = onMap ? f.map : f.width;
        quick.toggle(f.flip ? f.width - x : x, f.flip ? f.width - to : 0, f.flip ? f.width : to, f.bar);
    }
    @Override public void apps() { apps(false); }

    private void apps(boolean beside) { apps.toggle(beside); }

    /** Opens the settings; page null: where they were. */
    void settings(String page) { settings.show(page); }

    // ---- the two panels: views beside the car like all others

    /** The car had the screen for itself before one came. */
    private boolean alone;

    private final SidePanel.Frame panels = new SidePanel.Frame() {
        @Override public void came(SidePanel p) { HomeActivity.this.came(p); }
        @Override public void went(SidePanel p) {
            if (alone && stage.splitTo == Stage.BOTH && !(p == apps && apps.chosen())) { // it goes out with the edge, see doFrame
                stage.choose(Stage.HOME);
                wake();
            } else leave(number(p), true);
        }
        @Override public void touched(SidePanel p) {
            if (stage.panes.active == number(p) || !stage.panes.has(number(p))) return;
            stage.panes.active = number(p);
            changed();
        }
        @Override public void moved() {
            if (cards == null || settings == null || !limits()) return;
            cards.fit();
            hud.invalidate();
        }
    };

    /** How much of the map can be seen between the views beside it and under a panel that comes or goes. True if that is another part than before. */
    private boolean limits() {
        CarScene.Frame f = stage.frame;
        float l = f.seen[0], r = f.seen[1];
        f.seen[0] = f.mapped >= 1 ? f.mapFrom : 0;
        f.seen[1] = f.mapped >= 1 ? f.map : f.width;
        apps.cut(f.seen, f.width, f.flip);
        settings.cut(f.seen, f.width, f.flip);
        return l != f.seen[0] || r != f.seen[1];
    }

    private int number(SidePanel p) { return p == apps ? Panes.APPS : Panes.SETTINGS; }
    private SidePanel panel(int number) { return number == Panes.APPS ? apps : settings; }

    private void came(SidePanel p) {
        plain();
        quick.close();
        SidePanel other = p == apps ? settings : apps;
        boolean swaps = stage.panes.has(number(other));
        if (stage.splitTo == Stage.HOME) alone = true;
        else if (!swaps) alone = false;
        boolean hidden = stage.away();
        stage.guest();
        boolean seen = stage.panes.sees(number(p)) >= 0, aside = stage.enter(number(p), ui().getInt("panel", Panes.PANEL));
        other.over();
        if (hidden) stage.panes.land(false); // it comes in with the edge
        if (aside || swaps || hidden || seen) p.still();
        else {
            p.come(true);
            stage.panes.comes = number(p);
        }
        hud.guests(guests.tabs, nav.state);
        changed();
        wake();
    }

    /** A panel goes, and what stood there before it is back. ended: the car gets back what it had, too. */
    private void leave(int number, boolean ended) {
        if (!stage.panes.has(number)) return;
        boolean covers = stage.panes.covers();
        stage.panes.leave(number);
        SidePanel p = panel(number);
        if (!p.open() && !(p == apps && apps.chosen())) { // what has been chosen in it comes at once, and all is one change then
            if (!stage.away() && stage.panes.sees(number) < 0) p.come(false); // it was still on its way
            else if (!stage.away() && covers) { // it slides off what it had covered; otherwise the others push it out
                p.come(false);
                stage.panes.land(false);
            }
            if (!stage.panes.apps() && stage.guest) stage.alone(ended);
        }
        hud.guests(guests.tabs, nav.state);
        changed();
        wake();
    }

    /** Every picture: panels that cannot be seen any more are gone, and those that something else has replaced. */
    private void panels() {
        for (int n = Panes.APPS; n <= Panes.SETTINGS; n++) {
            SidePanel p = panel(n);
            if (!stage.panes.has(n)) {
                if (!p.dragging()) p.over();
            } else if (stage.away() && stage.splitTo == Stage.HOME && !stage.whole()) {
                p.over();
                leave(n, true);
            } else if (!p.open() && stage.splitTo != Stage.HOME) leave(n, false);
        }
    }

    @Override public void guest(int what) { guest(what, apps.beside()); }

    /** beside: what was touched comes beside what is seen. */
    private void guest(int what, boolean beside) {
        Panes p = stage.panes;
        if (what == GuestPainter.SPLIT) {
            apps(true);
            return;
        }
        plain();
        apps.close();
        if (what == GuestPainter.BACK) guests.back();
        else if (what == GuestPainter.CLOSE) guests.close();
        else {
            int view = what == GuestPainter.MAP ? Panes.MAP : what - GuestPainter.TAB < guests.tabs.size() ? guests.tabs.get(what - GuestPainter.TAB).window : Panes.NOTHING;
            if (stage.splitTo != Stage.HOME && p.has(view)) {
                if (beside) return;
                if (p.count > 1) guests.alone(view);
                else if (view != Panes.MAP) stage.choose(stage.splitTo == Stage.MAP ? Stage.BOTH : Stage.MAP); // once more: over the whole screen, and back
            } else {
                GuestView.Put put = beside ? GuestView.Put.BESIDE : GuestView.Put.THERE;
                if (view == Panes.MAP) guests.map(put);
                else guests.show(what - GuestPainter.TAB, put);
                if (stage.splitTo == Stage.HOME) stage.choose(Stage.BOTH);
            }
            wake();
        }
    }
    @Override public void pushed(int view) {
        int panel = stage.panes.panel();
        if (Panes.panel(view)) {
            panel(view).over();
            leave(view, false);
        } else if (view != Panes.NOTHING) {
            ui().edit().putInt("edge", stage.chosen).apply();
            guests.away(view);
        } else if (panel != Panes.NOTHING && stage.panes.count > 1) ui().edit().putInt("panel", Math.round(stage.room() * stage.panes.to[1])).apply(); // it stands first
        wake();
    }
    @Override public void sized() {
        if (park.open) park.sized(stage.pulled);
        ui().edit().putInt("edge", stage.chosen).apply();
        guests(GuestView.CHANGED); // one may have had to make room for the car
        wake();
    }
    /** What is open or seen beside the car has changed, see GuestView. */
    private void guests(int what) {
        hud.guests(guests.tabs, nav.state);
        if (!stage.panes.map() && nav.state.mode == NavState.SEARCH) nav.close();
        if (what == GuestView.OPENED) {
            plain();
            apps.over();
            settings.over();
            stage.guest();
        }
        else if (!stage.panes.apps() && stage.guest) stage.alone(what == GuestView.ENDED);
        changed();
    }
    @Override public void previous() { media.previous(); }
    @Override public void toggle() { media.toggle(); }
    @Override public void next() { media.next(); }
    @Override public boolean covered(float x, float y) { return condition.takes(x, y) || park.takes(x, y); }
    @Override public void condition() { own(Rooms.CAR); }
    @Override public void openPlayer() { own(Rooms.MUSIC); }
    @Override public void openSource(int i) { media.openSource(i); }
    @Override public void tools(Canvas c, ToolPainter p, Theme t, int pressed) {
        if (stage.inside == 1) return;
        int all = stage.inside > 0 ? c.saveLayerAlpha(null, Math.round(255 * (1 - stage.inside))) : c.save();
        c.clipRect(stage.frame.seen[0], -200, stage.frame.seen[1], stage.frame.height);
        p.draw(c, stage.frame, t, nav.route() != null, !map.following(), toolsOpen, map.flat(), map.north(), -map.turned(), pressed);
        c.restoreToCount(all);
    }
    @Override public int toolAt(float x, float y) { return !stage.panes.map() ? ToolPainter.NONE : ToolPainter.at(stage.frame, nav.route() != null, !map.following(), toolsOpen, x, y); }
    /** The tools of the map were asked for; after a while without a touch they go again. */
    private boolean toolsOpen;
    private static final long TOOLS_MS = 8000;
    private final Runnable toolsClose = () -> showTools(false);
    private void showTools(boolean on) {
        toolsOpen = on;
        main.removeCallbacks(toolsClose);
        if (on) main.postDelayed(toolsClose, TOOLS_MS);
        hud.invalidate();
    }
    @Override public void tool(int what) {
        showTools(what == ToolPainter.MORE ? !toolsOpen : toolsOpen && what != ToolPainter.BACK);
        switch (what) {
            case ToolPainter.NORTH: map.toggleNorth(); break;
            case ToolPainter.TILT: map.toggleFlat(); break;
            case ToolPainter.PLUS: map.zoom(1); break;
            case ToolPainter.MINUS: map.zoom(-1); break;
            case ToolPainter.WHOLE: map.showRoute(); break;
            case ToolPainter.GOOGLE: openMaps(null); break;
            case ToolPainter.BACK: map.follow(); break;
        }
    }
    @Override public void cards(boolean away) { ui().edit().putBoolean("tucked", away).apply(); }
    @Override public void showRoute() {
        if (stage.splitTo == Stage.HOME) {
            stage.choose(Stage.BOTH);
            wake();
            main.postDelayed(map::showRoute, 700); // once the map is open
        } else map.showRoute();
    }

    /** While an app in one of the windows has the focus, Android drops the home key: it looks for a home screen on that app's own display. */
    private final BroadcastReceiver keys = new BroadcastReceiver() {
        @Override public void onReceive(Context c, Intent i) {
            if (!HOME_KEY.equals(i.getStringExtra(KEY))) return;
            if (Safety.isHome(c)) home();
            else startActivity(Safety.homeKey());
        }
    };

    /** The home key: the car gets the whole screen, whatever is in front of it. Apps stay open in the status bar, and a route goes on. */
    private void home() {
        plain();
        quick.close();
        apps.close();
        settings.close();
        int mode = nav.state.mode;
        if (mode == NavState.SEARCH || mode == NavState.PREVIEW) nav.close();
        stage.home(state);
        wake();
    }

    /** Back closes the card in front, then shows what stands there by itself again; a route goes on until it is ended on its card. This is the home screen, so there is nothing behind it. */
    @Override public void onBackPressed() {
        if (park.open && !quick.open()) {
            if (!park.back()) plain();
            return;
        }
        if (apps.open() || quick.open() || settings.open()) {
            if (apps.open() && apps.back() || settings.open() && settings.back()) return;
            apps.close();
            settings.close();
            quick.close();
            return;
        }
        if (stage.look != Stage.PLAIN) {
            plain();
            return;
        }
        if (stage.panes.apps() && stage.splitTo != Stage.HOME) {
            guests.back();
            return;
        }
        int mode = nav.state.mode;
        if (mode == NavState.SEARCH || mode == NavState.PREVIEW) nav.close();
        else if (stage.splitTo != stage.stands && !stage.road) {
            stage.choose(stage.stands);
            wake();
        }
    }

    @Override public void onGlass() {
        if (hud == null) return;
        hud.invalidate();
        cards.invalidate();
        if (quick.open()) quick.invalidate();
        if (foot != null) foot.invalidate();
    }
    @Override public void onMap() { if (hud != null) hud.invalidate(); }
    @Override public void onPin(int n) { nav.pick(n); }
    @Override public void onPoint(double lat, double lon) { nav.go(lat, lon); }

    @Override public void openMaps(NavState.Place to) { guests.open(GoogleMaps.intent(this, to)); }

    @Override public void onNavigation() {
        cards.changed();
        if (stage.guest) hud.invalidate(); // the turn stands in the status bar then
        map.above(nav.state.nearby());
        map.pins(nav.state.nearby() ? nav.state.found : java.util.Collections.emptyList());
        if (routed != (routed = nav.route() != null)) hud.invalidate();
        if (visible) wake(); // Stage finds out whether anything has to move for it
        else if (!nav.driving()) listen(false);
        if (drive != null) main.post(drive::look); // not in the middle of the navigation's own work
    }
    @Override public void onRoute(NavState.Place to, Route r, boolean whole) { map.show(to, r, whole); }
    @Override public String road(double lat, double lon) { return map.road(lat, lon); }
}
