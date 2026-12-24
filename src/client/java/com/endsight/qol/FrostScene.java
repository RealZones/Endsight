package com.endsight.qol;

import com.endsight.storage.Recipes;
import com.endsight.ui.Anim;
import com.endsight.ui.Draw;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.util.Mth;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

import static com.endsight.qol.DropScene.*;

/**
 * Frozen Core: the altar sacrifice. Its own lore calls it an RNGesus drop from sacrificing
 * Wise Dragon Armor at the Ritual Altar, so that is the scene.
 *
 * A frost altar draws itself on the ground, and the four Wise Dragon pieces (the real items,
 * as the mod has seen them) drop onto it one after another, faster each time; each freezes
 * over, cracks, and breaks into splinters of ice drawn down into the altar, and its slot in the
 * row at the top frosts over. After the fourth, time stops: frost seals the whole screen like
 * a pane of glass, and on four taps cracks run out across it from the middle, forking as they
 * go, light leaking through them. A breath of nothing. Then the pane shatters: the middle of it
 * blows toward you, the rest falls away, and the core is behind it, frost circling at its feet.
 * Half a second later it pulses, sparkles bursting off it.
 *
 * Fear's notes on the versions so far: of three full-screen cracks (a straight-line grid over a
 * flat fill, a spider web of spokes and rings, forking root-like cracks) the grid was the best
 * but still looked cheap. This is that grid made better: cells split either way so it stops
 * reading as a mesh, cracks that run out tap by tap instead of fading in, thick near the
 * middle and fine at the edges with a dark under-edge like cut glass, a sheen on each closed
 * piece, and light leaking through them in the hold. He liked the shatter, so it is the
 * first version's, along the same lines. The altar is the first version's too, made cleaner: a second round
 * added a slab, pillars, runes and a snowflake behind the core, and he wanted none of it.
 */
final class FrostScene {
    private FrostScene() { }

    static final int LENGTH = 5_300;
    /** When each armor piece starts to fall: 400, 350 and 300 ms apart. */
    static final int[] DROPS = {200, 600, 950, 1_250};
    static final int FALL = 260, FREEZE_AT = 60, BREAK_AT = 300;
    /** Time stops and frost seals the screen; cracks run; the hold; the shatter. */
    static final int SEAL = 1_850, CRACK = 2_300, HOLD = 2_700, HIT = 2_850, PULSE = 520;
    private static final int ICE = 0x8FE3FF, PALE = 0xEAF8FF, DEEP = 0x04111F, GLINT = 0xFFFFFF;
    private static final Theme THEME = new Theme(Kind.FROZEN, ICE, PALE, DEEP);
    private record Piece(String name, Item fallback) { }
    private static final Piece[] ARMOR = {
            new Piece("Wise Dragon Helmet", Items.PLAYER_HEAD), new Piece("Wise Dragon Chestplate", Items.LEATHER_CHESTPLATE),
            new Piece("Wise Dragon Leggings", Items.LEATHER_LEGGINGS), new Piece("Wise Dragon Boots", Items.LEATHER_BOOTS)};
    private static final ItemStack[] ICONS = new ItemStack[4];
    /** The altar's floor is seen at an angle: circles on it are this flat. */
    private static final float SQ = .3f;
    private static ItemStack armor(int i) {
        if (ICONS[i] == null) {
            ItemStack real = Recipes.icon(ARMOR[i].name());
            ICONS[i] = real != null && !real.isEmpty() ? real : new ItemStack(ARMOR[i].fallback());
        }
        return ICONS[i];
    }

    /** When piece i breaks. */
    private static float brk(int i) { return DROPS[i] + FALL + BREAK_AT; }

    /** How many pieces have been taken, smoothly, 0 to 4. */
    static float taken(float t) {
        float v = 0;
        for (int i = 0; i < DROPS.length; i++) v += seg(t, brk(i), brk(i) + 200);
        return v;
    }

    private static float pulse(float t) { return t >= HIT + PULSE ? (float) Math.exp(-(t - HIT - PULSE) / 110f) : 0; }

    /** A piece's impact, 0 to 1, as it lands and as it breaks. */
    private static float impact(float t) {
        float k = 0;
        for (int i = 0; i < DROPS.length; i++) {
            float land = DROPS[i] + FALL, brk = brk(i);
            if (t >= land) k = Math.max(k, (float) Math.exp(-(t - land) / 80f) * (.5f + .1f * i));
            if (t >= brk) k = Math.max(k, (float) Math.exp(-(t - brk) / 90f) * (.7f + .1f * i));
        }
        return t < SEAL ? k : 0;
    }

