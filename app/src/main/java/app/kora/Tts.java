package app.kora;

import android.content.Context;
import android.os.Bundle;
import android.speech.tts.TextToSpeech;
import android.speech.tts.UtteranceProgressListener;
import android.util.Base64;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TimeZone;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The commentary voice, from three free sources:
 *  - Gemini TTS: the best voice, but the free tier allows only ~10 requests a day, so the WHOLE video's commentary
 *    is recorded in ONE request and cut into lines afterwards (1 request = 1 video).
 *  - Azure Neural (Egyptian voices): 500,000 characters free every month, ~1,000 Shorts.
 *  - The phone's own voice: offline and unlimited.
 * "Auto" uses Gemini and switches by itself when the daily limit is reached. Everything is cached.
 */
final class Tts {
    static final class Pcm {
        short[] s;
        int rate;
        Pcm(short[] s, int rate) { this.s = s; this.rate = rate; }
    }

    static final String LITE_TTS = "gemini-3.8-flash-lite-tts";
    static final int CALM = 0, HYPE = 1, GOAL = 2, QUIZ = 3;
    static final int GEMINI_FREE_PER_DAY = 10;

    /** Which voice was actually used for the last video (shown to the user). */
    static volatile String lastEngine = "";

    private Tts() {}

    // ------------------------------------------------------------------ public

    /**
     * Records every line (empty lines stay null) and returns mono audio at {@link AudioTools#SR}.
     */
    static float[][] speakAll(Context c, List<String> lines, int[] moods) throws Exception {
        String engine = Prefs.s(c, Prefs.ENGINE);
        if (engine.equals("azure")) return perLine(c, lines, moods, "azure");
        if (engine.equals("device")) return perLine(c, lines, moods, "device");
        try {
            return geminiAll(c, lines, moods);
        } catch (Net.HttpError e) {
            if (!engine.equals("auto") || e.code != 429) throw e;
            // daily Gemini voice limit reached: carry on with the next free voice
            return perLine(c, lines, moods, Prefs.s(c, Prefs.AZ_KEY).isEmpty() ? "device" : "azure");
        }
    }

    /** Gemini voice requests used today (the quota resets at midnight Pacific time). */
    static int usedToday(Context c) {
        String v = Prefs.s(c, Prefs.GEM_TTS_DAY, "");
        String today = ptDay();
        if (!v.startsWith(today + "|")) return 0;
        try { return Integer.parseInt(v.substring(today.length() + 1)); } catch (Exception e) { return 0; }
    }

    private static void countUse(Context c) { Prefs.put(c, Prefs.GEM_TTS_DAY, ptDay() + "|" + (usedToday(c) + 1)); }

    private static String ptDay() {
        SimpleDateFormat f = new SimpleDateFormat("yyyy-MM-dd", Locale.US);
        f.setTimeZone(TimeZone.getTimeZone("America/Los_Angeles"));
        return f.format(new Date());
    }

    static String style(Context c, int mood) {
        boolean eg = Prefs.egyptian(c);
        String base = eg
                ? "Arabic football commentator speaking natural Egyptian Arabic (عامية مصرية), clear and charismatic. "
                : "Arabic football commentator speaking eloquent Modern Standard Arabic (فصحى), clear and charismatic. ";
        switch (mood) {
            case HYPE: return base + "Building excitement, quick lively pace, rising energy, like live TV commentary of a great attack.";
            case GOAL: return base + "Explosive goal celebration: shout with huge joy and energy, stretch the word goal (جووووول), then the scorer's name with passion.";
            case QUIZ: return base + "Playful quiz-show host energy, friendly and teasing, inviting the viewer to guess; moderate pace.";
            default: return base + "Warm storyteller tone, confident, moderate pace.";
        }
    }

    // ------------------------------------------------------------------ Gemini: one request per video

