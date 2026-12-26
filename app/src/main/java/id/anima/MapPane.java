package id.anima;

import android.annotation.SuppressLint;
import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PointF;
import android.graphics.PorterDuff;
import android.graphics.PorterDuffXfermode;
import android.graphics.RadialGradient;
import android.graphics.Shader;
import android.location.Location;
import android.os.Build;
import android.os.SystemClock;
import android.util.Log;
import android.widget.FrameLayout;

import org.maplibre.android.MapLibre;
import org.maplibre.android.camera.CameraPosition;
import org.maplibre.android.camera.CameraUpdateFactory;
import org.maplibre.android.geometry.LatLng;
import org.maplibre.android.maps.MapLibreMap;
import org.maplibre.android.maps.MapLibreMapOptions;
import org.maplibre.android.maps.MapView;
import org.maplibre.android.maps.Style;
import org.maplibre.android.style.sources.GeoJsonSource;
import org.maplibre.android.style.sources.VectorSource;
import org.maplibre.geojson.Feature;
import org.maplibre.geojson.Geometry;
import org.maplibre.geojson.LineString;
import org.maplibre.geojson.MultiLineString;
import org.maplibre.geojson.Point;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * The app's own map. It always has the size of the screen and shows through a window: a corner that melts
 * into the showroom, or all that lies left of the edge to the car. The camera keeps the car at one fixed place
 * of the picture, and the picture as a whole is slid to where the window needs it. The map is drawn a picture
 * or two later than the rest of the screen; this way the arrow and the map still move as one.
 */
@SuppressLint("ViewConstructor")
final class MapPane extends FrameLayout {
    interface Listener {
        /** The buttons on the map look different now. */
        void onMap();
        /** What is seen through the cards has changed. */
        void onGlass();
        /** The user has touched the n-th place of the list. */
        void onPin(int n);
        /** The user has held a finger on the map. */
        void onPoint(double lat, double lon);
    }

    /** After looking around on the map while driving, the view returns to the car. */
    private static final long LOOK_MS = 12_000;
    private static final String CREDIT = "© OpenStreetMap  ·  OpenFreeMap";
    /** The small map in the corner: where the car is in it, and how far it reaches from the corner of the screen. Like all sizes here in the measure of the layout. */
    static final int CORNER_X = Stage.CORNER_X, CORNER_Y = Stage.CORNER_Y, CORNER = Stage.CORNER;
    /** The map's scale in the layout's own measure on the screen for which it was drawn; on others it shows the same piece of the world on more pixels. */
    private static final float FAR = .35f, USUAL = .75f;
    /** What the car leaves free above and below it, as parts of the map's height. */
    private static final float LOW = 448 / 728f, LOW_NORTH = 390 / 728f;

    private final MapView view;
    private final Listener listener;
    private final SharedPreferences saved;
    private float maskOf;
    private final Paint mask = new Paint(), paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path arrow = new Path(), pin = new Path();
    private final Edges edges = new Edges();
    private MapLibreMap map;
    private String styleText;
    private boolean night;
    /** Seen straight from above, and with north on top. Kept between drives. */
    private boolean flat, north;
    /** Stage.split and the pixels it stands for: the edge to the car, where the map ends (before that if other apps stand between them), and how wide it is; resting: nothing of this moves. */
    private float split, wide;
    private int left, end;
    /** Where it ends below: at the end of the screen, or of an upright one above the car. */
    private int foot;
    private boolean resting = true;
    private boolean following = true;
    /** Where the car is, and where it was drawn when that became known: in between it glides. */
    private LatLng here, was, goal;
    private long hereAt;
    private int glide = 1;
    /** From one place to the next, a second later: the arrow glides to where the car will be by then, or it would always be a second behind. */
    private static final int GLIDE_MS = 1100;
    private Route route;
    /** Shows the whole route instead of the car. */
    private boolean whole;
    /** Metres of the route: up to where it is drawn as driven, where its line starts, and the turn ahead. */
    private float done, drawn, toTurn = Float.NaN;
    private long touchedAt;
    private float bearing, drive = -1, shownBearing;
    /** The scale that suits the speed, and what the user has added with the buttons. */
    private double zoom = 16, zoomed;
    private int inset;
    /** The way back to the car, 0 to 1: until the camera has arrived the arrow lies on the map, then it has its fixed place. */
    private float join = 1;
    /** The arrow's direction, and how far the car stands aside for the cards of a route. Both ease. */
    private float heading, aside;
    private boolean byHand, fast, ticking;
    /** Another app lies over all of the map: it rests. started: the activity is seen. */
    private boolean covered, started, running;
    /**
     * The one way in which the camera changes while anything else moves too: it starts from where it is (from, with
     * the car at fromCar) and passes into camera(true), which itself goes on with the edge, the car and the scale.
     * An animation of the map's own would head for a view that is out of date before it arrives, and then jump.
     */
    private CameraPosition from;
    /** Where it goes instead of to the car: the view over the route or the places. */
    private CameraPosition over;
    private LatLng fromCar;
    private long fromAt;
    private int fromMs;
    /** The view the user has left when the edge is pulled over it: it passes into the small map with the edge, and back. */
    private CameraPosition held;
    /** Places are being looked for, which will be shown from above. */
    private boolean above;
    /** zoom and zoomed, eased. */
    private double zoomNow, zoomedNow;
    private long tickedAt;
    private final Runnable tick = this::tick, calm = () -> pace(false);
    private static final int BACK_MS = 850, JOIN_MS = 1050, OVER_MS = 1000, MELTS = 165;
    private final Paint melt = new Paint();
    /** Where the car and the pins are now, and where they were a picture ago: the map is that much behind. */
    private final LatLng[] marks = new LatLng[1 + NavPainter.ROWS];
    private final PointF[] spots = new PointF[marks.length], late = new PointF[marks.length];
    private List<NavState.Place> pins = Collections.emptyList();
    /**
     * The map as the cards of glass need it. Reading a picture back costs the main thread some milliseconds, so it happens
     * only after the map has drawn something, and the slower the head unit is the more seldom.
     */
    final Glass glass = new Glass();
    private static final int SELDOM_MS = 500, SHARE = 12;
    private final java.util.concurrent.ExecutorService frosts = java.util.concurrent.Executors.newSingleThreadExecutor(r -> new Thread(r, "glass"));
    private final Runnable look = this::look;
    private android.view.TextureView texture;
    private Bitmap looked;
    private boolean looking, missed;
    private long lookedAt, lookEvery;

