package com.endsight.starfall;

import com.endsight.zealots.Zealots;

import java.util.regex.Pattern;

/** The marker describes the next star. Only a result or a completion title says the pick has opened it. */
final class StarfallSignals {
    private static final String PICK = "Mine it with your Orion pick";
    private static final Pattern STAR = Pattern.compile("(?U)^[✦✧✯★☆✪✫✶✴⋆✵✹]?\\s*Fallen Star\\s+(\\d{1,2})\\s*/\\s*(\\d{1,2})(?:\\s+" + PICK + "[.!]?)?$");
    /** A better pick calls more stars: four at first, six from Huntsman's Starbreaker. */
    private static final int MOST = 12;
    private static final long SHOW_MS = 2500;
    private long until;
    private long lastNotice = -1;

    /** Which star of how many. */
    record Marker(int number, int size) { }
    /** The instruction on its own line. It is hidden only with a matching star at the same location. */
    static final Marker INSTRUCTION = new Marker(0, 0);

    /** The star a label names, {@link #INSTRUCTION}, or null for any other text. */
    static Marker marker(String raw) {
        if (raw == null || (!raw.contains("Fallen") && !raw.contains("Orion"))) return null;
        String text = Zealots.strip(raw).replace('\u00a0', ' ').strip();
        if (text.equals(PICK) || text.equals(PICK + ".") || text.equals(PICK + "!")) return INSTRUCTION;
        var match = STAR.matcher(text);
        if (!match.matches()) return null;
        int number = Integer.parseInt(match.group(1)), size = Integer.parseInt(match.group(2));
        return number >= 1 && number <= size && size <= MOST ? new Marker(number, size) : null;
    }

    static boolean completion(String plain) {
        return plain.equalsIgnoreCase("CONSTELLATION COMPLETE") || plain.equalsIgnoreCase("CONSTELLATION COMPLETE!");
    }

    static boolean instruction(String plain) {
        return plain.equalsIgnoreCase("Right-click your pick to read the sky again")
                || plain.equalsIgnoreCase("Right-click your pick to read the sky again.");
    }

    boolean result(StarfallLedger ledger, long now) {
        if (ledger.stage == 0) until = 0;
        // Orion's title shows as the last star opens, boss or not, but it will not let you cast
        // until the boss is down. If the title came first, take the cue back.
        if (!ledger.boss.isEmpty()) {
            clear();
            return false;
        }
        return ledger.length > 0 && ledger.stage == ledger.length && complete(now);
    }

    boolean complete(long now) {
        // The last result and the title can arrive in either order. Keep the debounce
        // across a quick recast so a late copy cannot bring the prompt back.
        if (lastNotice >= 0 && now - lastNotice < SHOW_MS) return false;
        lastNotice = now;
        until = now + SHOW_MS;
        return true;
    }

    long age(long now) { return lastNotice < 0 ? -1 : now - lastNotice; }

    boolean visible(long now) { return now < until; }

    void clear() {
        lastNotice = -1;
        until = 0;
    }
}
