package id.anima;

import android.content.ContentResolver;
import android.content.Context;
import android.content.Intent;
import android.database.Cursor;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.net.Uri;
import android.provider.OpenableColumns;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;

/** Takes in a file that the user has chosen, or that another app hands over: a profile, a 3D model, a picture for the opening, or data of a country. */
final class Take {
    static final int PROFILE = 1, MODEL = 2, SPLASH = 3, COUNTRY = 4;
    private static final int PICTURE = 1600;

    private Take() { }

    static Intent ask(int what) {
        return new Intent(Intent.ACTION_GET_CONTENT).addCategory(Intent.CATEGORY_OPENABLE).setType(what == SPLASH ? "image/*" : "*/*");
    }

    private static String name(ContentResolver r, Uri u) {
        try (Cursor c = r.query(u, new String[]{OpenableColumns.DISPLAY_NAME}, null, null, null)) {
            if (c != null && c.moveToFirst() && c.getString(0) != null) return c.getString(0);
        } catch (RuntimeException ignored) { }
        String s = u.getLastPathSegment();
        return s == null ? "" : new File(s).getName();
    }

    /** Which of them a file is, by its name; 0: none. */
    static int kind(Context c, Uri u) {
        String n = name(c.getContentResolver(), u).toLowerCase(java.util.Locale.ROOT);
        return n.endsWith(".json") ? PROFILE : n.endsWith(".glb") ? MODEL : n.matches("[a-z]{2}-(signs|tolls).*\\.zip") ? COUNTRY : 0;
    }

    /** Not for the UI thread. Puts it where it belongs and into force; returns what to tell the user. */
    static String in(Context c, int what, Uri u) throws IOException {
        ContentResolver r = c.getContentResolver();
        try (InputStream in = r.openInputStream(u)) {
            if (in == null) throw new IOException("empty");
            switch (what) {
                case PROFILE: {
                    String id = Garage.take(c, Garage.text(in));
                    Prefs.of(c).edit().putString(Prefs.PROFILE, id).remove(Prefs.CHANGES).commit();
                    return Lang.f("Profil %s dipakai.", id);
                }
                case MODEL: {
                    String name = name(r, u).replaceAll("[^A-Za-z0-9._ -]", "_");
                    if (!name.toLowerCase(java.util.Locale.ROOT).endsWith(".glb")) throw new IOException(Lang.t("Pilih berkas .glb"));
                    File f = new File(Cars.folder(c), name), half = new File(f.getPath() + ".new");
                    copy(in, half, Cars.LARGEST);
                    try (InputStream check = new java.io.BufferedInputStream(new java.io.FileInputStream(half), 1 << 16)) {
                        Glb.read(check, 0); // one that cannot be read does not get into the list
                    } catch (IOException | RuntimeException e) {
                        half.delete();
                        throw e;
                    }
                    if (!half.renameTo(f)) throw new IOException(f.getPath());
                    Prefs.of(c).edit().putString(Prefs.MODEL, name).remove(Prefs.MODEL_TURN).commit();
                    return Lang.f("Model %s dipakai.", name);
                }
                case SPLASH: {
                    File half = new File(c.getCacheDir(), "splash");
                    copy(in, half, 40L << 20);
                    BitmapFactory.Options o = new BitmapFactory.Options();
                    o.inJustDecodeBounds = true;
                    BitmapFactory.decodeFile(half.getPath(), o);
                    o.inJustDecodeBounds = false;
                    o.inSampleSize = 1;
                    while (Math.max(o.outWidth, o.outHeight) / o.inSampleSize > PICTURE) o.inSampleSize *= 2;
                    Bitmap b = BitmapFactory.decodeFile(half.getPath(), o);
                    half.delete();
                    if (b == null) throw new IOException(Lang.t("Bukan gambar"));
                    try (OutputStream out = new FileOutputStream(Brand.picture(c))) { b.compress(Bitmap.CompressFormat.PNG, 100, out); }
                    Prefs.of(c).edit().putString(Prefs.SPLASH, "own").commit();
                    return Lang.t("Gambar pembuka dipakai.");
                }
                case COUNTRY: {
                    File half = new File(c.getCacheDir(), "country");
                    copy(in, half, 200L << 20);
                    try {
                        return Lang.f("Paket %s terpasang.", Atlas.take(c, half, name(r, u)));
                    } finally {
                        half.delete();
                    }
                }
                default: throw new IOException("?");
            }
        }
    }

    private static void copy(InputStream in, File to, long most) throws IOException {
        byte[] b = new byte[1 << 16];
        long all = 0;
        try (OutputStream out = new FileOutputStream(to)) {
            for (int n; (n = in.read(b)) > 0; ) {
                if ((all += n) > most) throw new IOException(Lang.t("Berkas terlalu besar"));
                out.write(b, 0, n);
            }
        }
    }
}
