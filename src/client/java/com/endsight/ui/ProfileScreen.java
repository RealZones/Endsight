package com.endsight.ui;

import com.endsight.profile.*;
import com.google.gson.*;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.screens.ConfirmLinkScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.*;
import net.minecraft.network.chat.Component;
import net.minecraft.ChatFormatting;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.client.gui.screens.inventory.tooltip.TooltipRenderUtil;
import java.util.*;
import java.util.function.Function;
import static com.endsight.profile.ProfileData.*;
import static com.endsight.profile.ProfileFormat.*;

/** A profile dossier built for DragSim's data, with native items and explicit gaps. */
public final class ProfileScreen extends Screen {
    private enum View { OVERVIEW, ITEMS, PETS, PROGRESSION, BESTIARY }
    private record Hit(int x, int y, int w, int h, Runnable action) {
        boolean contains(double mx, double my) { return mx>=x && mx<x+w && my>=y && my<y+h; }
    }
    private final Screen parent;
    private String requested, selectedProfile="", search="", filter="";
    private boolean searchFocused, filterFocused, loading=true, pricesLoading, profileMenu;
    private String error="", priceError="";
    private int generation, scroll, contentHeight, page;
    private View view=View.OVERVIEW;
    private String containerType="inventory";
    private String progressionSection="mining";
    private ProfileData data;
    private JsonObject catalog=new JsonObject();
    private JsonObject boards=new JsonObject();
    private JsonObject dungeonRecords=new JsonObject();
    private boolean dungeonRecordsLoading,dungeonRecordsFailed;
    private ProfileItems items=new ProfileItems(catalog);
    private ProfileClient.Prices prices;
    private ProfileCollection collection;
    private ProfileViewData prepared;
    private final JsonObject noPrice=new JsonObject();
    private final ProfileTooltipCache tooltipCache=new ProfileTooltipCache();
    private ProfileData.Item pinned;
    private double knownItems;
    private int pricedCount, missingCount;
    private final List<Hit> hits=new ArrayList<>();
    private final Map<String,ItemStack> symbols=new HashMap<>();
    private int px,py,pw,ph,cx,cw,top,bottom,mx,my,side,choicesY;
    /** The same shape as the module browser: who and where on the left, the page on the right. */
    private static final int SIDE_W=132, SIDE_ICONS=38, HEAD=44, NAV_Y=56, NAV_PITCH=25;
    private long nextRefresh;
    private long nextPrices;

    public ProfileScreen(Screen parent, String player) {
        super(Component.literal("Player profile"));
        this.parent=parent; requested=player; search=player;
    }

    @Override protected void init() { if (data==null && generation==0) load(false); }
    @Override public boolean isPauseScreen() { return false; }
    @Override public void onClose() { generation++; Minecraft.getInstance().setScreen(parent); }

    /**
     * True while a refresh of the profile already on screen is in flight. Refresh used to
     * swap the whole dossier for the "Opening" card until the reply came (up to 18 s), drop
     * the open item and the scroll, and blank the net worth back to the purse: a refresh
     * looked like the profile had gone. Now it stays up and the header line shows the load.
     */
    private boolean keepShown;
    private long loadingSince, refreshFailedUntil;
    private void load(boolean force) {
        int request=++generation;
        keepShown=data!=null && data.player.equalsIgnoreCase(requested) && data.profileId.equals(selectedProfile);
        loading=true; error=""; loadingSince=System.currentTimeMillis(); profileMenu=false;
        if(!keepShown) { data=null; states.clear(); filter=""; prices=null; pricesLoading=false; pinned=null; dungeonRecords=new JsonObject(); jumpTo(0); worth=new Anim(); }
        ProfileClient.catalog().whenComplete((value, problem) -> Minecraft.getInstance().execute(() -> {
            if (request!=generation || problem!=null) return;
            catalog=value; items=new ProfileItems(catalog);
        }));
        ProfileClient.boards().whenComplete((value, problem) -> Minecraft.getInstance().execute(() -> {
            if (request==generation && problem==null) boards=value;
        }));
        ProfileClient.profile(requested,selectedProfile,force).whenComplete((value,problem) -> Minecraft.getInstance().execute(() -> {
            if (request!=generation) return;
            loading=false;
            if (problem!=null) {
                // A failed refresh keeps what was there; only the button says it failed.
                if(keepShown) { refreshFailedUntil=System.currentTimeMillis()+3000; return; }
                data=null; error=ProfileClient.error(problem); return;
            }
            // A refresh may revoke inventory access or move the selected stack.
            if (pinned!=null) { pinned=null; inspectorLines=null; jumpTo(priorScroll); }
            data=value; requested=data.player; search=data.player; selectedProfile=data.profileId;
            dungeonRecordsLoading=true;dungeonRecordsFailed=false;
            ProfileClient.dungeonRecords(data.player,data.profileId).whenComplete((records,recordsError) -> Minecraft.getInstance().execute(() -> {
                if(request!=generation) return;
                dungeonRecordsLoading=false;dungeonRecordsFailed=recordsError!=null;
                if(recordsError==null) dungeonRecords=object(records,"personal_bests");
            }));
            items=new ProfileItems(catalog);
            if(keepShown && prices!=null) summarize();
            else { knownItems=0; pricedCount=0; missingCount=data.assets.size(); stepWorth(); }
            if (data.hidden || data.assets.isEmpty()) return;
            refreshPrices(request);
        }));
    }

    private void refreshPrices(int request) {
        pricesLoading=true; priceError=""; nextPrices=System.currentTimeMillis()+30_000;
        ProfileClient.prices(data.assets).whenComplete((result,problem) -> Minecraft.getInstance().execute(() -> {
            if(request!=generation) return;
            pricesLoading=false;
            if(problem!=null) { priceError="Item prices unavailable"; return; }
            prices=result; nextPrices=System.currentTimeMillis()+90_000; summarize();
        }));
    }

    @Override public void tick() {
        if(!loading && data!=null && !data.hidden && !data.assets.isEmpty() && !pricesLoading && System.currentTimeMillis()>=nextPrices)
            refreshPrices(generation);
    }

    private void summarize() {
        knownItems=0; pricedCount=0; missingCount=0;
        if (data==null) return;
        for (ProfileData.Item item:data.assets) {
            JsonObject value=price(item);
            double unit=number(value,"suggested_networth_unit_value",Double.NaN);
            if (Double.isFinite(unit) && unit>=0) { knownItems+=unit*item.count(); pricedCount++; }
            else if (bool(value,"cosmetic")) {
                // Loose skins and dyes count only with the setting on; off, they are left out
                // on purpose, so they are not a gap either way.
                double cosmetic=number(value,"value",Double.NaN);
                if (ProfileClient.countCosmetics() && Double.isFinite(cosmetic)) { knownItems+=cosmetic*item.count(); pricedCount++; }
            }
            else missingCount++;
        }
        stepWorth();
    }

    /**
     * The headline number counts to its new value instead of jumping. It is the number /pv is
     * opened for, and it changes at most a few times a visit - when prices land, on a refresh -
     * so it can afford the motion. Stepped here, when the value changes, so the count starts
     * as prices arrive even while another tab is open, not later when Overview is next drawn.
     */
    private static final float WORTH_MS=400;
    private Anim worth=new Anim();
    private double worth() { return number(data.profile,"coins",Double.NaN)+(prices!=null ? knownItems : 0); }
    private void stepWorth() {
        if(data==null || data.hidden) return;
        double value=worth();
        if(Double.isFinite(value)) worth.glide((float)value,WORTH_MS);
    }
    private String shownWorth() {
        double value=worth();
        if(!Double.isFinite(value)) return compact(value);
        float shown=worth.glide((float)value,WORTH_MS);
        // At rest, the exact double: a float carries seven digits and networths run to ten.
        return shown==(float)value ? compact(value) : compact(shown);
    }

    private JsonObject price(ProfileData.Item item) {
        if(prices!=null && prices.fresh() && data!=null && item.location().equals("wardrobe/"+integer(object(data.profile,"wardrobe"),"equipped",-1)) && prices.values().containsKey("inventory:"+(41+item.slot())))
            return prices.values().getOrDefault("inventory:"+(41+item.slot()),noPrice);
        return prices!=null && prices.fresh() ? prices.values().getOrDefault(ProfileItems.key(item),noPrice) : noPrice;
    }
    private ProfileViewData prepared() {
        if(prepared==null || prepared.data!=data || prepared.catalog!=catalog) prepared=new ProfileViewData(data,catalog);
        return prepared;
    }
    private ProfileCollection collection() {
        if(collection==null || collection.data!=data || collection.catalog!=catalog) collection=new ProfileCollection(data,catalog);
        return collection;
    }
    private final java.util.Map<View,PageState> states = new java.util.EnumMap<>(View.class);
    private record PageState(String filter,int scroll,int height) {}
    private int priorScroll, priorHeight;
    private boolean fullLore;
    private java.util.Map<String,Long> byPlace = java.util.Map.of();
    private long stock;
    private void choose(View next) {
        states.put(view,new PageState(filter,pinned==null?scroll:priorScroll,pinned==null?contentHeight:priorHeight));
        view=next;
        pinned=null;
        PageState pos=states.getOrDefault(next,new PageState("",0,0));
        contentHeight=pos.height;
        jumpTo(pos.scroll);
        filter=pos.filter;
        filterFocused=false;
        profileMenu=false;
    }

    private void inspect(ProfileData.Item item) {
        if (pinned==null) { priorScroll=scroll; priorHeight=contentHeight; }
        pinned=item;
        filterFocused=false;
        searchFocused=false;
        fullLore=false;
        stock=0;
        var sums=new java.util.LinkedHashMap<String,Long>();
        // The asset list removes references to equipped armour that also appear in Wardrobe.
        if (!data.hidden && !item.entry().isBlank()) for (var a:data.assets) {
            if (!item.entry().equals(a.entry()) || !item.rarity().equalsIgnoreCase(a.rarity())) continue;
            String where=a.location().split("/",2)[0];
            stock+=a.count();
            sums.merge(where,(long)a.count(),Long::sum);
        }
        byPlace=sums;
        if (!splitInspector()) jumpTo(0);
    }

    private boolean splitInspector() {
        return view==View.ITEMS && !fullLore && pinned!=null && !pinned.location().startsWith("catalog/")
                && cw>=556 && height>=330 && bottom-top>=234;
    }
    private void closeDetail() {
        if (fullLore && view==View.ITEMS && cw>=556 && height>=330) fullLore=false;
        else pinned=null;
        contentHeight=priorHeight;
        jumpTo(priorScroll);
    }
    private void recipes() {
        if (pinned==null || data==null || data.hidden) return;
        String key=com.endsight.storage.Recipes.ownedKey(pinned);
        if (key!=null) minecraft.setScreen(new com.endsight.storage.RecipeUsesScreen(this,key,data));
    }
    private void inspectBesideGrid(GuiGraphicsExtractor g) {
        int full=cw;
        int width=Math.min(220,cw/3);
        cw-=width+14;
        inventory(g);
        cw=full;
        int x=cx+cw-width, y=top+5;
        if (g!=null) {
            var c=new Chrome(g,font);
            c.slab(x,y,width,bottom-y-4,c.pane,c.line);
            g.item(items.icon(pinned),x+10,y+12);
            c.t(x+33,y+10,Draw.fit(font,pinned.name(),width-60),c.ink);
            c.t(x+33,y+23,Draw.fit(font,pinned.rarity(),width-46),c.hot);
            c.r(x+10,y+42,width-20,1,c.line);
            c.t(x+11,y+53,"Selected stack",c.quiet);
            c.rt(x+width-12,y+53,Long.toString(pinned.count()),c.ink);
            c.t(x+11,y+71,"Saved total",c.ink);
            c.rt(x+width-12,y+71,pinned.entry().isBlank()?"?":Long.toString(stock),c.hot);
            int sy=y+91;
            for (var entry:byPlace.entrySet()) {
                if (sy+12>=bottom-73) break;
                c.t(x+11,sy,Draw.fit(font,title(entry.getKey()),width-70),c.quiet);
                c.rt(x+width-12,sy,Long.toString(entry.getValue()),c.ink);
                sy+=16;
            }
            c.t(x+11,bottom-72,"Stack value",c.quiet);
            c.rt(x+width-12,bottom-72,Draw.fit(font,money(number(price(pinned),"value",Double.NaN)),width-86),c.ink);
        }
        button(g,x+width-24,y+6,19,18,"×",false,this::closeDetail,false);
        button(g,x+9,bottom-55,width-18,19,"Recipes & uses",true,this::recipes,false);
        button(g,x+9,bottom-31,width-18,19,"Full item details",false,()->{
            fullLore=true; priorScroll=scroll; priorHeight=contentHeight; jumpTo(0);
        },false);
    }

