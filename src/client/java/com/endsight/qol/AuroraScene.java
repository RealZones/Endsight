package com.endsight.qol;

import com.endsight.ui.Anim;
import com.endsight.ui.Draw;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.util.Mth;
import net.minecraft.world.item.ItemStack;

import static com.endsight.qol.DropScene.*;

/**
 * Frozen Core, the aurora: one of the two ideas Fear picked for its second scene (with the
 * geode, GeodeScene).
 *
 * The screen goes to a night sky and three curtains of aurora draw themselves across it,
 * rippling. On every beat they flare and jump; they ripple faster and brighter, and pull in
 * toward the middle. Then they snap flat into one thin line of light across the dark. The
 * line tries to close, is forced back open with a jolt, closes harder, and rips open into a
 * hole of nothing, the aurora's light spiralling into it while it swells and trembles. The
 * hit: the hole bursts and the core pops out of it like a totem, spinning, flying at you,
 * with the shared Frozen Core reveal (FrostPop) and the aurora flung outward round it.
 * Afterwards a soft curtain sways behind the core and the aurora round it breathes with its
 * pulse.
 *
 * Fear on the first version: the waves running into each other and into the line was the
 * good part; the rest was weak, and the popup plain. The fight to close, the hole and the
 * totem pop are his.
 *
 * The curtains are the curtain texture (a soft ray, brightest at its foot) drawn as thin
 * strips side by side along a wave, with a bright hem along their feet: that hem is what makes
 * them read as aurora rather than fog.
 */
final class AuroraScene {
    private AuroraScene() { }

    static final int LENGTH = 5_900;
    /** The beats the curtains flare on, closer together each time. */
    static final int[] BEATS = {450, 1_000, 1_450, 1_800, 2_050, 2_250};
    /** The curtains snap into a line; it starts to close; is forced open; rips into the hole; the hit. */
    static final int COLLAPSE = 2_450, GATHER = 2_600, BOUNCE = 2_780, RIP = 3_000, HIT = 3_400, PULSE = 520;
    private static final int ICE = 0x8FE3FF, PALE = 0xEAF8FF, DEEP = 0x04111F, GLINT = 0xFFFFFF, MINT = 0x3DFFB0, VIOLET = 0xA070FF;
    private static final Theme THEME = new Theme(Kind.FROZEN, ICE, PALE, DEEP);

    private static float pulse(float t) { return t >= HIT + PULSE ? (float) Math.exp(-(t - HIT - PULSE) / 110f) : 0; }

    /** The latest beat's flare, 0 to 1. */
    private static float beat(float t) {
        float k = 0;
        for (int i = 0; i < BEATS.length; i++) if (t >= BEATS[i]) k = (float) Math.exp(-(t - BEATS[i]) / 110f) * (.5f + .1f * i);
        return t < COLLAPSE ? k : 0;
    }

    /** The aurora's colours, round and back: mint, ice, violet. */
    private static int hue(float u) {
        float f = u - Mth.floor(u);
        f = f < .5f ? f * 2 : 2 - f * 2;
        return f < .5f ? Draw.lerp(MINT, ICE, f * 2) : Draw.lerp(ICE, VIOLET, f * 2 - 1);
    }