    static void draw(GuiGraphicsExtractor g, Font font, String heading, String item, ItemStack stack, float t, int w, int h, boolean flashes) {
        Theme th = THEME;
        float out = 1f - seg(t, LENGTH - 600, LENGTH - 100);
        float cx = w / 2f, cy = h / 2f - h * .06f, r = Math.min(w, h) * .5f;
        float altarY = cy + r * .5f, tk = taken(t), imp = impact(t);
        boolean after = t >= HIT;

        float dim = Anim.outCubic(seg(t, 0, 200)) * out;
        g.nextStratum();
        g.fill(0, 0, w, h, Draw.alpha(0x02101C, (.62f + .05f * tk) * dim));
        sprite(g, VIGNETTE, 256, 160, cx, h / 2f, w, h, 0, Draw.alpha(DEEP, dim));

        float shake = 6f * imp + 3.5f * tap(t) + (after ? 11f * sq(1 - seg(t, HIT, HIT + 420)) + 4f * pulse(t) : 0);
        float zoom = after ? 1f + .15f * (1 - Anim.outCubic(seg(t, HIT, HIT + 420))) + .05f * pulse(t)
                : 1f + .015f * tk + .03f * imp + .04f * seg(t, SEAL, HOLD) + .015f * tap(t);
        var pose = g.pose();
        pose.pushMatrix();
        pose.translate(Mth.sin(t * .9f) * shake, Mth.cos(t * 1.3f) * shake);
        pose.translate(cx, cy); pose.scale(zoom, zoom); pose.translate(-cx, -cy);

        if (!after) {
            altar(g, t, cx, altarY, r, tk, imp, dim);
            pieces(g, t, cx, altarY, r, dim);
            slots(g, t, cx, cy - r * .8f, r, dim);
            if (stack != null && !stack.isEmpty()) {
                // The core's skin is fetched before it is shown, with a flat icon off screen.
                pose.pushMatrix(); pose.translate(-40, -40); pose.scale(.05f, .05f); g.fakeItem(stack, 0, 0); pose.popMatrix();
            }
        } else {
            reveal(g, t, cx, cy, r, out);
            halo(g, t, cx, cy, r, out, false);
            core(g, stack, t, cx, cy, r);
            halo(g, t, cx, cy, r, out, true);
            sparkles(g, t, cx, cy, r, out);
        }
        title(g, font, th, heading, item, 0, t, HIT, cx, cy + r * .62f, w, out);
        pose.popMatrix();
        // The pane sits on the screen itself, so it and the border are outside the zoom.
        pane(g, t, cx, cy, w, h, out);
        border(g, t, w, h, tk, imp, out);
        if (flashes && after && t < HIT + 130) {
            float k = 1f - (t - HIT) / 130f;
            g.nextStratum();
            g.fill(0, 0, w, h, Draw.alpha(PALE, .32f * k * k * out));
        }
    }

    // ---------------------------------------------------------------- the altar

