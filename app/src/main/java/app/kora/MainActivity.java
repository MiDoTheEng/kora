package app.kora;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.media.AudioAttributes;
import android.media.AudioFormat;
import android.media.AudioTrack;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.Spinner;
import android.widget.TextView;
import android.widget.Toast;
import android.widget.VideoView;

import org.json.JSONArray;
import org.json.JSONObject;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

@SuppressWarnings("deprecation")
public class MainActivity extends Activity {
    static final int BG = 0xFF07110C, CARD = 0xFF0F1E16, FIELD = 0xFF142A1E, ACC = 0xFFB6F23C,
            TXT = 0xFFEAF2EC, MUTE = 0xFF8AA394, AMBER = 0xFFE5B85C, RED = 0xFFFF6B6B;

    private final ExecutorService ex = Executors.newSingleThreadExecutor();
    private final Handler ui = new Handler(Looper.getMainLooper());
    private FrameLayout root;
    private Typeface head, body;
    private Script script;
    private Producer prod;
    private AudioTrack player;
    private String screen = "home";
    private final List<EditText> sayFields = new ArrayList<>();
    private EditText titleF, descF, tagsF;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        head = Draw.font(this, "ReemKufi.ttf", Typeface.DEFAULT_BOLD);
        body = Draw.font(this, "ElMessiri.ttf", Typeface.DEFAULT);
        root = new FrameLayout(this);
        root.setBackgroundColor(BG);
        root.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        root.setOnApplyWindowInsetsListener((v, in) -> {
            v.setPadding(in.getSystemWindowInsetLeft(), in.getSystemWindowInsetTop(),
                    in.getSystemWindowInsetRight(), in.getSystemWindowInsetBottom());
            return in.consumeSystemWindowInsets();
        });
        setContentView(root);
        takeShared(getIntent());
        showHome();
    }

    @Override
    protected void onNewIntent(Intent i) {
        super.onNewIntent(i);
        if (takeShared(i) && prod == null) showHome();
    }

    private boolean takeShared(Intent i) {
        if (i != null && Intent.ACTION_SEND.equals(i.getAction())) {
            String t = i.getStringExtra(Intent.EXTRA_TEXT);
            if (t != null && !t.trim().isEmpty()) {
                if (Ai.link(t) != null) Prefs.put(this, Prefs.SECTION, "goal");   // a shared video link = a goal
                Prefs.put(this, Prefs.DRAFT_PREFIX + Prefs.s(this, Prefs.SECTION), t);
                return true;
            }
        }
        return false;
    }

    @Override
    public void onBackPressed() {
        switch (screen) {
            case "progress": return;
            case "home": super.onBackPressed(); return;
            case "result-history": showHistory(); return;
            default: showHome();
        }
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        if (player != null) player.release();
        ex.shutdownNow();
    }

    // ================================================================== home

    private static final String[][] SECTIONS = {
            {"goal", "الأهداف", "إعادة رسم أي هدف"},
            {"stats", "أرقام", "إنفوجرافيك متحرك"},
            {"quiz", "كويز", "خمّن وجاوب"}};

    private void showHome() {
        screen = "home";
        if (prod == null) getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        String sec = Prefs.s(this, Prefs.SECTION);
        LinearLayout col = page("كورة · Kora", true);
        if (Prefs.s(this, Prefs.GEM_KEY).isEmpty()) {
            TextView w = label("محتاج مفتاح Gemini (مجاني) — افتح الإعدادات ⚙ وحطه.", 14, AMBER);
            w.setOnClickListener(v -> showSettings());
            col.addView(w);
            gap(col, 10);
        }
        String engNow = Prefs.s(this, Prefs.ENGINE);
        if (engNow.equals("auto") || engNow.equals("gemini")) {
            int used = Tts.usedToday(this), left = Math.max(0, Tts.GEMINI_FREE_PER_DAY - used);
            String more = engNow.equals("gemini") ? "" : Prefs.s(this, Prefs.AZ_KEY).isEmpty()
                    ? " — بعدها بصوت الموبايل (أو حط مفتاح Azure المجاني)" : " — بعدها بصوت Azure";
            col.addView(label("صوت Gemini: فاضل حوالي " + left + " فيديو النهاردة" + more, 13, left == 0 ? AMBER : MUTE));
            gap(col, 10);
        } else {
            col.addView(label("الصوت: " + (engNow.equals("azure") ? "Azure" : "صوت الموبايل"), 13, MUTE));
            gap(col, 10);
        }
        // section cards
        LinearLayout tabs = row();
        for (String[] s : SECTIONS) {
            LinearLayout c = new LinearLayout(this);
            c.setOrientation(LinearLayout.VERTICAL);
            c.setGravity(Gravity.CENTER);
            c.setPadding(dp(6), dp(14), dp(6), dp(14));
            boolean on = s[0].equals(sec);
            GradientDrawable dr = new GradientDrawable();
            dr.setCornerRadius(dp(18));
            dr.setColor(on ? ACC : CARD);
            if (!on) dr.setStroke(dp(1), 0x33B6F23C);
            c.setBackground(dr);
            TextView t1 = label(s[1], 19, on ? BG : TXT, head);
            t1.setGravity(Gravity.CENTER);
            TextView t2 = label(s[2], 12, on ? 0xCC07110C : MUTE);
            t2.setGravity(Gravity.CENTER);
            c.addView(t1);
            c.addView(t2);
            c.setOnClickListener(v -> { Prefs.put(this, Prefs.SECTION, s[0]); showHome(); });
            tabs.addView(weight(c));
            if (s != SECTIONS[SECTIONS.length - 1]) gapH(tabs, 8);
        }
        col.addView(tabs);
        gap(col, 16);

        String hint, about;
        switch (sec) {
            case "stats":
                about = "اكتب موضوع أرقام: ترتيب، مقارنة بين لاعبين، أو أرقام مذهلة. كورة بيجيب الأرقام ويعمل إنفوجرافيك متحرك بصوت معلق.";
                hint = "مثال: أكتر 5 هدافين في تاريخ الدوري الإنجليزي\nأو: صلاح ضد هالاند الموسم ده";
                break;
            case "quiz":
                about = "كويز بيخلي الناس تكتب إجاباتها في الكومنتات — ده أحسن حاجة للوصول. اختار النوع واكتب موضوع (أو سيبه فاضي).";
                hint = "مثال: نجوم كأس العالم 2010، لاعبين عرب في أوروبا… (اختياري)";
                break;
            default:
                about = "سيب كورة يختار الهدف بنفسه، أو الصق لينك يوتيوب للجون (أو شيّره من يوتيوب لكورة) — هيتفرّج عليه ويرسم الهجمة لعيبة على ملعب، بكاميرا وتعليق وجمهور، من غير ولا لقطة من الفيديو.";
                hint = "الصق لينك الجون هنا…\nأو اكتب: هدف صلاح في توتنهام 2019\nأو سيبه فاضي وكورة يختار";
        }
        col.addView(label(about, 14, MUTE));
        gap(col, 10);

        if (sec.equals("quiz")) {
            String qt = Prefs.s(this, Prefs.QUIZ_TYPE);
            String[][] types = {{"career", "مسيرة لاعب"}, {"mcq", "اختيار من متعدد"}, {"tf", "صح ولا غلط"}};
            LinearLayout r = row();
            for (String[] ty : types) {
                Button b = chip(ty[1], ty[0].equals(qt), v -> { Prefs.put(this, Prefs.QUIZ_TYPE, ty[0]); showHome(); });
                r.addView(weight(b));
                if (ty != types[2]) gapH(r, 6);
            }
            col.addView(r);
            gap(col, 10);
        }

        EditText in = field(hint, 3);
        in.setText(Prefs.s(this, Prefs.DRAFT_PREFIX + sec, ""));
        col.addView(in);
        gap(col, 8);

        LinearLayout ideasBox = new LinearLayout(this);
        ideasBox.setOrientation(LinearLayout.VERTICAL);
        Button ideas = btn("اقترح عليّا أفكار", false, null);
        ideas.setOnClickListener(v -> {
            ideas.setEnabled(false);
            ideas.setText("بدوّر على أفكار…");
            ex.submit(() -> {
                try {
                    Ai.Answer a = Ai.ideas(this, sec, seen(sec));
                    remember(sec, a.json.optJSONArray("ideas"));
                    ui.post(() -> { ideas.setVisibility(View.GONE); showIdeas(ideasBox, a.json, in); });
                } catch (Throwable e) {
                    ui.post(() -> { ideas.setEnabled(true); ideas.setText("اقترح عليّا أفكار"); error(e); });
                }
            });
        });
        col.addView(ideas);
        col.addView(ideasBox);
        gap(col, 10);
        if (sec.equals("goal")) {
            String gsNow = Prefs.s(this, Prefs.GOAL_STYLE);
            String[][] styles = {{"anime", "أنمي"}, {"classic", "عادي"}, {"mix", "متنوع"}};
            LinearLayout sr = row();
            sr.addView(label("الشكل:  ", 14, MUTE));
            for (String[] st : styles) {
                Button b = chip(st[1], st[0].equals(gsNow), v -> { Prefs.put(this, Prefs.GOAL_STYLE, st[0]); showHome(); });
                sr.addView(weight(b));
                if (st != styles[2]) gapH(sr, 6);
            }
            col.addView(sr);
            gap(col, 8);
            LinearLayout auto = row();
            auto.addView(weight(btn("أحدث أهداف\nالبريميرليج", false, v -> {
                if (Ai.search(this)) { plan("goal", Ai.RECENT); return; }
                // free keys can't search the news: pick a goal on YouTube and share it to Kora
                toast("اختار أي جون، ودوس مشاركة ← Kora");
                try {
                    startActivity(new Intent(Intent.ACTION_VIEW,
                            Uri.parse("https://www.youtube.com/results?search_query=Premier+League+goals+this+week")));
                } catch (Exception ignored) { }
            })));
            gapH(auto, 8);
            auto.addView(weight(btn("هدف تاريخي\nمشهور", false, v -> plan("goal", Ai.CLASSIC))));
            col.addView(auto);
            gap(col, 8);
        }
        col.addView(btn(sec.equals("goal") ? "حوّل الهدف لفيديو" : "جهّز السكريبت", true, v -> {
            String q = in.getText().toString().trim();
            Prefs.put(this, Prefs.DRAFT_PREFIX + sec, q);
            plan(sec, q);
        }));
        gap(col, 18);
        LinearLayout r2 = row();
        r2.addView(weight(btn("فيديوهاتي", false, v -> showHistory())));
        gapH(r2, 8);
        r2.addView(weight(btn("الإعدادات", false, v -> showSettings())));
        col.addView(r2);
        gap(col, 16);
        LinearLayout tips = card();
        tips.addView(label("عشان القناة تتقبل في الربح", 15, ACC, head));
        tips.addView(label("• كل فيديو هنا محتوى أصلي: رسم وصوت ومزيكا متعملين على الموبايل، مفيش لقطات من ماتشات.\n"
                + "• راجع المعلومات في شاشة المراجعة قبل ما تعمل الفيديو.\n"
                + "• نزّل 1–3 شورتس في اليوم في مواعيد ثابتة، ونوّع بين الأقسام.\n"
                + "• رد على الكومنتات، خصوصًا في الكويز.", 13, TXT));
        col.addView(tips);
    }

    private void showIdeas(LinearLayout box, JSONObject j, EditText in) {
        JSONArray arr = j.optJSONArray("ideas");
        if (arr == null) return;
        box.addView(label("اضغط على فكرة:", 13, MUTE));
        HorizontalScrollView hs = new HorizontalScrollView(this);
        hs.setHorizontalScrollBarEnabled(false);
        LinearLayout r = row();
        r.setLayoutParams(new FrameLayout.LayoutParams(-2, -2));
        for (int i = 0; i < arr.length(); i++) {
            JSONObject o = arr.optJSONObject(i);
            if (o == null) continue;
            String q = o.optString("query", o.optString("label"));
            Button b = chip(o.optString("label", q), false, v -> in.setText(q));
            b.setLayoutParams(new LinearLayout.LayoutParams(-2, -2));
            r.addView(b);
            gapH(r, 6);
        }
        hs.addView(r);
        box.addView(hs);
    }

    // ================================================================== plan + review

    /** Ideas already shown for a section (newest last, up to 80), so suggestions don't repeat. */
    private List<String> seen(String sec) {
        List<String> out = new ArrayList<>();
        try {
            JSONArray a = new JSONArray(Prefs.s(this, "seen_" + sec, "[]"));
            for (int i = 0; i < a.length(); i++) out.add(a.optString(i));
        } catch (Exception ignored) { }
        return out;
    }

    private void remember(String sec, JSONArray ideas) {
        if (ideas == null) return;
        List<String> s = seen(sec);
        for (int i = 0; i < ideas.length(); i++) {
            JSONObject o = ideas.optJSONObject(i);
            if (o != null) s.add(o.optString("label"));
        }
        JSONArray out = new JSONArray();
        for (int i = Math.max(0, s.size() - 80); i < s.size(); i++) out.put(s.get(i));
        Prefs.put(this, "seen_" + sec, out.toString());
    }

    /** Goals already made (and the one on screen), so Kora's own picks never repeat. */
    private List<String> madeGoals() {
        List<String> out = new ArrayList<>();
        JSONArray h = Producer.history(this);
        for (int i = h.length() - 1; i >= 0 && out.size() < 40; i--) {
            JSONObject e = h.optJSONObject(i);
            JSONObject sc = e == null ? null : e.optJSONObject("script");
            if (sc != null && "goal".equals(sc.optString("kind"))) out.add(goalName(sc.optJSONObject("data")));
        }
        if (script != null && "goal".equals(script.kind)) out.add(goalName(script.data));
        out.addAll(seen("goalpick"));
        return out;
    }

    private static String goalName(JSONObject d) {
        if (d == null) return "";
        JSONObject h = d.optJSONObject("home"), a = d.optJSONObject("away");
        return d.optString("scorer") + " (" + (h == null ? "" : h.optString("name")) + " - " + (a == null ? "" : a.optString("name"))
                + ", " + d.optString("date") + ")";
    }

    private void plan(String sec, String q) {
        List<String> avoid = sec.equals("goal") && (q.isEmpty() || q.startsWith("::")) ? madeGoals() : null;
        if (sec.equals("goal") && Ai.youtube(q) != null) showBusy("بتفرّج على الجون وبرسم الهجمة…");
        else if (sec.equals("goal") && (q.isEmpty() || q.startsWith("::"))) showBusy("بختارلك هدف حلو…");
        else showBusy(sec.equals("goal") ? "بدوّر على الهدف ومشوار الهجمة…" : sec.equals("stats") ? "بجمع الأرقام من المصادر…" : "بحضّر الأسئلة…");
        String qt = Prefs.s(this, Prefs.QUIZ_TYPE);
        ex.submit(() -> {
            try {
                Ai.Answer a = sec.equals("goal") ? Ai.goal(this, q, avoid) : sec.equals("stats") ? Ai.stats(this, q) : Ai.quiz(this, qt, q);
                Script s = Script.build(sec, qt, q, a);
                if (sec.equals("goal") && (q.isEmpty() || q.startsWith("::"))) {
                    JSONArray one = new JSONArray().put(new JSONObject().put("label", goalName(s.data)));
                    remember("goalpick", one);
                }
                ui.post(() -> { getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON); script = s; showReview(); });
            } catch (Throwable e) {
                ui.post(() -> { showHome(); error(e); });
            }
        });
    }

    private static String roleName(Script.Beat b) {
        switch (b.role) {
            case "intro": return "البداية";
            case "hook": return "الافتتاحية";
            case "step": return "لمسة " + (b.ref + 1);
            case "goal": return "لحظة الهدف";
            case "replay": return "الإعادة";
            case "item": return "المركز " + (b.ref + 1);
            case "row": return "مقارنة " + (b.ref + 1);
            case "num": return "رقم " + (b.ref + 1);
            case "verdict": return "الخلاصة";
            case "hint": return "التلميح";
            case "q": return "سؤال " + (b.ref + 1);
            case "reveal": return "الإجابة" + (b.ref >= 0 ? " " + (b.ref + 1) : "");
            case "outro": return "الختام";
            default: return b.role;
        }
    }

    private void showReview() {
        screen = "review";
        Script s = script;
        LinearLayout col = page("راجع قبل الفيديو", false);
        LinearLayout sum = card();
        sum.addView(label("اللي هيظهر في الفيديو", 15, ACC, head));
        TextView st = label(summary(s), 15, TXT, body);
        st.setTextIsSelectable(true);
        sum.addView(st);
        col.addView(sum);

        if (!s.sources.isEmpty()) {
            LinearLayout src = card();
            src.addView(label("المصادر (اضغط للفتح)", 15, ACC, head));
            for (String[] x : s.sources) {
                TextView t = label("• " + x[0], 13, MUTE);
                t.setPadding(0, dp(3), 0, dp(3));
                t.setOnClickListener(v -> {
                    try { startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(x[1]))); } catch (Exception ignored) { }
                });
                src.addView(t);
            }
            col.addView(src);
        } else {
            col.addView(label("المعلومات دي من معرفة Gemini من غير بحث — راجع الأسماء والأرقام بسرعة قبل ما تعمل الفيديو، ولو فيه غلطة عدّلها أو اطلب نسخة تانية.", 13, AMBER));
            gap(col, 8);
        }

        col.addView(label("التعليق الصوتي (تقدر تعدّل)", 15, ACC, head));
        gap(col, 6);
        sayFields.clear();
        for (Script.Beat b : s.beats) {
            if (b.say.isEmpty() && !b.role.equals("hint")) continue;
            col.addView(label(roleName(b), 12, MUTE));
            EditText e = field("", 1);
            e.setText(b.say);
            e.setTag(b);
            sayFields.add(e);
            col.addView(e);
            gap(col, 6);
        }
        gap(col, 6);
        col.addView(label("العنوان", 13, MUTE));
        titleF = field("", 1);
        titleF.setText(s.title);
        col.addView(titleF);
        gap(col, 6);
        col.addView(label("الوصف", 13, MUTE));
        descF = field("", 3);
        descF.setText(s.description);
        col.addView(descF);
        gap(col, 6);
        col.addView(label("الهاشتاجات", 13, MUTE));
        tagsF = field("", 1);
        tagsF.setText(String.join(" ", s.tags));
        col.addView(tagsF);
        gap(col, 14);
        col.addView(btn("اعمل الفيديو", true, v -> { collect(); produce(); }));
        gap(col, 8);
        LinearLayout r = row();
        r.addView(weight(btn("نسخة تانية", false, v -> plan(s.kind, s.query))));
        gapH(r, 8);
        r.addView(weight(btn("رجوع", false, v -> showHome())));
        col.addView(r);
    }

    private void collect() {
        if (script == null) return;
        for (EditText e : sayFields) ((Script.Beat) e.getTag()).say = e.getText().toString().trim();
        if (titleF != null) script.title = titleF.getText().toString().trim();
        if (descF != null) script.description = descF.getText().toString().trim();
        if (tagsF != null) {
            script.tags.clear();
            for (String x : tagsF.getText().toString().split("[\\s,]+")) {
                x = x.replace("#", "").trim();
                if (!x.isEmpty()) script.tags.add(x);
            }
        }
    }

    private String summary(Script s) {
        JSONObject d = s.data;
        StringBuilder b = new StringBuilder();
        try {
            if (s.kind.equals("goal")) {
                JSONObject h = d.optJSONObject("home"), a = d.optJSONObject("away");
                b.append(d.optString("competition")).append(" · ").append(d.optString("date")).append('\n');
                b.append(h == null ? "" : h.optString("name")).append(" × ").append(a == null ? "" : a.optString("name"));
                JSONArray sb = d.optJSONArray("score_before");
                if (sb != null) b.append("  (").append(sb.optInt(0)).append("-").append(sb.optInt(1)).append(" قبل الهدف)");
                b.append("\nالدقيقة ").append(d.optString("minute")).append(" · الهداف: ").append(d.optString("scorer")).append("\n\n");
                JSONArray st = d.optJSONArray("steps");
                if (st != null) for (int i = 0; i < st.length(); i++) {
                    JSONObject o = st.getJSONObject(i);
                    b.append(i + 1).append(". ").append(o.optString("player"));
                    if (o.optInt("number") > 0) b.append(" (").append(o.optInt("number")).append(")");
                    b.append(" — ").append(action(o.optString("action"))).append('\n');
                }
            } else if (s.kind.equals("stats")) {
                b.append(d.optString("headline")).append('\n').append(d.optString("subtitle")).append('\n')
                        .append(d.optString("as_of")).append("\n\n");
                if (s.sub.equals("versus")) {
                    JSONObject a = d.optJSONObject("a"), bb = d.optJSONObject("b");
                    b.append(a == null ? "" : a.optString("name")).append("  ضد  ").append(bb == null ? "" : bb.optString("name")).append('\n');
                    JSONArray rows = d.optJSONArray("rows");
                    if (rows != null) for (int i = 0; i < rows.length(); i++) {
                        JSONObject r = rows.getJSONObject(i);
                        b.append("• ").append(r.optString("label")).append(": ").append(StatsScene.fmt(r.optDouble("a"), r.optDouble("a")))
                                .append(" / ").append(StatsScene.fmt(r.optDouble("b"), r.optDouble("b"))).append(' ').append(r.optString("unit")).append('\n');
                    }
                } else {
                    JSONArray it = d.optJSONArray("items");
                    if (it != null) for (int i = 0; i < it.length(); i++) {
                        JSONObject o = it.getJSONObject(i);
                        b.append(s.sub.equals("ranking") ? (i + 1) + ". " + o.optString("name") + " — " : "• " + o.optString("label") + ": ")
                                .append(StatsScene.fmt(o.optDouble("value"), o.optDouble("value"))).append(' ')
                                .append(s.sub.equals("ranking") ? d.optString("unit") : o.optString("unit")).append('\n');
                    }
                }
            } else {
                if (s.sub.equals("career")) {
                    b.append("الإجابة: ").append(d.optString("answer")).append(" (").append(d.optInt("number")).append(")\n");
                    JSONArray cl = d.optJSONArray("clubs");
                    if (cl != null) for (int i = 0; i < cl.length(); i++) {
                        JSONObject o = cl.getJSONObject(i);
                        b.append("• ").append(o.optString("years")).append("  ").append(o.optString("club"));
                        if (o.optInt("apps") > 0) b.append("  ·  ").append(o.optInt("apps")).append(" مباراة");
                        if (o.optInt("goals") > 0) b.append("  ·  ").append(o.optInt("goals")).append(" هدف");
                        b.append('\n');
                    }
                    b.append("تلميح: ").append(d.optString("hint"));
                } else {
                    JSONArray qs = d.optJSONArray("questions");
                    if (qs != null) for (int i = 0; i < qs.length(); i++) {
                        JSONObject q = qs.getJSONObject(i);
                        if (s.sub.equals("tf")) {
                            b.append(i + 1).append(". ").append(q.optString("statement")).append("  ← ")
                                    .append(q.optBoolean("true") ? "صح" : "غلط").append('\n');
                        } else {
                            b.append(i + 1).append(". ").append(q.optString("q")).append('\n');
                            JSONArray op = q.optJSONArray("options");
                            if (op != null) for (int k = 0; k < op.length(); k++)
                                b.append(k == q.optInt("correct") ? "   ✔ " : "   • ").append(op.optString(k)).append('\n');
                        }
                    }
                }
            }
        } catch (Exception ignored) { }
        return b.toString().trim();
    }

    private static String action(String a) {
        switch (a) {
            case "carry": return "ينطلق بالكرة";
            case "dribble": return "يراوغ";
            case "through_ball": return "تمريرة بينية";
            case "cross": return "عرضية";
            case "shot": return "تسديدة";
            case "header": return "رأسية";
            default: return "تمريرة";
        }
    }

    // ================================================================== produce

    private void produce() {
        screen = "progress";
        LinearLayout col = page("بعمل الفيديو", false);
        ImageView preview = new ImageView(this);
        preview.setBackgroundColor(CARD);
        preview.setScaleType(ImageView.ScaleType.FIT_CENTER);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(dp(216), dp(384));
        lp.gravity = Gravity.CENTER_HORIZONTAL;
        col.addView(preview, lp);
        gap(col, 16);
        TextView st = label("بنبدأ…", 15, TXT);
        st.setGravity(Gravity.CENTER);
        col.addView(st);
        gap(col, 10);
        ProgressBar bar = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
        bar.setMax(1000);
        col.addView(bar, new LinearLayout.LayoutParams(-1, dp(10)));
        gap(col, 8);
        col.addView(label("خلي الأبلكيشن مفتوح لحد ما يخلص. الصوت بيتحفظ، فـ\"شكل جديد\" لنفس الفيديو ببلاش.", 13, MUTE));
        gap(col, 16);
        col.addView(btn("إلغاء", false, v -> { if (prod != null) prod.cancelled = true; }));

        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        final Producer g = new Producer(this, script, (text, p, pv) -> ui.post(() -> {
            st.setText(text);
            bar.setProgress((int) (p * 1000));
            if (pv != null) preview.setImageBitmap(pv);
        }));
        prod = g;
        ex.submit(() -> {
            try {
                Producer.Result r = g.run();
                ui.post(() -> { done(); showResult(r.uri, r.title, r.description, r.seconds, false); });
            } catch (InterruptedException e) {
                ui.post(() -> { done(); toast("اتلغى."); showReview(); });
            } catch (Throwable e) {
                ui.post(() -> { done(); showReview(); error(e); });
            }
        });
    }

    private void done() {
        prod = null;
        getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
    }

    private void showResult(Uri uri, String title, String desc, double sec, boolean fromHistory) {
        screen = fromHistory ? "result-history" : "result";
        LinearLayout col = page(fromHistory ? "فيديو محفوظ" : "الفيديو جاهز", false);
        FrameLayout box = new FrameLayout(this);
        VideoView vv = new VideoView(this);
        box.addView(vv, new FrameLayout.LayoutParams(-1, -1));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(dp(243), dp(432));
        lp.gravity = Gravity.CENTER_HORIZONTAL;
        col.addView(box, lp);
        boolean exists = videoExists(uri);
        if (exists) {
            vv.setVideoURI(uri);
            vv.setOnPreparedListener(mp -> { mp.setLooping(true); vv.start(); });
            vv.setOnErrorListener((mp, w, e) -> { toast("مش قادر أشغله هنا — الملف في Movies/Kora."); return true; });
        }
        gap(col, 10);
        TextView info = label(exists ? "محفوظ في Movies/Kora  ·  " + (int) Math.round(sec) + " ثانية"
                + (!fromHistory && !Tts.lastEngine.isEmpty() ? "  ·  الصوت: " + Tts.lastEngine : "")
                : "الملف اتمسح من الموبايل — استخدم \"اعمله تاني\".", 13, exists ? MUTE : AMBER);
        info.setGravity(Gravity.CENTER);
        col.addView(info);
        gap(col, 14);
        if (exists) {
            col.addView(btn("شارك الفيديو (يوتيوب)", true, v -> shareVideo(uri, title, desc)));
            gap(col, 8);
        }
        LinearLayout r1 = row();
        r1.addView(weight(btn("انسخ العنوان", false, v -> copy("العنوان", title))));
        gapH(r1, 8);
        r1.addView(weight(btn("انسخ الوصف", false, v -> copy("الوصف", desc))));
        col.addView(r1);
        gap(col, 8);
        LinearLayout cap = card();
        cap.addView(label("العنوان", 13, MUTE));
        cap.addView(label(title, 17, TXT, body));
        gap(cap, 8);
        cap.addView(label("الوصف", 13, MUTE));
        TextView d = label(desc, 15, TXT, body);
        d.setTextIsSelectable(true);
        cap.addView(d);
        col.addView(cap);
        if (script != null) {
            col.addView(btn(fromHistory ? "اعمله تاني (شكل جديد)" : "شكل جديد (نفس الصوت، ببلاش)", false, v -> produce()));
            gap(col, 8);
            col.addView(btn("عدّل التعليق والعنوان", false, v -> showReview()));
            gap(col, 8);
        }
        col.addView(btn("فيديوهاتي", false, v -> showHistory()));
        gap(col, 8);
        col.addView(btn("فيديو جديد", false, v -> { script = null; showHome(); }));
    }

    // ================================================================== history

    private void showHistory() {
        screen = "history";
        LinearLayout col = page("فيديوهاتي", false);
        JSONArray h = Producer.history(this);
        if (h.length() == 0) col.addView(label("لسه معملتش فيديوهات.", 15, MUTE));
        String[] names = {"goal", "هدف", "stats", "أرقام", "quiz", "كويز"};
        for (int i = h.length() - 1; i >= 0; i--) {
            JSONObject e = h.optJSONObject(i);
            if (e == null) continue;
            LinearLayout c = card();
            String k = e.optString("kind");
            String kn = k;
            for (int x = 0; x < names.length; x += 2) if (names[x].equals(k)) kn = names[x + 1];
            c.addView(label(kn + "  ·  " + date(e.optLong("t")), 12, ACC));
            c.addView(label(e.optString("title"), 16, TXT, body));
            c.setOnClickListener(v -> {
                try { script = Script.fromJson(e.getJSONObject("script")); } catch (Exception ex2) { script = null; }
                showResult(Uri.parse(e.optString("uri")), e.optString("title"), e.optString("desc"), e.optDouble("sec"), true);
            });
            c.setOnLongClickListener(v -> {
                new AlertDialog.Builder(this, AlertDialog.THEME_DEVICE_DEFAULT_DARK)
                        .setMessage("أشيله من القائمة؟ (الفيديو نفسه هيفضل في Movies/Kora)")
                        .setPositiveButton("شيله", (dd, w) -> { Producer.removeHistory(this, e.optLong("t")); showHistory(); })
                        .setNegativeButton("لا", null).show();
                return true;
            });
            col.addView(c);
        }
    }

    // ================================================================== settings

    private void showSettings() {
        screen = "settings";
        LinearLayout col = page("الإعدادات", false);
        LinearLayout k = card();
        k.addView(label("مفتاح Gemini (مجاني)", 15, ACC, head));
        k.addView(label("خده من aistudio.google.com ← Get API key. نفس المفتاح بتاع Bayt ينفع.", 13, MUTE));
        EditText key = plain("AIza…", Prefs.s(this, Prefs.GEM_KEY));
        key.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        k.addView(key);
        col.addView(k);

        LinearLayout v = card();
        v.addView(label("الصوت", 15, ACC, head));
        v.addView(label("Gemini أحلى صوت بس المجاني فيه حوالي 10 تسجيلات في اليوم بس (كورة بيسجل الفيديو كله في تسجيل واحد = 10 فيديوهات). "
                + "\"تلقائي\" بيكمّل بـ Azure (500 ألف حرف ببلاش كل شهر ≈ 1000 فيديو) أو بصوت الموبايل (غير محدود) لما الحد يخلص.", 13, MUTE));
        v.addView(label("مصدر الصوت", 13, MUTE));
        String[] engines = {"تلقائي", "Gemini بس", "Azure", "صوت الموبايل"};
        String[] engineIds = {"auto", "gemini", "azure", "device"};
        Spinner eng = spinner(engines, engines[Math.max(0, Arrays.asList(engineIds).indexOf(Prefs.s(this, Prefs.ENGINE)))]);
        v.addView(eng);
        v.addView(label("اللهجة", 13, MUTE));
        Spinner dial = spinner(new String[]{"مصري", "فصحى"}, Prefs.egyptian(this) ? "مصري" : "فصحى");
        v.addView(dial);
        v.addView(label("صوت Gemini", 13, MUTE));
        Spinner voice = spinner(Prefs.VOICES, Prefs.s(this, Prefs.GEM_VOICE));
        v.addView(voice);
        v.addView(label("السرعة (1.0 عادي)", 13, MUTE));
        EditText speed = plain("1.08", Prefs.s(this, Prefs.SPEED));
        v.addView(speed);
        gap(v, 8);
        v.addView(label("Azure Speech (اختياري، مجاني): portal.azure.com ← Speech service ← Pricing tier: Free F0 ← Keys and Endpoint", 13, MUTE));
        EditText azKey = plain("Azure key", Prefs.s(this, Prefs.AZ_KEY));
        azKey.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        v.addView(azKey);
        EditText azRegion = plain("uaenorth", Prefs.s(this, Prefs.AZ_REGION));
        v.addView(azRegion);
        Spinner azVoice = spinner(Prefs.AZ_VOICES, Prefs.s(this, Prefs.AZ_VOICE));
        v.addView(azVoice);
        gap(v, 6);
        Button test = btn("جرّب الصوت", false, null);
        test.setOnClickListener(x -> {
            Prefs.put(this, Prefs.GEM_KEY, key.getText().toString().trim());
            saveVoice(eng, engineIds, dial, voice, speed, azKey, azRegion, azVoice);
            if (Prefs.s(this, Prefs.ENGINE).equals("gemini") || Prefs.s(this, Prefs.ENGINE).equals("auto"))
                toast("التجربة بتاخد تسجيل من الـ 10 بتوع Gemini النهاردة");
            test.setEnabled(false);
            ex.submit(() -> {
                try {
                    float[][] p = Tts.speakAll(this, java.util.Collections.singletonList(Prefs.egyptian(this)
                            ? "صلاح ياخد الكورة… يراوغ… يشوط… جووووول!" : "صلاحٌ يستلم الكرة… يراوغ… يسدد… هدف!"), new int[]{Tts.HYPE});
                    ui.post(() -> { test.setEnabled(true); toast("الصوت: " + Tts.lastEngine); play(p[0]); });
                } catch (Throwable e) {
                    ui.post(() -> { test.setEnabled(true); error(e); });
                }
            });
        });
        v.addView(test);
        col.addView(v);

        LinearLayout o = card();
        o.addView(label("القناة", 15, ACC, head));
        o.addView(label("اسم القناة (يظهر صغير على الفيديو)", 13, MUTE));
        EditText handle = plain("@KoraShorts", Prefs.s(this, Prefs.HANDLE));
        o.addView(handle);
        o.addView(label("مزيكا خلفية (متولّدة، من غير حقوق)", 13, MUTE));
        Spinner music = spinner(new String[]{"شغالة", "مقفولة"}, Prefs.s(this, Prefs.MUSIC).equals("off") ? "مقفولة" : "شغالة");
        o.addView(music);
        col.addView(o);

        LinearLayout adv = card();
        adv.addView(label("متقدم", 15, ACC, head));
        adv.addView(label("بحث جوجل (للمفاتيح المدفوعة بس — المجاني بيرفضه)", 13, MUTE));
        Spinner search = spinner(new String[]{"مقفول", "شغال"}, Ai.search(this) ? "شغال" : "مقفول");
        adv.addView(search);
        adv.addView(label("موديل النصوص", 13, MUTE));
        EditText tm = plain(Prefs.DEF_TEXT_MODEL, Prefs.s(this, Prefs.GEM_TEXT_MODEL));
        adv.addView(tm);
        adv.addView(label("موديل الصوت", 13, MUTE));
        EditText vm = plain(Prefs.DEF_TTS_MODEL, Prefs.s(this, Prefs.GEM_TTS_MODEL));
        adv.addView(vm);
        col.addView(adv);
        col.addView(btn("حفظ", true, x -> {
            saveSettings(key, handle, music, tm, vm);
            Prefs.put(this, Prefs.SEARCH, search.getSelectedItemPosition() == 1 ? "on" : "off");
            saveVoice(eng, engineIds, dial, voice, speed, azKey, azRegion, azVoice);
            toast("اتحفظ");
            showHome();
        }));
    }

    private void saveSettings(EditText key, EditText handle, Spinner music, EditText tm, EditText vm) {
        Prefs.put(this, Prefs.GEM_KEY, key.getText().toString().trim());
        Prefs.put(this, Prefs.HANDLE, handle.getText().toString().trim());
        Prefs.put(this, Prefs.MUSIC, music.getSelectedItemPosition() == 0 ? "on" : "off");
        Prefs.put(this, Prefs.GEM_TEXT_MODEL, tm.getText().toString().trim());
        Prefs.put(this, Prefs.GEM_TTS_MODEL, vm.getText().toString().trim());
    }

    private void saveVoice(Spinner eng, String[] ids, Spinner dial, Spinner voice, EditText speed, EditText azKey,
                           EditText azRegion, Spinner azVoice) {
        Prefs.put(this, Prefs.ENGINE, ids[eng.getSelectedItemPosition()]);
        Prefs.put(this, Prefs.DIALECT, dial.getSelectedItemPosition() == 0 ? "egyptian" : "fusha");
        Prefs.put(this, Prefs.GEM_VOICE, (String) voice.getSelectedItem());
        Prefs.put(this, Prefs.SPEED, speed.getText().toString().trim());
        Prefs.put(this, Prefs.AZ_KEY, azKey.getText().toString().trim());
        Prefs.put(this, Prefs.AZ_REGION, azRegion.getText().toString().trim());
        Prefs.put(this, Prefs.AZ_VOICE, (String) azVoice.getSelectedItem());
    }

    // ================================================================== helpers

    private void showBusy(String msg) {
        screen = "progress";
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        LinearLayout col = page("كورة", false);
        gap(col, 40);
        col.addView(new ProgressBar(this));
        gap(col, 16);
        TextView t = label(msg, 15, TXT);
        t.setGravity(Gravity.CENTER);
        col.addView(t);
        gap(col, 8);
        TextView t2 = label("ممكن ياخد دقيقة.", 13, MUTE);
        t2.setGravity(Gravity.CENTER);
        col.addView(t2);
    }

    private void play(float[] x) {
        if (x == null || x.length == 0) return;
        if (player != null) { player.release(); player = null; }
        short[] pcm = new short[x.length];
        for (int i = 0; i < x.length; i++) pcm[i] = (short) Math.max(-32767, Math.min(32767, x[i] * 32767));
        player = new AudioTrack.Builder()
                .setAudioAttributes(new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build())
                .setAudioFormat(new AudioFormat.Builder().setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                        .setSampleRate(AudioTools.SR).setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build())
                .setTransferMode(AudioTrack.MODE_STATIC)
                .setBufferSizeInBytes(Math.max(2, pcm.length * 2))
                .build();
        player.write(pcm, 0, pcm.length);
        player.play();
    }

    private boolean videoExists(Uri u) {
        try (android.database.Cursor c = getContentResolver().query(u, new String[]{android.provider.MediaStore.MediaColumns._ID}, null, null, null)) {
            return c != null && c.moveToFirst();
        } catch (Exception e) {
            return false;
        }
    }

    private void shareVideo(Uri uri, String title, String desc) {
        Intent s = new Intent(Intent.ACTION_SEND);
        s.setType("video/mp4");
        s.putExtra(Intent.EXTRA_STREAM, uri);
        s.putExtra(Intent.EXTRA_TITLE, title);
        s.putExtra(Intent.EXTRA_SUBJECT, title);
        s.putExtra(Intent.EXTRA_TEXT, desc);
        s.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        startActivity(Intent.createChooser(s, "شارك الفيديو"));
    }

    private LinearLayout page(String title, boolean settingsButton) {
        root.removeAllViews();
        ScrollView sv = new ScrollView(this);
        sv.setFillViewport(true);
        LinearLayout outer = new LinearLayout(this);
        outer.setGravity(Gravity.CENTER_HORIZONTAL);
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setPadding(dp(20), dp(18), dp(20), dp(32));
        int maxW = Math.min(getResources().getDisplayMetrics().widthPixels, dp(640));
        outer.addView(col, new LinearLayout.LayoutParams(maxW, -2));
        sv.addView(outer);
        root.addView(sv);
        LinearLayout hd = row();
        hd.setGravity(Gravity.CENTER_VERTICAL);
        if (!screen.equals("home") && !screen.equals("progress")) {
            TextView back = label("›", 32, ACC);
            back.setPadding(dp(14), 0, dp(14), dp(4));
            back.setOnClickListener(v -> onBackPressed());
            hd.addView(back);
        }
        TextView t = label(title, 26, ACC, head);
        hd.addView(t, new LinearLayout.LayoutParams(0, -2, 1));
        if (settingsButton) {
            TextView gear = label("⚙", 26, ACC);
            gear.setPadding(dp(12), 0, dp(12), 0);
            gear.setOnClickListener(v -> showSettings());
            hd.addView(gear);
        }
        col.addView(hd);
        gap(col, 12);
        return col;
    }

    private TextView label(String s, float sp, int color) { return label(s, sp, color, null); }

    private TextView label(String s, float sp, int color, Typeface tf) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextSize(sp);
        t.setTextColor(color);
        t.setLineSpacing(0, 1.15f);
        t.setTypeface(tf != null ? tf : body);
        t.setTextDirection(View.TEXT_DIRECTION_ANY_RTL);
        return t;
    }

    private Button btn(String s, boolean primary, View.OnClickListener l) {
        Button b = new Button(this);
        b.setText(s);
        b.setAllCaps(false);
        b.setTextSize(16);
        b.setTypeface(head);
        b.setTextColor(primary ? BG : ACC);
        GradientDrawable d = new GradientDrawable();
        d.setCornerRadius(dp(14));
        d.setColor(primary ? ACC : CARD);
        if (!primary) d.setStroke(dp(1), 0x55B6F23C);
        b.setBackground(d);
        b.setStateListAnimator(null);
        b.setPadding(dp(14), dp(12), dp(14), dp(12));
        if (l != null) b.setOnClickListener(l);
        b.setLayoutParams(new LinearLayout.LayoutParams(-1, -2));
        return b;
    }

    private Button chip(String s, boolean on, View.OnClickListener l) {
        Button b = btn(s, on, l);
        b.setTextSize(13);
        b.setPadding(dp(12), dp(6), dp(12), dp(6));
        return b;
    }

    private EditText field(String hint, int lines) {
        EditText e = new EditText(this);
        e.setHint(hint);
        e.setHintTextColor(MUTE);
        e.setTextColor(TXT);
        e.setTextSize(16);
        e.setTypeface(body);
        e.setMinLines(lines);
        e.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE);
        e.setGravity(Gravity.TOP | Gravity.START);
        e.setTextDirection(View.TEXT_DIRECTION_ANY_RTL);
        GradientDrawable d = new GradientDrawable();
        d.setCornerRadius(dp(12));
        d.setColor(FIELD);
        e.setBackground(d);
        e.setPadding(dp(14), dp(10), dp(14), dp(10));
        e.setLayoutParams(new LinearLayout.LayoutParams(-1, -2));
        return e;
    }

    private EditText plain(String hint, String value) {
        EditText e = field(hint, 1);
        e.setText(value);
        e.setTextDirection(View.TEXT_DIRECTION_LTR);
        e.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        return e;
    }

    private Spinner spinner(String[] items, String sel) {
        Spinner s = new Spinner(this);
        ArrayAdapter<String> ad = new ArrayAdapter<>(this, android.R.layout.simple_spinner_item, items);
        ad.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
        s.setAdapter(ad);
        int i = Arrays.asList(items).indexOf(sel);
        if (i >= 0) s.setSelection(i);
        return s;
    }

    private LinearLayout card() {
        LinearLayout l = new LinearLayout(this);
        l.setOrientation(LinearLayout.VERTICAL);
        GradientDrawable d = new GradientDrawable();
        d.setCornerRadius(dp(16));
        d.setColor(CARD);
        l.setBackground(d);
        l.setPadding(dp(16), dp(14), dp(16), dp(14));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.bottomMargin = dp(12);
        l.setLayoutParams(lp);
        return l;
    }

    private LinearLayout row() {
        LinearLayout r = new LinearLayout(this);
        r.setOrientation(LinearLayout.HORIZONTAL);
        r.setLayoutParams(new LinearLayout.LayoutParams(-1, -2));
        return r;
    }

    private View weight(View v) {
        v.setLayoutParams(new LinearLayout.LayoutParams(0, -2, 1));
        return v;
    }

    private void gap(ViewGroup g, int dp) { g.addView(new View(this), new LinearLayout.LayoutParams(1, dp(dp))); }

    private void gapH(ViewGroup g, int dp) { g.addView(new View(this), new LinearLayout.LayoutParams(dp(dp), 1)); }

    private int dp(int v) { return Math.round(v * getResources().getDisplayMetrics().density); }

    private void toast(String s) { Toast.makeText(this, s, Toast.LENGTH_LONG).show(); }

    private void copy(String label, String text) {
        ClipboardManager cm = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
        cm.setPrimaryClip(ClipData.newPlainText(label, text));
        toast("اتنسخ " + label);
    }

    private void error(Throwable e) {
        String msg = e.getMessage() == null ? e.toString() : e.getMessage();
        String title = "حصلت مشكلة";
        if (e instanceof Net.HttpError) {
            int code = ((Net.HttpError) e).code;
            if (code >= 500) {
                title = "سيرفرات جوجل مضغوطة دلوقتي";
                msg = "المشكلة مش عندك. كورة جرّب كذا مرة وكذا موديل. استنى دقيقة وجرّب تاني.";
            } else if (code == 429) {
                title = "وصلت للحد المجاني";
                msg = "Gemini رفض الطلب لأن الحد المجاني خلص (بيتجدد كل يوم الساعة 12 الضهر بتوقيتك). "
                    + "لو الصوت هو اللي خلص، اختار Azure أو صوت الموبايل من الإعدادات.\n\nرسالة جوجل:\n" + msg;
            } else if (code == 401 || code == 403) {
                title = "المفتاح مش مقبول";
                msg = "افتح الإعدادات وحط المفتاح تاني.\n\n(" + msg + ")";
            }
        } else if (e instanceof java.io.IOException && !(e instanceof Net.HttpError)) {
            title = "الاتصال اتقطع";
            msg = "كورة حاول 6 مرات في حوالي دقيقة والنت كان مقطوع. غالبًا الموبايل قفل النت عن الأبلكيشن "
                + "(الشاشة اتقفلت أو توفير البطارية). خلي كورة مفتوح لحد ما يخلص، ولو اتكررت: "
                + "إعدادات الموبايل ← التطبيقات ← Kora ← البطارية ← \"بدون قيود\".";
        }
        new AlertDialog.Builder(this, AlertDialog.THEME_DEVICE_DEFAULT_DARK)
                .setTitle(title).setMessage(msg).setPositiveButton("تمام", null).show();
    }

    private static String date(long t) {
        return new SimpleDateFormat("d MMM yyyy, HH:mm", Locale.US).format(new Date(t));
    }
}
