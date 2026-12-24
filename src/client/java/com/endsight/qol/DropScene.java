package com.endsight.qol;

import com.endsight.ui.Anim;
import com.endsight.ui.Draw;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.resources.Identifier;
import net.minecraft.util.Mth;
import net.minecraft.world.item.ItemStack;
import java.util.Locale;

/**
 * The scene a few special drops play: Necron's Handle, Phoenix, Golden Egg and Void Core, and
 * Warden Heart, Judgement Core, Frozen Core and Warden Core, the rest of Dragsim's big
 * announced drops. (A second pass gave the last three longer scenes of their own: an eclipse, a
 * closing iris, a hexagon lattice. Fear found them weaker than these and asked for these back.)
 * Every other drop, Legendary and RNGesus included, keeps the plain pop-up. Fear
 * briefly had scenes on every Legendary and up, and asked for them back on these alone, so the
 * good items stay special.
 *
 * Every scene has the same three acts, which is what makes a drop feel like a win rather than
 * a notice: a build-up that withholds the item and speeds up (anticipation), one hit where
 * everything lands at once (item, flash, shake, sound, shockwave), and an afterglow that keeps
 * moving so there is something to savour. Each is told in its item's own terms.
 *
 * These are the browser concept clips Fear picked, ported to the game. Two earlier in-game
 * passes laid effects over vanilla's item fly-up instead. They looked thin, and the
 * edge, built from hundreds of three-pixel strips a frame, dropped FPS badly. What the clips had
 * and those passes lacked: the world dims, the effects sit behind the item, and the item lands
 * on the beat. So the scene now draws the item itself (vanilla's fly-up is hidden for it, see
 * DropPopupPaceMixin), and everything is built from a few tinted textures in
 * textures/gui/drop. A rune ring, the rays or a flame is one
 * quad, so a whole scene is a few hundred elements.
 *
 * Timing is a function of the time since the drop and nothing else. No particle keeps state,
 * so a scene cannot drift, leak, or depend on frame rate.
 */
final class DropScene {
    private DropScene() { }

    enum Kind { NECRON, PHOENIX, EGG, VOID, WARDEN, JUDGEMENT, FROZEN, WARDEN_CORE }

    /** main carries the scene, light is highlights and the title, deep is shadow and the vignette. */
    record Theme(Kind kind, int main, int light, int deep) { }

    static final int LENGTH = 3_600;

    static Identifier tex(String name) { return Identifier.fromNamespaceAndPath("endsight", "textures/gui/drop/" + name + ".png"); }
    static final Identifier GLOW = tex("glow"), RING = tex("ring"), RAYS = tex("rays"), RUNE = tex("rune_ring"),
            VIGNETTE = tex("vignette"), LINE = tex("line_edge"), BAR = tex("bar"), SHARD = tex("shard"), FROST = tex("frost"),
            TRI = tex("tri"), TRI_FADE = tex("tri_fade"), DISC = tex("disc"), CORONA = tex("corona"), CURTAIN = tex("curtain"),
            CAPSULE = tex("capsule");

    /** Judgement Core's halo: warm gold against the scene's magenta, so it reads as holy, not void. */
    static final int HALO = 0xFFE3A0;

    static Theme pick(String item) {
        String name = item.toLowerCase(Locale.ROOT);
        if (name.contains("necron")) return new Theme(Kind.NECRON, 0xD8435A, 0xEFE6D2, 0x2A0F2E);
        if (name.contains("phoenix")) return new Theme(Kind.PHOENIX, 0xFF8A1E, 0xFFD86A, 0x3A0A04);
        if (name.contains("golden egg")) return new Theme(Kind.EGG, 0xFFC93D, 0xFFF3C4, 0x3A2804);
        if (name.contains("void core")) return new Theme(Kind.VOID, 0xA070FF, 0xE6DBFF, 0x12061F);
        if (name.contains("warden core")) return new Theme(Kind.WARDEN_CORE, 0x2FC8FF, 0xDDF8FF, 0x020814);
        if (name.contains("warden heart")) return new Theme(Kind.WARDEN, 0xE0303A, 0xFFE0D2, 0x1A0204);
        if (name.contains("judgement core")) return new Theme(Kind.JUDGEMENT, 0xC45CFF, 0xF4DEFF, 0x14031C);
        if (name.contains("frozen core")) return new Theme(Kind.FROZEN, 0x7CD4FF, 0xF2FBFF, 0x05162A);
        return null;
    }

    /** How long each scene plays. The newer scenes reveal later, so they run longer to leave the afterglow its time. */
    static int length(Theme th) {
        return switch (th.kind) { case WARDEN, JUDGEMENT -> 4_100; default -> LENGTH; };
    }

    static String heading(String tier) {
        return tier.isBlank() ? "DROP" : tier.toUpperCase(Locale.ROOT) + " DROP";
    }

    /** When the item lands in each scene: the beat everything else is timed around. */
    static int hit(Theme th) {
        return switch (th.kind) {
            case NECRON -> 1_250; case PHOENIX -> 1_300; case EGG -> 250; case VOID -> 1_200;
            case WARDEN -> WARDEN_HIT; case JUDGEMENT -> 1_900; case FROZEN -> 1_600; case WARDEN_CORE -> 1_300;
        };
    }

    // ---------------------------------------------------------------- the scene

    static void draw(GuiGraphicsExtractor g, Font font, Theme th, String heading, String item, ItemStack stack,
                     long now, long since, int width, int height) {
        Minecraft mc = Minecraft.getInstance();
        boolean flashes = !mc.options.hideLightningFlash().get();
        float t = since, len = length(th), out = 1f - seg(t, len - 600, len - 100);
        float cx = width / 2f, cy = height / 2f - height * .07f, r = Math.min(width, height) * .5f;
        int hit = hit(th);

        // 1. The world dims, so the light has something to be bright against.
        float dimIn = Anim.outCubic(t / (th.kind == Kind.VOID ? 1_200f : th.kind == Kind.WARDEN ? 300f : 500f)) * out;
        float veil = switch (th.kind) {
            case VOID -> .62f; case WARDEN -> .66f; case WARDEN_CORE -> .72f; case NECRON -> .48f; case JUDGEMENT -> .66f; case EGG -> .42f; case FROZEN -> .4f; default -> .32f;
        };
        int veilColour = switch (th.kind) { case VOID, JUDGEMENT -> 0x07020F; case FROZEN -> 0x03101E; case WARDEN -> 0x0A0002; case WARDEN_CORE -> 0x00030A; default -> 0x000000; };
        g.nextStratum();
        if (th.kind == Kind.WARDEN) {
            // The flatline takes the room with it. The field opens back up behind the reward.
            veil += .15f * seg(t, 680, WARDEN_SILENCE) * (1f - seg(t, hit, hit + 420));
        }
        g.fill(0, 0, width, height, Draw.alpha(veilColour, veil * dimIn));
        sprite(g, VIGNETTE, 256, 160, cx, height / 2f, width, height, 0, Draw.alpha(th.deep, .92f * dimIn));

        // The landing shakes everything but the dim: 220 ms, dying away. Only the heavy hits
        // shake; the egg, the core and the bird arrive, they do not strike.
        float kick = switch (th.kind) { case NECRON -> 5f; case JUDGEMENT -> 9f; case WARDEN -> 10f; case FROZEN -> 2.5f; case WARDEN_CORE -> 6f; default -> 0f; };
        float shake = t > hit && t < hit + 220 ? (1f - (t - hit) / 220f) * kick : 0f;
        if (th.kind == Kind.JUDGEMENT) shake += judgementJolt(t);
        if (th.kind == Kind.WARDEN) shake += wardenJolt(t);
        var pose = g.pose();
        pose.pushMatrix();
        pose.translate(Mth.sin(t * .9f) * shake, Mth.cos(t * 1.3f) * shake);
        if (th.kind == Kind.JUDGEMENT || th.kind == Kind.WARDEN) {
            // Judgement Core zooms in on the stare and Warden Heart as it races, and both
            // punch back out on the hit.
            float z = th.kind == Kind.JUDGEMENT ? judgementZoom(t, hit) : wardenZoom(t, hit);
            pose.translate(cx, cy); pose.scale(z, z); pose.translate(-cx, -cy);
        }

        // 2. Behind the item.
        g.nextStratum();
        switch (th.kind) {
            case NECRON -> necronBack(g, th, t, hit, cx, cy, r, out);
            case PHOENIX -> phoenixBack(g, th, t, hit, cx, cy, r, out);
            case EGG -> eggBack(g, th, now, t, cx, cy, r, out);
            case VOID -> voidBack(g, th, t, hit, cx, cy, r, out);
            case WARDEN -> wardenBack(g, th, t, hit, cx, cy, r, out, width, height);
            case JUDGEMENT -> judgementBack(g, th, t, hit, cx, cy, r, out);
            case FROZEN -> frozenBack(g, th, t, hit, cx, cy, r, out);
            case WARDEN_CORE -> coreBack(g, th, t, hit, cx, cy, r, out);
        }

        // 3. The item, landing on the beat.
        if (stack != null && !stack.isEmpty() && t >= hit) itemLanding(g, th, stack, t, hit, cx, cy, r, out);
        // Before the hit the item is drawn once a frame, one pixel big and off screen, so a head
        // item's skin is fetched during the build-up. Otherwise it was fetched on the hit frame
        // itself, and the clips showed a Steve face for exactly the frame that matters most.
        else if (stack != null && !stack.isEmpty()) SceneItem.draw(g, stack, -40, -40, 1, 0, 0, 0);

        // 4. In front of the item.
        g.nextStratum();
        switch (th.kind) {
            case NECRON -> necronFront(g, th, t, hit, cx, cy, r, out);
            case PHOENIX -> phoenixFront(g, th, t, hit, cx, cy, r, out, width, height);
            case EGG -> eggFront(g, th, now, t, cx, cy, r, out);
            case VOID -> voidFront(g, th, t, hit, cx, cy, r, out, width, height);
            case WARDEN -> wardenFront(g, font, th, t, hit, cx, cy, r, out, width);
            case JUDGEMENT -> judgementFront(g, th, t, hit, cx, cy, r, out, width, height);
            case FROZEN -> frozenFront(g, th, t, hit, cx, cy, r, out, width, height);
            case WARDEN_CORE -> coreFront(g, th, t, hit, cx, cy, r, out, width, height);
        }
        if (th.kind != Kind.WARDEN) frame(g, th, t, width, height, out);
        title(g, font, th, heading, item, now, t, hit, cx, cy + r * .5f, width, out);
        pose.popMatrix();
        if (th.kind == Kind.WARDEN) {
            float still = t >= WARDEN_SILENCE && t < hit ? .32f : 1f;
            frame(g, th, t, width, height, out * still, heartbeat(t, hit));
        }

        // 5. The hit itself: one short flash in the scene's light colour.
        if (flashes && t >= hit && t < hit + 160) {
            float k = 1f - (t - hit) / 160f;
            g.nextStratum();
            boolean white = th.kind == Kind.NECRON;
            float peak = switch (th.kind) { case NECRON -> .8f; case JUDGEMENT -> .5f; case WARDEN -> .24f; case WARDEN_CORE -> .32f; default -> .6f; };
            g.fill(0, 0, width, height, Draw.alpha(white ? 0xFFFFFF : th.light, peak * k * k));
        }
    }

