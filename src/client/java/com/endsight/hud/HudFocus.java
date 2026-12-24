package com.endsight.hud;

import com.endsight.ui.Draw;
import com.endsight.ui.Keybinds;
import com.endsight.ui.Theme;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.Font;

import java.util.*;

/** Frame-local decisions only. Module owners still decide when to count, pause and reset. */
public final class HudFocus {
    private HudFocus() { }
    public static final String DETAILS = "hud.details";
    public static boolean enabled = true;
    public static boolean expanded;
    public static int opacity = 82;
    public static final Set<String> pins = new LinkedHashSet<>();
    private static boolean held, mergePowder, mergeFuel;

    public static boolean mergePowder() { return mergePowder; }
    public static boolean mergeFuel() { return mergeFuel; }
    private static String activity = "";
    private static long lastFrame;
    private static final int GAP = 6;
    private static final List<int[]> placed = new ArrayList<>();
    private static int[] map;

    public static String group(String id) {
        return switch (id) {
            case "tracker.starfall" -> "Starfall";
            case "mining.session", "mining.powder", "mining.fuel", "cooldown.drill" -> "Mining";
            case "dungeon.map", "dungeon.bloodSpawn", "dungeon.bloodRoom", "dungeon.session", "dungeon.livid" -> "Dungeons";
            case "slayer.voidgloom", "slayer.timer", "slayer.profit" -> "Slayer";
            case "dragon.timer", "dragon.protector", "dragon.bossdrops" -> "Dragons";
            case "zealot.tracker" -> "Zealots";
            case "goop.timer", "tracker.goop", "tracker.goopFarm" -> "Goop";
            case "tracker.caches" -> "Caches";
            default -> "Essentials";
        };
    }

    public static String page(String group) {
        return switch (group) {
            case "Starfall" -> "tracker.starfall";
            case "Mining" -> "page.miningTracking";
            case "Dungeons" -> "dungeon.map";
            case "Slayer" -> com.endsight.slayers.Slayer.bossUp() ? "slayer.boss" : "page.slayerTracking";
            case "Dragons" -> "page.dragonTools";
            case "Zealots" -> "zealot.tracker";
            case "Goop" -> "page.goop";
            case "Caches" -> "tracker.caches";
            default -> "page.playerHud";
        };
    }

    public static String current() {
        return System.currentTimeMillis() - lastFrame < 2500 ? activity : "";
    }

    static String choose(Collection<String> shown, boolean hunting, boolean boss) {
        if (shown.contains("dungeon.map") || shown.contains("dungeon.session") || shown.contains("dungeon.livid")) return "Dungeons";
        if (shown.contains("slayer.voidgloom") || boss && shown.contains("slayer.timer")) return "Slayer";
        if (shown.contains("goop.timer")) return "Goop";
        if (hunting) return "Starfall";
        if (shown.contains("dragon.timer") && com.endsight.dragons.DragonTimer.activeFight()) return "Dragons";
        if (shown.contains("mining.session") || shown.contains("mining.powder") || shown.contains("mining.fuel")) return "Mining";
        if (shown.contains("tracker.goopFarm")) return "Goop";
        if (shown.contains("zealot.tracker")) return "Zealots";
        if (shown.contains("slayer.timer") || shown.contains("slayer.profit")) return "Slayer";
        if (shown.contains("tracker.caches")) return "Caches";
        if (shown.contains("tracker.goop")) return "Goop";
        if (shown.contains("dragon.timer") || shown.contains("dragon.bossdrops") || shown.contains("dragon.protector")) return "Dragons";
        if (shown.contains("tracker.starfall")) return "Starfall";
        return "";
    }

