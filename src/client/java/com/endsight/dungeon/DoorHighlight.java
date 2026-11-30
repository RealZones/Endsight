package com.endsight.dungeon;

import com.endsight.dungeon.DoorHighlightLogic.Door;
import com.endsight.dungeon.DoorHighlightLogic.Kind;
import com.endsight.ui.Module;
import com.endsight.ui.Setting;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.message.v1.ClientReceiveMessageEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.gizmos.GizmoStyle;
import net.minecraft.gizmos.Gizmos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * The wither and blood doors still locked, boxed through walls, with a tracer to the nearest.
 * Which doors, and how they are found, is on {@link DoorHighlightLogic}.
 */
public final class DoorHighlight {
    private DoorHighlight() { }

    private static boolean enabled = true, tracer = true;
    private static List<Door> doors = List.of();
    /** One bit per cell of every room you have stood in this run, as RoomGlow numbers them. */
    private static long visited;
    private static Level world;
    private static int countdown;
    private static boolean inDungeon;
    private static final Map<Integer, Boolean> seams = new HashMap<>();

    public static Module module() {
        return new Module("dungeon.doors", "Door Highlight", "Boxes locked wither and blood doors, through walls.", "Dungeons",
                () -> enabled, value -> { enabled = value; if (!value) doors = List.of(); }, List.of(
                new Setting.Toggle("Tracer", "A line to the nearest locked door.",
                        () -> tracer, value -> tracer = value)));
    }

    public static void init() {
        ClientTickEvents.END_CLIENT_TICK.register(DoorHighlight::tick);
        ClientPlayConnectionEvents.JOIN.register((handler, sender, mc) -> { reset(); world = null; });
        ClientPlayConnectionEvents.DISCONNECT.register((handler, mc) -> { reset(); world = null; });
        ClientReceiveMessageEvents.GAME.register((message, overlay) -> {
            if (overlay) return;
            String line = com.endsight.zealots.Zealots.strip(message.getString()).trim();
            // A proxy can reuse the same world for the next run. World identity alone
            // would then leave doors from rooms visited in the previous run visible.
            if (DungeonContext.startsRun(line) || line.startsWith("Warping to") || line.startsWith("Sending you to")
                    || line.startsWith("Moving you to") || line.startsWith("Teleporting to")) reset();
        });
    }

    private static void reset() {
        visited = 0;
        doors = List.of();
        seams.clear();
        countdown = 0;
        inDungeon = false;
    }

    private static void tick(Minecraft mc) {
        if (mc.level != world) {
            world = mc.level;
            reset();
        }
        if (mc.player == null || mc.level == null || !DungeonContext.active()) {
            if (inDungeon) reset();
            return;
        }
        inDungeon = true;
        if (!enabled) {
            doors = List.of();
            return;
        }
        // Twice a second keeps opened doors from lingering without scanning every frame.
        if (--countdown <= 0) {
            countdown = 10;
            Level level = mc.level;
            RoomGlow.Seams joined = (i, j, alongX) -> seam(level, i, j, alongX);
            visited |= RoomGlow.around(mc.player.getX(), mc.player.getZ(), joined);
            long seen = DoorHighlightLogic.seen(visited, space(level), (i, j) -> RoomGlow.flood(i, j, joined));
            doors = DoorHighlightLogic.doors(blocks(level), seen);
        }
        // The tick collector feeds the next extracted frame. Render-stage submissions
        // arrive after that snapshot and can leave a detected door without a box.
        draw();
    }

    private static boolean seam(Level level, int i, int j, boolean alongX) {
        int key = (i * RoomGlow.CELLS + j) * 2 + (alongX ? 1 : 0);
        Boolean known = seams.get(key);
        if (known != null) return known;
        Boolean read = DungeonGrid.seam(level, i, j, alongX);
        // An unloaded seam is unknown; keep asking once its chunks arrive.
        if (read == null) return false;
        seams.put(key, read);
        return read;
    }

    private static void draw() {
        Minecraft mc = Minecraft.getInstance();
        if (!enabled || doors.isEmpty() || mc.player == null || mc.level != world || !DungeonContext.active()) return;
        for (Door d : doors) {
            AABB box = box(d);
            // A dark edge under the coloured line: a line alone in one colour vanished either
            // on grey stone brick (seen through the wall) or on the coal itself, by colour.
            Gizmos.cuboid(box, GizmoStyle.strokeAndFill(EDGE, 5f, 0)).setAlwaysOnTop();
            Gizmos.cuboid(box, GizmoStyle.strokeAndFill(line(d.kind()), 2f, fill(d.kind()))).setAlwaysOnTop();
        }
        drawTracer();
    }

    private static void drawTracer() {
        Minecraft mc = Minecraft.getInstance();
        if (!enabled || !tracer || doors.isEmpty() || mc.level != world) return;
        Vec3 eye = mc.gameRenderer.getMainCamera().position();
        Door d = DoorHighlightLogic.nearest(doors, eye.x, eye.y, eye.z);
        if (d == null) return;
        Vec3 from = com.endsight.visual.Tracer.from(mc);
        Vec3 to = new Vec3(d.centreX(), d.centreY(), d.centreZ());
        Gizmos.line(from, to, EDGE & 0x70FFFFFF, 5f).setAlwaysOnTop();
        Gizmos.line(from, to, line(d.kind()), 1.8f).setAlwaysOnTop();
    }

    private static final int EDGE = 0xFF101010;

    /**
     * A wither door's line is a light grey and its fill near black, so through a wall it reads
     * as a black door with an edge you can see; mid grey, the first try, was the colour of the
     * stone brick it was drawn over. The blood door is red.
     */
    private static int line(Kind kind) {
        return kind == Kind.BLOOD ? 0xFFFF3030 : 0xFFC8C8D0;
    }

    private static int fill(Kind kind) {
        return kind == Kind.BLOOD ? 0x40FF3030 : 0x80101010;
    }

    private static AABB box(Door d) {
        return new AABB(d.minX(), d.minY(), d.minZ(), d.maxX() + 1, d.maxY() + 1, d.maxZ() + 1).inflate(.02);
    }

    private static DoorHighlightLogic.Space space(Level level) {
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        return (x, y, z) -> DungeonGrid.loaded(level, x, z) && level.getBlockState(pos.set(x, y, z)).isAir();
    }

    /** The world as door blocks, skipping chunks the server has not sent. */
    private static DoorHighlightLogic.Blocks blocks(Level level) {
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        return (x, y, z) -> {
            if (!DungeonGrid.loaded(level, x, z)) return null;
            BlockState s = level.getBlockState(pos.set(x, y, z));
            if (s.is(Blocks.COAL_BLOCK)) return Kind.WITHER;
            if (s.is(Blocks.RED_TERRACOTTA)) return Kind.BLOOD;
            return null;
        };
    }
}
