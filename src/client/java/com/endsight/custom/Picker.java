package com.endsight.custom;

import com.endsight.ui.Anim;
import com.endsight.ui.Draw;
import com.endsight.ui.Setting;
import com.endsight.ui.Theme;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.util.Mth;

import java.util.function.IntConsumer;
import java.util.function.IntSupplier;

/**
 * The colour picker the customizer shares between dye and glint: a
 * saturation/value square, a hue bar, a hex field, sixteen presets and Chroma.
 *
 * Its own class rather than ui.ColorPicker, which is the older settings-page picker and
 * is anchored to a settings row. The maths is the same: hue, saturation and value are
 * held here rather than read back from the colour, because a grey has no hue and
 * dragging through black would otherwise snap the hue bar to red.
 *
 * The square is one vertical gradient per pixel column - value scales RGB linearly, so a
 * linear top-to-bottom gradient is exact - and the bar is six gradients between the hue
 * corners, so the whole thing is ~120 fills in two strata.
 */
final class Picker {

    static final int SQ = 112, SQ_H = 84, BAR = 9;
    static final int RIGHT = SQ + 8 + BAR + 12;
    static final int W = RIGHT + 8 * 15 - 3, H = SQ_H;

    static final int[] PRESETS = {
            0xFF5555, 0xFFAA00, 0xFFFF55, 0x55FF55, 0x55FFFF, 0x5599FF, 0xFF55FF, 0xFFFFFF,
            0xAA0000, 0x8B4513, 0x2E8B57, 0x00AAAA, 0x1E3A8A, 0x6A0DAD, 0x1C1C1C, 0x808080};
    private static final int[] HUE_STOPS = {0xFF0000, 0xFFFF00, 0x00FF00, 0x00FFFF, 0x0000FF, 0xFF00FF, 0xFF0000};

    private IntSupplier get = () -> 0xFFFFFFFF;
    private IntConsumer set = v -> { };
    private float hue, sat = 1, val = 1;
    private int drag;            // 0 none, 1 square, 2 bar
    boolean typing;
    private String hex = "";
    private final Draw.Caret caret = new Draw.Caret();
    private final Anim knobX = new Anim(), knobY = new Anim(), barY = new Anim();
    private final Anim[] presetHot = new Anim[PRESETS.length];
    private final Anim chromaHot = new Anim();
    private int x, y;

    Picker() {
        for (int i = 0; i < presetHot.length; i++) presetHot[i] = new Anim();
    }

    /** Point the picker at a colour. A value of null on the other side is shown as white. */
    void bind(IntSupplier get, IntConsumer set) {
        this.get = get;
        this.set = set;
        typing = false;
        drag = 0;
        int v = get.getAsInt();
        if (v != Setting.Color.CHROMA) {
            float[] h = hsv(v);
            hue = h[0];
            sat = h[1];
            val = h[2];
        }
    }

    boolean dragging() {
        return drag != 0;
    }

    void at(int x, int y) {
        this.x = x;
        this.y = y;
    }

    // ── drawing ──────────────────────────────────────────────────────────────

