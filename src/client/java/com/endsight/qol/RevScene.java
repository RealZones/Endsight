package com.endsight.qol;

import com.endsight.storage.Recipes;
import com.endsight.ui.Anim;
import com.endsight.ui.Draw;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.util.Mth;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

import static com.endsight.qol.DropScene.*;

/**
 * Warden Heart's two scenes; each drop plays one at random (DropAlertVisuals.popup).
 *
 * The RNG meter (style 2): the slayer meter fed by waves of XP orbs, stalling at 99.9% and
 * blowing past 100%. The Crypt Cache (style 3): a Revenant's own Crypt Cache tumbles in, throws
 * his recorded Revenant drops out in a rarity fountain, swallows them back, and the heart beats
 * inside it until it bursts the cache apart. Both were built beside the Warden Heart scene in
 * DropScene (no longer played) so neither touched the other's code; Fear picked these two
 * and asked that each drop get one of them at random. A loot-reel version was cut.
 *
 * This class draws the whole frame itself, reading DropScene's shared helpers. style is 0 when
 * no Warden Heart scene is playing.
 */
final class RevScene {
    private RevScene() { }

    static int style = 0;
    private static ItemStack current;
    /** Its own colours, blood red, on a kind whose title rules are plain. */
    private static final Theme THEME = new Theme(Kind.WARDEN_CORE, 0xE0303A, 0xFFE0D2, 0x1A0204);

    /** The whole frame: dim, shake and zoom, the scene behind, the heart, the scene in front, border, title. */
    static void draw(GuiGraphicsExtractor g, net.minecraft.client.gui.Font font, String heading, String item, ItemStack stack, float t, int w, int h) {
        Theme th = THEME;
        current = stack;
        int hit = hit();
        float len = length(), out = 1f - seg(t, len - 600, len - 100);
        float cx = w / 2f, cy = h / 2f - h * .07f, r = Math.min(w, h) * .5f;
        float dim = Anim.outCubic(seg(t, 0, 300)) * out;
        g.nextStratum();
        g.fill(0, 0, w, h, Draw.alpha(0x0A0002, .66f * dim));
        sprite(g, VIGNETTE, 256, 160, cx, h / 2f, w, h, 0, Draw.alpha(th.deep(), dim));
        float shake = jolt(t) + (t >= hit && t < hit + 300 ? 10f * (1 - (t - hit) / 300f) : 0);
        var pose = g.pose();
        pose.pushMatrix();
        pose.translate(Mth.sin(t * .9f) * shake, Mth.cos(t * 1.3f) * shake);
        float z = zoom(t);
        pose.translate(cx, cy); pose.scale(z, z); pose.translate(-cx, -cy);
        back(g, th, t, cx, cy, r, out, w, h);
        if (stack != null && !stack.isEmpty()) {
            if (t >= hit && style == 3) {
                // Out of the cache: the heart launches up from where it stood, spinning, past
                // its place and back; then a second pop, the heart's own beat, swells it again.
                float up = Anim.outBack(seg(t, hit, hit + 380));
                float y = cy + r * .32f * (1 - up);
                float second = t >= hit + SECOND ? (float) Math.exp(-(t - hit - SECOND) / 110f) : 0;
                float scale = (.35f + .65f * up + .45f * (1 - seg(t, hit, hit + 500)) * up) * (1f + .3f * second + .07f * beat(t));
                float spin = (1f - Anim.outCubic(seg(t, hit, hit + 900))) * Mth.TWO_PI * 1.5f;
                g.nextStratum();
                SceneItem.draw(g, stack, cx, y, r * .42f * scale, spin + Mth.sin(t / 1_500f) * .3f, .2f, 0);
            } else if (t >= hit) {
                // The heart slams in oversized, snaps to size with one turn, then beats.
                float scale = (1.55f - .55f * Anim.outCubic(seg(t, hit, hit + 280))) * (1f + .08f * beat(t));
                float spin = (1f - Anim.outCubic(seg(t, hit, hit + 800))) * Mth.TWO_PI;
                g.nextStratum();
                SceneItem.draw(g, stack, cx, cy, r * .4f * scale, spin + Mth.sin(t / 1_500f) * .3f, .2f, 0);
            } else if (style == 3) {
                // The cache is the 3D item until the hit, and two 3D items in one frame share
                // one render target, so the heart's skin is fetched with a flat icon instead.
                pose.pushMatrix(); pose.translate(-40, -40); pose.scale(.05f, .05f); g.fakeItem(stack, 0, 0); pose.popMatrix();
            } else SceneItem.draw(g, stack, -40, -40, 1, 0, 0, 0); // fetch a head's skin before the hit
        }
        front(g, th, t, cx, cy, r, out, w, h);
        if (style != 3) frame(g, th, t, w, h, out, t >= hit ? 1f - seg(t, hit, hit + 600) : 0f);
        title(g, font, th, heading, item, 0, t, hit, cx, cy + r * .6f, w, out);
        pose.popMatrix();
        // The cache's border is drawn outside the zoom and shake: inside them it was pushed past
        // the screen edge whenever the scene leaned in or punched.
        if (style == 3) cacheBorder(g, th, t, w, h, out);
    }

    static int hit() { return 2_450; }
    static int length() { return 4_600; }

    private static final int GOLD = 0xFFC040, CONFETTI_RED = 0xFF3A48;
    private static final float PERIOD = 820f;

    /** The heart's slow beat after the reveal, 0 to 1. */
    static float beat(float t) {
        if (t < hit()) return 0;
        float p = (t - hit()) % PERIOD, x = p, y = p - 170;
        return Math.max(x < 0 ? 0 : (float) Math.exp(-x / 90f), y < 0 ? 0 : .55f * (float) Math.exp(-y / 90f));
    }

    static float zoom(float t) {
        int hit = hit();
        float lean = .07f * Anim.outCubic(seg(t, 1_500, hit));
        if (style == 2) for (int i = 1; i < STEP_AT.length; i++) if (t >= STEP_AT[i]) lean += .025f * (float) Math.exp(-(t - STEP_AT[i]) / 90f);
        if (style == 3) lean = .08f * Anim.outCubic(seg(t, ERUPT, LOCK)) + (t >= LOCK && t < hit ? .02f : 0);
        if (style == 3 && t >= hit + SECOND) return 1f + .06f * (float) Math.exp(-(t - hit - SECOND) / 90f) + .02f * beat(t);
        if (t < hit) return 1f + lean;
        return 1f + .15f * (1f - Anim.outCubic(seg(t, hit, hit + 420))) + .02f * beat(t);
    }