    private String savedAge() {
        long time=data.savedAt;
        if (time<=0) return "Save time unknown";
        if (time<10_000_000_000L) time*=1000;
        long m=Math.max(0,System.currentTimeMillis()-time)/60000;
        return "Saved "+(m<1?"just now":m<60?m+" min ago":m<1440?m/60+" h ago":m/1440+" d ago");
    }
    private record InspectorLines(ProfileData.Item item,Font font,int cw,int textWidth,
            List<net.minecraft.util.FormattedCharSequence> lines,List<Integer> heights,int height) {}
    private InspectorLines inspectorLines;
    private final Anim menuAnim=new Anim();

    private void geometry() {
        pw=Math.min(860,Math.max(280,width-24)); ph=Math.min(470,Math.max(154,height-24));
        px=(width-pw)/2; py=(height-ph)/2;
        // Icons alone once the labels would squeeze the page; the profile picker moves up then.
        // Height counts too: at short windows the five nav rows ran into the profile picker at the
        // sidebar's foot, and the picker, hit-tested last, stole clicks from Bestiary.
        side=pw>=560 && ph>=NAV_Y+View.values().length*NAV_PITCH+52 ? SIDE_W : SIDE_ICONS;
        // No footer: the save age and Esc hint it held were noise, and the 14 rows go to content.
        cx=px+side+14; cw=pw-side-28; top=py+HEAD+(side==SIDE_W ? 8 : 27); bottom=py+ph-10;
        if(compactInspector()) {
            // At large GUI scales the profile chrome would leave one visible lore
            // line. Inspection gets the canvas; Back restores the profile layout.
            pw=width-24; ph=height-24; px=12; py=12; side=0;
            cx=px+12; cw=pw-24; top=py+10; bottom=py+ph-12;
        }
        scroll=Math.clamp(scroll,0,Math.max(0,contentHeight-(bottom-top)));
    }
    private boolean compactInspector() { return pinned!=null && height<330; }

    @Override public void extractRenderState(GuiGraphicsExtractor g,int mouseX,int mouseY,float delta) {
        super.extractRenderState(g,mouseX,mouseY,delta);
        withShownScroll(() -> draw(g,mouseX,mouseY));
    }

    /*
     * Wheel and page keys glide; everything else (tab change, Back, a new filter) snaps,
     * because those are a new page, not movement through this one. `scroll` stays the
     * target everywhere else; only the draw and the click's hit pass see the drawn value,
     * so hits always match what is on screen. Same 220 ms glide as the module browser.
     */
    private final Anim scrollAnim=new Anim();
    private boolean scrollGliding;
    private void withShownScroll(Runnable pass) {
        int target=scroll;
        if(!scrollGliding) scrollAnim.set(target);
        float shown=scrollAnim.glide(target,Theme.GLIDE_MS);
        if(Math.abs(shown-target)<0.5f) scrollGliding=false;
        int drawn=Math.round(shown);
        scroll=drawn;
        pass.run();
        // Gliding and untouched: restore the target, already clamped when the wheel or page
        // key set it. If the pass moved the scroll itself - a click that opened an item or a
        // tab, or draw()'s clamp - that new value wins. This used to restore the target
        // unconditionally, so an item clicked within ~150 ms of a wheel notch opened with its
        // lore scrolled down, and a tab clicked then opened at the old page's position.
        if(scrollGliding && scroll==drawn) scroll=target;
        else if(scrollGliding) { scrollGliding=false; scrollAnim.set(scroll); }
    }
    private void glideScroll(int next) { scrollGliding=true; scroll=next; }
    /** Moves without animating, for a new page: the same rule as the browser's jumpTo. */
    private void jumpTo(int value) { scroll=value; scrollGliding=false; scrollAnim.set(value); }

    private void draw(GuiGraphicsExtractor g,int mouseX,int mouseY) {
        geometry(); mx=mouseX; my=mouseY; hits.clear();
        if (prices!=null && !prices.fresh()) { prices=null; summarize(); priceError="Item prices are updating"; }
        if (g!=null) {
            Draw.rect(g,0,0,width,height,ProfileStyle.scrim());
            new Chrome(g,font).slab(px,py,pw,ph,Theme.panel(),ProfileStyle.line());
            if(!compactInspector()) {
                Draw.roundedRect(g,px,py,side,ph,Theme.RADIUS_LG,Draw.alpha(ProfileStyle.hair(),.55f),true,false,true,false);
                Draw.rect(g,px+side-1,py+8,1,ph-16,ProfileStyle.line());
                Draw.rect(g,px+side,top-9,pw-side,1,ProfileStyle.line());
            }
        }
        if(!compactInspector()) { header(g); sidebar(g); progressLine(g); }
        // A real scissor, not the per-element culling this page used to do: text, icons,
        // buttons and badges were drawn only while they fitted whole, so every scroll made
        // them blink in and out at both edges while the cards under them slid smoothly.
        // The scissor clips item icons too (Recipes clips its grid the same way).
        if(g!=null) g.enableScissor(compactInspector() ? px : px+side, top, px+pw-8, bottom);
        try {
            if (loading && !keepShown) {
                // Held back 150 ms: a cached profile answers within a frame, and the card
                // flashing for that frame read as a glitch rather than a load.
                if(System.currentTimeMillis()-loadingSince>=150) empty(g,"Opening "+requested,"Reading the latest saved profile.");
                contentHeight=0;
            } else if (data==null) {
                empty(g,"Profile unavailable",error);
                button(g,cx+18,top+85,78,22,"Try again",false,() -> load(true),false);
                contentHeight=0;
            } else if (splitInspector()) inspectBesideGrid(g);
            else if (pinned!=null) detail(g);
            else switch(view) {
                case OVERVIEW -> overview(g);
                case ITEMS -> inventory(g);
                case PETS -> pets(g);
                case PROGRESSION -> progression(g);
                case BESTIARY -> bestiary(g);
            }
        } finally { if(g!=null) g.disableScissor(); }
        if (maxScroll()>0) {
            float hot=g==null ? 0 : barHot.to(barGrab>=0 || overBar(mx,my) ? 1 : 0,Theme.EASE_FAST);
            Draw.scrollbar(g,barX(),top+2,barTrack(),maxScroll(),scroll,hot);
        }
        profileChoices(g);
    }

    private int maxScroll() { return Math.max(0,contentHeight-(bottom-top)); }
    private int barX() { return px+pw-6; }
    private int barTrack() { return Math.max(1,bottom-top-4); }
    /** Wider than the 3-unit bar it grabs. */
    private boolean overBar(double x,double y) { return maxScroll()>0 && x>=barX()-4 && x<barX()+6 && y>=top && y<bottom; }
    private int barGrab=-1;
    private final Anim barHot=new Anim();

    /**
     * A short accent segment running along the header rule while the profile or its prices
     * load. The "Opening" card was the only sign of life and it never moved, for up to 18 s;
     * a refresh now keeps the page up, so it needs a signal that is not the page.
     * Linear on purpose: it is a wait, not a movement with somewhere to land.
     */
    private void progressLine(GuiGraphicsExtractor g) {
        if(g==null || !(loading || pricesLoading)) return;
        int left=px+side, right=px+pw-8, span=right-left, seg=Math.max(24,span*3/10);
        float t=Starlight.motion?(System.currentTimeMillis()%1100)/1100f:.5f;
        int a=left+Math.round(t*(span+seg))-seg, b=a+seg;
        a=Math.max(left,a); b=Math.min(right,b);
        if(b>a) Draw.rect(g,a,top-9,b-a,1,ProfileStyle.accent());
    }

    private void header(GuiGraphicsExtractor g) {
        int y=py+12, close=px+pw-14-16, refresh=close-5-54, go=refresh-5-28, searchX=cx, searchW=Math.max(40,go-5-searchX);
        if (g!=null) {
            Draw.roundedOutline(g,searchX,y,searchW,20,5,searchFocused ? ProfileStyle.accent() : ProfileStyle.line(),ProfileStyle.input());
            MenuIcons.search(g,searchX+6,y+4,ProfileStyle.muted());
            String shown=Draw.fit(font,search,searchW-28);
            Draw.text(g,font,shown,searchX+23,y+6,ProfileStyle.text());
            if(searchFocused && searchCaret.on(search,search.length())) caret(g,searchX+23+font.width(shown),y+6);
        }
        hits.add(new Hit(searchX,y,searchW,20,() -> { searchFocused=true; filterFocused=false; }));
        button(g,go,y,28,20,"Go",false,this::searchPlayer,false);
        // Dimmed while it would do nothing (loading, or inside the 5 s cooldown): a click on
        // it used to vanish silently.
        boolean failed=System.currentTimeMillis()<refreshFailedUntil;
        button(g,refresh,y,54,20,failed ? "Failed" : "Refresh",false,() -> {
            if (loading || System.currentTimeMillis()<nextRefresh) return;
            nextRefresh=System.currentTimeMillis()+5000; load(true);
        },false,!loading && System.currentTimeMillis()>=nextRefresh,null);
        button(g,close,y,16,20,"x",false,this::onClose,false);
        if(data!=null && side!=SIDE_W) {
            int profileW=Math.min(110,cw/3);
            profileSelector(g,cx,py+36,profileW,15);
            siteButton(g,cx+profileW+5,py+36,cw-profileW-5,15);
        }
        if(g!=null && inside(mx,my,refresh,y,54,20))
            g.setTooltipForNextFrame(font,Component.literal("Refresh profile (R)"),mx,my);
    }

    /** Where the Main/Beta switch was: the same profile on the website, through the game's own
     *  open-link prompt so a stray click doesn't throw a browser up. */
    private final Draw.Caret searchCaret=new Draw.Caret(), filterCaret=new Draw.Caret();
    /** The same one-unit bar the command field in settings draws. */
    private void caret(GuiGraphicsExtractor g,int x,int textY) { Draw.rect(g,x,textY-2,1,11,ProfileStyle.text()); }

    private void siteButton(GuiGraphicsExtractor g,int x,int y,int w,int h) {
        String site="https://dragsim.co/stats/"+data.player+(data.profileId.isEmpty() ? "" : "/"+data.profileId);
        button(g,x,y,w,h,"View on dragsim.co",false,() -> ConfirmLinkScreen.confirmLinkNow(this,site),false);
    }

