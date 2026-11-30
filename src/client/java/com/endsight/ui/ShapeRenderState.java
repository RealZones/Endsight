package com.endsight.ui;

import com.mojang.blaze3d.pipeline.RenderPipeline;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.navigation.ScreenRectangle;
import net.minecraft.client.gui.render.TextureSetup;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.client.renderer.state.gui.GuiElementRenderState;
import org.joml.Matrix3x2f;
import org.joml.Matrix3x2fc;

/** The mod's shapes, each submitted as one GUI element instead of a fill per strip. */
record ShapeRenderState(Kind kind, Matrix3x2fc pose, int x, int y, int w, int h, int radius,
                        int corners, int colour, ScreenRectangle scissorArea, ScreenRectangle bounds)
        implements GuiElementRenderState {
    enum Kind { ROUNDED, RING, FRAME, CORNERS, BADGE }

    static void submit(GuiGraphicsExtractor g, Kind kind, int x, int y, int w, int h,
                       int radius, int corners, int colour) {
        if (w <= 0 || h <= 0 || colour >>> 24 == 0) return;
        Matrix3x2f pose = new Matrix3x2f(g.pose());
        ScreenRectangle scissor = g.scissorStack.peek();
        ScreenRectangle bounds = new ScreenRectangle(x, y, w, h).transformMaxBounds(pose);
        if (scissor != null) bounds = bounds.intersection(scissor);
        // Conservative whole-shape bounds preserve painter order, including the
        // empty middle of rings. The vertices/alpha and vanilla GUI pipeline are unchanged.
        g.guiRenderState.addGuiElement(new ShapeRenderState(kind, pose, x, y, w, h,
                radius, corners, colour, scissor, bounds));
    }

    @Override public RenderPipeline pipeline() { return RenderPipelines.GUI; }
    @Override public TextureSetup textureSetup() { return TextureSetup.noTexture(); }

    @Override public void buildVertices(VertexConsumer out) {
        switch (kind) {
            case ROUNDED -> {
                // Body as three rectangles, corners as true quarter circles. The old corners
                // were one band per GUI unit, which at GUI scale 2 stepped two pixels at a time
                // and read as a broken edge; a curve with a one-pixel fade on its rim is smooth.
                int r = radius;
                rect(out, x + r, y, w - 2 * r, h);
                rect(out, x, y + r, r, h - 2 * r);
                rect(out, x + w - r, y + r, r, h - 2 * r);
                corner(out, x + r, y + r, r, Math.PI, (corners & 1) != 0, x, y);
                corner(out, x + w - r, y + r, r, Math.PI * 1.5, (corners & 2) != 0, x + w - r, y);
                corner(out, x + r, y + h - r, r, Math.PI * .5, (corners & 4) != 0, x, y + h - r);
                corner(out, x + w - r, y + h - r, r, 0, (corners & 8) != 0, x + w - r, y + h - r);
            }
            case RING -> {
                int r = radius;
                rect(out, x + r, y, w - 2 * r, 1);
                rect(out, x + r, y + h - 1, w - 2 * r, 1);
                rect(out, x, y + r, 1, h - 2 * r);
                rect(out, x + w - 1, y + r, 1, h - 2 * r);
                arc(out, x + r, y + r, r, Math.PI);
                arc(out, x + w - r, y + r, r, Math.PI * 1.5);
                arc(out, x + r, y + h - r, r, Math.PI * .5);
                arc(out, x + w - r, y + h - r, r, 0);
            }
            case FRAME -> {
                rect(out, x + 1, y, w - 2, 1);
                rect(out, x + 1, y + h - 1, w - 2, 1);
                rect(out, x, y + 1, 1, h - 2);
                rect(out, x + w - 1, y + 1, 1, h - 2);
            }
            case CORNERS -> {
                rect(out, x + 1, y, radius, 1);
                rect(out, x, y + 1, 1, radius);
                rect(out, x + w - 1 - radius, y, radius, 1);
                rect(out, x + w - 1, y + 1, 1, radius);
                rect(out, x + 1, y + h - 1, radius, 1);
                rect(out, x, y + h - 1 - radius, 1, radius);
                rect(out, x + w - 1 - radius, y + h - 1, radius, 1);
                rect(out, x + w - 1, y + h - 1 - radius, 1, radius);
            }
            case BADGE -> {
                rect(out, x + 4, y, w - 8, 2);
                rect(out, x + 2, y + 2, w - 4, 2);
                rect(out, x, y + 4, w, h - 8);
                rect(out, x + 2, y + h - 4, w - 4, 2);
                rect(out, x + 4, y + h - 2, w - 8, 2);
            }
        }
    }

    /** One screen pixel in GUI units, so the soft rim is a pixel wide at any GUI scale. */
    private float pixel() {
        // No game (the geometry checks run without one): treat it as GUI scale 2, the common case.
        var mc = net.minecraft.client.Minecraft.getInstance();
        int scale = mc == null || mc.getWindow() == null ? 2 : Math.max(1, (int) mc.getWindow().getGuiScale());
        return 1f / scale;
    }

    private int segments(int r) {
        return Math.max(4, Math.min(48, Math.round(r * 2f / pixel() * .35f)));
    }

    /**
     * A filled quarter circle around (cx, cy), starting at angle a0 and turning a quarter.
     * Solid to a pixel short of the radius, then fading to clear over the last pixel: the
     * fade is what makes the edge read as smooth rather than stepped. A corner that is
     * not rounded (a clipped card's cut edge) is a plain square.
     */
    private void corner(VertexConsumer out, int cx, int cy, int r, double a0, boolean round, int sqx, int sqy) {
        if (r <= 0) return;
        if (!round) {
            rect(out, sqx, sqy, r, r);
            return;
        }
        float f = Math.min(pixel(), r), inner = r - f;
        int clear = colour & 0x00FFFFFF, n = segments(r);
        for (int i = 0; i < n; i++) {
            double t0 = a0 + Math.PI / 2 * i / n, t1 = a0 + Math.PI / 2 * (i + 1) / n;
            float c0 = (float) Math.cos(t0), s0 = (float) Math.sin(t0), c1 = (float) Math.cos(t1), s1 = (float) Math.sin(t1);
            // The solid wedge, as a quad with two corners on the centre.
            quad(out, cx, cy, colour, cx + c0 * inner, cy + s0 * inner, colour,
                    cx + c1 * inner, cy + s1 * inner, colour, cx, cy, colour);
            // The rim: full colour inside, clear outside.
            quad(out, cx + c0 * inner, cy + s0 * inner, colour, cx + c0 * r, cy + s0 * r, clear,
                    cx + c1 * r, cy + s1 * r, clear, cx + c1 * inner, cy + s1 * inner, colour);
        }
    }

    /** A ring's quarter: a one-unit band at the radius, soft on both of its edges. */
    private void arc(VertexConsumer out, int cx, int cy, int r, double a0) {
        if (r <= 0) return;
        float f = Math.min(pixel(), .5f);
        float outer = r, inner = Math.max(0, r - 1);
        int clear = colour & 0x00FFFFFF, n = segments(r);
        for (int i = 0; i < n; i++) {
            double t0 = a0 + Math.PI / 2 * i / n, t1 = a0 + Math.PI / 2 * (i + 1) / n;
            float c0 = (float) Math.cos(t0), s0 = (float) Math.sin(t0), c1 = (float) Math.cos(t1), s1 = (float) Math.sin(t1);
            float[] radii = {inner, inner + f, outer - f, outer};
            int[] cols = {inner == 0 ? colour : clear, colour, colour, clear};
            for (int k = 0; k < 3; k++) {
                quad(out, cx + c0 * radii[k], cy + s0 * radii[k], cols[k],
                        cx + c0 * radii[k + 1], cy + s0 * radii[k + 1], cols[k + 1],
                        cx + c1 * radii[k + 1], cy + s1 * radii[k + 1], cols[k + 1],
                        cx + c1 * radii[k], cy + s1 * radii[k], cols[k]);
            }
        }
    }

    /**
     * A quad turned the same way round as rect()'s. The GUI pipeline culls back faces, so a
     * curve piece wound the other way is silently not drawn; a corner sweeping one way and
     * its mirror the other meant half of every shape's corners vanished.
     */
    private void quad(VertexConsumer out, float ax, float ay, int ac, float bx, float by, int bc,
                      float qx, float qy, int qc, float dx, float dy, int dc) {
        // rect() goes top-left, bottom-left, bottom-right, top-right: a negative turn on screen.
        float cross = (bx - ax) * (qy - ay) - (by - ay) * (qx - ax);
        if (cross == 0) cross = (qx - ax) * (dy - ay) - (qy - ay) * (dx - ax);
        if (cross > 0) {
            vertex(out, dx, dy, dc);
            vertex(out, qx, qy, qc);
            vertex(out, bx, by, bc);
            vertex(out, ax, ay, ac);
        } else {
            vertex(out, ax, ay, ac);
            vertex(out, bx, by, bc);
            vertex(out, qx, qy, qc);
            vertex(out, dx, dy, dc);
        }
    }

    private void vertex(VertexConsumer out, float px, float py, int c) {
        out.addVertexWith2DPose(pose, px, py).setColor(c);
    }

    private void rect(VertexConsumer out, int left, int top, int width, int height) {
        if (width <= 0 || height <= 0) return;
        // Match ColoredRectangleRenderState's winding and ARGB conversion exactly.
        out.addVertexWith2DPose(pose, left, top).setColor(colour);
        out.addVertexWith2DPose(pose, left, top + height).setColor(colour);
        out.addVertexWith2DPose(pose, left + width, top + height).setColor(colour);
        out.addVertexWith2DPose(pose, left + width, top).setColor(colour);
    }
}
