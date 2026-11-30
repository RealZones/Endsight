package com.endsight.visual;

import com.endsight.ui.Module;

import java.util.List;

/**
 * Removes the world's own fog - the thick purple haze the Rift sets. The work is in
 * {@code NoFogMixin}, which pushes the atmospheric fog past the render distance after
 * vanilla sets it up. Only the atmospheric environment is touched, so water, lava,
 * powder snow and blindness still fog as before: those tell you something.
 */
public final class NoFog {

    private NoFog() {
    }

    private static boolean enabled = false;

    public static boolean on() {
        return enabled && com.endsight.Servers.active();
    }

    public static Module module() {
        return new Module("visual.noFog", "No Fog",
                "Clears the haze in the Rift and other foggy areas.",
                "Visual",
                () -> enabled, v -> enabled = v,
                List.of());
    }
}