    // ---------------------------------------------------------------- the item

    private static void itemLanding(GuiGraphicsExtractor g, Theme th, ItemStack stack, float t, int hit, float cx, float cy, float r, float out) {
        // Sized to sit inside the scene's rings the way the flat items did. The real models drew
        // larger than the flat ones at the same size, and the handle overran its box.
        float size = r * switch (th.kind) {
            case NECRON -> .36f; case PHOENIX -> .3f; case EGG -> .38f; case WARDEN -> .42f;
            case VOID, JUDGEMENT, FROZEN, WARDEN_CORE -> .34f;
        };
        if (th.kind == Kind.WARDEN) {
            wardenTotem(g, stack, t, hit, cx, cy, r, size, out);
            return;
        }
        float k = (t - hit) / 420f, scale, rot = 0, y = cy, tilt = 0;
        switch (th.kind) {
            case NECRON -> { scale = .3f + .7f * Anim.outBack(k); rot = -.1f + Mth.sin(t / 700f) * .03f; }
            case JUDGEMENT -> {
                // It teleports in: there at once, a touch too big, with a flicker sideways, and
                // settles. Nothing flies; endermen do not travel, they arrive.
                float in = seg(t, hit, hit + 280);
                scale = 1.55f - .55f * Anim.outCubic(in);
                if (t < hit + 120) { float jit = (rnd((int) (t / 40), 131) - .5f) * r * .06f; cx += jit; }
            }
            case PHOENIX, VOID, FROZEN, WARDEN_CORE -> {
                // The totem's landing: the item flies in from far off and comes at the camera,
                // overshooting a little before it settles. Both spin on the way in and land flat,
                // facing the camera; the pet lands face first.
                float in = seg(t, hit, hit + 700);
                scale = .08f + .92f * Anim.outBack(in);
                tilt = -.22f;
                y = cy - r * .18f * (1 - Anim.outCubic(in));
                if (th.kind == Kind.PHOENIX) y += Mth.sin(t / 380f) * 2f;
                else scale *= 1f + Mth.sin(t / 240f) * .03f;
            }
            case EGG -> {
                // Drops in, wobbles harder and harder, then cracks open (the gold burst) at 1.5 s.
                float drop = Anim.outBack((t - 250) / 600f), wob = seg(t, 900, 1_500);
                y = cy - r * 1.1f * (1 - drop);
                rot = Mth.sin(t / 45f) * .14f * wob * wob;
                scale = 1f + (t > 1_500 ? .14f * (1 - Anim.outCubic((t - 1_500) / 400f)) : 0);
            }
            default -> throw new IllegalStateException();
        }
        // A subpixel item can round its picture-in-picture surface to zero on exit.
        if (size * scale < 1f) return;
        // The totem's pop-out spin: two turns about the upright axis that slow to a stop, on the
        // real 3D model (SceneItem), then a slow sway so it still reads as an object, not a
        // sticker. The egg spins once, when it cracks.
        float spinFrom = th.kind == Kind.EGG ? 1_500 : hit;
        // The Judgement Core teleports in, so it does not spin.
        float turns = th.kind == Kind.EGG ? 1 : th.kind == Kind.JUDGEMENT ? 0 : 2;
        float spin = (1 - Anim.outCubic(seg(t, spinFrom, spinFrom + 950))) * turns * Mth.TWO_PI;
        boolean flat = th.kind == Kind.VOID || th.kind == Kind.PHOENIX || th.kind == Kind.FROZEN || th.kind == Kind.JUDGEMENT || th.kind == Kind.WARDEN_CORE;
        float yaw = spin + Mth.sin(t / 1_400f) * (flat ? .1f : .45f), pitch = .22f + tilt + Mth.sin(t / 1_900f) * .05f;
        g.nextStratum();
        SceneItem.draw(g, stack, cx, y, size * scale, yaw, pitch, rot);
    }

    private static void wardenTotem(GuiGraphicsExtractor g, ItemStack stack, float t, int hit,
                                    float cx, float cy, float r, float size, float out) {
        float d = t - hit, p = seg(d, 0, WARDEN_CATCH);
        // The totem gains size and yaw together on its approach. Use that first part of
        // the flight, then hold the stopped model at the front of the drop scene.
        float fly = totemApproach(.26f * p) / totemApproach(.26f);
        float depth = 1f / (1f + 6.6f * (1f - fly));
        float arc = Mth.sin(p * Mth.PI);
        float catchBounce = Mth.sin(Mth.PI * seg(d, WARDEN_CATCH, WARDEN_CATCH + 200));
        float hold = seg(d, WARDEN_CATCH, WARDEN_CATCH + 180);
        float beat = heartbeat(t, hit) * hold;
        // SceneItem is opaque, so scale it into the trace at the end.
        float itemSize = size * depth * (1f + .19f * catchBounce + .078f * beat) * out * out;
        if (itemSize < 1f) return;
        float yaw = .34f - (2.5f * Mth.TWO_PI) * (1f - fly) + .13f * hold * Mth.sin(d / 640f);
        float wobble = .11f * arc * Mth.cos(p * 8);
        float y = cy + r * (.19f * (1f - p) - .17f * arc - .07f * catchBounce - .085f * (1f - out));
        g.nextStratum();
        SceneItem.draw(g, stack, cx + r * .15f * arc, y, itemSize, yaw, .17f + wobble, wobble);
    }

    private static float totemApproach(float p) {
        // The forward part of ScreenEffectRenderer's activation curve, before it retreats.
        return Mth.sin(Mth.PI * p * (4f + p * (-13.8f + p * (25.5f + p * (-24.95f + 10.25f * p)))));
    }

    // ---------------------------------------------------------------- Necron: the seal

    private static void necronBack(GuiGraphicsExtractor g, Theme th, float t, int hit, float cx, float cy, float r, float out) {
        // Three rune rings spin in, lock, then snap shut onto the item at the hit.
        float arrive = Anim.outQuint(seg(t, 150, 1_000)), pull = (float) Math.pow(seg(t, 1_000, hit), 3);
        if (t < hit + 60) {
            for (int i = 0; i < 3; i++) {
                float rad = r * (.34f + i * .13f) * (1.6f - .6f * arrive) * (1f - .55f * pull);
                float spin = (i % 2 == 0 ? 1 : -1) * (t / 900f + i);
                int c = i == 1 ? th.main : th.light;
                float a = arrive * (1f - seg(t, hit, hit + 60)) * out;
                sprite(g, RUNE, 512, 512, cx, cy, rad * 2.27f, rad * 2.27f, spin, Draw.alpha(c, a));
            }
        } else {
            // Afterwards one ring keeps turning slowly behind the handle, faint: the seal, holding.
            float a = .3f * seg(t, hit + 200, hit + 800) * out;
            sprite(g, RUNE, 512, 512, cx, cy, r * 1.3f, r * 1.3f, t / 2_400f, Draw.alpha(th.main, a));
            sprite(g, GLOW, 64, 64, cx, cy, r * 1.1f, r * 1.1f, 0, Draw.alpha(th.main, .22f * seg(t, hit, hit + 300) * out));
        }
        float s = seg(t, hit, hit + 700);
        if (s > 0 && s < 1) {
            float d = r * (.3f + 1.9f * Anim.outCubic(s));
            sprite(g, RING, 512, 512, cx, cy, d, d, 0, Draw.alpha(th.light, (1 - s) * .9f * out));
        }
    }

    private static void necronFront(GuiGraphicsExtractor g, Theme th, float t, int hit, float cx, float cy, float r, float out) {
        if (t < hit) return;
        // Wither smoke rolling outward and up, and crimson sparks.
        for (int i = 0; i < 40; i++) {
            if (i % 20 == 0) g.nextStratum();
            float life = seg(t, hit + rnd(i, 1) * 200, hit + 1_400 + rnd(i, 2) * 900);
            if (life <= 0 || life >= 1) continue;
            float a = rnd(i, 3) * Mth.TWO_PI, sp = r * (.3f + rnd(i, 4) * .75f), o = Anim.outCubic(life);
            float x = cx + Mth.cos(a) * sp * o, y = cy + Mth.sin(a) * sp * o - life * r * .3f;
            boolean spark = i % 4 == 0;
            float size = spark ? r * .05f : r * (.12f + life * .18f);
            int c = spark ? th.main : th.deep;
            sprite(g, GLOW, 64, 64, x, y, size, size, 0, Draw.alpha(c, (1 - life) * (spark ? 1f : .75f) * out));
        }
    }

    // ---------------------------------------------------------------- Phoenix: rebirth

