package id.anima;

import android.annotation.SuppressLint;
import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.BitmapShader;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Rect;
import android.graphics.Shader;
import android.media.MediaDescription;
import android.media.session.MediaSession;

import java.util.List;
import java.util.Locale;

/**
 * What plays, large: the picture, the title, a line to go to another place in it, the keys and how loud, one below the other or beside the
 * picture. Which player it comes from stands at the top; the other players and what comes next are opened from there. Behind it all lie the
 * colours of the picture, far out of focus.
 */
@SuppressLint("ViewConstructor")
final class MusicRoom extends Room {
    private static final float HEAD = 48, TITLE = 84, BAR = 50, KEYS = 92, VOLUME = 50, ITEM = 70, PLAYER = 70, ART = 14, CARD = 14;
    /** The picture made so small that stretched out it is only patches of colour, and the veil over them. */
    private Bitmap washOf, wash;
    private final Paint haze = new Paint(Paint.FILTER_BITMAP_FLAG), veil = new Paint();
    private float veilHigh;
    private int veilGround;
    private Bitmap of;
    private BitmapShader shader;
    private final Paint cover = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
    private final Matrix fits = new Matrix();
    private final Rect src = new Rect();
    private final Path path = new Path();
    private final Paint stroke = new Paint(Paint.ANTI_ALIAS_FLAG);
    /** The margins: as much air as there is room for. */
    private float pad = PAD;
    /** Where a finger on the line wants to go, or -1. */
    private float wanted = -1;
    /** What comes next is shown; the list of players lies over all. */
    private boolean coming, picking;

    MusicRoom(Context c, Theme theme, Host host) {
        super(c, theme, host);
        stroke.setStyle(Paint.Style.STROKE);
        stroke.setStrokeCap(Paint.Cap.ROUND);
        stroke.setStrokeJoin(Paint.Join.ROUND);
    }

    @Override boolean back() {
        if (!coming && !picking) return false;
        if (picking) picking = false;
        else coming = false;
        scroll = 0;
        invalidate();
        return true;
    }

    @Override protected void paint(Canvas c, float w, float h) {
        CarState s = host.state();
        Media m = host.media();
        pad = Mat.clamp(w * .045f, PAD, 44);
        List<Media.Source> all = m.sources;
        List<MediaSession.QueueItem> queue = m.queue;
        most = 0;
        if (s.title == null && s.artist == null) {
            coming = picking = false;
            nothing(c, all, w, h);
            return;
        }
        if (s.art != null) wash(c, s.art, w, h);
        if (queue.isEmpty()) coming = false;
        float top = pad + HEAD, bottom = h - pad + 6;
        if (coming && w > 860) { // beside the rest
            float side = Math.min(420, w * .38f);
            queue(c, m, queue, w - side - 8, w - pad, top + 4, bottom);
            player(c, s, m, w - side, top, h);
        } else if (coming) queue(c, m, queue, pad, w - pad, top + 4, bottom);
        else player(c, s, m, w, top, h);
        header(c, m, all, !queue.isEmpty(), w);
        if (picking) players(c, all, m.player(), w, h);
    }

    /** Where it comes from, at the left, and the key to what comes next, at the right. */
    private void header(Canvas c, Media m, List<Media.Source> all, boolean queue, float w) {
        float t = pad - 8, mid = t + HEAD / 2;
        if (!all.isEmpty()) {
            Media.Source now = null;
            for (Media.Source s : all) if (s.packageName.equals(m.player())) now = s;
            type(18, true, theme.ink, Paint.Align.LEFT);
            String name = fit(now == null ? Lang.t("Pemutar") : now.name, Math.min(220, w * .4f));
            float l = pad, right = l + 52 + text.measureText(name) + 36;
            boolean down = spot(l, t - 6, right, t + HEAD + 6, () -> {
                picking = true;
                scroll = 0;
            });
            r.set(l, t, right, t + HEAD);
            fill.setColor(Theme.alpha(theme.ink, down ? .22f : .11f));
            c.drawRoundRect(r, ROUND, ROUND, fill);
            if (now == null || now.icon == null) icons.draw(c, Icons.NOTE, l + 27, mid, 22, theme.ink);
            else sign(c, now.icon, l + 27, mid, 33);
            c.drawText(name, l + 50, mid + 6.5f, text);
            chevron(c, right - 20, mid, theme.second);
        }
        if (queue) {
            float x = w - pad - HEAD / 2;
            boolean down = spot(x - 30, t - 6, x + 30, t + HEAD + 6, () -> {
                coming = !coming;
                scroll = 0;
            });
            fill.setColor(coming ? theme.ink : Theme.alpha(theme.ink, down ? .22f : .11f));
            r.set(x - HEAD / 2, t, x + HEAD / 2, t + HEAD);
            c.drawRoundRect(r, ROUND, ROUND, fill);
            icons.draw(c, Icons.QUEUE, x, mid, 25, coming ? theme.night ? 0xff0b0c0f : 0xffffffff : theme.ink);
        }
    }

