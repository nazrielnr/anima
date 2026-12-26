package id.anima;

import android.os.SystemClock;
import android.util.Log;

import org.json.JSONException;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.Closeable;
import java.io.IOException;
import java.io.InputStreamReader;
import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.Iterator;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Lines of text over the network, for a small computer that listens to the car, such as an ESP32 at its CAN bus. A line is either
 * {"speed": 47.5, "gear": "D"} with the names from Signal, or one CAN message as candump writes it (123#11223344), which the rules read.
 * Options: link ("tcp": go there, "udp": wait here), host, port.
 */
final class NetworkSource extends Source {
    private static final Pattern CAN = Pattern.compile("(?:^|\\s)([0-9A-Fa-f]{3,8})\\s*(?:#|\\[\\d+\\]\\s*)((?:[0-9A-Fa-f]{2}\\s*){1,64})$");
    private static final int LONGEST = 4096;
    private Closeable link;

    NetworkSource(CarSignals hub, int number, Profile.Source s) { super(hub, number, s); }

    @Override void start() { new Thread(this::run, "car-network").start(); }

    @Override synchronized void stop() {
        if (link != null) try { link.close(); } catch (IOException ignored) { }
        link = null;
    }

    private void run() {
        while (!stopped) {
            try {
                is(WAITS, null);
                if (what.options.optString("link").equals("udp")) waits();
                else goes();
            } catch (IOException | RuntimeException e) {
                if (stopped) break;
                Log.i(HomeActivity.TAG, "network: " + e);
                is(FAILED, e.getMessage());
            }
            stop();
            SystemClock.sleep(4000);
        }
    }

    private void goes() throws IOException {
        Socket s = new Socket();
        synchronized (this) { link = s; }
        s.connect(new InetSocketAddress(what.options.optString("host"), what.options.optInt("port", 3333)), 8000);
        try (BufferedReader in = new BufferedReader(new InputStreamReader(s.getInputStream(), StandardCharsets.UTF_8))) {
            for (String line; !stopped && (line = in.readLine()) != null; ) line(line);
        }
        throw new IOException("closed");
    }

    private void waits() throws IOException {
        try (DatagramSocket s = new DatagramSocket(what.options.optInt("port", 3333))) {
            synchronized (this) { link = s; }
            byte[] b = new byte[LONGEST];
            while (!stopped) {
                DatagramPacket p = new DatagramPacket(b, b.length);
                s.receive(p);
                for (String line : new String(p.getData(), 0, p.getLength(), StandardCharsets.UTF_8).split("\n")) line(line);
            }
        }
    }

    private void line(String line) {
        line = line.trim();
        if (line.isEmpty() || line.length() > LONGEST) return;
        is(SPEAKS, null);
        if (line.startsWith("{")) try {
            JSONObject o = new JSONObject(line);
            for (Iterator<String> i = o.keys(); i.hasNext(); ) {
                String k = i.next();
                Signal s = Signal.of(k);
                Object v = o.get(k);
                float to = v instanceof Boolean ? (Boolean) v ? 1 : 0 : v instanceof Number ? ((Number) v).floatValue() : s != null && s.kind == 'g' ? Signal.lever(v.toString()) : Float.NaN;
                if (s != null) hub.signal(this, s, to, k, v.toString());
                else if (!Float.isNaN(to)) { // a name nobody knows is a sensor of the user's own
                    Extra e = Extra.need(k);
                    if (e != null) hub.signal(this, e, to, k, v.toString());
                }
            }
        } catch (JSONException e) {
            is(FAILED, "JSON: " + e.getMessage());
        } else {
            Matcher m = CAN.matcher(line);
            byte[] b = m.find() ? Framing.hex(m.group(2)) : null;
            if (b != null) hub.bytes(this, Long.parseLong(m.group(1), 16), b);
        }
    }
}