    /*
     * Phoenix: rebirth. Ash spirals in and catches fire, a ring of fire draws itself round and
     * burns away when the bird lands with a fire shockwave, and then a double helix of embers
     * spirals up round the head for the rest of the scene. The helix is its signature, as the
     * seal is Necron's and the orbiting ring is Void Core's. Before it the ring alone stayed on
     * screen, which Fear found bland; wings, flame spikes and a flame border were tried and cut.
     */
    private static void phoenixBack(GuiGraphicsExtractor g, Theme th, float t, int hit, float cx, float cy, float r, float out) {
        // Ash drifts in from below in a spiral, greying to fire as it nears the middle.
        for (int i = 0; i < 56; i++) {
            if (i % 24 == 0) g.nextStratum();
            float st = rnd(i, 31) * 700, k = seg(t, st, hit);
            if (k <= 0 || k >= 1) continue;
            float pull = Anim.outCubic(k), a = rnd(i, 32) * Mth.TWO_PI + pull * 3.2f;
            float d = r * (1.0f + rnd(i, 33) * .5f) * (1 - pull);
            float x = cx + Mth.cos(a) * d, y = cy + Mth.sin(a) * d * .6f + r * .45f * (1 - pull);
            int c = Draw.lerp(0x6A5A52, k > .6f ? th.light : th.main, k);
            float size = 3f + rnd(i, 34) * 3f;
            sprite(g, GLOW, 64, 64, x, y, size, size, 0, Draw.alpha(c, (.4f + .6f * k) * out));
        }
        // The ring of fire draws itself round, then burns away at the landing.
        float sweep = Anim.outCubic(seg(t, 500, 1_250)), burn = 1f - seg(t, hit, hit + 280);
        float rad = r * (.48f + .25f * Anim.outCubic(seg(t, hit, hit + 280)));
        int n = 60;
        for (int i = 0; i < n && burn > 0; i++) {
            if (i % 24 == 0) g.nextStratum();
            if (i / (float) n > sweep) break;
            float a = -Mth.HALF_PI + i / (float) n * Mth.TWO_PI;
            float flick = .75f + .25f * Mth.sin(t / 70f + i * 1.7f);
            float x = cx + Mth.cos(a) * rad, y = cy + Mth.sin(a) * rad;
            sprite(g, GLOW, 64, 64, x, y, r * .16f * flick, r * .16f * flick, 0, Draw.alpha(th.main, .55f * burn * out));
            if (i % 2 == 0) sprite(g, GLOW, 64, 64, x, y, r * .06f, r * .06f, 0, Draw.alpha(th.light, .8f * burn * out));
        }
        if (t > hit) {
            // The fire shockwave, and the glow it leaves behind the bird.
            float s = seg(t, hit, hit + 750);
            if (s < 1) {
                float d = r * (.4f + 2.1f * Anim.outCubic(s));
                sprite(g, RING, 512, 512, cx, cy, d, d, 0, Draw.alpha(th.main, (1 - s) * out));
                sprite(g, RING, 512, 512, cx, cy, d * .85f, d * .85f, 0, Draw.alpha(th.light, (1 - s) * .7f * out));
            }
            sprite(g, GLOW, 64, 64, cx, cy, r * 1.2f, r * 1.2f, 0, Draw.alpha(th.main, .3f * seg(t, hit, hit + 300) * out));
            helix(g, th, t, hit, cx, cy, r, out, false);
        }
    }

    private static void phoenixFront(GuiGraphicsExtractor g, Theme th, float t, int hit, float cx, float cy, float r, float out, int w, int h) {
        if (t > hit) helix(g, th, t, hit, cx, cy, r, out, true);
        // A few embers drift up the whole screen too.
        for (int i = 0; i < 20; i++) {
            if (i % 24 == 0) g.nextStratum();
            float st = rnd(i, 1) * 2_400, life = seg(t, st, st + 1_500 + rnd(i, 2) * 700);
            if (life <= 0 || life >= 1) continue;
            float x = rnd(i, 3) * w + Mth.sin(t / 300f + i) * 6f, y = h - 8 - life * h * .8f;
            float size = 2.5f + rnd(i, 4) * 3f;
            sprite(g, GLOW, 64, 64, x, y, size, size, 0, Draw.alpha(i % 4 == 0 ? th.light : th.main, .8f * Mth.sin(life * Mth.PI) * out));
        }
    }

    /**
     * Two strands of embers spiralling up round the head, narrowing as they rise. Like Void
     * Core's ring it is drawn in halves, the far side before the item and the near side after,
     * with the near embers larger and brighter, so the spiral wraps round the head in depth.
     */
    private static void helix(GuiGraphicsExtractor g, Theme th, float t, int hit, float cx, float cy, float r, float out, boolean near) {
        float appear = Anim.outCubic(seg(t, hit, hit + 450));
        int n = 26;
        g.nextStratum();
        for (int strand = 0; strand < 2; strand++) {
            for (int j = 0; j < n; j++) {
                float u = ((t - hit) / 1_700f + j / (float) n) % 1f;
                float phase = u * Mth.TWO_PI * 1.6f + t / 500f + strand * Mth.PI;
                float depth = Mth.sin(phase);
                if ((depth > 0) != near) continue;
                float front = (depth + 1) / 2, fade = Mth.sin(u * Mth.PI) * appear * out;
                float rad = r * (.36f - .14f * u) * appear;
                float x = cx + Mth.cos(phase) * rad, y = cy + r * .55f - u * r * 1.25f;
                float size = r * (.04f + .035f * front);
                sprite(g, GLOW, 64, 64, x, y, size * 2.4f, size * 2.4f, 0, Draw.alpha(th.main, .5f * (.4f + .6f * front) * fade));
                sprite(g, GLOW, 64, 64, x, y, size, size, 0, Draw.alpha(th.light, (.45f + .55f * front) * fade));
            }
        }
    }

    // ---------------------------------------------------------------- Golden Egg (and plain big drops): gilded

    private static void eggBack(GuiGraphicsExtractor g, Theme th, long now, float t, float cx, float cy, float r, float out) {
        float crack = 1_500;
        float rays = seg(t, 0, 700) * (1 + .7f * seg(t, crack, crack + 200) - .5f * seg(t, crack + 200, crack + 900));
        int c = th.main;
        sprite(g, RAYS, 512, 512, cx, cy, r * 2.5f, r * 2.5f, t / 4_000f, Draw.alpha(c, Math.min(1f, .75f * rays) * out));
        sprite(g, RAYS, 512, 512, cx, cy, r * 1.8f, r * 1.8f, -t / 6_000f + .3f, Draw.alpha(th.light, Math.min(1f, .45f * rays) * out));
        sprite(g, GLOW, 64, 64, cx, cy, r * 1.2f, r * 1.2f, 0, Draw.alpha(c, Math.min(1f, .3f * rays) * out));
        float s = seg(t, crack, crack + 700);
        if (s > 0 && s < 1) {
            float d = r * (.3f + 1.9f * Anim.outCubic(s));
            sprite(g, RING, 512, 512, cx, cy, d, d, 0, Draw.alpha(th.light, (1 - s) * .8f * out));
        }
    }

    private static void eggFront(GuiGraphicsExtractor g, Theme th, long now, float t, float cx, float cy, float r, float out) {
        float crack = 1_500;
        if (t < crack) return;
        // A burst of gold that arcs out and falls.
        for (int i = 0; i < 56; i++) {
            if (i % 24 == 0) g.nextStratum();
            float k = seg(t, crack, crack + 1_300 + rnd(i, 1) * 500);
            if (k <= 0 || k >= 1) continue;
            float a = rnd(i, 2) * Mth.TWO_PI, v = r * (.35f + rnd(i, 3) * .75f);
            float x = cx + Mth.cos(a) * v * Anim.outCubic(k), y = cy + Mth.sin(a) * v * Anim.outCubic(k) + r * .7f * k * k;
            float size = 3f + rnd(i, 4) * 4f;
            int c = i % 3 == 0 ? th.light : th.main;
            sprite(g, GLOW, 64, 64, x, y, size, size, 0, Draw.alpha(c, (1 - k * k) * out));
        }
        // Then a few stars keep twinkling.
        g.nextStratum();
        for (int i = 0; i < 7; i++) {
            float tw = Mth.sin(t / 300f + i * 2.1f);
            if (tw <= 0) continue;
            float x = cx + (rnd(i, 7) - .5f) * r * 1.8f, y = cy + (rnd(i, 8) - .5f) * r * 1.1f, s = r * .05f * (.6f + tw);
            int c = th.light;
            sprite(g, GLOW, 64, 64, x, y, s * 2, s * 2, 0, Draw.alpha(c, tw * tw * .7f * out));
            int ix = Math.round(x), iy = Math.round(y), is = Math.round(s);
            g.fill(ix, iy - is, ix + 1, iy + is, Draw.alpha(0xFFFFFF, tw * tw * out));
            g.fill(ix - is, iy, ix + is, iy + 1, Draw.alpha(0xFFFFFF, tw * tw * out));
        }
    }

    // ---------------------------------------------------------------- Void Core: implosion

    private static void voidBack(GuiGraphicsExtractor g, Theme th, float t, int hit, float cx, float cy, float r, float out) {
        // Specks spiral in to a point while the light drains.
        for (int i = 0; i < 80; i++) {
            if (i % 24 == 0) g.nextStratum();
            float st = rnd(i, 1) * 600, k = (float) Math.pow(seg(t, st, hit), 3);
            if (k <= 0 || k >= 1) continue;
            float a = rnd(i, 2) * Mth.TWO_PI + k * 2.2f, d = r * (1.1f + rnd(i, 3) * 1.1f) * (1 - k);
            float size = 3f + rnd(i, 4) * 3f;
            sprite(g, GLOW, 64, 64, cx + Mth.cos(a) * d, cy + Mth.sin(a) * d * .8f, size, size, 0, Draw.alpha(i % 4 == 0 ? th.light : th.main, .9f * out));
        }
        if (t >= hit) {
            sprite(g, GLOW, 64, 64, cx, cy, r * 1.2f, r * 1.2f, 0, Draw.alpha(th.main, .35f * seg(t, hit, hit + 200) * out));
            accretion(g, th, t, hit, cx, cy, r, out, false);
            float p = seg(t, hit + 80, hit + 900);
            if (p > 0 && p < 1) {
                float d = r * (.2f + 2.2f * Anim.outCubic(p));
                sprite(g, RING, 512, 512, cx, cy, d, d, 0, Draw.alpha(th.light, (1 - p) * .85f * out));
            }
        }
    }

    private static void voidFront(GuiGraphicsExtractor g, Theme th, float t, int hit, float cx, float cy, float r, float out, int w, int h) {
        if (t >= hit) accretion(g, th, t, hit, cx, cy, r, out, true);
        // Specks keep peeling off the screen edge and falling in, the whole time.
        g.nextStratum();
        float perimeter = 2f * (w + h);
        for (int i = 0; i < 30; i++) {
            float st = rnd(i, 21) * 2_600, k = seg(t, st, st + 700 + rnd(i, 22) * 500);
            if (k <= 0 || k >= 1) continue;
            float[] from = onEdge(rnd(i, 23) * perimeter, w, h);
            float pull = k * k * k, swirl = (1f - pull) * .9f, dx = from[0] - cx, dy = from[1] - cy;
            float x = cx + (dx * Mth.cos(swirl) - dy * Mth.sin(swirl)) * (1f - pull);
            float y = cy + (dx * Mth.sin(swirl) + dy * Mth.cos(swirl)) * (1f - pull);
            sprite(g, GLOW, 64, 64, x, y, 4, 4, 0, Draw.alpha(i % 3 == 0 ? th.light : th.main, Mth.sin(k * Mth.PI) * out));
        }
    }

    /**
     * The tilted ring orbiting the core, in two halves: the far half before the item and the
     * near half after it, so the ring passes behind the core and in front of it.
     */
    private static void accretion(GuiGraphicsExtractor g, Theme th, float t, int hit, float cx, float cy, float r, float out, boolean near) {
        float open = Anim.outBack(seg(t, hit, hit + 500)), spin = t / 500f;
        int n = 56;
        for (int i = 0; i < n; i++) {
            if (i % 24 == 0) g.nextStratum();
            float a = i / (float) n * Mth.TWO_PI + spin;
            if ((Mth.sin(a) > 0) != near) continue;
            float bright = .35f + .65f * (Mth.cos(a - spin * .3f) + 1) / 2;
            float x = cx + Mth.cos(a) * r * .55f * open, y = cy + Mth.sin(a) * r * .55f * .3f * open;
            sprite(g, GLOW, 64, 64, x, y, r * .09f, r * .09f, 0, Draw.alpha(th.main, .7f * bright * out));
            if (i % 2 == 0) sprite(g, GLOW, 64, 64, x, y, r * .03f, r * .03f, 0, Draw.alpha(th.light, bright * out));
        }
    }

