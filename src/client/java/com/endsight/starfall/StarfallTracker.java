package com.endsight.starfall;

import com.endsight.Servers;
import com.endsight.dragons.DropPricesScreen;
import com.endsight.hud.Alerts;
import com.endsight.hud.HudLayout;
import com.endsight.qol.NpcPrices;
import com.endsight.ui.Module;
import com.endsight.ui.Setting;
import com.endsight.zealots.Zealots;
import com.google.gson.Gson;
import net.fabricmc.fabric.api.client.command.v2.ClientCommandRegistrationCallback;
import net.fabricmc.fabric.api.client.command.v2.ClientCommands;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientLifecycleEvents;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.message.v1.ClientReceiveMessageEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry;
import net.fabricmc.fabric.api.client.screen.v1.ScreenEvents;
import net.fabricmc.fabric.api.client.screen.v1.ScreenMouseEvents;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.ChatScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.world.entity.player.Inventory;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

public final class StarfallTracker {
    private StarfallTracker() { }

    private static final String ID = "tracker.starfall";
    private static boolean enabled = true, showBoost = true, includePickups = true;
    private static boolean castAlert = true;
    static final StarfallSignals signals = new StarfallSignals();
    static boolean details = true;
    static long collectedAt;
    private static String hud = "On hunt";
    static String prices = "Median";
    static StarfallLedger ledger = new StarfallLedger(new StarfallLedger.History());
    static boolean historySafe = true, dirty;
    private static long savedAt;
    private static Path file;
    private static Object level;
    private static Screen guideScreen;
    private static int guideSlots;
    private static boolean guideOpen;

    public static Module module() {
        return new Module(ID, "Starfall Tracker", "Stars, Dragonfall and rare drops.",
                "The End", () -> enabled, v -> { enabled = v; if (!v) leave(); }, List.of(
                new Setting.Action("Hunt journal", "Review encounters, loot and guarantees with /esstarfall.", "Open", StarfallTracker::open),
                new Setting.Toggle("Star nametags", "A number and distance over each star.",
                        () -> StarfallTags.enabled, v -> { StarfallTags.enabled = v; if (!v) StarfallTags.clear(); }),
                new Setting.Slider("Nametag size", "Number and distance together.", 70, 160, 5,
                        () -> StarfallTags.size, v -> StarfallTags.size = v, "%"),
                new Setting.Toggle("Cast now", "A short cue after the last star.",
                        () -> castAlert, v -> { castAlert = v; if (!v) signals.clear(); }),
                new Setting.Choice("HUD", "Hide after a minute, stay, or journal only.",
                        List.of("On hunt", "Always", "Hidden"), () -> hud, v -> hud = v),
                new Setting.Toggle("Details", "Also show runs and pace.", () -> details, v -> details = v),
                new Setting.Toggle("Dragonfall", "Show the remaining Magic Find boost during hunts.", () -> showBoost, v -> showBoost = v),
                new Setting.Toggle("Creature pickups", "Count items you gain as a creature appears.",
                        () -> includePickups, v -> { includePickups = v; if (!v) ledger.cancelPickups(); }),
                new Setting.Choice("Prices", "Value of loot without a custom price.", NpcPrices.MARKET_MODES, () -> prices, v -> prices = v),
                new Setting.Action("Drop prices", "Set a value for each Starfall item.", "Edit", DropPricesScreen::openStarfall),
                new Setting.Action("Reset session", "Keep all-time totals and the last guide from Orion.", "Reset", () -> {
                    ledger.resetSession();
                    signals.clear();
                }),
                new Setting.Note("Guide", () -> "Open /starfall to refresh kill counts and guarantees. Click a reward in the journal to pin it.")));
    }

    public static Map<String, Integer> dropCounts() {
        var loot = ledger.history.total.loot;
        loot.keySet().forEach(NpcPrices::track);
        return Map.copyOf(loot);
    }