    MapPane(Context c, boolean night, Listener l) {
        super(c);
        setWillNotDraw(false);
        this.night = night;
        listener = l;
        saved = c.getSharedPreferences("map", Context.MODE_PRIVATE);
        mask.setDither(true);
        mask.setXfermode(new PorterDuffXfermode(PorterDuff.Mode.DST_IN));
        melt.setXfermode(new PorterDuffXfermode(PorterDuff.Mode.DST_IN));
        flat = saved.getBoolean("flat", false);
        north = saved.getBoolean("north", false);
        arrow.moveTo(0, -19);
        arrow.lineTo(14, 15);
        arrow.lineTo(0, 7.5f);
        arrow.lineTo(-14, 15);
        arrow.close();
        pin.moveTo(0, 0);
        pin.cubicTo(-5, -10, -20, -17, -20, -30);
        pin.cubicTo(-20, -57, 20, -57, 20, -30);
        pin.cubicTo(20, -17, 5, -10, 0, 0);
        pin.close();
        MapLibre.getInstance(c);
        float lat = saved.getFloat("lat", Float.NaN), lon = saved.getFloat("lon", Float.NaN);
        boolean known = !Float.isNaN(lat) && !Float.isNaN(lon);
        if (known) here = new LatLng(lat, lon);
        view = new MapView(c, MapLibreMapOptions.createFromAttributes(c)
                .textureMode(true).logoEnabled(false).attributionEnabled(false).compassEnabled(false).pixelRatio(1)
                .foregroundLoadColor(night ? 0xff0c0d10 : 0xffe4e6e8)
                // Without any known place, start with the whole country.
                .camera(known ? camera(false) : new CameraPosition.Builder().target(new LatLng(Country.now.lat, Country.now.lon)).zoom(4.2).build()));
        view.setMaximumFps(Quality.now.mapCalm);
        view.onCreate(null);
        addView(view);
        texture = texture(view);
        lens();
        view.addOnDidFinishRenderingFrameListener((boolean fully, double encoding, double rendering) -> look(0));
        try {
            styleText = read("map_style.json");
        } catch (IOException e) {
            Log.e(HomeActivity.TAG, "map style", e);
            return;
        }
        view.addOnDidFailLoadingMapListener(why -> Log.w(HomeActivity.TAG, "map: " + why));
        view.getMapAsync(m -> {
            map = m;
            m.setMaxPitchPreference(60);
            style();
            m.addOnCameraMoveStartedListener(reason -> {
                byHand = reason == MapLibreMap.OnCameraMoveStartedListener.REASON_API_GESTURE;
                if (byHand) {
                    from = over = held = null;
                    touchedAt = SystemClock.elapsedRealtime();
                    setFollowing(false);
                }
            });
            m.addOnCameraMoveListener(() -> {
                if (byHand) pace(true);
                float b = (float) m.getCameraPosition().bearing;
                if (Math.abs(b - shownBearing) > 1.5f) { // the needle on the button
                    shownBearing = b;
                    listener.onMap();
                }
                invalidate();
            });
            m.addOnMapClickListener(p -> {
                PointF at = m.getProjection().toScreenLocation(p);
                for (int i = 0; i < pins.size(); i++) {
                    PointF q = m.getProjection().toScreenLocation(new LatLng(pins.get(i).lat, pins.get(i).lon));
                    if (Math.abs(q.x - at.x) < 40 * Theme.scale && at.y > q.y - 72 * Theme.scale && at.y < q.y + 21 * Theme.scale) {
                        listener.onPin(i);
                        return true;
                    }
                }
                return false;
            });
            m.addOnMapLongClickListener(p -> {
                listener.onPoint(p.getLatitude(), p.getLongitude());
                return true;
            });
            move(0, false);
        });
    }

    private String read(String name) throws IOException {
        try (InputStream in = getContext().getAssets().open(name)) {
            ByteArrayOutputStream all = new ByteArrayOutputStream();
            byte[] b = new byte[8192];
            for (int n; (n = in.read(b)) > 0; ) all.write(b, 0, n);
            return all.toString("UTF-8");
        }
    }

    private static android.view.TextureView texture(android.view.ViewGroup in) {
        for (int i = 0; i < in.getChildCount(); i++) {
            android.view.View v = in.getChildAt(i);
            if (v instanceof android.view.TextureView) return (android.view.TextureView) v;
            android.view.TextureView t = v instanceof android.view.ViewGroup ? texture((android.view.ViewGroup) v) : null;
            if (t != null) return t;
        }
        return null;
    }

