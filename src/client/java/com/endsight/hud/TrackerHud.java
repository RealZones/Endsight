package com.endsight.hud;

import com.endsight.ui.Draw;
import com.endsight.ui.Theme;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;

import java.util.List;

/**
 * The one look every tracker shares: a title, its state on the right, then label and
 * value rows in Minecraft's shadowed text. Focus adds a quiet backing and progress rule.
 *
 * Each colour has one job. The theme's accent names the readout, white is a reading,
 * grey is a label, green and red mean good and bad, and an item keeps its rarity colour
 * on its name. Titles used to be a fixed gold while the Forge and stats readouts used
 * the accent, and each tracker coloured its own labels (cyan, pink, gold), so a screen
 * of them looked like four mods. The accent also follows the theme picked in the menu,
 * which the gold never did.
 */
public final class TrackerHud {
    public static final int PAD = 2, HEADER_H = 13, ROW_H = 11;
    /** An amount and its price in one value, "27 Ref §8· §7202.7M"; drawn as two columns. */
    private static final String SPLIT = " §8· ";
    private static final int COLUMN_GAP = 8;
    private TrackerHud() { }

    public static int padding() { return PAD + (HudFocus.focused() ? 5 : 0); }
    public static int headerHeight() { return HEADER_H + padding() - PAD; }

    /**
     * The HUD's grey, for labels, units, prices and neutral states.
     *
     * Lighter than the menu's muted grey on purpose. The menu draws on its own dark
     * panel; a HUD draws on whatever is behind it, and the menu grey all but vanished
     * over obsidian and daytime sky (seen in the HUD test shots: "613.6M" and "3 slots"
     * were the first things lost). Still dark enough under white values that the eye
     * finds the numbers first.
     */
    public static int labelColour() {
        return Draw.lerp(Theme.muted(), Theme.text(), 0.55f);
    }

    public static int[] draw(GuiGraphicsExtractor g, Font font, int x, int y, String title,
                             String state, int stateColour, List<HudCard.Row> rows, float progress) {
        // "[Session]" is a state that can be clicked. The brackets said so all the time,
        // even with no cursor to click with; now it is plain until chat or a menu is open,
        // and underlined then.
        boolean clickable = state.length() > 2 && state.startsWith("[") && state.endsWith("]");
        String shownState = clickable ? state.substring(1, state.length() - 1) : state;
        if (clickable && net.minecraft.client.Minecraft.getInstance().screen != null) shownState = "§n" + shownState;

        // Rows that carry an amount and a price get one column for each, lined up down the
        // readout. As one right-aligned string, "37.6k Flawed · 613.6M" and "3 · 240M"
        // put their dots and amounts at different places on every row.
        int amountW = 0, priceW = 0;
        for (HudCard.Row row : rows) {
            int split = row.value().indexOf(SPLIT);
            if (split < 0) continue;
            amountW = Math.max(amountW, font.width(row.value().substring(0, split)));
            priceW = Math.max(priceW, font.width(price(row.value(), split)));
        }
        int w = Math.max(110, PAD * 2 + font.width(title) + 16 + font.width(shownState));
        for (HudCard.Row row : rows) {
            int value = row.value().contains(SPLIT) ? amountW + COLUMN_GAP + priceW : font.width(row.value());
            w = Math.max(w, PAD * 2 + font.width(row.label()) + 12 + value);
        }
        int h = PAD * 2 + HEADER_H + rows.size() * ROW_H;
        if (HudFocus.focused()) {
            int inset = 5;
            w = Math.max(150, w + inset * 2);
            h += inset * 2;
            if (g == null) return new int[]{w,h};
            HudFocus.frame(g, x, y, w, h);
            // A rule inside the existing header leaves all tooltip and period hit boxes intact.
            int bar = w - 2 * padding();
            if (HudFocus.opacity > 0 || progress >= 0)
                Draw.rect(g, x + padding(), y + 17, bar, 1, Draw.alpha(Theme.muted(), .24f));
            if (progress >= 0)
                Draw.rect(g, x + padding(), y + 17, Math.round(bar * Math.clamp(progress,0f,1f)), 1, Theme.accent());
            x += inset;
            y += inset;
            w -= inset * 2;
        }
        if (g == null) return new int[]{w, h};

        int right = x + w - PAD;
        Draw.text(g, font, title, x + PAD, y + PAD, HudFocus.focused() ? Draw.lerp(Theme.accent(), Theme.text(), .23f) : Theme.accent());
        // Callers pass the menu's muted grey for a neutral state; on the HUD that is this grey.
        Draw.textRight(g, font, shownState, right, y + PAD, stateColour == Theme.muted() ? labelColour() : stateColour);
        int ry = y + PAD + HEADER_H;
        for (HudCard.Row row : rows) {
            String label = row.label();
            int ink = rarityInk(label);
            Draw.text(g, font, ink == 0 ? label : label.substring(2), x + PAD, ry, ink == 0 ? labelColour() : ink);
            int split = row.value().indexOf(SPLIT);
            if (split < 0) {
                Draw.textRight(g, font, row.value(), right, ry, row.colour());
            } else {
                Draw.textRight(g, font, row.value().substring(0, split), right - priceW - COLUMN_GAP, ry, row.colour());
                Draw.textRight(g, font, price(row.value(), split), right, ry, labelColour());
            }
            ry += ROW_H;
        }
        return new int[]{w + (HudFocus.focused() ? 10 : 0), h};
    }

    // The two darkest rarity codes lose their names against obsidian. Only lift the ink
    // on the HUD. Prices, tooltips, sorting and the item's original rarity stay untouched.
    static int rarityInk(String label) {
        if (!HudFocus.focused() || label.length() < 3 || label.charAt(0) != '§') return 0;
        return switch (label.charAt(1)) {
            case '9' -> 0xFF9FAEFF;
            case '5' -> 0xFFE490F7;
            default -> 0;
        };
    }

    /** The part after the split, without the vanilla grey callers put on it, so it takes the theme's. */
    private static String price(String value, int split) {
        String price = value.substring(split + SPLIT.length());
        return price.startsWith("§7") ? price.substring(2) : price;
    }
}
