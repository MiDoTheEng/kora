package app.kora;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.RadialGradient;
import android.graphics.RectF;
import android.graphics.Shader;
import android.text.Layout;

import java.util.Random;

/** Base for the three kinds of Short. Each video gets its own random look (colours, background, motion). */
abstract class Scene {
    static final int W = Draw.W, H = Draw.H;
    static final int[] ACCENTS = {0xFFB6F23C, 0xFF3CE0F2, 0xFFFFC83D, 0xFFFF3D7F, 0xFFFF7A1A, 0xFF8C6BFF, 0xFF2CF59B};
    static final int[][] BGS = {
            {0xFF07110C, 0xFF0E2A1B}, {0xFF070B16, 0xFF15204A}, {0xFF120712, 0xFF3A0F2E},
            {0xFF0B0B0B, 0xFF262626}, {0xFF061418, 0xFF0F3A44}, {0xFF140C04, 0xFF3D2408}};

    final Context ctx;
    final Script s;
    final Draw d;
    final String handle;
    final long seed;
    final int accent, bg0, bg1, bgStyle;
    final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
    double total;

    Scene(Context ctx, Script s, Draw d, String handle, long seed) {
        this.ctx = ctx;
        this.s = s;
        this.d = d;
        this.handle = handle == null ? "" : handle.trim();
        this.seed = seed;
        Random r = new Random(seed);
        accent = ACCENTS[r.nextInt(ACCENTS.length)];
        int[] bg = BGS[r.nextInt(BGS.length)];
        bg0 = bg[0];
        bg1 = bg[1];
        bgStyle = r.nextInt(3);
    }

    /** Called once the Producer has timed every beat. */
    void timed(double total) { this.total = total; }

    abstract void draw(Canvas c, double t);

    // ------------------------------------------------------------------ shared pieces

    int beatAt(double t) {
        for (int i = s.beats.size() - 1; i >= 0; i--) if (t >= s.beats.get(i).start) return i;
        return 0;
    }

    Script.Beat beat(int i) { return s.beats.get(Math.max(0, Math.min(s.beats.size() - 1, i))); }

    /** Animated background for the infographic and quiz scenes. */
    void background(Canvas c, double t) {
        p.setShader(new LinearGradient(0, 0, 0, H, bg1, bg0, Shader.TileMode.CLAMP));
        c.drawRect(0, 0, W, H, p);
        p.setShader(null);
        Random r = new Random(seed + 5);
        if (bgStyle == 0) {          // moving diagonal stripes
            p.setColor(Draw.alpha(accent, 0.06f));
            float off = (float) ((t * 60) % 160);
            c.save();
            c.rotate(-20, W / 2f, H / 2f);
            for (float x = -1400 + off; x < 2400; x += 160) c.drawRect(x, -800, x + 60, H + 800, p);
            c.restore();
        } else if (bgStyle == 1) {   // floating light orbs
            for (int i = 0; i < 9; i++) {
                float x = W * r.nextFloat(), y = H * r.nextFloat(), rad = 120 + 260 * r.nextFloat();
                float dx = (float) Math.sin(t * (0.2 + 0.1 * i) + i) * 60, dy = (float) Math.cos(t * (0.15 + 0.07 * i) + i) * 80;
                p.setShader(new RadialGradient(x + dx, y + dy, rad, Draw.alpha(accent, 0.16f), 0, Shader.TileMode.CLAMP));
                c.drawCircle(x + dx, y + dy, rad, p);
            }
            p.setShader(null);
        } else {                     // pitch-line pattern drifting slowly
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeWidth(4);
            p.setColor(Draw.alpha(0xFFFFFFFF, 0.06f));
            float y0 = (float) ((t * 25) % 300);
            for (float y = -300 + y0; y < H + 300; y += 600) {
                c.drawCircle(W / 2f, y, 160, p);
                c.drawLine(0, y, W, y, p);
                c.drawRect(W / 2f - 300, y + 150, W / 2f + 300, y + 300, p);
            }
            p.setStyle(Paint.Style.FILL);
        }
        // vignette
        p.setShader(new RadialGradient(W / 2f, H * 0.45f, H * 0.75f, 0, 0xAA000000, Shader.TileMode.CLAMP));
        c.drawRect(0, 0, W, H, p);
        p.setShader(null);
    }

    /** What is being said, in a band that YouTube's buttons don't cover. */
    void subtitle(Canvas c, double t) {
        int i = beatAt(t);
        Script.Beat b = beat(i);
        if (b.say.isEmpty() || t > b.voiceEnd + 0.35 || t < b.voiceStart - 0.15) return;
        float a = Draw.window(t, b.voiceStart - 0.15, b.voiceEnd + 0.35, 0.15, 0.25);
        int width = 820;
        float size = d.fit(b.say, width - 60, 50, 36, d.body, 2);
        float h = d.measure(b.say, width - 60, size, d.body);
        float top = 1390;
        p.setStyle(Paint.Style.FILL);
        p.setColor(Draw.alpha(0xD9000000, a));
        RectF r = new RectF(W / 2f - width / 2f, top - 22, W / 2f + width / 2f, top + h + 22);
        c.drawRoundRect(r, 28, 28, p);
        p.setColor(Draw.alpha(accent, a));
        c.drawRoundRect(new RectF(r.right - 12, r.top + 18, r.right - 4, r.bottom - 18), 4, 4, p);
        d.text(c, b.say, W / 2f, top, width - 60, size, d.body, 0xFFFFFFFF, a, false, Layout.Alignment.ALIGN_CENTER);
    }

    void watermark(Canvas c, float y) {
        if (handle.isEmpty()) return;
        String h = handle.startsWith("@") ? handle : "@" + handle;
        p.setTypeface(d.num);
        p.setTextSize(30);
        p.setColor(0x99FFFFFF);
        Draw.line(c, p, h, W / 2f, y);
    }

    /** Closing card shared by all scenes. */
    void outro(Canvas c, double t, Script.Beat b, String question) {
        float a = Draw.outCubic(Draw.prog(t, b.start, b.start + 0.5));
        p.setStyle(Paint.Style.FILL);
        p.setColor(Draw.alpha(0xE6000000, a));
        c.drawRect(0, 0, W, H, p);
        float y = 560 + 60 * (1 - a);
        d.text(c, "شاركنا رأيك", W / 2f, y, 900, 46, d.body, accent, a);
        float qs = d.fit(question, 880, 84, 54, d.head, 3);
        float h = d.text(c, question, W / 2f, y + 90, 880, qs, d.head, 0xFFFFFFFF, a);
        // pulsing arrow towards the comments button
        float pulse = (float) (0.5 + 0.5 * Math.sin(t * 6));
        p.setColor(Draw.alpha(accent, a * (0.6f + 0.4f * pulse)));
        float ay = y + 140 + h + 20 * pulse;
        android.graphics.Path ar = new android.graphics.Path();
        ar.moveTo(W / 2f - 50, ay);
        ar.lineTo(W / 2f + 50, ay);
        ar.lineTo(W / 2f, ay + 60);
        ar.close();
        c.drawPath(ar, p);
        d.text(c, "اكتب في الكومنتات", W / 2f, ay + 90, 900, 44, d.body, 0xFFFFFFFF, a * 0.9f);
        watermark(c, ay + 230);
    }
}
