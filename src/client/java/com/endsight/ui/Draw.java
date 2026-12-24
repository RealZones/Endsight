package com.endsight.ui;

import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.Font;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.locale.Language;
import net.minecraft.network.chat.FormattedText;
import net.minecraft.resources.Identifier;
import net.minecraft.util.FormattedCharSequence;

import java.util.HashMap;
import java.util.Map;

/**
 * Surfaces are built from fill and text to avoid a custom rendering pipeline.
 * Rounded corners stay banded fills; the settings icon alone uses the game's
 * built-in texture pipeline so it stays readable with any font pack.
 */
public final class Draw {

    private static final Identifier SETTINGS_ICON = Identifier.fromNamespaceAndPath(
            "endsight", "textures/gui/settings.png");

    private Draw() {
    }

    private static final int[][] CAP_INSETS = new int[65][];
    static {
        for (int r = 0; r < CAP_INSETS.length; r++) {
            CAP_INSETS[r] = new int[r];
            for (int i = 0; i < r; i++) CAP_INSETS[r][i] = computeInset(r, i);
        }
    }

    private static int computeInset(int r, int row) {
        double dy = r - row - 0.5;
        return (int) Math.round(r - Math.sqrt(Math.max(0, (double) r * r - dy * dy)));
    }

    static int capInset(int r, int row) {
        // Geometry depends only on radius, never palette, scale or position. Bound
        // the cache and retain the exact arithmetic for unusual larger radii.
        return r < CAP_INSETS.length ? CAP_INSETS[r][row] : computeInset(r, row);
    }

    public static void rect(GuiGraphicsExtractor g, int x, int y, int w, int h, int color) {
        if (w <= 0 || h <= 0) return;
        g.fill(x, y, x + w, y + h, color);
    }

    /**
     * A rounded rectangle drawn as one body plus two banded caps.
     */
    public static void roundedRect(GuiGraphicsExtractor g, int x, int y, int w, int h,
                                   int radius, int color) {
        if (w <= 0 || h <= 0) return;

        int r = Math.min(radius, Math.min(w, h) / 2);

        if (r <= 0) {
            rect(g, x, y, w, h, color);
            return;
        }

        ShapeRenderState.submit(g, ShapeRenderState.Kind.ROUNDED, x, y, w, h, r, 15, color);
    }

    /**
     * A rounded rectangle with per-corner control.
     */
    public static void roundedRect(GuiGraphicsExtractor g, int x, int y, int w, int h,
                                   int radius, int color,
                                   boolean tl, boolean tr, boolean bl, boolean br) {
        if (w <= 0 || h <= 0) return;

        int r = Math.min(radius, Math.min(w, h) / 2);

        if (r <= 0 || (!tl && !tr && !bl && !br)) {
            rect(g, x, y, w, h, color);
            return;
        }

        int corners = (tl ? 1 : 0) | (tr ? 2 : 0) | (bl ? 4 : 0) | (br ? 8 : 0);
        ShapeRenderState.submit(g, ShapeRenderState.Kind.ROUNDED, x, y, w, h, r, corners, color);
    }

    /**
     * The ring only, with nothing painted inside it.
     *
     * roundedOutline cannot do this: it fills the whole shape in the border colour and then
     * paints a smaller one over the middle, which works only while that inner colour is
     * opaque. Hand it a transparent fill and the border colour stays covering everything -
     * which is exactly how a glass inventory at zero opacity still arrived as a solid sheet,
     * and why its opacity slider appeared to do nothing: it was only ever setting the alpha
     * of the part you could not see.
     *
     * Same cap arithmetic as roundedRect, so a ring and a filled shape of the same radius
     * agree on where the curve is.
     */
    public static void roundedRing(GuiGraphicsExtractor g, int x, int y, int w, int h,
                                   int radius, int color) {
        if (w <= 1 || h <= 1) return;
        int r = Math.min(radius, Math.min(w, h) / 2);

        if (r >= 0) {
            ShapeRenderState.submit(g, ShapeRenderState.Kind.RING, x, y, w, h, r, 15, color);
            return;
        }

        rect(g, x + r, y, w - 2 * r, 1, color);
        rect(g, x + r, y + h - 1, w - 2 * r, 1, color);
        rect(g, x, y + r, 1, h - 2 * r, color);
        rect(g, x + w - 1, y + r, 1, h - 2 * r, color);

        for (int i = 0; i < r; i++) {
            int inset = capInset(r, i);
            rect(g, x + inset, y + i, 1, 1, color);
            rect(g, x + w - inset - 1, y + i, 1, 1, color);
            rect(g, x + inset, y + h - i - 1, 1, 1, color);
            rect(g, x + w - inset - 1, y + h - i - 1, 1, 1, color);
        }
    }

