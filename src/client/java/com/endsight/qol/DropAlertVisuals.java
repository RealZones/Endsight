package com.endsight.qol;

import com.endsight.ui.Anim;
import com.endsight.ui.Draw;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.util.Mth;

/** Words above vanilla's centre-screen item activation, plus a brief glow around the screen edge. */
public final class DropAlertVisuals {
    private DropAlertVisuals() { }
    private static long flashAt, flashUntil, popupAt, popupUntil;
    private static int flashColour, popupColour;
    private static boolean popupRainbow;
    private static String heading = "", item = "";
    private static long creditFor;
    private static String creditItem = "";
    private static DropScene.Theme scene;
    /** How far into the scene its sound cues have been played, so each plays once. */
    private static long soundUpTo;
    /** The time the pop-up animates by. The visual test swaps it to step frames evenly for clips. */
    static java.util.function.LongSupplier clock = System::currentTimeMillis;

    static void flash(int colour, boolean big) {
        flashAt = clock.getAsLong();
        flashUntil = flashAt + (big ? 1_400 : 900);
        flashColour = colour;
    }

    /**
     * Who found a drop and where, from Dragsim's lobby line ("WOW! [MVP+] Name found a Judgement
     * Core from the Riftborn Seraph [streak 5]!"). That line can come before or after our own
     * drop line, so a credit that arrives first waits a few seconds for its pop-up.
     */
    record Credit(String rank, int rankColour, String player, String source, int streak) { }
    private static Credit credit, pending;
    private static String pendingItem = "";
    private static long pendingAt;

    static Credit credit() { return credit; }

    static void credited(String drop, Credit c) {
        long now = clock.getAsLong();
        if (scene != null && now - popupAt < 8_000 && DropAlertRules.clean(item).endsWith(DropAlertRules.clean(drop))) {
            credit = c;
            // Frozen Core's scene depends on where it came from. If the lobby line says so a
            // moment after the scene started, switch to the right one while it is still opening.
            boolean dragon = fromDragon(c);
            if (scene.kind() == DropScene.Kind.FROZEN && dragon != frostDragon && now - popupAt < 400) {
                frostDragon = dragon;
                if (dragon) rollFrostAlt();
                popupAt = now; soundUpTo = -1;
                popupUntil = popupAt + (dragon ? frostAltLength() : FrostScene.LENGTH);
            }
        }
        else { pending = c; pendingItem = drop; pendingAt = now; }
    }

    /**
     * Frozen Core comes from the Ritual Altar (a sacrifice: FrostScene) or from a dragon; Fear
     * asked for the scene to match where it came from. The source is the lobby line's; without
     * one it is the altar's, its usual source. A dragon's Frozen Core plays the geode or the
     * aurora at random, a fresh roll each drop: Fear liked both and wanted both used (the
     * dragon-breath scene they replaced was rejected outright).
     */
    private static boolean frostDragon;
    /** The dragon Frozen Core's scene this drop: 0 the geode (GeodeScene), 1 the aurora (AuroraScene). */
    static int frostAlt;

    static void rollFrostAlt() { frostAlt = java.util.concurrent.ThreadLocalRandom.current().nextInt(2); }

    private static int frostAltLength() { return frostAlt == 1 ? AuroraScene.LENGTH : GeodeScene.LENGTH; }

    private static boolean fromDragon(Credit c) { return c != null && c.source().toLowerCase(java.util.Locale.ROOT).contains("dragon"); }

    /** The preview of the second scene. */
    static void frostDragonPreview() {
        if (credit != null) credit = new Credit(credit.rank(), credit.rankColour(), credit.player(), "Protector Dragon", 0);
        frostDragon = true;
        popupUntil = popupAt + frostAltLength();
    }

    /** The preview has no lobby line, so it shows a likely one. */
    static void previewCredit(String drop) {
        String n = drop.toLowerCase(java.util.Locale.ROOT);
        String source = n.contains("judgement") ? "Riftborn Seraph" : n.contains("frozen") ? "Ritual Altar" : n.contains("warden core") ? "Warden" : n.contains("warden") ? "Atoned Horror" : "";
        if (credit != null) credit = new Credit(credit.rank(), credit.rankColour(), credit.player(), source, 0);
    }