    /** All players, under the one that is named at the top; a touch beside them puts them away. */
    private void players(Canvas c, List<Media.Source> all, String now, float w, float h) {
        spot(0, 0, w, h, () -> {
            picking = false;
            scroll = 0;
        });
        fill.setColor(theme.night ? 0x70000000 : 0x30000000);
        c.drawRect(0, 0, w, h, fill);
        float l = pad, t = pad - 8 + HEAD + 10, right = l + Math.min(360, w - 2 * l), b = Math.min(h - pad, t + all.size() * PLAYER);
        spot(l, t, right, b, () -> { });
        r.set(l, t, right, b);
        fill.setColor(Sheet.over(theme.night));
        fill.setShadowLayer(28, 0, 10, 0x60000000);
        c.drawRoundRect(r, CARD, CARD, fill);
        fill.clearShadowLayer();
        list(c, all, now, l, t, right, b);
    }

    /** Players one below the other on a card that is drawn already; the one named now is ticked. */
    private void list(Canvas c, List<Media.Source> all, String now, float l, float t, float right, float b) {
        most = Math.max(0, all.size() * PLAYER - (b - t));
        scroll = Mat.clamp(scroll, 0, most);
        c.save();
        path.reset();
        path.addRoundRect(l, t, right, b, CARD, CARD, Path.Direction.CW);
        c.clipPath(path);
        for (int i = 0; i < all.size(); i++) {
            Media.Source s = all.get(i);
            float y = t + i * PLAYER - scroll, mid = y + PLAYER / 2;
            if (y >= b || y + PLAYER <= t) continue;
            boolean down = spot(l, Math.max(t, y), right, Math.min(b, y + PLAYER), () -> {
                picking = false;
                scroll = 0;
                host.open(new Intent(s.start));
            });
            if (down) {
                fill.setColor(Theme.alpha(theme.ink, .1f));
                c.drawRect(l, y, right, y + PLAYER, fill);
            }
            if (i > 0) {
                fill.setColor(theme.line);
                c.drawRect(l + 70, y, right - 18, y + 1, fill);
            }
            if (s.icon != null) sign(c, s.icon, l + 36, mid, 39);
            type(19, false, theme.ink, Paint.Align.LEFT);
            c.drawText(fit(s.name, right - l - 116), l + 70, mid + 7, text);
            if (s.packageName.equals(now)) tick(c, right - 28, mid);
        }
        c.restore();
    }

    /** An app's sign, so wide, with its middle there. */
    private void sign(Canvas c, Bitmap b, float x, float mid, float wide) {
        float high = wide * b.getHeight() / b.getWidth();
        src.set(0, 0, b.getWidth(), b.getHeight());
        r.set(x - wide / 2, mid - high / 2, x + wide / 2, mid + high / 2);
        c.drawBitmap(b, src, r, image);
    }

    private void chevron(Canvas c, float x, float mid, int color) {
        stroke.setColor(color);
        stroke.setStrokeWidth(2.4f);
        path.reset();
        path.moveTo(x - 6, mid - 3);
        path.lineTo(x, mid + 4);
        path.lineTo(x + 6, mid - 3);
        c.drawPath(path, stroke);
    }