    /** Four strips with the corner pixels absent, submitted as one GUI element. */
    public static void frame(GuiGraphicsExtractor g, int x, int y, int w, int h, int colour) {
        ShapeRenderState.submit(g, ShapeRenderState.Kind.FRAME, x, y, w, h, 0, 0, colour);
    }

    public static void corners(GuiGraphicsExtractor g, int x, int y, int w, int h, int length, int colour) {
        ShapeRenderState.submit(g, ShapeRenderState.Kind.CORNERS, x, y, w, h, length, 0, colour);
    }

    public static void badge(GuiGraphicsExtractor g, int x, int y, int size, int colour) {
        ShapeRenderState.submit(g, ShapeRenderState.Kind.BADGE, x, y, size, size, 0, 0, colour);
    }

    /** A fixed-size texture keeps the gear legible regardless of the active font pack. */
    public static void gearIcon(GuiGraphicsExtractor g, Font font, int cx, int cy, int color) {
        g.blit(RenderPipelines.GUI_TEXTURED, SETTINGS_ICON, cx - 8, cy - 8,
                0f, 0f, 16, 16, 32, 32, 32, 32, color);
    }

    /**
     * Rounded outline, drawn as a filled shape with a smaller one punched into it.
     */
    public static void roundedOutline(GuiGraphicsExtractor g, int x, int y, int w, int h,
                                      int radius, int border, int fill) {
        roundedRect(g, x, y, w, h, radius, border);
        roundedRect(
                g,
                x + 1,
                y + 1,
                w - 2,
                h - 2,
                Math.max(0, radius - 1),
                fill
        );
    }

    /**
     * A pane of glass: a see-through fill with a faint rim and a lighter line along the
     * top. The rim is what makes a translucent box read as glass rather than as a box
     * nobody filled in; the top line is the light catching its edge. Both are the text
     * colour at low alpha, so they follow the palette - pale on dark, dark on pale.
     */
    public static void glass(GuiGraphicsExtractor g, int x, int y, int w, int h, int radius) {
        if (w <= 2 || h <= 2) return;
        roundedOutline(g, x, y, w, h, radius, alpha(Theme.text(), 0.14f), alpha(Theme.bg(), 0.5f));
        rect(g, x + radius, y + 1, w - radius * 2, 1, alpha(Theme.text(), 0.10f));
    }

    /** A pane inside a pane: no darker, just a rim and a breath of light. */
    public static void glassInner(GuiGraphicsExtractor g, int x, int y, int w, int h, int radius) {
        if (w <= 2 || h <= 2) return;
        roundedOutline(g, x, y, w, h, radius, alpha(Theme.text(), 0.10f), alpha(Theme.text(), 0.04f));
    }

    /** Blend two ARGB colours. t=0 gives a, t=1 gives b. */
    public static int lerp(int a, int b, float t) {
        t = Math.max(0f, Math.min(1f, t));

        int aa = (a >>> 24) & 0xFF;
        int ar = (a >> 16) & 0xFF;
        int ag = (a >> 8) & 0xFF;
        int ab = a & 0xFF;

        int ba = (b >>> 24) & 0xFF;
        int br = (b >> 16) & 0xFF;
        int bg = (b >> 8) & 0xFF;
        int bb = b & 0xFF;

        int na = (int) (aa + (ba - aa) * t);
        int nr = (int) (ar + (br - ar) * t);
        int ng = (int) (ag + (bg - ag) * t);
        int nb = (int) (ab + (bb - ab) * t);

        return (na << 24) | (nr << 16) | (ng << 8) | nb;
    }

