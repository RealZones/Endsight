package com.endsight.custom;

import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.network.chat.Style;
import net.minecraft.network.chat.TextColor;
import net.minecraft.util.Mth;

/**
 * {@code &} codes to a Component, for custom names.
 *
 * The usual sixteen colours and k l m n o r, plus two NEU-style extras: {@code &#RRGGBB}
 * for any colour, and {@code &z} for chroma - a rainbow that runs along the letters and
 * moves. Chroma is per character, so it has to be built here; a {@code §} string would
 * only ever give the font one colour per run.
 *
 * Names start not-italic. A custom_name the client sets is italic by default, which is
 * the vanilla anvil look and never what someone typing a colour code wants.
 */
public final class FormatCodes {

    private FormatCodes() {
    }

    public static MutableComponent parse(String raw) {
        MutableComponent out = Component.empty();
        Style style = Style.EMPTY.withItalic(false);
        boolean chroma = false;
        int letter = 0;
        long now = System.currentTimeMillis();
        StringBuilder run = new StringBuilder();
        for (int i = 0; i < raw.length(); i++) {
            char c = raw.charAt(i);
            if ((c == '&' || c == '§') && i + 1 < raw.length()) {
                char code = Character.toLowerCase(raw.charAt(i + 1));
                if (code == '#' && i + 8 <= raw.length()) {
                    String hex = raw.substring(i + 2, i + 8);
                    try {
                        int rgb = Integer.parseInt(hex, 16);
                        flush(out, run, style);
                        style = Style.EMPTY.withItalic(false).withColor(TextColor.fromRgb(rgb));
                        chroma = false;
                        i += 7;
                        continue;
                    } catch (NumberFormatException ignored) {
                    }
                }
                if (code == 'z') {
                    flush(out, run, style);
                    chroma = true;
                    i++;
                    continue;
                }
                ChatFormatting f = ChatFormatting.getByCode(code);
                if (f != null) {
                    flush(out, run, style);
                    if (f == ChatFormatting.RESET) {
                        style = Style.EMPTY.withItalic(false);
                        chroma = false;
                    } else if (f.isColor()) {
                        // A colour clears the formats before it, as it does in vanilla.
                        style = Style.EMPTY.withItalic(false).withColor(f);
                        chroma = false;
                    } else {
                        style = style.applyFormat(f);
                    }
                    i++;
                    continue;
                }
            }
            if (chroma) {
                flush(out, run, style);
                out.append(Component.literal(String.valueOf(c)).withStyle(style.withColor(TextColor.fromRgb(wave(letter++, now)))));
            } else {
                run.append(c);
            }
        }
        flush(out, run, style);
        return out;
    }

    /** The rainbow at one letter: 18 letters to a full turn, one turn every 2.4 s. */
    public static int wave(int letter, long now) {
        float hue = ((now % 2400) / 2400f + letter / 18f) % 1f;
        return Mth.hsvToRgb(1f - hue, 0.75f, 1f) & 0xFFFFFF;
    }

    private static void flush(MutableComponent out, StringBuilder run, Style style) {
        if (run.isEmpty()) return;
        out.append(Component.literal(run.toString()).withStyle(style));
        run.setLength(0);
    }

    /** The text with every code taken out, for measuring and searching. */
    public static String strip(String raw) {
        return raw.replaceAll("(?i)[&§]#[0-9a-f]{6}", "").replaceAll("(?i)[&§][0-9a-fk-orz]", "");
    }
}