    private void tick(Canvas c, float x, float mid) {
        stroke.setColor(theme.blue);
        stroke.setStrokeWidth(3);
        path.reset();
        path.moveTo(x - 9, mid);
        path.lineTo(x - 3, mid + 6);
        path.lineTo(x + 9, mid - 7);
        c.drawPath(path, stroke);
    }

    private void wash(Canvas c, Bitmap art, float w, float h) {
        if (washOf != art) {
            washOf = art;
            Bitmap small = art; // halved again and again, so that every point of the picture still counts
            while (Math.min(small.getWidth(), small.getHeight()) > 64) small = Bitmap.createScaledBitmap(small, Math.max(1, small.getWidth() / 2), Math.max(1, small.getHeight() / 2), true);
            wash = Blur.soften(small.copy(Bitmap.Config.ARGB_8888, false), Math.max(1, Math.min(small.getWidth(), small.getHeight()) / 6));
        }
        float k = Math.max(w / wash.getWidth(), h / wash.getHeight());
        r.set((w - wash.getWidth() * k) / 2, (h - wash.getHeight() * k) / 2, (w + wash.getWidth() * k) / 2, (h + wash.getHeight() * k) / 2);
        c.drawBitmap(wash, null, r, haze);
        int ground = GuestPainter.ground(theme.night);
        if (veilHigh != h || veilGround != ground) {
            veilHigh = h;
            veilGround = ground;
            veil.setShader(new LinearGradient(0, 0, 0, h, Theme.alpha(ground | 0xff000000, theme.night ? .42f : .68f), Theme.alpha(ground | 0xff000000, theme.night ? .82f : .88f), Shader.TileMode.CLAMP));
        }
        c.drawRect(0, 0, w, h, veil);
    }

    private void player(Canvas c, CarState s, Media m, float w, float top, float h) {
        float bottom = h - pad + 4, room = bottom - top, loud = s.volume >= 0 ? VOLUME : 0, need = TITLE + BAR + KEYS + loud;
        boolean beside = w > 1.25f * room;
        float size, x, end, y;
        if (beside) {
            size = Math.min(room - 30, w * .44f);
            art(c, s.art, pad, top + (room - size) / 2, size);
            x = pad + size + 40;
            end = w - pad;
            y = top + (room - need) / 2 + 34;
        } else {
            size = Math.min(w - 2 * pad - 40, room - need - 26);
            if (size < 120) size = 0;
            float column = Math.min(w - 2 * pad - 8, Math.max(size, 500)), t = top + Math.max(0, (room - need - size - 26) / 2) + 12;
            if (size > 0) art(c, s.art, (w - size) / 2, t, size);
            x = (w - column) / 2;
            end = x + column;
            y = t + size + (size > 0 ? 48 : 30);
        }
        // Below the picture they stand in its middle, beside it at its side.
        Paint.Align align = beside ? Paint.Align.LEFT : Paint.Align.CENTER;
        float centre = beside ? x : (x + end) / 2;
        type(30, true, theme.ink, align);
        text.setLetterSpacing(-.01f);
        c.drawText(fit(s.title, end - x), centre, y, text);
        text.setLetterSpacing(0);
        int soft = Theme.alpha(theme.ink, .62f);
        type(20, false, soft, align);
        String under = s.artist == null ? "" : s.artist;
        if (s.album != null && !s.album.isEmpty() && !s.album.equals(s.artist)) under += under.isEmpty() ? s.album : "  ·  " + s.album;
        c.drawText(fit(under, end - x), centre, y + 32, text);
        y += TITLE - 22;
        float at = s.duration > 0 ? wanted >= 0 ? wanted : s.position / (float) s.duration : -1;
        line(c, x, end, y, at, theme.ink, !m.seeks() ? null : (part, let) -> {
            wanted = let ? -1 : part;
            if (let) m.seek((long) (part * s.duration));
        });
        type(15, false, soft, Paint.Align.LEFT);
        text.setFontFeatureSettings("tnum");
        if (s.duration > 0) {
            c.drawText(time((long) (at * s.duration)), x, y + 29, text);
            text.setTextAlign(Paint.Align.RIGHT);
            c.drawText("-" + time((long) ((1 - at) * s.duration)), end, y + 29, text);
        }
        text.setFontFeatureSettings(null);
        y += BAR + 28;
        // The three keys in the middle, the player's own at the ends.
        float mid = (x + end) / 2, step = Math.min(116, (end - x) / 4);
        key(c, Icons.PREVIOUS, mid - step, y, 42, m::previous);
        key(c, s.playing ? Icons.PAUSE : Icons.PLAY, mid, y, 62, m::toggle);
        key(c, Icons.NEXT, mid + step, y, 42, m::next);
        for (int i = 0; i < m.extras.size(); i++) {
            Media.Extra e = m.extras.get(i);
            float out = 24 + i / 2 * 58, side = i % 2 == 0 ? x + out : end - out;
            if (Math.abs(side - mid) < step + 66) break;
            if (spot(side - 28, y - 30, side + 28, y + 30, () -> m.extra(e))) {
                fill.setColor(Theme.alpha(theme.ink, .12f));
                c.drawCircle(side, y, 28, fill);
            }
            tinted(c, e.icon, side, y, 30);
        }
        if (s.volume < 0) return;
        y += KEYS - 24;
        float part = s.volume / (float) Math.max(1, s.volumeMax);
        icons.volume(c, s.volume == 0 ? 0 : .2f, x + 12, y, 24, soft);
        spot(x - 8, y - 24, x + 34, y + 24, () -> host.volume(-1));
        line(c, x + 46, end - 46, y, part, Theme.alpha(theme.ink, .75f), (to, let) -> host.volume(Math.round(to * s.volumeMax)));
        icons.volume(c, 1, end - 13, y, 24, soft);
    }

