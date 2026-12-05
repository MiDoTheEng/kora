package app.kora;

import android.content.ContentResolver;
import android.content.ContentValues;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.net.Uri;
import android.os.Environment;
import android.provider.MediaStore;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.io.FileInputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;
import java.util.Random;

/** Script in, finished Short out: voice → timing → sound mix → frames → MP4 → Movies/Kora. */
final class Producer {
    static final int FPS = 30;
    static final double MAX_SECONDS = 175;

    interface Listener { void onStatus(String text, float progress, Bitmap preview); }

    static final class Result {
        Uri uri;
        String title, description;
        double seconds;
    }

    private final Context c;
    private final Script s;
    private final Listener l;
    volatile boolean cancelled;

    Producer(Context c, Script s, Listener l) {
        this.c = c.getApplicationContext();
        this.s = s;
        this.l = l;
    }

    Result run() throws Exception {
        long seed = System.nanoTime();
        Random r = new Random(seed);
        float speed = Prefs.speed(c);

        // ---- 1. voice for every beat that speaks
        status("بسجّل التعليق…", 0.05f);
        java.util.List<String> lines = new java.util.ArrayList<>();
        int[] moods = new int[s.beats.size()];
        for (int i = 0; i < s.beats.size(); i++) { lines.add(s.beats.get(i).say); moods[i] = s.beats.get(i).mood; }
        float[][] clips = Tts.speakAll(c, lines, moods);
        check();
        for (int i = 0; i < clips.length; i++) {
            if (clips[i] == null) continue;
            float[] x = AudioTools.trim(clips[i]);
            AudioTools.normalize(x);
            if (moods[i] != Tts.GOAL) x = AudioTools.stretch(x, speed);
            clips[i] = x;
        }

        // ---- 2. timing (the anime look needs room for cut-ins and the charged shot)
        Draw d = new Draw(c);
        String handle = Prefs.s(c, Prefs.HANDLE);
        Scene scene = s.kind.equals("goal") ? new GoalScene(c, s, d, handle, seed)
                : s.kind.equals("stats") ? new StatsScene(c, s, d, handle, seed)
                : new QuizScene(c, s, d, handle, seed);
        boolean anime = scene instanceof GoalScene && ((GoalScene) scene).anime;
        if (anime) {
            int lastStep = -1;
            for (int i = 0; i < s.beats.size(); i++) if (s.beats.get(i).role.equals("step")) lastStep = i;
            for (int i = 0; i < s.beats.size(); i++) {
                Script.Beat b = s.beats.get(i);
                if (b.role.equals("step")) b.minDur = Math.max(b.minDur, i == lastStep ? 3.0 : 2.1);
            }
        }
        double t = 0.2;
        for (int i = 0; i < s.beats.size(); i++) {
            Script.Beat b = s.beats.get(i);
            b.start = t;
            double lead = b.role.equals("goal") ? 0.25 : b.role.equals("step") ? 0.05 : 0.15;
            b.voiceStart = t + lead;
            b.voiceEnd = clips[i] == null ? b.voiceStart : b.voiceStart + (double) clips[i].length / AudioTools.SR;
            double tail = b.role.equals("step") ? 0.08 : 0.3;
            b.end = Math.max(t + b.minDur, b.voiceEnd + tail);
            t = b.end;
        }
        double total = t + 0.4;
        if (total > MAX_SECONDS) throw new Exception("This would be " + (int) total + " seconds — too long for a Short. Shorten the script.");

        // ---- 3. sound
        check();
        status("بعمل الصوت والمزيكا…", 0.34f);
        int n = (int) (total * AudioTools.SR);
        float[] voice = new float[n];
        for (int i = 0; i < s.beats.size(); i++)
            if (clips[i] != null) Sfx.add(voice, clips[i], (int) (s.beats.get(i).voiceStart * AudioTools.SR), 1f);
        float[] fx = new float[n];
        for (Script.Beat b : s.beats) {
            int at = (int) (b.start * AudioTools.SR);
            switch (b.sfx) {
                case "whoosh": Sfx.add(fx, Sfx.whoosh(r), at - AudioTools.SR / 10, 0.5f); break;
                case "ding": Sfx.add(fx, Sfx.ding(), at, 0.55f); break;
                case "pop": Sfx.add(fx, Sfx.pop(), at, 0.5f); break;
                case "kick": Sfx.add(fx, Sfx.kick(r), at + (int) (0.12 * AudioTools.SR), 0.55f); break;
                case "goal":
                    if (anime) Sfx.add(fx, Sfx.boom(), at, 0.8f);
                    Sfx.add(fx, Sfx.kick(r), at - (int) (0.45 * AudioTools.SR), 0.7f);
                    Sfx.add(fx, Sfx.roar(r), at - AudioTools.SR / 20, 0.6f);
                    break;
                case "tick": {
                    int secs = (int) Math.floor(b.end - b.start + 0.01);
                    for (int k = 0; k < secs; k++)
                        Sfx.add(fx, Sfx.tick(k == secs - 1), at + k * AudioTools.SR, 0.6f);
                    break;
                }
                default:
            }
        }
        if (anime) {   // whoosh on every cut-in, a rising charge before the special shot
            int lastStep = -1;
            for (int i = 0; i < s.beats.size(); i++) if (s.beats.get(i).role.equals("step")) lastStep = i;
            for (int i = 0; i < s.beats.size(); i++) {
                Script.Beat b = s.beats.get(i);
                if (!b.role.equals("step")) continue;
                int at = (int) (b.start * AudioTools.SR);
                if (i == lastStep) Sfx.add(fx, Sfx.riser(r, Math.max(0.6, b.end - b.start - 0.4)), at, 0.5f);
                else Sfx.add(fx, Sfx.whoosh(r), at, 0.55f);
            }
        }
        float[] mix = new float[n];
        boolean music = !Prefs.s(c, Prefs.MUSIC).equals("off");
        float[] bed = music ? Sfx.music(n, seed, s.kind.equals("quiz")) : null;
        float[] crowd = s.kind.equals("goal") ? Sfx.crowdBed(n, r) : null;
        // duck the music under the voice
        float env = 0;
        float attack = 1f / (AudioTools.SR * 0.02f), release = 1f / (AudioTools.SR * 0.35f);
        int fadeIn = AudioTools.SR / 2, fadeOut = (int) (AudioTools.SR * 1.2);
        for (int i = 0; i < n; i++) {
            float a = Math.abs(voice[i]);
            env += (a > env ? attack * 40 : release) * (a - env);
            float duck = 1 - 0.65f * Math.min(1, env * 10);
            float edge = Math.min(1f, (float) i / fadeIn) * Math.min(1f, (float) (n - i) / fadeOut);
            float v = voice[i] + fx[i];
            if (bed != null) v += bed[i] * (s.kind.equals("goal") ? 0.07f : 0.11f) * duck * edge;
            if (crowd != null) v += crowd[i] * 0.05f * edge;
            mix[i] = v;
        }
        float peak = 0;
        for (float v : mix) peak = Math.max(peak, Math.abs(v));
        float g = peak > 0.97f ? 0.97f / peak : 1f;
        short[] pcm = new short[n];
        for (int i = 0; i < n; i++) pcm[i] = (short) Math.max(-32767, Math.min(32767, mix[i] * g * 32767));
        AudioTools.Aac aac = AudioTools.encodeAac(pcm);

        // ---- 4. video
        scene.timed(total);
        File out = new File(c.getCacheDir(), "render.mp4");
        if (out.exists()) out.delete();
        Bitmap frame = Bitmap.createBitmap(Draw.W, Draw.H, Bitmap.Config.ARGB_8888);
        Canvas cv = new Canvas(frame);
        int frames = (int) Math.ceil(total * FPS);
        VideoEncoder ve = VideoEncoder.open(out, aac);
        boolean ok = false;
        try {
            for (int f = 0; f < frames; f++) {
                if (cancelled) throw new InterruptedException();
                cv.drawColor(0xFF000000);
                scene.draw(cv, (double) f / FPS);
                ve.frame(frame, (long) f * 1_000_000_000L / FPS);
                if (f % 15 == 0) {
                    Bitmap pv = Bitmap.createScaledBitmap(frame, 270, 480, true);
                    l.onStatus("برسم الفيديو… " + (int) (100f * f / frames) + "%", 0.36f + 0.6f * f / frames, pv);
                }
            }
            ve.finish();
            ok = true;
        } finally {
            if (!ok) ve.release();
            frame.recycle();
        }

        // ---- 5. save
        status("بحفظ…", 0.98f);
        String name = "Kora_" + new SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(new Date()) + ".mp4";
        Uri uri = save(out, name);
        out.delete();
        Result res = new Result();
        res.uri = uri;
        res.title = s.title;
        res.description = s.fullDescription(handle);
        res.seconds = total;
        addHistory(c, s, res);
        return res;
    }

