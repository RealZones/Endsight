package com.endsight.qol;

import com.endsight.hud.Toast;
import com.endsight.storage.Recipes;
import com.endsight.ui.Module;
import com.endsight.ui.Setting;
import com.endsight.zealots.Zealots;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.message.v1.ClientReceiveMessageEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.FontDescription;
import net.minecraft.network.chat.Style;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import java.util.*;

/** Drop notifications use announcement tiers separately from the editable tracker categories. */
public final class LootAlerts {
    private LootAlerts() { }
    private static boolean enabled = true, flash = true, toast = true, popup = true;
    private static String above = "1m", from = "Never", always = "", never = "";
    private static String sound = "Level up", popupFrom = "Rare", serverMode = "Keep";
    private static final DropPopupGate gate = new DropPopupGate();
    private static final List<Notice> recent = new ArrayList<>();
    private static Notice current;
    private static boolean ownActivation;
    private static boolean ownsAnimation;
    private static String previewDrop = "Phoenix";
    private static ItemStack serverStack = ItemStack.EMPTY;

    private static final class Notice {
        final Drops.Drop drop;
        final long born;
        String tier;
        int colour;
        DropAlertPrices.Quote quote;
        boolean alerted, popped, animated;
        Notice(Drops.Drop drop, String tier, int colour, long born) {
            this.drop = drop; this.tier = tier; this.colour = colour; this.born = born;
            quote = DropAlertPrices.cached(drop.item());
        }
    }

    static String always() { return always; }
    static String never() { return never; }
    static void always(String value) { always = value; }
    static void never(String value) { never = value; }

    public static Module module() {
        return new Module("dragon.loot", "Drop Alerts",
                "Sound, flash and pop-ups on drops.", "Alerts",
                () -> enabled, value -> { enabled = value; if (!value) clear(); }, List.of(
                new Setting.Text("Alert above", "Coins, like 500k or 2.5m. Blank turns it off.",
                        24, () -> above, value -> above = value, value -> value.isBlank() || DropAlertRules.limit(value) != null),
                new Setting.Choice("Also alert from", "This tier and up, at any price.",
                        DropAlertRules.TIERS, () -> from, value -> from = value),
                // The picker is the easy way in; the two text rows below stay for typing
                // and are what the config saves, under their labels.
                new Setting.Action("Pick drops", "Search every listed drop and mark it Always or Never.", "Pick",
                        () -> net.minecraft.client.Minecraft.getInstance().setScreen(
                                new DropPickerScreen(net.minecraft.client.Minecraft.getInstance().screen))),
                new Setting.Text("Always alert for", "Item names, separated by commas.",
                        2000, () -> always, value -> always = value, value -> true),
                new Setting.Text("Never alert for", "Item names, separated by commas.",
                        2000, () -> never, value -> never = value, value -> true),
                new Setting.Choice("Sound", "Played once per drop.",
                        List.of("Level up", "Pling", "Bell", "Chime", "None"), () -> sound, value -> sound = value),
                new Setting.Toggle("Flash", "The screen edge glows in the drop's colour.", () -> flash, value -> flash = value),
                new Setting.Toggle("Toast", "The item and its value at the screen edge.", () -> toast, value -> toast = value),
                new Setting.Toggle("Pop-up", "The item in the middle of your screen.",
                        () -> popup, value -> { popup = value; if (!value) clearPopup(); }),
                new Setting.Choice("Pop up from", "Lowest tier that pops up.",
                        DropAlertRules.TIERS, () -> popupFrom, value -> popupFrom = value),
                new Setting.Choice("Server's pop-up", "Keep the server's own, or replace it.",
                        List.of("Keep", "Replace"), () -> serverMode, value -> serverMode = value),
                new Setting.Choice("Preview drop", "Which drop the Preview button plays.",
                        PREVIEWS.stream().map(Preview::label).toList(), () -> previewDrop, value -> previewDrop = value),
                new Setting.Action("Preview", "Close the menu and play the chosen drop.", "Play", LootAlerts::preview),
                new Setting.Note("Prices", () -> "Your own prices come first, then market estimates. A drop with no price can still alert by its tier.")));
    }

