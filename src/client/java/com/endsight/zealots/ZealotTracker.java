package com.endsight.zealots;

import com.endsight.dragons.DragonTimer;
import com.endsight.dragons.DropPricesScreen;
import com.endsight.hud.Area;
import com.endsight.hud.HudCard;
import com.endsight.hud.HudLayout;
import com.endsight.hud.TrackerHud;
import com.endsight.qol.NpcPrices;
import com.endsight.qol.DebugMessage;
import com.endsight.qol.LootDebug;
import com.endsight.ui.Module;
import com.endsight.ui.Setting;
import com.endsight.ui.Theme;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientEntityEvents;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.message.v1.ClientReceiveMessageEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry;
import net.fabricmc.fabric.api.client.screen.v1.ScreenEvents;
import net.fabricmc.fabric.api.event.player.AttackEntityCallback;
import net.fabricmc.fabric.api.event.player.UseItemCallback;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.client.gui.screens.inventory.tooltip.ClientTooltipComponent;
import net.minecraft.client.gui.screens.inventory.tooltip.DefaultTooltipPositioner;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.projectile.arrow.AbstractArrow;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;
import java.util.Set;

/**
 * Zealot kills, eye drops, Warden Catalysts and Rift Passes this session, with profit.
 *
 * Drops are easy: the server tells you, and only you, in chat. Kills are the hard part -
 * it announces nothing when a zealot dies, and a dozen people farm the same nest, so a
 * death near you looks the same whoever caused it.
 *
 * What the client does know is what YOU did. A melee swing reports the exact entity it
 * landed on. A right-click of the scythe is the cast - the Frozen Scythe says nothing in
 * chat either way. An earlier version here treated a click as provisional until the
 * server had a chance to refuse it with "This ability is on cooldown"; a twelve-minute
 * chat log settled that: 1,953 scythe casts, none refused, a median 200ms apart, which
 * is simply the rate a held right-click repeats at. All 168 refusals in that session
 * were the Giant's Sword. So a scythe click is a cast, and the provisional step only
 * still earns its place for the sword - and for the roses: the Flower of Truth and the
 * Bouquet of Lies are casts too, but with a real one-second cooldown, so under a held
 * click most clicks ARE refused, and each refusal withdraws the strike it belongs to.
 *
 * A rose is also the one strike that can only kill so much. A bolt pierces and a swing
 * sweeps, so anything dying in their zone is theirs; a rose homes onto one zealot and
 * then bounces to a couple more, each within a few blocks of the last - three kills
 * a cast, and the Bouquet throws three roses. The first version gave a rose the
 * bolt's open zone, and looking at a cluster while someone else cleared it counted
 * their kills - one cast was explaining six deaths. Now a cast names the zealot it
 * most likely homed onto at the moment of the click, that one is credited first, the
 * next credits only go to deaths within bounce range of the LAST one credited, and
 * once the three are spent the cast explains nothing else.
 *
 * The Giant's Sword is the other way round: it says nothing on the click and "You hear
 * something falling from the sky." when the cast lands, so that line is its trigger.
 *
 * Hyperion confirms Wither Impact with a mana-spend action bar followed by a server
 * teleport. Its short blast zone is centred on that landing point; a refused click
 * produces no blast, and a repeated action bar alone proves no new cast.
 * Astral Rift instead waits one second at the targeted block. Its cast stays subject
 * to cooldown and mana refusals, and cannot explain deaths before that collapse.
 *
 * The Death Bow is judged by its arrows rather than its clicks; see {@link BowShots}.
 *
 * A death is counted when it follows one of those closely enough in time and space
 * that nothing else explains it. The windows are short on purpose; someone else's kill
 * landing in the same spot in the same moment is possible, but rare enough not to move
 * an hourly rate.
 *
 * A death is a death animation or a removal at close range. Range matters: a zealot
 * unloading forty blocks away is you walking off, not it dying.
 */
public final class ZealotTracker {
    /** Where this tracker prices items you have not priced yourself; see NpcPrices.MARKET_MODES. */
    private static String prices = "Median";

    private ZealotTracker() {
    }

    // Verified against a full evening's log, section codes stripped.
    private static final String SWORD_CAST = "You hear something falling from the sky";
    private static final String COOLDOWN = "This ability is on cooldown";
    /** How long the server gets to refuse a click before the click is trusted. */
    private static final long REFUSE_MS = 400;
    private static final String EYE = "RARE DROP! (Summoning Eye)";
    private static final String GOLDEN = "EPIC DROP! Golden Eye";
    private static final String CATALYST = "EPIC DROP! Warden Catalyst";
    private static final String RIFT_PASS = "LEGENDARY DROP! Rift Pass";
    // A personal successful spawn roll supplements the title popup. Merely seeing
    // another player's Special entity still proves no ownership.
    private static final Pattern SPECIAL_SPAWN = Pattern.compile(
            "^(?:▶\\s*)?rare roll Special Zealot \\(1 in [\\d,]+, [\\d.]+%\\) rolled [\\d.]+ HIT$");
    private static final Pattern MODERN_SPECIAL_SPAWN = Pattern.compile(
            "^Special Zealot(?:;[^\\r\\n]*?)?\\s+hit(?:\\s+·\\s+Chance\\s+[\\d.]+%)?$", Pattern.CASE_INSENSITIVE);
    private static final Pattern SPECIAL_POPUP = Pattern.compile(
            "^(?:a\\s+)?special zealot(?:\\s+has spawned(?:\\s+nearby)?)?[!.]?$", Pattern.CASE_INSENSITIVE);
    private static String lastSpecialSpawnLine;
    private static long lastSpecialSpawnAt;
    private static long lastSpecialSignalAt;
    private static int specialSignalSources;