    private static float[][] geminiAll(Context c, List<String> lines, int[] moods) throws Exception {
        List<Integer> idx = new ArrayList<>();
        StringBuilder text = new StringBuilder();
        boolean quiz = false, goal = false;
        for (int i = 0; i < lines.size(); i++) {
            String l = lines.get(i) == null ? "" : lines.get(i).trim();
            if (l.isEmpty()) continue;
            if (text.length() > 0) text.append("\n\n");
            text.append(l);
            idx.add(i);
            if (moods[i] == QUIZ) quiz = true;
            if (moods[i] == GOAL) goal = true;
        }
        float[][] out = new float[lines.size()][];
        if (idx.isEmpty()) return out;
        boolean eg = Prefs.egyptian(c);
        String style = (eg ? "Arabic football commentator speaking natural Egyptian Arabic (عامية مصرية), clear and charismatic. "
                           : "Arabic football commentator speaking eloquent Modern Standard Arabic (فصحى), clear and charismatic. ")
                + (goal && Ai.anime(c) ? "Dramatic sports-anime narrator energy: epic, tense build-up, intense delivery. " : "")
                + (quiz ? "Playful quiz-show host energy, teasing the viewer to guess. "
                        : "Lively TV commentary: calm storytelling for the scene-setting lines, rising energy during the attack, ")
                + (goal ? "and an explosive, joyful shout for the goal line (stretch جووووول). " : "")
                + "Each paragraph is a separate line: leave a clear silence of about one second between paragraphs, "
                + "and never pause that long inside a paragraph.";
        String model = Prefs.s(c, Prefs.GEM_TTS_MODEL), voice = Prefs.s(c, Prefs.GEM_VOICE);
        File f = cacheFile(c, "gem|" + model + "|" + voice + "|" + style + "|" + text);
        Pcm p = f.exists() && f.length() > 8 ? readSafe(f) : null;
        if (p == null) {
            p = gemini(c, text.toString(), style);
            if (p.s.length < p.rate / 5) throw new Exception("The voice service returned almost no audio.");
            write(f, p);
            countUse(c);
        }
        lastEngine = "Gemini";
        float[] all = AudioTools.toFloat(p);
        List<String> spoken = new ArrayList<>();
        for (int i : idx) spoken.add(lines.get(i));
        float[][] parts = AudioTools.splitLines(all, spoken);
        for (int k = 0; k < idx.size(); k++) out[idx.get(k)] = parts[k];
        return out;
    }

    private static Pcm gemini(Context c, String text, String style) throws Exception {
        String key = Prefs.s(c, Prefs.GEM_KEY);
        if (key.isEmpty()) throw new Exception("حط مفتاح Gemini في الإعدادات.");
        JSONObject body = new JSONObject()
            .put("model", Prefs.s(c, Prefs.GEM_TTS_MODEL))
            .put("input", new JSONArray().put(new JSONObject()
                .put("type", "user_input")
                .put("content", new JSONArray().put(new JSONObject()
                    .put("type", "text")
                    .put("text", text)
                    .put("annotations", new JSONArray().put(new JSONObject()
                        .put("type", "speech_metadata")
                        .put("style", style)))))))
            .put("response_format", new JSONObject().put("type", "audio"))
            .put("generation_config", new JSONObject()
                .put("speech_config", new JSONArray().put(new JSONObject()
                    .put("voice", Prefs.s(c, Prefs.GEM_VOICE)))));
        Map<String, String> h = new HashMap<>();
        h.put("Content-Type", "application/json; charset=utf-8");
        h.put("x-goog-api-key", key);
        String url = "https://generativelanguage.googleapis.com/v1beta/interactions";
        byte[] resp;
        try {
            resp = Net.post(url, h, body.toString().getBytes(StandardCharsets.UTF_8));
        } catch (Net.HttpError e) {
            if (!Net.busy(e) || body.optString("model").equals(LITE_TTS)) throw e;
            body.put("model", LITE_TTS);
            resp = Net.post(url, h, body.toString().getBytes(StandardCharsets.UTF_8));
        }
        JSONObject root = new JSONObject(new String(resp, StandardCharsets.UTF_8));
        List<String[]> found = new ArrayList<>();
        collectAudio(root, found);
        if (found.isEmpty()) throw new Exception("Gemini returned no audio. Check the voice model name in Settings.");
        String[] last = found.get(found.size() - 1);
        byte[] audio = Base64.decode(last[0], Base64.DEFAULT);
        int rate = 24000;
        Matcher m = Pattern.compile("rate=(\\d+)").matcher(last[1] == null ? "" : last[1]);
        if (m.find()) rate = Integer.parseInt(m.group(1));
        return decode(audio, rate);
    }

