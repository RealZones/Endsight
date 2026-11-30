package com.endsight.qol;

import net.minecraft.client.Minecraft;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import java.util.List;
import java.util.function.Supplier;

/**
 * Each drop scene's sound, laid on its beats: a build-up while the scene gathers, then a hit
 * when the item lands. Fear asked for a different sound per scene, matched to the animation
 * ("like an end zoom" into the handle landing). All vanilla sounds, played as UI sounds so
 * they are the same loudness wherever you stand.
 *
 * Cues are looked up through suppliers, not stored as sounds: naming SoundEvents when this
 * class loads would touch the sound registry, and the plain unit checks load the drop classes
 * without a game.
 */
final class DropSceneSound {
    private DropSceneSound() { }

    private record Cue(int at, Supplier<SoundEvent> sound, float pitch, float volume) { }

    private static List<Cue> cues(DropScene.Kind kind) {
        return switch (kind) {
            // Necron's seal: the Warden's charge rises as the rings close, the rings lock with a
            // beacon click, and the landing is a sonic boom with an anvil under it.
            case NECRON -> List.of(
                    new Cue(0, () -> SoundEvents.WARDEN_SONIC_CHARGE, 1.15f, .7f),
                    new Cue(180, () -> SoundEvents.BEACON_POWER_SELECT, .6f, .6f),
                    new Cue(950, () -> SoundEvents.RESPAWN_ANCHOR_CHARGE, .8f, .7f),
                    new Cue(1_250, () -> SoundEvents.WARDEN_SONIC_BOOM, 1.1f, .55f),
                    new Cue(1_250, () -> SoundEvents.ANVIL_LAND, .5f, .45f),
                    new Cue(1_330, () -> SoundEvents.WITHER_SHOOT, .7f, .35f));
            // Phoenix: a fire charge catches, the ring roars round, a rush builds, and the
            // landing is the totem's own sound with a blaze burst.
            case PHOENIX -> List.of(
                    new Cue(0, () -> SoundEvents.FIRECHARGE_USE, .8f, .6f),
                    new Cue(500, () -> SoundEvents.BLAZE_BURN, .9f, .7f),
                    new Cue(850, () -> SoundEvents.TRIDENT_RIPTIDE_3.value(), 1.3f, .5f),
                    new Cue(1_300, () -> SoundEvents.TOTEM_USE, 1.15f, .6f),
                    new Cue(1_300, () -> SoundEvents.BLAZE_SHOOT, .8f, .5f),
                    new Cue(1_600, () -> SoundEvents.FIRE_AMBIENT, 1.1f, .8f));
            // Golden Egg: a chime as it lands, a crack with every wobble, rising, then it shatters
            // into a level-up and a bright chime.
            case EGG -> List.of(
                    new Cue(250, () -> SoundEvents.AMETHYST_BLOCK_CHIME, 1.0f, 1f),
                    new Cue(950, () -> SoundEvents.TURTLE_EGG_CRACK, 1.0f, .7f),
                    new Cue(1_150, () -> SoundEvents.TURTLE_EGG_CRACK, 1.15f, .8f),
                    new Cue(1_300, () -> SoundEvents.TURTLE_EGG_CRACK, 1.3f, .9f),
                    new Cue(1_420, () -> SoundEvents.TURTLE_EGG_CRACK, 1.45f, 1f),
                    new Cue(1_500, () -> SoundEvents.AMETHYST_CLUSTER_BREAK, 1.2f, 1f),
                    new Cue(1_500, () -> SoundEvents.PLAYER_LEVELUP, 1.4f, .55f),
                    new Cue(1_560, () -> SoundEvents.NOTE_BLOCK_CHIME.value(), 1.5f, .7f));
            // Void Core: a portal's hum swells while everything is pulled in, an eye launches,
            // and the core opens with the end portal's boom, softened.
            case VOID -> List.of(
                    new Cue(0, () -> SoundEvents.PORTAL_TRIGGER, 1.4f, .35f),
                    new Cue(950, () -> SoundEvents.ENDER_EYE_LAUNCH, .7f, .8f),
                    new Cue(1_200, () -> SoundEvents.END_PORTAL_SPAWN, 1.25f, .3f),
                    new Cue(1_200, () -> SoundEvents.ENDERMAN_TELEPORT, .6f, .6f),
                    new Cue(1_320, () -> SoundEvents.BEACON_ACTIVATE, 1.3f, .6f));
        };
    }

    /** Play every cue that falls between the last frame and this one. */
    static void play(DropScene.Kind kind, long from, long to) {
        if (to <= from) return;
        var sounds = Minecraft.getInstance().getSoundManager();
        for (Cue c : cues(kind)) {
            if (c.at() > from && c.at() <= to)
                sounds.play(SimpleSoundInstance.forUI(c.sound().get(), c.pitch(), c.volume()));
        }
    }
}