    /** The map has drawn itself: the cards need a new picture of it soon. */
    private void look(long ms) {
        if (glass.haze != null) { // it looks at the map itself
            if (split > .5f && !covered) post(listener::onGlass);
            return;
        }
        if (looking || texture == null || !Quality.now.glass) return;
        looking = true;
        postDelayed(look, Math.max(ms, lookedAt + lookEvery - SystemClock.elapsedRealtime()));
    }

    private void look() {
        if (covered || split < .5f || !texture.isAvailable() || getWidth() == 0) {
            looking = false;
            missed = true;
            return;
        }
        lookedAt = SystemClock.elapsedRealtime();
        int w = getWidth() / Glass.LESS, h = getHeight() / Glass.LESS;
        if (looked == null || looked.getWidth() != w || looked.getHeight() != h) looked = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
        texture.getBitmap(looked);
        lookEvery = Math.max(Quality.now.glassMs, Math.min(SELDOM_MS, (SystemClock.elapsedRealtime() - lookedAt) * SHARE));
        boolean of = night;
        frosts.execute(() -> {
            Bitmap b = Glass.frost(looked, of);
            post(() -> {
                looking = false;
                if (of != night) look(0);
                else {
                    glass.show(b);
                    listener.onGlass();
                }
            });
        });
    }

    /** Android 13 and newer can do it better, where the graphics chip has the strength for it. */
    private void lens() {
        if (!Quality.now.glass || !Quality.now.lens || Build.VERSION.SDK_INT < 33 || texture == null) glass.haze = null;
        else if (glass.haze == null) try {
            glass.haze = new Lens(texture);
        } catch (RuntimeException | LinkageError e) { // the maker's own idea of such a program
            Log.w(HomeActivity.TAG, "lens: " + e);
            Quality.now.lens = false;
        }
    }

    /** Another level of quality counts. */
    void tuned() {
        view.setMaximumFps(fast ? Quality.now.mapFast : Quality.now.mapCalm);
        lens();
        if (!Quality.now.glass) glass.show(null);
        else look(0);
        listener.onGlass();
    }

    void setNight(boolean on) {
        if (night == on) return;
        night = on;
        glass.show(null); // of the other colours
        if (map != null) style();
        invalidate(); // the shade behind the status bar
    }

    private void style() {
        map.setStyle(new Style.Builder().fromJson(MapStyle.fill(styleText, night)), s -> line());
    }

    /** What to show: a destination, the way there, and whether to step back and show all of it. */
    void show(NavState.Place to, Route r, boolean whole) {
        goal = to == null ? null : new LatLng(to.lat, to.lon);
        route = r;
        done = drawn = 0;
        toTurn = Float.NaN;
        wake();
        line();
        if (whole) {
            this.whole = true;
            setFollowing(false);
            overview();
        } else if (this.whole || r == null) {
            this.whole = false;
            follow();
        }
        invalidate();
    }

    /** Hands the route to the map. Every kilometre or so its driven part is cut off; until then it is greyed. */
    private void line() {
        if (map == null || map.getStyle() == null) return;
        GeoJsonSource ahead = map.getStyle().getSourceAs("route"), behind = map.getStyle().getSourceAs("behind");
        if (ahead == null || behind == null) return;
        drawn = done;
        ahead.setGeoJson(part(drawn, Float.MAX_VALUE));
        behind.setGeoJson(part(0, 0));
    }

    private LineString part(float from, float to) {
        List<Point> points = new ArrayList<>();
        if (route != null && to > from) {
            points.add(point(from));
            for (int i = route.before(from) + 1; i < route.size() && route.at[i] < to; i++) points.add(Point.fromLngLat(route.lon[i], route.lat[i]));
            if (to < route.length()) points.add(point(to));
        }
        return LineString.fromLngLats(points);
    }

    private Point point(float metres) {
        int i = Math.min(route.before(metres), route.size() - 2);
        float length = route.at[i + 1] - route.at[i], k = length <= 0 ? 0 : (metres - route.at[i]) / length;
        return Point.fromLngLat(route.lon[i] + (route.lon[i + 1] - route.lon[i]) * k, route.lat[i] + (route.lat[i + 1] - route.lat[i]) * k);
    }

    /** The places of a list, numbered; all of them come into view. */
    void pins(List<NavState.Place> all) {
        List<NavState.Place> some = new ArrayList<>(all.subList(0, Math.min(NavPainter.ROWS, all.size())));
        if (some.equals(pins)) return;
        boolean had = !pins.isEmpty();
        pins = some;
        if (!some.isEmpty()) {
            whole = true;
            setFollowing(false);
            overview();
        } else if (had && goal == null) follow();
        invalidate();
    }

    /** All of the route for a look; the map returns to the car by itself while driving. */
    void showRoute() {
        if (goal == null) return;
        touchedAt = SystemClock.elapsedRealtime();
        setFollowing(false);
        overview();
    }

