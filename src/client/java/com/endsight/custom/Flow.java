package com.endsight.custom;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * A colour made of several: the stops are blended in turn over {@link #seconds}, either
 * straight round or there and back, and can also be spread over a worn set so the colours
 * travel from the boots to the helmet. This is what an animated dye is, with the parts open.
 */
public final class Flow {

    public static final int MAX_STOPS = 32;
    static final float MAX_SECONDS = 20f;

    public final List<Integer> stops = new ArrayList<>();
    /** One whole cycle. 0 holds still, which with a spread is a plain gradient over the set. */
    public float seconds = 6f;
    /** There and back, rather than from the last stop round to the first. */
    public boolean bounce = true;
    /** 0 every piece alike, 1 travelling boots to helmet, -1 helmet to boots. */
    public int spread;

    public static Flow of(float seconds, boolean bounce, int... rgb) {
        Flow f = new Flow();
        f.seconds = seconds;
        f.bounce = bounce;
        for (int c : rgb) f.stops.add(0xFF000000 | c);
        return f;
    }

    public Flow copy() {
        Flow f = new Flow();
        f.load(this);
        f.spread = spread;
        return f;
    }

    /** Another flow's colours and motion; the spread stays this one's, since presets have none. */
    void load(Flow o) {
        stops.clear();
        stops.addAll(o.stops);
        seconds = o.seconds;
        bounce = o.bounce;
    }

    public boolean moving() {
        return seconds > 0 && stops.size() > 1;
    }

    /** The colour at a height (0 the soles, 1 the top of the head) at a time, opaque ARGB. */
    public int at(long now, float height) {
        int n = stops.size();
        if (n == 0) return 0xFFFFFFFF;
        if (n == 1) return stops.get(0);
        float h = spread == 0 ? 0 : spread > 0 ? height : 1f - height;
        if (seconds <= 0) return open(h);
        double u = now / (seconds * 1000.0);
        // A spread set shows the whole run of colours at once. A bounce covers it in half a
        // cycle, a loop in all of it but the step from the last stop back to the first.
        double pos = u - h * (bounce ? 0.5 : (n - 1) / (double) n);
        pos -= Math.floor(pos);
        return cycle((float) pos);
    }

    /** One cycle, 0..1, as it repeats. */
    int cycle(float pos) {
        int n = stops.size();
        if (n == 1) return stops.get(0);
        if (bounce) return open(pos < .5f ? pos * 2 : 2 - pos * 2);
        float p = pos * n;
        int i = Math.min(n - 1, (int) p);
        return mix(stops.get(i), stops.get((i + 1) % n), p - i);
    }

    /** First stop to last, once, without wrapping. */
    int open(float t) {
        int n = stops.size();
        if (n == 1) return stops.get(0);
        float p = Math.max(0, Math.min(1, t)) * (n - 1);
        int i = Math.min(n - 2, (int) p);
        return mix(stops.get(i), stops.get(i + 1), p - i);
    }

    static int mix(int a, int b, float t) {
        int r = Math.round(((a >> 16) & 255) + (((b >> 16) & 255) - ((a >> 16) & 255)) * t);
        int g = Math.round(((a >> 8) & 255) + (((b >> 8) & 255) - ((a >> 8) & 255)) * t);
        int bl = Math.round((a & 255) + ((b & 255) - (a & 255)) * t);
        return 0xFF000000 | (r << 16) | (g << 8) | bl;
    }

    // ── text and disk ────────────────────────────────────────────────────────

    private static final Pattern HEX = Pattern.compile("(?<![0-9A-Za-z])(?:#|0x)?([0-9A-Fa-f]{6})(?![0-9A-Za-z])");

    /** Every six-digit hex in a piece of text, in order: how a list of dye colours is pasted in. */
    static List<Integer> parse(String text) {
        return thin(parseAll(text));
    }

    /** Every hex in the text, however many. */
    static List<Integer> parseAll(String text) {
        List<Integer> out = new ArrayList<>();
        Matcher m = HEX.matcher(text == null ? "" : text);
        while (m.find()) out.add(0xFF000000 | Integer.parseInt(m.group(1), 16));
        return out;
    }

    static List<Integer> thin(List<Integer> out) {
        if (out.size() <= MAX_STOPS) return out;
        // A dye's frame list can run past a hundred; keep the whole of it by thinning evenly.
        List<Integer> thin = new ArrayList<>();
        for (int i = 0; i < MAX_STOPS; i++) thin.add(out.get(Math.round(i * (out.size() - 1) / (float) (MAX_STOPS - 1))));
        return thin;
    }

    String text() {
        StringBuilder s = new StringBuilder();
        for (int c : stops) s.append(s.isEmpty() ? "" : " ").append(String.format("#%06X", c & 0xFFFFFF));
        return s.toString();
    }

    JsonObject write() {
        JsonObject o = new JsonObject();
        JsonArray a = new JsonArray();
        for (int c : stops) a.add(String.format("#%06X", c & 0xFFFFFF));
        o.add("stops", a);
        o.addProperty("seconds", seconds);
        o.addProperty("bounce", bounce);
        o.addProperty("spread", spread);
        return o;
    }

    static Flow read(JsonObject o) {
        Flow f = new Flow();
        StringBuilder all = new StringBuilder();
        if (o.has("stops")) o.getAsJsonArray("stops").forEach(e -> all.append(e.getAsString()).append(' '));
        f.stops.addAll(parse(all.toString()));
        if (o.has("seconds")) f.seconds = Math.max(0, Math.min(MAX_SECONDS, o.get("seconds").getAsFloat()));
        if (o.has("bounce")) f.bounce = o.get("bounce").getAsBoolean();
        if (o.has("spread")) f.spread = Integer.signum(o.get("spread").getAsInt());
        return f.stops.isEmpty() ? null : f;
    }

    // ── presets ──────────────────────────────────────────────────────────────

    record Preset(String name, Flow flow) {
    }

    static final List<Preset> PRESETS = List.of(
            new Preset("Portal", of(7.4f, true, 0x5909C1, 0x3F0F8A, 0x361076, 0x430B9A, 0x5C0AC1, 0x8117D5, 0xB919E7, 0xD412F0)),
            new Preset("Marine", of(8.8f, false, 0x003B6F, 0x00518C, 0x0068A9, 0x0084C9, 0x009DD6, 0x00B1D3, 0x00C2CB, 0x00A8A8, 0x007E94, 0x005A7A)),
            new Preset("Candy Sky", of(8.7f, false, 0x82B3FF, 0x9285FE, 0xB081FF, 0xD584FF, 0xF187FF, 0xDBB7F4, 0xB0DDE8, 0x89F2E3, 0x83F2ED, 0x86DAFF)),
            new Preset("Amethyst", of(6f, true, 0x4A148C, 0x561791, 0x6A1B9A, 0x9C27B0, 0xA32BB8)),
            new Preset("Blush", of(6f, true, 0xFFB7B7, 0xFFC3C3, 0xFFD2D2, 0xFFE1E1)),
            new Preset("Crimson", of(4.8f, true, 0xFF1A1A, 0xB70707, 0x6F0000, 0x2B0000)),
            new Preset("Sunset", of(7f, true, 0xFFD36E, 0xFF8C42, 0xF2545B, 0xA4308F, 0x4A1A6B)),
            new Preset("Lava", of(5f, true, 0x2B0A00, 0x8A1C00, 0xE8480C, 0xFFA928, 0xFFE27A)),
            new Preset("Aurora", of(9f, false, 0x0B3D5C, 0x13A67C, 0x6BF2A2, 0x3DB7E4, 0x7B4FD6)),
            new Preset("Frost", of(6f, true, 0xFFFFFF, 0xB0E9FE, 0x5FB4F0, 0x2B5FA8)),
            new Preset("Void", of(6f, true, 0x08020C, 0x2B1040, 0x641496, 0xA020F0)),
            new Preset("Rainbow", of(6f, false, 0xFF4B4B, 0xFFB13B, 0xF7F25A, 0x4BE36B, 0x3FC8F5, 0x5B6BFF, 0xC452F2)));
}
