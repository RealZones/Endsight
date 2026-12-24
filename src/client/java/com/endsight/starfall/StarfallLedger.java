package com.endsight.starfall;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;

/** Only personal results advance a chain. A repeated distance hint and a global boss announcement are both common. */
final class StarfallLedger {
    private static final Pattern START = Pattern.compile("✦ You read the night sky\\. A constellation of (\\d{1,2}) stars falls around you\\.");
    private static final Pattern HINT = Pattern.compile("✦ Star (\\d{1,2})/(\\d{1,2}) [-–] \\d+m away");
    private static final Pattern CREATURE = Pattern.compile("✦ The star cracks open: ([^!:]{1,80})!");
    // Bosses have their own line, and unlike "Someone's star woke Draco" only the owner is sent it.
    // Without it every run with a boss in it went uncounted: 29 of 373 in two days of real chat.
    private static final Pattern BOSS = Pattern.compile("✦ ([^!:]{1,80}) erupts from the star!");
    private static final Pattern DEFEATED = Pattern.compile("✦ You defeated ([^!:]{1,80})!");
    private static final Pattern REFUSED = Pattern.compile("(?:Defeat ([^!:]{1,80}) before you read the sky again|The next star waits for ([^!:]{1,80}) to fall)\\.");
    private static final Pattern TREASURE = Pattern.compile("✦ The star held (.+)\\.");
    private static final Pattern ITEM = Pattern.compile("(\\d{1,5})[x×] ([^:!]{1,64})");
    private static final Pattern BOOST = Pattern.compile("✦ DRAGONFALL! The dragon['’]s star shatters over the island: \\+(\\d{1,4}) (?:✯ )?Magic Find on Starfall drops for (\\d{1,3}) (minutes?|seconds?)\\.");
    private static final long IDLE = 60_000, PICKUP_MS = 12_000, BOSS_MS = 180_000;

    static final class Counts {
        int runs, stars, creatures;
        long activeMs, bestMs;
        Map<String, Integer> encounters = new LinkedHashMap<>(), loot = new LinkedHashMap<>();
        // Inventory-only rewards are kept separate so their provenance stays visible.
        Map<String, Integer> pickups = new LinkedHashMap<>();

        boolean valid() {
            return runs >= 0 && stars >= 0 && creatures >= 0 && creatures <= stars && activeMs >= 0 && bestMs >= 0
                    && validMap(encounters) && validMap(loot) && validMap(pickups);
        }
        private static boolean validMap(Map<String, Integer> map) {
            return map != null && map.entrySet().stream().allMatch(e -> e.getKey() != null && e.getValue() != null && e.getValue() > 0);
        }
    }

    static final class History {
        Counts total = new Counts();
        List<StarfallGuide> guide = List.of();
        Map<String, Integer> sinceGuide = new LinkedHashMap<>();
        long synced;
        String pinned = "";

        boolean valid() {
            return total != null && total.valid() && Counts.validMap(sinceGuide) && synced >= 0 && pinned != null && guide != null
                    && guide.stream().allMatch(g -> g != null && g.name() != null && g.requirement() != null
                    && g.material() != null && g.kills() >= 0 && g.rewards() != null && g.rewards().stream()
                    .allMatch(r -> r != null && r.item() != null && r.chance() != null));
        }

        StarfallGuide find(String name) {
            for (var creature : guide) if (creature.name().equals(name)) return creature;
            return null;
        }

        StarfallGuide target() {
            if (!pinned.isEmpty()) for (var g : guide) for (var reward : g.rewards())
                if (reward.item().equals(pinned) && reward.remaining() >= 0) return g;
            return null;
        }
    }

    final History history;
    Counts session = new Counts();
    int stage, length, magicFind;
    long last, boostUntil;
    String latest = "";
    /** The boss from your star that is still up. The sky cannot be read again until it falls. */
    String boss = "";
    private long started, watchUntil;
    private boolean completeStart;
    private final Map<String, Integer> pending = new LinkedHashMap<>();
    /** What you carried when the star opened. Null until {@link #beginPickups}. */
    private Map<String, Integer> baseline;

    StarfallLedger(History history) { this.history = history; }

    void resetSession() {
        session = new Counts();
        clearChain();
    }

    void leave() {
        clearChain();
        boostUntil = 0;
    }

    private void clearChain() {
        latest = boss = "";
        started = last = stage = length = 0;
        completeStart = false;
        cancelPickups();
    }

    /** A boss can take a minute with no line that moves the run on, and that is still the hunt. */
    boolean recent(long now) { return last != 0 && now - last <= (boss.isEmpty() ? IDLE : BOSS_MS); }

    private void active(long now) {
        if (recent(now)) {
            long gap = Math.max(0, now - last);
            session.activeMs += gap;
            history.total.activeMs += gap;
        }
        // Players sometimes pause for several minutes halfway through a run.
        // Omit the idle gap from pace, but only a new sky read or leaving ends the chain.
        last = now;
    }

    /** Dragsim saying something has to die first. Its word stands even if we missed the boss arriving. */
    boolean refused(String line) {
        var match = REFUSED.matcher(line);
        if (!match.matches()) return false;
        String name = match.group(1) != null ? match.group(1) : match.group(2);
        // Only a named boss gets a "You defeated" line to end the wait.
        if (!name.startsWith("the creatures")) boss = name;
        return true;
    }

