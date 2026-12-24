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

    /** cut, when not 0, is the moment the sound is stopped dead, wherever it has got to. */
    private record Cue(int at, Supplier<SoundEvent> sound, float pitch, float volume, int cut) {
        Cue(int at, Supplier<SoundEvent> sound, float pitch, float volume) { this(at, sound, pitch, volume, 0); }
    }

    /** Sounds still playing that have a cut coming. */
    private record Playing(SimpleSoundInstance sound, int cut) { }
    private static final java.util.ArrayList<Playing> CUTS = new java.util.ArrayList<>();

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
            // The last contacts accelerate, then go silent. The shock lands ahead of the
            // bright chime, with the heart's two slower beats audible in the hold.
            case WARDEN -> List.of(
                    new Cue(DropScene.WARDEN_FIRST, () -> SoundEvents.WARDEN_HEARTBEAT, .83f, .54f, DropScene.WARDEN_SECOND),
                    new Cue(DropScene.WARDEN_SECOND, () -> SoundEvents.WARDEN_HEARTBEAT, .96f, .59f, DropScene.WARDEN_THIRD),
                    new Cue(DropScene.WARDEN_THIRD, () -> SoundEvents.WARDEN_HEARTBEAT, 1.04f, .64f, DropScene.WARDEN_FOURTH),
                    new Cue(DropScene.WARDEN_FOURTH, () -> SoundEvents.WARDEN_HEARTBEAT, 1.15f, .70f, DropScene.WARDEN_FIFTH),
                    new Cue(DropScene.WARDEN_FIFTH, () -> SoundEvents.WARDEN_HEARTBEAT, 1.26f, .76f, DropScene.WARDEN_LAST),
                    new Cue(DropScene.WARDEN_LAST, () -> SoundEvents.WARDEN_HEARTBEAT, 1.38f, .84f, DropScene.WARDEN_FLAT),
                    new Cue(DropScene.WARDEN_FLAT, () -> SoundEvents.NOTE_BLOCK_BIT.value(), 1.45f, .56f, DropScene.WARDEN_SILENCE),
                    new Cue(DropScene.WARDEN_HIT, () -> SoundEvents.LIGHTNING_BOLT_IMPACT, .86f, .55f),
                    new Cue(DropScene.WARDEN_HIT, () -> SoundEvents.GENERIC_EXPLODE.value(), .67f, .49f),
                    new Cue(DropScene.WARDEN_HIT + DropScene.WARDEN_CATCH - 60,
                            () -> SoundEvents.AMETHYST_BLOCK_CHIME, 1.37f, .64f),
                    new Cue(DropScene.WARDEN_HIT + DropScene.WARDEN_CATCH,
                            () -> SoundEvents.PLAYER_LEVELUP, 1.2f, .61f),
                    new Cue(DropScene.WARDEN_HIT + DropScene.HEART_PERIOD, () -> SoundEvents.WARDEN_HEARTBEAT, .83f, .44f),
                    new Cue(DropScene.WARDEN_HIT + 2 * DropScene.HEART_PERIOD, () -> SoundEvents.WARDEN_HEARTBEAT, .83f, .34f));
            // Judgement Core: an enderman's. Its stare as the eyes open, cut dead at the first
            // teleport; a teleport for every blink, quicker and higher each time; the stare and a
            // scream as the eyes come back huge, both cut dead at the blackout. Then nothing, and
            // the hit: a deep teleport, an eye seating in an End portal frame, a blast, a bright
            // shimmer and a crack, all on one frame, and a chorus-fruit blink after.
            case JUDGEMENT -> List.of(
                    new Cue(0, () -> SoundEvents.ENDERMAN_AMBIENT, .6f, .5f),
                    new Cue(250, () -> SoundEvents.ENDERMAN_STARE, 1f, .55f, 650),
                    new Cue(650, () -> SoundEvents.ENDERMAN_TELEPORT, 1f, .6f),
                    new Cue(900, () -> SoundEvents.ENDERMAN_TELEPORT, 1.08f, .65f),
                    new Cue(1_100, () -> SoundEvents.ENDERMAN_TELEPORT, 1.16f, .7f),
                    new Cue(1_260, () -> SoundEvents.ENDERMAN_TELEPORT, 1.24f, .75f),
                    new Cue(1_390, () -> SoundEvents.ENDERMAN_TELEPORT, 1.32f, .8f),
                    new Cue(1_490, () -> SoundEvents.ENDERMAN_TELEPORT, 1.4f, .85f),
                    new Cue(1_570, () -> SoundEvents.ENDERMAN_TELEPORT, 1.5f, .9f),
                    new Cue(DropScene.STARE, () -> SoundEvents.ENDERMAN_STARE, .8f, .7f, DropScene.BLACKOUT),
                    new Cue(DropScene.STARE, () -> SoundEvents.ENDERMAN_SCREAM, 1f, .55f, DropScene.BLACKOUT),
                    new Cue(1_900, () -> SoundEvents.ENDERMAN_TELEPORT, .5f, 1f),
                    new Cue(1_900, () -> SoundEvents.END_PORTAL_FRAME_FILL, .8f, 1f),
                    new Cue(1_900, () -> SoundEvents.GENERIC_EXPLODE.value(), .75f, .45f),
                    new Cue(1_900, () -> SoundEvents.BEACON_POWER_SELECT, 1.4f, .55f),
                    new Cue(1_900, () -> SoundEvents.TRIDENT_THUNDER.value(), 1.6f, .3f),
                    new Cue(2_150, () -> SoundEvents.CHORUS_FRUIT_TELEPORT, 1.2f, .35f));
            // Warden Core: the shrieker's warning. A short scream for every level, higher each
            // time, with the Warden's own warning sound for that level under it (close, closer,
            // closest, then the angry listen at four), each cut when the next level comes; the
            // Warden digging up; all of it cut dead at the blackout. In the dark its sonic attack
            // charges, cut on the hit; the hit is its sonic boom with an impact and a blast, and a
            // level-up for the drop; on the core's pulse, a deep heartbeat and the catalyst's bloom.
            case WARDEN_CORE -> List.of(
                    new Cue(0, () -> SoundEvents.WARDEN_TENDRIL_CLICKS, 1f, .6f),
                    new Cue(CoreScene.LEVELS[0], () -> SoundEvents.SCULK_SHRIEKER_SHRIEK, 1f, .7f, CoreScene.LEVELS[0] + 550),
                    new Cue(CoreScene.LEVELS[0], () -> SoundEvents.WARDEN_NEARBY_CLOSE, 1f, .8f, CoreScene.LEVELS[1]),
                    new Cue(CoreScene.LEVELS[1], () -> SoundEvents.SCULK_SHRIEKER_SHRIEK, 1.1f, .8f, CoreScene.LEVELS[1] + 500),
                    new Cue(CoreScene.LEVELS[1], () -> SoundEvents.WARDEN_NEARBY_CLOSER, 1f, .85f, CoreScene.LEVELS[2]),
                    new Cue(CoreScene.LEVELS[2], () -> SoundEvents.SCULK_SHRIEKER_SHRIEK, 1.2f, .9f, CoreScene.LEVELS[2] + 400),
                    new Cue(CoreScene.LEVELS[2], () -> SoundEvents.WARDEN_NEARBY_CLOSEST, 1f, .9f, CoreScene.LEVELS[3]),
                    new Cue(CoreScene.LEVELS[3], () -> SoundEvents.SCULK_SHRIEKER_SHRIEK, 1.3f, 1f, CoreScene.LEVELS[3] + 400),
                    new Cue(CoreScene.LEVELS[3], () -> SoundEvents.WARDEN_LISTENING_ANGRY, 1f, 1f, CoreScene.BLACK),
                    new Cue(CoreScene.LEVELS[3] + 300, () -> SoundEvents.WARDEN_AGITATED, .9f, .8f, CoreScene.BLACK),
                    new Cue(CoreScene.EMERGE, () -> SoundEvents.WARDEN_EMERGE, .9f, .9f, CoreScene.BLACK),
                    new Cue(CoreScene.CHARGE, () -> SoundEvents.WARDEN_SONIC_CHARGE, 1f, .9f, CoreScene.HIT),
                    new Cue(CoreScene.HIT, () -> SoundEvents.WARDEN_SONIC_BOOM, 1f, 1f),
                    new Cue(CoreScene.HIT, () -> SoundEvents.WARDEN_ATTACK_IMPACT, .8f, .8f),
                    new Cue(CoreScene.HIT, () -> SoundEvents.GENERIC_EXPLODE.value(), .7f, .5f),
                    new Cue(CoreScene.HIT, () -> SoundEvents.PLAYER_LEVELUP, .9f, .5f),
                    new Cue(CoreScene.HIT + CoreScene.PULSE, () -> SoundEvents.WARDEN_HEARTBEAT, .6f, 1f),
                    new Cue(CoreScene.HIT + CoreScene.PULSE, () -> SoundEvents.SCULK_CATALYST_BLOOM, .8f, .8f),
                    new Cue(CoreScene.HIT + 1_400, () -> SoundEvents.WARDEN_HEARTBEAT, .8f, .4f));
            // Frozen Core: the altar sacrifice. A cold shimmer under it all; each armor piece
            // lands with an armor clank, freezes with the freeze-hurt crackle, and breaks with
            // glass and a chime, higher each time. Time stopping is a beacon powering down and
            // powder snow breaking, cut at the hold; the cracks tick, higher and closer; then
            // nothing. The shatter is two panes of glass breaking, amethyst, a blast and a
            // level-up; on the core's pulse a bright shimmer and chime.
            case FROZEN -> List.of(
                    new Cue(0, () -> SoundEvents.AMETHYST_BLOCK_RESONATE, .7f, .5f, FrostScene.SEAL),
                    new Cue(FrostScene.DROPS[0] + FrostScene.FALL, () -> SoundEvents.ARMOR_EQUIP_GENERIC.value(), 1.0f, .9f),
                    new Cue(FrostScene.DROPS[0] + FrostScene.FALL, () -> SoundEvents.ANVIL_LAND, 1.3f, .25f),
                    new Cue(FrostScene.DROPS[0] + FrostScene.FALL + FrostScene.FREEZE_AT, () -> SoundEvents.PLAYER_HURT_FREEZE, 1.0f, .55f),
                    new Cue(FrostScene.DROPS[0] + FrostScene.FALL + FrostScene.BREAK_AT, () -> SoundEvents.GLASS_BREAK, 1.20f, .7f),
                    new Cue(FrostScene.DROPS[0] + FrostScene.FALL + FrostScene.BREAK_AT, () -> SoundEvents.AMETHYST_BLOCK_CHIME, 1.00f, .9f),
                    new Cue(FrostScene.DROPS[1] + FrostScene.FALL, () -> SoundEvents.ARMOR_EQUIP_GENERIC.value(), 1.1f, .9f),
                    new Cue(FrostScene.DROPS[1] + FrostScene.FALL, () -> SoundEvents.ANVIL_LAND, 1.4f, .25f),
                    new Cue(FrostScene.DROPS[1] + FrostScene.FALL + FrostScene.FREEZE_AT, () -> SoundEvents.PLAYER_HURT_FREEZE, 1.1f, .55f),
                    new Cue(FrostScene.DROPS[1] + FrostScene.FALL + FrostScene.BREAK_AT, () -> SoundEvents.GLASS_BREAK, 1.35f, .7f),
                    new Cue(FrostScene.DROPS[1] + FrostScene.FALL + FrostScene.BREAK_AT, () -> SoundEvents.AMETHYST_BLOCK_CHIME, 1.25f, .9f),
                    new Cue(FrostScene.DROPS[2] + FrostScene.FALL, () -> SoundEvents.ARMOR_EQUIP_GENERIC.value(), 1.2f, .9f),
                    new Cue(FrostScene.DROPS[2] + FrostScene.FALL, () -> SoundEvents.ANVIL_LAND, 1.5f, .25f),
                    new Cue(FrostScene.DROPS[2] + FrostScene.FALL + FrostScene.FREEZE_AT, () -> SoundEvents.PLAYER_HURT_FREEZE, 1.2f, .55f),
                    new Cue(FrostScene.DROPS[2] + FrostScene.FALL + FrostScene.BREAK_AT, () -> SoundEvents.GLASS_BREAK, 1.50f, .7f),
                    new Cue(FrostScene.DROPS[2] + FrostScene.FALL + FrostScene.BREAK_AT, () -> SoundEvents.AMETHYST_BLOCK_CHIME, 1.50f, .9f),
                    new Cue(FrostScene.DROPS[3] + FrostScene.FALL, () -> SoundEvents.ARMOR_EQUIP_GENERIC.value(), 1.3f, .9f),
                    new Cue(FrostScene.DROPS[3] + FrostScene.FALL, () -> SoundEvents.ANVIL_LAND, 1.6f, .25f),
                    new Cue(FrostScene.DROPS[3] + FrostScene.FALL + FrostScene.FREEZE_AT, () -> SoundEvents.PLAYER_HURT_FREEZE, 1.3f, .55f),
                    new Cue(FrostScene.DROPS[3] + FrostScene.FALL + FrostScene.BREAK_AT, () -> SoundEvents.GLASS_BREAK, 1.65f, .7f),
                    new Cue(FrostScene.DROPS[3] + FrostScene.FALL + FrostScene.BREAK_AT, () -> SoundEvents.AMETHYST_BLOCK_CHIME, 1.75f, .9f),
                    new Cue(FrostScene.SEAL, () -> SoundEvents.POWDER_SNOW_BREAK, .5f, 1f),
                    new Cue(FrostScene.SEAL, () -> SoundEvents.BEACON_DEACTIVATE, 1.5f, .6f, FrostScene.HOLD),
                    new Cue(FrostScene.CRACK, () -> SoundEvents.GLASS_HIT, .8f, .6f),
                    new Cue(FrostScene.CRACK + 140, () -> SoundEvents.GLASS_HIT, 1f, .65f),
                    new Cue(FrostScene.CRACK + 250, () -> SoundEvents.GLASS_HIT, 1.25f, .7f),
                    new Cue(FrostScene.CRACK + 330, () -> SoundEvents.GLASS_HIT, 1.5f, .75f),
                    new Cue(FrostScene.HIT, () -> SoundEvents.GLASS_BREAK, .6f, 1f),
                    new Cue(FrostScene.HIT, () -> SoundEvents.GLASS_BREAK, .9f, .8f),
                    new Cue(FrostScene.HIT, () -> SoundEvents.AMETHYST_CLUSTER_BREAK, .6f, .9f),
                    new Cue(FrostScene.HIT, () -> SoundEvents.GENERIC_EXPLODE.value(), .7f, .4f),
                    new Cue(FrostScene.HIT, () -> SoundEvents.PLAYER_LEVELUP, 1f, .6f),
                    new Cue(FrostScene.HIT + FrostScene.PULSE, () -> SoundEvents.BEACON_POWER_SELECT, 1.6f, .5f),
                    new Cue(FrostScene.HIT + FrostScene.PULSE, () -> SoundEvents.AMETHYST_BLOCK_CHIME, 1.8f, .8f),
                    new Cue(FrostScene.HIT + 1_400, () -> SoundEvents.AMETHYST_BLOCK_RESONATE, 1.2f, .4f));
        };
    }

    /**
     * The RNG meter (RevScene): an orb's pling on every jump, higher each time; a held tone and
     * two heartbeats while it sticks at 99.9, cut dead at the hit. The overflow is a level-up,
     * the bar shattering, a big firework and a blast, the twinkle after.
     */
    private static List<Cue> meterCues() {
        if (meter != null) return meter;
        int[] at = {480, 760, 980, 1_160, 1_310, 1_440, 1_550, 1_640, 1_720, 1_790, 1_850, 1_900};
        var out = new java.util.ArrayList<Cue>();
        for (int i = 0; i < at.length; i++) {
            float pitch = .7f + 1.2f * i / (at.length - 1);
            out.add(new Cue(at[i], () -> SoundEvents.EXPERIENCE_ORB_PICKUP, pitch, .7f));
        }
        int hit = RevScene.hit();
        out.add(new Cue(RevScene.STALL, () -> SoundEvents.BEACON_AMBIENT, 1.8f, .9f, hit));
        out.add(new Cue(2_080, () -> SoundEvents.WARDEN_HEARTBEAT, 1f, .6f, hit));
        out.add(new Cue(2_300, () -> SoundEvents.WARDEN_HEARTBEAT, 1.15f, .75f, hit));
        out.add(new Cue(hit, () -> SoundEvents.PLAYER_LEVELUP, 1f, .9f));
        out.add(new Cue(hit, () -> SoundEvents.GLASS_BREAK, 1.2f, .7f));
        out.add(new Cue(hit, () -> SoundEvents.FIREWORK_ROCKET_LARGE_BLAST, .9f, .8f));
        out.add(new Cue(hit, () -> SoundEvents.GENERIC_EXPLODE.value(), .9f, .4f));
        out.add(new Cue(hit + 250, () -> SoundEvents.FIREWORK_ROCKET_TWINKLE, 1f, .6f));
        out.add(new Cue(hit + 820, () -> SoundEvents.WARDEN_HEARTBEAT, .8f, .45f));
        return meter = List.copyOf(out);
    }

    /**
     * The Crypt Cache (RevScene): it lands with an anvil's weight and splintering wood; every
     * item it throws pops out with a pickup pop, higher each time, the rare ones with a chime;
     * as it seals, everything rushes back in and a beacon powers up; a ding as it locks, then
     * nothing; then it blows apart: a blast, wood breaking, a level-up and a big firework.
     */
    private static List<Cue> cacheCues() {
        if (cache != null) return cache;
        var out = new java.util.ArrayList<Cue>();
        // A heavy landing, then two lighter clanks as it bounces.
        out.add(new Cue(RevScene.LAND, () -> SoundEvents.ANVIL_LAND, .6f, .5f));
        out.add(new Cue(RevScene.LAND, () -> SoundEvents.CHAIN_PLACE, .7f, 1f));
        out.add(new Cue(RevScene.BOUNCE1, () -> SoundEvents.CHAIN_PLACE, .9f, .7f));
        out.add(new Cue(RevScene.BOUNCE2, () -> SoundEvents.CHAIN_PLACE, 1.1f, .45f));
        int[] erupt = RevScene.eruptTimes();
        for (int i = 0; i < erupt.length; i++) {
            float k = i / (float) Math.max(1, erupt.length - 1), pitch = .8f + 1f * k;
            out.add(new Cue(erupt[i], () -> SoundEvents.ITEM_PICKUP, pitch, .55f));
            if (i > erupt.length * 2 / 3 && i % 2 == 0) out.add(new Cue(erupt[i], () -> SoundEvents.AMETHYST_BLOCK_CHIME, 1.2f + .6f * k, .7f));
        }
        out.add(new Cue(RevScene.SEAL, () -> SoundEvents.BREEZE_SHOOT, 1.4f, .6f));
        out.add(new Cue(RevScene.SEAL, () -> SoundEvents.BEACON_ACTIVATE, 1.5f, .7f, RevScene.LOCK));
        out.add(new Cue(RevScene.LOCK, () -> SoundEvents.NOTE_BLOCK_PLING.value(), 2f, .8f));
        int hit = RevScene.hit();
        out.add(new Cue(hit, () -> SoundEvents.GENERIC_EXPLODE.value(), .8f, .9f));
        out.add(new Cue(hit, () -> SoundEvents.WOOD_BREAK, .5f, 1f));
        out.add(new Cue(hit, () -> SoundEvents.PLAYER_LEVELUP, 1.2f, .8f));
        out.add(new Cue(hit, () -> SoundEvents.FIREWORK_ROCKET_LARGE_BLAST, .9f, .7f));
        out.add(new Cue(hit + 250, () -> SoundEvents.FIREWORK_ROCKET_TWINKLE, 1f, .6f));
        // The heart's second pop: its own beat, deep, with a firework crack.
        out.add(new Cue(hit + RevScene.SECOND, () -> SoundEvents.WARDEN_HEARTBEAT, .55f, 1f));
        out.add(new Cue(hit + RevScene.SECOND, () -> SoundEvents.FIREWORK_ROCKET_BLAST, 1.2f, .6f));
        out.add(new Cue(hit + RevScene.SECOND + 820, () -> SoundEvents.WARDEN_HEARTBEAT, .8f, .45f));
        return cache = List.copyOf(out);
    }

    /**
     * Frozen Core's geode (GeodeScene): a low hum; on every jolt amethyst growing, higher each
     * time, with a crack of ice under it; a dull knock as it closes in the dark; the seam
     * ringing and charging, cut at the burst; then glass and amethyst breaking, a blast, a
     * level-up; on the pulse a shimmer and chime.
     */
    private static final List<Cue> GEODE_CUES = List.of(
            new Cue(0, () -> SoundEvents.AMETHYST_BLOCK_RESONATE, .6f, .5f, GeodeScene.HOLD),
            new Cue(GeodeScene.JOLTS[0], () -> SoundEvents.AMETHYST_CLUSTER_PLACE, .70f, .9f),
            new Cue(GeodeScene.JOLTS[0], () -> SoundEvents.GLASS_HIT, .50f, .5f),
            new Cue(GeodeScene.JOLTS[1], () -> SoundEvents.AMETHYST_CLUSTER_PLACE, .82f, .9f),
            new Cue(GeodeScene.JOLTS[1], () -> SoundEvents.GLASS_HIT, .60f, .5f),
            new Cue(GeodeScene.JOLTS[2], () -> SoundEvents.AMETHYST_CLUSTER_PLACE, .94f, .9f),
            new Cue(GeodeScene.JOLTS[2], () -> SoundEvents.GLASS_HIT, .70f, .55f),
            new Cue(GeodeScene.JOLTS[3], () -> SoundEvents.AMETHYST_CLUSTER_PLACE, 1.06f, .9f),
            new Cue(GeodeScene.JOLTS[3], () -> SoundEvents.GLASS_HIT, .80f, .55f),
            new Cue(GeodeScene.JOLTS[4], () -> SoundEvents.AMETHYST_CLUSTER_PLACE, 1.18f, .95f),
            new Cue(GeodeScene.JOLTS[4], () -> SoundEvents.GLASS_HIT, .90f, .6f),
            new Cue(GeodeScene.JOLTS[5], () -> SoundEvents.AMETHYST_CLUSTER_PLACE, 1.30f, 1f),
            new Cue(GeodeScene.JOLTS[5], () -> SoundEvents.GLASS_HIT, 1.00f, .6f),
            new Cue(GeodeScene.HOLD, () -> SoundEvents.GLASS_HIT, .5f, .8f),
            new Cue(GeodeScene.SEAM, () -> SoundEvents.GLASS_HIT, 1.6f, .8f),
            new Cue(GeodeScene.SEAM, () -> SoundEvents.BEACON_POWER_SELECT, 1.4f, .6f, GeodeScene.HIT),
            new Cue(GeodeScene.HIT, () -> SoundEvents.GLASS_BREAK, .6f, 1f),
            new Cue(GeodeScene.HIT, () -> SoundEvents.AMETHYST_CLUSTER_BREAK, .6f, .9f),
            new Cue(GeodeScene.HIT, () -> SoundEvents.GENERIC_EXPLODE.value(), .7f, .45f),
            new Cue(GeodeScene.HIT, () -> SoundEvents.PLAYER_LEVELUP, 1f, .6f),
            new Cue(GeodeScene.HIT + GeodeScene.PULSE, () -> SoundEvents.BEACON_POWER_SELECT, 1.6f, .5f),
            new Cue(GeodeScene.HIT + GeodeScene.PULSE, () -> SoundEvents.AMETHYST_BLOCK_CHIME, 1.8f, .8f),
            new Cue(GeodeScene.HIT + 1_400, () -> SoundEvents.AMETHYST_BLOCK_RESONATE, 1.2f, .4f));

    /**
     * Frozen Core's aurora (AuroraScene): a hum under the night; on every beat a bell and a
     * chime, climbing; the curtains falling flat, the light going out; the line drawing in,
     * charging; a knock as it is forced open; the hole tearing open and charging, cut at the
     * hit; then a totem pop, glass and amethyst breaking, a blast, a level-up; on the pulse a
     * shimmer and chime.
     */
    private static final List<Cue> AURORA_CUES = List.of(
            new Cue(0, () -> SoundEvents.AMETHYST_BLOCK_RESONATE, .8f, .5f, AuroraScene.COLLAPSE),
            new Cue(AuroraScene.BEATS[0], () -> SoundEvents.NOTE_BLOCK_CHIME.value(), .80f, .6f),
            new Cue(AuroraScene.BEATS[0], () -> SoundEvents.AMETHYST_BLOCK_CHIME, 1.00f, .7f),
            new Cue(AuroraScene.BEATS[1], () -> SoundEvents.NOTE_BLOCK_CHIME.value(), .95f, .6f),
            new Cue(AuroraScene.BEATS[1], () -> SoundEvents.AMETHYST_BLOCK_CHIME, 1.15f, .7f),
            new Cue(AuroraScene.BEATS[2], () -> SoundEvents.NOTE_BLOCK_CHIME.value(), 1.10f, .65f),
            new Cue(AuroraScene.BEATS[2], () -> SoundEvents.AMETHYST_BLOCK_CHIME, 1.30f, .75f),
            new Cue(AuroraScene.BEATS[3], () -> SoundEvents.NOTE_BLOCK_CHIME.value(), 1.25f, .65f),
            new Cue(AuroraScene.BEATS[3], () -> SoundEvents.AMETHYST_BLOCK_CHIME, 1.45f, .75f),
            new Cue(AuroraScene.BEATS[4], () -> SoundEvents.NOTE_BLOCK_CHIME.value(), 1.45f, .7f),
            new Cue(AuroraScene.BEATS[4], () -> SoundEvents.AMETHYST_BLOCK_CHIME, 1.60f, .8f),
            new Cue(AuroraScene.BEATS[5], () -> SoundEvents.NOTE_BLOCK_CHIME.value(), 1.65f, .7f),
            new Cue(AuroraScene.BEATS[5], () -> SoundEvents.AMETHYST_BLOCK_CHIME, 1.80f, .8f),
            new Cue(AuroraScene.COLLAPSE, () -> SoundEvents.BEACON_DEACTIVATE, 1.2f, .7f),
            new Cue(AuroraScene.GATHER, () -> SoundEvents.BEACON_POWER_SELECT, 1.5f, .6f, AuroraScene.RIP),
            new Cue(AuroraScene.BOUNCE, () -> SoundEvents.GLASS_HIT, .8f, .9f),
            new Cue(AuroraScene.BOUNCE, () -> SoundEvents.AMETHYST_BLOCK_CHIME, .7f, .8f),
            new Cue(AuroraScene.RIP, () -> SoundEvents.PORTAL_TRIGGER, 1.6f, .5f, AuroraScene.HIT),
            new Cue(AuroraScene.RIP, () -> SoundEvents.WARDEN_SONIC_CHARGE, 1.3f, .55f, AuroraScene.HIT),
            new Cue(AuroraScene.HIT, () -> SoundEvents.TOTEM_USE, 1.1f, .8f),
            new Cue(AuroraScene.HIT, () -> SoundEvents.GLASS_BREAK, .7f, .8f),
            new Cue(AuroraScene.HIT, () -> SoundEvents.AMETHYST_CLUSTER_BREAK, .6f, .9f),
            new Cue(AuroraScene.HIT, () -> SoundEvents.GENERIC_EXPLODE.value(), .7f, .4f),
            new Cue(AuroraScene.HIT, () -> SoundEvents.PLAYER_LEVELUP, 1f, .6f),
            new Cue(AuroraScene.HIT + AuroraScene.PULSE, () -> SoundEvents.BEACON_POWER_SELECT, 1.6f, .5f),
            new Cue(AuroraScene.HIT + AuroraScene.PULSE, () -> SoundEvents.AMETHYST_BLOCK_CHIME, 1.8f, .8f),
            new Cue(AuroraScene.HIT + 1_400, () -> SoundEvents.AMETHYST_BLOCK_RESONATE, 1.2f, .4f));

    /**
     * Golden Egg's hatch (EggScene): the rush of its fall, a gold clang as it lands, a shimmer
     * under it; on every beat a heartbeat inside it, its shell cracking and a bell, climbing;
     * silence in the dark, then one heavy beat; the hatch: a totem pop, the shell breaking, the
     * dragon's roar, a level-up and a firework, its wings sweeping open; on the pulse a chime;
     * the wings' slow beats after.
     */
    private static final List<Cue> EGG_CUES = List.of(
            new Cue(0, () -> SoundEvents.ELYTRA_FLYING, 1.6f, .3f, EggScene.LAND),
            new Cue(EggScene.LAND, () -> SoundEvents.ANVIL_LAND, 1.4f, .35f),
            new Cue(EggScene.LAND, () -> SoundEvents.ARMOR_EQUIP_GOLD.value(), .8f, .8f),
            new Cue(EggScene.LAND + 40, () -> SoundEvents.AMETHYST_BLOCK_CHIME, 1f, .8f),
            new Cue(EggScene.LAND, () -> SoundEvents.BEACON_AMBIENT, 1.3f, .5f, EggScene.CUT),
            new Cue(EggScene.BEATS[0], () -> SoundEvents.WARDEN_HEARTBEAT, 1.00f, 0.70f),
            new Cue(EggScene.BEATS[0], () -> SoundEvents.TURTLE_EGG_CRACK, 0.90f, 0.80f),
            new Cue(EggScene.BEATS[0] + 30, () -> SoundEvents.NOTE_BLOCK_CHIME.value(), 0.80f, .5f),
            new Cue(EggScene.BEATS[1], () -> SoundEvents.WARDEN_HEARTBEAT, 1.08f, 0.75f),
            new Cue(EggScene.BEATS[1], () -> SoundEvents.TURTLE_EGG_CRACK, 1.02f, 0.83f),
            new Cue(EggScene.BEATS[1] + 30, () -> SoundEvents.NOTE_BLOCK_CHIME.value(), 0.95f, .5f),
            new Cue(EggScene.BEATS[2], () -> SoundEvents.WARDEN_HEARTBEAT, 1.16f, 0.80f),
            new Cue(EggScene.BEATS[2], () -> SoundEvents.TURTLE_EGG_CRACK, 1.14f, 0.86f),
            new Cue(EggScene.BEATS[2] + 30, () -> SoundEvents.NOTE_BLOCK_CHIME.value(), 1.10f, .5f),
            new Cue(EggScene.BEATS[3], () -> SoundEvents.WARDEN_HEARTBEAT, 1.24f, 0.85f),
            new Cue(EggScene.BEATS[3], () -> SoundEvents.TURTLE_EGG_CRACK, 1.26f, 0.89f),
            new Cue(EggScene.BEATS[3] + 30, () -> SoundEvents.NOTE_BLOCK_CHIME.value(), 1.25f, .5f),
            new Cue(EggScene.BEATS[4], () -> SoundEvents.WARDEN_HEARTBEAT, 1.32f, 0.90f),
            new Cue(EggScene.BEATS[4], () -> SoundEvents.TURTLE_EGG_CRACK, 1.38f, 0.92f),
            new Cue(EggScene.BEATS[4] + 30, () -> SoundEvents.NOTE_BLOCK_CHIME.value(), 1.40f, .5f),
            new Cue(EggScene.BEATS[5], () -> SoundEvents.WARDEN_HEARTBEAT, 1.40f, 0.95f),
            new Cue(EggScene.BEATS[5], () -> SoundEvents.TURTLE_EGG_CRACK, 1.50f, 0.95f),
            new Cue(EggScene.BEATS[5] + 30, () -> SoundEvents.NOTE_BLOCK_CHIME.value(), 1.55f, .5f),
            new Cue(EggScene.THUMP, () -> SoundEvents.WARDEN_HEARTBEAT, .8f, 1f),
            new Cue(EggScene.THUMP, () -> SoundEvents.TURTLE_EGG_CRACK, .7f, 1f),
            new Cue(EggScene.HIT, () -> SoundEvents.TOTEM_USE, 1f, .8f),
            new Cue(EggScene.HIT, () -> SoundEvents.TURTLE_EGG_HATCH, .9f, 1f),
            new Cue(EggScene.HIT, () -> SoundEvents.ENDER_DRAGON_GROWL, 1.3f, .55f),
            new Cue(EggScene.HIT, () -> SoundEvents.PLAYER_LEVELUP, 1f, .7f),
            new Cue(EggScene.HIT, () -> SoundEvents.FIREWORK_ROCKET_LARGE_BLAST, 1f, .6f),
            new Cue(EggScene.HIT, () -> SoundEvents.GENERIC_EXPLODE.value(), .8f, .4f),
            new Cue(EggScene.HIT + 150, () -> SoundEvents.ENDER_DRAGON_FLAP, .9f, .9f),
            new Cue(EggScene.HIT + FrostPop.PULSE, () -> SoundEvents.BEACON_POWER_SELECT, 1.6f, .5f),
            new Cue(EggScene.HIT + FrostPop.PULSE, () -> SoundEvents.NOTE_BLOCK_CHIME.value(), 1.6f, .7f),
            new Cue(EggScene.HIT + 1_150, () -> SoundEvents.ENDER_DRAGON_FLAP, 1.1f, .4f),
            new Cue(EggScene.HIT + 1_800, () -> SoundEvents.ENDER_DRAGON_FLAP, 1.1f, .35f),
            new Cue(EggScene.HIT + 1_400, () -> SoundEvents.AMETHYST_BLOCK_RESONATE, 1.3f, .4f));

    static void playEgg(long from, long to) { playCues(EGG_CUES, from, to); }

    /** Frozen Core's second scene: 0 the geode, 1 the aurora. */
    static void playFrostAlt(int style, long from, long to) { playCues(style == 1 ? AURORA_CUES : GEODE_CUES, from, to); }

    private static List<Cue> meter, cache;

    /** The test Warden Heart scenes' cues, played like any scene's. */
    static void playRev(int style, long from, long to) {
        playCues(style == 2 ? meterCues() : cacheCues(), from, to);
    }

    /** Play every cue that falls between the last frame and this one. */
    static void play(DropScene.Kind kind, long from, long to) { playCues(cues(kind), from, to); }

    private static void playCues(List<Cue> cues, long from, long to) {
        if (to <= from) return;
        var sounds = Minecraft.getInstance().getSoundManager();
        // A new scene (from -1) ends any cut sounds left over from the last one.
        if (from < 0) { for (Playing p : CUTS) sounds.stop(p.sound()); CUTS.clear(); }
        for (int i = CUTS.size() - 1; i >= 0; i--) {
            if (CUTS.get(i).cut() <= to) { sounds.stop(CUTS.get(i).sound()); CUTS.remove(i); }
        }
        for (Cue c : cues) {
            if (c.at() > from && c.at() <= to) {
                var sound = SimpleSoundInstance.forUI(c.sound().get(), c.pitch(), c.volume());
                sounds.play(sound);
                if (c.cut() > 0) CUTS.add(new Playing(sound, c.cut()));
            }
        }
    }
}
