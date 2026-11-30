package com.endsight.zealots;

import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.monster.EnderMan;
import net.minecraft.world.entity.monster.skeleton.Skeleton;
import net.minecraft.world.entity.monster.skeleton.WitherSkeleton;
import net.minecraft.world.entity.player.Player;

/**
 * What the zealot modules have to agree on: which endermen count and what a scythe is.
 *
 * One place for it, because two copies of "is this a zealot" would drift the first time
 * the server renamed something, and this one is the copy that was checked against play.
 */
public final class Zealots {

    private Zealots() {
    }

    private static final String MATCH = "Zealot";
    /** Bruisers live in the layer below; nobody farming eyes is counting them. */
    private static final String EXCLUDE = "Bruiser";
    private static final String SCYTHE = "Scythe";
    /**
     * The Rift replaces every mob's name with "Dinnerbone" - the vanilla trick that renders
     * it upside down - so nothing there says "Zealot" and every name-based check went blind:
     * no tracker, no beam. A masked enderman is therefore counted as a zealot, and the one
     * enderman that never is, is the boss: both Voidgloom and Riftborn say Seraph.
     *
     * A nameless enderman is still left alone. Masked mobs are named, not nameless, so this
     * covers the Rift without plain vanilla endermen starting to count.
     */
    private static final String MASK = "Dinnerbone";
    private static final String BOSS = "Seraph";
    /** The Flower of Truth and the Bouquet of Lies: a right-click throws a homing rose. */
    private static final String[] ROSES = {"Flower of Truth", "Bouquet of Lies"};

    public static boolean isZealot(Entity e) {
        if (!(e instanceof EnderMan)) return false;
        Component name = e.getCustomName();
        if (name == null) return false;
        String plain = strip(name.getString());
        if (plain.contains(BOSS)) return false;
        if (plain.equals(MASK)) return true;
        return plain.contains(MATCH) && !plain.contains(EXCLUDE);
    }

    /** The bruisers, the layer below - counted by the tracker, left alone by everything that aims. */
    public static boolean isBruiser(Entity e) {
        if (!(e instanceof EnderMan)) return false;
        Component name = e.getCustomName();
        return name != null && strip(name.getString()).contains(EXCLUDE);
    }

    /** Anything the tracker counts a kill of. */
    public static boolean isTracked(Entity e) {
        return isZealot(e) || isBruiser(e);
    }

    /** {@link #nestMob}: not one of the two. */
    public static final int NOT_NEST = 0, WATCHER = 1, DEFENDER = 2;

    /**
     * The Rift's Watcher or Obsidian Defender - the only kills that can spawn a Goop.
     *
     * Read by mob type, because in the Rift both are masked as "Dinnerbone" like everything
     * else. Checked in the Rift itself: every Watcher there was a skeleton and
     * every Obsidian Defender a wither skeleton, each with its real name written backwards
     * on the tag above it. Only the masked ones count, so Watchers killed in the plain End,
     * where no Goop can spawn, do not start a Goop session.
     */
    public static int nestMob(Entity e) {
        if (!(e instanceof Skeleton) && !(e instanceof WitherSkeleton)) return NOT_NEST;
        Component name = e.getCustomName();
        if (name == null || !strip(name.getString()).equals(MASK)) return NOT_NEST;
        return e instanceof WitherSkeleton ? DEFENDER : WATCHER;
    }

    public static boolean holdingScythe(Player player) {
        return player.getMainHandItem().getHoverName().getString().contains(SCYTHE);
    }

    public static boolean holdingHyperion(Player player) {
        return strip(player.getMainHandItem().getHoverName().getString()).contains("Hyperion");
    }

    public static boolean holdingDeathBow(Player player) {
        return strip(player.getMainHandItem().getHoverName().getString()).contains("Death Bow");
    }

    /** How many roses a right-click throws: one for the Flower, three for the Bouquet, none otherwise. */
    public static int roses(Player player) {
        String name = player.getMainHandItem().getHoverName().getString();
        if (name.contains(ROSES[1])) return 3;
        if (name.contains(ROSES[0])) return 1;
        return 0;
    }

    public static String strip(String s) {
        if (s == null) return "";
        int marker = s.indexOf('§');
        if (marker < 0) return s;
        StringBuilder plain = null;
        int from = 0;
        for (int i = marker; i + 1 < s.length(); i++) {
            if (s.charAt(i) != '§' || !formatCode(s.charAt(i + 1))) continue;
            if (plain == null) plain = new StringBuilder(s.length());
            plain.append(s, from, i);
            from = ++i + 1;
        }
        // Names are stripped in entity scans as well as menus. Compiling a regex
        // for each name dominated allocations in the recorded performance sample.
        return plain == null ? s : plain.append(s, from, s.length()).toString();
    }

    private static boolean formatCode(char c) {
        return c >= '0' && c <= '9' || c >= 'a' && c <= 'f' || c >= 'A' && c <= 'F'
                || c >= 'k' && c <= 'o' || c >= 'K' && c <= 'O' || c == 'r' || c == 'R' || c == 'x' || c == 'X';
    }
}
