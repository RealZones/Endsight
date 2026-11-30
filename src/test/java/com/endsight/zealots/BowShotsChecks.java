package com.endsight.zealots;

import net.minecraft.world.phys.Vec3;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

/**
 * Replays a minute of Death Bow farming. P is the player each tick, A an arrow appearing, N
 * another mob beside the next death, D a death - "mine" when the server printed its loot roll.
 */
public final class BowShotsChecks {
    public static void main(String[] args) throws Exception {
        replay();
        rules();
        System.out.println("bow shot checks passed");
    }

    private static void replay() throws Exception {
        BowShots bow = new BowShots();
        List<Vec3> near = new ArrayList<>();
        List<String> wrong = new ArrayList<>();
        int mine = 0, others = 0;
        try (var in = new BufferedReader(new InputStreamReader(
                BowShotsChecks.class.getResourceAsStream("death-bow.txt"), StandardCharsets.UTF_8))) {
            for (String line; (line = in.readLine()) != null; ) {
                String[] p = line.split(" ");
                long at = Long.parseLong(p[1]);
                switch (p[0]) {
                    case "P" -> bow.stood(vec(p, 2), at);
                    case "A" -> bow.arrow(vec(p, 2), vec(p, 5), at);
                    case "N" -> near.add(vec(p, 2));
                    case "D" -> {
                        boolean expected = p[2].equals("mine");
                        if (bow.explains(vec(p, 3), near, at) != expected) wrong.add(line);
                        if (expected) mine++; else others++;
                        near.clear();
                    }
                }
            }
        }
        yes(wrong.isEmpty(), "credited wrongly: " + wrong);
        yes(mine == 57 && others == 11, "replay read " + mine + " + " + others);
    }

    private static void rules() {
        Vec3 feet = new Vec3(0, 5, 0), from = feet.add(0, 1.42, 0), east = new Vec3(3, 0, 0);
        Vec3 target = new Vec3(9, 5, 0), bounce = new Vec3(9, 5, 5);

        BowShots bow = new BowShots();
        bow.arrow(from, east, 1_000);
        yes(!bow.active(1_000), "an arrow counted without the bow in hand");
        bow.stood(feet, 1_000);
        bow.arrow(from.add(4, 0, 0), east, 1_010);
        bow.arrow(from, new Vec3(0.1, 0, 0), 1_010);
        yes(!bow.active(1_010), "an arrow from elsewhere, or a spent one, counted");

        bow.arrow(from, east, 1_010);
        yes(!bow.explains(bounce, List.of(), 1_150), "a death off the path counted with nothing to bounce off");
        yes(bow.explains(bounce, List.of(target), 1_150), "a bounce off a survivor was lost");
        yes(bow.explains(target, List.of(), 1_160), "the target of the same ricochet was lost");
        yes(!bow.explains(bounce, List.of(target), 1_400), "a spent arrow kept explaining deaths");

        bow.clear();
        bow.stood(feet, 2_000);
        bow.arrow(from, east, 2_000);
        int kills = 0;
        for (int i = 0; i < 20; i++) if (bow.explains(target, List.of(), 2_150)) kills++;
        yes(kills == 9, "one arrow explained " + kills + " deaths");

        bow.clear();
        bow.stood(feet, 3_000);
        bow.arrow(from, east, 3_000);
        yes(!bow.explains(new Vec3(60, 5, 0), List.of(), 3_100), "a death counted before its arrow could reach it");
        bow.stood(feet, 5_000);
        yes(!bow.active(5_000), "an arrow outlived its flight");
    }

    private static Vec3 vec(String[] p, int i) {
        return new Vec3(Double.parseDouble(p[i]), Double.parseDouble(p[i + 1]), Double.parseDouble(p[i + 2]));
    }

    private static void yes(boolean ok, String reason) {
        if (!ok) throw new AssertionError(reason);
    }
}
