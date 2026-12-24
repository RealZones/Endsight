package com.endsight.zealots;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import com.endsight.qol.NpcPrices;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;

/** Exercises the real chat receiver so debug companions and player pastes cannot inflate a session. */
public final class ZealotTrackerChecks {
    private static int checks;

    public static void main(String[] args) throws Exception {
        Method line = ZealotTracker.class.getDeclaredMethod("onLine", String.class);
        line.setAccessible(true);
        Method reset = ZealotTracker.class.getDeclaredMethod("resetSession");
        reset.setAccessible(true);
        reset.invoke(null);

        line.invoke(null, "rare roll: Warden Catalyst (1 in 5)");
        eq(count("catalysts"), 0, "rare-roll description counted before its announcement");
        yes(number("sessionStart") == 0, "debug-only line started the session clock");
        line.invoke(null, "EPIC DROP! Warden Catalyst");
        eq(count("catalysts"), 1, "personal catalyst announcement was ignored");
        yes(number("sessionStart") > 0 && number("lastActivity") > 0,
                "catalyst drop did not start the session clock");
        reset.invoke(null);

        // A drop is also described by these observed debug and compact-roll formats.
        line.invoke(null, "EPIC DROP! Golden Eye");
        line.invoke(null, "rare roll: Warden Catalyst (1 in 5)");
        line.invoke(null, "EPIC DROP! Warden Catalyst");
        line.invoke(null, "▍ Special Zealot 90.49 → Golden Eye · ✔ Warden Catalyst · Rift Pass 80.37");
        eq(count("golden"), 1, "golden-eye behavior changed");
        eq(count("catalysts"), 1, "debug companions counted a catalyst twice");
        line.invoke(null, "[DRAGON] IMainDragSim: EPIC DROP! Warden Catalyst");
        line.invoke(null, "[VIP+] JohnTanking: EPIC DROP! Warden Catalyst");
        line.invoke(null, "base 20.00000000% → effective 20.00000000% [0.00000000, 20.00000000) Warden Catalyst");
        line.invoke(null, "loot number: 73.80309");
        line.invoke(null, "result: nothing");
        eq(count("catalysts"), 1, "a player paste or debug table counted as a drop");

        // A later real announcement is a new drop even when its text is identical.
        line.invoke(null, "EPIC DROP! Warden Catalyst");
        line.invoke(null, "RARE DROP! (Summoning Eye) (✯ 174%)");
        eq(count("catalysts"), 2, "a second personal drop was lost");
        eq(count("eyes"), 1, "summoning-eye behavior changed");

        line.invoke(null, "LEGENDARY DROP! Rift Pass");
        line.invoke(null, "rare roll Rift Pass (1 in 5, 20%) rolled 3.1 hit");
        line.invoke(null, "▍ Special Zealot 90.49 → Golden Eye · ✔ Rift Pass");
        line.invoke(null, "[DRAGON] Someone: LEGENDARY DROP! Rift Pass");
        line.invoke(null, "BONUS! You received 1x Rift Pass!");
        eq(count("riftPasses"), 1, "Rift Pass announcement was lost or debug/bonus companions inflated it");
        line.invoke(null, "LEGENDARY DROP! Rift Pass");
        eq(count("riftPasses"), 2, "a separate Rift Pass announcement was lost");
        yes(ZealotTracker.profitValue(new int[]{3, 2, 0, 0}) == 250_000_000L,
                "Golden Eyes and Rift Passes did not use the 50M defaults");
        yes(!ZealotTracker.missingPrices(new int[]{3, 2, 0, 0}), "zero unpriced drops made profit incomplete");
        yes(ZealotTracker.missingPrices(new int[]{0, 0, 1, 0}), "unpriced Summoning Eyes were silently valued");
        yes(ZealotTracker.missingPrices(new int[]{0, 0, 0, 1}), "unpriced Catalysts were silently valued");
        // The same sale/custom provider feeds the HUD after counts were already recorded.
        Field overrides = NpcPrices.class.getDeclaredField("custom");
        overrides.setAccessible(true);
        @SuppressWarnings("unchecked") var custom = (java.util.Map<String, Long>) overrides.get(null);
        custom.put("golden eye", 65_000_000L);
        custom.put("warden catalyst", 8_000_000L);
        yes(ZealotTracker.profitValue(new int[]{3, 2, 0, 1}) == 303_000_000L,
                "editing prices did not revalue existing session drops");
        yes(!ZealotTracker.missingPrices(new int[]{0, 0, 0, 1}), "a custom Catalyst value still appeared missing");
        custom.clear();

        reset.invoke(null);
        eq(count("kills"), 0, "kills survived session reset");
        eq(count("eyes"), 0, "eyes survived session reset");
        eq(count("golden"), 0, "golden eyes survived session reset");
        eq(count("catalysts"), 0, "catalysts survived session reset");
        eq(count("riftPasses"), 0, "Rift Passes survived session reset");
        yes(number("sessionStart") == 0 && number("lastActivity") == 0,
                "session clock survived reset");

        ZealotTracker.recordKill(false);
        ZealotTracker.recordKill(false);
        eq(count("sinceSpecial"), 2, "ordinary kills did not advance dry streak");
        ZealotTracker.recordKill(true);
        eq(count("sinceSpecial"), 2, "special death reset or advanced the spawn streak");
        ZealotTracker.recordKill(false);
        line.invoke(null, "[VIP+] Someone: EPIC DROP! Golden Eye");
        eq(count("sinceSpecial"), 3, "quoted drop reset dry streak");
        line.invoke(null, "EPIC DROP! Golden Eye");
        eq(count("sinceSpecial"), 3, "Golden Eye payout reset the spawn streak");
        line.invoke(null, "RARE DROP! (Summoning Eye)");
        eq(count("sinceSpecial"), 3, "ordinary Summoning Eye reset the spawn streak");
        eq(count("golden"), 1, "Golden Eye payout stopped being counted");
        eq(count("eyes"), 1, "Summoning Eye payout stopped being counted");

        // Exact successful personal roll from 2026-10-04-2.log.gz:1873. Another
        // player pasted a matching roll on October 12; an anchored parser rejects it.
        Method spawn = ZealotTracker.class.getDeclaredMethod("recordSpecialSpawn", String.class, long.class);
        spawn.setAccessible(true);
        String personalSpawn = "§a▶ §7rare roll §fSpecial Zealot §8(1 in 383, 0.26139%) §7rolled §f0.13772 §aHIT";
        yes((boolean) spawn.invoke(null, personalSpawn, 1_000L), "recorded personal Special spawn was not recognized");
        eq(count("sinceSpecial"), 0, "personal spawn did not reset the streak");
        ZealotTracker.recordKill(false);
        yes((boolean) spawn.invoke(null, personalSpawn, 1_100L), "duplicate personal signal was not consumed");
        eq(count("sinceSpecial"), 1, "duplicate spawn signal erased a later ordinary kill");
        yes(!(boolean) spawn.invoke(null, "[MVP] Spirings: ▶ rare roll Special Zealot (1 in 383, 0.26139%) rolled 0.13772 HIT", 1_200L),
                "another player's pasted spawn reset the streak");
        yes(!(boolean) spawn.invoke(null, "rare roll Special Zealot (1 in 383, 0.26139%) rolled 3.13772 MISS", 1_200L),
                "a missed spawn roll reset the streak");
        yes(!(boolean) spawn.invoke(null, "Special Zealot has spawned nearby!", 1_200L),
                "an unverified nearby-spawn message was treated as personal ownership");
        eq(count("sinceSpecial"), 1, "nonpersonal spawn text changed the streak");
        yes(!(boolean) spawn.invoke(null, "[Roll] Special Zealot 1.04826866 < 0.22093921% (1 in 453) miss", 1_500L),
                "new missed roll reset streak");
        yes(!(boolean) spawn.invoke(null, "[MVP+] Someone: [Roll] Special Zealot 0.1 < 0.22093921% (1 in 453) HIT", 1_500L),
                "new player paste reset streak");
        String modernSpawn = "[Roll] Special Zealot 0.1 < 0.22093921% (1 in 453) HIT";
        yes((boolean) spawn.invoke(null, modernSpawn, 1_600L), "new successful spawn not recognized");
        eq(count("sinceSpecial"), 0, "new personal spawn did not reset streak");
        ZealotTracker.recordKill(false);
        yes((boolean) spawn.invoke(null, modernSpawn, 1_700L), "new repeated signal not consumed");
        eq(count("sinceSpecial"), 1, "new duplicate erased later kills");
        // The real network receiver also handles hidden detailed lines. Later eye
        // payouts and the Special's own death preserve kills since its spawn.
        line.invoke(null, "rare roll Special Zealot (1 in 383, 0.26139%) rolled 0.10010 HIT");
        eq(count("sinceSpecial"), 0, "chat receiver ignored the successful spawn flag");
        ZealotTracker.recordKill(false);
        line.invoke(null, "EPIC DROP! Golden Eye");
        line.invoke(null, "RARE DROP! (Summoning Eye)");
        ZealotTracker.recordKill(true);
        eq(count("sinceSpecial"), 1, "later Special death or eye payout reset the spawn streak");
        // The configurable /debug format observed by LootRoll also carries the
        // personal spawn outcome; it must work with MF/PL hidden or reordered.
        line.invoke(null, "[Debug] Zealot · Roll 0.1/100 · MF 408.06802 · PL 66.12 · Special Zealot HIT · Chance 0.23371%");
        eq(count("sinceSpecial"), 0, "configurable debug HIT did not reset the streak");
        ZealotTracker.recordKill(false);
        line.invoke(null, "[Debug] Zealot · Roll 64.78413/100 · MF 408.06802 · PL 66.12 · Special Zealot miss · Chance 0.23371%");
        line.invoke(null, "[Debug] Zealot · Roll 0.1/100 · Summoning Eye HIT · Chance 17%");
        line.invoke(null, "[VIP+] Someone: [Debug] Zealot · Roll 0.1/100 · Special Zealot HIT · Chance 0.23371%");
        line.invoke(null, "[Debug] Zealot · Table 0.1/100 · Special Zealot HIT · Chance 0.23371%");
        eq(count("sinceSpecial"), 1, "miss, other drop, pasted HIT or table reset the streak");
        String minimalSpawn = "[Debug] Zealot · Roll 0.15/100 · Special Zealot hit";
        yes((boolean) spawn.invoke(null, minimalSpawn, 10_000L), "debug HIT without optional fields was ignored");
        eq(count("sinceSpecial"), 0, "minimal debug HIT did not reset the streak");
        ZealotTracker.recordKill(false);
        spawn.invoke(null, minimalSpawn, 10_100L);
        eq(count("sinceSpecial"), 1, "duplicate debug HIT erased a later normal kill");
        line.invoke(null, "[Debug] Zealot · Roll 0.2/100 · PL 66.12 · MF 408.06802 · Special Zealot hit · Chance 0.23371%");
        eq(count("sinceSpecial"), 0, "reordered optional debug fields hid a successful spawn");
        ZealotTracker.recordKill(false);
        // The source field off, as on the server's default line (Fear's log, November 1).
        yes((boolean) spawn.invoke(null, "[Debug] Roll 0.000695/100 · Special Zealot HIT · Chance 0.247293% · 1 item odds (hover)", 30_000L),
                "debug HIT without its source was ignored");
        eq(count("sinceSpecial"), 0, "debug HIT without its source did not reset the streak");
        reset.invoke(null);
        eq(count("sinceSpecial"), 0, "dry streak survived session reset");

        ZealotTracker.recordKill(false);
        yes(ZealotTracker.recordSpecialTitle("§5Special Zealot", false, 20_000L), "personal title was ignored without debug");
        eq(count("sinceSpecial"), 0, "personal title did not reset dry streak");
        ZealotTracker.recordKill(false);
        yes(ZealotTracker.recordSpecialTitle("§aA Special Zealot has spawned nearby!", true, 20_050L), "spawn subtitle was ignored");
        eq(count("sinceSpecial"), 1, "title's companion subtitle erased a later kill");
        spawn.invoke(null, "[Debug] Zealot · Roll 0.12/100 · Special Zealot hit", 20_100L);
        eq(count("sinceSpecial"), 1, "popup's companion debug roll erased a later kill");
        spawn.invoke(null, "[Debug] Zealot · Roll 0.13/100 · Special Zealot hit", 20_200L);
        eq(count("sinceSpecial"), 0, "second distinct personal spawn was mistaken for a duplicate");
        ZealotTracker.recordKill(false);
        ZealotTracker.recordSpecialTitle("SPECIAL ZEALOT!", false, 20_250L);
        eq(count("sinceSpecial"), 1, "debug's companion title erased a later kill");
        yes(!ZealotTracker.recordSpecialTitle("Someone: Special Zealot", false, 20_300L), "player-like popup text reset the streak");
        yes(!ZealotTracker.recordSpecialTitle("Special Zealot 0.42% chance", false, 20_300L), "unrelated Special text reset the streak");
        yes(!ZealotTracker.recordSpecialTitle("Golden Eye", false, 20_300L), "drop title reset spawn streak");
        eq(count("sinceSpecial"), 1, "unrelated popup changed the streak");
        ZealotTracker.recordSpecialTitle("A Special Zealot has spawned nearby!", true, 22_000L);
        eq(count("sinceSpecial"), 0, "subtitle-only popup did not work without debug");
        reset.invoke(null);

        // Real drop lines from the October logs: only personal announcements count.
        line.invoke(null, "RNGESUS DROP! [Lvl 1] Enderman");
        line.invoke(null, "EPIC DROP! Spicy Wart");
        eq(count("endermanPets"), 1, "recorded Enderman pet announcement was lost");
        eq(count("spicyWarts"), 1, "recorded Spicy Wart announcement was lost");
        line.invoke(null, "loot number: 0.091 → [Lvl 1] Enderman");
        line.invoke(null, "▍ Zealot 0.091 → [Lvl 1] Enderman · Special Zealot 94.32");
        line.invoke(null, "▍ Zealot 1.55 → Spicy Wart");
        line.invoke(null, "[DRAGON] Someone: EPIC DROP! Spicy Wart");
        line.invoke(null, "Instance > [VIP+] Someone: RNGESUS DROP! [Lvl 1] Enderman");
        line.invoke(null, "You sold 1x Spicy Wart for 15,000,000 coins!");
        eq(count("endermanPets"), 1, "pet debug/player companions were double counted");
        eq(count("spicyWarts"), 1, "wart debug/player/sale companions were counted");
        line.invoke(null, "EPIC DROP! Spicy Wart x3");
        eq(count("spicyWarts"), 4, "drop quantity was ignored");
        yes(ZealotTracker.extraDrop("§d§lRNGESUS DROP! §r§6§7[Lvl 1] §6Enderman").item().equals("Enderman"),
                "actual coloured pet line did not parse");
        yes(ZealotTracker.extraDrop("EPIC DROP! 2x Spicy Wart").count() == 2, "prefix quantity ignored");
        yes(ZealotTracker.extraDrop("EPIC DROP! Spicy Wart x0") == null, "zero drop accepted");
        yes(ZealotTracker.extraDrop("EPIC DROP! Spicy Wart x999999999999") == null, "overflow accepted");
        yes(ZealotTracker.extraDrop("EPIC DROP! Enderman Cortex Rewriter") == null, "different Enderman item matched");
        yes(ZealotTracker.profitValue(new int[]{0, 0, 0, 0, 2, 3}) == 145_000_000,
                "hidden items did not contribute at their NPC prices");
        yes(!ZealotTracker.missingPrices(new int[]{0, 0, 0, 0, 2, 3}), "hidden NPC drops appeared unpriced");
        var breakdown = ZealotTracker.profitBreakdown(new int[]{0, 0, 0, 0, 2, 3});
        yes(breakdown.stream().anyMatch(v -> v.contains("Enderman") && v.contains("100.0m")), "tooltip lost pet contribution");
        yes(breakdown.stream().anyMatch(v -> v.contains("Spicy Wart") && v.contains("45.0m")), "tooltip lost wart contribution");
        yes(breakdown.getLast().contains("145.0m"), "tooltip total differs from HUD");
        yes(breakdown.stream().anyMatch(v -> v.contains("/each")), "tooltip lost each-item price");
        yes(breakdown.stream().noneMatch(v -> v.contains("Built-in NPC") || v.contains("Learned sale") || v.contains("Custom")),
                "profit tooltip exposed price provenance");
        // Only the first four items stay on the HUD. These additions must still
        // reach profit through personal announcements or a personal Zealot result.
        line.invoke(null, "EPIC DROP! Warped Stone");
        line.invoke(null, "RNGESUS DROP! [Lvl 1] Wolf");
        line.invoke(null, "RNGESUS DROP! InfiniEye™");
        line.invoke(null, "§8▍ §fZealot §a0.116 §8→ §aNull Ovoid §8· §7Special Zealot §837.47");
        eq(count("warpedStones"), 1, "Warped Stone announcement was ignored");
        eq(count("wolfPets"), 1, "Wolf announcement was ignored");
        eq(count("infiniEyes"), 1, "InfiniEye announcement was ignored");
        eq(count("nullOvoids"), 1, "personal compact Null Ovoid result was ignored");
        line.invoke(null, "loot number: 0.11660 → Null Ovoid");
        line.invoke(null, "[DRAGON] Someone: EPIC DROP! Warped Stone");
        line.invoke(null, "[VIP+] Someone: RNGESUS DROP! [Lvl 1] Wolf");
        line.invoke(null, "[DRAGON] Someone: RNGESUS DROP! InfiniEye™");
        line.invoke(null, "RARE DROP! Null Ovoid");
        line.invoke(null, "▍ Voidgloom 0.116 → Null Ovoid");
        eq(count("warpedStones"), 1, "pasted Warped Stone drop was counted");
        eq(count("wolfPets"), 1, "pasted Wolf drop was counted");
        eq(count("infiniEyes"), 1, "pasted InfiniEye drop was counted");
        eq(count("nullOvoids"), 1, "debug or Slayer ovoid was counted as a Zealot drop");
        yes(ZealotTracker.profitValue(new int[]{0, 0, 0, 0, 0, 0, 1, 1, 1, 1}) == 106_000_000,
                "new hidden drops did not use Eggy's editable default prices");
        var newBreakdown = ZealotTracker.profitBreakdown(new int[]{0, 0, 0, 0, 0, 0, 1, 1, 1, 1});
        yes(newBreakdown.stream().anyMatch(v -> v.contains("Warped Stone")), "tooltip lost Warped Stone");
        yes(newBreakdown.stream().anyMatch(v -> v.contains("InfiniEye")), "tooltip lost InfiniEye");
        var partial = ZealotTracker.profitBreakdown(new int[]{0, 0, 1, 0, 1, 0});
        yes(partial.getLast().contains("unpriced"), "tooltip silently omitted unpriced contribution");
        yes(NpcPrices.ZEALOT_ITEMS.size() == 4, "hidden items expanded the compact item list");
        com.endsight.hud.HudFocus.enabled = false;
        int[] bounds = {10, 20, 200, 115};
        // The shared tracker uses 2px padding, a 13px header and 11px rows.
        // These boundaries follow the current visible rows rather than the former card.
        yes(ZealotTracker.profitHovered(bounds, 1, 15, 101), "profit row not hoverable");
        yes(ZealotTracker.profitHovered(bounds, 1, 15, 122), "profit/hour row not hoverable");
        yes(!ZealotTracker.profitHovered(bounds, 1, 15, 123), "time row showed profit tooltip");
        yes(!ZealotTracker.profitHovered(bounds, 1, 15, 100), "item row showed profit tooltip");
        yes(!ZealotTracker.profitHovered(bounds, 1, 210, 101), "outside HUD showed tooltip");
        yes(ZealotTracker.profitHovered(new int[]{10, 20, 300, 173}, 1.5f, 15, 142), "scaled hover missed row");
        yes(!ZealotTracker.profitHovered(null, 1, 15, 100), "hidden HUD showed tooltip");
        com.endsight.hud.HudFocus.enabled = true;
        int[] focus = {10, 20, 210, 125};
        yes(!ZealotTracker.profitHovered(focus, 1, 15, 105), "focus item showed profit tooltip");
        yes(ZealotTracker.profitHovered(focus, 1, 15, 106), "focus profit missed first pixel");
        yes(ZealotTracker.profitHovered(focus, 1, 15, 127), "focus hourly missed last pixel");
        yes(!ZealotTracker.profitHovered(focus, 1, 15, 128), "focus time showed profit tooltip");
        yes(ZealotTracker.profitHovered(new int[]{10,20,315,188},1.5f,15,149), "scaled focus tooltip missed");
        reset.invoke(null);
        eq(count("endermanPets"), 0, "hidden pet count survived session reset");
        eq(count("spicyWarts"), 0, "hidden wart count survived session reset");
        eq(count("warpedStones"), 0, "Warped Stone count survived session reset");
        eq(count("wolfPets"), 0, "Wolf count survived session reset");
        eq(count("infiniEyes"), 0, "InfiniEye count survived session reset");
        eq(count("nullOvoids"), 0, "Null Ovoid count survived session reset");

        witherImpactChecks(reset);
        astralRiftChecks(reset);
        System.out.println("Zealot tracker checks passed: " + checks);
    }

