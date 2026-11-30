package com.endsight.custom;

import com.mojang.blaze3d.platform.NativeImage;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.item.ItemStackRenderState;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.server.packs.PackLocationInfo;
import net.minecraft.server.packs.PackSelectionConfig;
import net.minecraft.server.packs.PackType;
import net.minecraft.server.packs.PathPackResources;
import net.minecraft.server.packs.repository.Pack;
import net.minecraft.server.packs.repository.PackSource;
import net.minecraft.tags.ItemTags;
import net.minecraft.util.RandomSource;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Locale;
import java.util.Optional;

/**
 * Repainted item textures, one per item, that only this client sees.
 *
 * An edit starts from the sprite the item is drawn with right now (your texture pack's,
 * or a look picked on Skins), is saved as a PNG under config/endsight/paint, and is drawn
 * through a small resource pack generated in that folder: an item definition, a model and
 * the texture, all named after the item's key. The styled copy of the item points its model
 * at that definition (Customize.styled), so the real item is never touched.
 *
 * Textures only reach the game's atlas on a resource reload, so the editor shows its own
 * preview and the reload happens once, when the screen closes.
 */
public final class Paint {

    public static final String NS = "endsight_paint";
    private static final String PACK_ID = "endsight:paint";

    private Paint() {
    }

    static Path root() {
        return FabricLoader.getInstance().getConfigDir().resolve("endsight").resolve("paint");
    }

    /** The folder pack, made on first use; the pack list sees it from the first reload on. */
    public static Pack pack() {
        try {
            Path root = root();
            Files.createDirectories(root.resolve("assets").resolve(NS));
            Path meta = root.resolve("pack.mcmeta");
            if (!Files.exists(meta)) Files.writeString(meta, """
                    {"pack":{"pack_format":34,"supported_formats":{"min_inclusive":34,"max_inclusive":64},\
                    "min_format":[34,1],"max_format":[999,1],"description":"Endsight painted items"}}""");
            PackLocationInfo info = new PackLocationInfo(PACK_ID, Component.literal("Endsight painted items"), PackSource.BUILT_IN, Optional.empty());
            // Required and fixed at the top: always on, above every other pack, never in the list to switch off.
            return Pack.readMetaAndCreate(info, new PathPackResources.PathResourcesSupplier(root), PackType.CLIENT_RESOURCES,
                    new PackSelectionConfig(true, Pack.Position.TOP, true));
        } catch (Exception e) {
            System.err.println("[Endsight] paint pack unavailable: " + e);
            return null;
        }
    }

    public static String packId() {
        return PACK_ID;
    }