    /** A line that can be drawn along, without a knob: it grows under the finger. k below 0: it cannot be told. */
    private void line(Canvas c, float l, float right, float y, float k, int color, Drag drag) {
        boolean down = drag != null && slide(l - ENDS, y - 22, right + ENDS, y + 22, drag);
        float half = down ? 7 : 3.5f;
        r.set(l, y - half, right, y + half);
        fill.setColor(Theme.alpha(theme.ink, .2f));
        c.drawRoundRect(r, half, half, fill);
        if (k < 0) return;
        c.save();
        c.clipRect(l, y - half, Mat.lerp(l, right, Mat.clamp(k, 0, 1)), y + half);
        fill.setColor(color);
        c.drawRoundRect(r, half, half, fill);
        c.restore();
    }

    private void key(Canvas c, int icon, float x, float y, float size, Runnable tap) {
        if (spot(x - 48, y - 44, x + 48, y + 44, tap)) {
            fill.setColor(Theme.alpha(theme.ink, .12f));
            c.drawCircle(x, y, 44, fill);
        }
        icons.draw(c, icon, x, y, size, theme.ink);
    }

    private void tinted(Canvas c, Bitmap b, float x, float y, float size) {
        image.setColorFilter(new android.graphics.PorterDuffColorFilter(theme.second, android.graphics.PorterDuff.Mode.SRC_IN));
        src.set(0, 0, b.getWidth(), b.getHeight());
        r.set(x - size / 2, y - size / 2, x + size / 2, y + size / 2);
        c.drawBitmap(b, src, r, image);
        image.setColorFilter(null);
    }

    private void art(Canvas c, Bitmap b, float l, float t, float size) {
        r.set(l, t, l + size, t + size);
        fill.setColor(field(false));
        fill.setShadowLayer(30, 0, 12, theme.night ? 0x80000000 : 0x33000000);
        c.drawRoundRect(r, ART, ART, fill);
        fill.clearShadowLayer();
        if (b == null) {
            icons.draw(c, Icons.NOTE, l + size / 2, t + size / 2, size * .26f, theme.faint);
            return;
        }
        if (of != b) {
            of = b;
            shader = new BitmapShader(b, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP);
        }
        float k = size / Math.min(b.getWidth(), b.getHeight());
        fits.setScale(k, k);
        fits.postTranslate(l - (b.getWidth() * k - size) / 2, t - (b.getHeight() * k - size) / 2);
        shader.setLocalMatrix(fits);
        cover.setShader(shader);
        c.drawRoundRect(r, ART, ART, cover);
    }

