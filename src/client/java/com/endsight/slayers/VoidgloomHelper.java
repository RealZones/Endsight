package com.endsight.slayers;

import com.endsight.hud.Alert;
import com.endsight.hud.Alerts;
import com.endsight.hud.HudLayout;
import com.endsight.hud.Project;
import com.endsight.ui.Draw;
import com.endsight.ui.Module;
import com.endsight.ui.Setting;
import com.endsight.ui.Theme;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.message.v1.ClientReceiveMessageEvents;
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry;
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelRenderEvents;
import net.minecraft.gizmos.GizmoStyle;
import net.minecraft.gizmos.Gizmos;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.Display;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.decoration.ArmorStand;
import net.minecraft.world.entity.monster.Guardian;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;
import java.util.regex.Pattern;

/**
 * The Voidgloom and Riftborn fights: the boss's numbers on screen, a mark on the boss, a mark on the
 * Yang Glyph.
 *
 * The marks are gizmos - the game's own 3D debug shapes, added fresh every frame from
 * Fabric's BEFORE_GIZMOS - so they sit in the world with depth and thickness. The first
 * version projected corners to the screen and drew with fill, and a flat box over a
 * moving boss read as a HUD glitch rather than an outline.
 *
 * The Nukekubi heads are marked too, box filled solid and a tracer to each, but only
 * while your own boss is up: no head has ever been caught in an entity dump, so they
 * are taken to be what a head is on every server that has copied this fight - an
 * armour stand wearing a player head - or anything named for them. Outside your fight
 * nothing is looked for, which is what keeps a decorative head in the End from
 * being marked as a threat.
 *
 * Radiation beams come from invisible guardians aimed at invisible stands. Their
 * actual endpoints define the lines; normal boss sparkle must never define a beam.
 */
public final class VoidgloomHelper {

    private VoidgloomHelper() {
    }

    private static boolean enabled = false;

    private static boolean onScreen = true;
    private static boolean highlight = true;
    private static boolean bossTracer = true;
    private static boolean heads = true;
    private static boolean beams = true;
    /**
     * The BEAMS popup, apart from the beam highlight. It used to ride on "Beams alert", so
     * the only way to lose the mid-screen title was to lose the highlighted beams with it.
     */
    private static boolean beamsPopup = true;
    /** Dragsim's own mid-screen titles during your fight: the anchor and dagger calls. */
    private static boolean hideServerTitles;
    private static boolean themeBeams = true;
    private static int beamColor = 0xFFFF26CB;
    private static double beamWidth = 4.5;
    private static boolean radiationTimer = true;
    private static boolean bossRadiating;
    private static boolean bossSupportsRadiation;
    private static final long RADIATION_NS = 8_200_000_000L;
    private static long radiationStarted;
    private static boolean radiationVehicleSeen;
    /**
     * The beam phase opens with "BROKEN HEART RADIATION! Stay within 15 blocks and dodge
     * the beams!", once per phase. Not anchored: the line arrives behind a skull icon and
     * two spaces, which stripping the colour codes leaves in place.
     */
    private static final Pattern BEAMS = Pattern.compile("BROKEN HEART RADIATION");
    private static final double HEAD_RANGE = 40;

    /** Yang Glyph: the beacon the boss drops at your feet from tier 2, with five seconds to reach it. */
    private static boolean glyph = true;
    private static final int GLYPH_RANGE = 12;
    private static final List<BlockPos> beacons = new ArrayList<>();

    /**
     * The boss, read off its tag - its own name, or the text riding it (see tag()):
     * "Voidgloom Seraph IV 817.8M/2.5B<3 57 Hits".
     * The hits are only there while the hitshield is up, which is exactly when they are
     * the number you need and the hardest to read in the crowd - so they go on screen
     * big, and the health takes their place the rest of the fight.
     */
    private static Entity bossEntity;
    private static String bossHp = "", bossMax = "", bossLabel = "";
    private static int bossHits = -1;
    private static double bossDist = -1;
    private static long bossSeen;