    static float jolt(float t) {
        float j = 0;
        if (style == 3) {
            j += 4f * cacheImpact(t);
            if (t >= hit() + SECOND) j += 4f * (float) Math.exp(-(t - hit() - SECOND) / 70f);
            for (int at : ERUPT_AT) if (t >= at) j += .9f * (float) Math.exp(-(t - at) / 60f);
            if (t >= SEAL && t < LOCK) j += 2.5f * seg(t, SEAL, LOCK);
            else if (t >= LOCK && t < LOCK + 120) j += 3f * (1 - (t - LOCK) / 120f);
        } else if (style == 2) {
            for (int i = 1; i < STEP_AT.length; i++) if (t >= STEP_AT[i]) j += (1f + i * .25f) * (float) Math.exp(-(t - STEP_AT[i]) / 60f);
            if (t >= STALL && t < hit()) j += .4f + 1.4f * seg(t, STALL, hit());
        }
        return j;
    }

    static void back(GuiGraphicsExtractor g, Theme th, float t, float cx, float cy, float r, float out, int w, int h) {
        // The meter and the cache sit behind the heart, so as they burst the heart is always on top.
        if (style == 2) meter(g, th, t, cx, cy, r, out, w, h);
        else cache(g, th, t, cx, cy, r, out, w, h);
        if (style == 3 && t >= hit()) { heartPop(g, t, cx, cy, r, out, h); cacheBlast(g, t, cx, cy, r, out); }
        if (t < hit()) return;
        float in = seg(t, hit(), hit() + 200), b = beat(t);
        g.nextStratum();
        // Gold and red rays behind the heart, turning, brightening on the beat.
        sprite(g, RAYS, 512, 512, cx, cy, r * 2.8f, r * 2.8f, (t - hit()) / 6_000f, Draw.alpha(GOLD, (.4f + .3f * b) * in * out));
        sprite(g, RAYS, 512, 512, cx, cy, r * 1.9f, r * 1.9f, -(t - hit()) / 8_000f + .4f, Draw.alpha(th.main(), (.3f + .3f * b) * in * out));
        sprite(g, GLOW, 64, 64, cx, cy, r * 1.4f * (1 + .12f * b), r * 1.4f * (1 + .12f * b), 0, Draw.alpha(th.main(), (.3f + .25f * b) * in * out));
        float ball = seg(t, hit(), hit() + 260);
        if (ball < 1) sprite(g, GLOW, 64, 64, cx, cy, r * (1f + 2f * ball), r * (1f + 2f * ball), 0, Draw.alpha(0xFFF2C0, (1 - ball) * out));
    }

    static void front(GuiGraphicsExtractor g, Theme th, float t, float cx, float cy, float r, float out, int w, int h) {
        if (style == 3) cacheFront(g, th, t, cx, cy, r, out, w, h);
        if (t >= hit()) jackpot(g, th, t, cx, cy, r, out, w, h);
    }

    // ---------------------------------------------------------------- the RNG meter

    /** When the meter jumps, and to what: quicker and smaller as it closes on 100. */
    private static final int[] STEP_AT = {300, 480, 760, 980, 1_160, 1_310, 1_440, 1_550, 1_640, 1_720, 1_790, 1_850, 1_900};
    private static final float[] STEP_TO = {0, 18, 37, 52, 64, 73, 81, 88, 93, 96.2f, 98.4f, 99.6f, 99.9f};
    static final int STALL = 1_900;
    private static final int METER_LO = 0xB040FF, METER_HI = 0xFFC040;

    static float meterValue(float t) {
        if (t >= hit()) return 100;
        float v = 0;
        for (int i = 1; i < STEP_AT.length; i++) {
            if (t < STEP_AT[i]) break;
            v = STEP_TO[i - 1] + (STEP_TO[i] - STEP_TO[i - 1]) * Anim.outCubic(seg(t, STEP_AT[i], STEP_AT[i] + 70));
        }
        return v;
    }

    private static final int ORB = 0xC8FF5A, ORB_CORE = 0xFFFFB0;

