package com.endsight.qol;

import com.endsight.ui.Anim;
import com.endsight.ui.Draw;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.util.Mth;
import net.minecraft.world.item.ItemStack;

import static com.endsight.qol.DropScene.*;

/**
 * Frozen Core, the geode: one of the two ideas Fear picked for its second scene (with the
 * aurora, AuroraScene).
 *
 * Ice crystals grow in from every edge of the screen toward the middle, a jolt at a time,
 * faster each time, more of them on each jolt, until they crowd the whole screen and their
 * tips almost meet. Light gathers in the gap they leave. Then the light outside goes out: the
 * crystals go dark and the light inside seeps out between them. A seam of light splits down
 * the middle. The geode bursts: its two halves blast apart left and right, and the core is
 * inside, glowing. Afterwards short stumps of crystal ring the screen and glow with its pulse.
 *
 * Fear on the first version: the spikes were the whole thing, boring, and the popup plain.
 * So every jolt now sends a wave of light up every crystal and turns their tips a new colour
 * (ice, aqua, lilac), glints catch on the tips, frost is drawn in to the light, which beats
 * on each jolt; and the reveal is the shared stacked one (FrostPop) with the core popping out
 * like a totem.
 */
final class GeodeScene {
    private GeodeScene() { }

    static final int LENGTH = 5_300;
    /** Each jolt grows every crystal further in, and some new ones appear. */
    static final int[] JOLTS = {250, 750, 1_200, 1_550, 1_850, 2_100};
    /** Closed in and dark; a seam of light down the middle; the burst. */
    static final int HOLD = 2_350, SEAM = 2_650, HIT = 2_850, PULSE = 520;
    private static final int ICE = 0x8FE3FF, PALE = 0xEAF8FF, DEEP = 0x04111F, GLINT = 0xFFFFFF;
    private static final Theme THEME = new Theme(Kind.FROZEN, ICE, PALE, DEEP);
    /**
     * Crystals round the edge, in three layers (k % 3): slim ones in front reaching nearly to
     * the middle, shorter, darker ones behind. The first try had 36 fat crystals in two layers
     * and read as a box of pencils.
     */
    private static final int COUNT = 57;

    private static float pulse(float t) { return t >= HIT + PULSE ? (float) Math.exp(-(t - HIT - PULSE) / 110f) : 0; }

    /** The tips' colour after each jolt: ice, aqua, lilac, round again. */
    private static final int[] TINTS = {0x8FE3FF, 0x7FFFE6, 0xB9A8FF};

    private static int latest(float t) {
        int j = -1;
        for (int i = 0; i < JOLTS.length; i++) if (t >= JOLTS[i]) j = i;
        return j;
    }

    private static int tint(float t) {
        int j = latest(t);
        if (j < 0) return TINTS[0];
        int from = TINTS[Math.max(0, j - 1) % 3], to = TINTS[j % 3];
        return Draw.lerp(from, to, seg(t, JOLTS[j], JOLTS[j] + 200));
    }

    /** How far the growth has got, 0 to 1, in steps: each jolt overshoots a little and settles. */
    private static float grown(float t) {
        float v = 0;
        for (int i = 0; i < JOLTS.length; i++) {
            if (t < JOLTS[i]) break;
            v = (i + Anim.outBack(seg(t, JOLTS[i], JOLTS[i] + 140))) / JOLTS.length;
        }
        return v;
    }

    /** The latest jolt's kick, 0 to 1. */
    private static float jolt(float t) {
        float k = 0;
        for (int i = 0; i < JOLTS.length; i++) if (t >= JOLTS[i]) k = (float) Math.exp(-(t - JOLTS[i]) / 90f) * (.5f + .1f * i);
        return t < HOLD ? k : 0;
    }

