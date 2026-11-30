package com.endsight.custom;

import com.endsight.ui.Module;
import com.endsight.ui.Setting;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Style;
import net.minecraft.network.chat.TextColor;
import net.minecraft.util.FormattedCharSequence;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.WeakHashMap;

/**
 * Your name as only you see it: wherever the game draws your username - chat, tab,
 * nametags, the scoreboard, this mod's own screens - it draws the nick instead, in the
 * nick's colours.
 *
 * It works at the font (hooks.NickFontMixin) rather than in chat, tab and nametags one by
 * one, because every one of those, and every screen we have not thought of, ends in the
 * font. The width is swapped as well as the drawing, or a longer nick would run over
 * whatever the tab list or a nametag plate measured around your real name.
 *
 * Only whole names are swapped: "ImFear" in "ImFear_" or "ImFears" is someone else.
 * The colours are worked out as each line is drawn, not when it was swapped, so a moving
 * gradient moves on chat lines that arrived an hour ago.
 */
public final class Nick {

    static final int MAX = 32;

    private static boolean loaded, on;
    private static String text = "";
    private static final Flow FLOW = Flow.of(0f, true, 0x55FFFF);
    /** Keep each line's own colour on the name and change only the letters. */
    static boolean keepColour;
    static boolean bold, italic, underline, strike;
    /** Draw your own nametag in third person, which the game never does. */
    static boolean selfTag;
    /** Colours you saved from the editor, newest last. */
    static final List<Flow> SAVED = new ArrayList<>();
    static final int SAVED_MAX = 16;
    /** Set while the editor draws your typed nick, which must show as typed. */
    static boolean bypass;
    /** Set while the editor draws its preview, which shows the nick even when it is off. */
    static boolean force;

    /** Bumped when the text or the name it stands for changes, so cached plans are thrown away. */
    private static int generation;
    private static String me = "";
    private static char[] meLower = new char[0];
    private static final WeakHashMap<FormattedCharSequence, Object> CACHE = new WeakHashMap<>();
    private static final Object NONE = new Object();

    private Nick() {
    }

    public static Module module() {
        load();
        return new Module("visual.nick", "Nick",
                "Show a different name for yourself. Only you see it.", "Visual",
                () -> on, v -> { on = v; save(); },
                List.of(new Setting.Action("Name and colours", "Opens the editor.", "Edit",
                        () -> CustomizeScreen.openName(Minecraft.getInstance().screen))));
    }

    static Flow flow() {
        load();
        return FLOW;
    }

    static boolean on() {
        load();
        return on;
    }

    static void on(boolean v) {
        on = v;
        changed();
    }

    static String text() {
        load();
        return text;
    }

    static void text(String v) {
        text = v == null ? "" : v.strip();
        if (text.length() > MAX) text = text.substring(0, MAX);
        changed();
    }

    static void changed() {
        generation++;
        CACHE.clear();
    }

    /** Your username, or "" before you are signed in. */
    public static String me() {
        Minecraft mc = Minecraft.getInstance();
        String name = mc == null || mc.getUser() == null ? "" : mc.getUser().getName();
        if (!name.equals(me)) {
            me = name;
            meLower = name.toLowerCase(Locale.ROOT).toCharArray();
            changed();
        }
        return me;
    }

    static boolean active() {
        return (on() || force) && !bypass && !text.isEmpty() && !me().isEmpty();
    }

    /** Keeps a copy of the current colours, unless the same ones are already saved. */
    static boolean saveColours() {
        String now = FLOW.write().toString();
        for (Flow f : SAVED) if (f.write().toString().equals(now)) return false;
        if (SAVED.size() >= SAVED_MAX) SAVED.remove(0);
        SAVED.add(FLOW.copy());
        save();
        return true;
    }

    /**
     * Whether your own nametag is drawn. The game hides it for the camera's player in every
     * view, so in F5 you never see the name you picked; this lets it through there only,
     * never in first person where it would sit in front of your eyes.
     */
    public static boolean showSelfTag(Object entity) {
        if (!selfTag) return false;
        Minecraft mc = Minecraft.getInstance();
        return entity == mc.player && entity == mc.getCameraEntity()
                && !mc.options.getCameraType().isFirstPerson() && !mc.options.hideGui;
    }

    // ── swapping ─────────────────────────────────────────────────────────────

    /** A cheap first look for strings: does your name appear in it at all. */
    public static boolean mentions(String s) {
        if (s == null || !active()) return false;
        int n = meLower.length, end = s.length() - n;
        for (int i = 0; i <= end; i++) if (s.regionMatches(true, i, me, 0, n)) return true;
        return false;
    }

    private record Glyph(Style style, int cp, int letter) {
    }

    private record Plan(List<Glyph> glyphs, int letters) {
    }

    public static FormattedCharSequence rewrite(FormattedCharSequence seq) {
        if (seq == null || !active()) return seq;
        Object cached = CACHE.get(seq);
        if (cached == null) {
            // Most text never holds your name, and most of it is new every frame (a string
            // drawn on a screen is wrapped afresh each time), so the first look keeps nothing.
            cached = holds(seq) ? plan(seq) : NONE;
            if (CACHE.size() >= 1024) CACHE.clear();
            CACHE.put(seq, cached);
        }
        if (!(cached instanceof Plan plan)) return seq;
        long now = System.currentTimeMillis();
        return sink -> {
            int i = 0;
            for (Glyph g : plan.glyphs) {
                Style style = g.letter < 0 ? g.style : nickStyle(g.style, g.letter, plan.letters, now);
                if (!sink.accept(i++, style, g.cp)) return false;
            }
            return true;
        };
    }

