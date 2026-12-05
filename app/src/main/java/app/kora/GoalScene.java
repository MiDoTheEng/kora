package app.kora;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.DashPathEffect;
import android.graphics.LinearGradient;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RadialGradient;
import android.graphics.RectF;
import android.graphics.Shader;
import android.text.Layout;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Random;

/**
 * Original animated recreation of a goal: a drawn pitch in broadcast perspective, players as shirt-coloured
 * dots, the ball following the build-up step by step, a camera that tracks the play, then the goal, a full
 * replay of the move and a closing question. Pitch: x 0..105 (attack goes to 105), y 0..68.
 */
final class GoalScene extends Scene {
    static final float PL = 105, PW = 68;

    static final class Team { String name, code; int color, color2; }

    static final class Step {
        String player, action, moveName = "";
        int number;
        float fx, fy, tx, ty;
        float ts = -1;               // seconds into the source video (when Gemini watched one)
        double moveStart, moveEnd;   // seconds
    }

    private final Team home = new Team(), away = new Team(), att, def;
    private final List<Step> steps = new ArrayList<>();
    private final int scoreH, scoreA;
    private final boolean homeScores;
    private final String minute, competition, date, scorer, question;
    private final boolean tactical;            // look: "tactics board" instead of broadcast grass
    private final int grass1, grass2, lineCol;

    // players
    private final HashMap<String, List<float[]>> keys = new HashMap<>();   // name → {t, x, y}
    private final List<String> named = new ArrayList<>();
    private final float[][] defPos = new float[11][2], matePos = new float[10][2];
    private boolean placed;

    // camera (smoothed)
    private float camX = 52.5f, camY = 34, camL = 105;
    private final Matrix m = new Matrix();
    private final float[] dst = {130, 280, 950, 280, 1190, 1720, -110, 1720};
    private int goalBeat = -1, replayBeat = -1, outroBeat = -1, introBeat = 0;
    private final Random rnd;
    /** Anime look: cut-in panels, speed lines, a charged-up special shot, impact frames. Our own style, no characters. */
    final boolean anime;
    private final String shotName;

    // ---- 3D
    final boolean use3d = true;
    private R3 r3;
    private int[] tex;
    private final int[] texSize = new int[2];
    private android.graphics.Bitmap frame3d;
    private final Paint bmpPaint = new Paint(Paint.FILTER_BITMAP_FLAG);
    private final int keeperCol;
    /** Movement of the defenders and keeper during the move (from the video or Gemini's description). */
    private final List<float[]> defKeys = new ArrayList<>();   // {sx, sy, ex, ey}
    private float[] keeperKey;                                   // {sx, sy, ex, ey}
    private int keeperDive;                                      // -1 towards y=0, +1 towards y=68, 0 none

    GoalScene(Context ctx, Script s, Draw d, String handle, long seed) {
        super(ctx, s, d, handle, seed);
        rnd = new Random(seed);
        JSONObject j = s.data;
        team(home, j.optJSONObject("home"), "HOM", 0xFFD32F2F, 0xFFFFFFFF);
        team(away, j.optJSONObject("away"), "AWY", 0xFF1E5BD8, 0xFFFFFFFF);
        if (Draw.dist(home.color, away.color) < 95) {   // kit clash: switch the away side to its trim colour or white
            int alt = Draw.dist(home.color, away.color2) > 95 ? away.color2 : (Draw.lum(home.color) > 0.6 ? 0xFF151515 : 0xFFF5F5F5);
            away.color2 = away.color;
            away.color = alt;
        }
        homeScores = !"away".equalsIgnoreCase(j.optString("scoring_side", "home"));
        att = homeScores ? home : away;
        def = homeScores ? away : home;
        JSONArray sb = j.optJSONArray("score_before");
        scoreH = sb == null ? 0 : sb.optInt(0, 0);
        scoreA = sb == null ? 0 : sb.optInt(1, 0);
        String mi = j.optString("minute", "").replaceAll("[^0-9+]", "");
        minute = mi.isEmpty() ? "" : mi + "'";
        competition = j.optString("competition", "");
        date = j.optString("date", "");
        scorer = j.optString("scorer", "");
        question = j.optString("question", "");

        JSONArray st = j.optJSONArray("steps");
        if (st != null) for (int i = 0; i < st.length(); i++) {
            JSONObject o = st.optJSONObject(i);
            if (o == null) continue;
            Step x = new Step();
            x.player = o.optString("player", "").trim();
            x.number = o.optInt("number", 0);
            x.action = o.optString("action", "pass").toLowerCase();
            x.moveName = o.optString("move_name", "").trim();
            x.ts = (float) o.optDouble("t", -1);
            JSONArray f = o.optJSONArray("from"), to = o.optJSONArray("to");
            x.fx = cl(f == null ? 50 : (float) f.optDouble(0, 50), 0, PL);
            x.fy = cl(f == null ? 34 : (float) f.optDouble(1, 34), 0, PW);
            x.tx = cl(to == null ? x.fx + 10 : (float) to.optDouble(0, x.fx + 10), 0, PL);
            x.ty = cl(to == null ? x.fy : (float) to.optDouble(1, x.fy), 0, PW);
            steps.add(x);
        }
        // make the chain continuous and finish with a shot into the goal
        for (int i = 1; i < steps.size(); i++) {
            steps.get(i).fx = steps.get(i - 1).tx;
            steps.get(i).fy = steps.get(i - 1).ty;
        }
        if (!steps.isEmpty()) {
            Step last = steps.get(steps.size() - 1);
            if (!last.action.equals("header") && !last.action.equals("shot")) last.action = "shot";
            last.tx = PL + 0.6f;
            last.ty = cl(last.ty, 31f, 37f);
        }
        for (Step x : steps) if (!x.player.isEmpty() && !named.contains(x.player)) named.add(x.player);

        String gs = Prefs.s(ctx, Prefs.GOAL_STYLE);
        anime = gs.equals("anime") || (gs.equals("mix") && rnd.nextBoolean());
        shotName = j.optString("shot_name", "").trim();
        JSONArray dk = j.optJSONArray("defenders");
        if (dk != null) for (int i = 0; i < dk.length() && defKeys.size() < 6; i++) {
            JSONObject o = dk.optJSONObject(i);
            float[] k = o == null ? null : keyOf(o);
            if (k != null) defKeys.add(k);
        }
        JSONObject kp = j.optJSONObject("keeper");
        if (kp != null) {
            keeperKey = keyOf(kp);
            String dv = kp.optString("dive", "none");
            keeperDive = dv.contains("y0") ? -1 : dv.contains("68") ? 1 : 0;
        }
        int[] gkc = {0xFF2E7D32, 0xFFFFD600, 0xFFFF6D00, 0xFF7B1FA2, 0xFF111111};
        int kc = gkc[0];
        for (int g : gkc) if (Draw.dist(g, home.color) > 120 && Draw.dist(g, away.color) > 120) { kc = g; break; }
        keeperCol = kc;
        tactical = !anime && rnd.nextInt(3) == 0;
        if (anime || use3d) { grass1 = 0xFF34A853; grass2 = 0xFF3DBA5E; lineCol = 0xFFFFFFFF; }
        else if (tactical) { grass1 = 0xFF0E1A2B; grass2 = 0xFF112035; lineCol = Draw.mix(accent, 0xFFFFFFFF, 0.3f); }
        else {
            int[][] g = {{0xFF2E7D32, 0xFF338A37}, {0xFF2B6E2F, 0xFF317A35}, {0xFF3B8A3E, 0xFF429845}};
            int[] gg = g[rnd.nextInt(g.length)];
            grass1 = gg[0]; grass2 = gg[1]; lineCol = 0xEEFFFFFF;
        }
    }

    private static float[] keyOf(JSONObject o) {
        JSONArray a = o.optJSONArray("start"), b = o.optJSONArray("end");
        if (a == null || b == null) return null;
        return new float[]{cl((float) a.optDouble(0, 90), 0, PL), cl((float) a.optDouble(1, 34), 0, PW),
                cl((float) b.optDouble(0, 95), 0, PL), cl((float) b.optDouble(1, 34), 0, PW)};
    }

    private static void team(Team t, JSONObject o, String code, int c1, int c2) {
        t.name = o == null ? "" : o.optString("name", "");
        t.code = o == null ? code : o.optString("code", code).toUpperCase();
        if (t.code.length() > 4) t.code = t.code.substring(0, 3);
        t.color = Draw.parse(o == null ? null : o.optString("color"), c1);
        t.color2 = Draw.parse(o == null ? null : o.optString("color2"), c2);
        if (Draw.dist(t.color, t.color2) < 70) t.color2 = Draw.lum(t.color) > 0.55 ? 0xFF111111 : 0xFFFFFFFF;
    }

    private static float cl(float v, float a, float b) { return Math.max(a, Math.min(b, v)); }

    // ------------------------------------------------------------------ timing

    @Override
    void timed(double total) {
        super.timed(total);
        for (int i = 0; i < s.beats.size(); i++) {
            Script.Beat b = s.beats.get(i);
            switch (b.role) {
                case "goal": goalBeat = i; break;
                case "replay": replayBeat = i; break;
                case "outro": outroBeat = i; break;
                case "intro": introBeat = i; break;
                case "step":
                    if (b.ref >= 0 && b.ref < steps.size()) {
                        Step x = steps.get(b.ref);
                        double dist = Math.hypot(x.tx - x.fx, x.ty - x.fy);
                        double speed;
                        switch (x.action) {
                            case "carry": case "dribble": speed = 7.5; break;
                            case "shot": speed = 30; break;
                            case "header": speed = 18; break;
                            default: speed = 21;
                        }
                        double nat = Math.max(0.65, dist / speed * 1.25);
                        if (x.ts >= 0 && b.ref + 1 < steps.size() && steps.get(b.ref + 1).ts > x.ts)
                            nat = Math.max(0.35, Math.min(3.5, steps.get(b.ref + 1).ts - x.ts));   // real timing from the video
                        double len = b.end - b.start;
                        x.moveStart = b.start + (anime ? Math.min(0.8, len * 0.35) : 0.12);
                        x.moveEnd = x.moveStart + Math.min(nat, Math.max(0.5, b.end - x.moveStart - 0.1));
                    }
                    break;
            }
        }
        // the last step (the shot) ends right when the goal beat starts, for the big moment
        if (!steps.isEmpty() && goalBeat >= 0) {
            Step last = steps.get(steps.size() - 1);
            double gs = s.beats.get(goalBeat).start;
            double dur = last.moveEnd - last.moveStart;
            last.moveEnd = gs;
            last.moveStart = Math.max(last.moveStart, gs - dur);
        }
        buildKeys();
    }

