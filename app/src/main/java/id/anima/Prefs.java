package id.anima;

import android.content.Context;
import android.content.SharedPreferences;

/** The user's settings: how each is called where it is kept, and what it is as long as nobody has touched it. */
final class Prefs {
    /** The car: which profile, what has been changed in it, the 3D model ("" the profile's own), its colour (0 the profile's), and whether a car is only played. */
    static final String PROFILE = "profile", CHANGES = "changes", MODEL = "model", MODEL_TURN = "model_turn", PAINT = "paint", DEMO = "demo", GAUGES = "gauges", CAR = "car", CAR_SPEC = "car_spec", READY = "ready";
    /** What is connected beside the head unit's own sources: "off", or how. */
    static final String OBD = "obd", OBD_ADDRESS = "obd_address", OBD_NAME = "obd_name", OBD_HOST = "obd_host", OBD_PORT = "obd_port", NET = "net", NET_HOST = "net_host", NET_PORT = "net_port";
    /** Looks: auto (lamps and clock), lamps, clock, system, day or night; from and until which hour it is dark; the colour of what can be done; how large everything is. */
    static final String THEME = "theme", DUSK = "dusk", DAWN = "dawn", ACCENT = "accent", SIZE = "size", ORIENTATION = "orientation", SPLASH = "splash";
    static final String LANGUAGE = "language", SPEED = "unit_speed", HEAT = "unit_heat", PRESSURE = "unit_pressure", VOLUME = "unit_volume", CLOCK = "clock";
    /** How much the graphics chip has to do, see Quality; and each part of it by itself, "auto" as the level says. */
    static final String QUALITY = "quality", Q_SCALE = "q_scale", Q_EDGES = "q_edges", Q_FPS = "q_fps", Q_MIRROR = "q_mirror", Q_HILLS = "q_hills", Q_BESIDE = "q_beside", Q_ROAD = "q_road", Q_GLASS = "q_glass";
    static final String VOICE = "voice", WORSHIP = "worship", BESIDE = "beside", DASHCAM = "dashcam";
    /** Where the driver sits: "auto" by the country, "right" or "left". The whole layout goes by it. */
    static final String DRIVER = "driver";
    /** Whose status bar: "anima" or "android"; whether Android's keys at the foot stay; the launcher's own bar there, what is in it, and the app for the air conditioning. */
    static final String STATUS = "status", KEYS = "keys", DOCK = "dock", DOCK_ITEMS = "dock_items", CLIMATE = "climate", PLAYER = "player", CONTROLS = "controls", BUTTONS = "buttons";
    /** The cards in their order, see Deck; the shortcuts under the search; and what is switched off, see Switch. */
    static final String CARDS = "cards", SHORTCUTS = "shortcuts", OFF = "off";
    /** Gearbox: "auto" as the profile says, "automatic" or "manual"; the number of gears of a manual one. */
    static final String TRANSMISSION = "transmission", GEAR_COUNT = "gear_count";
    /** The country whose signs, roads and side of traffic count: "auto" by the place, or two letters. */
    static final String COUNTRY = "country";
    /** The cameras that come up with the direction indicators: on, which one for each side, from and up to which speed, where, and whether turned over. */
    static final String TURN = "turn", TURN_LEFT = "turn_left", TURN_RIGHT = "turn_right", TURN_FROM = "turn_from", TURN_TO = "turn_to", TURN_MIRROR = "turn_mirror", TURN_SIZE = "turn_size", TURN_WHERE = "turn_where";

    /** The cameras at the car, see Eyes; whose view for parking: "own", "unit" or "off", and which app the unit's is; when it opens by itself; whether it sounds. */
    static final String EYES = "eyes", PARK = "park", PARK_APP = "park_app", PARK_REVERSE = "park_reverse", PARK_NEAR = "park_near", PARK_BEEP = "park_beep", PARK_VIEW = "park_view";
    /** Other apps in the launcher: how many views at most (0: as the screen allows), their dots per inch (0: by themselves), whether they follow day and night, and whether root may be asked for. */
    static final String PANES = "panes", APP_DOTS = "app_dots", APPS_NIGHT = "apps_night", ROOT = "root";

    private Prefs() { }

    /** Read by the dashcam's process too, which starts later than any change. */
    static SharedPreferences of(Context c) { return c.getSharedPreferences("settings", Context.MODE_PRIVATE); }

    /** One that another version has kept in another form must not stop the launcher from opening. */
    static String text(Context c, String key, String other) {
        try {
            return of(c).getString(key, other);
        } catch (ClassCastException e) {
            return other;
        }
    }

    static boolean on(Context c, String key, boolean other) {
        try {
            return of(c).getBoolean(key, other);
        } catch (ClassCastException e) {
            return other;
        }
    }
}
