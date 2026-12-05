package app.kora;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.text.Layout;

import org.json.JSONArray;
import org.json.JSONObject;

/** Quiz Shorts: guess the player from his career, multiple choice, or true/false — with a countdown and reveal. */
final class QuizScene extends Scene {
    static final int GREEN = 0xFF2ECC71, RED = 0xFFFF4D4D;
    private static final String[] LETTERS = {"أ", "ب", "ج", "د"};
    private final String type, question;
    private final JSONObject j;
    private final JSONArray clubs, qs;

    QuizScene(Context ctx, Script s, Draw d, String handle, long seed) {
        super(ctx, s, d, handle, seed);
        type = s.sub;
        j = s.data;
        question = j.optString("question", "");
        clubs = j.optJSONArray("clubs") == null ? new JSONArray() : j.optJSONArray("clubs");
        qs = j.optJSONArray("questions") == null ? new JSONArray() : j.optJSONArray("questions");
    }

    @Override
    void draw(Canvas c, double t) {
        background(c, t);
        int bi = beatAt(t);
        Script.Beat b = beat(bi);
        if (b.role.equals("intro")) intro(c, t, b);
        else if (type.equals("career")) career(c, t, bi);
        else choice(c, t, bi);
        if (b.role.equals("outro")) outro(c, t, b, question.isEmpty() ? "جاوبت صح؟ قولنا في الكومنتات" : question);
        else subtitle(c, t);
    }

    private String title() {
        if (type.equals("career")) return "خمّن اللاعب من مسيرته";
        if (type.equals("tf")) return "صح ولا غلط؟";
        return qs.length() + " أسئلة.. هتجاوب كام؟";
    }

    private void intro(Canvas c, double t, Script.Beat b) {
        double since = t - b.start;
        float out = 1 - Draw.prog(t, b.end - 0.3, b.end);
        float u = Draw.outBack(Draw.prog(since, 0, 0.55));
        // spinning question marks
        for (int i = 0; i < 7; i++) {
            double ang = since * (0.6 + i * 0.1) + i;
            float x = W / 2f + (float) Math.cos(ang) * (300 + i * 25), y = 820 + (float) Math.sin(ang * 1.3) * (380 + i * 10);
            p.setTypeface(d.num);
            p.setTextSize(90 + i * 12);
            p.setColor(Draw.alpha(i % 2 == 0 ? accent : 0xFFFFFFFF, 0.18f * out));
            Draw.line(c, p, "?", x, y);
        }
        Draw.pill(c, p, W / 2f, 600, 360 * u, 80, Draw.alpha(accent, out));
        d.text(c, "كويز كورة", W / 2f, 572, 340, 44, d.head, Draw.on(accent, 0xFF111111), out * u, false, Layout.Alignment.ALIGN_CENTER);
        c.save();
        c.scale(0.7f + 0.3f * u, 0.7f + 0.3f * u, W / 2f, 820);
        float sz = d.fit(title(), 940, 104, 64, d.head, 2);
        d.text(c, title(), W / 2f, 700, 940, sz, d.head, 0xFFFFFFFF, out);
        c.restore();
        watermark(c, 1250);
    }

    // ------------------------------------------------------------------ career path