    /** Where each named attacker must be, and when. */
    private void buildKeys() {
        keys.clear();
        for (int i = 0; i < steps.size(); i++) {
            Step x = steps.get(i);
            List<float[]> k = keysOf(x.player);
            k.add(new float[]{(float) x.moveStart, x.fx, x.fy});
            if (x.action.equals("carry") || x.action.equals("dribble")) {
                k.add(new float[]{(float) x.moveEnd, x.tx, x.ty});
            } else if (!x.action.equals("shot") && !x.action.equals("header")) {
                // passer drifts forward a little after releasing the ball
                k.add(new float[]{(float) (x.moveEnd + 0.6), cl(x.fx + 5, 0, PL - 2), x.fy + (x.fy < 34 ? 2 : -2)});
            }
            if (i + 1 < steps.size()) {
                Step nx = steps.get(i + 1);
                List<float[]> r = keysOf(nx.player);
                // the receiver makes his run so he arrives as the ball does
                float backX = nx.fx - (x.action.equals("through_ball") ? 11 : 6);
                float sideY = nx.fy + (nx.fy < 34 ? 5 : -5) * (x.action.equals("cross") ? -0.6f : 1f);
                float runStart = (float) Math.max(0, x.moveStart - 1.0);
                if (r.isEmpty() || r.get(r.size() - 1)[0] < runStart)
                    r.add(new float[]{runStart, cl(backX, 1, PL - 1), cl(sideY, 1, PW - 1)});
                r.add(new float[]{(float) x.moveEnd, nx.fx, nx.fy});
            }
        }
        for (List<float[]> k : keys.values()) k.sort((a, b) -> Float.compare(a[0], b[0]));
        // the scorer runs to celebrate at the corner flag
        if (!steps.isEmpty() && goalBeat >= 0) {
            Step last = steps.get(steps.size() - 1);
            List<float[]> k = keysOf(last.player);
            double gs = s.beats.get(goalBeat).start;
            float cy = last.fy < 34 ? 3 : PW - 3;
            k.add(new float[]{(float) (gs + 0.4), last.fx + 1.5f, last.fy});
            k.add(new float[]{(float) (gs + 3.4), PL - 4, cy});
        }
    }

    private List<float[]> keysOf(String name) {
        List<float[]> k = keys.get(name);
        if (k == null) { k = new ArrayList<>(); keys.put(name, k); }
        return k;
    }

    private float[] posOf(String name, double t) {
        List<float[]> k = keys.get(name);
        if (k == null || k.isEmpty()) return null;
        if (t <= k.get(0)[0]) return new float[]{k.get(0)[1], k.get(0)[2]};
        for (int i = 1; i < k.size(); i++) {
            float[] a = k.get(i - 1), b = k.get(i);
            if (t <= b[0]) {
                float u = Draw.inOut((t - a[0]) / Math.max(1e-3, b[0] - a[0]));
                return new float[]{a[1] + (b[1] - a[1]) * u, a[2] + (b[2] - a[2]) * u};
            }
        }
        float[] l = k.get(k.size() - 1);
        return new float[]{l[1], l[2]};
    }

    // ------------------------------------------------------------------ ball

    /** {x, y, height in meters} */
    private float[] ball(double t) {
        if (steps.isEmpty()) return new float[]{52.5f, 34, 0};
        Step first = steps.get(0);
        if (t < first.moveStart) return new float[]{first.fx, first.fy, 0};
        for (int i = 0; i < steps.size(); i++) {
            Step x = steps.get(i);
            double nextStart = i + 1 < steps.size() ? steps.get(i + 1).moveStart : Double.MAX_VALUE;
            if (t < x.moveStart) return new float[]{x.fx, x.fy, 0};
            if (t <= x.moveEnd) {
                float u = (float) ((t - x.moveStart) / Math.max(1e-3, x.moveEnd - x.moveStart));
                float e;
                float h = 0;
                switch (x.action) {
                    case "carry": case "dribble": {
                        e = u;
                        float wob = x.action.equals("dribble") ? (float) Math.sin(u * Math.PI * 6) * 0.9f : 0;
                        float dx = x.tx - x.fx, dy = x.ty - x.fy, len = (float) Math.max(0.1, Math.hypot(dx, dy));
                        return new float[]{x.fx + dx * e - dy / len * wob, x.fy + dy * e + dx / len * wob, 0};
                    }
                    case "cross": e = u; h = (float) (Math.sin(Math.PI * u) * 5.5); break;
                    case "shot": e = u; h = (float) (Math.sin(Math.PI * u) * 1.2 + u * 0.8); break;
                    case "header": e = u; h = 2.2f - 1.4f * u; break;
                    default: e = 1 - (1 - u) * (1 - u) * 0.6f - 0.4f * (1 - u); h = (float) (Math.sin(Math.PI * u) * 0.4); break;
                }
                return new float[]{x.fx + (x.tx - x.fx) * e, x.fy + (x.ty - x.fy) * e, h};
            }
            if (t < nextStart) {
                if (i == steps.size() - 1) return goalBall(t, x);
                return new float[]{x.tx, x.ty, 0};
            }
        }
        return goalBall(t, steps.get(steps.size() - 1));
    }

    private float[] goalBall(double t, Step last) {
        double since = t - last.moveEnd;
        float push = (float) (1.4 * Math.min(1, since / 0.15));
        return new float[]{PL + 0.4f + push, last.ty, (float) Math.max(0, 0.7 - since * 1.2)};
    }

    // ------------------------------------------------------------------ draw

    @Override
    void draw(Canvas c, double t) {
        int bi = beatAt(t);
        Script.Beat b = beat(bi);
        float[] bp = ball(t);
        updatePlayers(t, bp, bi);
        updateCamera(t, bp, bi);

        if (use3d) {
            render3d(c, t, bi, bp);
            if (anime) ballTrail(c, t);
            nameTags(c, t, bi);
        } else {
        // stadium background
        p.setShader(new LinearGradient(0, 0, 0, H, 0xFF05080A, tactical ? 0xFF0A1220 : 0xFF0B1A10, Shader.TileMode.CLAMP));
        c.drawRect(0, 0, W, H, p);
        p.setShader(null);
        stadiumLights(c, t);

        // camera shake on the goal
        float sx = 0, sy = 0;
        if (goalBeat >= 0) {
            double since = t - s.beats.get(goalBeat).start;
            if (since >= 0 && since < 0.7) {
                float amp = (float) (18 * (1 - since / 0.7));
                sx = (float) Math.sin(since * 70) * amp;
                sy = (float) Math.cos(since * 53) * amp;
            }
        }
        float[] src = {camX + camL / 2, camY - wd() / 2, camX + camL / 2, camY + wd() / 2,
                camX - camL / 2, camY + wd() / 2, camX - camL / 2, camY - wd() / 2};
        float[] dd = dst.clone();
        for (int i = 0; i < 8; i += 2) { dd[i] += sx; dd[i + 1] += sy; }
        // world (x along length, y across) → our src uses (x, y); setPolyToPoly expects (px, py) pairs
        float[] srcXY = new float[8];
        for (int i = 0; i < 8; i += 2) { srcXY[i] = src[i + 1]; srcXY[i + 1] = src[i]; }   // (y, x) so x runs up the screen
        m.setPolyToPoly(srcXY, 0, dd, 0, 4);

        c.save();
        c.concat(m);
        pitch(c, t);
        trails(c, t, bi);
        c.restore();

        goalFrame(c, t, false);
        players(c, t, bp, bi);
        if (anime) ballTrail(c, t);
        drawBall(c, bp);
        goalFrame(c, t, true);
        }

        if (anime) animeAction(c, t, b, bp);
        hud(c, t, bi);
        if (b.role.equals("intro")) titleCard(c, t, b);
        if (b.role.equals("goal")) { if (anime) animeGoal(c, t, b); goalMoment(c, t, b); }
        if (b.role.equals("replay")) replayLabel(c, t, b);
        if (b.role.equals("outro")) outro(c, t, b, question.isEmpty() ? "إيه أحلى هدف شفته في حياتك؟" : question);
        else subtitle(c, t);
    }

    private float wd() { return Math.min(84, camL * 0.72f); }

    private float[] scr(float x, float y) {
        if (use3d && r3 != null) {
            float[] q = r3.project(x, y, 0);
            float k = (float) W / r3.w;
            return new float[]{q[0] * k, q[1] * k};
        }
        float[] pt = {y, x};
        m.mapPoints(pt);
        return pt;
    }

    /** Pixels per meter around a world point. */
    private float ppm(float x, float y) {
        float[] a = scr(x, y), b = scr(x, y + 1);
        return (float) Math.hypot(b[0] - a[0], b[1] - a[1]);
    }

    private void stadiumLights(Canvas c, double t) {
        Random r = new Random(seed + 11);
        for (int i = 0; i < 26; i++) {
            float x = W * r.nextFloat(), y = 40 + 230 * r.nextFloat();
            float tw = (float) (0.4 + 0.6 * Math.abs(Math.sin(t * (0.6 + r.nextFloat()) + i)));
            int col = r.nextInt(4) == 0 ? accent : 0xFFFFFFFF;
            p.setShader(new RadialGradient(x, y, 46, Draw.alpha(col, 0.22f * tw), 0, Shader.TileMode.CLAMP));
            c.drawCircle(x, y, 46, p);
        }
        p.setShader(null);
    }