    /** A swing kills what it hit and what stood within this of it, inside this long. */
    private static final double SWEEP = 6.0;
    private static final long SWEEP_MS = 1_500;
    /**
     * The scythe's bolts fly down the line you are looking and hit the first thing they
     * meet, so its kill zone is that line - anything dying this close to any point of
     * it, this soon after. The cooldown is a fifth of a second, so under a held click
     * there is a fresh line every few frames and the zone simply follows your aim.
     */
    private static final double BOLT = 6.0;
    private static final long BOLT_MS = 1_500;
    /**
     * A rose, measured from a recorded session of nine casts: the first kill lands
     * 170-460ms after the click and within three blocks of the aim line, then the rose
     * bounces on, each next kill 110-240ms later and 3.4-5.1 blocks from the one
     * before, three kills in all. Every zealot that died later than that, or further
     * off, was someone else's. So the zone is the line, a little wider than the bolt's;
     * the first kill has just over a second to arrive; and a bounce has to be quick
     * and close to the last kill, not merely near your aim.
     */
    private static final double ROSE = 4.0;
    private static final long ROSE_MS = 2_400;
    private static final long FIRST_MS = 1_200;
    private static final int ROSE_KILLS = 3;
    private static final double BOUNCE = 6.0;
    private static final long BOUNCE_MS = 600;
    /**
     * The sword drops something on the point you were looking at, and it has to fall
     * first: a wider zone at the far end of the line only, and a longer window.
     */
    private static final double IMPACT = 10.0;
    private static final long IMPACT_MS = 3_000;
    // Wither Impact hits around the server's teleport destination, not along your aim.
    // The half-block margin allows for client interpolation at the nine-block edge.
    private static final double WITHER_RADIUS = 9.5;
    private static final long WITHER_MS = 350;
    private static final long WITHER_USE_MS = 1_500;
    private static final long WITHER_POSITION_MS = 100;
    private static final Pattern WITHER_CAST = Pattern.compile("(?:^|\\s)-[\\d,.]+ Mana \\(Wither Impact\\)(?:\\s|$)");
    private static long witherUsedAt;
    private static long witherConfirmedAt;
    private static final double RIFT_RANGE = 20.0;
    private static final double RIFT_RADIUS = 8.5;
    private static final long RIFT_DELAY_MS = 1_000;
    // Leave room for the server round trip after the collapse, not the whole cooldown.
    private static final long RIFT_MS = RIFT_DELAY_MS + 750;
    private static final double PICK_RANGE = 30.0;
    /** A removal closer than this is a death, not you leaving. */
    private static final double DEATH_RANGE = 24.0;
    /** Keep the tracker offscreen unless it has done something useful recently. */
    private static final long HIDE_IDLE_MS = 60_000;

    private static boolean enabled = true;
    private static boolean hideDuringVoidgloom = true;

    private static int kills;
    private static int sinceSpecial;
    private static int eyes;
    private static int golden;
    private static int catalysts;
    private static int riftPasses;
    private static int endermanPets, spicyWarts, warpedStones, wolfPets, infiniEyes, nullOvoids;
    private static long sessionStart;
    private static long lastActivity;

    /** When a zealot was last killed or spotted. */
    public static long lastActivity() {
        return lastActivity;
    }

    /**
     * One of your actions that could have killed something: a zone in the world, for a
     * while. The zone is a capsule from one point to another - a swing or a sword drop
     * is a sphere (both ends the same), a bolt is the whole line it flew along.
     *
     * {@code left} is how many deaths this strike may still explain - unlimited for a
     * bolt or a swing, three for a rose - and {@code targetId} the entity it was aimed
     * at, which is credited ahead of anything merely inside the zone. A strike that
     * {@code chains} moves its zone after each kill: the next death it can explain has
     * to be within bounce range of {@code last}, the one it just took.
     */
    private static final class Strike {
        final long at;
        final Vec3 from, to;
        final double radius;
        final long window;
        final long delay;
        final boolean chains;
        int targetId;
        int left;
        Vec3 last;
        long lastAt;

        Strike(long at, Vec3 from, Vec3 to, double radius, long window, int targetId, int left, boolean chains) {
            this(at, from, to, radius, window, targetId, left, chains, 0);
        }

        Strike(long at, Vec3 from, Vec3 to, double radius, long window, int targetId, int left, boolean chains, long delay) {
            this.at = at;
            this.from = from;
            this.to = to;
            this.radius = radius;
            this.window = window;
            this.targetId = targetId;
            this.left = left;
            this.chains = chains;
            this.delay = delay;
        }

        /** How well this strike explains a death there and then: a distance, or NaN for not at all. */
        double explains(int id, Vec3 p, long now) {
            if (left <= 0 || now < at + delay || now - at > window) return Double.NaN;
            if (last != null) {
                if (now - lastAt > BOUNCE_MS) return Double.NaN;
                double d = p.distanceTo(last);
                return d <= BOUNCE ? d : Double.NaN;
            }
            if (chains && now - at > FIRST_MS) return Double.NaN;
            if (targetId == id) return -1;
            double d = distanceTo(p);
            return d <= radius ? d : Double.NaN;
        }