    private void sidebar(GuiGraphicsExtractor g) {
        boolean wide=side==SIDE_W;
        int head=wide ? px+10 : px+(side-30)/2, textX=px+46, textW=side-54;
        if (g!=null) {
            Draw.roundedRect(g,head,py+10,30,30,6,ProfileStyle.raised());
            if(data!=null) g.item(items.playerHead(data.uuid,data.player),head+7,py+17);
            if(wide) {
                String identity=data==null ? requested : (text(data.profile,"profile_mode","").equalsIgnoreCase("IRONMAN") ? "♲ " : "")+data.player;
                Draw.text(g,font,Draw.fit(font,identity,textW),textX,py+11,ProfileStyle.text());
                if(data==null) Draw.text(g,font,"Profile",textX,py+25,ProfileStyle.muted());
                else ProfileRank.draw(g,font,data.rank,textX,py+23,textW);
            }
        }
        navigation(g);
        if(data!=null && wide) {
            if (ph>=NAV_Y+View.values().length*NAV_PITCH+76 && g!=null)
                Draw.text(g,font,Draw.fit(font,savedAge(),side-20),px+10,py+ph-62,ProfileStyle.muted());
            profileSelector(g,px+8,py+ph-46,side-16,18);
            siteButton(g,px+8,py+ph-25,side-16,18);
        }
    }

    private void profileSelector(GuiGraphicsExtractor g,int x,int y,int w,int h) {
        boolean hot=inside(mx,my,x,y,w,h);
        if(g!=null) {
            float a=hover("@picker",hot || profileMenu);
            Draw.roundedRect(g,x,y,w,h,4,profileMenu ? ProfileStyle.raised() : Draw.lerp(ProfileStyle.input(),ProfileStyle.hover(),a));
            Draw.text(g,font,Draw.fit(font,data.profileName,w-28),x+8,y+(h-font.lineHeight)/2,Draw.lerp(ProfileStyle.muted(),ProfileStyle.text(),a));
            // The atlas arrows the menu uses, turning by cross-fade like its expand arrows.
            // This was a chevron built from six rectangles, the only hand-drawn arrow left.
            float open=pickerArrow.to(profileMenu ? 1 : 0,Theme.EASE_FAST);
            int color=Draw.lerp(ProfileStyle.muted(),ProfileStyle.accent(),a),ax=x+w-17,ay=y+(h-12)/2;
            MenuIcons.arrow(g,ax,ay,MenuIcons.Arrow.DOWN,color,1-open);
            MenuIcons.arrow(g,ax,ay,MenuIcons.Arrow.UP,color,open);
        }
        hits.add(new Hit(x,y,w,h,() -> { profileMenu=!profileMenu; searchFocused=false; filterFocused=false; }));
    }

    private final Anim pickerArrow=new Anim();

    private void profileChoices(GuiGraphicsExtractor g) {
        if(data==null) return;
        // Unfolds out of the picker over 150 ms and folds back in 100 (exits softer than
        // enters). Interruptible: glide turns round from wherever it is. Occasional, so it
        // earns motion; tabs and search stay instant. The hit pass (g==null) never animates:
        // rows are clickable at their resting place from the first frame.
        float in=g==null ? (profileMenu ? 1 : 0) : menuAnim.glide(profileMenu ? 1 : 0,profileMenu ? 150 : 100);
        if(in<=0.001f || (g==null && !profileMenu)) return;
        // Up from the picker at the foot of the sidebar; down from it in the narrow layout.
        boolean up=side==SIDE_W;
        int h=data.profiles.size()*25+8,w=Math.min(198,cw),x=up ? px+8 : cx,y=up ? Math.max(py+8,py+ph-48-h) : py+54;
        choicesY=y;
        // A reveal from the picker's side: the whole panel sits at rest under a scissor that
        // opens with `in`, so the cut edge is square and rows slide into view rather than
        // popping in one by one. `in` is already eased by glide; it used to be eased a second
        // time with outCubic, which put 79% of the 150 ms opening into the first 15 ms and
        // made it read as a snap with a tail.
        int shownH=Math.max(1,Math.round(h*in));
        int vy=up ? y+h-shownH : y,vb=vy+shownH;
        if(g!=null) {
            g.nextStratum();
            g.enableScissor(x,vy,x+w,vb);
            Draw.roundedOutline(g,x,y,w,h,5,ProfileStyle.line(),ProfileStyle.raised());
        }
        try {
            int i=0;
            for(ProfileData.Choice choice:data.profiles) {
                int yy=y+4+i++*25;
                String label=(choice.mode().equalsIgnoreCase("IRONMAN") ? "♲ " : "")+choice.name()+(choice.mode().equals("NORMAL") ? "" : " · "+title(choice.mode()));
                button(g,x+4,yy,w-8,23,label,choice.id().equals(selectedProfile),() -> {
                    selectedProfile=choice.id(); load(false);
                },false);
            }
        } finally { if(g!=null) g.disableScissor(); }
    }

    private void navigation(GuiGraphicsExtractor g) {
        boolean wide=side==SIDE_W;
        int x=px+(wide ? 8 : 4),w=side-(wide ? 16 : 8);
        String[] labels={"Overview","Items","Pets","Progression","Bestiary"};
        String[] icons={"compass","chest","bone","experience_bottle","writable_book"};
        for (View next:View.values()) {
            int ny=py+NAV_Y+next.ordinal()*NAV_PITCH;
            boolean selected=view==next,hot=inside(mx,my,x,ny,w,23);
            if (g!=null) {
                // Fades the way the menu's categories do (same speed, same .14 at rest), and
                // the bar below slides between rows: both used to change in one frame.
                float a=navHover.computeIfAbsent(next,k -> new Anim()).to(selected ? 1 : hot ? .55f : 0,Theme.EASE_FAST);
                if(a>.01f) Draw.roundedRect(g,x,ny,w,23,5,Draw.alpha(ProfileStyle.accent(),.14f*a));
                g.item(symbol(icons[next.ordinal()]),wide ? x+7 : x+(w-16)/2,ny+3);
                if(wide) Draw.text(g,font,labels[next.ordinal()],x+29,ny+7,selected ? ProfileStyle.accent() : Draw.lerp(ProfileStyle.muted(),ProfileStyle.text(),a));
                else if(hot) g.setTooltipForNextFrame(font,Component.literal(labels[next.ordinal()]),mx,my);
            }
            hits.add(new Hit(x,ny,w,23,() -> choose(next)));
        }
        if(g!=null) Draw.rect(g,x,navBar.at(py+NAV_Y+view.ordinal()*NAV_PITCH)+6,2,11,ProfileStyle.accent());
    }

    private final Map<View,Anim> navHover=new EnumMap<>(View.class);
    private final Map<String,Anim> hovers=new HashMap<>();
    /** A control's hover, 0..1, faded like every control in the menu. Keyed by label. */
    private float hover(String key,boolean hot) { return hovers.computeIfAbsent(key,k -> new Anim()).to(hot ? 1 : 0,Theme.EASE_FAST); }
    private final Marker navBar=new Marker(), itemTab=new Marker(), sectionTab=new Marker();

    /**
     * A selection mark that slides to the item chosen, on the same 180 ms glide as the
     * recipe viewer's category bar. Placed, not slid, when it shows again after a gap (another
     * page, the screen reopened), so it never flies in from wherever it was last.
     */
    private static final class Marker {
        private final Anim anim=new Anim();
        private long seen;
        int at(int target) {
            long now=System.nanoTime();
            if(now-seen>150_000_000L) anim.set(target);
            seen=now;
            return Math.round(anim.glide(target,180));
        }
    }

    private ItemStack symbol(String id) {
        if(Minecraft.getInstance().level==null) return ItemStack.EMPTY;
        return symbols.computeIfAbsent(id,key -> {
            var value=BuiltInRegistries.ITEM.getValue(Identifier.fromNamespaceAndPath("minecraft",key));
            return new ItemStack(value==null || value==Items.AIR ? Items.PAPER : value);
        });
    }

    private void emblem(GuiGraphicsExtractor g,String id,int x,int y) {
        if(g!=null && y+16>top && y<bottom) g.item(symbol(id),x,y);
    }

    private int y(int offset) { return top+offset-scroll; }
    private void heading(GuiGraphicsExtractor g,String heading,String subtitle) {
        text(g,heading,cx,y(3),ProfileStyle.text(),cw);
        text(g,subtitle,cx,y(20),ProfileStyle.muted(),cw);
    }