    /** Drawn in world coordinates (the canvas already carries the perspective). */
    private void pitch(Canvas c, double t) {
        p.setStyle(Paint.Style.FILL);
        p.setColor(tactical ? 0xFF0A1422 : Draw.mix(grass1, 0xFF000000, 0.25f));
        c.drawRect(-30, -12, PW + 30, PL + 14, p);   // surrounds (note: canvas x = world y, canvas y = world x)
        for (int i = 0; i < 20; i++) {
            p.setColor(i % 2 == 0 ? grass1 : grass2);
            c.drawRect(-4, i * PL / 20f, PW + 4, (i + 1) * PL / 20f, p);
        }
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(0.24f);
        p.setColor(lineCol);
        c.drawRect(0, 0, PW, PL, p);
        c.drawLine(0, PL / 2, PW, PL / 2, p);
        c.drawCircle(PW / 2, PL / 2, 9.15f, p);
        for (int end = 0; end < 2; end++) {
            float g = end == 0 ? 0 : PL, dir = end == 0 ? 1 : -1;
            c.drawRect(PW / 2 - 20.16f, Math.min(g, g + dir * 16.5f), PW / 2 + 20.16f, Math.max(g, g + dir * 16.5f), p);
            c.drawRect(PW / 2 - 9.16f, Math.min(g, g + dir * 5.5f), PW / 2 + 9.16f, Math.max(g, g + dir * 5.5f), p);
            float spot = g + dir * 11;
            RectF arc = new RectF(PW / 2 - 9.15f, spot - 9.15f, PW / 2 + 9.15f, spot + 9.15f);
            c.drawArc(arc, end == 0 ? 37 : 217, 106, false, p);
            p.setStyle(Paint.Style.FILL);
            c.drawCircle(PW / 2, spot, 0.3f, p);
            p.setStyle(Paint.Style.STROKE);
        }
        p.setStyle(Paint.Style.FILL);
        c.drawCircle(PW / 2, PL / 2, 0.3f, p);
        // nets (behind both goal lines)
        for (int end = 0; end < 2; end++) {
            float g = end == 0 ? 0 : PL, dir = end == 0 ? -1 : 1;
            float bulge = 0;
            if (end == 1 && goalBeat >= 0) {
                double since = t - s.beats.get(goalBeat).start;
                if (since > 0 && since < 1.2) bulge = (float) (1.3 * Math.sin(Math.min(1, since / 0.12) * Math.PI / 2) * Math.exp(-since * 3));
            }
            p.setStyle(Paint.Style.FILL);
            p.setColor(0x33FFFFFF);
            c.drawRect(PW / 2 - 3.66f, Math.min(g, g + dir * (2 + bulge)), PW / 2 + 3.66f, Math.max(g, g + dir * (2 + bulge)), p);
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeWidth(0.06f);
            p.setColor(0x88FFFFFF);
            for (float yy = -3.66f; yy <= 3.66f; yy += 0.6f) c.drawLine(PW / 2 + yy, g, PW / 2 + yy, g + dir * (2 + bulge), p);
            for (float dpt = 0; dpt <= 2 + bulge; dpt += 0.5f) c.drawLine(PW / 2 - 3.66f, g + dir * dpt, PW / 2 + 3.66f, g + dir * dpt, p);
        }
        p.setStyle(Paint.Style.FILL);
    }

    /** Lines of the move: done steps stay, the current one draws on. */
    private void trails(Canvas c, double t, int bi) {
        boolean replay = replayBeat >= 0 && bi >= replayBeat;
        double rs = replay ? s.beats.get(replayBeat).start : 0;
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeCap(Paint.Cap.ROUND);
        for (int i = 0; i < steps.size(); i++) {
            Step x = steps.get(i);
            float u;
            if (replay) u = Draw.prog(t, rs + 0.3 + i * 0.45, rs + 0.3 + i * 0.45 + 0.5);
            else u = Draw.clamp((t - x.moveStart) / Math.max(1e-3, x.moveEnd - x.moveStart));
            if (u <= 0) continue;
            boolean carry = x.action.equals("carry") || x.action.equals("dribble");
            p.setStrokeWidth(replay ? 0.55f : 0.35f);
            p.setColor(Draw.alpha(accent, replay ? 0.95f : 0.6f));
            p.setPathEffect(carry ? null : new DashPathEffect(new float[]{1.4f, 0.9f}, 0));
            Path path = new Path();
            path.moveTo(x.fy, x.fx);
            float ex = x.fx + (x.tx - x.fx) * u, ey = x.fy + (x.ty - x.fy) * u;
            if (carry) {
                int n = 18;
                float dx = x.tx - x.fx, dy = x.ty - x.fy, len = (float) Math.max(0.1, Math.hypot(dx, dy));
                for (int k = 1; k <= n; k++) {
                    float q = u * k / n;
                    float w = (float) Math.sin(q * Math.PI * 8) * 0.5f;
                    path.lineTo(x.fy + dy * q + dx / len * w, x.fx + dx * q - dy / len * w);
                }
            } else if (x.action.equals("cross")) {
                float mx = (x.fx + x.tx) / 2 + 3, my = (x.fy + x.ty) / 2;
                path.quadTo(my, mx, ey, ex);
            } else path.lineTo(ey, ex);
            c.drawPath(path, p);
            p.setPathEffect(null);
        }
        p.setStyle(Paint.Style.FILL);
    }

    private void goalFrame(Canvas c, double t, boolean front) {
        // posts and crossbar at the attacked goal (front = drawn over players)
        float[] l = scr(PL, PW / 2 - 3.66f), r = scr(PL, PW / 2 + 3.66f);
        float k = ppm(PL, PW / 2);
        float hgt = 2.44f * k;
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeCap(Paint.Cap.ROUND);
        p.setStrokeWidth(Math.max(3, 0.14f * k));
        p.setColor(0xFFFFFFFF);
        if (front) {
            c.drawLine(l[0], l[1], l[0], l[1] - hgt, p);
            c.drawLine(r[0], r[1], r[0], r[1] - hgt, p);
            c.drawLine(l[0], l[1] - hgt, r[0], r[1] - hgt, p);
        } else {
            float[] bl = scr(PL + 2, PW / 2 - 3.66f), br = scr(PL + 2, PW / 2 + 3.66f);
            p.setStrokeWidth(Math.max(1.5f, 0.05f * k));
            p.setColor(0x99FFFFFF);
            c.drawLine(l[0], l[1] - hgt, bl[0], bl[1] - hgt * 0.8f, p);
            c.drawLine(r[0], r[1] - hgt, br[0], br[1] - hgt * 0.8f, p);
            c.drawLine(bl[0], bl[1] - hgt * 0.8f, br[0], br[1] - hgt * 0.8f, p);
            c.drawLine(bl[0], bl[1], bl[0], bl[1] - hgt * 0.8f, p);
            c.drawLine(br[0], br[1], br[0], br[1] - hgt * 0.8f, p);
        }
        p.setStyle(Paint.Style.FILL);
    }

    // ------------------------------------------------------------------ players

    private void updatePlayers(double t, float[] bp, int bi) {
        boolean celebrating = goalBeat >= 0 && bi >= goalBeat;
        float bx = bp[0], by = bp[1];
        // defenders: 4-4-2 shape between the ball and their goal (at x = 105)
        float lineD = cl(bx + 12, 66, 99.5f), lineM = cl(bx + 2, 52, 92), lineF = cl(bx - 12, 38, 80);
        float[][] target = new float[11][];
        float[] dOff = {-21, -7, 7, 21}, mOff = {-21, -7, 7, 21}, fOff = {-7, 7};
        target[0] = new float[]{PL - 2.2f, PW / 2 + (by - PW / 2) * 0.12f};
        for (int i = 0; i < 4; i++) target[1 + i] = new float[]{lineD, PW / 2 + dOff[i] * 0.8f + (by - PW / 2) * 0.45f};
        for (int i = 0; i < 4; i++) target[5 + i] = new float[]{lineM, PW / 2 + mOff[i] * 0.85f + (by - PW / 2) * 0.5f};
        for (int i = 0; i < 2; i++) target[9 + i] = new float[]{lineF, PW / 2 + fOff[i] + (by - PW / 2) * 0.4f};
        // nearest outfield defender presses the ball
        int near = -1;
        double nd = 1e9;
        for (int i = 1; i < 11; i++) {
            double dd = Math.hypot(target[i][0] - bx, target[i][1] - by);
            if (dd < nd) { nd = dd; near = i; }
        }
        // what the video / description says: the defenders and keeper move from start to end during the move
        float u = moveProgress(t);
        for (int i = 0; i < defKeys.size() && i < 10; i++) {
            float[] k = defKeys.get(i);
            target[1 + i] = new float[]{k[0] + (k[2] - k[0]) * u, k[1] + (k[3] - k[1]) * u};
        }
        if (keeperKey != null) {
            target[0] = new float[]{keeperKey[0] + (keeperKey[2] - keeperKey[0]) * u, keeperKey[1] + (keeperKey[3] - keeperKey[1]) * u};
            float dv = diveProgress(t);
            if (dv > 0) target[0][1] += keeperDive * 2.4f * dv;
        }
        if (near > 0 && near > defKeys.size() && !celebrating) target[near] = new float[]{bx + 2.4f, by + (by < PW / 2 ? 1.2f : -1.2f)};
        // team-mates not in the move
        float[][] mt = new float[10][];
        float cx = bx - 10, cy = PW / 2 + (by - PW / 2) * 0.35f;
        float[][] slots = {{-34, -20}, {-36, -6}, {-36, 8}, {-34, 22}, {-16, -14}, {-18, 12}, {-4, -26}, {-2, 26}, {6, -6}, {4, 10}};
        for (int i = 0; i < 10; i++) mt[i] = new float[]{cl(cx + slots[i][0] * 0.8f, 4, PL - 4), cl(cy + slots[i][1], 2, PW - 2)};
        if (celebrating && !steps.isEmpty()) {   // everyone runs to the scorer
            float[] sp = posOf(steps.get(steps.size() - 1).player, t);
            if (sp != null) for (int i = 4; i < 10; i++) mt[i] = new float[]{sp[0] - 3 - i % 3, sp[1] + (i % 2 == 0 ? -3 : 3)};
        }
        float rate = placed ? (defKeys.isEmpty() ? 0.07f : 0.16f) : 1f;
        if (celebrating) rate *= 0.6f;
        for (int i = 0; i < 11; i++) {
            defPos[i][0] += (target[i][0] - defPos[i][0]) * rate;
            defPos[i][1] += (target[i][1] - defPos[i][1]) * rate;
        }
        for (int i = 0; i < 10; i++) {
            matePos[i][0] += (mt[i][0] - matePos[i][0]) * rate;
            matePos[i][1] += (mt[i][1] - matePos[i][1]) * rate;
        }
        placed = true;
    }