    static void popup(String tier, String name, int colour, boolean rainbow) {
        // Four special items get a full scene; every other drop keeps the plain words.
        scene = DropScene.pick(name);
        RevScene.style = 0;
        heading = scene != null ? DropScene.heading(tier)
                : "✦ " + (tier.isBlank() ? "DROP" : tier.toUpperCase(java.util.Locale.ROOT) + " DROP") + " ✦";
        item = name; popupColour = colour; popupRainbow = rainbow;
        popupAt = clock.getAsLong();
        var player = Minecraft.getInstance().player;
        // Warden Heart has only one source, so it is known even before the lobby line.
        String low = name.toLowerCase(java.util.Locale.ROOT);
        String only = low.contains("warden heart") ? "Atoned Horror" : low.contains("warden core") ? "Warden" : "";
        // The same drop's second call (once its item lands) keeps the credit; a new drop starts fresh.
        boolean sameDrop = popupAt - creditFor <= 8_000 && name.equals(creditItem);
        if (credit == null || !sameDrop)
            credit = new Credit("", 0, player == null ? "" : player.getName().getString(), only, 0);
        if (pending != null && popupAt - pendingAt < 8_000 && DropAlertRules.clean(name).endsWith(DropAlertRules.clean(pendingItem))) {
            credit = pending; pending = null;
        }
        creditFor = popupAt; creditItem = name;
        soundUpTo = -1;
        popupUntil = popupAt + (scene != null ? DropScene.length(scene) : 2_000);
        // Warden Heart plays one of two scenes at random, the RNG meter or the Crypt Cache
        // (RevScene); Fear picked both and wanted it to be a surprise which. The same drop's
        // second call keeps the one already picked.
        if (scene != null && scene.kind() == DropScene.Kind.WARDEN_CORE) popupUntil = popupAt + CoreScene.LENGTH;
        if (scene != null && scene.kind() == DropScene.Kind.EGG) popupUntil = popupAt + EggScene.LENGTH;
        if (scene != null && scene.kind() == DropScene.Kind.FROZEN) {
            frostDragon = fromDragon(credit);
            if (frostDragon) rollFrostAlt();
            popupUntil = popupAt + (frostDragon ? frostAltLength() : FrostScene.LENGTH);
        }
        if (scene != null && scene.kind() == DropScene.Kind.WARDEN) {
            if (!sameDrop || wardenPick == 0) wardenPick = java.util.concurrent.ThreadLocalRandom.current().nextBoolean() ? 2 : 3;
            revPreview(wardenPick);
        }
    }

    private static int wardenPick;

    /** Switch the pop-up just started to one of the Warden Heart scenes (RevScene): 2 the RNG meter, 3 the Crypt Cache. */
    static void revPreview(int style) {
        RevScene.style = style;
        popupUntil = popupAt + RevScene.length();
    }

    static int rainbow(long now) { return Mth.hsvToRgb(Math.floorMod(now, 1_800) / 1_800f, .75f, 1f); }
    static void clearPopup() { popupUntil = 0; }
    /** A scene is playing, so it draws the item itself and vanilla's fly-up stays hidden. */
    public static boolean sceneShowing() { return scene != null && clock.getAsLong() < popupUntil; }
    static void clear() { flashUntil = popupUntil = 0; }