    // ---------------------------------------------------------------- Warden Heart: cardiac arrest

    static final int WARDEN_HIT = 1_650, WARDEN_CATCH = 440, WARDEN_FLAT = 1_320,
            WARDEN_SILENCE = 1_500, HEART_PERIOD = 810;
    static final int WARDEN_FIRST = 110, WARDEN_SECOND = 405, WARDEN_THIRD = 675,
            WARDEN_FOURTH = 895, WARDEN_FIFTH = 1_075, WARDEN_LAST = 1_220;
    private static final int[] HEART_BEATS = {
            WARDEN_FIRST, WARDEN_SECOND, WARDEN_THIRD, WARDEN_FOURTH, WARDEN_FIFTH, WARDEN_LAST
    };
    private static final int[] WARDEN_BPM = {96, 116, 139, 165, 192, 224};
    private static final int WARDEN_GOLD = 0xFFC47B;

    private static float heartbeat(float t, int hit) {
        if (t >= hit) {
            float d = (t - hit) % HEART_PERIOD;
            return Math.max(heartPulse(d), .46f * heartPulse(d - 125));
        }
        float beat = 0f;
        for (int i = 0; i < HEART_BEATS.length; i++) {
            beat = Math.max(beat, (.48f + .10f * i) * heartPulse(t - HEART_BEATS[i]));
        }
        return beat * (1f - seg(t, WARDEN_FLAT, WARDEN_SILENCE));
    }

    private static float heartPulse(float since) {
        return since < 0 ? 0 : (float) Math.exp(-since / 63f);
    }

    static float wardenZoom(float t, int hit) {
        if (t < hit) return 1f + .10f * seg(t, WARDEN_THIRD, WARDEN_FLAT) + .022f * heartbeat(t, hit);
        return 1f + .14f * (1f - Anim.outCubic(seg(t, hit, hit + 310)));
    }

    static float wardenJolt(float t) {
        return t < WARDEN_FLAT ? (1.5f + 2.3f * seg(t, WARDEN_THIRD, WARDEN_LAST))
                * heartbeat(t, WARDEN_HIT) : 0f;
    }

    private static float ecgShape(float d) {
        // A wide enough peak to read in the pixel UI, even when the window is small.
        return .15f * crest((d + .27f) / .13f) - .20f * crest((d + .075f) / .050f)
                + crest(d / .085f) - .39f * crest((d - .105f) / .062f)
                + .21f * crest((d - .31f) / .17f);
    }

    private static float crest(float x) {
        return Math.abs(x) >= 2f ? 0f : (float) Math.exp(-x * x);
    }

    private static void wardenTrace(GuiGraphicsExtractor g, Theme th, float t,
                                    float cx, float cy, float r, int w, float out) {
        float width = w * .92f;
        float in = Anim.outCubic(seg(t, 30, 210));
        float pinch = Anim.outCubic(seg(t, WARDEN_FLAT, WARDEN_SILENCE));
        float fade = in * (1f - pinch * .85f);
        if (t >= WARDEN_SILENCE) return;
        if (fade <= 0) return;

        // Draw a short history, so a pulse travels across the line instead of making it all jump.
        float px = cx - width / 2f, py = cy;
        for (int i = 1; i <= 112; i++) {
            float u = i / 112f;
            float sample = t - (1f - u) * 640f;
            float wave = 0;
            for (int j = 0; j < HEART_BEATS.length; j++) {
                wave += ecgShape((sample - HEART_BEATS[j] + 30) / 158f) * (.55f + .145f * j);
            }
            float x = cx + (u - .5f) * width * (1f - .87f * pinch);
            float y = cy - wave * r * .62f * (1f - pinch);
            float edges = Math.min(1f, Math.min(u, 1f - u) * 12f);
            float a = fade * edges * out;
            if (i > 1) {
                stroke(g, px, py, x, y, 9, Draw.alpha(th.main, a * .45f));
                stroke(g, px, py, x, y, 3.7f, Draw.alpha(Draw.lerp(th.main, th.light, .58f), a));
            }
            if (i % 32 == 0) g.nextStratum();
            px = x;
            py = y;
        }
    }

    private static void wardenBack(GuiGraphicsExtractor g, Theme th, float t, int hit, float cx, float cy, float r, float out, int w, int h) {
        float beat = heartbeat(t, hit);
        if (t < hit) {
            float compression = Anim.outCubic(seg(t, WARDEN_FLAT, WARDEN_SILENCE));
            float alarm = seg(t, WARDEN_THIRD, WARDEN_LAST);
            float grid = seg(t, 35, 280) * (1f - compression) * out;
            int step = Math.max(16, Math.round(r * .19f));
            for (int x = Math.floorMod(Math.round(cx), step); x < w; x += step)
                g.fill(x, 0, x + 1, h, Draw.alpha(th.main, (.044f + .043f * alarm) * grid));
            for (int y = Math.floorMod(Math.round(cy), step); y < h; y += step)
                g.fill(0, y, w, y + 1, Draw.alpha(th.main, (.044f + .043f * alarm) * grid));
            sprite(g, VIGNETTE, 256, 160, cx, h / 2f, w, h, 0,
                    Draw.alpha(0xF51D37, (.23f * beat + alarm * (.20f + .42f * beat)) * grid));
            g.nextStratum();
            wardenLeadIn(g, th, t, cx, cy, r, w, h, out);
            wardenTrace(g, th, t, cx, cy, r, w, out);

            // The flatline collapses to one electrode in the center before the shock.
            float charge = compression;
            if (charge > 0) {
                float gap = (1f - compression) * w * .46f;
                float a = charge * out;
                stroke(g, cx - gap, cy, cx + gap, cy, 9, Draw.alpha(th.main, a * .70f));
                sprite(g, GLOW, 64, 64, cx, cy, r * (.38f + .3f * (1f - charge)), r * .33f, 0,
                        Draw.alpha(th.main, a * .66f));
                sprite(g, GLOW, 64, 64, cx, cy, 15, 15, 0, Draw.alpha(th.light, a));
            }
            if (t >= WARDEN_SILENCE) {
                g.nextStratum();
                g.fill(-40, -40, w + 40, h + 40, Draw.alpha(0x080104, .89f * out));
            }
            return;
        }

        float d = t - hit;
        float impact = (float) Math.exp(-d / 210f);
        glowHeart(g, th, cx, cy, r, beat, impact, out);
        float caught = seg(d, WARDEN_CATCH, WARDEN_CATCH + 220);
        if (d >= WARDEN_CATCH && caught < 1f) {
            sprite(g, GLOW, 64, 64, cx, cy, r * 1.25f, r * .81f, 0,
                    Draw.alpha(WARDEN_GOLD, .55f * (1f - caught) * out));
        }
        g.nextStratum();
        if (d < 620) wardenRestart(g, th, d, cx, cy, r, out, w);
        wardenRemnant(g, th, d, cx, cy, r, beat, out);
    }

    private static void wardenLeadIn(GuiGraphicsExtractor g, Theme th, float t, float cx, float cy,
                                     float r, int w, int h, float out) {
        if (t < WARDEN_THIRD || t >= WARDEN_FLAT) return;
        // Each red contact takes a shorter trip in. Leave the center clear for the ECG.
        for (int i = 0; i < 4; i++) {
            float age = seg(t, HEART_BEATS[i + 2], HEART_BEATS[i + 2] + 270);
            if (age <= 0 || age >= 1) continue;
            float side = i % 2 == 0 ? -1f : 1f;
            float x = cx + side * w * .49f, y = cy + (i < 2 ? -.76f : .68f) * r;
            float endX = cx + side * r * (.93f - .155f * i), endY = cy + (y - cy) * .34f;
            float front = Anim.outCubic(age);
            float jointX = Mth.lerp(front, x, endX), jointY = Mth.lerp(front, y, endY);
            float a = (1f - age) * (.57f + i * .10f) * out;
            stroke(g, x, y, jointX, y, 15, Draw.alpha(th.main, a));
            stroke(g, jointX, y, jointX, jointY, 13, Draw.alpha(th.main, a));
            stroke(g, x, y, jointX, y, 4, Draw.alpha(0xFF7789, a));
            stroke(g, jointX, y, jointX, jointY, 4, Draw.alpha(0xFF7789, a));
            sprite(g, GLOW, 64, 64, jointX, jointY, r * .31f, r * .31f, 0, Draw.alpha(th.main, a));
        }
    }

    private static void glowHeart(GuiGraphicsExtractor g, Theme th, float cx, float cy, float r,
                                  float beat, float impact, float out) {
        sprite(g, GLOW, 64, 64, cx, cy, r * (1.55f + .66f * impact), r * (1.33f + .57f * impact), 0,
                Draw.alpha(th.main, (.37f + .29f * beat + .27f * impact) * out));
        sprite(g, GLOW, 64, 64, cx, cy, r * (1.34f + .65f * impact), r * (.88f + .37f * impact), 0,
                Draw.alpha(WARDEN_GOLD, (.28f + .47f * impact + .20f * beat) * out));
    }

    private static void wardenRestart(GuiGraphicsExtractor g, Theme th, float d, float cx, float cy, float r, float out, int w) {
        float flare = (1f - Anim.outCubic(seg(d, 30, 390))) * out;
        sprite(g, GLOW, 64, 64, cx, cy, w * 1.25f, r * .36f, 0, Draw.alpha(0xFF7353, flare));
        sprite(g, GLOW, 64, 64, cx, cy, w * .96f, r * .085f, 0, Draw.alpha(0xFFF1D9, flare));
        // The release splits along two diagonals like an enlarged ECG spike. The forks follow
        // fixed paths from the heart; their tips travel out instead of redrawing each frame.
        float travel = .21f + .79f * Anim.outCubic(d / 240f);
        float a = (1f - seg(d, 140, 620)) * out;
        for (int i = 0; i < 6; i++) {
            float dir = i < 3 ? -1f : 1f;
            float lane = i % 3;
            float endX = cx + dir * r * (1.05f + .48f * lane) * travel;
            float endY = cy + dir * r * (1.08f - .90f * lane) * travel;
            restartFork(g, th, cx, cy, endX, endY, r, i, a);
        }
    }