    void draw(GuiGraphicsExtractor g, Font font, int mx, int my, float enabled) {
        int value = get.getAsInt();
        boolean chroma = value == Setting.Color.CHROMA;
        if (chroma) hue = ((System.currentTimeMillis() % 4000) / 4000f);

        // the square
        g.nextStratum();
        for (int cx = 0; cx < SQ; cx++) {
            int top = 0xFF000000 | Mth.hsvToRgb(hue, cx / (float) (SQ - 1), 1f);
            g.fillGradient(x + cx, y, x + cx + 1, y + SQ_H, top, 0xFF000000);
        }
        Draw.roundedRing(g, x - 1, y - 1, SQ + 2, SQ_H + 2, 3, Draw.alpha(Theme.text(), .16f));
        // the hue bar, six gradients between the corners of the wheel
        int bx = x + SQ + 8;
        for (int i = 0; i < 6; i++) {
            int y0 = y + Math.round(i * SQ_H / 6f), y1 = y + Math.round((i + 1) * SQ_H / 6f);
            g.fillGradient(bx, y0, bx + BAR, y1, 0xFF000000 | HUE_STOPS[i], 0xFF000000 | HUE_STOPS[i + 1]);
        }
        Draw.roundedRing(g, bx - 1, y - 1, BAR + 2, SQ_H + 2, 3, Draw.alpha(Theme.text(), .16f));

        g.nextStratum();
        if (!chroma) {
            // The knob glides after a preset click or a typed hex, and follows the mouse
            // exactly while dragging, so it never trails behind your hand.
            float kx = x + sat * (SQ - 1), ky = y + (1f - val) * (SQ_H - 1);
            if (drag == 1) { knobX.set(kx); knobY.set(ky); }
            int px = Math.round(knobX.glide(kx, 180)), py = Math.round(knobY.glide(ky, 180));
            Draw.roundedRect(g, px - 5, py - 5, 11, 11, 5, 0xFF000000 | 0x111111);
            Draw.roundedRect(g, px - 4, py - 4, 9, 9, 4, 0xFFFFFFFF);
            Draw.roundedRect(g, px - 3, py - 3, 7, 7, 3, 0xFF000000 | Mth.hsvToRgb(hue, sat, val));
        }
        float hy = y + hue * (SQ_H - 1);
        if (drag == 2 || chroma) barY.set(hy);
        int hyi = Math.round(barY.glide(hy, 180));
        Draw.roundedRect(g, bx - 2, hyi - 2, BAR + 4, 5, 2, 0xFF111111);
        Draw.roundedRect(g, bx - 1, hyi - 1, BAR + 2, 3, 1, 0xFFFFFFFF);

        // right side: hex, presets, chroma
        int rx = x + RIGHT;
        int fw = 8 * 15 - 3;
        boolean fieldHot = in(rx, y, fw, 18, mx, my);
        Draw.roundedRect(g, rx, y, fw, 18, 5, typing ? Theme.input() : fieldHot ? Theme.hover() : Theme.input());
        if (typing) Draw.roundedRing(g, rx, y, fw, 18, 5, Theme.accent());
        int live = chroma ? Customize.chromaNow() : value;
        Draw.roundedRect(g, rx + 4, y + 4, 10, 10, 3, 0xFF000000 | live);
        String text = typing ? "#" + hex + (caret.on(hex, hex.length()) ? "_" : "")
                : chroma ? "Chroma" : String.format("#%06X", value & 0xFFFFFF);
        Draw.text(g, font, text, rx + 19, y + 5, typing ? Theme.text() : Theme.muted());

        for (int i = 0; i < PRESETS.length; i++) {
            int sx = rx + (i % 8) * 15, sy = y + 26 + (i / 8) * 15;
            boolean hot = in(sx - 1, sy - 1, 14, 14, mx, my);
            float t = presetHot[i].to(hot ? 1 : 0, Theme.EASE_FAST);
            boolean picked = !chroma && (value & 0xFFFFFF) == PRESETS[i];
            int grow = Math.round(t * 1.5f);
            if (picked) Draw.roundedRing(g, sx - 2, sy - 2, 16, 16, 5, Theme.text());
            Draw.roundedRect(g, sx - grow, sy - grow, 12 + grow * 2, 12 + grow * 2, 4, 0xFF000000 | PRESETS[i]);
            if (PRESETS[i] == 0x1C1C1C || PRESETS[i] == 0xFFFFFF)
                Draw.roundedRing(g, sx - grow, sy - grow, 12 + grow * 2, 12 + grow * 2, 4, Draw.alpha(Theme.text(), .2f));
        }

        int cy = y + SQ_H - 18;
        boolean hot = in(rx, cy, fw, 18, mx, my);
        float t = chromaHot.to(hot ? 1 : 0, Theme.EASE_FAST);
        if (chroma) {
            // A moving rainbow band, so the chip shows what it does rather than saying it.
            for (int i = 0; i < fw; i += 2) {
                int c = FormatCodes.wave(i / 4, System.currentTimeMillis());
                Draw.rect(g, rx + i, cy + 1, Math.min(2, fw - i), 16, 0xFF000000 | c);
            }
            Draw.roundedRing(g, rx, cy, fw, 18, 5, Draw.alpha(Theme.bg(), .6f));
            // Dark text on a rainbow vanished over the blue third; a dark pill keeps it legible.
            int lw = font.width("Chroma") + 10;
            Draw.roundedRect(g, rx + (fw - lw) / 2, cy + 3, lw, 12, 6, Draw.alpha(0xFF000000, .55f));
            Draw.textCentered(g, font, "Chroma", rx + fw / 2, cy + 5, 0xFFFFFFFF);
        } else {
            Draw.roundedRect(g, rx, cy, fw, 18, 5, Draw.lerp(Theme.surface(), Theme.hover(), t));
            Draw.textCentered(g, font, "Chroma", rx + fw / 2, cy + 5, Draw.lerp(Theme.muted(), Theme.text(), t));
        }
        if (enabled < 1f) {
            Draw.roundedRect(g, x - 3, y - 3, W + 6, H + 6, 6, Draw.alpha(Theme.bg(), (1f - enabled) * .7f));
        }
    }

