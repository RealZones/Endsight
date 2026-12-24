package com.endsight.starfall;

import com.google.gson.Gson;

import java.util.List;
import java.util.Map;

public final class StarfallChecks {
    private static final String START = "✦ You read the night sky. A constellation of 4 stars falls around you.";
    private static final String HOUND = "✦ The star cracks open: Hound of Orion!";
    private static final String REWARD = "✦ The star held 1x Starhound Fang and 1x Stardust.";
    private static int checks;

    public static void main(String[] args) {
        markersAndCue();
        sixStars();
        refusals();
        bosses();
        var ledger = new StarfallLedger(new StarfallLedger.History());
        for (String line : List.of("Stars only fall below Y 27. Head lower and read the sky again.",
                "A starfall needs at least 25 open end stone you can walk to, 8 to 22 blocks around you.",
                "✦ Someone's star woke Draco, the Starbound Wyrm!", "[VIP] Someone: " + START,
                "✦ The next star waits for the creatures around you to fall.", "✦ The star drifts back toward you.",
                "✦ The star held 1x Starhound Fang and nothing.", "✦ The star held 0x Stardust.",
                "✦ Star 5/4 - 14m away", "RARE DROP! (Summoning Eye) (✯ 209%)")) {
            check(!ledger.message(line, 1000) && ledger.last == 0, "Ignored line " + line);
        }
        check(StarfallTags.highlight(ledger, 999, 4) == 4, "Unseen start keeps the fourth distinctive");
        ledger.message(START, 1000);
        check(StarfallTags.highlight(ledger, 1000, 4) == 1, "First star gets the initial highlight");
        ledger.message("✦ Star 1/4 - 13m away", 1000);
        ledger.message(HOUND, 3000);
        check(ledger.stage == 1 && ledger.session.creatures == 1, "A wake counts once");
        ledger.beginPickups(Map.of("Starhound Fang", 9));
        check(!ledger.pickups(Map.of("Starhound Fang", 9, "Dragon's Tooth", 2), 3250), "Unrelated pickup ignored");
        check(ledger.pickups(Map.of("Starhound Fang", 10), 3400), "Matching gain");
        check(!ledger.pickups(Map.of("Starhound Fang", 11), 3650), "One gain per material");
        ledger.message("✦ Star 2/4 - 10m away", 4000);
        ledger.message("✦ Star 2/4 - 9m away", 4100);
        check(ledger.stage == 1 && ledger.session.stars == 1, "Distance hints do not earn stars");
        ledger.message(REWARD, 5500);
        check(StarfallTags.highlight(ledger, 5500, 4) == 3, "Third star leads before the fourth");
        ledger.message(REWARD, 6000);
        check(StarfallTags.highlight(ledger, 6000, 4) == 4, "Fourth star leads after the third");
        check(ledger.session.loot.equals(Map.of("Starhound Fang", 3, "Stardust", 2)), "Repeated rewards are real");
        check(ledger.session.pickups.equals(Map.of("Starhound Fang", 1)), "Inventory evidence is separate");
        ledger.message("✦ The star cracks open: Spartoi Hoplite!", 10100);
        check(StarfallTags.highlight(ledger, 10100, 4) == 0, "No lingering target after the cast prompt");
        check(ledger.session.runs == 1 && ledger.session.stars == 4 && ledger.history.total.creatures == 2, "Completed run");
        check(ledger.session.activeMs == 9100 && ledger.session.bestMs == 9100, "Pace and best");
        ledger.message("✦ DRAGONFALL! The dragon's star shatters over the island: +100 ✯ Magic Find on Starfall drops for 2 minutes.", 11000);
        check(ledger.magicFind == 100 && ledger.boostUntil == 131000, "Dragonfall duration");
        ledger.message("✦ DRAGONFALL! The dragon's star shatters over the island: +100 ✯ Magic Find on Starfall drops for 2 minutes.", 12000);
        check(ledger.boostUntil == 132000 && ledger.last == 10100, "Boost refresh does not stack or advance the run");
        ledger.message(START, 15000);
        ledger.message(HOUND, 18000);
        ledger.message("✦ Star 4/4 - 31m away", 19000);
        ledger.message(HOUND, 20000);
        check(ledger.stage == 4 && ledger.session.runs == 1 && ledger.session.stars == 6, "Recovered hints do not invent a full run");
        ledger.resetSession();
        check(ledger.last == 0 && ledger.session.stars == 0 && ledger.history.total.stars == 6 && ledger.boostUntil > 0, "Reset scope");
        ledger.message(START, 21000);
        ledger.message(HOUND, 25000);
        ledger.message(HOUND, 28000);
        check(!ledger.recent(126000), "Idle hides HUD");
        ledger.message("✦ The star held 2x Dragon's Tooth and 3x Stardust.", 131000);
        ledger.message(HOUND, 133000);
        check(ledger.session.runs == 1 && ledger.session.activeMs == 9000, "Paused chain survives without adding idle time");
        check(ledger.session.loot.get("Dragon's Tooth") == 2 && ledger.session.loot.get("Stardust") == 3, "Direct quantities");
        ledger.beginPickups(Map.of());
        check(!ledger.pickups(Map.of("Starhound Fang", 64), 134000), "Large transfers excluded");
        ledger.message(HOUND, 135000);
        ledger.beginPickups(Map.of());
        check(!ledger.pickups(Map.of("Starhound Fang", 1), 150000), "Late gain ignored");
        ledger.leave();
        check(ledger.length == 0 && ledger.boostUntil == 0 && ledger.session.runs == 1, "Disconnect clears local state");
        ledger.message("✦ Star 4/4 - 7m away", 151000);
        ledger.message(HOUND, 152000);
        check(ledger.session.runs == 1, "Partial join cannot create a full run");

        var hound = StarfallGuide.read("Hound of Orion", List.of("Starfall Creature", "Wakes with: No pet needed",
                "Drops: Starhound Fang x1-1", "Rare: Sirius Collar (0.054%)", "Guaranteed within 2887 kills", "Kills: 162"));
        check(hound != null && hound.kills() == 162 && hound.rewards().getFirst().remaining() == 2887, "Read the server's remaining count directly");
        var boss = StarfallGuide.read("Talos, the Bronze Sentinel", List.of("Lesser Starfall Boss", "Wakes with: Uncommon Ladon",
                "Health: 750M", "Drops: Talos Ichor x1-2", "Rare: Talos' Nail (0.54%)", "Guaranteed within 255 kills",
                "Crazy rare: Medea's Phial (0.1%)", "Guaranteed within 1,500 kills", "Dye: Bronze Dye (0.004%)",
                "Bonus drop: 3% (Stardust or lower drops)", "Kills: 0", "Upgrade Ladon to wake this creature."));
        check(boss != null && boss.locked() && boss.requirement().equals("Uncommon Ladon") && boss.maximum() == 2, "Locked boss and material range");
        check(boss.rewards().size() == 3 && boss.rewards().get(1).remaining() == 1500 && boss.rewards().get(2).remaining() == -1,
                "Two guarantees and a dye without a guarantee");
        check(StarfallGuide.read("Other", List.of("Kills: 4")) == null, "Unrelated lore");
        ledger.history.guide = List.of(hound, boss);
        ledger.history.pinned = "Sirius Collar";
        ledger.message(HOUND, 156000);
        ledger.beginPickups(Map.of());
        ledger.pickups(Map.of("Sirius Collar", 1, "Starhound Fang", 1), 158000);
        check(ledger.session.loot.get("Sirius Collar") == 1 && ledger.history.target().rewards().getFirst().remaining() == 2887,
                "A gain does not rewrite the guide");
        check(ledger.history.sinceGuide.get("Hound of Orion") == 1, "New encounters stay separate from guide kills");
        var gson = new Gson();
        var saved = gson.fromJson(gson.toJson(ledger.history), StarfallLedger.History.class);
        check(saved.valid() && saved.guide.equals(ledger.history.guide) && saved.total.runs == 2
                && saved.pinned.equals("Sirius Collar") && saved.total.loot.equals(ledger.history.total.loot), "History round trip");
        saved.total.loot.put("Stardust", -1);
        check(!saved.valid(), "Invalid history rejected");
        System.out.println(checks + " Starfall checks passed");
    }