    /**
     * The meter. A first pass was a plain bar filling with a number beside it, and Fear found
     * that part dull (the build and the overflow he liked). Now it is fed: XP orbs fly in from
     * all round the screen and slam into the bar's leading edge, each wave a jump, more orbs as
     * it climbs. The bar is thick, ticked every 10%, light flows through its fill, and it runs
     * hotter toward white-gold; at 99.9 it shakes harder and harder, cracks spread over it and
     * sparks spray off its end, until it blows past 100.
     */
    private static void meter(GuiGraphicsExtractor g, Theme th, float t, float cx, float cy, float r, float out, int w, int h) {
        var font = Minecraft.getInstance().font;
        float in = Anim.outCubic(seg(t, 0, 300)) * out;
        float bw = w * .62f, bh = Math.max(14, r * .14f), x0 = cx - bw / 2;
        float v = meterValue(t), frac = v / 100f;
        float step = 0;
        for (int i = 1; i < STEP_AT.length; i++) if (t >= STEP_AT[i]) step = Math.max(step, (float) Math.exp(-(t - STEP_AT[i]) / 120f));
        boolean after = t >= hit();
        float stall = t >= STALL && !after ? seg(t, STALL, hit()) : 0;
        // It trembles once it is near the top, violently while stalled.
        float tremble = (frac > .9f ? (frac - .9f) * 15f : 0) + 4f * stall;
        float y0 = cy - bh / 2 + Mth.sin(t * 1.9f) * tremble * .6f, x0s = x0 + Mth.cos(t * 2.3f) * tremble * .6f;
        float burst = seg(t, hit(), hit() + 140);
        float heat = Math.min(1f, Math.max(0f, (frac - .6f) / .4f)) + stall;

        orbs(g, x0s, y0 + bh / 2, bw, r, t, w, h, in);

        if (!after || burst < 1) {
            float reach = after ? bw + (w - x0s - bw) * Anim.outCubic(burst) : bw * frac;
            g.nextStratum();
            // The glow under the bar, hotter as it fills.
            sprite(g, GLOW, 64, 64, x0s + reach / 2, y0 + bh / 2, Math.max(bh * 4, reach * 1.3f), bh * (5f + 4f * heat), 0,
                    Draw.alpha(Draw.lerp(METER_LO, METER_HI, heat), (.25f + .35f * heat + .3f * step) * in));
            Draw.roundedRect(g, Math.round(x0s) - 3, Math.round(y0) - 3, Math.round(bw) + 6, Math.round(bh) + 6, 6, Draw.alpha(0x4A2A5A, in));
            Draw.roundedRect(g, Math.round(x0s), Math.round(y0), Math.round(bw), Math.round(bh), 4, Draw.alpha(0x0C0610, in));
            g.nextStratum();
            int slices = 60;
            for (int i = 0; i < slices; i++) {
                float a0 = i / (float) slices * reach, a1 = (i + 1) / (float) slices * reach;
                int c = Draw.lerp(METER_LO, METER_HI, Math.min(1f, a0 / bw));
                c = Draw.lerp(c, 0xFFFFFF, Math.min(1f, .5f * step + .45f * heat * (a0 / Math.max(1, reach)) + (after ? .5f : 0)));
                g.fill(Math.round(x0s + a0), Math.round(y0), Math.round(x0s + a1) + 1, Math.round(y0 + bh), Draw.alpha(c, in));
            }
            // Light flowing along the fill, faster as it climbs.
            for (int k = 0; k < 5; k++) {
                float fx = ((t * (.25f + .5f * frac) + k * bw / 5f) % bw);
                if (fx > reach) continue;
                stroke(g, x0s + fx, y0 + 2, x0s + fx - bh * .5f, y0 + bh - 2, bh * .9f, Draw.alpha(0xFFFFFF, .22f * in));
            }
            // A shine along the top, and a tick every 10%.
            g.fill(Math.round(x0s), Math.round(y0), Math.round(x0s + reach), Math.round(y0) + 2, Draw.alpha(0xFFFFFF, .4f * in));
            for (int k = 1; k < 10; k++) {
                int tx = Math.round(x0s + bw * k / 10f);
                g.fill(tx, Math.round(y0), tx + 1, Math.round(y0 + bh), Draw.alpha(0x000000, .35f * in));
            }
            // The leading edge: a bright head, flaring on every hit, spraying sparks when stalled.
            float ex = x0s + reach, ey = y0 + bh / 2;
            sprite(g, GLOW, 64, 64, ex, ey, bh * (3f + 4f * step + 3f * stall), bh * (3f + 4f * step + 3f * stall), 0, Draw.alpha(METER_HI, (.7f + .3f * stall) * in));
            sprite(g, GLOW, 64, 64, ex, ey, bh * 1.2f, bh * 1.2f, 0, Draw.alpha(0xFFFFFF, in));
            if (stall > 0) {
                for (int i = 0; i < 14; i++) {
                    float life = ((t + i * 47) % 260) / 260f, a = -Mth.HALF_PI + (rnd(i + (int) (t / 260), 331) - .5f) * 2.6f;
                    float d = bh * (1 + 4f * life);
                    stroke(g, ex + Mth.cos(a) * d * .6f, ey + Mth.sin(a) * d * .6f, ex + Mth.cos(a) * d, ey + Mth.sin(a) * d, 3, Draw.alpha(ORB_CORE, (1 - life) * in));
                }
                // Cracks spreading over the bar.
                g.nextStratum();
                for (int c = 0; c < 6; c++) {
                    float grow = seg(stall, c * .12f, c * .12f + .4f);
                    if (grow <= 0) continue;
                    float px = x0s + bw * (.1f + .8f * rnd(c, 332)), py = y0 + bh * rnd(c, 333), dir = rnd(c, 334) * Mth.TWO_PI;
                    for (int k = 0; k < 4 && k < grow * 4; k++) {
                        float nd = dir + (rnd(c * 7 + k, 335) - .5f) * 1.4f, len = bh * .55f;
                        float nx = px + Mth.cos(nd) * len, ny = py + Mth.sin(nd) * len * .6f;
                        stroke(g, px, py, nx, ny, 9, Draw.alpha(METER_HI, .6f * in));
                        stroke(g, px, py, nx, ny, 4, Draw.alpha(0xFFFFFF, in));
                        px = nx; py = ny;
                    }
                }
            }
            Draw.text(g, font, "RNG METER", Math.round(x0s), Math.round(y0 - 13), Draw.alpha(0xD9B8FF, .9f * in));
        }
        // The percentage, big, popping on every jump; 100% pops huge at the hit.
        String label = after ? "100%" : String.format(java.util.Locale.ROOT, v >= 99 ? "%.1f%%" : "%.0f%%", v);
        boolean flicker = stall > 0 && ((int) (t / 70)) % 3 == 0;
        float pop = after ? 1f + 1.2f * (1 - Anim.outBack(seg(t, hit(), hit() + 300))) : 1f + .45f * step;
        float a = after ? (1 - seg(t, hit() + 500, hit() + 900)) * out : in * (flicker ? .45f : 1f);
        if (a > 0) {
            var pose = g.pose();
            pose.pushMatrix();
            float tx = after ? cx : x0s + bw, ty = after ? cy - r * .62f : y0 - 30;
            pose.translate(tx + (stall > 0 ? (rnd((int) (t / 40), 336) - .5f) * 3 : 0), ty);
            float sc = 2.6f * pop;
            pose.scale(sc, sc);
            int c = after ? GOLD : Draw.lerp(0xE6D0FF, METER_HI, frac);
            Draw.text(g, font, label, -font.width(label) + (after ? font.width(label) / 2 : 0), 0, Draw.alpha(c, a));
            pose.popMatrix();
        }
        // The bar shatters at the hit: chips of the fill thrown out.
        if (after) {
            g.nextStratum();
            for (int i = 0; i < 60; i++) {
                float k = seg(t, hit() + 100, hit() + 900 + rnd(i, 311) * 500);
                if (k <= 0 || k >= 1) continue;
                float sx = x0s + rnd(i, 312) * bw, sy = cy, va = (rnd(i, 313) - .5f) * Mth.PI * 1.6f - Mth.HALF_PI;
                float v2 = r * (.4f + rnd(i, 314) * 1.2f) * Anim.outCubic(k);
                int x = Math.round(sx + Mth.cos(va) * v2 * .6f), y = Math.round(sy + Mth.sin(va) * v2 + r * .7f * k * k);
                int sz = rnd(i, 315) > .5f ? 5 : 3;
                g.fill(x, y, x + sz * 2, y + sz, Draw.alpha(Draw.lerp(METER_LO, METER_HI, rnd(i, 316)), (1 - k) * out));
            }
        }
    }

