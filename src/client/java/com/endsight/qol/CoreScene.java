package com.endsight.qol;

import com.endsight.ui.Anim;
import com.endsight.ui.Draw;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.util.Mth;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

import static com.endsight.qol.DropScene.*;

/**
 * Warden Core: the shrieker's warning. In vanilla a sculk shrieker raises a warning level each
 * time it screams, and at level four the Warden comes. This scene plays exactly that.
 *
 * A real sculk shrieker sits in the dark. It screams, its soul rings rising off it, and a big
 * WARNING readout fills a level; the Warden's Darkness pulses in tighter; the border's sensors
 * light. Four screams, faster each time, with the Warden's own warning sounds for each level.
 * At four the ground trembles and sculk breaks out of it, the Warden digging up; everything is
 * pulled into the shrieker, and the screen goes black. In the dark a teal point charges, the
 * Warden's sonic attack, and then it fires at you: the boom, and the core blasts out of the
 * shrieker through it. Half a second later the core pulses once more, souls bursting off it.
 *
 * Built after the Warden Heart rounds, so it keeps what Fear asked for there: rush from the
 * first frame, real items, a hard cut before the hit, everything on the hit frame, nothing drawn
 * over the item, a border made for the scene and drawn outside the zoom, no plain expanding
 * circles left behind, and an item that does more than appear.
 */
final class CoreScene {
    private CoreScene() { }

    static final int LENGTH = 5_500;
    /** Each scream raises the warning a level: 750, 550 and 400 ms apart. */
    static final int[] LEVELS = {250, 1_000, 1_550, 1_950};
    /**
     * The red alarm at level four holds and builds until EMERGE (Fear found it over too soon
     * before the explosion); then the Warden digs up, everything is pulled in, black, the
     * charge, the boom.
     */
    static final int EMERGE = 2_600, BLACK = 3_000, CHARGE = 3_070, HIT = 3_400, PULSE = 520;
    private static final int TEAL = 0x2FE0D0, CYAN = 0xA8FFF6, DEEP = 0x01080A, ALARM = 0xFF3A4A;
    private static final Theme THEME = new Theme(Kind.WARDEN_CORE, TEAL, CYAN, DEEP);
    private static ItemStack shrieker;

    /** How far up the warning is, 0 to 4, rising smoothly as each scream lands. */
    static float level(float t) {
        float v = 0;
        for (int i = 0; i < LEVELS.length; i++) v += Anim.outBack(seg(t, LEVELS[i], LEVELS[i] + 220));
        return v;
    }

    /** One scream's punch, 0 to 1, stronger each level. */
    static float scream(float t) {
        float s = 0;
        for (int i = 0; i < LEVELS.length; i++) if (t >= LEVELS[i] && t < BLACK) s = Math.max(s, (float) Math.exp(-(t - LEVELS[i]) / 140f) * (.55f + .15f * i));
        return s;
    }

    private static float pulse(float t) { return t >= HIT + PULSE ? (float) Math.exp(-(t - HIT - PULSE) / 110f) : 0; }

