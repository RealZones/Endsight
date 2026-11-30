package com.endsight.dungeon;

import net.minecraft.world.level.material.MapColor;

import java.util.ArrayDeque;
import java.util.List;

/**
 * Finds one room on the server's map, from a point we know is inside it.
 *
 * Only ever asked about the room you are standing in when Dragsim names it ("PUZZLE!",
 * "TRAP ROOM!"). The scrapped version scanned the whole map for purple up front and put a
 * "?" on everything it found; it labelled rooms nobody had identified and sat off-centre.
 */
final class DungeonRooms {
    enum Kind { PUZZLE, TRAP }

    /** A room's box in map pixels. */
    record Room(int x, int y, int width, int height) {
        double centerX() { return x + width / 2.0; }
        double centerY() { return y + height / 2.0; }
        boolean same(Room other) { return Math.abs(centerX() - other.centerX()) < 3 && Math.abs(centerY() - other.centerY()) < 3; }
    }

    /** How far from your marker the room's colour may start: you are announced at the door. */
    private static final int REACH = 6;
    /** Larger than any room Dragsim gives a puzzle or trap; past this the fill has leaked. */
    private static final int LIMIT = 40;

    private DungeonRooms() { }

    /**
     * The room of the given kind nearest the point, by its colour (purple for puzzles,
     * orange for traps). Null when none is in reach yet, so the caller tries again as you
     * walk further in; a door pixel or the next room's brown is never taken for it.
     */
    static Room find(byte[] colors, double px, double py, Kind kind) {
        if (colors == null || colors.length != 128 * 128) return null;
        int cx = (int) Math.floor(px), cy = (int) Math.floor(py), best = -1;
        double nearest = Double.MAX_VALUE;
        for (int y = Math.max(0, cy - REACH); y <= Math.min(127, cy + REACH); y++)
            for (int x = Math.max(0, cx - REACH); x <= Math.min(127, cx + REACH); x++) {
                if (!matches(colors[y * 128 + x], kind)) continue;
                double d = Math.pow(x + .5 - px, 2) + Math.pow(y + .5 - py, 2);
                if (d < nearest) { nearest = d; best = y * 128 + x; }
            }
        return best < 0 ? null : fill(colors, best);
    }

    /**
     * The bounding box of the same-coloured pixels joined to the start. The box, not the
     * pixel count, because the server draws its tick and question mark inside the room in
     * other colours; they leave holes but the room's edges are still all one colour.
     */
    static Room fill(byte[] colors, int start) {
        byte colour = colors[start];
        boolean[] seen = new boolean[colors.length];
        ArrayDeque<Integer> queue = new ArrayDeque<>();
        int minX = start % 128, maxX = minX, minY = start / 128, maxY = minY;
        seen[start] = true; queue.add(start);
        while (!queue.isEmpty()) {
            int index = queue.removeFirst(), x = index % 128, y = index / 128;
            minX = Math.min(minX, x); maxX = Math.max(maxX, x); minY = Math.min(minY, y); maxY = Math.max(maxY, y);
            if (maxX - minX >= LIMIT || maxY - minY >= LIMIT) return null;
            if (x > 0) step(colors, seen, queue, index - 1, colour);
            if (x < 127) step(colors, seen, queue, index + 1, colour);
            if (y > 0) step(colors, seen, queue, index - 128, colour);
            if (y < 127) step(colors, seen, queue, index + 128, colour);
        }
        // Puzzles and traps occupy one compact tile. A door or a partly revealed
        // long room must never acquire a permanent label from a sliver of colour.
        int width = maxX - minX + 1, height = maxY - minY + 1;
        if (width < 6 || height < 6 || Math.min(width, height) < Math.max(width, height) * .75) return null;
        return new Room(minX, minY, width, height);
    }

    private static void step(byte[] colors, boolean[] seen, ArrayDeque<Integer> queue, int index, byte colour) {
        if (!seen[index] && base(colors[index]) == base(colour)) { seen[index] = true; queue.add(index); }
    }

    static boolean matches(byte packed, Kind kind) {
        // The low two bits are shading, not room type. The old RGB threshold also
        // accepted ordinary brown/podzol: the recording showed "Trap" stuck on a
        // long room after its undiscovered tiles joined up. Match the server's
        // actual palette entries, at every brightness, instead of "orange-ish".
        return switch (kind) {
            case PUZZLE -> base(packed) == MapColor.COLOR_PURPLE.id || base(packed) == MapColor.COLOR_MAGENTA.id;
            case TRAP -> base(packed) == MapColor.COLOR_ORANGE.id;
        };
    }

    private static int base(byte packed) { return (packed & 255) >>> 2; }

    /**
     * A name as the reference map writes it: one word on one line, more words split in two
     * where the longer line comes out shortest ("Three / Weirdos", "Tic Tac / Toe").
     */
    static List<String> lines(String name) {
        String[] words = name.trim().split("\\s+");
        if (words.length < 2) return List.of(name.trim());
        String bestTop = null, bestBottom = null;
        for (int cut = 1; cut < words.length; cut++) {
            String top = String.join(" ", java.util.Arrays.copyOfRange(words, 0, cut));
            String bottom = String.join(" ", java.util.Arrays.copyOfRange(words, cut, words.length));
            if (bestTop == null || Math.max(top.length(), bottom.length()) < Math.max(bestTop.length(), bestBottom.length())) {
                bestTop = top; bestBottom = bottom;
            }
        }
        return List.of(bestTop, bestBottom);
    }

}
