package com.endsight.qol;

import com.endsight.ui.Anim;
import com.endsight.ui.Draw;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.util.Mth;
import net.minecraft.world.item.ItemStack;

import static com.endsight.qol.DropScene.*;

/**
 * Golden Egg: the hatch. Fear asked for the original egg scene (it drops in, wobbles, cracks,
 * a puff of gold) revamped, because it had "no dopamine, not even spin". It is the egg of the
 * Golden Dragon pet, so this is that egg hatching.
 *
 * The egg slams down spinning and bounces. Then something inside it beats, faster each time:
 * every beat jolts it, wobbles it harder, runs gold cracks further across its shell, and
 * shoves light out through them. The world goes black but for the glowing cracks; one heavy
 * last beat. The shell blows apart, two great wings of golden light sweep open behind it as
 * the dragon roars, and the egg pops out at you, spinning, with the shared stacked reveal
 * (FrostPop) in gold. After, the wings beat slowly behind it, shedding gold.
 */
final class EggScene {
    private EggScene() { }

    static final int LENGTH = 5_600;
    /** It lands at LAND; the beats inside it; black at CUT, the last beat at THUMP; the hatch. */
    static final int LAND = 520;
    static final int[] BEATS = {850, 1_300, 1_650, 1_920, 2_130, 2_290};
    static final int CUT = 2_450, THUMP = 2_700, HIT = 2_850;
    private static final int GOLD = 0xFFC93C, LIGHT = 0xFFF1B8, DEEP = 0x1A0E00, GLINT = 0xFFFFFF, SHELL = 0x2A0E3A;
    private static final Theme THEME = new Theme(Kind.EGG, GOLD, LIGHT, DEEP);

    /** The latest beat's kick, 0 to 1. */
    private static float beat(float t) {
        float k = 0;
        for (int i = 0; i < BEATS.length; i++) if (t >= BEATS[i]) k = (float) Math.exp(-(t - BEATS[i]) / 90f) * (.55f + .09f * i);
        if (t >= THUMP) k = Math.max(k, (float) Math.exp(-(t - THUMP) / 90f) * 1.2f);
        return t < HIT ? k : 0;
    }

    /** How far the cracks have run, 0 to 1, a step on each beat. */
    private static float cracked(float t) {
        float v = 0;
        for (int i = 0; i < BEATS.length; i++) if (t >= BEATS[i]) v = (i + Anim.outCubic(seg(t, BEATS[i], BEATS[i] + 110))) / BEATS.length;
        return v;
    }

    static void draw(GuiGraphicsExtractor g, Font font, String heading, String item, ItemStack stack, float t, int w, int h, boolean flashes) {
        float out = 1f - seg(t, LENGTH - 600, LENGTH - 100);
        float cx = w / 2f, cy = h / 2f - h * .06f, r = Math.min(w, h) * .5f;
        boolean after = t >= HIT;
        float bt = beat(t), cr = cracked(t);

        float dim = Anim.outCubic(seg(t, 0, 200)) * out;
        g.nextStratum();
        g.fill(0, 0, w, h, Draw.alpha(0x0A0600, (.68f + .06f * cr) * dim));
        sprite(g, VIGNETTE, 256, 160, cx, h / 2f, w, h, 0, Draw.alpha(DEEP, dim));

        float land = t >= LAND && t < LAND + 400 ? (float) Math.exp(-(t - LAND) / 90f) : 0;
        float shake = 8f * land + 7f * bt + (t >= BEATS[3] && !after ? 1.5f : 0) + (after ? 13f * sq(1 - seg(t, HIT, HIT + 450)) + 4f * FrostPop.pulse(t, HIT) : 0);
        float zoom = after ? 1f + .16f * (1 - Anim.outCubic(seg(t, HIT, HIT + 420))) + .05f * FrostPop.pulse(t, HIT)
                : 1f + .06f * cr + .03f * bt + .03f * seg(t, CUT, HIT);
        var pose = g.pose();
        pose.pushMatrix();
        pose.translate(Mth.sin(t * .9f) * shake, Mth.cos(t * 1.3f) * shake);
        pose.translate(cx, cy); pose.scale(zoom, zoom); pose.translate(-cx, -cy);
        if (!after) {
            light(g, t, cx, cy, r, dim);
            float[] e = egg(g, stack, t, cx, cy, r);
            if (t >= CUT) {
                // Black, but for the cracks.
                g.nextStratum();
                g.fill(-40, -40, w + 40, h + 40, Draw.alpha(0x000000, .95f * seg(t, CUT, CUT + 60) * out));
            }
            if (e != null) cracks(g, t, e[0], e[1], e[2], e[3], dim);
        } else {
            wings(g, t, cx, cy, r, out);
            FrostPop.behind(g, t, HIT, cx, cy, r, GOLD, out);
            shell(g, t, cx, cy, r, out);
            FrostPop.core(g, stack, t, HIT, cx, cy, cy, r);
            FrostPop.front(g, t, HIT, cx, cy, r, GOLD, out);
        }
        title(g, font, THEME, heading, item, 0, t, HIT, cx, cy + r * .62f, w, out);
        pose.popMatrix();
        border(g, t, w, h, cr, out);
        if (flashes && after && t < HIT + 140) {
            float k = 1f - (t - HIT) / 140f;
            g.nextStratum();
            g.fill(0, 0, w, h, Draw.alpha(LIGHT, .35f * k * k * out));
        }
    }