    /**
     * The altar: a frost circle on the ground, seen at an angle, drawing itself in the first
     * moments: two rings, dial ticks round the outer one, eight spokes with a node at each, and
     * four marks that light as each piece is taken. Its light deepens with every sacrifice.
     *
     * Each ring is a hairline drawn in strokes over one smooth glow (the ring texture squashed to
     * the ellipse). Glowing each stroke instead beaded the ring where the strokes overlapped.
     */
    private static void altar(GuiGraphicsExtractor g, float t, float cx, float y, float r, float tk, float imp, float a) {
        float draw = Anim.outCubic(seg(t, 0, 420)), glow = .3f + .15f * tk + .5f * imp, rad = r * 1.05f;
        g.nextStratum();
        sprite(g, GLOW, 64, 64, cx, y, rad * 2.6f * draw, rad * 2.6f * SQ * 1.5f * draw, 0, Draw.alpha(ICE, (.22f + .1f * tk + .35f * imp) * a));
        sprite(g, DISC, 128, 128, cx, y, rad * 2f * draw, rad * 2f * SQ * draw, 0, Draw.alpha(0x2A6A88, (.18f + .08f * tk) * a));
        sprite(g, DISC, 128, 128, cx, y, rad * 1.24f * draw, rad * 1.24f * SQ * draw, 0, Draw.alpha(ICE, (.1f + .1f * tk + .25f * imp) * a));
        for (int ring = 0; ring < 2; ring++) {
            float rr = rad * (ring == 0 ? 1f : .62f), size = rr * 2 / .906f;
            g.nextStratum();
            sprite(g, RING, 512, 512, cx, y, size, size * SQ, 0, Draw.alpha(ICE, (ring == 0 ? .55f : .4f) * glow * draw * a));
            int segs = 96;
            for (int k = 0; k < segs * draw; k++) {
                float a0 = k / (float) segs * Mth.TWO_PI - Mth.HALF_PI, a1 = (k + 1) / (float) segs * Mth.TWO_PI - Mth.HALF_PI;
                stroke(g, cx + Mth.cos(a0) * rr, y + Mth.sin(a0) * rr * SQ, cx + Mth.cos(a1) * rr, y + Mth.sin(a1) * rr * SQ,
                        ring == 0 ? 2.6f : 1.8f, Draw.alpha(PALE, (.6f + .4f * glow) * a));
            }
        }
        g.nextStratum();
        for (int k = 0; k < 32; k++) {
            if (k / 32f > draw) break;
            boolean major = k % 4 == 0;
            float ang = k / 32f * Mth.TWO_PI - t / 8_000f, o = rad * (major ? 1.1f : 1.07f), in2 = rad * (major ? .95f : 1.02f);
            stroke(g, cx + Mth.cos(ang) * in2, y + Mth.sin(ang) * in2 * SQ, cx + Mth.cos(ang) * o, y + Mth.sin(ang) * o * SQ, major ? 2.2f : 1.3f,
                    Draw.alpha(PALE, (major ? .55f + .45f * glow : .35f + .3f * glow) * a));
        }
        g.nextStratum();
        for (int k = 0; k < 8; k++) {
            float grow = Anim.outCubic(seg(t, 120 + k * 25, 360 + k * 25));
            if (grow <= 0) continue;
            float ang = k / 8f * Mth.TWO_PI + t / 6_000f;
            float x0 = cx + Mth.cos(ang) * rad * .62f, y0 = y + Mth.sin(ang) * rad * .62f * SQ;
            float x1 = cx + Mth.cos(ang) * rad * (.62f + .38f * grow), y1 = y + Mth.sin(ang) * rad * (.62f + .38f * grow) * SQ;
            stroke(g, x0, y0, x1, y1, 5, Draw.alpha(ICE, .35f * glow * a));
            stroke(g, x0, y0, x1, y1, 1.6f, Draw.alpha(PALE, (.55f + .45f * glow) * a));
            float n = 5 * grow;
            sprite(g, GLOW, 64, 64, x1, y1, n * 3, n * 3, 0, Draw.alpha(ICE, .45f * glow * a));
            tri(g, TRI, x1, y1 - n, x1 - n * .55f, y1, x1 + n * .55f, y1, Draw.alpha(PALE, a));
            tri(g, TRI, x1, y1 + n, x1 - n * .55f, y1, x1 + n * .55f, y1, Draw.alpha(ICE, a));
        }
        // Four marks on the inner ring, one lit for each piece taken: small crystals, not blobs.
        for (int k = 0; k < 4; k++) {
            float lit = Mth.clamp(tk - k, 0, 1), ang = k / 4f * Mth.TWO_PI + Mth.PI / 4;
            float x = cx + Mth.cos(ang) * rad * .4f, yy = y + Mth.sin(ang) * rad * .4f * SQ, s = 4.5f + 2f * lit;
            if (lit > 0) sprite(g, GLOW, 64, 64, x, yy, 34 * lit, 20 * lit, 0, Draw.alpha(ICE, .7f * lit * a));
            tri(g, TRI, x, yy - s, x - s * .55f, yy, x + s * .55f, yy, Draw.alpha(Draw.lerp(0x3F86A6, GLINT, lit), a));
            tri(g, TRI, x, yy + s * .7f, x - s * .55f, yy, x + s * .55f, yy, Draw.alpha(Draw.lerp(0x1F5570, ICE, lit), a));
        }
    }

    /**
     * The armor: each piece drops onto the altar, lands with a jolt, frosts over and cracks,
     * then breaks into splinters of ice that swirl down into the altar.
     */
    private static void pieces(GuiGraphicsExtractor g, float t, float cx, float y, float r, float a) {
        var pose = g.pose();
        for (int i = 0; i < DROPS.length; i++) {
            float start = DROPS[i], land = start + FALL, brk = brk(i);
            if (t < start) continue;
            float size = r * .48f;
            if (t < brk) {
                float fall = seg(t, start, land), py = y - r * .22f - (1 - fall * fall) * r * 1.6f;
                float squash = t >= land ? 1f + .15f * (float) Math.exp(-(t - land) / 60f) : 1f;
                float frost = seg(t, land + FREEZE_AT, brk);
                g.nextStratum();
                sprite(g, GLOW, 64, 64, cx, py, size * 1.8f, size * 1.8f, 0, Draw.alpha(frost > 0 ? PALE : ICE, (.3f + .5f * frost) * a));
                pose.pushMatrix();
                pose.translate(cx, py);
                pose.rotate((1 - fall) * (i % 2 == 0 ? .6f : -.6f));
                pose.scale(size / 16f * squash, size / 16f / squash);
                g.fakeItem(armor(i), -8, -8);
                pose.popMatrix();
                if (frost > 0) {
                    sprite(g, GLOW, 64, 64, cx, py, size * 1.1f, size * 1.1f, 0, Draw.alpha(PALE, .55f * frost * a));
                    for (int c = 0; c < 4; c++) {
                        float grow = seg(frost, .3f + c * .12f, .7f + c * .1f);
                        if (grow <= 0) continue;
                        float ang = c * 1.7f + i, len = size * .45f * grow;
                        float x0 = cx + Mth.cos(ang) * size * .1f, y0 = py + Mth.sin(ang) * size * .1f;
                        stroke(g, x0, y0, x0 + Mth.cos(ang + .3f) * len, y0 + Mth.sin(ang + .3f) * len, 4, Draw.alpha(GLINT, a));
                    }
                }
            } else {
                // Broken: a flash, a column of cold light where it stood, and splinters thrown
                // out that swirl down into the altar.
                float k = seg(t, brk, brk + 750);
                if (k >= 1) continue;
                float py = y - r * .22f;
                g.nextStratum();
                float flash = 1f - seg(t, brk, brk + 220);
                sprite(g, GLOW, 64, 64, cx, py, r * (.6f + .9f * (1 - flash)), r * (.6f + .9f * (1 - flash)), 0, Draw.alpha(PALE, .9f * flash * a));
                tri(g, TRI_FADE, cx, y, cx - r * .12f, y - r * 1.4f * (1 - k), cx + r * .12f, y - r * 1.4f * (1 - k), Draw.alpha(ICE, .6f * (1 - k) * a));
                for (int p = 0; p < 24; p++) {
                    float burst = Anim.outCubic(Math.min(1f, k * 3f)), back = (float) Math.pow(seg(k, .35f, 1f), 2);
                    float ang = p / 24f * Mth.TWO_PI + back * 3f + i, d = r * (.2f + .5f * rnd(p + i * 30, 601)) * burst * (1 - back);
                    float px = cx + Mth.cos(ang) * d, cyy = py + (y - py) * back + Mth.sin(ang) * d * .55f;
                    float sz = 4 + 5 * rnd(p + i * 30, 602), dir = ang + Mth.HALF_PI;
                    float ux = Mth.cos(dir) * sz, uy = Mth.sin(dir) * sz * .7f, nx = -uy * .22f, ny = ux * .22f;
                    sprite(g, GLOW, 64, 64, px, cyy, sz * 2.2f, sz * 2.2f, 0, Draw.alpha(ICE, .55f * (1 - k) * a));
                    tri(g, TRI, px + ux, cyy + uy, px - ux * .7f + nx, cyy - uy * .7f + ny, px - ux * .7f - nx, cyy - uy * .7f - ny, Draw.alpha(GLINT, (1 - k) * a));
                }
            }
        }
    }

