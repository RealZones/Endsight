package com.endsight.ui;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.resources.Identifier;
import net.minecraft.sounds.SoundEvents;

/** Small accents shared by the menu and the tracker overlays. */
public final class Starlight {
    private Starlight() { }
    public static boolean motion = true, sound = true, home = true;
    public static final int GOLD = 0xFFFFD487;
    private static long lastNote;
    private static int motionEpoch;
    private static long resetAt;

    /** Cancel transitions and short-lived accents even when the menu is off screen. */
    static void resetMotion() {
        motionEpoch++;
        resetAt = System.currentTimeMillis();
    }

    static int motionEpoch() { return motionEpoch; }

    public static void setMotion(boolean enabled) {
        if (motion == enabled) return;
        motion = enabled;
        resetMotion();
    }

    /** Quiet upward intervals distinguish each pickup from the final cast prompt. */
    public static void collected(int stage) {
        if (!sound || !com.endsight.hud.Alerts.canPlaySound()) return;
        Minecraft.getInstance().getSoundManager().play(SimpleSoundInstance.forUI(
                SoundEvents.AMETHYST_BLOCK_CHIME, stage == 1 ? .84f : stage == 2 ? 1f : 1.26f, .16f));
    }

    public static void chime(boolean open, boolean positive) {
        long now = System.nanoTime();
        if (!sound || !com.endsight.hud.Alerts.canPlaySound() || com.endsight.hud.Alert.active()
                || now - lastNote < 95_000_000L) return;
        lastNote = now;
        Minecraft.getInstance().getSoundManager().play(SimpleSoundInstance.forUI(
                open ? SoundEvents.AMETHYST_BLOCK_RESONATE : SoundEvents.AMETHYST_BLOCK_CHIME,
                open ? .84f : positive ? 1.44f : 1.12f, open ? .115f : .132f));
    }

    public static void star(GuiGraphicsExtractor g, int x, int y, int r, int color) {
        if (r > 1) {
            Draw.rect(g, x-r, y, 2*r+1, 1, Draw.alpha(color, .64f));
            Draw.rect(g, x, y-r, 1, 2*r+1, Draw.alpha(color, .64f));
            if (r > 3) Draw.rect(g, x-1, y-1, 3, 3, color);
        }
        Draw.rect(g, x, y, 1, 1, color);
    }

    private static final Identifier LOGO = Identifier.fromNamespaceAndPath("endsight", "textures/gui/logo.png");
    private static final int LOGO_SIZE = 24, LOGO_CELL = 96;
    /** How far the pupil goes: less up and down, because the slit already fills most of the iris. */
    private static final float LOOK_X = 2.6f, LOOK_Y = 1.3f, LOOK_EASE = 46f, LOOK_SPEED = 9f;
    /** One gaze for the whole menu, so it does not jump back to the middle on the next screen. */
    private static final Anim lookX = new Anim(0), lookY = new Anim(0);

    /**
     * The Endsight eye, centred on x, y. The texture is six white masks side by side, each tinted
     * here, so the logo follows the palette and needs no copy per theme. A cell is four texels to
     * the GUI pixel: drawn from rects it could only use whole GUI pixels, which is every second
     * pixel of the screen at GUI scale 2, and the outline came out ragged.
     *
     * The pupil turns toward the mouse. Its reach levels off with distance, so it moves most while
     * the mouse is near and never leaves the iris, and it eases there rather than tracking the
     * hand exactly: locked to the mouse it looked like a cursor, not an eye. The glint is a
     * reflection, so it stays where it is, and that is what makes the rest read as turning.
     */
    static void eye(GuiGraphicsExtractor g, int x, int y, int mouseX, int mouseY) {
        float dx = mouseX - x, dy = mouseY - y;
        float reach = motion ? 1f / ((float) Math.sqrt(dx * dx + dy * dy) + LOOK_EASE) : 0f;
        float atX = lookX.to(dx * reach, LOOK_SPEED) * LOOK_X, atY = lookY.to(dy * reach, LOOK_SPEED) * LOOK_Y;
        int accent = Theme.accent(), dark = Draw.lerp(Theme.bg(), 0xFF000000, .45f);
        layer(g, x, y, 0, dark);
        layer(g, x, y, 1, Draw.lerp(Theme.muted(), accent, .18f));
        layer(g, x, y, 2, accent);
        g.pose().pushMatrix();
        // The bright flecks sit deeper than the pupil, so they travel a little less.
        g.pose().translate(atX * .7f, atY * .7f);
        layer(g, x, y, 3, Draw.lerp(accent, 0xFFFFFFFF, .5f));
        g.pose().translate(atX * .3f, atY * .3f);
        layer(g, x, y, 4, dark);
        g.pose().popMatrix();
        layer(g, x, y, 5, 0xFFFFFFFF);
    }

    private static void layer(GuiGraphicsExtractor g, int x, int y, int cell, int color) {
        g.blit(RenderPipelines.GUI_TEXTURED, LOGO, x - LOGO_SIZE / 2, y - LOGO_SIZE / 2, (float) cell * LOGO_CELL, 0f,
                LOGO_SIZE, LOGO_SIZE, LOGO_CELL, LOGO_CELL, LOGO_CELL * 6, LOGO_CELL, color);
    }

    // Cardinal rays reach 16 px, diagonals 11 px. Keep trig out of the draw loop.
    private static final float DIAGONAL = 11f * .70710678f;
    private static final float[] RAY_X = {16, DIAGONAL, 0, -DIAGONAL, -16, -DIAGONAL, 0, DIAGONAL};
    private static final float[] RAY_Y = {0, DIAGONAL, 16, DIAGONAL, 0, -DIAGONAL, -16, -DIAGONAL};
    private static final int BURST_MS = 420;

    public static void burst(GuiGraphicsExtractor g, int x, int y, long ageMs, int color) {
        if (!motion || ageMs < 0 || ageMs >= BURST_MS || com.endsight.hud.Alert.active()) return;
        // Callers measure age from the event. A palette change must not restart it.
        if (System.currentTimeMillis() - ageMs <= resetAt) return;
        float t = (float)ageMs / BURST_MS, u = 1 - t, travel = 1 - u*u*u;
        int tint = Draw.alpha(color, u);
        for (int i = 0; i < RAY_X.length; i++) {
            Draw.rect(g, x + (int)(RAY_X[i]*travel), y + (int)(RAY_Y[i]*travel + 4*t*t), 1, 1, tint);
        }
    }
}