        void spend(Vec3 p, long now) {
            if (left != Integer.MAX_VALUE) left--;
            if (chains) {
                last = p;
                lastAt = now;
            }
        }

        long at() {
            return at;
        }

        long window() {
            return window;
        }

        double distanceTo(Vec3 p) {
            Vec3 d = to.subtract(from);
            double len2 = d.lengthSqr();
            if (len2 < 1e-9) return p.distanceTo(from);
            double t = Math.max(0, Math.min(1, p.subtract(from).dot(d) / len2));
            return p.distanceTo(from.add(d.scale(t)));
        }
    }

    private static final List<Strike> strikes = new ArrayList<>();
    private static final Set<Integer> counted = new LinkedHashSet<>();
    /** The last scythe click, until the server has had its say about it. */
    private static Strike provisional;
    private static final BowShots bow = new BowShots();

    public static Module module() {
        return new Module("zealot.tracker", "Zealot Tracker",
                "Zealot kills and drops, with session profit and profit per hour.", "Trackers",
                () -> enabled, v -> enabled = v,
                List.of(
                        new Setting.Choice("Prices", "Market price for items you have not priced yourself.",
                        com.endsight.qol.NpcPrices.MARKET_MODES, () -> prices, v -> prices = v),
                        new Setting.Action("Drop prices", "Your own price for an item; it beats the market.",
                                "Edit", DropPricesScreen::openZealot),
                        new Setting.Toggle("Learn drop sale prices", "Use your sale value when no custom price is set; shared with Slayer trackers.",
                                NpcPrices::learning, NpcPrices::learning),
                        new Setting.Toggle("Hide during Voidgloom", "Hide the Zealot HUD during an active Voidgloom quest; keep its session counts.",
                                () -> hideDuringVoidgloom, v -> hideDuringVoidgloom = v),
                        new Setting.Action("Reset session",
                                "Zero the counts and the clock.",
                                "Reset", ZealotTracker::resetSession)));
    }

    private static void resetSession() {
        clearStrikes();
        kills = 0;
        sinceSpecial = 0;
        eyes = 0;
        golden = 0;
        catalysts = 0;
        riftPasses = 0;
        endermanPets = spicyWarts = warpedStones = wolfPets = infiniEyes = nullOvoids = 0;
        sessionStart = 0;
        lastActivity = 0;
        lastSpecialSpawnLine = null;
        lastSpecialSpawnAt = 0;
        lastSpecialSignalAt = 0;
        specialSignalSources = 0;
    }

    public static void init() {
        AttackEntityCallback.EVENT.register((player, level, hand, entity, hit) -> {
            // A left click with the Death Bow fires it, so the arrow answers for the kill. A
            // swing's open sweep zone on top would credit whatever else died around you.
            if (counting() && counts(entity) && !Zealots.holdingDeathBow(player)) {
                Vec3 at = entity.position();
                strikes.add(new Strike(System.currentTimeMillis(), at, at, SWEEP, SWEEP_MS, entity.getId(), Integer.MAX_VALUE, false));
            }
            return InteractionResult.PASS;
        });
        UseItemCallback.EVENT.register((player, level, hand) -> {
            // Main hand only: vanilla tries the off hand too when the main hand passes,
            // which would make every click two strikes.
            if (counting() && hand == InteractionHand.MAIN_HAND) {
                boolean hyperion = Zealots.holdingHyperion(player);
                if (hyperion) {
                    boolean sneaking = player.isShiftKeyDown();
                    hyperionUse(sneaking, sneaking ? player.pick(RIFT_RANGE, 1f, false) : null, System.currentTimeMillis());
                }
                else {
                    provisional = null;
                    provisionalRoses = List.of();
                    witherUsedAt = 0;
                    witherConfirmedAt = 0;
                    int roses = Zealots.roses(player);
                    if (Zealots.holdingScythe(player)) provisional = bolt(player, BOLT, BOLT_MS, Integer.MAX_VALUE, false);
                    else if (roses > 0) provisional = roses(player, roses);
                }
            }
            return InteractionResult.PASS;
        });
        ClientReceiveMessageEvents.GAME.register((message, overlay) -> {
            if (!overlay && counting() && com.endsight.Servers.active()) onLine(plain(message));
        });
        // A line another module hid - Chat Spam folds the cooldown refusals - still
        // has to reach the refusal check, or a hidden refusal leaves a dead click credited.
        ClientReceiveMessageEvents.GAME_CANCELED.register((message, overlay) -> {
            if (!overlay && counting() && com.endsight.Servers.active()) onLine(plain(message));
        });
        ClientEntityEvents.ENTITY_LOAD.register((entity, level) -> {
            if (!counting() || !(entity instanceof AbstractArrow arrow)) return;
            // Position decides; an owner only ever rules an arrow out, as servers may not send one.
            if (arrow.getOwner() instanceof Player owner && owner != Minecraft.getInstance().player) return;
            bow.arrow(arrow.position(), arrow.getDeltaMovement(), System.currentTimeMillis());
        });
        ClientEntityEvents.ENTITY_UNLOAD.register((entity, level) -> {
            Minecraft mc = Minecraft.getInstance();
            if (!counting() || mc.player == null || mc.level != level || !counts(entity)) return;
            long now = System.currentTimeMillis();
            // An arrow kills past the range where a removal alone means a death, so there the
            // mob must also have been out of health. Walking away from one leaves it with some.
            boolean shot = entity instanceof LivingEntity le && le.isDeadOrDying() && bow.active(now);
            if (shot || canCountRemoval(entity.getId(), entity.position(), mc.player.position(), now)) died(entity);
        });
        ClientTickEvents.END_CLIENT_TICK.register(ZealotTracker::tick);
        ClientPlayConnectionEvents.DISCONNECT.register((handler, mc) -> { clearStrikes(); counted.clear(); });

        ScreenEvents.AFTER_INIT.register((mc, screen, width, height) -> {
            if (!(screen instanceof AbstractContainerScreen<?>)) return;
            ScreenEvents.afterExtract(screen).register((current, g, mx, my, delta) -> {
                if (mc.screen == current) drawProfitTooltip(g, mx, my);
            });
        });

        HudElementRegistry.addLast(Identifier.fromNamespaceAndPath("endsight", "zealots"),
                (g, delta) -> draw(g));
        HudLayout.register("zealot.tracker", "Zealot Tracker", 0.006f, 0.26f,
                (g, font, x, y, sample) -> drawAt(g, font, x, y, sample));
    }

