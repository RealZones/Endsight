package com.endsight.qol;

import java.util.List;
import java.util.regex.Pattern;

/**
 * The Enderman slayer fight's own narration: shield, beams, heads, glyphs, Soulcry and the
 * Riftborn's split. Quest start, spawn, kill, reward and loot are not matched, so hiding
 * this leaves the lines that say what you got and how long it took.
 *
 * Matched as whole lines from the server, so a player quoting one in chat (which arrives
 * as "Name: ...") is never caught.
 */
final class VoidgloomChat {
    private VoidgloomChat() { }

    private static final List<Pattern> LINES = List.of(
            Pattern.compile("☠ Malevolent Hitshield! Land \\d+ hits to break it\\."),
            Pattern.compile("☠ The hitshield shatters! The Seraph can be damaged now\\."),
            Pattern.compile("☠ BROKEN HEART RADIATION! Stay within \\d+ blocks and dodge the beams!"),
            Pattern.compile("☠ NUKEKUBI FIXATION! Stare at the heads to destroy them\\."),
            Pattern.compile("☠ (?:All )?Nukekubi heads? destroyed!"),
            Pattern.compile("☠ The Seraph (?:is preparing|throws) a Yang Glyph(?:\\.\\.\\.|!)"),
            Pattern.compile("☠ YANG GLYPH! Touch or break the beacon within [\\d.]+s!"),
            Pattern.compile("☠ (?:Yang Glyph defused!|The Yang Glyph (?:fizzles out\\.|detonated!))"),
            Pattern.compile("☠ The (?:Voidgloom|Riftborn) Seraph.* has spawned! Land \\d+ hits to break its hitshield\\."),
            Pattern.compile("☠ Soulcry! \\+[\\d,]+ ⫽ Ferocity against Endermen for \\d+s\\."),
            Pattern.compile("☠ Soulcry fades as the katana leaves your hand\\."),
            // The Riftborn split, read off a clip of the fight: the call, the two marked
            // daggers under it, and what each half does after.
            Pattern.compile("(?i)☠? ?The seraph splits!.*"),
            Pattern.compile("^[-•]? ?\\S? ?(?:AETHER|FLESH) · .+ Dagger$"),
            Pattern.compile("(?:☠ )?The other half goes berserk\\.?"),
            Pattern.compile("(?:☠ )?It pulls itself back together\\. Hit it while it is still loose\\.?"),
            Pattern.compile("(?:☠ )?The half you left alive pulls its twin back together\\..*"),
            Pattern.compile("Streak \\d+\\. Start another and it comes back harder\\..*"),
            Pattern.compile("Streak off\\. The next Riftborn comes back the same\\."));

    static boolean hide(String line) {
        for (Pattern p : LINES) if (p.matcher(line).matches()) return true;
        return false;
    }
}