    private void career(Canvas c, double t, int bi) {
        Script.Beat b = beat(bi);
        int col = Draw.parse(j.optString("color"), accent);
        int col2 = Draw.on(col, 0xFFFFFFFF);
        double revealAt = Double.MAX_VALUE, countAt = Double.MAX_VALUE, countEnd = 0, hintAt = Double.MAX_VALUE;
        for (Script.Beat x : s.beats) {
            if (x.role.equals("reveal")) revealAt = x.start;
            if (x.role.equals("count")) { countAt = x.start; countEnd = x.end; }
            if (x.role.equals("hint")) hintAt = x.start;
        }
        boolean revealed = t >= revealAt;
        d.text(c, title(), W / 2f, 170, 900, 50, d.head, accent, 1);
        watermark(c, 140);
        // mystery shirt; flips on the reveal
        float flip = revealed ? (float) Math.cos(Math.PI * Math.min(1, (t - revealAt) / 0.5)) : 1;
        boolean back = revealed && (t - revealAt) > 0.25;
        c.save();
        c.scale(Math.max(0.02f, Math.abs(flip)), 1, W / 2f, 430);
        if (back) d.jersey(c, p, W / 2f, 430, 260, col, col2, String.valueOf(Math.max(0, j.optInt("number"))), 1);
        else d.jersey(c, p, W / 2f, 430, 260, 0xFF2A2F36, 0xFF8A9099, "?", 1);
        c.restore();
        // countdown ring
        if (t >= countAt && t < revealAt) {
            double left = Math.max(0, countEnd - t);
            float frac = (float) (left / Math.max(0.1, countEnd - countAt));
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeWidth(16);
            p.setStrokeCap(Paint.Cap.ROUND);
            p.setColor(0x33FFFFFF);
            RectF r = new RectF(W / 2f - 190, 430 - 190, W / 2f + 190, 430 + 190);
            c.drawArc(r, 0, 360, false, p);
            p.setColor(frac < 0.35 ? RED : accent);
            c.drawArc(r, -90, 360 * frac, false, p);
            p.setStyle(Paint.Style.FILL);
            int sec = (int) Math.ceil(left);
            float pulse = 1 + 0.25f * (float) (1 - (left - Math.floor(left)));
            Draw.pill(c, p, W / 2f + 200, 260, 110 * pulse, 110 * pulse, frac < 0.35 ? RED : accent);
            p.setTypeface(d.num);
            p.setTextSize(64 * pulse);
            p.setColor(0xFF111111);
            Draw.line(c, p, String.valueOf(Math.max(1, sec)), W / 2f + 200, 260 + 22 * pulse);
        }
        if (revealed) {
            float u = Draw.outBack(Draw.prog(t, revealAt + 0.3, revealAt + 0.8));
            String name = j.optString("answer");
            Draw.pill(c, p, W / 2f, 640, Math.min(1000, 140 + name.length() * 44) * u, 110, col);
            d.text(c, name, W / 2f, 604, 940, 62, d.head, col2, u, false, Layout.Alignment.ALIGN_CENTER);
            Draw.confetti(c, p, t - revealAt - 0.3, seed + 7, new int[]{col, col2, accent, 0xFFFFFFFF}, 100, H * 0.5f);
        } else if (t >= hintAt) {
            float u = Draw.outCubic(Draw.prog(t, hintAt, hintAt + 0.4));
            String hint = "تلميح: " + j.optString("hint");
            float hs = d.fit(hint, 860, 40, 30, d.body, 2);
            float hh = d.measure(hint, 860, hs, d.body);
            Draw.round(c, p, new RectF(90, 600, W - 90, 640 + hh), 24, Draw.alpha(0xCC000000, u));
            d.text(c, hint, W / 2f, 620, 860, hs, d.body, accent, u);
        }
        // career timeline
        int n = clubs.length();
        float top = 760, ch = Math.min(96, 600f / Math.max(1, n));
        p.setColor(0x44FFFFFF);
        c.drawRect(W - 132, top + ch / 2, W - 128, top + (n - 0.5f) * ch, p);
        for (int i = 0; i < n; i++) {
            double st = Double.MAX_VALUE;
            for (Script.Beat x : s.beats) if (x.role.equals("clue") && x.ref == i) st = x.start;
            float u = Draw.outCubic(Draw.prog(t, st, st + 0.35));
            if (u <= 0) continue;
            JSONObject o = clubs.optJSONObject(i);
            float y = top + i * ch;
            float dx = (1 - u) * 300;
            boolean last = b.role.equals("clue") && b.ref == i;
            p.setColor(last ? accent : 0xFFFFFFFF);
            c.drawCircle(W - 130, y + ch / 2, last ? 16 : 11, p);
            Draw.round(c, p, new RectF(90 + dx, y + 6, W - 170 + dx, y + ch - 6), 18, Draw.alpha(last ? 0x33FFFFFF : 0x1FFFFFFF, u));
            d.text(c, o.optString("club"), W / 2f + 90 + dx, y + ch * 0.18f, 520, ch * 0.4f, d.head, 0xFFFFFFFF, u, true,
                    Layout.Alignment.ALIGN_NORMAL);
            p.setTypeface(d.num);
            p.setTextSize(ch * 0.3f);
            p.setColor(Draw.alpha(accent, u));
            p.setTextAlign(Paint.Align.LEFT);
            c.drawText(o.optString("years").replace("–", "-"), 120 + dx, y + ch * 0.45f, p);
            int apps = o.optInt("apps", 0), goals = o.optInt("goals", 0);
            if (apps > 0 || goals > 0) {
                p.setTextSize(ch * 0.24f);
                p.setColor(Draw.alpha(0xCCFFFFFF, u));
                c.drawText((apps > 0 ? apps + " M" : "") + (goals > 0 ? "   " + goals + " G" : ""), 120 + dx, y + ch * 0.8f, p);
            }
        }
    }