    public static void init() {
        DropAlertPrices.init();
        net.fabricmc.fabric.api.client.rendering.v1.PictureInPictureRendererRegistry.register(
                ctx -> new SceneItem.Renderer(ctx.minecraft().renderBuffers().bufferSource()));
        // /droppreview <item>: play any drop's pop-up, named items' scenes included, with the
        // item names (pets too) offered as you type, from the same list the drop picker uses.
        net.fabricmc.fabric.api.client.command.v2.ClientCommandRegistrationCallback.EVENT.register((dispatcher, ctx) -> dispatcher.register(
                net.fabricmc.fabric.api.client.command.v2.ClientCommands.literal("droppreview").then(
                        net.fabricmc.fabric.api.client.command.v2.ClientCommands.argument("item", com.mojang.brigadier.arguments.StringArgumentType.greedyString())
                                .suggests((c, b) -> {
                                    String typed = b.getRemaining().toLowerCase(Locale.ROOT);
                                    Set<String> names = new LinkedHashSet<>();
                                    PREVIEWS.subList(0, SCENES).forEach(x -> names.add(x.label()));
                                    Drops.known().forEach(k -> names.add(k.name()));
                                    for (String n : names) if (n.toLowerCase(Locale.ROOT).contains(typed)) b.suggest(n);
                                    return b.buildFuture();
                                })
                                .executes(c -> {
                                    String name = com.mojang.brigadier.arguments.StringArgumentType.getString(c, "item");
                                    Minecraft.getInstance().schedule(() -> preview(named(name)));
                                    return 1;
                                }))));
        ClientReceiveMessageEvents.GAME.register((message, overlay) -> { if (enabled && !overlay && com.endsight.Servers.active()) receive(message); });
        ClientTickEvents.END_CLIENT_TICK.register(mc -> {
            long now = System.currentTimeMillis();
            DropAlertPrices.tick(now);
            recent.removeIf(n -> now - n.born > 5_000);
            // Chat can precede inventory. Never animate the selected hotbar item as a
            // substitute for a reward which has not reached the inventory yet.
            if (enabled && popup && current != null && !current.animated && now - current.born < 5_000) animate(current);
        });
        ClientPlayConnectionEvents.DISCONNECT.register((handler, mc) -> clear());
        ClientPlayConnectionEvents.JOIN.register((handler, sender, mc) -> clear());
    }

    static void receive(Component message) {
        long now = System.currentTimeMillis();
        String raw = message.getString();
        credit(message, raw);
        Drops.Announcement announcement = Drops.announcement(raw);
        Drops.Drop drop = Drops.parse(raw);
        if (drop == null) {
            if (announcement == null) return;
            // The later announcement supplies a debug reward's tier without counting
            // the reward again or issuing another sound/toast.
            for (Notice n : recent.reversed()) {
                if (n.tier.isEmpty() && now - n.born < 3_000
                        && n.drop.item().equalsIgnoreCase(announcement.item())) {
                    n.tier = announcement.tier(); n.colour = colour(message, n.drop);
                    evaluate(n); return;
                }
            }
            return;
        }
        Notice n = new Notice(drop, announcement == null ? "" : announcement.tier(), colour(message, drop), now);
        recent.add(n);
        while (recent.size() > 64) recent.removeFirst();
        evaluate(n);
        DropAlertPrices.request(drop.item(), quote -> {
            if (n.quote == null || !n.quote.source().equals("Custom")) n.quote = quote;
            if (enabled && recent.contains(n) && System.currentTimeMillis() - n.born < 5_000) evaluate(n);
        });
    }