    static void draw(GuiGraphicsExtractor g, Font font, String heading, String item, ItemStack stack, float t, int w, int h, boolean flashes) {
        float out = 1f - seg(t, LENGTH - 600, LENGTH - 100);
        float cx = w / 2f, cy = h / 2f - h * .06f, r = Math.min(w, h) * .5f;
        boolean after = t >= HIT;
        float dark = !after ? seg(t, COLLAPSE, COLLAPSE + 120) : 0, bt = beat(t);

        float dim = Anim.outCubic(seg(t, 0, 250)) * out;
        g.nextStratum();
        g.fill(0, 0, w, h, Draw.alpha(0x01060D, (.82f + .14f * dark) * dim));
        sprite(g, VIGNETTE, 256, 160, cx, h / 2f, w, h, 0, Draw.alpha(DEEP, dim));
        stars(g, t, w, h, (1 - .7f * dark) * dim);

        float bounce = t >= BOUNCE && !after ? (float) Math.exp(-(t - BOUNCE) / 80f) : 0;
        float rumble = t >= RIP && !after ? 1.5f + 3f * seg(t, RIP, HIT) : 0;
        float shake = 4f * bt + 6f * bounce + rumble + (after ? 12f * sq(1 - seg(t, HIT, HIT + 420)) + 4f * pulse(t) : 0);
        float zoom = after ? 1f + .15f * (1 - Anim.outCubic(seg(t, HIT, HIT + 420))) + .05f * pulse(t)
                : 1f + .05f * seg(t, 0, COLLAPSE) + .02f * bt + .02f * bounce + .06f * seg(t, RIP, HIT);
        var pose = g.pose();
        pose.pushMatrix();
        pose.translate(Mth.sin(t * .9f) * shake, Mth.cos(t * 1.3f) * shake);
        pose.translate(cx, cy); pose.scale(zoom, zoom); pose.translate(-cx, -cy);
        if (!after) {
            if (t < COLLAPSE + 120) curtains(g, t, cx, cy, w, h, r, dim);
            if (t >= COLLAPSE && t < RIP + 60) line(g, t, cx, cy, w, r, dim);
            gathering(g, t, cx, cy, r, dim);
            if (t >= RIP) hole(g, t, cx, cy, r, dim);
            if (stack != null && !stack.isEmpty()) {
                // The core's skin is fetched before it is shown, with a flat icon off screen.
                pose.pushMatrix(); pose.translate(-40, -40); pose.scale(.05f, .05f); g.fakeItem(stack, 0, 0); pose.popMatrix();
            }
        } else {
            float drape = seg(t, HIT + 300, HIT + 1_100);
            if (drape > 0) ribbon(g, t / 1_000f, 1, cx, w * .55f, cy - r * .3f, h * .32f, .55f * drape * out, 1, 0, w);
            corona(g, t, cx, cy, r, out);
            burstHole(g, t, cx, cy, r, out);
            FrostPop.behind(g, t, HIT, cx, cy, r, ICE, out);
            FrostPop.core(g, stack, t, HIT, cx, cy, cy, r);
            FrostPop.front(g, t, HIT, cx, cy, r, MINT, out);
        }
        title(g, font, THEME, heading, item, 0, t, HIT, cx, cy + r * .62f, w, out);
        pose.popMatrix();
        border(g, t, w, h, out);
        if (flashes && after && t < HIT + 130) {
            float k = 1f - (t - HIT) / 130f;
            g.nextStratum();
            g.fill(0, 0, w, h, Draw.alpha(PALE, .35f * k * k * out));
        }
    }

    /** A night sky: small stars, each twinkling on its own beat. */
    private static void stars(GuiGraphicsExtractor g, float t, int w, int h, float a) {
        g.nextStratum();
        for (int s = 0; s < 70; s++) {
            float x = rnd(s, 951) * w, y = rnd(s, 952) * h * .8f, sz = 1.5f + 1.8f * rnd(s, 953);
            float tw = .3f + .7f * Math.abs(Mth.sin(t / (380f + 300 * rnd(s, 954)) + s));
            sprite(g, GLOW, 64, 64, x, y, sz * 2, sz * 2, 0, Draw.alpha(PALE, .7f * tw * a));
        }
    }

    // ---------------------------------------------------------------- the curtains

    /**
     * The three curtains through the build: each draws itself in from the left, ripples faster
     * and burns brighter as it goes, flares and stands taller on every beat, and pulls in
     * toward the middle; then for an instant they fall flat into the line.
     */
    private static void curtains(GuiGraphicsExtractor g, float t, float cx, float cy, int w, int h, float r, float a) {
        float tt = Math.min(t, COLLAPSE), build = seg(tt, 0, COLLAPSE), bt = beat(t);
        float c = seg(tt, 900, COLLAPSE), conv = c * c * (3 - 2 * c);
        float flat = Anim.outCubic(seg(t, COLLAPSE, COLLAPSE + 120));
        float ph = tt * (1 + 1.1f * build) / 1_000f;
        for (int i = 0; i < 3; i++) {
            float appear = Anim.outCubic(seg(t, 100 + 220 * i, 750 + 220 * i));
            if (appear <= 0) continue;
            float span = Mth.lerp(conv, w * .62f, w * .3f);
            float base = Mth.lerp(flat, Mth.lerp(conv * .8f, h * (.4f + .13f * i), cy + r * .1f), cy);
            float tall = h * (.34f - .05f * i) * (1 + .8f * bt) * (1 - flat);
            float bright = (.45f + .45f * build + .8f * bt) * (1 + flat);
            ribbon(g, ph, i, cx, span, base, tall, bright * a, appear, flat, w);
        }
    }

