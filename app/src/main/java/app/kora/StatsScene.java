package app.kora;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.RadialGradient;
import android.graphics.RectF;
import android.graphics.Shader;
import android.text.Layout;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.Locale;

/** Animated infographic: a countdown ranking, a head-to-head, or giant numbers. */
final class StatsScene extends Scene {
    private final String kind, headline, subtitle, asOf, unit, question;
    private final JSONArray items, rows;
    private final JSONObject a, b;
    private int outroBeat = -1, hookBeat = 0, verdictBeat = -1;
    private double maxVal = 1;

    StatsScene(Context ctx, Script s, Draw d, String handle, long seed) {
        super(ctx, s, d, handle, seed);
        JSONObject j = s.data;
        kind = s.sub;
        headline = j.optString("headline", "");
        subtitle = j.optString("subtitle", "");
        asOf = j.optString("as_of", "");
        unit = j.optString("unit", "");
        question = j.optString("question", "");
        items = j.optJSONArray("items") == null ? new JSONArray() : j.optJSONArray("items");
        rows = j.optJSONArray("rows") == null ? new JSONArray() : j.optJSONArray("rows");
        a = j.optJSONObject("a") == null ? new JSONObject() : j.optJSONObject("a");
        b = j.optJSONObject("b") == null ? new JSONObject() : j.optJSONObject("b");
        for (int i = 0; i < items.length(); i++) {
            JSONObject o = items.optJSONObject(i);
            if (o != null) maxVal = Math.max(maxVal, o.optDouble("value", 0));
        }
    }

    @Override
    void timed(double total) {
        super.timed(total);
        for (int i = 0; i < s.beats.size(); i++) {
            String r = s.beats.get(i).role;
            if (r.equals("outro")) outroBeat = i;
            if (r.equals("hook")) hookBeat = i;
            if (r.equals("verdict")) verdictBeat = i;
        }
    }

    static String fmt(double v, double ref) {
        boolean whole = Math.abs(ref - Math.rint(ref)) < 1e-6;
        if (whole) return String.format(Locale.US, "%,d", Math.round(v));
        if (Math.abs(ref) < 1) return String.format(Locale.US, "%.2f", v);
        return String.format(Locale.US, "%,.1f", v);
    }

    @Override
    void draw(Canvas c, double t) {
        background(c, t);
        int bi = beatAt(t);
        Script.Beat bt = beat(bi);
        if (bt.role.equals("hook")) hook(c, t, bt);
        else {
            header(c, t);
            if (kind.equals("versus")) versus(c, t, bi);
            else if (kind.equals("numbers")) numbers(c, t, bi);
            else ranking(c, t, bi);
        }
        if (bt.role.equals("outro")) outro(c, t, bt, question.isEmpty() ? "إيه رأيك في الأرقام دي؟" : question);
        else subtitle(c, t);
    }

    private void hook(Canvas c, double t, Script.Beat bt) {
        double since = t - bt.start;
        float u = Draw.outBack(Draw.prog(since, 0, 0.5));
        float out = 1 - Draw.prog(t, bt.end - 0.35, bt.end);
        float al = Math.min(Draw.prog(since, 0, 0.2), out);
        // slam bar
        p.setColor(Draw.alpha(accent, al));
        float bw = W * Draw.outCubic(Draw.prog(since, 0.1, 0.5));
        c.drawRect(W / 2f - bw / 2, 560, W / 2f + bw / 2, 574, p);
        c.save();
        c.translate(W / 2f, 0);
        c.scale(0.6f + 0.4f * u, 0.6f + 0.4f * u, 0, 760);
        float sz = d.fit(headline, 940, 110, 64, d.head, 3);
        float h = d.text(c, headline, 0, 620, 940, sz, d.head, 0xFFFFFFFF, al);
        c.restore();
        d.text(c, subtitle, W / 2f, 660 + h, 900, 48, d.body, accent, al * Draw.prog(since, 0.4, 0.8));
        if (kind.equals("versus")) {
            float v = Draw.outCubic(Draw.prog(since, 0.5, 1.0));
            d.jersey(c, p, W / 2f + 260 + (1 - v) * 400, 1130, 220, col(a), col2(a), numOf(a), al * v);
            d.jersey(c, p, W / 2f - 260 - (1 - v) * 400, 1130, 220, col(b), col2(b), numOf(b), al * v);
            p.setTypeface(d.num);
            p.setTextSize(120 * Draw.outBack(Draw.prog(since, 0.9, 1.3)));
            p.setColor(Draw.alpha(accent, al));
            Draw.line(c, p, "VS", W / 2f, 1175);
        }
    }