    private static final class Dot {
        float x, y, sx, sy, scale; int fill, ring; String label, name, key; boolean hl, gk, attacker;
    }

    /** Per-player animation state: last position, running phase, facing. */
    private static final class Anim { float x = Float.NaN, y, phase, face = 1, speed, yaw; int skin, hair, hairStyle; }

    private final HashMap<String, Anim> anims = new HashMap<>();
    private static final int[] SKINS = {0xFFF1C27D, 0xFFE0AC69, 0xFFC68642, 0xFF8D5524, 0xFFFFDBAC, 0xFF6B4226};
    private static final int[] HAIRS = {0xFF1B1B1B, 0xFF3B2414, 0xFF6B4423, 0xFFD9B26B, 0xFF0F0F0F, 0xFF8A4B2A};

    private void players(Canvas c, double t, float[] bp, int bi) {
        boolean replay = replayBeat >= 0 && bi >= replayBeat;
        List<Dot> dots = new ArrayList<>();
        int curStep = -1;
        Script.Beat b = beat(bi);
        if (b.role.equals("step")) curStep = b.ref;
        String carrier = curStep >= 0 && curStep < steps.size() ? steps.get(curStep).player : "";
        String receiver = curStep >= 0 && curStep + 1 < steps.size() ? steps.get(curStep + 1).player : "";
        if (b.role.equals("goal") && !steps.isEmpty()) carrier = steps.get(steps.size() - 1).player;

        for (int i = 0; i < 11; i++) {
            Dot d0 = new Dot();
            d0.x = defPos[i][0]; d0.y = defPos[i][1];
            d0.fill = i == 0 ? Draw.mix(def.color, 0xFF222222, 0.5f) : def.color;
            d0.ring = def.color2;
            d0.label = "";
            d0.key = "d" + i;
            d0.gk = i == 0;
            dots.add(d0);
        }
        for (int i = 0; i < 10 - Math.min(10, named.size()); i++) {
            Dot d0 = new Dot();
            d0.x = matePos[i][0]; d0.y = matePos[i][1];
            d0.fill = att.color; d0.ring = att.color2; d0.label = "";
            d0.key = "m" + i;
            d0.attacker = true;
            dots.add(d0);
        }
        Dot gk = new Dot();
        gk.x = 4; gk.y = PW / 2 + (bp[1] - PW / 2) * 0.1f;
        gk.fill = Draw.mix(att.color, 0xFF222222, 0.5f); gk.ring = att.color2; gk.label = "";
        gk.key = "gk"; gk.gk = true; gk.attacker = true;
        dots.add(gk);
        for (String n : named) {
            float[] ps = posOf(n, t);
            if (ps == null) continue;
            Dot d0 = new Dot();
            d0.x = ps[0]; d0.y = ps[1];
            d0.fill = att.color; d0.ring = att.color2;
            int num = 0;
            for (Step x : steps) if (x.player.equals(n) && x.number > 0) num = x.number;
            d0.label = num > 0 ? String.valueOf(num) : "";
            d0.name = n;
            d0.key = "n:" + n;
            d0.attacker = true;
            d0.hl = n.equals(carrier) || n.equals(receiver);
            dots.add(d0);
        }
        for (Dot d0 : dots) {
            float[] sp = scr(d0.x, d0.y);
            d0.sx = sp[0]; d0.sy = sp[1];
            d0.scale = 0.62f + 0.55f * Draw.clamp((sp[1] - 280) / 1440f);
        }
        dots.sort((a, bb) -> Float.compare(a.sy, bb.sy));   // far first
        float dim = replay ? 0.45f : 1f;
        float r0 = Math.min(34, Math.max(16, ppm(camX, camY) * 0.95f));
        boolean scored = goalBeat >= 0 && t >= s.beats.get(goalBeat).start;
        String scorerName = steps.isEmpty() ? "" : steps.get(steps.size() - 1).player;
        for (Dot d0 : dots) {
            float r = r0 * d0.scale * (d0.hl ? 1.18f : 1f);
            if (d0.sy < -50 || d0.sy > H + 300 || d0.sx < -100 || d0.sx > W + 100) continue;
            // animation state
            Anim an = anims.get(d0.key);
            if (an == null) {
                an = new Anim();
                Random ar = new Random(d0.key.hashCode() * 31L + seed);
                an.skin = SKINS[ar.nextInt(SKINS.length)];
                an.hair = HAIRS[ar.nextInt(HAIRS.length)];
                an.hairStyle = ar.nextInt(3);
                an.phase = ar.nextFloat() * 6f;
                anims.put(d0.key, an);
            }
            float v = 0;
            if (!Float.isNaN(an.x)) {
                float dx = d0.x - an.x, dy = d0.y - an.y;
                v = (float) Math.hypot(dx, dy) * Producer.FPS;           // m/s
                float[] a0 = scr(an.x, an.y), a1 = scr(d0.x, d0.y);
                if (Math.abs(a1[0] - a0[0]) > 0.4f) an.face = a1[0] > a0[0] ? 1 : -1;
            }
            an.speed += (v - an.speed) * 0.3f;
            an.phase += Math.min(9, an.speed) * 0.09f;
            an.x = d0.x; an.y = d0.y;
            // pose
            int pose = 0;   // 0 run/stand, 1 kick, 2 celebrate, 3 keeper ready
            if (d0.name != null) for (Step x : steps)
                if (x.player.equals(d0.name) && t >= x.moveStart - 0.08 && t <= x.moveStart + 0.28) pose = 1;
            if (scored && d0.attacker && !d0.gk && (scorerName.equals(d0.name) || d0.name == null)) pose = 2;
            if (pose == 0 && d0.gk) pose = 3;
            float fh = Math.max(64, Math.min(190, r * 4.4f));   // figure height in px
            if (d0.hl) {
                float pulse = (float) (0.5 + 0.5 * Math.sin(t * 8));
                p.setStyle(Paint.Style.STROKE);
                p.setStrokeWidth(5);
                p.setColor(Draw.alpha(accent, (0.5f + 0.4f * pulse) * dim));
                c.drawOval(d0.sx - fh * 0.34f, d0.sy - fh * 0.08f, d0.sx + fh * 0.34f, d0.sy + fh * 0.08f, p);
                p.setStyle(Paint.Style.FILL);
            }
            figure(c, d0.sx, d0.sy, fh, an, d0.fill, d0.ring, d0.label, pose, t, dim);
            d0.scale = fh / (r0 * 4.4f);   // so name tags sit above the head
        }
        // name tags for the players involved right now
        for (Dot d0 : dots) {
            if (d0.name == null || !d0.hl || replay) continue;
            float fh = r0 * d0.scale * 4.4f;
            float tw = Math.min(560, 70 + d0.name.length() * 22);
            float ty = d0.sy - fh - 40;
            float nx = cl(d0.sx, tw / 2 + 10, W - tw / 2 - 10);
            Draw.pill(c, p, nx, ty, tw, 58, 0xE6000000);
            p.setColor(accent);
            c.drawRect(nx - tw / 2 + 18, ty + 22, nx + tw / 2 - 18, ty + 26, p);
            float ns = d.fit(d0.name, (int) tw - 24, 34, 20, d.body, 1);
            d.text(c, d0.name, nx, ty - ns * 0.68f, (int) tw - 24, ns, d.body, 0xFFFFFFFF, 1f, false, Layout.Alignment.ALIGN_CENTER);
        }
    }

    // ------------------------------------------------------------------ anime look

    /** Fire (the special shot) or white streaks (fast passes) behind the ball. */
    private void ballTrail(Canvas c, double t) {
        int bi = beatAt(t);
        Script.Beat b = beat(bi);
        if (!b.role.equals("step") || b.ref < 0 || b.ref >= steps.size()) return;
        Step x = steps.get(b.ref);
        if (t < x.moveStart || t > x.moveEnd + 0.15) return;
        boolean last = b.ref == steps.size() - 1;
        if (x.action.equals("carry") || x.action.equals("dribble")) return;
        p.setStyle(Paint.Style.FILL);
        for (int k = 12; k >= 1; k--) {
            double tt = t - k * 0.022;
            if (tt < x.moveStart) continue;
            float[] q = ball(tt);
            float[] g = scr(q[0], q[1]);
            float kk = ppm(q[0], q[1]);
            float y = g[1] - q[2] * kk * 0.9f;
            float f = 1 - k / 13f;
            float r = Math.max(6, Math.min(26, kk * 0.55f)) * (last ? 1.6f : 1f) * f;
            int col = last ? (k < 4 ? 0xFFFFF176 : k < 8 ? 0xFFFF9800 : 0xFFE53935) : 0xFFFFFFFF;
            p.setColor(Draw.alpha(col, (last ? 0.85f : 0.45f) * f));
            c.drawCircle(g[0] + (float) Math.sin(tt * 90 + k) * (last ? 6 : 0), y, r, p);
        }
    }

    /** Speed lines, cut-in panels and the charged special shot. */
    private void animeAction(Canvas c, double t, Script.Beat b, float[] bp) {
        if (!b.role.equals("step") || b.ref < 0 || b.ref >= steps.size()) return;
        Step x = steps.get(b.ref);
        boolean last = b.ref == steps.size() - 1;
        float[] g = scr(bp[0], bp[1]);
        boolean moving = t >= x.moveStart && t <= x.moveEnd;
        speedLines(c, t, g[0], g[1] - 30, moving ? (last ? 1f : 0.7f) : 0.35f, last ? 0xFF000000 : 0xFFFFFFFF);
        if (last) shotCharge(c, t, b, x);
        else cutIn(c, t, b, x);
    }