    static void draw(GuiGraphicsExtractor g, Font font, String heading, String item, ItemStack stack, float t, int w, int h, boolean flashes) {
        float out = 1f - seg(t, LENGTH - 600, LENGTH - 100);
        float cx = w / 2f, cy = h / 2f - h * .06f, r = Math.min(w, h) * .5f;
        boolean after = t >= HIT;
        float dark = !after ? seg(t, HOLD, HOLD + 120) : 0, kick = jolt(t);

        float dim = Anim.outCubic(seg(t, 0, 200)) * out;
        g.nextStratum();
        g.fill(0, 0, w, h, Draw.alpha(0x02101C, (.66f + .25f * dark) * dim));
        sprite(g, VIGNETTE, 256, 160, cx, h / 2f, w, h, 0, Draw.alpha(DEEP, dim));

        float seam = !after ? seg(t, SEAM, HIT) : 0;
        float shake = 6f * kick + 2.2f * seam + (after ? 12f * sq(1 - seg(t, HIT, HIT + 420)) + 4f * pulse(t) : 0);
        float zoom = after ? 1f + .15f * (1 - Anim.outCubic(seg(t, HIT, HIT + 420))) + .05f * pulse(t)
                : 1f + .05f * grown(t) + .03f * kick + .03f * seg(t, HOLD, HIT);
        var pose = g.pose();
        pose.pushMatrix();
        pose.translate(Mth.sin(t * .9f) * shake, Mth.cos(t * 1.3f) * shake);
        pose.translate(cx, cy); pose.scale(zoom, zoom); pose.translate(-cx, -cy);
        if (!after) {
            inside(g, t, cx, cy, r, dark, dim);
            for (int layer = 2; layer >= 0; layer--) crystals(g, t, cx, cy, w, h, r, layer, dark, kick, dim);
            seamLine(g, t, cx, cy, h, dim);
            if (stack != null && !stack.isEmpty()) {
                // The core's skin is fetched before it is shown, with a flat icon off screen.
                pose.pushMatrix(); pose.translate(-40, -40); pose.scale(.05f, .05f); g.fakeItem(stack, 0, 0); pose.popMatrix();
            }
        } else {
            FrostPop.behind(g, t, HIT, cx, cy, r, ICE, out);
            for (int layer = 2; layer >= 0; layer--) burst(g, t, cx, cy, w, h, r, layer, out);
            FrostPop.core(g, stack, t, HIT, cx, cy, cy, r);
            FrostPop.front(g, t, HIT, cx, cy, r, ICE, out);
        }
        title(g, font, THEME, heading, item, 0, t, HIT, cx, cy + r * .62f, w, out);
        pose.popMatrix();
        stumps(g, t, cx, cy, w, h, out);
        if (flashes && after && t < HIT + 130) {
            float k = 1f - (t - HIT) / 130f;
            g.nextStratum();
            g.fill(0, 0, w, h, Draw.alpha(PALE, .35f * k * k * out));
        }
    }

    // ---------------------------------------------------------------- the crystals

    /** Where crystal k roots, just past the screen's edge, and the way it points: in toward the middle, give or take. */
    private static float[] root(int k, float cx, float cy, int w, int h, float r) {
        float perim = 2f * (w + h);
        float[] e = onEdge(((k + (rnd(k, 901) - .5f) * .6f) / COUNT * perim + perim) % perim, w, h);
        float dx = cx - e[0], dy = cy - e[1], d = Mth.sqrt(dx * dx + dy * dy);
        int layer = k % 3;
        float ang = (float) Math.atan2(dy, dx) + (rnd(k, 902) - .5f) * (.3f + .2f * layer);
        float x = e[0] - dx / d * 14, y = e[1] - dy / d * 14;
        // Long enough that the tips almost meet, leaving a ragged hole in the middle; the back
        // layer stops shorter.
        float len = (d + 14 - r * (.1f + .14f * rnd(k, 903))) * (layer == 0 ? .85f + .15f * rnd(k, 904) : layer == 1 ? .6f + .2f * rnd(k, 904) : .42f + .2f * rnd(k, 904));
        float wid = Math.min(18, len * .065f + 4f) * (1 + .15f * layer) * (.65f + .7f * rnd(k, 905));
        return new float[]{x, y, ang, len, wid};
    }