    private void header(Canvas c, double t) {
        float al = 1;
        if (outroBeat >= 0 && t >= s.beats.get(outroBeat).start) al = 0.25f;
        p.setColor(Draw.alpha(accent, al));
        c.drawRect(W / 2f - 60, 190, W / 2f + 60, 198, p);
        float sz = d.fit(headline, 940, 64, 44, d.head, 2);
        float h = d.text(c, headline, W / 2f, 215, 940, sz, d.head, 0xFFFFFFFF, al);
        if (!asOf.isEmpty()) d.text(c, asOf, W / 2f, 225 + h, 900, 30, d.body, 0xAAFFFFFF, al);
        watermark(c, 150);
    }

    // ------------------------------------------------------------------ ranking

    private void ranking(Canvas c, double t, int bi) {
        int n = items.length();
        Script.Beat bt = beat(bi);
        int cur = bt.role.equals("item") ? bt.ref : -1;
        // hero card for the current rank
        if (cur >= 0) {
            JSONObject o = items.optJSONObject(cur);
            double since = t - bt.start;
            float in = Draw.outCubic(Draw.prog(since, 0, 0.45));
            float out = 1 - Draw.prog(t, bt.end - 0.25, bt.end);
            float al = Math.min(in, out);
            float dx = (1 - in) * W * 0.6f;
            boolean top = cur == 0;
            RectF r = new RectF(70 + dx, 400, W - 70 + dx, 1010);
            if (top) {
                p.setShader(new RadialGradient(W / 2f, 700, 560, Draw.alpha(0xFFFFD54F, 0.35f * al), 0, Shader.TileMode.CLAMP));
                c.drawRect(0, 300, W, 1100, p);
                p.setShader(null);
            }
            Draw.round(c, p, r, 40, Draw.alpha(0xE6101418, al));
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeWidth(5);
            p.setColor(Draw.alpha(top ? 0xFFFFD54F : accent, al));
            c.drawRoundRect(r, 40, 40, p);
            p.setStyle(Paint.Style.FILL);
            int col = Draw.parse(o.optString("color"), accent);
            int col2 = Draw.on(col, 0xFFFFFFFF);
            // rank badge (right side, Arabic reads from the right)
            p.setTypeface(d.num);
            p.setTextSize(170);
            p.setColor(Draw.alpha(top ? 0xFFFFD54F : accent, al));
            Draw.line(c, p, "#" + (cur + 1), r.right - 170, r.top + 210);
            d.jersey(c, p, r.left + 190, r.top + 170, 210, col, col2, numOf(o), al);
            String name = o.optString("name");
            float ns = d.fit(name, 860, 72, 44, d.head, 1);
            d.text(c, name, W / 2f + dx, r.top + 300, 860, ns, d.head, 0xFFFFFFFF, al);
            d.text(c, o.optString("team"), W / 2f + dx, r.top + 300 + ns * 1.35f, 860, 38, d.body, 0xBBFFFFFF, al);
            double v = o.optDouble("value", 0);
            float cu = Draw.outCubic(Draw.prog(since, 0.25, 1.4));
            p.setTextSize(140);
            p.setColor(Draw.alpha(top ? 0xFFFFD54F : 0xFFFFFFFF, al));
            Draw.line(c, p, fmt(v * cu, v), W / 2f + dx, r.top + 540);
            d.text(c, unit + (o.optString("note").isEmpty() ? "" : "  ·  " + o.optString("note")), W / 2f + dx,
                    r.top + 552, 880, 34, d.body, accent, al);
            if (top) Draw.confetti(c, p, since - 0.9, seed + 9, new int[]{0xFFFFD54F, accent, 0xFFFFFFFF, col}, 90, H * 0.6f);
        }
        // leaderboard of revealed ranks
        float y0 = 1060, rowH = Math.min(62, 290f / Math.max(1, n));
        for (int i = 0; i < n; i++) {
            int beatIdx = -1;
            for (int k = 0; k < s.beats.size(); k++)
                if (s.beats.get(k).role.equals("item") && s.beats.get(k).ref == i) beatIdx = k;
            if (beatIdx < 0) continue;
            double st = s.beats.get(beatIdx).start + 0.4;
            float u = Draw.outCubic(Draw.prog(t, st, st + 0.6));
            if (u <= 0) continue;
            JSONObject o = items.optJSONObject(i);
            float y = y0 + i * rowH;
            float maxW = 470;
            float bw = Math.max(rowH * 1.6f, (float) (maxW * o.optDouble("value", 0) / maxVal)) * u;
            int col = Draw.parse(o.optString("color"), accent);
            p.setColor(Draw.alpha(col, 0.92f));
            c.drawRoundRect(new RectF(W - 120 - bw, y + 8, W - 120, y + rowH - 8), 10, 10, p);
            p.setTypeface(d.num);
            p.setTextSize(rowH * 0.5f);
            p.setColor(i == cur ? accent : 0xFFFFFFFF);
            Draw.line(c, p, String.valueOf(i + 1), W - 80, y + rowH * 0.68f);
            p.setTextSize(rowH * 0.42f);
            p.setColor(Draw.alpha(Draw.on(col, 0xFFFFFFFF), u));
            p.setTextAlign(Paint.Align.RIGHT);
            c.drawText(fmt(o.optDouble("value", 0), o.optDouble("value", 0)), W - 134, y + rowH * 0.65f, p);
            d.text(c, o.optString("name"), 250, y + rowH * 0.12f, 340, rowH * 0.5f, d.body, 0xFFFFFFFF, u, true,
                    Layout.Alignment.ALIGN_NORMAL);
        }
    }