    private void speedLines(Canvas c, double t, float cx, float cy, float amount, int color) {
        Random r = new Random((long) (t * 30) * 7919 + seed);
        p.setStyle(Paint.Style.FILL);
        int n = (int) (70 * amount);
        for (int i = 0; i < n; i++) {
            double a = r.nextDouble() * Math.PI * 2;
            float inner = 330 + r.nextFloat() * 260, outer = 1500;
            float w = 0.006f + r.nextFloat() * 0.012f;
            android.graphics.Path pa = new android.graphics.Path();
            pa.moveTo(cx + (float) Math.cos(a) * inner, cy + (float) Math.sin(a) * inner);
            pa.lineTo(cx + (float) Math.cos(a - w) * outer, cy + (float) Math.sin(a - w) * outer);
            pa.lineTo(cx + (float) Math.cos(a + w) * outer, cy + (float) Math.sin(a + w) * outer);
            pa.close();
            p.setColor(Draw.alpha(color, 0.35f + 0.35f * r.nextFloat()));
            c.drawPath(pa, p);
        }
    }

    /** A slanted manga panel slides in with the player's number, name and the move's name. */
    private void cutIn(Canvas c, double t, Script.Beat b, Step x) {
        double since = t - b.start;
        double dur = Math.max(0.6, x.moveStart - b.start + 0.25);
        if (since < 0 || since > dur) return;
        float in = Draw.outCubic(Draw.prog(since, 0, 0.18));
        float out = Draw.prog(since, dur - 0.2, dur);
        float slide = (1 - in) * W - out * W;
        float cy = 760;
        c.save();
        c.translate(slide, 0);
        android.graphics.Path panel = new android.graphics.Path();
        panel.moveTo(-40, cy - 230);
        panel.lineTo(W + 40, cy - 330);
        panel.lineTo(W + 40, cy + 170);
        panel.lineTo(-40, cy + 270);
        panel.close();
        p.setStyle(Paint.Style.FILL);
        p.setColor(0xFF000000);
        c.save();
        c.translate(0, 18);
        c.drawPath(panel, p);
        c.restore();
        p.setColor(att.color);
        c.drawPath(panel, p);
        c.save();
        c.clipPath(panel);
        // halftone dots
        p.setColor(Draw.alpha(Draw.on(att.color, att.color2), 0.18f));
        for (int yy = (int) cy - 340; yy < cy + 280; yy += 26)
            for (int xx = -20; xx < W + 40; xx += 26) {
                float rr = 3 + 7 * (float) xx / W;
                c.drawCircle(xx + ((yy / 26) % 2) * 13, yy, rr, p);
            }
        // focus lines from the right
        Random r = new Random((long) (t * 30) + seed);
        p.setColor(Draw.alpha(0xFFFFFFFF, 0.5f));
        for (int i = 0; i < 18; i++) {
            float yy = cy - 300 + r.nextFloat() * 560;
            c.drawRect(W * 0.35f + r.nextFloat() * W * 0.3f, yy, W + 40, yy + 3 + r.nextFloat() * 4, p);
        }
        // giant shirt number
        int num = x.number;
        p.setTypeface(d.num);
        p.setTextSize(380);
        p.setTextAlign(Paint.Align.CENTER);
        p.setColor(Draw.alpha(att.color2, 0.9f));
        c.drawText(num > 0 ? String.valueOf(num) : "★", W * 0.27f, cy + 140, p);
        c.restore();
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(10);
        p.setColor(0xFFFFFFFF);
        c.drawPath(panel, p);
        p.setStyle(Paint.Style.FILL);
        // name + move name
        float ns = d.fit(x.player, 560, 74, 40, d.head, 1);
        d.text(c, x.player, W * 0.68f, cy - 150, 600, ns, d.head, 0xFFFFFFFF, 1f, true, android.text.Layout.Alignment.ALIGN_CENTER);
        String mv = x.moveName.isEmpty() ? actionAr(x.action) : x.moveName;
        float ms = d.fit(mv, 600, 62, 36, d.head, 1);
        c.save();
        c.rotate(-5, W * 0.68f, cy + 20);
        Draw.pill(c, p, W * 0.68f, cy + 20 + ms * 0.55f, Math.min(660, 80 + mv.length() * ms * 0.62f), ms * 1.6f, 0xFF000000);
        d.text(c, mv + "!", W * 0.68f, cy + 20 - ms * 0.1f, 640, ms, d.head, accent, 1f, false, android.text.Layout.Alignment.ALIGN_CENTER);
        c.restore();
        c.restore();
    }

    private static String actionAr(String a) {
        switch (a) {
            case "carry": return "انطلاقة";
            case "dribble": return "مراوغة";
            case "through_ball": return "بينية قاتلة";
            case "cross": return "عرضية";
            case "header": return "رأسية";
            case "shot": return "تسديدة";
            default: return "تمريرة";
        }
    }

    /** The special shot: the screen darkens, the ball burns, the shot's name slams in — then it flies. */
    private void shotCharge(Canvas c, double t, Script.Beat b, Step x) {
        double since = t - b.start, dur = x.moveStart - b.start;
        if (since < 0 || dur < 0.3 || t > x.moveStart + 0.05) return;
        float a = Math.min(Draw.prog(since, 0, 0.2), 1 - Draw.prog(t, x.moveStart - 0.12, x.moveStart + 0.05));
        p.setStyle(Paint.Style.FILL);
        p.setColor(Draw.alpha(0xFF000000, 0.82f * a));
        c.drawRect(0, 0, W, H, p);
        speedLines(c, t, W / 2f, 900, a, 0xFFFFFFFF);
        // burning ball, growing and shaking
        float grow = Draw.outCubic(Draw.prog(since, 0, dur * 0.8));
        float shake = (float) Math.sin(since * 80) * 8 * grow;
        float r = 70 + 90 * grow;
        float cx = W / 2f + shake, cy = 920;
        for (int k = 0; k < 7; k++) {
            float rr = r * (1.9f - k * 0.13f) * (float) (1 + 0.08 * Math.sin(since * 30 + k));
            int col = k < 2 ? 0xFFE53935 : k < 4 ? 0xFFFF9800 : 0xFFFFEB3B;
            p.setShader(new android.graphics.RadialGradient(cx, cy - k * 6, rr, Draw.alpha(col, 0.55f * a), 0,
                    Shader.TileMode.CLAMP));
            c.drawCircle(cx, cy - k * 6, rr, p);
        }
        p.setShader(new android.graphics.RadialGradient(cx - r * 0.3f, cy - r * 0.3f, r * 1.4f, 0xFFFFFFFF, 0xFFBDBDBD,
                Shader.TileMode.CLAMP));
        p.setAlpha(Math.round(255 * a));
        c.drawCircle(cx, cy, r, p);
        p.setShader(null);
        p.setColor(Draw.alpha(0xFF222222, a));
        c.drawCircle(cx + r * 0.15f, cy + r * 0.1f, r * 0.32f, p);
        // shooter's name + the shot's name
        Step s0 = x;
        d.text(c, s0.player, W / 2f, 470, 900, 60, d.head, 0xFFFFFFFF, a);
        String sn = shotName.isEmpty() ? (s0.moveName.isEmpty() ? "التسديدة النارية" : s0.moveName) : shotName;
        float u = Draw.outBack(Draw.prog(since, dur * 0.35, dur * 0.35 + 0.35));
        if (u > 0) {
            c.save();
            c.translate(W / 2f, 1280);
            c.rotate(-6);
            c.scale(u, u);
            float ss = d.fit(sn, 960, 110, 60, d.head, 2);
            Paint st = new Paint(Paint.ANTI_ALIAS_FLAG);
            d.text(c, sn, 0, -ss * 0.6f, 980, ss, d.head, 0xFFFFEB3B, a, true, android.text.Layout.Alignment.ALIGN_CENTER);
            c.restore();
        }
    }

    /** Impact frames, a burst bubble and the net-breaking moment. */
    private void animeGoal(Canvas c, double t, Script.Beat b) {
        double since = t - b.start;
        // impact frames: inverted flash for a few frames
        if (since < 0.2) {
            boolean inv = ((int) (since * 30)) % 2 == 0;
            p.setColor(inv ? 0xF0FFFFFF : 0xF0000000);
            c.drawRect(0, 0, W, H, p);
            speedLines(c, t, W / 2f, 760, 1.2f, inv ? 0xFF000000 : 0xFFFFFFFF);
        }
        float u = Draw.outBack(Draw.prog(since, 0.05, 0.4));
        float a = 1 - Draw.prog(t, b.end - 0.4, b.end);
        if (u <= 0 || a <= 0) return;
        // jagged burst behind the GOAL text
        android.graphics.Path burst = new android.graphics.Path();
        int pts = 22;
        Random r = new Random(seed + 77);
        for (int i = 0; i < pts * 2; i++) {
            double ang = Math.PI * 2 * i / (pts * 2);
            float rad = (i % 2 == 0 ? 480 : 300 + r.nextFloat() * 70) * u * (float) (1 + 0.03 * Math.sin(since * 25 + i));
            float px = W / 2f + (float) Math.cos(ang) * rad * 1.05f, py = 760 + (float) Math.sin(ang) * rad * 0.62f;
            if (i == 0) burst.moveTo(px, py); else burst.lineTo(px, py);
        }
        burst.close();
        p.setStyle(Paint.Style.FILL);
        p.setColor(Draw.alpha(0xFF000000, a));
        c.save();
        c.translate(14, 14);
        c.drawPath(burst, p);
        c.restore();
        p.setColor(Draw.alpha(0xFFFFEB3B, a));
        c.drawPath(burst, p);
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(9);
        p.setColor(Draw.alpha(0xFF000000, a));
        c.drawPath(burst, p);
        p.setStyle(Paint.Style.FILL);
    }

