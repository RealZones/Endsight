package com.endsight.qol;

import com.endsight.profile.ProfileFormat;
import com.endsight.ui.Draw;
import com.endsight.ui.Module;
import com.endsight.ui.Theme;
import com.endsight.zealots.Zealots;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.ItemLore;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * "If all sold" on Dragsim's Manage Auctions: what your listings come to, read off their lore.
 *
 * Only the item's own text is read - no price lookup - so the number is exactly what the
 * listings ask. Dragsim takes its auction fee when you list and nothing when you collect
 * (every "Collected" line in the logs matches its sale), so the asking price is also what
 * lands in your purse. That is why nothing is taken off, unlike Hypixel mods that knock 1%
 * off for the claim tax.
 */
public final class AuctionTotal {
    private AuctionTotal() { }

    static final String MENU = "Manage Auctions";

    /**
     * The one line every listing carries, from a real tooltip (another player's auctions,
     * 2026-11-15): "Buy it now: 475,000,000 coins" on a stack of four Wither Catalysts whose
     * lowest BIN was 116,666,667 each. So the price is for the whole stack and is never
     * multiplied by the count. The suffix form is accepted too, in case a page shortens it.
     */
    private static final Pattern PRICE = Pattern.compile(
            "^Buy it now: ([0-9][0-9,]*(?:\\.[0-9]+)?)\\s*([KkMmBb])?\\s*coins?$");
    /**
     * Sold and expired listings stay on the page until you collect them, and their wording
     * has not been seen in game yet. A Status line that says sold is taken as sold, any other
     * Status line as finished unsold; with no Status line a listing counts as live. Nothing is
     * read from "Ends in", because how it reads once a listing is over is unknown and a sold
     * listing dropped from the total is worse than an expired one left in.
     */
    private static final Pattern STATUS = Pattern.compile("^Status: (.*)$");

    /** Money stays gold in every theme, as on /pv. */
    private static final int GOLD = 0xFFE6C27F;

    private static boolean enabled = true;

    public static Module module() {
        return new Module("qol.auctionTotal", "Auction Total",
                "What your auctions make if they all sell.", "Inventory",
                () -> enabled, value -> enabled = value, List.of());
    }

    enum State { ACTIVE, SOLD, ENDED }

    record Listing(long coins, State state) { }

    /** Coins already sold, and what the rest would add. */
    record Totals(long sold, long unsold) { }

    /** One listing, from its lore with formatting stripped; null when the item is not a listing. */
    static Listing read(List<String> lore) {
        Long coins = null;
        State state = State.ACTIVE;
        for (String raw : lore) {
            String line = Zealots.strip(raw).trim();
            Matcher price = PRICE.matcher(line);
            if (coins == null && price.matches()) {
                coins = coins(price.group(1), price.group(2));
                continue;
            }
            Matcher status = STATUS.matcher(line);
            if (status.matches()) {
                // Sold outranks anything else on the item, ended included.
                if (status.group(1).toLowerCase(Locale.ROOT).contains("sold")) state = State.SOLD;
                else if (state != State.SOLD) state = State.ENDED;
            }
        }
        return coins == null ? null : new Listing(coins, state);
    }

    private static Long coins(String digits, String suffix) {
        try {
            BigDecimal value = new BigDecimal(digits.replace(",", ""));
            if (suffix != null) value = value.multiply(BigDecimal.valueOf(switch (Character.toLowerCase(suffix.charAt(0))) {
                case 'k' -> 1_000L;
                case 'm' -> 1_000_000L;
                default -> 1_000_000_000L;
            }));
            return value.longValueExact();
        } catch (ArithmeticException | NumberFormatException e) {
            return null;
        }
    }

    static Totals total(List<List<String>> lores) {
        long sold = 0, unsold = 0;
        for (List<String> lore : lores) {
            Listing listing = read(lore);
            if (listing == null) continue;
            if (listing.state() == State.SOLD) sold += listing.coins();
            else if (listing.state() == State.ACTIVE) unsold += listing.coins();
        }
        return new Totals(sold, unsold);
    }

    /**
     * The words, in label/value pairs; empty when nothing is listed.
     *
     * "If all sold" counts what is already sold as well, so it is the purse once the page is
     * cleared and the Sold figure is the part of it already in hand. It also means a sold
     * listing whose wording is misread still lands in the total, just not under Sold.
     */
    static List<String> line(Totals t) {
        List<String> parts = new ArrayList<>(4);
        if (t.sold() > 0) {
            parts.add("Sold: ");
            parts.add(ProfileFormat.compact(t.sold()));
        }
        if (t.unsold() > 0) {
            parts.add(parts.isEmpty() ? "If all sold: " : " · If all sold: ");
            parts.add(ProfileFormat.compact(t.sold() + t.unsold()));
        }
        return parts;
    }

    static boolean menu(String title) {
        return Zealots.strip(title).trim().startsWith(MENU);
    }

    // ── on screen ─────────────────────────────────────────────────────────────

    private static AbstractContainerScreen<?> screen;
    private static boolean onMenu;
    /** The stacks the totals were read from. Slots get new stacks when the server changes them. */
    private static ItemStack[] read = new ItemStack[0];
    private static List<String> shown = List.of();

    /**
     * Above the window's top edge, called from the labels pass with the pose already at the
     * window's corner. Drawn there rather than after the screen so a hovered item's tooltip,
     * which comes later, covers it instead of the line showing through the tooltip.
     */
    public static void drawLabels(AbstractContainerScreen<?> current, GuiGraphicsExtractor g) {
        if (!enabled) return;
        if (screen != current) {
            screen = current;
            onMenu = menu(current.getTitle().getString());
            read = new ItemStack[0];
            shown = List.of();
        }
        if (!onMenu) return;
        refresh(current);
        if (shown.isEmpty()) return;
        Font font = Minecraft.getInstance().font;
        // Lined up with the title inside the window (vanilla puts it 8 in), one line up.
        int x = 8, y = -font.lineHeight - 3;
        for (int i = 0; i < shown.size(); i++) {
            String part = shown.get(i);
            Draw.text(g, font, part, x, y, i % 2 == 0 ? Theme.text() : GOLD);
            x += font.width(part);
        }
    }

    private static void refresh(AbstractContainerScreen<?> current) {
        List<Slot> slots = current.getMenu().slots;
        List<ItemStack> stacks = new ArrayList<>(slots.size());
        for (Slot slot : slots) if (!(slot.container instanceof Inventory)) stacks.add(slot.getItem());
        boolean same = stacks.size() == read.length;
        for (int i = 0; same && i < read.length; i++) same = stacks.get(i) == read[i];
        if (same) return;
        read = stacks.toArray(ItemStack[]::new);
        List<List<String>> lores = new ArrayList<>();
        for (ItemStack stack : read) {
            ItemLore lore = stack.isEmpty() ? null : stack.get(DataComponents.LORE);
            if (lore == null) continue;
            // Flattened only to be read. Nothing here is drawn from the lore, so Dragsim's
            // tooltip font never reaches the screen as missing-glyph boxes.
            lores.add(lore.lines().stream().map(Component::getString).toList());
        }
        shown = line(total(lores));
    }
}