    private void overview(GuiGraphicsExtractor g) {
        text(g,"PROFILE OVERVIEW",cx,y(1),ProfileStyle.dim(),cw);
        int gap=10, first=(cw-gap)*3/5,rest=cw-first-gap,yy=y(20);
        card(g,cx,yy,first,64,ProfileStyle.surface());
        emblem(g,"gold_ingot",cx+10,yy+10);
        int worthBadge=badge(g,"networth","networth",-1,cx+first-10,yy+13);
        text(g,"Known net worth",cx+32,yy+13,ProfileStyle.muted(),first-44-worthBadge);
        double coins=number(data.profile,"coins",Double.NaN);
        String value=data.hidden ? "Private" : shownWorth();
        strong(g,value,cx+12,yy+31,ProfileStyle.obs(),first-24);
        text(g,data.hidden ? "Inventory value is hidden" : pricesLoading ? "Pricing saved items..." : prices==null ? "Item prices unavailable" :
                pricedCount+" priced · "+missingCount+" unpriced stacks"+(ProfileClient.countCosmetics() ? " · skins and dyes counted" : ""),cx+12,yy+49,ProfileStyle.dim(),first-24);
        int rx=cx+first+gap;
        card(g,rx,yy,rest,64,ProfileStyle.surface());
        text(g,"Purse",rx+10,yy+11,ProfileStyle.muted(),rest-20);
        String purse=compact(coins);
        right(g,purse,rx+rest-10,yy+11,ProfileStyle.obs());
        badge(g,"balance","coins",coins,rx+rest-10-font.width(purse)-6,yy+11);
        text(g,"Dragon essence",rx+10,yy+29,ProfileStyle.muted(),rest-20);
        right(g,compact(number(data.profile,"dragon_essence",Double.NaN)),rx+rest-10,yy+29,ProfileStyle.text());
        text(g,"Bits",rx+10,yy+47,ProfileStyle.muted(),rest-20);
        right(g,compact(number(data.profile,"bits",0)),rx+rest-10,yy+47,ProfileStyle.text());
        // A single-column layout preserves native slot sizes at larger GUI scales.
        boolean narrow=cw<500;
        int left=narrow ? cw : (cw-gap)/2,right=narrow ? cw : cw-left-gap;
        int offset=96,gearHeight=130;
        yy=y(offset); card(g,cx,yy,left,gearHeight,ProfileStyle.surface());
        emblem(g,"iron_chestplate",cx+10,yy+8);
        text(g,"Equipped gear",cx+32,yy+12,ProfileStyle.text(),left-110);
        button(g,cx+left-74,yy+7,64,20,"Browse",false,() -> { choose(View.ITEMS); containerType="inventory"; },true,true,MenuIcons.Arrow.RIGHT);
        if(data.hidden) text(g,"Inventory private",cx+12,yy+51,ProfileStyle.muted(),left-24);
        else {
            ProfileData.Container inventory=data.container("inventory");
            text(g,"Armor",cx+12,yy+34,ProfileStyle.dim(),left-24);
            for(int i=0;i<4;i++) slot(g,inventory==null ? null : inventory.slots().get(41+i),cx+12+i*27,yy+48,24,2);
            text(g,"Hotbar",cx+12,yy+82,ProfileStyle.dim(),left-24);
            int cell=Math.min(27,(left-22)/9);
            for(int i=0;i<9;i++) slot(g,inventory==null ? null : inventory.slots().get(i),cx+12+i*cell,yy+96,cell-2,2);
        }
        int sx=narrow ? cx : cx+left+gap,sy=narrow ? y(offset+gearHeight+10) : yy;
        card(g,sx,sy,right,gearHeight,ProfileStyle.surface());
        text(g,"Skills",sx+12,sy+12,ProfileStyle.text(),right-24);
        int row=sy+32,i=0;
        String[] skillIcons={"diamond_sword","diamond_pickaxe","bone","skeleton_skull"};
        for (String skill:List.of("combat","mining","taming","catacombs")) {
            ProfileData.Level level=prepared().skillLevel(skill);
            emblem(g,skillIcons[i++],sx+10,row-2);
            text(g,title(skill),sx+33,row,ProfileStyle.muted(),right-84);
            String lv=level.level()<0 ? "—" : "Lv "+level.level();
            right(g,lv,sx+right-12,row,ProfileStyle.text());
            if(skill.equals("mining")) badge(g,"mining_xp","Mining",number(object(data.profile,"skills"),"mining",-1),sx+right-12-font.width(lv)-6,row);
            if(skill.equals("catacombs")) badge(g,"catacombs_xp","Catacombs",number(object(data.profile,"skills"),"catacombs",-1),sx+right-12-font.width(lv)-6,row);
            bar(g,sx+33,row+13,right-45,level.progress(),ProfileStyle.accent()); row+=23;
        }
        offset+=gearHeight+12+(narrow ? gearHeight+10 : 0);
        long dragons=prepared().dragons;
        int cols=2,w=(cw-gap)/2;
        JsonObject slayer=object(data.profile,"slayer");
        long voidXp=SlayerProgress.voidboundXp(SlayerProgress.voidboundKills(object(data.profile,"bestiary")));
        String[][] cards={{"dragon_egg","Dragon progress","Heart tier "+integer(object(data.profile,"hotd"),"tier",0),compact(dragons)+" dragons defeated",""},
                {"rotten_flesh","Slayer","Revenant "+integer(slayer,"zombie_level",0),"Voidgloom "+integer(slayer,"enderman_level",0),"Voidbound "+SlayerProgress.level(voidXp)}};
        // Three slayers need a third line; both cards in the row grow together to stay even.
        for(i=0;i<cards.length;i++) {
            int x=cx+i%cols*(w+gap); yy=y(offset+i/cols*84);
            card(g,x,yy,w,74,ProfileStyle.surface()); emblem(g,cards[i][0],x+9,yy+8);
            text(g,cards[i][1],x+30,yy+12,ProfileStyle.text(),w-39);
            if(i==1) {
                String[][] rows={{"zombie","Revenant Slayer"},{"enderman","Enderman Slayer"},{"voidbound","Voidbound Slayer"}};
                for(int r=0;r<3;r++) {
                    double xpValue=r==2 ? voidXp : number(slayer,rows[r][0]+"_xp",-1);
                    int rank=badge(g,"slayer_"+rows[r][0]+"_xp",rows[r][1],xpValue,x+w-11,yy+31+r*14);
                    text(g,cards[i][2+r],x+11,yy+31+r*14,ProfileStyle.muted(),w-22-rank);
                }
            } else {
                text(g,cards[i][2],x+11,yy+31,ProfileStyle.muted(),w-22);
                text(g,cards[i][3],x+11,yy+45,ProfileStyle.dim(),w-22);
            }
        }
        contentHeight=offset+(cards.length+cols-1)/cols*84;
    }

    private List<ProfileData.Container> pages() {
        return prepared().pages(containerType);
    }

    private void inventory(GuiGraphicsExtractor g) {
        heading(g,"Items",data.hidden ? "Inventory access is private." : savedAge()+"  ·  Select a stack for totals and recipes.");
        if (data.hidden) { privacy(g); return; }
        int bx=cx,by=y(40),tabWidth=cw/5;
        String[][] tabs={{"inventory","Inventory","chest"},{"ender_chest","Ender","ender_chest"},{"storage","Storage","barrel"},{"accessories","Accessories","nether_star"},{"wardrobe","Wardrobe","leather_chestplate"}};
        int selectedX=cx;
        for (String[] tab:tabs) {
            if(containerType.equals(tab[0])) selectedX=bx;
            itemButton(g,bx,by,tabWidth-4,26,tab[2],tab[1],containerType.equals(tab[0]),() -> { containerType=tab[0]; page=0; jumpTo(0); pinned=null; filter=""; });
            bx+=tabWidth;
        }
        tabMarker(g,itemTab,selectedX,by,tabWidth-4,26);
        int offset=by-top+scroll+37;
        int searchY=y(offset),searchWidth=Math.max(80,cw-85);
        if(g!=null && visible(searchY,22)) {
            Draw.roundedOutline(g,cx,searchY,searchWidth,22,5,filterFocused ? ProfileStyle.accent() : ProfileStyle.line(),ProfileStyle.input());
            MenuIcons.search(g,cx+7,searchY+5,ProfileStyle.dim());
            // The cursor shows on an empty focused box too, before the placeholder: clicking
            // the box used to change nothing but the ring colour. A solid "_" before.
            String shown=Draw.fit(font,filter.isEmpty() ? "Search this section..." : filter,searchWidth-34);
            int textX=cx+25+(filterFocused && filter.isEmpty() ? 3 : 0);
            Draw.text(g,font,shown,textX,searchY+7,filter.isEmpty() ? ProfileStyle.dim() : ProfileStyle.text());
            if(filterFocused && filterCaret.on(filter,filter.length())) caret(g,filter.isEmpty() ? cx+25 : textX+font.width(shown),searchY+7);
        }
        contentHit(cx,searchY,searchWidth,22,() -> { filterFocused=true; searchFocused=false; });
        offset+=32;
        if(containerType.equals("wardrobe")) { wardrobe(g,offset); return; }
        if(containerType.equals("accessories")) { accessories(g,offset); return; }
        if(!filter.isBlank()) {
            List<ProfileData.Item> matches=prepared().search(containerType,filter);
            text(g,matches.size()+" matching stacks",cx,y(offset),ProfileStyle.muted(),cw); offset+=22;
            int cell=Math.clamp(cw/9,20,30),cols=Math.max(1,cw/cell);
            for(int i=0;i<matches.size();i++) {
                if(i%cols==0) stratum(g);
                slot(g,matches.get(i),cx+(i%cols)*cell,y(offset+i/cols*cell),cell-3);
            }
            contentHeight=offset+(matches.size()+cols-1)/cols*cell+20; return;
        }
        List<ProfileData.Container> pages=pages();
        if (pages.isEmpty()) { text(g,"No saved items in this section.",cx,y(offset+20),ProfileStyle.muted(),cw); contentHeight=offset+60; return; }
        if (!containerType.equals("inventory")) { pageGrid(g,pages,offset); return; }
        ProfileData.Container container=pages.get(0);
        // Armor stands left of the grid, as in the game's own inventory, instead of in a row
        // underneath: the grid is four rows tall, so the armor column costs no height at all.
        int cell=Math.clamp((cw-34)/10,16,30),gap=12,blockW=cell+gap+cell*9;
        int armorX=cx+(cw-blockW)/2,gridX=armorX+cell+gap;
        stratum(g);
        for (int i=0;i<4;i++) slot(g,container.slots().get(41+i),armorX,y(offset+i*cell+(i==3 ? 5 : 0)),cell-2);
        for (int row=0;row<4;row++) for (int col=0;col<9;col++) {
            if(col==0) stratum(g);
            int index=row==3 ? col : 9+row*9+col;
            slot(g,container.slots().get(index),gridX+col*cell,y(offset+row*cell+(row==3 ? 5 : 0)),cell-2);
        }
        offset+=4*cell+15;
        // Preserve unusual inventory slots rather than silently losing data.
        List<ProfileData.Item> extra=container.slots().values().stream().filter(it -> it.slot()>=36 && (it.slot()<41 || it.slot()>44)).toList();
        for (int i=0;i<extra.size();i++) slot(g,extra.get(i),gridX+i*cell,y(offset),cell-2);
        if (!extra.isEmpty()) offset+=cell+10;
        contentHeight=offset+6;
    }

    /** Storage and the ender chest used to show one 9-wide page alone in an 800-wide frame,
     *  mostly blank, with a pager to reach the other 26. Every page with something in it now
     *  shows at once as its own small grid, as many across as fit, and scrolling replaces
     *  the pager. Empty pages fold into one line instead of costing a grid of blank slots. */
    private void pageGrid(GuiGraphicsExtractor g,List<ProfileData.Container> pages,int offset) {
        List<ProfileData.Container> used=prepared().usedPages(containerType);
        if (used.isEmpty()) { text(g,"Nothing saved here.",cx,y(offset+6),ProfileStyle.muted(),cw); contentHeight=offset+40; return; }
        int cell=used.size()==1 ? Math.clamp((cw-22)/9,16,30) : 24,gap=14,pageW=9*cell;
        int cols=Math.max(1,Math.min(used.size(),(cw+gap)/(pageW+gap)));
        int gridX=cx+(cw-(cols*pageW+(cols-1)*gap))/2,rowY=offset;
        for (int i=0;i<used.size();i+=cols) {
            int rowH=0;
            for (int j=i;j<Math.min(used.size(),i+cols);j++) {
                ProfileData.Container c=used.get(j); int x=gridX+(j-i)*(pageW+gap),rows=(c.capacity()+8)/9;
                int pageHeight=(used.size()>1 ? 13 : 0)+rows*cell;
                rowH=Math.max(rowH,pageHeight);
                if(y(rowY)+pageHeight<=top || y(rowY)>=bottom) continue;
                // A stratum per row of slots: the game checks each element against everything
                // already in its stratum, so a wall of pages in one stratum cost the square
                // of its slots. The same fix took the storage wall from 31 to 308 fps.
                stratum(g);
                if (used.size()>1) text(g,c.name(),x+1,y(rowY),ProfileStyle.muted(),pageW);
                int gy=rowY+(used.size()>1 ? 13 : 0);
                for (int s=0;s<c.capacity();s++) {
                    if(s%9==0) stratum(g);
                    slot(g,c.slots().get(s),x+(s%9)*cell,y(gy+(s/9)*cell),cell-2);
                }
                rowH=Math.max(rowH,gy-rowY+rows*cell);
            }
            rowY+=rowH+12;
        }
        int empty=pages.size()-used.size();
        if (empty>0) { text(g,empty+" empty page"+(empty==1 ? "" : "s")+" not shown",cx,y(rowY),ProfileStyle.dim(),cw); rowY+=18; }
        contentHeight=rowY+4;
    }

