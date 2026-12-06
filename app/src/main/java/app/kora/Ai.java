package app.kora;

import android.content.Context;

import org.json.JSONArray;
import org.json.JSONObject;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;

/**
 * Writes the plan of every Short with Gemini (free tier). Google Search grounding is optional (paid keys only), so names, dates,
 * scores and numbers come from real sources. Every plan is checked by the user before a video is made.
 */
final class Ai {
    private Ai() {}

    static final class Answer {
        JSONObject json;
        final List<String[]> sources = new ArrayList<>();   // {title, url}
    }

    private static String voiceRule(Context c) {
        return Prefs.egyptian(c)
                ? "All \"say\" fields are spoken commentary in natural Egyptian Arabic (عامية مصرية) like a famous Arab TV commentator — lively, short, no emojis. "
                : "All \"say\" fields are spoken commentary in eloquent but simple Modern Standard Arabic, lively, short, no emojis. ";
    }

    private static final String COMMON =
            "On-screen text fields (names, labels, titles) are short Arabic (player and club names in their usual Arabic spelling). "
          + "Accuracy is essential: use only facts you are sure of (use Google Search if you have it), never invent numbers, quotes or events; "
          + "if you are not sure of a detail, leave it out or choose something you are sure of. "
          + "No club or competition logos, no betting, no insults, nothing about players' private lives. "
          + "\"title\": an honest YouTube Shorts title in Arabic, at most 70 characters, not clickbait. "
          + "\"description\": 2 to 4 short Arabic lines describing the video; it must say the video is an original animation "
          + "or infographic made by the channel. "
          + "\"hashtags\": 3 to 6 relevant hashtags without # and without spaces (use _). "
          + "Return ONLY one JSON object, no markdown.";

    // ------------------------------------------------------------------ prompts

    static final String RECENT = "::recent", CLASSIC = "::classic";

    /** A YouTube link Gemini can watch directly (watch, youtu.be, shorts), normalised; or null. */
    static String youtube(String text) {
        java.util.regex.Matcher m = java.util.regex.Pattern
                .compile("(?:youtube\\.com/(?:watch\\?(?:.*&)?v=|shorts/|live/|embed/)|youtu\\.be/)([A-Za-z0-9_-]{11})")
                .matcher(text == null ? "" : text);
        return m.find() ? "https://www.youtube.com/watch?v=" + m.group(1) : null;
    }

    static String link(String text) {
        java.util.regex.Matcher m = java.util.regex.Pattern.compile("https?://\\S+").matcher(text == null ? "" : text);
        return m.find() ? m.group() : null;
    }