    public static Module module() {
        return new Module("slayer.boss", "Voidgloom Helper",
                "Hits, phase and health display. Boss and glyph highlight and tracer.", "Visual",
                () -> enabled, v -> enabled = v,
                Stream.concat(Stream.of(
                        new Setting.Section("Readout"),
                        new Setting.Toggle("On screen",
                                "Shield hits left, then boss health.",
                                () -> onScreen, v -> onScreen = v),
                        new Setting.Toggle("Radiation timer",
                                "Seconds left above your boss.",
                                () -> radiationTimer, v -> radiationTimer = v),
                        new Setting.Section("Highlights"),
                        new Setting.Toggle("Highlight boss",
                                "Box around your boss.",
                                () -> highlight, v -> highlight = v),
                        new Setting.Toggle("Boss tracer",
                                "Line to your boss.",
                                () -> bossTracer, v -> bossTracer = v),
                        new Setting.Toggle("Highlight glyph",
                                "Box and line to the Yang Glyph.",
                                () -> glyph, v -> glyph = v),
                        new Setting.Toggle("Highlight Nukekubi",
                                "Box and line to each Nukekubi head.",
                                () -> heads, v -> heads = v),
                        new Setting.Section("Radiation beams"),
                        new Setting.Toggle("Highlight beams",
                                "Colour the radiation beams.",
                                () -> beams, v -> beams = v),
                        new Setting.Toggle("Beams popup",
                                "Big BEAMS text when they start.",
                                () -> beamsPopup, v -> beamsPopup = v),
                        new Setting.Section("Server popups"),
                        new Setting.Toggle("Hide phase titles",
                                "Hide the server's mid-screen titles, like anchor and dagger, while your boss is up.",
                                () -> hideServerTitles, v -> hideServerTitles = v),
                        new Setting.Toggle("Use theme color",
                                "Match the beams to your Endsight accent.",
                                () -> themeBeams, v -> themeBeams = v),
                        new Setting.Color("Beam color",
                                "Used when theme color is off.",
                                () -> beamColor, v -> beamColor = v),
                        new Setting.Slider("Beam width", "Thickness of the radiation beams.",
                                2, 8, 0.5, () -> beamWidth,
                                v -> beamWidth = Double.isFinite(v) ? Mth.clamp(v, 2, 8) : 4.5, "px")),
                        Summons.settings().stream()).toList());
    }

    /**
     * Whether a server title should be dropped. Only while your own boss is up, so titles
     * the rest of the game sends - a Special Zealot, a dragon - still show. Independent of
     * the helper's main switch: someone who never turned the helper on still wants this.
     */
    public static boolean hidesServerTitle() {
        return hideServerTitles && com.endsight.Servers.active() && Slayer.bossUp() && Slayer.voidgloomQuestActive();
    }

    /** Whether the helper is switched on: its Summons section rides on the same switch. */
    static boolean on() {
        return enabled;
    }

    public static void init() {
        Summons.init();
        HudElementRegistry.addLast(Identifier.fromNamespaceAndPath("endsight", "voidgloom"),
                (g, delta) -> draw(g));
        // A gizmo lives one frame, so the marks are added again every frame, just
        // before the game draws them.
        LevelRenderEvents.BEFORE_GIZMOS.register(ctx -> gizmos());
        ClientTickEvents.END_CLIENT_TICK.register(VoidgloomHelper::tick);
        ClientReceiveMessageEvents.GAME.register((message, overlay) -> {
            if (overlay || !enabled || !com.endsight.Servers.active()) return;
            if (!BEAMS.matcher(message.getString()).find()) return;
            if (Slayer.bossUp()) {
                radiationStarted = System.nanoTime();
                radiationVehicleSeen = false;
            }
            if (!beamsPopup) return;
            Alert.show("BEAMS", "stay within 15 blocks", beamTint(), 1.15f, Alerts.seconds());
            Minecraft mc = Minecraft.getInstance();
            if (Alerts.sound() && mc.player != null) {
                mc.player.playSound(net.minecraft.sounds.SoundEvents.NOTE_BLOCK_PLING.value(), 1f, 1.6f);
            }
        });
        HudLayout.register("slayer.voidgloom", "Voidgloom Boss", 0.5f, 0.2f,
                (g, font, x, y, sample) -> drawBoss(g, font, x, y, sample));
    }