    private void pets(GuiGraphicsExtractor g) {
        heading(g,"Pets",data.hidden ? "Pets are private." : "Active first, then alphabetical. Hover or click for details.");
        if (data.hidden) { privacy(g); return; }
        List<ProfileData.Item> pets=collection().pets;
        int columns=Math.max(1,cw/155),w=(cw-(columns-1)*8)/columns;
        text(g,"Owned · "+pets.size(),cx,y(42),ProfileStyle.muted(),cw);
        for(int i=0;i<pets.size();i++) {
            ProfileData.Item pet=pets.get(i); int x=cx+(i%columns)*(w+8),yy=y(62+i/columns*45);
            if(yy+39<=top || yy>=bottom) continue;
            if(i%columns==0) stratum(g);
            card(g,x,yy,w,39,ProfileStyle.input()); slot(g,pet,x+6,yy+7,24,2);
            text(g,pet.name().replace("[Lvl 100] ",""),x+37,yy+8,ProfileItems.color(pet.rarity()),w-43);
            JsonObject extra=object(object(pet.raw(),"extra"),"pet_data");
            text(g,"Lv 100"+(bool(extra,"active") ? " · Active" : ""),x+37,yy+24,ProfileStyle.muted(),w-43);
        }
        int offset=62+(pets.size()+columns-1)/columns*45+16;
        text(g,"Missing species · "+collection().missingPets.size(),cx,y(offset),ProfileStyle.muted(),cw); offset+=21;
        contentHeight=suggestionGrid(g,collection().missingPets,offset)+14;
    }

    private void wardrobe(GuiGraphicsExtractor g,int offset) {
        List<ProfileData.Container> sets=pages().stream().filter(c -> !c.slots().isEmpty())
                .filter(c -> filter.isBlank() || c.slots().values().stream().anyMatch(it -> it.name().toLowerCase(Locale.ROOT).contains(filter.toLowerCase(Locale.ROOT)))).toList();
        int equipped=integer(object(data.profile,"wardrobe"),"equipped",-1);
        text(g,"Wardrobe · "+sets.size()+" sets"+(equipped>=0 ? " · Set "+(equipped+1)+" equipped" : ""),cx,y(offset),ProfileStyle.text(),cw); offset+=20;
        // Sets were narrow columns of bare icons in the middle of the frame. Each set is now a
        // card with its pieces named, up to four across, so a set reads without hovering every
        // icon and seven sets fit in two rows.
        int gap=10,cols=Math.max(1,Math.min(4,Math.min(sets.size(),(cw+gap)/(170+gap)))),w=(cw-(cols-1)*gap)/cols,cardH=4*24+28;
        for(int i=0;i<sets.size();i++) {
            var set=sets.get(i); int x=cx+i%cols*(w+gap),yy=y(offset+i/cols*(cardH+gap));
            if(yy+cardH<=top || yy>=bottom) continue;
            stratum(g);
            boolean active=set.id().equals("wardrobe/"+equipped);
            card(g,x,yy,w,cardH,active ? Draw.lerp(ProfileStyle.surface(),ProfileStyle.accent(),.10f) : ProfileStyle.surface());
            text(g,set.name().replace("Wardrobe ","Set ")+(active ? "  ·  Equipped" : ""),x+8,yy+8,active ? ProfileStyle.accent() : ProfileStyle.muted(),w-16);
            for(int piece=0;piece<4;piece++) {
                ProfileData.Item item=set.slots().get(piece); int pieceY=yy+24+piece*24;
                slot(g,item,x+6,pieceY,22,2);
                text(g,item==null ? "Empty" : item.name(),x+34,pieceY+7,item==null ? ProfileStyle.dim() : ProfileItems.color(item.rarity()),w-42);
            }
        }
        contentHeight=offset+(sets.size()+cols-1)/cols*(cardH+gap)+4;
    }

    private List<ProfileData.Item> filtered(List<ProfileData.Item> source) {
        return prepared().filter(source,filter,false);
    }
    private void accessories(GuiGraphicsExtractor g,int offset) {
        List<ProfileData.Item> owned=filtered(collection().accessories),missing=filtered(collection().missingAccessories);
        text(g,"Owned · "+owned.size()+" unique accessories",cx,y(offset),ProfileStyle.text(),cw); offset+=21;
        int cols=Math.max(1,cw/29);
        for(int i=0;i<owned.size();i++) {
            if(i%cols==0) stratum(g);
            slot(g,owned.get(i),cx+i%cols*29,y(offset+i/cols*29),26);
        }
        offset+=(owned.size()+cols-1)/cols*29+19;
        text(g,"Missing / upgrades · "+missing.size(),cx,y(offset),ProfileStyle.text(),cw); offset+=17;
        text(g,"Highest catalog tier per family; includes accessories in storage.",cx,y(offset),ProfileStyle.dim(),cw); offset+=21;
        contentHeight=suggestionGrid(g,missing,offset)+14;
    }
    private int suggestionGrid(GuiGraphicsExtractor g,List<ProfileData.Item> source,int offset) {
        int cols=Math.max(1,cw/154),w=(cw-(cols-1)*8)/cols;
        for(int i=0;i<source.size();i++) {
            int x=cx+i%cols*(w+8),yy=y(offset+i/cols*36);
            if(yy+26<=top || yy>=bottom) continue;
            if(i%cols==0) stratum(g);
            slot(g,source.get(i),x,yy,26);
            text(g,source.get(i).name(),x+33,yy+3,ProfileStyle.muted(),w-36);
            text(g,"Not owned",x+33,yy+17,ProfileStyle.dim(),w-36);
        }
        return offset+(source.size()+cols-1)/cols*36;
    }

    private void progression(GuiGraphicsExtractor g) {
        heading(g,"Progression","The parts of Dragsim that shape this profile.");
        String[][] sections={{"mining","Mining","diamond_pickaxe"},{"skills","Skills & slayer","diamond_sword"},{"dungeons","Dungeons","skeleton_skull"},{"forge","Forge","anvil"}};
        int tabW=cw/4,selectedX=cx;
        for(int i=0;i<sections.length;i++) {
            String[] section=sections[i];
            if(progressionSection.equals(section[0])) selectedX=cx+i*tabW;
            itemButton(g,cx+i*tabW,y(40),tabW-4,26,section[2],section[1],progressionSection.equals(section[0]),() -> { progressionSection=section[0]; jumpTo(0); });
        }
        tabMarker(g,sectionTab,selectedX,y(40),tabW-4,26);
        int offset=80;
        if(progressionSection.equals("mining")) { contentHeight=miningTree(g,offset); return; }
        if(progressionSection.equals("skills")) {
        text(g,"Skills",cx,y(offset),ProfileStyle.text(),cw); offset+=23;
        int cols=cw>=330 ? 2 : 1,sw=(cw-10*(cols-1))/cols;
        List<String> skillNames=List.of("combat","mining","taming","catacombs");
        for(int i=0;i<skillNames.size();i++) {
            String skill=skillNames.get(i); double xp=number(object(data.profile,"skills"),skill,0);
            ProfileData.Level level=prepared().skillLevel(skill);
            int sx=cx+(i%cols)*(sw+10),sy=y(offset+i/cols*65);
            card(g,sx,sy,sw,55,ProfileStyle.surface());
            emblem(g,new String[]{"diamond_sword","diamond_pickaxe","bone","skeleton_skull"}[i],sx+9,sy+8);
            text(g,title(skill),sx+32,sy+12,ProfileStyle.text(),sw-89);
            String lv=level.level()<0 ? "—" : "Lv "+level.level();
            right(g,lv,sx+sw-10,sy+10,ProfileStyle.accent());
            if(skill.equals("mining")) badge(g,"mining_xp","Mining",xp,sx+sw-10-font.width(lv)-6,sy+10);
            if(skill.equals("catacombs")) badge(g,"catacombs_xp","Catacombs",xp,sx+sw-10-font.width(lv)-6,sy+10);
            text(g,compact(xp)+" XP"+(level.maxed() ? " · Max level" : ""),sx+10,sy+28,ProfileStyle.muted(),sw-20);
            bar(g,sx+10,sy+44,sw-20,level.progress(),ProfileStyle.accent());
        }
        offset+=(skillNames.size()+cols-1)/cols*65+9;
        text(g,"Slayer",cx,y(offset),ProfileStyle.text(),cw); offset+=23;
        JsonObject slayer=object(data.profile,"slayer");
        // Voidbound has no XP in the profile; it is worked out from boss kills (SlayerProgress).
        long[] voidKills=SlayerProgress.voidboundKills(object(data.profile,"bestiary"));
        String[][] slayers={{"Revenant","zombie"},{"Voidgloom","enderman"},{"Voidbound","voidbound"}};
        int slayerCols=cw>=480 ? 3 : cols,slayerW=(cw-10*(slayerCols-1))/slayerCols;
        for(int i=0;i<slayers.length;i++) {
            int sx=cx+(i%slayerCols)*(slayerW+10),sy=y(offset+i/slayerCols*70);
            String id=slayers[i][1];
            boolean voidbound=id.equals("voidbound");
            long xp=voidbound ? SlayerProgress.voidboundXp(voidKills) : (long)number(slayer,id+"_xp",0);
            int level=voidbound ? SlayerProgress.level(xp) : integer(slayer,id+"_level",0);
            card(g,sx,sy,slayerW,60,ProfileStyle.surface());
            int rank=badge(g,"slayer_"+id+"_xp",slayers[i][0]+" Slayer",voidbound || slayer.has(id+"_xp") ? xp : -1,sx+slayerW-10,sy+10);
            text(g,slayers[i][0],sx+10,sy+10,ProfileStyle.text(),slayerW-20-rank);
            text(g,"Level "+level,sx+10,sy+27,ProfileStyle.accent(),slayerW-20);
            text(g,compact(xp)+" total XP",sx+10,sy+44,ProfileStyle.muted(),slayerW-20);
        }
        offset+=(slayers.length+slayerCols-1)/slayerCols*70+9;
        contentHeight=offset; return;
        }
        if(progressionSection.equals("dungeons")) {
        JsonObject dungeon=object(data.profile,"dungeons");
        text(g,"Dungeon class levels",cx,y(offset),ProfileStyle.text(),cw); offset+=23;
        int cols=cw>=330 ? 2 : 1,sw=(cw-10*(cols-1))/cols;
        var levels=prepared().dungeonLevels;
        for(int i=0;i<levels.size();i++) {
            var progress=levels.get(i); var level=progress.level();
            int sx=cx+i%cols*(sw+10),sy=y(offset+i/cols*65);
            if(sy+55<=top || sy>=bottom) continue;
            if(i%cols==0) stratum(g);
            card(g,sx,sy,sw,55,ProfileStyle.surface());
            emblem(g,progress.icon(),sx+9,sy+8);
            String lv=level.level()<0 ? "—" : "Lv "+level.level();
            right(g,lv,sx+sw-10,sy+10,ProfileStyle.accent());
            int rank=progress.key().equals("catacombs") ? badge(g,"catacombs_xp","Catacombs",level.xp(),sx+sw-16-font.width(lv),sy+10) : 0;
            text(g,progress.label(),sx+32,sy+12,ProfileStyle.text(),sw-89-rank);
            String xp=level.level()<0 ? "Level unavailable" : level.maxed() ? compact(level.xp())+" XP · Max level"
                    : compact(progress.earned())+" / "+compact(progress.needed())+" XP";
            text(g,xp,sx+10,sy+28,ProfileStyle.muted(),sw-20);
            bar(g,sx+10,sy+44,sw-20,level.progress(),ProfileStyle.accent());
        }
        offset+=(levels.size()+cols-1)/cols*65+9;
        offset=section(g,"Floor completions",prepared().floorCompletions,offset,ProfileFormat::number);
        offset=dungeonBests(g,offset);
        offset=section(g,"Essence",object(dungeon,"essence"),offset,ProfileFormat::compact);
        contentHeight=offset; return;
        }
        JsonArray forge=data.hidden ? new JsonArray() : array(data.profile,"forge");
        text(g,"Forge",cx,y(offset),ProfileStyle.text(),cw); offset+=21;
        if(forge.isEmpty()) { text(g,"No saved forge jobs.",cx+8,y(offset),ProfileStyle.muted(),cw-16); offset+=28; }
        for(JsonElement element:forge) if(element.isJsonObject()) {
            JsonObject job=element.getAsJsonObject(); int yy=y(offset); card(g,cx,yy,cw,36,ProfileStyle.surface());
            text(g,title(text(job,"recipe","Unknown recipe")),cx+10,yy+8,ProfileStyle.text(),cw-75);
            String state=text(job,"stage","");
            long remaining=(long)(number(job,"started",0)+number(job,"duration",0)-System.currentTimeMillis());
            String label=state.equals("READY") || remaining<=0 ? "Ready" : Math.max(1,remaining/60000)+"m";
            right(g,label,cx+cw-10,yy+8,label.equals("Ready") ? ProfileStyle.pos() : ProfileStyle.muted());
            text(g,"Slot "+(integer(job,"slot",0)+1),cx+10,yy+23,ProfileStyle.dim(),cw-20); offset+=43;
        }
        contentHeight=offset+12;
    }