    /** Dragsim says in chat when something has to die first. Its word beats anything we worked out. */
    private static void refusals() {
        var ledger = new StarfallLedger(new StarfallLedger.History());
        var cue = new StarfallSignals();
        ledger.message(START, 1000);
        for (int i = 1; i <= 4; i++) ledger.message(REWARD, 1000 + 1000 * i);
        check(cue.result(ledger, 5000) && cue.visible(5000), "Cue after the last star");
        check(ledger.refused("Defeat Orthrus, the Second Hound before you read the sky again."), "A refused read is noticed");
        cue.clear();
        check(!cue.result(ledger, 5500), "No cue while Dragsim wants something dead, even a boss we never saw arrive");
        ledger.message("✦ You defeated Orthrus, the Second Hound!", 9000);
        check(cue.result(ledger, 9000), "Cue once it falls");
        check(ledger.refused("The next star waits for the creatures around you to fall.") && ledger.boss.isEmpty(),
                "Ordinary creatures get no death line, so nothing waits on one");
        check(ledger.refused("The next star waits for Talos, the Bronze Sentinel to fall.")
                && ledger.boss.equals("Talos, the Bronze Sentinel"), "A held star names its boss");
        for (String other : java.util.List.of("[DRAGON] Someone: Defeat Talos before you read the sky again.",
                "Someone: The next star waits for Asterion, the Starborn Minotaur to fall.", "Defeat the dragon."))
            check(!ledger.refused(other), other);
    }