    // ---------------------------------------------------------------- before the hatch

    /** Light behind the egg: rays that turn and swell with the cracks, and burst on every beat. */
    private static void light(GuiGraphicsExtractor g, float t, float cx, float cy, float r, float a) {
        float in = seg(t, LAND - 100, LAND + 300), cr = cracked(t), bt = beat(t);
        g.nextStratum();
        sprite(g, RAYS, 512, 512, cx, cy, r * (1.8f + 1.2f * cr + .5f * bt), r * (1.8f + 1.2f * cr + .5f * bt), t / 3_000f, Draw.alpha(GOLD, Math.min(1f, (.3f + .4f * cr + .5f * bt) * in) * a));
        sprite(g, RAYS, 512, 512, cx, cy, r * 1.5f, r * 1.5f, -t / 4_500f + .4f, Draw.alpha(LIGHT, Math.min(1f, (.15f + .3f * cr + .4f * bt) * in) * a));
        sprite(g, GLOW, 64, 64, cx, cy, r * (1f + .6f * bt), r * (1f + .6f * bt), 0, Draw.alpha(GOLD, (.25f + .3f * cr + .4f * bt) * in * a));
        // A small ring off every beat.
        for (int at : BEATS) {
            float k = seg(t, at, at + 450);
            if (k <= 0 || k >= 1) continue;
            float d = r * (.5f + 1.2f * Anim.outCubic(k));
            sprite(g, RING, 512, 512, cx, cy, d, d, 0, Draw.alpha(LIGHT, .7f * (1 - k) * a));
        }
    }

    /**
     * The egg: it falls in spinning and bounces once; then wobbles, harder as it cracks, jolting
     * and swelling on every beat. Returns where it is (x, y, its size, its lean) for the cracks.
     */
    private static float[] egg(GuiGraphicsExtractor g, ItemStack stack, float t, float cx, float cy, float r) {
        if (stack == null || stack.isEmpty()) return null;
        float fall = seg(t, 0, LAND), y;
        if (t < LAND) y = cy - r * 1.4f * (1 - fall * fall);
        else { float b = seg(t, LAND, LAND + 300); y = cy - r * .18f * Mth.sin(b * Mth.PI) * (1 - b); }
        float squash = t >= LAND ? 1f + .18f * (float) Math.exp(-(t - LAND) / 70f) : 1f;
        float spin = (1 - Anim.outCubic(seg(t, 0, LAND + 300))) * Mth.TWO_PI * 1.5f;
        float wob = cracked(t), bt = beat(t);
        float lean = Mth.sin(t / 45f) * (.05f + .16f * wob * wob) + bt * .25f * Mth.sin(t / 20f);
        float size = r * .42f * (1 + .14f * bt) * squash;
        g.nextStratum();
        SceneItem.draw(g, stack, cx, y, size, spin + Mth.sin(t / 900f) * .3f, .22f, lean);
        return new float[]{cx, y, size, lean};
    }

    /**
     * The cracks: jagged gold lines that run out across the shell from a few points, further on
     * every beat, light leaking at their joints; they flare on each beat and burn alone in the
     * dark at the end.
     */
    private static void cracks(GuiGraphicsExtractor g, float t, float x, float y, float size, float lean, float a) {
        float cr = cracked(t), bt = beat(t);
        if (cr <= 0) return;
        var pose = g.pose();
        pose.pushMatrix();
        pose.translate(x, y);
        pose.rotate(lean);
        g.nextStratum();
        for (int c = 0; c < 7; c++) {
            float px = (rnd(c, 1101) - .5f) * size * .7f, py = (rnd(c, 1102) - .5f) * size * .8f + size * .05f;
            float ang = rnd(c, 1103) * Mth.TWO_PI, shown = Mth.clamp(cr * 7 - c * .6f, 0, 5);
            for (int s = 0; s < 5 && s < shown; s++) {
                float len = size * (.12f + .06f * rnd(c * 9 + s, 1104)) * Math.min(1f, shown - s);
                ang += (rnd(c * 9 + s, 1105) - .5f) * 1.3f;
                float nx = px + Mth.cos(ang) * len, ny = py + Mth.sin(ang) * len;
                stroke(g, px, py, nx, ny, 10 + 10 * bt, Draw.alpha(GOLD, (.5f + .4f * bt) * a));
                stroke(g, px, py, nx, ny, 2.2f + 1.2f * bt, Draw.alpha(GLINT, a));
                if (s % 2 == 1) sprite(g, GLOW, 64, 64, nx, ny, 10 + 12 * bt, 10 + 12 * bt, 0, Draw.alpha(LIGHT, (.5f + .5f * bt) * a));
                px = nx; py = ny;
            }
        }
        pose.popMatrix();
    }

