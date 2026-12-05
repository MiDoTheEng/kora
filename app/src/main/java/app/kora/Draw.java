package app.kora;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.text.Layout;
import android.text.StaticLayout;
import android.text.TextPaint;

import java.util.HashMap;
import java.util.Random;

/** Drawing helpers shared by the three scenes: Arabic text, jerseys, pills, confetti, easing. */
final class Draw {
    static final int W = 1080, H = 1920;

    final Typeface head, body, num;
    private final HashMap<String, Entry> cache = new HashMap<>();

    private static final class Entry {
        TextPaint paint;
        StaticLayout layout;
    }

    Draw(Context c) {
        head = font(c, "ReemKufi.ttf", Typeface.DEFAULT_BOLD);
        body = font(c, "ElMessiri.ttf", Typeface.DEFAULT);
        Typeface n = Typeface.create("sans-serif-black", Typeface.NORMAL);
        num = n == null ? Typeface.DEFAULT_BOLD : n;
    }

    static Typeface font(Context c, String name, Typeface def) {
        try { return Typeface.createFromAsset(c.getAssets(), "fonts/" + name); } catch (Exception e) { return def; }
    }

    // ------------------------------------------------------------------ text

    /**
     * Draws wrapped, centred (or aligned) text; returns its height.
     * @param x centre of the text block
     */
    float text(Canvas c, String s, float x, float top, int width, float size, Typeface tf, int color, float alpha,
               boolean shadow, Layout.Alignment align) {
        if (s == null || s.isEmpty() || alpha <= 0.003f) return 0;
        String key = s + '\u0001' + (int) size + '\u0001' + width + '\u0001' + System.identityHashCode(tf)
                + '\u0001' + shadow + '\u0001' + align;
        Entry e = cache.get(key);
        if (e == null) {
            if (cache.size() > 400) cache.clear();
            e = new Entry();
            e.paint = new TextPaint(Paint.ANTI_ALIAS_FLAG);
            e.paint.setTypeface(tf);
            e.paint.setTextSize(size);
            if (shadow) e.paint.setShadowLayer(size * 0.12f, 0, size * 0.05f, 0xCC000000);
            e.layout = StaticLayout.Builder.obtain(s, 0, s.length(), e.paint, Math.max(10, width))
                    .setAlignment(align).setIncludePad(false).setLineSpacing(0, 1.05f).build();
            cache.put(key, e);
        }
        e.paint.setColor(color);
        e.paint.setAlpha(Math.round(Color.alpha(color) * Math.max(0, Math.min(1, alpha))));
        c.save();
        c.translate(x - width / 2f, top);
        e.layout.draw(c);
        c.restore();
        return e.layout.getHeight();
    }

    float text(Canvas c, String s, float x, float top, int width, float size, Typeface tf, int color, float alpha) {
        return text(c, s, x, top, width, size, tf, color, alpha, true, Layout.Alignment.ALIGN_CENTER);
    }

    /** Height a text block would take, without drawing it. */
    private final HashMap<String, Float> measured = new HashMap<>();

    float measure(String s, int width, float size, Typeface tf) {
        if (s == null || s.isEmpty()) return 0;
        String key = s + '\u0001' + (int) size + '\u0001' + width + '\u0001' + System.identityHashCode(tf);
        Float got = measured.get(key);
        if (got != null) return got;
        if (measured.size() > 2000) measured.clear();
        TextPaint p = new TextPaint(Paint.ANTI_ALIAS_FLAG);
        p.setTypeface(tf);
        p.setTextSize(size);
        float h = StaticLayout.Builder.obtain(s, 0, s.length(), p, Math.max(10, width)).setIncludePad(false)
                .setLineSpacing(0, 1.05f).build().getHeight();
        measured.put(key, h);
        return h;
    }

    /** Largest size (≤ max) at which the text fits in `lines` lines of `width`. */
    float fit(String s, int width, float max, float min, Typeface tf, int lines) {
        float size = max;
        while (size > min && measure(s, width, size, tf) > size * 1.25f * lines) size -= 4;
        return size;
    }

    /** Single-line text centred at (x, baseline). */
    static void line(Canvas c, Paint p, String s, float x, float y) {
        p.setTextAlign(Paint.Align.CENTER);
        c.drawText(s, x, y, p);
    }

    // ------------------------------------------------------------------ shapes

    static void pill(Canvas c, Paint p, float cx, float cy, float w, float h, int color) {
        p.setStyle(Paint.Style.FILL);
        p.setColor(color);
        c.drawRoundRect(new RectF(cx - w / 2, cy - h / 2, cx + w / 2, cy + h / 2), h / 2, h / 2, p);
    }

    static void round(Canvas c, Paint p, RectF r, float rad, int color) {
        p.setStyle(Paint.Style.FILL);
        p.setColor(color);
        c.drawRoundRect(r, rad, rad, p);
    }