    // ── input ────────────────────────────────────────────────────────────────

    boolean contains(int mx, int my) {
        return in(x - 3, y - 3, W + 6, H + 6, mx, my);
    }

    boolean click(int mx, int my) {
        if (!contains(mx, my)) {
            typing = false;
            return false;
        }
        int rx = x + RIGHT, fw = 8 * 15 - 3;
        typing = false;
        if (in(x, y, SQ, SQ_H, mx, my)) {
            if (get.getAsInt() == Setting.Color.CHROMA) { sat = Math.max(sat, .6f); val = Math.max(val, .8f); }
            drag = 1;
            drag(mx, my);
        } else if (in(x + SQ + 6, y - 2, BAR + 4, SQ_H + 4, mx, my)) {
            drag = 2;
            drag(mx, my);
        } else if (in(rx, y, fw, 18, mx, my)) {
            typing = true;
            hex = "";
        } else if (in(rx, y + SQ_H - 18, fw, 18, mx, my)) {
            if (get.getAsInt() == Setting.Color.CHROMA) write();
            else set.accept(Setting.Color.CHROMA);
        } else {
            for (int i = 0; i < PRESETS.length; i++) {
                if (in(rx + (i % 8) * 15 - 1, y + 26 + (i / 8) * 15 - 1, 14, 14, mx, my)) {
                    apply(0xFF000000 | PRESETS[i]);
                    break;
                }
            }
        }
        return true;
    }

    boolean drag(int mx, int my) {
        if (drag == 0) return false;
        if (drag == 1) {
            sat = clamp((mx - x) / (float) (SQ - 1));
            val = 1f - clamp((my - y) / (float) (SQ_H - 1));
        } else {
            hue = clamp((my - y) / (float) (SQ_H - 1));
            if (hue >= 1f) hue = 0.9999f;
        }
        write();
        return true;
    }

    void release() {
        drag = 0;
    }

    boolean charTyped(char c) {
        if (!typing) return false;
        if (hex.length() < 6 && Character.digit(c, 16) >= 0) {
            hex += Character.toUpperCase(c);
            if (hex.length() == 6) {
                apply(0xFF000000 | Integer.parseInt(hex, 16));
                typing = false;
            }
        }
        return true;
    }

    boolean keyPressed(int key) {
        if (!typing) return false;
        if (key == 259 && !hex.isEmpty()) hex = hex.substring(0, hex.length() - 1);
        else if (key == 257 || key == 256 || key == 335) typing = false;
        return true;
    }

    /** As if the colour had been typed in. */
    void set(int argb) {
        apply(argb);
    }

    private void apply(int argb) {
        float[] h = hsv(argb);
        hue = h[0];
        sat = h[1];
        val = h[2];
        set.accept(argb);
    }

    private void write() {
        set.accept(0xFF000000 | (Mth.hsvToRgb(hue, sat, val) & 0xFFFFFF));
    }

    static float[] hsv(int rgb) {
        float r = ((rgb >> 16) & 255) / 255f, g = ((rgb >> 8) & 255) / 255f, b = (rgb & 255) / 255f;
        float max = Math.max(r, Math.max(g, b)), min = Math.min(r, Math.min(g, b)), d = max - min;
        float h = 0;
        if (d > 0) {
            if (max == r) h = ((g - b) / d) % 6;
            else if (max == g) h = (b - r) / d + 2;
            else h = (r - g) / d + 4;
            h /= 6;
            if (h < 0) h += 1;
        }
        return new float[]{h, max == 0 ? 0 : d / max, max};
    }

    private static float clamp(float f) {
        return Math.max(0f, Math.min(1f, f));
    }

    static boolean in(int x, int y, int w, int h, int px, int py) {
        return px >= x && px < x + w && py >= y && py < y + h;
    }
}
