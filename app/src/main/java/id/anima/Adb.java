package id.anima;

import android.content.Context;
import android.content.SharedPreferences;
import android.util.Base64;

import java.io.DataInputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.math.BigInteger;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.KeyFactory;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.interfaces.RSAPrivateKey;
import java.security.interfaces.RSAPublicKey;
import java.security.spec.PKCS8EncodedKeySpec;
import java.security.spec.X509EncodedKeySpec;

/**
 * Runs a command through the adb service of this very head unit; the launcher only ever talks to the one on its own unit.
 * Many makers leave it open at the network port, without a key. Others want one: then the launcher has a key of its own, which
 * Android asks the user about once, and only after the user has asked for it in the settings.
 */
final class Adb {
    private static final int PORT = 5555, CONNECT_MS = 1500, ANSWER_MS = 4000;
    private static final int CNXN = 0x4e584e43, OPEN = 0x4e45504f, OKAY = 0x59414b4f, WRTE = 0x45545257, CLSE = 0x45534c43;

    private static final int AUTH = 0x48545541, TOKEN = 1, SIGNATURE = 2, KEY = 3, ASKED_MS = 60_000;
    private static final int WORDS = 64;
    /** What stands before a SHA-1 sum in a signature. */
    private static final byte[] SHA1 = {0x30, 0x21, 0x30, 0x09, 0x06, 0x05, 0x2b, 0x0e, 0x03, 0x02, 0x1a, 0x05, 0x00, 0x04, 0x14};

    /** Returns what the command has written, once it has ended. */
    static String run(Context c, String command) throws IOException { return run(c, command, false); }

    /** ask: Android may ask the user now whether this launcher may come in. */
    static String run(Context c, String command, boolean ask) throws IOException {
        try (Socket s = new Socket()) {
            s.connect(new InetSocketAddress("127.0.0.1", PORT), CONNECT_MS);
            s.setSoTimeout(ANSWER_MS);
            OutputStream out = s.getOutputStream();
            DataInputStream in = new DataInputStream(s.getInputStream());
            send(out, CNXN, 0x01000000, 4096, "host::\0");
            int[] head = new int[3];
            byte[] token = read(in, head);
            if (head[0] == AUTH && head[1] == TOKEN) {
                KeyPair key = key(c, ask);
                if (key == null) throw new IOException("adb wants a key");
                send(out, AUTH, SIGNATURE, 0, sign(token, key));
                read(in, head);
                if (head[0] == AUTH) { // it does not know the key yet
                    if (!ask) throw new IOException("adb wants a key");
                    send(out, AUTH, KEY, 0, open((RSAPublicKey) key.getPublic()));
                    s.setSoTimeout(ASKED_MS);
                    read(in, head);
                    s.setSoTimeout(ANSWER_MS);
                }
            }
            if (head[0] != CNXN) throw new IOException("adb wants a key");
            send(out, OPEN, 1, 0, "shell:" + command + "\0");
            StringBuilder said = new StringBuilder();
            while (true) {
                byte[] data = read(in, head);
                if (head[0] == WRTE) {
                    said.append(new String(data, StandardCharsets.UTF_8));
                    send(out, OKAY, 1, head[1], "");
                } else if (head[0] == CLSE) return said.toString();
            }
        }
    }

    // ---- the key

    /** The launcher's own; it never leaves the app. Made when the user first asks for it. */
    private static KeyPair key(Context c, boolean make) throws IOException {
        SharedPreferences p = c.getSharedPreferences("adb", Context.MODE_PRIVATE);
        try {
            String closed = p.getString("private", null), open = p.getString("public", null);
            if (closed != null && open != null) {
                KeyFactory f = KeyFactory.getInstance("RSA");
                return new KeyPair(f.generatePublic(new X509EncodedKeySpec(Base64.decode(open, 0))), f.generatePrivate(new PKCS8EncodedKeySpec(Base64.decode(closed, 0))));
            }
            if (!make) return null;
            KeyPairGenerator g = KeyPairGenerator.getInstance("RSA");
            g.initialize(WORDS * 32);
            KeyPair k = g.generateKeyPair();
            p.edit().putString("private", Base64.encodeToString(k.getPrivate().getEncoded(), Base64.NO_WRAP)).putString("public", Base64.encodeToString(k.getPublic().getEncoded(), Base64.NO_WRAP)).apply();
            return k;
        } catch (GeneralSecurityException e) {
            throw new IOException(e);
        }
    }

    /** adb takes the token as if it were a SHA-1 sum already. */
    static byte[] sign(byte[] token, KeyPair key) {
        byte[] m = new byte[WORDS * 4];
        int at = m.length - token.length - SHA1.length;
        java.util.Arrays.fill(m, 2, at - 1, (byte) 0xff);
        m[1] = 1;
        System.arraycopy(SHA1, 0, m, at, SHA1.length);
        System.arraycopy(token, 0, m, at + SHA1.length, token.length);
        RSAPrivateKey k = (RSAPrivateKey) key.getPrivate();
        return big(new BigInteger(1, m).modPow(k.getPrivateExponent(), k.getModulus()), m.length);
    }

    /** The open half as adb wants it: with what its own arithmetic needs worked out beforehand. */
    static byte[] open(RSAPublicKey k) {
        BigInteger word = BigInteger.ONE.shiftLeft(32), n = k.getModulus();
        ByteBuffer b = ByteBuffer.allocate(12 + 8 * WORDS).order(ByteOrder.LITTLE_ENDIAN);
        b.putInt(WORDS).putInt(word.subtract(n.modInverse(word)).intValue());
        b.put(little(n)).put(little(BigInteger.ONE.shiftLeft(WORDS * 64).mod(n)));
        b.putInt(k.getPublicExponent().intValue());
        return (Base64.encodeToString(b.array(), Base64.NO_WRAP) + " anima@headunit\0").getBytes(StandardCharsets.UTF_8);
    }

    private static byte[] big(BigInteger v, int length) {
        byte[] b = v.toByteArray(), out = new byte[length];
        int n = Math.min(b.length, length);
        System.arraycopy(b, b.length - n, out, length - n, n);
        return out;
    }
    private static byte[] little(BigInteger v) {
        byte[] b = big(v, WORDS * 4);
        for (int i = 0; i < b.length / 2; i++) {
            byte x = b[i];
            b[i] = b[b.length - 1 - i];
            b[b.length - 1 - i] = x;
        }
        return b;
    }

    private static void send(OutputStream out, int what, int a, int b, String text) throws IOException { send(out, what, a, b, text.getBytes(StandardCharsets.UTF_8)); }

    private static void send(OutputStream out, int what, int a, int b, byte[] data) throws IOException {
        int sum = 0;
        for (byte x : data) sum += x & 255;
        ByteBuffer m = ByteBuffer.allocate(24 + data.length).order(ByteOrder.LITTLE_ENDIAN);
        m.putInt(what).putInt(a).putInt(b).putInt(data.length).putInt(sum).putInt(~what).put(data);
        out.write(m.array());
        out.flush();
    }

    /** head: what it is, and its two numbers. */
    private static byte[] read(DataInputStream in, int[] head) throws IOException {
        byte[] h = new byte[24];
        in.readFully(h);
        ByteBuffer m = ByteBuffer.wrap(h).order(ByteOrder.LITTLE_ENDIAN);
        for (int i = 0; i < 3; i++) head[i] = m.getInt();
        int length = m.getInt();
        if (length < 0 || length > 1 << 20) throw new IOException("not adb");
        byte[] data = new byte[length];
        in.readFully(data);
        return data;
    }

    private Adb() { }
}