    private void queue(Canvas c, Media m, List<MediaSession.QueueItem> all, float l, float right, float t, float b) {
        fill.setColor(Theme.alpha(theme.night ? 0xff000000 : 0xffffffff, theme.night ? .34f : .5f));
        r.set(l, t, right, b);
        c.drawRoundRect(r, CARD, CARD, fill);
        type(20, true, theme.ink, Paint.Align.LEFT);
        c.drawText(Lang.t("Berikutnya"), l + 22, t + 38, text);
        t += 56;
        b -= 10;
        most = Math.max(0, all.size() * ITEM - (b - t));
        scroll = Mat.clamp(scroll, 0, most);
        c.save();
        c.clipRect(l, t, right, b);
        for (int i = (int) (scroll / ITEM); i < all.size() && t + i * ITEM - scroll < b; i++) {
            MediaSession.QueueItem q = all.get(i);
            MediaDescription d = q.getDescription();
            float y = t + i * ITEM - scroll;
            boolean now = q.getQueueId() == m.playing, down = spot(l + 8, Math.max(t, y), right - 8, Math.min(b, y + ITEM), () -> m.skipTo(q.getQueueId()));
            if (now || down) {
                fill.setColor(Theme.alpha(theme.ink, down ? .16f : .1f));
                r.set(l + 8, y + 2, right - 8, y + ITEM - 2);
                c.drawRoundRect(r, 14, 14, fill);
            }
            float wide = right - l - (now ? 82 : 44);
            type(19, now, theme.ink, Paint.Align.LEFT);
            c.drawText(fit(String.valueOf(d.getTitle()), wide), l + 22, y + 29, text);
            type(16, false, theme.second, Paint.Align.LEFT);
            if (d.getSubtitle() != null) c.drawText(fit(d.getSubtitle().toString(), wide), l + 22, y + 52, text);
            if (now) { // the sign of the one that sounds
                fill.setColor(theme.blue);
                for (int k = 0; k < 3; k++) {
                    float x = right - 42 + k * 7, high = k == 1 ? 20 : k == 0 ? 12 : 15;
                    r.set(x, y + ITEM / 2 + 10 - high, x + 4, y + ITEM / 2 + 10);
                    c.drawRoundRect(r, 2, 2, fill);
                }
            }
        }
        c.restore();
    }

    private void nothing(Canvas c, List<Media.Source> all, float w, float h) {
        float wide = Math.min(480, w - 2 * pad), l = (w - wide) / 2, rows = all.size() * PLAYER, t = Math.max(pad, (h - 214 - rows) / 2 - 10);
        fill.setColor(Theme.alpha(theme.ink, .08f));
        c.drawCircle(w / 2, t + 56, 56, fill);
        icons.draw(c, Icons.NOTE, w / 2, t + 56, 48, theme.second);
        type(30, true, theme.ink, Paint.Align.CENTER);
        c.drawText(Lang.t("Putar musik"), w / 2, t + 154, text);
        type(19, false, theme.second, Paint.Align.CENTER);
        c.drawText(fit(Lang.t(all.isEmpty() ? "Belum ada pemutar musik di head unit ini." : "Pilih pemutar. Lagu yang diputar muncul di sini."), w - 2 * pad), w / 2, t + 186, text);
        if (all.isEmpty()) return;
        float top = t + 214, b = Math.min(h - pad, top + rows);
        r.set(l, top, l + wide, b);
        fill.setColor(field(false));
        c.drawRoundRect(r, CARD, CARD, fill);
        list(c, all, null, l, top, l + wide, b);
    }

    private static String time(long ms) {
        long s = Math.max(0, ms) / 1000;
        return s >= 3600 ? String.format(Locale.ROOT, "%d:%02d:%02d", s / 3600, s / 60 % 60, s % 60) : String.format(Locale.ROOT, "%d:%02d", s / 60, s % 60);
    }
}