    /**
     * One curtain: thin rays side by side along a wave, each its own height, brightest at its
     * foot, coloured along its length; a bright hem along their feet; a soft wash behind.
     * sweep is how much of it has drawn in, from the left; flat flattens its wave.
     */
    private static void ribbon(GuiGraphicsExtractor g, float ph, int i, float cx, float span, float base, float tall, float a, float sweep, float flat, int w) {
        if (a <= 0) return;
        g.nextStratum();
        // A faint coloured haze behind it; any stronger and it read as a grey film.
        sprite(g, GLOW, 64, 64, cx, base - tall * .3f, span * 2f, tall * 1.1f + 20, 0, Draw.alpha(hue(i * .33f + ph * .1f), Math.min(1f, .06f * a)));
        float step = 6, x0 = cx - span, end = x0 + 2 * span * sweep, px = 0, py = 0;
        int n = 0;
        for (float x = x0; x <= end; x += step, n++) {
            float u = (x - cx) / span, edge = 1 - u * u * u * u;
            float y = base + (Mth.sin(x * .012f + ph * 1.3f + i * 2) * .05f * 400 + Mth.sin(x * .031f - ph * 2.1f + i) * .02f * 400) * (1 - flat);
            float hh = tall * (.45f + .55f * (.5f + .5f * Mth.sin(x * .05f + ph * 3f + i * 1.7f))) * (.75f + .25f * Mth.sin(x * .13f - ph * 1.7f));
            int col = hue(x / w * .8f + i * .33f + ph * .15f);
            float al = Math.min(1f, a * edge * (.95f - .15f * i));
            if (hh > 1) {
                sprite(g, CURTAIN, 32, 128, x, y - hh / 2, step * 1.7f, hh, 0, Draw.alpha(col, al));
                sprite(g, CURTAIN, 32, 128, x, y - hh * .2f, step * 1.2f, hh * .4f, 0, Draw.alpha(Draw.lerp(col, GLINT, .35f), al * .8f));
            }
            if (n > 0) {
                stroke(g, px, py, x, y, 9, Draw.alpha(col, al * .35f));
                stroke(g, px, py, x, y, 2.4f, Draw.alpha(Draw.lerp(col, GLINT, .55f), Math.min(1f, al * 1.2f)));
            }
            px = x; py = y;
            if (n % 30 == 29) g.nextStratum();
        }
    }

    /** How far the line reaches each way: it closes, is forced back open, then closes hard into the rip. */
    private static float lineHalf(float t, int w) {
        float a = seg(t, GATHER, BOUNCE), b = seg(t, BOUNCE, BOUNCE + 80), c = seg(t, BOUNCE + 80, RIP);
        return w * .3f * (1 - .85f * a * a * a + .5f * Anim.outBack(b) - .65f * c * c * c);
    }

    /** The line the curtains fell into: it flickers in the dark, fights to close, brighter as it shrinks. */
    private static void line(GuiGraphicsExtractor g, float t, float cx, float cy, int w, float r, float a) {
        float in = seg(t, COLLAPSE + 40, COLLAPSE + 120), gather = seg(t, GATHER, RIP);
        float half = Math.max(0, lineHalf(t, w)), flick = t < GATHER ? .75f + .25f * Mth.sin(t / 14f) : 1;
        // Whole strokes, not pieces: in pieces the joins showed as beads.
        g.nextStratum();
        float k = flick * in * a;
        if (half > 1) {
            stroke(g, cx - half, cy, cx, cy, 20 + 16 * gather, Draw.alpha(MINT, .4f * k));
            stroke(g, cx, cy, cx + half, cy, 20 + 16 * gather, Draw.alpha(VIOLET, .4f * k));
            stroke(g, cx - half, cy, cx + half, cy, 7 + 6 * gather, Draw.alpha(ICE, .6f * k));
            stroke(g, cx - half, cy, cx + half, cy, 2.5f + 2 * gather, Draw.alpha(GLINT, k));
        }
        float s = 16 + 70 * gather;
        sprite(g, GLOW, 64, 64, cx, cy, s, s, 0, Draw.alpha(GLINT, (.5f + .5f * gather) * in * a));
    }

    /** As the line draws in, splinters of ice spiral in to the point: the core forming. */
    private static void gathering(GuiGraphicsExtractor g, float t, float cx, float cy, float r, float a) {
        float k = seg(t, GATHER, RIP);
        if (k <= 0) return;
        g.nextStratum();
        for (int s = 0; s < 18; s++) {
            float u = Mth.clamp(k * 1.25f - rnd(s, 961) * .25f, 0, 1);
            if (u <= 0 || u >= 1) continue;
            float ang = s / 18f * Mth.TWO_PI + u * 1.6f, d = r * 1.1f * (1 - u * u * u);
            float x = cx + Mth.cos(ang) * d, y = cy + Mth.sin(ang) * d, sz = 6 + 6 * rnd(s, 962);
            sprite(g, GLOW, 64, 64, x, y, sz * 2.5f, sz * 2.5f, 0, Draw.alpha(hue(s / 18f), .5f * u * a));
            sprite(g, SHARD, 64, 64, x, y, sz, sz * 2.2f, ang + Mth.HALF_PI, Draw.alpha(PALE, u * a));
        }
    }

    // ---------------------------------------------------------------- the hit and the core

