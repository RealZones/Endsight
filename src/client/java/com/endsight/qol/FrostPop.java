package com.endsight.qol;

import com.endsight.ui.Anim;
import com.endsight.ui.Draw;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.util.Mth;
import net.minecraft.world.item.ItemStack;

import static com.endsight.qol.DropScene.*;

/**
 * The Frozen Core reveal the geode and aurora scenes share: the stacked hit the finished
 * scenes have and their first versions lacked (Fear: "the item popup itself is extremely
 * plain"). Behind the core: rays, a blinding burst, two shockwave rings, streaks rushing past
 * and ice shards flung out tumbling. The core itself pops like a totem: out small, flying at
 * you oversized while it spins, then settling. In front, on its pulse, frost sparkles spiral
 * off it, and motes drift up after. Golden Egg's coin scene (EggScene) uses it too, in gold.
 */
final class FrostPop {
    private FrostPop() { }

    static final int PULSE = 520;
    private static final int ICE = 0x8FE3FF, PALE = 0xEAF8FF, GLINT = 0xFFFFFF;

    static float pulse(float t, int hit) { return t >= hit + PULSE ? (float) Math.exp(-(t - hit - PULSE) / 110f) : 0; }

    /** Everything behind the core. tint colours the glow, rings and half the streaks. */
    static void behind(GuiGraphicsExtractor g, float t, int hit, float cx, float cy, float r, int tint, float out) {
        float in = seg(t, hit, hit + 200), p = pulse(t, hit);
        g.nextStratum();
        sprite(g, RAYS, 512, 512, cx, cy, r * 2.9f, r * 2.9f, (t - hit) / 6_000f, Draw.alpha(tint, (.4f + .3f * p) * in * out));
        sprite(g, GLOW, 64, 64, cx, cy, r * 1.5f * (1 + .25f * p), r * 1.5f * (1 + .25f * p), 0, Draw.alpha(tint, (.35f + .35f * p) * in * out));
        float k = seg(t, hit, hit + 500);
        if (k < 1) {
            sprite(g, GLOW, 64, 64, cx, cy, r * (1f + 3f * k), r * (1f + 3f * k), 0, Draw.alpha(PALE, .8f * (1 - k) * (1 - k) * out));
            for (int i = 0; i < 40; i++) {
                float a = rnd(i, 971) * Mth.TWO_PI, d0 = r * (.2f + 2.6f * Anim.outCubic(k)) * (.6f + .4f * rnd(i, 972)), d1 = d0 + r * (.5f + .6f * rnd(i, 973)) * (1 - k);
                stroke(g, cx + Mth.cos(a) * d0, cy + Mth.sin(a) * d0, cx + Mth.cos(a) * d1, cy + Mth.sin(a) * d1, 6, Draw.alpha(i % 3 == 0 ? GLINT : tint, (1 - k) * out));
            }
        }
        // Shockwaves: one on the hit, a second right behind it, a small one on the pulse.
        g.nextStratum();
        ring(g, t, hit, 650, cx, cy, r * 2.9f, GLINT, out);
        ring(g, t, hit + 90, 750, cx, cy, r * 3.4f, tint, out);
        ring(g, t, hit + PULSE, 600, cx, cy, r * 1.8f, tint, .8f * out);
        // Ice shards flung out, tumbling and falling.
        for (int i = 0; i < 40; i++) {
            if (i % 20 == 0) g.nextStratum();
            float s = seg(t, hit, hit + 900 + rnd(i, 974) * 500);
            if (s >= 1) continue;
            float a = rnd(i, 975) * Mth.TWO_PI, v = r * .25f + r * (.5f + rnd(i, 976) * 2f) * Anim.outCubic(s);
            float x = cx + Mth.cos(a) * v, y = cy + Mth.sin(a) * v * .85f + r * .7f * s * s, sz = r * (.05f + .07f * rnd(i, 977));
            sprite(g, SHARD, 64, 64, x, y, sz, sz * 2.3f, a + Mth.HALF_PI + (rnd(i, 978) - .5f) * 12 * s, Draw.alpha(i % 2 == 0 ? PALE : tint, (1 - s * s) * out));
        }
    }