    /** Crystal k's share of its full length: some only start on a later jolt and catch up. */
    private static float length(int k, float t) {
        int start = (k * 7) % 3;
        return Mth.clamp((grown(t) * JOLTS.length - start) / (JOLTS.length - start), 0, 1.06f);
    }

    /** The light in the middle, behind the crystals: it grows as they close in, and blazes in the dark. */
    private static void inside(GuiGraphicsExtractor g, float t, float cx, float cy, float r, float dark, float a) {
        float gr = grown(t), s = r * (.3f + .7f * gr + .5f * dark) * (1 + .35f * jolt(t));
        int tint = tint(t);
        g.nextStratum();
        sprite(g, RAYS, 512, 512, cx, cy, r * 2.4f, r * 2.4f, t / 6_000f, Draw.alpha(tint, (.1f + .25f * gr + .55f * dark) * a));
        sprite(g, GLOW, 64, 64, cx, cy, s * 1.6f, s * 1.6f, 0, Draw.alpha(tint, (.25f + .35f * gr + .4f * dark) * a));
        sprite(g, GLOW, 64, 64, cx, cy, s * .7f, s * .7f, 0, Draw.alpha(GLINT, (.3f + .3f * gr + .6f * dark) * a));
        // Frost drawn in toward the light from all round.
        for (int i = 0; i < 30; i++) {
            float k = (t / 700f + rnd(i, 996)) % 1f, ang = rnd(i, 997) * Mth.TWO_PI, d = r * 1.5f * (1 - k * k);
            sprite(g, GLOW, 64, 64, cx + Mth.cos(ang) * d, cy + Mth.sin(ang) * d, 4.5f, 4.5f, 0, Draw.alpha(i % 3 == 0 ? GLINT : tint, k * a));
        }
    }

    private static void crystals(GuiGraphicsExtractor g, float t, float cx, float cy, int w, int h, float r, int layer, float dark, float kick, float a) {
        g.nextStratum();
        for (int k = layer; k < COUNT; k += 3) {
            float len = length(k, t);
            if (len <= 0) continue;
            float[] c = root(k, cx, cy, w, h, r);
            // Lit from the middle as they close in; in the dark only their tips catch it.
            float light = Mth.clamp(.2f + .35f * grown(t) + .5f * kick, 0, 1) * (1 - .95f * dark) * (1 - .3f * layer);
            var pose = g.pose();
            pose.pushMatrix();
            pose.translate(c[0], c[1]);
            pose.rotate(c[2]);
            int j = latest(t);
            float band = j < 0 ? -1 : (t - JOLTS[j] - rnd(k, 993) * 90) / 320f;
            float cl = c[3] * len;
            crystal(g, cl, c[4] * Math.min(1f, .4f + len), light, .5f + .5f * dark + .3f * kick, a, tint(t), band);
            // Now and then a tip catches the light.
            if (dark < 1 && rnd(k * 131 + (int) (t / 90), 995) < .06f) {
                sprite(g, GLOW, 64, 64, cl, 0, 16, 16, 0, Draw.alpha(GLINT, .8f * a));
                stroke(g, cl - 7, 0, cl + 7, 0, 1.4f, Draw.alpha(GLINT, a));
                stroke(g, cl, -7, cl, 7, 1.4f, Draw.alpha(GLINT, a));
            }
            pose.popMatrix();
            if (k % 8 == 7) g.nextStratum();
        }
    }

    /**
     * One crystal, rooted at the origin and pointing along +x: a long faceted shard, widest a
     * quarter of the way out and running to a point, two faces split by a bright ridge, the
     * point lit from the middle. Each face is one colour all the way to the point: a lighter
     * cap on a straight body, as the first two tries had, reads as a sharpened pencil.
     */
    private static void crystal(GuiGraphicsExtractor g, float len, float wid, float light, float tip, float a) {
        crystal(g, len, wid, light, tip, a, GLINT, -1);
    }