    /**
     * The big number: hits while the shield is up, health otherwise, tier and distance
     * under it. Distance goes red past fifteen blocks, which is the radiation rule.
     */
    private static int[] drawBoss(GuiGraphicsExtractor g, Font font, int x, int y, boolean sample) {
        boolean shield = sample || bossHits >= 0;
        String big = sample ? "57 HITS" : shield ? bossHits + " HITS" : bossHp + " / " + bossMax;
        String small = sample ? "Seraph IV  -  9m" : bossLabel + "  -  " + Math.round(bossDist) + "m";
        float scale = 2.5f;
        int w = (int) Math.max(font.width(big) * scale, font.width(small)) + 8;
        int h = (int) (9 * scale) + 14;
        if (g != null) {
            int colour = shield ? 0xFF55FFFF : 0xFFFF5555;
            var pose = g.pose();
            pose.pushMatrix();
            pose.translate(x + w / 2f, y);
            pose.scale(scale, scale);
            Draw.textCentered(g, font, big, 0, 0, colour);
            pose.popMatrix();
            boolean far = !sample && bossDist > 15;
            Draw.textCentered(g, font, small, x + w / 2, y + (int) (9 * scale) + 4,
                    far ? 0xFFFF5555 : Theme.muted());
        }
        return new int[]{w, h};
    }

    private static void tick(Minecraft mc) {
        readBoss(mc);
        scanBeacons(mc);
    }

    /**
     * Your boss, and only yours.
     *
     * The name tag carries no owner - the dump shows "☠ Voidgloom Seraph IV 2.5B/2.5B❤
     * Radiation", nothing like the "(Fear's soul)" the devotees get - so ownership
     * cannot be read off the entity. What can be read is timing and place: your boss
     * spawns at your feet in the second after YOUR "SLAYER BOSS SPAWNING" line, which
     * nobody else's chat prints. A short claim window and ten-block radius identify it;
     * the entity is then held for the fight instead of re-picked every tick.
     */
    private static Vec3 bossPos;
    /** Rising edge of your own boss spawning, and how long a claim stays open after it. */
    private static boolean wasUp;
    private static long claimUntil;
    private static final long CLAIM_WINDOW_MS = 15_000;
    /** Your own boss spawns on top of you; a neighbour's is further out. */
    private static final double SPAWN_RANGE = 10;

    private static void readBoss(Minecraft mc) {
        if (!enabled || mc.player == null || mc.level == null || !Slayer.bossUp()) {
            // Reset the rising edge after each fight so the next spawn can be claimed.
            wasUp = false;
            claimUntil = 0;
            bossEntity = null;
            bossPos = null;
            bossSeen = 0;
            radiationStarted = 0;
            radiationVehicleSeen = false;
            bossRadiating = false;
            bossSupportsRadiation = false;
            return;
        }
        bossRadiating = false;
        // Your boss, and only yours. The Rift puts several players' Seraphs inside claiming
        // range of each other, and the nearest one is often somebody else's - sitting at
        // full health, which the readout then showed for the whole fight while the real
        // number moved on a tag two blocks away. It reads "Radiation" off that tag too, so
        // a neighbour's boss also killed the radiation highlight.
        //
        // So a claim is only opened when YOUR boss spawns - bossUp going true - and only
        // for a few seconds after, long enough for it to render and walk into range. Once
        // an entity is claimed it is kept until it is gone; a boss that dies leaves the
        // readout empty rather than quietly adopting the nearest stranger.
        boolean up = Slayer.bossUp();
        if (up && !wasUp) {
            claimUntil = System.currentTimeMillis() + CLAIM_WINDOW_MS;
            bossEntity = null;
            bossPos = null;
        }
        wasUp = up;
        Entity e = bossEntity;
        if (e != null && (e.isRemoved() || e.level() != mc.level)) e = null;
        if (e == null && System.currentTimeMillis() < claimUntil) {
            e = claim(mc, bossPos == null ? mc.player.position() : bossPos, SPAWN_RANGE);
        }
        if (e == null) return;
        SeraphBoss boss = tag(e);
        if (boss == null) return;
        SeraphBoss live = liveDisplay(mc, e, boss);
        if (live != null) boss = live;
        bossLabel = boss.label();
        bossSupportsRadiation = boss.supportsRadiation();
        bossRadiating = boss.radiating();
        bossHp = boss.health();
        bossMax = boss.maxHealth();
        bossHits = boss.hits();
        bossDist = e.position().distanceTo(mc.player.position());
        bossEntity = e;
        bossPos = e.position();
        bossSeen = System.currentTimeMillis();
    }

