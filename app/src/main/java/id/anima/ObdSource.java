package id.anima;

import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothDevice;
import android.bluetooth.BluetoothSocket;
import android.os.SystemClock;
import android.util.Log;

import java.io.Closeable;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

/**
 * An OBD-II adapter with an ELM327, over Bluetooth or Wi-Fi: for every car that has the plug, whatever its head unit is. It asks one question after
 * the other, those about speed and engine in every round, the others now and then; only questions that read are possible, see Rule.
 * Options: link ("bluetooth" or "wifi"), address, host, port.
 */
final class ObdSource extends Source {
    private static final UUID SERIAL = UUID.fromString("00001101-0000-1000-8000-00805F9B34FB");
    private static final int CONNECT_MS = 8000, ANSWER_MS = 2500, RESET_MS = 4000;
    /** So often a question may stay without an answer before it is not asked any more; and every so many rounds the slow ones are. */
    private static final int MISSES = 3, SLOW = 12;
    private Closeable link;
    private InputStream in;
    private OutputStream out;
    private String header = "";

    /** One question, and the rules that read its answer. */
    private static final class Ask {
        String header;
        String request;
        boolean fast;
        int missed;
    }

    ObdSource(CarSignals hub, int number, Profile.Source s) { super(hub, number, s); }

    @Override void start() { new Thread(this::run, "obd").start(); }

    @Override void stop() { close(); }

    private synchronized void close() {
        if (link != null) try { link.close(); } catch (IOException ignored) { }
        link = null;
    }

    private void run() {
        int wait = 3000;
        while (!stopped) {
            try {
                is(WAITS, null);
                connect();
                wait = 3000;
                talk();
            } catch (IOException | RuntimeException e) {
                if (stopped) break;
                Log.i(HomeActivity.TAG, "OBD: " + e);
                is(FAILED, e.getMessage());
            }
            close();
            SystemClock.sleep(wait);
            wait = Math.min(30_000, wait * 2);
        }
        close();
    }

    @SuppressWarnings("deprecation")
    private void connect() throws IOException {
        if (what.options.optString("link").equals("wifi")) {
            Socket s = new Socket();
            synchronized (this) { link = s; }
            s.connect(new InetSocketAddress(what.options.optString("host", "192.168.0.10"), what.options.optInt("port", 35000)), CONNECT_MS);
            s.setTcpNoDelay(true);
            in = s.getInputStream();
            out = s.getOutputStream();
            return;
        }
        BluetoothAdapter a = BluetoothAdapter.getDefaultAdapter();
        String address = what.options.optString("address");
        if (a == null || !a.isEnabled()) throw new IOException("Bluetooth");
        if (!BluetoothAdapter.checkBluetoothAddress(address)) throw new IOException("address");
        BluetoothDevice d = a.getRemoteDevice(address);
        BluetoothSocket s = d.createInsecureRfcommSocketToServiceRecord(SERIAL);
        synchronized (this) { link = s; }
        s.connect();
        in = s.getInputStream();
        out = s.getOutputStream();
    }

    private void talk() throws IOException {
        ask("ATZ", RESET_MS);
        plain();
        Map<String, Ask> asks = new LinkedHashMap<>();
        for (Rule r : what.rules) if (r.request != null) {
            String name = (r.header == null ? "" : r.header) + r.request;
            Ask a = asks.get(name);
            if (a == null) asks.put(name, a = new Ask());
            a.header = r.header == null ? "" : r.header;
            a.request = r.request;
            a.fast |= r.signal == Signal.SPEED || r.signal == Signal.RPM || r.signal == Signal.GEAR || r.signal == Signal.STEERING;
        }
        int lost = 0;
        boolean heard = false;
        for (int round = 0; !stopped; round++) {
            boolean any = false;
            int slow = 0;
            for (Ask a : asks.values()) {
                // The slow ones take turns, so that no round gets long.
                if (a.missed >= MISSES || !a.fast && round > 0 && slow++ % SLOW != round % SLOW) continue;
                String text = question(a);
                if (ObdReply.lost(text)) {
                    if (++lost > 4) throw new IOException("the car does not answer");
                    SystemClock.sleep(1000);
                    continue;
                }
                boolean known = answer(a, text);
                a.missed = known ? 0 : heard ? a.missed + 1 : a.missed;
                any |= known;
            }
            if (any) {
                lost = 0;
                heard = true;
                is(SPEAKS, null);
            } else SystemClock.sleep(1000);
        }
    }

    /** The adapter as it is after switching on, but without echo, line feeds, spaces and headers. */
    private void plain() throws IOException {
        for (String s : new String[]{"ATD", "ATE0", "ATL0", "ATS0", "ATH0", "ATAT1", "ATSP0"}) ask(s, ANSWER_MS);
        header = "";
    }

    private String question(Ask a) throws IOException {
        if (!a.header.equals(header)) {
            if (a.header.isEmpty()) plain(); // back to asking all
            else ask("ATSH" + a.header, ANSWER_MS);
            header = a.header;
        }
        return ask(a.request, a.request.equals("0100") ? 8000 : ANSWER_MS);
    }

    private boolean answer(Ask a, String text) {
        if (a.request.equals("ATRV")) {
            float v = ObdReply.volts(text);
            for (Rule r : what.rules) if (a.request.equals(r.request)) hub.value(this, r, r.of(v), a.request, text.trim());
            return !Float.isNaN(v);
        }
        byte[] b = ObdReply.data(a.request, text);
        if (b == null) return false;
        for (Rule r : what.rules) if (a.request.equals(r.request) && a.header.equals(r.header == null ? "" : r.header)) hub.value(this, r, r.read(b, b.length), a.header + a.request, Framing.hex(b, b.length));
        return true;
    }

    /** Sends a line and returns what comes until the prompt. */
    private String ask(String line, int ms) throws IOException {
        while (in.available() > 0) if (in.read() < 0) break;
        out.write((line + "\r").getBytes(StandardCharsets.US_ASCII));
        out.flush();
        StringBuilder s = new StringBuilder();
        for (long end = SystemClock.elapsedRealtime() + ms; SystemClock.elapsedRealtime() < end && !stopped; ) {
            if (in.available() == 0) {
                SystemClock.sleep(4);
                continue;
            }
            int c = in.read();
            if (c < 0) throw new IOException("the adapter is gone");
            if (c == '>') break;
            if (c != 0) s.append((char) c);
        }
        return s.toString();
    }
}