    private void status(String t, float p) { l.onStatus(t, p, null); }

    private void check() throws InterruptedException { if (cancelled) throw new InterruptedException(); }

    private Uri save(File src, String name) throws Exception {
        ContentResolver cr = c.getContentResolver();
        ContentValues v = new ContentValues();
        v.put(MediaStore.Video.Media.DISPLAY_NAME, name);
        v.put(MediaStore.Video.Media.MIME_TYPE, "video/mp4");
        v.put(MediaStore.Video.Media.RELATIVE_PATH, Environment.DIRECTORY_MOVIES + "/Kora");
        v.put(MediaStore.Video.Media.IS_PENDING, 1);
        Uri uri = cr.insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, v);
        if (uri == null) throw new Exception("Could not save to Movies.");
        try (InputStream in = new FileInputStream(src); OutputStream o = cr.openOutputStream(uri)) {
            if (o == null) throw new Exception("Could not save to Movies.");
            byte[] buf = new byte[65536];
            int k;
            while ((k = in.read(buf)) > 0) o.write(buf, 0, k);
        }
        v.clear();
        v.put(MediaStore.Video.Media.IS_PENDING, 0);
        cr.update(uri, v, null, null);
        return uri;
    }

    // ------------------------------------------------------------------ history

    static JSONArray history(Context c) {
        try { return new JSONArray(Prefs.s(c, Prefs.HISTORY, "[]")); } catch (Exception e) { return new JSONArray(); }
    }

    private static void addHistory(Context c, Script s, Result r) {
        try {
            JSONArray h = history(c);
            h.put(new JSONObject()
                    .put("t", System.currentTimeMillis())
                    .put("kind", s.kind)
                    .put("uri", r.uri.toString())
                    .put("title", r.title)
                    .put("desc", r.description)
                    .put("sec", r.seconds)
                    .put("script", s.toJson()));
            JSONArray trimmed = new JSONArray();
            for (int i = Math.max(0, h.length() - 300); i < h.length(); i++) trimmed.put(h.get(i));
            Prefs.put(c, Prefs.HISTORY, trimmed.toString());
        } catch (Exception ignored) { }
    }

    static void removeHistory(Context c, long t) {
        JSONArray h = history(c), out = new JSONArray();
        for (int i = 0; i < h.length(); i++) {
            JSONObject e = h.optJSONObject(i);
            if (e != null && e.optLong("t") != t) out.put(e);
        }
        Prefs.put(c, Prefs.HISTORY, out.toString());
    }
}
