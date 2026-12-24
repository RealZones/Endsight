package com.endsight.ui;

import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import java.util.IdentityHashMap;

/** Shared pixel geometry for game menus. Item icons never allocate stacks on a steady frame. */
public final class Chrome {
    private static final IdentityHashMap<Item, ItemStack> ICONS = new IdentityHashMap<>();
    public final GuiGraphicsExtractor g;
    public final Font font;
    public final int a, b, b2, pane, ink, quiet, line, hot, yes;

    public Chrome(GuiGraphicsExtractor g, Font font) {
        this.g = g;
        this.font = font;
        a = Theme.accent();
        b = Theme.bg();
        ink = Theme.text();
        quiet = blend(Theme.muted(), ink, .27f);
        // Straight from the palette. These each carried a little of the accent, so a header, a
        // sidebar and a list side by side were three different browns under Crimson Noir. The
        // accent now means selected or on, and nothing else.
        pane = Theme.surface();
        b2 = Theme.control();
        line = Theme.line();
        hot = blend(a, ink, .37f);
        yes = Theme.pos();
    }

    public void item(int x, int y, Item icon) { g.item(ICONS.computeIfAbsent(icon, ItemStack::new), x, y); }
    public void r(int x, int y, int w, int h, int c) { if (w > 0 && h > 0) Draw.rect(g, x, y, w, h, c); }
    public void t(int x, int y, String s, int c) { Draw.text(g, font, s, x, y, c); }
    public void mid(int x, int y, String s, int c) { Draw.textCentered(g, font, s, x, y, c); }
    public void rt(int x, int y, String s, int c) { Draw.textRight(g, font, s, x, y, c); }
    public int blend(int c, int d, float n) { return Draw.lerp(c, d, n); }
    public void cut(int x, int y, int w, int h, int c) {
        r(x + 2, y, w - 4, h, c);
        r(x + 1, y + 1, 1, h - 2, c);
        r(x + w - 2, y + 1, 1, h - 2, c);
        r(x, y + 2, 1, h - 4, c);
        r(x + w - 1, y + 2, 1, h - 4, c);
    }
    public void slab(int x, int y, int w, int h, int c, int edge) {
        cut(x - 2, y + 2, w + 4, h + 2, 0x62000000);
        cut(x, y, w, h, edge);
        cut(x + 1, y + 1, w - 2, h - 2, c);
        r(x + 3, y + 1, w - 6, 1, blend(c, ink, .10f));
        r(x + 3, y + h - 2, w - 6, 1, blend(c, 0xff000000, .45f));
    }
    public void button(int x, int y, int w, String s, boolean live) {
        Draw.roundedRect(g, x, y, w, 18, 3, live ? blend(b2, a, .28f) : b2);
        mid(x + w / 2, y + 5, Draw.fit(font, s, w - 4), ink);
    }

    /**
     * Draws the menu a small window was opened from, dimmed, so it reads as a step of that page
     * and not a trip somewhere else. Says whether there was a menu to draw.
     */
    public static boolean behind(Screen parent, GuiGraphicsExtractor g, int width, int height, float tick, boolean dim) {
        if (!(parent instanceof EndsightScreen || parent instanceof DropdownScreen || parent instanceof SettingsScreen)) return false;
        // The window can change size with this open, and only the screen in front is told.
        if (parent.width != width || parent.height != height) parent.init(width, height);
        parent.extractRenderState(g, -1, -1, tick);
        g.nextStratum();
        if (dim) g.fill(0, 0, width, height, Theme.scrim());
        g.nextStratum();
        return true;
    }

    /** The body of a small window over the menu: the menu's own dark, solid, with a soft edge. */
    public static void sheet(GuiGraphicsExtractor g, int x, int y, int w, int h) {
        Draw.roundedRect(g, x - 2, y + 2, w + 4, h + 2, 6, 0x59000000);
        Draw.roundedOutline(g, x, y, w, h, 4, Theme.raised(), Theme.base());
    }

    /** A text field, lit while it has the keyboard. */
    public static void field(GuiGraphicsExtractor g, int x, int y, int w, int h, boolean focused) {
        Draw.roundedOutline(g, x, y, w, h, 3, focused ? Theme.accent() : Theme.raised(), Theme.input());
    }
}
