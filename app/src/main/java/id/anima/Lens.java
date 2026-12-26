package id.anima;

import android.annotation.TargetApi;
import android.graphics.Canvas;
import android.graphics.Outline;
import android.graphics.RectF;
import android.graphics.RenderEffect;
import android.graphics.RenderNode;
import android.graphics.RuntimeShader;
import android.view.TextureView;

/**
 * Glass for Android 13 and newer: a small program on the graphics chip blurs the map itself behind each card, in every picture that the map draws and
 * without reading it back. The blur grows from the upper edge of a card to the lower one, and at its rim the map bends as behind the edge of a pane.
 * On older versions, or where this one fails, Glass does it as before.
 */
@TargetApi(33)
final class Lens implements Haze {
    /** Pixels around a card that its blur looks at, too. */
    private static final int AROUND = 40;

    private static final String CARD = ""
            + "uniform shader map; uniform float2 from; uniform float2 size; uniform float corner; uniform float rim; uniform float first; uniform float last; uniform float vivid; uniform float tinted;"
            + "uniform float3 land; uniform float3 tint;"
            + "float box(float2 p, float2 b, float r) { float2 q = abs(p) - b + r; return min(max(q.x, q.y), 0.0) + length(max(q, 0.0)) - r; }"
            + "half4 main(float2 at) {"
            + "  float2 p = at - from, m = size * 0.5, c = p - m;"
            + "  float d = box(c, m, corner), e = clamp(1.0 + d / rim, 0.0, 1.0);"
            + "  float2 way = normalize(float2(box(c + float2(1, 0), m, corner) - box(c - float2(1, 0), m, corner), box(c + float2(0, 1), m, corner) - box(c - float2(0, 1), m, corner)) + 1e-4);"
            + "  float2 q = at - way * e * e * rim * 0.9;"
            + "  float r = mix(first, last, smoothstep(0.0, 1.0, p.y / size.y)), turn = fract(sin(dot(at, float2(12.9898, 78.233))) * 43758.5453) * 6.2832;"
            + "  float3 all = float3(0);"
            + "  for (int i = 0; i < 24; i++) { float k = (float(i) + 0.5) / 24.0, a = float(i) * 2.39996 + turn; all += float3(map.eval(q + r * sqrt(k) * float2(cos(a), sin(a))).rgb); }"
            + "  float3 v = land + (all / 24.0 - land) * vivid;"
            + "  return half4(half3(clamp(mix(v, tint, tinted), 0.0, 1.0)), 1);"
            + "}";

    private static final String MELT = ""
            + "uniform shader map; uniform float2 from; uniform float2 size; uniform float last;"
            + "half4 main(float2 at) {"
            + "  float r = last * smoothstep(0.0, 1.0, (at.y - from.y) / size.y), turn = fract(sin(dot(at, float2(12.9898, 78.233))) * 43758.5453) * 6.2832;"
            + "  float3 all = float3(0);"
            + "  for (int i = 0; i < 24; i++) { float k = (float(i) + 0.5) / 24.0, a = float(i) * 2.39996 + turn; all += float3(map.eval(at + r * sqrt(k) * float2(cos(a), sin(a))).rgb); }"
            + "  return half4(half3(clamp(all / 24.0, 0.0, 1.0)), 1);"
            + "}";

    private final TextureView map;
    /** One card. A view that is not drawn anew still shows the ones it has used, so each view has its own. */
    private static final class Pane {
        final RenderNode card = new RenderNode("card"), behind = new RenderNode("map");
        final RuntimeShader program = new RuntimeShader(CARD);
    }

    private final Outline outline = new Outline();
    private final java.util.Map<Object, java.util.List<Pane>> all = new java.util.WeakHashMap<>();
    private java.util.List<Pane> panes = new java.util.ArrayList<>();
    private int next;

    Lens(TextureView map) {
        this.map = map;
        panes.add(new Pane()); // tells at once whether this chip can do it
    }

    @Override public void begin(Object view) {
        next = 0;
        panes = all.get(view);
        if (panes == null) all.put(view, panes = new java.util.ArrayList<>());
    }