    private static void witherImpactChecks(Method reset) throws Exception {
        Method ours = ZealotTracker.class.getDeclaredMethod("ours", int.class, Vec3.class, long.class);
        ours.setAccessible(true);
        String spent = "3,839/3,153❤     -200 Mana (Wither Impact)     ✎ Mana 322/4,329";
        Vec3 destination = new Vec3(10, 0, 0);
        reset.invoke(null);

        ZealotTracker.witherUse(1_000);
        ZealotTracker.witherPosition(destination, 1_130);
        yes(!attributed(ours, destination, 1_131), "a click without a mana acknowledgement counted a blast");
        ZealotTracker.witherActionBar(spent, 1_140);
        yes(!attributed(ours, destination, 1_141), "mana acknowledgement guessed the destination before teleport");
        ZealotTracker.witherPosition(destination, 1_142);
        yes(attributed(ours, new Vec3(10, 0, 8.9), 1_143), "Wither Impact missed a kill beside the landing point");
        yes(attributed(ours, new Vec3(10, 8.9, 0), 1_143), "Wither Impact missed a kill above the landing point");
        yes(attributed(ours, new Vec3(0.7, 0, 0), 1_143), "client interpolation at the blast edge lost a kill");
        yes(!attributed(ours, new Vec3(-1, 0, 0), 1_143), "Wither Impact used the launch point or aim line");
        yes(!attributed(ours, new Vec3(10, 0, 10), 1_143), "Wither Impact credited a death outside the blast");
        yes(!attributed(ours, destination, 1_493), "Wither Impact kept crediting unrelated later deaths");

        ZealotTracker.witherActionBar(spent, 2_000);
        yes(!attributed(ours, destination, 2_002), "a repeated HUD refresh created another blast");
        ZealotTracker.witherUse(3_000);
        ZealotTracker.witherActionBar("Wither Impact", 3_001);
        ZealotTracker.witherPosition(destination, 3_002);
        yes(!attributed(ours, destination, 3_003), "an ability name without a mana spend confirmed a blast");
        reset.invoke(null);
        ZealotTracker.witherActionBar(spent, 4_000);
        ZealotTracker.witherPosition(destination, 4_001);
        yes(!attributed(ours, destination, 4_002), "a success message without a local use counted a blast");

        ZealotTracker.witherUse(5_000);
        ZealotTracker.witherActionBar(spent, 6_501);
        ZealotTracker.witherPosition(destination, 6_502);
        yes(!attributed(ours, destination, 6_503), "an expired click was matched to a later action bar");
        ZealotTracker.witherUse(7_000);
        ZealotTracker.witherActionBar(spent, 7_100);
        ZealotTracker.witherPosition(destination, 7_201);
        yes(!attributed(ours, destination, 7_202), "an unrelated later teleport became a blast");

        reset.invoke(null);
        ZealotTracker.witherUse(7_300);
        ZealotTracker.witherActionBar(spent, 7_310);
        ZealotTracker.witherActionBar(spent, 7_500);
        ZealotTracker.witherPosition(destination, 7_501);
        yes(attributed(ours, destination, 7_502), "a stale HUD refresh consumed the next pending use");
        reset.invoke(null);

        // Held use can send another request before the preceding reply arrives.
        ZealotTracker.witherUse(8_000);
        ZealotTracker.witherUse(8_100);
        ZealotTracker.witherActionBar(spent, 8_150);
        ZealotTracker.witherPosition(Vec3.ZERO, 8_151);
        ZealotTracker.witherActionBar(spent, 8_250);
        ZealotTracker.witherPosition(new Vec3(30, 0, 0), 8_251);
        yes(attributed(ours, Vec3.ZERO, 8_252), "a second pending click lost the first blast");
        yes(attributed(ours, new Vec3(30, 0, 0), 8_252), "held use lost the second confirmed blast");
        ZealotTracker.witherActionBar(spent, 8_260);
        ZealotTracker.witherPosition(new Vec3(60, 0, 0), 8_261);
        yes(attributed(ours, new Vec3(60, 0, 0), 8_262), "batched server confirmations required one input callback per blast");
        reset.invoke(null);
        yes(!attributed(ours, Vec3.ZERO, 8_253), "session reset retained a previous blast");

        Method line = ZealotTracker.class.getDeclaredMethod("onLine", String.class);
        line.setAccessible(true);
        for (String refusal : new String[]{"OOPS! You don't have enough mana!", "This ability is on cooldown for 0.4s"}) {
            long now = System.currentTimeMillis();
            ZealotTracker.witherUse(now);
            ZealotTracker.witherActionBar(spent, now);
            line.invoke(null, refusal);
            ZealotTracker.witherPosition(destination, now + 2);
            yes(!attributed(ours, destination, now + 3), "a refused use counted a blast: " + refusal);
        }
        reset.invoke(null);
    }