    /**
     * @param query what the user typed: a description, a link (YouTube is watched directly), or empty / RECENT /
     *              CLASSIC to let Kora choose the goal itself
     * @param avoid goals already made, so a surprise pick is never repeated
     */
    static Answer goal(Context c, String query, List<String> avoid) throws Exception {
        String yt = youtube(query), url = link(query);
        String ask;
        if (yt != null) {
            ask = "The attached YouTube video shows the goal (the user's link: " + yt + "; extra words from the user: \""
                + query.replace(url == null ? "" : url, "").trim() + "\"). Watch it to identify the match and to follow the "
                + "build-up exactly: who touched the ball, in what order, and where on the pitch. Use the video only as a "
                + "reference for the facts; read names, minute and score from the video (on-screen graphics, commentary) and your knowledge.";
        } else if (url != null) {
            ask = "The user shared a link to a goal: " + url + " (extra words: \"" + query.replace(url, "").trim()
                + "\"). Identify which goal it is (search the link and its title), then find its build-up.";
        } else if (query.trim().isEmpty() || query.equals(CLASSIC)) {
            String[] pool = FOCUS[0];
            String theme = pool[1 + new java.util.Random().nextInt(pool.length - 1)];
            ask = "Choose the goal yourself: one real, much-loved goal with a beautiful build-up of 3+ touches that fans remember, "
                + "from this theme: " + theme + ".";
        } else if (query.equals(RECENT)) {
            ask = "Choose the goal yourself: the best team goal (nice build-up, 3+ touches) from the most recent Premier League "
                + "matchweek (today is " + today() + "). Search the latest results and match reports to find it.";
        } else {
            ask = "The user asked for: \"" + query + "\". Find the exact goal.";
        }
        if (avoid != null && !avoid.isEmpty())
            ask += " Do NOT choose any of these goals, already made: " + String.join(" | ", avoid) + ".";
        String p = "You prepare an original animated tactical RECREATION of a real football goal for a YouTube Short "
          + "(dots on a drawn pitch, our own commentary — no match footage is shown). " + ask + "\n"
          + "Search match reports and descriptions of the build-up. "
          + "Describe the build-up from the moment the scoring team wins/starts the move, as 3 to 7 steps.\n"
          + "Coordinates: the pitch is 105 x 68 meters. x goes from 0 (the scoring team's own goal line) to 105 "
          + "(the goal they score in). y goes from 0 (left touchline, as seen by the attacking team) to 68 (right touchline). "
          + "Give realistic approximate positions that match the descriptions of the goal.\n"
          + "JSON keys:\n"
          + "\"found\": true if you identified the goal with confidence, else false; \"reason\": why not (Arabic) if false.\n"
          + "\"competition\": e.g. \"الدوري الإنجليزي 2011/12\"; \"date\": e.g. \"13 مايو 2012\"; \"minute\": e.g. \"94\" (string).\n"
          + "\"home\" and \"away\": objects {\"name\": Arabic club/country name, \"code\": 3-letter Latin code like MCI, "
          + "\"color\": main shirt colour worn in THAT match as #RRGGBB, \"color2\": shirt number/trim colour #RRGGBB}.\n"
          + "\"score_before\": [home goals, away goals] just before this goal; \"scoring_side\": \"home\" or \"away\".\n"
          + "\"scorer\": the scorer's Arabic name; \"scorer_number\": shirt number (integer) or 0.\n"
          + "\"intro_say\": one or two sentences (max 22 words) that set the scene and make people stay (what was at stake).\n"
          + "\"steps\": array; each {\"player\": Arabic name, \"number\": shirt number or 0, "
          + "\"action\": one of carry, dribble, pass, through_ball, cross, shot, header, "
          + "\"from\": [x,y] where the player has the ball, \"to\": [x,y] where the ball goes (for shot/header: [105, y between 30.5 and 37.5]), "
          + "\"say\": commentary for this step, max 12 words, "
          + "\"move_name\": a dramatic anime-style Arabic name for this touch, max 3 words (e.g. البينية الخاطفة)"
          + (yt != null ? ", \"t\": the second in the video when this touch happens (decimal)" : "") + "}. "
          + "The LAST step must be the shot or header that scores. "
          + "Consecutive steps connect: the next step's \"from\" is near the previous step's \"to\".\n"
          + "\"defenders\": up to 6 defending players closest to the move, each {\"start\": [x,y] where he is at the first touch, "
          + "\"end\": [x,y] where he is when the ball goes in} (same coordinates)" + (yt != null ? " — read them from the video" : "") + ".\n"
          + "\"keeper\": the defending goalkeeper {\"start\": [x,y], \"end\": [x,y], \"dive\": \"toward_y0\" or \"toward_y68\" or \"none\"}.\n"
          + "\"shot_name\": an epic anime-style Arabic name for the finishing shot, max 3 words (e.g. صاروخ الصاعقة).\n"
          + (anime(c) ? "Write all \"say\" lines like a dramatic sports-anime narrator: epic build-up, tension, short punchy "
              + "sentences, maybe a player's inner thought in quotes (e.g. \"لازم أسجل!\").\n" : "")
          + "\"goal_call\": the commentator's goal shout + scorer name, max 8 words (e.g. جووووول! أجويرو!).\n"
          + "\"fact_say\": an interesting true fact about this goal or what it meant, max 25 words.\n"
          + "\"question\": a short question to the viewers to answer in the comments (Arabic, max 12 words).\n"
          + voiceRule(c) + COMMON;
        return ask(c, p, yt);
    }