    // ── reading ───────────────────────────────────────────────────────────────

    private static void onLine(String line) {
        if (DragonTimer.isPlayerChat(line)) return;
        if (recordSpecialSpawn(line, System.currentTimeMillis())) {
            touch();
        } else if (line.startsWith(COOLDOWN) || line.equals("OOPS! You don't have enough mana!")) {
            refuseWither();
            // The click the server just refused did not fire. Withdrawn, so nothing that
            // dies in front of you in the next three seconds gets pinned on it.
            if (provisional != null && System.currentTimeMillis() - provisional.at() <= REFUSE_MS) {
                strikes.remove(provisional);
                strikes.removeAll(provisionalRoses);
            }
            provisional = null;
            provisionalRoses = List.of();
        } else if (line.contains(SWORD_CAST)) {
            Minecraft mc = Minecraft.getInstance();
            if (mc.player != null) drop(mc.player);
        } else if (line.contains(EYE)) {
            eyes++;
            touch();
        } else if (line.contains(GOLDEN)) {
            golden++;
            touch();
        } else if (line.equals(CATALYST)) {
            // The same kill also names its catalyst in debug and the compact roll.
            // Only the personal announcement counts, so those companions cannot add it twice.
            catalysts++;
            touch();
        } else if (line.equals(RIFT_PASS)) {
            riftPasses++;
            touch();
        } else {
            // Null Ovoid has no personal DROP! announcement on this server. Its
            // compact Zealot result is the only confirmed personal signal; the
            // preceding loot-number debug and Slayer ovoids must not count here.
            if (zealotOvoid(line)) {
                nullOvoids = addCount(nullOvoids, 1);
                touch();
                return;
            }
            ExtraDrop extra = extraDrop(line);
            if (extra == null) return;
            switch (extra.item()) {
                case "Enderman" -> endermanPets = addCount(endermanPets, extra.count());
                case "Spicy Wart" -> spicyWarts = addCount(spicyWarts, extra.count());
                case "Warped Stone" -> warpedStones = addCount(warpedStones, extra.count());
                case "Wolf" -> wolfPets = addCount(wolfPets, extra.count());
                case "InfiniEye™" -> infiniEyes = addCount(infiniEyes, extra.count());
                default -> { return; }
            }
            touch();
        }
    }

    private static boolean recordSpecialSpawn(String raw, long now) {
        if (raw == null || !raw.contains("Special Zealot")) return false;
        String line = Zealots.strip(raw).trim();
        LootDebug.Rare rare = LootDebug.rare(line);
        LootDebug.Modern detailed = LootDebug.modern(line);
        // /debug now emits a configurable [Debug] Roll line. Chat folding already
        // understands it; the tracker must read that same personal HIT even when hidden.
        boolean rolled = rare != null && rare.hit() && rare.name().equals("Special Zealot");
        boolean modern = detailed != null && !detailed.main() && detailed.hit()
                && MODERN_SPECIAL_SPAWN.matcher(detailed.result()).matches();
        // A custom debug message prints the same result, "Special Zealot HIT", in its own words.
        DebugMessage.Read own = DebugMessage.read(line);
        boolean custom = own != null && own.result() != null && MODERN_SPECIAL_SPAWN.matcher(own.result()).matches();
        if (!rolled && !modern && !custom && !SPECIAL_SPAWN.matcher(line).matches()) return false;
        // One folded/raw signal can be delivered again within the same server tick.
        // A repeated copy must not wipe ordinary kills counted after that spawn.
        if (line.equals(lastSpecialSpawnLine) && now >= lastSpecialSpawnAt && now - lastSpecialSpawnAt < 250) return true;
        lastSpecialSpawnLine = line;
        lastSpecialSpawnAt = now;
        recordSpawnSignal(1, now);
        return true;
    }

    /** The server's personal title is available even when detailed chat is disabled. */
    public static void onSpecialTitle(Component message, boolean subtitle) {
        if (enabled && message != null && recordSpecialTitle(message.getString(), subtitle, System.currentTimeMillis())) touch();
    }

    static boolean recordSpecialTitle(String raw, boolean subtitle, long now) {
        if (raw == null || !SPECIAL_POPUP.matcher(Zealots.strip(raw).trim()).matches()) return false;
        recordSpawnSignal(subtitle ? 4 : 2, now);
        return true;
    }