    /** Same colour at a different opacity, for glows and pressed states. */
    public static int alpha(int color, float a) {
        int na = (int) (
                Math.max(0f, Math.min(1f, a)) * 255
        );

        return (na << 24) | (color & 0x00FFFFFF);
    }

    private static final int ORDERED_MAX = 4096;
    private static final Map<String, FormattedCharSequence> ordered = new HashMap<>();
    private static Language orderedIn;

    /**
     * A string in display order, worked out once.
     *
     * g.text with a String runs ICU's bidirectional pass on every call, for English text,
     * every frame. A profile of the menu had that as a quarter of everything allocated while
     * drawing, and every HUD line was paying it too. The result only depends on the string
     * and the language, so it is kept; the cache is emptied when full, since HUD numbers never repeat
     * and an eviction order is not worth keeping for them.
     */
    private static FormattedCharSequence ordered(String s) {
        Language language = Language.getInstance();
        if (language != orderedIn) {
            ordered.clear();
            orderedIn = language;
        }
        FormattedCharSequence line = ordered.get(s);
        if (line == null) {
            if (ordered.size() >= ORDERED_MAX) ordered.clear();
            line = language.getVisualOrder(FormattedText.of(s));
            ordered.put(s, line);
        }
        return line;
    }

    public static void text(GuiGraphicsExtractor g, Font font, String s,
                            int x, int y, int color) {
        g.text(font, ordered(s), x, y, color);
    }

    public static void textRight(GuiGraphicsExtractor g, Font font, String s,
                                 int right, int y, int color) {
        g.text(font, ordered(s), right - font.width(s), y, color);
    }

    public static void textCentered(GuiGraphicsExtractor g, Font font, String s,
                                    int cx, int y, int color) {
        g.text(font, ordered(s), cx - font.width(s) / 2, y, color);
    }

    /**
     * Cut to fit, with an ellipsis when it does not.
     */
    public static String fit(Font font, String s, int maxWidth) {
        if (font.width(s) <= maxWidth) return s;

        String ellipsis = "...";
        int room = maxWidth - font.width(ellipsis);

        if (room <= 0) return ellipsis;

        // One pass. Measuring a growing copy per character was quadratic, on every cut
        // label, every frame.
        return font.plainSubstrByWidth(s, room) + ellipsis;
    }

    /**
     * Break text onto at most {@code maxLines}, ellipsising only the last one.
     */
    public static java.util.List<String> wrap(Font font, String s,
                                              int maxWidth, int maxLines) {
        java.util.List<String> out = new java.util.ArrayList<>();

        // A line break in the text is a line break here. It used to reach the font as a
        // character, which drew the little "LF" box in the middle of the Powder page.
        if (s.indexOf('\n') >= 0) {
            for (String part : s.split("\n")) {
                if (out.size() < maxLines) out.addAll(wrap(font, part, maxWidth, maxLines - out.size()));
            }
            return out;
        }

        StringBuilder line = new StringBuilder();

        for (String word : s.split(" ")) {
            String candidate = line.isEmpty()
                    ? word
                    : line + " " + word;

            if (font.width(candidate) <= maxWidth) {
                line.setLength(0);
                line.append(candidate);
                continue;
            }

            if (!line.isEmpty()) {
                out.add(line.toString());
            }

            line.setLength(0);
            line.append(word);

            if (out.size() == maxLines - 1) break;
        }

        if (out.size() < maxLines && !line.isEmpty()) {
            out.add(line.toString());
        }

        if (out.isEmpty()) {
            return java.util.List.of(fit(font, s, maxWidth));
        }

        int last = out.size() - 1;
        int consumed = 0;

        for (String l : out) {
            consumed += l.length() + 1;
        }

        if (consumed < s.length()) {
            out.set(
                    last,
                    fit(font, out.get(last) + " ...", maxWidth)
            );
        }

        return out;
    }