    /** Returns true if saved counts changed. Hints repair a partial view but never award missing stars. */
    boolean message(String line, long now) {
        if (!line.startsWith("✦ ")) return false;
        var boost = BOOST.matcher(line);
        if (boost.matches()) {
            magicFind = Integer.parseInt(boost.group(1));
            boostUntil = now + Integer.parseInt(boost.group(2)) * (boost.group(3).startsWith("minute") ? 60_000L : 1_000L);
            return false;
        }
        var start = START.matcher(line);
        if (start.matches()) {
            int size = Integer.parseInt(start.group(1));
            if (size == 0) return false;
            active(now);
            started = now;
            length = size;
            stage = 0;
            latest = boss = "";
            completeStart = true;
            cancelPickups();
            return true;
        }
        var hint = HINT.matcher(line);
        if (hint.matches()) {
            int index = Integer.parseInt(hint.group(1)), size = Integer.parseInt(hint.group(2));
            if (index <= 0 || index > size) return false;
            if (length == 0 || (size == length && index > stage + 1)) {
                length = size;
                stage = index - 1;
                completeStart = false;
                cancelPickups();
            }
            if (!recent(now) && size == length && index == stage + 1) last = now;
            return false;
        }

        var defeated = DEFEATED.matcher(line);
        if (defeated.matches()) {
            if (!defeated.group(1).equals(boss)) return false;
            active(now);   // while it still counts as up, so a fight over a minute is timed
            boss = "";
            watchUntil = now + PICKUP_MS;
            return true;
        }

        var spawn = CREATURE.matcher(line);
        var erupts = BOSS.matcher(line);
        var treasure = TREASURE.matcher(line);
        Map<String, Integer> held = new LinkedHashMap<>();
        String creature = "";
        if (spawn.matches()) creature = spawn.group(1);
        else if (erupts.matches()) creature = erupts.group(1);
        else if (treasure.matches()) {
            for (String part : treasure.group(1).split(" and ")) {
                var item = ITEM.matcher(part);
                if (!item.matches() || Integer.parseInt(item.group(1)) == 0) return false;
                held.merge(item.group(2), Integer.parseInt(item.group(1)), Integer::sum);
            }
        } else return false;

        active(now);
        cancelPickups();
        if (stage >= length) {
            // If tracking started mid-run, count just the observed results until the next start.
            stage = length = 0;
            completeStart = false;
        }
        if (length > 0) stage++;
        boss = erupts.matches() ? creature : "";
        // Drops come when it dies, and a boss takes up to half a minute where the rest take seconds.
        watchUntil = now + (boss.isEmpty() ? PICKUP_MS : BOSS_MS);
        latest = held.isEmpty() ? creature : held.keySet().iterator().next();
        if (!creature.isEmpty()) {
            var guide = history.find(creature);
            if (guide != null) {
                history.sinceGuide.merge(creature, 1, Integer::sum);
                pending.put(guide.material(), guide.maximum());
                for (var r : guide.rewards()) pending.put(r.item(), 1);
            } else {
                String material = StarfallGuide.initialMaterial(creature);
                if (!material.isEmpty()) pending.put(material, boss.isEmpty() ? 1 : 3);
            }
        }
        for (Counts c : List.of(session, history.total)) {
            c.stars++;
            if (completeStart && stage == length) {
                c.runs++;
                long elapsed = now - started;
                if (elapsed > 0 && (c.bestMs == 0 || c.bestMs > elapsed)) c.bestMs = elapsed;
            }
            if (!creature.isEmpty()) {
                c.creatures++;
                c.encounters.merge(creature, 1, Integer::sum);
            }
            held.forEach((name, count) -> c.loot.merge(name, count, Integer::sum));
        }
        return true;
    }

    void cancelPickups() {
        pending.clear();
        baseline = null;
    }

    boolean watching(long now) {
        if (pending.isEmpty()) return false;
        if (now > watchUntil) cancelPickups();
        return !pending.isEmpty();
    }

    void beginPickups(Map<String, Integer> inventory) { baseline = inventory; }

    /** False again for a boss's death: its drop can land just before that line, and would be missed. */
    boolean needsBaseline() { return baseline == null; }

    /** Watch only until the next result. A material can also come straight from a star,
     * so summing every positive inventory change across a hunt would count that loot twice. */
    boolean pickups(Map<String, Integer> inventory, long now) {
        if (!watching(now) || baseline == null) return false;
        boolean changed = false;
        var entries = pending.entrySet().iterator();
        while (entries.hasNext()) {
            var item = entries.next();
            String name = item.getKey();
            int gain = inventory.getOrDefault(name, 0) - baseline.getOrDefault(name, 0);
            if (gain == 0) continue;
            entries.remove();
            if (gain < 0 || gain > item.getValue()) continue;
            for (Counts c : List.of(session, history.total)) {
                c.loot.merge(name, gain, Integer::sum);
                c.pickups.merge(name, gain, Integer::sum);
            }
            changed = true;
        }
        return changed;
    }
}