    public static void init() {
        ClientPlayConnectionEvents.JOIN.register((handler, sender, client) -> {
            leave();
            if (Servers.active()) account(client);
        });
        ClientPlayConnectionEvents.DISCONNECT.register((handler, client) -> { leave(); save(); });
        ClientLifecycleEvents.CLIENT_STOPPING.register(client -> save());
        ClientReceiveMessageEvents.GAME.register(StarfallTracker::message);
        ClientReceiveMessageEvents.GAME_CANCELED.register(StarfallTracker::message);
        ClientTickEvents.END_CLIENT_TICK.register(StarfallTracker::tick);
        HudLayout.register(ID, "Starfall Tracker", .008f, .022f, StarfallHud::draw);
        HudElementRegistry.addLast(Identifier.fromNamespaceAndPath("endsight", "starfall"), (g, delta) -> {
            Minecraft mc = Minecraft.getInstance();
            if (!inWorld(mc)) return;
            long now = System.currentTimeMillis();
            if (castAlert && signals.visible(now)) {
                if (!com.endsight.hud.HudFocus.enabled || !com.endsight.hud.Alert.active()) StarfallTags.drawCast(g, mc.font);
            }
            else StarfallTags.draw(g, mc, delta.getGameTimeDeltaPartialTick(true));
            if (visible(mc)) HudLayout.draw(ID, g, mc.font, false);
        });
        ScreenEvents.AFTER_INIT.register((mc, screen, width, height) -> {
            if (!(screen instanceof ChatScreen) || !HudLayout.interactiveScreen(screen)) return;
            // Chat drag consumes a release after movement. Only a plain click opens the journal.
            ScreenMouseEvents.allowMouseRelease(screen).register((s, click) -> {
                if (click.button() != 0 || !visible(mc)) return true;
                int[] box = HudLayout.bounds(ID);
                if (box == null || click.x() < box[0] || click.x() >= box[0] + box[2]
                        || click.y() < box[1] || click.y() >= box[1] + 13 * HudLayout.scale(ID)) return true;
                open();
                return false;
            });
        });
        ClientCommandRegistrationCallback.EVENT.register((dispatcher, context) ->
                dispatcher.register(ClientCommands.literal("esstarfall").executes(c -> {
                    if (!Servers.active()) return 0;
                    Minecraft.getInstance().schedule(StarfallTracker::open);
                    return 1;
                })));
    }

    static boolean inWorld(Minecraft mc) {
        return enabled && mc.player != null && mc.level != null && Servers.active() && !mc.options.hideGui
                && (mc.screen == null || mc.screen instanceof ChatScreen);
    }

    /** Includes the pause after star four. A pinned HUD or an island-wide boost alone isn't a hunt. */
    public static boolean hunting(long now) {
        return enabled && ledger.recent(now);
    }

    private static boolean visible(Minecraft mc) {
        return inWorld(mc) && !hud.equals("Hidden") && (hud.equals("Always") || hunting(System.currentTimeMillis()));
    }

