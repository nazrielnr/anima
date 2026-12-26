package id.anima;

import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;

/**
 * The launcher's own views that stand beside the car like apps, see Room. For another one: write the Room, and add it to the three
 * lists here. Then it is in the list of apps, can be put into the dock and on a key of the steering wheel, and shares the screen.
 * CAR and PARKING are opened the same way, but they are no views beside the car: they are other looks at the car itself, see Stage.look.
 */
final class Rooms {
    static final String MUSIC = "anima.music", CLIMATE = "anima.climate", CAR = "anima.car", PARKING = "anima.parking";
    static final String[] ID = {MUSIC, CLIMATE, CAR, PARKING}; // the first of them, as many as Panes.ROOMS, stand beside the car

    private Rooms() { }

    static Room make(String id, Context c, Theme t, Room.Host h) {
        switch (id) {
            case MUSIC: return new MusicRoom(c, t, h);
            default: return new ClimateRoom(c, t, h);
        }
    }

    static String name(String id) {
        switch (id) {
            case MUSIC: return Lang.t("Musik");
            case CLIMATE: return Lang.t("AC");
            case PARKING: return Lang.t("Parkir dan 360");
            default: return Lang.t("Kondisi mobil");
        }
    }

    static int icon(String id) {
        switch (id) {
            case MUSIC: return Icons.NOTE;
            case CLIMATE: return Icons.FAN;
            case PARKING: return Icons.VIEW_360;
            default: return Icons.CAR;
        }
    }

    /** Which one it is, or -1. */
    static int index(String id) {
        for (int i = 0; i < ID.length; i++) if (ID[i].equals(id)) return i;
        return -1;
    }

    /** Whether it is a look at the car itself. */
    static boolean look(String id) { return CAR.equals(id) || PARKING.equals(id); }

    static Intent intent(String id) { return new Intent(Intent.ACTION_MAIN).setComponent(new ComponentName(id, "")); }

    static Bitmap sign(String id) {
        Bitmap b = AppIcon.own(icon(id));
        b.setHasMipMap(true); // the status bar shows it much smaller
        return b;
    }
}
