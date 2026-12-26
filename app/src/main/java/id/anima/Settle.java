package id.anima;

import android.content.Context;
import android.content.SharedPreferences;
import android.content.pm.ActivityInfo;
import android.content.res.Configuration;
import android.text.format.DateFormat;
import android.util.Log;

import org.json.JSONException;

import java.io.IOException;
import java.io.InputStream;
import java.util.Calendar;
import java.util.Locale;

/** Puts the user's settings into force. */
final class Settle {
    /** Goes up with each change that the home screen has to be made anew for. UI thread. */
    static int changes;
    static final int DUSK = 18, DAWN = 6;

    private Settle() { }

    /** Language, units and colours, for whatever is drawn next. */
    static void all(Context c) {
        SharedPreferences p = Prefs.of(c);
        language(c, p.getString(Prefs.LANGUAGE, "auto"));
        String own = Atlas.where(c);
        boolean imperial = own.equals("US") || own.equals("GB") || own.equals("LR") || own.equals("MM");
        String speed = p.getString(Prefs.SPEED, "auto");
        Units.miles = speed.equals("mph") || speed.equals("auto") && imperial;
        String heat = p.getString(Prefs.HEAT, "auto");
        Units.fahrenheit = heat.equals("f") || heat.equals("auto") && own.equals("US");
        String pressure = p.getString(Prefs.PRESSURE, "psi");
        Units.pressure = pressure.equals("kpa") ? Units.KPA : pressure.equals("bar") ? Units.BAR : Units.PSI;
        String volume = p.getString(Prefs.VOLUME, "auto");
        Units.volume = volume.equals("us") || volume.equals("auto") && own.equals("US") ? Units.US_GALLONS : volume.equals("uk") ? Units.UK_GALLONS : Units.LITRES;
        String clock = p.getString(Prefs.CLOCK, "auto");
        Units.half = clock.equals("12") || clock.equals("auto") && !DateFormat.is24HourFormat(c);
        panes = p.getInt(Prefs.PANES, 0);
        Dock.items = Dock.read(p.getString(Prefs.DOCK_ITEMS, null));
        worship(p.getString(Prefs.WORSHIP, "auto"), own);
        Atlas.settle(c);
        Theme.accent = Vehicle.color(p.getString(Prefs.ACCENT, null), 0);
    }

    /** The most views that the user wants, or 0. */
    static int panes;

    private static final String[][] WORSHIP = {{"muslim", "masjid", "Masjid"}, {"christian", "church", "Gereja"}, {"hindu", "temple", "Pura"}, {"buddhist", "temple", "Vihara"}, {"jewish", "synagogue", "Sinagoge"}};

    /** Which place of worship the shortcut looks for: as the user says, or the most usual one of the country. */
    private static void worship(String how, String country) {
        if (how.equals("auto")) how = " ID MY BN PK BD SA AE QA KW BH OM TR EG MA DZ TN JO IQ IR AF UZ KZ TM KG TJ AZ SN ML ".contains(" " + country + " ") ? "muslim" : " IN NP ".contains(" " + country + " ") ? "hindu"
                : " TH MM LK KH LA JP TW CN VN MN BT ".contains(" " + country + " ") ? "buddhist" : country.equals("IL") ? "jewish" : "christian";
        Shortcut.worshipWords = null;
        Shortcut.worshipName = "Ibadah";
        for (String[] w : WORSHIP) if (w[0].equals(how)) {
            Shortcut.worshipWords = country.equals("ID") || country.equals("MY") || !w[0].equals("muslim") ? w[1] : "mosque";
            Shortcut.worshipName = w[2];
        }
    }