    private static void collectAudio(Object o, List<String[]> out) {
        if (o instanceof JSONObject) {
            JSONObject j = (JSONObject) o;
            String data = j.optString("data", null);
            String type = j.optString("type", "");
            String mime = j.optString("mime_type", j.optString("mimeType", ""));
            if (data != null && data.length() > 200 && (type.equals("audio") || mime.startsWith("audio"))) {
                out.add(new String[]{data, mime});
                return;
            }
            JSONArray names = j.names();
            if (names != null) for (int i = 0; i < names.length(); i++) collectAudio(j.opt(names.optString(i)), out);
        } else if (o instanceof JSONArray) {
            JSONArray a = (JSONArray) o;
            for (int i = 0; i < a.length(); i++) collectAudio(a.opt(i), out);
        }
    }

    // ------------------------------------------------------------------ Azure / phone: one request per line

    private static float[][] perLine(Context c, List<String> lines, int[] moods, String engine) throws Exception {
        float[][] out = new float[lines.size()][];
        TextToSpeech[] dev = new TextToSpeech[1];
        try {
            for (int i = 0; i < lines.size(); i++) {
                String l = lines.get(i) == null ? "" : lines.get(i).trim();
                if (l.isEmpty()) continue;
                String id = engine + "|" + (engine.equals("azure") ? Prefs.s(c, Prefs.AZ_VOICE) : "dev") + "|" + moods[i] + "|" + l;
                File f = cacheFile(c, id);
                Pcm p = f.exists() && f.length() > 8 ? readSafe(f) : null;
                if (p == null) {
                    p = engine.equals("azure") ? azure(c, l, moods[i]) : device(c, l, moods[i], dev);
                    write(f, p);
                }
                out[i] = AudioTools.toFloat(p);
            }
        } finally {
            if (dev[0] != null) dev[0].shutdown();
        }
        lastEngine = engine.equals("azure") ? "Azure" : "صوت الموبايل";
        return out;
    }

    private static Pcm azure(Context c, String text, int mood) throws Exception {
        String key = Prefs.s(c, Prefs.AZ_KEY);
        if (key.isEmpty()) throw new Exception("حط مفتاح Azure Speech في الإعدادات.");
        String region = Prefs.s(c, Prefs.AZ_REGION).toLowerCase().replaceAll("\\s+", "");
        String voice = Prefs.s(c, Prefs.AZ_VOICE);
        String lang = voice.length() >= 5 ? voice.substring(0, 5) : "ar-EG";
        String rate = mood == GOAL ? "+12%" : mood == HYPE ? "+8%" : "0%";
        String pitch = mood == GOAL ? "+12%" : mood == HYPE ? "+5%" : "0%";
        String vol = mood == GOAL ? "loud" : "medium";
        String ssml = "<speak version='1.0' xmlns='http://www.w3.org/2001/10/synthesis' xml:lang='" + lang + "'>"
                + "<voice name='" + voice + "'><prosody rate='" + rate + "' pitch='" + pitch + "' volume='" + vol + "'>"
                + esc(text) + "</prosody></voice></speak>";
        Map<String, String> h = new HashMap<>();
        h.put("Ocp-Apim-Subscription-Key", key);
        h.put("Content-Type", "application/ssml+xml");
        h.put("X-Microsoft-OutputFormat", "raw-24khz-16bit-mono-pcm");
        h.put("User-Agent", "Kora");
        byte[] raw = Net.post("https://" + region + ".tts.speech.microsoft.com/cognitiveservices/v1", h,
                ssml.getBytes(StandardCharsets.UTF_8));
        return decode(raw, 24000);
    }

    private static String esc(String s) {
        return s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;").replace("'", "&apos;");
    }