    /** Huntsman's Starbreaker calls six. The labels, the highlight and the cue all took four for granted. */
    private static void sixStars() {
        for (int n = 1; n <= 6; n++)
            check(StarfallSignals.marker("§d✦ Fallen Star §7" + n + "/6").equals(new StarfallSignals.Marker(n, 6)), "Star " + n + " of six");
        var ledger = new StarfallLedger(new StarfallLedger.History());
        var cue = new StarfallSignals();
        check(StarfallTags.highlight(ledger, 500, 6) == 6, "Unseen start keeps the last of six distinctive");
        ledger.message("✦ You read the night sky. A constellation of 6 stars falls around you.", 1000);
        for (int i = 1; i <= 5; i++) {
            check(StarfallTags.highlight(ledger, 1000 * i, 6) == i, "Star " + i + " leads");
            ledger.message(REWARD, 1000 + 1000 * i);
            check(!cue.result(ledger, 1000 + 1000 * i), "No cast after star " + i + " of six");
        }
        check(ledger.session.runs == 0 && ledger.stage == 5, "Five of six is not a run");
        String scorpius = "Scorpius, Bane of Orion";
        ledger.message("✦ " + scorpius + " erupts from the star!", 7000);
        check(ledger.session.runs == 1 && ledger.session.stars == 6 && !cue.result(ledger, 7000), "Six is, and the boss still holds the cast");
        check(ledger.recent(100_000) && !ledger.recent(200_000), "A long boss fight is still the hunt, a boss left behind is not");
        ledger.message("✦ You defeated " + scorpius + "!", 80_000);
        check(cue.result(ledger, 80_000) && ledger.session.activeMs == 79_000, "Cast once it falls, with the fight on the clock");
        check(ledger.recent(140_000) && !ledger.recent(140_001), "Back to a minute after it");
    }