    /** A football shirt with a number — our own "player card", no faces or logos. */
    void jersey(Canvas c, Paint p, float cx, float cy, float s, int color, int color2, String number, float alpha) {
        Path path = new Path();
        float[] pts = {-0.17f, -0.5f, -0.5f, -0.4f, -0.74f, -0.06f, -0.55f, 0.07f, -0.42f, -0.08f,
                -0.42f, 0.5f, 0.42f, 0.5f, 0.42f, -0.08f, 0.55f, 0.07f, 0.74f, -0.06f, 0.5f, -0.4f, 0.17f, -0.5f};
        path.moveTo(cx + pts[0] * s, cy + pts[1] * s);
        for (int i = 2; i < pts.length; i += 2) path.lineTo(cx + pts[i] * s, cy + pts[i + 1] * s);
        path.quadTo(cx, cy - 0.3f * s, cx + pts[0] * s, cy + pts[1] * s);
        path.close();
        int a = Math.round(255 * Math.max(0, Math.min(1, alpha)));
        p.setStyle(Paint.Style.FILL);
        p.setColor(color);
        p.setAlpha(a);
        p.setShadowLayer(s * 0.06f, 0, s * 0.03f, 0x88000000);
        c.drawPath(path, p);
        p.clearShadowLayer();
        // shading
        p.setColor(0x22000000);
        p.setAlpha(Math.round(0x22 * alpha));
        c.drawRect(cx + 0.18f * s, cy - 0.3f * s, cx + 0.42f * s, cy + 0.5f * s, p);
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(s * 0.035f);
        p.setColor(color2);
        p.setAlpha(a);
        c.drawPath(path, p);
        p.setStyle(Paint.Style.FILL);
        if (number != null && !number.isEmpty()) {
            p.setTypeface(num);
            p.setTextSize(s * (number.length() > 2 ? 0.34f : 0.46f));
            p.setColor(color2);
            p.setAlpha(a);
            line(c, p, number, cx, cy + 0.27f * s);
        }
    }

    // ------------------------------------------------------------------ colour

    static int parse(String s, int def) {
        try {
            if (s == null) return def;
            s = s.trim();
            if (!s.startsWith("#")) s = "#" + s;
            return Color.parseColor(s) | 0xFF000000;
        } catch (Exception e) { return def; }
    }

    static double dist(int a, int b) {
        double dr = Color.red(a) - Color.red(b), dg = Color.green(a) - Color.green(b), db = Color.blue(a) - Color.blue(b);
        return Math.sqrt(dr * dr * 0.3 + dg * dg * 0.59 + db * db * 0.11);
    }

    static double lum(int c) { return (0.299 * Color.red(c) + 0.587 * Color.green(c) + 0.114 * Color.blue(c)) / 255.0; }

    /** A readable colour to put on top of `bg`. */
    static int on(int bg, int prefer) {
        if (dist(bg, prefer) > 110) return prefer;
        return lum(bg) > 0.6 ? 0xFF111111 : 0xFFFFFFFF;
    }

    static int mix(int a, int b, float t) {
        t = Math.max(0, Math.min(1, t));
        return Color.argb(Math.round(Color.alpha(a) + (Color.alpha(b) - Color.alpha(a)) * t),
                Math.round(Color.red(a) + (Color.red(b) - Color.red(a)) * t),
                Math.round(Color.green(a) + (Color.green(b) - Color.green(a)) * t),
                Math.round(Color.blue(a) + (Color.blue(b) - Color.blue(a)) * t));
    }

    static int alpha(int c, float a) {
        return (c & 0x00FFFFFF) | (Math.round(Color.alpha(c) * Math.max(0, Math.min(1, a))) << 24);
    }

    // ------------------------------------------------------------------ motion

    static float clamp(double v) { return (float) Math.max(0, Math.min(1, v)); }

    static float outCubic(double v) { float x = clamp(v); return 1 - (1 - x) * (1 - x) * (1 - x); }

    static float inOut(double v) { float x = clamp(v); return x * x * (3 - 2 * x); }

    static float outBack(double v) {
        float x = clamp(v);
        float c1 = 1.70158f, c3 = c1 + 1;
        return 1 + c3 * (x - 1) * (x - 1) * (x - 1) + c1 * (x - 1) * (x - 1);
    }

    /** 0→1 over [a, b] seconds. */
    static float prog(double t, double a, double b) { return clamp((t - a) / Math.max(1e-3, b - a)); }

    /** Fade in over `in` seconds after a, fade out over `out` before b. */
    static float window(double t, double a, double b, double in, double out) {
        return Math.min(prog(t, a, a + in), 1 - prog(t, b - out, b));
    }

    /** Confetti burst, drawn from the time since it started (stateless, so frames never drift). */
    static void confetti(Canvas c, Paint p, double since, long seed, int[] colors, int count, float originY) {
        if (since < 0 || since > 4.5) return;
        Random r = new Random(seed);
        p.setStyle(Paint.Style.FILL);
        for (int i = 0; i < count; i++) {
            float x0 = W * (0.15f + 0.7f * r.nextFloat());
            float vx = (r.nextFloat() - 0.5f) * 900;
            float vy = -900 - r.nextFloat() * 1300;
            float rot0 = r.nextFloat() * 360, vr = (r.nextFloat() - 0.5f) * 900;
            float w = 14 + r.nextFloat() * 16, h = 8 + r.nextFloat() * 10;
            int col = colors[i % colors.length];
            float t = (float) since;
            float x = x0 + vx * t;
            float y = originY + vy * t + 0.5f * 1700 * t * t;
            if (y > H + 40) continue;
            p.setColor(col);
            p.setAlpha(Math.round(255 * (1 - prog(since, 3.2, 4.5))));
            c.save();
            c.translate(x, y);
            c.rotate(rot0 + vr * t);
            c.scale(1, (float) Math.abs(Math.cos(t * (3 + i % 5))) + 0.15f);
            c.drawRect(-w / 2, -h / 2, w / 2, h / 2, p);
            c.restore();
        }
    }
}