    /** From above, with the car and all of the route or places beside the card. */
    private void overview() {
        if (map == null || goal == null && pins.isEmpty()) return;
        double[] box = {180, 180, -180, -180}; // on the flat map: left, top, right, bottom, in degrees of longitude
        if (goal != null) stretch(box, goal.getLatitude(), goal.getLongitude());
        if (here != null) stretch(box, here.getLatitude(), here.getLongitude());
        if (goal == null) for (NavState.Place p : pins) stretch(box, p.lat, p.lon);
        if (route != null) for (int i = 0; i < route.size(); i++) stretch(box, route.lat[i], route.lon[i]);
        // As if the edge were already where it is going to rest: at least beside the car's panel.
        boolean slim = slim() == 0;
        float slid = middle(split > 1.5f ? 2 : 1, route != null ? 1 : 0) - getWidth() / 2f;
        // The offered route lies above its card, all other things beside the cards at the left.
        boolean offered = goal != null && whole;
        int left = Math.round((slim ? 40 : offered ? 70 : 510) * Theme.scale - slid), top = inset + Math.round((slim && !offered ? 260 : 80) * Theme.scale), right = Math.round(getWidth() - wide + (slim ? 40 : 120) * Theme.scale + slid),
                bottom = getHeight() - foot() + Math.round((offered || slim ? (slim ? 270 : 330) : 70) * Theme.scale);
        pace(true);
        if (split >= 1) {
            left += begin;
            right -= begin;
        }
        if (flip) {
            int x = left;
            left = right;
            right = x;
        }
        double perDegree = Math.min((getWidth() - left - right) / Math.max(1e-6, box[2] - box[0]), (getHeight() - top - bottom) / Math.max(1e-6, box[3] - box[1]));
        double z = Math.min(16, Math.log(perDegree * 360 / 512) / Math.log(2));
        double lat = Math.toDegrees(2 * Math.atan(Math.exp(Math.toRadians(-(box[1] + box[3]) / 2))) - Math.PI / 2);
        from = map.getCameraPosition();
        over = new CameraPosition.Builder().target(new LatLng(lat, (box[0] + box[2]) / 2)).zoom(Math.max(3, z)).bearing(0).tilt(0).padding(left, top, right, bottom).build();
        fromCar = over.target;
        fromAt = SystemClock.elapsedRealtime();
        fromMs = OVER_MS;
        held = null;
        wake();
    }

    private static void stretch(double[] box, double lat, double lon) {
        double y = -Math.toDegrees(Math.log(Math.tan(Math.PI / 4 + Math.toRadians(lat) / 2)));
        box[0] = Math.min(box[0], lon);
        box[1] = Math.min(box[1], y);
        box[2] = Math.max(box[2], lon);
        box[3] = Math.max(box[3], y);
    }

    /** Name of the road that runs through a place, as far as the map around it is loaded. */
    String road(double lat, double lon) {
        VectorSource s = map == null || map.getStyle() == null ? null : map.getStyle().getSourceAs("osm");
        if (s == null) return null;
        String name = null;
        double near = 14;
        for (Feature f : s.querySourceFeatures(new String[]{"transportation_name"}, null)) {
            if (!f.hasNonNullValueForProperty("name")) continue;
            Geometry g = f.geometry();
            List<List<Point>> lines = g instanceof LineString ? Collections.singletonList(((LineString) g).coordinates())
                    : g instanceof MultiLineString ? ((MultiLineString) g).coordinates() : Collections.emptyList();
            for (List<Point> l : lines) for (int i = 1; i < l.size(); i++) {
                double d = Route.aside(lat, lon, l.get(i - 1).latitude(), l.get(i - 1).longitude(), l.get(i).latitude(), l.get(i).longitude());
                if (d < near) {
                    near = d;
                    name = f.getStringProperty("name");
                }
            }
        }
        return name;
    }

    /** Height of the car's top bar, behind which the map continues. */
    /** So many pixels at the foot lie behind the bar there: the map goes on below it, but nothing is laid out there. */
    private int below;

    void setBelow(int px) {
        if (below == px) return;
        below = px;
        place();
        if (following) move(0, false);
        invalidate();
    }

    /** Which part of the width shows the map at the foot, in pixels; false if none does. */
    boolean atFoot(float[] out) {
        if (covered || split < .02f || foot() < getHeight() - below) return false;
        float l = split < 1 ? 0 : begin;
        out[0] = flip ? getWidth() - end : l;
        out[1] = flip ? getWidth() - l : end;
        return out[1] > out[0];
    }

    void setInset(int px) {
        if (inset == px) return;
        inset = px;
        place();
        if (following) move(0, false);
    }

    boolean following() { return following; }

    void follow() {
        whole = false;
        zoomed = 0;
        setFollowing(true);
        blend(BACK_MS);
    }

    boolean flat() { return flat; }
    boolean north() { return north; }
    /** Degrees by which the map is turned. */
    float turned() { return shownBearing; }

    void toggleNorth() {
        if (!following && Math.abs(shownBearing) > 1.5f) { // first straighten what the user has turned
            from = over = null;
            map.easeCamera(CameraUpdateFactory.bearingTo(0), 400);
            return;
        }
        north = !north;
        saved.edit().putBoolean("north", north).apply();
        listener.onMap();
        if (!following) return;
        join = 0; // the car's place in the window changes, too
        blend(600);
    }

    /** Nearby places are being looked for: look down at once, not only when they are found. */
    void above(boolean on) {
        if (above == on) return;
        above = on;
        if (following) blend(BACK_MS);
    }

    void toggleFlat() {
        flat = !flat;
        saved.edit().putBoolean("flat", flat).apply();
        listener.onMap();
        pace(true);
        if (following) blend(600);
        else if (map != null) {
            from = over = null;
            map.easeCamera(CameraUpdateFactory.tiltTo(flat ? 0 : 52), 600);
        }
    }