    /**
     * The XP orbs: before every jump a wave flies in from round the screen's edge, curving, faster
     * as they near, and lands on the bar's leading edge on the jump. Each wave is bigger than the
     * last. While it is stalled they circle the bar, held back.
     */
    private static void orbs(GuiGraphicsExtractor g, float bx, float by, float bw, float r, float t, int w, int h, float in) {
        float perimeter = 2f * (w + h);
        g.nextStratum();
        int id = 0;
        for (int i = 1; i < STEP_AT.length; i++) {
            int n = 3 + i;
            float land = STEP_AT[i], start = land - 380;
            float targetX = bx + bw * STEP_TO[i] / 100f;
            for (int j = 0; j < n; j++, id++) {
                float k = seg(t, start + rnd(id, 341) * 60, land);
                if (k <= 0 || k >= 1) continue;
                float[] from = onEdge(rnd(id, 342) * perimeter, w, h);
                float e = k * k, bend = (rnd(id, 343) - .5f) * .8f;
                float mx = (from[0] + targetX) / 2 - (by - from[1]) * bend, my = (from[1] + by) / 2 + (targetX - from[0]) * bend;
                float u = 1 - e, x = u * u * from[0] + 2 * u * e * mx + e * e * targetX, y = u * u * from[1] + 2 * u * e * my + e * e * by;
                float size = 12 + 6 * rnd(id, 344);
                // A streak behind it, along its path, so a wave reads as orbs racing in.
                float pe = Math.max(0, k - .12f), pe2 = pe * pe, pu = 1 - pe2;
                float px = pu * pu * from[0] + 2 * pu * pe2 * mx + pe2 * pe2 * targetX, py = pu * pu * from[1] + 2 * pu * pe2 * my + pe2 * pe2 * by;
                stroke(g, px, py, x, y, size * 1.1f, Draw.alpha(ORB, .45f * in));
                sprite(g, GLOW, 64, 64, x, y, size * 2.4f, size * 2.4f, 0, Draw.alpha(ORB, .6f * in));
                sprite(g, GLOW, 64, 64, x, y, size * .9f, size * .9f, 0, Draw.alpha(ORB_CORE, in));
            }
            if (i % 4 == 0) g.nextStratum();
        }
        // Held back while stalled: a ring of orbs circling the bar, closing in.
        if (t >= STALL && t < hit()) {
            float close = seg(t, STALL, hit());
            for (int j = 0; j < 14; j++) {
                float a = j / 14f * Mth.TWO_PI + t / 180f, rad = r * (.9f - .5f * close);
                float x = bx + bw * .999f + Mth.cos(a) * rad * 1.4f, y = by + Mth.sin(a) * rad * .5f;
                sprite(g, GLOW, 64, 64, x, y, 14, 14, 0, Draw.alpha(ORB, .6f * in));
                sprite(g, GLOW, 64, 64, x, y, 5, 5, 0, Draw.alpha(ORB_CORE, in));
            }
        }
    }


    // ---------------------------------------------------------------- the Crypt Cache

    /*
     * The Crypt Cache: a Revenant drop itself, so the heart comes out of one. The cache drops
     * out of the dark and slams down. Then it erupts: Revenant drops burst up out of it one after
     * another and arc out in a fountain, each in its own rarity's colour with a trail, faster and
     * rarer, several in the air at once, the cache kicking and flashing with each. Then
     * everything in the air is sucked back into it, it charges up gold with light bursting out
     * of it, a lock and a beat of silence, and it blows apart with the heart coming out.
     *
     * A first pass flicked items in place over a chest with a glitch effect; Fear found it
     * bland, the chest wrong (the cache is its own item) and the items random. The items are now
     * the drops his own 2,535 Revenant kills recorded (boss-drops.txt), as the mod has seen them.
     */
    /** The cache hits the ground at LAND, bounces to BOUNCE1 and BOUNCE2, and settles at SETTLE. */
    static final int LAND = 380, BOUNCE1 = 640, BOUNCE2 = 800, SETTLE = 880, ERUPT = 950, SEAL = 2_020, LOCK = 2_300;
    /** The heart's second beat after it pops out. */
    static final int SECOND = 520;

    /** Height above the ground (0 to 1 of the fall) and how hard it just hit, for the fall and two bounces. */
    private static float cacheLift(float t, float h) {
        if (t < LAND) { float x = seg(t, 0, LAND); return (1 - x * x) * h * .8f; }
        if (t < BOUNCE1) { float x = seg(t, LAND, BOUNCE1); return 4 * x * (1 - x) * h * .16f; }
        if (t < BOUNCE2) { float x = seg(t, BOUNCE1, BOUNCE2); return 4 * x * (1 - x) * h * .05f; }
        return 0;
    }

    /** How recently it struck the ground, 0 to 1, and how hard. */
    private static float cacheImpact(float t) {
        float a = t >= LAND ? (float) Math.exp(-(t - LAND) / 70f) : 0, b = t >= BOUNCE1 ? .6f * (float) Math.exp(-(t - BOUNCE1) / 60f) : 0;
        float c = t >= BOUNCE2 ? .35f * (float) Math.exp(-(t - BOUNCE2) / 50f) : 0;
        return Math.max(a, Math.max(b, c));
    }