    static Answer stats(Context c, String query) throws Exception {
        String topic = query.trim().isEmpty()
                ? (search(c) ? "choose it yourself: a football statistics topic people are talking about this week (today is " + today()
                  + "), e.g. Premier League scorers, Salah, Champions League, records"
                  : "choose it yourself: a fascinating football records/statistics topic about "
                  + FOCUS[1][1 + new java.util.Random().nextInt(FOCUS[1].length - 1)]
                  + ", whose numbers are settled history, so they can't be out of date")
                : query.trim();
        String p = "You prepare an original animated football infographic YouTube Short in Arabic. Topic: \""
          + topic + "\".\nChoose the best \"kind\":\n"
          + "- \"ranking\": a top list (3 to 5 items).\n"
          + "- \"versus\": two players or teams compared on 4 to 6 numbers.\n"
          + "- \"numbers\": 3 to 4 striking numbers about one subject.\n"
          + "JSON keys (all kinds): \"kind\"; \"headline\": on-screen title, max 6 words; \"subtitle\": max 8 words; "
          + "\"as_of\": until when the numbers are counted, e.g. \"حتى نهاية موسم 2024/25\" — the date your data is really from, never later; "
          + "\"hook_say\": first spoken sentence that makes viewers stay, max 16 words; "
          + "\"outro_say\": a closing line that invites comments, max 16 words; \"question\": on-screen question for the comments, max 10 words.\n"
          + "For \"ranking\": \"unit\": e.g. هدف; \"items\": ordered from rank 1 (highest) down, each "
          + "{\"name\", \"team\": club or country, \"value\": number, \"note\": max 6 words, \"color\": shirt colour #RRGGBB, "
          + "\"number\": shirt number or 0, \"say\": max 14 words}.\n"
          + "For \"versus\": \"a\" and \"b\": {\"name\", \"team\", \"color\" #RRGGBB, \"number\"}; \"rows\": each "
          + "{\"label\": max 3 words, \"a\": number, \"b\": number, \"unit\": short or \"\", \"higher_better\": true/false, "
          + "\"say\": max 12 words}; \"verdict_say\": max 16 words, fair, no insults.\n"
          + "For \"numbers\": \"items\": each {\"value\": number, \"unit\": short, \"label\": max 5 words, "
          + "\"context\": max 9 words, \"say\": max 16 words}.\n"
          + "Numbers must be plain JSON numbers (decimals allowed). If the topic needs data you cannot verify, "
          + "pick the closest topic you CAN verify and say so in \"subtitle\".\n"
          + voiceRule(c) + COMMON;
        return ask(c, p);
    }

    static Answer quiz(Context c, String type, String query) throws Exception {
        String topic = query.trim().isEmpty()
                ? FOCUS[2][1 + new java.util.Random().nextInt(FOCUS[2].length - 1)] + " (pick something fresh, not the most obvious answer)"
                : query.trim();
        String p = "You prepare an original football quiz YouTube Short in Arabic. Topic: \"" + topic + "\".\n";
        if (type.equals("career")) {
            p += "Quiz type: guess the player from his career path. Choose one well-known player who fits the topic "
               + "and whose career is fun to guess (not too obvious from the first club).\n"
               + "JSON keys: \"answer\": player's Arabic name; \"number\": his best-known shirt number; \"color\": #RRGGBB of his "
               + "best-known shirt; \"clubs\": 3 to 7 senior clubs in order, each {\"years\": e.g. \"2014–2017\", \"club\": Arabic name, "
               + "\"apps\": league+cup appearances or 0 if unsure, \"goals\": goals or 0 if unsure}; "
               + "\"hint\": one extra clue, max 10 words, that does not give the name; "
               + "\"intro_say\": spoken challenge, max 14 words; \"hint_say\": spoken hint, max 14 words; "
               + "\"reveal_say\": spoken answer + one fun true fact, max 24 words; ";
        } else if (type.equals("mcq")) {
            p += "Quiz type: 3 multiple-choice questions, getting harder. JSON keys: \"intro_say\": max 12 words; "
               + "\"questions\": each {\"q\": max 14 words, \"options\": exactly 4 short options (max 4 words each), "
               + "\"correct\": index 0-3 of the right option (vary it), \"say\": the question read aloud (do not read the options), "
               + "\"reveal_say\": the answer + tiny explanation, max 16 words}; ";
        } else {
            p += "Quiz type: true or false, 4 statements, mix true and false. JSON keys: \"intro_say\": max 12 words; "
               + "\"questions\": each {\"statement\": max 16 words, \"true\": true/false, \"say\": the statement read aloud, "
               + "\"reveal_say\": correct/incorrect + short explanation, max 16 words}; ";
        }
        p += "\"outro_say\": invite viewers to comment their score, max 14 words; \"question\": on-screen line for the comments, max 10 words.\n"
           + voiceRule(c) + COMMON;
        return ask(c, p);
    }

