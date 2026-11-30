package com.endsight.custom;

import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.textures.FilterMode;
import com.mojang.blaze3d.vertex.ByteBufferBuilder;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.client.renderer.feature.ItemFeatureRenderer;
import net.minecraft.client.renderer.rendertype.LayeringTransform;
import net.minecraft.client.renderer.rendertype.OutputTarget;
import net.minecraft.client.renderer.rendertype.RenderSetup;
import net.minecraft.client.renderer.rendertype.RenderType;
import net.minecraft.client.renderer.rendertype.RenderTypes;
import net.minecraft.client.renderer.rendertype.TextureTransform;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.resources.Identifier;

import java.io.InputStream;
import java.util.HashMap;
import java.util.Map;

/**
 * A coloured enchant glint.
 *
 * The glint is one shared texture scrolled over the item by its own render type, and the
 * glint shader has no colour input a caller can set per item (its only tint is the
 * frame-wide ColorModulator). So a colour is its own copy of the glint texture, tinted on
 * the CPU once, behind its own copies of the glint render types. Same pipeline, same
 * texture transform, same output target as vanilla's - only the texture differs - so it
 * scrolls, blends and fogs exactly like the real one. No shader.
 *
 * Colours are rounded to 5 bits a channel before they become a texture, so a moving colour
 * is a small, bounded set rather than one per frame; colours unused for a while are dropped.
 *
 * The colour reaches the draw through three hops, because 26.1's item drawing is deferred:
 * the model resolver knows the stack, the submit knows neither, and the feature renderer
 * that finally picks the glint render type knows only the submit. ItemCustomizeMixin and
 * GlintSubmitMixin carry the int along; {@link #drawing} is what the last hop reads.
 */
public final class GlintTint {

    /** Set by the item submit while it records itself; copied onto the submit. */
    public static int submitting;
    /** Set while one item's quads are drawn; read when the glint type is chosen. */
    public static int drawing;
    /** The item's own render type and our glint type, last swapped, for the flush after the item. */
    public static RenderType base, used;

    /** Enough for several chroma items at once; past it, colours unused for a while go. */
    private static final int KEEP = 192;
    private static final long IDLE_MS = 10_000;

    private static final class Tint {
        final int key;
        final Identifier texture;
        final RenderType[] types = new RenderType[4];
        long seen;

        Tint(int key, Identifier texture) {
            this.key = key;
            this.texture = texture;
        }
    }

    private static final Map<Integer, Tint> TINTS = new HashMap<>();
    private static NativeImage source;
    private static boolean failed;

    private GlintTint() {
    }

    /** Swap a vanilla item glint for this colour's, or return it as it was. */
    public static RenderType swap(RenderType vanilla, int argb) {
        int which = vanilla == RenderTypes.glint() ? 0 : vanilla == RenderTypes.glintTranslucent() ? 1
                : vanilla == RenderTypes.entityGlint() ? 2 : -1;
        if (which < 0) return vanilla;
        RenderType type = type(which, argb);
        if (type == null) return vanilla;
        used = type;
        return type;
    }

    /** The worn-armour glint in this colour, or vanilla's. */
    public static RenderType armour(RenderType vanilla, int argb) {
        RenderType type = type(3, argb);
        return type == null ? vanilla : type;
    }

    private static RenderType type(int which, int argb) {
        if (argb == 0 || failed) return null;
        int key = quantise(argb);
        Tint t = TINTS.get(key);
        if (t == null) {
            Identifier tex = texture(key);
            if (tex == null) return null;
            TINTS.put(key, t = new Tint(key, tex));
        }
        t.seen = System.currentTimeMillis();
        if (t.types[which] == null) t.types[which] = create(which, key, t.texture);
        return t.types[which];
    }

