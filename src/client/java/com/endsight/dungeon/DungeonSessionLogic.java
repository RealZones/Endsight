package com.endsight.dungeon;

import java.util.HashMap;
import java.util.Map;
import java.util.regex.Pattern;

/** Session totals come from complete result blocks, including runs below S+. */
public final class DungeonSessionLogic {
    private static final Pattern FLOOR = Pattern.compile("^(?:THE CATACOMBS [—–-] |Generating )(Master )?Floor (I|II|III|IV|V|VI|VII)(?:\\.\\.\\.)?$");
    private static final Pattern TIME = Pattern.compile("^Dungeon Cleared! \\((\\d{1,3})m (\\d{2})s\\)$");
    private static final Pattern SCORE = Pattern.compile("^Team Score: \\d{1,3} [—–-] (?:S\\+|S|A|B|C|D)$");
    // Sent once, straight after the result block. Party members' copies arrive as player chat
    // ("[MVP] name: +360 Catacombs Experience") and never reach accept().
    private static final Pattern XP = Pattern.compile("^\\+([\\d,]{1,9}(?:\\.\\d+)?) Catacombs Experience$");
    public record Totals(int runs, long seconds) {
        public long average() { return runs == 0 ? 0 : Math.round((double) seconds / runs); }
    }
    private final Map<String, Totals> floors = new HashMap<>();
    private String floor, resultFloor;
    private long started = -1, resultAt, lastResultAt = Long.MIN_VALUE / 2;
    private int resultSeconds, lastSeconds;
    private String lastFloor;
    // XP is session-wide, not per floor: the level it fills is one number. Its clock runs from the
    // first run's start to the last gain, so lobby time between runs counts (it is part of how
    // long a level really takes) but time idling after the last run does not drag the rate down.
    private static final long NONE = Long.MIN_VALUE;
    private double xp;
    private long xpFrom = NONE, xpLast, scoreAt = Long.MIN_VALUE / 2;
    private boolean xpOpen;
    public record Progress(int level, double percent, double remaining, boolean maxed) { }

    public String floor() { return floor; }
    public boolean running() { return started >= 0; }
    public Totals totals() { return floors.getOrDefault(floor, new Totals(0, 0)); }
    public long elapsed(long now) { return totals().seconds() + (running() ? Math.max(0, now - started) / 1000 : 0); }
    public void leave() { started = -1; resultFloor = null; resultSeconds = 0; }
    public void resetTotals() { floors.clear(); xp = 0; xpFrom = NONE; xpOpen = false; }
    public double xp() { return xp; }
    /** Seconds to earn {@code remaining} at this session's pace, or -1 before there is a pace. */
    public long secondsFor(double remaining) {
        if (xp <= 0 || xpLast <= xpFrom) return -1;
        return Math.round(remaining / xp * (xpLast - xpFrom) / 1000);
    }
    public void reset() { resetTotals(); leave(); lastSeconds = 0; lastFloor = null; lastResultAt = Long.MIN_VALUE / 2; }

    public void accept(String line, long now) {
        var match = FLOOR.matcher(line);
        if (match.matches()) {
            String next = (match.group(1) == null ? "F" : "M") + switch (match.group(2)) {
                case "I" -> 1; case "II" -> 2; case "III" -> 3; case "IV" -> 4;
                case "V" -> 5; case "VI" -> 6; default -> 7;
            };
            if (line.startsWith("Generating")) { leave(); lastSeconds = 0; }
            floor = next;
            if (line.startsWith("THE CATACOMBS")) { resultFloor = next; resultAt = now; resultSeconds = 0; }
            return;
        }
        if (line.matches("Dungeon starts in [1-5] seconds?\\.")) {
            started = now + (line.charAt(18) - '0') * 1000L;
            if (xpFrom == NONE) xpFrom = started;
            resultFloor = null; lastSeconds = 0;
        } else if (line.startsWith("You are playing as ") && line.endsWith(".")) {
            if (started < 0) started = now;
            if (xpFrom == NONE) xpFrom = started;
        } else if (line.startsWith("Warping to") || line.startsWith("Sending you to")
                || line.startsWith("Moving you to") || line.startsWith("Teleporting to")) leave();
        var gain = XP.matcher(line);
        if (gain.matches()) {
            // Only straight after a result block, and once per block.
            if (xpOpen && now >= scoreAt && now - scoreAt < 10_000) {
                xp += Double.parseDouble(gain.group(1).replace(",", ""));
                xpLast = now; xpOpen = false;
                // Joined mid-run and missed its start: the cleared time stands in for it, so
                // the first rate is not one run's XP over a millisecond.
                if (xpFrom == NONE || xpFrom > now) xpFrom = now - Math.max(60, lastSeconds) * 1000L;
            }
            return;
        }
        if (resultFloor == null) return;
        if (now < resultAt || now - resultAt > 10_000) { resultFloor = null; return; }
        var duration = TIME.matcher(line);
        if (duration.matches()) {
            int seconds = Integer.parseInt(duration.group(2));
            int total = Integer.parseInt(duration.group(1)) * 60 + seconds;
            resultSeconds = seconds < 60 && total > 0 && total <= 7200 ? total : 0;
        } else if (SCORE.matcher(line).matches()) {
            scoreAt = now; xpOpen = true;
            if (resultSeconds > 0 && !(resultFloor.equals(lastFloor) && resultSeconds == lastSeconds && now - lastResultAt < 10_000)) {
                Totals before = floors.getOrDefault(resultFloor, new Totals(0, 0));
                floors.put(resultFloor, new Totals(before.runs + 1, before.seconds + resultSeconds));
                lastSeconds = resultSeconds; lastFloor = resultFloor; lastResultAt = now; started = -1;
            }
            resultFloor = null;
        }
    }

    /** Level and progress on a cumulative curve (curve[n] = XP to reach level n + 1). */
    public static Progress progress(double xp, double[] curve) {
        int level = 0;
        while (level < curve.length && xp >= curve[level]) level++;
        if (level == curve.length) return new Progress(level, 100, 0, true);
        double start = level == 0 ? 0 : curve[level - 1];
        return new Progress(level, Math.clamp((xp - start) / Math.max(1, curve[level] - start) * 100, 0, 100), curve[level] - xp, false);
    }

    public static String time(long seconds) {
        long minutes=seconds/60;
        return (seconds>=3600?seconds/3600+":"+(minutes%60<10?"0":"")+minutes%60:Long.toString(minutes))
                + ":" + (seconds % 60 < 10 ? "0" : "") + seconds % 60;
    }
}