    // ---------------------------------------------------------------- the hatch

    /**
     * Two wings of golden light behind the egg. Each is an arm arcing up and out from the
     * shoulder to a wrist, with ten feathers fanning off it, short near the body and long past
     * the wrist, a faint membrane between them, so it reads as a wing and not a fan of rays (the
     * first try was evenly spread strokes and looked like a sunburst). Folded down, they sweep
     * open on the hatch and overshoot, then beat slowly, shedding motes off the feather tips.
     */
    private static void wings(GuiGraphicsExtractor g, float t, float cx, float cy, float r, float out) {
        float open = Anim.outBack(seg(t, HIT, HIT + 480)), flap = Mth.sin((t - HIT - 480) / 520f) * seg(t, HIT + 480, HIT + 900);
        float a = Math.min(1f, seg(t, HIT, HIT + 120) * 1.2f) * (.85f + .15f * FrostPop.pulse(t, HIT)) * out;
        if (a <= 0) return;
        g.nextStratum();
        for (int side = -1; side <= 1; side += 2) {
            float sx = cx + side * r * .12f, sy = cy - r * .05f;
            // The wrist: folded low by the body, open high and out; the beat lifts and drops it.
            float wx = sx + side * r * Mth.lerp(open, .18f, .62f), wy = sy + r * Mth.lerp(open, .3f, -.5f + .08f * flap);
            float ex = (sx + wx) / 2 + side * r * .02f, ey = Math.min(sy, wy) - r * .12f * open;
            float[] tipX = new float[10], tipY = new float[10], rootX = new float[10], rootY = new float[10];
            for (int k = 0; k < 10; k++) {
                float u = Math.min(1f, k / 6f), v = k / 9f;
                // A point along the arm (a curve through ex, ey).
                float rx = (1 - u) * (1 - u) * sx + 2 * u * (1 - u) * ex + u * u * wx, ry = (1 - u) * (1 - u) * sy + 2 * u * (1 - u) * ey + u * u * wy;
                float ang = Mth.lerp(v, 1.35f, -.2f) + (1 - open) * .9f + .06f * flap * v;
                float len = r * (.3f + .6f * v) * (.4f + .6f * open);
                rootX[k] = rx; rootY[k] = ry;
                tipX[k] = rx + side * Mth.cos(ang) * len; tipY[k] = ry + Mth.sin(ang) * len;
            }
            for (int k = 0; k < 9; k++) {
                tri(g, TRI_FADE, rootX[k], rootY[k], tipX[k], tipY[k], tipX[k + 1], tipY[k + 1], Draw.alpha(GOLD, .5f * a));
                tri(g, TRI_FADE, rootX[k + 1], rootY[k + 1], rootX[k], rootY[k], tipX[k + 1], tipY[k + 1], Draw.alpha(GOLD, .35f * a));
            }
            for (int k = 0; k < 10; k++) {
                float mx = (rootX[k] + tipX[k]) / 2 + side * 3, my = (rootY[k] + tipY[k]) / 2 - 3;
                stroke(g, rootX[k], rootY[k], mx, my, 14, Draw.alpha(GOLD, .35f * a));
                stroke(g, mx, my, tipX[k], tipY[k], 14, Draw.alpha(GOLD, .35f * a));
                stroke(g, rootX[k], rootY[k], mx, my, 3.4f, Draw.alpha(LIGHT, .9f * a));
                stroke(g, mx, my, tipX[k], tipY[k], 2.6f, Draw.alpha(LIGHT, .9f * a));
                sprite(g, GLOW, 64, 64, tipX[k], tipY[k], 8, 8, 0, Draw.alpha(GLINT, .75f * a));
            }
            // The arm: the wing's bright leading edge.
            float px = sx, py = sy;
            for (int s2 = 1; s2 <= 8; s2++) {
                float u = s2 / 8f;
                float nx = (1 - u) * (1 - u) * sx + 2 * u * (1 - u) * ex + u * u * wx, ny = (1 - u) * (1 - u) * sy + 2 * u * (1 - u) * ey + u * u * wy;
                stroke(g, px, py, nx, ny, 18, Draw.alpha(GOLD, .35f * a));
                stroke(g, px, py, nx, ny, 4.5f - 2 * u, Draw.alpha(GLINT, a));
                px = nx; py = ny;
            }
            sprite(g, GLOW, 64, 64, wx, wy, 22, 22, 0, Draw.alpha(LIGHT, .9f * a));
            g.nextStratum();
            for (int m = 0; m < 18; m++) {
                float st = HIT + 500 + rnd(m, 1111) * 1_800, life = seg(t, st, st + 1_100);
                if (life <= 0 || life >= 1) continue;
                int k = 3 + (int) (rnd(m, 1112) * 7);
                float x = tipX[k] + Mth.sin(t / 200f + m) * 5, y = tipY[k] + life * r * .5f;
                sprite(g, GLOW, 64, 64, x, y, 6, 6, 0, Draw.alpha(LIGHT, Mth.sin(life * Mth.PI) * a));
            }
        }
    }