    private static boolean attributed(Method ours, Vec3 point, long at) throws Exception {
        return (boolean) ours.invoke(null, 999, point, at);
    }

    private static void astralRiftChecks(Method reset) throws Exception {
        Method ours = ZealotTracker.class.getDeclaredMethod("ours", int.class, Vec3.class, long.class);
        ours.setAccessible(true);
        Method line = ZealotTracker.class.getDeclaredMethod("onLine", String.class);
        line.setAccessible(true);
        Vec3 target = new Vec3(20, 0, 0);
        BlockHitResult block = new BlockHitResult(target, Direction.WEST, new BlockPos(20, 0, 0), false);
        reset.invoke(null);

        ZealotTracker.hyperionUse(true, block, 10_000);
        yes(!attributed(ours, target, 10_999), "Rift credited a kill before its one-second collapse");
        yes(attributed(ours, target, 11_000), "Rift did not activate at collapse");
        yes(attributed(ours, new Vec3(20, 8, 0), 11_140), "Rift lost a kill within its vertical radius");
        yes(attributed(ours, new Vec3(28.4, 0, 0), 11_140), "Rift lost an interpolated kill at its edge");
        yes(!attributed(ours, new Vec3(29, 0, 0), 11_140), "Rift credited a death outside its blast");
        yes(!attributed(ours, Vec3.ZERO, 11_140), "Rift used the player location as its centre");
        yes(!attributed(ours, new Vec3(5, 0, 0), 11_140), "Rift credited a death along the aim line");
        yes(attributed(ours, target, 11_750), "Rift lost its last allowed server-response tick");
        yes(!attributed(ours, target, 11_751), "Rift kept counting deaths through its cooldown");

        Vec3 farKill = new Vec3(28, 0, 0);
        yes(!ZealotTracker.canCountRemoval(999, farKill, Vec3.ZERO, 10_999), "a distant unload counted before Rift collapsed");
        yes(ZealotTracker.canCountRemoval(999, farKill, Vec3.ZERO, 11_140), "the normal 24-block removal limit lost a Rift kill");
        yes(ZealotTracker.canCountRemoval(999, target, new Vec3(80, 0, 0), 11_140), "moving away erased an active Rift blast");
        yes(!ZealotTracker.canCountRemoval(999, new Vec3(29, 0, 0), Vec3.ZERO, 11_140), "Rift accepted a distant unrelated unload");
        yes(!ZealotTracker.canCountRemoval(999, farKill, Vec3.ZERO, 11_751), "an expired Rift extended removal range");
        reset.invoke(null);
        yes(!ZealotTracker.canCountRemoval(999, farKill, Vec3.ZERO, 11_140), "session reset retained Rift's extended range");
        yes(!attributed(ours, target, 11_140), "session reset retained a delayed Rift");

        ZealotTracker.hyperionUse(true, BlockHitResult.miss(target, Direction.WEST, new BlockPos(20, 0, 0)), 12_000);
        yes(!attributed(ours, target, 13_140), "a Rift aimed into empty air counted a blast");
        ZealotTracker.hyperionUse(true, null, 12_000);
        yes(!attributed(ours, target, 13_140), "a Rift without a block target counted a blast");

        for (String refusal : new String[]{"OOPS! You don't have enough mana!", "This ability is on cooldown for 4.4s"}) {
            reset.invoke(null);
            long now = System.currentTimeMillis();
            ZealotTracker.hyperionUse(true, block, now);
            line.invoke(null, refusal);
            yes(!attributed(ours, target, now + 1_140), "a refused Rift counted kills: " + refusal);
            yes(!ZealotTracker.canCountRemoval(999, farKill, Vec3.ZERO, now + 1_140), "a refused Rift extended removal range");
        }

        reset.invoke(null);
        long now = System.currentTimeMillis();
        BlockHitResult other = new BlockHitResult(new Vec3(-20, 0, 0), Direction.EAST, new BlockPos(-20, 0, 0), false);
        ZealotTracker.hyperionUse(true, block, now - 200);
        ZealotTracker.hyperionUse(true, other, now);
        line.invoke(null, "This ability is on cooldown for 4.4s");
        yes(attributed(ours, target, now + 1_000), "a held-use refusal erased the preceding Rift");
        yes(!attributed(ours, new Vec3(-20, 0, 0), now + 1_140), "a refused repeated Rift kept its own zone");

        reset.invoke(null);
        now = System.currentTimeMillis();
        ZealotTracker.hyperionUse(true, block, now - 200);
        ZealotTracker.hyperionUse(false, null, now);
        line.invoke(null, "OOPS! You don't have enough mana!");
        yes(attributed(ours, target, now + 1_000), "a refused Wither Impact erased the preceding Rift");

        reset.invoke(null);
        ZealotTracker.hyperionUse(false, null, 20_000);
        ZealotTracker.hyperionUse(true, block, 20_050);
        ZealotTracker.witherActionBar("-200 Mana (Wither Impact)", 20_130);
        ZealotTracker.witherPosition(new Vec3(-10, 0, 0), 20_131);
        yes(attributed(ours, new Vec3(-10, 0, 0), 20_132), "switching to Rift lost an in-flight Wither Impact response");
        yes(attributed(ours, target, 21_190), "Wither Impact erased the pending Rift collapse");
        reset.invoke(null);
    }

    private static int count(String name) throws Exception {
        return (int) number(name);
    }

    private static long number(String name) throws Exception {
        Field field = ZealotTracker.class.getDeclaredField(name);
        field.setAccessible(true);
        return ((Number) field.get(null)).longValue();
    }

    private static void eq(int actual, int expected, String reason) {
        checks++;
        if (actual != expected) throw new AssertionError(reason + ": expected " + expected + ", got " + actual);
    }

    private static void yes(boolean value, String reason) {
        checks++;
        if (!value) throw new AssertionError(reason);
    }
}
