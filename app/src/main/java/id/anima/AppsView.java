package id.anima;

import android.annotation.SuppressLint;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.drawable.AdaptiveIconDrawable;
import android.graphics.drawable.Drawable;
import android.net.Uri;
import android.os.Build;
import android.provider.Settings;

import java.text.Collator;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * All apps, in a panel beside the car. A touch opens one there; one that is held can be laid at any side of what is seen, or its menu says
 * what else can be done with it.
 */
@SuppressLint("ViewConstructor")
final class AppsView extends SidePanel {
    interface Host {
        /** whole: over the whole screen, without the car. */
        void open(Intent i, GuestView.Put put, boolean whole);
        void map(GuestView.Put put, boolean whole);
        void settings(String page);
        Panes panes();
        CarScene.Frame frame();
        /** How wide the views beside the car are together when all has come to rest. */
        float room();
        /** The list has been read. */
        void loaded();
        /** The panel goes: whether something was opened. */
        void loadedCards();
        /** One of them is in the hand and the list makes way, or it is back in its place. */
        void lifted(boolean on);
    }

    static final class App {
        final String name, packageName, activity;
        final Bitmap icon;
        final boolean system;
        final int kind;
        /** How often it was opened from here. */
        int opened;

        App(String name, String packageName, String activity, Bitmap icon, boolean system, int kind) {
            this.name = name;
            this.packageName = packageName;
            this.activity = activity;
            this.icon = icon;
            this.system = system;
            this.kind = kind;
        }

        String key() { return packageName + "/" + activity; }
        /** The launcher's own views are no apps that Android knows. */
        boolean own() { return activity.isEmpty(); }
    }

    /** A place where an app that is held can be let go. */
    private static final class Zone {
        final RectF at = new RectF(), touch = new RectF();
        String name;
        GuestView.Put put;
        boolean whole;
    }

    static final String MAP = "map";
    private static final String MARKED = "marked", HIDDEN = "hidden";
    private static final int ALL = 0, FAVOURITES = 1, ROADS = 2, MEDIA = 3, TALK = 4, OTHER = 5;
    private static final String[] KIND = {"Semua", "Favorit", "Navigasi", "Media", "Komunikasi", "Lainnya"};
    private static final int[] SIGN = {Icons.APPS, Icons.STAR, Icons.MAPS, Icons.NOTE, Icons.TALK, Icons.UNIT};
    /** A cell of the grid: its height, the least it is wide, and how far down the middle of the sign lies; the sign; the field for searching. */
    private static final float CELL = 140, EACH = 138, SIGN_AT = 46, SHOW_W = 96, SHOW_H = 64, FIELD = 58;

    private final Host host;
    private final SharedPreferences prefs;
    private final Paint image = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
    private final RectF r = new RectF();
    private final Rect src = new Rect();
    private List<App> all = new ArrayList<>(), often = new ArrayList<>();
    private Set<String> marked, hidden;
    private int kind = ALL;
    private String wanted = "";
    /** beside: what is chosen comes beside what is seen. */
    private boolean loading, beside, chosen, withHidden;
    /** The one whose menu is open, and where its sign lies; the one in the hand, and whether it has left its place. */
    private App menu, held;
    private float menuX, menuY, handX, handY, fromX, fromY;
    private boolean lifted;
    private final List<Zone> zones = new ArrayList<>();
    private Zone over;

    AppsView(Context c, Theme theme, Host host, Frame frame) {
        super(c, theme, frame);
        this.host = host;
        prefs = c.getSharedPreferences("apps", Context.MODE_PRIVATE);
        marked = new HashSet<>(prefs.getStringSet(MARKED, Collections.emptySet()));
        hidden = new HashSet<>(prefs.getStringSet(HIDDEN, Collections.emptySet()));
        setWillNotDraw(false);
    }

    /** Open to choose what comes beside the rest. */
    boolean beside() { return open() && beside; }

    void toggle(boolean beside) {
        if (open() && this.beside == beside) {
            close();
            return;
        }
        this.beside = beside;
        chosen = false;
        menu = held = null;
        withHidden = false;
        kind = ALL;
        field.setText("");
        field.setHint(Lang.t(beside ? "Pilih yang ditampilkan di samping" : "Cari aplikasi"));
        load();
        show();
        body.invalidate();
    }

    /** Whether it goes because something has been chosen in it. */
    boolean chosen() { return chosen; }