    private static void ring(GuiGraphicsExtractor g, float t, float at, float ms, float cx, float cy, float size, int colour, float out) {
        float k = seg(t, at, at + ms);
        if (k <= 0 || k >= 1) return;
        float d = size * (.12f + .88f * Anim.outCubic(k));
        sprite(g, RING, 512, 512, cx, cy, d, d, 0, Draw.alpha(colour, (float) Math.pow(1 - k, 1.5) * out));
    }

    /**
     * The core, popping like a totem: out small and low, flying at you oversized while it
     * spins twice, settling into place; then its pulse. from says where it comes out of.
     */
    static void core(GuiGraphicsExtractor g, ItemStack stack, float t, int hit, float cx, float cy, float fromY, float r) {
        if (stack == null || stack.isEmpty()) return;
        float fly = Anim.outCubic(seg(t, hit, hit + 260)), settle = Anim.outCubic(seg(t, hit + 260, hit + 750));
        float scale = (t < hit + 260 ? .15f + 1.75f * fly : 1.9f - .9f * settle) * (1f + .28f * pulse(t, hit));
        float y = fromY + (cy - fromY) * fly;
        float spin = (1f - Anim.outCubic(seg(t, hit, hit + 1_100))) * Mth.TWO_PI * 2;
        float roll = (1 - settle) * .35f * Mth.sin((t - hit) / 90f);
        g.nextStratum();
        SceneItem.draw(g, stack, cx, y + Mth.sin(t / 800f) * 2f, r * .4f * scale, spin + Mth.sin(t / 1_500f) * .15f, .05f, roll);
    }

    /** In front: on the pulse, frost sparkles spiral off it, starting outside it; then motes drift up. */
    static void front(GuiGraphicsExtractor g, float t, int hit, float cx, float cy, float r, int tint, float out) {
        g.nextStratum();
        float k = seg(t, hit + PULSE, hit + PULSE + 900);
        if (k > 0 && k < 1) {
            for (int j = 0; j < 10; j++) {
                for (int p = 0; p < 5; p++) {
                    float u = Math.max(0, k * 1.3f - p * .06f);
                    if (u <= 0 || u >= 1) continue;
                    float ang = j / 10f * Mth.TWO_PI + u * 2.4f, d = r * (.4f + 1.4f * Anim.outCubic(u)), s = r * (.045f - .005f * p) * (1 - u * .5f);
                    float x = cx + Mth.cos(ang) * d, y = cy + Mth.sin(ang) * d;
                    sprite(g, GLOW, 64, 64, x, y, s * 4, s * 4, 0, Draw.alpha(tint, .5f * (1 - u) * out));
                    for (int arm = 0; arm < 3; arm++) {
                        float aa = u * 3 + j + arm * Mth.PI / 3;
                        stroke(g, x - Mth.cos(aa) * s, y - Mth.sin(aa) * s, x + Mth.cos(aa) * s, y + Mth.sin(aa) * s, 1.6f, Draw.alpha(GLINT, (1 - u) * out));
                    }
                }
            }
        }
        for (int i = 0; i < 16; i++) {
            float st = hit + 400 + rnd(i, 981) * 1_500, life = seg(t, st, st + 1_400 + rnd(i, 982) * 500);
            if (life <= 0 || life >= 1) continue;
            float side = rnd(i, 983) > .5f ? 1 : -1;
            float x = cx + side * r * (.4f + .6f * rnd(i, 984)) + Mth.sin(t / 260f + i) * 4, y = cy + r * .3f - life * r * 1.1f;
            sprite(g, GLOW, 64, 64, x, y, 7, 7, 0, Draw.alpha(tint, Mth.sin(life * Mth.PI) * out));
        }
    }
}
