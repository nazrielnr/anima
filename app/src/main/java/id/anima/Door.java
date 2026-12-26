package id.anima;

import android.content.ContentProvider;
import android.content.ContentValues;
import android.database.Cursor;
import android.net.Uri;
import android.os.Binder;
import android.os.Bundle;
import android.os.IBinder;

/** Where the helper (Butler) comes in, and what tools/probe.py asks for (Bench). Nobody but the system, root and adb's shell may; it holds no data. */
public final class Door extends ContentProvider {
    /** The helper that has come last, or null. */
    static volatile IBinder helper;

    /** What another process of the launcher itself asks for: the helper. */
    static final String LEND = "lend";

    @Override public boolean onCreate() { return true; }

    @Override public Bundle call(String method, String arg, Bundle with) {
        if (LEND.equals(method) && Binder.getCallingUid() == android.os.Process.myUid()) {
            Bundle b = new Bundle();
            b.putBinder("helper", helper);
            return b;
        }
        int who = Binder.getCallingUid() % 100_000;
        if (who != 0 && who != 1000 && who != Valet.UID) throw new SecurityException("not for " + who);
        if ("helper".equals(method)) {
            if (with != null) helper = with.getBinder("helper");
            return new Bundle();
        }
        return Bench.answer(getContext(), method, arg);
    }

    @Override public Cursor query(Uri u, String[] a, String b, String[] c, String d) { return null; }
    @Override public String getType(Uri u) { return null; }
    @Override public Uri insert(Uri u, ContentValues v) { return null; }
    @Override public int delete(Uri u, String a, String[] b) { return 0; }
    @Override public int update(Uri u, ContentValues v, String a, String[] b) { return 0; }
}