    static void begin(List<String> ids, Minecraft mc) {
        placed.clear();
        map = null;
        long now = System.currentTimeMillis();
        boolean hunting = com.endsight.starfall.StarfallTracker.hunting(now);
        activity = choose(ids, hunting, com.endsight.slayers.Slayer.bossUp());
        if (mc.screen == null) lastFrame = now;
        held = mc.screen == null && mc.isWindowActive() && Keybinds.isDown(mc.getWindow(), Keybinds.get(DETAILS));
        mergePowder = mergeFuel = false;
        // A hunt takes over from mining even in Classic and while Details is held.
        // Keep collecting totals. Only the presentation requests belong to this frame.
        if (hunting) ids.removeIf(id -> group(id).equals("Mining"));
        if (!enabled) return;
        if (!ids.isEmpty()) reserveGame(mc.getWindow().getGuiScaledWidth(), mc.getWindow().getGuiScaledHeight());
        // Drop only requests. Even when details are open a personal hunt excludes an old mining session.
        // A request for Starfall outside a hunt means its own HUD selector is set to Always.
        ids.removeIf(id -> !visible(id, activity) && (hunting || !id.equals("tracker.starfall")));
        if (ids.contains("mining.session")) {
            mergePowder = !pins.contains("mining.powder") && ids.remove("mining.powder");
            mergeFuel = !pins.contains("mining.fuel") && ids.remove("mining.fuel");
        }
        ids.sort(Comparator.comparingInt(HudFocus::order));
    }

    private static int order(String id) {
        if (id.equals("dungeon.map")) return 0;
        if (id.equals("dungeon.session")) return 1;
        if (group(id).equals(activity)) return 2;
        return pins.contains(id) ? 3 : 4;
    }

    static boolean visible(String id, String activity) {
        // Expand the activity the player is in. Waiting panels from other activities stay tucked away.
        if (pins.contains(id) || details() && group(id).equals(activity)) return true;
        return switch (id) {
            case "slayer.voidgloom", "dungeon.livid", "dungeon.bloodRoom", "dungeon.bloodSpawn", "goop.timer" -> true;
            case "slayer.profit" -> false;
            case "tracker.goopFarm" -> activity.equals("Goop") && !HudLayout.requested("goop.timer");
            case "dragon.bossdrops" -> activity.equals("Dragons") && !com.endsight.dragons.DragonTimer.activeFight();
            default -> group(id).equals(activity) || group(id).equals("Essentials");
        };
    }

    static int layoutMode() {
        return (enabled ? 1 : 0) | (details() ? 2 : 0) | (mergePowder ? 4 : 0) | (mergeFuel ? 8 : 0);
    }

    public static boolean revealing() { return held; }

    private static boolean previewing, previewDetails, previewFocus;
    public static boolean focused() { return previewing ? previewFocus : enabled; }
    static void preview(boolean focus, boolean details) {
        previewing = true;
        previewFocus = focus;
        previewDetails = !focus || details;
    }
    static void endPreview() { previewing = false; }
    public static boolean details() { return previewing ? previewDetails : !enabled || expanded || held; }

    // The vanilla reticle, action bar and hotbar must survive a crowded frame.
    private static final int[] reticle = {0,0,68,48}, hotbar = {0,0,192,66};
    private static final int[] sidebar = new int[4];
    private static Area.Sidebar measured;
    private static int sidebarWidth;
    static void reserveGame(int width, int height) {
        reticle[0]=width/2-34; reticle[1]=height/2-24;
        hotbar[0]=width/2-96; hotbar[1]=height-66;
        placed.add(reticle);
        placed.add(hotbar);
        // The map and its session used to fit each other but cover the scoreboard.
        // Reuse the existing sidebar snapshot so layout never reads player scores per frame.
        Minecraft mc=Minecraft.getInstance();
        if (mc==null || mc.level==null || mc.options.hideGui) return;
        Area.Sidebar board=Area.recentSidebar(mc);
        if (board.raw().isEmpty()) return;
        if (board!=measured) {
            measured=board;
            sidebarWidth=118;
            for (String line:board.raw()) sidebarWidth=Math.max(sidebarWidth,mc.font.width(line)+18);
        }
        int rows=Math.min(15,board.raw().size());
        sidebar[2]=Math.min(width/2,sidebarWidth);
        sidebar[0]=width-sidebar[2];
        sidebar[1]=height/2-rows*6-12;
        sidebar[3]=rows*9+16;
        placed.add(sidebar);
    }