    /** The colour the cache is showing: dim before it erupts, each thrown item's rarity, gold as it seals, white at the blast. */
    static int cacheColour(float t) {
        int last = -1;
        for (int i = 0; i < ERUPT_AT.length; i++) if (t >= ERUPT_AT[i]) last = i;
        if (last >= 0) dropIcon(eruptDrop(last));
        int c = last >= 0 ? DROP_RARITY[eruptDrop(last)] : 0x9A3040;
        if (t >= SEAL) c = Draw.lerp(c, 0xFFD36A, seg(t, SEAL, LOCK));
        if (t >= hit()) c = Draw.lerp(0xFFFFFF, 0xFFC040, seg(t, hit(), hit() + 700));
        return c;
    }
    private static ItemStack cacheItem;

    /** Rarity colours, for a stand-in item the mod has not seen (a seen item uses its own). */
    private static final int UNCOMMON = 0x55FF55, RARE = 0x5555FF, EPIC = 0xAA00AA, LEGENDARY = 0xFFAA00;

    /** What the Revenant drops, from his recorded kills, commonest first, with Dragsim's base item as the stand-in when the mod has not seen one (head items fall back to a plain head). */
    private record Drop(String name, Item fallback, int rarity) { }
    private static final Drop[] REV_DROPS = {
            new Drop("Revenant Viscera", Items.COOKED_PORKCHOP, UNCOMMON), new Drop("Undead Catalyst", Items.BONE_MEAL, RARE),
            new Drop("Zombie Talisman", Items.ZOMBIE_HEAD, RARE), new Drop("Rose of Lies", Items.WITHER_ROSE, EPIC),
            new Drop("Beheaded Horror", Items.ZOMBIE_HEAD, EPIC), new Drop("Revenant Catalyst", Items.SKELETON_SKULL, EPIC),
            new Drop("Crypt Cache", Items.VAULT, EPIC), new Drop("Soulflow Pile", Items.SOUL_SAND, RARE),
            new Drop("Golden Ghoul Talisman", Items.GOLD_NUGGET, LEGENDARY), new Drop("Scythe Blade", Items.DIAMOND, LEGENDARY),
            new Drop("Flesh Fang", Items.BONE, LEGENDARY), new Drop("Shard of the Shredded", Items.PRISMARINE_SHARD, LEGENDARY)};
    private static final ItemStack[] DROP_ICONS = new ItemStack[REV_DROPS.length];
    private static final int[] DROP_RARITY = new int[REV_DROPS.length];

    private static ItemStack dropIcon(int i) {
        if (DROP_ICONS[i] == null) {
            ItemStack real = Recipes.icon(REV_DROPS[i].name());
            DROP_ICONS[i] = real != null && !real.isEmpty() ? real : new ItemStack(REV_DROPS[i].fallback());
            int seen = real != null && !real.isEmpty() ? Rarity.of(real) : 0;
            DROP_RARITY[i] = seen != 0 ? seen : REV_DROPS[i].rarity();
        }
        return DROP_ICONS[i];
    }

    private static ItemStack cache() {
        if (cacheItem == null) {
            ItemStack real = Recipes.icon("Crypt Cache");
            // Dragsim's Crypt Cache is a vault block underneath.
            cacheItem = real != null && !real.isEmpty() ? real : new ItemStack(Items.VAULT);
        }
        return cacheItem;
    }

    /** When each item bursts out: 170 ms apart at first, down to 55. */
    static int[] eruptTimes() {
        var out = new java.util.ArrayList<Integer>();
        int t = ERUPT;
        for (int i = 0; t < SEAL - 150; i++) { out.add(t); t += Math.max(55, 170 - 9 * i); }
        return out.stream().mapToInt(Integer::intValue).toArray();
    }

    private static final int[] ERUPT_AT = eruptTimes();

    /** Which drop the i-th burst throws: commonest early, climbing to the rarest by the end. */
    private static int eruptDrop(int i) {
        float climb = i / (float) Math.max(1, ERUPT_AT.length - 1);
        int top = Math.min(REV_DROPS.length - 1, 3 + Math.round(climb * (REV_DROPS.length - 3)));
        return Math.min(top, (int) (rnd(i, 371) * (top + 1)));
    }