    /** Four armor slots at the top, filling with frost as each piece is given. */
    private static void slots(GuiGraphicsExtractor g, float t, float cx, float y, float r, float a) {
        float in = Anim.outBack(seg(t, 0, 300)) * a;
        if (in <= 0) return;
        float s = r * .2f, gap = s * .35f, total = 4 * s + 3 * gap, x0 = cx - total / 2;
        var pose = g.pose();
        g.nextStratum();
        for (int i = 0; i < 4; i++) {
            float x = x0 + i * (s + gap), took = Mth.clamp(taken(t) - i, 0, 1);
            float flash = t >= brk(i) ? (float) Math.exp(-(t - brk(i)) / 150f) : 0;
            Draw.roundedRect(g, Math.round(x) - 2, Math.round(y) - 2, Math.round(s) + 4, Math.round(s) + 4, 4, Draw.alpha(Draw.lerp(0x1A3A50, PALE, took), in));
            Draw.roundedRect(g, Math.round(x), Math.round(y), Math.round(s), Math.round(s), 3, Draw.alpha(Draw.lerp(0x06121C, 0x2A6A88, took), in));
            if (took > 0) sprite(g, GLOW, 64, 64, x + s / 2, y + s / 2, s * (1.6f + flash), s * (1.6f + flash), 0, Draw.alpha(ICE, (.3f + .6f * flash) * in));
            pose.pushMatrix();
            pose.translate(x + s / 2, y + s / 2);
            float sc = s * .7f / 16f;
            pose.scale(sc, sc);
            g.fakeItem(armor(i), -8, -8);
            pose.popMatrix();
            if (took > 0) g.fill(Math.round(x), Math.round(y), Math.round(x + s), Math.round(y + s), Draw.alpha(PALE, .5f * took * in));
        }
    }

    // ---------------------------------------------------------------- the pane

    private static final int COLS = 7, ROWS = 5;

    /** The pane's grid point (i, j), jittered inside, square on the screen's edge. Cracks and the shatter both follow it. */
    private static float[] point(int i, int j, int w, int h) {
        float x = j / (float) COLS * w, y = i / (float) ROWS * h;
        if (j > 0 && j < COLS) x += (rnd(i * 31 + j, 611) - .5f) * w / COLS * .7f;
        if (i > 0 && i < ROWS) y += (rnd(i * 31 + j, 612) - .5f) * h / ROWS * .7f;
        return new float[]{x, y};
    }

    /** Which way cell (i, j) splits: corner to corner one way or the other. Always the same way read as a mesh. */
    private static boolean leans(int i, int j) { return rnd(i * 31 + j, 613) < .5f; }

    /** The cell's two pieces, three points each. */
    private static float[][][] pieces(int i, int j, int w, int h) {
        float[] a = point(i, j, w, h), b = point(i, j + 1, w, h), c = point(i + 1, j, w, h), d = point(i + 1, j + 1, w, h);
        return leans(i, j) ? new float[][][]{{a, b, d}, {a, d, c}} : new float[][][]{{a, b, c}, {b, d, c}};
    }

