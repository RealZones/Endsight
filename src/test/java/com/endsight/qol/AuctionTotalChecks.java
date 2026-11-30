package com.endsight.qol;

import java.util.List;
import java.util.Objects;

/**
 * Manage Auctions totals, against the one listing tooltip seen in game: another player's
 * stack of four Wither Catalysts, Fear's screenshot of 2026-11-15 00:11. The lore around the
 * price is copied as it reads there, pill included (Dragsim draws it in its tooltip font, so
 * getString() gives private-use characters, stood in for here).
 */
public final class AuctionTotalChecks {
    private static int checks;

    private static final List<String> CATALYSTS = List.of(
            "A skull infused with the remnants of a fallen Wither.",
            "Used to craft and upgrade powerful Dungeon",
            "accessories.",
            "",
            "Right-click to view recipes!",
            "",
            "",
            "",
            "Seller: LandwirtLukas",
            "Buy it now: 475,000,000 coins",
            "",
            "Ends in: 6d 23h",
            "",
            "Click to view!");

    public static void main(String[] args) {
        // The price is the whole stack's: 4 catalysts at 116,666,667 lowest BIN each listed for 475m.
        equal(AuctionTotal.read(CATALYSTS), new AuctionTotal.Listing(475_000_000L, AuctionTotal.State.ACTIVE));
        // Colour codes, if a line arrives with them, do not hide the price.
        equal(AuctionTotal.read(List.of("§7Buy it now: §6475,000,000 coins")),
                new AuctionTotal.Listing(475_000_000L, AuctionTotal.State.ACTIVE));
        equal(AuctionTotal.read(List.of("Buy it now: 1.5B coins")),
                new AuctionTotal.Listing(1_500_000_000L, AuctionTotal.State.ACTIVE));
        equal(AuctionTotal.read(List.of("Buy it now: 1 coin")), new AuctionTotal.Listing(1L, AuctionTotal.State.ACTIVE));

        // Buttons and plain items are not listings.
        equal(AuctionTotal.read(List.of("Click to go back!")), null);
        equal(AuctionTotal.read(CATALYSTS.subList(0, 8)), null);
        equal(AuctionTotal.read(List.of("Buy it now: 99,999,999,999,999,999,999 coins")), null);
        equal(AuctionTotal.read(List.of()), null);

        // Not yet seen in game: the Status rule, so a sold or expired listing is set apart.
        equal(AuctionTotal.read(with("Status: Sold!")), new AuctionTotal.Listing(475_000_000L, AuctionTotal.State.SOLD));
        equal(AuctionTotal.read(with("Status: SOLD to Steve")), new AuctionTotal.Listing(475_000_000L, AuctionTotal.State.SOLD));
        equal(AuctionTotal.read(with("Status: Expired!")), new AuctionTotal.Listing(475_000_000L, AuctionTotal.State.ENDED));

        // A page: two live listings, one sold, one expired, and the menu's own buttons.
        AuctionTotal.Totals page = AuctionTotal.total(List.of(
                CATALYSTS,
                List.of("Seller: Fear", "Buy it now: 1,000,000,000 coins", "", "Ends in: 13d 23h"),
                with("Status: Sold!"),
                with("Status: Expired!"),
                List.of("Click to go back!"),
                List.of("Create a new auction.")));
        equal(page, new AuctionTotal.Totals(475_000_000L, 1_475_000_000L));
        // "If all sold" is the purse once everything is gone, the sold part included.
        equal(AuctionTotal.line(page), List.of("Sold: ", "475M", " · If all sold: ", "1.95B"));
        equal(AuctionTotal.line(new AuctionTotal.Totals(0, 475_000_000L)), List.of("If all sold: ", "475M"));
        equal(AuctionTotal.line(new AuctionTotal.Totals(300_000_000L, 0)), List.of("Sold: ", "300M"));
        equal(AuctionTotal.line(new AuctionTotal.Totals(0, 0)), List.of());

        equal(AuctionTotal.menu("Manage Auctions"), true);
        equal(AuctionTotal.menu("§8Manage Auctions"), true);
        equal(AuctionTotal.menu("LandwirtLukas's Auctions"), false);
        equal(AuctionTotal.menu("Auction House"), false);

        System.out.println("AuctionTotalChecks: " + checks + " checks passed");
    }

    private static List<String> with(String status) {
        List<String> lore = new java.util.ArrayList<>(CATALYSTS);
        lore.add(lore.indexOf("Click to view!"), status);
        return lore;
    }

    private static void equal(Object actual, Object expected) {
        checks++;
        if (!Objects.equals(actual, expected))
            throw new AssertionError("check " + checks + ": expected " + expected + " but was " + actual);
    }
}
