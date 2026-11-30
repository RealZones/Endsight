package com.endsight.custom;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import org.joml.Matrix4f;

/**
 * Colours worn armour by height while its vertices are written, so a flow runs smoothly up
 * the set instead of stepping a piece at a time.
 *
 * Armour takes one tint per layer, so there is nothing to set per vertex from outside. But
 * every vertex passes through a VertexConsumer already in view space, and the model's own
 * origin and up axis are in the pose it was submitted with, so its height on the body is a
 * dot product. Model space has the neck at 0, the soles at 1.5 and the crown at -0.5, with
 * y pointing down.
 */
public final class FlowPaint implements VertexConsumer {

    /** The flow of the armour piece being submitted; copied onto its model submits. */
    public static Flow submitting;

    private final VertexConsumer out;
    private final Flow flow;
    private final long now = System.currentTimeMillis();
    private final float ox, oy, oz, ux, uy, uz;
    private float lx, ly, lz;

    public FlowPaint(VertexConsumer out, Flow flow, PoseStack.Pose pose) {
        this.out = out;
        this.flow = flow;
        Matrix4f m = pose.pose();
        ox = m.m30();
        oy = m.m31();
        oz = m.m32();
        float len = m.m10() * m.m10() + m.m11() * m.m11() + m.m12() * m.m12();
        if (len == 0) len = 1;
        ux = m.m10() / len;
        uy = m.m11() / len;
        uz = m.m12() / len;
    }

    private int colour(float x, float y, float z, int tint) {
        float down = (x - ox) * ux + (y - oy) * uy + (z - oz) * uz;
        int c = flow.at(now, Math.max(0, Math.min(1, (1.5f - down) / 2f)));
        return (tint & 0xFF000000) | (c & 0xFFFFFF);
    }

    @Override
    public void addVertex(float x, float y, float z, int colour, float u, float v, int overlay, int light, float nx, float ny, float nz) {
        out.addVertex(x, y, z, colour(x, y, z, colour), u, v, overlay, light, nx, ny, nz);
    }

    @Override
    public VertexConsumer addVertex(float x, float y, float z) {
        lx = x;
        ly = y;
        lz = z;
        out.addVertex(x, y, z);
        return this;
    }

    @Override
    public VertexConsumer setColor(int r, int g, int b, int a) {
        return setColor((a << 24) | (r << 16) | (g << 8) | b);
    }

    @Override
    public VertexConsumer setColor(int argb) {
        out.setColor(colour(lx, ly, lz, argb));
        return this;
    }

    @Override
    public VertexConsumer setUv(float u, float v) {
        out.setUv(u, v);
        return this;
    }

    @Override
    public VertexConsumer setUv1(int u, int v) {
        out.setUv1(u, v);
        return this;
    }

    @Override
    public VertexConsumer setUv2(int u, int v) {
        out.setUv2(u, v);
        return this;
    }

    @Override
    public VertexConsumer setNormal(float x, float y, float z) {
        out.setNormal(x, y, z);
        return this;
    }

    @Override
    public VertexConsumer setLineWidth(float w) {
        out.setLineWidth(w);
        return this;
    }
}
