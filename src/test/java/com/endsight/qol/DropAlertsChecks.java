package com.endsight.qol;

import com.endsight.Config;
import com.endsight.ui.Setting;
import java.util.Objects;

/** Boundaries which caused duplicate rewards and misleading alerts in the shared parser. */
public final class DropAlertsChecks {
    private static int checks;
    public static void main(String[] args) throws Exception {
        equal(com.endsight.ui.Keybinds.worthAKey("module.dragon.loot"), true);
        equal(DropAlertRules.limit("79m"), 79_000_000L);
        equal(DropAlertRules.limit("0"), 0L);
        equal(DropAlertRules.limit("1.25B"), 1_250_000_000L);
        equal(DropAlertRules.limit("2,345,678"), 2_345_678L);
        for (String invalid : new String[]{"", "free", "-3", "1e9", "NaN", "Infinity", "0.1", "9223372036854775808"})
            equal(DropAlertRules.limit(invalid), null);

        // A pet drops as "[Lvl 1] Enderman"; any of the ways a person writes it must match.
        for (String typed : new String[]{"Enderman Pet", "Enderman (pet)", "enderman", "[Lvl 1] Enderman"})
            equal(DropAlertRules.listed("§7[Lvl 1] §6Enderman", typed, true), true);
        equal(DropAlertRules.listed("Enderman Pet Item", "Enderman", true), false);
        equal(DropAlertRules.has("Golden Egg, Enderman Pet", "Enderman (pet)"), true);
        equal(DropAlertRules.with("Golden Egg, Enderman Pet", "Enderman (pet)", false), "Golden Egg");
        equal(DropAlertRules.with("Golden Egg", "Enderman (pet)", true), "Golden Egg, Enderman (pet)");
        equal(DropAlertRules.with("", "Golden Egg", true), "Golden Egg");
        equal(decision("Golden Egg", "RNGESUS", null, "Never", "Never", "", ""), new DropAlertRules.Decision(false, false));
        equal(decision("Golden Egg", "RNGESUS", null, "RNGesus", "Rare", "", ""), new DropAlertRules.Decision(true, true));
        equal(decision("Mysterious Handle", "EPIC", null, "RNGesus", "Legendary", "handle", ""), new DropAlertRules.Decision(true, true));
        equal(decision("Mysterious Handle", "RNGESUS", Long.MAX_VALUE, "Rare", "Rare", "handle", "mysterious handle"), new DropAlertRules.Decision(false, false));
        equal(decision("Golden Egg", "RNGESUS", null, "RNGesus", "Rare", "", "egg"), new DropAlertRules.Decision(true, true));
        // Equality is below an "above" threshold. A value-only debug reward has no popup tier yet.
        equal(decision("Something", "", 79_000_000L, "Never", "Never", "", ""), new DropAlertRules.Decision(false, false));
        equal(decision("Something", "", 79_000_001L, "Never", "Rare", "", ""), new DropAlertRules.Decision(true, false));
        equal(decision("Something", "EPIC", 79_000_001L, "Never", "Legendary", "", ""), new DropAlertRules.Decision(true, false));
        equal(decision("Something", "RARE", 1L, "Never", "Rare", "", ""), new DropAlertRules.Decision(false, false));
        // The reported settings: 200m, Also alert from RNGesus, Pop up from Rare.
        for (Long price : new Long[]{null, 1_000_000L, 199_999_999L, 200_000_000L})
            equal(DropAlertRules.decide("Summoning Eye", "RARE", price, "200m", "RNGesus", "", "", true, "Rare"),
                    new DropAlertRules.Decision(false, false));
        equal(DropAlertRules.decide("Summoning Eye", "RARE", 200_000_001L, "200m", "RNGesus", "", "", true, "Rare"),
                new DropAlertRules.Decision(true, true));
        equal(DropAlertRules.decide("Summoning Eye", "RARE", 200_000_001L, "200m", "RNGesus", "", "", true, "Legendary"),
                new DropAlertRules.Decision(true, false));
        equal(DropAlertRules.decide("Summoning Eye", "RARE", 1_000_000L, "200m", "Rare", "", "", true, "Rare"),
                new DropAlertRules.Decision(true, true));
        equal(DropAlertRules.decide("Summoning Eye", "RARE", null, "200m", "RNGesus", "summoning eye", "", true, "Never"),
                new DropAlertRules.Decision(true, true));
        equal(DropAlertRules.decide("Golden Egg", "RNGESUS", null, "", "Rare", "egg", "", false, "Rare"), new DropAlertRules.Decision(true, false));
        equal(DropAlertRules.listed("§dGolden Egg", " , §5egg, ", false), true);
        equal(DropAlertRules.listed("Golden Egg", "golden", true), false);
        equal(DropAlertRules.listed("Golden Egg", " , , ", false), false);
        for (String tier : new String[]{"RARE", "EPIC", "LEGENDARY", "RNGESUS", "CRAZY RARE"}) {
            equal(DropAlertRules.tierPasses(tier, "Never"), false);
            equal(DropAlertRules.tierPasses(tier, "Rare"), true);
        }
        equal(DropAlertRules.rank("CRAZY RARE"), 4);
        equal(DropAlertRules.rank("FLOOR"), 0);
        equal(Drops.announcement("§6RNGESUS DROP! §dGolden Egg"), new Drops.Announcement("Golden Egg", 1, "RNGESUS"));
        equal(Drops.announcement("EPIC DROP! (2x Mysterious Handle) (239%)"), new Drops.Announcement("Mysterious Handle", 2, "EPIC"));
        equal(Drops.announcement("[MVP+] A: RNGESUS DROP! Golden Egg"), null);
        equal(Drops.announcement("Roll 0.5/100 → Golden Egg"), null);

        DropPopupGate gate = new DropPopupGate();
        equal(gate.recent(1_000, "Golden Egg"), false);
        gate.server(1_000, "Golden Egg");
        equal(gate.recent(1_001, "golden egg"), true);
        equal(gate.recent(1_001, "Mysterious Handle"), false);
        equal(gate.recent(999, "Golden Egg"), false);
        equal(gate.recent(3_999, "Golden Egg"), true);
        equal(gate.recent(4_000, "Golden Egg"), false);
        gate.clear(); equal(gate.recent(1_100, "Golden Egg"), false);
        gate.server(1_200, ""); equal(gate.recent(1_201, "Golden Egg"), true);
        equal(LootAlerts.isDropFont("dragsim:rare_drop_banner"), true);
        equal(LootAlerts.isDropFont("dragsim:rare_drop"), true);
        equal(LootAlerts.isDropFont("dragsim:rare_drop_extra"), false);
        equal(LootAlerts.isDropFont("minecraft:default"), false);
        equal(new DropAlertPrices.Quote(Long.MAX_VALUE, "test").total(2), Long.MAX_VALUE);

        // A corrupt persisted text field must not overwrite a working filter on startup.
        String[] value = {"79m"};
        var setting = new Setting.Text("Price", "", 24, () -> value[0], next -> value[0] = next,
                next -> next.isBlank() || DropAlertRules.limit(next) != null);
        var apply = Config.class.getDeclaredMethod("apply", Setting.class, String.class);
        apply.setAccessible(true);
        apply.invoke(null, setting, "garbage"); equal(value[0], "79m");
        apply.invoke(null, setting, "42b"); equal(value[0], "42b");
        apply.invoke(null, setting, ""); equal(value[0], "");
        System.out.println("Drop Alerts: " + checks + " checks passed");
    }

    private static DropAlertRules.Decision decision(String item, String tier, Long worth, String from, String popFrom, String always, String never) {
        return DropAlertRules.decide(item, tier, worth, "79m", from, always, never, true, popFrom);
    }
    private static void equal(Object actual, Object expected) {
        checks++;
        if (!Objects.equals(actual, expected)) throw new AssertionError("Expected " + expected + ", got " + actual);
    }
}