    private static void restartFork(GuiGraphicsExtractor g, Theme th, float x0, float y0, float x1, float y1,
                                    float r, int id, float a) {
        float lastX = x0, lastY = y0;
        for (int i = 1; i <= 6; i++) {
            float k = i / 6f;
            float offset = i == 6 ? 0 : (rnd(id * 9 + i, 245) - .5f) * r * .29f * Mth.sin(Mth.PI * k);
            float x = Mth.lerp(k, x0, x1), y = Mth.lerp(k, y0, y1) + offset;
            boolean lead = id % 3 == 0;
            float light = a * (1f - k * .55f);
            stroke(g, lastX, lastY, x, y, lead ? 32 : 22, Draw.alpha(th.main, light * .86f));
            stroke(g, lastX, lastY, x, y, lead ? 8 : 5, Draw.alpha(lead ? 0xFFF1D9 : 0xFFD895, light));
            if (i == 4) {
                float tipX = x + (x1 - x) * .62f, tipY = y + (y1 - y) * .6f + r * (id < 3 ? -.31f : .31f);
                stroke(g, x, y, tipX, tipY, 10, Draw.alpha(th.main, light * .85f));
                stroke(g, x, y, tipX, tipY, 3, Draw.alpha(0xFFA7A2, light));
            }
            lastX = x;
            lastY = y;
        }
    }

    private static void wardenRemnant(GuiGraphicsExtractor g, Theme th, float d, float cx, float cy,
                                      float r, float beat, float out) {
        float hold = Anim.outCubic(seg(d, 280, 880)) * out;
        if (hold <= 0) return;
        // The split ECG becomes a steady pair of leads around the item. They climb on a beat
        // and fall back into place without sending another wave through the whole scene.
        float reach = r * (1.02f + .14f * beat), light = hold * (.43f + .43f * beat);
        for (int side = -1; side <= 1; side += 2) {
            float start = cx + side * r * .24f, knee = cx + side * r * .45f;
            float next = cx + side * r * .66f, tip = cx + side * reach;
            float y = cy - side * r * (.22f + .13f * beat);
            float tail = cy + side * r * .11f;
            stroke(g, start, cy, knee, y, 15, Draw.alpha(th.main, light));
            stroke(g, start, cy, knee, y, 5, Draw.alpha(0xFFAE86, light));
            stroke(g, knee, y, next, tail, 6, Draw.alpha(WARDEN_GOLD, light));
            stroke(g, next, tail, tip, tail, 5, Draw.alpha(WARDEN_GOLD, light * .80f));
            sprite(g, GLOW, 64, 64, knee, y, 12, 12, 0, Draw.alpha(th.light, light * .58f));
        }
        for (int i = 0; i < 48; i++) {
            if (i == 24) g.nextStratum();
            float life = (d / (1_300f + 1_100f * rnd(i, 249)) + rnd(i, 247)) % 1f;
            float a = Mth.sin(life * Mth.PI) * hold * (.54f + .24f * beat);
            float off = (rnd(i, 246) - .5f) * r * 2.65f;
            int x = Math.round(cx + off + Mth.sin(i + life * 4) * r * .095f);
            int y = Math.round(cy + r * (.55f - 1.54f * life) + rnd(i, 248) * r * .21f);
            int size = i % 5 == 0 ? 3 : 2;
            g.fill(x, y, x + size, y + size, Draw.alpha(i % 3 == 0 ? th.main : WARDEN_GOLD, a));
        }
    }

    private static void wardenReadout(GuiGraphicsExtractor g, Font font, Theme th, float t, int hit,
                                      float r, float out, int w) {
        if (t < WARDEN_FIRST || (t >= WARDEN_SILENCE && t < hit + 680)) return;
        String reading = "73";
        float a = .62f * out;
        if (t < hit) {
            int last = 0;
            for (int i = 0; i < HEART_BEATS.length; i++) if (t >= HEART_BEATS[i]) last = i;
            reading = t >= WARDEN_FLAT ? "---" : String.valueOf(WARDEN_BPM[last]);
            a = out * Anim.outCubic(seg(t, WARDEN_FIRST, 330)) * (.62f + .38f * heartbeat(t, hit));
        } else {
            a *= Anim.outCubic(seg(t, hit + 680, hit + 1_040));
        }
        g.nextStratum();
        var pose = g.pose();
        pose.pushMatrix();
        pose.translate(w * .94f, Math.max(12f, r * .12f));
        pose.scale(1.55f, 1.55f);
        String text = "\u2665 " + reading;
        Draw.text(g, font, text, -font.width(text), 0, Draw.alpha(th.light, a));
        pose.popMatrix();
    }

    private static void wardenFront(GuiGraphicsExtractor g, Font font, Theme th, float t, int hit,
                                    float cx, float cy, float r, float out, int w) {
        wardenReadout(g, font, th, t, hit, r, out, w);
        float d = t - hit;
        if (d < 0 || d > 1_470) return;
        for (int i = 0; i < 96; i++) {
            if (i % 24 == 0) g.nextStratum();
            float k = seg(d, 0, 580 + rnd(i, 211) * 890);
            if (k >= 1) continue;
            float u = Anim.outCubic(k);
            float angle = rnd(i, 212) * Mth.TWO_PI;
            float dx = Mth.cos(angle), dy = Mth.sin(angle);
            float v = rnd(i, 213);
            float travel = r * (.29f + (.58f + 2.13f * v) * u);
            float x = cx + dx * travel;
            float y = cy + dy * travel * .68f + r * .23f * k * k;
            int color = i % 4 == 0 ? th.main : i % 4 == 1 ? 0xFFE6B2 : 0xFFAA63;
            float a = seg(d, 0, 43) * (1f - k) * out;
            if (i < 30 && d < 440) {
                float tail = r * (.19f + .22f * v) * (1f - u);
                stroke(g, x, y, x - dx * tail, y - dy * tail, 7, Draw.alpha(color, a));
            } else {
                int px = Math.round(x), py = Math.round(y), size = i % 5 == 0 ? 3 : 2;
                g.fill(px, py, px + size, py + size, Draw.alpha(color, a));
            }
        }
    }

    // ---------------------------------------------------------------- Judgement Core: the teleport

    /*
     * Judgement Core drops from the Seraphs, the Enderman slayer bosses, so its scene is an
     * Enderman's. The dark fills with portal particles, the purple pixel squares Minecraft draws
     * round endermen, and a pair of magenta eyes opens and stares. Then it teleports, seven
     * times, spiralling in and faster each time, every blink jolting the screen. The eyes snap
     * open again, huge, dead centre, as the whole scene zooms in on you with a scream; they slam
     * shut and everything cuts to black and silence. Then the hit: a pillar of purple erupts,
     * three shockwaves, a storm of particles flung out, the scene punches back out, and the core
     * slams in oversized and snaps to size. After, the eyes fade back in faintly above it,
     * watching.
     *
     * The first design was a star drawn in a circle, which Fear said had nothing to do with the
     * Enderman slayer. The first Enderman pass had four slow teleports and a small hit; he liked
     * the idea but it lacked the punch, so the build-up now accelerates and the hit stacks
     * everything on one frame after a hard cut to black.
     */
    /** When each teleport lands. The gaps shrink from 250 ms to 80. */
    private static final int[] BLINKS = {650, 900, 1_100, 1_260, 1_390, 1_490, 1_570};
    private static final int EYE = 0xE36BFF;
    /** The eyes reopen huge here; the cut to black follows. */
    static final int STARE = 1_620, BLACKOUT = 1_740;

    /** The zoom the whole scene takes: in on the stare, then a punch back out on the hit. */
    static float judgementZoom(float t, int hit) {
        if (t < hit) return 1f + .07f * Anim.outCubic(seg(t, STARE, BLACKOUT));
        return 1f + .1f * (1f - Anim.outCubic(seg(t, hit, hit + 350)));
    }

    /** Shake for every blink, growing as they come faster. */
    static float judgementJolt(float t) {
        float j = 0;
        for (int i = 0; i < BLINKS.length; i++) if (t >= BLINKS[i]) j += (1.2f + i * .35f) * (float) Math.exp(-(t - BLINKS[i]) / 70f);
        if (t >= STARE && t < BLACKOUT) j += 1.5f;
        return j;
    }

    private static void eyes(GuiGraphicsExtractor g, Theme th, float cx, float ey, float r, float size, float open, float a) {
        if (open <= 0 || a <= 0) return;
        float sep = r * .19f * size, ew = r * .24f * size, eh = r * .055f * size * open;
        for (int side = -1; side <= 1; side += 2) {
            float ex = cx + side * sep;
            sprite(g, GLOW, 64, 64, ex, ey, ew * 2.2f, eh * 5f, 0, Draw.alpha(EYE, .55f * a));
            sprite(g, GLOW, 64, 64, ex, ey, ew * 1.1f, eh * 1.6f, 0, Draw.alpha(th.light, a));
            int x0 = Math.round(ex - ew / 2), x1 = Math.round(ex + ew / 2), y0 = Math.round(ey - eh / 2), y1 = Math.max(y0 + 1, Math.round(ey + eh / 2));
            g.fill(x0, y0, x1, y1, Draw.alpha(EYE, a));
            g.fill(x0 + 2, y0, x1 - 2, y1, Draw.alpha(th.light, .85f * a));
        }
    }

    private static void judgementBack(GuiGraphicsExtractor g, Theme th, float t, int hit, float cx, float cy, float r, float out) {
        float gather = seg(t, BLINKS[3], STARE);
        g.nextStratum();
        if (t < hit) sprite(g, GLOW, 64, 64, cx, cy, r * (.4f + .6f * gather), r * (.4f + .6f * gather), 0, Draw.alpha(th.main, (.15f + .5f * gather) * out));
        // The eyes: open and stare, gone at the first teleport; back huge in the middle for the
        // stare before the hit; and faint above the core afterwards, still watching.
        eyes(g, th, cx, cy - r * .12f, r, 1f, Anim.outBack(seg(t, 250, 520)), (1f - seg(t, BLINKS[0] - 60, BLINKS[0])) * out);
        if (t >= STARE && t < BLACKOUT) eyes(g, th, cx, cy - r * .05f, r, 2.3f, Anim.outBack(seg(t, STARE, STARE + 70)), out);
        if (t >= hit) eyes(g, th, cx, cy - r * .62f, r, .8f, Anim.outCubic(seg(t, hit + 500, hit + 900)), .35f * out);
        // The teleports, spiralling in.
        for (int i = 0; i < BLINKS.length; i++) {
            float ang = i * 2.35f - 1.2f, rad = r * (1.35f - .14f * i);
            blink(g, th, t, BLINKS[i], cx + Mth.cos(ang) * rad * 1.1f, cy + Mth.sin(ang) * rad * .7f, r, 1f + .08f * i, out);
        }
        if (t < hit) return;
        // The hit: a pillar of purple the height of the screen, three shockwaves, and light.
        float k = seg(t, hit, hit + 550);
        if (k < 1) {
            float wide = r * (.7f * (1 - Anim.outCubic(k)) + .05f);
            sprite(g, GLOW, 64, 64, cx, cy, wide * 3f, r * 5f, 0, Draw.alpha(th.main, .7f * (1 - k) * out));
            sprite(g, GLOW, 64, 64, cx, cy, wide, r * 4.5f, 0, Draw.alpha(0xFFFFFF, (1 - k) * out));
        }
        for (int i = 0; i < 3; i++) {
            float s = seg(t, hit + i * 70, hit + i * 70 + 700);
            if (s <= 0 || s >= 1) continue;
            float d = r * (.3f + (2.8f - i * .4f) * Anim.outCubic(s));
            sprite(g, RING, 512, 512, cx, cy, d, d, 0, Draw.alpha(i == 1 ? th.main : th.light, (1 - s) * out));
        }
        sprite(g, GLOW, 64, 64, cx, cy, r * 1.4f, r * 1.4f, 0, Draw.alpha(th.main, (.3f + .35f * (1 - seg(t, hit, hit + 600))) * out));
    }

