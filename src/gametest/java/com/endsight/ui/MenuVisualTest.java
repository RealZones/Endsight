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
            if (System.getenv("ENDSIGHT_README_SHOTS") != null) {
                readmeShots(context);
                return;
            }
            if (System.getenv("ENDSIGHT_SWITCH_SHOTS") != null) {
                switchShots(context);
                return;
            }
            if (System.getenv("ENDSIGHT_USE_SHOTS") != null) {
                useIt(context);
                return;
            }
            if (System.getenv("ENDSIGHT_EVERY_PAGE") != null) {
                // On its own, so looking over the pages does not wait for the checks below.
                if (System.getenv("ENDSIGHT_LOGO_SHOTS") != null) logoShots(context);
                everyPage(context);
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
            if (System.getenv("ENDSIGHT_LOGO_SHOTS") != null) logoShots(context);
            context.runOnClient(mc -> mc.setScreen(null));
            cost(context);
            System.out.println("MENU VISUAL CHECKS DONE");
        }
    }

    /** The logo takes its colours from the palette, so it is looked at in every one, then at the other GUI scales. */
    private static void logoShots(ClientGameTestContext context) {
        context.getInput().resizeWindow(WINDOWS[0][0], WINDOWS[0][1]);
        for (Palette palette : Theme.palettes()) {
            context.runOnClient(mc -> Theme.set(palette));
            view(context, "logo-" + palette.name().toLowerCase().replace(' ', '-'), ModuleRegistry.FAVORITES, null);
        }
        context.runOnClient(mc -> mc.setScreen(EndsightScreen.playing(EndsightClient.registry())));
        context.waitTicks(10);
        context.takeScreenshot("logo-playing");
        // Around the logo, then out at the far corner: the pupil has to follow and stay in the iris.
        for (int[] at : new int[][]{{250, 150}, {330, 60}, {420, 190}, {295, 320}, {1900, 1000}}) {
            context.getInput().setCursorPos(at[0], at[1]);
            context.waitTicks(16);
            context.takeScreenshot("eye-" + at[0] + "-" + at[1]);
        }
        context.getInput().setCursorPos(1, 1);
        for (int scale : new int[]{1, 3, 4}) {
            context.runOnClient(mc -> { mc.options.guiScale().set(scale); mc.resizeGui(); mc.setScreen(EndsightScreen.playing(EndsightClient.registry())); });
            context.waitTicks(10);
            context.takeScreenshot("logo-playing-gui" + scale);
        }
    }

    private static void click(Minecraft mc, int x, int y, int button) {
        var press = new net.minecraft.client.input.MouseButtonEvent(x, y, new net.minecraft.client.input.MouseButtonInfo(button, 0));
        mc.screen.mouseClicked(press, false);
        if (mc.screen != null) mc.screen.mouseReleased(press);
    }

    private static Object now(Minecraft mc, String name) {
        try { return field(EndsightScreen.class, name).get(mc.screen); }
        catch (ReflectiveOperationException error) { throw new AssertionError(error); }
    }

    private static String sheetValue(Minecraft mc) {
        try { return ((Setting.Choice) field(ControlSheet.class, "choice").get(mc.screen)).get().get(); }
        catch (ReflectiveOperationException error) { throw new AssertionError(error); }
    }

    private static void must(boolean right, String wrong) { if (!right) throw new AssertionError(wrong); }

    private static boolean on(String id) {
        return EndsightClient.registry().all().stream().filter(m -> m.id().equals(id)).findFirst().orElseThrow().isEnabled();
    }

    /** Uses the menu the way a player does, by clicking where things are drawn at 1920x1009, GUI 2. */
    /** Flipping a switch, a picture every 30 ms of it, and that only a flip on screen sparks. */
    private static void switchShots(ClientGameTestContext context) {
        context.getInput().resizeWindow(WINDOWS[0][0], WINDOWS[0][1]);
        int x = (960 - 704) / 2, y = (504 - 388) / 2;
        String id = "storage.forge";
        for (String theme : new String[]{"Crimson Noir", ""}) {
            context.runOnClient(mc -> {
                mc.options.guiScale().set(WINDOWS[0][2]);
                mc.resizeGui();
                if (theme.isEmpty()) Theme.set(Theme.palettes().getFirst());
                else Theme.palettes().stream().filter(p -> p.name().equals(theme)).findFirst().ifPresent(Theme::set);
                new EndsightScreen("Endsight", EndsightClient.registry());
                if (on(id)) EndsightClient.registry().all().stream().filter(m -> m.id().equals(id)).findFirst().orElseThrow().toggle();
                open(mc, "Mining", id);
            });
            context.getInput().setCursorPos(20, 20);
            context.waitTicks(10);
            context.runOnClient(mc -> must(switchOf(mc, id).flipAge() > 5000, "a switch sparked just by being shown"));
            for (boolean to : new boolean[]{true, false}) {
                context.runOnClient(mc -> click(mc, x + 119 + 186 - 25, y + 42 + 27 + 12, 0));
                context.waitTicks(2);
                context.runOnClient(mc -> {
                    must(on(id) == to, "the switch did not flip");
                    must(switchOf(mc, id).flipAge() < 5000, "a clicked switch did not spark");
                });
                for (int i = 0; i < 16; i++) {
                    int age = i * 30;
                    context.runOnClient(mc -> {
                        try {
                            Anim state = switchOf(mc, id);
                            field(Anim.class, "flippedAt").setLong(state, System.currentTimeMillis() - age);
                            field(Anim.class, "startNs").setLong(state, System.nanoTime() - age * 1_000_000L);
                            field(Anim.class, "from").setFloat(state, to ? 0f : 1f);
                            field(Anim.class, "value").setFloat(state, to ? 0f : 1f);
                        } catch (ReflectiveOperationException e) { throw new AssertionError(e); }
                    });
                    context.takeScreenshot("switch-" + (theme.isEmpty() ? "b" : "a") + (to ? "-1on-" : "-2off-") + (i < 10 ? "0" : "") + i);
                }
            }
            // Changed while another page is showing: its new state, and no sparks, on the way back.
            context.runOnClient(mc -> click(mc, x + 60, y + 42 + 27 * 2 + 10, 0));
            context.waitTicks(12);
            context.runOnClient(mc -> EndsightClient.registry().all().stream().filter(m -> m.id().equals(id)).findFirst().orElseThrow().toggle());
            context.waitTicks(12);
            context.runOnClient(mc -> click(mc, x + 60, y + 42 + 27 * 4 + 10, 0));
            context.waitTicks(3);
            context.runOnClient(mc -> {
                must(switchOf(mc, id).value() == 1f, "a switch changed elsewhere slid on its way back");
                must(switchOf(mc, id).flipAge() > 900, "a switch changed elsewhere sparked on its way back");
            });
            context.waitTicks(8);
            context.takeScreenshot("switch-page-" + (theme.isEmpty() ? "b" : "a"));
        }
        System.out.println("SWITCH CHECKS DONE");
    }

    private static Anim switchOf(Minecraft mc, String id) {
        try {
            return (Anim) ((java.util.Map<?, ?>) field(EndsightScreen.class, "switches").get(mc.screen)).get(id);
        } catch (ReflectiveOperationException e) { throw new AssertionError(e); }
    }

    private static void useIt(ClientGameTestContext context) {
        context.getInput().resizeWindow(WINDOWS[0][0], WINDOWS[0][1]);
        context.runOnClient(mc -> {
            mc.options.guiScale().set(WINDOWS[0][2]);
            mc.resizeGui();
            Theme.palettes().stream().filter(p -> p.name().equals("Crimson Noir")).findFirst().ifPresent(Theme::set);
            new EndsightScreen("Endsight", EndsightClient.registry());   // the first one of a run restores its saved view
            open(mc, ModuleRegistry.FAVORITES, null);
        });
        context.waitTicks(8);
        context.takeScreenshot("use-pinned");
        // The window is 704 by 388 in the middle; these are offsets into it.
        int x = (960 - 704) / 2, y = (504 - 388) / 2;
        context.runOnClient(mc -> click(mc, x + 60, y + 42 + 27 * 4 + 10, 0));
        context.waitTicks(8);
        context.runOnClient(mc -> must("Mining".equals(now(mc, "category")), "the rail did not open Mining"));

        // A switch in the list turns the feature off and back without leaving the page.
        boolean[] was = new boolean[1];
        context.runOnClient(mc -> { was[0] = on("storage.forge"); click(mc, x + 119 + 186 - 22, y + 42 + 27 + 12, 0); });
        context.waitTicks(8);
        context.runOnClient(mc -> {
            must(on("storage.forge") != was[0], "the switch in the list did nothing");
            must("storage.forge".equals(now(mc, "expandedId")), "the page beside the switch was about something else");
            click(mc, x + 119 + 186 - 22, y + 42 + 27 + 12, 0);
        });
        context.waitTicks(4);
        context.runOnClient(mc -> {
            must(on("storage.forge") == was[0], "the switch did not go back");
            click(mc, x + 119 + 60, y + 42 + 27 + 12, 1);
        });
        context.waitTicks(4);
        context.takeScreenshot("use-pin");
        context.runOnClient(mc -> {
            must(EndsightClient.registry().favorite("storage.forge"), "right-click did not pin");
            click(mc, x + 119 + 60, y + 42 + 27 + 12, 1);
            must(!EndsightClient.registry().favorite("storage.forge"), "right-click did not unpin");
        });

        // Features again, while already there, is every feature in one list.
        context.runOnClient(mc -> click(mc, x + 212, y + 17, 0));
        context.waitTicks(8);
        context.takeScreenshot("use-all-features");
        context.runOnClient(mc -> must(now(mc, "category") == null, "Features did not list everything"));

        // Playing keeps the window, and coming back finds the page you left.
        context.runOnClient(mc -> { open(mc, "Inventory", "storage.recipes"); });
        context.waitTicks(3);
        context.runOnClient(mc -> click(mc, x + 150, y + 17, 0));
        context.waitTicks(3);
        for (String activity : new String[]{"Slayer", "Dungeons", ""}) {
            context.runOnClient(mc -> {
                try {
                    field(EndsightScreen.class, "activity").set(mc.screen, activity);
                    var resolve = EndsightScreen.class.getDeclaredMethod("resolve");
                    resolve.setAccessible(true);
                    resolve.invoke(mc.screen);
                } catch (ReflectiveOperationException error) { throw new AssertionError(error); }
            });
            context.waitTicks(8);
            context.takeScreenshot("use-playing-" + (activity.isEmpty() ? "nothing" : activity.toLowerCase()));
        }
        context.runOnClient(mc -> click(mc, x + 212, y + 17, 0));
        context.waitTicks(3);
        context.runOnClient(mc -> must("Inventory".equals(now(mc, "category")) && "storage.recipes".equals(now(mc, "expandedId")), "Features forgot the page you left"));

        context.runOnClient(mc -> click(mc, x + 270, y + 17, 0));
        context.waitTicks(8);
        context.takeScreenshot("use-keys");

        // Typing anywhere searches; the page opens on the settings that matched.
        context.runOnClient(mc -> open(mc, "Slayers", "slayer.boss"));
        context.waitTicks(2);
        context.getInput().typeChars("tracer");
        context.waitTicks(8);
        context.takeScreenshot("use-search");
        context.runOnClient(mc -> mc.screen.keyPressed(new KeyEvent(256, 0, 0)));
        context.waitTicks(3);
        context.runOnClient(mc -> must("slayer.boss".equals(now(mc, "expandedId")), "clearing a search lost the page"));
        context.getInput().typeChars("zzqq");
        context.waitTicks(4);
        context.takeScreenshot("use-search-nothing");
        context.runOnClient(mc -> mc.screen.keyPressed(new KeyEvent(256, 0, 0)));

        // The strip along the bottom: hover says what it does, Tab reaches it after the settings.
        // A tracker shows a key chip only once it has a key, so give it one to change.
        context.runOnClient(mc -> { Keybinds.set("module.zealot.tracker", 89); open(mc, "The End", "zealot.tracker"); });
        context.getInput().setCursorPos((x + 119 + 186 + 130) * 2, (y + 388 - 18) * 2);
        context.waitTicks(8);
        context.takeScreenshot("use-strip-hover");
        context.runOnClient(mc -> { for (int i = 0; i < 5; i++) mc.screen.keyPressed(new KeyEvent(258, 0, 0)); });
        context.waitTicks(4);
        context.takeScreenshot("use-strip-keyboard");
        // The chip beside the switch takes a key.
        int[] chip = {x + 704 - 1 - 16 - 32 - 20, y + 35 + 23};
        context.runOnClient(mc -> click(mc, chip[0], chip[1], 0));
        context.waitTicks(3);
        context.takeScreenshot("use-binding");
        context.runOnClient(mc -> {
            must("module.zealot.tracker".equals(now(mc, "binding")), "the key chip did not listen");
            mc.screen.keyPressed(new KeyEvent(90, 0, 0));
            must(Keybinds.get("module.zealot.tracker") == 90, "the key did not stick");
            Keybinds.clear("module.zealot.tracker");
        });
        // A page's one switch, then the dropdown it opens over.
        context.runOnClient(mc -> open(mc, "General", "page.playerHud"));
        context.waitTicks(3);
        context.runOnClient(mc -> click(mc, x + 704 - 1 - 16 - 10, y + 35 + 22, 0));
        context.waitTicks(8);
        context.takeScreenshot("use-page-off");
        context.runOnClient(mc -> {
            must(!on("hud.armor") && !on("hud.activePet") && !on("visual.cooldowns"), "the page switch left something running");
            click(mc, x + 704 - 1 - 16 - 10, y + 35 + 22, 0);
            must(on("hud.armor") && on("hud.activePet") && !on("hud.stats"), "the page switch did not bring back the same mix");
            open(mc, "Alerts", "dragon.loot");
        });
        context.waitTicks(4);
        context.runOnClient(mc -> click(mc, x + 704 - 1 - 16 - 20, y + 151, 0));
        context.waitTicks(8);
        context.takeScreenshot("use-dropdown");
        // The list opens over the menu. Clicking away keeps the value; clicking a row takes it.
        String[] tier = new String[1];
        context.runOnClient(mc -> {
            must(mc.screen instanceof ControlSheet, "the value did not open its list");
            tier[0] = sheetValue(mc);
            click(mc, 6, 6, 0);
            must(mc.screen instanceof EndsightScreen && "dragon.loot".equals(now(mc, "expandedId")), "clicking away did not go back to the page");
        });
        context.waitTicks(3);
        context.runOnClient(mc -> click(mc, x + 704 - 1 - 16 - 20, y + 151, 0));
        context.waitTicks(3);
        context.runOnClient(mc -> {
            must(tier[0].equals(sheetValue(mc)), "clicking away changed the value");
            mc.screen.keyPressed(new KeyEvent(265, 0, 0));
            mc.screen.keyPressed(new KeyEvent(257, 0, 0));
            must(mc.screen instanceof EndsightScreen, "Enter did not close the list");
        });
        context.waitTicks(3);
        context.runOnClient(mc -> click(mc, x + 704 - 1 - 16 - 20, y + 151, 0));
        context.waitTicks(3);
        context.runOnClient(mc -> {
            must(!tier[0].equals(sheetValue(mc)), "Enter did not take the row above");
            mc.screen.keyPressed(new KeyEvent(256, 0, 0));
            open(mc, "Slayers", "page.slayerTracking");
        });
        context.waitTicks(3);
        context.runOnClient(mc -> click(mc, x + 119 + 186 + 16 + 20, y + 388 - 20, 0));
        context.waitTicks(6);
        context.takeScreenshot("use-confirm");
        context.runOnClient(mc -> { must(mc.screen instanceof ControlSheet, "Reset did not ask first"); mc.screen.keyPressed(new KeyEvent(256, 0, 0)); });
        // The text editor and the drop list open over the page too, and Cancel changes nothing.
        context.runOnClient(mc -> open(mc, "Alerts", "dragon.loot"));
        context.waitTicks(3);
        context.runOnClient(mc -> click(mc, x + 704 - 1 - 16 - 16, y + 117, 0));
        context.waitTicks(6);
        context.getInput().typeChars("zz");
        context.waitTicks(2);
        context.takeScreenshot("use-text-editor");
        context.runOnClient(mc -> {
            must(mc.screen instanceof TextSettingScreen, "the value did not open its editor");
            click(mc, 480 + 180 - 14 - 41, 252 + 59 - 22, 0);
            must(mc.screen instanceof TextSettingScreen, "Save took a value that is not a number");
            click(mc, 480 + 180 - 14 - 82 - 6 - 41, 252 + 59 - 22, 0);
            must(mc.screen instanceof EndsightScreen, "Cancel did not go back");
        });
        context.waitTicks(3);
        context.runOnClient(mc -> click(mc, x + 119 + 186 + 16 + 20, y + 388 - 20, 0));
        context.waitTicks(6);
        context.takeScreenshot("use-pick-drops");
        context.runOnClient(mc -> { must(mc.screen.getClass().getSimpleName().equals("DropPickerScreen"), "Pick drops did not open"); mc.screen.keyPressed(new KeyEvent(256, 0, 0)); });
        context.runOnClient(mc -> com.endsight.hud.HudPlacementScreen.open());
        context.waitTicks(6);
        context.takeScreenshot("use-edit-hud");
        // The eye watching the mouse go once round the menu, a picture a tick, to be seen moving.
        context.runOnClient(mc -> open(mc, "Slayers", "slayer.boss"));
        context.waitTicks(10);
        for (int i = 0; i < 48; i++) {
            double angle = Math.PI * 2 * i / 48;
            context.getInput().setCursorPos(298 + Math.cos(angle) * 330, 150 + Math.sin(angle) * 230);
            context.waitTicks(1);
            context.takeScreenshot("clip-" + (i < 10 ? "0" : "") + i);
        }
        context.runOnClient(mc -> mc.setScreen(null));
        System.out.println("USE CHECKS DONE");
    }

    /** Every feature and every tab, photographed, and every line that does not fit its row listed by name. */
    private static void everyPage(ClientGameTestContext context) {
        context.runOnClient(mc -> Theme.palettes().stream().filter(p -> p.name().equals("Crimson Noir")).findFirst().ifPresent(Theme::set));
        // One size a run ("small" is 640x360 units), so each look comes back in about a minute.
        for (int[] window : new int[][]{WINDOWS[System.getenv("ENDSIGHT_EVERY_PAGE").equals("small") ? 3 : 0]}) {
            context.getInput().resizeWindow(window[0], window[1]);
            context.runOnClient(mc -> { mc.options.guiScale().set(window[2]); mc.resizeGui(); });
            context.waitTicks(4);
            var pages = new java.util.ArrayList<String[]>();
            context.runOnClient(mc -> {
                System.out.println("CATEGORIES " + EndsightClient.registry().categories());
                EndsightClient.registry().grouped(null, "").forEach((category, modules) -> modules.forEach(m -> {
                    int tabs = m.hasSettings() ? FeatureTabs.forPage(m).size() : 1;
                    System.out.println("PAGE " + category + " | " + m.id() + " | " + m.title() + " | " + m.description() + " | tabs " + tabs + " | switch " + m.togglable());
                    for (int i = 0; i < tabs; i++) pages.add(new String[]{category, m.id(), "" + i});
                }));
                int tabs = FeatureTabs.forPage(EndsightScreen.appearance()).size();
                for (int i = 0; i < tabs; i++) pages.add(new String[]{"@appearance", "ui.appearance", "" + i});
            });
            for (String[] page : pages) {
                context.runOnClient(mc -> open(mc, page[0], page[1]));
                context.waitTicks(1);
                context.runOnClient(mc -> {
                    try { field(EndsightScreen.class, "tab").setInt(mc.screen, Integer.parseInt(page[2])); }
                    catch (ReflectiveOperationException error) { throw new AssertionError(error); }
                });
                context.waitTicks(4);
                context.runOnClient(mc -> cramped(mc, window[0] + " " + page[1] + "#" + page[2]));
                context.takeScreenshot("page-" + page[1] + "-" + page[2]);
            }
        }
    }

    private static void cramped(Minecraft mc, String page) {
        try {
            Object editor = field(EndsightScreen.class, "editor").get(mc.screen);
            if (editor == null) return;
            var room = SettingsScreen.class.getDeclaredMethod("controlWidth", Class.forName(SettingsScreen.class.getName() + "$Row"));
            room.setAccessible(true);
            for (Object row : (java.util.List<?>) field(SettingsScreen.class, "rows").get(editor)) {
                Setting s = (Setting) field(row.getClass(), "setting").get(row);
                if (s instanceof Setting.Section || s instanceof Setting.Note || s instanceof Setting.Binds || s instanceof Setting.Command) continue;
                int space = field(row.getClass(), "w").getInt(row) - (int) room.invoke(editor, row) - 10;
                int need = mc.font.width(s.description());
                if (need > space || mc.font.width(s.label()) > space)
                    System.out.println("LONG " + page + " | " + s.label() + " | " + need + ">" + space + " | " + s.description());
            }
        } catch (ReflectiveOperationException error) { throw new AssertionError(error); }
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
        private final java.util.List<Long> each = new java.util.ArrayList<>();
        Timed() { super("Endsight", EndsightClient.registry()); }
        @Override public void extractRenderState(net.minecraft.client.gui.GuiGraphicsExtractor g, int mx, int my, float delta) {
            long before = allocated(), start = System.nanoTime();
            super.extractRenderState(g, mx, my, delta);
            if (++frames <= 30) return;
            long took = System.nanoTime() - start;
            nanos += took;
            each.add(took);
            bytes += allocated() - before;
        }
        String report() {
            int counted = Math.max(1, frames - 30);
            java.util.Collections.sort(each);
            // The middle frame too: one slow frame while the PC is busy moves the average a lot.
            return counted + " frames, " + nanos / counted / 1000 + " us (middle " + (each.isEmpty() ? 0 : each.get(each.size() / 2) / 1000) + "), " + bytes / counted / 1024 + " KB per frame";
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

    /** The menu picture in the README, in the violet the page's badges use. */
    private static void readmeShots(ClientGameTestContext context) {
        context.getInput().resizeWindow(WINDOWS[0][0], WINDOWS[0][1]);
        context.runOnClient(mc -> Theme.palettes().stream().filter(p -> p.name().equals("Midnight Violet"))
                .findFirst().ifPresent(Theme::set));
        context.getInput().setCursorPos(1900, 1000);
        // The first menu of a session goes back to the page you left it on, so spend that one here.
        context.runOnClient(mc -> open(mc, null, null));
        context.waitTicks(2);
        view(context, "readme-starfall", "The End", "tracker.starfall");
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
