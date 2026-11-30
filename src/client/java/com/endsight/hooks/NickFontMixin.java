package com.endsight.hooks;

import com.endsight.custom.Nick;
import net.minecraft.client.gui.Font;
import net.minecraft.locale.Language;
import net.minecraft.network.chat.FormattedText;
import net.minecraft.network.chat.Style;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.util.FormattedCharSink;
import net.minecraft.util.StringDecomposer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyVariable;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Swaps your name for the nick (custom.Nick) where every piece of text ends up: the font
 * lays out glyphs here for screens and for the world, and measures them here too. Drawing
 * and measuring are both swapped so a plate or column sized around your name fits the nick.
 */
@Mixin(Font.class)
abstract class NickFontMixin {

    @ModifyVariable(method = "prepareText(Lnet/minecraft/util/FormattedCharSequence;FFIZZI)Lnet/minecraft/client/gui/Font$PreparedText;",
            at = @At("HEAD"), argsOnly = true)
    private FormattedCharSequence endsight$nick(FormattedCharSequence text) {
        return Nick.rewrite(text);
    }

    /** A plain string is decoded (its § codes) as it is laid out; the nick goes in at that step. */
    @Redirect(method = "prepareText(Ljava/lang/String;FFIZI)Lnet/minecraft/client/gui/Font$PreparedText;",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/util/StringDecomposer;iterateFormatted(Ljava/lang/String;Lnet/minecraft/network/chat/Style;Lnet/minecraft/util/FormattedCharSink;)Z"))
    private boolean endsight$nickString(String text, Style style, FormattedCharSink sink) {
        if (!Nick.mentions(text)) return StringDecomposer.iterateFormatted(text, style, sink);
        return Nick.rewrite(s -> StringDecomposer.iterateFormatted(text, style, s)).accept(sink);
    }

    @ModifyVariable(method = "width(Lnet/minecraft/util/FormattedCharSequence;)I", at = @At("HEAD"), argsOnly = true)
    private FormattedCharSequence endsight$nickWidth(FormattedCharSequence text) {
        return Nick.rewrite(text);
    }

    @Inject(method = "width(Ljava/lang/String;)I", at = @At("HEAD"), cancellable = true)
    private void endsight$nickWidth(String text, CallbackInfoReturnable<Integer> cir) {
        if (Nick.mentions(text))
            cir.setReturnValue(((Font) (Object) this).width((FormattedCharSequence) s -> StringDecomposer.iterateFormatted(text, Style.EMPTY, s)));
    }

    @Inject(method = "width(Lnet/minecraft/network/chat/FormattedText;)I", at = @At("HEAD"), cancellable = true)
    private void endsight$nickWidth(FormattedText text, CallbackInfoReturnable<Integer> cir) {
        if (text != null && Nick.mentions(text.getString()))
            cir.setReturnValue(((Font) (Object) this).width(Language.getInstance().getVisualOrder(text)));
    }
}