    /**
     * One teleport at (x, y): a tall purple streak that snaps in and thins away, and a burst of
     * portal particles thrown out from it.
     */
    private static void blink(GuiGraphicsExtractor g, Theme th, float t, float at, float x, float y, float r, float size, float out) {
        float k = seg(t, at, at + 380);
        if (k <= 0 || k >= 1) return;
        float fade = (1 - k) * (1 - k) * out, tall = r * .9f * size * (1 - .3f * k), wide = r * .1f * size * (1 - .7f * k);
        g.nextStratum();
        sprite(g, GLOW, 64, 64, x, y, wide * 4f, tall * 1.2f, 0, Draw.alpha(th.main, .65f * fade));
        sprite(g, GLOW, 64, 64, x, y, wide, tall, 0, Draw.alpha(th.light, fade));
        for (int i = 0; i < 24; i++) {
            int id = (int) at + i;
            float a = rnd(id, 111) * Mth.TWO_PI, v = r * size * (.12f + .3f * rnd(id, 112)) * Anim.outCubic(k);
            square(g, x + Mth.cos(a) * v, y + Mth.sin(a) * v - k * r * .1f, rnd(id, 113) > .6f ? 3 : 2, id, (1 - k) * out);
        }
    }

    /** A portal particle: a pixel square in one of the enderman's purples, crisp, not a glow. */
    private static void square(GuiGraphicsExtractor g, float x, float y, int size, int id, float a) {
        int c = Draw.lerp(0x6A1FA8, 0xF0B8FF, rnd(id, 114));
        int ix = Math.round(x), iy = Math.round(y), s = size * 2;
        g.fill(ix, iy, ix + s, iy + s, Draw.alpha(c, a));
    }

    private static void judgementFront(GuiGraphicsExtractor g, Theme th, float t, int hit, float cx, float cy, float r, float out, int w, int h) {
        g.nextStratum();
        for (int i = 0; i < 110; i++) {
            if (i % 40 == 0) g.nextStratum();
            // Each particle drifts in a loop round its own spot and is pulled into the middle as
            // the teleports close in; after the hit they swirl up round the core.
            float hx = (rnd(i, 121) - .5f) * w * 1.05f, hy = (rnd(i, 122) - .5f) * h * 1.05f;
            float drift = t / (600f + rnd(i, 123) * 500f) + i;
            float x = cx + hx + Mth.cos(drift) * 6, y = cy + hy + Mth.sin(drift * 1.3f) * 6;
            float pull = (float) Math.pow(seg(t, BLINKS[2], STARE), 2);
            x += (cx - x) * pull; y += (cy - y) * pull;
            float a = seg(t, rnd(i, 124) * 400, rnd(i, 124) * 400 + 300) * out;
            if (t >= hit) {
                float life = ((t - hit) / (1_400f + rnd(i, 125) * 900f) + rnd(i, 126)) % 1f, ang = rnd(i, 127) * Mth.TWO_PI + life * 2.5f;
                float rad = r * (.25f + .7f * life);
                x = cx + Mth.cos(ang) * rad; y = cy + Mth.sin(ang) * rad * .7f - life * r * .3f;
                a = Mth.sin(life * Mth.PI) * seg(t, hit + 300, hit + 700) * out;
            }
            square(g, x, y, rnd(i, 128) > .7f ? 3 : 2, i, a * .9f);
        }
        if (t >= hit) {
            // The storm: particles flung out by the hit, falling as they slow.
            g.nextStratum();
            for (int i = 0; i < 130; i++) {
                if (i % 45 == 0) g.nextStratum();
                float k = seg(t, hit, hit + 800 + rnd(i, 141) * 700);
                if (k >= 1) continue;
                // Thrown from the core's edge, not its middle, so they never cover it.
                float a = rnd(i, 142) * Mth.TWO_PI, v = r * .28f + r * (.3f + rnd(i, 143) * 1.8f) * Anim.outCubic(k);
                square(g, cx + Mth.cos(a) * v, cy + Mth.sin(a) * v + r * .5f * k * k, rnd(i, 144) > .5f ? 3 : 2, i + 500, (1 - k) * out);
            }
            // Speed lines, racing outward.
            float sl = seg(t, hit, hit + 380);
            if (sl < 1) {
                g.nextStratum();
                for (int i = 0; i < 26; i++) {
                    float a = rnd(i, 151) * Mth.TWO_PI, d0 = r * (.35f + 1.6f * Anim.outCubic(sl)), d1 = d0 + r * (.35f + .3f * rnd(i, 152)) * (1 - sl);
                    stroke(g, cx + Mth.cos(a) * d0, cy + Mth.sin(a) * d0, cx + Mth.cos(a) * d1, cy + Mth.sin(a) * d1, 6, Draw.alpha(th.light, (1 - sl) * out));
                }
            }
        }
        // The cut to black: the eyes slam shut and there is nothing until the hit.
        if (t >= BLACKOUT && t < hit) {
            g.nextStratum();
            g.fill(-40, -40, w + 40, h + 40, Draw.alpha(0x020005, .93f * out));
        }
    }

    // ---------------------------------------------------------------- Frozen Core: the shatter

    /*
     * Frozen Core: the cold comes in. Frost creeps over the screen from every edge while a
     * snowflake grows in the middle, arms first, then each pair of side branches, chiming as it
     * goes. Just before the hit the falling snow stops dead in the air and the flake flickers,
     * then it shatters into ice shards flying out, the core comes through the middle, and the
     * snow starts again. A faint ghost of the flake keeps turning behind the core.
     */
    private static void frozenBack(GuiGraphicsExtractor g, Theme th, float t, int hit, float cx, float cy, float r, float out) {
        float rot = t / 5_000f;
        if (t < hit) {
            float flicker = t > hit - 250 ? .75f + .25f * Mth.sin(t / 16f) : 1f;
            snowflake(g, th, t, cx, cy, r * .62f, rot, Math.min(1f, .85f + .15f * seg(t, 1_000, hit)) * flicker * out, true);
            sprite(g, GLOW, 64, 64, cx, cy, r * 1.1f, r * 1.1f, 0, Draw.alpha(th.main, .4f * seg(t, 300, hit) * out));
            sprite(g, GLOW, 64, 64, cx, cy, r * .3f, r * .3f, 0, Draw.alpha(0xFFFFFF, .7f * seg(t, 300, hit) * out));
            return;
        }
        // Afterwards: a faint, larger ghost of the flake turning behind the core, and a cold glow.
        snowflake(g, th, t, cx, cy, r * .8f, rot * .6f, .22f * seg(t, hit + 300, hit + 1_000) * out, false);
        sprite(g, GLOW, 64, 64, cx, cy, r * 1.15f, r * 1.15f, 0, Draw.alpha(th.main, .3f * seg(t, hit, hit + 250) * out));
        float s = seg(t, hit, hit + 750);
        if (s < 1) {
            float d = r * (.3f + 2.1f * Anim.outCubic(s));
            sprite(g, RING, 512, 512, cx, cy, d, d, 0, Draw.alpha(th.light, (1 - s) * .9f * out));
        }
    }

    /**
     * A six-armed snowflake of strokes: a small hexagon at the heart, six arms, and three pairs
     * of side branches on each arm. growing draws it as it grows, on the scene's clock; the
     * ghost after the shatter is drawn whole.
     */
    private static void snowflake(GuiGraphicsExtractor g, Theme th, float t, float cx, float cy, float len, float rot, float a, boolean growing) {
        if (a <= 0) return;
        float arm = growing ? Anim.outCubic(seg(t, 250, 1_000)) : 1, hex = growing ? Anim.outCubic(seg(t, 400, 700)) : 1;
        float[] at = {.32f, .55f, .76f}, size = {.34f, .26f, .15f};
        g.nextStratum();
        for (int i = 0; i < 6; i++) {
            float d = -Mth.HALF_PI + i * Mth.PI / 3 + rot, dx = Mth.cos(d), dy = Mth.sin(d);
            if (arm > 0) {
                float ex = cx + dx * len * arm, ey = cy + dy * len * arm;
                stroke(g, cx, cy, ex, ey, 18, Draw.alpha(th.main, .55f * a));
                stroke(g, cx, cy, ex, ey, 6, Draw.alpha(th.light, a));
                if (growing && arm < 1) sprite(g, GLOW, 64, 64, ex, ey, 10, 10, 0, Draw.alpha(0xFFFFFF, a));
            }
            if (hex > 0) {
                float d2 = d + Mth.PI / 3, hr = len * .2f;
                float x0 = cx + dx * hr, y0 = cy + dy * hr;
                float x1 = x0 + (cx + Mth.cos(d2) * hr - x0) * hex, y1 = y0 + (cy + Mth.sin(d2) * hr - y0) * hex;
                stroke(g, x0, y0, x1, y1, 5, Draw.alpha(th.light, .85f * a));
            }
            for (int j = 0; j < 3; j++) {
                float b = growing ? Anim.outBack(seg(t, 600 + j * 220, 600 + j * 220 + 350)) : 1;
                if (b <= 0 || arm < at[j]) continue;
                float bx = cx + dx * len * at[j], by = cy + dy * len * at[j], bl = len * size[j] * b;
                for (int side = -1; side <= 1; side += 2) {
                    float bd = d + side * Mth.PI / 3;
                    float ex = bx + Mth.cos(bd) * bl, ey = by + Mth.sin(bd) * bl;
                    stroke(g, bx, by, ex, ey, 13, Draw.alpha(th.main, .45f * a));
                    stroke(g, bx, by, ex, ey, 4.5f, Draw.alpha(th.light, .95f * a));
                }
            }
        }
    }

