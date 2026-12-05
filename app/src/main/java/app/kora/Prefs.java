package app.kora;

import android.content.Context;
import android.content.SharedPreferences;

/** All settings. */
final class Prefs {
    static final String GEM_KEY = "gemKey";
    static final String GEM_TEXT_MODEL = "gemTextModel";
    static final String GEM_TTS_MODEL = "gemTtsModel";
    static final String GEM_VOICE = "gemVoice";
    static final String DIALECT = "dialect";          // "egyptian" or "fusha"
    static final String HANDLE = "handle";
    static final String MUSIC = "music";              // "on" / "off"
    static final String SPEED = "speed";
    static final String SECTION = "section";          // "goal", "stats", "quiz"
    static final String QUIZ_TYPE = "quizType";       // "career", "mcq", "tf"
    static final String DRAFT_PREFIX = "draft_";
    static final String HISTORY = "history";
    static final String SEARCH = "search";
    static final String GOAL_STYLE = "goalStyle";     // anime, classic, mix            // "on" only for paid keys
    static final String ENGINE = "engine";            // auto, gemini, azure, device
    static final String AZ_KEY = "azKey", AZ_REGION = "azRegion", AZ_VOICE = "azVoice";
    static final String GEM_TTS_DAY = "gemTtsDay";    // "yyyy-MM-dd|count" (Pacific day)
    static final String[] AZ_VOICES = {"ar-EG-ShakirNeural", "ar-EG-SalmaNeural", "ar-SA-HamedNeural", "ar-SA-ZariyahNeural",
            "ar-AE-HamdanNeural", "ar-AE-FatimaNeural", "ar-JO-TaimNeural", "ar-SY-LaithNeural"};

    static final String DEF_TEXT_MODEL = "gemini-flash-latest";
    static final String DEF_TTS_MODEL = "gemini-3.8-flash-tts";
    static final String DEF_VOICE = "Fenrir";

    static final String[] VOICES = {
            "Fenrir", "Puck", "Charon", "Orus", "Algenib", "Iapetus", "Alnilam", "Rasalgethi",
            "Enceladus", "Schedar", "Sadaltager", "Umbriel", "Zubenelgenubi", "Achird", "Algieba",
            "Gacrux", "Kore", "Zephyr", "Leda", "Aoede", "Callirrhoe", "Autonoe", "Despina",
            "Erinome", "Laomedeia", "Achernar", "Pulcherrima", "Sadachbia", "Vindemiatrix", "Sulafat"};

    private Prefs() {}

    static SharedPreferences p(Context c) { return c.getSharedPreferences("kora", Context.MODE_PRIVATE); }

    static String s(Context c, String k, String def) {
        String v = p(c).getString(k, null);
        return v == null || v.trim().isEmpty() ? def : v;
    }

    static String s(Context c, String k) {
        switch (k) {
            case GEM_TEXT_MODEL: return s(c, k, DEF_TEXT_MODEL);
            case GEM_TTS_MODEL: return s(c, k, DEF_TTS_MODEL);
            case GEM_VOICE: return s(c, k, DEF_VOICE);
            case DIALECT: return s(c, k, "egyptian");
            case MUSIC: return s(c, k, "on");
            case SPEED: return s(c, k, "1.08");
            case SECTION: return s(c, k, "goal");
            case QUIZ_TYPE: return s(c, k, "career");
            case ENGINE: return s(c, k, "auto");
            case SEARCH: return s(c, k, "off");
            case GOAL_STYLE: return s(c, k, "anime");
            case AZ_REGION: return s(c, k, "uaenorth");
            case AZ_VOICE: return s(c, k, Prefs.egyptian(c) ? "ar-EG-ShakirNeural" : "ar-SA-HamedNeural");
            default: return s(c, k, "");
        }
    }

    static float speed(Context c) {
        try { return Math.max(0.85f, Math.min(1.4f, Float.parseFloat(s(c, SPEED)))); } catch (Exception e) { return 1.08f; }
    }

    static boolean egyptian(Context c) { return s(c, DIALECT).equals("egyptian"); }

    static void put(Context c, String k, String v) { p(c).edit().putString(k, v == null ? "" : v.trim()).apply(); }
}
