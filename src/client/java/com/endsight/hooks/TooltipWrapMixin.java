package com.endsight.hooks;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.FormattedText;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.network.chat.Style;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * Item tooltips never wrap in vanilla, so a server lore line written as one long sentence
 * (Dragsim's bestiary drop notes) runs off the right edge of the screen and cannot be read.
 * Only lines wider than the limit are split; every other line is passed through untouched.
 *
 * The split goes back to Components rather than FormattedCharSequence because this overload
 * takes Components, and rebuilding each piece from its own Style keeps Dragsim's
 * dragsim:tooltip glyph font and colours (getString() would drop both).
 */
@Mixin(GuiGraphicsExtractor.class)
abstract class TooltipWrapMixin {

    @ModifyVariable(method = "setTooltipForNextFrame(Lnet/minecraft/client/gui/Font;Ljava/util/List;Ljava/util/Optional;IILnet/minecraft/resources/Identifier;)V",
            at = @At("HEAD"), argsOnly = true)
    private List<Component> endsight$wrap(List<Component> lines, Font font) {
        // Half the screen, so the wrapped tooltip still fits on one side of the cursor.
        int limit = Math.max(200, Minecraft.getInstance().getWindow().getGuiScaledWidth() / 2 - 20);
        List<Component> out = null;
        for (int i = 0; i < lines.size(); i++) {
            Component line = lines.get(i);
            if (font.width(line) <= limit) {
                if (out != null) out.add(line);
                continue;
            }
            if (out == null) out = new ArrayList<>(lines.subList(0, i));
            for (FormattedText part : font.getSplitter().splitLines(line, limit, Style.EMPTY)) {
                MutableComponent rebuilt = Component.empty();
                part.visit((style, text) -> {
                    rebuilt.append(Component.literal(text).setStyle(style));
                    return Optional.empty();
                }, Style.EMPTY);
                out.add(rebuilt);
            }
        }
        return out != null ? out : lines;
    }
}