    static void draw(GuiGraphicsExtractor g, Font font, String heading, String item, ItemStack stack, float t, int w, int h, boolean flashes) {
        Theme th = THEME;
        float out = 1f - seg(t, LENGTH - 600, LENGTH - 100);
        float cx = w / 2f, cy = h / 2f - h * .06f, r = Math.min(w, h) * .5f;
        float base = cy + r * .42f, lvl = level(t), sc = scream(t);
        boolean after = t >= HIT;

        // Dark from the first frame, and darker every level: the Warden's Darkness.
        float dim = Anim.outCubic(seg(t, 0, 180)) * out;
        g.nextStratum();
        g.fill(0, 0, w, h, Draw.alpha(0x000607, (.7f + .05f * Math.min(4, lvl)) * dim));
        sprite(g, VIGNETTE, 256, 160, cx, h / 2f, w, h, 0, Draw.alpha(DEEP, dim));
        if (!after) {
            // The Darkness: never smaller than the screen (shrunk, its edge showed as a box);
            // it deepens by strength instead, two layers, harder on every scream.
            float dark = Math.min(1f, .2f * Math.min(4f, lvl) + .45f * sc);
            sprite(g, VIGNETTE, 256, 160, cx, h / 2f, w * 1.02f, h * 1.02f, 0, Draw.alpha(0x000000, dark * dim));
            sprite(g, VIGNETTE, 256, 160, cx, h / 2f, w * 1.02f, h * 1.02f, 0, Draw.alpha(0x000000, .7f * dark * dark * dim));
        }

        // Shake: every scream, the rumble as it digs up, the boom; zoom: leaning in, then the punch.
        // At four the alarm shake keeps growing until the Warden breaks through.
        float alarm = t >= LEVELS[3] && t < BLACK ? seg(t, LEVELS[3], EMERGE) : 0;
        float shake = 7f * sc + 4f * alarm + (t >= EMERGE && t < BLACK ? 3f + 5f * seg(t, EMERGE, BLACK) : 0)
                + (after ? 12f * sq(1 - seg(t, HIT, HIT + 450)) + 5f * pulse(t) : 0);
        float zoom = after ? 1f + .16f * (1 - Anim.outCubic(seg(t, HIT, HIT + 420))) + .05f * pulse(t)
                : 1f + .025f * Math.min(4, lvl) + .04f * sc + .05f * seg(t, CHARGE, HIT);
        var pose = g.pose();
        pose.pushMatrix();
        pose.translate(Mth.sin(t * .9f) * shake, Mth.cos(t * 1.3f) * shake);
        pose.translate(cx, cy); pose.scale(zoom, zoom); pose.translate(-cx, -cy);

        if (!after) {
            if (t < BLACK) {
                souls(g, t, cx, base, r, w, h, dim);
                shriek(g, t, cx, base, r, dim);
                alarmRings(g, t, cx, base, r, dim);
                emerge(g, t, cx, base, r, w, h, dim);
                shriekerBlock(g, t, cx, base, r, lvl, sc, dim);
                warning(g, font, t, cx, cy - r * .62f, lvl, sc, w, dim);
            }
            if (stack != null && !stack.isEmpty()) {
                // The core's skin is fetched before the hit; the shrieker is the 3D item until
                // then, so this one is a flat icon off screen.
                pose.pushMatrix(); pose.translate(-40, -40); pose.scale(.05f, .05f); g.fakeItem(stack, 0, 0); pose.popMatrix();
            }
            if (t >= BLACK) blackout(g, t, cx, base, r, w, h, out);
        } else {
            boom(g, t, cx, cy, base, r, w, h, out);
            core(g, stack, t, cx, cy, base, r);
            sparks(g, t, cx, cy, r, out);
        }
        title(g, font, th, heading, item, 0, t, HIT, cx, cy + r * .62f, w, out);
        pose.popMatrix();
        border(g, t, w, h, lvl, sc, out);
        if (flashes && after && t < HIT + 140) {
            float k = 1f - (t - HIT) / 140f;
            g.nextStratum();
            g.fill(0, 0, w, h, Draw.alpha(CYAN, .26f * k * k * out));
        }
    }

    /** The real shrieker, 3D: it rises into place, jolts and bulges with every scream. */
    private static void shriekerBlock(GuiGraphicsExtractor g, float t, float cx, float base, float r, float lvl, float sc, float a) {
        if (shrieker == null) shrieker = new ItemStack(Items.SCULK_SHRIEKER);
        float rise = Anim.outBack(seg(t, 0, 260));
        g.nextStratum();
        sprite(g, GLOW, 64, 64, cx, base - r * .05f, r * (.7f + .5f * sc + .1f * lvl), r * (.5f + .3f * sc), 0, Draw.alpha(TEAL, (.25f + .55f * sc) * a));
        float tremble = t >= EMERGE ? 3f * seg(t, EMERGE, BLACK) : 0;
        float sx = (rnd((int) (t / 30), 501) - .5f) * tremble * 2, sy = (rnd((int) (t / 30), 502) - .5f) * tremble;
        float size = r * .5f * rise * (1f + .14f * sc), sink = t >= EMERGE ? seg(t, EMERGE + 150, BLACK) : 0;
        SceneItem.draw(g, shrieker, cx + sx, base + sy + (1 - rise) * r * .5f + sink * r * .1f, size * (1 - .2f * sink), Mth.sin(t / 900f) * .4f, .35f, (rnd((int) (t / 40), 503) - .5f) * .2f * sc);
    }

