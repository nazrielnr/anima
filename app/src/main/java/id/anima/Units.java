package id.anima;

import java.util.Locale;

/** In which measure numbers are shown. Everything is kept in km/h, metres, degrees Celsius, kPa and litres. No Android classes, so the PC can test it. */
final class Units {
    static boolean miles, fahrenheit, half;
    static final int PSI = 0, KPA = 1, BAR = 2;
    static int pressure = PSI;
    static final int LITRES = 0, US_GALLONS = 1, UK_GALLONS = 2;
    static int volume = LITRES;

    private static final float MILE = 1.609344f, FOOT = .3048f;

    private Units() { }

    static String number(float v, int decimals) { return decimals == 0 ? String.valueOf(Math.round(v)) : String.format(Lang.locale(), "%." + decimals + "f", v); }

    static float speed(float kmh) { return miles ? kmh / MILE : kmh; }
    static String speedName() { return miles ? "mph" : Lang.t("km/jam"); }

    static int heat(float c) { return Math.round(fahrenheit ? c * 1.8f + 32 : c); }
    static String heatName() { return fahrenheit ? "°F" : "°C"; }

    static String pressure(float kpa) {
        return pressure == KPA ? String.valueOf(Math.round(kpa)) : pressure == BAR ? String.format(Lang.locale(), "%.1f", kpa / 100) : String.valueOf(Math.round(kpa / 6.895f));
    }
    static String pressureName() { return pressure == KPA ? "kPa" : pressure == BAR ? "bar" : "psi"; }

    static float volume(float litres) { return volume == US_GALLONS ? litres / 3.785412f : volume == UK_GALLONS ? litres / 4.54609f : litres; }
    /** Gallons are so large that a tenth counts. */
    static String volumeOf(float litres) { return volume == LITRES ? String.valueOf(Math.round(litres)) : String.format(Lang.locale(), "%.1f", volume(litres)); }
    static String volumeName(boolean whole) { return volume == LITRES ? whole ? Lang.t("liter") : "L" : "gal"; }

    static float length(float km) { return miles ? km / MILE : km; }
    static String lengthName() { return miles ? "mi" : "km"; }
    static String range(float km) { return Math.round(length(km)) + " " + lengthName(); }

    /** From litres or kilowatt hours for 100 km: miles for a gallon where that is usual. */
    static float use(float each, boolean electric) {
        if (!miles) return each;
        return electric ? 100 / MILE / each : (volume == US_GALLONS ? 235.215f : 282.481f) / each;
    }
    static String useName(boolean electric) { return miles ? electric ? "mi/kWh" : "mpg" : electric ? "kWh/100 km" : "L/100 km"; }

    /** "350 m", "1,2 km", "54 km". Steps are coarse enough that the number does not flicker. */
    static String metres(float m) {
        if (miles) {
            float mi = m / 1000 / MILE;
            if (mi < .19f) return Math.max(0, Math.round(m / FOOT / 50) * 50) + " ft";
            if (mi < 9.95f) return String.format(Lang.locale(), "%.1f mi", mi);
            return Math.round(mi) + " mi";
        }
        if (m < 95) return Math.max(0, Math.round(m / 10) * 10) + " m";
        if (m < 975) return Math.round(m / 50) * 50 + " m";
        if (m < 9950) return String.format(Lang.locale(), "%.1f km", m / 1000);
        return Math.round(m / 1000) + " km";
    }

    /** "19:05", or "7:05" with half days. */
    static String clock(int hour, int minute) {
        return half ? (hour + 11) % 12 + 1 + String.format(Locale.ROOT, ":%02d", minute) : String.format(Locale.ROOT, "%02d:%02d", hour, minute);
    }
}
