package com.endsight.ui;

import com.endsight.EndsightClient;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.minecraft.client.Minecraft;
import net.minecraft.client.input.KeyEvent;

/** Grouped settings pages as the browser draws them, then the whole menu at the sizes people really play at. */
public final class MenuVisualTest implements FabricClientGameTest {
    /** Window, GUI scale. The first is Fear's: a maximized 1080p window under the taskbar. */
    private static final int[][] WINDOWS = {{1920, 1009, 2}, {2560, 1369, 2}, {1920, 1009, 3}, {1280, 720, 2}, {854, 480, 2}};

    @Override public void runTest(ClientGameTestContext context) {
        context.getInput().resizeWindow(1280, 800);
        try (var world = context.worldBuilder().create()) {
            world.getServer().runCommand("time set noon");
            context.runOnClient(mc -> {
                mc.options.guiScale().set(2);
                mc.options.renderDistance().set(2);
                mc.resizeGui();
            });
            if (System.getenv("ENDSIGHT_PRICES_SHOTS") != null) {
                pricesShots(context);
                return;
            }
            if (System.getenv("ENDSIGHT_MARKET_PROBE") != null) {
                // Network-dependent, so a probe to read by eye rather than a check that can fail CI.
                context.runOnClient(mc -> com.endsight.qol.NpcPrices.priceInfo("Golden Eye", "Median"));
                context.waitTicks(300);
                context.runOnClient(mc -> {
                    for (String item : new String[]{"Golden Eye", "Rift Pass", "Summoning Eye", "Warden Catalyst", "Goop", "Crypt Cache"})
                        for (String mode : com.endsight.qol.NpcPrices.MARKET_MODES)
                            System.out.println("MARKET " + item + " / " + mode + " = " + com.endsight.qol.NpcPrices.priceInfo(item, mode));
                });
                return;
            }
            if (System.getenv("ENDSIGHT_DROPDOWN_SHOTS") != null) {
                dropdownShots(context);
                return;
            }
            for (String page : new String[]{"slayer tracking", "countdowns", "boss indicators"}) {
                context.runOnClient(mc -> mc.setScreen(new EndsightScreen("Endsight", EndsightClient.registry())));
                context.waitTicks(2);
                context.runOnClient(mc -> {
                    for (int i = 0; i < 30; i++) mc.screen.keyPressed(new KeyEvent(259, 0, 0));
                });
                context.getInput().typeChars(page);
                context.waitTicks(2);
                // Enter opens the first result, the way a player gets to a page from search.
                context.runOnClient(mc -> mc.screen.keyPressed(new KeyEvent(257, 0, 0)));
                context.waitTicks(10);
                context.takeScreenshot("menu-" + page.replace(' ', '-'));
            }
            context.runOnClient(mc -> {
                mc.screen.keyPressed(new KeyEvent(256, 0, 0));
                Theme.palettes().stream().filter(p -> p.name().equals("Midnight Violet")).findFirst().ifPresent(Theme::set);
                // Through the real KeyMapping, which is what opens the menu and what Controls shows.
                Keybinds.set(Keybinds.OPEN_MENU, 295);
                if (Keybinds.get(Keybinds.OPEN_MENU) != 295) throw new AssertionError("The menu key did not change");
                Keybinds.set(Keybinds.OPEN_MENU, Keybinds.mouse(3));
                if (Keybinds.get(Keybinds.OPEN_MENU) != Keybinds.mouse(3)) throw new AssertionError("The menu key did not take a mouse button");
                Keybinds.clear(Keybinds.OPEN_MENU);
                if (Keybinds.get(Keybinds.OPEN_MENU) != 344) throw new AssertionError("Clearing the menu key did not restore Right Shift");
            });
            for (int[] window : WINDOWS) {
                context.getInput().resizeWindow(window[0], window[1]);
                context.runOnClient(mc -> { mc.options.guiScale().set(window[2]); mc.resizeGui(); });
                context.waitTicks(4);
                String size = window[0] + "x" + window[1] + "-gui" + window[2];
                view(context, size + "-favorites", ModuleRegistry.FAVORITES, null);
                view(context, size + "-inventory", "Inventory", "page.previews");
                if (window == WINDOWS[0]) {
                    view(context, size + "-appearance", "@appearance", "ui.appearance");
                    // The bottom of the opacity slider, over a bright sky: still has to read.
                    context.runOnClient(mc -> Theme.panelOpacity(.6f));
                    view(context, size + "-opacity-60", "Inventory", "page.previews");
                    context.runOnClient(mc -> Theme.panelOpacity(Theme.DEFAULT_OPACITY));
                    context.runOnClient(mc -> {
                        for (var bind : java.util.Map.of("module.zealot.tracker", 90, "module.dragon.bossdrops", 293).entrySet())
                            Keybinds.set(bind.getKey(), bind.getValue());
                    });
                    view(context, size + "-keybinds", "@keybinds", "ui.keybinds");
                    context.runOnClient(mc -> showAllKeys(true));
                    view(context, size + "-keybinds-all", "@keybinds", "ui.keybinds");
                    context.runOnClient(mc -> showAllKeys(false));
                }
            }
            context.runOnClient(mc -> mc.setScreen(null));
            cost(context);
            System.out.println("MENU VISUAL CHECKS DONE");
        }
    }