    /** As above, its point glowing in tint, and when band is 0 to 1 a pulse of light running up its ridge, that far along. */
    private static void crystal(GuiGraphicsExtractor g, float len, float wid, float light, float tip, float a, int tint, float band) {
        if (len < 2) return;
        float mid = len * .25f, bw = wid * .75f;
        quad(g, 0, -bw, 0, 0, len, 0, mid, -wid, Draw.alpha(Draw.lerp(0x061624, 0x2A7FA8, light), .95f * a));
        quad(g, 0, bw, mid, wid, len, 0, 0, 0, Draw.alpha(Draw.lerp(0x0E3452, 0x86D2EE, light), .95f * a));
        tri(g, TRI_FADE, len, 0, len * .45f, -wid * .8f, len * .45f, wid * .8f, Draw.alpha(tint, .7f * Math.min(1f, tip) * a));
        stroke(g, 0, 0, len, 0, 1.4f, Draw.alpha(GLINT, (.35f + .5f * light) * a));
        stroke(g, mid, -wid, len, 0, 1.1f, Draw.alpha(PALE, (.2f + .4f * light) * a));
        stroke(g, mid, wid, len, 0, 1.1f, Draw.alpha(PALE, (.25f + .45f * light) * a));
        if (band > 0 && band < 1) {
            float x = len * band, fade = Mth.sin(band * Mth.PI);
            stroke(g, Math.max(0, x - len * .18f), 0, x, 0, 3.5f, Draw.alpha(GLINT, fade * a));
            sprite(g, GLOW, 64, 64, x, 0, wid * 3, wid * 2.4f, 0, Draw.alpha(tint, .8f * fade * a));
        }
    }

    /** A filled four-sided shape; its soft edges (see DropScene.tri) are p0-p1 and p2-p3. */
    private static void quad(GuiGraphicsExtractor g, float x0, float y0, float x1, float y1, float x2, float y2, float x3, float y3, int colour) {
        tri(g, TRI, x2, y2, x0, y0, x1, y1, colour);
        tri(g, TRI, x0, y0, x2, y2, x3, y3, colour);
    }

    /** Just before the burst, a seam of light cracks down the middle, top to bottom, widening: where it will split. */
    private static void seamLine(GuiGraphicsExtractor g, float t, float cx, float cy, int h, float a) {
        float s = seg(t, SEAM, SEAM + 120);
        if (s <= 0) return;
        float wide = seg(t, SEAM, HIT);
        g.nextStratum();
        float top = cy - (cy + 10) * s, bottom = cy + (h - cy + 10) * s;
        float px = cx, py = cy;
        for (int dir = -1; dir <= 1; dir += 2) {
            px = cx; py = cy;
            for (int k = 1; k <= 8; k++) {
                float ny = cy + dir * (dir < 0 ? cy - top : bottom - cy) * k / 8f;
                float nx = cx + (k == 8 ? 0 : (rnd(k * 3 + dir + 5, 911) - .5f) * 22);
                stroke(g, px, py, nx, ny, 10 + 26 * wide, Draw.alpha(ICE, (.5f + .4f * wide) * a));
                stroke(g, px, py, nx, ny, 2.5f + 3 * wide, Draw.alpha(GLINT, a));
                px = nx; py = ny;
            }
        }
    }

    // ---------------------------------------------------------------- the burst and the core

