package com.endsight.qol;

import com.mojang.blaze3d.platform.Lighting;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.navigation.ScreenRectangle;
import net.minecraft.client.gui.render.pip.PictureInPictureRenderer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.item.ItemStackRenderState;
import net.minecraft.client.renderer.state.gui.pip.PictureInPictureRenderState;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;

/**
 * A drop scene's item as a real 3D model, turned on any axis.
 *
 * GUI items are drawn from a fixed angle, so the first scenes could only fake the totem's
 * spin by squeezing a flat picture of the item. Fear pointed out that vanilla's pop-up shows
 * the item in 3D, the egg turning as a block, and wanted that back. Vanilla's own pop-up draws
 * in the world pass, under the HUD, so the scene's dim and light would cover it. This draws the
 * model into its own small texture the way the inventory draws the player, then places that
 * texture in the GUI at the scene's layer, between the effects behind it and those in front.
 */
final class SceneItem {
    private SceneItem() { }

    /**
     * A head's model faces away in this display view, so heads get a half turn. Checked by
     * rendering the Phoenix head at each quarter turn: its eyes are on its sides, so a side
     * view looks like a face; the face proper (crest and beak) is the half turn.
     */
    private static final float HEAD_TURN = (float) Math.PI;

    /** What one frame of the item needs: its model, its angles, and the box it is drawn in. */
    record State(ItemStackRenderState item, float yaw, float pitch, float roll,
                 int x0, int y0, int x1, int y1, float scale, ScreenRectangle bounds) implements PictureInPictureRenderState {
        @Override public ScreenRectangle scissorArea() { return null; }
    }

    /** Queue the item centred on (cx, cy), size GUI pixels across, at the given angles in radians. */
    static void draw(net.minecraft.client.gui.GuiGraphicsExtractor g, ItemStack stack, float cx, float cy, float size,
                     float yaw, float pitch, float roll) {
        Minecraft mc = Minecraft.getInstance();
        if (stack.getItem() instanceof net.minecraft.world.item.BlockItem block
                && block.getBlock() instanceof net.minecraft.world.level.block.AbstractSkullBlock) yaw += HEAD_TURN;
        ItemStackRenderState model = new ItemStackRenderState();
        mc.getItemModelResolver().updateForTopItem(model, stack, ItemDisplayContext.FIXED, mc.level, mc.player, 0);
        // Room for the model as it turns and tilts: a block's diagonal is about 1.5 of its side,
        // and a long item like the handle reaches past that. At 0.85 the handle was cut off.
        int half = Math.round(size * 1.2f);
        // Nothing to draw, and a 0 by 0 render target crashes the game ("mipLevels must be at
        // most 0"): Warden Core's shrieker starts at size 0 on its first frame and took the
        // test client down.
        if (half < 1) return;
        int x0 = Math.round(cx) - half, y0 = Math.round(cy) - half, x1 = Math.round(cx) + half, y1 = Math.round(cy) + half;
        // The item's display view draws models at half size, so twice the pixels per unit
        // makes the item the asked-for size across.
        g.guiRenderState.addPicturesInPictureState(new State(model, yaw, pitch, roll, x0, y0, x1, y1, size * 2f,
                PictureInPictureRenderState.getBounds(x0, y0, x1, y1, null)));
    }

    static final class Renderer extends PictureInPictureRenderer<State> {
        Renderer(MultiBufferSource.BufferSource buffers) { super(buffers); }

        @Override public Class<State> getRenderStateClass() { return State.class; }

        @Override protected void renderToTexture(State state, PoseStack pose) {
            // Same set-up as vanilla's oversized items: flip into screen orientation, then the
            // same 3D item lighting the totem pop-up uses, so the model shades as it turns.
            pose.scale(1f, -1f, -1f);
            pose.mulPose(Axis.YP.rotation(state.yaw()));
            pose.mulPose(Axis.XP.rotation(state.pitch()));
            pose.mulPose(Axis.ZP.rotation(state.roll()));
            Minecraft mc = Minecraft.getInstance();
            mc.gameRenderer.getLighting().setupFor(Lighting.Entry.ITEMS_3D);
            var features = mc.gameRenderer.getFeatureRenderDispatcher();
            state.item().submit(pose, features.getSubmitNodeStorage(), 0xF000F0, OverlayTexture.NO_OVERLAY, 0);
            features.renderAllFeatures();
        }

        /** Centred, as vanilla's oversized items are; the default stands the model on the bottom edge, for entities. */
        @Override protected float getTranslateY(int height, int guiScale) { return height / 2f; }

        @Override protected String getTextureLabel() { return "endsight_scene_item"; }
    }
}