    /** What a frame and an idle tick really cost: CPU time and garbage, printed for comparison between builds. */
    private static void cost(ClientGameTestContext context) {
        context.getInput().resizeWindow(WINDOWS[0][0], WINDOWS[0][1]);
        context.runOnClient(mc -> { mc.options.guiScale().set(WINDOWS[0][2]); mc.resizeGui(); });
        context.waitTicks(4);
        for (String[] page : new String[][]{{ModuleRegistry.FAVORITES, null}, {"Inventory", "page.previews"}}) {
            context.runOnClient(mc -> {
                open(mc, page[0], page[1]);
                mc.setScreen(new Timed());
            });
            context.waitTicks(150);
            context.runOnClient(mc -> System.out.println("COST frame " + page[0] + "/" + page[1] + ": " + ((Timed) mc.screen).report()));
        }
        context.runOnClient(mc -> mc.setScreen(null));
    }

    private static long allocated() {
        return ((com.sun.management.ThreadMXBean) java.lang.management.ManagementFactory.getThreadMXBean()).getCurrentThreadAllocatedBytes();
    }

    /** The browser, timed around its own drawing. The first frames warm up and are left out. */
    private static final class Timed extends EndsightScreen {
        private int frames;
        private long nanos, bytes;
        Timed() { super("Endsight", EndsightClient.registry()); }
        @Override public void extractRenderState(net.minecraft.client.gui.GuiGraphicsExtractor g, int mx, int my, float delta) {
            long before = allocated(), start = System.nanoTime();
            super.extractRenderState(g, mx, my, delta);
            if (++frames <= 30) return;
            nanos += System.nanoTime() - start;
            bytes += allocated() - before;
        }
        String report() {
            int counted = Math.max(1, frames - 30);
            return counted + " frames, " + nanos / counted / 1000 + " us, " + bytes / counted / 1024 + " KB per frame";
        }
    }

    private static void showAllKeys(boolean all) {
        try {
            var field = KeybindsView.class.getDeclaredField("showAll");
            field.setAccessible(true);
            field.set(null, all);
        } catch (ReflectiveOperationException error) { throw new AssertionError(error); }
    }

    /** Lands on a view directly: the browser's own state, not a guess at where its rows ended up. */
    private static void view(ClientGameTestContext context, String name, String category, String expanded) {
        context.runOnClient(mc -> open(mc, category, expanded));
        context.waitTicks(12);
        context.takeScreenshot("look-" + name);
    }

    private static void open(Minecraft mc, String category, String expanded) {
        mc.setScreen(null);
        try {
            set("category", category);
            set("expandedId", expanded);
            set("query", "");
            set("scroll", 0);
        } catch (ReflectiveOperationException error) { throw new AssertionError(error); }
        mc.setScreen(new EndsightScreen("Endsight", EndsightClient.registry()));
    }

    private static void set(String field, Object value) throws ReflectiveOperationException {
        var f = EndsightScreen.class.getDeclaredField(field);
        f.setAccessible(true);
        f.set(null, value);
    }

