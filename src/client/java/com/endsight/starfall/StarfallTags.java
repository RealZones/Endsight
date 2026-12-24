package com.endsight.starfall;

import com.endsight.ui.Draw;
import com.endsight.ui.Theme;
import com.endsight.ui.Starlight;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.Display;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.decoration.ArmorStand;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;
import org.joml.Vector4f;

import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;

/** Fixed screen size keeps the number legible over a distant star and out of the way up close. */
public final class StarfallTags {
    private StarfallTags() { }

    static boolean enabled = true;
    static double size = 100;
    private static final Map<Entity, StarfallSignals.Marker> labels = new IdentityHashMap<>();
    private static final List<Entity> instructions = new ArrayList<>();
    private static final Matrix4f projection = new Matrix4f();
    private static final Vector4f projected = new Vector4f();

    static void clear() {
        labels.clear();
        instructions.clear();
    }

    static void tick(Minecraft mc, boolean hunting) {
        if (!enabled || mc.level == null) { clear(); return; }
        // Scan at a lower rate between hunts, so joining with a star already out still works.
        if (!hunting && labels.isEmpty() && mc.player.tickCount % 5 != 0) return;
        clear();
        for (Entity e : mc.level.entitiesForRendering()) {
            Component text;
            if (e instanceof Display.TextDisplay display) text = display.getEntityData().get(Display.TextDisplay.DATA_TEXT_ID);
            else if (e instanceof ArmorStand stand) text = stand.getCustomName();
            else continue;
            if (text == null) continue;
            var marker = StarfallSignals.marker(text.getString());
            if (marker == StarfallSignals.INSTRUCTION) instructions.add(e);
            else if (marker != null) labels.put(e, marker);
        }
        for (Entity help : instructions) {
            if (labels.entrySet().stream().anyMatch(entry -> entry.getValue() != StarfallSignals.INSTRUCTION && paired(entry.getKey(), help)))
                labels.put(help, StarfallSignals.INSTRUCTION);
        }
    }

    private static boolean paired(Entity star, Entity help) {
        return Math.abs(star.getX() - help.getX()) < .2 && Math.abs(star.getZ() - help.getZ()) < .2
                && Math.abs(star.getY() - help.getY()) <= 1;
    }

    /** Suppress just the original world text while the replacement can be drawn. */
    public static boolean replace(Entity e) {
        if (labels.isEmpty() || !enabled || !labels.containsKey(e)) return false;
        Minecraft mc = Minecraft.getInstance();
        return e.level() == mc.level && StarfallTracker.inWorld(mc);
    }

    static void draw(GuiGraphicsExtractor g, Minecraft mc, float partial) {
        if (!enabled || labels.isEmpty()) return;
        var camera = mc.gameRenderer.getMainCamera();
        camera.getViewRotationProjectionMatrix(projection);
        Vec3 eye = mc.player.getEyePosition(partial);
        int w = g.guiWidth(), h = g.guiHeight();
        long now = System.currentTimeMillis();
        for (var entry : labels.entrySet()) {
            Entity e = entry.getKey();
            var star = entry.getValue();
            if (star == StarfallSignals.INSTRUCTION || e.isRemoved() || e.level() != mc.level) continue;
            // A stand carries its text above its head, a display starts at the text itself.
            Vec3 anchor = e.getPosition(partial).add(0, e instanceof ArmorStand ? e.getBbHeight() + .5 : .1, 0);
            // Use the space vacated by the instruction line. Leaving a full block of
            // air under the pointer puts the number above the viewport at close range.
            Vec3 rel = anchor.add(0, -.45, 0).subtract(camera.position());
            projection.transform(projected.set((float)rel.x, (float)rel.y, (float)rel.z, 1));
            if (projected.w <= .05f || Math.abs(projected.x) > projected.w || Math.abs(projected.y) > projected.w) continue;
            float x = (1 + projected.x / projected.w) * w * .5f;
            float y = (1 - projected.y / projected.w) * h * .5f;
            drawTag(g, mc.font, x, y, star, eye.distanceTo(anchor),
                    star.number() == highlight(StarfallTracker.ledger, now, star.size()));
        }
    }

    static String range(double distance) {
        long tenths = Math.round(distance * 10);
        return tenths >= 100 ? Math.round(distance) + "m" : tenths / 10 + "." + tenths % 10 + "m";
    }

