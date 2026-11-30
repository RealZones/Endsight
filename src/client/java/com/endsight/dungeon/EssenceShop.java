package com.endsight.dungeon;

import com.endsight.profile.ProfileFormat;
import com.endsight.ui.Draw;
import com.endsight.ui.Module;
import com.endsight.ui.Theme;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.item.v1.ItemTooltipCallback;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;

/** A cached summary beside the native shop; item tooltips keep their normal priority. */
public final class EssenceShop {
    private static boolean enabled = true;
    private static AbstractContainerScreen<?> screen;
    private static final Map<ItemStack, EssenceCosts.Perk> perks = new IdentityHashMap<>();
    private static long nextRead, remaining, balance = -1;
    private static int read, expected;
    private static String title, amount, balanceText, shortage, coverage;
    private static Object[] stacks = new Object[0], lores = new Object[0], names = new Object[0];
    private EssenceShop() { }
    public static Module module() {
        return new Module("dungeon.essenceShop", "Essence Shop", "Essence still needed to max the shop and each perk.", "Dungeons", () -> enabled, value -> enabled = value, List.of());
    }
    public static void init() {
        ClientTickEvents.END_CLIENT_TICK.register(mc -> {
            if (!enabled || !com.endsight.Servers.active() || !(mc.screen instanceof AbstractContainerScreen<?> current)) { clear(); return; }
            String name = EssenceCosts.plain(current.getTitle().getString());
            if (!name.equals("Wither Essence Shop") && !name.equals("Undead Essence Shop")) { clear(); return; }
            long now = System.currentTimeMillis();
            if (current == screen && now < nextRead) return;
            boolean changed = current != screen;
            screen = current; nextRead = now + 250;
            var slots = current.getMenu().slots;
            if (stacks.length != slots.size()) {
                stacks = new Object[slots.size()]; lores = new Object[slots.size()]; names = new Object[slots.size()]; changed = true;
            }
            for (int i = 0; i < slots.size(); i++) {
                if (slots.get(i).container instanceof Inventory) continue;
                ItemStack stack = slots.get(i).getItem();
                Object lore = stack.get(DataComponents.LORE), nameData = stack.get(DataComponents.CUSTOM_NAME);
                if (stacks[i] != stack || lores[i] != lore || names[i] != nameData) {
                    changed = true; stacks[i] = stack; lores[i] = lore; names[i] = nameData;
                }
            }
            if (!changed) return;
            refresh(current, name.startsWith("Wither"));
        });
        ItemTooltipCallback.EVENT.register((stack, context, flag, lines) -> {
            if (!enabled || Minecraft.getInstance().screen != screen) return;
            var perk = perks.get(stack);
            if (perk == null) return;
            lines.add(Component.literal(perk.verified() ? "§bTo max: §f" + ProfileFormat.number(perk.remaining()) + " essence" : "§7To max: cost unavailable"));
        });
    }
    private static void clear() {
        screen = null; perks.clear();
        if (stacks.length != 0) { stacks = new Object[0]; lores = new Object[0]; names = new Object[0]; }
    }
    private static void refresh(AbstractContainerScreen<?> current, boolean wither) {
        perks.clear(); remaining = 0; balance = -1; read = 0; expected = EssenceCosts.expected(wither);
        for (var slot : current.getMenu().slots) {
            if (slot.container instanceof Inventory) continue;
            ItemStack stack = slot.getItem();
            if (stack.isEmpty()) continue;
            var lore = stack.get(DataComponents.LORE);
            List<String> lines = lore == null ? List.of() : lore.lines().stream().map(Component::getString).toList();
            String name = EssenceCosts.plain(stack.getHoverName().getString());
            if (name.equals("Your Essence")) for (String raw : lines) {
                String line = EssenceCosts.plain(raw);
                if (line.matches("Balance: [0-9,]+")) try { balance = Long.parseLong(line.substring(9).replace(",", "")); } catch (NumberFormatException ignored) { }
            }
            var perk = EssenceCosts.read(wither,name,lines);
            if (perk != null) {
                // Each named perk appears once; ignore a duplicate slot during a menu refresh.
                if (perks.values().stream().anyMatch(p -> p.name().equals(perk.name()))) continue;
                perks.put(stack,perk);
                if (perk.verified()) { remaining += perk.remaining(); read++; }
            }
        }
        title = wither ? "Wither essence" : "Undead essence";
        amount = ProfileFormat.number(remaining);
        balanceText = balance < 0 ? "—" : ProfileFormat.number(balance);
        shortage = balance < 0 || read != expected ? "—" : ProfileFormat.number(Math.max(0, remaining - balance));
        coverage = read == expected ? "All " + expected + " perks" : read + "/" + expected + " perks verified";
    }
    public static void drawLabels(AbstractContainerScreen<?> current, GuiGraphicsExtractor g) {
        if (!enabled || current != screen || amount == null) return;
        int w = 148, h = 91, x = -w - 8, y = 0;
        // Prefer the empty left margin. On a narrow window use space above the shop.
        if (current.leftPos + x < 4) { x = 0; y = -h - 6; if (current.topPos + y < 4) return; }
        var font = Minecraft.getInstance().font;
        Draw.roundedRect(g,x,y,w,h,4,Draw.alpha(Theme.bg(),.94f));
        Draw.text(g,font,title,x+8,y+8,Theme.text());
        Draw.text(g,font,read == expected ? "To max the shop" : "Known cost to max",x+8,y+23,Theme.muted());
        Draw.text(g,font,amount,x+8,y+36,Theme.accent());
        Draw.rect(g,x+8,y+50,w-16,1,Theme.line());
        Draw.text(g,font,"Balance",x+8,y+57,Theme.muted());
        Draw.textRight(g,font,balanceText,x+w-8,y+57,Theme.text());
        Draw.text(g,font,"Still needed",x+8,y+69,Theme.muted());
        Draw.textRight(g,font,shortage,x+w-8,y+69,Theme.text());
        Draw.text(g,font,coverage,x+8,y+81,Theme.dim());
    }
}