    /** What belongs to the car that is shown: its switches, numbers and shortcuts. */
    static void car(Context c, Profile p) {
        SharedPreferences s = Prefs.of(c);
        Switch.set(p.off, s.getString(Prefs.OFF, null));
        Vehicle.now = vehicle(c, p);
        String cards = s.getString(Prefs.CARDS, null);
        java.util.Set<String> told = new java.util.HashSet<>();
        for (Profile.Source o : Garage.sources(c, p)) for (Rule r : o.rules) if (Switch.on(r.signal != null ? r.signal.id : r.extra.id)) told.add(r.signal != null ? r.signal.id : r.extra.id);
        Deck.cards = cards != null || Prefs.on(c, Prefs.DEMO, false) ? Deck.read(cards) : Deck.usual(p.json.optJSONArray("cards"), told);
        Eyes.demo = Prefs.on(c, Prefs.DEMO, false);
        Eyes.now = Eyes.demo ? Eyes.played(4.26f, 1.82f) : Eyes.read(p.json.optJSONObject("cameras"), s.getString(Prefs.EYES, null));
        Reading.choose(s.getString(Prefs.GAUGES, null), Vehicle.now.energy, Prefs.on(c, Prefs.DEMO, false) ? null : told);
        Shortcut.show(Shortcut.read(s.getString(Prefs.SHORTCUTS, null), Vehicle.now.electric()));
    }

    static void language(Context c, String code) {
        if (code.equals("auto")) {
            String own = Locale.getDefault().getLanguage();
            code = own.equals("in") || own.equals("id") || own.equals("ms") ? "id" : "en";
        }
        String text = null;
        if (!code.equals("id")) try (InputStream in = c.getAssets().open("lang/" + code + ".json")) {
            text = Garage.text(in);
        } catch (IOException e) {
            Log.w(HomeActivity.TAG, "language " + code + ": " + e);
            code = "id";
        }
        try {
            Lang.set(code, text);
        } catch (JSONException e) {
            Log.w(HomeActivity.TAG, "language " + code + ": " + e);
        }
    }

    /** The car of the profile, with the colour that the user has given it. */
    static Vehicle vehicle(Context c, Profile p) {
        Vehicle v = p.vehicle;
        v.paint = Vehicle.color(Prefs.text(c, Prefs.PAINT, null), v.paint);
        String gears = Prefs.text(c, Prefs.TRANSMISSION, "auto");
        if (!gears.equals("auto")) v.manual = gears.equals("manual");
        v.steps = Math.max(1, Math.min(9, Prefs.of(c).getInt(Prefs.GEAR_COUNT, v.steps)));
        return v;
    }

    static float size(Context c) { return Mat.clamp(Prefs.of(c).getInt(Prefs.SIZE, 100) / 100f, .7f, 1.5f); }

    /** Whether the driver sits at the left. */
    static boolean left(Context c) {
        String side = Prefs.text(c, Prefs.DRIVER, "auto");
        return side.equals("left") || side.equals("auto") && !keepsLeft(Atlas.where(c));
    }

    /** Whether traffic keeps to the left in this country; there the driver sits at the right. Not known: as at home, in Indonesia. */
    static boolean keepsLeft(String country) {
        return country.isEmpty() || " ID MY SG TH BN TL PG AU NZ FJ JP HK MO IN PK BD LK NP BT MV GB IE IM JE GG MT CY ZA NA BW ZW ZM MZ MW TZ KE UG LS SZ MU SC JM BB BS TT GY SR DM GD LC VC KN AG FK ".contains(" " + country + " ");
    }

    static int orientation(Context c) {
        switch (Prefs.text(c, Prefs.ORIENTATION, "auto")) {
            case "landscape": return ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE;
            case "portrait": return ActivityInfo.SCREEN_ORIENTATION_SENSOR_PORTRAIT;
            case "reverse": return ActivityInfo.SCREEN_ORIENTATION_REVERSE_LANDSCAPE;
            default: return ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED;
        }
    }

    /** lamps: the car's own ones are lit. */
    static boolean dark(Context c, boolean lamps) {
        SharedPreferences p = Prefs.of(c);
        String how = p.getString(Prefs.THEME, "auto");
        if (how.equals("day") || how.equals("night")) return how.equals("night");
        if (how.equals("system")) return (c.getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES;
        int hour = Calendar.getInstance().get(Calendar.HOUR_OF_DAY), dusk = p.getInt(Prefs.DUSK, DUSK), dawn = p.getInt(Prefs.DAWN, DAWN);
        boolean late = dusk > dawn ? hour >= dusk || hour < dawn : hour >= dusk && hour < dawn;
        return how.equals("lamps") ? lamps : how.equals("clock") ? late : lamps || late;
    }
}
