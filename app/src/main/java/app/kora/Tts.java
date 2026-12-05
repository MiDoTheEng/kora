package app.kora;

import android.content.Context;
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
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Arabic commentary voice (Gemini TTS, free tier). Cached, so a new look of the same script costs nothing. */
final class Tts {
    static final class Pcm {
        short[] s;
        int rate;
        Pcm(short[] s, int rate) { this.s = s; this.rate = rate; }
    }

    static final String LITE_TTS = "gemini-3.8-flash-lite-tts";

    /** How the voice should sound, per moment. */
    static final int CALM = 0, HYPE = 1, GOAL = 2, QUIZ = 3;

    private Tts() {}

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

    static Pcm speak(Context c, String text, int mood) throws Exception {
        String st = style(c, mood);
        String id = Prefs.s(c, Prefs.GEM_TTS_MODEL) + "|" + Prefs.s(c, Prefs.GEM_VOICE) + "|" + st + "|" + text;
        File dir = new File(c.getCacheDir(), "tts");
        dir.mkdirs();
        File f = new File(dir, Util.sha1(id) + ".pcm");
        if (f.exists() && f.length() > 8) {
            try { return read(f); } catch (Exception ignored) { }
        }
        Pcm p = gemini(c, text, st);
        if (p.s.length < p.rate / 5) throw new Exception("The voice service returned almost no audio.");
        write(f, p);
        return p;
    }

    private static Pcm gemini(Context c, String text, String style) throws Exception {
        String key = Prefs.s(c, Prefs.GEM_KEY);
        if (key.isEmpty()) throw new Exception("Add your Gemini API key in Settings.");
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

    private static void write(File f, Pcm p) {
        try (DataOutputStream o = new DataOutputStream(new BufferedOutputStream(new FileOutputStream(f)))) {
            o.writeInt(p.rate);
            o.writeInt(p.s.length);
            for (short x : p.s) o.writeShort(x);
        } catch (Exception ignored) { }
    }

    private static Pcm read(File f) throws Exception {
        try (DataInputStream in = new DataInputStream(new BufferedInputStream(new FileInputStream(f)))) {
            int rate = in.readInt();
            int n = in.readInt();
            short[] s = new short[n];
            for (int i = 0; i < n; i++) s[i] = in.readShort();
            return new Pcm(s, rate);
        }
    }
}