    static int highlight(StarfallLedger ledger, long now, int size) {
        // Keep the final marker distinctive when joining a hunt without a progress message.
        if (ledger.length == 0 || !ledger.recent(now)) return size;
        return ledger.stage < ledger.length ? ledger.stage + 1 : 0;
    }

    private static void drawTag(GuiGraphicsExtractor g, Font font, float x, float y, StarfallSignals.Marker star,
                                double distance, boolean target) {
        int w = g.guiWidth(), h = g.guiHeight();
        float scale = (float)size / 100;
        int half = Math.round(19 * scale);
        x = Math.clamp(x, half + 1, w - half - 1);
        // Keep the reticle clear when the trail leads straight through the name.
        y -= 4 * scale;
        if (Math.abs(x - w * .5f) < half + 7 && y > h * .5f - 10 && y < h * .5f + 45 * scale + 8)
            y = h * .5f - 10;
        y = Math.clamp(y, 43 * scale, h - 1);
        var pose = g.pose();
        pose.pushMatrix();
        pose.translate((float)Math.round(x), (float)Math.round(y));
        pose.scale(scale, scale);
        int accent = target ? 0xFFFFCA5C : Draw.lerp(Theme.accent(), Theme.text(), .4f);
        if (target && Starlight.motion) {
            // Only the next marker gets a halo. Its centre and text never bob away from the block.
            float pulse = (float)(.5 + .5 * Math.cos((System.currentTimeMillis()%1600) * .003927));
            Draw.roundedRing(g,-21,-44,42,42,6,Draw.alpha(accent,.08f+.22f*pulse));
            int lift=(int)(pulse*4);
            Starlight.star(g, -22, -32-lift, 2, Starlight.GOLD);
            Starlight.star(g, 22, -14+lift, 2, Starlight.GOLD);
        }
        Draw.roundedRect(g, -19, -42, 38, 38, 5, Draw.alpha(Theme.bg(), .88f));
        Draw.roundedRing(g, -19, -42, 38, 38, 5, Draw.alpha(accent, target ? .90f : .52f));
        // One pip a star, in the same 28 pixels however many the pick calls.
        int size = star.size(), gap = size <= 8 ? 2 : 1, pip = Math.max(1, (28 - gap * (size - 1)) / size);
        int first = -(size * (pip + gap) - gap) / 2;
        for (int i = 0; i < size; i++)
            Draw.rect(g, first + (pip + gap) * i, -38, pip, 2, i < star.number() ? accent : Draw.alpha(Theme.text(), .22f));
        pose.pushMatrix();
        pose.translate(0, -33f);
        pose.scale(2f, 2f);
        Draw.textCentered(g, font, "§l" + star.number(), 0, 0, target ? accent : 0xFFFFFFFF);
        pose.popMatrix();
        Draw.textCentered(g, font, range(distance), 0, -15, Draw.lerp(Theme.text(), 0xFFFFFFFF, .45f));
        for (int row = 0; row < 4; row++) Draw.rect(g, row - 3, -4 + row, 7 - row * 2, 1, accent);
        pose.popMatrix();
    }

    static void drawCast(GuiGraphicsExtractor g, Font font) {
        int cx = g.guiWidth() / 2, cy = g.guiHeight() / 2 - 46;
        String title = "§lCAST NOW";
        int half = font.width(title) + 21;
        int mint = 0xFF77FFD0;
        long age = StarfallTracker.signals.age(System.currentTimeMillis());
        if (Starlight.motion && age >= 0 && age < 420) {
            float t = Math.min(1,age/180f);
            float u = (1-t)*(1-t);
            cy -= (int)(5*u);
            mint = Draw.lerp(Starlight.GOLD, mint, 1-u);
            Starlight.burst(g, cx-half, cy, age, mint);
            Starlight.burst(g, cx+half, cy, age, mint);
        }
        Draw.roundedRect(g, cx - half, cy - 15, 2 * half, 30, 7, Draw.alpha(Theme.bg(), .9f));
        Draw.roundedRing(g, cx - half, cy - 15, 2 * half, 30, 7, Draw.alpha(mint, .65f));
        StarfallHud.star(g, cx - half + 11, cy, 5, mint);
        StarfallHud.star(g, cx + half - 11, cy, 5, mint);
        var pose = g.pose();
        pose.pushMatrix();
        pose.translate((float)cx, (float)cy - 8);
        pose.scale(2f, 2f);
        Draw.textCentered(g, font, title, 0, 0, mint);
        pose.popMatrix();
    }
}