    /**
     * Dragsim tells the whole lobby when someone finds one of its big drops: "WOW! [MVP+] Name
     * found a Judgement Core from the Riftborn Seraph [streak 5]!". When the name is ours, its
     * rank, source and streak go under the scene's title. Checked against 2026-11 logs: some
     * lines carry a head glyph before the rank, and sources sometimes say "the The Disturbed".
     */
    private static final java.util.regex.Pattern WOW = java.util.regex.Pattern.compile(
            "WOW! (?:\\[[^\\]]* head\\])?(?:\\[([^\\]]+)\\] ?)?(\\S+) found an? (.+?) from (?:the |an? )?(.+?)(?: \\[streak (\\d+)\\])?!");

    private static void credit(Component message, String raw) {
        if (!raw.contains("WOW!")) return;
        var m = WOW.matcher(raw.replaceAll("§.", ""));
        var player = Minecraft.getInstance().player;
        if (!m.find() || player == null || !m.group(2).equalsIgnoreCase(player.getName().getString())) return;
        String rank = m.group(1) == null ? "" : m.group(1);
        // The rank's colour as the server sent it, so [MVP+] keeps its own colour.
        int colour = rank.isEmpty() ? 0xFFFFFF : message.visit((style, part) -> part.contains(rank) && style.getColor() != null
                ? Optional.of(style.getColor().getValue()) : Optional.<Integer>empty(), Style.EMPTY).orElse(0xFFFFFF);
        DropAlertVisuals.credited(m.group(3), new DropAlertVisuals.Credit(rank, colour, m.group(2), m.group(4),
                m.group(5) == null ? 0 : Integer.parseInt(m.group(5))));
    }

    private static void evaluate(Notice n) {
        var decision = DropAlertRules.decide(n.drop.item(), n.tier, n.quote == null ? null : n.quote.total(n.drop.quantity()),
                above, from, always, never, popup, popupFrom);
        if (decision.alert() && !n.alerted) {
            n.alerted = true;
            if (toast) {
                String detail = n.quote == null ? "Value unknown" : com.endsight.profile.ProfileFormat.compact(n.quote.total(n.drop.quantity()))
                        + " coins · " + n.quote.source();
                Toast.drop(label(n), detail, n.colour);
            }
            // A scene brings its own sound, timed to it, so the chosen sound would double it.
            if (!(decision.popup() && DropScene.pick(n.drop.item()) != null)) playSound();
            if (flash) DropAlertVisuals.flash(n.colour, DropAlertRules.rank(n.tier) == 4);
        }
        if (decision.popup() && !n.popped && !(serverMode.equals("Keep") && gate.recent(System.currentTimeMillis(), n.drop.item()))) show(n);
    }

    private static String label(Notice n) { return (n.drop.quantity() > 1 ? n.drop.quantity() + "x " : "") + n.drop.item(); }

    private static void show(Notice n) {
        n.popped = true; current = n;
        DropAlertVisuals.popup(n.tier, label(n), n.colour, DropAlertRules.rank(n.tier) == 4);
        animate(n);
    }

