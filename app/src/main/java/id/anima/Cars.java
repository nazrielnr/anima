package id.anima;

import android.content.Context;

import java.io.BufferedInputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;

/** The 3D models to choose from: those of the launcher, and the user's own ones as .glb files, see docs/MODELS.md. */
final class Cars {
    /** Of the launcher, in assets/cars. */
    static final String[] MADE = {"trax", "hatchback", "sedan", "suv", "mpv", "pickup"};
    private static final String[] NAMES = {"Chevrolet Trax", "Hatchback", "Sedan", "SUV", "MPV", "Pikap"};
    private static final String OWN = ".glb";
    static final long LARGEST = 48L << 20;

    private Cars() { }

    static File folder(Context c) {
        File f = c.getExternalFilesDir("cars");
        if (f == null) f = new File(c.getFilesDir(), "cars");
        f.mkdirs();
        return f;
    }

    static String name(String id) {
        for (int i = 0; i < MADE.length; i++) if (MADE[i].equals(id)) return Lang.t(NAMES[i]);
        return id.endsWith(OWN) ? id.substring(0, id.length() - OWN.length()) : id;
    }

    static List<String> all(Context c) {
        List<String> out = new ArrayList<>(java.util.Arrays.asList(MADE));
        String[] own = folder(c).list();
        if (own != null) {
            java.util.Arrays.sort(own);
            for (String n : own) if (n.toLowerCase(java.util.Locale.ROOT).endsWith(OWN)) out.add(n);
        }
        return out;
    }

    /** The model of this name. One that cannot be read must not leave the showroom empty: then the usual one stands there. */
    static Model load(Context c, String id) throws IOException {
        if (id.endsWith(OWN)) try (InputStream in = new BufferedInputStream(new FileInputStream(new File(folder(c), new File(id).getName())), 1 << 16)) {
            return Glb.read(in, Prefs.of(c).getInt(Prefs.MODEL_TURN, 0));
        } catch (IOException | RuntimeException e) {
            android.util.Log.w(HomeActivity.TAG, "model " + id + ": " + e);
        }
        for (String name : new String[]{id, MADE[3], MADE[0]}) if (java.util.Arrays.asList(MADE).contains(name)) try (InputStream in = c.getAssets().open("cars/" + name + ".bin")) {
            return Model.read(in);
        } catch (java.io.FileNotFoundException e) {
            android.util.Log.w(HomeActivity.TAG, "no model " + name);
        }
        throw new IOException("no model");
    }
}
