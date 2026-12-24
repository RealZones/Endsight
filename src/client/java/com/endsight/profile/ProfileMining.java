package com.endsight.profile;

import com.google.gson.*;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import static com.endsight.profile.ProfileData.*;

/** Slot positions and caps transcribed from the owner's saved in-game HotD scan; tiers 11-15 from
 *  his /hotd clip of 2026-12-08 (Mining V2). Each of those tiers is one group ("Prospecting", ...)
 *  that opens into three perks on columns 2, 4 and 6; the tree draws them opened, since a profile
 *  has nothing to click. Abilities became a single unlock whose rank comes from Core, so their cap
 *  is 1. Ids are the profile's own and do not follow the names (Rift Excavator is RIFT_SPEED, Second
 *  Seam is REPLENISH, Seam Splitter is RIFT_SPREAD); ROCK_STEADY is the one no profile had yet. */
public final class ProfileMining {
    public record Node(String id,String name,int tier,int column,int maximum,boolean ability) { }
    public static final List<Node> NODES=load();
    /** Rows and the Core cap come from the tree file, not constants: Mining V2 (2026-12) took the
     *  tree from 10 tiers to 15 and Core from 10 to 15, and the screen had both hardcoded. */
    public static final int TIERS=NODES.stream().mapToInt(Node::tier).max().orElse(10);
    public static final int CORE_MAX=NODES.stream().filter(n -> n.id().equals("CORE_OF_THE_DRAGON")).mapToInt(Node::maximum).findFirst().orElse(10);
    private static List<Node> load() {
        try(var stream=ProfileMining.class.getResourceAsStream("/endsight-hotd-tree.json")) {
            if(stream==null) return List.of();
            JsonArray rows=JsonParser.parseReader(new InputStreamReader(stream,StandardCharsets.UTF_8)).getAsJsonArray();
            List<Node> nodes=new ArrayList<>();
            for(JsonElement row:rows) {
                JsonObject n=row.getAsJsonObject();
                nodes.add(new Node(text(n,"id",""),text(n,"name",""),integer(n,"tier",0),integer(n,"column",0),integer(n,"maximum",1),bool(n,"ability")));
            }
            return List.copyOf(nodes);
        } catch(IOException | RuntimeException error) { return List.of(); }
    }
    public static int level(Node node,JsonObject hotd) {
        return node.id().equals("CORE_OF_THE_DRAGON") ? integer(hotd,"core",0) : integer(object(hotd,"nodes"),node.id(),0);
    }
}
