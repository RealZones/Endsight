package com.endsight.visual;

import net.minecraft.client.Minecraft;
import net.minecraft.world.phys.Vec3;

/**
 * Where every world tracer starts: the crosshair.
 *
 * A point straight ahead of the camera, on its look vector, projects to the exact centre
 * of the screen at any distance, so a line from it reads as coming out of the crosshair.
 * The tracers used to start 0.45 below that, which read as rising from your body; Fear
 * wanted them from the cursor instead. The step only has to clear the near plane (0.05);
 * half a block keeps thick lines from fanning out right at the lens.
 */
public final class Tracer {

    private static final double STEP = 0.5;

    private Tracer() {
    }

    public static Vec3 from(Minecraft mc) {
        var cam = mc.gameRenderer.getMainCamera();
        var f = cam.forwardVector();
        return cam.position().add(f.x() * STEP, f.y() * STEP, f.z() * STEP);
    }
}