    public static void draw(GuiGraphicsExtractor g) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || mc.options.hideGui) return;
        long now = clock.getAsLong();
        int width = mc.getWindow().getGuiScaledWidth(), height = mc.getWindow().getGuiScaledHeight();
        // A glow that creeps in from the screen edge, in the drop's own colour. It used to be
        // a full-screen wash, rainbow-cycling for three seconds on RNGesus: Fear found it
        // tinted the whole game like a filter, and with "Also alert from RNGesus" as the
        // default it fired on every cheap RNGesus roll (Enderman pets). The edge leaves the
        // middle of the screen alone; the rainbow stays on the words, where it reads as an event.
        // Still follows vanilla's "Hide Lightning Flashes", which exists to stop exactly this.
        // A scene brings its own dim, frame and flash, so the plain edge glow stays out of it.
        boolean inScene = scene != null && now < popupUntil;
        if (!inScene && now < flashUntil && !mc.options.hideLightningFlash().get()) edgeGlow(g, width, height, now);
        if (now >= popupUntil) return;
        int colour = popupRainbow ? rainbow(now) : popupColour;
        long since = now - popupAt;
        if (scene != null) {
            if (RevScene.style != 0) {
                // A test Warden Heart scene: its own sound and frame, nothing of DropScene's.
                if (LootAlerts.soundOn()) DropSceneSound.playRev(RevScene.style, soundUpTo, since);
                soundUpTo = since;
                RevScene.draw(g, mc.font, heading, item, LootAlerts.sceneItem(), since, width, height);
                return;
            }
            if (scene.kind() == DropScene.Kind.FROZEN) {
                // Frozen Core's scenes draw their whole frame themselves: the altar's or the second one.
                if (LootAlerts.soundOn()) {
                    if (frostDragon) DropSceneSound.playFrostAlt(frostAlt, soundUpTo, since);
                    else DropSceneSound.play(scene.kind(), soundUpTo, since);
                }
                soundUpTo = since;
                boolean flashes = !mc.options.hideLightningFlash().get();
                if (frostDragon && frostAlt == 1) AuroraScene.draw(g, mc.font, heading, item, LootAlerts.sceneItem(), since, width, height, flashes);
                else if (frostDragon) GeodeScene.draw(g, mc.font, heading, item, LootAlerts.sceneItem(), since, width, height, flashes);
                else FrostScene.draw(g, mc.font, heading, item, LootAlerts.sceneItem(), since, width, height, !mc.options.hideLightningFlash().get());
                return;
            }
            if (scene.kind() == DropScene.Kind.EGG) {
                // Golden Egg's coin avalanche (EggScene) draws its whole frame itself.
                if (LootAlerts.soundOn()) DropSceneSound.playEgg(soundUpTo, since);
                soundUpTo = since;
                EggScene.draw(g, mc.font, heading, item, LootAlerts.sceneItem(), since, width, height, !mc.options.hideLightningFlash().get());
                return;
            }
            if (scene.kind() == DropScene.Kind.WARDEN_CORE) {
                // Warden Core's scene (CoreScene) draws its whole frame itself.
                if (LootAlerts.soundOn()) DropSceneSound.play(scene.kind(), soundUpTo, since);
                soundUpTo = since;
                CoreScene.draw(g, mc.font, heading, item, LootAlerts.sceneItem(), since, width, height, !mc.options.hideLightningFlash().get());
                return;
            }
            if (LootAlerts.soundOn()) DropSceneSound.play(scene.kind(), soundUpTo, since);
            soundUpTo = since;
            DropScene.draw(g, mc.font, scene, heading, item, LootAlerts.sceneItem(), now, since, width, height);
            return;
        }
        float alpha = Math.min(Math.min(1f, since / 120f), Math.min(1f, (popupUntil - now) / 250f));
        // A drop is the rare moment that earns an entrance: it grows in from 85%. The
        // big tiers play a scene instead (DropScene).
        float grow = .85f + .15f * Anim.outQuint(since / 320f);
        // RNGesus is wider than its words: the hairlines reach 52 past each end.
        int wide = popupRainbow ? mc.font.width(RNG_WORDS) + 104 : mc.font.width(heading);
        float scale = grow * Math.min(2f, (width - 24f) / Math.max(1, Math.max(wide, mc.font.width(item))));
        float top = height / 2f - Math.min(94, height * .32f);
        g.nextStratum();
        var pose = g.pose();
        pose.pushMatrix();
        pose.translate(width / 2f, top);
        pose.scale(scale, scale);
        if (popupRainbow) rngesus(g, mc.font, now, since, alpha);
        else {
            Draw.textCentered(g, mc.font, heading, 0, 0, Draw.alpha(colour, alpha));
            Draw.textCentered(g, mc.font, item, 0, 14, Draw.alpha(colour, alpha));
        }
        pose.popMatrix();
    }

    /*
     * RNGesus keeps the plain pop-up but its own lettering. It used to flash the whole text one
     * hue at a time, so most frames it was a single flat colour (a screenshot caught it mint
     * green) and read as cheaper than the plain tiers. Now the rainbow runs across the letters
     * and drifts, a white shine passes over, hairlines draw out from the words and a few sparkles
     * twinkle. The item stays one warm colour so the prize stays readable.
     */
    private static final String RNG_WORDS = "RNGESUS DROP";
    private static final int PRIZE = 0xFFE8B0;

    private static void rngesus(GuiGraphicsExtractor g, net.minecraft.client.gui.Font font, long now, long since, float alpha) {
        int width = font.width(RNG_WORDS), x = -width / 2;
        // The shine crosses once at the landing, then every 1.6 s.
        float shine = -width / 2f - 20 + ((since + 1_200) % 1_600) / 1_600f * (width + 40);
        for (int i = 0; i < RNG_WORDS.length(); i++) {
            String c = String.valueOf(RNG_WORDS.charAt(i));
            int w = font.width(c);
            float near = 1f - Math.min(1f, Math.abs(x + w / 2f - shine) / 14f);
            Draw.text(g, font, c, x, 0, Draw.alpha(Draw.lerp(hue(now, i * .055f), 0xFFFFFF, .75f * near * near), alpha));
            x += w;
        }
        // Hairlines draw out from both ends of the heading, fading to nothing.
        float reach = Anim.outQuint(Math.min(1f, since / 520f)) * 46f;
        int gap = width / 2 + 6, segs = 12;
        for (int s = 0; s < segs; s++) {
            float k = 1f - s / (float) segs;
            int a = Math.round(gap + reach * s / segs), b = Math.round(gap + reach * (s + 1) / segs);
            if (b <= a) continue;
            g.fill(-b, 3, -a, 4, Draw.alpha(hue(now, -.1f - s * .02f), alpha * .9f * k * k));
            g.fill(a, 3, b, 4, Draw.alpha(hue(now, .75f + s * .02f), alpha * .9f * k * k));
        }
        Draw.textCentered(g, font, item, 0, 15, Draw.alpha(PRIZE, alpha));
        // Sparkles twinkle at fixed points around the words, each out of phase with the rest.
        float half = Math.max(width, font.width(item)) / 2f;
        float[][] spots = {{-half - 14, -7}, {half + 10, -9}, {-half - 4, 22}, {half + 16, 18}, {-half * .35f, -12}, {half * .5f, 28}};
        for (int i = 0; i < spots.length; i++) {
            float tw = (float) Math.sin(now / 340.0 + i * 2.1);
            if (tw <= 0) continue;
            int sx = Math.round(spots[i][0]), sy = Math.round(spots[i][1]), c = Draw.alpha(Draw.lerp(hue(now, i * .17f), 0xFFFFFF, .5f), alpha * tw * tw);
            g.fill(sx, sy - 2, sx + 1, sy + 3, c);
            g.fill(sx - 2, sy, sx + 3, sy + 1, c);
        }
    }

    /** A soft rainbow: lower saturation than full HSV so it reads as light, not paint. */
    private static int hue(long now, float offset) {
        float h = Math.floorMod(now, 3_600) / 3_600f + offset;
        return Mth.hsvToRgb(h - (float) Math.floor(h), .5f, 1f);
    }

    private static void edgeGlow(GuiGraphicsExtractor g, int width, int height, long now) {
        float t = (now - flashAt) / (float) (flashUntil - flashAt);
        // Up in 15% of the time, then a long fade: a hit, not a pulse.
        float strength = t < .15f ? Anim.outQuint(t / .15f) : 1f - Anim.outCubic((t - .15f) / .85f);
        strength = Math.max(0f, Math.min(1f, strength));
        if (strength <= 0f) return;
        // Nested rings, each one band further in and fainter. Rings never overlap, so the
        // alpha does not stack at the corners, and fillGradient cannot do the sides (it is
        // vertical only). 14 bands of a few pixels each blend into one soft edge.
        int bands = 14, depth = Math.max(bands, Math.min(width, height) / 9);
        float step = depth / (float) bands;
        g.nextStratum();
        for (int i = 0; i < bands; i++) {
            int a = Math.round(i * step), b = Math.round((i + 1) * step);
            float k = 1f - i / (float) bands;
            int c = Draw.alpha(flashColour, .5f * strength * k * k);
            g.fill(a, a, width - a, b, c);                    // top
            g.fill(a, height - b, width - a, height - a, c);  // bottom
            g.fill(a, b, b, height - b, c);                   // left
            g.fill(width - b, b, width - a, height - b, c);   // right
        }
    }
}
