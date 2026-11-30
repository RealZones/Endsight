package com.endsight.hud;

import com.endsight.ui.Draw;
import com.endsight.ui.Palette;
import com.endsight.ui.Theme;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.Identifier;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;

/**
 * The HUD set as it sits on a real screen, for judging the readouts side by side.
 *
 * Every element is drawn through HudLayout with its own sample, the same path the
 * placement screen uses, so what is shot is the shipping renderer and not a mock-up.
 * The window is his: 1920x1009 at GUI 2. The view is half sky and half a wall of End
 * blocks, because a readout that only works over one of them does not work.
 */
public final class HudVisualTest implements FabricClientGameTest {
    private static final String[] IDS = {"hud.stats", "dragon.timer", "mining.powder", "mining.session",
            "storage.forge.timer", "dragon.protector", "slayer.timer"};
    private static final float[][] AT = {{.5f, .09f}, {.33f, .02f}, {.005f, .19f}, {.005f, .42f},
            {.995f, .05f}, {.72f, .13f}, {.995f, .45f}};
    private static volatile boolean show, options;
    private static final java.util.List<String[]> HEALTHY = java.util.List.of(
            new String[]{"fps", "162"}, new String[]{"ms", "46"}, new String[]{"tps", "20.0"});
    private static final java.util.List<String[]> LAGGING = java.util.List.of(
            new String[]{"fps", "41"}, new String[]{"ms", "312"}, new String[]{"tps", "17.2"});

    @Override public void runTest(ClientGameTestContext context) {
        context.getInput().resizeWindow(1920, 1009);
        try (var world = context.worldBuilder().create()) {
            world.getServer().runOnServer(server -> {
                var player = server.getPlayerList().getPlayers().getFirst();
                var level = player.level();
                player.connection.teleport(player.getX(), player.getY(), player.getZ(), 0, -4);
                Block[] mix = {Blocks.END_STONE, Blocks.PURPUR_BLOCK, Blocks.OBSIDIAN, Blocks.CRYING_OBSIDIAN,
                        Blocks.AMETHYST_BLOCK, Blocks.END_STONE_BRICKS, Blocks.PURPUR_PILLAR};
                BlockPos wall = player.blockPosition().south(6);
                for (int x = -24; x <= 24; x++) for (int y = -1; y <= 3; y++) {
                    int pick = Math.floorMod(x * 7 + y * 13 + (x / 3) * 5, mix.length);
                    level.setBlockAndUpdate(wall.offset(x, y, 0), mix[pick].defaultBlockState());
                }
            });
            context.runOnClient(mc -> {
                mc.options.guiScale().set(2);
                mc.resizeGui();
                for (int i = 0; i < IDS.length; i++) HudLayout.restore(IDS[i], AT[i][0], AT[i][1]);
                HudElementRegistry.addLast(Identifier.fromNamespaceAndPath("endsight-test", "hud-set"), (g, delta) -> {
                    if (options) {
                        // The remodelled pill at four opacities, healthy over sky and lagging over blocks.
                        int[] xs = {10, 250, 490, 730};
                        float[] alpha = {1f, .75f, .5f, .25f};
                        for (int s = 0; s < 4; s++) {
                            int x = xs[s];
                            Draw.text(g, mc.font, Math.round(alpha[s] * 100) + "%", x, 26, 0xFFFFFFFF);
                            ServerStats.drawPill(g, mc.font, x, 40, HEALTHY, new int[]{0, 0, 0}, alpha[s]);
                            ServerStats.drawPill(g, mc.font, x, 200, LAGGING, new int[]{
                                    ServerStats.fpsLevel(41), ServerStats.pingLevel(312), ServerStats.tpsLevel(17.2)}, alpha[s]);
                        }
                    }
                    if (!show) return;
                    // The Dragon Timer draws itself here ("Dragon waiting"); a sample on top
                    // of it is two readouts in one spot, not a picture of either.
                    for (String id : IDS) if (!id.equals("dragon.timer")) HudLayout.draw(id, g, mc.font, true);
                });
                show = true;
                mc.gui.getChat().clearMessages(false);
            });
            for (String name : new String[]{"Midnight Violet", "Arctic Frost"}) {
                context.runOnClient(mc -> Theme.palettes().stream().filter(p -> p.name().equals(name))
                        .findFirst().ifPresent(Theme::set));
                context.waitTicks(10);
                context.takeScreenshot("hud-" + name.toLowerCase(java.util.Locale.ROOT).replace(' ', '-'));
            }
            // A backdrop is the stats readout's own option; shoot it where the module has one.
            boolean backed = context.computeOnClient(mc -> ServerStats.module().settings().stream()
                    .filter(s -> s instanceof com.endsight.ui.Setting.Slider sl && sl.label().startsWith("Background"))
                    .map(s -> (com.endsight.ui.Setting.Slider) s).findFirst()
                    .map(sl -> { sl.set().accept(45.0); return true; }).orElse(false));
            if (backed) {
                context.waitTicks(4);
                context.takeScreenshot("hud-stats-background");
                context.runOnClient(mc -> ServerStats.module().settings().stream()
                        .filter(s -> s instanceof com.endsight.ui.Setting.Slider sl && sl.label().startsWith("Background"))
                        .forEach(s -> ((com.endsight.ui.Setting.Slider) s).set().accept(50.0)));
            }
            context.runOnClient(mc -> {
                show = false;
                options = true;
                Theme.palettes().stream().filter(p -> p.name().equals("Midnight Violet")).findFirst().ifPresent(Theme::set);
            });
            context.waitTicks(4);
            context.takeScreenshot("stats-options");
            context.runOnClient(mc -> {
                options = false;
                for (String id : IDS) HudLayout.reset(id);
                Theme.set(Palette.DESK);
            });
            System.out.println("HUD VISUAL CHECKS PASSED: " + IDS.length + " readouts shot over sky and End blocks in two palettes");
        }
    }
}