    /** The four taps (the glass hits in DropSceneSound), each running the cracks further out; the last takes them past every edge. */
    private static final int[] STAGE_AT = {0, 140, 250, 330};
    private static final float[] STAGE_REACH = {.18f, .45f, .75f, 1.2f};

    /** How far the cracks have run from the middle, as a share of the distance to the farthest corner. */
    private static float reach(float t) {
        float d = 0;
        for (int s = 0; s < STAGE_AT.length; s++) {
            float at = CRACK + STAGE_AT[s];
            if (t < at) break;
            float from = s == 0 ? 0 : STAGE_REACH[s - 1];
            d = from + (STAGE_REACH[s] - from) * Anim.outCubic(seg(t, at, at + 90));
        }
        return d;
    }

    /** The jolt of each tap, sharp and quickly gone. */
    private static float tap(float t) {
        if (t >= HIT) return 0;
        float k = 0;
        for (int at : STAGE_AT) if (t >= CRACK + at) k = Math.max(k, (float) Math.exp(-(t - CRACK - at) / 70f));
        return k;
    }

    /**
     * The frozen pane. From SEAL frost spreads in from the edges until the whole screen is
     * iced over like glass, a sheen sliding across it; from CRACK cracks run out from the middle
     * along the pane's break lines, tap by tap; at the hit it shatters along them.
     */
    private static void pane(GuiGraphicsExtractor g, float t, float cx, float cy, int w, int h, float out) {
        if (t < SEAL) return;
        if (t >= HIT) { shatter(g, t, cx, cy, w, h, out); return; }
        float seal = Anim.outCubic(seg(t, SEAL, CRACK - 50));
        g.nextStratum();
        float fs = 1.7f - .7f * seal;
        sprite(g, FROST, 512, 320, w / 2f, h / 2f, w * fs, h * fs, 0, Draw.alpha(PALE, .85f * seal * out));
        g.fill(0, 0, w, h, Draw.alpha(0xCFEFFF, .1f * seal * out));
        float sweep = seg(t, SEAL, HIT);
        sprite(g, GLOW, 64, 64, -w * .3f + w * 1.6f * sweep, h / 2f, w * .22f, h * 2.2f, -.5f, Draw.alpha(GLINT, .13f * seal * out));
        if (t < CRACK) return;
        float big = Math.max(Mth.sqrt(cx * cx + cy * cy), Mth.sqrt(cx * cx + (h - cy) * (h - cy)));
        float reach = reach(t) * big, hold = seg(t, HOLD, HIT);
        // A sheen on each piece once all its edges have cracked, brightest at one corner, each
        // catching the light differently, as broken glass does.
        g.nextStratum();
        for (int i = 0; i < ROWS; i++) {
            for (int j = 0; j < COLS; j++) {
                float[][][] ps = pieces(i, j, w, h);
                for (int q = 0; q < 2; q++) {
                    float[][] v = ps[q];
                    float far = 0;
                    for (float[] p : v) far = Math.max(far, Mth.sqrt((p[0] - cx) * (p[0] - cx) + (p[1] - cy) * (p[1] - cy)));
                    float closed = Mth.clamp((reach - far) / 40f, 0, 1);
                    if (closed <= 0) continue;
                    int seed = i * 20 + j * 2 + q, lit = (int) (rnd(seed, 614) * 3);
                    tri(g, TRI_FADE, v[lit][0], v[lit][1], v[(lit + 1) % 3][0], v[(lit + 1) % 3][1], v[(lit + 2) % 3][0], v[(lit + 2) % 3][1],
                            Draw.alpha(GLINT, (.05f + .13f * rnd(seed, 615) + .06f * hold) * closed * out));
                }
            }
            g.nextStratum();
        }
        // The cracks: every break line that is not the screen's own edge, grown from its end
        // nearer the middle.
        for (int i = 0; i <= ROWS; i++) {
            for (int j = 0; j <= COLS; j++) {
                float[] p = point(i, j, w, h);
                if (j < COLS && i > 0 && i < ROWS) crack(g, p, point(i, j + 1, w, h), cx, cy, big, reach, hold, out, i * 50 + j * 3);
                if (i < ROWS && j > 0 && j < COLS) crack(g, p, point(i + 1, j, w, h), cx, cy, big, reach, hold, out, i * 50 + j * 3 + 1);
                if (i < ROWS && j < COLS) {
                    float[] a = leans(i, j) ? p : point(i, j + 1, w, h), b = leans(i, j) ? point(i + 1, j + 1, w, h) : point(i + 1, j, w, h);
                    crack(g, a, b, cx, cy, big, reach, hold, out, i * 50 + j * 3 + 2);
                }
            }
            g.nextStratum();
        }
        // Where it was struck: a small white bruise, flaring on each tap and through the hold.
        float glare = 16 + 40 * hold + 10 * tap(t);
        sprite(g, GLOW, 64, 64, cx, cy, glare, glare, 0, Draw.alpha(GLINT, (.55f + .25f * tap(t) + .3f * hold) * seg(t, CRACK, CRACK + 60) * out));
    }