    /**
     * A cartoon footballer standing on (x, y): boots, socks, shorts, shirt with number, arms, head and hair.
     * Legs and arms swing with the running speed; poses for kicking, celebrating and the keeper.
     */
    private void figure(Canvas c, float x, float y, float h, Anim an, int shirt, int trim, String number, int pose,
                        double t, float dim) {
        float f = an.face;
        float sw = (float) Math.sin(an.phase) * Math.min(1f, an.speed / 3.5f);   // stride
        float hipY = y - h * 0.46f, shY = y - h * 0.78f, headY = y - h * 0.88f;
        float leg = h * 0.46f, lw = h * 0.085f;
        int outline = Draw.alpha(0xFF101010, dim);
        int shorts = Draw.lum(trim) > 0.85 && Draw.lum(shirt) > 0.7 ? 0xFF1A1A1A : trim;
        int socks = shirt;
        // shadow
        p.setStyle(Paint.Style.FILL);
        p.setColor(Draw.alpha(0xFF000000, 0.32f * dim));
        c.drawOval(x - h * 0.24f, y - h * 0.045f, x + h * 0.24f, y + h * 0.045f, p);
        p.setStrokeCap(Paint.Cap.ROUND);
        // legs: back one first
        float a1, a2;   // leg angles (rad, + = forward)
        if (pose == 1) { a1 = -0.35f; a2 = 1.15f; }
        else if (pose == 2) { a1 = 0.25f * sw - 0.1f; a2 = -0.25f * sw + 0.1f; }
        else if (pose == 3) { a1 = -0.28f; a2 = 0.28f; }
        else { a1 = 0.5f * sw; a2 = -0.5f * sw; }
        leg(c, x - f * h * 0.045f, hipY, leg, lw, a2, f, socks, an.skin, dim, outline, true);
        leg(c, x + f * h * 0.045f, hipY, leg, lw, a1, f, socks, an.skin, dim, outline, false);
        // back arm
        float arm = h * 0.3f, aw = h * 0.065f;
        float b1, b2;
        if (pose == 2) { b1 = 2.7f; b2 = -2.7f; }
        else if (pose == 3) { b1 = 1.2f; b2 = -1.2f; }
        else if (pose == 1) { b1 = 1.0f; b2 = -0.9f; }
        else { b1 = -0.7f * sw; b2 = 0.7f * sw; }
        arm(c, x - f * h * 0.12f, shY + h * 0.03f, arm, aw, b2, f, shirt, an.skin, dim, outline);
        // shorts
        p.setStyle(Paint.Style.FILL);
        RectF sh = new RectF(x - h * 0.14f, hipY - h * 0.06f, x + h * 0.14f, hipY + h * 0.1f);
        p.setColor(Draw.alpha(shorts, dim));
        c.drawRoundRect(sh, h * 0.03f, h * 0.03f, p);
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(Math.max(1.5f, h * 0.012f));
        p.setColor(outline);
        c.drawRoundRect(sh, h * 0.03f, h * 0.03f, p);
        // torso (shirt)
        p.setStyle(Paint.Style.FILL);
        RectF tor = new RectF(x - h * 0.15f, shY, x + h * 0.15f, hipY + h * 0.01f);
        p.setColor(Draw.alpha(shirt, dim));
        c.drawRoundRect(tor, h * 0.06f, h * 0.06f, p);
        p.setColor(Draw.alpha(0x33000000, dim));
        c.drawRect(x + f * h * 0.05f, shY + h * 0.03f, x + f * h * 0.15f, hipY, p);   // shading on one side
        p.setColor(Draw.alpha(trim, dim));
        c.drawRect(x - h * 0.15f, hipY - h * 0.035f, x + h * 0.15f, hipY + h * 0.005f, p);   // hem
        p.setStyle(Paint.Style.STROKE);
        p.setColor(outline);
        c.drawRoundRect(tor, h * 0.06f, h * 0.06f, p);
        p.setStyle(Paint.Style.FILL);
        if (number != null && !number.isEmpty() && h > 80) {
            p.setTypeface(d.num);
            p.setTextSize(h * 0.15f);
            p.setColor(Draw.alpha(Draw.on(shirt, trim), dim));
            Draw.line(c, p, number, x, shY + h * 0.2f);
        }
        // neck + head
        p.setColor(Draw.alpha(an.skin, dim));
        c.drawRect(x - h * 0.03f, headY + h * 0.04f, x + h * 0.03f, shY + h * 0.02f, p);
        float hr = h * 0.098f;
        c.drawCircle(x, headY, hr, p);
        // hair
        p.setColor(Draw.alpha(an.hair, dim));
        if (an.hairStyle == 0) c.drawArc(new RectF(x - hr * 1.05f, headY - hr * 1.1f, x + hr * 1.05f, headY + hr * 0.9f), 180, 180, true, p);
        else if (an.hairStyle == 1) {
            c.drawArc(new RectF(x - hr * 1.05f, headY - hr * 1.15f, x + hr * 1.05f, headY + hr), 160, 220, true, p);
            c.drawCircle(x - f * hr * 0.75f, headY + hr * 0.1f, hr * 0.45f, p);
        } else c.drawArc(new RectF(x - hr, headY - hr * 1.3f, x + hr, headY + hr * 0.4f), 190, 160, true, p);
        // eye (looking where he runs)
        p.setColor(Draw.alpha(0xFF101010, dim));
        c.drawCircle(x + f * hr * 0.45f, headY + hr * 0.1f, Math.max(1.5f, hr * 0.14f), p);
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(Math.max(1.5f, h * 0.012f));
        p.setColor(outline);
        c.drawCircle(x, headY, hr, p);
        p.setStyle(Paint.Style.FILL);
        // front arm
        arm(c, x + f * h * 0.12f, shY + h * 0.03f, arm, aw, b1, f, shirt, an.skin, dim, outline);
    }

    private void leg(Canvas c, float hx, float hy, float len, float w, float ang, float f, int sock, int skin, float dim,
                     int outline, boolean back) {
        // thigh then shin (knee bends backwards when the leg swings back)
        float kneeA = ang, shinA = ang - Math.max(0, -ang) * 1.1f - 0.05f;
        float kx = hx + f * (float) Math.sin(kneeA) * len * 0.5f, ky = hy + (float) Math.cos(kneeA) * len * 0.5f;
        float fx = kx + f * (float) Math.sin(shinA) * len * 0.5f, fy = ky + (float) Math.cos(shinA) * len * 0.5f;
        int skinLeg = skin;
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(w + Math.max(2, w * 0.25f));
        p.setColor(outline);
        c.drawLine(hx, hy, kx, ky, p);
        c.drawLine(kx, ky, fx, fy, p);
        p.setStrokeWidth(w);
        p.setColor(Draw.alpha(back ? Draw.mix(skinLeg, 0xFF000000, 0.15f) : skinLeg, dim));
        c.drawLine(hx, hy, kx, ky, p);
        p.setColor(Draw.alpha(back ? Draw.mix(sock, 0xFF000000, 0.2f) : sock, dim));
        c.drawLine(kx, ky, fx, fy, p);
        // boot
        p.setStyle(Paint.Style.FILL);
        p.setColor(Draw.alpha(0xFF151515, dim));
        c.drawOval(fx - w * 0.7f + f * w * 0.4f, fy - w * 0.45f, fx + w * 0.7f + f * w * 0.4f, fy + w * 0.45f, p);
    }

    private void arm(Canvas c, float sx, float sy, float len, float w, float ang, float f, int sleeve, int skin, float dim,
                     int outline) {
        float ex = sx + f * (float) Math.sin(ang) * len * 0.5f, ey = sy + (float) Math.cos(ang) * len * 0.5f;
        float hx = ex + f * (float) Math.sin(ang * 0.8f + 0.25f) * len * 0.5f, hy = ey + (float) Math.cos(ang * 0.8f + 0.25f) * len * 0.5f;
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeCap(Paint.Cap.ROUND);
        p.setStrokeWidth(w + Math.max(2, w * 0.25f));
        p.setColor(outline);
        c.drawLine(sx, sy, ex, ey, p);
        c.drawLine(ex, ey, hx, hy, p);
        p.setStrokeWidth(w);
        p.setColor(Draw.alpha(sleeve, dim));
        c.drawLine(sx, sy, ex, ey, p);
        p.setColor(Draw.alpha(skin, dim));
        c.drawLine(ex, ey, hx, hy, p);
        p.setStyle(Paint.Style.FILL);
    }

    // ================================================================== 3D

    /** 0 → 1 over the whole move (first touch → ball in the net), eased. */
    private float moveProgress(double t) {
        if (steps.isEmpty()) return 0;
        double a = steps.get(0).moveStart, b = steps.get(steps.size() - 1).moveEnd;
        return Draw.inOut((t - a) / Math.max(0.1, b - a));
    }

    /** 0 → 1 while the keeper dives (from just after the shot is struck). */
    private float diveProgress(double t) {
        if (keeperDive == 0 || steps.isEmpty()) return 0;
        Step last = steps.get(steps.size() - 1);
        double a = last.moveStart + (last.moveEnd - last.moveStart) * 0.25;
        return Draw.outCubic((t - a) / 0.55);
    }

    private void render3d(Canvas c, double t, int bi, float[] bp) {
        if (r3 == null) {
            r3 = new R3(720, 1280);
            tex = Model3D.pitchTexture(16, grass1, grass2, 0xFF1D5E30, lineCol, texSize);
            frame3d = android.graphics.Bitmap.createBitmap(720, 1280, android.graphics.Bitmap.Config.ARGB_8888);
        }
        Script.Beat b = beat(bi);
        // camera: behind the attack, low and close like a sports anime; higher for the replay
        boolean wide = b.role.equals("replay") || b.role.equals("outro");
        float dist = camL * (wide ? 0.5f : 0.34f), height = camL * (wide ? 0.42f : 0.13f) + 2.2f;
        float ex = camX - dist, ey = camY + (camY - PW / 2) * 0.12f, ez = height;
        float tx = camX + camL * 0.1f, ty = camY, tz = 0.6f;
        if (b.role.equals("goal")) {   // swing round to look into the net from the side of the shot
            double since = t - b.start;
            float u = Draw.inOut(since / 1.6);
            float side = (steps.isEmpty() || steps.get(steps.size() - 1).fy < PW / 2) ? -1 : 1;
            ex = PL - 15 + 6 * u; ey = PW / 2 + side * (6 + 10 * u); ez = 3.2f - 1.2f * u;
            tx = PL; ty = PW / 2; tz = 1.2f;
            if (since < 0.7) {   // shake
                float amp = (float) (0.5 * (1 - since / 0.7));
                ex += (float) Math.sin(since * 70) * amp;
                ez += (float) Math.cos(since * 53) * amp;
            }
        }
        r3.lookAt(ex, ey, ez, tx, ty, tz, 52);
        r3.ground(tex, texSize[0], texSize[1], -10, -10, 16, 0xFF0A1428, 0xFF3A5E91, 0xFF151C2B, seed);
        // move trails painted on the grass
        trails3d(t, bi);
        float bulge = 0;
        if (goalBeat >= 0) {
            double since = t - s.beats.get(goalBeat).start;
            if (since > 0 && since < 1.2) bulge = (float) (1.3 * Math.sin(Math.min(1, since / 0.12) * Math.PI / 2) * Math.exp(-since * 3));
        }
        Model3D.boards(r3, accent);
        Model3D.goal(r3, PL, 1, bulge);
        Model3D.goal(r3, 0, -1, 0);
        players3d(t, bp, bi);
        float spin = (float) (t * 9);
        Model3D.ball(r3, bp[0], bp[1], 0.22f + bp[2], 0.22f, spin);
        frame3d.setPixels(r3.color, 0, 720, 0, 0, 720, 1280);
        c.drawBitmap(frame3d, null, new RectF(0, 0, W, H), bmpPaint);
        if (wide && b.role.equals("replay")) {   // darken a little so the move's path stands out
            p.setStyle(Paint.Style.FILL);
            p.setColor(0x55000000);
            c.drawRect(0, 0, W, H, p);
        }
    }