    private static RenderType create(int which, int key, Identifier tex) {
        // Linear and repeating, as the vanilla .mcmeta asks for ("blur": true): the glint UVs
        // run far past 0..1 as it scrolls, and nearest filtering shows the texels.
        RenderSetup.RenderSetupBuilder b = RenderSetup.builder(RenderPipelines.GLINT)
                .withTexture("Sampler0", tex, () -> RenderSystem.getSamplerCache().getRepeat(FilterMode.LINEAR))
                .setTextureTransform(which >= 2 ? TextureTransform.ENTITY_GLINT_TEXTURING : TextureTransform.GLINT_TEXTURING);
        if (which == 1) b.setOutputTarget(OutputTarget.ITEM_ENTITY_TARGET);
        // (Armour takes the entity scale: its own, a third of that, smears the glint to a wash.)
        // Armour is drawn nudged toward the eye, and glint needs its depth to match exactly.
        if (which == 3) b.setLayeringTransform(LayeringTransform.VIEW_OFFSET_Z_LAYERING);
        RenderType type = RenderType.create("endsight_glint_" + which + "_" + Integer.toHexString(key), b.createRenderSetup());
        // A buffer of its own, as vanilla's glints have, which is what makes it wait for the
        // item. Left in the shared pool it is only another batch, and a batching renderer
        // (ImmediatelyFast) draws those in the order they were first asked for: the glint is
        // asked for before the item, so it was drawn against no depth and never appeared.
        try {
            Minecraft.getInstance().renderBuffers().bufferSource().fixedBuffers
                    .put(type, new ByteBufferBuilder(type.bufferSize()));
        } catch (UnsupportedOperationException e) {
            // Another renderer's own buffers: GlintDrawMixin still flushes after the item.
        }
        return type;
    }

    /** Between frames only: nothing may be holding a type that is dropped here. */
    public static void trim() {
        if (TINTS.size() <= KEEP) return;
        long old = System.currentTimeMillis() - IDLE_MS;
        var fixed = Minecraft.getInstance().renderBuffers().bufferSource().fixedBuffers;
        TINTS.values().removeIf(t -> {
            if (t.seen > old) return false;
            for (RenderType type : t.types) if (type != null) {
                ByteBufferBuilder b = fixed.remove(type);
                if (b != null) b.close();
            }
            Minecraft.getInstance().getTextureManager().release(t.texture);
            return true;
        });
    }

    private static int quantise(int argb) {
        int r = (argb >> 16) & 0xF8, g = (argb >> 8) & 0xF8, b = argb & 0xF8;
        return (r << 16) | (g << 8) | b;
    }

    /**
     * The vanilla glint is a violet noise. Its brightness is kept and its hue thrown away:
     * each texel becomes the chosen colour scaled by how bright it was. The glint blends
     * additively, so a colour as dark as vanilla's average would vanish on a bright item;
     * the 1.15 lift puts a mid colour at about vanilla's strength (1.7 read as paint, not shine).
     */
    private static Identifier texture(int rgb) {
        try {
            if (source == null) {
                var res = Minecraft.getInstance().getResourceManager().getResource(ItemFeatureRenderer.ENCHANTED_GLINT_ITEM);
                if (res.isEmpty()) { failed = true; return null; }
                try (InputStream in = res.get().open()) { source = NativeImage.read(in); }
            }
            int w = source.getWidth(), h = source.getHeight();
            NativeImage img = new NativeImage(w, h, false);
            float cr = ((rgb >> 16) & 255) / 255f, cg = ((rgb >> 8) & 255) / 255f, cb = (rgb & 255) / 255f;
            for (int y = 0; y < h; y++) for (int x = 0; x < w; x++) {
                int p = source.getPixel(x, y);
                float lum = Math.max((p >> 16) & 255, Math.max((p >> 8) & 255, p & 255)) / 255f * 1.15f;
                int r = Math.min(255, Math.round(cr * lum * 255)), g = Math.min(255, Math.round(cg * lum * 255)),
                        b = Math.min(255, Math.round(cb * lum * 255));
                // Opaque on purpose. The glint PNG carries no usable alpha (its brightness is
                // the effect), and the glint shader discards anything under 0.1 alpha: copying
                // the source's alpha byte drew a perfectly invisible glint. Found by putting a
                // tinted and a vanilla glint sword side by side in the game test.
                img.setPixel(x, y, 0xFF000000 | (r << 16) | (g << 8) | b);
            }
            Identifier id = Identifier.fromNamespaceAndPath("endsight", "glint/" + String.format("%06x", rgb));
            Minecraft.getInstance().getTextureManager().register(id, new DynamicTexture(id::toString, img));
            return id;
        } catch (Exception e) {
            // A pack without the glint, or a texture API that moved: keep the vanilla glint.
            failed = true;
            System.err.println("[Endsight] glint tint unavailable: " + e);
            return null;
        }
    }
}