    /**
     * The scream itself, as the game draws a shrieker's: flat soul rings rising off its top,
     * widening as they climb. More rings, and higher, each level.
     */
    private static void shriek(GuiGraphicsExtractor g, float t, float cx, float base, float r, float a) {
        g.nextStratum();
        for (int i = 0; i < LEVELS.length; i++) {
            int rings = 3 + i;
            for (int k = 0; k < rings; k++) {
                float s = seg(t, LEVELS[i] + k * 70, LEVELS[i] + k * 70 + 700);
                if (s <= 0 || s >= 1) continue;
                // Kept below the warning readout: risen any higher they cut through it.
                float y = base - r * .2f - s * r * (.62f + .06f * i), wd = r * (.3f + .7f * s) * (1 + .1f * i);
                sprite(g, RING, 512, 512, cx, y, wd, wd * .28f, 0, Draw.alpha(i == 3 ? Draw.lerp(TEAL, CYAN, .5f) : TEAL, (1 - s) * .9f * a));
            }
        }
    }

    /** Through the level-four alarm the shrieker keeps screaming: a ring off it every so often, closer together as it builds. */
    private static void alarmRings(GuiGraphicsExtractor g, float t, float cx, float base, float r, float a) {
        if (t < LEVELS[3] + 300 || t >= EMERGE + 300) return;
        for (int k = 0; k < 14; k++) {
            float at = LEVELS[3] + 300 + k * 90 - k * k * 2.2f, s = seg(t, at, at + 650);
            if (at > EMERGE || s <= 0 || s >= 1) continue;
            float y = base - r * .2f - s * r * .8f, wd = r * (.3f + .8f * s);
            sprite(g, RING, 512, 512, cx, y, wd, wd * .28f, 0, Draw.alpha(k % 2 == 0 ? ALARM : TEAL, (1 - s) * .85f * a));
        }
    }

    /** Sculk souls drifting up out of the shrieker, more each level, rushing up on a scream. */
    private static void souls(GuiGraphicsExtractor g, float t, float cx, float base, float r, int w, int h, float a) {
        g.nextStratum();
        int n = 10 + (int) (8 * Math.min(4, level(t)));
        for (int i = 0; i < n; i++) {
            float st = rnd(i, 511) * 2_200, life = ((t - st) / (900f + rnd(i, 512) * 500f));
            if (life <= 0) continue;
            life = life % 1f;
            float x = cx + (rnd(i, 513) - .5f) * r * 1.6f + Mth.sin(t / 260f + i) * 6f, y = base - life * r * 1.5f;
            float s = 5 + 4 * rnd(i, 514);
            sprite(g, GLOW, 64, 64, x, y, s * 2.4f, s * 2.4f, 0, Draw.alpha(TEAL, .5f * Mth.sin(life * Mth.PI) * a));
            sprite(g, GLOW, 64, 64, x, y, s * .8f, s * .8f, 0, Draw.alpha(CYAN, Mth.sin(life * Mth.PI) * a));
        }
    }

    /**
     * The Warden digging up: the ground at the bottom of the screen breaks, sculk chunks and
     * dirt thrown up in bursts, more and more, and then all of it is pulled into the shrieker.
     */
    private static void emerge(GuiGraphicsExtractor g, float t, float cx, float base, float r, int w, int h, float a) {
        if (t < EMERGE) return;
        float pull = (float) Math.pow(seg(t, BLACK - 200, BLACK), 2);
        // The ground splitting: a bright seam along the bottom, light pouring up out of it.
        float crack = Anim.outCubic(seg(t, EMERGE, EMERGE + 250));
        g.nextStratum();
        sprite(g, GLOW, 64, 64, cx, h, w * 1.2f * crack, r * (.6f + .3f * Mth.sin(t / 40f)), 0, Draw.alpha(TEAL, .7f * crack * (1 - pull) * a));
        stroke(g, cx - w * .55f * crack, h - 3, cx + w * .55f * crack, h - 3, 14, Draw.alpha(CYAN, crack * (1 - pull) * a));
        for (int i = 0; i < 7; i++) {
            float x = w * (i + .5f) / 7f, ht = r * (.5f + .6f * rnd(i, 526)) * crack * (.8f + .2f * Mth.sin(t / 35f + i));
            tri(g, TRI_FADE, x, h, x - r * .08f, h - ht, x + r * .08f, h - ht, Draw.alpha(TEAL, .45f * (1 - pull) * a));
        }
        // Chunks of sculk and earth thrown up in waves, big enough to read as rock.
        for (int i = 0; i < 70; i++) {
            if (i % 35 == 0) g.nextStratum();
            float st = EMERGE + rnd(i, 521) * 380, k = seg(t, st, st + 520);
            if (k <= 0) continue;
            float x0 = rnd(i, 522) * w, vx = (rnd(i, 523) - .5f) * r * .7f, vy = r * (1f + rnd(i, 524) * 1.1f);
            float x = x0 + vx * k, y = h - vy * k + r * 1.6f * k * k;
            x += (cx - x) * pull; y += (base - y) * pull;
            int sz = rnd(i, 525) > .6f ? 9 : rnd(i, 525) > .3f ? 6 : 4;
            int c = i % 3 == 0 ? 0x0E3A3C : i % 3 == 1 ? 0x2A2018 : 0x1E6E6A;
            g.fill(Math.round(x), Math.round(y), Math.round(x) + sz, Math.round(y) + sz, Draw.alpha(c, (1 - pull * .5f) * a));
            if (sz > 6) g.fill(Math.round(x) + 1, Math.round(y) + 1, Math.round(x) + 3, Math.round(y) + 3, Draw.alpha(TEAL, .8f * (1 - pull) * a));
        }
    }

