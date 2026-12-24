package com.endsight.hud;

import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import net.fabricmc.fabric.api.client.screen.v1.ScreenEvents;
import net.minecraft.client.gui.screens.ChatScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import com.endsight.storage.Recipes;
import com.endsight.storage.StorageOverview;

/**
 * Where each HUD readout sits, and how to draw a sample of it.
 *
 * Replaces the four-corner Anchor choice every readout used to carry. Corners were fine
 * with one element and wrong with three: two things anchored to the same corner had to
 * know about each other to avoid overlapping, which is exactly the coupling a layout
 * system exists to remove.
 *
 * Positions are stored as a FRACTION of the screen, not pixels. A HUD placed at the
 * right-hand edge on a 1080p window should still be at the right-hand edge in a small
 * window or at a different GUI scale, and pixels do not survive either.
 *
 * Every element also registers how to draw a sample of itself. The placement screen uses
 * that rather than inventing its own preview, so what you drag is drawn by the same code
 * that draws it in game - a separate "preview" would drift from the real thing, and you
 * would be positioning something that no longer matches.
 */
public final class HudLayout {

    private HudLayout() {
    }

    /** Draws the element at a position and returns {width, height} actually used. */
    public interface Renderer {
        int[] draw(GuiGraphicsExtractor g, Font font, int x, int y, boolean sample);
    }

    private record Element(String id, String label, float defX, float defY, Renderer renderer) {
    }

    private static final Map<String, Element> ELEMENTS = new LinkedHashMap<>();
    private static final Map<String, float[]> POS = new LinkedHashMap<>();
    /** Size per element, 1 being drawn as designed; the wheel over one in the placement screen. */
    private static final Map<String, Float> SCALE = new LinkedHashMap<>();
    /** Where each element was last drawn, {x, y, w, h}, for anything that wants to be clicked. */
    private static final Map<String, int[]> BOUNDS = new LinkedHashMap<>();
    private static final Map<String, Screen> BOUNDS_SCREEN = new LinkedHashMap<>();
    private static final List<String> MENU_REQUESTS = new ArrayList<>();
    private static boolean drawingOverMenu;
    private static final List<String> pending = new ArrayList<>();
    private static boolean collecting;
    private static int mode = -1;

    public static boolean requested(String id) { return pending.contains(id); }

    public static void startFrame() {
        pending.clear();
        collecting = true;
    }

    private static boolean editing(Screen screen) {
        return screen instanceof HudPlacementScreen || screen instanceof com.endsight.ui.EndsightScreen
                || screen instanceof com.endsight.ui.DropdownScreen
                || screen instanceof com.endsight.ui.SettingsScreen || screen instanceof com.endsight.ui.ProfileScreen
                || screen instanceof com.endsight.storage.RecipeUsesScreen || screen instanceof com.endsight.ui.ControlSheet;
    }

    public static void finishFrame(GuiGraphicsExtractor g) {
        collecting = false;
        var mc = net.minecraft.client.Minecraft.getInstance();
        if (editing(mc.screen) || !com.endsight.Servers.active() || mc.options.hideGui || mc.player == null) {
            pending.clear();
            BOUNDS.clear();
            BOUNDS_SCREEN.clear();
            return;
        }
        if (!(mc.screen instanceof AbstractContainerScreen<?>)) present(g, mc.font);
    }

    private static void present(GuiGraphicsExtractor g, Font font) {
        var mc = net.minecraft.client.Minecraft.getInstance();
        try {
            HudFocus.begin(pending, mc);
            // Remeasure immediately on a detail/merge transition, not twice on every world frame.
            int next = HudFocus.layoutMode();
            if (next != mode) { mode = next; SIZES.clear(); }
            BOUNDS.keySet().removeIf(id -> !pending.contains(id));
            BOUNDS_SCREEN.keySet().removeIf(id -> !pending.contains(id));
            for (String id : pending) draw(id, g, font, false);
        } finally {
            pending.clear();
            HudFocus.clear();
        }
    }

    /** When each element last drew for real, so Edit HUD can show only what is up right now. */
    private static final Map<String, Long> LIVE = new java.util.HashMap<>();
    /**
     * Each readout's size as its last real draw returned it. A readout used to be built twice
     * a frame: once with no graphics only to learn its size for placement, then again to draw.
     * Its size changes only when its text does, so last frame's size places it; a change shows
     * up one frame later, which is too short to see. A readout with no size yet, or one that
     * was empty, is still measured first, so nothing appears in the wrong place.
     */
    private static final Map<String, int[]> SIZES = new java.util.HashMap<>();

    /** Whether the element drew live (not as a sample) within the last {@code ms}. */
    public static boolean liveWithin(String id, long ms) {
        Long t = LIVE.get(id);
        return t != null && System.currentTimeMillis() - t < ms;
    }