    /** One step closer or away. The map stays with the car if it was. */
    void zoom(int steps) {
        if (map == null) return;
        touchedAt = SystemClock.elapsedRealtime();
        pace(true);
        if (following) {
            zoomed = Mat.clamp((float) zoomed + steps, -8, 3);
            if (steered()) wake();
            else move(320, false);
        } else {
            from = over = null;
            map.easeCamera(CameraUpdateFactory.zoomBy(steps), 320);
        }
    }

    private void setFollowing(boolean on) {
        if (following == on) return;
        following = on;
        from = over = held = null;
        join = 0;
        wake();
        listener.onMap();
    }

    private void pace(boolean quick) {
        removeCallbacks(calm);
        if (quick) postDelayed(calm, 1500);
        if (fast == quick) return;
        fast = quick;
        view.setMaximumFps(quick ? Quality.now.mapFast : Quality.now.mapCalm);
    }

    private void wake() {
        if (ticking) return;
        ticking = true;
        tickedAt = SystemClock.elapsedRealtime();
        postOnAnimation(tick);
    }

    /** One step of what eases here by itself. */
    private void tick() {
        long now = SystemClock.elapsedRealtime();
        float dt = Math.min(now - tickedAt, 50) / 1000f, to = route != null ? 1 : 0, k = 1 - (float) Math.exp(-dt * 6);
        tickedAt = now;
        if (following) join = Math.min(1, join + dt * 1000 / JOIN_MS);
        aside = Math.abs(to - aside) < .002f ? to : aside + (to - aside) * k;
        float turn = turn(heading, bearing);
        heading = Math.abs(turn) < .2f ? bearing : heading + turn * k;
        zoomNow += (zoom - zoomNow) * k;
        zoomedNow += (zoomed - zoomedNow) * k;
        place();
        if (following ? steered() : over != null) steer();
        invalidate();
        ticking = following && (join < 1 || steered()) || over != null || aside != to || heading != bearing || !following && now - hereAt < glide;
        if (covered) ticking = false;
        if (ticking) postOnAnimation(tick);
    }

    /** The camera is moved from here, picture by picture, instead of by the map. */
    private boolean steered() { return from != null || !resting; }

    /** Passes softly from the view as it is into the one that belongs to the car. */
    private void blend(int ms) {
        if (map == null || here == null) return;
        over = null;
        from = map.getCameraPosition();
        fromCar = shown();
        fromAt = SystemClock.elapsedRealtime();
        fromMs = ms;
        zoomNow = zoom;
        zoomedNow = zoomed;
        pace(true);
        wake();
    }

    private void steer() {
        if (map == null || over == null && here == null) return;
        CameraPosition to = over != null ? over : camera(true);
        long now = SystemClock.elapsedRealtime();
        float k = from == null ? 1 : Mat.clamp((now - fromAt) / (float) fromMs, 0, 1);
        map.moveCamera(CameraUpdateFactory.newCameraPosition(k < 1 ? mix(from, fromCar, to, Edges.ease(k)) : to));
        if (k < 1) return;
        boolean there = over != null;
        from = over = null;
        if (!there && resting && hereAt + glide - now > 50) move((int) (hereAt + glide - now), true);
    }

    /** Between two views; base: the place that lay in the first where the second has its target. What lies between them closes evenly on the screen, at any scale. */
    private static CameraPosition mix(CameraPosition a, LatLng base, CameraPosition b, float k) {
        double z = a.zoom + (b.zoom - a.zoom) * k, off = (1 - k) * Math.pow(2, a.zoom - z);
        double[] p = new double[4];
        for (int i = 0; i < 4; i++) p[i] = Mat.lerp(a.padding == null ? 0 : (float) a.padding[i], (float) b.padding[i], k);
        return new CameraPosition.Builder().zoom(z).tilt(a.tilt + (b.tilt - a.tilt) * k).bearing(a.bearing + turn(a.bearing, b.bearing) * k)
                .target(new LatLng(b.target.getLatitude() + (a.target.getLatitude() - base.getLatitude()) * off, b.target.getLongitude() + (a.target.getLongitude() - base.getLongitude()) * off))
                .padding(p[0], p[1], p[2], p[3]).build();
    }

    /** Degrees from one direction to another, the short way round. */
    private static float turn(double from, double to) { return (float) (((to - from) % 360 + 540) % 360 - 180); }

    /** Where the car is drawn at this moment. */
    private LatLng shown() {
        float k = Mat.clamp((SystemClock.elapsedRealtime() - hereAt) / (float) glide, 0, 1);
        if (was == null || k >= 1) return here;
        return new LatLng(was.getLatitude() + (here.getLatitude() - was.getLatitude()) * k, was.getLongitude() + (here.getLongitude() - was.getLongitude()) * k);
    }

    private void here(LatLng to, boolean rolling) {
        was = here == null ? null : shown();
        here = to;
        hereAt = SystemClock.elapsedRealtime();
        glide = rolling ? GLIDE_MS : 600;
        wake();
    }

    /** Pixels from the left at which the car stands in the window. On a route the cards cover the left side: a little to the right, then. */
    private float middle(float split, float aside) {
        return Mat.lerp(CORNER_X * Theme.scale, wide / 2, Math.min(split, 1)) + 205 * Theme.scale * aside * slim() * Mat.clamp(1 - Math.abs(split - 1), 0, 1);
    }

    /** 0: the map is so narrow that the cards take all of its width, 1: there is room beside them. */
    private float slim() { return Mat.clamp((wide / Theme.scale - 640) / 250, 0, 1); }

