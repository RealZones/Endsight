package com.endsight.visual;

import com.endsight.custom.Customize;
import com.endsight.ui.Module;
import net.minecraft.world.item.ItemStack;

import java.util.List;
import java.util.Objects;

/**
 * Keeps the held item still when the server only rewrites it.
 *
 * Vanilla lowers and raises the item in your hand whenever the stack changes in any
 * component other than a few it ignores. Dragsim rewrites the held item constantly - a
 * drill's fuel and a tool's counters change in the lore on every block - so mining made
 * the hand dip on each break. Same item, same identity, is the same thing in your hand,
 * so the swap is shown instantly instead. Drawing only; nothing sent changes.
 */
public final class NoItemReset {
    private NoItemReset() { }

    private static boolean on = true;

    public static Module module() {
        return new Module("visual.noItemReset", "No Item Reset",
                "Your held item stays put when its lore updates, like a drill while mining.", "Visual",
                () -> on, v -> on = v, List.of());
    }

    /**
     * True when the change should not replay the equip animation. The identity is the one
     * item customisation saves under: the item's uuid when it has one, else its name, so
     * swapping to a different drill still animates while the same drill's lore ticking
     * over does not.
     */
    public static boolean sameItem(ItemStack shown, ItemStack held) {
        if (!on || !com.endsight.Servers.active()) return false;
        if (shown.isEmpty() || held.isEmpty() || shown.getItem() != held.getItem()) return false;
        return Objects.equals(Customize.key(shown), Customize.key(held));
    }
}