    private static void cache(GuiGraphicsExtractor g, Theme th, float t, float cx, float cy, float r, float out, int w, int h) {
        if (t >= hit()) return;
        float base = cy + r * .32f;
        float y = base - cacheLift(t, h);
        // The colour the cache glows: the last item thrown, then gold as it seals.
        int last = -1;
        for (int i = 0; i < ERUPT_AT.length; i++) if (t >= ERUPT_AT[i]) last = i;
        float kick = last >= 0 ? (float) Math.exp(-(t - ERUPT_AT[last]) / 90f) : 0;
        if (last >= 0) dropIcon(eruptDrop(last));
        int glow = t >= SEAL ? Draw.lerp(last >= 0 ? DROP_RARITY[eruptDrop(last)] : GOLD, 0xFFE9A0, seg(t, SEAL, LOCK)) : last >= 0 ? DROP_RARITY[eruptDrop(last)] : 0x7A6A7A;
        float charge = seg(t, SEAL, LOCK), build = seg(t, ERUPT, SEAL);
        g.nextStratum();
        if (t >= LAND) {
            sprite(g, RAYS, 512, 512, cx, base - r * .05f, r * (1f + .8f * build + 1.4f * charge + .4f * kick), r * (1f + .8f * build + 1.4f * charge + .4f * kick), t / 2_200f,
                    Draw.alpha(glow, (.15f + .3f * build + .45f * charge + .3f * kick) * out));
            sprite(g, GLOW, 64, 64, cx, base, r * (.9f + .5f * kick + 1f * charge), r * (.9f + .5f * kick + 1f * charge), 0, Draw.alpha(glow, (.25f + .35f * kick + .5f * charge) * out));
        }
        // A puff of dust each time it touches down, smaller each bounce.
        int[] contact = {LAND, BOUNCE1, BOUNCE2};
        for (int c = 0; c < 3; c++) {
            float dust = seg(t, contact[c], contact[c] + 550), power = 1f - c * .3f;
            if (dust <= 0 || dust >= 1) continue;
            for (int i = 0; i < 12; i++) {
                float side = i % 2 == 0 ? 1 : -1, d = r * (.2f + .8f * rnd(i + c * 20, 352)) * Anim.outCubic(dust) * power;
                sprite(g, GLOW, 64, 64, cx + side * d, base + r * .14f - dust * r * .12f * rnd(i, 353), r * (.14f + .12f * dust) * power, r * (.09f + .07f * dust) * power, 0,
                        Draw.alpha(0x8A7A70, .65f * (1 - dust) * out));
            }
        }
        // As it charges, beams of gold break out of it, more and longer until it goes.
        if (charge > 0) {
            g.nextStratum();
            for (int i = 0; i < 9; i++) {
                if (charge < i / 12f) continue;
                float mid = i / 9f * Mth.TWO_PI + rnd(i, 395) * .5f + t / 3_000f, wid = .06f + .04f * rnd(i, 396);
                float len = r * (.6f + 2.2f * charge) * (.6f + .4f * rnd(i, 397)) * (.85f + .15f * Mth.sin(t / 30f + i));
                tri(g, TRI_FADE, cx, base, cx + Mth.cos(mid - wid) * len, base + Mth.sin(mid - wid) * len,
                        cx + Mth.cos(mid + wid) * len, base + Mth.sin(mid + wid) * len, Draw.alpha(i % 2 == 0 ? 0xFFE9A0 : 0xFFFFFF, .75f * charge * out));
            }
        }
        // The cache, in 3D: squashes on landing, kicks up with every burst, trembles as it charges.
        // Squash on every contact, stretch while it flies; it tumbles in and rolls upright as it settles.
        float impact = cacheImpact(t), lift = cacheLift(t, h) / (h * .8f);
        float squash = 1f + .22f * impact - .08f * Math.min(1f, lift * 4) * (t > LAND ? 1 : 0);
        float tumble = t < SETTLE ? (1f - Anim.outCubic(seg(t, 0, SETTLE))) * 2.4f : 0f;
        float tremble = 4f * charge * charge + (t >= LOCK ? 2f : 0);
        float sx = (rnd((int) (t / 30), 354) - .5f) * tremble * 2, sy = (rnd((int) (t / 30), 355) - .5f) * tremble - kick * r * .05f;
        g.nextStratum();
        float roll = t < SETTLE ? Mth.sin(tumble * 2.2f) * .5f * (1 - seg(t, LAND, SETTLE)) : 0;
        SceneItem.draw(g, cache(), cx + sx + (1 - seg(t, 0, SETTLE)) * r * .25f, y + sy, r * .55f / squash * (1 + .06f * kick + .1f * charge),
                Mth.sin(t / 900f) * .35f + tumble, .3f, roll + (rnd(last, 356) - .5f) * .25f * kick);
    }


    /**
     * The cache's border, a record of the roll. A faint line runs round the screen; every item
     * the cache throws fills the next stretch of it in that item's rarity colour, spreading from
     * the top middle down both sides, a bright head on the leading edge, so by the time the cache
     * seals the whole border is the history of what it threw. Gold corner brackets slam in when
     * the cache lands and kick on every throw. It pulses gold as the cache charges, flashes white
     * at the blast, and then a light keeps running round it.
     *
     * The first version was the plain line in one colour with small comets; Fear found it sad.
     */
    private static void cacheBorder(GuiGraphicsExtractor g, Theme th, float t, int w, int h, float out) {
        float in = seg(t, 0, 300) * out;
        if (in <= 0) return;
        int inset = 5;
        float bw = w - inset * 2, bh = h - inset * 2, perimeter = 2f * (bw + bh), half = perimeter / 2f, start = bw / 2f;
        int n = ERUPT_AT.length;
        float kick = 0;
        for (int at : ERUPT_AT) if (t >= at) kick = Math.max(kick, (float) Math.exp(-(t - at) / 110f));
        float charge = t >= SEAL && t < hit() ? seg(t, SEAL, LOCK) : 0, blast = t >= hit() ? 1f - seg(t, hit(), hit() + 600) : 0;
        g.nextStratum();
        // The faint track.
        line(g, inset, inset, bw, bh, 0, perimeter, 10, Draw.alpha(0x6A4050, .6f * in));
        // The filled stretches, one per throw, each in its item's colour, growing in as it is thrown.
        for (int i = 0; i < n; i++) {
            float grow = Anim.outCubic(seg(t, ERUPT_AT[i], ERUPT_AT[i] + 180));
            if (grow <= 0) break;
            int col = DROP_RARITY[eruptDrop(i)];
            if (t >= SEAL) col = Draw.lerp(col, 0xFFD36A, .6f * charge);
            if (t >= hit()) col = Draw.lerp(col, 0xFFFFFF, blast);
            float a0 = half * i / n, a1 = half * (i + grow) / n;
            for (int dir = -1; dir <= 1; dir += 2) {
                float p0 = start + dir * a0, p1 = start + dir * a1;
                line(g, inset, inset, bw, bh, Math.min(p0, p1), Math.max(p0, p1), 30, Draw.alpha(col, (.55f + .3f * kick + .4f * charge) * in));
                line(g, inset, inset, bw, bh, Math.min(p0, p1), Math.max(p0, p1), 12, Draw.alpha(Draw.lerp(col, 0xFFFFFF, .45f), in));
            }
            // The leading edge glows while it is the newest.
            if (i == lastThrow(t) && t < SEAL) {
                for (int dir = -1; dir <= 1; dir += 2) {
                    float[] head = onEdge(((start + dir * a1) % perimeter + perimeter) % perimeter, bw, bh);
                    sprite(g, GLOW, 64, 64, head[0] + inset, head[1] + inset, 22 + 12 * kick, 22 + 12 * kick, 0, Draw.alpha(col, in));
                    sprite(g, GLOW, 64, 64, head[0] + inset, head[1] + inset, 8, 8, 0, Draw.alpha(0xFFFFFF, in));
                }
            }
        }
        // After the blast a light runs round the whole border, and keeps going.
        if (t >= hit()) {
            g.nextStratum();
            for (int k = 0; k < 2; k++) {
                float p = (start + (t - hit()) * .9f + k * half) % perimeter;
                for (int tail = 0; tail < 8; tail++) {
                    float[] at = onEdge(((p - tail * 9) % perimeter + perimeter) % perimeter, bw, bh);
                    sprite(g, GLOW, 64, 64, at[0] + inset, at[1] + inset, 16 - tail * 1.6f, 16 - tail * 1.6f, 0, Draw.alpha(tail == 0 ? 0xFFFFFF : 0xFFC040, (1 - tail / 8f) * in));
                }
            }
        }
        // The corner brackets: slam in at the landing, kick on every throw, gold.
        float slam = Anim.outBack(seg(t, LAND, LAND + 260));
        if (slam > 0) {
            g.nextStratum();
            float arm = 34 * (1.6f - .6f * slam) * (1 + .25f * kick + .3f * blast), a = Math.min(1f, slam) * in;
            int gc = Draw.lerp(0xFFC040, 0xFFFFFF, Math.max(blast, .5f * kick));
            float[][] corners = {{inset, inset, 1, 1}, {w - inset, inset, -1, 1}, {inset, h - inset, 1, -1}, {w - inset, h - inset, -1, -1}};
            for (float[] c : corners) {
                stroke(g, c[0], c[1], c[0] + c[2] * arm, c[1], 16, Draw.alpha(gc, .45f * a));
                stroke(g, c[0], c[1], c[0], c[1] + c[3] * arm, 16, Draw.alpha(gc, .45f * a));
                stroke(g, c[0], c[1], c[0] + c[2] * arm, c[1], 6, Draw.alpha(Draw.lerp(gc, 0xFFFFFF, .5f), a));
                stroke(g, c[0], c[1], c[0], c[1] + c[3] * arm, 6, Draw.alpha(Draw.lerp(gc, 0xFFFFFF, .5f), a));
                sprite(g, GLOW, 64, 64, c[0], c[1], 18 + 14 * kick + 20 * charge, 18 + 14 * kick + 20 * charge, 0, Draw.alpha(gc, .8f * a));
            }
        }
    }