    private int miningTree(GuiGraphicsExtractor g,int offset) {
        JsonObject hotd=object(data.profile,"hotd");
        int tier=integer(hotd,"tier",0),core=integer(hotd,"core",0);
        String ability=title(text(hotd,"ability","Unselected"));
        // Ten tiers under a three-line summary ran off the bottom and had to be scrolled. The
        // summary now sits in a panel beside the tree when there is room, and the row pitch
        // shrinks to the height left so every tier fits where it can (22 px at the least).
        int tiers=ProfileMining.TIERS;
        int panelW=190,gap=24,pitch=Math.clamp((bottom-top-offset-4)/tiers,22,30);
        boolean side=cw>=8*pitch+gap+panelW;
        int gridX;
        if(side) {
            gridX=cx+(cw-(8*pitch+gap+panelW))/2;
            int px0=gridX+8*pitch+gap,py0=y(offset);
            card(g,px0,py0,panelW,112,ProfileStyle.surface());
            text(g,"Heart of the Dragon",px0+10,py0+10,ProfileStyle.text(),panelW-20);
            text(g,"Tier "+tier+"  ·  Core "+core+"/"+ProfileMining.CORE_MAX,px0+10,py0+24,ProfileStyle.muted(),panelW-20);
            String[][] rows={{"Ender powder",compact(number(hotd,"ender",0))},{"Void powder",compact(number(hotd,"void",0))},
                    {"Ability",ability},{"Tokens",Integer.toString(integer(hotd,"tokens",0))}};
            int[] colors={ProfileStyle.obs(),ProfileStyle.accent(),ProfileStyle.text(),ProfileStyle.text()};
            for(int i=0;i<rows.length;i++) {
                text(g,rows[i][0],px0+10,py0+46+i*15,ProfileStyle.dim(),panelW/2);
                right(g,Draw.fit(font,rows[i][1],panelW/2),px0+panelW-10,py0+46+i*15,colors[i]);
            }
        } else {
            text(g,"Heart of the Dragon · Tier "+tier,cx,y(offset),ProfileStyle.text(),cw-90);
            right(g,"Core "+core+"/"+ProfileMining.CORE_MAX,cx+cw,y(offset),ProfileStyle.muted());
            offset+=18;
            text(g,"Ender "+compact(number(hotd,"ender",0))+"  ·  Void "+compact(number(hotd,"void",0))+"  ·  "+ability,cx,y(offset),ProfileStyle.muted(),cw);
            offset+=20;
            pitch=Math.clamp((bottom-top-offset-4)/tiers,22,30);
            gridX=cx+(cw-8*pitch)/2;
        }
        // A node is drawn smaller than its pitch so neighbours keep a gap. Below 28 there is
        // no room for the icon and the level under it, so the level sits over the icon's
        // corner the way an item count does.
        int node=pitch-4,treeTop=offset;
        boolean roomy=pitch>=28;
        // Tiers are a plain number beside a thin rail that fills up to the unlocked tier. They
        // were boxed tiles the same size as the nodes, which read as ten more nodes.
        int railX=gridX+node-3;
        for(int row=0;row<tiers;row++) {
            int nodeTier=tiers-row,yy=y(treeTop+row*pitch);
            boolean open=nodeTier<=tier;
            if(g!=null) {
                int vt=Math.max(top,yy-(pitch-node)),vb=Math.min(bottom,yy+node+1);
                if(vb>vt) Draw.rect(g,railX,vt,2,vb-vt,open ? Draw.alpha(ProfileStyle.pos(),.55f) : ProfileStyle.hair());
            }
            right(g,Integer.toString(nodeTier),railX-5,yy+(node-7)/2,open ? ProfileStyle.pos() : ProfileStyle.dim());
        }
        stratum(g);
        for(ProfileMining.Node n:ProfileMining.NODES) {
            int level=ProfileMining.level(n,hotd),x=gridX+n.column()*pitch,yy=y(treeTop+(tiers-n.tier())*pitch);
            boolean active=n.ability() && n.id().equalsIgnoreCase(text(hotd,"ability",""));
            String icon=n.id().equals("CORE_OF_THE_DRAGON") ? "nether_star" : n.ability() ? active ? "emerald_block" : "coal_block" : level>=n.maximum() ? "diamond" : level>0 ? "emerald" : "coal";
            card(g,x,yy,node,node+1,active ? Draw.lerp(ProfileStyle.input(),ProfileStyle.accent(),.2f) : ProfileStyle.input());
            String label=Integer.toString(level);
            if(roomy) {
                emblem(g,icon,x+(node-16)/2,yy+1);
                text(g,label,x+(node-font.width(label))/2,yy+node-8,level>0 ? ProfileStyle.text() : ProfileStyle.dim(),node);
            } else {
                emblem(g,icon,x+(node-16)/2,yy+(node+1-16)/2);
                if(level>0) right(g,label,x+node-1,yy+node-7,ProfileStyle.text());
            }
            if(g!=null && inside(mx,my,x,yy,node,node+1) && my>=top && my<bottom) {
                List<Component> tip=new ArrayList<>();
                tip.add(Component.literal(n.name()).withColor(active ? 0x55FFFF : 0x55FF55));
                tip.add(Component.literal("Level "+level+"/"+n.maximum()).withColor(0xAAAAAA));
                tip.add(Component.literal("Heart of the Dragon tier "+n.tier()).withColor(0x777777));
                if(n.ability()) tip.add(Component.literal(active ? "Selected pickaxe ability" : "Pickaxe ability").withColor(0xFFAA00));
                else if(n.tier()>tier) tip.add(Component.literal("Tier locked").withColor(0xFF5555));
                else if(level==0) tip.add(Component.literal("Not allocated").withColor(0x777777));
                g.setTooltipForNextFrame(font,tip,Optional.empty(),mx,my);
            }
        }
        int end=treeTop+tiers*pitch+10;
        JsonObject unknown=prepared().unknownNodes;
        if(!unknown.isEmpty()) end=section(g,"Additional saved nodes",unknown,end,ProfileFormat::number);
        return end;
    }

    private int section(GuiGraphicsExtractor g,String name,JsonObject object,int offset,Function<Double,String> format) {
        text(g,name,cx,y(offset),ProfileStyle.text(),cw); offset+=21;
        // Bestiary snapshots supply family order; ordinary metrics retain value order.
        List<ProfileViewData.Metric> values=prepared().metrics(object);
        if(values.isEmpty()) { text(g,"No recorded progress.",cx+9,y(offset),ProfileStyle.dim(),cw-18); return offset+32; }
        int columns=cw>=420 ? 2 : 1,w=(cw-10*(columns-1))/columns;
        for(int i=0;i<values.size();i++) {
            var value=values.get(i); int x=cx+(i%columns)*(w+10),yy=y(offset+i/columns*29);
            // Preserve full section height and ordering, but do no text, icon or
            // leaderboard preparation for rows clipped out of the viewport.
            if(yy+26<=top || yy>=bottom) continue;
            if(i%columns==0) stratum(g);
            boolean bestiary=name.startsWith("Bestiary");
            int cap=bestiary ? BestiaryProgress.cap(value.key())
                    : name.equals("Collections") ? BestiaryProgress.collectionCap(value.key()) : 0;
            boolean maxed=BestiaryProgress.reached(cap,value.value());
            int gold=ProfileStyle.complete();
            card(g,x,yy,w,26,maxed ? Draw.lerp(ProfileStyle.surface(),gold,.045f) : ProfileStyle.surface());
            if(maxed) card(g,x,yy+6,2,14,Draw.alpha(gold,.7f));
            emblem(g,sectionSymbol(name,value.key()),x+7,yy+5);
            String amount=format.apply(value.value());
            String label=value.label();
            if(g!=null && cap>0 && inside(mx,my,x,yy,w,26) && my>=top && my<bottom) {
                g.setTooltipForNextFrame(font,List.of(Component.literal(label).withColor(ProfileStyle.text()),
                        Component.literal((bestiary ? "Kills: " : "Collected: ")+ProfileFormat.number(value.value())+" / "+ProfileFormat.number(cap)).withColor(ProfileStyle.muted()),
                        Component.literal(maxed ? "MAX" : ProfileFormat.number(cap-value.value())+(bestiary ? " kills to max" : " to max"))
                                .withColor(maxed ? gold : ProfileStyle.dim())),Optional.empty(),mx,my);
            }
            int stampWidth=maxed ? font.width("MAX")+12 : 0;
            int reserved=maxed ? stampWidth+8 : 0;
            if(maxed) {
                int stampX=x+w-10-font.width(amount)-8-stampWidth;
                // A quiet inset border separates completion from leaderboard pills.
                // Use card() for both layers so partially scrolled badges clip cleanly.
                card(g,stampX,yy+5,stampWidth,16,Draw.lerp(ProfileStyle.input(),gold,.38f));
                card(g,stampX+1,yy+6,stampWidth-2,14,Draw.lerp(ProfileStyle.input(),gold,.12f));
                text(g,"MAX",stampX+6,yy+9,gold,stampWidth-12);
            }
            // Bestiary entries with a Dragsim board (Golden Dragons) carry their rank.
            int ranked=bestiary ? badge(g,"bestiary_"+value.key(),label+" kills",
                    value.value(),x+w-10-font.width(amount)-6-reserved,yy+9) : 0;
            text(g,label,x+31,yy+9,maxed ? ProfileStyle.text() : ProfileStyle.muted(),w-45-font.width(amount)-ranked-reserved);
            right(g,amount,x+w-10,yy+9,maxed ? gold : ProfileStyle.text());
        }
        return offset+(values.size()+columns-1)/columns*29+15;
    }

    private String sectionSymbol(String section,String key) {
        String id=key.toLowerCase(Locale.ROOT);
        if(section.endsWith("Dragons")) return "dragon_head";
        id=id.replaceFirst("^mine_","");
        id=switch(id) { case "ender_stone" -> "end_stone"; case "summoning_eye" -> "ender_eye"; case "rough_amethyst" -> "amethyst_shard"; default -> id; };
        if(BuiltInRegistries.ITEM.containsKey(Identifier.fromNamespaceAndPath("minecraft",id))) return id;
        if(id.contains("dragon")) return "dragon_head";
        if(id.contains("enderman") || id.contains("void")) return "ender_pearl";
        if(id.contains("zombie") || id.contains("revenant")) return "rotten_flesh";
        if(id.contains("skeleton") || id.contains("skeletor")) return "bone";
        if(id.contains("blaze")) return "blaze_rod";
        if(id.contains("spider")) return "spider_eye";
        if(id.contains("zealot")) return "ender_eye";
        if(id.contains("ghoul")) return "zombie_head";
        if(id.contains("watcher")) return "skeleton_skull";
        if(id.contains("protector")) return "iron_block";
        if(id.contains("defender")) return "ender_pearl";
        if(id.contains("mithril") || id.contains("titanium")) return "prismarine_crystals";
        return section.equals("Collections") ? "diamond" : section.contains("XP") ? "experience_bottle" : section.contains("completions") ? "ladder" : "nether_star";
    }