    /** Angles picked at random each time, so suggestions never come out the same. */
    private static final String[][] FOCUS = {
        {"goal", "Premier League goals from the 1990s", "Premier League goals from the 2000s", "Premier League goals from the 2010s",
            "Premier League goals from the 2020s", "Champions League knockout goals", "Champions League finals",
            "World Cup goals (any edition)", "European Championship goals", "Africa Cup of Nations goals",
            "goals by Arab players in Europe", "Mohamed Salah's best goals", "La Liga classics", "Serie A classics",
            "Bundesliga team goals", "last-minute winners", "solo dribble goals", "counter-attack goals", "volleys and bicycle kicks",
            "headers from crosses", "long-range screamers", "tiki-taka team goals with many passes", "derby goals",
            "goals by defenders", "Copa America goals", "Asian Cup goals", "Arab Cup goals", "Egyptian national team goals"},
        {"stats", "all-time scorers in one league", "assist records", "goalkeeper records", "fastest records", "youngest/oldest records",
            "World Cup records", "Champions League records", "transfer fee records", "Arab players' records in Europe",
            "Salah's numbers", "unbeaten runs and streaks", "biggest wins in history", "a head-to-head of two legends",
            "a head-to-head of two clubs' trophies", "African Cup of Nations records", "managers' records", "penalty records",
            "hat-trick records", "clean-sheet records", "points records in a season"},
        {"quiz", "1990s players", "2000s players", "2010s players", "current stars", "Arab players", "African players",
            "World Cup history", "Champions League finals", "Premier League legends", "La Liga legends", "Serie A legends",
            "goalkeepers", "managers", "transfers", "kits and numbers", "stadiums", "records", "Egyptian football", "derbies"}};

    static Answer ideas(Context c, String section, List<String> seen) throws Exception {
        java.util.Random r = new java.util.Random();
        String[] pool = section.equals("goal") ? FOCUS[0] : section.equals("stats") ? FOCUS[1] : FOCUS[2];
        java.util.List<String> picks = new java.util.ArrayList<>(java.util.Arrays.asList(pool).subList(1, pool.length));
        java.util.Collections.shuffle(picks, r);
        String focus = picks.get(0) + "; " + picks.get(1) + "; " + picks.get(2);
        String what;
        if (section.equals("goal")) what = "3 real football goals that would make great animated recreations, mostly from these themes: "
                + focus + ". Mix well-known and less obvious ones; vary clubs, countries and eras. \"query\" must identify the goal "
                + "precisely (scorer, match, competition, year).";
        else if (section.equals("stats")) what = "3 football statistics topics for infographic Shorts (rankings, comparisons, striking numbers), "
                + "mostly from these themes: " + focus + (search(c) ? "; plus topics people talk about this week (today is " + today() + ")."
                : ". Only topics whose numbers are settled history.");
        else what = "3 football quiz topics Arab fans would enjoy, mostly from these themes: " + focus + ".";
        String p = "Suggest " + what;
        if (seen != null && !seen.isEmpty())
            p += " Do NOT repeat or rephrase any of these, already suggested before: " + String.join(" | ", seen) + ".";
        p += " JSON: {\"ideas\": [{\"label\": short Arabic label max 6 words, \"query\": the Arabic request to give the app}]}. "
           + "Return ONLY the JSON.";
        fast = true;
        try { return askOnce(c, p, null, false, 1.0); } finally { fast = false; }
    }

    private static volatile boolean fast;

    private static JSONArray parts(String prompt, String video) throws Exception {
        JSONArray a = new JSONArray();
        if (video != null) a.put(new JSONObject().put("file_data", new JSONObject().put("file_uri", video)));
        a.put(new JSONObject().put("text", prompt));
        return a;
    }

    /** Google Search grounding is not part of the free tier for Gemini 3+ (it answers 429 "limit: 0"). */
    static boolean anime(Context c) { return !Prefs.s(c, Prefs.GOAL_STYLE).equals("classic"); }