    /**
     * What a Seraph calls itself: its own name, or the text riding it.
     *
     * The End's T4 wore its tag as its own name. The T4 recorded in the Rift on
     * 2026-09-29 does not: its body is an Enderman named "Dinnerbone" - the server's
     * upside-down trick - and "☠ Voidgloom Seraph IV 2.0B/2.5B❤ Radiation" is a
     * TextDisplay riding it. Read by name alone, nothing in that fight was a Seraph, so
     * no boss was ever claimed and the HP, the hit count and the beams all stayed dark.
     * The body is what gets claimed, not the text: the beams are measured from it, and
     * the text sits four blocks above it.
     */
    private static SeraphBoss tag(Entity e) {
        SeraphBoss own = SeraphBoss.read(plainName(e));
        if (own != null) return own;
        for (Entity rider : e.getPassengers()) {
            if (!(rider instanceof Display.TextDisplay display)) continue;
            SeraphBoss riding = SeraphBoss.read(stripName(display.getText()));
            if (riding != null) return riding;
        }
        return null;
    }

    private static SeraphBoss liveDisplay(Minecraft mc, Entity body, SeraphBoss staticTag) {
        if (!staticTag.family().equals("Riftborn")) return null;
        SeraphBoss best = null;
        double bestDistance = Double.POSITIVE_INFINITY;
        for (Display.TextDisplay display : mc.level.getEntitiesOfClass(Display.TextDisplay.class,
                body.getBoundingBox().inflate(0.65, 4.0, 0.65))) {
            if (display.isRemoved()) continue;
            double dx = display.getX() - body.getX();
            double dy = display.getY() - body.getY();
            double dz = display.getZ() - body.getZ();
            SeraphBoss candidate = SeraphBoss.liveDisplay(staticTag, stripName(display.getText()),
                    dx, dy, dz, display.getVehicle() == body);
            if (candidate == null) continue;
            double distance = dx * dx + dz * dz + Math.abs(dy - 2.9) * 0.01;
            if (display.getVehicle() == body) distance -= 1;
            if (distance < bestDistance) {
                bestDistance = distance;
                best = candidate;
            }
        }
        return best;
    }

    /**
     * The nearest Seraph to a point, within claiming range, or null.
     *
     * The range is tighter for your own spawn than for spectating: your boss appears at
     * your feet, so a wide radius only makes room to pick up the neighbour whose boss is
     * already halfway across the arena.
     */
    private static Entity claim(Minecraft mc, Vec3 near, double range) {
        Entity best = null;
        double bestD = range * range;
        for (Entity e : mc.level.entitiesForRendering()) {
            double d = e.position().distanceToSqr(near);
            if (d < bestD && tag(e) != null) {
                bestD = d;
                best = e;
            }
        }
        return best;
    }

    /**
     * Beacons within a dozen blocks, once a tick. The glyph lands at your feet and is
     * a plain beacon block; scanning a small cube each tick is cheap, and once a frame
     * would not be.
     */
    private static void scanBeacons(Minecraft mc) {
        beacons.clear();
        // Only while a boss is up. The dragon leaves a beacon on its loot too, and the
        // first version marched the glyph box over to that instead.
        if (!enabled || !glyph || !Slayer.bossUp() || mc.player == null || mc.level == null) return;
        BlockPos at = mc.player.blockPosition();
        for (BlockPos b : BlockPos.betweenClosed(at.offset(-GLYPH_RANGE, -6, -GLYPH_RANGE),
                at.offset(GLYPH_RANGE, 6, GLYPH_RANGE))) {
            if (mc.level.getBlockState(b).is(Blocks.BEACON)) beacons.add(b.immutable());
        }
    }

    /** Display name with the server's literal section codes taken out, or null. */
    private static String plainName(Entity e) {
        Component name = e.getCustomName();
        if (name == null) name = e.getDisplayName();
        return stripName(name);
    }

    private static String stripName(Component name) {
        return name == null ? null : com.endsight.zealots.Zealots.strip(name.getString());
    }

    // ── in the world ──────────────────────────────────────────────────────────

    private static void mark(Minecraft mc, AABB box, float width) {
        mark(mc, box, width, 0x28);
    }

    private static void mark(Minecraft mc, AABB box, float width, int fillAlpha) {
        int c = Theme.accent() | 0xFF000000;
        Gizmos.cuboid(box, GizmoStyle.strokeAndFill(c, width, (c & 0x00FFFFFF) | (fillAlpha << 24))).setAlwaysOnTop();
        line(mc, box);
    }