    /**
     * The warning: a big WARNING with four level bars under it, each filling on a scream with a
     * flash, the text shaking with every one. It turns from teal to an alarm red at four.
     */
    private static void warning(GuiGraphicsExtractor g, Font font, float t, float cx, float y, float lvl, float sc, int w, float a) {
        float in = Anim.outBack(seg(t, LEVELS[0] - 60, LEVELS[0] + 180)) * a;
        if (in <= 0) return;
        int full = Math.min(4, (int) Math.floor(lvl + .001f));
        // At four it blinks red and white like an alarm, faster as it holds.
        boolean blink = full >= 4 && ((int) ((t - LEVELS[3]) / (130 - 60 * seg(t, LEVELS[3], EMERGE)))) % 2 == 1;
        int col = full >= 4 ? (blink ? 0xFFFFFF : Draw.lerp(ALARM, 0xFFFFFF, .4f * sc)) : Draw.lerp(TEAL, CYAN, sc);
        var pose = g.pose();
        g.nextStratum();
        // The word.
        String word = "WARNING";
        float shiver = Math.max(sc, full >= 4 ? .4f + .6f * seg(t, LEVELS[3], EMERGE) : 0);
        float scale = 3.2f * (1 + .25f * sc + (blink ? .06f : 0)), jx = (rnd((int) (t / 35), 531) - .5f) * 5 * shiver, jy = (rnd((int) (t / 35), 532) - .5f) * 5 * shiver;
        sprite(g, GLOW, 64, 64, cx, y, font.width(word) * scale * 1.5f, 14 * scale, 0, Draw.alpha(col, (.2f + .4f * sc) * in));
        pose.pushMatrix();
        pose.translate(cx + jx, y + jy);
        pose.scale(scale, scale);
        Draw.text(g, font, word, -font.width(word) / 2, -4, Draw.alpha(col, in));
        pose.popMatrix();
        // Four bars, filling.
        float bw = 46 * (1 + .1f * sc), bh = 9, gap = 10, total = 4 * bw + 3 * gap, bx = cx - total / 2, by = y + 22 + jy;
        for (int i = 0; i < 4; i++) {
            float fill = Mth.clamp(lvl - i, 0, 1), x0 = bx + i * (bw + gap);
            Draw.roundedRect(g, Math.round(x0) - 1, Math.round(by) - 1, Math.round(bw) + 2, Math.round(bh) + 2, 3, Draw.alpha(0x0E3A3C, in));
            if (fill > 0) {
                int c = i == 3 ? ALARM : TEAL;
                float flash = t >= LEVELS[i] ? (float) Math.exp(-(t - LEVELS[i]) / 160f) : 0;
                Draw.roundedRect(g, Math.round(x0), Math.round(by), Math.round(bw * Math.min(1f, fill)), Math.round(bh), 2, Draw.alpha(Draw.lerp(c, 0xFFFFFF, .7f * flash), in));
                sprite(g, GLOW, 64, 64, x0 + bw / 2, by + bh / 2, bw * 1.6f, bh * 4, 0, Draw.alpha(c, (.25f + .5f * flash) * in));
            }
        }
        String label = "LEVEL " + full + " / 4";
        pose.pushMatrix();
        pose.translate(cx, by + bh + 7);
        pose.scale(1.6f, 1.6f);
        Draw.text(g, font, label, -font.width(label) / 2, 0, Draw.alpha(col, .9f * in));
        pose.popMatrix();
    }

