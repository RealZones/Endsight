package com.endsight.qol;

import com.endsight.profile.ProfileClient;
import com.endsight.profile.ProfileData;
import com.google.gson.JsonObject;
import net.minecraft.client.Minecraft;
import java.util.*;
import java.util.function.Consumer;
import static com.endsight.profile.ProfileData.*;

/** Batches base-item estimates through Endsight's price service without blocking chat or rendering. */
final class DropAlertPrices {
    record Quote(long unit, String source) {
        long total(int quantity) { return unit > Long.MAX_VALUE / quantity ? Long.MAX_VALUE : unit * quantity; }
    }
    private record Cached(long until, Quote quote) { }
    private static final Map<String, JsonObject> catalog = new HashMap<>();
    private static final Map<String, Cached> cache = new LinkedHashMap<>() {
        @Override protected boolean removeEldestEntry(Map.Entry<String, Cached> entry) { return size() > 512; }
    };
    private static final Map<String, List<Consumer<Quote>>> waiting = new LinkedHashMap<>();
    private static boolean ready, requesting;
    private static long retryAt;

    static void init() {
        ProfileClient.catalog().whenComplete((data, error) -> Minecraft.getInstance().execute(() -> {
            if (error == null) {
                Set<String> ambiguous = new HashSet<>();
                object(data, "items").entrySet().forEach(entry -> {
                    if (!entry.getValue().isJsonObject()) return;
                    JsonObject item = entry.getValue().getAsJsonObject();
                    String key = DropAlertRules.clean(text(item, "name", ""));
                    if (key.isBlank() || "PET".equals(text(item, "category", ""))) return;
                    JsonObject raw = new JsonObject(), details = new JsonObject();
                    raw.addProperty("entry", entry.getKey()); raw.addProperty("count", 1);
                    raw.addProperty("material", text(item, "material", ""));
                    details.addProperty("item_name", text(item, "name", ""));
                    details.addProperty("rarity", text(item, "tier", ""));
                    raw.add("item_data", details);
                    if (catalog.putIfAbsent(key, raw) != null) ambiguous.add(key);
                });
                ambiguous.forEach(catalog::remove);
            }
            ready = true;
        }));
    }

    static Quote cached(String item) {
        NpcPrices.Price local = NpcPrices.priceInfo(item);
        if (local != null && local.source().equals("Custom")) return new Quote(local.coins(), local.source());
        Cached found = cache.get(DropAlertRules.clean(item));
        if (found != null && found.until() > System.currentTimeMillis() && found.quote() != null) return found.quote();
        return local == null ? null : new Quote(local.coins(), local.source());
    }

    static void request(String item, Consumer<Quote> callback) {
        String key = DropAlertRules.clean(item);
        Cached found = cache.get(key);
        if (found != null && found.until() > System.currentTimeMillis()) return;
        if (waiting.size() >= 64 && !waiting.containsKey(key)) return;
        waiting.computeIfAbsent(key, ignored -> new ArrayList<>()).add(callback);
    }

    static void tick(long now) {
        if (!ready || requesting || waiting.isEmpty() || now < retryAt) return;
        var batch = new LinkedHashMap<String, List<Consumer<Quote>>>();
        waiting.entrySet().stream().limit(32).forEach(e -> batch.put(e.getKey(), e.getValue()));
        batch.keySet().forEach(waiting::remove);
        List<ProfileData.Item> items = new ArrayList<>();
        for (String name : batch.keySet()) {
            JsonObject raw = catalog.get(name);
            if (raw != null) items.add(new ProfileData.Item(name, 0, raw));
            else cache.put(name, new Cached(now + 120_000, null));
        }
        if (items.isEmpty()) return;
        requesting = true; retryAt = now + 1_000;
        ProfileClient.prices(items).whenComplete((answer, error) -> Minecraft.getInstance().execute(() -> {
            requesting = false;
            long received = System.currentTimeMillis();
            if (error != null) { retryAt = received + 30_000; return; }
            for (ProfileData.Item item : items) {
                JsonObject value = answer.values().getOrDefault(item.location() + ":0", new JsonObject());
                double estimate = number(value, "value", Double.NaN);
                Quote quote = Double.isFinite(estimate) && estimate >= 0 && estimate < Long.MAX_VALUE
                        ? new Quote((long) estimate, text(value, "method", "Price estimate")) : null;
                cache.put(item.location(), new Cached(received + 120_000, quote));
                if (quote != null) batch.get(item.location()).forEach(c -> c.accept(quote));
            }
        }));
    }
}