    /**
     * The aurora bursting outward round the core on the hit: rays of curtain all round it,
     * their bright feet in, flung out past their length and settling; they breathe with the
     * pulse.
     */
    private static void corona(GuiGraphicsExtractor g, float t, float cx, float cy, float r, float out) {
        float expand = Anim.outBack(seg(t, HIT, HIT + 450)) * (1 - .25f * seg(t, HIT + 450, HIT + 1_200));
        float p = pulse(t), al = (.7f - .3f * seg(t, HIT + 300, HIT + 1_500) + .35f * p) * out;
        g.nextStratum();
        for (int j = 0; j < 48; j++) {
            float th = j / 48f * Mth.TWO_PI + (t - HIT) / 9_000f;
            float len = r * (.55f + .75f * (.5f + .5f * Mth.sin(th * 3 + t / 700f + j))) * expand * (1 + .35f * p), r0 = r * .2f;
            if (len < 2) continue;
            sprite(g, CURTAIN, 32, 128, cx + Mth.cos(th) * (r0 + len / 2), cy + Mth.sin(th) * (r0 + len / 2), 16, len, th + Mth.HALF_PI,
                    Draw.alpha(hue(j / 48f + t / 5_000f), Math.min(1f, al)));
            if (j % 16 == 15) g.nextStratum();
        }
    }

    /**
     * The hole the line rips open into: a disc of nothing with a lit rim (the corona texture),
     * swelling and trembling, the aurora's light streaking round and into it.
     */
    private static void hole(GuiGraphicsExtractor g, float t, float cx, float cy, float r, float a) {
        float open = Anim.outBack(seg(t, RIP, RIP + 260)), grow = seg(t, RIP, HIT);
        float s = r * (.15f + .7f * open + .2f * grow) * (1 + .03f * Mth.sin(t / 25f));
        g.nextStratum();
        for (int j = 0; j < 40; j++) {
            float ph = ((t - RIP) / 520f + rnd(j, 991)) % 1f, ang = rnd(j, 992) * Mth.TWO_PI + ph * 2.5f;
            float d = s * .45f + r * 1.3f * (1 - ph) * (1 - ph), len = r * .28f * (1 - ph) + 6;
            sprite(g, CURTAIN, 32, 128, cx + Mth.cos(ang) * d, cy + Mth.sin(ang) * d, 7, len, ang, Draw.alpha(hue(j / 40f + t / 3_000f), .85f * ph * a));
            if (j % 20 == 19) g.nextStratum();
        }
        sprite(g, GLOW, 64, 64, cx, cy, s * 2.4f, s * 2.4f, 0, Draw.alpha(VIOLET, (.35f + .3f * grow) * a));
        sprite(g, DISC, 128, 128, cx, cy, s * .5f, s * .5f, 0, Draw.alpha(0x000000, a));
        sprite(g, CORONA, 512, 512, cx, cy, s * 1.6f, s * 1.6f, t / 2_000f, Draw.alpha(Draw.lerp(hue(t / 2_000f), GLINT, .3f), a));
    }

    /** On the hit the hole blows outward and is gone. */
    private static void burstHole(GuiGraphicsExtractor g, float t, float cx, float cy, float r, float out) {
        float k = seg(t, HIT, HIT + 320);
        if (k >= 1) return;
        float s = r * (1.05f + 3f * Anim.outCubic(k));
        g.nextStratum();
        sprite(g, CORONA, 512, 512, cx, cy, s * 1.6f, s * 1.6f, t / 2_000f, Draw.alpha(PALE, (1 - k) * out));
    }

    /** The border: a thin ice line, its glow taking the aurora's colours, flaring on beats and the pulse. */
    private static void border(GuiGraphicsExtractor g, float t, int w, int h, float out) {
        float in = seg(t, 0, 250) * out;
        if (in <= 0) return;
        boolean after = t >= HIT;
        float glow = after ? .55f + .45f * pulse(t) + .4f * (1 - seg(t, HIT, HIT + 600)) : (.3f + .5f * beat(t)) * (1 - .6f * seg(t, COLLAPSE, COLLAPSE + 120));
        int inset = 4;
        g.nextStratum();
        float[][] sides = {{inset, inset, w - inset, inset}, {w - inset, inset, w - inset, h - inset}, {w - inset, h - inset, inset, h - inset}, {inset, h - inset, inset, inset}};
        for (int s = 0; s < 4; s++) {
            float[] sd = sides[s];
            stroke(g, sd[0], sd[1], sd[2], sd[3], 14, Draw.alpha(hue(s * .25f + t / 4_000f), .35f * glow * in));
            stroke(g, sd[0], sd[1], sd[2], sd[3], 3.5f, Draw.alpha(Draw.lerp(0x1A3A50, PALE, Math.min(1f, glow)), in));
        }
    }

    private static float sq(float x) { return x * x; }
}