    private static void recordSpawnSignal(int source, long now) {
        // One spawn can send a title, subtitle and debug roll. Their companion
        // signals must not erase ordinary kills made after the first reset.
        boolean companion = specialSignalSources != 0 && (specialSignalSources & source) == 0
                && now >= lastSpecialSignalAt && now - lastSpecialSignalAt < 1_000;
        if (companion) specialSignalSources |= source;
        else {
            specialSignalSources = source;
            lastSpecialSignalAt = now;
            sinceSpecial = 0;
        }
    }

    record ExtraDrop(String item, int count) { }
    private static final Pattern EXTRA_DROP = Pattern.compile(
            "^[A-Z][A-Z ]*?DROP!\\s+(?:([0-9,]+)x\\s+)?(?:\\[Lvl \\d+\\]\\s+)?"
                    + "(Enderman|Spicy Wart|Warped Stone|Wolf|InfiniEye™)(?:\\s+[x×]([\\d,]+))?(?:\\s+\\([^\\r\\n]*\\))?$");
    private static final Pattern ZEALOT_OVOID = Pattern.compile(
            "^▍\\s+Zealot\\s+[\\d.]+\\s+→\\s+Null Ovoid(?:\\s+·\\s+Special Zealot\\s+[\\d.]+)?$");

    static boolean zealotOvoid(String line) {
        return line != null && ZEALOT_OVOID.matcher(Zealots.strip(line).trim()).matches();
    }

    static ExtraDrop extraDrop(String line) {
        if (line == null) return null;
        var match = EXTRA_DROP.matcher(Zealots.strip(line).trim());
        if (!match.matches() || match.group(1) != null && match.group(3) != null) return null;
        String count = match.group(1) != null ? match.group(1) : match.group(3);
        try {
            int amount = count == null ? 1 : Integer.parseInt(count.replace(",", ""));
            return amount > 0 ? new ExtraDrop(match.group(2), amount) : null;
        } catch (NumberFormatException ex) { return null; }
    }

    private static int addCount(int current, int added) {
        return (int) Math.min(Integer.MAX_VALUE, (long) current + added);
    }


    /** A cast down your aim: the line from your eyes to whatever your aim lands on. */
    private static Strike bolt(Player player, double radius, long window, int credits, boolean chains) {
        Vec3 impact = player.pick(PICK_RANGE, 1f, false).getLocation();
        Strike s = new Strike(System.currentTimeMillis(), player.getEyePosition(), impact, radius, window, -1, credits, chains);
        strikes.add(s);
        return s;
    }

    /**
     * Roses: one chained strike per rose thrown, each aimed at its own zealot.
     *
     * The zealots named are the ones closest to your aim line, nearer ones first when
     * two are close - which is what "homes onto the first enemy it reaches" comes to
     * from where you stand; a second rose takes the second-closest. Named at the click,
     * because by the time the death arrives you have looked somewhere else. Returns
     * the first, which is the one a cooldown refusal withdraws; the rest are withdrawn
     * with it.
     */
    private static Strike roses(Player player, int count) {
        List<Strike> thrown = new ArrayList<>();
        for (int i = 0; i < count; i++) thrown.add(bolt(player, ROSE, ROSE_MS, ROSE_KILLS, true));
        Minecraft mc = Minecraft.getInstance();
        if (mc.level != null) {
            List<Entity> near = new ArrayList<>();
            Strike line = thrown.get(0);
            for (Entity e : mc.level.entitiesForRendering()) {
                if (Zealots.isTracked(e) && line.distanceTo(e.position()) <= ROSE) near.add(e);
            }
            near.sort((a, b) -> Double.compare(score(line, a), score(line, b)));
            for (int i = 0; i < count && i < near.size(); i++) thrown.get(i).targetId = near.get(i).getId();
        }
        provisionalRoses = thrown;
        return thrown.get(0);
    }

    private static double score(Strike line, Entity e) {
        return line.distanceTo(e.position()) + 0.05 * e.position().distanceTo(line.from);
    }

    /** The whole last throw, so a refusal takes every rose of a Bouquet back, not just the first. */
    private static List<Strike> provisionalRoses = List.of();

    /**
     * A sword drop: a sphere at the far end of your aim, and nothing along the way.
     *
     * Centred there rather than on you, so a zealot beside you is not in the blast and
     * one at the far end of your aim is. The confirming line arrives within a few frames
     * of the click, so the look direction at that moment is still the one that aimed it.
     */
    private static void drop(Player player) {
        Vec3 impact = player.pick(PICK_RANGE, 1f, false).getLocation();
        strikes.add(new Strike(System.currentTimeMillis(), impact, impact, IMPACT, IMPACT_MS, -1, Integer.MAX_VALUE, false));
    }

    // ── counting ──────────────────────────────────────────────────────────────

    static void hyperionUse(boolean sneaking, HitResult target, long now) {
        // A refusal belongs to the latest use, even when it switches abilities;
        // it must not withdraw an earlier accepted Rift.
        provisional = null;
        provisionalRoses = List.of();
        if (sneaking) riftUse(target, now);
        else witherUse(now);
    }

    private static void riftUse(HitResult target, long now) {
        if (target == null || target.getType() != HitResult.Type.BLOCK) return;
        Vec3 impact = target.getLocation();
        provisional = new Strike(now, impact, impact, RIFT_RADIUS, RIFT_MS, -1, Integer.MAX_VALUE, false, RIFT_DELAY_MS);
        strikes.add(provisional);
    }