    /** The Prices choice in both menu styles, and the zealot card priced each way. Needs the network. */
    private static void pricesShots(ClientGameTestContext context) {
        context.getInput().resizeWindow(WINDOWS[0][0], WINDOWS[0][1]);
        context.runOnClient(mc -> {
            mc.options.guiScale().set(WINDOWS[0][2]);
            mc.resizeGui();
            com.endsight.qol.NpcPrices.priceInfo("Golden Eye", "Median");   // starts the market reads
            long now = System.currentTimeMillis();
            try {
                Class<?> z = com.endsight.zealots.ZealotTracker.class;
                setStatic(z, "kills", 2657);
                setStatic(z, "sinceSpecial", 133);
                setStatic(z, "golden", 5);
                setStatic(z, "riftPasses", 2);
                setStatic(z, "eyes", 155);
                setStatic(z, "catalysts", 1);
                setStatic(z, "sessionStart", now - 1_978_000L);
                setStatic(z, "lastActivity", now);
            } catch (ReflectiveOperationException e) { throw new AssertionError(e); }
        });
        context.waitTicks(300);
        for (String mode : new String[]{"Median", "Instasell", "Off"}) {
            context.runOnClient(mc -> {
                mc.setScreen(null);
                try { setStatic(com.endsight.zealots.ZealotTracker.class, "prices", mode); }
                catch (ReflectiveOperationException e) { throw new AssertionError(e); }
            });
            context.waitTicks(4);
            context.takeScreenshot("prices-hud-" + mode.toLowerCase());
        }
        context.runOnClient(mc -> {
            try { setStatic(com.endsight.zealots.ZealotTracker.class, "prices", "Median"); }
            catch (ReflectiveOperationException e) { throw new AssertionError(e); }
            Theme.menuStyle("Pages");
            new EndsightScreen("Endsight", EndsightClient.registry());   // the first one of a run restores its saved view
            open(mc, "The End", "zealot.tracker");
        });
        context.waitTicks(12);
        context.takeScreenshot("prices-pages");
        context.runOnClient(mc -> {
            Theme.menuStyle("Dropdown");
            try {
                @SuppressWarnings("unchecked")
                java.util.Set<String> open = (java.util.Set<String>) field(DropdownScreen.class, "open").get(null);
                open.clear();
                open.add("zealot.tracker");
                open.add("tracker.goopFarm");
            } catch (ReflectiveOperationException e) { throw new AssertionError(e); }
            mc.setScreen(new DropdownScreen(EndsightClient.registry()));
        });
        context.waitTicks(6);
        context.takeScreenshot("prices-dropdown");
        context.runOnClient(mc -> { Theme.menuStyle("Pages"); mc.setScreen(null); });
    }