    public static void init() {
        ScreenEvents.AFTER_INIT.register((mc, screen, width, height) -> {
            if (!(screen instanceof AbstractContainerScreen<?>)) return;
            ScreenEvents.afterExtract(screen).register((s, g, mx, my, delta) -> {
                List<String> requested = List.copyOf(MENU_REQUESTS);
                MENU_REQUESTS.clear();
                if (mc.screen != s) return;
                List<String> stale = BOUNDS_SCREEN.entrySet().stream()
                        .filter(e -> e.getValue() == s && !requested.contains(e.getKey()))
                        .map(Map.Entry::getKey).toList();
                for (String id : stale) { BOUNDS.remove(id); BOUNDS_SCREEN.remove(id); }
                drawingOverMenu = true;
                try {
                    // Inventory contents and native tooltips have already been extracted.
                    // Keep the menu HUD on its own layer; slot/recipe guards still apply.
                    if (!requested.isEmpty()) g.nextStratum();
                    pending.clear();
                    pending.addAll(requested);
                    present(g, mc.font);
                } finally { drawingOverMenu = false; }
            });
            ScreenEvents.remove(screen).register(s -> MENU_REQUESTS.clear());
        });
    }

    public static int[] bounds(String id) {
        var mc = net.minecraft.client.Minecraft.getInstance();
        // Opening chat must not reuse hit boxes drawn in the world or another menu.
        // The next HUD frame records its actual screen before any control is clickable.
        if (BOUNDS_SCREEN.get(id) != mc.screen) return null;
        int[] b = BOUNDS.get(id);
        if (b != null && mc.screen instanceof AbstractContainerScreen<?>
                && Recipes.overlayOccludes(b[0], b[1], b[2], b[3])) return null;
        return b;
    }

    /** Ordinary chat and inventories expose a cursor for the HUD's small controls. */
    public static boolean interactiveScreen(Screen screen) {
        // Pinned roll details own their clicks, including the area outside the box
        // that dismisses them. A tracker behind that overlay must not steal a click.
        return screen instanceof AbstractContainerScreen<?>
                || screen instanceof ChatScreen && !(screen instanceof com.endsight.qol.LootRollDetailsScreen);
    }
    public static final float MIN_SCALE = 0.5f, MAX_SCALE = 2f;

    public static float scale(String id) {
        return SCALE.getOrDefault(id, 1f);
    }

    public static void setScale(String id, float s) {
        s = Math.round(Math.max(MIN_SCALE, Math.min(MAX_SCALE, s)) * 20) / 20f;
        if (Math.abs(s - 1f) < 0.01f) SCALE.remove(id);
        else SCALE.put(id, s);
    }

    /**
     * Draw an element where it lives, at its size.
     *
     * The one place every readout goes through, so scale and side are decided once:
     * measured first (a null target draws nothing), placed by its scaled size, then
     * drawn under a transform so the element itself never knows it is not 1:1. Before
     * the draw, {@link Readout#mirror} is set for whichever half of the screen the
     * element sits in, so its accent tick lands on the outside edge.
     */
    public static void draw(String id, GuiGraphicsExtractor g, Font font, boolean sample) {
        draw(id, g, font, sample, false);
    }

    /**
     * @param overMenus allow a window-specific readout inside its native menu.
     *                  Ordinary trackers render around inventories, avoiding their
     *                  slots and recipe panes so invisible controls cannot steal clicks.
     */
    public static void draw(String id, GuiGraphicsExtractor g, Font font, boolean sample, boolean overMenus) {
        // Every readout and tracker card funnels through here, so one gate darkens them
        // all off Dragsim. The placement-screen sample is exempt: it only shows inside the
        // menu, which is itself gated, and the game tests render through it.
        if (!sample && !com.endsight.Servers.active()) return;
        Element e = ELEMENTS.get(id);
        if (e == null) return;
        var mc = net.minecraft.client.Minecraft.getInstance();
        if (!sample && editing(mc.screen)) return;
        if (!sample && !overMenus && mc.screen instanceof AbstractContainerScreen<?> && !drawingOverMenu) {
            // Render after inventory blur, but before recipe panes. Only HUDs
            // whose own module called draw this frame are eligible, preserving their
            // active/paused visibility rules instead of displaying every sample.
            if (!MENU_REQUESTS.contains(id)) MENU_REQUESTS.add(id);
            return;
        }
        if (collecting && !drawingOverMenu && !sample && !overMenus) {
            if (!pending.contains(id)) pending.add(id);
            return;
        }
        int sw = mc.getWindow().getGuiScaledWidth(), sh = mc.getWindow().getGuiScaledHeight();
        float s = scale(id);
        boolean focus = HudFocus.enabled && !sample && !overMenus;
        int[] size = sample || !liveWithin(id, 300) ? null : SIZES.get(id);
        if (size == null || size[0] <= 0 || size[1] <= 0) size = e.renderer().draw(null, font, 0, 0, sample);
        int w = Math.round(size[0] * s), h = Math.round(size[1] * s);
        if (w <= 0 || h <= 0) { BOUNDS.remove(id); BOUNDS_SCREEN.remove(id); return; }
        int x = x(id, w, sw), y = y(id, h, sh);
        if (focus) {
            int[] fit = HudFocus.position(id, x, y, w, h, sw, sh);
            if (fit != null) { x = fit[0]; y = fit[1]; }
            else if (!HudFocus.pins.contains(id) && !HudFocus.group(id).equals(HudFocus.current())
                    && !id.startsWith("dungeon.") && !id.equals("slayer.voidgloom") && !id.equals("goop.timer")) {
                BOUNDS.remove(id); BOUNDS_SCREEN.remove(id);
                return;
            }
        }
        if (!sample && !overMenus && mc.screen instanceof AbstractContainerScreen<?> container
                && (StorageOverview.active(container) || Recipes.overlayOccludes(x, y, w, h)
                || (x < container.leftPos + container.imageWidth && x + w > container.leftPos
                && y < container.topPos + container.imageHeight && y + h > container.topPos))) {
            BOUNDS.remove(id);
            BOUNDS_SCREEN.remove(id);
            return;
        }
        Readout.mirror = x + w / 2 > sw / 2;
        int[] bounds = BOUNDS.get(id);
        if (bounds == null) BOUNDS.put(id, new int[]{x, y, w, h});
        else { bounds[0] = x; bounds[1] = y; bounds[2] = w; bounds[3] = h; }
        if (focus) HudFocus.reserve(id, BOUNDS.get(id));
        BOUNDS_SCREEN.put(id, mc.screen);
        if (!sample) LIVE.put(id, System.currentTimeMillis());
        int[] drawn;
        if (Math.abs(s - 1f) < 0.01f) {
            // As designed: drawn straight at its place, the way every readout always was.
            drawn = e.renderer().draw(g, font, x, y, sample);
        } else {
            var pose = g.pose();
            pose.pushMatrix();
            pose.translate((float) x, (float) y);
            pose.scale(s, s);
            drawn = e.renderer().draw(g, font, 0, 0, sample);
            pose.popMatrix();
        }
        if (!sample && drawn != null) {
            SIZES.put(id, drawn);
            bounds = BOUNDS.get(id);
            bounds[2] = Math.round(drawn[0]*s);
            bounds[3] = Math.round(drawn[1]*s);
        }
        Readout.mirror = false;
    }