    private void trails3d(double t, int bi) {
        boolean replay = replayBeat >= 0 && bi >= replayBeat;
        double rs = replay ? s.beats.get(replayBeat).start : 0;
        int col = replay ? accent : Draw.mix(accent, 0xFFFFFFFF, 0.25f);
        for (int i = 0; i < steps.size(); i++) {
            Step x = steps.get(i);
            float u = replay ? Draw.prog(t, rs + 0.3 + i * 0.45, rs + 0.8 + i * 0.45)
                    : Draw.clamp((t - x.moveStart) / Math.max(1e-3, x.moveEnd - x.moveStart));
            if (u <= 0) continue;
            float ex2 = x.fx + (x.tx - x.fx) * u, ey2 = x.fy + (x.ty - x.fy) * u;
            int seg = 12;
            for (int k = 0; k < seg; k++) {
                if (x.action.equals("carry") || x.action.equals("dribble") || k % 2 == 0) {
                    float a0 = (float) k / seg, a1 = (float) (k + 1) / seg;
                    Model3D.thinLine(r3, x.fx + (ex2 - x.fx) * a0, x.fy + (ey2 - x.fy) * a0, 0.03f,
                            x.fx + (ex2 - x.fx) * a1, x.fy + (ey2 - x.fy) * a1, 0.03f, col);
                }
            }
        }
    }

    private static final class P3 { float x, y; String key, name; int kind; boolean attacker, gk, hl; int number; }

    private final List<P3> lastPlayers = new ArrayList<>();

    private void players3d(double t, float[] bp, int bi) {
        boolean replay = replayBeat >= 0 && bi >= replayBeat;
        Script.Beat b = beat(bi);
        int cur = b.role.equals("step") ? b.ref : -1;
        String carrier = cur >= 0 && cur < steps.size() ? steps.get(cur).player : "";
        String receiver = cur >= 0 && cur + 1 < steps.size() ? steps.get(cur + 1).player : "";
        boolean scored = goalBeat >= 0 && t >= s.beats.get(goalBeat).start;
        String scorerName = steps.isEmpty() ? "" : steps.get(steps.size() - 1).player;
        List<P3> ps = new ArrayList<>();
        for (int i = 0; i < 11; i++) {
            P3 q = new P3(); q.x = defPos[i][0]; q.y = defPos[i][1]; q.key = "d" + i; q.gk = i == 0; ps.add(q);
        }
        for (int i = 0; i < 10 - Math.min(10, named.size()); i++) {
            P3 q = new P3(); q.x = matePos[i][0]; q.y = matePos[i][1]; q.key = "m" + i; q.attacker = true; ps.add(q);
        }
        P3 gk = new P3(); gk.x = 4; gk.y = PW / 2 + (bp[1] - PW / 2) * 0.1f; gk.key = "gk"; gk.gk = true; gk.attacker = true; ps.add(gk);
        for (String n : named) {
            float[] pp = posOf(n, t);
            if (pp == null) continue;
            P3 q = new P3(); q.x = pp[0]; q.y = pp[1]; q.key = "n:" + n; q.name = n; q.attacker = true;
            q.hl = n.equals(carrier) || n.equals(receiver) || (b.role.equals("goal") && n.equals(scorerName));
            for (Step x : steps) if (x.player.equals(n) && x.number > 0) q.number = x.number;
            ps.add(q);
        }
        lastPlayers.clear();
        lastPlayers.addAll(ps);
        float S = 1.22f;
        for (P3 q : ps) {
            if (Math.hypot(q.x - r3.ex, q.y - r3.ey) < 3.2) continue;   // too close to the lens
            float[] on = r3.project(q.x, q.y, 1);
            boolean visible = on[2] > 0 && on[0] > -160 && on[0] < r3.w + 160 && on[1] > -200 && on[1] < r3.h + 400;
            Anim an = anims.get(q.key);
            if (an == null) {
                an = new Anim();
                Random ar = new Random(q.key.hashCode() * 31L + seed);
                an.skin = SKINS[ar.nextInt(SKINS.length)];
                an.hair = HAIRS[ar.nextInt(HAIRS.length)];
                an.phase = ar.nextFloat() * 6f;
                an.yaw = q.attacker ? 0 : (float) Math.PI;
                anims.put(q.key, an);
            }
            float v = 0, mvx = 0, mvy = 0;
            if (!Float.isNaN(an.x)) { mvx = q.x - an.x; mvy = q.y - an.y; v = (float) Math.hypot(mvx, mvy) * Producer.FPS; }
            an.speed += (v - an.speed) * 0.25f;
            an.phase += Math.min(9, an.speed) * 0.095f;
            an.x = q.x; an.y = q.y;
            // facing: where he runs, or the ball when standing
            float want = v > 0.8f ? (float) Math.atan2(mvy, mvx) : (float) Math.atan2(bp[1] - q.y, bp[0] - q.x);
            float dyaw = (float) Math.atan2(Math.sin(want - an.yaw), Math.cos(want - an.yaw));
            an.yaw += dyaw * 0.18f;
            // pose
            int kind = Model3D.RUN;
            float k = 0;
            if (q.name != null) for (Step x : steps) {
                if (!x.player.equals(q.name)) continue;
                double a = x.moveStart - 0.22, e = x.moveStart + 0.2;
                if (t >= a && t <= e) { kind = x.action.equals("header") ? Model3D.HEADER : Model3D.KICK; k = (float) ((t - a) / (e - a)); }
            }
            if (scored && q.attacker && !q.gk && (scorerName.equals(q.name) || q.name == null)) kind = Model3D.CELEBRATE;
            if (q.gk && kind == Model3D.RUN && an.speed < 2.5f) kind = q.attacker ? Model3D.IDLE : Model3D.KEEPER;
            if (q.gk && !q.attacker && diveProgress(t) > 0) {
                kind = keeperDive < 0 ? Model3D.DIVE_L : Model3D.DIVE_R;
                k = diveProgress(t);
            }
            if (kind == Model3D.RUN && an.speed < 0.4f) kind = Model3D.IDLE;
            int shirt = q.gk ? (q.attacker ? Draw.mix(att.color, 0xFF222222, 0.5f) : keeperCol) : (q.attacker ? att.color : def.color);
            int trim = q.attacker ? att.color2 : def.color2;
            int shorts = q.gk ? 0xFF1A1A1A : trim;
            int[] cols = {an.skin, shirt, shorts, shirt, 0xFF111111, an.hair, 0xFFFFFFFF, 0xFF101010, trim};
            if (replay) for (int i = 0; i < cols.length; i++) cols[i] = R3.scale(cols[i], 0.7f);
            if (visible)
                Model3D.footballer(r3, q.x, q.y, an.yaw, S * (q.hl ? 1.06f : 1f), Model3D.pose(kind, an.phase, an.speed, k), cols);
        }
    }

    /** Names above the players involved right now. */
    private void nameTags(Canvas c, double t, int bi) {
        boolean replay = replayBeat >= 0 && bi >= replayBeat;
        if (replay) return;
        float kk = (float) W / r3.w;
        for (P3 q : lastPlayers) {
            if (q.name == null || !q.hl) continue;
            float[] hp = r3.project(q.x, q.y, 2.75f);
            if (hp[2] <= 0) continue;
            float hx = hp[0] * kk, hy = hp[1] * kk;
            if (hx < -100 || hx > W + 100 || hy < 0 || hy > H) continue;
            float tw = Math.min(560, 70 + q.name.length() * 22);
            float ty = hy - 40;
            float nx = cl(hx, tw / 2 + 10, W - tw / 2 - 10);
            Draw.pill(c, p, nx, ty, tw, 58, 0xE6000000);
            p.setColor(accent);
            c.drawRect(nx - tw / 2 + 18, ty + 22, nx + tw / 2 - 18, ty + 26, p);
            float ns = d.fit(q.name, (int) tw - 24, 34, 20, d.body, 1);
            d.text(c, q.name, nx, ty - ns * 0.68f, (int) tw - 24, ns, d.body, 0xFFFFFFFF, 1f, false, Layout.Alignment.ALIGN_CENTER);
            // little arrow down to the player
            Path ar = new Path();
            ar.moveTo(hx - 12, ty + 29);
            ar.lineTo(hx + 12, ty + 29);
            ar.lineTo(hx, ty + 45);
            ar.close();
            p.setColor(0xE6000000);
            c.drawPath(ar, p);
        }
    }

    private void drawBall(Canvas c, float[] bp) {
        float[] g = scr(bp[0], bp[1]);
        float k = ppm(bp[0], bp[1]);
        float r = Math.max(9, Math.min(20, k * 0.55f)) * (1 + bp[2] * 0.05f);
        p.setStyle(Paint.Style.FILL);
        p.setColor(0x66000000);
        c.drawOval(g[0] - r, g[1] - r * 0.45f, g[0] + r, g[1] + r * 0.45f, p);
        float by = g[1] - bp[2] * k * 0.9f - r * 0.6f;
        p.setShader(new RadialGradient(g[0] - r * 0.3f, by - r * 0.3f, r * 1.4f, 0xFFFFFFFF, 0xFFBDBDBD, Shader.TileMode.CLAMP));
        c.drawCircle(g[0], by, r, p);
        p.setShader(null);
        p.setColor(0xFF222222);
        c.drawCircle(g[0] + r * 0.15f, by + r * 0.1f, r * 0.32f, p);
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(2);
        c.drawCircle(g[0], by, r, p);
        p.setStyle(Paint.Style.FILL);
    }