    static boolean canCountRemoval(int id, Vec3 position, Vec3 player, long now) {
        if (position.distanceTo(player) <= DEATH_RANGE) return true;
        // A Rift can reach past the ordinary near-player removal limit, and still
        // collapse after you move away. Only its active blast may extend that limit.
        for (Strike strike : strikes) {
            if (strike.delay > 0 && !Double.isNaN(strike.explains(id, position, now))) return true;
        }
        return false;
    }

    private static void clearStrikes() {
        strikes.clear();
        bow.clear();
        provisional = null;
        provisionalRoses = List.of();
        witherUsedAt = 0;
        witherConfirmedAt = 0;
    }

    static void witherUse(long now) {
        witherUsedAt = now;
    }

    private static void refuseWither() {
        witherConfirmedAt = 0;
    }

    /** A mana-spend acknowledgement is a cast; a click alone may be refused. */
    public static void onActionBar(String text) {
        if (enabled && com.endsight.Servers.active()) witherActionBar(Zealots.strip(text), System.currentTimeMillis());
    }

    static void witherActionBar(String text, long now) {
        if (text == null || !text.contains("(Wither Impact)") || !WITHER_CAST.matcher(text).find()) return;
        if (witherUsedAt == 0 || now < witherUsedAt || now - witherUsedAt > WITHER_USE_MS) return;
        // A HUD refresh alone cannot create a blast. Require its accompanying teleport,
        // while allowing replies to arrive in a burst rather than one per input callback.
        witherConfirmedAt = now;
    }

    /** Called after vanilla applies the server position, before subsequent mob removals. */
    public static void onPlayerPosition() {
        Minecraft mc = Minecraft.getInstance();
        if (enabled && com.endsight.Servers.active() && mc.player != null)
            witherPosition(mc.player.position(), System.currentTimeMillis());
    }

    static void witherPosition(Vec3 destination, long now) {
        if (witherConfirmedAt == 0) return;
        long age = now - witherConfirmedAt;
        witherConfirmedAt = 0;
        if (age < 0 || age > WITHER_POSITION_MS) return;
        strikes.add(new Strike(now, destination, destination, WITHER_RADIUS, WITHER_MS, -1, Integer.MAX_VALUE, false));
    }

    /**
     * Whose kills to watch for. Goop Farming credits its Watchers and Defenders through this
     * same attribution, so it runs while either card is on.
     */
    private static boolean counting() {
        return enabled || GoopFarm.on();
    }

    /** A mob whose death is credited here: a zealot or bruiser, or a Rift Watcher or Defender. */
    private static boolean counts(Entity e) {
        return Zealots.isTracked(e) || Zealots.nestMob(e) != Zealots.NOT_NEST;
    }

    private static void tick(Minecraft mc) {
        if (!counting() || mc.level == null || mc.player == null) return;
        for (Entity e : mc.level.entitiesForRendering()) {
            if (e instanceof LivingEntity le && le.isDeadOrDying() && counts(e)) died(e);
        }
        long now = System.currentTimeMillis();
        if (Zealots.holdingDeathBow(mc.player)) bow.stood(mc.player.position(), now);
        strikes.removeIf(s -> now - s.at() > s.window());
    }

    /**
     * A zealot has died. Counted once, and only if one of your actions explains it.
     *
     * The id set is what stops the death animation and the removal that follows it
     * twenty ticks later from being two kills.
     */
    private static void died(Entity e) {
        if (!counted.add(e.getId())) return;
        Iterator<Integer> old = counted.iterator();
        while (counted.size() > 512) {
            old.next();
            old.remove();
        }
        boolean mine = ours(e.getId(), e.position(), System.currentTimeMillis());
        if (!mine) return;
        int nest = Zealots.nestMob(e);
        if (nest != Zealots.NOT_NEST) {
            GoopFarm.kill(nest);
        } else if (enabled) {
            recordKill(e.getCustomName() != null && Zealots.strip(e.getCustomName().getString()).contains("Special Zealot"));
            touch();
        }
    }

    static void recordKill(boolean special) {
        kills++;
        // The dry streak ends when YOUR Special spawns. Its later death or eye
        // payout can happen after more ordinary kills, and must not reset them.
        if (!special) sinceSpecial++;
    }

    /**
     * The strike that best explains this death, if any, with a credit spent on it: the
     * one that named this entity, else the nearest zone it fell inside.
     */
    private static boolean ours(int id, Vec3 at, long now) {
        if (bow.active(now) && bow.explains(at, othersThan(id), now)) return true;
        Strike best = null;
        double bestD = Double.MAX_VALUE;
        for (Strike s : strikes) {
            if (now - s.at() > s.window()) continue;
            double d = s.explains(id, at, now);
            if (!Double.isNaN(d) && d < bestD) {
                bestD = d;
                best = s;
            }
        }
        if (best == null) return false;
        best.spend(at, now);
        return true;
    }