    /** The car's height in the picture, below the top bar: low, so that more road ahead is visible. */
    private int low() { return Math.round((north ? LOW_NORTH : LOW) * (foot() - inset)); }

    /** Where the map ends below. */
    private int foot() { return foot > inset ? foot : getHeight() - below; }
    /** And where it ends to be seen. */
    private int end() { return foot() >= getHeight() - below ? getHeight() : foot(); }

    /** Slides the picture so that the car stands where the window wants it. */
    private void place() {
        if (getWidth() == 0) return;
        float up = 1 - Mat.clamp(split, 0, 1);
        view.setTranslationX((middle(split, aside) - getWidth() / 2f + (split < 1 ? Math.max(0, begin) * Math.max(0, split) : begin + slid)) * (flip ? -1 : 1));
        view.setTranslationY((CORNER_Y * Theme.scale - low()) * up * up);
        glass.place(view.getTranslationX() / Theme.scale, (view.getTranslationY() - inset) / Theme.scale, getWidth() / Theme.scale, getHeight() / Theme.scale);
        if (missed && !covered && split >= .5f) {
            missed = false;
            look(0);
        }
        glass.there = covered ? 0 : Mat.clamp((split - .6f) / .4f, 0, 1);
    }

    @Override protected void onSizeChanged(int w, int h, int oldW, int oldH) {
        super.onSizeChanged(w, h, oldW, oldH);
        place();
        if (following) move(0, false);
    }

    /** All lies the other way round, see Flip. */
    boolean flip;

    void setFlip(boolean on) {
        if (flip == on) return;
        flip = on;
        place();
        if (map != null && following) move(0, false);
        look(0);
        invalidate();
    }
    /** Where the map begins, and how far it has slid out there. */
    private int begin;
    private float slid;

    /** The edge to the car is at s, x pixels from the left; the map lies between begin and end and is wide pixels wide, more than is seen while it slides out. While this changes, the car stays in the middle of the window. */
    void layout(float s, int x, int begin, int end, float slid, int foot, float wide, boolean rests, float k) {
        if (drive != k) {
            drive = k;
            invalidate();
        }
        if (split == s && left == x && this.end == end && this.begin == begin && this.slid == slid && this.foot == foot && this.wide == wide && resting == rests) return;
        boolean stops = rests && !resting, starts = !rests && resting, home = s == 0 && split != 0;
        if (!following && map != null && here != null && held == null && split >= 1 && s < 1) {
            map.cancelTransitions();
            held = map.getCameraPosition();
            from = over = null;
        }
        split = s;
        left = x;
        this.end = Math.min(end, x);
        this.begin = Math.min(begin, this.end);
        this.slid = slid;
        this.foot = foot;
        this.wide = wide;
        resting = rests;
        place();
        if (!rests || stops) pace(true);
        if (held != null) {
            zoomNow = zoom;
            CameraPosition to = camera(true);
            map.moveCamera(CameraUpdateFactory.newCameraPosition(s >= 1 ? held : mix(held, to.target, to, Edges.ease(1 - s))));
            if (s >= 1) held = null;
        }
        if (home && !following) {
            if (held == null) follow();
            else { // it has already arrived there
                whole = false;
                zoomed = zoomedNow = 0;
                setFollowing(true);
            }
        } else if (following && map != null && here != null) {
            long still = hereAt + glide - SystemClock.elapsedRealtime();
            if (starts && from == null) blend(400); // what still differs, such as the direction, comes in softly
            if (steered()) {
                steer();
                wake();
            } else if (stops) move((int) Math.max(450, still), still > 450);
        }
        invalidate();
    }

    void locate(Location l) {
        boolean rolling = l.hasSpeed() && l.getSpeed() > 1.5f;
        double ahead = rolling && l.hasBearing() ? l.getSpeed() * GLIDE_MS / 1000. / 111_195 : 0, way = Math.toRadians(l.getBearing());
        LatLng to = new LatLng(l.getLatitude() + ahead * Math.cos(way), l.getLongitude() + ahead * Math.sin(way) / Math.cos(Math.toRadians(l.getLatitude())));
        // Parked, GPS wanders a little: do not let the map drift with it.
        if (here != null && !rolling && here.distanceTo(to) < 8) return;
        here(to, rolling);
        if (rolling && l.hasBearing()) bearing = l.getBearing();
        toTurn = Float.NaN;
        moved(l.getSpeed() * 3.6f, rolling);
    }

    /** The car is on the route, at the place where the navigation has put it. */
    void locate(Navigator nav, float kmh) {
        float ahead = kmh / 3.6f * GLIDE_MS / 1000;
        double[] to = nav.ahead(ahead);
        here(new LatLng(to[0], to[1]), true);
        bearing = nav.bearing();
        toTurn = nav.state.toTurn;
        // The arrow glides to its new place within the next second, so grey only up to the last one.
        GeoJsonSource behind = map == null || map.getStyle() == null ? null : map.getStyle().getSourceAs("behind");
        if (done - drawn > 1500) line();
        else if (behind != null && done > drawn) behind.setGeoJson(part(drawn, done));
        done = nav.done() + ahead;
        moved(kmh, true);
    }