    /** A soft edge under a header or over a scroll boundary. */
    public static void fadeDown(GuiGraphicsExtractor g, int x, int y,
                                int w, int h, int color) {
        for (int i = 0; i < h; i++) {
            float t = 1f - (float) i / h;

            g.fill(
                    x,
                    y + i,
                    x + w,
                    y + i + 1,
                    alpha(color, t * 0.5f)
            );
        }
    }

    /**
     * The on/off switch, 20 by 10 everywhere: a tinted track with a small knob in the theme
     * colour, and eight sparks off the knob when it flips. The module rows and the settings
     * pages once each drew their own, so the same control looked different depending on where
     * you met it; merging them had dropped the sparks, which only the Playing page drew.
     *
     * Off keeps a muted knob, not a dim one: on the menu's dark background a dim knob all but
     * disappears, and a switch nobody can see does not say it is off.
     *
     * @param sparks false for the second copy of a switch that is on screen twice, so only the
     *               one that was clicked goes off
     */
    public static void toggle(GuiGraphicsExtractor g, int x, int y, Anim state, boolean sparks) {
        float t = state.value();
        roundedRect(g, x, y, 20, 10, 3, alpha(lerp(Theme.dim(), Theme.accent(), t), .32f));
        roundedRect(g, x + 2 + Math.round(10 * t), y + 2, 6, 6, 1, lerp(Theme.muted(), Theme.accent(), t));
        if (sparks) Starlight.burst(g, x + (state.flippedOn() ? 15 : 5), y + 5, state.flipAge(), Theme.accent());
    }

    public static void toggle(GuiGraphicsExtractor g, int x, int y, Anim state) {
        toggle(g, x, y, state, true);
    }

    /**
     * A vertical scrollbar, 3 wide, shared by the browser and /pv. They had one each: /pv's
     * was 2 wide in the accent, the browser's 3 wide in the line colour, on panels that are
     * meant to read as one product. {@code hot} is 0..1, hovered or dragged.
     *
     * @return the thumb's top, so a drag can grab it where it was clicked
     */
    public static int scrollbar(GuiGraphicsExtractor g, int x, int top, int track, int max, float scroll, float hot) {
        int thumb = scrollThumb(track, max);
        int y = top + Math.round((track - thumb) * Math.max(0f, Math.min(1f, scroll / Math.max(1, max))));
        if (g != null) {
            roundedRect(g, x, top, 3, track, 1, Theme.hair());
            roundedRect(g, x, y, 3, thumb, 1, lerp(Theme.line(), Theme.muted(), hot));
        }
        return y;
    }

    public static int scrollThumb(int track, int max) {
        return Math.min(track, Math.max(20, track * track / Math.max(1, track + max)));
    }

    /** The scroll a thumb grabbed {@code grab} units below its top lands on with the cursor at {@code my}. */
    public static int scrollFromThumb(int top, int track, int max, int my, int grab) {
        int room = Math.max(1, track - scrollThumb(track, max));
        return Math.max(0, Math.min(max, Math.round((my - grab - top) * max / (float) room)));
    }

    /**
     * A text cursor that holds still while you type and only blinks once you stop. There were
     * four, each with its own period, none of which reset on a keystroke, so the cursor could
     * be off at the very moment a letter appeared beside it. Watches the text and the
     * position itself, so no input handler has to remember to poke it.
     */
    public static final class Caret {
        private String text;
        private int pos = -1;
        private long at;

        public boolean on(String value, int cursor) {
            long now = System.currentTimeMillis();
            if (!value.equals(text) || cursor != pos) {
                text = value;
                pos = cursor;
                at = now;
            }
            long t = now - at;
            return t < 500 || ((t - 500) / 530) % 2 == 1;
        }
    }
}