    private static int lastThrow(float t) {
        int last = -1;
        for (int i = 0; i < ERUPT_AT.length; i++) if (t >= ERUPT_AT[i]) last = i;
        return last;
    }

    /** A stretch of the border, from p0 to p1 along its perimeter (clockwise from the top left), as strokes that turn the corners. */
    private static void line(GuiGraphicsExtractor g, float x, float y, float bw, float bh, float p0, float p1, float thick, int colour) {
        float perimeter = 2f * (bw + bh);
        float[] corners = {0, bw, bw + bh, 2 * bw + bh, perimeter};
        float from = p0;
        while (from < p1 - .5f) {
            float edgeEnd = perimeter;
            for (float c : corners) if (c > ((from % perimeter) + perimeter) % perimeter + .01f) { edgeEnd = c; break; }
            float base = from - (((from % perimeter) + perimeter) % perimeter);
            float to = Math.min(p1, base + edgeEnd);
            float[] a = onEdge(((from % perimeter) + perimeter) % perimeter, bw, bh), b = onEdge(((to % perimeter) + perimeter) % perimeter == 0 && to > from ? perimeter - .01f : ((to % perimeter) + perimeter) % perimeter, bw, bh);
            stroke(g, a[0] + x, a[1] + y, b[0] + x, b[1] + y, thick, colour);
            from = to;
        }
    }

    /** The heart's pop: a pillar of light up from the cache, and rays in every rarity's colour, again on the second beat. */
    private static void heartPop(GuiGraphicsExtractor g, float t, float cx, float cy, float r, float out, int h) {
        int hit = hit();
        g.nextStratum();
        float pillar = seg(t, hit, hit + 500);
        if (pillar < 1) {
            float wide = r * (.5f * (1 - Anim.outCubic(pillar)) + .04f);
            sprite(g, GLOW, 64, 64, cx, cy, wide * 3f, h * 1.6f, 0, Draw.alpha(0xFFC040, .6f * (1 - pillar) * out));
            sprite(g, GLOW, 64, 64, cx, cy, wide, h * 1.4f, 0, Draw.alpha(0xFFFFFF, (1 - pillar) * out));
        }
        int[] colours = {UNCOMMON, RARE, EPIC, LEGENDARY, 0xFF5555};
        for (int pop = 0; pop < 2; pop++) {
            float at = pop == 0 ? hit : hit + SECOND, k = seg(t, at, at + 650);
            if (k <= 0 || k >= 1) continue;
            float reach = r * (pop == 0 ? 2.6f : 1.9f) * Anim.outQuint(k), spin = (t - hit) / 3_000f + pop * .3f;
            for (int i = 0; i < 20; i++) {
                float mid = i / 20f * Mth.TWO_PI + spin, half = .035f + .02f * rnd(i + pop * 30, 381);
                float len = reach * (.6f + .4f * rnd(i + pop * 30, 382));
                tri(g, TRI_FADE, cx, cy, cx + Mth.cos(mid - half) * len, cy + Mth.sin(mid - half) * len,
                        cx + Mth.cos(mid + half) * len, cy + Mth.sin(mid + half) * len, Draw.alpha(colours[i % colours.length], .7f * (1 - k) * out));
            }
        }
    }

    private static void cacheFront(GuiGraphicsExtractor g, Theme th, float t, float cx, float cy, float r, float out, int w, int h) {
        float base = cy + r * .32f;
        var pose = g.pose();
        if (t < hit()) {
            // The fountain. Each item flies up and out of the cache on its own arc, hangs, and
            // falls away; from SEAL everything still in the air is pulled back in.
            float pull = (float) Math.pow(seg(t, SEAL, SEAL + 260), 3);
            for (int i = 0; i < ERUPT_AT.length; i++) {
                float at = ERUPT_AT[i], age = (t - at) / 1_000f;
                if (age <= 0) continue;
                float life = age / 1.1f;
                if (life >= 1 && pull <= 0) continue;
                int d = eruptDrop(i);
                ItemStack icon = dropIcon(d);
                int rarity = DROP_RARITY[d];
                float rare = d / (float) (REV_DROPS.length - 1);
                float dir = (i % 2 == 0 ? 1 : -1) * (.35f + .65f * rnd(i, 372));
                float vx = r * 1.4f * dir, vy = r * (2.6f + 1.2f * rare + .4f * rnd(i, 373)), grav = r * 4.4f;
                float a = Math.min(age, 1.1f);
                float x = cx + vx * a, y = base - r * .2f - vy * a + grav * a * a;
                if (pull > 0) { x += (cx - x) * pull; y += (base - y) * pull; }
                float fade = pull > 0 ? 1 - pull * pull : 1 - seg(life, .75f, 1f);
                if (fade <= 0) continue;
                // A trail along the arc behind it.
                float pa = Math.max(0, a - .07f), px = cx + vx * pa, py = base - r * .2f - vy * pa + grav * pa * pa;
                if (pull > 0) { px += (cx - px) * pull; py += (base - py) * pull; }
                float size = r * (.24f + .1f * rare) * (1 + .3f * (float) Math.exp(-age * 1_000 / 80f));
                g.nextStratum();
                stroke(g, px, py, x, y, size * .9f, Draw.alpha(rarity, .5f * fade * out));
                sprite(g, GLOW, 64, 64, x, y, size * 2.4f, size * 2.4f, 0, Draw.alpha(rarity, .6f * fade * out));
                pose.pushMatrix();
                pose.translate(x, y);
                pose.rotate((rnd(i, 374) - .5f) * 1.2f * a);
                float sc = size / 16f;
                pose.scale(sc, sc);
                g.fakeItem(icon, -8, -8);
                pose.popMatrix();
            }
            return;
        }
    }