    // ------------------------------------------------------------------ camera

    private void updateCamera(double t, float[] bp, int bi) {
        Script.Beat b = beat(bi);
        float tx, ty, tl;
        switch (b.role) {
            case "intro": {
                float u = Draw.inOut(Draw.prog(t, b.start + 0.6, b.end));
                tx = 52.5f + (bp[0] + 8 - 52.5f) * u;
                ty = 34 + (bp[1] - 34) * 0.5f * u;
                tl = 118 - (118 - 58) * u;
                break;
            }
            case "goal":
                tx = PL - 14; ty = 34 + (bp[1] - 34) * 0.3f; tl = 44; break;
            case "replay": case "outro": {
                float minX = PL, maxX = PL;
                for (Step x : steps) { minX = Math.min(minX, Math.min(x.fx, x.tx)); }
                tl = Math.max(58, Math.min(118, (maxX - minX) + 22));
                tx = (minX + maxX) / 2 + 2; ty = 34; break;
            }
            default:
                tx = bp[0] + 9; ty = 34 + (bp[1] - 34) * 0.55f; tl = 56;
        }
        if (t < 0.05) { camX = tx; camY = ty; camL = tl; }
        float rate = b.role.equals("goal") ? 0.09f : 0.06f;
        camL += (tl - camL) * rate;
        camX += (tx - camX) * rate;
        camY += (ty - camY) * rate;
        // keep the view on the pitch
        float L = camL, Wd = wd();
        camX = L >= PL + 12 ? PL / 2 : cl(camX, L / 2 - 6, PL + 8 - L / 2);
        camY = Wd >= PW + 8 ? PW / 2 : cl(camY, Wd / 2 - 4, PW + 4 - Wd / 2);
    }

    // ------------------------------------------------------------------ overlays

    private void hud(Canvas c, double t, int bi) {
        boolean scored = goalBeat >= 0 && t >= s.beats.get(goalBeat).start;
        int sh = scoreH + (scored && homeScores ? 1 : 0), sa = scoreA + (scored && !homeScores ? 1 : 0);
        float a = Draw.prog(t, 0.2, 0.7);
        if (outroBeat >= 0 && bi >= outroBeat) a = 1 - Draw.prog(t, s.beats.get(outroBeat).start, s.beats.get(outroBeat).start + 0.4);
        if (a <= 0) return;
        float cy = 150, w = 560;
        RectF r = new RectF(W / 2f - w / 2, cy - 44, W / 2f + w / 2, cy + 44);
        Draw.round(c, p, r, 22, Draw.alpha(0xF0101010, a));
        // team chips
        RectF hl = new RectF(r.left, r.top, r.left + 170, r.bottom), ar = new RectF(r.right - 170, r.top, r.right, r.bottom);
        p.setColor(Draw.alpha(home.color, a));
        c.drawRoundRect(hl, 22, 22, p);
        c.drawRect(hl.left + 30, hl.top, hl.right, hl.bottom, p);
        p.setColor(Draw.alpha(away.color, a));
        c.drawRoundRect(ar, 22, 22, p);
        c.drawRect(ar.left, ar.top, ar.right - 30, ar.bottom, p);
        p.setTypeface(d.num);
        p.setTextSize(40);
        p.setColor(Draw.alpha(Draw.on(home.color, home.color2), a));
        Draw.line(c, p, home.code, hl.centerX(), cy + 14);
        p.setColor(Draw.alpha(Draw.on(away.color, away.color2), a));
        Draw.line(c, p, away.code, ar.centerX(), cy + 14);
        // score (pops when it changes)
        float pop = 1;
        if (scored) {
            double since = t - s.beats.get(goalBeat).start;
            pop = 1 + 0.35f * (float) Math.max(0, 1 - since / 0.5);
        }
        p.setTextSize(52 * pop);
        p.setColor(Draw.alpha(0xFFFFFFFF, a));
        Draw.line(c, p, sh + " - " + sa, W / 2f, cy + 18 * pop);
        if (!minute.isEmpty()) {
            Draw.pill(c, p, W / 2f, cy + 78, 130, 50, Draw.alpha(accent, a));
            p.setTextSize(32);
            p.setColor(Draw.alpha(Draw.on(accent, 0xFF111111), a));
            Draw.line(c, p, minute, W / 2f, cy + 89);
        }
        d.text(c, "إعادة رسم توضيحية", W / 2f, cy + 112, 600, 26, d.body, 0xCCFFFFFF, a * 0.8f);
        watermark(c, cy + 182);
    }

    private void titleCard(Canvas c, double t, Script.Beat b) {
        float in = Draw.outCubic(Draw.prog(t, b.start, b.start + 0.6));
        float out = 1 - Draw.prog(t, b.end - 0.45, b.end);
        float a = Math.min(in, out);
        if (a <= 0) return;
        float y = 520 + (1 - in) * 80;
        p.setStyle(Paint.Style.FILL);
        p.setColor(Draw.alpha(0xCC000000, a));
        c.drawRect(0, y - 40, W, y + 560, p);
        p.setColor(Draw.alpha(accent, a));
        c.drawRect(0, y - 40, W, y - 30, p);
        d.text(c, competition, W / 2f, y, 960, 44, d.body, accent, a);
        String vs = home.name + "  ×  " + away.name;
        float sz = d.fit(vs, 960, 76, 48, d.head, 2);
        float h = d.text(c, vs, W / 2f, y + 80, 960, sz, d.head, 0xFFFFFFFF, a);
        String sub = date + (minute.isEmpty() ? "" : "  ·  الدقيقة " + minute.replace("'", ""));
        d.text(c, sub, W / 2f, y + 110 + h, 960, 40, d.body, 0xDDFFFFFF, a);
        d.jersey(c, p, W / 2f - 200, y + 340 + h, 120, home.color, home.color2, "", a);
        d.jersey(c, p, W / 2f + 200, y + 340 + h, 120, away.color, away.color2, "", a);
        p.setTypeface(d.num);
        p.setTextSize(64);
        p.setColor(Draw.alpha(0xFFFFFFFF, a));
        Draw.line(c, p, scoreH + " - " + scoreA, W / 2f, y + 362 + h);
    }

    private void goalMoment(Canvas c, double t, Script.Beat b) {
        double since = t - b.start;
        // flash
        if (since < 0.35) {
            p.setColor(Draw.alpha(0xFFFFFFFF, (float) (0.65 * (1 - since / 0.35))));
            c.drawRect(0, 0, W, H, p);
        }
        int[] cols = {att.color, att.color2, accent, 0xFFFFFFFF};
        Draw.confetti(c, p, since, seed + 3, cols, 110, H * 0.75f);
        float sc = Draw.outBack(Draw.prog(since, 0.05, 0.45));
        float a = 1 - Draw.prog(t, b.end - 0.4, b.end);
        if (sc <= 0 || a <= 0) return;
        c.save();
        c.translate(W / 2f, 760);
        c.scale(sc, sc);
        c.rotate(-6);
        String g = "جووووول";
        Paint st = new Paint(Paint.ANTI_ALIAS_FLAG);
        st.setTypeface(d.head);
        st.setTextSize(190);
        st.setTextAlign(Paint.Align.CENTER);
        st.setStyle(Paint.Style.STROKE);
        st.setStrokeWidth(22);
        st.setStrokeJoin(Paint.Join.ROUND);
        st.setColor(Draw.alpha(0xFF000000, a));
        c.drawText(g, 0, 60, st);
        st.setStyle(Paint.Style.FILL);
        st.setShader(new LinearGradient(0, -120, 0, 80, 0xFFFFFFFF, accent, Shader.TileMode.CLAMP));
        st.setAlpha(Math.round(255 * a));
        c.drawText(g, 0, 60, st);
        c.restore();
        if (!scorer.isEmpty()) {
            float u = Draw.outCubic(Draw.prog(since, 0.35, 0.8));
            Draw.pill(c, p, W / 2f, 930 + (1 - u) * 40, Math.min(980, 160 + scorer.length() * 40), 96, Draw.alpha(att.color, u * a));
            d.text(c, scorer, W / 2f, 900 + (1 - u) * 40, 940, 56, d.head, Draw.on(att.color, att.color2), u * a, false,
                    Layout.Alignment.ALIGN_CENTER);
        }
    }

    private void replayLabel(Canvas c, double t, Script.Beat b) {
        float a = Draw.window(t, b.start, b.end, 0.3, 0.3);
        Draw.pill(c, p, 250, 420, 380, 66, Draw.alpha(0xE6000000, a));
        p.setColor(Draw.alpha(0xFFFF3B30, a * (0.5f + 0.5f * (float) Math.abs(Math.sin(t * 4)))));
        c.drawCircle(105, 420, 12, p);
        d.text(c, "مسار الهجمة كاملة", 270, 396, 300, 32, d.body, 0xFFFFFFFF, a, false, Layout.Alignment.ALIGN_CENTER);
        // touch numbers along the move
        double rs = b.start;
        for (int i = 0; i < steps.size(); i++) {
            float u = Draw.outBack(Draw.prog(t, rs + 0.3 + i * 0.45, rs + 0.6 + i * 0.45));
            if (u <= 0) continue;
            Step x = steps.get(i);
            float[] sp = scr(x.fx, x.fy);
            p.setColor(Draw.alpha(accent, a));
            c.drawCircle(sp[0], sp[1], 26 * u, p);
            p.setTypeface(d.num);
            p.setTextSize(28 * u);
            p.setColor(Draw.alpha(0xFF111111, a));
            Draw.line(c, p, String.valueOf(i + 1), sp[0], sp[1] + 10 * u);
            if (!x.player.isEmpty() && (i == 0 || !x.player.equals(steps.get(i - 1).player)))
                d.text(c, x.player, sp[0], sp[1] + 30, 300, 28, d.body, 0xFFFFFFFF, a * u);
        }
    }
}