    /** A file-safe name for an item's key ("uuid:af9a…" -> "uuid_af9a…"). */
    static String fileKey(String styleKey) {
        return styleKey.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9_.-]", "_");
    }

    /** The item model id a painted item is drawn with. */
    static Identifier model(String paint) {
        return Identifier.fromNamespaceAndPath(NS, paint);
    }

    // ── reading the sprite an item is drawn with ─────────────────────────────

    /** The pixels of a sprite: every animation frame stacked, as in its PNG. */
    public static final class Image {
        public final int w, h, frames;
        public final int[] argb;
        final String mcmeta;
        final boolean handheld;

        Image(int w, int h, int frames, int[] argb, String mcmeta, boolean handheld) {
            this.w = w;
            this.h = h;
            this.frames = frames;
            this.argb = argb;
            this.mcmeta = mcmeta;
            this.handheld = handheld;
        }

        public int at(int x, int y) {
            return argb[y * w + x];
        }

        Image copy() {
            return new Image(w, h, frames, argb.clone(), mcmeta, handheld);
        }
    }

    /** Set while the editor reads an item's current sprite, so an older repaint is not read back as the base. */
    static boolean unpainted;

    /**
     * The sprite this item is drawn with now: the model resolved the way a slot does, its
     * particle sprite (which for a flat item is its one layer), read back from the pack
     * that won. Null for things with no single flat sprite to paint: heads, blocks.
     */
    static Image read(ItemStack stack) {
        if (stack.isEmpty() || stack.is(Items.PLAYER_HEAD)) return null;
        Minecraft mc = Minecraft.getInstance();
        ItemStackRenderState state = new ItemStackRenderState();
        unpainted = true;
        try {
            mc.getItemModelResolver().updateForTopItem(state, stack, ItemDisplayContext.GUI, mc.level, null, 0);
        } finally {
            unpainted = false;
        }
        var material = state.pickParticleMaterial(RandomSource.create(0));
        if (material == null) return null;
        Identifier sprite = material.sprite().contents().name();
        Identifier file = Identifier.fromNamespaceAndPath(sprite.getNamespace(), "textures/" + sprite.getPath() + ".png");
        var res = mc.getResourceManager().getResource(file);
        if (res.isEmpty()) return null;
        try (InputStream in = res.get().open(); NativeImage img = NativeImage.read(in)) {
            int w = img.getWidth(), full = img.getHeight();
            int h = material.sprite().contents().height();
            if (h <= 0 || full % h != 0 || w > 64 || h > 64) return null;
            int[] px = new int[w * full];
            for (int y = 0; y < full; y++) for (int x = 0; x < w; x++) px[y * w + x] = img.getPixel(x, y);
            String mcmeta = null;
            var meta = mc.getResourceManager().getResource(file.withSuffix(".mcmeta"));
            if (meta.isPresent()) try (InputStream m = meta.get().open()) { mcmeta = new String(m.readAllBytes()); }
            return new Image(w, h, full / h, px, mcmeta, handheld(stack));
        } catch (Exception e) {
            return null;
        }
    }

    /** Tools and weapons are held like a sword; anything else like a flat item. */
    private static boolean handheld(ItemStack s) {
        if (Customize.slot(s) != null) return false;
        String cat = Looks.itemId(s).isEmpty() ? "" : String.valueOf(Looks.categoryOf(Looks.itemId(s)));
        if (cat.matches(".*(SWORD|DRILL|PICKAXE|AXE|HOE|SPADE|WAND|GAUNTLET|DAGGER|SCYTHE).*")) return true;
        return s.is(ItemTags.SWORDS) || s.is(ItemTags.PICKAXES) || s.is(ItemTags.AXES) || s.is(ItemTags.SHOVELS)
                || s.is(ItemTags.HOES) || s.is(Items.PRISMARINE_SHARD) || s.is(Items.STICK) || s.is(Items.BLAZE_ROD);
    }

    /** A saved repaint, read back for editing; null when missing or not the same size as the sprite now. */
    static Image readSaved(String paint, Image like) {
        Path tex = root().resolve("assets").resolve(NS).resolve("textures/item/" + paint + ".png");
        if (!Files.exists(tex)) return null;
        try (InputStream in = Files.newInputStream(tex); NativeImage img = NativeImage.read(in)) {
            if (img.getWidth() != like.w || img.getHeight() != like.h * like.frames) return null;
            int[] px = new int[like.w * like.h * like.frames];
            for (int y = 0; y < img.getHeight(); y++) for (int x = 0; x < img.getWidth(); x++) px[y * like.w + x] = img.getPixel(x, y);
            return new Image(like.w, like.h, like.frames, px, like.mcmeta, like.handheld);
        } catch (Exception e) {
            return null;
        }
    }

    // ── saving ───────────────────────────────────────────────────────────────

    /** Writes the texture, its model and its item definition; the next reload draws them. */
    static boolean save(String paint, Image img) {
        Path assets = root().resolve("assets").resolve(NS);
        try {
            Path tex = assets.resolve("textures/item/" + paint + ".png");
            Files.createDirectories(tex.getParent());
            int full = img.h * img.frames;
            try (NativeImage out = new NativeImage(img.w, full, false)) {
                for (int y = 0; y < full; y++) for (int x = 0; x < img.w; x++) out.setPixel(x, y, img.argb[y * img.w + x]);
                out.writeToFile(tex);
            }
            Path meta = assets.resolve("textures/item/" + paint + ".png.mcmeta");
            if (img.mcmeta != null) Files.writeString(meta, img.mcmeta);
            else Files.deleteIfExists(meta);
            Path model = assets.resolve("models/item/" + paint + ".json");
            Files.createDirectories(model.getParent());
            Files.writeString(model, "{\"parent\":\"minecraft:item/" + (img.handheld ? "handheld" : "generated")
                    + "\",\"textures\":{\"layer0\":\"" + NS + ":item/" + paint + "\"}}");
            Path item = assets.resolve("items/" + paint + ".json");
            Files.createDirectories(item.getParent());
            Files.writeString(item, "{\"model\":{\"type\":\"minecraft:model\",\"model\":\"" + NS + ":item/" + paint + "\"}}");
            return true;
        } catch (Exception e) {
            System.err.println("[Endsight] paint not saved: " + e);
            return false;
        }
    }

    static void delete(String paint) {
        Path assets = root().resolve("assets").resolve(NS);
        for (String f : new String[]{"textures/item/" + paint + ".png", "textures/item/" + paint + ".png.mcmeta",
                "models/item/" + paint + ".json", "items/" + paint + ".json"}) {
            try { Files.deleteIfExists(assets.resolve(f)); } catch (Exception ignored) { }
        }
    }

    /** Whether the saved files for this paint are in the loaded resources yet (they are after a reload). */
    static boolean loaded(String paint) {
        return Minecraft.getInstance().getResourceManager()
                .getResource(Identifier.fromNamespaceAndPath(NS, "items/" + paint + ".json")).isPresent();
    }
}