    /**
     * The blast, drawn behind the heart (in front it buried the heart in its first frames).
     * Every item the cache threw comes back out at once, sprayed in all directions in its
     * rarity's glow, and the cache goes to pieces.
     */
    private static void cacheBlast(GuiGraphicsExtractor g, float t, float cx, float cy, float r, float out) {
        float base = cy + r * .32f;
        var pose = g.pose();
        for (int i = 0; i < ERUPT_AT.length; i++) {
            float k = seg(t, hit(), hit() + 1_100 + rnd(i, 391) * 500);
            if (k >= 1) continue;
            int d = eruptDrop(i);
            float a = rnd(i, 392) * Mth.TWO_PI, v = r * (.8f + rnd(i, 393) * 1.6f) * Anim.outCubic(k);
            float x = cx + Mth.cos(a) * v, y = base - r * .1f + Mth.sin(a) * v * .8f + r * .9f * k * k;
            float size = r * .26f * (1 - .3f * k), fade = 1 - k * k;
            g.nextStratum();
            sprite(g, GLOW, 64, 64, x, y, size * 2.4f, size * 2.4f, 0, Draw.alpha(DROP_RARITY[d], .6f * fade * out));
            pose.pushMatrix();
            pose.translate(x, y);
            pose.rotate((rnd(i, 394) - .5f) * 8f * k);
            pose.scale(size / 16f, size / 16f);
            g.fakeItem(dropIcon(d), -8, -8);
            pose.popMatrix();
        }
        // And the cache in pieces, twice as many and bigger, flung and turning.
        g.nextStratum();
        for (int i = 0; i < 64; i++) {
            if (i % 22 == 0) g.nextStratum();
            float k = seg(t, hit(), hit() + 900 + rnd(i, 361) * 500);
            if (k >= 1) continue;
            float a = -Mth.HALF_PI + (rnd(i, 362) - .5f) * Mth.PI * 1.9f, v = r * .3f + r * (.4f + rnd(i, 363) * 1.9f) * Anim.outCubic(k);
            float x = cx + Mth.cos(a) * v, y = base + Mth.sin(a) * v + r * 1.1f * k * k;
            float size = r * (.16f + .2f * rnd(i, 364)), spin = a + (rnd(i, 365) - .5f) * 12f * k;
            // The cache's own colours: dark slate, its grey frame, and the teal light inside.
            sprite(g, SHARD, 64, 64, x, y, size, size, spin, Draw.alpha(i % 3 == 0 ? 0x2A3640 : i % 3 == 1 ? 0x8A9098 : 0x7FE8FF, (1 - k * k) * out));
        }
    }

    // ---------------------------------------------------------------- the jackpot

    /** What both share at the hit: confetti, speed lines and a gold flash. */
    private static void jackpot(GuiGraphicsExtractor g, Theme th, float t, float cx, float cy, float r, float out, int w, int h) {
        int hit = hit();
        // Confetti: gold, red and white chips thrown up and out, then fluttering down.
        g.nextStratum();
        for (int i = 0; i < 120; i++) {
            if (i % 40 == 0) g.nextStratum();
            float k = seg(t, hit, hit + 1_400 + rnd(i, 321) * 900);
            if (k >= 1) continue;
            float a = rnd(i, 322) * Mth.TWO_PI, v = r * (.5f + rnd(i, 323) * 1.6f);
            float x = cx + Mth.cos(a) * v * Anim.outCubic(Math.min(1f, k * 2.2f)) + Mth.sin(t / 120f + i) * 4 * k;
            float y = cy + Mth.sin(a) * v * Anim.outCubic(Math.min(1f, k * 2.2f)) + r * 1.1f * k * k;
            int c = i % 3 == 0 ? GOLD : i % 3 == 1 ? CONFETTI_RED : 0xFFFFFF;
            int sw = rnd(i, 324) > .5f ? 4 : 2, sh = Math.max(1, Math.round(3 * Math.abs(Mth.sin(t / 90f + i))));
            g.fill(Math.round(x), Math.round(y), Math.round(x) + sw, Math.round(y) + sh, Draw.alpha(c, (1 - k * k) * out));
        }
        float sl = seg(t, hit, hit + 380);
        if (sl < 1) {
            g.nextStratum();
            for (int i = 0; i < 26; i++) {
                float a = rnd(i, 75) * Mth.TWO_PI, d0 = r * (.35f + 1.6f * Anim.outCubic(sl)), d1 = d0 + r * (.35f + .3f * rnd(i, 76)) * (1 - sl);
                stroke(g, cx + Mth.cos(a) * d0, cy + Mth.sin(a) * d0, cx + Mth.cos(a) * d1, cy + Mth.sin(a) * d1, 6, Draw.alpha(0xFFF2C0, (1 - sl) * out));
            }
        }
        if (t < hit + 120 && !Minecraft.getInstance().options.hideLightningFlash().get()) {
            float k = 1f - (t - hit) / 120f;
            g.nextStratum();
            g.fill(-40, -40, w + 40, h + 40, Draw.alpha(0xFFE9A0, (style == 3 ? .3f : .45f) * k * k * out));
        }
    }
}