    /**
     * One crack along a break line, grown out from its nearer end as the reach passes it. It
     * is thick near the middle and fine at the edges: a white line over a dark under-edge, so it
     * reads as cut glass, with a fainter second edge beside it for the glass's thickness, in a
     * cold glow that brightens through the hold as light leaks through.
     */
    private static void crack(GuiGraphicsExtractor g, float[] p, float[] q, float cx, float cy, float big, float reach, float hold, float out, int seed) {
        float dp = Mth.sqrt((p[0] - cx) * (p[0] - cx) + (p[1] - cy) * (p[1] - cy)), dq = Mth.sqrt((q[0] - cx) * (q[0] - cx) + (q[1] - cy) * (q[1] - cy));
        if (dq < dp) { float[] s = p; p = q; q = s; float d = dp; dp = dq; dq = d; }
        if (reach <= dp) return;
        float f = Math.min(1f, (reach - dp) / Math.max(1f, dq - dp));
        float x1 = p[0] + (q[0] - p[0]) * f, y1 = p[1] + (q[1] - p[1]) * f;
        float wide = (2.8f - 1.6f * Math.min(1f, dp / big)) * (.8f + .4f * rnd(seed, 616));
        float len = Mth.sqrt((x1 - p[0]) * (x1 - p[0]) + (y1 - p[1]) * (y1 - p[1]));
        if (len < .5f) return;
        float nx = -(y1 - p[1]) / len, ny = (x1 - p[0]) / len, gap = wide * .9f + 1;
        stroke(g, p[0], p[1], x1, y1, wide * (4f + 3f * hold), Draw.alpha(ICE, (.22f + .55f * hold) * out));
        stroke(g, p[0] + 1, p[1] + 1, x1 + 1, y1 + 1, wide, Draw.alpha(0x06263A, .55f * out));
        stroke(g, p[0] + nx * gap, p[1] + ny * gap, x1 + nx * gap, y1 + ny * gap, wide * .5f, Draw.alpha(PALE, .35f * out));
        stroke(g, p[0], p[1], x1, y1, wide, Draw.alpha(GLINT, .95f * out));
    }

    /** The shatter, along the pane's break lines; a spray of glass dust with it. */
    private static void shatter(GuiGraphicsExtractor g, float t, float cx, float cy, int w, int h, float out) {
        float k = seg(t, HIT, HIT + 1_000);
        if (k >= 1) return;
        g.nextStratum();
        for (int i = 0; i < ROWS; i++) {
            for (int j = 0; j < COLS; j++) {
                float[][][] ps = pieces(i, j, w, h);
                shard(g, ps[0][0], ps[0][1], ps[0][2], cx, cy, k, i * 20 + j * 2, w, h, out);
                shard(g, ps[1][0], ps[1][1], ps[1][2], cx, cy, k, i * 20 + j * 2 + 1, w, h, out);
            }
            g.nextStratum();
        }
        float dust = seg(t, HIT, HIT + 650), big = Math.max(w, h) * .6f;
        if (dust >= 1) return;
        for (int s = 0; s < 44; s++) {
            float ang = rnd(s, 691) * Mth.TWO_PI, dd = big * (.06f + .8f * rnd(s, 692)) * Anim.outCubic(dust), sz = 2 + 2.5f * rnd(s, 693);
            sprite(g, GLOW, 64, 64, cx + Mth.cos(ang) * dd, cy + Mth.sin(ang) * dd + dust * dust * 50, sz, sz, 0, Draw.alpha(PALE, (1 - dust) * out));
        }
    }

    /**
     * One piece of the pane: pushed out from the middle, turning and catching the light,
     * falling. The middle ones fly at you and are gone at once: they start part spent, so the
     * hit frame shows the core rather than a pane of lines over it.
     */
    private static void shard(GuiGraphicsExtractor g, float[] a, float[] b, float[] c, float cx, float cy, float k, int seed, int w, int h, float out) {
        float mx = (a[0] + b[0] + c[0]) / 3, my = (a[1] + b[1] + c[1]) / 3;
        float dx = mx - cx, dy = my - cy, dist = Mth.sqrt(dx * dx + dy * dy), near = 1f - Math.min(1f, dist / (Math.min(w, h) * .45f));
        float life = Math.min(1f, k / (.12f + .55f * (1 - near) * (1 - near)) + .75f * near);
        if (life >= 1) return;
        float e = Anim.outCubic(life), push = (140 + 260 * rnd(seed, 621)) * e;
        float ox = dist > 1 ? dx / dist * push : 0, oy = (dist > 1 ? dy / dist * push : 0) + 700 * life * life * (1 - near);
        float grow = 1f + 1.6f * near * e, rot = (rnd(seed, 622) - .5f) * 2.4f * e;
        float cos = Mth.cos(rot), sin = Mth.sin(rot);
        float[][] v = {a, b, c};
        float[] xs = new float[3], ys = new float[3];
        for (int i = 0; i < 3; i++) {
            float lx = (v[i][0] - mx) * grow, ly = (v[i][1] - my) * grow;
            xs[i] = mx + ox + lx * cos - ly * sin;
            ys[i] = my + oy + lx * sin + ly * cos;
        }
        float alpha = (1 - life) * (1 - life) * out, shine = Math.abs(Mth.sin(rot * 2.2f + seed));
        tri(g, TRI, xs[0], ys[0], xs[1], ys[1], xs[2], ys[2], Draw.alpha(PALE, (.05f + .16f * shine) * alpha));
        stroke(g, xs[0], ys[0], xs[1], ys[1], 2.2f, Draw.alpha(GLINT, alpha));
        stroke(g, xs[1], ys[1], xs[2], ys[2], 2.2f, Draw.alpha(PALE, (.5f + .4f * shine) * alpha));
        stroke(g, xs[2], ys[2], xs[0], ys[0], 2.2f, Draw.alpha(PALE, .45f * alpha));
    }