    /** The dropdown menu and the Rift Goop card, at his real window. */
    private static void dropdownShots(ClientGameTestContext context) {
        context.getInput().resizeWindow(WINDOWS[0][0], WINDOWS[0][1]);
        context.runOnClient(mc -> { mc.options.guiScale().set(WINDOWS[0][2]); mc.resizeGui(); });
        context.waitTicks(4);
        // His live HUD and its readouts, with sample numbers in the two cards being judged.
        context.runOnClient(mc -> {
            mc.setScreen(null);
            long now = System.currentTimeMillis();
            try {
                setStatic(com.endsight.zealots.ZealotTracker.class, "kills", 412);
                setStatic(com.endsight.zealots.ZealotTracker.class, "sinceSpecial", 187);
                setStatic(com.endsight.zealots.ZealotTracker.class, "eyes", 6);
                setStatic(com.endsight.zealots.ZealotTracker.class, "sessionStart", now - 754_000L);
                setStatic(com.endsight.zealots.ZealotTracker.class, "lastActivity", now);
                setStatic(com.endsight.zealots.GoopFarm.class, "watchers", 512);
                setStatic(com.endsight.zealots.GoopFarm.class, "defenders", 455);
                setStatic(com.endsight.zealots.GoopFarm.class, "goop", 3);
                setStatic(com.endsight.zealots.GoopFarm.class, "sessionStart", now - 6_000_000L);
                setStatic(com.endsight.zealots.GoopFarm.class, "lastActivity", now);
            } catch (ReflectiveOperationException e) { throw new AssertionError(e); }
        });
        context.waitTicks(4);
        context.takeScreenshot("dropdown-hud-goop");
        context.runOnClient(mc -> {
            try {
                int[] rare = (int[]) field(com.endsight.zealots.GoopFarm.class, "rare").get(null);
                rare[1] = 1;
            } catch (ReflectiveOperationException e) { throw new AssertionError(e); }
        });
        context.waitTicks(4);
        context.takeScreenshot("dropdown-hud-goop-raredrop");

        context.runOnClient(mc -> {
            Theme.menuStyle("Dropdown");
            mc.setScreen(new DropdownScreen(EndsightClient.registry()));
        });
        context.waitTicks(6);
        context.takeScreenshot("dropdown-menu");
        // Right-click opens a module's settings under it.
        context.runOnClient(mc -> {
            try {
                @SuppressWarnings("unchecked")
                java.util.Set<String> open = (java.util.Set<String>) field(DropdownScreen.class, "open").get(null);
                open.add("slayer.boss");
                open.add("visual.noItemReset");
            } catch (ReflectiveOperationException e) { throw new AssertionError(e); }
        });
        context.waitTicks(6);
        context.takeScreenshot("dropdown-menu-open");
        // A plain click on a header must not pin it: pinning shifted the other columns.
        context.runOnClient(mc -> {
            try {
                var press = new net.minecraft.client.input.MouseButtonEvent(30, 34, new net.minecraft.client.input.MouseButtonInfo(0, 0));
                mc.screen.mouseClicked(press, false);
                mc.screen.mouseReleased(press);
                @SuppressWarnings("unchecked")
                java.util.Map<String, int[]> placed = (java.util.Map<String, int[]>) field(DropdownScreen.class, "placed").get(null);
                if (!placed.isEmpty()) throw new AssertionError("a header click pinned a column: " + placed.keySet());
                // A column left off screen (bigger window, old scroll) must come back in reach.
                placed.put("Slayers", new int[]{5000, -900});
                field(DropdownScreen.class, "scroll").set(mc.screen, 4000);
            } catch (ReflectiveOperationException e) { throw new AssertionError(e); }
        });
        context.waitTicks(3);
        context.runOnClient(mc -> {
            try {
                @SuppressWarnings("unchecked")
                java.util.Map<String, int[]> boxes = (java.util.Map<String, int[]>) field(DropdownScreen.class, "panelBox").get(mc.screen);
                int[] b = boxes.get("Slayers");
                int w = mc.getWindow().getGuiScaledWidth(), h = mc.getWindow().getGuiScaledHeight();
                if (b == null || b[0] < 0 || b[0] + b[2] > w || b[1] < 0 || b[1] > h - 18)
                    throw new AssertionError("a column stayed out of reach: " + java.util.Arrays.toString(b));
                @SuppressWarnings("unchecked")
                java.util.Map<String, int[]> placed = (java.util.Map<String, int[]>) field(DropdownScreen.class, "placed").get(null);
                placed.clear();
            } catch (ReflectiveOperationException e) { throw new AssertionError(e); }
        });
        context.runOnClient(mc -> {
            try { field(DropdownScreen.class, "query").set(null, "goop"); }
            catch (ReflectiveOperationException e) { throw new AssertionError(e); }
            EndsightClient.registry().invalidateSearch();
        });
        context.waitTicks(4);
        context.takeScreenshot("dropdown-search");
        context.runOnClient(mc -> {
            try { field(DropdownScreen.class, "query").set(null, ""); }
            catch (ReflectiveOperationException e) { throw new AssertionError(e); }
            EndsightClient.registry().invalidateSearch();
            com.endsight.hud.HudPlacementScreen.open();
        });
        context.waitTicks(6);
        context.takeScreenshot("dropdown-edit-hud");
        context.runOnClient(mc -> mc.setScreen(new SettingsScreen(mc.screen, "Endsight", EndsightScreen.appearance())));
        context.waitTicks(6);
        context.takeScreenshot("dropdown-appearance");
        context.runOnClient(mc -> { Theme.menuStyle("Pages"); mc.setScreen(null); });
        System.out.println("DROPDOWN SHOTS DONE");
    }

    private static java.lang.reflect.Field field(Class<?> owner, String name) throws ReflectiveOperationException {
        var f = owner.getDeclaredField(name);
        f.setAccessible(true);
        return f;
    }

    private static void setStatic(Class<?> owner, String name, Object value) throws ReflectiveOperationException {
        field(owner, name).set(null, value);
    }
}
