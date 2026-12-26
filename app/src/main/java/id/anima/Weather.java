package id.anima;

import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.util.Log;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.Locale;

/**
 * Weather from Open-Meteo, which needs no account. The place is rounded to two decimals (about
 * 1 km) before it is sent, and nothing else about the car or its user goes along.
 */
final class Weather {
    interface Listener { void onWeather(); }

    private static final long FRESH_MS = 20 * 60_000, RETRY_MS = 60_000;

    private final CarState state;
    private final Listener listener;
    private final Handler main = new Handler(Looper.getMainLooper());
    private long due;
    private boolean busy;

    Weather(CarState s, Listener l) {
        state = s;
        listener = l;
    }

    /** Call as often as convenient; asks the service only when the last answer is old. */
    void update(double lat, double lon) {
        long now = SystemClock.elapsedRealtime();
        if (busy || now < due) return;
        busy = true;
        due = now + RETRY_MS;
        String url = String.format(Locale.US, "https://api.open-meteo.com/v1/forecast?latitude=%.2f&longitude=%.2f"
                + "&current=temperature_2m,apparent_temperature,weather_code,is_day"
                + "&hourly=temperature_2m,precipitation_probability&timezone=auto&forecast_days=2", lat, lon);
        new Thread(() -> {
            JSONObject got = null;
            try {
                got = new JSONObject(get(url));
            } catch (Exception e) {
                Log.w(HomeActivity.TAG, "weather: " + e);
            }
            JSONObject answer = got;
            main.post(() -> {
                busy = false;
                if (answer == null) return;
                try {
                    read(answer);
                    due = SystemClock.elapsedRealtime() + FRESH_MS;
                    listener.onWeather();
                } catch (Exception e) {
                    Log.w(HomeActivity.TAG, "weather answer: " + e);
                }
            });
        }, "weather").start();
    }

    static String get(String url) throws Exception {
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        c.setConnectTimeout(10_000);
        c.setReadTimeout(10_000);
        try (InputStream in = c.getInputStream()) {
            ByteArrayOutputStream all = new ByteArrayOutputStream();
            byte[] b = new byte[8192];
            for (int n; (n = in.read(b)) > 0; ) all.write(b, 0, n);
            return all.toString("UTF-8"); // read to its end, the connection can serve the next question
        }
    }

    private void read(JSONObject o) throws Exception {
        JSONObject now = o.getJSONObject("current"), hourly = o.getJSONObject("hourly");
        JSONArray time = hourly.getJSONArray("time"), t = hourly.getJSONArray("temperature_2m"),
                rain = hourly.getJSONArray("precipitation_probability");
        // Times are local and look like 2026-12-22T15:45, so the first 13 letters name the hour.
        String hour = now.getString("time").substring(0, 13);
        int at = 0;
        while (at < time.length() - 1 && !time.getString(at).startsWith(hour)) at++;
        for (int i = 0; i < state.hour.length; i++) {
            int h = Math.min(at + 2 * (i + 1), time.length() - 1);
            state.hour[i] = Integer.parseInt(time.getString(h).substring(11, 13));
            state.hourRain[i] = Math.max(rain.optInt(h, 0), h > 0 ? rain.optInt(h - 1, 0) : 0);
            state.hourTemperature[i] = (float) t.getDouble(h);
        }
        state.temperature = (float) now.getDouble("temperature_2m");
        state.feels = (float) now.getDouble("apparent_temperature");
        state.weather = now.getInt("weather_code");
        state.daylight = now.getInt("is_day") == 1;
    }
}