    /** A tracer from the crosshair to the foot of the box. */
    private static void line(Minecraft mc, AABB box) {
        int c = Theme.accent() | 0xFF000000;
        Vec3 foot = new Vec3((box.minX + box.maxX) / 2, box.minY, (box.minZ + box.maxZ) / 2);
        Gizmos.line(com.endsight.visual.Tracer.from(mc), foot, c, 1.5f).setAlwaysOnTop();
    }

    /** A Nukekubi head: named for one, or an armour stand wearing a player head during your fight. */
    private static boolean isHead(Entity e) {
        String plain = plainName(e);
        if (plain != null) {
            String n = plain.toLowerCase();
            if (n.contains("nukekubi") || n.contains("nukubi")) return true;
        }
        if (!(e instanceof ArmorStand stand)) return false;
        ItemStack head = stand.getItemBySlot(EquipmentSlot.HEAD);
        if (head.isEmpty() || !head.is(Items.PLAYER_HEAD)) return false;
        String hn = Zealots_strip(head.getHoverName().getString()).toLowerCase();
        if (hn.contains("nukekubi") || hn.contains("nukubi")) return true;
        // A bare head on a nameless stand, in your fight: the shape of one on every server that has this boss.
        return e.getCustomName() == null;
    }

    private static String Zealots_strip(String s) {
        return com.endsight.zealots.Zealots.strip(s);
    }

    private static void gizmos() {
        if (!enabled) return;
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || mc.level == null || mc.options.hideGui) return;

        // Box and line are separate toggles for the boss only: the line is what finds it in
        // a crowd, the box is what you aim at, and Fear wanted the line on its own switch.
        if ((highlight || bossTracer) && bossEntity != null && !bossEntity.isRemoved()
                && System.currentTimeMillis() - bossSeen < 2000) {
            AABB box = bossEntity.getBoundingBox();
            int c = Theme.accent() | 0xFF000000;
            if (highlight) Gizmos.cuboid(box, GizmoStyle.strokeAndFill(c, 2f, (c & 0x00FFFFFF) | (0x28 << 24))).setAlwaysOnTop();
            if (bossTracer) line(mc, box);
        }

        drawBeams(mc);

        for (BlockPos b : beacons) mark(mc, new AABB(b), 2.5f);