    /** Whether the sequence holds your name as a whole word, without keeping anything. */
    private static boolean holds(FormattedCharSequence seq) {
        int[] st = {0, 0, 0, 0};   // in a word, still matching, letters matched, found
        char[] want = meLower;
        seq.accept((index, style, cp) -> {
            boolean word = nameChar(cp);
            if (word) {
                if (st[0] == 0) { st[0] = 1; st[1] = 1; st[2] = 0; }
                if (st[1] == 1) {
                    if (st[2] < want.length && Character.toLowerCase(cp) == want[st[2]]) st[2]++;
                    else st[1] = 0;
                }
                return true;
            }
            if (st[0] == 1 && st[1] == 1 && st[2] == want.length) { st[3] = 1; return false; }
            st[0] = 0;
            return true;
        });
        return st[3] == 1 || st[0] == 1 && st[1] == 1 && st[2] == want.length;
    }

    private static Plan plan(FormattedCharSequence seq) {
        List<Glyph> in = new ArrayList<>();
        seq.accept((index, style, cp) -> {
            in.add(new Glyph(style, cp, -1));
            return true;
        });
        List<Glyph> out = new ArrayList<>(in.size() + text.length());
        int[] nick = text.codePoints().toArray();
        for (int i = 0; i < in.size(); ) {
            int end = i;
            while (end < in.size() && nameChar(in.get(end).cp)) end++;
            if (end == i) { out.add(in.get(i++)); continue; }
            if (end - i == meLower.length && same(in, i)) {
                Style base = in.get(i).style;
                for (int k = 0; k < nick.length; k++) out.add(new Glyph(base, nick[k], k));
            } else out.addAll(in.subList(i, end));
            i = end;
        }
        return new Plan(List.copyOf(out), nick.length);
    }

    private static boolean same(List<Glyph> in, int at) {
        for (int k = 0; k < meLower.length; k++)
            if (Character.toLowerCase(in.get(at + k).cp) != meLower[k]) return false;
        return true;
    }

    private static boolean nameChar(int cp) {
        return cp < 128 && (Character.isLetterOrDigit(cp) || cp == '_');
    }

    private static Style nickStyle(Style base, int letter, int letters, long now) {
        Style s = base;
        if (!keepColour) s = s.withColor(TextColor.fromRgb(colour(letter, letters, now) & 0xFFFFFF));
        if (bold) s = s.withBold(true);
        if (italic) s = s.withItalic(true);
        if (underline) s = s.withUnderlined(true);
        if (strike) s = s.withStrikethrough(true);
        return s;
    }

    /**
     * One letter's colour. Still, the stops are laid across the name once, first letter to
     * last. Moving, the whole run of colours passes along the name each cycle, so a long
     * nick shows the gradient and a short one still visibly flows.
     */
    static int colour(int letter, int letters, long now) {
        Flow f = FLOW;
        if (f.stops.size() < 2) return f.stops.isEmpty() ? 0xFFFFFFFF : f.stops.get(0);
        float along = letters <= 1 ? 0 : letter / (float) (letters - 1);
        if (!f.moving()) return f.open(along);
        double pos = now / (f.seconds * 1000.0) - along * .5;
        pos -= Math.floor(pos);
        return f.cycle((float) pos);
    }

    // ── disk ─────────────────────────────────────────────────────────────────

    private static Path file() {
        return FabricLoader.getInstance().getConfigDir().resolve("endsight").resolve("nick.json");
    }

    private static void load() {
        if (loaded) return;
        loaded = true;
        try {
            if (!Files.exists(file())) return;
            JsonObject o = JsonParser.parseString(Files.readString(file())).getAsJsonObject();
            on = o.has("on") && o.get("on").getAsBoolean();
            if (o.has("text")) text = o.get("text").getAsString();
            if (o.has("colours")) {
                Flow f = Flow.read(o.getAsJsonObject("colours"));
                if (f != null) FLOW.load(f);
            }
            keepColour = o.has("keep_colour") && o.get("keep_colour").getAsBoolean();
            bold = o.has("bold") && o.get("bold").getAsBoolean();
            italic = o.has("italic") && o.get("italic").getAsBoolean();
            underline = o.has("underline") && o.get("underline").getAsBoolean();
            strike = o.has("strike") && o.get("strike").getAsBoolean();
            selfTag = o.has("self_tag") && o.get("self_tag").getAsBoolean();
            if (o.has("saved")) for (var e : o.getAsJsonArray("saved")) {
                Flow f = e.isJsonObject() ? Flow.read(e.getAsJsonObject()) : null;
                if (f != null && SAVED.size() < SAVED_MAX) SAVED.add(f);
            }
        } catch (Exception e) {
            System.err.println("[Endsight] nick.json unreadable: " + e);
        }
    }

    static void save() {
        load();
        JsonObject o = new JsonObject();
        o.addProperty("on", on);
        o.addProperty("text", text);
        o.add("colours", FLOW.write());
        o.addProperty("keep_colour", keepColour);
        o.addProperty("bold", bold);
        o.addProperty("italic", italic);
        o.addProperty("underline", underline);
        o.addProperty("strike", strike);
        o.addProperty("self_tag", selfTag);
        com.google.gson.JsonArray saved = new com.google.gson.JsonArray();
        for (Flow f : SAVED) saved.add(f.write());
        o.add("saved", saved);
        try {
            Files.createDirectories(file().getParent());
            Files.writeString(file(), new GsonBuilder().setPrettyPrinting().create().toJson(o));
        } catch (Exception e) {
            System.err.println("[Endsight] nick.json not saved: " + e);
        }
    }
}