    /** The lines Dragsim sends for a boss, in the order and with the gaps a real run showed. */
    private static void bosses() {
        String erupts = "✦ The Nemean Lion erupts from the star!", falls = "✦ You defeated The Nemean Lion!";
        var ledger = new StarfallLedger(new StarfallLedger.History());
        var cue = new StarfallSignals();
        check(!ledger.message("✦ You defeated Talos, the Bronze Sentinel!", 500) && ledger.last == 0, "Someone else's kill");
        ledger.message(START, 1000);
        ledger.message(HOUND, 2000);
        ledger.message("✦ Talos, the Bronze Sentinel erupts from the star!", 4000);
        check(ledger.stage == 2 && ledger.session.stars == 2 && ledger.boss.startsWith("Talos"), "A boss is a star");
        ledger.beginPickups(Map.of("Talos Ichor", 5));
        check(ledger.message("✦ You defeated Talos, the Bronze Sentinel!", 34000) && ledger.boss.isEmpty(), "It falls");
        check(!cue.result(ledger, 34000), "No cast halfway through a run");
        check(!ledger.needsBaseline() && ledger.pickups(Map.of("Talos Ichor", 7), 34100), "Its drop, half a minute on");
        check(ledger.session.pickups.equals(Map.of("Talos Ichor", 2)), "Both of them");
        ledger.message("✦ Star 3/4 - 14m away", 35000);
        ledger.message(REWARD, 36000);
        check(cue.complete(39000), "The title can come first");
        ledger.message(erupts, 39010);
        check(!cue.result(ledger, 39010) && !cue.visible(39011), "No cast while the boss is up");
        check(ledger.session.runs == 1 && ledger.session.bestMs == 38010 && ledger.session.creatures == 3, "The run still counts");
        ledger.message(falls, 40500);
        check(cue.result(ledger, 40500) && cue.visible(40501), "Cast once it falls");
        check(!ledger.message(falls, 40600), "One fall each");
        ledger.message(erupts, 41000);
        ledger.message(START, 42000);
        check(ledger.boss.isEmpty(), "A new sky forgets a boss that got away");
        check(ledger.session.encounters.equals(Map.of("Hound of Orion", 1, "Talos, the Bronze Sentinel", 1, "The Nemean Lion", 2)), "By name");
        check(!ledger.message("✦ Someone's star woke Draco, the Starbound Wyrm!", 43000), "The island-wide line is not yours");
        ledger.leave();
        check(ledger.boss.isEmpty(), "Leaving forgets it too");
    }

    private static void markersAndCue() {
        for (int n = 1; n <= 4; n++) {
            check(StarfallSignals.marker("§d✦ §lFallen Star §7" + n + "/4").equals(new StarfallSignals.Marker(n, 4)), "Numbered label " + n);
            check(StarfallSignals.marker("✦ Fallen Star " + n + "/4\nMine it with your Orion pick").equals(new StarfallSignals.Marker(n, 4)),
                    "Two-line label " + n);
        }
        check(StarfallSignals.marker("§7Mine it with your §dOrion pick") == StarfallSignals.INSTRUCTION, "Separate instruction");
        for (String unrelated : List.of("Fallen Star 0/4", "Fallen Star 5/4", "Fallen Star 7/6", "Fallen Star 3/40", "Fallen Star",
                "Name: Fallen Star 4/4", "✦ Star 4/4 - 9m away", "Fallen Star 3/4\nOther text", "Orion pick"))
            check(StarfallSignals.marker(unrelated) == null, unrelated);
        check(StarfallTags.range(9.98).equals("10m") && StarfallTags.range(3.21).equals("3.2m"), "Distance precision");
        check(StarfallSignals.completion("CONSTELLATION COMPLETE") && !StarfallSignals.completion("Quest complete"), "Exact completion");
        check(StarfallSignals.instruction("Right-click your pick to read the sky again")
                && !StarfallSignals.instruction("Right-click your pick"), "Only Orion subtitle");
        var notices = new StarfallSignals();
        var chain = new StarfallLedger(new StarfallLedger.History());
        chain.message(START, 1000);
        for (int i = 1; i <= 3; i++) {
            chain.message(HOUND, 1000 + i * 1000L);
            check(!notices.result(chain, 1000 + i * 1000L), "No early cast at " + i);
        }
        chain.message("✦ Star 4/4 - 10m away", 4500);
        check(!notices.result(chain, 4500) && !notices.visible(4500), "Do not cast on arrival at the fourth");
        chain.message(REWARD, 5000);
        check(notices.result(chain, 5000) && notices.visible(5001), "Result cue");
        check(!notices.complete(5020), "Following title cannot ping twice");
        chain.message(START, 5250);
        check(!notices.result(chain, 5250) && !notices.visible(5251) && !notices.complete(5350), "Recast clears even with a late title");
        chain.message("✦ Star 4/4 - 6m away", 15000);
        check(notices.complete(16200), "Title before result");
        chain.message(HOUND, 16210);
        check(!notices.result(chain, 16210) && notices.visible(16211) && !notices.visible(18700),
                "One timed alert with title first");
        notices.clear();
        check(!notices.visible(16220), "Leave clears cue");
    }

    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
        checks++;
    }
}