        // Altar eyes also use nameless player-head stands. A slayer chat flag alone
        // can outlive a missed kill message, so only scan after a recent boss claim.
        if (heads && Slayer.bossUp() && bossEntity != null && !bossEntity.isRemoved()
                && bossEntity.level() == mc.level && System.currentTimeMillis() - bossSeen < 2000) {
            for (Entity e : mc.level.entitiesForRendering()) {
                if (e == mc.player) continue;
                if (e.position().distanceTo(mc.player.position()) > HEAD_RANGE) continue;
                if (!isHead(e)) continue;
                // The head, not the whole stand: its box is mostly empty pole.
                AABB bb = e.getBoundingBox();
                double cx = (bb.minX + bb.maxX) / 2, cz = (bb.minZ + bb.maxZ) / 2;
                mark(mc, new AABB(cx - 0.35, bb.maxY - 0.7, cz - 0.35, cx + 0.35, bb.maxY, cz + 0.35), 2f, 0x70);
            }
        }
    }

    private static boolean showBeams(Minecraft mc) {
        return enabled && beams && !mc.options.hideGui && mc.level != null && mc.player != null
                && Slayer.bossUp() && bossRadiating && bossSupportsRadiation
                && bossEntity != null && !bossEntity.isRemoved() && bossEntity.level() == mc.level
                && System.currentTimeMillis() - bossSeen < 250;
    }

    private static RadiationBeams.Point point(Vec3 v) {
        return new RadiationBeams.Point(v.x, v.y, v.z);
    }

    private static RadiationBeams.Line beamLine(Guardian guardian, float partial) {
        Minecraft mc = Minecraft.getInstance();
        if (!showBeams(mc) || guardian.level() != mc.level || guardian.isRemoved()) return null;
        var target = guardian.getActiveAttackTarget();
        if (target == null || target.isRemoved()) return null;
        Vec3 from = guardian.getEyePosition(partial);
        // Match GuardianRenderer's target interpolation, including its half-height anchor.
        Vec3 to = new Vec3(Mth.lerp(partial, target.xOld, target.getX()),
                Mth.lerp(partial, target.yOld, target.getY()) + target.getBbHeight() * 0.5,
                Mth.lerp(partial, target.zOld, target.getZ()));
        return RadiationBeams.match(true, point(bossEntity.getPosition(partial)),
                new RadiationBeams.Candidate(guardian.hasActiveAttackTarget(), guardian.isInvisible(),
                        target instanceof ArmorStand, target.isInvisible(), point(from), point(to)));
    }

    /** Only replace validated radiation beams; disabling the helper restores vanilla rendering. */
    public static boolean replacesBeam(Guardian guardian, float partial) {
        return beamLine(guardian, partial) != null;
    }

    private static void drawBeams(Minecraft mc) {
        if (!showBeams(mc)) return;
        float partial = mc.getDeltaTracker().getGameTimeDeltaPartialTick(true);
        int color = beamTint();
        float width = (float) beamWidth;
        for (Entity entity : mc.level.entitiesForRendering()) {
            if (!(entity instanceof Guardian guardian)) continue;
            RadiationBeams.Line line = beamLine(guardian, partial);
            if (line == null) continue;
            Vec3 from = new Vec3(line.from().x(), line.from().y(), line.from().z());
            Vec3 to = new Vec3(line.to().x(), line.to().y(), line.to().z());
            // Keep depth testing: a beam behind the wall should stay behind the wall.
            Gizmos.line(from, to, (color & 0x00FFFFFF) | 0x44000000, width * 2);
            Gizmos.line(from, to, color, width);
        }
        Gizmos.circle(bossEntity.getPosition(partial).add(0, 0.03, 0), 15f,
                GizmoStyle.stroke((color & 0x00FFFFFF) | 0x88000000, 1.5f));
    }

    private static int beamTint() {
        return 0xFF000000 | (themeBeams ? Theme.accent() : Setting.Color.live(beamColor));
    }

    // ── on the screen ─────────────────────────────────────────────────────────

    private static void draw(GuiGraphicsExtractor g) {
        if (!enabled || (!onScreen && !radiationTimer)) return;
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || mc.level == null || mc.options.hideGui) return;
        // Only while a boss has been seen in the last couple of seconds.
        if (bossSeen == 0 || System.currentTimeMillis() - bossSeen >= 2000) return;

        if (onScreen) HudLayout.draw("slayer.voidgloom", g, mc.font, false);
        if (radiationTimer) drawRadiationTimer(g, mc);
    }

    private static void drawRadiationTimer(GuiGraphicsExtractor g, Minecraft mc) {
        if (radiationStarted == 0 || bossEntity == null || bossEntity.isRemoved()
                || !bossSupportsRadiation) return;

        double remaining = (RADIATION_NS - (System.nanoTime() - radiationStarted)) / 1e9;
        Entity vehicle = bossEntity.getVehicle();
        if (vehicle != null) {
            double vehicleRemaining = 8.2 - vehicle.tickCount / 20.0;
            if (vehicleRemaining > 0 && vehicleRemaining <= 8.2) {
                remaining = vehicleRemaining;
                radiationVehicleSeen = true;
            }
        } else if (radiationVehicleSeen) {
            radiationStarted = 0;
            return;
        }
        if (remaining <= 0) {
            radiationStarted = 0;
            return;
        }

        float partial = mc.getDeltaTracker().getGameTimeDeltaPartialTick(true);
        double above = bossEntity instanceof ArmorStand ? 0.35 : bossEntity.getBbHeight() * 0.88 + 0.45;
        Vec3 point = bossEntity.getPosition(partial).add(0, above, 0);
        double[] screen = Project.toScreen(point, g.guiWidth(), g.guiHeight());
        if (screen == null || screen[0] < 20 || screen[0] > g.guiWidth() - 20
                || screen[1] < 15 || screen[1] > g.guiHeight() - 15) return;

        int tenths = (int) Math.ceil(remaining * 10);
        String label = (tenths / 10) + "." + (tenths % 10) + "s";
        var pose = g.pose();
        pose.pushMatrix();
        pose.translate((float) screen[0], (float) screen[1]);
        pose.scale(1.4f, 1.4f);
        g.text(mc.font, label, -mc.font.width(label) / 2, -mc.font.lineHeight / 2,
                0xFFFFFFFF, true);
        pose.popMatrix();
    }
}