    /** Android's own text-to-speech engine (offline, unlimited). */
    private static Pcm device(Context c, String text, int mood, TextToSpeech[] holder) throws Exception {
        if (holder[0] == null) {
            CountDownLatch ready = new CountDownLatch(1);
            int[] status = {TextToSpeech.ERROR};
            TextToSpeech t = new TextToSpeech(c.getApplicationContext(), s -> { status[0] = s; ready.countDown(); });
            if (!ready.await(15, TimeUnit.SECONDS) || status[0] != TextToSpeech.SUCCESS) {
                t.shutdown();
                throw new Exception("صوت الموبايل مش شغال. ثبّت \"Speech Services by Google\" من المتجر.");
            }
            Locale loc = Prefs.egyptian(c) ? new Locale("ar", "EG") : new Locale("ar");
            int r = t.setLanguage(loc);
            if (r < 0) r = t.setLanguage(new Locale("ar"));
            if (r < 0) {
                t.shutdown();
                throw new Exception("مفيش صوت عربي على الموبايل. من الإعدادات ← تحويل النص إلى كلام ← نزّل اللغة العربية.");
            }
            holder[0] = t;
        }
        TextToSpeech t = holder[0];
        t.setSpeechRate(mood == GOAL ? 1.15f : mood == HYPE ? 1.08f : 1.0f);
        t.setPitch(mood == GOAL ? 1.15f : mood == HYPE ? 1.05f : 1.0f);
        File out = new File(c.getCacheDir(), "devtts.wav");
        if (out.exists()) out.delete();
        CountDownLatch done = new CountDownLatch(1);
        boolean[] ok = {false};
        t.setOnUtteranceProgressListener(new UtteranceProgressListener() {
            @Override public void onStart(String id) { }
            @Override public void onDone(String id) { ok[0] = true; done.countDown(); }
            @Override public void onError(String id) { done.countDown(); }
        });
        if (t.synthesizeToFile(text, new Bundle(), out, "k" + System.nanoTime()) != TextToSpeech.SUCCESS)
            throw new Exception("صوت الموبايل رفض الجملة.");
        if (!done.await(60, TimeUnit.SECONDS) || !ok[0] || !out.exists())
            throw new Exception("صوت الموبايل ما خلصش التسجيل.");
        byte[] data;
        try (FileInputStream in = new FileInputStream(out)) { data = Net.readAll(in); }
        out.delete();
        return decode(data, 22050);
    }

    // ------------------------------------------------------------------ audio + cache

    static Pcm decode(byte[] d, int defaultRate) throws Exception {
        if (d.length > 44 && d[0] == 'R' && d[1] == 'I' && d[2] == 'F' && d[3] == 'F') {
            ByteBuffer bb = ByteBuffer.wrap(d).order(ByteOrder.LITTLE_ENDIAN);
            int pos = 12, channels = 1, rate = defaultRate, bits = 16;
            while (pos + 8 <= d.length) {
                String id = new String(d, pos, 4, StandardCharsets.US_ASCII);
                int size = bb.getInt(pos + 4);
                int start = pos + 8;
                if (id.equals("fmt ")) {
                    channels = bb.getShort(start + 2);
                    rate = bb.getInt(start + 4);
                    bits = bb.getShort(start + 14);
                } else if (id.equals("data")) {
                    if (size <= 0 || start + size > d.length) size = d.length - start;
                    if (bits != 16) throw new Exception("Unsupported audio format (" + bits + "-bit).");
                    int frames = size / (2 * Math.max(1, channels));
                    short[] out = new short[frames];
                    for (int i = 0; i < frames; i++) {
                        int sum = 0;
                        for (int ch = 0; ch < channels; ch++) sum += bb.getShort(start + (i * channels + ch) * 2);
                        out[i] = (short) (sum / Math.max(1, channels));
                    }
                    return new Pcm(out, rate);
                }
                pos = start + size + (size & 1);
            }
            throw new Exception("The audio had no data.");
        }
        short[] out = new short[d.length / 2];
        ByteBuffer.wrap(d).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer().get(out);
        return new Pcm(out, defaultRate);
    }

    private static File cacheFile(Context c, String id) {
        File dir = new File(c.getCacheDir(), "tts");
        dir.mkdirs();
        return new File(dir, Util.sha1(id) + ".pcm");
    }

    private static void write(File f, Pcm p) {
        try (DataOutputStream o = new DataOutputStream(new BufferedOutputStream(new FileOutputStream(f)))) {
            o.writeInt(p.rate);
            o.writeInt(p.s.length);
            for (short x : p.s) o.writeShort(x);
        } catch (Exception ignored) { }
    }

    private static Pcm readSafe(File f) {
        try (DataInputStream in = new DataInputStream(new BufferedInputStream(new FileInputStream(f)))) {
            int rate = in.readInt();
            int n = in.readInt();
            short[] s = new short[n];
            for (int i = 0; i < n; i++) s[i] = in.readShort();
            return new Pcm(s, rate);
        } catch (Exception e) {
            return null;
        }
    }
}