    private void moved(float kmh, boolean rolling) {
        double want = kmh < 25 ? 17 : kmh < 55 ? 16.5 : kmh < 85 ? 15.8 : 15;
        if (toTurn < 60 + kmh * 4) want = Math.max(want, 17.2);
        zoom += (want - zoom) * (route == null ? .15 : .3); // changes scale slowly, not at every traffic light
        if (route != null && !whole && !following && kmh > 8 && SystemClock.elapsedRealtime() - touchedAt > LOOK_MS) follow();
        else if (!following) invalidate();
        else if (steered()) wake();
        else move(rolling ? GLIDE_MS : 600, rolling);
    }

    void save() {
        if (here != null) saved.edit().putFloat("lat", (float) here.getLatitude()).putFloat("lon", (float) here.getLongitude()).apply();
    }

    /** Puts the car where it belongs in the picture; place() does the rest. now: as it is at this moment, otherwise as it will be. */
    private CameraPosition camera(boolean now) {
        int h = Math.max(getHeight(), 1), y = inset + low();
        float big = Mat.smooth(Mat.clamp(split, 0, 1)); // sets off and arrives gently
        return new CameraPosition.Builder().target(now ? shown() : here).bearing(north ? 0 : now ? heading : bearing).tilt(flat || above ? 0 : Mat.lerp(30, 52, big))
                .zoom((now ? zoomNow : zoom) - FAR + Math.log(Theme.scale / USUAL) / Math.log(2) - (1 - big) + (now ? zoomedNow : zoomed) * big)
                .padding(0, Math.max(0, 2 * y - h), 0, Math.max(0, h - 2 * y)).build();
    }

    private void move(int ms, boolean steady) {
        if (map == null || here == null) return;
        from = null;
        if (ms == 0) map.moveCamera(CameraUpdateFactory.newCameraPosition(camera(false)));
        else map.easeCamera(CameraUpdateFactory.newCameraPosition(camera(false)), ms, !steady);
    }

    /** Asks the map where everything lies, once for each picture. */
    private void spots() {
        for (int i = 0; i < marks.length; i++) {
            LatLng at = i == 0 ? join < 1 ? shown() : null : goal != null ? i == 1 ? goal : null
                    : i <= pins.size() ? new LatLng(pins.get(i - 1).lat, pins.get(i - 1).lon) : null;
            boolean same = at != null && marks[i] != null && (i == 0 || marks[i].equals(at));
            marks[i] = at;
            if (at == null) continue;
            PointF p = map.getProjection().toScreenLocation(at);
            late[i] = same ? spots[i] : p;
            spots[i] = p;
            if (Math.abs(p.x - late[i].x) + Math.abs(p.y - late[i].y) > .3f) postInvalidateOnAnimation();
        }
    }

    @Override protected void dispatchDraw(Canvas c) {
        int h = getHeight();
        if (map != null && !covered) spots();
        float corner = 1 - Mat.clamp(split * 7, 0, 1);
        if (corner > 0) {
            float r = (float) Math.ceil(CORNER * Theme.scale), b = r; // whole pixels, or a faint line would stay at the end
            float at = flip ? getWidth() - r : 0;
            int layer = c.saveLayerAlpha(at, 0, at + r, b, Math.round(corner * 255));
            picture(c, r, b, h);
            if (flip) {
                c.translate(getWidth(), 0);
                c.scale(-1, 1);
            }
            if (mask.getShader() == null || maskOf != r) {
                maskOf = r;
                mask.setShader(new RadialGradient(0, 0, CORNER * Theme.scale, new int[]{0xff000000, 0xff000000, 0x80000000, 0},
                        new float[]{0, .85f, .925f, 1}, Shader.TileMode.CLAMP));
            }
            c.drawRect(0, 0, r, b, mask);
            c.restoreToCount(layer);
        }
        if (left > 0) sheet(c, h);
        if (covered) return;
        paint.setTypeface(Theme.regular);
        paint.setTextSize(Math.max(9, 14.5f * Theme.scale));
        paint.setColor(night ? 0x999399a4 : 0x995c6065);
        float foot = (split < .5f ? h - below : foot()) - 7 - (below > 0 && end() == h ? Foot.RISE * Theme.scale * Mat.clamp(split, 0, 1) : 0), x = (split < 1 ? 0 : begin) + 18;
        if (flip && split >= 1 && end - begin > 0) x = getWidth() - end + 18;
        else if (flip) x = getWidth() - 18 - paint.measureText(CREDIT);
        if (!(split >= 1 && end - begin < 200) && (end > 0 || left <= 0)) c.drawText(CREDIT, x, foot, paint);
    }

    /** All of the map left of the edge to the car. */
    private void sheet(Canvas c, int h) {
        // On its way out the sheet dissolves into the corner instead of ending as a dark strip at the border.
        float sheet = Mat.smooth(Mat.clamp(split / .3f, 0, 1));
        float up = view.getTranslationY();
        float l = flip ? getWidth() - left : 0;
        int s = sheet < 1 || up < 0 ? c.saveLayerAlpha(l, 0, l + left, h, Math.round(sheet * 255)) : c.save();
        c.save();
        if (flip) c.clipRect(getWidth() - end, 0, getWidth() - (split < 1 ? 0 : begin), end());
        else c.clipRect(split < 1 ? 0 : begin, 0, end, end());
        if (!covered && end > 0) picture(c, end, h, h);
        c.restore();
        if (up < 0 && end() == h) { // the picture is slid up: it ends softly at the bottom, over more the further it is, so that nothing jumps when it arrives
            if (melt.getShader() == null) {
                int[] colors = new int[13];
                for (int i = 0; i < colors.length; i++) colors[i] = Math.round(255 * (1 - Edges.ease(i / 12f))) << 24;
                melt.setShader(new LinearGradient(0, 0, 0, 1, colors, null, Shader.TileMode.CLAMP));
            }
            float soft = Math.min(MELTS, -up * 1.6f);
            c.translate(0, h + up - soft);
            c.scale(1, soft);
            c.drawRect(l, 0, l + left, (soft - up) / soft, melt);
        }
        c.restoreToCount(s);
    }