    private void bestiary(GuiGraphicsExtractor g) {
        heading(g,"Bestiary & collections","Every recorded kill and gathered collection.");
        int offset=42;
        offset=section(g,"Collections",prepared().collections,offset,ProfileFormat::compact);
        for(var group:prepared().bestiaryGroups()) offset=section(g,"Bestiary · "+group.name(),group.values(),offset,ProfileFormat::compact);
        offset=groupedSection(g,"RNG meters",prepared().meters,offset);
        contentHeight=offset;
    }

    private int groupedSection(GuiGraphicsExtractor g,String heading,JsonObject values,int offset) {
        for(var group:prepared().groups(values)) offset=section(g,heading+" · "+group.name(),group.values(),offset,ProfileFormat::compact);
        return offset;
    }

    private int dungeonBests(GuiGraphicsExtractor g,int offset) {
        text(g,"S+ personal bests",cx,y(offset),ProfileStyle.text(),cw); offset+=21;
        int columns=cw>=420 ? 2 : 1,w=(cw-10*(columns-1))/columns;
        for(int i=0;i<2;i++) {
            int x=cx+i%columns*(w+10),yy=y(offset+i/columns*29);
            if(yy+26<=top || yy>=bottom) continue;
            String floor="F"+(i+1); JsonObject record=object(dungeonRecords,floor);
            int seconds=integer(record,"seconds",0);
            card(g,x,yy,w,26,ProfileStyle.surface()); emblem(g,"clock",x+7,yy+5);
            String time=seconds>0 ? String.format(Locale.ROOT,"%d:%02d",seconds/60,seconds%60)
                    : dungeonRecordsLoading ? "Loading…" : dungeonRecordsFailed ? "Unavailable" : "Not recorded";
            text(g,floor,x+31,yy+9,ProfileStyle.muted(),w-45-font.width(time));
            right(g,time,x+w-10,yy+9,seconds>0 ? ProfileStyle.complete() : ProfileStyle.dim());
            if(g!=null && inside(mx,my,x,yy,w,26) && my>=top && my<bottom)
                g.setTooltipForNextFrame(font,Component.literal(seconds>0 ? "Fastest observed S+ run on this profile."
                        : dungeonRecordsLoading ? "Loading recorded S+ runs." : dungeonRecordsFailed ? "Could not load recorded runs. Refresh to try again."
                        : "No S+ run has been recorded for this profile yet."),mx,my);
        }
        return offset+(2+columns-1)/columns*29+15;
    }

    private void detail(GuiGraphicsExtractor g) {
        int yy=top+2;
        button(g,cx,yy,60,20,"Back",false,this::closeDetail,true,true,MenuIcons.Arrow.LEFT);
        boolean catalogOnly=pinned.location().startsWith("catalog/");
        if(g!=null) g.item(items.icon(pinned),cx+72,yy+2);
        text(g,catalogOnly ? "Catalog preview · Not owned" : "Saved ×"+stock,cx+96,yy+6,ProfileStyle.muted(),catalogOnly?cw-100:cw-169);
        if (!catalogOnly && !data.hidden) button(g,cx+cw-68,yy,68,20,"Recipes",true,this::recipes,true);
        JsonObject estimate=price(pinned);
        double value=number(estimate,"value",Double.NaN);
        String method=text(estimate,"method","");
        boolean sideBySide=cw>=450;
        // The wrapped lore depends only on the item, the font and the width, and it was
        // being rebuilt and re-split every frame (and again for each click's hit pass).
        InspectorLines il=inspectorLines;
        if(il==null || il.item()!=pinned || il.font()!=font || il.cw()!=cw) {
            List<Component> lore=new ArrayList<>();
            lore.add(items.nameLine(pinned));
            lore.addAll(items.lore(pinned));
            int natural=lore.stream().mapToInt(font::width).max().orElse(180);
            int tw=Math.clamp(natural,180,Math.min(286,cw-32));
            List<net.minecraft.util.FormattedCharSequence> ls=new ArrayList<>();
            List<Integer> hs=new ArrayList<>();
            int lh=0;
            for(int i=0;i<lore.size();i++) {
                Component line=lore.get(i);
                if(line.getString().isEmpty()) {
                    ls.add(Component.empty().getVisualOrderText()); hs.add(5); lh+=5;
                } else for(var part:font.split(line,tw)) {
                    int height=i==0 ? 13 : 10;
                    ls.add(part); hs.add(height); lh+=height;
                }
            }
            inspectorLines=il=new InspectorLines(pinned,font,cw,tw,List.copyOf(ls),List.copyOf(hs),lh);
        }
        int textWidth=il.textWidth();
        int tipW=textWidth+24,priceW=164,gap=20;
        int tipX=cx+Math.max(0,(cw-tipW-(sideBySide ? priceW+gap : 0))/2);
        int tipY=top+(sideBySide || catalogOnly ? 44 : 50);
        if(!sideBySide && !catalogOnly) {
            text(g,"Value "+money(value)+(method.isEmpty() ? "" : " · "+method),cx,top+32,ProfileStyle.obs(),cw);
        }
        List<net.minecraft.util.FormattedCharSequence> lines=il.lines();
        List<Integer> heights=il.heights();
        int loreHeight=il.height();
        int viewport=Math.max(20,bottom-tipY-5),tipH=Math.min(loreHeight+24,viewport);
        int maxScroll=Math.max(0,loreHeight+24-viewport);
        scroll=Math.clamp(scroll,0,maxScroll);
        // Use Minecraft's tooltip sprites so resource packs and the in-game item
        // framing carry through. Only the text inside this fixed frame scrolls.
        if(g!=null) TooltipRenderUtil.extractTooltipBackground(g,tipX+12,tipY+12,textWidth,tipH-24,null);
        int lineY=tipY+12-scroll;
        // Lore scrolls under a scissor inside the frame, like the page, rather than lines
        // appearing and vanishing whole at its edges.
        if(g!=null) g.enableScissor(tipX,tipY+9,tipX+tipW,tipY+tipH-9);
        try {
            for(int i=0;i<lines.size();i++) {
                if(g!=null && lineY+font.lineHeight>tipY+9 && lineY<tipY+tipH-9)
                    g.text(font,lines.get(i),tipX+12,lineY,0xFFFFFFFF,true);
                lineY+=heights.get(i);
            }
        } finally { if(g!=null) g.disableScissor(); }
        if(sideBySide && !catalogOnly) {
            int x=tipX+tipW+gap,sy=tipY+5;
            text(g,"PRICING",x,sy,ProfileStyle.dim(),priceW);
            metric(g,"Value",money(value),x,sy+24,priceW);
            metric(g,"From",method.isEmpty() ? "—" : method,x,sy+65,priceW);
            String note=prices==null ? "Prices unavailable." : bool(estimate,"cosmetic")
                    ? (ProfileClient.countCosmetics() ? "Skin or dye · counted in networth." : "Skin or dye · not counted in networth.")
                    : "Priced like dragsim.co, with craft cost and older sales where it has none.";
            int dy=sy+105;
            for(String line:Draw.wrap(font,note,priceW,4)) { text(g,line,x,dy,ProfileStyle.dim(),priceW); dy+=12; }
        }
        contentHeight=(bottom-top)+maxScroll;
    }

    private static String money(double value) { return Double.isFinite(value) ? compact(value)+" coins" : "—"; }

    /** This profile's place on a Dragsim leaderboard, or -1 (the site publishes the top 25). */
    private int position(String board,double value) {
        return data==null ? -1 : ProfileClient.position(boards,board,data.player,data.profileId,value);
    }
    /** A small "#N" pill ending at rightX, gold for the top three. Returns the width it took
     *  plus a gap, so the caller can set the value beside it; 0 when there is no position. */
    private int badge(GuiGraphicsExtractor g,String board,String label,double value,int rightX,int y) {
        int position=position(board,value);
        if(position<1) return 0;
        String text="#"+position; int w=font.width(text)+8;
        if(g!=null && visible(y-2,12)) {
            boolean podium=position<=3;
            Draw.roundedRect(g,rightX-w,y-2,w,12,3,podium ? Draw.lerp(ProfileStyle.input(),ProfileStyle.obs(),.22f) : ProfileStyle.raised());
            Draw.text(g,font,text,rightX-w+4,y,podium ? ProfileStyle.obs() : ProfileStyle.accent());
            if(inside(mx,my,rightX-w,y-2,w,12) && my>=top && my<bottom) {
                // Our own tracked boards carry a player count under "<board>_info"; Dragsim's do not.
                JsonObject info=object(boards,board+"_info");
                String note=!info.isEmpty() ? "#"+position+" among "+ProfileFormat.number(integer(info,"tracked_players",0))+" tracked players · best profile per player"
                        : "#"+position+" on Dragsim's "+label+" leaderboard";
                g.setTooltipForNextFrame(font,Component.literal(note),mx,my);
            }
        }
        return w+6;
    }
    private void privacy(GuiGraphicsExtractor g) { empty(g,"Inventory private","This player has hidden their items and pets."); contentHeight=90; }
    private void empty(GuiGraphicsExtractor g,String heading,String subtitle) {
        card(g,cx,top+15,cw,98,ProfileStyle.surface());
        text(g,heading,cx+18,top+35,ProfileStyle.text(),cw-36);
        text(g,subtitle,cx+18,top+56,ProfileStyle.muted(),cw-36);
    }

    private void slot(GuiGraphicsExtractor g,ProfileData.Item item,int x,int y,int size) { slot(g,item,x,y,size,4); }
    /** {@code radius} 2 for a slot sitting inside a card: an inner shape as round as the one
     *  holding it looks pinched (the settings rows follow the same rule). Hover stays
     *  instant here, unlike the buttons: a fade would trail behind the cursor across a grid
     *  while the tooltip, which vanilla shows at once, was already on the next slot. */
    private void slot(GuiGraphicsExtractor g,ProfileData.Item item,int x,int y,int size,int radius) {
        if(y+size<=top || y>=bottom) return;
        boolean hot=inside(mx,my,x,y,size,size) && my>=top && my<bottom;
        boolean catalogOnly=item!=null && item.location().startsWith("catalog/");
        card(g,x,y,size,size,hot ? ProfileStyle.hover() : ProfileStyle.input(),radius);
        if (g!=null && pinned!=null && item==pinned) Draw.frame(g,x,y,size,size,ProfileStyle.accent());
        if(item==null) return;
        if(g!=null) {
            int color=ProfileItems.color(item.rarity());
            Draw.roundedRect(g,x+3,y+size-3,size-6,1,1,Draw.alpha(color,.65f));
            int ix=x+(size-16)/2,iy=y+(size-16)/2;
            g.item(items.icon(item),ix,iy);
            if(catalogOnly) {
                Draw.rect(g,ix,iy,16,16,Draw.alpha(ProfileStyle.bg(),.36f));
                Draw.text(g,font,"?",x+size-8,y+size-10,ProfileStyle.muted());
            }
            if(item.count()>1) g.itemDecorations(font,items.icon(item),ix,iy,item.count()>999 ? compact(item.count()) : Integer.toString(item.count()));
            if(hot) {
                g.setTooltipForNextFrame(font,tooltip(item,catalogOnly),Optional.empty(),mx,my);
            }
        }
        // The visible part of a half-scrolled slot is clickable: the scissor shows its icon
        // cut at the edge now, where it used to be drawn empty and so had to be dead.
        contentHit(x,y,size,size,() -> inspect(item));
    }