    /** The shell, blown apart: dark pieces with gold-lit edges, flung out turning and falling. */
    private static void shell(GuiGraphicsExtractor g, float t, float cx, float cy, float r, float out) {
        float k = seg(t, HIT, HIT + 1_000);
        if (k >= 1) return;
        g.nextStratum();
        for (int i = 0; i < 44; i++) {
            float s = Math.min(1f, k * (1 + .5f * rnd(i, 1121)));
            if (s >= 1) continue;
            float ang = rnd(i, 1122) * Mth.TWO_PI, d = r * (.15f + 1.5f * Anim.outCubic(s)) * (.5f + .5f * rnd(i, 1123));
            float x = cx + Mth.cos(ang) * d, y = cy + Mth.sin(ang) * d + r * .8f * s * s, sz = r * (.025f + .035f * rnd(i, 1124)), rot = (rnd(i, 1125) - .5f) * 14 * s;
            sprite(g, GLOW, 64, 64, x, y, sz * 4, sz * 4, 0, Draw.alpha(GOLD, .5f * (1 - s) * out));
            float c = Mth.cos(rot), sn = Mth.sin(rot);
            float ax = x + c * sz, ay = y + sn * sz, bx = x - sn * sz * .8f - c * sz * .5f, by = y + c * sz * .8f - sn * sz * .5f, qx = x + sn * sz * .7f - c * sz * .6f, qy = y - c * sz * .7f - sn * sz * .6f;
            float al = (1 - s * s) * out;
            tri(g, TRI, ax, ay, bx, by, qx, qy, Draw.alpha(SHELL, al));
            tri(g, TRI_FADE, ax, ay, bx, by, qx, qy, Draw.alpha(GOLD, .55f * al));
            stroke(g, ax, ay, bx, by, 1.6f, Draw.alpha(LIGHT, al));
            stroke(g, qx, qy, ax, ay, 1.2f, Draw.alpha(GOLD, al));
            if (i % 15 == 14) g.nextStratum();
        }
    }

    /** The border: a gold line, glowing with the cracks and on every beat; after the hatch, warm, with a light running round it. */
    private static void border(GuiGraphicsExtractor g, float t, int w, int h, float cr, float out) {
        float in = seg(t, 0, 250) * out;
        if (in <= 0) return;
        boolean after = t >= HIT;
        float glow = after ? .6f + .4f * FrostPop.pulse(t, HIT) + .4f * (1 - seg(t, HIT, HIT + 600)) : (.3f + .4f * cr + .5f * beat(t)) * (t >= CUT ? .4f : 1f);
        int inset = 4;
        float bw = w - inset * 2, bh = h - inset * 2, perimeter = 2f * (bw + bh);
        g.nextStratum();
        float[][] sides = {{inset, inset, w - inset, inset}, {w - inset, inset, w - inset, h - inset}, {w - inset, h - inset, inset, h - inset}, {inset, h - inset, inset, inset}};
        for (float[] sd : sides) {
            stroke(g, sd[0], sd[1], sd[2], sd[3], 16, Draw.alpha(GOLD, .35f * glow * in));
            stroke(g, sd[0], sd[1], sd[2], sd[3], 4, Draw.alpha(Draw.lerp(0x4A3006, LIGHT, Math.min(1f, glow)), in));
        }
        if (after) {
            float p = ((t - HIT) * .7f) % perimeter;
            for (int tail = 0; tail < 8; tail++) {
                float[] at = onEdge(((p - tail * 10) % perimeter + perimeter) % perimeter, bw, bh);
                sprite(g, GLOW, 64, 64, at[0] + inset, at[1] + inset, 16 - tail * 1.6f, 16 - tail * 1.6f, 0, Draw.alpha(tail == 0 ? GLINT : GOLD, (1 - tail / 8f) * in));
            }
        }
    }

    private static float sq(float x) { return x * x; }
}