    @Override boolean back() {
        if (menu == null) return false;
        menu = null;
        body.invalidate();
        return true;
    }

    // ---- the list

    private static int kind(ApplicationInfo i, String p) {
        if (p.matches(".*(maps|waze|navi|gps|osmand|sygic|yandex|petal|here\\.app|tomtom).*")) return ROADS;
        if (p.matches(".*(music|spotify|radio|audio|video|youtube|tube|netflix|player|podcast|joox|resso|vlc|kodi|tv|bilibili|deezer|tidal|soundcloud|disney|viu|vidio).*")) return MEDIA;
        if (p.matches(".*(whatsapp|telegram|messag|dialer|phone|contacts|mail|\\.gm$|line\\.android|discord|zoom|teams|bluetooth|wechat|tencent\\.mm|signal).*")) return TALK;
        int c = Build.VERSION.SDK_INT >= 26 ? i.category : -1;
        return c == 6 ? ROADS : c == 1 || c == 2 ? MEDIA : c == 4 ? TALK : OTHER;
    }

    /** Reads the list anew each time; until then the last one is shown. */
    void load() {
        if (loading) return;
        loading = true;
        Context c = getContext();
        new Thread(() -> {
            PackageManager pm = c.getPackageManager();
            List<App> all = new ArrayList<>(), often = new ArrayList<>();
            for (ResolveInfo i : pm.queryIntentActivities(new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), 0)) {
                String p = i.activityInfo.packageName;
                if (p.equals(c.getPackageName()) || p.equals(Dashcam.THEIRS)) continue;
                all.add(new App(i.loadLabel(pm).toString().trim(), p, i.activityInfo.name, icon(i.loadIcon(pm)), (i.activityInfo.applicationInfo.flags & ApplicationInfo.FLAG_SYSTEM) != 0, kind(i.activityInfo.applicationInfo, p)));
            }
            all.add(new App(Lang.t("Peta"), MAP, "", AppIcon.map(), true, ROADS)); // the launcher's own views, see GuestView
            for (String id : Rooms.ID) all.add(new App(Rooms.name(id), id, "", Rooms.sign(id), true, id.equals(Rooms.MUSIC) ? MEDIA : OTHER));
            if (!Prefs.text(c, Prefs.DASHCAM, "own").equals("off")) all.add(new App("Dashcam", Dashcam.APP, "", GuestView.camera(), true, OTHER));
            for (App a : all) {
                a.opened = prefs.getInt(a.key(), 0);
                if (a.opened > 0) often.add(a);
            }
            Collator order = Collator.getInstance(Lang.locale());
            Collections.sort(all, (a, b) -> order.compare(a.name, b.name));
            Collections.sort(often, (a, b) -> a.opened != b.opened ? Integer.compare(b.opened, a.opened) : order.compare(a.name, b.name));
            post(() -> {
                loading = false;
                this.all = all;
                this.often = often;
                host.loaded();
                body.invalidate();
            });
        }, "apps").start();
    }

    /** The apps that the user has marked, for a card of theirs; before any is marked those opened most. */
    static List<App> favourites(List<App> all, Set<String> marked) {
        List<App> some = new ArrayList<>();
        for (App a : all) if (marked.contains(a.key())) some.add(a);
        return some;
    }

    List<App> all() { return all; }

    /** As a touch on it in the list. */
    void start(App a) {
        beside = false;
        open(a, GuestView.Put.THERE, false);
    }

    List<App> favourites() {
        List<App> some = favourites(all, marked);
        return some.isEmpty() ? often : some;
    }

    /** An app's sign in the shape that all have here. */
    static Bitmap icon(Drawable d) {
        Bitmap b;
        if (Build.VERSION.SDK_INT >= 26 && d instanceof AdaptiveIconDrawable && ((AdaptiveIconDrawable) d).getBackground() != null) {
            // Its two layers reach beyond what is seen of them by a quarter on each side: just as far as this shape is wider than high.
            b = Bitmap.createBitmap(AppIcon.WIDE, AppIcon.HIGH, Bitmap.Config.ARGB_8888);
            Canvas c = new Canvas(b);
            c.drawColor(0xffffffff);
            int over = (AppIcon.WIDE - AppIcon.HIGH) / 2;
            for (Drawable layer : new Drawable[]{((AdaptiveIconDrawable) d).getBackground(), ((AdaptiveIconDrawable) d).getForeground()}) {
                if (layer == null) continue;
                layer.setBounds(0, -over, AppIcon.WIDE, AppIcon.HIGH + over);
                layer.draw(c);
            }
            b = AppIcon.round(b);
        } else {
            b = Bitmap.createBitmap(AppIcon.WIDE, AppIcon.WIDE, Bitmap.Config.ARGB_8888);
            d.setBounds(0, 0, AppIcon.WIDE, AppIcon.WIDE);
            d.draw(new Canvas(b));
            b = AppIcon.wide(b);
        }
        b.setHasMipMap(true); // the status bar shows it much smaller
        return b;
    }

    // ---- what is drawn

    @Override void list(Sheet s, boolean names) {
        for (int i = 0; i < KIND.length; i++) {
            int n = i;
            if (i != ALL && i != FAVOURITES && of(i).isEmpty()) continue;
            s.entry("kind" + i, SIGN[i], Lang.t(KIND[i]), kind == i && wanted.isEmpty(), names, () -> {
                kind = n;
                field.setText("");
                top();
            });
        }
        s.gap(Math.max(14, s.bottom - s.top - s.y - 60 - 18)); // the settings stand at the foot
        s.entry("settings", Icons.GEAR, Lang.t("Setelan"), false, names, () -> host.settings(null));
    }

    private List<App> of(int kind) {
        List<App> some = new ArrayList<>();
        for (App a : all) if ((withHidden || !hidden.contains(a.key())) && (kind == ALL || kind == FAVOURITES ? kind == ALL || marked.contains(a.key()) : a.kind == kind)) some.add(a);
        return some;
    }

    @Override void head(Sheet s) {
        s.box(s.left - Sheet.OUT, s.y, s.right + Sheet.OUT, s.y + FIELD, Sheet.ROUND, Sheet.card(theme.night));
        s.icons.draw(s.c, Icons.SEARCH, s.left + 14, s.y + FIELD / 2, 27, theme.second);
        field(s, s.left + 46, s.y, s.right - 60, s.y + FIELD);
        if (!wanted.isEmpty()) {
            s.icons.draw(s.c, Icons.CLOSE, s.right - 30, s.y + FIELD / 2, 22, theme.second);
            s.hit("clear", s.right - 60, s.y, s.right, s.y + FIELD, () -> field.setText(""));
        }
        s.y += FIELD + 14;
    }

    @Override void typed(String s) {
        wanted = s.trim().toLowerCase(Locale.ROOT);
        top();
    }

    @Override void entered(String s) {
        List<App> f = found();
        keyboard(false);
        if (!wanted.isEmpty() && !f.isEmpty()) choose(f.get(0));
    }

    /** Those with a word that begins like this, or if there are none those with it anywhere in their name. */
    private List<App> found() {
        List<App> f = new ArrayList<>();
        for (App a : all) if ((" " + a.name.toLowerCase(Locale.ROOT)).contains(" " + wanted)) f.add(a);
        if (f.isEmpty()) for (App a : all) if (a.name.toLowerCase(Locale.ROOT).contains(wanted)) f.add(a);
        return f;
    }

    @Override void page(Sheet s) {
        if (all.isEmpty()) {
            s.gap(20);
            s.note(Lang.t("Memuat aplikasi…"));
            return;
        }
        if (!wanted.isEmpty()) {
            List<App> f = found();
            if (f.isEmpty()) {
                s.gap(20);
                s.note(Lang.t("Tidak ada aplikasi dengan nama itu"));
            } else cells(s, f, "f");
            return;
        }
        if (kind == ALL) {
            List<App> first = favourites();
            if (!first.isEmpty()) {
                s.gap(-14);
                s.heading(Lang.t(marked.isEmpty() ? "Sering dibuka" : "Favorit"));
                cells(s, first.subList(0, Math.min(first.size(), marked.isEmpty() ? columns(s) : 12)), "o"); // of those opened most one row is enough
                s.heading(Lang.t("Semua aplikasi"));
            }
        } else {
            s.gap(-14);
            s.heading(Lang.t(KIND[kind]));
            if (kind == FAVOURITES && marked.isEmpty()) {
                s.note(Lang.t("Tahan sebuah aplikasi, lalu pilih Sematkan. Aplikasi itu muncul di sini dan di kartu favorit."));
                return;
            }
        }
        cells(s, of(kind), "a");
        if (kind == ALL && !hidden.isEmpty()) {
            s.gap(14);
            s.row("hidden", withHidden ? Icons.CLOSE : Icons.PLUS, Lang.t(withHidden ? "Tutup yang tersembunyi" : "Tampilkan yang tersembunyi"), String.valueOf(hidden.size()), () -> withHidden = !withHidden);
        }
    }

    /** Signs may lie as far out as there is room. */
    @Override float widest() { return 1400; }

    private int columns(Sheet s) { return Math.max(1, (int) ((s.right - s.left + 2 * Sheet.OUT) / EACH)); }

    /** Each app as its sign with the name below it, in as many columns as there is room for. */
    private void cells(Sheet s, List<App> some, String part) {
        int columns = columns(s);
        float each = (s.right - s.left + 2 * Sheet.OUT) / columns;
        for (int i = 0; i < some.size(); i++) {
            App a = some.get(i);
            float l = s.left - Sheet.OUT + i % columns * each, x = l + each / 2, y = s.y + i / columns * CELL;
            if (!s.seen(y, CELL)) continue;
            String id = part + a.key();
            if (s.on(id)) s.box(l + 4, y + 2, l + each - 4, y + CELL - 2, Sheet.ROUND, theme.line);
            float away = a == held ? .25f : hidden.contains(a.key()) ? .45f : 1;
            sign(s.c, a, x, y + SIGN_AT, 1, away);
            s.type(17.5f, Theme.regular, Theme.alpha(theme.ink, away), Paint.Align.CENTER);
            float w = each - 14;
            String one = a.name, two = null;
            if (s.text.measureText(a.name) > w && a.name.indexOf(' ') > 0) { // a long name gets a second line
                int cut = a.name.length();
                while ((cut = a.name.lastIndexOf(' ', cut - 1)) > 0 && s.text.measureText(a.name.substring(0, cut)) > w) { }
                if (cut > 0) {
                    one = a.name.substring(0, cut);
                    two = a.name.substring(cut + 1);
                }
            }
            s.c.drawText(s.fit(one, w), x, y + 106, s.text);
            if (two != null) s.c.drawText(s.fit(two, w), x, y + 127, s.text);
            float cy = y + SIGN_AT + s.dy;
            s.hit(id, l, y, l + each, y + CELL, () -> choose(a)).hold = () -> lift(a, x, cy);
        }
        s.y += (some.size() + columns - 1) / columns * CELL;
    }

    private void sign(Canvas c, App a, float x, float y, float size, float alpha) {
        if (a.icon == null) return;
        src.set(0, 0, a.icon.getWidth(), a.icon.getHeight());
        r.set(x - SHOW_W / 2 * size, y - SHOW_H / 2 * size, x + SHOW_W / 2 * size, y + SHOW_H / 2 * size);
        image.setAlpha(Math.round(255 * alpha));
        c.drawBitmap(a.icon, src, r, image);
    }

    // ---- a touch

    private Intent intent(App a) {
        if (a.packageName.equals(Dashcam.APP)) return Dashcam.intent();
        if (Rooms.index(a.packageName) >= 0) return Rooms.intent(a.packageName);
        return new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER).setComponent(new ComponentName(a.packageName, a.activity)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED);
    }

    private void choose(App a) { open(a, beside ? GuestView.Put.BESIDE : GuestView.Put.THERE, false); }

    private void open(App a, GuestView.Put put, boolean whole) {
        prefs.edit().putInt(a.key(), ++a.opened).apply();
        chosen = true;
        menu = held = null;
        close();
        if (a.packageName.equals(MAP)) host.map(put, whole);
        else host.open(intent(a), put, whole);
    }

    // ---- one that is held

    private void lift(App a, float x, float y) {
        keyboard(false);
        held = a;
        lifted = false;
        fromX = handX = body.getX() + body.x();
        fromY = handY = body.getY() + body.y();
        menuX = x;
        menuY = y;
        invalidate();
    }

    @Override boolean dragging() { return held != null; }

    @Override void drag(float x, float y) {
        handX = x;
        handY = y;
        if (!lifted && Math.hypot(x - fromX, y - fromY) > 26) {
            lifted = true;
            setZ(1); // over all else, so that it can be seen everywhere
            host.lifted(true);
            zones();
            body.animate().alpha(0).setDuration(160).start(); // away with the list, so all places can be seen
        }
        over = null;
        for (Zone z : zones) if (lifted && z.touch.contains(x, y)) over = z;
        invalidate();
    }

    @Override void drop(float x, float y, boolean let) {
        App a = held;
        held = null;
        if (!lifted) { // it was only held
            if (let) menu = a;
            body.invalidate();
            invalidate();
            return;
        }
        Zone z = let ? over : null;
        zones.clear();
        over = null;
        lifted = false;
        setZ(0);
        if (z == null) {
            body.animate().alpha(1).setDuration(160).start();
            host.lifted(false);
        } else open(a, z.put, z.whole);
        body.invalidate();
        invalidate();
    }

    @Override void gone() {
        body.animate().cancel();
        body.setAlpha(1);
    }

    /** At each side of each view, in its place, and over the whole screen. */
    private void zones() {
        zones.clear();
        CarScene.Frame f = host.frame();
        Panes p = host.panes();
        float room = host.room(), top = f.bar + 6, foot = (f.tall ? f.bar + f.deep : f.height) - 6;
        int n = p.count;
        for (int i = 0; i < n; i++) {
            float l = room * p.to[i], r = room * p.to[i + 1], w = r - l;
            int view = p.view[i];
            boolean more = n < Panes.most;
            float side = more ? w * .3f : 0;
            zone(f, l + side, r - side, l + 6, r - 6, top, foot, n == 1 ? "Buka di sini" : "Ganti yang ini", (q, v) -> q.replace(view, v), false);
            if (!more) continue;
            int at = i;
            zone(f, l, l + side, l + 6, l + w / 2 - 3, top, foot, f.flip ? "Di kanan" : "Di kiri", (q, v) -> q.insert(v, at), false);
            zone(f, r - side, r, l + w / 2 + 3, r - 6, top, foot, f.flip ? "Di kiri" : "Di kanan", (q, v) -> q.insert(v, at + 1), false);
        }
        if (!f.tall && f.left < f.width) zone(f, room, f.width, room + 6, f.width - 6, top, foot, "Layar penuh", GuestView.Put.ALONE, true);
    }

    /** l to r: where it can be touched, from to to: what will be filled. */
    private void zone(CarScene.Frame f, float l, float r, float from, float to, float top, float foot, String name, GuestView.Put put, boolean whole) {
        Zone z = new Zone();
        z.at.set(f.flip ? f.width - to : from, top, f.flip ? f.width - from : to, foot);
        z.touch.set(f.flip ? f.width - r : l, 0, f.flip ? f.width - l : r, foot + 20);
        z.name = Lang.t(name);
        z.put = put;
        z.whole = whole;
        zones.add(z);
    }

    @Override protected void onDraw(Canvas c) {
        super.onDraw(c);
        if (held == null || !lifted) return;
        c.drawColor(theme.night ? 0x60000000 : 0x40ffffff);
        ui.c = c;
        ui.t = theme;
        for (Zone z : zones) if (z == over) {
            ui.box(z.at.left, z.at.top, z.at.right, z.at.bottom, Theme.ROUND, Theme.alpha(theme.blue, .32f));
            ui.line.setStrokeWidth(3);
            ui.line.setColor(theme.blue);
            c.drawRoundRect(z.at, Theme.ROUND, Theme.ROUND, ui.line);
            ui.type(26, Theme.medium, theme.ink, Paint.Align.CENTER);
            c.drawText(z.name, z.at.centerX(), z.at.centerY() + 9, ui.text);
        }
        for (Zone z : zones) if (z != over) { // where else it can go
            float x = z.touch.centerX(), y = (z.at.top + z.at.bottom) / 2;
            ui.box(x - 22, y - 22, x + 22, y + 22, 22, Theme.alpha(theme.card, .8f));
            ui.icons.draw(c, z.whole ? Icons.FULL : Icons.PLUS, x, y, 24, theme.second);
        }
    }

    @Override protected void dispatchDraw(Canvas c) {
        super.dispatchDraw(c);
        if (held == null) return;
        sign(c, held, handX, handY - (lifted ? 10 : 0), 1.25f, .96f);
    }

    /** What can be done with the one that was held. */
    @Override void above(Sheet s, RectF at) {
        if (menu == null) return;
        App a = menu;
        s.hit("away", at.left - 400, at.top, at.right, at.bottom, () -> menu = null);
        List<Object[]> rows = new ArrayList<>();
        Panes p = host.panes();
        CarScene.Frame f = host.frame();
        if (p.count - (p.panel() == Panes.NOTHING ? 0 : 1) < Panes.most) {
            rows.add(new Object[]{f.flip ? Icons.PANE_RIGHT : Icons.PANE_LEFT, f.flip ? "Buka di samping kanan" : "Buka di samping kiri", (Runnable) () -> open(a, (q, v) -> q.insert(v, 0), false), theme.ink});
            rows.add(new Object[]{f.flip ? Icons.PANE_LEFT : Icons.PANE_RIGHT, f.flip ? "Buka di samping kiri" : "Buka di samping kanan", (Runnable) () -> open(a, (q, v) -> q.insert(v, q.count), false), theme.ink});
        }
        if (!f.tall) rows.add(new Object[]{Icons.FULL, "Layar penuh", (Runnable) () -> open(a, GuestView.Put.ALONE, true), theme.ink});
        boolean on = marked.contains(a.key()), off = hidden.contains(a.key());
        rows.add(new Object[]{Icons.STAR, on ? "Lepas dari favorit" : "Sematkan ke favorit", (Runnable) () -> flip(marked, MARKED, a), theme.ink});
        rows.add(new Object[]{off ? Icons.PLUS : Icons.MINUS, off ? "Tampilkan lagi" : "Sembunyikan", (Runnable) () -> flip(hidden, HIDDEN, a), theme.ink});
        if (!a.own()) rows.add(new Object[]{Icons.UNIT, "Info aplikasi", (Runnable) () -> page(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", a.packageName, null))), theme.ink});
        if (!a.own() && !a.system) rows.add(new Object[]{Icons.BIN, "Hapus aplikasi", (Runnable) () -> page(new Intent(Intent.ACTION_DELETE, Uri.fromParts("package", a.packageName, null))), theme.red});
        float w = Math.min(330, at.width() - 24), row = 58, h = rows.size() * row + 62, room = at.height() - 16;
        if (h > room) row = (room - 62) / rows.size();
        h = rows.size() * row + 62;
        float x = Mat.clamp(menuX - SHOW_W / 2 - 12, at.left + 12, at.right - w - 12), y = Mat.clamp(menuY - SHOW_H / 2 - 8, at.top + 8, at.bottom - h - 8);
        s.box(at.left, at.top, at.right, at.bottom, 0, theme.night ? 0x90000000 : 0x60ffffff);
        s.fill.setShadowLayer(24, 0, 8, 0x60000000);
        s.box(x, y, x + w, y + h, Sheet.ROUND, Sheet.over(theme.night));
        s.fill.clearShadowLayer();
        s.hit("menu", x, y, x + w, y + h, null);
        sign(s.c, a, x + 42, y + 33, .56f, 1);
        s.type(20, Theme.medium, theme.ink, Paint.Align.LEFT);
        s.c.drawText(s.fit(a.name, w - 104), x + 84, y + 40, s.text);
        y += 58;
        for (int i = 0; i < rows.size(); i++) {
            Object[] o = rows.get(i);
            int color = (int) o[3];
            if (s.on("menu" + i)) s.box(x + 6, y, x + w - 6, y + row, Sheet.INNER, theme.line);
            s.icons.draw(s.c, (int) o[0], x + 32, y + row / 2, 25, color == theme.ink ? theme.second : color);
            s.type(19.5f, Theme.regular, color, Paint.Align.LEFT);
            s.c.drawText(s.fit(Lang.t((String) o[1]), w - 72), x + 60, y + row / 2 + 7, s.text);
            Runnable does = (Runnable) o[2];
            s.hit("menu" + i, x + 6, y, x + w - 6, y + row, () -> {
                menu = null;
                does.run();
            });
            y += row;
        }
    }

    private void flip(Set<String> set, String key, App a) {
        if (!set.remove(a.key())) set.add(a.key());
        prefs.edit().putStringSet(key, new HashSet<>(set)).apply();
        host.loadedCards();
    }

    /** A page of Android's own. */
    private void page(Intent i) {
        close();
        try {
            getContext().startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        } catch (RuntimeException e) {
            android.util.Log.w(HomeActivity.TAG, "apps: " + e);
        }
    }

    /** For adb: opens the menu of the n-th app, or lifts it to a place. */
    void rehearse(int n, float x, float y) {
        if (n >= all.size()) return;
        App a = all.get(n);
        menuX = wide / 2;
        menuY = high / 2;
        if (x < 0) menu = a;
        else {
            held = a;
            fromX = fromY = 0;
            drag(x, y);
        }
        body.invalidate();
    }
}
