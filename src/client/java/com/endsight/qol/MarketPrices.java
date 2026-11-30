package com.endsight.qol;

import com.endsight.profile.ProfileClient;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.minecraft.client.Minecraft;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Going market prices for the profit trackers, so a tracker shows profit without anyone
 * typing a price in first. Bazaar items get the order book's two sides; auction items get
 * the lowest listing and the recent median. One read of the whole bazaar a minute, and
 * auction items only once a tracker has asked about them.
 *
 * A thin auction market is left unpriced rather than guessed: an item that sells a
 * fraction of a time a day can carry a median from one odd sale (a Summoning Eye showed
 * 110 coins), and a tracker with "?" is better than one with a wrong total.
 */
public final class MarketPrices {
    private MarketPrices() { }

    /** Instabuy (lowest offer), instasell (highest order) and the going rate, in coins. */
    record Quote(long buy, long sell, long median) {
        Long pick(String mode) {
            long v = switch (mode) {
                case "Instabuy" -> buy;
                case "Instasell" -> sell;
                default -> median;
            };
            return v > 0 ? v : null;
        }
    }

    private static final String BASE = "https://dsmnet.xyz/api/v1/";
    private static final long BAZAAR_EVERY = 60_000, AUCTION_KEEP = 180_000;
    /** Sales a day below which an auction price is not trusted. */
    private static final double THIN = 0.5;

    private static final Map<String, Quote> bazaar = new HashMap<>();
    private static final Map<String, Quote> auction = new HashMap<>();
    private static final Map<String, Long> auctionAt = new HashMap<>();
    /** Item name to its market id, from the catalog; names two items share are left out. */
    private static final Map<String, String> ids = new HashMap<>();
    private static final Set<String> wanted = new LinkedHashSet<>();
    private static boolean catalogAsked, bazaarBusy, auctionBusy;
    private static long bazaarAt;

    public static void init() {
        ClientTickEvents.END_CLIENT_TICK.register(mc -> tick());
    }

    static String key(String name) {
        return DropAlertRules.key(name).toLowerCase(Locale.ROOT);
    }

    /** The price for this mode, or null while it is unknown; asking queues it. */
    static Long price(String name, String mode) {
        if (name == null || "Off".equals(mode)) return null;
        String k = key(name);
        Quote q = bazaar.get(k);
        if (q != null) return q.pick(mode);
        q = auction.get(k);
        Long at = auctionAt.get(k);
        if (at == null || System.currentTimeMillis() - at > AUCTION_KEEP) wanted.add(k);
        return q == null ? null : q.pick(mode);
    }

    private static void tick() {
        if (!com.endsight.Servers.active()) return;
        long now = System.currentTimeMillis();
        if (!catalogAsked) {
            catalogAsked = true;
            ProfileClient.catalog().whenComplete((data, error) -> Minecraft.getInstance().execute(() -> {
                if (error != null || data == null || !data.has("items")) { catalogAsked = false; return; }
                Set<String> twice = new HashSet<>();
                for (Map.Entry<String, JsonElement> e : data.getAsJsonObject("items").entrySet()) {
                    if (!e.getValue().isJsonObject()) continue;
                    JsonObject item = e.getValue().getAsJsonObject();
                    if (!item.has("name") || "PET".equals(str(item, "category"))) continue;
                    String k = key(str(item, "name"));
                    if (ids.putIfAbsent(k, e.getKey().toLowerCase(Locale.ROOT)) != null) twice.add(k);
                }
                twice.forEach(ids::remove);
            }));
        }
        if (!bazaarBusy && now - bazaarAt > BAZAAR_EVERY) {
            bazaarBusy = true;
            bazaarAt = now;
            ProfileClient.market(BASE + "bazaar", 4_000_000).whenComplete((body, error) -> Minecraft.getInstance().execute(() -> {
                bazaarBusy = false;
                if (error != null || body == null || !body.has("products")) return;
                bazaar.clear();
                for (JsonElement el : body.getAsJsonArray("products")) {
                    JsonObject p = el.getAsJsonObject();
                    bazaar.put(key(str(p, "name")), new Quote(num(p, "ask"), num(p, "bid"), num(p, "price")));
                }
            }));
        }
        if (!auctionBusy && !wanted.isEmpty() && !ids.isEmpty()) {
            List<String> names = new ArrayList<>(), batch = new ArrayList<>();
            for (String k : wanted) {
                if (bazaar.containsKey(k)) continue;
                String id = ids.get(k);
                if (id != null) { names.add(k); batch.add(id); }
                else auctionAt.put(k, now);     // nothing to ask for; do not ask every tick
                if (batch.size() == 50) break;
            }
            wanted.removeAll(names);
            wanted.removeIf(auctionAt::containsKey);
            if (batch.isEmpty()) return;
            names.forEach(k -> auctionAt.put(k, now));
            auctionBusy = true;
            ProfileClient.market(BASE + "prices?ids=" + String.join(",", batch), 200_000).whenComplete((body, error) -> Minecraft.getInstance().execute(() -> {
                auctionBusy = false;
                if (error != null || body == null) return;
                for (int i = 0; i < batch.size(); i++) {
                    JsonElement el = body.get(batch.get(i));
                    if (el == null || !el.isJsonObject()) { auction.remove(names.get(i)); continue; }
                    JsonObject r = el.getAsJsonObject();
                    double volume = r.has("volume") && !r.get("volume").isJsonNull() ? r.get("volume").getAsDouble() : 0;
                    if (volume < THIN) { auction.remove(names.get(i)); continue; }
                    long lowest = num(r, "now"), median = num(r, "recent");
                    // An auction has no instant sale; selling now means listing near the median.
                    auction.put(names.get(i), new Quote(lowest, median, median));
                }
            }));
        }
    }

    private static String str(JsonObject o, String k) {
        return o.has(k) && !o.get(k).isJsonNull() ? o.get(k).getAsString() : "";
    }

    private static long num(JsonObject o, String k) {
        try { return o.has(k) && !o.get(k).isJsonNull() ? Math.round(o.get(k).getAsDouble()) : 0; }
        catch (RuntimeException e) { return 0; }
    }
}