    // ---------------------------------------------------------------- the core

    /** Behind the core: cold light and rays, and the snow the shatter set loose. */
    private static void reveal(GuiGraphicsExtractor g, float t, float cx, float cy, float r, float out) {
        float in = seg(t, HIT, HIT + 200), p = pulse(t);
        g.nextStratum();
        sprite(g, RAYS, 512, 512, cx, cy, r * 2.6f, r * 2.6f, (t - HIT) / 7_000f, Draw.alpha(ICE, (.3f + .3f * p) * in * out));
        sprite(g, GLOW, 64, 64, cx, cy, r * 1.4f * (1 + .2f * p), r * 1.4f * (1 + .2f * p), 0, Draw.alpha(ICE, (.3f + .3f * p) * in * out));
        float burst = seg(t, HIT, HIT + 280);
        if (burst < 1) sprite(g, GLOW, 64, 64, cx, cy, r * (1f + 2f * burst), r * (1f + 2f * burst), 0, Draw.alpha(PALE, (1 - burst) * out));
        g.nextStratum();
        for (int i = 0; i < 50; i++) {
            if (i == 25) g.nextStratum();
            float since = (t - HIT) / 1_000f, blast = Anim.outCubic(Math.min(1f, since * 2.5f));
            float ang = rnd(i, 631) * Mth.TWO_PI, d = r * (.4f + 1.8f * rnd(i, 632)) * blast;
            float x = cx + Mth.cos(ang) * d + Mth.sin(since * 2 + i) * 6, y = cy + Mth.sin(ang) * d + since * since * r * .25f + since * r * .2f;
            float s = 2.5f + 3 * rnd(i, 633);
            sprite(g, GLOW, 64, 64, x, y, s, s, 0, Draw.alpha(PALE, .8f * (1 - seg(t, HIT + 1_800, HIT + 2_400)) * out));
        }
    }

    /**
     * The core: bursts in oversized and flips round once, quickly, then settles and floats; then
     * its pulse. Half a turn, not a whole one: Dragsim's core is a flat sprite, and a slow full
     * turn left it edge-on, a thin line, just as its name came in.
     */
    private static void core(GuiGraphicsExtractor g, ItemStack stack, float t, float cx, float cy, float r) {
        if (stack == null || stack.isEmpty()) return;
        float in = seg(t, HIT, HIT + 320);
        float scale = (1.6f - .6f * Anim.outCubic(in)) * (1f + .28f * pulse(t));
        float spin = (1f - Anim.outCubic(seg(t, HIT, HIT + 500))) * Mth.PI;
        g.nextStratum();
        SceneItem.draw(g, stack, cx, cy + Mth.sin(t / 800f) * 2f, r * .4f * scale, spin + Mth.sin(t / 1_500f) * .15f, .05f, 0);
    }

    /**
     * Frost at the core's feet: motes of ice circling on a tilted orbit below it, the far half
     * drawn behind the core and the near half in front, low enough to pass under it. They
     * spiral in after the hit and kick outward on the pulse.
     */
    private static void halo(GuiGraphicsExtractor g, float t, float cx, float cy, float r, float out, boolean front) {
        float in = Anim.outCubic(seg(t, HIT + 120, HIT + 800));
        if (in <= 0) return;
        float spread = 1f + 1.2f * (1 - in) + .25f * pulse(t);
        float oy = cy + r * .42f, rx = r * .6f * spread, ry = r * .1f * spread;
        g.nextStratum();
        for (int j = 0; j < 30; j++) {
            for (int tail = 3; tail >= 0; tail--) {
                float ang = j / 30f * Mth.TWO_PI + (t - HIT) / 1_300f + (rnd(j, 741) - .5f) * .15f - tail * .045f;
                float sn = Mth.sin(ang);
                if ((sn > 0) != front) continue;
                float rr = 1f + (rnd(j, 742) - .5f) * .16f;
                float x = cx + Mth.cos(ang) * rx * rr, y = oy + sn * ry * rr + (rnd(j, 743) - .5f) * r * .03f;
                float near = .5f + .5f * sn, s = (1.6f + 2.2f * near + 1.2f * rnd(j, 744)) * (1 - tail * .2f);
                float a = in * (.3f + .7f * near) * out * (tail == 0 ? 1 : .35f / tail);
                if (tail == 0) sprite(g, GLOW, 64, 64, x, y, s * 3.2f, s * 3.2f, 0, Draw.alpha(ICE, .45f * a));
                sprite(g, GLOW, 64, 64, x, y, s, s, 0, Draw.alpha(GLINT, a));
            }
        }
    }

