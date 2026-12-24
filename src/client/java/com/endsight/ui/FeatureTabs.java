package com.endsight.ui;

import java.util.ArrayList;
import java.util.List;

/** Split at named controls. Unknown or shortened pages keep every row in its original order. */
final class FeatureTabs {
    private FeatureTabs() {}
    record Part(String name, Module page) {}

    static List<Part> forPage(Module root) {
        return switch (root.id()) {
            case "tracker.starfall" -> split(root,"Hunt","HUD","HUD","Loot","Creature pickups");
            case "slayer.boss" -> split(root,"Fight","Beams","Radiation beams","Summons","Summons");
            case "page.miningTracking" -> split(root,"Profit","Drill","Drill CD","Session","Session","Powder","Powder Tracker");
            case "page.playerHud" -> split(root,"Gear & pet","Stats","Ping / TPS","Cooldowns","Ability Cooldowns");
            case "page.previews" -> split(root,"Storage","Search","Search box","Inventory","Inventory Preview");
            case "dragon.loot" -> split(root,"Drops","Effects","Sound","Preview","Preview drop");
            case "alerts" -> split(root,"Events","Style","How they look");
            case "page.slayerTracking" -> split(root,"Quest","Profit","Slayer Profit");
            case "page.dragonTools" -> split(root,"Timer","Hitboxes","Dragon Hitboxes","Eyes","Protect Placed Eyes");
            case "page.goop" -> split(root,"Timer","Loot","Goop Tracker","Farming","Goop Farming");
            case "page.spawnMarkers" -> split(root,"Spawn","Tiles","Revenant Spawn Tiles");
            case "page.roomPuzzles" -> split(root,"Rooms","Quiz","Quiz","Ice & beams","Ice Path");
            case "page.camera" -> split(root,"View","Controls","Free Look");
            case "dragon.bossdrops" -> split(root,"Display","Prices","Prices");
            case "ui.appearance" -> split(root,"HUD","Menu","Open on Playing","Theme","Theme");
            default -> List.of(new Part("",root));
        };
    }

    private static List<Part> split(Module root,String first,String... pairs) {
        List<Part> result = new ArrayList<>();
        List<Setting> rows = root.settings();
        String name = first;
        int from = 0;
        for (int i=0;i<pairs.length;i+=2) {
            int end=from+1;
            while (end<rows.size() && !rows.get(end).label().equals(pairs[i+1])) end++;
            if (end>=rows.size()) continue;
            add(result,root,name,from,end);
            name=pairs[i];
            from=end;
        }
        add(result,root,name,from,rows.size());
        return result;
    }

    private static void add(List<Part> result,Module root,String name,int from,int end) {
        // Only the collapsible-section cache uses the page id. The settings and their key ids stay shared.
        result.add(new Part(name, Module.group(root.id()+"#"+name,root.title(),root.description(),
                root.category(),root.settings().subList(from,end))));
    }
}
