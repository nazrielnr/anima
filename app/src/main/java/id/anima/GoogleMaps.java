package id.anima;

import android.content.Context;
import android.content.Intent;
import android.net.Uri;

import java.util.Locale;

/** The Google Maps app on this head unit, for live traffic. */
final class GoogleMaps {
    static final String PACKAGE = "com.google.android.apps.maps";

    /** What opens it, with the way to a place if one is given. */
    static Intent intent(Context c, NavState.Place to) {
        Intent i = to == null ? c.getPackageManager().getLaunchIntentForPackage(PACKAGE)
                : new Intent(Intent.ACTION_VIEW, Uri.parse(String.format(Locale.US, "google.navigation:q=%.6f,%.6f", to.lat, to.lon))).setPackage(PACKAGE);
        return i != null ? i : new Intent(Intent.ACTION_VIEW, Uri.parse("geo:0,0"));
    }

    private GoogleMaps() { }
}