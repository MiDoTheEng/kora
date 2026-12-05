package app.kora;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;

/** One Short: the plan from Gemini + the beats (spoken lines and moments) the video is cut into. */
final class Script {
    static final class Beat {
        String role;          // intro, step, goal, replay, outro, hook, item, row, verdict, num, clue, hint, q, count, reveal
        int ref = -1;         // which item/step/question
        String say = "";      // spoken text (may be empty = silent beat)
        int mood = Tts.CALM;
        double minDur = 1.5;  // seconds on screen at least
        String sfx = "";      // sound at the start: whoosh, goal, ding, pop, tick
        double start, end, voiceStart, voiceEnd;   // filled by Producer

        Beat(String role, int ref, String say, int mood, double minDur, String sfx) {
            this.role = role; this.ref = ref; this.say = say == null ? "" : say.trim();
            this.mood = mood; this.minDur = minDur; this.sfx = sfx;
        }

        JSONObject toJson() throws Exception {
            return new JSONObject().put("role", role).put("ref", ref).put("say", say).put("mood", mood)
                    .put("min", minDur).put("sfx", sfx);
        }

        static Beat from(JSONObject j) {
            return new Beat(j.optString("role"), j.optInt("ref", -1), j.optString("say"), j.optInt("mood"),
                    j.optDouble("min", 1.5), j.optString("sfx"));
        }
    }

    String kind;      // goal, stats, quiz
    String sub = "";  // stats: ranking/versus/numbers; quiz: career/mcq/tf
    String query = "";
    JSONObject data;
    String title = "", description = "";
    final List<String> tags = new ArrayList<>();
    final List<String[]> sources = new ArrayList<>();
    final List<Beat> beats = new ArrayList<>();

    // ------------------------------------------------------------------ building

    static Script build(String kind, String quizType, String query, Ai.Answer a) throws Exception {
        Script s = new Script();
        s.kind = kind;
        s.query = query;
        s.data = a.json;
        s.sources.addAll(a.sources);
        JSONObject d = a.json;
        s.title = d.optString("title", "").trim();
        s.description = d.optString("description", "").trim();
        JSONArray ht = d.optJSONArray("hashtags");
        if (ht != null) for (int i = 0; i < ht.length() && s.tags.size() < 6; i++) {
            String x = ht.optString(i, "").replace("#", "").trim().replaceAll("\\s+", "_");
            if (!x.isEmpty()) s.tags.add(x);
        }
        if (kind.equals("goal")) s.buildGoal();
        else if (kind.equals("stats")) s.buildStats();
        else { s.sub = quizType; s.buildQuiz(); }
        if (s.beats.size() < 3) throw new Exception("The plan came back incomplete. Try again or change the request.");
        return s;
    }

    private void buildGoal() throws Exception {
        JSONObject d = data;
        if (!d.optBoolean("found", true))
            throw new Exception("Couldn't identify this goal: " + d.optString("reason", "") + "\nWrite the scorer, the match and the year.");
        JSONArray steps = d.optJSONArray("steps");
        if (steps == null || steps.length() == 0) throw new Exception("No build-up came back for this goal. Try again.");
        beats.add(new Beat("intro", -1, d.optString("intro_say"), Tts.CALM, 2.8, "whoosh"));
        for (int i = 0; i < steps.length(); i++) {
            JSONObject st = steps.getJSONObject(i);
            boolean last = i == steps.length() - 1;
            beats.add(new Beat("step", i, st.optString("say"), Tts.HYPE, last ? 1.3 : 1.7, i == 0 ? "" : "kick"));
        }
        beats.add(new Beat("goal", -1, d.optString("goal_call", "جووووول!"), Tts.GOAL, 3.4, "goal"));
        beats.add(new Beat("replay", -1, d.optString("fact_say"), Tts.CALM, 5.0, "whoosh"));
        beats.add(new Beat("outro", -1, d.optString("question"), Tts.CALM, 3.2, "pop"));
    }

