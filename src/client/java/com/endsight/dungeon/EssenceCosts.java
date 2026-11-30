package com.endsight.dungeon;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Pattern;

/** Official perk curves, checked against each shop's displayed next-upgrade price. */
public final class EssenceCosts {
    // https://dragsim.co/wiki/reference/dungeon-essence
    private record Curve(boolean wither, long[] costs) { }
    private static final Map<String, Curve> CURVES = new LinkedHashMap<>();
    private static final Pattern LEVEL = Pattern.compile("^Level:?\\s*(\\d{1,2})\\s*/\\s*(\\d{1,2})$");
    private static final Pattern COST = Pattern.compile("^(?:Cost:?\\s*)?([\\d,]+) Essence$");
    static {
        add(false, "Boss Luck", 100,1000,10000,100000);
        add(false, "Looting", 1000,2000,3000,4000,5000);
        // The wiki says "Help of Fairies" but the shop item is "Help of the Fairies"; the
        // wiki spelling alone left this perk unread, so the shop sat at 7/8 with no shortfall.
        add(false, "Help of the Fairies", 200000);
        add(false, "Help of Fairies", 200000);
        add(false, "Health Essence", 1000,2500,5000,10000,25000);
        for (String name : List.of("Defense Essence", "Strength Essence", "Intelligence Essence")) add(false,name,1000,4000,6000,8000,10000);
        add(false, "Critical Essence",1000,3000,10000,20000,50000);
        for (String name : List.of("Forbidden Health", "Forbidden Defense", "Forbidden Intelligence", "Forbidden Strength")) add(true,name,100,250,500,1000,1500);
        add(true,"Forbidden Speed",100,250);
        add(true,"Forbidden Blessing",200,400,600,800,1000,1200,1400,1600,1800,2000);
    }
    private EssenceCosts() { }
    private static void add(boolean wither, String name, long... costs) { CURVES.put(key(name), new Curve(wither,costs)); }
    private static String key(String value) { return plain(value).toLowerCase(Locale.ROOT); }
    public static String plain(String value) { return value.replaceAll("§.", "").replaceAll("[\\uE000-\\uF8FF]", "").strip(); }
    public record Perk(String name, int level, int max, long remaining, boolean verified) { }
    public static int expected(boolean wither) { return wither ? 6 : 8; }
    public static Perk read(boolean wither, String name, List<String> lore) {
        Curve curve = CURVES.get(key(name));
        if (curve == null || curve.wither != wither) return null;
        int level = -1, max = -1;
        Long next = null;
        for (String raw : lore) {
            String line = plain(raw);
            var rank = LEVEL.matcher(line);
            if (rank.matches()) { level = Integer.parseInt(rank.group(1)); max = Integer.parseInt(rank.group(2)); }
            var cost = COST.matcher(line);
            if (cost.matches()) try { next = Long.parseLong(cost.group(1).replace(",", "")); } catch (NumberFormatException ignored) { }
        }
        if (level < 0 || max != curve.costs.length || level > max) return new Perk(plain(name),level,max,0,false);
        boolean verified = level == max || next != null && next == curve.costs[level];
        long remaining = 0;
        for (int i = level; i < max; i++) remaining += curve.costs[i];
        return new Perk(plain(name),level,max,remaining,verified);
    }
}