    // ------------------------------------------------------------------ versus

    private int col(JSONObject o) { return Draw.parse(o.optString("color"), accent); }

    private int col2(JSONObject o) { return Draw.on(col(o), 0xFFFFFFFF); }

    private static String numOf(JSONObject o) { int n = o.optInt("number", 0); return n > 0 ? String.valueOf(n) : ""; }

    private void versus(Canvas c, double t, int bi) {
        int ca = col(a), cb = Draw.dist(col(a), col(b)) < 90 ? Draw.on(col(a), 0xFFFFFFFF) == 0xFFFFFFFF ? 0xFFEEEEEE : 0xFF222222 : col(b);
        // players (a on the right, b on the left)
        d.jersey(c, p, W - 230, 520, 170, ca, Draw.on(ca, 0xFFFFFFFF), numOf(a), 1);
        d.jersey(c, p, 230, 520, 170, cb, Draw.on(cb, 0xFFFFFFFF), numOf(b), 1);
        d.text(c, a.optString("name"), W - 230, 615, 400, 40, d.head, 0xFFFFFFFF, 1);
        d.text(c, b.optString("name"), 230, 615, 400, 40, d.head, 0xFFFFFFFF, 1);
        int winsA = 0, winsB = 0;
        float y0 = 760, rh = Math.min(108, 560f / Math.max(1, rows.length()));
        for (int i = 0; i < rows.length(); i++) {
            int beatIdx = -1;
            for (int k = 0; k < s.beats.size(); k++)
                if (s.beats.get(k).role.equals("row") && s.beats.get(k).ref == i) beatIdx = k;
            if (beatIdx < 0) continue;
            double st = s.beats.get(beatIdx).start;
            float u = Draw.outCubic(Draw.prog(t, st, st + 0.7));
            if (u <= 0) continue;
            JSONObject r = rows.optJSONObject(i);
            double va = r.optDouble("a", 0), vb = r.optDouble("b", 0);
            boolean hb = r.optBoolean("higher_better", true);
            boolean aWins = hb ? va > vb : va < vb, bWins = hb ? vb > va : vb < va;
            if (u >= 1) { if (aWins) winsA++; if (bWins) winsB++; }
            double mx = Math.max(Math.abs(va), Math.abs(vb));
            float y = y0 + i * rh;
            boolean now = beatAt(t) == beatIdx;
            if (now) Draw.round(c, p, new RectF(40, y, W - 40, y + rh - 8), 22, Draw.alpha(accent, 0.12f));
            d.text(c, r.optString("label"), W / 2f, y + 6, 300, Math.min(36, rh * 0.34f), d.body, 0xFFFFFFFF, u);
            float maxW = 300;
            float la = (float) (mx <= 0 ? 0 : maxW * Math.abs(va) / mx) * u, lb = (float) (mx <= 0 ? 0 : maxW * Math.abs(vb) / mx) * u;
            float by = y + rh * 0.56f, bh = rh * 0.26f;
            p.setColor(Draw.alpha(ca, aWins ? 1f : 0.45f));
            c.drawRoundRect(new RectF(W / 2f + 30, by, W / 2f + 30 + la, by + bh), bh / 2, bh / 2, p);
            p.setColor(Draw.alpha(cb, bWins ? 1f : 0.45f));
            c.drawRoundRect(new RectF(W / 2f - 30 - lb, by, W / 2f - 30, by + bh), bh / 2, bh / 2, p);
            p.setTypeface(d.num);
            p.setTextSize(rh * 0.36f);
            String un = r.optString("unit", "");
            p.setColor(aWins ? accent : 0xFFFFFFFF);
            p.setTextAlign(Paint.Align.LEFT);
            c.drawText(fmt(va * u, va) + (un.length() <= 2 ? un : ""), W / 2f + 40 + la, by + bh, p);
            p.setColor(bWins ? accent : 0xFFFFFFFF);
            p.setTextAlign(Paint.Align.RIGHT);
            c.drawText(fmt(vb * u, vb) + (un.length() <= 2 ? un : ""), W / 2f - 40 - lb, by + bh, p);
        }
        // running tally between the shirts
        p.setTypeface(d.num);
        p.setTextSize(84);
        p.setColor(0xFFFFFFFF);
        Draw.line(c, p, winsB + " - " + winsA, W / 2f, 550);
        if (verdictBeat >= 0 && t >= s.beats.get(verdictBeat).start && winsA != winsB) {
            double since = t - s.beats.get(verdictBeat).start;
            float u = Draw.outBack(Draw.prog(since, 0, 0.5));
            float cx = winsA > winsB ? W - 230 : 230;
            crown(c, cx, 400 - 10 * u, 90 * u);
            Draw.confetti(c, p, since, seed + 4, new int[]{accent, winsA > winsB ? ca : cb, 0xFFFFFFFF}, 70, H * 0.55f);
        }
    }