    /** Vanilla sends two separate lines. Keep unrelated titles, including simultaneous loot, untouched. */
    public static boolean replaceCompletion(Component text) {
        if (!enabled || !castAlert || text == null || !Servers.active()) return false;
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || mc.level == null) return false;
        String line = plain(text);
        if (StarfallSignals.instruction(line)) return true;
        if (!StarfallSignals.completion(line)) return false;
        checkLevel(mc);
        if (!ledger.boss.isEmpty()) return true;   // the cue comes when the boss falls
        if (signals.complete(System.currentTimeMillis())) Alerts.starfallPing();
        return true;
    }

    private static void open() {
        Minecraft mc = Minecraft.getInstance();
        if (Servers.active() && mc.player != null)
            mc.setScreen(new StarfallScreen(mc.screen instanceof ChatScreen ? null : mc.screen));
    }

    private static void leave() {
        collectedAt = 0;
        ledger.leave();
        signals.clear();
        StarfallTags.clear();
        level = null;
        guideScreen = null;
    }

    private static void checkLevel(Minecraft mc) {
        if (level != mc.level) {
            leave();
            level = mc.level;
        }
    }

    private static String plain(Component component) {
        return Zealots.strip(component.getString()).replace('’', '\'').trim();
    }

    private static void message(Component component, boolean overlay) {
        if (overlay || !enabled || !Servers.active()) return;
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null) return;
        checkLevel(mc);
        long now = System.currentTimeMillis();
        String line = plain(component);
        if (ledger.refused(line)) {
            signals.clear();
            return;
        }
        int before = ledger.stage;
        if (ledger.message(line, now)) {
            if (ledger.stage > before) {
                collectedAt = now;
                if (ledger.stage < ledger.length && com.endsight.hud.HudFocus.enabled)
                    com.endsight.ui.Starlight.collected(ledger.stage);
            }
            dirty = true;
            if (castAlert && signals.result(ledger, now)) Alerts.starfallPing();
            if (ledger.watching(now) && ledger.needsBaseline()) {
                if (includePickups && !(mc.screen instanceof AbstractContainerScreen<?>)) ledger.beginPickups(inventory(mc));
                else ledger.cancelPickups();
            }
        }
    }

    private static Map<String, Integer> inventory(Minecraft mc) {
        Map<String, Integer> counts = new HashMap<>();
        for (var stack : mc.player.getInventory().getNonEquipmentItems()) {
            if (!stack.isEmpty()) counts.merge(plain(stack.getHoverName()), stack.getCount(), Integer::sum);
        }
        return counts;
    }

    private static void tick(Minecraft mc) {
        long now = System.currentTimeMillis();
        if (dirty && now - savedAt >= 5_000) save();
        if (!enabled || mc.player == null || !Servers.active()) return;
        checkLevel(mc);
        StarfallTags.tick(mc, ledger.recent(now));
        if (mc.screen instanceof AbstractContainerScreen<?> screen) {
            ledger.cancelPickups();
            if (guideScreen != screen) {
                guideScreen = screen;
                guideOpen = plain(screen.getTitle()).equals("Orion's Starfall");
                guideSlots = 0;
            }
            if (guideOpen && (guideSlots == 0 || mc.player.tickCount % 5 == 0)) sync(screen, now);
        } else {
            guideScreen = null;
            if (ledger.watching(now) && mc.player.tickCount % 2 == 0)
                dirty |= ledger.pickups(inventory(mc), now);
        }
    }

    private static void sync(AbstractContainerScreen<?> screen, long now) {
        List<StarfallGuide> found = new ArrayList<>();
        for (var slot : screen.getMenu().slots) {
            if (slot.container instanceof Inventory) continue;
            var stack = slot.getItem();
            var lore = stack.get(DataComponents.LORE);
            if (stack.isEmpty() || lore == null) continue;
            var info = StarfallGuide.read(plain(stack.getHoverName()), lore.lines().stream().map(StarfallTracker::plain).toList());
            if (info != null) found.add(info);
        }
        // The title arrives before the slots. Do not erase a previously complete guide during that gap.
        if (found.isEmpty() || found.size() < Math.max(guideSlots, ledger.history.guide.size())) return;
        if (guideSlots == 0 || !ledger.history.guide.equals(found)) {
            guideSlots = found.size();
            ledger.history.guide = List.copyOf(found);
            ledger.history.synced = now;
            ledger.history.sinceGuide.clear();
            if (ledger.history.target() == null) ledger.history.pinned = "";
            dirty = true;
        }
    }

    static long boostSeconds(long now) {
        return showBoost ? Math.max(0, (ledger.boostUntil - now + 999) / 1000) : 0;
    }

    static void pin(String name) {
        ledger.history.pinned = ledger.history.pinned.equals(name) ? "" : name;
        dirty = true;
    }

    private static void account(Minecraft mc) {
        Path path = FabricLoader.getInstance().getConfigDir().resolve("endsight/starfall/" + mc.getUser().getProfileId() + ".json");
        if (path.equals(file)) return;
        save();
        file = path;
        historySafe = true;
        dirty = false;
        ledger = new StarfallLedger(new StarfallLedger.History());
        if (!Files.isRegularFile(file)) return;
        try {
            var data = new Gson().fromJson(Files.readString(file), StarfallLedger.History.class);
            if (data == null || !data.valid()) throw new IllegalArgumentException("Invalid Starfall history");
            ledger = new StarfallLedger(data);
        } catch (Exception e) {
            historySafe = false;
            System.err.println("[Endsight] Preserving unreadable Starfall history. " + e);
        }
    }

    private static void save() {
        if (!dirty || !historySafe || file == null) return;
        savedAt = System.currentTimeMillis();
        try {
            Files.createDirectories(file.getParent());
            Path temp = file.resolveSibling(file.getFileName() + ".tmp");
            Files.writeString(temp, new Gson().toJson(ledger.history));
            try { Files.move(temp, file, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING); }
            catch (java.nio.file.AtomicMoveNotSupportedException e) { Files.move(temp, file, StandardCopyOption.REPLACE_EXISTING); }
            dirty = false;
        } catch (Exception e) { System.err.println("[Endsight] Could not save Starfall history. " + e); }
    }
}