    /** Black, and a teal point in it charging: the Warden's sonic attack building, straight at you. */
    private static void blackout(GuiGraphicsExtractor g, float t, float cx, float base, float r, int w, int h, float out) {
        g.nextStratum();
        g.fill(-40, -40, w + 40, h + 40, Draw.alpha(0x000000, .96f * out));
        float c = seg(t, CHARGE, HIT);
        if (c <= 0) return;
        float flick = .8f + .2f * Mth.sin(t / 15f), y = base - r * .1f;
        sprite(g, GLOW, 64, 64, cx, y, r * (.15f + 1.2f * c * c) * flick, r * (.15f + 1.2f * c * c) * flick, 0, Draw.alpha(TEAL, (.4f + .5f * c) * out));
        sprite(g, GLOW, 64, 64, cx, y, r * (.05f + .3f * c) * flick, r * (.05f + .3f * c) * flick, 0, Draw.alpha(0xFFFFFF, out));
        // Motes pulled into it.
        for (int i = 0; i < 24; i++) {
            float k = ((t - CHARGE) / 330f + rnd(i, 541)) % 1f, ang = rnd(i, 542) * Mth.TWO_PI, d = r * 1.4f * (1 - k * k);
            sprite(g, GLOW, 64, 64, cx + Mth.cos(ang) * d, y + Mth.sin(ang) * d, 5, 5, 0, Draw.alpha(CYAN, k * out));
        }
    }

    /**
     * The sonic boom, fired at you. Not rings: a blinding teal burst, the whole screen's worth of
     * speed streaks rushing past, sculk shards flung out, and a pressure flash; then on the
     * core's pulse, souls burst off it in spirals.
     */
    private static void boom(GuiGraphicsExtractor g, float t, float cx, float cy, float base, float r, int w, int h, float out) {
        float k = seg(t, HIT, HIT + 500);
        g.nextStratum();
        // Behind the core: the glow it sits in, and the light that tore out of the shrieker.
        sprite(g, RAYS, 512, 512, cx, cy, r * 2.8f, r * 2.8f, (t - HIT) / 5_000f, Draw.alpha(TEAL, (.35f + .3f * pulse(t)) * seg(t, HIT, HIT + 200) * out));
        sprite(g, GLOW, 64, 64, cx, cy, r * 1.5f * (1 + .2f * pulse(t)), r * 1.5f * (1 + .2f * pulse(t)), 0, Draw.alpha(TEAL, (.35f + .3f * pulse(t)) * out));
        if (k < 1) {
            sprite(g, GLOW, 64, 64, cx, cy, r * (1f + 3f * k), r * (1f + 3f * k), 0, Draw.alpha(CYAN, .7f * (1 - k) * (1 - k) * out));
            // Streaks rushing past the camera: long, from the middle out to beyond the edges.
            for (int i = 0; i < 40; i++) {
                float a = rnd(i, 551) * Mth.TWO_PI, d0 = r * (.2f + 2.6f * Anim.outCubic(k)) * (.6f + .4f * rnd(i, 552)), d1 = d0 + r * (.5f + .6f * rnd(i, 553)) * (1 - k);
                stroke(g, cx + Mth.cos(a) * d0, cy + Mth.sin(a) * d0, cx + Mth.cos(a) * d1, cy + Mth.sin(a) * d1, 7, Draw.alpha(i % 3 == 0 ? 0xFFFFFF : CYAN, (1 - k) * out));
            }
        }
        // Shards of the shrieker, flung, behind the core.
        for (int i = 0; i < 44; i++) {
            if (i % 22 == 0) g.nextStratum();
            float s = seg(t, HIT, HIT + 900 + rnd(i, 554) * 500);
            if (s >= 1) continue;
            float a = rnd(i, 555) * Mth.TWO_PI, v = r * .3f + r * (.5f + rnd(i, 556) * 2f) * Anim.outCubic(s);
            float x = cx + Mth.cos(a) * v, y = base - r * .1f + Mth.sin(a) * v * .8f + r * .8f * s * s;
            float size = r * (.12f + .16f * rnd(i, 557));
            chunk(g, x, y, size * .7f, a + (rnd(i, 558) - .5f) * 10 * s, i % 2 == 0 ? SHRIEKER_BONE : SHRIEKER_SCULK, i, (1 - s * s) * out);
        }
    }