    private void buildStats() throws Exception {
        JSONObject d = data;
        sub = d.optString("kind", "ranking");
        beats.add(new Beat("hook", -1, d.optString("hook_say"), Tts.HYPE, 2.8, "whoosh"));
        if (sub.equals("versus")) {
            JSONArray rows = d.optJSONArray("rows");
            if (rows == null) throw new Exception("No comparison came back. Try again.");
            for (int i = 0; i < rows.length(); i++)
                beats.add(new Beat("row", i, rows.getJSONObject(i).optString("say"), Tts.HYPE, 2.0, "whoosh"));
            beats.add(new Beat("verdict", -1, d.optString("verdict_say"), Tts.CALM, 3.0, "ding"));
        } else {
            if (!sub.equals("numbers")) sub = "ranking";
            JSONArray items = d.optJSONArray("items");
            if (items == null || items.length() == 0) throw new Exception("No numbers came back. Try again.");
            if (sub.equals("ranking")) {
                for (int i = items.length() - 1; i >= 0; i--)   // countdown: last place first, #1 at the end
                    beats.add(new Beat("item", i, items.getJSONObject(i).optString("say"), i == 0 ? Tts.HYPE : Tts.CALM,
                            2.4, i == 0 ? "ding" : "whoosh"));
            } else {
                for (int i = 0; i < items.length(); i++)
                    beats.add(new Beat("num", i, items.getJSONObject(i).optString("say"), Tts.HYPE, 2.6, "whoosh"));
            }
        }
        beats.add(new Beat("outro", -1, d.optString("outro_say"), Tts.CALM, 3.0, "pop"));
    }

    private void buildQuiz() throws Exception {
        JSONObject d = data;
        beats.add(new Beat("intro", -1, d.optString("intro_say"), Tts.QUIZ, 2.4, "whoosh"));
        if (sub.equals("career")) {
            JSONArray clubs = d.optJSONArray("clubs");
            if (clubs == null || clubs.length() == 0) throw new Exception("No career came back. Try again.");
            for (int i = 0; i < clubs.length(); i++) beats.add(new Beat("clue", i, "", Tts.QUIZ, 1.25, "pop"));
            beats.add(new Beat("hint", -1, d.optString("hint_say"), Tts.QUIZ, 2.2, "pop"));
            beats.add(new Beat("count", -1, "", Tts.QUIZ, 5.0, "tick"));
            beats.add(new Beat("reveal", -1, d.optString("reveal_say"), Tts.HYPE, 3.6, "ding"));
        } else {
            JSONArray qs = d.optJSONArray("questions");
            if (qs == null || qs.length() == 0) throw new Exception("No questions came back. Try again.");
            for (int i = 0; i < qs.length(); i++) {
                JSONObject q = qs.getJSONObject(i);
                beats.add(new Beat("q", i, q.optString("say"), Tts.QUIZ, 2.6, "whoosh"));
                beats.add(new Beat("count", i, "", Tts.QUIZ, sub.equals("tf") ? 3.0 : 4.0, "tick"));
                beats.add(new Beat("reveal", i, q.optString("reveal_say"), Tts.QUIZ, 2.4, "ding"));
            }
        }
        beats.add(new Beat("outro", -1, d.optString("outro_say"), Tts.QUIZ, 3.0, "pop"));
    }

    // ------------------------------------------------------------------ storage

    JSONObject toJson() throws Exception {
        JSONArray b = new JSONArray();
        for (Beat x : beats) b.put(x.toJson());
        JSONArray t = new JSONArray();
        for (String x : tags) t.put(x);
        JSONArray s = new JSONArray();
        for (String[] x : sources) s.put(new JSONArray().put(x[0]).put(x[1]));
        return new JSONObject().put("kind", kind).put("sub", sub).put("query", query).put("data", data)
                .put("title", title).put("desc", description).put("tags", t).put("src", s).put("beats", b);
    }

    static Script fromJson(JSONObject j) throws Exception {
        Script s = new Script();
        s.kind = j.getString("kind");
        s.sub = j.optString("sub");
        s.query = j.optString("query");
        s.data = j.getJSONObject("data");
        s.title = j.optString("title");
        s.description = j.optString("desc");
        JSONArray t = j.optJSONArray("tags");
        if (t != null) for (int i = 0; i < t.length(); i++) s.tags.add(t.optString(i));
        JSONArray src = j.optJSONArray("src");
        if (src != null) for (int i = 0; i < src.length(); i++) {
            JSONArray x = src.optJSONArray(i);
            if (x != null) s.sources.add(new String[]{x.optString(0), x.optString(1)});
        }
        JSONArray b = j.getJSONArray("beats");
        for (int i = 0; i < b.length(); i++) s.beats.add(Beat.from(b.getJSONObject(i)));
        return s;
    }

    String fullDescription(String handle) {
        StringBuilder b = new StringBuilder(description);
        if (!tags.isEmpty()) {
            b.append("\n\n");
            for (String t : tags) b.append('#').append(t).append(' ');
        }
        return b.toString().trim();
    }
}
