package com.endsight.qol;

import com.endsight.zealots.Zealots;
import java.math.BigDecimal;
import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;

/** Alert policy uses the server's announcement tier, separately from the editable tracker tiers. */
final class DropAlertRules {
    static final List<String> TIERS = List.of("Never", "Rare", "Epic", "Legendary", "RNGesus");
    private static final Pattern AMOUNT = Pattern.compile("([0-9][0-9,]*(?:\\.[0-9]+)?)\\s*([kmb]?)", Pattern.CASE_INSENSITIVE);

    static Long limit(String input) {
        if (input == null || input.isBlank()) return null;
        var match = AMOUNT.matcher(input.trim());
        if (!match.matches()) return null;
        int power = switch (match.group(2).toLowerCase(Locale.ROOT)) { case "k" -> 3; case "m" -> 6; case "b" -> 9; default -> 0; };
        try { return new BigDecimal(match.group(1).replace(",", "")).movePointRight(power).longValueExact(); }
        catch (ArithmeticException ignored) { return null; }
    }

    static int rank(String tier) {
        String text = tier.toUpperCase(Locale.ROOT);
        if (text.contains("RNGESUS") || text.contains("CRAZY")) return 4;
        if (text.contains("LEGENDARY")) return 3;
        if (text.contains("EPIC")) return 2;
        if (text.contains("RARE")) return 1;
        return 0;
    }

    static boolean tierPasses(String announcement, String minimum) {
        int min = TIERS.indexOf(minimum);
        return min > 0 && rank(announcement) >= min;
    }

    static String clean(String text) { return Zealots.strip(text).trim().toLowerCase(Locale.ROOT); }

    private static final Pattern LEVEL = Pattern.compile("\\[lvl \\d+\\]");
    private static final Pattern NOTE = Pattern.compile("\\([^)]*\\)");
    private static final Pattern PET_WORD = Pattern.compile("\\s+pet$");

    /**
     * A name as both sides can agree on it. A pet drops as "[Lvl 1] Enderman", the tier
     * list calls it "Enderman (pet)", and a person types "Enderman Pet" - all three are
     * "enderman" here. Never used to need the exact chat name, so "Enderman Pet" in it
     * silently matched nothing (found 2026-11-28 by Fear, who still got the pop-up).
     */
    static String key(String text) {
        String s = LEVEL.matcher(clean(text)).replaceAll("");
        s = NOTE.matcher(s).replaceAll("");
        s = PET_WORD.matcher(s.trim()).replaceAll("");
        return s.replaceAll("\\s+", " ").trim();
    }

    static boolean listed(String item, String names, boolean exact) {
        String name = key(item);
        for (String entry : names.split(",")) {
            String needle = key(entry);
            if (!needle.isEmpty() && (exact ? name.equals(needle) : name.contains(needle))) return true;
        }
        return false;
    }

    /** Whether this exact entry (by {@link #key}) is in a comma list. */
    static boolean has(String names, String name) {
        String k = key(name);
        for (String entry : names.split(",")) if (!k.isEmpty() && key(entry).equals(k)) return true;
        return false;
    }

    /** The list with this name added or taken out, keeping everything else as written. */
    static String with(String names, String name, boolean on) {
        java.util.List<String> out = new java.util.ArrayList<>();
        String k = key(name);
        for (String entry : names.split(",")) {
            String e = entry.trim();
            if (!e.isEmpty() && !key(e).equals(k)) out.add(e);
        }
        if (on) out.add(name.trim());
        return String.join(", ", out);
    }

    record Decision(boolean alert, boolean popup) { }

    static Decision decide(String item, String tier, Long value, String above, String from,
                           String always, String never, boolean popup, String popupFrom) {
        if (listed(item, never, true)) return new Decision(false, false);
        boolean named = listed(item, always, false);
        Long floor = limit(above);
        boolean alert = named || floor != null && value != null && value > floor || tierPasses(tier, from);
        // Reproduced with a 200m floor and a RARE Summoning Eye: the popup tier
        // used to be another trigger, so it bypassed the price/alert filters entirely.
        // It is a minimum tier for an eligible reward; explicit named exceptions still win.
        boolean show = popup && alert && (named || tierPasses(tier, popupFrom));
        return new Decision(alert, show);
    }
}