    /** The halves blasting apart: every crystal flies left or right with its half, turning, and is gone in half a second. */
    private static void burst(GuiGraphicsExtractor g, float t, float cx, float cy, int w, int h, float r, int layer, float out) {
        float k = seg(t, HIT, HIT + 550);
        if (k >= 1) return;
        float e = Anim.outCubic(k);
        g.nextStratum();
        var pose = g.pose();
        for (int c = layer; c < COUNT; c += 3) {
            float[] cr = root(c, cx, cy, w, h, r);
            float side = cr[0] < cx ? -1 : 1;
            float dx = side * w * (.55f + .3f * rnd(c, 921)) * e, dy = (cr[1] - cy) * .4f * e + 240 * k * k;
            pose.pushMatrix();
            pose.translate(cr[0] + dx, cr[1] + dy);
            pose.rotate(cr[2] + side * (rnd(c, 922) + .3f) * 1.4f * e);
            crystal(g, cr[3] * 1.03f, cr[4], 1f - k, 1f - k, (1 - k) * out);
            pose.popMatrix();
            if (c % 8 == 7) g.nextStratum();
        }
        // Splinters off the split, out from the middle.
        for (int s = 0; s < 36; s++) {
            float ang = rnd(s, 931) * Mth.TWO_PI, d = r * (.15f + 1.6f * rnd(s, 932)) * e;
            float x = cx + Mth.cos(ang) * d, y = cy + Mth.sin(ang) * d + 120 * k * k, sz = 5 + 7 * rnd(s, 933);
            sprite(g, SHARD, 64, 64, x, y, sz, sz * 2.2f, ang + Mth.HALF_PI + k * 6 * (rnd(s, 934) - .5f), Draw.alpha(PALE, (1 - k) * out));
        }
    }

    /**
     * The frame: a thin ice line round the screen, and after the burst short stumps of crystal
     * growing back along it where the crystals rooted, glowing with the core's pulse. It sits
     * on the screen, outside the zoom.
     */
    private static void stumps(GuiGraphicsExtractor g, float t, float cx, float cy, int w, int h, float out) {
        float in = seg(t, 0, 250) * out;
        if (in <= 0) return;
        boolean after = t >= HIT;
        float glow = after ? .55f + .45f * pulse(t) + .4f * (1 - seg(t, HIT, HIT + 600)) : .3f + .5f * jolt(t);
        int inset = 4;
        g.nextStratum();
        float[][] sides = {{inset, inset, w - inset, inset}, {w - inset, inset, w - inset, h - inset}, {w - inset, h - inset, inset, h - inset}, {inset, h - inset, inset, inset}};
        for (float[] sd : sides) {
            stroke(g, sd[0], sd[1], sd[2], sd[3], 14, Draw.alpha(ICE, .3f * glow * in));
            stroke(g, sd[0], sd[1], sd[2], sd[3], 4, Draw.alpha(Draw.lerp(0x1A3A50, PALE, Math.min(1f, glow)), in));
        }
        if (!after) return;
        g.nextStratum();
        var pose = g.pose();
        float r = Math.min(w, h) * .5f;
        for (int k = 0; k < COUNT; k += 2) {
            float grow = Anim.outBack(seg(t, HIT + 200 + rnd(k, 941) * 250, HIT + 520 + rnd(k, 941) * 250));
            if (grow <= 0) continue;
            float[] c = root(k, cx, cy, w, h, r);
            float len = (18 + 22 * rnd(k, 942)) * grow * (1 + .25f * pulse(t)), wid = 5 + 4 * rnd(k, 943);
            float shimmer = .5f + .5f * Mth.sin(t / 300f + k * 1.7f);
            pose.pushMatrix();
            pose.translate(c[0], c[1]);
            pose.rotate(c[2]);
            sprite(g, GLOW, 64, 64, 14 + len * .6f, 0, len * 1.6f, wid * 5, 0, Draw.alpha(ICE, (.15f + .35f * pulse(t) + .1f * shimmer) * in));
            crystal(g, 14 + len, wid, .45f + .3f * shimmer + .25f * pulse(t), .6f, in);
            pose.popMatrix();
            if (k % 8 == 7) g.nextStratum();
        }
    }

    private static float sq(float x) { return x * x; }
}