    private void picture(Canvas c, float right, float bottom, int h) {
        super.dispatchDraw(c);
        c.save();
        if (flip) c.translate(getWidth() - right, 0);
        c.scale(Theme.scale, Theme.scale);
        edges.draw(c, right / Theme.scale, drive, night);
        c.restore();
        if (map == null) return;
        if (goal != null) flag(c, 1, null);
        else for (int i = pins.size(); i > 0; i--) flag(c, i, String.valueOf(i));
        if (here != null) puck(c);
    }

    /** The destination, or a place of the list with its number: a pin that always stands upright. */
    private void flag(Canvas c, int i, String number) {
        float x = late[i].x + view.getTranslationX(), y = late[i].y + view.getTranslationY();
        if (x < -40 || y < -10 || x > getWidth() + 40 || y > getHeight() + 60) return;
        float seen = Mat.clamp((y - inset - 24) / 18, 0, 1); // not over the clock and icons at the top
        if (seen == 0) return;
        float reach = Theme.scale / USUAL;
        if (seen < 1) c.saveLayerAlpha(x - 24 * reach, y - 50 * reach, x + 24 * reach, y + 8 * reach, Math.round(255 * seen));
        else c.save();
        c.translate(x, y);
        c.scale(.85f * Theme.scale / USUAL, .85f * Theme.scale / USUAL);
        paint.setColor(0x33000000);
        c.drawOval(-9, -4, 9, 4, paint);
        paint.setColor(0xffffffff);
        c.drawPath(pin, paint);
        c.save();
        c.scale(.86f, .86f, 0, -26);
        paint.setColor(number != null ? night ? 0xff4c7dff : 0xff3e6ae1 : 0xffe5392c);
        c.drawPath(pin, paint);
        c.restore();
        paint.setColor(0xffffffff);
        if (number == null) c.drawCircle(0, -30, 7, paint);
        else {
            paint.setTypeface(Theme.medium);
            paint.setTextSize(20);
            paint.setTextAlign(Paint.Align.CENTER);
            c.drawText(number, 0, -23, paint);
            paint.setTextAlign(Paint.Align.LEFT);
        }
        c.restore();
    }

    private void puck(Canvas c) {
        CameraPosition cam = map.getCameraPosition();
        // Following, the car has a fixed place in the picture, and up is where it goes. That needs no question to the map.
        float k = Mat.smooth(Mat.clamp((join * JOIN_MS - BACK_MS) / (JOIN_MS - BACK_MS), 0, 1)), x = getWidth() / 2f, y = inset + low();
        if (k < 1 && marks[0] != null) {
            x = Mat.lerp(late[0].x, x, k);
            y = Mat.lerp(late[0].y, y, k);
        }
        x += view.getTranslationX();
        y += view.getTranslationY();
        c.save();
        c.translate(x, y);
        c.scale(1.05f * Theme.scale / USUAL, 1.05f * Theme.scale / USUAL * (float) Math.cos(Math.toRadians(cam.tilt)));
        c.rotate(turn(cam.bearing, heading) * (north ? 1 : 1 - k));
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(0xffe5392c); // not the blue of the route it stands on
        c.drawPath(arrow, paint);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(3);
        paint.setStrokeJoin(Paint.Join.ROUND);
        paint.setColor(0xffffffff);
        c.drawPath(arrow, paint);
        paint.setStyle(Paint.Style.FILL);
        c.restore();
    }

    /** For Storm: what keeps the map from being seen though it is wanted, or the other way round; null if all is well. */
    String wrong(boolean wanted) {
        if (covered == wanted) return wanted ? "the map is covered" : "the map is not covered";
        if (!wanted) return null;
        if (view.getVisibility() != VISIBLE || getAlpha() != 1 || getVisibility() != VISIBLE) return "the map is hidden";
        if (started && !running) return "the map stands still";
        if (split >= 1 && end - begin < 200) return "the map is " + (end - begin) + " wide";
        if (texture == null || !texture.isAvailable()) return "the map has no picture";
        android.graphics.Bitmap b = texture.getBitmap(48, 27);
        int first = b.getPixel(24, 13), others = 0;
        for (int i = 0; i < 48 * 27; i++) if (b.getPixel(i % 48, i / 48) != first) others++;
        b.recycle();
        return others < 40 ? "the map's picture is empty" : null;
    }

    void onStart() {
        started = true;
        run(!covered);
    }

    void onStop() {
        save();
        started = false;
        run(false);
    }

    void cover(boolean on) {
        if (covered == on) return;
        covered = on;
        run(started && !on);
        view.setVisibility(on ? INVISIBLE : VISIBLE);
        place();
        look(0);
        if (!on) wake();
        invalidate();
    }

    private void run(boolean on) {
        if (running == on) return;
        running = on;
        if (on) {
            view.onStart();
            view.onResume();
        } else {
            view.onPause();
            view.onStop();
        }
    }

    void onDestroy() {
        texture = null;
        removeCallbacks(look);
        frosts.shutdown();
        view.onDestroy();
    }
}