    /** On its pulse, small six-point frost sparkles burst off it, starting outside it so they never cover it. */
    private static void sparkles(GuiGraphicsExtractor g, float t, float cx, float cy, float r, float out) {
        float k = seg(t, HIT + PULSE, HIT + PULSE + 900);
        if (k <= 0 || k >= 1) return;
        g.nextStratum();
        for (int j = 0; j < 22; j++) {
            float u = Math.min(1f, k * (1.1f + .5f * rnd(j, 751)));
            if (u >= 1) continue;
            float ang = rnd(j, 752) * Mth.TWO_PI + u * .8f, d = r * (.42f + 1.1f * Anim.outCubic(u) * (.6f + .4f * rnd(j, 753)));
            float x = cx + Mth.cos(ang) * d, y = cy + Mth.sin(ang) * d, s = r * (.028f + .02f * rnd(j, 754)) * (1 - u * .6f), turn = u * 2 + j;
            float a = (1 - u) * out;
            sprite(g, GLOW, 64, 64, x, y, s * 4, s * 4, 0, Draw.alpha(ICE, .4f * a));
            for (int arm = 0; arm < 3; arm++) {
                float aa = turn + arm * Mth.PI / 3;
                stroke(g, x - Mth.cos(aa) * s, y - Mth.sin(aa) * s, x + Mth.cos(aa) * s, y + Mth.sin(aa) * s, 1.6f, Draw.alpha(GLINT, a));
            }
            if (j % 8 == 7) g.nextStratum();
        }
    }

    /**
     * The border: an ice line round the screen with a crystal at the middle of each side, one
     * lighting as each piece is given; it flares on every landing and break, goes white as the
     * pane seals, and after the shatter glows cold with a light running round it.
     */
    private static void border(GuiGraphicsExtractor g, float t, int w, int h, float tk, float imp, float out) {
        float in = seg(t, 0, 250) * out;
        if (in <= 0) return;
        boolean after = t >= HIT;
        int inset = 5;
        float bw = w - inset * 2, bh = h - inset * 2, perimeter = 2f * (bw + bh);
        float seal = t >= SEAL && !after ? seg(t, SEAL, CRACK) : 0;
        float glow = after ? .6f + .3f * pulse(t) + .4f * (1 - seg(t, HIT, HIT + 600)) : .3f + .1f * tk + .5f * imp + .4f * seal + .3f * tap(t);
        int col = Draw.lerp(ICE, PALE, seal);
        g.nextStratum();
        float[][] sides = {{inset, inset, w - inset, inset}, {w - inset, inset, w - inset, h - inset}, {w - inset, h - inset, inset, h - inset}, {inset, h - inset, inset, inset}};
        for (float[] sd : sides) {
            stroke(g, sd[0], sd[1], sd[2], sd[3], 18, Draw.alpha(col, .35f * glow * in));
            stroke(g, sd[0], sd[1], sd[2], sd[3], 6, Draw.alpha(Draw.lerp(0x1A3A50, PALE, Math.min(1f, glow)), in));
        }
        float[][] mids = {{w / 2f, inset}, {w - inset, h / 2f}, {w / 2f, h - inset}, {inset, h / 2f}};
        for (int i = 0; i < 4; i++) {
            float lit = after ? 1 : Mth.clamp(tk - i, 0, 1), s = 9 + 7 * lit;
            float x = mids[i][0], y = mids[i][1];
            sprite(g, GLOW, 64, 64, x, y, s * 3, s * 3, 0, Draw.alpha(ICE, (.2f + .6f * lit) * in));
            tri(g, TRI, x, y - s, x - s * .6f, y, x + s * .6f, y, Draw.alpha(lit > 0 ? GLINT : 0x2A6A88, in));
            tri(g, TRI, x, y + s, x - s * .6f, y, x + s * .6f, y, Draw.alpha(lit > 0 ? ICE : 0x1A3A50, in));
        }
        if (after) {
            float p = ((t - HIT) * .7f) % perimeter;
            for (int tail = 0; tail < 8; tail++) {
                float[] at = onEdge(((p - tail * 10) % perimeter + perimeter) % perimeter, bw, bh);
                sprite(g, GLOW, 64, 64, at[0] + inset, at[1] + inset, 16 - tail * 1.6f, 16 - tail * 1.6f, 0, Draw.alpha(tail == 0 ? GLINT : ICE, (1 - tail / 8f) * in));
            }
        }
    }

    private static float sq(float x) { return x * x; }
}
