package com.endsight.starfall;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;

/** A creature as shown by Orion. The guarantee is already the number left, even after a rare drop resets it. */
record StarfallGuide(String name, String requirement, boolean locked, int kills, String material,
                     int maximum, List<Reward> rewards) {
    record Reward(String item, String chance, int remaining) { }

    private static final Pattern MATERIAL = Pattern.compile("Drops: (.+?) [x×](\\d+)(?:[-–](\\d+))?");
    private static final Pattern SPECIAL = Pattern.compile("(?:Rare|Crazy rare|Dye): (.+?) \\(([\\d.]+%)\\)", Pattern.CASE_INSENSITIVE);
    private static final Pattern LEFT = Pattern.compile("Guaranteed within ([\\d,]+) kills?");
    private static final Pattern KILLS = Pattern.compile("Kills: ([\\d,]+)");

    static StarfallGuide read(String name, List<String> lines) {
        if (name.isBlank() || lines.stream().noneMatch(s -> s.equals("Starfall Creature") || s.endsWith("Starfall Boss")))
            return null;
        String requirement = "", material = "";
        boolean locked = false;
        int kills = -1, maximum = 0;
        List<Reward> rewards = new ArrayList<>();
        for (String line : lines) {
            var drop = MATERIAL.matcher(line);
            var special = SPECIAL.matcher(line);
            var left = LEFT.matcher(line);
            var count = KILLS.matcher(line);
            if (line.startsWith("Wakes with: ")) requirement = line.substring(12);
            else if (line.startsWith("Upgrade Ladon")) locked = true;
            else if (drop.matches()) {
                material = drop.group(1);
                maximum = digits(drop.group(3) != null ? drop.group(3) : drop.group(2));
            } else if (count.matches()) kills = digits(count.group(1));
            else if (special.matches()) rewards.add(new Reward(special.group(1), special.group(2), -1));
            else if (left.matches() && !rewards.isEmpty()) {
                Reward r = rewards.getLast();
                rewards.set(rewards.size() - 1, new Reward(r.item, r.chance, digits(left.group(1))));
            }
        }
        if (kills < 0 || requirement.isEmpty() || maximum < 1 || rewards.isEmpty()) return null;
        return new StarfallGuide(name, requirement, locked, kills, material, maximum, List.copyOf(rewards));
    }

    private static int digits(String s) {
        try { return Integer.parseInt(s.replace(",", "")); }
        catch (NumberFormatException ignored) { return -1; }
    }

    // A first hunt can precede the first visit to the guide. Only accept a gain of the
    // particular material the encounter can yield. The guide takes precedence once read.
    static String initialMaterial(String creature) {
        return switch (creature) {
            case "Spartoi Hoplite" -> "Dragon's Tooth";
            case "Hound of Orion" -> "Starhound Fang";
            case "Khalkotauros" -> "Bronze Horn";
            case "Gegenes Earthborn" -> "Earthborn Sinew";
            case "Talos, the Bronze Sentinel" -> "Talos Ichor";
            case "The Nemean Lion" -> "Nemean Pelt";
            case "Asterion, the Starborn Minotaur" -> "Ariadne's Thread";
            case "Scorpius, Bane of Orion" -> "Scorpius Stinger";
            case "The Lernaean Hydra" -> "Lernaean Scale";
            case "The Chimera" -> "Chimeric Flame";
            case "Python of Delphi" -> "Pythian Laurel";
            case "Typhon, Father of Monsters" -> "Storm Core";
            case "Draco, the Starbound Wyrm" -> "Heart of Draco";
            default -> "";
        };
    }
}
