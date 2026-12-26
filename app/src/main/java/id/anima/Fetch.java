package id.anima;

import java.io.BufferedInputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;

/** Loads files from the network. Says nothing about the car or its driver: only which file is wanted. Not for the UI thread; no Android classes. */
final class Fetch {
    interface Progress { /** false: enough. all: 0 if nobody knows. */ boolean go(long bytes, long all); }

    private static final int CONNECT_MS = 12_000, READ_MS = 25_000, TRIES = 3;

    private Fetch() { }

    private static HttpURLConnection open(String url, String method, long from, String same) throws IOException {
        if (!url.startsWith("https://")) throw new IOException("not https: " + url);
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        c.setConnectTimeout(CONNECT_MS);
        c.setReadTimeout(READ_MS);
        c.setRequestMethod(method);
        c.setRequestProperty("User-Agent", "Anima");
        if (from > 0) c.setRequestProperty("Range", "bytes=" + from + "-");
        if (from > 0 && same != null) c.setRequestProperty("If-Range", same);
        return c;
    }

    /** How large it is, or -1. */
    static long size(String url) {
        try {
            HttpURLConnection c = open(url, "HEAD", 0, null);
            try {
                return c.getResponseCode() == 200 ? length(c) : -1;
            } finally {
                c.disconnect();
            }
        } catch (IOException e) {
            return -1;
        }
    }

    /** A text of at most a few megabytes, from the first of these that answers. */
    static String text(String... urls) throws IOException {
        IOException last = new IOException("no address");
        for (String u : urls) try {
            HttpURLConnection c = open(u, "GET", 0, null);
            try {
                if (c.getResponseCode() != 200) throw new IOException("HTTP " + c.getResponseCode());
                java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
                byte[] b = new byte[16384];
                try (InputStream in = c.getInputStream()) {
                    for (int n; (n = in.read(b)) > 0; ) {
                        out.write(b, 0, n);
                        if (out.size() > 8 << 20) throw new IOException("too large");
                    }
                }
                return out.toString("UTF-8");
            } finally {
                c.disconnect();
            }
        } catch (IOException e) {
            last = e;
        }
        throw last;
    }

    /** A file, in one piece or not at all; one that broke off goes on where it was. sha: what it must be, or null. */
    static void file(String url, File to, String sha, Progress p) throws IOException {
        File part = new File(to.getPath() + ".part"), mark = new File(to.getPath() + ".mark");
        for (int tries = 0; ; tries++) try {
            String same = read(mark);
            long had = same == null ? 0 : part.length(); // one that may have changed since then begins anew
            HttpURLConnection c = open(url, "GET", had, same);
            try {
                int code = c.getResponseCode();
                if (code == 416 && had > 0) {
                    part.delete();
                    throw new IOException("begins anew");
                }
                if (code != 200 && code != 206) {
                    tries = code < 500 ? TRIES : tries;
                    throw new IOException("HTTP " + code);
                }
                boolean on = code == 206;
                if (!on) write(mark, c.getHeaderField("ETag") != null && !c.getHeaderField("ETag").startsWith("W/") ? c.getHeaderField("ETag") : c.getHeaderField("Last-Modified"));
                long sum = on ? had : 0, length = length(c), all = length < 0 ? 0 : sum + length;
                byte[] b = new byte[1 << 16];
                try (InputStream in = c.getInputStream(); OutputStream out = new FileOutputStream(part, on)) {
                    for (int n; (n = in.read(b)) > 0; ) {
                        out.write(b, 0, n);
                        sum += n;
                        if (p != null && !p.go(sum, all)) throw new Stopped();
                    }
                }
                if (all > 0 && sum != all) throw new IOException("broke off");
            } finally {
                c.disconnect();
            }
            break;
        } catch (Stopped e) {
            throw e;
        } catch (IOException e) {
            if (tries >= TRIES) throw e;
        }
        mark.delete();
        if (sha != null && !sha.isEmpty() && !sha.equalsIgnoreCase(sum(part))) {
            part.delete();
            throw new IOException("not the file that was promised");
        }
        if (to.exists() && !to.delete() || !part.renameTo(to)) throw new IOException("cannot write " + to.getName());
    }

    /** Which version of a file the part of it is from. */
    private static String read(File f) {
        try (java.io.BufferedReader in = new java.io.BufferedReader(new java.io.FileReader(f))) {
            return in.readLine();
        } catch (IOException e) {
            return null;
        }
    }

    private static void write(File f, String s) throws IOException {
        f.delete();
        if (s != null) try (java.io.FileWriter out = new java.io.FileWriter(f)) { out.write(s); }
    }

    /** The user has had enough of it. */
    static final class Stopped extends IOException { Stopped() { super("stopped"); } }

    static String sum(File f) throws IOException {
        try (InputStream in = new BufferedInputStream(new FileInputStream(f), 1 << 16)) {
            MessageDigest d = MessageDigest.getInstance("SHA-256");
            byte[] b = new byte[1 << 16];
            for (int n; (n = in.read(b)) > 0; ) d.update(b, 0, n);
            StringBuilder out = new StringBuilder();
            for (byte x : d.digest()) out.append(String.format(java.util.Locale.ROOT, "%02x", x));
            return out.toString();
        } catch (NoSuchAlgorithmException e) {
            throw new IOException(e);
        }
    }

    /** So many bytes are to come, or -1. Android 6 knows the long form of this only from the header itself. */
    private static long length(HttpURLConnection c) {
        try {
            return Long.parseLong(c.getHeaderField("Content-Length"));
        } catch (NumberFormatException e) {
            return -1;
        }
    }
}