    private List<Component> tooltip(ProfileData.Item item,boolean catalogOnly) {
        JsonObject estimate=catalogOnly ? noPrice : price(item);
        return tooltipCache.get(items,item,estimate,catalogOnly,ProfileStyle.muted(),ProfileStyle.dim());
    }

    private void card(GuiGraphicsExtractor g,int x,int y,int w,int h,int color) { card(g,x,y,w,h,color,4); }
    private void card(GuiGraphicsExtractor g,int x,int y,int w,int h,int color,int radius) {
        if(g==null) return;
        int vt=Math.max(top,y),vb=Math.min(bottom,y+h);
        if(vb>vt) Draw.roundedRect(g,x,vt,w,vb-vt,radius,color,y>=top,y>=top,y+h<=bottom,y+h<=bottom);
    }
    private void text(GuiGraphicsExtractor g,String value,int x,int y,int color,int w) {
        if(g!=null && visible(y,font.lineHeight) && w>0) Draw.text(g,font,Draw.fit(font,value,w),x,y,color);
    }
    private static String text(JsonObject object,String key,String fallback) { return ProfileData.text(object,key,fallback); }
    private void strong(GuiGraphicsExtractor g,String value,int x,int y,int color,int w) {
        if(g!=null && visible(y,font.lineHeight)) g.text(font,Component.literal(Draw.fit(font,value,Math.max(1,w-5))).withStyle(ChatFormatting.BOLD),x,y,color,false);
    }
    private void right(GuiGraphicsExtractor g,String value,int x,int y,int color) {
        if(g!=null && visible(y,font.lineHeight)) Draw.textRight(g,font,value,x,y,color);
    }
    private void metric(GuiGraphicsExtractor g,String label,String value,int x,int y,int w) {
        text(g,label,x,y,ProfileStyle.muted(),w); text(g,value,x,y+13,ProfileStyle.text(),w);
    }
    private void bar(GuiGraphicsExtractor g,int x,int y,int w,double progress,int color) {
        if(g==null || !visible(y,3) || w<=0) return;
        Draw.roundedRect(g,x,y,w,3,1,ProfileStyle.hair());
        Draw.roundedRect(g,x,y,(int)Math.round(w*Math.clamp(progress,0,1)),3,1,color);
    }
    private void button(GuiGraphicsExtractor g,int x,int y,int w,int h,String label,boolean selected,Runnable action,boolean clipped) {
        button(g,x,y,w,h,label,selected,action,clipped,true,null);
    }
    /**
     * {@code clipped} buttons live in the scrolled content: drawn while any part shows (the
     * scissor trims them) and clickable on that part. {@code arrow} puts one of the menu's
     * atlas arrows before the label (LEFT) or after it (RIGHT), in place of "<" and ">".
     */
    private void button(GuiGraphicsExtractor g,int x,int y,int w,int h,String label,boolean selected,Runnable action,boolean clipped,boolean enabled,MenuIcons.Arrow arrow) {
        if(w<=0 || clipped && !visible(y,h)) return;
        boolean hot=enabled && inside(mx,my,x,y,w,h) && (!clipped || my>=top && my<bottom);
        if(g!=null) {
            float a=hover(label,hot);
            Draw.roundedRect(g,x,y,w,h,4,selected ? Draw.lerp(ProfileStyle.raised(),ProfileStyle.accent(),.22f) : Draw.lerp(ProfileStyle.raised(),ProfileStyle.hover(),a));
            int color=!enabled ? ProfileStyle.dim() : selected ? ProfileStyle.text() : Draw.lerp(ProfileStyle.muted(),ProfileStyle.text(),a);
            String text=Draw.fit(font,label,w-8-(arrow==null ? 0 : 15));
            int ty=y+(h-font.lineHeight)/2;
            if(arrow==null) Draw.textCentered(g,font,text,x+w/2,ty,color);
            else {
                int tw=font.width(text),sx=x+(w-tw-15)/2,ay=y+(h-12)/2;
                if(arrow==MenuIcons.Arrow.LEFT) { MenuIcons.arrow(g,sx,ay,arrow,color); Draw.text(g,font,text,sx+15,ty,color); }
                else { Draw.text(g,font,text,sx,ty,color); MenuIcons.arrow(g,sx+tw+3,ay,arrow,color); }
            }
        }
        Runnable run=() -> { searchFocused=false; filterFocused=false; action.run(); };
        if(clipped) contentHit(x,y,w,h,run); else hits.add(new Hit(x,y,w,h,run));
    }
    /** A tab with an item icon. The selected tab's underline is drawn by the caller, through a
     *  {@link Marker}, so it slides between tabs instead of reappearing under the new one. */
    private void itemButton(GuiGraphicsExtractor g,int x,int y,int w,int h,String icon,String label,boolean selected,Runnable action) {
        if(!visible(y,h)) return;
        boolean hot=inside(mx,my,x,y,w,h) && my>=top && my<bottom;
        if(g!=null) {
            float a=hover(label,hot);
            Draw.roundedRect(g,x,y,w,h,4,selected ? ProfileStyle.raised() : Draw.lerp(ProfileStyle.input(),ProfileStyle.hover(),a));
            g.item(symbol(icon),x+6,y+(h-16)/2);
            if(w>=70) Draw.text(g,font,Draw.fit(font,label,w-31),x+27,y+(h-font.lineHeight)/2,selected ? ProfileStyle.text() : Draw.lerp(ProfileStyle.muted(),ProfileStyle.text(),a));
            else if(hot) g.setTooltipForNextFrame(font,Component.literal(label),mx,my);
        }
        contentHit(x,y,w,h,() -> { searchFocused=false; filterFocused=false; action.run(); });
    }
    private void tabMarker(GuiGraphicsExtractor g,Marker marker,int x,int y,int w,int h) {
        if(g!=null && visible(y,h)) Draw.rect(g,marker.at(x)+5,y+h-2,w-10,1,ProfileStyle.accent());
    }
    private void stratum(GuiGraphicsExtractor g) { if(g!=null) g.nextStratum(); }
    /** Any part of y..y+h inside the content viewport; the scissor trims the rest. */
    private boolean visible(int y,int h) { return y+h>top && y<bottom; }
    /** A hit for something in the scrolled content, cut to the part of it that shows. */
    private void contentHit(int x,int y,int w,int h,Runnable action) {
        int vt=Math.max(top,y),vb=Math.min(bottom,y+h);
        if(vb>vt) hits.add(new Hit(x,vt,w,vb-vt,action));
    }
    private static boolean inside(double mx,double my,int x,int y,int w,int h) { return mx>=x && mx<x+w && my>=y && my<y+h; }
    private void searchPlayer() {
        if(search.isBlank()) return;
        requested=search.trim(); selectedProfile=""; page=0; searchFocused=false; load(false);
    }

    @Override public boolean mouseClicked(MouseButtonEvent event,boolean twice) {
        if(event.button()!=0) return true;
        geometry();
        if(!profileMenu && overBar(event.x(),event.y())) {
            // Dragging is direct, so it snaps: a thumb that lags the hand reads as broken.
            // A click on the track away from the thumb brings the thumb's middle to it.
            int thumbY=Draw.scrollbar(null,barX(),top+2,barTrack(),maxScroll(),scroll,0),thumb=Draw.scrollThumb(barTrack(),maxScroll());
            int y=(int)event.y();
            barGrab=y>=thumbY && y<thumbY+thumb ? y-thumbY : thumb/2;
            jumpTo(Draw.scrollFromThumb(top+2,barTrack(),maxScroll(),y,barGrab));
            return true;
        }
        withShownScroll(() -> draw(null,(int)event.x(),(int)event.y()));
        for(int i=hits.size()-1;i>=0;i--) if(hits.get(i).contains(event.x(),event.y())) { hits.get(i).action().run(); return true; }
        searchFocused=false; filterFocused=false; profileMenu=false; return true;
    }
    @Override public boolean mouseDragged(MouseButtonEvent event,double dx,double dy) {
        if(barGrab<0) return super.mouseDragged(event,dx,dy);
        geometry();
        jumpTo(Draw.scrollFromThumb(top+2,barTrack(),maxScroll(),(int)event.y(),barGrab));
        return true;
    }
    @Override public boolean mouseReleased(MouseButtonEvent event) {
        if(barGrab>=0) { barGrab=-1; return true; }
        return super.mouseReleased(event);
    }
    @Override public boolean mouseScrolled(double mouseX,double mouseY,double horizontal,double vertical) {
        geometry();
        // The open profile picker sits over the content; the page under it must not move.
        if(profileMenu) return true;
        if(inside(mouseX,mouseY,cx,top,cw,bottom-top)) glideScroll(Math.clamp(scroll-(int)Math.round(vertical*28),0,Math.max(0,contentHeight-(bottom-top))));
        return true;
    }
    @Override public boolean charTyped(CharacterEvent event) {
        if(filterFocused && event.isAllowedChatCharacter() && filter.length()<60) { filter+=event.codepointAsString(); jumpTo(0); return true; }
        if(searchFocused && event.isAllowedChatCharacter() && search.length()<16 && event.codepointAsString().matches("[A-Za-z0-9_]")) search+=event.codepointAsString();
        return true;
    }
    @Override public boolean keyPressed(KeyEvent event) {
        int key=event.key();
        if(key==256) {
            if(profileMenu) profileMenu=false;
            else if(searchFocused) searchFocused=false;
            else if(pinned!=null) closeDetail();
            else if(filterFocused || !filter.isEmpty()) { filterFocused=false; filter=""; jumpTo(0); }
            else onClose();
            return true;
        }
        if(filterFocused) {
            if(key==259 && !filter.isEmpty()) { filter=filter.substring(0,filter.offsetByCodePoints(filter.length(),-1)); jumpTo(0); }
            if(key==257) filterFocused=false;
            if(key==65 && (event.modifiers()&2)!=0) { filter=""; jumpTo(0); }
            return true;
        }
        if(searchFocused) {
            if(key==259 && !search.isEmpty()) search=search.substring(0,search.length()-1);
            if(key==257 || key==335) searchPlayer();
            if(key==65 && (event.modifiers()&2)!=0) search="";
            if(key==86 && (event.modifiers()&2)!=0) {
                String pasted=Minecraft.getInstance().keyboardHandler.getClipboard().replaceAll("[^A-Za-z0-9_]","");
                search=pasted.substring(0,Math.min(16,pasted.length()));
            }
            return true;
        }
        if(key==70 && (event.modifiers()&2)!=0) { searchFocused=true; search=""; return true; }
        if(key==267) glideScroll(Math.min(Math.max(0,contentHeight-(bottom-top)),scroll+Math.max(28,bottom-top-24)));
        if(key==266) glideScroll(Math.max(0,scroll-Math.max(28,bottom-top-24)));
        if(key==268) jumpTo(0);
        if(key==269) jumpTo(maxScroll());
        if(key==82 && !loading && System.currentTimeMillis()>=nextRefresh) { nextRefresh=System.currentTimeMillis()+5000; load(true); }
        return true;
    }
}