    private final RenderNode melt = new RenderNode("foot"), under = new RenderNode("map");
    private RuntimeShader melts;

    @Override public void melt(Canvas c, RectF at, boolean night, float alpha, float x, float y, float w, float h) {
        int wide = Math.round(w * map.getWidth()), high = Math.round(h * map.getHeight());
        if (wide < 2 || high < 2) return;
        if (melts == null) melts = new RuntimeShader(MELT);
        melts.setFloatUniform("from", AROUND, AROUND);
        melts.setFloatUniform("size", wide, high);
        melts.setFloatUniform("last", 34 * wide / at.width());
        under.setPosition(0, 0, wide + 2 * AROUND, high + 2 * AROUND);
        under.setRenderEffect(RenderEffect.createRuntimeShaderEffect(melts, "map"));
        Canvas to = under.beginRecording();
        try {
            to.drawColor(night ? 0xff0c0d10 : 0xffe4e6e8);
            to.translate(AROUND - x * map.getWidth(), AROUND - y * map.getHeight());
            map.draw(to);
        } finally {
            under.endRecording();
        }
        melt.setPosition(0, 0, wide, high);
        melt.setClipToBounds(true);
        melt.setAlpha(alpha);
        to = melt.beginRecording();
        try {
            to.translate(-AROUND, -AROUND);
            to.drawRenderNode(under);
        } finally {
            melt.endRecording();
        }
        c.save();
        c.translate(at.left, at.top);
        c.scale(at.width() / wide, at.height() / high);
        c.drawRenderNode(melt);
        c.restore();
    }

    @Override public void plate(Canvas c, RectF at, boolean night, float alpha, float x, float y, float w, float h) {
        int wide = Math.round(w * map.getWidth()), high = Math.round(h * map.getHeight());
        if (wide < 2 || high < 2 || alpha <= 0) return;
        if (next == panes.size()) panes.add(new Pane());
        Pane pane = panes.get(next++);
        float k = wide / at.width();
        RuntimeShader s = pane.program;
        s.setFloatUniform("from", AROUND, AROUND);
        s.setFloatUniform("size", wide, high);
        s.setFloatUniform("corner", Theme.ROUND * k);
        s.setFloatUniform("rim", 12 * k);
        s.setFloatUniform("first", 10 * k);
        s.setFloatUniform("last", 30 * k);
        s.setFloatUniform("vivid", Glass.VIVID);
        s.setFloatUniform("tinted", Glass.TINT);
        if (night) {
            s.setFloatUniform("land", 0x0c / 255f, 0x0d / 255f, 0x10 / 255f);
            s.setFloatUniform("tint", 0x1c / 255f, 0x1f / 255f, 0x26 / 255f);
        } else {
            s.setFloatUniform("land", 0xe4 / 255f, 0xe6 / 255f, 0xe8 / 255f);
            s.setFloatUniform("tint", 1, 1, 1);
        }
        RenderNode b = pane.behind, card = pane.card;
        b.setPosition(0, 0, wide + 2 * AROUND, high + 2 * AROUND);
        b.setRenderEffect(RenderEffect.createRuntimeShaderEffect(s, "map"));
        Canvas to = b.beginRecording();
        try {
            to.drawColor(night ? 0xff0c0d10 : 0xffe4e6e8); // where the picture does not reach
            to.translate(AROUND - x * map.getWidth(), AROUND - y * map.getHeight());
            map.draw(to);
        } finally {
            b.endRecording();
        }
        card.setPosition(0, 0, wide, high);
        outline.setRoundRect(0, 0, wide, high, Theme.ROUND * k);
        card.setOutline(outline);
        card.setClipToOutline(true);
        card.setAlpha(alpha);
        to = card.beginRecording();
        try {
            to.translate(-AROUND, -AROUND);
            to.drawRenderNode(b);
        } finally {
            card.endRecording();
        }
        c.save();
        c.translate(at.left, at.top);
        c.scale(1 / k, at.height() / high);
        c.drawRenderNode(card);
        c.restore();
    }
}