    // ------------------------------------------------------------------ multiple choice / true-false

    private void choice(Canvas c, double t, int bi) {
        Script.Beat b = beat(bi);
        int qi = b.ref >= 0 ? b.ref : (b.role.equals("outro") ? qs.length() - 1 : 0);
        JSONObject q = qs.optJSONObject(Math.max(0, Math.min(qs.length() - 1, qi)));
        if (q == null) return;
        double qStart = 0, countAt = Double.MAX_VALUE, countEnd = 0, revealAt = Double.MAX_VALUE;
        for (Script.Beat x : s.beats) {
            if (x.ref != qi) continue;
            if (x.role.equals("q")) qStart = x.start;
            if (x.role.equals("count")) { countAt = x.start; countEnd = x.end; }
            if (x.role.equals("reveal")) revealAt = x.start;
        }
        boolean revealed = t >= revealAt;
        float in = Draw.outCubic(Draw.prog(t, qStart, qStart + 0.45));
        // progress
        p.setTypeface(d.num);
        p.setTextSize(36);
        p.setColor(accent);
        Draw.line(c, p, (qi + 1) + " / " + qs.length(), W / 2f, 200);
        for (int i = 0; i < qs.length(); i++) {
            p.setColor(i < qi || (i == qi && revealed) ? accent : 0x44FFFFFF);
            c.drawRoundRect(new RectF(W / 2f - 220 + i * (440f / qs.length()) + 6, 225,
                    W / 2f - 220 + (i + 1) * (440f / qs.length()) - 6, 235), 5, 5, p);
        }
        watermark(c, 140);
        // question card
        String text = type.equals("tf") ? q.optString("statement") : q.optString("q");
        float qsz = d.fit(text, 860, 62, 40, d.head, 4);
        float qh = d.measure(text, 860, qsz, d.head);
        RectF card = new RectF(70, 300 + (1 - in) * 60, W - 70, 300 + (1 - in) * 60 + qh + 100);
        Draw.round(c, p, card, 36, Draw.alpha(0xE6101418, in));
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(4);
        p.setColor(Draw.alpha(accent, in));
        c.drawRoundRect(card, 36, 36, p);
        p.setStyle(Paint.Style.FILL);
        d.text(c, text, W / 2f, card.top + 50, 860, qsz, d.head, 0xFFFFFFFF, in);
        // timer
        if (t >= countAt && !revealed) {
            double left = Math.max(0, countEnd - t);
            float frac = (float) (left / Math.max(0.1, countEnd - countAt));
            float cx = W - 120, cy = card.top - 10;
            p.setColor(0xFF101418);
            c.drawCircle(cx, cy, 62, p);
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeWidth(10);
            p.setColor(frac < 0.35 ? RED : accent);
            c.drawArc(new RectF(cx - 52, cy - 52, cx + 52, cy + 52), -90, 360 * frac, false, p);
            p.setStyle(Paint.Style.FILL);
            p.setTypeface(d.num);
            p.setTextSize(52);
            p.setColor(0xFFFFFFFF);
            Draw.line(c, p, String.valueOf(Math.max(1, (int) Math.ceil(left))), cx, cy + 18);
        }
        float oy = Math.max(card.bottom + 50, 760);
        if (type.equals("tf")) {
            boolean truth = q.optBoolean("true", true);
            String[] lab = {"صح", "غلط"};
            int[] cols = {GREEN, RED};
            for (int i = 0; i < 2; i++) {
                float u = Draw.outBack(Draw.prog(t, qStart + 0.4 + i * 0.15, qStart + 0.8 + i * 0.15));
                boolean right = (i == 0) == truth;
                float al = revealed && !right ? 0.3f : 1f;
                float cx = i == 0 ? W * 0.72f : W * 0.28f;   // صح on the right
                float sc = revealed && right ? 1 + 0.08f * Draw.outBack(Draw.prog(t, revealAt, revealAt + 0.4)) : 1;
                RectF r = new RectF(cx - 200 * sc * u, oy, cx + 200 * sc * u, oy + 300 * sc * u);
                Draw.round(c, p, r, 40, Draw.alpha(cols[i], al * u));
                d.text(c, lab[i], cx, oy + 90 * sc * u, 380, 90 * u, d.head, 0xFFFFFFFF, al * u, false, Layout.Alignment.ALIGN_CENTER);
                if (revealed && right) check(c, cx, oy + 330 * sc, 50, true);
            }
            if (revealed) Draw.confetti(c, p, t - revealAt, seed + qi, new int[]{accent, GREEN, 0xFFFFFFFF}, 60, H * 0.6f);
        } else {
            JSONArray opts = q.optJSONArray("options");
            int correct = q.optInt("correct", 0);
            int n = opts == null ? 0 : Math.min(4, opts.length());
            float oh = Math.min(130, (1330 - oy) / Math.max(1, n) - 18);
            for (int i = 0; i < n; i++) {
                float u = Draw.outCubic(Draw.prog(t, qStart + 0.35 + i * 0.12, qStart + 0.7 + i * 0.12));
                if (u <= 0) continue;
                boolean right = i == correct;
                float y = oy + i * (oh + 18);
                float dx = (1 - u) * (i % 2 == 0 ? 500 : -500);
                int bg = 0x26FFFFFF;
                float al = 1;
                if (revealed) {
                    float rv = Draw.prog(t, revealAt, revealAt + 0.3);
                    if (right) bg = Draw.mix(0x26FFFFFF, GREEN, rv);
                    else al = 1 - 0.6f * rv;
                }
                RectF r = new RectF(90 + dx, y, W - 90 + dx, y + oh);
                Draw.round(c, p, r, oh / 2, Draw.alpha(bg, al));
                Draw.pill(c, p, r.right - oh / 2, y + oh / 2, oh - 24, oh - 24, Draw.alpha(revealed && right ? 0xFFFFFFFF : accent, al));
                d.text(c, LETTERS[i], r.right - oh / 2, y + oh * 0.2f, (int) oh, oh * 0.42f, d.head,
                        revealed && right ? GREEN : 0xFF111111, al, false, Layout.Alignment.ALIGN_CENTER);
                String ot = opts.optString(i);
                float os = d.fit(ot, 700, oh * 0.4f, oh * 0.28f, d.body, 1);
                d.text(c, ot, W / 2f - 40 + dx, y + (oh - os * 1.3f) / 2, 720, os, d.body, 0xFFFFFFFF, al, true,
                        Layout.Alignment.ALIGN_NORMAL);
                if (revealed && right) check(c, r.left + oh / 2, y + oh / 2, oh * 0.3f, false);
            }
            if (revealed) Draw.confetti(c, p, t - revealAt, seed + qi, new int[]{accent, GREEN, 0xFFFFFFFF}, 60, H * 0.6f);
        }
    }

    private void check(Canvas c, float cx, float cy, float s, boolean disc) {
        if (disc) {
            p.setColor(0xFFFFFFFF);
            c.drawCircle(cx, cy, s * 1.2f, p);
        }
        Path pa = new Path();
        pa.moveTo(cx - s * 0.55f, cy);
        pa.lineTo(cx - s * 0.15f, cy + s * 0.45f);
        pa.lineTo(cx + s * 0.6f, cy - s * 0.45f);
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(s * 0.25f);
        p.setStrokeCap(Paint.Cap.ROUND);
        p.setStrokeJoin(Paint.Join.ROUND);
        p.setColor(disc ? GREEN : 0xFFFFFFFF);
        c.drawPath(pa, p);
        p.setStyle(Paint.Style.FILL);
    }
}