    public static void frame(GuiGraphicsExtractor g, int x, int y, int w, int h) {
        if (opacity <= 0) return;
        Draw.roundedRect(g, x, y, w, h, 3, Draw.alpha(Theme.bg(), opacity / 100f));
        Draw.roundedRing(g, x, y, w, h, 3, Draw.alpha(Theme.muted(), opacity / 420f));
    }

    /** Single-line mechanic prompts keep a consistent inset without widening the reticle gap. */
    public static int[] cue(GuiGraphicsExtractor g, Font font, int x, int y,
                            String label, String value, int colour) {
        if (value.isEmpty()) return new int[]{0, 0};
        int width = font.width(value);
        if (!focused()) {
            if (g != null) g.text(font, value, x, y, colour, true);
            return new int[]{width, 9};
        }
        int w = width + 14 + (label.isEmpty() ? 0 : font.width(label) + 10);
        if (g != null) {
            frame(g, x, y, w, 19);
            if (!label.isEmpty()) Draw.text(g, font, label, x+7, y+5, TrackerHud.labelColour());
            Draw.textRight(g, font, value, x+w-7, y+5, colour);
        }
        return new int[]{w,19};
    }

    private static boolean fits(int x, int y, int w, int h, int sw, int sh) {
        if (x < 0 || x + w > sw || y < 0 || y + h > sh) return false;
        for (int i = 0; i < placed.size(); i++) {
            int[] r = placed.get(i);
            if (x < r[0] + r[2] + GAP && x + w + GAP > r[0] && y < r[1] + r[3] + GAP && y + h + GAP > r[1]) return false;
        }
        return true;
    }

    // Prefer the original anchor. Only try the edges of occupied rectangles when it collides.
    // A temporary collision must never rewrite the user's fractional coordinates.
    static int[] position(String id, int x, int y, int w, int h, int sw, int sh) {
        return position(id,x,y,w,h,sw,sh,pins);
    }

    static int[] position(String id, int x, int y, int w, int h, int sw, int sh, Set<String> pins) {
        if (id.equals("dungeon.session") && map != null && !pins.contains(id)) {
            x = Math.min(map[0], sw - w);
            y = map[1] + map[3] + GAP;
        }
        if (fits(x, y, w, h, sw, sh)) return new int[]{x,y,w,h};
        int best = Integer.MAX_VALUE, bx = 0, by = 0;
        int n = placed.size() * 2;
        for (int i = -1; i < n; i++) {
            int tx = i < 0 ? Math.clamp(x, 0, Math.max(0, sw-w)) : edge(i, 0, w);
            if (tx < 0 || tx + w > sw) continue;
            for (int j = -1; j < n; j++) {
                int ty = j < 0 ? Math.clamp(y, 0, Math.max(0, sh-h)) : edge(j, 1, h);
                int cost = Math.abs(x - tx) + Math.abs(y - ty);
                if (cost >= best || !fits(tx,ty,w,h,sw,sh)) continue;
                best = cost;
                bx = tx;
                by = ty;
            }
        }
        return best == Integer.MAX_VALUE ? null : new int[]{bx,by,w,h};
    }

    private static int edge(int i, int axis, int length) {
        int[] r = placed.get(i / 2);
        return r[axis] + ((i & 1) == 0 ? r[axis+2] + GAP : -length - GAP);
    }

    static void reserve(String id, int[] bounds) {
        if ("dungeon.map".equals(id)) map = bounds;
        placed.add(bounds);
    }
    static void clear() { placed.clear(); map = null; }
}