    private static void frozenFront(GuiGraphicsExtractor g, Theme th, float t, int hit, float cx, float cy, float r, float out, int w, int h) {
        // Snow, on its own clock: it slows to a stop in the last moments before the shatter,
        // hangs, and falls again after. The stillness is the held breath before the hit.
        float stop = hit - 350;
        float snow = t < stop ? t : t < hit ? stop + (t - stop) * .05f : stop + 350 * .05f + (t - hit);
        g.nextStratum();
        for (int i = 0; i < 36; i++) {
            if (i == 18) g.nextStratum();
            float speed = .025f + rnd(i, 71) * .03f, size = 2f + rnd(i, 72) * 3f;
            float y = (rnd(i, 73) * (h + 20) + snow * speed) % (h + 20) - 10;
            float x = rnd(i, 74) * w + Mth.sin(snow / 900f + i) * 10f;
            sprite(g, GLOW, 64, 64, x, y, size, size, 0, Draw.alpha(th.light, .75f * seg(t, 0, 600) * out));
        }
        // Frost creeps in from every edge: the texture starts oversized, frost off screen, and shrinks.
        float creep = Anim.outCubic(seg(t, 0, 1_400));
        float fs = 1.5f - .5f * creep;
        g.nextStratum();
        sprite(g, FROST, 512, 320, w / 2f, h / 2f, w * fs, h * fs, 0, Draw.alpha(th.light, .8f * creep * out));
        if (t < hit) return;
        // The shatter: shards of the flake fly out turning, slow, and fall.
        g.nextStratum();
        for (int i = 0; i < 48; i++) {
            if (i % 24 == 0) g.nextStratum();
            float k = seg(t, hit, hit + 900 + rnd(i, 81) * 600);
            if (k >= 1) continue;
            float a = rnd(i, 82) * Mth.TWO_PI, v = r * (.5f + rnd(i, 83) * 1.1f), o = Anim.outCubic(k);
            float x = cx + Mth.cos(a) * v * o, y = cy + Mth.sin(a) * v * o + r * .5f * k * k;
            float size = r * (.1f + rnd(i, 84) * .16f), spin = a + Mth.HALF_PI + (rnd(i, 85) - .5f) * 8f * k;
            sprite(g, SHARD, 64, 64, x, y, size, size, spin, Draw.alpha(i % 3 == 0 ? 0xFFFFFF : th.light, (1 - k * k) * out));
        }
        // And fine ice dust thrown wider and faster than the shards.
        g.nextStratum();
        for (int i = 0; i < 30; i++) {
            float k = seg(t, hit, hit + 600 + rnd(i, 86) * 400);
            if (k >= 1) continue;
            float a = rnd(i, 87) * Mth.TWO_PI, v = r * (.9f + rnd(i, 88) * 1.3f), o = Anim.outQuint(k);
            sprite(g, GLOW, 64, 64, cx + Mth.cos(a) * v * o, cy + Mth.sin(a) * v * o, 4, 4, 0, Draw.alpha(0xFFFFFF, (1 - k) * out));
        }
        // Then a few glints catch in the frost.
        g.nextStratum();
        for (int i = 0; i < 8; i++) {
            float tw = Mth.sin(t / 340f + i * 2.3f);
            if (tw <= 0 || t < hit + 400) continue;
            float[] p = onEdge(rnd(i, 91) * 2f * (w + h), w, h);
            float x = p[0] + (cx - p[0]) * (.06f + rnd(i, 92) * .08f), y = p[1] + (cy - p[1]) * (.06f + rnd(i, 92) * .1f);
            float s = 5f * (.6f + tw);
            sprite(g, GLOW, 64, 64, x, y, s * 2, s * 2, 0, Draw.alpha(th.light, tw * tw * .7f * out));
            int ix = Math.round(x), iy = Math.round(y), is = Math.round(s);
            g.fill(ix, iy - is, ix + 1, iy + is, Draw.alpha(0xFFFFFF, tw * tw * out));
            g.fill(ix - is, iy, ix + is, iy + 1, Draw.alpha(0xFFFFFF, tw * tw * out));
        }
    }

    // ---------------------------------------------------------------- Warden Core: the sonic boom

    /*
     * Warden Core: the Warden's own attack. In the dark, rings rush out of the middle as if
     * you were flying down a tunnel, closer together and faster as the charge builds, while
     * sculk souls stream the other way, into the middle. The hit is the sonic boom: five rings
     * fired out back to back, a cyan flash, a shake, and the core flying in with the totem's
     * spin. After, a slow tunnel keeps pulsing out from behind it. Deep navy and electric
     * cyan, so it never reads as Warden Heart's teal veins and heartbeat.
     */
    private static void coreBack(GuiGraphicsExtractor g, Theme th, float t, int hit, float cx, float cy, float r, float out) {
        g.nextStratum();
        if (t < hit) {
            // The tunnel: each ring is born small in the middle and grows past the screen. They
            // are born faster as the charge builds, so they crowd together into the boom.
            float charge = seg(t, 150, hit);
            for (int i = 0; i < 14; i++) {
                // Ring i's birth time, closing from 260 ms apart to 60 ms apart.
                float born = 150 + hit * (1 - (float) Math.pow(1 - i / 14f, 1.6f)) * .92f;
                float life = seg(t, born, born + 700 - 350 * charge);
                if (life <= 0 || life >= 1) continue;
                float d = r * .1f * (float) Math.pow(30, life);
                float a = Mth.sin(life * Mth.PI) * (.35f + .5f * charge) * out;
                sprite(g, RING, 512, 512, cx, cy, d, d, 0, Draw.alpha(i % 3 == 0 ? th.light : th.main, a));
            }
            // The charge gathering in the middle.
            sprite(g, GLOW, 64, 64, cx, cy, r * (.2f + .7f * charge), r * (.2f + .7f * charge), 0, Draw.alpha(th.main, (.2f + .6f * charge * charge) * out));
            sprite(g, GLOW, 64, 64, cx, cy, r * .2f * charge, r * .2f * charge, 0, Draw.alpha(0xFFFFFF, charge * charge * out));
            return;
        }
        // The boom: five rings out one after another.
        for (int i = 0; i < 5; i++) {
            float s = seg(t, hit + i * 50, hit + i * 50 + 650);
            if (s <= 0 || s >= 1) continue;
            float d = r * (.3f + (2.6f - i * .3f) * Anim.outCubic(s));
            sprite(g, RING, 512, 512, cx, cy, d, d, 0, Draw.alpha(i % 2 == 0 ? th.light : th.main, (1 - s) * (1 - i * .12f) * out));
        }
        // Afterwards the tunnel keeps going behind the core, slow and faint.
        for (int i = 0; i < 4; i++) {
            float life = ((t - hit) / 1_800f + i / 4f) % 1f;
            float d = r * .35f * (float) Math.pow(5, life);
            sprite(g, RING, 512, 512, cx, cy, d, d, 0, Draw.alpha(th.main, Mth.sin(life * Mth.PI) * .35f * seg(t, hit + 300, hit + 900) * out));
        }
        sprite(g, GLOW, 64, 64, cx, cy, r * 1.3f, r * 1.3f, 0, Draw.alpha(th.main, .35f * seg(t, hit, hit + 200) * out));
    }

    private static void coreFront(GuiGraphicsExtractor g, Theme th, float t, int hit, float cx, float cy, float r, float out, int w, int h) {
        g.nextStratum();
        if (t < hit) {
            // Souls streaming in from all round, faster as they near the middle.
            for (int i = 0; i < 40; i++) {
                float st = rnd(i, 101) * (hit - 500), k = seg(t, st, st + 600);
                if (k <= 0 || k >= 1) continue;
                float a = rnd(i, 102) * Mth.TWO_PI, d = r * (1.6f + rnd(i, 103) * .8f) * (1 - k * k);
                float x = cx + Mth.cos(a) * d, y = cy + Mth.sin(a) * d, tail = r * .12f * k;
                stroke(g, x + Mth.cos(a) * tail, y + Mth.sin(a) * tail, x, y, 6, Draw.alpha(th.main, .7f * k * out));
                sprite(g, GLOW, 64, 64, x, y, 5, 5, 0, Draw.alpha(th.light, k * out));
            }
            return;
        }
        // The boom throws sparks out, streaked along their flight.
        for (int i = 0; i < 30; i++) {
            float k = seg(t, hit, hit + 450 + rnd(i, 104) * 400);
            if (k >= 1) continue;
            float a = rnd(i, 105) * Mth.TWO_PI, v = r * (.4f + rnd(i, 106) * 1.5f) * Anim.outQuint(k);
            stroke(g, cx + Mth.cos(a) * v * .8f, cy + Mth.sin(a) * v * .8f, cx + Mth.cos(a) * v, cy + Mth.sin(a) * v, 5, Draw.alpha(th.light, (1 - k) * out));
        }
        // Then a few motes orbit the core.
        for (int i = 0; i < 10; i++) {
            float a = (t - hit) / 1_300f * (i % 2 == 0 ? 1 : -1) + i * Mth.TWO_PI / 10, rad = r * (.42f + .08f * (i % 3));
            float x = cx + Mth.cos(a) * rad, y = cy + Mth.sin(a) * rad * .35f;
            sprite(g, GLOW, 64, 64, x, y, 6, 6, 0, Draw.alpha(th.light, .8f * seg(t, hit + 200, hit + 700) * out));
        }
    }

    // ---------------------------------------------------------------- the border

    /**
     * One clean, unbroken line just inside the screen edge, with a soft glow fading inward,
     * in the scene's colours: a light core over a glow in the main colour that breathes. It
     * draws out from the middle of each side and meets itself at the corners.
     *
     * Three borders came before this one. The first was hundreds of three-pixel strips a
     * frame, which cost FPS and looked like noise. Then a notched double rule with ornamented
     * corners, then a band of scrolling flame tongues on it for Phoenix. Fear called both
     * busy and low quality, and asked for one sleek line. Each side here is one textured quad
     * per layer.
     */
    private static void frame(GuiGraphicsExtractor g, Theme th, float t, int w, int h, float out) { frame(g, th, t, w, h, out, 0f); }