    private static void animate(Notice n) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null) return;
        ItemStack stack = null;
        if (!serverStack.isEmpty() && gate.recent(System.currentTimeMillis(), n.drop.item())
                && DropAlertRules.clean(serverStack.getHoverName().getString()).equals(DropAlertRules.clean(n.drop.item()))) stack = serverStack;
        for (ItemStack item : mc.player.getInventory().getNonEquipmentItems()) {
            if (!item.isEmpty() && DropAlertRules.clean(item.getHoverName().getString()).equals(DropAlertRules.clean(n.drop.item()))) { stack = item; break; }
        }
        if (stack == null) stack = Recipes.icon(n.drop.item());
        if (stack == null || stack.isEmpty()) return;
        n.animated = true;
        DropAlertVisuals.popup(n.tier, label(n), n.colour, DropAlertRules.rank(n.tier) == 4);
        activate(stack.copy());
    }

    /**
     * How far through our own item activation we are, 0 to 1 (past 1 once done), or -1 when
     * the animation on screen is not ours. Vanilla's flight is 2 s and the item has flown off
     * by 1.2 s; Fear found it went by too fast. Ours runs 1.6x slower, on the pop-up's clock, so
     * a totem pop elsewhere keeps vanilla speed. During a scene the scene draws the item
     * instead (sceneDrawsItem); a plain pop-up still shows vanilla's, slowed.
     */
    public static float activationProgress() {
        return ownsAnimation ? (DropAlertVisuals.clock.getAsLong() - activatedAt) / (float) ACTIVATION_MS : -1f;
    }
    static final int ACTIVATION_MS = 3_200;
    private static long activatedAt;
    private static ItemStack activeStack = ItemStack.EMPTY;

    /** The item a scene should draw: the one our own activation is showing, or null. */
    static ItemStack sceneItem() { return ownsAnimation ? activeStack : null; }

    /** True while a scene draws our item, so vanilla's own fly-up of it is skipped. */
    public static boolean sceneDrawsItem() { return ownsAnimation && DropAlertVisuals.sceneShowing(); }

    private static void activate(ItemStack stack) {
        ownActivation = true;
        ownsAnimation = true;
        activatedAt = DropAlertVisuals.clock.getAsLong();
        activeStack = stack;
        try { Minecraft.getInstance().gameRenderer.displayItemActivation(stack); }
        finally { ownActivation = false; }
    }

    private static int colour(Component message, Drops.Drop drop) {
        int fallback = Rarity.colour(drop.item(), Drops.colour(drop.tier()));
        return message.visit((style, part) -> {
            String text = Zealots.strip(part).trim();
            return !text.isEmpty() && drop.item().contains(text) && style.getColor() != null
                    ? Optional.of(style.getColor().getValue()) : Optional.<Integer>empty();
        }, Style.EMPTY).orElse(fallback);
    }

    /** Only the server's drop fonts qualify; ordinary titles and action bars pass through. */
    public static boolean serverText(Component text) {
        if (!enabled || !popup || text == null) return false;
        boolean dropFont = text.visit((style, part) -> style.getFont() instanceof FontDescription.Resource resource
                && isDropFont(resource.id().toString()) ? Optional.of(true) : Optional.<Boolean>empty(), Style.EMPTY).orElse(false);
        return dropFont && serverPopup("");
    }

    static boolean isDropFont(String id) { return Set.of("dragsim:rare_drop", "dragsim:rare_drop_banner").contains(id); }

    public static boolean serverItem(ItemStack stack) {
        if (ownActivation) return false;
        if (!enabled || !popup || stack.isEmpty() || stack.is(Items.TOTEM_OF_UNDYING)) {
            ownsAnimation = false;
            return false;
        }
        String name = Zealots.strip(stack.getHoverName().getString()).trim();
        boolean known = recent.stream().anyMatch(n -> n.drop.item().equalsIgnoreCase(name));
        if (!known && !stack.has(net.minecraft.core.component.DataComponents.CUSTOM_DATA)) { ownsAnimation = false; return false; }
        serverStack = stack.copy();
        boolean suppress = serverPopup(name);
        if (suppress && current != null && !current.animated && current.drop.item().equalsIgnoreCase(name)) animate(current);
        if (!suppress) ownsAnimation = false;
        return suppress;
    }

    private static boolean serverPopup(String name) {
        long now = System.currentTimeMillis();
        gate.server(now, name);
        if (serverMode.equals("Keep")) { clearPopup(); return false; }
        // The server can arrive after chat too. An ignored reward stays ignored here.
        for (Notice n : recent.reversed()) {
            if (now - n.born < 3_000 && (name.isBlank() || n.drop.item().equalsIgnoreCase(name))) { evaluate(n); break; }
        }
        return true;
    }

    /** Drop sounds are on: a scene plays its own cues instead of the chosen sound. */
    static boolean soundOn() { return !sound.equals("None"); }

    private static void playSound() {
        Minecraft mc = Minecraft.getInstance();
        var event = switch (sound) {
            case "Level up" -> SoundEvents.PLAYER_LEVELUP;
            case "Pling" -> SoundEvents.NOTE_BLOCK_PLING.value();
            case "Bell" -> SoundEvents.NOTE_BLOCK_BELL.value();
            case "Chime" -> SoundEvents.NOTE_BLOCK_CHIME.value();
            default -> null;
        };
        if (event != null && mc.player != null) mc.player.playSound(event, 1f, 1f);
    }

    /** One entry in the preview list: the four scenes, then one example per plain tier. */
    // The stand-in is a supplier, not an Item: naming Items here would load the item registry
    // with this class, and the plain unit checks (no game running) load this class too.
    private record Preview(String label, String tier, String item, int colour, java.util.function.Supplier<net.minecraft.world.item.Item> standIn, boolean glint) { }
    /** The first SCENES previews are the drops with scenes; the command offers them by name. */
    private static final int SCENES = 11;
    private static final List<Preview> PREVIEWS = List.of(
            new Preview("Necron's Handle", "LEGENDARY", "Necron's Handle", 0xFFAA00, () -> Items.STICK, true),
            new Preview("Phoenix", "LEGENDARY", "[Lvl 100] Phoenix", 0xFFAA00, () -> Items.FIRE_CHARGE, false),
            new Preview("Golden Egg", "RNGESUS", "Golden Egg", 0xFFAA00, () -> Items.DRAGON_EGG, true),
            new Preview("Void Core", "CRAZY RARE", "Void Core", 0xFF55FF, () -> Items.HEART_OF_THE_SEA, true),
            new Preview("Warden Heart", "LEGENDARY", "Warden Heart", 0xFFAA00, () -> Items.SCULK_CATALYST, true),
            new Preview("Warden Core", "LEGENDARY", "Warden Core", 0xFFAA00, () -> Items.ECHO_SHARD, true),
            new Preview("Frozen Core Dragon", "RNGESUS", "Frozen Core", 0xFFAA00, () -> Items.HEART_OF_THE_SEA, true),
            // Warden Heart plays one of these two at random; each can also be previewed on its own.
            new Preview("Warden Heart Meter", "LEGENDARY", "Warden Heart", 0xFFAA00, () -> Items.SCULK_CATALYST, true),
            new Preview("Warden Heart Cache", "LEGENDARY", "Warden Heart", 0xFFAA00, () -> Items.SCULK_CATALYST, true),
            new Preview("Judgement Core", "LEGENDARY", "Judgement Core", 0xFFAA00, () -> Items.END_CRYSTAL, true),
            new Preview("Frozen Core", "RNGESUS", "Frozen Core", 0xFFAA00, () -> Items.HEART_OF_THE_SEA, true),
            new Preview("RNGesus", "RNGESUS", "[Lvl 1] Ender Dragon", 0xFFAA00, () -> Items.DRAGON_HEAD, false),
            new Preview("Mythic", "MYTHIC", "Example mythic drop", 0xFF55FF, () -> Items.DIAMOND, false),
            new Preview("Legendary", "LEGENDARY", "Example legendary drop", 0xFFAA00, () -> Items.DIAMOND, false),
            new Preview("Epic", "EPIC", "Example epic drop", 0xAA00AA, () -> Items.DIAMOND, false),
            new Preview("Rare", "RARE", "Example rare drop", 0x5555FF, () -> Items.DIAMOND, false));

    public static void preview() {
        preview(PREVIEWS.stream().filter(x -> x.label().equals(previewDrop)).findFirst().orElse(PREVIEWS.getFirst()));
    }

    /**
     * A preview for any typed name. The four scene items play as they do from the menu. A pet,
     * listed as "Enderman (pet)", drops as an RNGesus "[Lvl 1] Enderman"; anything else takes
     * its tier from the drop list, or plays as a plain drop when it is not listed.
     */
    private static Preview named(String typed) {
        for (Preview p : PREVIEWS.subList(0, SCENES)) if (p.label().equalsIgnoreCase(typed.trim())) return p;
        Drops.Known known = Drops.known().stream().filter(k -> k.name().equalsIgnoreCase(typed.trim())).findFirst().orElse(null);
        String name = known == null ? typed.trim() : known.name();
        if (name.toLowerCase(Locale.ROOT).endsWith("(pet)")) {
            String pet = "[Lvl 1] " + name.substring(0, name.length() - 5).trim();
            return new Preview(name, "RNGESUS", pet, Rarity.colour(pet, 0xFFAA00), () -> Items.PLAYER_HEAD, false);
        }
        int tier = known == null ? 3 : known.tier();
        String word = switch (tier) { case 3 -> "LEGENDARY"; case 2 -> "EPIC"; case 1 -> "RARE"; default -> ""; };
        return new Preview(name, word, name, Rarity.colour(name, Drops.colour(tier)), () -> Items.DIAMOND, false);
    }

    private static void preview(Preview p) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null) { Toast.warn("Drop Alerts", "Join a world to preview a drop"); return; }
        mc.setScreen(null);
        boolean rainbow = DropAlertRules.rank(p.tier()) == 4;
        clearPopup();
        DropAlertVisuals.popup(p.tier(), p.item(), p.colour(), rainbow);
        DropAlertVisuals.previewCredit(p.item());
        if (p.label().equals("Frozen Core Dragon")) { DropAlertVisuals.rollFrostAlt(); DropAlertVisuals.frostDragonPreview(); }
        if (p.label().equals("Warden Heart Meter")) DropAlertVisuals.revPreview(2);
        else if (p.label().equals("Warden Heart Cache")) DropAlertVisuals.revPreview(3);
        if (flash) DropAlertVisuals.flash(p.colour(), rainbow);
        if (toast) Toast.drop("Preview: " + p.item(), "Example drop · no reward recorded", p.colour());
        if (DropScene.pick(p.item()) == null) playSound();
        activate(previewStack(p));
    }

    /**
     * The real item when the mod has seen one (held, or in the recipe item cache), so a
     * Phoenix preview shows the pet's own head; otherwise a vanilla stand-in that matches
     * what Dragsim sends.
     */
    private static ItemStack previewStack(Preview p) {
        Minecraft mc = Minecraft.getInstance();
        String want = DropAlertRules.clean(p.item());
        for (ItemStack item : mc.player.getInventory().getNonEquipmentItems())
            if (!item.isEmpty() && DropAlertRules.clean(item.getHoverName().getString()).equals(want)) return item.copy();
        // A pet is cached under whatever level it was seen at; try the common ones.
        String bare = p.item().replaceFirst("^\\[Lvl \\d+\\] ", "");
        for (String key : new String[]{p.item(), "[Lvl 100] " + bare, "[Lvl 1] " + bare, bare}) {
            ItemStack cached = Recipes.icon(key);
            if (cached != null && !cached.isEmpty()) return cached.copy();
        }
        ItemStack stand = new ItemStack(p.standIn().get());
        if (p.glint()) stand.set(net.minecraft.core.component.DataComponents.ENCHANTMENT_GLINT_OVERRIDE, true);
        return stand;
    }

    private static void clearPopup() {
        current = null; DropAlertVisuals.clearPopup();
        if (ownsAnimation) {
            Minecraft.getInstance().gameRenderer.screenEffectRenderer.resetItemActivation();
            ownsAnimation = false;
        }
    }
    private static void clear() { recent.clear(); gate.clear(); serverStack = ItemStack.EMPTY; clearPopup(); DropAlertVisuals.clear(); }
}