    /** The core: out of the shrieker and up through the boom, spinning, then the pulse. */
    private static void core(GuiGraphicsExtractor g, ItemStack stack, float t, float cx, float cy, float base, float r) {
        if (stack == null || stack.isEmpty()) return;
        float up = Anim.outBack(seg(t, HIT, HIT + 380));
        float y = base + (cy - base) * up;
        float scale = (.3f + .7f * up + .5f * (1 - seg(t, HIT, HIT + 500)) * up) * (1f + .3f * pulse(t));
        float spin = (1f - Anim.outCubic(seg(t, HIT, HIT + 950))) * Mth.TWO_PI * 1.5f;
        g.nextStratum();
        SceneItem.draw(g, stack, cx, y + Mth.sin(t / 800f) * 2f, r * .42f * scale, spin + Mth.sin(t / 1_500f) * .25f, .2f, 0);
    }

    /** In front of the core: on its pulse, souls spiral off it; and a few drift up after. */
    private static void sparks(GuiGraphicsExtractor g, float t, float cx, float cy, float r, float out) {
        g.nextStratum();
        float k = seg(t, HIT + PULSE, HIT + PULSE + 800);
        if (k > 0 && k < 1) {
            for (int j = 0; j < 8; j++) {
                for (int p = 0; p < 8; p++) {
                    float u = Math.max(0, k * 1.3f - p * .05f);
                    if (u <= 0 || u >= 1) continue;
                    // Start outside the core, so they never cover it.
                    float ang = j / 8f * Mth.TWO_PI + u * 2.4f, d = r * (.32f + 1.4f * Anim.outCubic(u)), size = r * (.07f - .006f * p) * (1 - u);
                    sprite(g, GLOW, 64, 64, cx + Mth.cos(ang) * d, cy + Mth.sin(ang) * d, size * 2.2f, size * 2.2f, 0, Draw.alpha(TEAL, .7f * (1 - u) * out));
                    sprite(g, GLOW, 64, 64, cx + Mth.cos(ang) * d, cy + Mth.sin(ang) * d, size * .8f, size * .8f, 0, Draw.alpha(CYAN, (1 - u) * out));
                }
            }
        }
        for (int i = 0; i < 14; i++) {
            float st = HIT + 400 + rnd(i, 561) * 1_400, life = seg(t, st, st + 1_400 + rnd(i, 562) * 500);
            if (life <= 0 || life >= 1) continue;
            float side = rnd(i, 563) > .5f ? 1 : -1;
            float x = cx + side * r * (.4f + .5f * rnd(i, 564)) + Mth.sin(t / 260f + i) * 4, y = cy + r * .3f - life * r * 1.1f;
            sprite(g, GLOW, 64, 64, x, y, 9, 9, 0, Draw.alpha(CYAN, Mth.sin(life * Mth.PI) * out));
        }
    }