    /** Scaled size of an element, for hit-testing in the placement screen. */
    public static int[] size(String id, Font font) {
        Element e = ELEMENTS.get(id);
        if (e == null) return new int[]{8, 8};
        float s = scale(id);
        int[] size = e.renderer().draw(null, font, 0, 0, true);
        return new int[]{Math.max(8, Math.round(size[0] * s)), Math.max(8, Math.round(size[1] * s))};
    }

    /**
     * @param defX 0 is the left edge, 1 the right; the element's own width is kept on
     *             screen when it is resolved, so 1 means "flush right" rather than
     *             "starting off the edge".
     */
    public static void register(String id, String label, float defX, float defY, Renderer r) {
        ELEMENTS.put(id, new Element(id, label, defX, defY, r));
    }

    public static List<String> ids() {
        return new ArrayList<>(ELEMENTS.keySet());
    }

    public static String label(String id) {
        Element e = ELEMENTS.get(id);
        return e == null ? id : e.label();
    }

    public static Renderer renderer(String id) {
        Element e = ELEMENTS.get(id);
        return e == null ? null : e.renderer();
    }

    // ── position ──────────────────────────────────────────────────────────────

    static float[] defaults(String id) {
        Element e = ELEMENTS.get(id);
        return new float[]{e.defX(), e.defY()};
    }

    private static float[] fractions(String id) {
        float[] f = POS.get(id);
        if (f != null) return f;
        Element e = ELEMENTS.get(id);
        return e == null ? new float[]{0, 0} : new float[]{e.defX(), e.defY()};
    }

    /**
     * Top-left corner in pixels, clamped so the element cannot be dragged off screen.
     *
     * The clamp is applied on resolve rather than on drag: a window resize can strand an
     * element outside the viewport without anyone touching it, and a readout you cannot
     * see is indistinguishable from a broken one.
     */
    public static int x(String id, int w, int sw) {
        int px = Math.round(fractions(id)[0] * Math.max(0, sw - w));
        return Math.max(0, Math.min(Math.max(0, sw - w), px));
    }

    public static int y(String id, int h, int sh) {
        int py = Math.round(fractions(id)[1] * Math.max(0, sh - h));
        return Math.max(0, Math.min(Math.max(0, sh - h), py));
    }

    public static void setPixels(String id, int px, int py, int w, int h, int sw, int sh) {
        float fx = sw - w <= 0 ? 0 : px / (float) (sw - w);
        float fy = sh - h <= 0 ? 0 : py / (float) (sh - h);
        POS.put(id, new float[]{clamp01(fx), clamp01(fy)});
    }

    public static void reset(String id) {
        POS.remove(id);
        SCALE.remove(id);
    }

    // ── persistence, driven by Config ─────────────────────────────────────────

    public static float[] saved(String id) {
        return POS.get(id);
    }

    public static void restore(String id, float fx, float fy) {
        POS.put(id, new float[]{clamp01(fx), clamp01(fy)});
    }

    public static Map<String, Float> scales() {
        return Map.copyOf(SCALE);
    }

    private static float clamp01(float v) {
        return Math.max(0f, Math.min(1f, v));
    }
}