    private static List<Vec3> othersThan(int id) {
        List<Vec3> others = new ArrayList<>();
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null) return others;
        for (Entity e : mc.level.entitiesForRendering()) {
            if (e.getId() != id && counts(e)) others.add(e.position());
        }
        return others;
    }

    // ── session clock, same rules as the slayer tracker ───────────────────────

    /**
     * A gap longer than this is not farming, and comes off the clock.
     *
     * Thirty seconds, and deliberately not the "Hide when idle" slider it used to share:
     * that is in minutes, so a stop for a dragon or a trip to the bank counted as farming
     * time and quietly dragged the hourly rate down. Thirty is short enough to catch
     * those and still long enough never to fire mid-nest - the same log ran at about
     * 0.8 zealot deaths a second, and the longest gap between two of your own kills in
     * twelve minutes was nowhere near it.
     */
    private static final long AFK_MS = 30_000;

    private static void touch() {
        long now = System.currentTimeMillis();
        if (sessionStart == 0) {
            sessionStart = now;
        } else if (lastActivity != 0) {
            long gap = now - lastActivity;
            if (gap > AFK_MS) sessionStart += gap;      // a break is not farming time
        }
        lastActivity = now;
    }

    /**
     * Time farming, with the break you are in right now already taken off.
     *
     * The correction in touch() only lands when the next kill arrives, so on its own the
     * readout would keep climbing all the way through a break and then jump back. This
     * makes the clock stop as the break passes thirty seconds, which is what someone
     * watching the rate expects to see.
     */
    private static long elapsedMs() {
        if (sessionStart == 0) return 0;
        long now = System.currentTimeMillis();
        long gap = lastActivity == 0 ? 0 : now - lastActivity;
        return (gap > AFK_MS ? lastActivity : now) - sessionStart;
    }

    /** Per hour, or "—" while the sample is too short to mean anything. */
    private static String perHour(int count, long elapsed) {
        if (elapsed < 60_000) return "-";
        double rate = count / (elapsed / 3_600_000.0);
        return (rate < 10 ? String.format(Locale.ROOT, "%.1f", rate) : String.valueOf(Math.round(rate))) + "/h";
    }

    // ── drawing ───────────────────────────────────────────────────────────────

    private static void draw(GuiGraphicsExtractor g) {
        if (!enabled) return;
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || mc.level == null || mc.options.hideGui) return;
        if (!Area.end()) return;
        // Before the Voidgloom check, which reads the scoreboard: an idle tracker is hidden anyway.
        if (lastActivity == 0 || System.currentTimeMillis() - lastActivity > HIDE_IDLE_MS) return;
        // Eman slayers are often run in the same End area. Location and recent zealot
        // activity alone cannot tell which tracker the player currently needs.
        if (hideDuringVoidgloom && com.endsight.slayers.Slayer.voidgloomQuestActive()) return;
        // You are killing zealots or you are mining, never both, and two trackers up at
        // once is one of them describing something you stopped doing.
        if (com.endsight.storage.MiningSession.lastActive() > lastActivity) return;

        HudLayout.draw("zealot.tracker", g, mc.font, false);
    }

    /** The item list and profit use the same prices as Slayer HUDs and their editor. */
    private static int[] drawAt(GuiGraphicsExtractor g, Font font, int x, int y, boolean sample) {
        return TrackerHud.draw(g, font, x, y, "Zealots", "Session", Theme.muted(), hudRows(sample), -1);
    }

    private record HudState(boolean sample, int kills, int sinceSpecial, int golden, int riftPasses, int eyes,
                            int catalysts, int endermanPets, int spicyWarts, int warpedStones, int wolfPets,
                            int infiniEyes, int nullOvoids, long elapsedQuarter, boolean started,
                            long prices, Object palette) { }
    private static HudState shownState;
    private static List<HudCard.Row> shownRows;

    private static List<HudCard.Row> hudRows(boolean sample) {
        long elapsed = sample ? 724_000 : elapsedMs();
        HudState state = new HudState(sample, kills, sinceSpecial, golden, riftPasses, eyes, catalysts,
                endermanPets, spicyWarts, warpedStones, wolfPets, infiniEyes, nullOvoids,
                elapsed / 250, sessionStart != 0, NpcPrices.revision(), Theme.palette());
        if (state.equals(shownState)) return shownRows;
        shownRows = List.copyOf(buildHudRows(sample, elapsed));
        shownState = state;
        return shownRows;
    }

    private static List<HudCard.Row> buildHudRows(boolean sample, long elapsed) {
        // Rates only need four updates a second. Keeping the rows between updates
        // avoids running Formatter and price lookups in every measure/draw pass.
        int[] counts = sample ? new int[]{3, 1, 92, 1, 1, 2, 1, 1, 1, 2} : profitCounts();
        List<HudCard.Row> rows = new ArrayList<>();
        rows.add(new HudCard.Row("Kills", (sample ? "148" : number(kills)) + " §8· §7" + perHour(sample ? 148 : kills, elapsed)));
        rows.add(new HudCard.Row("Since Special", sample ? "18" : number(sinceSpecial)));
        // Counts and hourly rates share one column; coin values belong in the totals.
        String[] colours = {"§d", "§6", "§9", "§d"};
        for (int i = 0; i < NpcPrices.ZEALOT_ITEMS.size(); i++) {
            String item = NpcPrices.ZEALOT_ITEMS.get(i);
            String value = number(counts[i]);
            value += " §8· §7" + perHour(counts[i], elapsed);
            rows.add(new HudCard.Row(colours[i] + item, value));
        }
        long profit = profitValue(counts);
        boolean missing = missingPrices(counts);
        // A single marker keeps unknown prices visible after the item rows become rates.
        rows.add(new HudCard.Row("Profit", coins(profit) + (missing ? " §7+ ?" : ""), Theme.pos()));
        rows.add(new HudCard.Row("Profit/h", elapsed < 60_000 ? "—"
                : coins(Math.round(profit * (3_600_000.0 / elapsed))) + (missing ? " §7+ ?" : ""), Theme.pos()));
        rows.add(new HudCard.Row("Time farmed", sessionStart == 0 && !sample ? "—" : secs(elapsed), Theme.muted()));
        return rows;
    }

    static long profitValue(int[] counts) {
        long total = 0;
        for (int i = 0; i < Math.min(counts.length, NpcPrices.ZEALOT_PROFIT_ITEMS.size()); i++) {
            long value = NpcPrices.value(NpcPrices.ZEALOT_PROFIT_ITEMS.get(i), counts[i], prices);
            total = value > Long.MAX_VALUE - total ? Long.MAX_VALUE : total + value;
        }
        return total;
    }

    static boolean missingPrices(int[] counts) {
        for (int i = 0; i < Math.min(counts.length, NpcPrices.ZEALOT_PROFIT_ITEMS.size()); i++)
            if (counts[i] > 0 && NpcPrices.priceInfo(NpcPrices.ZEALOT_PROFIT_ITEMS.get(i), prices) == null) return true;
        return false;
    }

    private static int[] profitCounts() {
        return new int[]{golden, riftPasses, eyes, catalysts, endermanPets, spicyWarts,
                warpedStones, wolfPets, infiniEyes, nullOvoids};
    }

    static List<String> profitBreakdown(int[] counts) {
        List<String> lines = new ArrayList<>();
        lines.add("§fZealot profit · Session");
        boolean any = false;
        for (int i = 0; i < Math.min(counts.length, NpcPrices.ZEALOT_PROFIT_ITEMS.size()); i++) {
            if (counts[i] <= 0) continue;
            any = true;
            String item = NpcPrices.ZEALOT_PROFIT_ITEMS.get(i);
            var price = NpcPrices.priceInfo(item, prices);
            lines.add("§7" + item + " §f×" + number(counts[i]) + " §8· §f"
                    + (price == null ? "?" : coins(NpcPrices.value(item, counts[i], prices))));
            lines.add("§8  " + (price == null ? "Set a price in Drop prices" : coins(price.coins()) + "/each"));
        }
        if (!any) lines.add("§7No drops counted yet");
        lines.add("§7Profit §a" + coins(profitValue(counts)) + (missingPrices(counts) ? " §7+ unpriced drops" : ""));
        return List.copyOf(lines);
    }

    static boolean profitHovered(int[] bounds, float scale, double mx, double my) {
        if (bounds == null || scale <= 0) return false;
        int row = 2 + NpcPrices.ZEALOT_ITEMS.size();
        double top = bounds[1] + scale * (TrackerHud.PAD + TrackerHud.HEADER_H + row * TrackerHud.ROW_H);
        return mx >= bounds[0] && mx < bounds[0] + bounds[2]
                && my >= top && my < Math.min(bounds[1] + bounds[3], top + scale * TrackerHud.ROW_H * 2);
    }

    private static void drawProfitTooltip(GuiGraphicsExtractor g, int mx, int my) {
        Minecraft mc = Minecraft.getInstance();
        if (!enabled || mc.player == null || mc.level == null || mc.options.hideGui || !Area.end()) return;
        if (lastActivity == 0 || System.currentTimeMillis() - lastActivity > HIDE_IDLE_MS
                || com.endsight.storage.MiningSession.lastActive() > lastActivity) return;
        if (!profitHovered(HudLayout.bounds("zealot.tracker"), HudLayout.scale("zealot.tracker"), mx, my)) return;
        // HudLayout supplies the drawn, scaled bounds and excludes inventory/recipe
        // occlusion. A hidden tracker must never leave a floating tooltip behind it.
        var lines = profitTooltip();
        // afterExtract runs AFTER vanilla's deferred tooltip flush. Queuing another
        // tooltip here never displays it; draw the native tooltip immediately instead.
        g.nextStratum();
        g.tooltip(mc.font, lines, mx, my, DefaultTooltipPositioner.INSTANCE, null);
    }

    private record TooltipState(int golden, int riftPasses, int eyes, int catalysts, int endermanPets,
                                int spicyWarts, int warpedStones, int wolfPets, int infiniEyes,
                                int nullOvoids, long prices) { }
    private static TooltipState shownTooltipState;
    private static List<ClientTooltipComponent> shownTooltip;

    private static List<ClientTooltipComponent> profitTooltip() {
        TooltipState state = new TooltipState(golden, riftPasses, eyes, catalysts, endermanPets,
                spicyWarts, warpedStones, wolfPets, infiniEyes, nullOvoids, NpcPrices.revision());
        if (!state.equals(shownTooltipState)) {
            shownTooltip = profitBreakdown(profitCounts()).stream().map(Component::literal)
                    .map(c -> ClientTooltipComponent.create(c.getVisualOrderText())).toList();
            shownTooltipState = state;
        }
        return shownTooltip;
    }

    private static String number(int count) { return String.format(Locale.ROOT, "%,d", count); }

    private static String coins(long amount) {
        return NpcPrices.coins(amount);
    }

    private static String secs(long ms) {
        long s = Math.max(0, ms / 1000);
        return s < 60 ? s + "s" : (s / 60) + "m" + String.format("%02d", s % 60) + "s";
    }

    private static String plain(Component c) {
        return c == null ? "" : com.endsight.zealots.Zealots.strip(c.getString()).trim();
    }
}