    /** pulse, 0 to 1, lights the border up from outside the breathing: Warden Heart beats it. */
    static void frame(GuiGraphicsExtractor g, Theme th, float t, int w, int h, float out, float pulse) {
        float q = Anim.outQuint(seg(t, 100, 900)) * out;
        if (q <= 0) return;
        int inset = 2, depth = 24;
        float breathe = Math.min(1f, .6f + .2f * Mth.sin(t / 420f) + .4f * pulse);
        g.nextStratum();
        var pose = g.pose();
        for (int side = 0; side < 4; side++) {
            int len = side % 2 == 0 ? w : h;
            pose.pushMatrix();
            switch (side) {
                case 1 -> { pose.translate(w, 0); pose.rotate(Mth.HALF_PI); }
                case 2 -> { pose.translate(w, h); pose.rotate(Mth.PI); }
                case 3 -> { pose.translate(0, h); pose.rotate(Mth.PI * 1.5f); }
                default -> { }
            }
            // Every side stops where the line it meets runs, so the four make one clean rectangle
            // with square corners. The first version ran the top and bottom to the screen edge,
            // past the sides, which read as lines crossing at each corner.
            int from = inset + Math.round(depth * 10 / 64f), span = len - 2 * from;
            int shown = Math.round(span * q), x = from + (span - shown) / 2;
            if (shown > 0) {
                blit(g, LINE, x, inset, shown, depth, 16, 64, Draw.alpha(th.main, breathe * q));
                blit(g, LINE, x, inset, shown, depth, 16, 64, Draw.alpha(th.light, .85f * q));
            }
            pose.popMatrix();
        }
    }

    // ---------------------------------------------------------------- the title

    /**
     * The item name, large and letter-spaced, rising in letter by letter, with the tier on a
     * small line under it between two hairlines. Void Core's letters arrive split into red and
     * cyan and pull together; the gold scenes have a shine passing over them.
     */
    static void title(GuiGraphicsExtractor g, Font font, Theme th, String heading, String item, long now,
                              float t, int hit, float cx, float y, int w, float out) {
        float start = hit + switch (th.kind) { case EGG -> 1_400; case WARDEN -> WARDEN_CATCH - 65; default -> 250; };
        float tt = seg(t, start, start + (th.kind == Kind.WARDEN ? 460 : 1_000));
        if (tt <= 0) return;
        String name = item.toUpperCase(Locale.ROOT);
        int spacing = 1, total = -spacing;
        for (int i = 0; i < name.length(); i++) total += font.width(String.valueOf(name.charAt(i))) + spacing;
        float scale = Math.min(3f, (w * .8f) / Math.max(1, total));
        g.nextStratum();
        var pose = g.pose();
        pose.pushMatrix();
        pose.translate(cx, y);
        pose.scale(scale, scale);
        float x = -total / 2f, shine = -total / 2f - 20 + ((t - start) % 1_800) / 1_800f * (total + 40);
        boolean shines = th.kind == Kind.EGG || th.kind == Kind.JUDGEMENT || th.kind == Kind.FROZEN || th.kind == Kind.WARDEN;
        // Warden Heart's name glows harder on every beat, in time with the heart above it.
        float glowK = th.kind == Kind.WARDEN ? .28f + .45f * heartbeat(t, hit) : .28f;
        for (int i = 0; i < name.length(); i++) {
            String ch = String.valueOf(name.charAt(i));
            int cw = font.width(ch);
            float k = Anim.outCubic(seg(tt, i * .04f, i * .04f + .35f));
            if (k > 0) {
                int ix = Math.round(x), iy = Math.round((1 - k) * 6);
                int base = th.light;
                float d = Math.abs(x + cw / 2f - shine);
                if (shines && d < 12) base = Draw.lerp(base, 0xFFFFFF, .8f * (1 - d / 12f));
                if (th.kind == Kind.VOID) {
                    int off = Math.round((1 - Anim.outQuint(seg(tt, .1f, .7f))) * 4);
                    if (off > 0) {
                        Draw.text(g, font, ch, ix - off, iy, Draw.alpha(0xFF2E6E, .7f * k * out));
                        Draw.text(g, font, ch, ix + off, iy, Draw.alpha(0x2EE6FF, .7f * k * out));
                    }
                }
                int glow = Draw.alpha(th.main, Math.min(1f, glowK) * k * out);
                Draw.text(g, font, ch, ix - 1, iy, glow); Draw.text(g, font, ch, ix + 1, iy, glow);
                Draw.text(g, font, ch, ix, iy - 1, glow); Draw.text(g, font, ch, ix, iy + 1, glow);
                Draw.text(g, font, ch, ix, iy, Draw.alpha(base, k * out));
            }
            x += cw + spacing;
        }
        pose.popMatrix();

        // The tier line, between hairlines.
        float s = Anim.outCubic(seg(tt, .35f, .9f));
        if (s <= 0) return;
        int sub = th.kind == Kind.WARDEN ? 0xFFC284 : th.main;
        pose.pushMatrix();
        pose.translate(cx, y + 12 * scale);
        pose.scale(1.25f, 1.25f);
        Draw.textCentered(g, font, heading, 0, 0, Draw.alpha(sub, s * out));
        int gap = font.width(heading) / 2 + 6, reach = Math.round(48 * s);
        for (int i = 0; i < 12; i++) {
            float f = 1f - i / 12f;
            int a = gap + reach * i / 12, b = gap + reach * (i + 1) / 12;
            if (b <= a) continue;
            g.fill(-b, 3, -a, 4, Draw.alpha(sub, .9f * f * f * s * out));
            g.fill(a, 3, b, 4, Draw.alpha(sub, .9f * f * f * s * out));
        }
        pose.popMatrix();
        credit(g, font, th, cx, y + 12 * scale + 16, seg(tt, .6f, 1f) * out);
    }

    /**
     * Who found it and where, under the tier: "[MVP+] Someone · Riftborn Seraph · Streak 5", the
     * rank in its own colour, as Dragsim's lobby announcement had it. Small and quiet, so the
     * item and its name stay the focus. Only the newer scenes carry it.
     */
    private static void credit(GuiGraphicsExtractor g, Font font, Theme th, float cx, float y, float a) {
        DropAlertVisuals.Credit c = DropAlertVisuals.credit();
        if (a <= 0 || c == null || (th.kind != Kind.WARDEN && th.kind != Kind.JUDGEMENT && th.kind != Kind.FROZEN && th.kind != Kind.WARDEN_CORE)) return;
        String rank = c.rank().isEmpty() ? "" : "[" + c.rank() + "] ";
        StringBuilder rest = new StringBuilder(c.player());
        if (!c.source().isEmpty()) rest.append("  ·  ").append(c.source());
        if (c.streak() > 1) rest.append("  ·  Streak ").append(c.streak());
        String tail = rest.toString();
        int x = Math.round(cx - (font.width(rank) + font.width(tail)) / 2f), iy = Math.round(y);
        if (!rank.isEmpty()) Draw.text(g, font, rank, x, iy, Draw.alpha(c.rankColour(), .9f * a));
        Draw.text(g, font, tail, x + font.width(rank), iy, Draw.alpha(th.light, .62f * a));
    }

    // ---------------------------------------------------------------- small pieces

    /** A texture centred on (x, y), w by h, turned by rot, tinted. */
    static void sprite(GuiGraphicsExtractor g, Identifier tex, int tw, int th, float x, float y, float w, float h, float rot, int colour) {
        if (colour >>> 24 == 0 || w <= 0 || h <= 0) return;
        var pose = g.pose();
        pose.pushMatrix();
        pose.translate(x, y);
        if (rot != 0) pose.rotate(rot);
        pose.scale(w / tw, h / th);
        blit(g, tex, -tw / 2, -th / 2, tw, th, tw, th, colour);
        pose.popMatrix();
    }

    /**
     * A glowing line from (x0, y0) to (x1, y1), thick pixels across including its glow: the bar
     * texture turned along the line and stretched, its rounded ends reaching just past each end.
     */
    static void stroke(GuiGraphicsExtractor g, float x0, float y0, float x1, float y1, float thick, int colour) {
        float dx = x1 - x0, dy = y1 - y0, len = Mth.sqrt(dx * dx + dy * dy);
        if (len < .5f) return;
        sprite(g, BAR, 128, 32, (x0 + x1) / 2, (y0 + y1) / 2, len + thick * .45f, thick, (float) Math.atan2(dy, dx), colour);
    }

    /** A solid round-ended bar from (x0, y0) to (x1, y1), thick pixels across: a body, not a glow. */
    static void solid(GuiGraphicsExtractor g, float x0, float y0, float x1, float y1, float thick, int colour) {
        float dx = x1 - x0, dy = y1 - y0, len = Mth.sqrt(dx * dx + dy * dy);
        sprite(g, CAPSULE, 128, 32, (x0 + x1) / 2, (y0 + y1) / 2, len + thick, thick, (float) Math.atan2(dy, dx), colour);
    }

    private static final org.joml.Matrix3x2f AFFINE = new org.joml.Matrix3x2f();

    /**
     * A filled triangle on any three points, tinted: the texture's corners (0,0), (64,0) and
     * (0,64) are mapped onto a, b and c by one affine transform. Only the edge bc is soft,
     * so shapes built of several triangles keep shared edges off bc.
     * A mirrored mapping would flip the quad's winding and the GPU would cull it, so b and c
     * swap when needed; that leaves the triangle the same and only mirrors the texture across
     * a, which both textures are symmetric about.
     */
    static void tri(GuiGraphicsExtractor g, Identifier tex, float ax, float ay, float bx, float by, float cx, float cy, int colour) {
        if (colour >>> 24 == 0) return;
        if ((bx - ax) * (cy - ay) - (by - ay) * (cx - ax) < 0) { float x = bx, y = by; bx = cx; by = cy; cx = x; cy = y; }
        var pose = g.pose();
        pose.pushMatrix();
        pose.mul(AFFINE.set((bx - ax) / 64f, (by - ay) / 64f, (cx - ax) / 64f, (cy - ay) / 64f, ax, ay));
        blit(g, tex, 0, 0, 64, 64, 64, 64, colour);
        pose.popMatrix();
    }

    static void blit(GuiGraphicsExtractor g, Identifier tex, int x, int y, int w, int h, int tw, int th, int colour) {
        if (colour >>> 24 == 0) return;
        g.blit(RenderPipelines.GUI_TEXTURED, tex, x, y, 0f, 0f, w, h, tw, th, tw, th, colour);
    }

    static float seg(float t, float a, float b) { return Mth.clamp((t - a) / (b - a), 0f, 1f); }

    /** A stable pseudo-random number per particle and purpose, so nothing is stored. */
    static float rnd(int i, int salt) {
        int h = i * 0x9E3779B1 + salt * 0x85EBCA6B;
        h ^= h >>> 15; h *= 0x2C1B3C6D; h ^= h >>> 12; h *= 0x297A2D39; h ^= h >>> 15;
        return (h & 0xFFFFFF) / (float) 0x1000000;
    }

    /** A point p pixels clockwise round the screen edge from the top-left corner. */
    static float[] onEdge(float p, float w, float h) {
        if (p < w) return new float[]{p, 0};
        if ((p -= w) < h) return new float[]{w, p};
        if ((p -= h) < w) return new float[]{w - p, h};
        return new float[]{0, h - (p - w)};
    }
}