    private void crown(Canvas c, float cx, float cy, float s) {
        if (s <= 0) return;
        android.graphics.Path pa = new android.graphics.Path();
        pa.moveTo(cx - s, cy + s * 0.5f);
        pa.lineTo(cx - s, cy - s * 0.3f);
        pa.lineTo(cx - s * 0.5f, cy + s * 0.1f);
        pa.lineTo(cx, cy - s * 0.6f);
        pa.lineTo(cx + s * 0.5f, cy + s * 0.1f);
        pa.lineTo(cx + s, cy - s * 0.3f);
        pa.lineTo(cx + s, cy + s * 0.5f);
        pa.close();
        p.setShader(new LinearGradient(0, cy - s, 0, cy + s, 0xFFFFE082, 0xFFFFA000, Shader.TileMode.CLAMP));
        c.drawPath(pa, p);
        p.setShader(null);
    }

    // ------------------------------------------------------------------ big numbers

    private void numbers(Canvas c, double t, int bi) {
        Script.Beat bt = beat(bi);
        int n = items.length();
        // progress dots
        for (int i = 0; i < n; i++) {
            boolean on = bt.role.equals("num") ? i <= bt.ref : bt.role.equals("outro");
            p.setColor(on ? accent : 0x44FFFFFF);
            c.drawCircle(W / 2f + (i - (n - 1) / 2f) * 44, 1290, on && bt.ref == i ? 13 : 9, p);
        }
        if (!bt.role.equals("num")) return;
        JSONObject o = items.optJSONObject(bt.ref);
        if (o == null) return;
        double since = t - bt.start;
        float in = Draw.outCubic(Draw.prog(since, 0, 0.4));
        float out = 1 - Draw.prog(t, bt.end - 0.25, bt.end);
        float al = Math.min(in, out);
        d.text(c, o.optString("label"), W / 2f, 520 - (1 - in) * 50, 940, 58, d.head, accent, al);
        double v = o.optDouble("value", 0);
        float cu = Draw.outCubic(Draw.prog(since, 0.15, 1.5));
        String txt = fmt(v * cu, v);
        float sz = Math.min(300, 1700f / Math.max(3, txt.length()));
        // glow
        p.setShader(new RadialGradient(W / 2f, 820, 420, Draw.alpha(accent, 0.25f * al), 0, Shader.TileMode.CLAMP));
        c.drawCircle(W / 2f, 820, 420, p);
        p.setShader(null);
        p.setTypeface(d.num);
        p.setTextSize(sz * (0.85f + 0.15f * Draw.outBack(Draw.prog(since, 0, 0.5))));
        p.setColor(Draw.alpha(0xFFFFFFFF, al));
        Draw.line(c, p, txt, W / 2f, 820 + sz * 0.35f);
        d.text(c, o.optString("unit"), W / 2f, 900 + sz * 0.35f, 900, 56, d.head, 0xFFFFFFFF, al);
        d.text(c, o.optString("context"), W / 2f, 990 + sz * 0.35f, 900, 42, d.body, 0xCCFFFFFF, al * Draw.prog(since, 0.6, 1.0));
    }
}