    static boolean search(Context c) { return Prefs.s(c, Prefs.SEARCH).equals("on"); }

    static String today() {
        return new java.text.SimpleDateFormat("d MMMM yyyy", java.util.Locale.US).format(new java.util.Date());
    }

    // ------------------------------------------------------------------ call

    static Answer ask(Context c, String prompt) throws Exception { return ask(c, prompt, null, 0.6); }

    static Answer ask(Context c, String prompt, String video) throws Exception { return ask(c, prompt, video, 0.6); }

    /** @param video a public YouTube URL for Gemini to watch, or null */
    static Answer ask(Context c, String prompt, String video, double temp) throws Exception {
        boolean search = search(c);
        try {
            return askOnce(c, prompt, video, search, temp);
        } catch (Net.HttpError e) {
            // free keys get 429 for search; some models refuse video + search together: go on without search
            if (!search || (e.code != 429 && e.code != 400 && e.code != 403)) throw e;
            if (e.code == 429) Prefs.put(c, Prefs.SEARCH, "off");
            return askOnce(c, prompt, video, false, temp);
        }
    }

    private static Answer askOnce(Context c, String prompt, String video, boolean search, double temp) throws Exception {
        String key = Prefs.s(c, Prefs.GEM_KEY);
        if (key.isEmpty()) throw new Exception("Add your Gemini API key in Settings first (free from aistudio.google.com).");
        JSONObject req = new JSONObject()
            .put("contents", new JSONArray().put(new JSONObject()
                .put("role", "user")
                .put("parts", parts(prompt, video))))
            .put("generationConfig", new JSONObject().put("temperature", temp));
        if (search) req.put("tools", new JSONArray().put(new JSONObject().put("google_search", new JSONObject())));

        Map<String, String> h = new HashMap<>();
        h.put("Content-Type", "application/json; charset=utf-8");
        h.put("x-goog-api-key", key);
        LinkedHashSet<String> models = new LinkedHashSet<>();
        if (fast) models.add("gemini-flash-lite-latest");   // short lists: the quick model is enough
        models.add(Prefs.s(c, Prefs.GEM_TEXT_MODEL));
        models.add("gemini-flash-latest");
        models.add("gemini-flash-lite-latest");
        models.add("gemini-pro-latest");
        String resp = null;
        Exception last = null;
        for (String m : models) {
            String url = "https://generativelanguage.googleapis.com/v1beta/models/" + m + ":generateContent";
            try {
                resp = new String(Net.post(url, h, req.toString().getBytes(StandardCharsets.UTF_8)), StandardCharsets.UTF_8);
                break;
            } catch (Net.HttpError e) {
                last = e;
                if (!(Net.busy(e) || e.code == 404)) throw e;
            }
        }
        if (resp == null) throw last;

        JSONObject r = new JSONObject(resp);
        JSONArray cands = r.optJSONArray("candidates");
        if (cands == null || cands.length() == 0) throw new Exception("Gemini returned no answer. Try again.");
        JSONObject cand = cands.getJSONObject(0);
        JSONObject content = cand.optJSONObject("content");
        StringBuilder txt = new StringBuilder();
        JSONArray parts = content == null ? null : content.optJSONArray("parts");
        if (parts != null) for (int i = 0; i < parts.length(); i++) {
            JSONObject part = parts.getJSONObject(i);
            if (part.optBoolean("thought", false)) continue;
            txt.append(part.optString("text", ""));
        }
        String t = txt.toString().replace("```json", "").replace("```", "");
        int a = t.indexOf('{'), b = t.lastIndexOf('}');
        if (a < 0 || b <= a) throw new Exception("Gemini's answer could not be read. Try again.");
        Answer ans = new Answer();
        ans.json = new JSONObject(t.substring(a, b + 1));

        JSONObject gm = cand.optJSONObject("groundingMetadata");
        JSONArray chunks = gm == null ? null : gm.optJSONArray("groundingChunks");
        if (chunks != null) for (int i = 0; i < chunks.length() && ans.sources.size() < 8; i++) {
            JSONObject w = chunks.optJSONObject(i) == null ? null : chunks.optJSONObject(i).optJSONObject("web");
            if (w != null) ans.sources.add(new String[]{w.optString("title", "source"), w.optString("uri", "")});
        }
        return ans;
    }
}