    /**
     * The border: a dark sculk line round the screen with sensor nodes along it, four on each
     * side; each scream lights another set of nodes and sends a pulse of teal racing round, so
     * the border shows the warning level too. Red at four. After the boom it glows teal, the
     * nodes all lit, a slow pulse running through it. Drawn outside the zoom and shake.
     */
    private static void border(GuiGraphicsExtractor g, float t, int w, int h, float lvl, float sc, float out) {
        float in = seg(t, 0, 250) * out;
        if (in <= 0) return;
        boolean after = t >= HIT, black = t >= BLACK && !after;
        int inset = 5;
        float bw = w - inset * 2, bh = h - inset * 2, perimeter = 2f * (bw + bh);
        int full = Math.min(4, (int) Math.floor(lvl + .001f));
        int col = after ? TEAL : full >= 4 ? ALARM : TEAL;
        float glow = after ? .55f + .3f * pulse(t) + .45f * (1 - seg(t, HIT, HIT + 600)) : black ? .15f : .3f + .5f * sc;
        g.nextStratum();
        // The line.
        float[][] sides = {{inset, inset, w - inset, inset}, {w - inset, inset, w - inset, h - inset}, {w - inset, h - inset, inset, h - inset}, {inset, h - inset, inset, inset}};
        for (float[] sd : sides) {
            stroke(g, sd[0], sd[1], sd[2], sd[3], 18, Draw.alpha(col, .35f * glow * in));
            stroke(g, sd[0], sd[1], sd[2], sd[3], 6, Draw.alpha(Draw.lerp(0x0E3A3C, col, glow), in));
        }
        // Sensor nodes: sixteen round the edge, a quarter of them lit per level.
        int nodes = 16;
        for (int i = 0; i < nodes; i++) {
            float[] at = onEdge((i + .5f) / nodes * perimeter, bw, bh);
            float x = at[0] + inset, y = at[1] + inset;
            boolean lit = after || i % 4 < full;
            if (full >= 4 && !after && !black && ((int) ((t - LEVELS[3]) / 110)) % 2 == 1) lit = false;
            float flick = lit ? (after ? .8f + .2f * Mth.sin(t / 300f + i) : .7f + .3f * sc) : .15f;
            sprite(g, GLOW, 64, 64, x, y, 20 * flick, 20 * flick, 0, Draw.alpha(col, .8f * flick * in * (black ? .3f : 1)));
            Draw.roundedRect(g, Math.round(x) - 3, Math.round(y) - 3, 6, 6, 2, Draw.alpha(lit ? Draw.lerp(col, 0xFFFFFF, .5f) : 0x0E3A3C, in));
        }
        // A pulse racing round on every scream, and slowly after the boom.
        for (int i = 0; i < LEVELS.length; i++) {
            float k = seg(t, LEVELS[i], LEVELS[i] + 650);
            if (k <= 0 || k >= 1 || black) continue;
            for (int dir = -1; dir <= 1; dir += 2) {
                for (int tail = 0; tail < 6; tail++) {
                    float p = ((bw / 2 + dir * Math.max(0, k - tail * .012f) * perimeter * .5f) % perimeter + perimeter) % perimeter;
                    float[] at = onEdge(p, bw, bh);
                    sprite(g, GLOW, 64, 64, at[0] + inset, at[1] + inset, 22 - tail * 3, 22 - tail * 3, 0, Draw.alpha(tail == 0 ? 0xFFFFFF : (i == 3 ? ALARM : CYAN), (1 - k) * (1 - tail / 6f) * in));
                }
            }
        }
        if (after) {
            float p = ((t - HIT) * .7f) % perimeter;
            for (int tail = 0; tail < 8; tail++) {
                float[] at = onEdge(((p - tail * 10) % perimeter + perimeter) % perimeter, bw, bh);
                sprite(g, GLOW, 64, 64, at[0] + inset, at[1] + inset, 16 - tail * 1.6f, 16 - tail * 1.6f, 0, Draw.alpha(tail == 0 ? 0xFFFFFF : CYAN, (1 - tail / 8f) * in));
            }
        }
    }

    /** The shrieker's colours: its bone jaws, and its sculk body with teal flecks. */
    static final int[] SHRIEKER_BONE = {0xE2DCC0, 0xC9C1A0, 0xA89F80, 0xD8D2B4};
    static final int[] SHRIEKER_SCULK = {0x0B2A2E, 0x123E42, 0x1E6E6A, 0x2FE0D0};

    /**
     * A piece of a block, as Minecraft breaks blocks: a small tumbling square of four pixel
     * tiles in the block's colours, crisp, with a lit top edge. Used where something solid
     * breaks apart. Warden Core first used the glassy diamond shard, which is the Crypt Cache's
     * own; Fear wanted Warden Core to have its own pieces, the cache staying as it is.
     */
    static void chunk(GuiGraphicsExtractor g, float x, float y, float size, float rot, int[] colours, int seed, float a) {
        if (a <= 0 || size < 1) return;
        var pose = g.pose();
        pose.pushMatrix();
        pose.translate(x, y);
        pose.rotate(rot);
        pose.scale(size / 8f, size / 8f);
        for (int q = 0; q < 4; q++) {
            int c = colours[Math.floorMod(seed + q * 3 + (int) (rnd(seed, 570 + q) * 4), colours.length)];
            int qx = q % 2 == 0 ? -4 : 0, qy = q < 2 ? -4 : 0;
            g.fill(qx, qy, qx + 4, qy + 4, Draw.alpha(c, a));
        }
        g.fill(-4, -4, 4, -3, Draw.alpha(0xFFFFFF, .35f * a));
        pose.popMatrix();
    }

    private static float sq(float x) { return x * x; }
}
