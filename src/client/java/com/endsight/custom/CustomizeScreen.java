package com.endsight.custom;

import net.minecraft.client.Minecraft;

import com.endsight.ui.Anim;
import com.endsight.ui.Draw;
import com.endsight.ui.Setting;
import com.endsight.ui.Theme;
import net.minecraft.ChatFormatting;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.CharacterEvent;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.client.renderer.entity.state.EntityRenderState;
import net.minecraft.client.renderer.entity.state.HumanoidRenderState;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.network.chat.Style;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.DyedItemColor;
import net.minecraft.world.level.block.Block;
import net.minecraft.core.registries.BuiltInRegistries;

import org.joml.Quaternionf;
import org.joml.Vector3f;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * The customizer: tabs across the header, and under them either the item on a stage with
 * its controls (Item, Skins) or a library on the left with an editor (Dyes, Blocks).
 *
 * The tabs split what used to be one long page. Everything you do every time (name,
 * pick a colour, glint) is on Item and fits without scrolling; making a colour is on Dyes,
 * done once and then picked from Item as often as you like.
 *
 * Every edit writes straight into Customize and the stage redraws from the same render
 * hook the rest of the game uses, so the preview cannot disagree with what you will see
 * in your hotbar. Saved when the screen closes.
 *
 * Layout is recomputed every frame and in every click, like the rest of the mod's screens,
 * so nothing holds bounds that can go stale when the window resizes.
 */
public final class CustomizeScreen extends Screen {

    enum Tab {
        ITEM("Item"), SKINS("Skins"), DYES("Dyes"), BLOCKS("Blocks"), NAME("Name");

        final String label;

        Tab(String label) {
            this.label = label;
        }
    }

    /** The tabs built so far, in header order. */
    static final Tab[] TABS = {Tab.ITEM, Tab.SKINS, Tab.DYES, Tab.BLOCKS, Tab.NAME};

    private static final int HEADER = 50, FOOTER = 40, EDGE = 18, GAP = 8;
    private static final String CODES = "0123456789abcdef";
    private static final String[] FORMAT_LABELS = {"B", "I", "U", "S", "K", "Z", "R"};
    private static final String FORMAT_CODES = "lonmkzr";
    private static final int VANILLA_GLINT = Customize.VANILLA_GLINT;

    /**
     * Where you were last time, so a second visit opens where the first one left off. You
     * come back to this screen often and usually for the same thing.
     */
    private static Tab lastTab = Tab.ITEM;
    private static String lastDye;
    private static int lastTarget = -1;

    private final Screen parent;
    final ItemStack item;
    final boolean hasItem;
    private final Runnable restoreItem;
    private String pendingDelete;
    private final String originalName;
    private final Integer originalDye;
    private final EquipmentSlot slot;

    private Tab tab;
    /** 0 the leather, 1 the glint: which one the Item tab's colours and the Dyes tab's "use" set. */
    private int colourTarget;
    private final Map<String, Anim> anims = new HashMap<>();
    private final Field name;
    private final Field hex;
    private boolean comparing;
    private boolean onYou;
    private float chipScroll;
    private int seenVersion = -1;
    private String note = "";
    private long noteUntil;
    private final long opened = System.nanoTime();
    private final Anim pop = new Anim(1f), glowR = new Anim(), glowG = new Anim(), glowB = new Anim();

    // Dyes tab
    private final Picker picker = new Picker();
    private final Field dyeName;
    private Dyes.Dye dye;
    private float listScroll;
    private int stop;                              // the flow stop the picker edits
    private int dragStop = -1;
    private boolean draggingSpeed, draggingPicker;

    // Skins tab
    private final Field lookSearch;
    private float lookScroll;
    private List<Looks.Look> shown = List.of();
    /** Every look that fits this item, by source. */
    private Looks.ForItem looks;
    private String shownFor = "";

    // Blocks tab
    private final Field blockSearch;

    // Name tab
    private final Field nickField;
    private BlockSwaps.Swap swap;
    private static BlockSwaps.Swap lastSwap;
    private boolean pickTo = true;
    private float swapScroll, blockScroll;
    private List<Block> blockChoices, blocksShown = List.of();
    private String blocksFor;

    // geometry, set by layout()
    private int px, py, pw, ph, sx, sy, sw, sh, rx, ry, rw, rh;

    public CustomizeScreen(Screen parent, ItemStack item) {
        super(Component.literal("Customize"));
        this.parent = parent;
        this.item = item == null ? ItemStack.EMPTY : item;
        this.hasItem = !this.item.isEmpty();
        this.restoreItem = hasItem ? Customize.checkpoint(this.item) : () -> {};
        this.originalName = hasItem ? this.item.getHoverName().getString() : "";
        DyedItemColor dyed = hasItem ? this.item.get(DataComponents.DYED_COLOR) : null;
        this.originalDye = dyed == null ? null : 0xFF000000 | dyed.rgb();
        this.colourTarget = !dyeable() ? 1 : lastTarget >= 0 ? lastTarget : 0;
        this.slot = hasItem ? Customize.slot(this.item) : null;
        this.name = new Field(120, v -> { style().name = v.isBlank() ? null : v; Customize.changed(); });
        this.hex = new Field(7, this::typedHex);
        this.dyeName = new Field(32, v -> { if (dye != null && !v.isBlank()) { dye.name = v.trim(); Customize.changed(); } });
        this.lookSearch = new Field(40, v -> lookScroll = 0);
        this.blockSearch = new Field(40, v -> blockScroll = 0);
        this.nickField = new Field(Nick.MAX, Nick::text);
        this.nickField.set(Nick.text());
        // Back on the swap you had open last time, if it still exists.
        this.swap = BlockSwaps.all().contains(lastSwap) ? lastSwap : BlockSwaps.all().isEmpty() ? null : BlockSwaps.all().get(0);
        // The server pack may have changed since the last visit; listing it again is cheap.
        Looks.packsChanged();
        Looks.warm();
        Dyes.loadSkyblock();
        this.looks = hasItem ? Looks.forItem(this.item) : null;
        if (hasItem) {
            Customize.Style s = Customize.style(this.item);
            if (s != null && s.name != null) name.set(s.name);
        }
        // With nothing in your hand there is no item to style, so open on the library.
        this.tab = usable(lastTab) ? lastTab : Tab.DYES;
        select(Dyes.get(lastDye) != null ? Dyes.get(lastDye) : Dyes.all().isEmpty() ? null : Dyes.all().get(0));
        syncHex();
        // A drill has no leather, so its colour starts on its texture.
        if (hasItem && (lastTexture || !dyeable()) && paintable()) {
            texture = true;
            if (tab != Tab.DYES) bindPaintPicker();
        }
    }

    /** The nick editor: the customizer opened on Name, from the menu badge or the Nick card. */
    public static void openName(Screen parent) {
        Minecraft mc = Minecraft.getInstance();
        CustomizeScreen s = new CustomizeScreen(parent, mc.player == null ? ItemStack.EMPTY : mc.player.getMainHandItem());
        s.tab(Tab.NAME);
        mc.setScreen(s);
    }

    /** Item and Skins style the item you opened this with; the rest work with nothing in hand. */
    private boolean usable(Tab t) {
        return hasItem || t != Tab.ITEM && t != Tab.SKINS;
    }

    /** Takes a dye as it is drawn now, so it follows a leather look picked on Skins. */
    boolean dyeable() {
        return hasItem && Customize.dyeableAsStyled(item);
    }

    private Customize.Style style() {
        return Customize.edit(item);
    }

    Anim anim(String key) {
        return anims.computeIfAbsent(key, k -> new Anim());
    }

    private void note(String text) {
        note = text;
        noteUntil = System.currentTimeMillis() + 1600;
    }

    void tab(Tab t) {
        if (t == tab) return;
        // Set first: bindPicker binds whichever colours this tab edits.
        tab = t;
        lastTab = t;
        if (t == Tab.DYES || t == Tab.NAME) bindPicker();
        else if (t == Tab.ITEM && texture) bindPaintPicker();
        Customize.previewDye = null;
        name.focused = hex.focused = dyeName.focused = lookSearch.focused = blockSearch.focused = nickField.focused = false;
        picker.typing = false;
    }

    // ── geometry ─────────────────────────────────────────────────────────────

    private void layout() {
        pw = Theme.panelW(width);
        ph = Theme.panelH(height);
        px = Theme.panelX(width);
        // The panel rises the last few pixels as it opens. Applied to the layout, not the
        // pose, because a scissor does not move with the pose.
        float t = Anim.outQuint((System.nanoTime() - opened) / 1e6f / 260f);
        py = Theme.panelY(height) + Math.round((1f - t) * 10f);
        sx = px + EDGE;
        sy = py + HEADER;
        sw = Math.max(170, Math.min(268, Math.round(pw * 0.37f)));
        sh = ph - HEADER - FOOTER;
        rx = sx + sw + 14;
        ry = sy;
        rw = px + pw - EDGE - rx;
        rh = sh;
    }

    private int footerY() { return py + ph - FOOTER + 9; }

    // ── render ───────────────────────────────────────────────────────────────

    @Override
    public void extractRenderState(GuiGraphicsExtractor g, int mx, int my, float partial) {
        super.extractRenderState(g, mx, my, partial);
        layout();
        if (Customize.version() != seenVersion) {
            // A small bump of the stage item on every edit, so a click visibly lands.
            if (seenVersion != -1) pop.set(1.07f);
            seenVersion = Customize.version();
        }
        float fade = Anim.outCubic((System.nanoTime() - opened) / 1e6f / 200f);
        g.fill(0, 0, width, height, Draw.alpha(Theme.scrim(), .34f * fade));
        new com.endsight.ui.Chrome(g,font).slab(px,py,pw,ph,Theme.panel(),Theme.line());

        drawHeader(g, mx, my);
        g.nextStratum();
        switch (tab) {
            case DYES -> drawDyesTab(g, mx, my);
            case NAME -> drawNameTab(g, mx, my);
            case BLOCKS -> drawBlocksTab(g, mx, my);
            default -> {
                drawStage(g, mx, my);
                g.nextStratum();
                g.enableScissor(rx - 4, ry - 2, rx + rw + 4, ry + rh + 2);
                try {
                    if (hasItem && tab == Tab.SKINS) drawSkinsTab(g, mx, my);
                    else if (hasItem) drawItemTab(g, mx, my);
                } finally {
                    g.disableScissor();
                }
            }
        }
        g.nextStratum();
        drawFooter(g, mx, my);
    }

    // ── header ───────────────────────────────────────────────────────────────

    private int tabX(int i) {
        int x = px + EDGE + 12 + font.width("Customize") + 22;
        for (int k = 0; k < i; k++) x += font.width(TABS[k].label) + 22;
        return x;
    }

    private int tabW(int i) { return font.width(TABS[i].label) + 22; }

    private void drawHeader(GuiGraphicsExtractor g, int mx, int my) {
        Draw.roundedRect(g, px + EDGE, py + 19, 5, 5, 2, Theme.accent());
        Draw.text(g, font, "Customize", px + EDGE + 12, py + 17, Theme.text());
        // Tabs: text with one accent bar that slides under the open one.
        for (int i = 0; i < TABS.length; i++) {
            int x = tabX(i), w = tabW(i);
            boolean open = TABS[i] == tab;
            boolean usable = usable(TABS[i]);
            float t = anim("tab" + i).to(open ? 1 : usable && over(x, py + 8, w, 26, mx, my) ? .55f : 0, Theme.EASE_FAST);
            if (!open && t > .01f) Draw.roundedRect(g, x, py + 11, w, 20, 10, Draw.alpha(Theme.text(), .05f * t));
            Draw.textCentered(g, font, TABS[i].label, x + w / 2, py + 17,
                    usable ? Draw.lerp(Theme.muted(), Theme.text(), t) : Theme.dim());
        }
        int at = 0;
        for (int i = 0; i < TABS.length; i++) if (TABS[i] == tab) at = i;
        float bx = anim("tabBar").glide(tabX(at) + 8, 180), bw = anim("tabBarW").glide(tabW(at) - 16, 180);
        Draw.roundedRect(g, Math.round(bx), py + HEADER - 12, Math.round(bw), 2, 1, Theme.accent());
        if (System.currentTimeMillis() < noteUntil || anim("note").value() > .01f) {
            float t = anim("note").to(System.currentTimeMillis() < noteUntil ? 1 : 0, Theme.EASE_FAST);
            Draw.textRight(g, font, note, px + pw - EDGE, py + 17, Draw.alpha(Theme.accent(), Math.max(.02f, t)));
        }
        Draw.rect(g, px + EDGE, py + HEADER - 10, pw - EDGE * 2, 1, Theme.hair());
    }

    // ── stage ────────────────────────────────────────────────────────────────

    private void drawStage(GuiGraphicsExtractor g, int mx, int my) {
        card(g, sx, sy, sw, sh, Theme.RADIUS);
        int cx = sx + sw / 2;
        if (!hasItem) {
            Draw.textCentered(g, font, "Hold an item to style it,", cx, sy + sh / 2 - 10, Theme.muted());
            Draw.textCentered(g, font, "or press the key over one.", cx, sy + sh / 2 + 2, Theme.dim());
            return;
        }
        Customize.Style st = Customize.style(item);
        long now = System.currentTimeMillis();
        int itemCy = sy + (sh - 66) / 2 + 6;

        // A soft light behind the item in its own colour: stacked discs at low alpha,
        // which add up to a glow with a bright middle. The colour eases to a new pick.
        int want = glowColour(st);
        int gr = Math.round(glowR.to((want >> 16) & 255, Theme.EASE_SLOW));
        int gg = Math.round(glowG.to((want >> 8) & 255, Theme.EASE_SLOW));
        int gb = Math.round(glowB.to(want & 255, Theme.EASE_SLOW));
        int glow = 0xFF000000 | (gr << 16) | (gg << 8) | gb;
        float breathe = 1f + 0.04f * (float) Math.sin(now / 900.0);
        int maxR = Math.round(Math.min(sw, sh - 70) * 0.42f * breathe);
        // Many thin steps rather than a few thick ones: at nine, each disc's edge showed as a ring.
        for (int i = 0; i < 18; i++) {
            int r = Math.max(4, maxR - i * maxR / 18);
            Draw.roundedRect(g, cx - r, itemCy - r, r * 2, r * 2, r, Draw.alpha(glow, 0.03f));
        }

        float appear = Anim.outBack((System.nanoTime() - opened) / 1e6f / 480f);
        float bump = pop.to(1f, 9f);
        float scale = Math.min(7f, Math.min(sw - 40, sh - 120) / 16f) * (0.72f + 0.28f * appear) * bump;
        float bob = (float) Math.sin(now / 520.0) * 3f;
        float tilt = (float) Math.sin(now / 1300.0) * 0.06f;

        // A shadow on the floor that tightens as the item rises.
        int shadowW = Math.round(scale * 9 * (1f - bob / 40f));
        int floor = Math.round(itemCy + scale * 8 + 10);
        if (!onYou) Draw.roundedRect(g, cx - shadowW / 2, floor, shadowW, 5, 2, Draw.alpha(0xFF000000, 0.22f - bob * 0.01f));

        g.nextStratum();
        g.pose().pushMatrix();
        g.pose().translate(cx, itemCy + bob);
        g.pose().rotate(tilt);
        g.pose().scale(scale, scale);
        Customize.bypass = comparing;
        try {
            if (!onYou && paint != null && paint.dirty && !comparing) drawPaintPreview(g);
            else if (!onYou) g.item(item, -8, -8);
        } finally {
            g.pose().popMatrix();
        }
        g.nextStratum();
        if (onYou) drawOnYou(g, mx, my, now);

        // Scope badge.
        boolean unique = Customize.unique(item);
        String scope = unique ? "This item" : "Every copy";
        int bw = font.width(scope) + 12;
        Draw.roundedRect(g, sx + 8, sy + 8, bw, 14, 7, Draw.alpha(unique ? Theme.accent() : Theme.text(), .14f));
        Draw.text(g, font, scope, sx + 14, sy + 11, unique ? Theme.accent() : Theme.muted());
        if (comparing) {
            int ow = font.width("Original") + 12;
            Draw.roundedRect(g, sx + 8, sy + 26, ow, 14, 7, Draw.alpha(Theme.text(), .9f));
            Draw.text(g, font, "Original", sx + 14, sy + 29, Theme.bg());
        }
        if (slot != null) segmented(g, "stage", sx + sw - 8 - 96, sy + 7, 96, 16, new String[]{"Item", "On you"}, onYou ? 1 : 0, 0b11, mx, my);

        // The name as it will read, scaled down only if it would not fit.
        Component shown = comparing || st == null || st.name == null || st.name.isBlank()
                ? item.getHoverName() : FormatCodes.parse(st.name);
        int nw = font.width(shown);
        float ns = Math.min(1.25f, (sw - 20) / (float) Math.max(1, nw));
        int ny = sy + sh - 60;
        g.pose().pushMatrix();
        g.pose().translate(cx, ny);
        g.pose().scale(ns, ns);
        g.text(font, shown, -nw / 2, 0, 0xFFFFFFFF, true);
        g.pose().popMatrix();

        // What is changed, as small pills.
        List<String> pills = new ArrayList<>();
        if (st != null && !comparing) {
            if (dyeable()) {
                String d = colourName(st, 0);
                if (d != null) pills.add(d);
            }
            if (st.look != null) pills.add(st.look.name());
            if (st.paint != null || paint != null && paint.dirty) pills.add("Repainted");
            if (st.glint == Customize.Glint.OFF) pills.add("No glint");
            else if (colourName(st, 1) != null) pills.add(colourName(st, 1) + " glint");
            else if (st.glint == Customize.Glint.ON) pills.add("Glint");
        }
        int total = 0;
        for (String p : pills) total += font.width(p) + 14;
        total -= pills.isEmpty() ? 0 : 4;
        int pxx = cx - Math.min(total, sw - 16) / 2, pyy = sy + sh - 42;
        for (String p : pills) {
            int w = font.width(p) + 10;
            if (pxx + w > sx + sw - 8) break;
            Draw.roundedRect(g, pxx, pyy, w, 13, 6, Draw.alpha(Theme.text(), .08f));
            Draw.text(g, font, p, pxx + 5, pyy + 3, Theme.muted());
            pxx += w + 4;
        }
        if (pills.isEmpty() && !comparing) Draw.textCentered(g, font, "Untouched", cx, pyy + 3, Theme.dim());

        float hint = anim("hint").to(over(sx, sy, sw, sh, mx, my) || comparing ? 1 : .55f, Theme.EASE_FAST);
        Draw.textCentered(g, font, comparing ? "Release to see your edits" : "Hold to compare",
                cx, sy + sh - 18, Draw.lerp(Theme.dim(), Theme.muted(), hint));
    }

    /** "Sunset", "#1E3A8A", "Chroma", or null when the target is untouched. */
    private static String colourName(Customize.Style st, int target) {
        String id = target == 0 ? st.dyeId : st.glintId;
        Dyes.Dye d = Dyes.get(id);
        if (d != null) return d.name;
        Integer c = target == 0 ? st.dye : st.glintColour;
        if (c == null) return null;
        return c == Setting.Color.CHROMA ? "Chroma" : Setting.Color.hex(c);
    }

    /** Your own player wearing the piece, turning with the mouse, with everything else you have on. */
    private void drawOnYou(GuiGraphicsExtractor g, int mx, int my, long now) {
        if (minecraft.player == null) return;
        EntityRenderState made = minecraft.getEntityRenderDispatcher().getRenderer(minecraft.player)
                .createRenderState(minecraft.player, 1f);
        if (!(made instanceof HumanoidRenderState state)) return;
        state.shadowPieces.clear();
        state.outlineColor = 0;
        state.nameTag = null;
        state.lightCoords = 0xF000F0;
        // The item being edited may be in a chest or a bag; put it on for the preview.
        switch (slot) {
            case HEAD -> {
                // A head look is worn as a head, the way the game will draw it on you.
                ItemStack head = Customize.wornHead(item);
                state.headEquipment = head != null ? head : item;
                if (head != null) {
                    state.wornHeadType = net.minecraft.world.level.block.SkullBlock.Types.PLAYER;
                    state.wornHeadProfile = head.get(DataComponents.PROFILE);
                    state.headItem.clear();
                }
            }
            case CHEST -> state.chestEquipment = item;
            case LEGS -> state.legsEquipment = item;
            case FEET -> state.feetEquipment = item;
            default -> { }
        }
        int top = sy + 26, bottom = sy + sh - 66;
        float turn = over(sx, sy, sw, sh, mx, my) ? (sx + sw / 2f - mx) / (sw / 2f) * 60f
                : (float) Math.sin(now / 1400.0) * 28f;
        float yaw = anim("turn").to(turn, 6f);
        state.bodyRot = 180f + yaw;
        state.yRot = yaw * .3f;
        state.xRot = 0;
        state.boundingBoxWidth /= state.scale;
        state.boundingBoxHeight /= state.scale;
        state.scale = 1f;
        float size = Math.min(sw / 1.5f, (bottom - top) / 2.15f);
        g.entity(state, size, new Vector3f(0, state.boundingBoxHeight / 2f + .04f, 0),
                new Quaternionf().rotateZ((float) Math.PI), new Quaternionf(), sx + 2, top, sx + sw - 2, bottom);
    }

    private int glowColour(Customize.Style st) {
        if (st != null && !comparing) {
            long now = System.currentTimeMillis();
            if (dyeable() && st.dyed()) return st.dyeAt(now, .57f);
            if (st.glintTinted() && st.glint != Customize.Glint.OFF) return st.glintAt(now);
        }
        if (originalDye != null) return originalDye;
        return Theme.accent();
    }

    // ── item tab ─────────────────────────────────────────────────────────────

    private static final int NAME_H = 62, GLINT_H = 34;
    private static final int CHIP_W = 30, CHIP_H = 20, CHIP_STEP_X = 34, CHIP_STEP_Y = 24, CHIP_ROWS = 4;

    private int nameY() { return ry; }
    private int colourY() { return nameY() + NAME_H + GAP; }
    private int chipsY() { return colourY() + 28; }
    private int chipCols() { return Math.max(1, (rw - 20 + CHIP_STEP_X - CHIP_W) / CHIP_STEP_X); }
    /** As many rows as there are chips, up to four; more scroll. */
    private int shownRows() { return Math.min(CHIP_ROWS, chipRows()); }
    private int colourH() { return texture && paint != null ? textureH() : 28 + shownRows() * CHIP_STEP_Y + 30; }
    private int colourFootY() { return chipsY() + shownRows() * CHIP_STEP_Y + 4; }
    private int glintY() { return colourY() + colourH() + GAP; }

    /**
     * The chips: Original, Chroma, every saved dye, then "New". Index into this order;
     * {@link #chipDye} maps it back.
     */
    private int chipCount() { return 2 + shownDyes().size() + 1; }

    private Dyes.Dye chipDye(int i) {
        int d = i - 2;
        return d >= 0 && d < shownDyes().size() ? shownDyes().get(d) : null;
    }

    private int chipRows() { return (chipCount() + chipCols() - 1) / chipCols(); }
    private int maxChipScroll() { return Math.max(0, chipRows() - shownRows()); }

    private int chipX(int i) { return rx + 10 + (i % chipCols()) * CHIP_STEP_X; }
    private float chipYf(int i) { return chipsY() + (i / chipCols() - anim("chipScroll").value()) * CHIP_STEP_Y; }

    private int chipAt(int mx, int my) {
        if (!over(rx + 8, chipsY() - 2, rw - 16, shownRows() * CHIP_STEP_Y, mx, my)) return -1;
        for (int i = 0; i < chipCount(); i++)
            if (over(chipX(i), Math.round(chipYf(i)), CHIP_W, CHIP_H, mx, my)) return i;
        return -1;
    }

    /** Which chip the current target is wearing, or -1 for a typed colour that is none of them. */
    private int pickedChip(Customize.Style st) {
        if (st == null) return 0;
        String id = colourTarget == 0 ? st.dyeId : st.glintId;
        Integer c = colourTarget == 0 ? st.dye : st.glintColour;
        if (Dyes.get(id) != null) return 2 + shownDyes().indexOf(Dyes.get(id));
        if (c == null) return 0;
        return c == Setting.Color.CHROMA ? 1 : -1;
    }

    private boolean colourLocked() { return colourTarget == 0 && !dyeable(); }

    private void drawItemTab(GuiGraphicsExtractor g, int mx, int my) {
        Customize.Style st = Customize.style(item);
        long now = System.currentTimeMillis();
        // Name
        int y = nameY();
        section(g, rx, y, rw, NAME_H, "Name");
        Draw.textRight(g, font, "&z chroma, &#hex any colour", rx + rw - 10, y + 9, Theme.dim());
        name.draw(g, font, rx + 10, y + 22, rw - 20, 18, originalName, mx, my);
        int cy = y + 46;
        for (int i = 0; i < 16; i++) {
            int dx = rx + 10 + i * 11;
            ChatFormatting f = ChatFormatting.getByCode(CODES.charAt(i));
            int colour = 0xFF000000 | (f != null && f.getColor() != null ? f.getColor() : 0xFFFFFF);
            float t = anim("dot" + i).to(over(dx - 1, cy - 1, 11, 11, mx, my) ? 1 : 0, Theme.EASE_FAST);
            int grow = Math.round(t);
            Draw.roundedRect(g, dx - grow, cy - grow, 9 + grow * 2, 9 + grow * 2, 3, colour);
            if (i == 0) Draw.roundedRing(g, dx - grow, cy - grow, 9 + grow * 2, 9 + grow * 2, 3, Draw.alpha(Theme.text(), .25f));
        }
        int fx = rx + 10 + 16 * 11 + 8;
        for (int i = 0; i < FORMAT_LABELS.length; i++) {
            int cx0 = fx + i * 16;
            float t = anim("fmt" + i).to(over(cx0, cy - 2, 14, 13, mx, my) ? 1 : 0, Theme.EASE_FAST);
            Draw.roundedRect(g, cx0, cy - 2, 14, 13, 4, Draw.lerp(Theme.surface(), Theme.hover(), t));
            MutableComponent label = Component.literal(FORMAT_LABELS[i]);
            char code = FORMAT_CODES.charAt(i);
            if (code == 'z') label = Component.literal("Z").withStyle(Style.EMPTY.withColor(FormatCodes.wave(0, now)));
            else if (code != 'r' && code != 'k') label = label.withStyle(ChatFormatting.getByCode(code));
            g.text(font, label, cx0 + 7 - font.width(label) / 2, cy + 1, Draw.lerp(Theme.muted(), Theme.text(), t), false);
        }

        // Colour: one click on a chip. Making colours is the Dyes tab's job.
        y = colourY();
        g.nextStratum();
        section(g, rx, y, rw, colourH(), "Colour");
        segmented(g, "target", rx + rw - 10 - 170, y + 6, 170, 16, new String[]{"Texture", "Leather", "Glint"},
                texture ? 0 : colourTarget + 1, (paintable() ? 1 : 0) | (dyeable() ? 2 : 0) | 4, mx, my);
        if (texture && paint != null) {
            if (paint.dirty) Draw.text(g, font, "Edited", rx + 20 + font.width("Colour"), y + 9, Theme.accent());
            drawTexture(g, mx, my);
        } else {
        int hovered = chipAt(mx, my);
        int picked = pickedChip(st);
        String label = hovered >= 0 ? chipLabel(hovered) : picked >= 0 ? chipLabel(picked)
                : colourName(st, colourTarget);
        if (label != null && !colourLocked())
            Draw.text(g, font, Draw.fit(font, label, rw - 150 - font.width("Colour")), rx + 20 + font.width("Colour"), y + 9, Theme.dim());

        chipScroll = Math.max(0, Math.min(chipScroll, maxChipScroll()));
        anim("chipScroll").glide(chipScroll, 180);
        g.enableScissor(rx + 6, chipsY() - 3, rx + rw - 6, chipsY() + shownRows() * CHIP_STEP_Y - 2);
        try {
            for (int i = 0; i < chipCount(); i++) {
                int x = chipX(i);
                int cyy = Math.round(chipYf(i));
                if (cyy < chipsY() - CHIP_STEP_Y || cyy > chipsY() + shownRows() * CHIP_STEP_Y) continue;
                float t = anim("chip" + chipKey(i)).to(hovered == i ? 1 : 0, Theme.EASE_FAST);
                int grow = Math.round(t);
                if (i == picked) Draw.roundedRing(g, x - 2, cyy - 2, CHIP_W + 4, CHIP_H + 4, 7, Theme.text());
                chip(g, i, x - grow, cyy - grow, CHIP_W + grow * 2, CHIP_H + grow * 2, now);
                if (i % chipCols() == chipCols() - 1) g.nextStratum();
            }
        } finally {
            g.disableScissor();
        }
        if (maxChipScroll() > 0) {
            float hot = anim("chipBar").to(over(rx + rw - 9, chipsY(), 6, shownRows() * CHIP_STEP_Y, mx, my) ? 1 : 0, Theme.EASE_FAST);
            Draw.scrollbar(g, rx + rw - 8, chipsY(), shownRows() * CHIP_STEP_Y - 6, maxChipScroll() * CHIP_STEP_Y,
                    anim("chipScroll").value() * CHIP_STEP_Y, hot);
        }
        if (colourLocked()) {
            Draw.roundedRect(g, rx + 4, chipsY() - 4, rw - 8, shownRows() * CHIP_STEP_Y + 2, 6, Draw.alpha(Theme.bg(), .7f));
            Draw.textCentered(g, font, "This item can't be dyed", rx + rw / 2, chipsY() + shownRows() * CHIP_STEP_Y / 2 - 6, Theme.muted());
        }

        // Under the chips: a typed colour for a one-off, and the way into the dye editor.
        int fy = colourFootY();
        hex.draw(g, font, rx + 10, fy, 84, 18, "#hex", mx, my);
        Dyes.Dye on = chipDye(picked);
        button(g, "editDye", "Edit dye", rx + rw - 10 - 64, fy, 64, 18, on != null, mx, my);

        }

        // Glint
        y = glintY();
        section(g, rx, y, rw, GLINT_H, "Glint");
        int mode = st == null ? 0 : st.glint.ordinal();
        segmented(g, "glint", rx + rw - 10 - 150, y + 8, 150, 18, new String[]{"Default", "On", "Off"}, mode, 0b111, mx, my);
    }

    private String chipKey(int i) {
        Dyes.Dye d = chipDye(i);
        return d != null ? d.id : i == 0 ? "orig" : i == 1 ? "chroma" : "new";
    }

    private String chipLabel(int i) {
        Dyes.Dye d = chipDye(i);
        if (d != null) return d.name;
        return i == 0 ? "Original" : i == 1 ? "Chroma" : "New dye from this colour";
    }

    /** One chip, as what it is: the original colour, the rainbow, a dye moving as it will, or "+". */
    private void chip(GuiGraphicsExtractor g, int i, int x, int y, int w, int h, long now) {
        Dyes.Dye d = chipDye(i);
        if (d != null) {
            flowSwatch(g, d.flow, x, y, w, h, now);
            return;
        }
        if (i == 0) {
            int c = colourTarget == 0 ? (originalDye != null ? originalDye : 0xFFA06540) : VANILLA_GLINT;
            Draw.roundedRect(g, x, y, w, h, 6, 0xFF000000 | c);
            // A slash: "nothing of mine on it".
            for (int k = 0; k < 8; k++) Draw.rect(g, x + w / 2 + 3 - k, y + 6 + k, 1, 1, Draw.alpha(0xFFFFFFFF, .8f));
            Draw.roundedRing(g, x, y, w, h, 6, Draw.alpha(Theme.text(), .16f));
            return;
        }
        if (i == 1) {
            for (int k = 0; k < w; k += 2) Draw.rect(g, x + k, y + 1, Math.min(2, w - k), h - 2, 0xFF000000 | FormatCodes.wave(k / 3, now));
            Draw.roundedRing(g, x, y, w, h, 6, Theme.panel());
            return;
        }
        Draw.roundedRect(g, x, y, w, h, 6, Theme.surface());
        Draw.roundedRing(g, x, y, w, h, 6, Theme.line());
        Draw.textCentered(g, font, "+", x + w / 2, y + (h - 8) / 2, Theme.muted());
    }

    /**
     * A dye as a moving band: each column is the dye a little further along its cycle, so
     * an animated dye flows across the chip at its own speed and a plain one is flat.
     */
    void flowSwatch(GuiGraphicsExtractor g, Flow f, int x, int y, int w, int h, long now) {
        if (f.stops.size() == 1) {
            Draw.roundedRect(g, x, y, w, h, 6, f.stops.get(0));
        } else {
            double base = f.seconds > 0 ? now / (f.seconds * 1000.0) : 0;
            for (int k = 0; k < w; k += 2) {
                double pos = base + k / (double) w * (f.bounce ? .5 : .6);
                pos -= Math.floor(pos);
                Draw.rect(g, x + k, y + 1, Math.min(2, w - k), h - 2, f.cycle((float) pos));
            }
            Draw.roundedRing(g, x, y, w, h, 6, Theme.panel());
        }
        Draw.roundedRing(g, x, y, w, h, 6, Draw.alpha(Theme.text(), .1f));
    }

    private void typedHex(String v) {
        List<Integer> c = Flow.parse(v);
        if (c.isEmpty() || colourLocked()) return;
        setColour(c.get(0), null);
    }

    /** Puts a plain colour or a dye on the current target; the other is cleared. */
    private void setColour(Integer colour, String dyeId) {
        Customize.Style st = style();
        if (colourTarget == 0) {
            st.dye = colour;
            st.dyeId = dyeId;
        } else {
            st.glintColour = colour;
            st.glintId = dyeId;
            if ((colour != null || dyeId != null) && st.glint == Customize.Glint.OFF) st.glint = Customize.Glint.DEFAULT;
        }
        Customize.changed();
    }

    private void syncHex() {
        Customize.Style st = hasItem ? Customize.style(item) : null;
        Integer c = st == null ? null : colourTarget == 0 ? st.dye : st.glintColour;
        // A dye wins over a typed colour, so a typed one left under it is not what you see.
        boolean dyed = st != null && Dyes.get(colourTarget == 0 ? st.dyeId : st.glintId) != null;
        hex.set(c == null || dyed || c == Setting.Color.CHROMA ? "" : Setting.Color.hex(c));
    }

    private boolean clickItemTab(int mx, int my, int button) {
        // name field and chips
        if (over(rx + 10, nameY() + 22, rw - 20, 18, mx, my)) {
            focusName();
            name.clickAt(font, rx + 10, mx);
            return true;
        }
        int cy = nameY() + 46;
        for (int i = 0; i < 16; i++) {
            if (over(rx + 10 + i * 11 - 1, cy - 1, 11, 11, mx, my)) { focusName(); name.insert("&" + CODES.charAt(i)); return true; }
        }
        int fx = rx + 10 + 16 * 11 + 8;
        for (int i = 0; i < FORMAT_LABELS.length; i++) {
            if (over(fx + i * 16, cy - 2, 14, 13, mx, my)) { focusName(); name.insert("&" + FORMAT_CODES.charAt(i)); return true; }
        }
        int ct = segmentAt(rx + rw - 10 - 170, colourY() + 6, 170, 16, 3, mx, my);
        if (ct >= 0) {
            if (ct == 0) {
                if (!paintable()) return true;
                texture = lastTexture = true;
                bindPaintPicker();
                return true;
            }
            if (ct == 1 && !dyeable()) return true;
            texture = lastTexture = false;
            colourTarget = ct - 1;
            lastTarget = colourTarget;
            syncHex();
            return true;
        }
        if (texture && paint != null) {
            if (clickTexture(mx, my, button, minecraft.hasShiftDown())) return true;
        } else if (!colourLocked()) {
            int i = chipAt(mx, my);
            if (i >= 0) {
                Dyes.Dye d = chipDye(i);
                // Right-click a dye to open it, the same as Edit.
                if (button == 1) {
                    if (d != null) editDye(d);
                    return true;
                }
                if (d != null) setColour(null, d.id);
                else if (i == 0) setColour(null, null);
                else if (i == 1) setColour(Setting.Color.CHROMA, null);
                else newDyeFromItem();
                syncHex();
                return true;
            }
            int fy = colourFootY();
            if (over(rx + 10, fy, 84, 18, mx, my)) {
                hex.clickAt(font, rx + 10, mx);
                return true;
            }
            Dyes.Dye on = chipDye(pickedChip(Customize.style(item)));
            if (on != null && over(rx + rw - 10 - 64, fy, 64, 18, mx, my)) { editDye(on); return true; }
        }
        int gm = segmentAt(rx + rw - 10 - 150, glintY() + 8, 150, 18, 3, mx, my);
        if (gm >= 0) {
            style().glint = Customize.Glint.values()[gm];
            Customize.changed();
            return true;
        }
        return false;
    }

    /** A new dye that starts as whatever the target wears now, put on it, open in the editor. */
    private void newDyeFromItem() {
        Customize.Style st = Customize.style(item);
        Flow from = st == null ? null : colourTarget == 0 ? st.dyeFlow() : st.glintFlow();
        Integer c = st == null ? null : colourTarget == 0 ? st.dye : st.glintColour;
        Flow f;
        if (from != null) f = from.copy();
        else {
            int base = c != null && c != Setting.Color.CHROMA ? c
                    : colourTarget == 0 ? (originalDye != null ? originalDye : 0xFFA06540) : VANILLA_GLINT;
            f = Flow.of(6f, true, base & 0xFFFFFF);
        }
        Dyes.Dye d = Dyes.add(Dyes.freeName("Dye"), f);
        setColour(null, d.id);
        editDye(d);
        dyeName.focused = true;
        dyeName.clickAt(font, 0, 10_000);
    }

    private void editDye(Dyes.Dye d) {
        select(d);
        tab(Tab.DYES);
        listScroll = Math.max(0, shownDyes().indexOf(d) * ROW_H - dyeListH() / 2f);
    }

    // ── skins tab ────────────────────────────────────────────────────────────

    private static final int CELL = 24, TRIM_H = 76, HEAD_H = 16, ORIGINAL_W = 64;

    /** Which kinds are ticked, per kind of item ("head", "armour", "item"), for the session. */
    private static final Map<String, java.util.EnumSet<Looks.Source>> FILTERS = new HashMap<>();

    /** One line of the grid: a heading, or up to a row of looks. y is from the top of the list. */
    private record LookRow(Looks.Source heading, List<Looks.Look> cells, int y) {
    }

    private List<LookRow> lookRows = List.of();
    private int lookRowsH;

    /** Trims are for armour; a head item gets the variant picker in that space instead. */
    private boolean trimmable() { return slot != null && !looks.head(); }

    /** The picked look's colour variants, when it has some (Sorrow Samurai's eighteen). */
    private List<Looks.Look> variants() {
        Customize.Style st = Customize.style(item);
        String skin = st == null || st.look == null ? null : st.look.skin();
        if (skin == null) return List.of();
        // Asked several times a frame by the layout; worked out once per picked skin.
        if (!skin.equals(variantsFor) || variantsAt != Customize.version()) {
            variantsFor = skin;
            variantsAt = Customize.version();
            if (variantList.isEmpty() || !SkullAnims.family(skin).equals(variantFamily)) variantRow = 0;
            variantList = SkullAnims.variants(skin);
            variantFamily = SkullAnims.family(skin);
        }
        return variantList;
    }

    private String variantsFor;
    private int variantRow;
    private String variantFamily = "";
    private int variantsAt = -1;
    private List<Looks.Look> variantList = List.of();

    private boolean bottomPanel() { return trimmable() || looks.head() && !variants().isEmpty(); }
    private int gridSectionH() { return rh - (bottomPanel() ? TRIM_H + GAP : 0); }
    private int gridTop() { return ry + 34 + filterH(); }
    private int gridH() { return gridSectionH() - (gridTop() - ry) - 24; }
    private int gridCols() { return Math.max(1, (rw - 20) / CELL); }
    private int gridX() { return rx + 10 + ((rw - 20) - gridCols() * CELL) / 2; }
    private int maxLookScroll() { return Math.max(0, lookRowsH - gridH()); }

    private java.util.EnumSet<Looks.Source> filters() {
        return FILTERS.computeIfAbsent(looks.family(), f -> {
            java.util.EnumSet<Looks.Source> on = java.util.EnumSet.noneOf(Looks.Source.class);
            for (Looks.Source s : Looks.Source.values()) if (s.onByDefault()) on.add(s);
            return on;
        });
    }

    /** With no filter row every kind shows; a short list never hides anything. */
    private boolean shows(Looks.Source s) {
        return !looks.needsFilters() || filters().contains(s);
    }

    /** The filter chips, laid out left to right and wrapped: {x, y, w, kind}. Empty when not needed. */
    private List<int[]> filterChips() {
        List<int[]> out = new ArrayList<>();
        if (looks == null || !looks.needsFilters()) return out;
        int x = rx + 10, y = ry + 32;
        for (Looks.Source s : looks.kinds()) {
            int w = 14 + font.width(s.label) + 6 + font.width(String.valueOf(looks.list(s).size())) + 10;
            if (x + w > rx + rw - 10 && x > rx + 10) { x = rx + 10; y += 20; }
            out.add(new int[]{x, y, w, s.ordinal()});
            x += w + 4;
        }
        return out;
    }

    private int filterH() {
        List<int[]> chips = filterChips();
        return chips.isEmpty() ? 0 : chips.get(chips.size() - 1)[1] - (ry + 32) + 22;
    }

    /** The headed list, rebuilt only when the filters, the search or the lists change. */
    private void refreshLooks() {
        String q = lookSearch.text.trim().toLowerCase(Locale.ROOT);
        String sig = filters() + "|" + q + "|" + looks.list(null).size() + "|" + gridCols() + "|" + looks.needsFilters();
        if (sig.equals(shownFor)) return;
        shownFor = sig;
        List<LookRow> out = new ArrayList<>();
        int y = 0, cols = gridCols();
        List<Looks.Look> flat = new ArrayList<>();
        for (Looks.Source s : looks.kinds()) {
            if (!shows(s)) continue;
            List<Looks.Look> in = new ArrayList<>();
            for (Looks.Look l : looks.list(s)) if (q.isEmpty() || l.name().toLowerCase(Locale.ROOT).contains(q)) in.add(l);
            if (in.isEmpty()) continue;
            out.add(new LookRow(s, List.of(), y));
            y += HEAD_H;
            for (int i = 0; i < in.size(); i += cols) {
                out.add(new LookRow(null, in.subList(i, Math.min(in.size(), i + cols)), y));
                y += CELL;
            }
            flat.addAll(in);
        }
        lookRows = out;
        lookRowsH = y;
        shown = flat;
    }

    /** The look under the mouse, or null. */
    private Looks.Look lookAt(int mx, int my) {
        if (!over(gridX(), gridTop(), gridCols() * CELL, gridH(), mx, my)) return null;
        float at = my - gridTop() + anim("lookScroll").value();
        for (LookRow r : lookRows) {
            if (r.heading() != null || at < r.y() || at >= r.y() + CELL) continue;
            int col = (mx - gridX()) / CELL;
            return col < r.cells().size() ? r.cells().get(col) : null;
        }
        return null;
    }

    private void drawSkinsTab(GuiGraphicsExtractor g, int mx, int my) {
        refreshLooks();
        Customize.Style st = Customize.style(item);
        Looks.Look picked = st == null ? null : st.look;
        section(g, rx, ry, rw, gridSectionH(), "");
        lookSearch.draw(g, font, rx + 10, ry + 8, rw - 20 - ORIGINAL_W - 6, 18,
                "Search " + String.format(Locale.ROOT, "%,d", looks.list(null).size()) + " looks", mx, my);
        toggleButton(g, "original", "Original", rx + rw - 10 - ORIGINAL_W, ry + 8, ORIGINAL_W, 18, picked == null, true, mx, my);

        // Filters, only on a long list of several kinds.
        java.util.EnumSet<Looks.Source> on = filters();
        for (int[] c : filterChips()) {
            Looks.Source s = Looks.Source.values()[c[3]];
            boolean ticked = on.contains(s);
            float t = anim("filter" + s).to(ticked ? 1 : over(c[0], c[1], c[2], 16, mx, my) ? .4f : 0, Theme.EASE_FAST);
            Draw.roundedRect(g, c[0], c[1], c[2], 16, 8, Draw.lerp(Theme.surface(), Draw.alpha(Theme.accent(), .2f), ticked ? 1 : t * .5f));
            int bx = c[0] + 5, by = c[1] + 4;
            Draw.roundedRect(g, bx, by, 8, 8, 2, ticked ? Theme.accent() : Theme.input());
            if (!ticked) Draw.roundedRing(g, bx, by, 8, 8, 2, Theme.line());
            else {
                // A tick: two short strokes.
                Draw.rect(g, bx + 1, by + 4, 2, 1, Theme.bg());
                Draw.rect(g, bx + 2, by + 5, 2, 1, Theme.bg());
                Draw.rect(g, bx + 3, by + 4, 2, 1, Theme.bg());
                Draw.rect(g, bx + 4, by + 3, 2, 1, Theme.bg());
                Draw.rect(g, bx + 5, by + 2, 2, 1, Theme.bg());
            }
            Draw.text(g, font, s.label, bx + 12, c[1] + 4, ticked ? Theme.text() : Theme.muted());
            Draw.text(g, font, String.valueOf(looks.list(s).size()), bx + 12 + font.width(s.label) + 6, c[1] + 4, Theme.dim());
        }

        lookScroll = Math.max(0, Math.min(lookScroll, maxLookScroll()));
        float scroll = anim("lookScroll").glide(lookScroll, 180);
        Looks.Look hovered = lookAt(mx, my);
        int top = gridTop(), h = gridH();
        g.nextStratum();
        g.enableScissor(rx + 4, top - 1, rx + rw - 4, top + h + 1);
        Customize.bypass = true;
        try {
            for (LookRow r : lookRows) {
                int y = Math.round(top + r.y() - scroll);
                if (y + CELL < top || y > top + h) continue;
                if (r.heading() != null) {
                    Draw.text(g, font, r.heading().label, gridX() + 2, y + 5, Theme.muted());
                    continue;
                }
                for (int col = 0; col < r.cells().size(); col++) {
                    Looks.Look l = r.cells().get(col);
                    int x = gridX() + col * CELL;
                    boolean isOn = picked != null && picked.key().equals(l.key());
                    Draw.roundedRect(g, x + 1, y + 1, CELL - 2, CELL - 2, 5,
                            isOn ? Draw.alpha(Theme.accent(), .22f) : l == hovered ? Theme.hover() : Theme.surface());
                    if (isOn) Draw.roundedRing(g, x + 1, y + 1, CELL - 2, CELL - 2, 5, Theme.accent());
                    g.fakeItem(Looks.icon(l), x + 4, y + 4);
                }
                g.nextStratum();
            }
        } finally {
            Customize.bypass = comparing;
            g.disableScissor();
        }
        if (maxLookScroll() > 0)
            Draw.scrollbar(g, rx + rw - 7, top, h, maxLookScroll(), scroll,
                    anim("lookBar").to(over(rx + rw - 9, top, 8, h, mx, my) ? 1 : 0, Theme.EASE_FAST));
        if (lookRows.isEmpty()) Draw.textCentered(g, font, !lookSearch.text.isBlank() ? "No looks match"
                : looks.loading() ? "Loading…" : looks.kinds().isEmpty() ? "No skins for this item yet" : "Tick a filter above",
                rx + rw / 2, top + CELL, Theme.dim());

        // Under the grid: what the mouse is on, or what is picked.
        Looks.Look about = hovered != null ? hovered : picked;
        String label = about == null ? "As it is" : about.name();
        String from = about == null ? "" : about.source().label;
        int ly = ry + gridSectionH() - 17;
        Draw.text(g, font, Draw.fit(font, label, rw - 40 - font.width(from)), rx + 12, ly, hovered != null ? Theme.text() : Theme.muted());
        if (!from.isEmpty()) Draw.textRight(g, font, from, rx + rw - 12, ly, Theme.dim());

        g.nextStratum();
        if (trimmable()) drawTrim(g, st, mx, my);
        else if (bottomPanel()) drawVariants(g, st, mx, my);
    }

    private void drawVariants(GuiGraphicsExtractor g, Customize.Style st, int mx, int my) {
        List<Looks.Look> vs = variants();
        int y = trimY();
        section(g, rx, y, rw, TRIM_H, "Variants");
        Draw.text(g, font, SkullAnims.family(st.look.skin()) + "  " + vs.size(), rx + 16 + font.width("Variants"), y + 9, Theme.dim());
        int cols = Math.max(1, (rw - 20) / CELL), x0 = rx + 10, y0 = y + 24;
        int rows = (vs.size() + cols - 1) / cols;
        variantRow = Math.max(0, Math.min(variantRow, rows - 2));
        if (rows > 2) Draw.scrollbar(g, rx + rw - 7, y0, CELL * 2, (rows - 2) * CELL, variantRow * CELL, 0);
        String hot = null;
        Customize.bypass = true;
        try {
            for (int i = variantRow * cols; i < vs.size() && i < (variantRow + 2) * cols; i++) {
                Looks.Look v = vs.get(i);
                int x = x0 + (i % cols) * CELL, yy = y0 + (i / cols - variantRow) * CELL;
                boolean on = SkullAnims.hash(v.skin()).equals(SkullAnims.hash(SkullAnims.variantFirst(st.look.skin())));
                boolean h = over(x, yy, CELL, CELL, mx, my);
                if (h) hot = v.name();
                Draw.roundedRect(g, x + 1, yy + 1, CELL - 2, CELL - 2, 5, on ? Draw.alpha(Theme.accent(), .22f) : h ? Theme.hover() : Theme.surface());
                if (on) Draw.roundedRing(g, x + 1, yy + 1, CELL - 2, CELL - 2, 5, Theme.accent());
                g.fakeItem(Looks.icon(v), x + 4, yy + 4);
                if (i % cols == cols - 1) g.nextStratum();
            }
        } finally {
            Customize.bypass = comparing;
        }
        if (hot != null) Draw.textRight(g, font, hot, rx + rw - 12, y + 9, Theme.text());
    }

    private static final String[] PATTERNS = {"sentry", "dune", "coast", "wild", "ward", "eye", "vex", "tide", "snout",
            "rib", "spire", "wayfinder", "shaper", "silence", "raiser", "host", "flow", "bolt"};
    private static final String[][] MATERIALS = {{"quartz", "quartz"}, {"iron", "iron_ingot"}, {"netherite", "netherite_ingot"},
            {"redstone", "redstone"}, {"copper", "copper_ingot"}, {"gold", "gold_ingot"}, {"emerald", "emerald"},
            {"diamond", "diamond"}, {"lapis", "lapis_lazuli"}, {"amethyst", "amethyst_shard"}, {"resin", "resin_brick"}};
    private static final int TRIM_CELL = 20, TRIM_X = 64;

    private int trimY() { return ry + gridSectionH() + GAP; }

    private void drawTrim(GuiGraphicsExtractor g, Customize.Style st, int mx, int my) {
        int y = trimY();
        section(g, rx, y, rw, TRIM_H, "Trim");
        String pattern = st == null ? null : st.trimPattern, material = st == null ? null : st.trimMaterial;
        String hot = null;
        int px0 = rx + TRIM_X, py0 = y + 6, my0 = py0 + TRIM_CELL + 4;
        Customize.bypass = true;
        try {
            // Patterns: "none" then the templates, as many as fit.
            for (int i = -1; i < PATTERNS.length; i++) {
                int x = px0 + (i + 1) * TRIM_CELL;
                if (x + TRIM_CELL > rx + rw - 8) break;
                String id = i < 0 ? null : "minecraft:" + PATTERNS[i];
                boolean h = over(x, py0, TRIM_CELL - 1, TRIM_CELL - 1, mx, my);
                if (h) hot = i < 0 ? "No trim" : Looks.pretty(PATTERNS[i]);
                trimCell(g, x, py0, java.util.Objects.equals(id, pattern), h,
                        i < 0 ? null : Looks.item("minecraft:" + PATTERNS[i] + "_armor_trim_smithing_template"));
            }
            g.nextStratum();
            for (int i = 0; i < MATERIALS.length; i++) {
                int x = px0 + (i + 1) * TRIM_CELL;
                boolean h = over(x, my0, TRIM_CELL - 1, TRIM_CELL - 1, mx, my);
                if (h) hot = Looks.pretty(MATERIALS[i][0]);
                trimCell(g, x, my0, ("minecraft:" + MATERIALS[i][0]).equals(material), h, Looks.item("minecraft:" + MATERIALS[i][1]));
            }
        } finally {
            Customize.bypass = comparing;
        }
        Draw.text(g, font, "Material", rx + 10, my0 + 6, Theme.dim());
        String now = st != null && st.trimmed() ? Looks.pretty(pattern.substring(10)) + " in " + Looks.pretty(material.substring(10)) : "None";
        Draw.text(g, font, hot != null ? hot : now, rx + 10, y + TRIM_H - 14, hot != null ? Theme.text() : Theme.dim());
    }

    private void trimCell(GuiGraphicsExtractor g, int x, int y, boolean on, boolean hot, Item icon) {
        int s = TRIM_CELL - 1;
        Draw.roundedRect(g, x, y, s, s, 4, on ? Draw.alpha(Theme.accent(), .22f) : hot ? Theme.hover() : Theme.surface());
        if (on) Draw.roundedRing(g, x, y, s, s, 4, Theme.accent());
        if (icon == null) Draw.textCentered(g, font, "-", x + s / 2, y + (s - 8) / 2, Theme.muted());
        else g.fakeItem(new ItemStack(icon), x + 2, y + 2);
    }

    /** For the visual test: the stage's view, as the toggle would set it. */
    void show(boolean wearing) {
        lookScroll = 0;
        onYou = wearing && slot != null;
    }

    private boolean clickSkinsTab(int mx, int my, int button) {
        if (over(rx + 10, ry + 8, rw - 20 - ORIGINAL_W - 6, 18, mx, my)) {
            lookSearch.clickAt(font, rx + 10, mx);
            return true;
        }
        if (over(rx + rw - 10 - ORIGINAL_W, ry + 8, ORIGINAL_W, 18, mx, my)) {
            style().look = null;
            Customize.changed();
            return true;
        }
        for (int[] c : filterChips()) {
            if (!over(c[0], c[1], c[2], 16, mx, my)) continue;
            Looks.Source k = Looks.Source.values()[c[3]];
            if (!filters().remove(k)) filters().add(k);
            lookScroll = 0;
            return true;
        }
        Looks.Look l = lookAt(mx, my);
        if (l != null) {
            style().look = l;
            Customize.changed();
            return true;
        }
        if (!trimmable()) {
            if (!bottomPanel()) return false;
            List<Looks.Look> vs = variants();
            int cols = Math.max(1, (rw - 20) / CELL), x0 = rx + 10, y0 = trimY() + 24;
            for (int i = variantRow * cols; i < vs.size() && i < (variantRow + 2) * cols; i++) {
                if (!over(x0 + (i % cols) * CELL, y0 + (i / cols - variantRow) * CELL, CELL, CELL, mx, my)) continue;
                style().look = vs.get(i);
                Customize.changed();
                return true;
            }
            return false;
        }
        int y = trimY(), px0 = rx + TRIM_X;
        for (int k = -1; k < PATTERNS.length; k++) {
            int x = px0 + (k + 1) * TRIM_CELL;
            if (x + TRIM_CELL > rx + rw - 8) break;
            if (over(x, y + 6, TRIM_CELL - 1, TRIM_CELL - 1, mx, my)) {
                Customize.Style st = style();
                st.trimPattern = k < 0 ? null : "minecraft:" + PATTERNS[k];
                if (k < 0) st.trimMaterial = null;
                // A pattern alone draws nothing; start it in a material that reads on any armour.
                else if (st.trimMaterial == null) st.trimMaterial = "minecraft:amethyst";
                Customize.changed();
                return true;
            }
        }
        for (int k = 0; k < MATERIALS.length; k++) {
            if (over(px0 + (k + 1) * TRIM_CELL, y + 6 + TRIM_CELL + 4, TRIM_CELL - 1, TRIM_CELL - 1, mx, my)) {
                Customize.Style st = style();
                st.trimMaterial = "minecraft:" + MATERIALS[k][0];
                if (st.trimPattern == null) st.trimPattern = "minecraft:sentry";
                Customize.changed();
                return true;
            }
        }
        return false;
    }

    // ── blocks tab ───────────────────────────────────────────────────────────

    private static final int SWAP_H = 30;

    private int maxSwapScroll() { return Math.max(0, BlockSwaps.all().size() * SWAP_H - listH()); }
    private int blockGridTop() { return ry + 60; }
    private int blockGridRows() { return Math.max(1, (rh - 60 - 24) / CELL); }
    private int maxBlockScroll() { return Math.max(0, (blocksShown.size() + gridCols() - 1) / gridCols() - blockGridRows()); }

    private void refreshBlocks() {
        if (blockChoices == null) blockChoices = BlockSwaps.choices();
        String q = blockSearch.text.trim().toLowerCase(Locale.ROOT).replace(' ', '_');
        if (q.equals(blocksFor)) return;
        blocksFor = q;
        List<Block> out = new ArrayList<>();
        for (Block b : blockChoices) if (q.isEmpty() || BuiltInRegistries.BLOCK.getKey(b).getPath().contains(q)) out.add(b);
        blocksShown = out;
    }

    private int blockAt(int mx, int my) {
        if (!over(gridX(), blockGridTop(), gridCols() * CELL, blockGridRows() * CELL, mx, my)) return -1;
        int i = ((my - blockGridTop()) / CELL + Math.round(anim("blockScroll").value())) * gridCols() + (mx - gridX()) / CELL;
        return i < blocksShown.size() ? i : -1;
    }

    private void drawBlocksTab(GuiGraphicsExtractor g, int mx, int my) {
        // The swaps.
        card(g, sx, sy, sw, sh, Theme.RADIUS);
        Draw.text(g, font, "Block swaps", sx + 10, sy + 10, Theme.text());
        button(g, "newSwap", "+ New", newX(), sy + 6, 46, 16, true, mx, my);
        List<BlockSwaps.Swap> all = BlockSwaps.all();
        if (swap != null && !all.contains(swap)) swap = null;
        swapScroll = Math.max(0, Math.min(swapScroll, maxSwapScroll()));
        float scroll = anim("swapScroll").glide(swapScroll, 180);
        int top = sy + SWAP_TOP, bottom = top + listH();
        g.enableScissor(sx + 2, top, sx + sw - 2, bottom);
        Customize.bypass = true;
        try {
            for (int i = 0; i < all.size(); i++) {
                BlockSwaps.Swap s = all.get(i);
                int y = Math.round(top + i * SWAP_H - scroll);
                if (y + SWAP_H < top || y > bottom) continue;
                boolean hot = over(sx + 6, y, sw - 12, SWAP_H - 2, mx, my) && my >= top && my < bottom;
                if (s == swap) Draw.roundedRect(g, sx + 6, y, sw - 12, SWAP_H - 2, 6, Draw.alpha(Theme.accent(), .18f));
                else if (hot) Draw.roundedRect(g, sx + 6, y, sw - 12, SWAP_H - 2, 6, Draw.alpha(Theme.text(), .06f));
                g.fakeItem(new ItemStack(s.from), sx + 12, y + 6);
                Draw.text(g, font, "→", sx + 31, y + 10, Theme.dim());
                g.fakeItem(new ItemStack(s.to), sx + 40, y + 6);
                String label = blockName(s.from) + " as " + blockName(s.to);
                Draw.text(g, font, Draw.fit(font, label, sw - 100), sx + 62, y + 10, s.on ? Theme.text() : Theme.dim());
                // By swap, not by row: deleting one moves the rest up, and each would read as a flip.
                Anim state = anim("swapOn" + System.identityHashCode(s));
                state.switchValue(s.on, false);
                Draw.toggle(g, sx + sw - 36, y + 9, state);
                g.nextStratum();
            }
        } finally {
            Customize.bypass = comparing;
            g.disableScissor();
        }
        if (all.isEmpty()) {
            Draw.textCentered(g, font, "Make a block look like another.", sx + sw / 2, top + 20, Theme.muted());
            Draw.textCentered(g, font, "Press + New to start.", sx + sw / 2, top + 32, Theme.dim());
        }

        g.nextStratum();
        card(g, rx, ry, rw, rh, Theme.RADIUS);
        if (swap == null) {
            Draw.textCentered(g, font, all.isEmpty() ? "Amethyst as quartz, glass as obsidian, anything."
                    : "Pick a swap on the left.", rx + rw / 2, ry + rh / 2 - 4, Theme.dim());
            return;
        }
        // Which side the grid sets, shown as the two blocks themselves.
        int half = (rw - 20 - 30) / 2;
        Customize.bypass = true;
        try {
            for (int side = 0; side < 2; side++) {
                int x = rx + 10 + side * (half + 30);
                boolean on = pickTo == (side == 1);
                float t = anim("side" + side).to(on ? 1 : over(x, ry + 8, half, 22, mx, my) ? .5f : 0, Theme.EASE_FAST);
                Draw.roundedRect(g, x, ry + 8, half, 22, 6, on ? Draw.alpha(Theme.accent(), .2f) : Draw.lerp(Theme.surface(), Theme.hover(), t));
                if (on) Draw.roundedRing(g, x, ry + 8, half, 22, 6, Theme.accent());
                Block b = side == 0 ? swap.from : swap.to;
                g.fakeItem(new ItemStack(b), x + 4, ry + 11);
                Draw.text(g, font, Draw.fit(font, (side == 0 ? "From  " : "Looks like  ") + blockName(b), half - 30), x + 24, ry + 15,
                        on ? Theme.text() : Theme.muted());
            }
        } finally {
            Customize.bypass = comparing;
        }
        Draw.textCentered(g, font, "→", rx + 10 + half + 15, ry + 15, Theme.dim());
        blockSearch.draw(g, font, rx + 10, ry + 36, rw - 20 - 70, 18, "Search blocks", mx, my);
        dangerButton(g, "delSwap", "Delete", rx + rw - 10 - 64, ry + 36, 64, 18, mx, my);

        refreshBlocks();
        maxBlockScrollClamp();
        float bs = anim("blockScroll").glide(blockScroll, 180);
        int gt = blockGridTop(), rows = blockGridRows(), cols = gridCols();
        int hovered = blockAt(mx, my);
        Block current = pickTo ? swap.to : swap.from;
        g.nextStratum();
        g.enableScissor(rx + 4, gt - 1, rx + rw - 4, gt + rows * CELL + 1);
        Customize.bypass = true;
        try {
            for (int row = Math.max(0, (int) Math.floor(bs)); row <= Math.ceil(bs + rows); row++) {
                for (int col = 0; col < cols; col++) {
                    int i = row * cols + col;
                    if (i >= blocksShown.size()) break;
                    Block b = blocksShown.get(i);
                    int x = gridX() + col * CELL, y = Math.round(gt + (row - bs) * CELL);
                    boolean on = b == current;
                    Draw.roundedRect(g, x + 1, y + 1, CELL - 2, CELL - 2, 5,
                            on ? Draw.alpha(Theme.accent(), .22f) : hovered == i ? Theme.hover() : Theme.surface());
                    if (on) Draw.roundedRing(g, x + 1, y + 1, CELL - 2, CELL - 2, 5, Theme.accent());
                    g.fakeItem(new ItemStack(b), x + 4, y + 4);
                }
                g.nextStratum();
            }
        } finally {
            Customize.bypass = comparing;
            g.disableScissor();
        }
        if (maxBlockScroll() > 0)
            Draw.scrollbar(g, rx + rw - 7, gt, rows * CELL, maxBlockScroll() * CELL, bs * CELL, 0);
        if (blocksShown.isEmpty()) Draw.textCentered(g, font, "No blocks match", rx + rw / 2, gt + 20, Theme.dim());
        String label = hovered >= 0 ? blockName(blocksShown.get(hovered)) : "Only solid, full blocks swap cleanly";
        Draw.text(g, font, label, rx + 12, ry + rh - 17, hovered >= 0 ? Theme.text() : Theme.dim());
    }

    private void maxBlockScrollClamp() {
        blockScroll = Math.max(0, Math.min(blockScroll, maxBlockScroll()));
    }

    /** "Amethyst", not "Block of Amethyst": the row says "Amethyst as Quartz" and fits. */
    private static String blockName(Block b) {
        String n = b.getName().getString();
        return n.startsWith("Block of ") ? n.substring(9) : n;
    }

    private boolean clickBlocksTab(int mx, int my, int button) {
        if (over(newX(), sy + 6, 46, 16, mx, my)) {
            swap = lastSwap = BlockSwaps.add();
            pickTo = true;
            swapScroll = maxSwapScroll() + SWAP_H;
            return true;
        }
        int top = sy + SWAP_TOP;
        if (over(sx + 6, top, sw - 12, listH(), mx, my)) {
            int i = (int) Math.floor((my - top + anim("swapScroll").value()) / SWAP_H);
            List<BlockSwaps.Swap> all = BlockSwaps.all();
            if (i < 0 || i >= all.size()) return true;
            BlockSwaps.Swap s = all.get(i);
            if (mx >= sx + sw - 40) {
                s.on = !s.on;
                BlockSwaps.changed();
            } else swap = lastSwap = s;
            return true;
        }
        if (swap == null) return false;
        int half = (rw - 20 - 30) / 2;
        for (int side = 0; side < 2; side++) {
            if (over(rx + 10 + side * (half + 30), ry + 8, half, 22, mx, my)) {
                pickTo = side == 1;
                return true;
            }
        }
        if (over(rx + 10, ry + 36, rw - 20 - 70, 18, mx, my)) {
            blockSearch.clickAt(font, rx + 10, mx);
            return true;
        }
        if (over(rx + rw - 10 - 64, ry + 36, 64, 18, mx, my)) {
            BlockSwaps.remove(swap);
            swap = null;
            return true;
        }
        int i = blockAt(mx, my);
        if (i >= 0) {
            if (pickTo) swap.to = blocksShown.get(i);
            else {
                swap.from = blocksShown.get(i);
                // From first, then straight on to what it should look like.
                pickTo = true;
            }
            BlockSwaps.changed();
            return true;
        }
        return false;
    }

    // ── texture (paint) ──────────────────────────────────────────────────────

    private static boolean lastTexture;
    private boolean texture;
    private PaintEditor paint;
    private boolean paintTried, draggingPaint, reloadOnClose;

    /** Whether this item has one flat sprite to repaint; reads it the first time it is asked. */
    private boolean paintable() {
        if (!paintTried && hasItem) {
            paintTried = true;
            Paint.Image own = Paint.read(item);
            if (own != null) {
                Customize.Style st = Customize.style(item);
                Paint.Image saved = st == null || st.paint == null ? null : Paint.readSaved(st.paint, own);
                paint = new PaintEditor(saved != null ? saved : own, own);
            }
        }
        return paint != null;
    }

    private static final int TEX_GRID = 104, ROW = 18;

    private int texGridY() { return colourY() + 28; }
    private int texCell() { return Math.max(1, TEX_GRID / Math.max(paint.img.w, paint.img.h)); }
    private int texGx() { return rx + 10 + (TEX_GRID - texCell() * paint.img.w) / 2; }
    private int texGy() { return texGridY() + (TEX_GRID - texCell() * paint.img.h) / 2; }
    /** The parts list, right of the grid. */
    private int partsX() { return rx + 10 + TEX_GRID + 12; }
    private int partsW() { return rx + rw - 10 - partsX(); }
    private int partRows() { return (TEX_GRID - ROW - 4) / ROW; }
    private int maxPartScroll() { return Math.max(0, paint.parts.size() - partRows()); }
    /** The picker and the tools, under the grid and the list. */
    private int texPickerY() { return texGridY() + TEX_GRID + 8; }
    private int toolsX() { return rx + 10 + Picker.W + 12; }
    private int textureH() { return 28 + TEX_GRID + 8 + Picker.H + 10; }
    private int partScroll;

    private void bindPaintPicker() {
        if (paint == null) return;
        picker.bind(() -> paint.painting ? paint.brush : paint.selectedColour(), v -> {
            if (v == Setting.Color.CHROMA) return;
            if (paint.painting) paint.brush = 0xFF000000 | v;
            else paint.recolour(v);
        });
    }

    private void drawTexture(GuiGraphicsExtractor g, int mx, int my) {
        int cell = texCell(), gx = texGx(), gy = texGy();
        Paint.Image img = paint.img;
        boolean dimOthers = !paint.painting && paint.scope != PaintEditor.Scope.NONE && paint.scope != PaintEditor.Scope.ALL;
        // A checkerboard behind the sprite, so clear pixels read as clear; what is not
        // selected is dimmed, so you can see exactly which pixels a change will touch.
        Draw.roundedRect(g, rx + 8, texGridY() - 2, TEX_GRID + 4, TEX_GRID + 4, 6, Theme.input());
        for (int y = 0; y < img.h; y++) {
            for (int x = 0; x < img.w; x++) {
                int c = img.at(x, y);
                int px = gx + x * cell, py = gy + y * cell;
                if (((c >>> 24) & 255) < 16) {
                    if (((x + y) & 1) == 0) Draw.rect(g, px, py, cell, cell, Draw.alpha(Theme.text(), .04f));
                    continue;
                }
                int shown = 0xFF000000 | (c & 0xFFFFFF);
                if (dimOthers && !paint.selected(c)) shown = Draw.lerp(shown, Theme.input(), .7f);
                Draw.rect(g, px, py, cell, cell, shown);
            }
            g.nextStratum();
        }
        int hx = Math.floorDiv(mx - gx, Math.max(1, cell)), hy = Math.floorDiv(my - gy, Math.max(1, cell));
        boolean onGrid = hx >= 0 && hy >= 0 && hx < img.w && hy < img.h;
        if (onGrid) Draw.roundedRing(g, gx + hx * cell - 1, gy + hy * cell - 1, cell + 2, cell + 2, 1, 0xFFFFFFFF);

        // What to change: everything, a part, or one colour.
        int x0 = partsX(), w = partsW(), y0 = texGridY();
        boolean allOn = paint.scope == PaintEditor.Scope.ALL;
        float at = anim("texAll").to(allOn ? 1 : over(x0, y0, w, ROW - 2, mx, my) ? .5f : 0, Theme.EASE_FAST);
        Draw.roundedRect(g, x0, y0, w, ROW - 2, 5, allOn ? Draw.alpha(Theme.accent(), .22f) : Draw.lerp(Theme.surface(), Theme.hover(), at));
        if (allOn) Draw.roundedRing(g, x0, y0, w, ROW - 2, 5, Theme.accent());
        Draw.text(g, font, "Everything", x0 + 6, y0 + 4, allOn ? Theme.text() : Theme.muted());
        int sx0 = x0 + w - 6;
        for (int i = Math.min(paint.parts.size(), 8) - 1; i >= 0; i--) {
            sx0 -= 10;
            List<Integer> sh = paint.parts.get(i).shades();
            Draw.roundedRect(g, sx0, y0 + 4, 8, 8, 2, sh.get(sh.size() / 2));
        }
        partScroll = Math.max(0, Math.min(partScroll, maxPartScroll()));
        int chipsX = x0 + 64, room = Math.max(1, (x0 + w - 4 - chipsX) / 13);
        for (int r = 0; r < partRows() && r + partScroll < paint.parts.size(); r++) {
            int i = r + partScroll;
            PaintEditor.Part p = paint.parts.get(i);
            int y = y0 + ROW + r * ROW;
            boolean partOn = paint.scope == PaintEditor.Scope.PART && paint.part == i;
            boolean nameHot = over(x0, y, chipsX - x0 - 2, ROW - 2, mx, my);
            Draw.roundedRect(g, x0, y, w, ROW - 2, 5, partOn ? Draw.alpha(Theme.accent(), .22f) : nameHot ? Theme.hover() : Theme.surface());
            if (partOn) Draw.roundedRing(g, x0, y, w, ROW - 2, 5, Theme.accent());
            Draw.text(g, font, Draw.fit(font, p.name(), chipsX - x0 - 10), x0 + 6, y + 4, partOn ? Theme.text() : Theme.muted());
            for (int k = 0; k < p.shades().size() && k < room; k++) {
                int c = p.shades().get(k);
                int cx = chipsX + k * 13;
                boolean shadeOn = paint.scope == PaintEditor.Scope.SHADE && paint.selected(c);
                boolean hot = over(cx, y + 2, 12, 12, mx, my);
                if (shadeOn) Draw.roundedRing(g, cx - 1, y + 1, 14, 14, 4, Theme.text());
                Draw.roundedRect(g, cx - (hot ? 1 : 0), y + 2 - (hot ? 1 : 0), 12 + (hot ? 2 : 0), 12 + (hot ? 2 : 0), 3, c);
            }
            g.nextStratum();
        }
        if (maxPartScroll() > 0)
            Draw.scrollbar(g, x0 + w + 3, y0 + ROW, partRows() * ROW, maxPartScroll() * ROW, partScroll * ROW, 0);

        // The picker steers the selection (or is the pencil's colour), and the tools beside it.
        int py0 = texPickerY();
        picker.at(rx + 10, py0);
        boolean live = paint.painting || paint.scope != PaintEditor.Scope.NONE;
        picker.draw(g, font, mx, my, live ? 1 : .45f);
        if (!live) Draw.textCentered(g, font, "Pick what to change above", rx + 10 + Picker.W / 2, py0 + Picker.H / 2 - 4, Theme.text());
        g.nextStratum();
        int tx = toolsX(), tw = rx + rw - 10 - tx;
        toggleButton(g, "pencil", paint.painting ? "Pencil: on" : "Pencil", tx, py0, tw, 16, paint.painting, true, mx, my);
        button(g, "paintUndo", "Undo", tx, py0 + 20, tw, 16, paint.canUndo(), mx, my);
        button(g, "paintReset", "Original", tx, py0 + 40, tw, 16, true, mx, my);
        String hint = paint.painting ? "Click pixels to paint, right-click to copy one"
                : onGrid ? "Click: that colour. Shift: its part" : "Shading is kept when you recolour";
        List<String> lines = Draw.wrap(font, hint, tw, 2);
        for (int i = 0; i < lines.size(); i++) Draw.text(g, font, lines.get(i), tx, py0 + 62 + i * 10, Theme.dim());
    }

    private boolean clickTexture(int mx, int my, int button, boolean shift) {
        int cell = texCell(), gx = texGx(), gy = texGy();
        if (over(gx, gy, cell * paint.img.w, cell * paint.img.h, mx, my)) {
            int x = (mx - gx) / cell, y = (my - gy) / cell;
            int c = paint.pixel(x, y);
            boolean solid = ((c >>> 24) & 255) >= 16;
            if (paint.painting && button == 0) {
                paint.snapshot();
                paint.paint(x, y);
                draggingPaint = true;
            } else if (paint.painting && solid) {
                paint.brush = 0xFF000000 | (c & 0xFFFFFF);
            } else if (solid) {
                if (shift) paint.selectPart(paint.partOf(0xFF000000 | (c & 0xFFFFFF)));
                else paint.selectShade(c);
            }
            bindPaintPicker();
            return true;
        }
        int x0 = partsX(), w = partsW(), y0 = texGridY();
        if (over(x0, y0, w, ROW - 2, mx, my)) {
            paint.painting = false;
            paint.selectAll();
            bindPaintPicker();
            return true;
        }
        int chipsX = x0 + 64, room = Math.max(1, (x0 + w - 4 - chipsX) / 13);
        for (int r = 0; r < partRows() && r + partScroll < paint.parts.size(); r++) {
            int i = r + partScroll, y = y0 + ROW + r * ROW;
            if (!over(x0, y, w, ROW - 2, mx, my)) continue;
            PaintEditor.Part p = paint.parts.get(i);
            paint.painting = false;
            int k = (mx - chipsX) / 13;
            if (mx >= chipsX && k < p.shades().size() && k < room) paint.selectShade(p.shades().get(k));
            else paint.selectPart(i);
            bindPaintPicker();
            return true;
        }
        int py0 = texPickerY();
        picker.at(rx + 10, py0);
        if ((paint.painting || paint.scope != PaintEditor.Scope.NONE) && picker.click(mx, my)) {
            if (!paint.painting) paint.snapshot();
            draggingPicker = picker.dragging();
            return true;
        }
        int tx = toolsX(), tw = rx + rw - 10 - tx;
        if (over(tx, py0, tw, 16, mx, my)) {
            paint.painting = !paint.painting;
            bindPaintPicker();
            return true;
        }
        if (over(tx, py0 + 20, tw, 16, mx, my)) {
            paint.undo();
            bindPaintPicker();
            return true;
        }
        if (over(tx, py0 + 40, tw, 16, mx, my)) {
            paint.clear();
            bindPaintPicker();
            note("Back to the original texture");
            return true;
        }
        return false;
    }

    /** For the visual test: the texture editor open, everything moved to this colour, as a click and drag would. */
    void repaintForTest(int argb) {
        if (!paintable()) throw new IllegalStateException("not paintable");
        texture = true;
        paint.selectAll();
        paint.snapshot();
        paint.recolour(argb);
        settlePaint();
    }

    /** After a recolour drag: the colours are new, so the parts are counted again and the selection kept. */
    private void settlePaint() {
        if (paint == null || paint.painting) return;
        paint.settle();
        bindPaintPicker();
    }

    /** Writes the repaint (or removes it) and reloads textures so the game draws it. */
    private void savePaint() {
        if (pendingDelete!=null) { Paint.delete(pendingDelete); pendingDelete=null; }
        boolean reload = reloadOnClose;
        reloadOnClose = false;
        if (paint != null && paint.dirty && hasItem) {
            paint.dirty = false;
            Customize.Style st = style();
            if (paint.cleared) {
                if (st.paint != null) Paint.delete(st.paint);
                st.paint = null;
            } else {
                String file = Paint.fileKey(Customize.key(item));
                if (Paint.save(file, paint.img)) st.paint = file;
            }
            Customize.changed();
            Customize.save();
            reload = true;
        }
        if (reload) minecraft.reloadResourcePacks().thenRun(() -> minecraft.execute(Customize::paintsReloaded));
    }

    /** The repaint as it stands, drawn flat on the stage until the reload puts it in the game. */
    private void drawPaintPreview(GuiGraphicsExtractor g) {
        Paint.Image img = paint.img;
        g.pose().pushMatrix();
        g.pose().scale(16f / Math.max(img.w, img.h), 16f / Math.max(img.w, img.h));
        for (int y = 0; y < img.h; y++) {
            for (int x = 0; x < img.w; x++) {
                int c = img.at(x, y);
                if (((c >>> 24) & 255) >= 16) Draw.rect(g, x - img.w / 2, y - img.h / 2, 1, 1, 0xFF000000 | (c & 0xFFFFFF));
            }
        }
        g.pose().popMatrix();
    }

    // ── dyes tab ─────────────────────────────────────────────────────────────

    private static final int LIST_TOP = 52, ROW_H = 24;
    private static final String[] DYE_SOURCES = {"Custom", "Skyblock", "Dragsim"};
    /** Which dye sources show, in the library and the Item tab's chips alike. */
    private static final java.util.Set<String> DYE_FILTERS = new java.util.HashSet<>(List.of(DYE_SOURCES));

    private List<Dyes.Dye> shownDyes() {
        return Dyes.all().stream().filter(d -> DYE_FILTERS.contains(d.source())).toList();
    }

    private int dyeFilterX(int i) {
        int x = sx + 10;
        for (int k = 0; k < i; k++) x += dyeFilterW(k) + 4;
        return x;
    }

    private int dyeFilterW(int i) {
        return 14 + font.width(DYE_SOURCES[i]) + 6 + font.width(String.valueOf(count(DYE_SOURCES[i]))) + 10;
    }

    private static int count(String source) {
        int n = 0;
        for (Dyes.Dye d : Dyes.all()) if (d.source().equals(source)) n++;
        return n;
    }
    private static final int DYE_HEAD_H = 42, STRIP_H = 14, USE_H = 34;

    void select(Dyes.Dye d) {
        dye = d;
        lastDye = d == null ? null : d.id;
        dyeName.set(d == null ? "" : d.name);
        dyeName.focused = false;
        stop = 0;
        bindPicker();
    }

    /** The swap list sits right under its title; the dye list has filters in between. */
    private static final int SWAP_TOP = 32;
    private int listH() { return sh - SWAP_TOP - 6; }
    /** The Dyes column: the preview set on top, the library under it. */
    private static final int SET_H = 150;
    private int dyeTop() { return sy + SET_H; }
    private int dyeListH() { return sh - SET_H - LIST_TOP - 6; }
    private int maxListScroll() { return Math.max(0, shownDyes().size() * ROW_H - dyeListH()); }
    private int newX() { return sx + sw - 10 - 46; }

    private int coloursY() { return ry + DYE_HEAD_H + GAP; }
    private int pickerX() { return rx + 10; }
    private int pickerY() { return coloursY() + 28; }
    private int stripX() { return rx + 14; }
    private int stripW() { return rw - 28; }
    private int stripY() { return pickerY() + Picker.H + 10; }
    private int stripFootY() { return stripY() + STRIP_H + 8; }
    private int coloursH() { return stripFootY() + 16 + 10 - coloursY(); }
    private int useY() { return coloursY() + coloursH() + GAP; }
    private int sideX() { return pickerX() + Picker.W + 14; }
    private int sideW() { return rx + rw - 10 - sideX(); }
    private int stopX(Flow f, int i) {
        int n = f.stops.size();
        return stripX() + (n == 1 ? (stripW() - 1) / 2 : Math.round(i * (stripW() - 1) / (float) (f.bounce ? n - 1 : n)));
    }

    private void drawDyesTab(GuiGraphicsExtractor g, int mx, int my) {
        long now = System.currentTimeMillis();
        card(g, sx, sy, sw, sh, Theme.RADIUS);
        // Wearing something dyeable: the figure is you, as you are. Otherwise a leather stand-in shows the dye.
        Customize.previewDye = dye == null || wornDyeable() > 0 ? null : dye.id;
        drawSet(g, mx, my, now);
        g.nextStratum();
        // The library.
        int head = dyeTop();
        Draw.rect(g, sx + 8, head - 1, sw - 16, 1, Theme.hair());
        Draw.text(g, font, "Dyes", sx + 10, head + 10, Theme.text());
        Draw.text(g, font, String.valueOf(shownDyes().size()), sx + 16 + font.width("Dyes"), head + 10, Theme.dim());
        for (int i = 0; i < DYE_SOURCES.length; i++) {
            if (count(DYE_SOURCES[i]) == 0) continue;
            int x = dyeFilterX(i), y = head + 28, w = dyeFilterW(i);
            boolean ticked = DYE_FILTERS.contains(DYE_SOURCES[i]);
            boolean fhot = over(x, y, w, 16, mx, my);
            Draw.roundedRect(g, x, y, w, 16, 8, ticked ? Draw.alpha(Theme.accent(), .2f) : fhot ? Theme.hover() : Theme.surface());
            Draw.roundedRect(g, x + 5, y + 4, 8, 8, 2, ticked ? Theme.accent() : Theme.input());
            if (!ticked) Draw.roundedRing(g, x + 5, y + 4, 8, 8, 2, Theme.line());
            Draw.text(g, font, DYE_SOURCES[i], x + 17, y + 4, ticked ? Theme.text() : Theme.muted());
            Draw.text(g, font, String.valueOf(count(DYE_SOURCES[i])), x + 17 + font.width(DYE_SOURCES[i]) + 6, y + 4, Theme.dim());
        }
        button(g, "newDye", "+ New", newX(), head + 6, 46, 16, true, mx, my);
        listScroll = Math.max(0, Math.min(listScroll, maxListScroll()));
        float scroll = anim("listScroll").glide(listScroll, 180);
        int top = head + LIST_TOP, bottom = top + dyeListH();
        g.enableScissor(sx + 2, top, sx + sw - 2, bottom);
        try {
            List<Dyes.Dye> all = shownDyes();
            for (int i = 0; i < all.size(); i++) {
                Dyes.Dye d = all.get(i);
                int y = Math.round(top + i * ROW_H - scroll);
                if (y + ROW_H < top || y > bottom) continue;
                boolean hot = over(sx + 6, y, sw - 12, ROW_H - 2, mx, my) && my >= top && my < bottom;
                float t = anim("row" + d.id).to(d == dye ? 1 : hot ? .5f : 0, Theme.EASE_FAST);
                if (t > .01f) Draw.roundedRect(g, sx + 6, y, sw - 12, ROW_H - 2, 6,
                        d == dye ? Draw.alpha(Theme.accent(), .18f) : Draw.alpha(Theme.text(), .06f * t * 2));
                flowSwatch(g, d.flow, sx + 12, y + 4, 30, 14, now);
                int uses = Customize.uses(d.id);
                String count = uses == 0 ? d.official ? d.source() : "" : uses == 1 ? "1 item" : uses + " items";
                // Your own dyes get a delete cross on hover, in place of the count.
                if (hot && !d.official) {
                    boolean onX = over(sx + sw - 26, y + 3, 16, 16, mx, my);
                    Draw.roundedRect(g, sx + sw - 26, y + 3, 16, 16, 4, onX ? Draw.alpha(Theme.neg(), .3f) : Draw.alpha(Theme.text(), .06f));
                    Draw.textCentered(g, font, "×", sx + sw - 18, y + 7, onX ? Theme.neg() : Theme.muted());
                    count = "";
                }
                int cw = count.isEmpty() ? 0 : font.width(count) + 8;
                Draw.text(g, font, Draw.fit(font, d.name, sw - 64 - cw), sx + 50, y + 7, d == dye ? Theme.text() : Draw.lerp(Theme.muted(), Theme.text(), t));
                if (!count.isEmpty()) Draw.textRight(g, font, count, sx + sw - 14, y + 7, Theme.dim());
                g.nextStratum();
            }
        } finally {
            g.disableScissor();
        }
        if (maxListScroll() > 0) Draw.scrollbar(g, sx + sw - 6, top, dyeListH(), maxListScroll(), scroll, 0);
        if (shownDyes().isEmpty()) Draw.textCentered(g, font, "No dyes yet. Make one with + New.", sx + sw / 2, top + 20, Theme.dim());

        g.nextStratum();
        if (dye == null) {
            card(g, rx, ry, rw, rh, Theme.RADIUS);
            Draw.textCentered(g, font, "Pick a dye on the left, or make a new one.", rx + rw / 2, ry + rh / 2 - 4, Theme.dim());
            return;
        }
        Flow f = dye.flow;

        // Head: a leather piece wearing the dye as you edit it, the name, and the actions.
        section(g, rx, ry, rw, DYE_HEAD_H, "");
        ItemStack preview = new ItemStack(slot != null && dyeable() ? Customize.asLeather(item).getItem() : Items.LEATHER_CHESTPLATE);
        preview.set(DataComponents.DYED_COLOR, new DyedItemColor(f.at(now, .57f) & 0xFFFFFF));
        Customize.bypass = true;
        try {
            g.pose().pushMatrix();
            g.pose().translate(rx + 10, ry + 5);
            g.pose().scale(2f, 2f);
            g.item(preview, 0, 0);
            g.pose().popMatrix();
        } finally {
            Customize.bypass = comparing;
        }
        int nx = rx + 50, bw = 64;
        int nw = rw - 50 - 10 - (bw + 4) * 2;
        if (dye.official) {
            // Dragsim's own dye: shown as it is in game, copied to be changed.
            Draw.text(g, font, dye.name, nx + 2, ry + 13, Theme.text());
            Draw.text(g, font, "Dragsim dye", nx + 2, ry + 25, Theme.dim());
            button(g, "dup", "Make a copy to edit", rx + rw - 10 - 130, ry + 12, 130, 18, true, mx, my);
        } else {
            dyeName.draw(g, font, nx, ry + 12, nw, 18, "Name", mx, my);
            button(g, "dup", "Duplicate", rx + rw - 10 - bw * 2 - 4, ry + 12, bw, 18, true, mx, my);
            dangerButton(g, "del", "Delete", rx + rw - 10 - bw, ry + 12, bw, 18, mx, my);
        }

        // Colours: the picker edits the selected stop; the bar below holds them all.
        int y = coloursY();
        g.nextStratum();
        section(g, rx, y, rw, coloursH(), "Colours");
        Draw.textRight(g, font, f.stops.size() == 1 ? "Click the bar to add a colour" : "Drag to move, right-click to remove",
                rx + rw - 10, y + 9, Theme.dim());
        picker.at(pickerX(), pickerY());
        picker.draw(g, font, mx, my, 1);
        if (sideW() >= 46) drawMotion(g, f, sideX(), sideW(), mx, my);
        g.nextStratum();
        drawStrip(g, f, mx, my);
        if (dye.official) {
            g.nextStratum();
            Draw.roundedRect(g, rx + 4, pickerY() - 4, rw - 8, stripFootY() - pickerY() + 22, 6, Draw.alpha(Theme.bg(), .55f));
        }

        // Use: put it on the item you opened this with.
        if (hasItem) {
            y = useY();
            g.nextStratum();
            section(g, rx, y, rw, USE_H, "Use on this item");
            Customize.Style st = Customize.style(item);
            boolean onLeather = st != null && dye.id.equals(st.dyeId), onGlint = st != null && dye.id.equals(st.glintId);
            int ux = rx + rw - 10 - 70;
            toggleButton(g, "useGlint", "Glint", ux, y + 8, 70, 18, onGlint, true, mx, my);
            toggleButton(g, "useLeather", "Leather", ux - 74, y + 8, 70, 18, onLeather, dyeable(), mx, my);
        }
    }

    private final ItemStack[] previewSet = {
            Customize.previewPiece(Items.LEATHER_HELMET), Customize.previewPiece(Items.LEATHER_CHESTPLATE),
            Customize.previewPiece(Items.LEATHER_LEGGINGS), Customize.previewPiece(Items.LEATHER_BOOTS)};

    /**
     * You, in a full leather set wearing the open dye, turning toward the mouse. A dye is
     * mostly worn as a set, and how it flows up the body only shows on one.
     */
    private void drawSet(GuiGraphicsExtractor g, int mx, int my, long now) {
        if (minecraft.player == null) return;
        boolean named = tab == Tab.NAME;
        // On Name the figure sits lower, under its nametag.
        int top = sy + (named ? 30 : 6), bottom = sy + SET_H - 4;
        // The floor glow, in the dye's colour (or the nick's).
        if (named || dye != null) {
            int c = named ? Nick.colour(0, 1, now) : dye.flow.at(now, .5f);
            Draw.roundedRect(g, sx + sw / 2 - 34, bottom - 8, 68, 6, 3, Draw.alpha(c, .35f));
        }
        EntityRenderState made = minecraft.getEntityRenderDispatcher().getRenderer(minecraft.player)
                .createRenderState(minecraft.player, 1f);
        if (made instanceof HumanoidRenderState state) {
            state.shadowPieces.clear();
            state.outlineColor = 0;
            state.nameTag = null;
            state.lightCoords = 0xF000F0;
            // A head you wear (most Dragsim helmets are heads) stays on: the head layer draws it
            // from what the player has on, so a leather cap here went on inside it.
            if (!named && wornDyeable() == 0) {
                if (state.wornHeadType == null) state.headEquipment = previewSet[0];
                state.chestEquipment = previewSet[1];
                state.legsEquipment = previewSet[2];
                state.feetEquipment = previewSet[3];
            }
            boolean hot = over(sx, sy, sw, SET_H, mx, my);
            float turn = hot ? (sx + sw / 2f - mx) / (sw / 2f) * 70f : (float) Math.sin(now / 1600.0) * 30f;
            float yaw = anim("setTurn").to(turn, 6f);
            state.bodyRot = 180f + yaw;
            state.yRot = yaw * .3f;
            state.xRot = 0;
            state.boundingBoxWidth /= state.scale;
            state.boundingBoxHeight /= state.scale;
            state.scale = 1f;
            float size = (bottom - top) / 2.15f;
            g.entity(state, size, new Vector3f(0, state.boundingBoxHeight / 2f + .04f, 0),
                    new Quaternionf().rotateZ((float) Math.PI), new Quaternionf(), sx + 2, top, sx + sw - 2, bottom);
        }
        g.nextStratum();
        if (!named && dye != null && over(sx, sy, sw, SET_H - 26, mx, my))
            Draw.text(g, font, dye.official ? "Copy this dye to pick colours" : "Click to pick a colour", sx + 10, sy + SET_H - 20, Theme.muted());
    }

    private static final EquipmentSlot[] ARMOUR = {EquipmentSlot.HEAD, EquipmentSlot.CHEST, EquipmentSlot.LEGS, EquipmentSlot.FEET};

    /** How many of the pieces you have on can take a dye. */
    private int wornDyeable() {
        if (minecraft.player == null) return 0;
        int n = 0;
        for (EquipmentSlot e : ARMOUR) if (Customize.dyeableAsStyled(minecraft.player.getItemBySlot(e))) n++;
        return n;
    }

    /** The dye on every dyeable piece you are wearing, saved straight away. */
    private void wear(Dyes.Dye d) {
        if (minecraft.player == null) return;
        int n = 0;
        for (EquipmentSlot e : ARMOUR) {
            ItemStack worn = minecraft.player.getItemBySlot(e);
            if (!Customize.dyeableAsStyled(worn)) continue;
            Customize.Style st = Customize.edit(worn);
            st.dye = null;
            st.dyeId = d.id;
            n++;
        }
        if (n == 0) return;
        Customize.changed();
        Customize.save();
        note(d.name + (n == 1 ? " on 1 piece" : " on " + n + " pieces"));
    }

    private void deleteDye(Dyes.Dye d) {
        int uses = Customize.uses(d.id);
        com.endsight.ui.ControlSheet.confirm("Delete dye", d.name + " will be removed from " + uses
                + (uses == 1 ? " item." : " items."), "Delete", () -> removeDye(d));
    }

    private void removeDye(Dyes.Dye d) {
        int at = shownDyes().indexOf(d);
        String gone = d.name;
        Dyes.remove(d);
        if (d == dye) {
            List<Dyes.Dye> all = shownDyes();
            select(all.isEmpty() ? null : all.get(Math.min(at, all.size() - 1)));
        }
        note(gone + " deleted");
    }

    /**
     * The eyedropper: the colour of the pixel under the mouse, as drawn, added to the open
     * dye after the selected stop. It reads the last finished frame back from the GPU, so it
     * picks exactly what you see, shading included, from your helmet or anything else in
     * the preview. The read finishes a frame or so later, so the mouse spot is kept now.
     */
    private void pickFromScreen() {
        if (dye.official) {
            note("Make a copy of this dye to add colours");
            return;
        }
        if (dye.flow.stops.size() >= Flow.MAX_STOPS) {
            note("A dye holds " + Flow.MAX_STOPS + " colours");
            return;
        }
        var window = minecraft.getWindow();
        int fx = (int) (minecraft.mouseHandler.xpos() * window.getWidth() / Math.max(1, window.getScreenWidth()));
        int fy = (int) (minecraft.mouseHandler.ypos() * window.getHeight() / Math.max(1, window.getScreenHeight()));
        Dyes.Dye target = dye;
        net.minecraft.client.Screenshot.takeScreenshot(minecraft.getMainRenderTarget(), image -> {
            try (image) {
                if (fx < 0 || fy < 0 || fx >= image.getWidth() || fy >= image.getHeight()) return;
                int c = 0xFF000000 | (image.getPixel(fx, fy) & 0xFFFFFF);
                minecraft.execute(() -> {
                    if (dye != target) return;
                    int at = Math.min(stop + 1, target.flow.stops.size());
                    target.flow.stops.add(at, c);
                    stop = at;
                    Customize.changed();
                    bindPicker();
                    note("Added " + Setting.Color.hex(c));
                });
            }
        });
    }

    /** Loop or bounce, speed, and for armour which way the colours run up the set. */
    private void drawMotion(GuiGraphicsExtractor g, Flow f, int x, int w, int mx, int my) {
        int y = pickerY();
        if (f.stops.size() < 2) {
            Draw.text(g, font, "One colour", x, y, Theme.muted());
            for (String line : Draw.wrap(font, "Add a second on the bar below to make it move.", w, 4)) {
                y += 11;
                Draw.text(g, font, line, x, y + 2, Theme.dim());
            }
            return;
        }
        segmented(g, "bounce", x, y, w, 14, new String[]{"Loop", "Bounce"}, f.bounce ? 1 : 0, 0b11, mx, my);
        Draw.text(g, font, "Speed", x, y + 18, Theme.dim());
        Draw.textRight(g, font, f.seconds <= 0 ? "Still" : String.format(Locale.ROOT, "%.1fs", f.seconds), x + w, y + 18, Theme.muted());
        float t = draggingSpeed ? speedT(f) : anim("speed").glide(speedT(f), 180);
        if (draggingSpeed) anim("speed").set(t);
        float hot = anim("speedHot").to(draggingSpeed || over(x - 3, y + 26, w + 6, 13, mx, my) ? 1 : 0, Theme.EASE_FAST);
        int kx = x + Math.round(t * (w - 8));
        Draw.roundedRect(g, x, y + 30, w, 4, 2, Theme.input());
        if (kx > x) Draw.roundedRect(g, x, y + 30, kx - x + 4, 4, 2, Theme.accent());
        int grow = Math.round(hot);
        Draw.roundedRect(g, kx - grow, y + 28 - grow, 8 + grow * 2, 8 + grow * 2, 4 + grow, Theme.text());
        if (tab == Tab.NAME) return;
        Draw.text(g, font, "On armour", x, y + 46, Theme.dim());
        Draw.textRight(g, font, f.spread == 0 ? "Same" : f.spread > 0 ? "Rises" : "Falls", x + w, y + 46, Theme.muted());
        segmented(g, "spread", x, y + 57, w, 14, new String[]{"Same", "Up", "Down"}, f.spread == 0 ? 0 : f.spread > 0 ? 1 : 2, 0b111, mx, my);
    }

    /** 0 is still; the rest runs from a slow 20 s to 1 s, by ratio so both ends are usable. */
    private static float speedT(Flow f) {
        if (f.seconds <= 0) return 0;
        return .08f + .92f * (1f - (float) (Math.log(f.seconds) / Math.log(Flow.MAX_SECONDS)));
    }

    private void dragSpeed(int mx) {
        Flow f = editing();
        if (f == null) return;
        float t = Math.max(0, Math.min(1, (mx - sideX() - 4) / (float) Math.max(1, sideW() - 8)));
        f.seconds = t < .05f ? 0 : (float) Math.pow(Flow.MAX_SECONDS, 1 - Math.max(0, (t - .08f) / .92f));
        f.seconds = Math.round(f.seconds * 10) / 10f;
        Customize.changed();
    }

    /** The run of colours with a handle on each stop, then copy and paste. */
    private void drawStrip(GuiGraphicsExtractor g, Flow f, int mx, int my) {
        int x = stripX(), w = stripW(), y = stripY();
        Draw.roundedRect(g, x - 3, y - 1, w + 6, STRIP_H + 2, 5, Theme.input());
        for (int i = 0; i < w; i += 2) {
            float t = i / (float) w;
            Draw.rect(g, x + i, y + 1, Math.min(2, w - i), STRIP_H - 2, f.bounce ? f.open(t) : f.cycle(t));
        }
        g.nextStratum();
        if (f.moving()) {
            double u = System.currentTimeMillis() / (f.seconds * 1000.0);
            float at = (float) (u - Math.floor(u));
            if (f.bounce) at = at < .5f ? at * 2 : 2 - at * 2;
            int hx = x + Math.round(at * (w - 1));
            Draw.rect(g, hx - 1, y + 1, 3, STRIP_H - 2, Draw.alpha(0xFF000000, .35f));
            Draw.rect(g, hx, y + 1, 1, STRIP_H - 2, 0xFFFFFFFF);
        }
        g.nextStratum();
        int hovered = stopAt(f, mx, my);
        for (int i = 0; i < f.stops.size(); i++) {
            float at = i == dragStop ? Math.max(x, Math.min(x + w, mx)) : stopX(f, i);
            Anim a = anim("stop" + i);
            if (i == dragStop || a.value() == 0) a.set(at);
            int hx = Math.round(a.glide(at, 180));
            boolean on = i == stop;
            float t = anim("stopHot" + i).to(on ? 1 : hovered == i ? .6f : 0, Theme.EASE_FAST);
            int grow = Math.round(t);
            Draw.roundedRect(g, hx - 4 - grow, y - 2 - grow, 9 + grow * 2, STRIP_H + 4 + grow * 2, 4, 0xFF111111);
            Draw.roundedRect(g, hx - 3 - grow, y - 1 - grow, 7 + grow * 2, STRIP_H + 2 + grow * 2, 3, on ? 0xFFFFFFFF : 0xFFB8B8B8);
            Draw.roundedRect(g, hx - 2 - grow, y - grow, 5 + grow * 2, STRIP_H + grow * 2, 2, f.stops.get(i));
        }
        g.nextStratum();
        int cy = stripFootY();
        Draw.text(g, font, f.stops.size() + (f.stops.size() == 1 ? " colour" : " colours"), rx + 14, cy + 3, Theme.dim());
        button(g, "paste", "Paste", pasteX(), cy - 1, PASTE_W, 15, true, mx, my);
        button(g, "copy", "Copy", pasteX() - 4 - PASTE_W, cy - 1, PASTE_W, 15, true, mx, my);
    }

    private static final int PASTE_W = 40;
    private int pasteX() { return rx + rw - 10 - PASTE_W; }

    /** The stop under the mouse, the nearest when handles crowd together. */
    private int stopAt(Flow f, int mx, int my) {
        if (my < stripY() - 3 || my >= stripY() + STRIP_H + 3) return -1;
        int best = -1, near = 6;
        for (int i = 0; i < f.stops.size(); i++) {
            int d = Math.abs(stopX(f, i) - mx);
            if (d < near) { near = d; best = i; }
        }
        return best;
    }

    private void removeStop(int i) {
        Flow f = editing();
        if (f == null || f.stops.size() < 2) return;
        f.stops.remove(i);
        if (stop >= i && stop > 0) stop--;
        Customize.changed();
        bindPicker();
    }

    private void moveStop(int mx) {
        Flow f = editing();
        if (f == null || dragStop < 0 || dragStop >= f.stops.size()) return;
        while (dragStop > 0 && mx < (stopX(f, dragStop - 1) + stopX(f, dragStop)) / 2) swapStop(f, dragStop - 1);
        while (dragStop < f.stops.size() - 1 && mx > (stopX(f, dragStop + 1) + stopX(f, dragStop)) / 2) swapStop(f, dragStop + 1);
    }

    private void swapStop(Flow f, int to) {
        java.util.Collections.swap(f.stops, dragStop, to);
        anim("stop" + dragStop).set(stopX(f, to));
        dragStop = to;
        stop = to;
        Customize.changed();
        bindPicker();
    }

    private void paste() {
        Flow f = editing();
        if (f == null || tab != Tab.NAME && dye.official) return;
        List<Integer> in = Flow.parse(minecraft.keyboardHandler.getClipboard());
        if (in.isEmpty()) {
            note("No hex codes copied");
            return;
        }
        f.stops.clear();
        f.stops.addAll(in);
        stop = 0;
        Customize.changed();
        bindPicker();
        note(in.size() + (in.size() == 1 ? " colour pasted" : " colours pasted"));
    }

    private boolean clickDyesTab(int mx, int my, int button) {
        if (dye != null && button == 0 && over(sx, sy, sw, SET_H - 26, mx, my)) {
            pickFromScreen();
            return true;
        }
        if (over(newX(), dyeTop() + 6, 46, 16, mx, my)) {
            Flow f = dye != null ? Flow.of(6f, true, dye.flow.stops.get(0) & 0xFFFFFF) : Flow.of(6f, true, 0x5599FF);
            Dyes.Dye d = Dyes.add(Dyes.freeName("Dye"), f);
            select(d);
            listScroll = maxListScroll() + ROW_H;
            dyeName.focused = true;
            dyeName.clickAt(font, 0, 10_000);
            return true;
        }
        for (int k = 0; k < DYE_SOURCES.length; k++) {
            if (count(DYE_SOURCES[k]) == 0 || !over(dyeFilterX(k), dyeTop() + 28, dyeFilterW(k), 16, mx, my)) continue;
            if (!DYE_FILTERS.remove(DYE_SOURCES[k])) DYE_FILTERS.add(DYE_SOURCES[k]);
            listScroll = 0;
            return true;
        }
        int top = dyeTop() + LIST_TOP;
        if (over(sx + 6, top, sw - 12, dyeListH(), mx, my)) {
            int i = (int) Math.floor((my - top + anim("listScroll").value()) / ROW_H);
            if (i < 0 || i >= shownDyes().size()) return true;
            Dyes.Dye d = shownDyes().get(i);
            if (!d.official && mx >= sx + sw - 26 && mx < sx + sw - 10) {
                deleteDye(d);
                return true;
            }
            select(d);
            // The library changes the preview immediately. Wearing a full set is a separate decision.
            if (minecraft.player != null) {
                int pieces = 0;
                for (EquipmentSlot slot : ARMOUR)
                    if (Customize.dyeableAsStyled(minecraft.player.getItemBySlot(slot))) pieces++;
                if (pieces > 0) com.endsight.ui.ControlSheet.confirm("Apply dye to worn armour",
                        d.name + " will change " + pieces + (pieces == 1 ? " piece." : " pieces."), "Apply", () -> wear(d));
            }
            return true;
        }
        if (dye == null) return false;
        Flow f = dye.flow;
        int bw = 64;
        if (dye.official) {
            if (over(rx + rw - 10 - 130, ry + 12, 130, 18, mx, my)) {
                Dyes.Dye copy = Dyes.duplicate(dye);
                copy.name = Dyes.freeName(dye.name);
                select(copy);
                note("Copied, now yours to edit");
                return true;
            }
            return clickUse(mx, my);
        }
        if (over(rx + 50, ry + 12, rw - 50 - 10 - (bw + 4) * 2, 18, mx, my)) {
            dyeName.clickAt(font, rx + 50, mx);
            return true;
        }
        if (over(rx + rw - 10 - bw * 2 - 4, ry + 12, bw, 18, mx, my)) {
            select(Dyes.duplicate(dye));
            note("Duplicated");
            return true;
        }
        if (over(rx + rw - 10 - bw, ry + 12, bw, 18, mx, my)) {
            deleteDye(dye);
            return true;
        }
        if (button == 1) return clickColours(f, mx, my, button);
        return clickColours(f, mx, my, button) || clickUse(mx, my);
    }

    /** The picker, the motion controls and the bar, shared by Dyes and Name. */
    private boolean clickColours(Flow f, int mx, int my, int button) {
        if (button == 1) {
            int i = stopAt(f, mx, my);
            if (i >= 0) removeStop(i);
            return i >= 0;
        }
        // motion
        int x = sideX(), w = sideW(), y = pickerY();
        if (w >= 46 && f.stops.size() > 1) {
            int b = segmentAt(x, y, w, 14, 2, mx, my);
            if (b >= 0) { f.bounce = b == 1; Customize.changed(); return true; }
            if (over(x - 3, y + 26, w + 6, 13, mx, my)) { draggingSpeed = true; dragSpeed(mx); return true; }
            int d = tab == Tab.NAME ? -1 : segmentAt(x, y + 57, w, 14, 3, mx, my);
            if (d >= 0) {
                f.spread = d == 2 ? -1 : d;
                Customize.changed();
                return true;
            }
        }
        picker.at(pickerX(), pickerY());
        if (picker.click(mx, my)) {
            draggingPicker = picker.dragging();
            return true;
        }
        // strip
        int i = stopAt(f, mx, my);
        if (i >= 0) {
            stop = i;
            dragStop = i;
            bindPicker();
            return true;
        }
        if (over(stripX(), stripY() - 2, stripW(), STRIP_H + 4, mx, my)) {
            if (f.stops.size() >= Flow.MAX_STOPS) return true;
            float t = (mx - stripX()) / (float) stripW();
            int c = f.bounce ? f.open(t) : f.cycle(t);
            // A second colour on a plain dye would be the same colour twice; start it
            // somewhere else on the wheel so the dye visibly starts moving.
            if (f.stops.size() == 1) {
                float[] h = Picker.hsv(c);
                c = 0xFF000000 | Mth.hsvToRgb((h[0] + .14f) % 1f, Math.max(.45f, h[1]), Math.max(.75f, h[2]));
            }
            int at = 0;
            while (at < f.stops.size() && stopX(f, at) < mx) at++;
            if (f.stops.size() == 1) at = mx < stopX(f, 0) ? 0 : 1;
            f.stops.add(at, c);
            stop = at;
            Customize.changed();
            bindPicker();
            return true;
        }
        int cy = stripFootY();
        if (over(pasteX(), cy - 1, PASTE_W, 15, mx, my)) { paste(); return true; }
        if (over(pasteX() - 4 - PASTE_W, cy - 1, PASTE_W, 15, mx, my)) {
            minecraft.keyboardHandler.setClipboard(f.text());
            note("Copied");
            return true;
        }
        return false;
    }

    /** "Use on this item": the open dye on the leather or the glint, a second click takes it off. */
    private boolean clickUse(int mx, int my) {
        if (hasItem) {
            int uy = useY() + 8, ux = rx + rw - 10 - 70;
            int was = colourTarget;
            if (over(ux, uy, 70, 18, mx, my)) {
                colourTarget = 1;
                Customize.Style st = Customize.style(item);
                setColour(null, st != null && dye.id.equals(st.glintId) ? null : dye.id);
                colourTarget = was;
                return true;
            }
            if (dyeable() && over(ux - 74, uy, 70, 18, mx, my)) {
                colourTarget = 0;
                Customize.Style st = Customize.style(item);
                setColour(null, st != null && dye.id.equals(st.dyeId) ? null : dye.id);
                colourTarget = was;
                return true;
            }
        }
        return false;
    }

    // ── name tab ─────────────────────────────────────────────────────────────

    private static final int NICK_ON_W = 54, STYLE_W = 20, KEEP_W = 76, SWATCH_H = 14, CHIP_PITCH = 20, SAVE_W = 44;
    private static final String[] STYLE_LABELS = {"B", "I", "U", "S"};

    private int nickFieldW() { return rw - 44 - 10 - NICK_ON_W - 6; }
    private int savedTop() { return sy + SET_H + 86; }
    private int chipW() { return (sw - 20 - 6 * 3) / 4; }
    private int savedFit() { return Math.max(0, (sy + sh - 18 - savedTop()) / CHIP_PITCH) * 4; }
    private int savedHeadY() { return sy + SET_H + 66; }
    private int tagY() { return useY() + USE_H + GAP; }

    /**
     * Colours you saved, newest first, as many as fit under the preview. Your own rather
     * than a fixed list: the fixed one read as "pick one of ours" and he wanted his own.
     */
    private List<Flow> savedShown() {
        List<Flow> all = new ArrayList<>(Nick.SAVED);
        java.util.Collections.reverse(all);
        return all.subList(0, Math.min(all.size(), savedFit()));
    }

    /** Your name as the server sends it in tab (rank and all), which the font then swaps. */
    private Component tabName() {
        var connection = minecraft.getConnection();
        if (connection != null && minecraft.player != null) {
            var info = connection.getPlayerInfo(minecraft.player.getUUID());
            if (info != null && info.getTabListDisplayName() != null) return info.getTabListDisplayName();
        }
        return Component.literal(Nick.me());
    }

    private static boolean[] styles() {
        return new boolean[]{Nick.bold, Nick.italic, Nick.underline, Nick.strike};
    }

    private void drawNameTab(GuiGraphicsExtractor g, int mx, int my) {
        long now = System.currentTimeMillis();
        card(g, sx, sy, sw, sh, Theme.RADIUS);
        // The preview shows the nick even while it is switched off: you are making it.
        Nick.force = true;
        try {
            drawSet(g, mx, my, now);
            g.nextStratum();
            String me = Nick.me();
            int tw = font.width(me), cx = sx + sw / 2;
            Draw.roundedRect(g, cx - tw / 2 - 4, sy + 11, tw + 8, 13, 3, 0x55000000);
            g.text(font, me, cx - tw / 2, sy + 14, 0xFFFFFFFF, false);

            int y = sy + SET_H;
            g.nextStratum();
            Draw.rect(g, sx + 8, y - 1, sw - 16, 1, Theme.hair());
            Draw.text(g, font, "Preview", sx + 10, y + 10, Theme.text());
            if (!Nick.on()) Draw.textRight(g, font, "Off", sx + sw - 12, y + 10, Theme.dim());
            // As a chat line and as a tab row, on the backgrounds the game gives them.
            Draw.rect(g, sx + 8, y + 26, sw - 16, 13, 0x66000000);
            g.text(font, Component.empty().append(tabName()).append(Component.literal(": gg").withStyle(ChatFormatting.WHITE)),
                    sx + 11, y + 29, 0xFFFFFFFF, true);
            Draw.rect(g, sx + 8, y + 42, sw - 16, 11, 0x22FFFFFF);
            if (minecraft.player != null)
                net.minecraft.client.gui.components.PlayerFaceExtractor.extractRenderState(g, minecraft.player.getSkin(), sx + 10, y + 43, 9);
            g.text(font, tabName(), sx + 21, y + 44, 0xFFFFFFFF, true);
        } finally {
            Nick.force = false;
        }

        g.nextStratum();
        Draw.text(g, font, "Saved", sx + 10, savedHeadY() + 4, Theme.text());
        button(g, "nickSave", "Save", sx + sw - 10 - SAVE_W, savedHeadY(), SAVE_W, 16, true, mx, my);
        List<Flow> saved = savedShown();
        if (saved.isEmpty())
            Draw.text(g, font, "Save colours you make to use them again", sx + 10, savedTop() + 3, Theme.dim());
        for (int i = 0; i < saved.size(); i++) {
            int x = sx + 10 + (i % 4) * (chipW() + 6), cy = savedTop() + (i / 4) * CHIP_PITCH;
            boolean hot = over(x, cy, chipW(), SWATCH_H, mx, my);
            float t = anim("chip" + i).to(hot ? 1 : 0, Theme.EASE_FAST);
            if (t > .01f) Draw.roundedRect(g, x - 2, cy - 2, chipW() + 4, SWATCH_H + 4, 5, Draw.alpha(Theme.text(), .10f * t));
            flowSwatch(g, saved.get(i), x, cy, chipW(), SWATCH_H, now);
            g.nextStratum();
        }
        if (!saved.isEmpty())
            Draw.text(g, font, "Click to use, right-click to remove", sx + 10, sy + sh - 14, Theme.dim());

        // Head: your face, the nick, and the switch.
        section(g, rx, ry, rw, DYE_HEAD_H, "");
        if (minecraft.player != null)
            net.minecraft.client.gui.components.PlayerFaceExtractor.extractRenderState(g, minecraft.player.getSkin(), rx + 10, ry + 9, 24);
        // The field shows what you typed, even when that holds your own name.
        Nick.bypass = true;
        try {
            nickField.draw(g, font, rx + 44, ry + 12, nickFieldW(), 18, "Type a nickname", mx, my);
        } finally {
            Nick.bypass = false;
        }
        toggleButton(g, "nickOn", Nick.on() ? "On" : "Off", rx + rw - 10 - NICK_ON_W, ry + 12, NICK_ON_W, 18, Nick.on(), true, mx, my);

        Flow f = Nick.flow();
        int y = coloursY();
        g.nextStratum();
        section(g, rx, y, rw, coloursH(), "Colours");
        Draw.textRight(g, font, f.stops.size() == 1 ? "Click the bar to add a colour" : "Drag to move, right-click to remove",
                rx + rw - 10, y + 9, Theme.dim());
        picker.at(pickerX(), pickerY());
        picker.draw(g, font, mx, my, 1);
        if (sideW() >= 46) drawMotion(g, f, sideX(), sideW(), mx, my);
        g.nextStratum();
        drawStrip(g, f, mx, my);
        if (Nick.keepColour) {
            g.nextStratum();
            Draw.roundedRect(g, rx + 4, pickerY() - 4, rw - 8, stripFootY() - pickerY() + 22, 6, Draw.alpha(Theme.bg(), .7f));
            Draw.textCentered(g, font, "Using your rank's colour", rx + rw / 2, pickerY() + Picker.H / 2 - 4, Theme.muted());
        }

        y = useY();
        g.nextStratum();
        section(g, rx, y, rw, USE_H, "Style");
        boolean[] on = styles();
        int bx = rx + rw - 10 - STYLE_LABELS.length * (STYLE_W + 4) + 4;
        for (int i = 0; i < STYLE_LABELS.length; i++)
            toggleButton(g, "nickStyle" + i, STYLE_LABELS[i], bx + i * (STYLE_W + 4), y + 8, STYLE_W, 18, on[i], true, mx, my);
        toggleButton(g, "nickKeep", "Rank colour", bx - 8 - KEEP_W, y + 8, KEEP_W, 18, Nick.keepColour, true, mx, my);

        y = tagY();
        g.nextStratum();
        section(g, rx, y, rw, USE_H, "Your nametag in F5");
        toggleButton(g, "nickTag", Nick.selfTag ? "On" : "Off", rx + rw - 10 - NICK_ON_W, y + 8, NICK_ON_W, 18, Nick.selfTag, true, mx, my);
    }

    private boolean clickNameTab(int mx, int my, int button) {
        if (button == 0 && over(sx + sw - 10 - SAVE_W, savedHeadY(), SAVE_W, 16, mx, my)) {
            note(Nick.saveColours() ? "Saved" : "Already saved");
            return true;
        }
        List<Flow> saved = savedShown();
        for (int i = 0; i < saved.size(); i++) {
            int x = sx + 10 + (i % 4) * (chipW() + 6), cy = savedTop() + (i / 4) * CHIP_PITCH;
            if (!over(x, cy, chipW(), SWATCH_H, mx, my)) continue;
            if (button == 1) {
                Nick.SAVED.remove(saved.get(i));
                Nick.save();
                note("Removed");
                return true;
            }
            if (button != 0) return false;
            Nick.flow().load(saved.get(i));
            Nick.keepColour = false;
            stop = 0;
            bindPicker();
            return true;
        }
        if (over(rx + rw - 10 - NICK_ON_W, tagY() + 8, NICK_ON_W, 18, mx, my)) {
            Nick.selfTag = !Nick.selfTag;
            return true;
        }
        if (over(rx + 44, ry + 12, nickFieldW(), 18, mx, my)) {
            Nick.bypass = true;
            try {
                nickField.clickAt(font, rx + 44, mx);
            } finally {
                Nick.bypass = false;
            }
            return true;
        }
        if (over(rx + rw - 10 - NICK_ON_W, ry + 12, NICK_ON_W, 18, mx, my)) {
            Nick.on(!Nick.on());
            if (Nick.on() && Nick.text().isEmpty()) {
                note("Type a nickname first");
                nickField.focused = true;
            }
            return true;
        }
        int y = useY() + 8;
        int bx = rx + rw - 10 - STYLE_LABELS.length * (STYLE_W + 4) + 4;
        for (int i = 0; i < STYLE_LABELS.length; i++) {
            if (!over(bx + i * (STYLE_W + 4), y, STYLE_W, 18, mx, my)) continue;
            switch (i) {
                case 0 -> Nick.bold = !Nick.bold;
                case 1 -> Nick.italic = !Nick.italic;
                case 2 -> Nick.underline = !Nick.underline;
                default -> Nick.strike = !Nick.strike;
            }
            return true;
        }
        if (over(bx - 8 - KEEP_W, y, KEEP_W, 18, mx, my)) {
            Nick.keepColour = !Nick.keepColour;
            return true;
        }
        return !Nick.keepColour && clickColours(Nick.flow(), mx, my, button);
    }

    /** The colours the picker and the bar edit: the nick on Name, the open dye on Dyes. */
    private Flow editing() {
        return tab == Tab.NAME ? Nick.flow() : dye == null ? null : dye.flow;
    }

    private void bindPicker() {
        Flow f = editing();
        if (f == null) {
            picker.bind(() -> 0xFFFFFFFF, v -> { });
            return;
        }
        stop = Math.max(0, Math.min(stop, f.stops.size() - 1));
        picker.bind(() -> f.stops.get(Math.min(stop, f.stops.size() - 1)), v -> {
            // A stop is one colour; the chroma chip means the whole rainbow here.
            if (v == Setting.Color.CHROMA) {
                f.load(Flow.PRESETS.get(Flow.PRESETS.size() - 1).flow());
                stop = 0;
                bindPicker();
            } else f.stops.set(Math.min(stop, f.stops.size() - 1), 0xFF000000 | v);
            Customize.changed();
        });
    }

    // ── shared pieces ────────────────────────────────────────────────────────

    /**
     * A card: a flat soft fill with no outline. The glass edge (Draw.glassInner's ring) was
     * dropped after a side-by-side: the cards read by tone alone.
     */
    private void card(GuiGraphicsExtractor g, int x, int y, int w, int h, int radius) {
        Draw.roundedRect(g, x, y, w, h, radius, Draw.alpha(Theme.text(), .05f));
    }

    private void section(GuiGraphicsExtractor g, int x, int y, int w, int h, String label) {
        card(g, x, y, w, h, Theme.RADIUS);
        if (!label.isEmpty()) Draw.text(g, font, label, x + 10, y + 9, Theme.text());
    }

    private void button(GuiGraphicsExtractor g, String key, String label, int x, int y, int w, int h, boolean on, int mx, int my) {
        float t = anim(key).to(on && over(x, y, w, h, mx, my) ? 1 : 0, Theme.EASE_FAST);
        Draw.roundedRect(g, x, y, w, h, 5, Draw.lerp(Theme.surface(), Theme.hover(), t));
        Draw.textCentered(g, font, label, x + w / 2, y + (h - 8) / 2, on ? Draw.lerp(Theme.muted(), Theme.text(), t) : Theme.dim());
    }

    private void dangerButton(GuiGraphicsExtractor g, String key, String label, int x, int y, int w, int h, int mx, int my) {
        float t = anim(key).to(over(x, y, w, h, mx, my) ? 1 : 0, Theme.EASE_FAST);
        Draw.roundedRect(g, x, y, w, h, 5, Draw.lerp(Theme.surface(), Draw.alpha(Theme.neg(), .25f), t));
        Draw.textCentered(g, font, label, x + w / 2, y + (h - 8) / 2, Draw.lerp(Theme.muted(), Theme.neg(), t));
    }

    /** A button that stays lit while what it stands for is on. */
    private void toggleButton(GuiGraphicsExtractor g, String key, String label, int x, int y, int w, int h,
                              boolean lit, boolean usable, int mx, int my) {
        float t = anim(key).to(lit ? 1 : usable && over(x, y, w, h, mx, my) ? .4f : 0, Theme.EASE_FAST);
        Draw.roundedRect(g, x, y, w, h, h / 2, Draw.lerp(Theme.surface(), Theme.accent(), t * (lit ? .9f : .3f)));
        Draw.textCentered(g, font, label, x + w / 2, y + (h - 8) / 2,
                !usable ? Draw.alpha(Theme.dim(), .5f) : lit ? Theme.bg() : Draw.lerp(Theme.muted(), Theme.text(), t));
    }

    /**
     * A row of options with one pill that slides to the chosen one. {@code enabled} is a
     * bit per option; a disabled one is dimmed and ignores clicks.
     */
    private void segmented(GuiGraphicsExtractor g, String key, int x, int y, int w, int h, String[] labels,
                           int selected, int enabled, int mx, int my) {
        int n = labels.length;
        Draw.roundedRect(g, x, y, w, h, h / 2, Theme.input());
        float seg = w / (float) n;
        float pill = anim(key + "Pill").glide(x + selected * seg, 180);
        Draw.roundedRect(g, Math.round(pill) + 2, y + 2, Math.round(seg) - 4, h - 4, (h - 4) / 2, Theme.raised());
        for (int i = 0; i < n; i++) {
            int sx0 = Math.round(x + i * seg);
            boolean on = (enabled & (1 << i)) != 0;
            boolean hot = on && over(sx0, y, Math.round(seg), h, mx, my);
            float t = anim(key + i).to(i == selected ? 1 : hot ? .5f : 0, Theme.EASE_FAST);
            int c = !on ? Draw.alpha(Theme.dim(), .5f) : Draw.lerp(Theme.muted(), Theme.text(), t);
            Draw.textCentered(g, font, labels[i], Math.round(sx0 + seg / 2), y + (h - 8) / 2, c);
        }
    }

    private int segmentAt(int x, int y, int w, int h, int n, int mx, int my) {
        if (!over(x, y, w, h, mx, my)) return -1;
        return Math.min(n - 1, (int) ((mx - x) / (w / (float) n)));
    }

    // ── footer ───────────────────────────────────────────────────────────────

    private static final String RESET = "Reset item", MATCH = "Match worn set";

    private boolean matches() { return slot != null && dyeable() && (tab == Tab.ITEM); }
    /** Reset belongs to the item tabs; the libraries have their own Delete. */
    private boolean resets() { return tab == Tab.ITEM || tab == Tab.SKINS; }
    private int matchX() { return px + EDGE + font.width(RESET) + 20 + 6; }

    private void drawFooter(GuiGraphicsExtractor g, int mx, int my) {
        int y = footerY();
        int rw0 = font.width(RESET) + 20;
        boolean can = hasItem && Customize.style(item) != null && resets();
        float r = anim("reset").to(can && over(px + EDGE, y, rw0, 20, mx, my) ? 1 : 0, Theme.EASE_FAST);
        if (resets()) {
            Draw.roundedRing(g, px + EDGE, y, rw0, 20, 10, Draw.lerp(Theme.line(), Theme.neg(), r));
            Draw.textCentered(g, font, RESET, px + EDGE + rw0 / 2, y + 6, can ? Draw.lerp(Theme.muted(), Theme.neg(), r) : Theme.dim());
        }
        if (matches()) {
            int w = font.width(MATCH) + 20;
            float t = anim("match").to(over(matchX(), y, w, 20, mx, my) ? 1 : 0, Theme.EASE_FAST);
            Draw.roundedRect(g, matchX(), y, w, 20, 10, Draw.alpha(Theme.accent(), .14f + .14f * t));
            Draw.textCentered(g, font, MATCH, matchX() + w / 2, y + 6, Theme.accent());
        }
        if (resets() && hasItem) {
            int x=px+pw-EDGE-150;
            new com.endsight.ui.Chrome(g,font).button(x,y+1,74,"Cancel item",over(x,y,74,20,mx,my));
        } else if (pw>440) Draw.textCentered(g,font,"Only you can see these changes",px+pw/2,y+6,Theme.dim());
        int dw = 70, dx = px + pw - EDGE - dw;
        float d = anim("done").to(over(dx, y, dw, 20, mx, my) ? 1 : 0, Theme.EASE_FAST);
        Draw.roundedRect(g, dx, y, dw, 20, 10, Draw.lerp(Theme.accent(), Draw.lerp(Theme.accent(), 0xFFFFFFFF, .18f), d));
        Draw.textCentered(g, font, "Done", dx + dw / 2, y + 6, Theme.bg());
    }

    /** Puts this piece's colours and glint on the rest of the armour you are wearing. */
    private void matchSet() {
        if (minecraft.player == null) return;
        Customize.Style from = Customize.style(item);
        int n = 0;
        for (EquipmentSlot e : new EquipmentSlot[]{EquipmentSlot.HEAD, EquipmentSlot.CHEST, EquipmentSlot.LEGS, EquipmentSlot.FEET}) {
            ItemStack worn = minecraft.player.getItemBySlot(e);
            if (worn.isEmpty() || Customize.slot(worn) == null || !Customize.dyeable(worn)
                    || Customize.key(worn).equals(Customize.key(item))) continue;
            Customize.Style to = Customize.edit(worn);
            to.dye = from == null ? null : from.dye;
            to.dyeId = from == null ? null : from.dyeId;
            to.glint = from == null ? Customize.Glint.DEFAULT : from.glint;
            to.glintColour = from == null ? null : from.glintColour;
            to.glintId = from == null ? null : from.glintId;
            n++;
        }
        Customize.changed();
        note(n == 0 ? "Nothing else to dye" : n == 1 ? "1 piece matched" : n + " pieces matched");
    }

    // ── input ────────────────────────────────────────────────────────────────

    @Override
    public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
        layout();
        int mx = (int) event.x(), my = (int) event.y();
        int button = event.button();
        if (button != 0 && button != 1) return super.mouseClicked(event, doubleClick);

        boolean wasTyping = nickField.focused || name.focused || hex.focused || dyeName.focused || lookSearch.focused || blockSearch.focused;
        name.focused = hex.focused = dyeName.focused = lookSearch.focused = blockSearch.focused = nickField.focused = false;
        picker.typing = picker.typing && picker.contains(mx, my);

        for (int i = 0; i < TABS.length; i++) {
            if (over(tabX(i), py + 8, tabW(i), 26, mx, my)) {
                if (usable(TABS[i])) tab(TABS[i]);
                return true;
            }
        }
        if (button == 0) {
            int fy = footerY();
            if (resets() && over(px + EDGE, fy, font.width(RESET) + 20, 20, mx, my)) {
                if (hasItem) {
                    Customize.Style st = Customize.style(item);
                    if (st != null && st.paint != null) { pendingDelete=st.paint; reloadOnClose=true; }
                    Customize.reset(item);
                    name.set("");
                    syncHex();
                    if (paint != null) { paint.img = paint.original.copy(); paint.refresh(); paint.dirty = false; }
                }
                return true;
            }
            if (matches() && over(matchX(), fy, font.width(MATCH) + 20, 20, mx, my)) { matchSet(); return true; }
            if (resets() && hasItem && over(px+pw-EDGE-150,fy,74,20,mx,my)) {
                pendingDelete=null;
                reloadOnClose=false;
                if (paint!=null) paint.dirty=false;
                restoreItem.run();
                onClose();
                return true;
            }
            if (over(px + pw - EDGE - 70, fy, 70, 20, mx, my)) { onClose(); return true; }
        }

        if (tab == Tab.BLOCKS) {
            if (clickBlocksTab(mx, my, button)) return true;
        } else if (tab == Tab.DYES) {
            if (clickDyesTab(mx, my, button)) return true;
        } else if (tab == Tab.NAME) {
            if (clickNameTab(mx, my, button)) return true;
        } else if (hasItem) {
            int view = slot == null ? -1 : segmentAt(sx + sw - 8 - 96, sy + 7, 96, 16, 2, mx, my);
            if (button == 0 && view >= 0) { onYou = view == 1; return true; }
            if (over(rx - 4, ry - 2, rw + 8, rh + 4, mx, my)
                    && (tab == Tab.SKINS ? clickSkinsTab(mx, my, button) : clickItemTab(mx, my, button))) return true;
            if (button == 0 && over(sx, sy, sw, sh, mx, my)) { comparing = true; return true; }
        }
        if (wasTyping) return true;
        return super.mouseClicked(event, doubleClick);
    }

    private void focusName() {
        // An empty field starts from the server's name with its colours as & codes, so a
        // recolour is an edit of what is there rather than retyping the whole name.
        if (name.text.isEmpty() && style().name == null) {
            name.set(originalName.isEmpty() ? "" : legacy(item.getHoverName()));
            style().name = name.text.isBlank() ? null : name.text;
            Customize.changed();
        }
        name.focused = true;
    }

    /** A component back to & codes, colours and formats only. */
    private static String legacy(Component c) {
        StringBuilder out = new StringBuilder();
        c.visit((style, text) -> {
            if (text.isEmpty()) return java.util.Optional.empty();
            if (style.getColor() != null) {
                ChatFormatting named = null;
                for (ChatFormatting f : ChatFormatting.values())
                    if (f.isColor() && f.getColor() != null && f.getColor() == style.getColor().getValue()) named = f;
                out.append(named != null ? "&" + named.getChar() : String.format("&#%06X", style.getColor().getValue()));
            }
            if (style.isBold()) out.append("&l");
            if (style.isItalic()) out.append("&o");
            if (style.isUnderlined()) out.append("&n");
            if (style.isStrikethrough()) out.append("&m");
            out.append(text.replace('§', '&'));
            return java.util.Optional.empty();
        }, Style.EMPTY);
        return out.toString();
    }

    @Override
    public boolean mouseDragged(MouseButtonEvent event, double dx, double dy) {
        layout();
        int mx = (int) event.x(), my = (int) event.y();
        if (draggingSpeed) { dragSpeed(mx); return true; }
        if (dragStop >= 0) { moveStop(mx); return true; }
        if (draggingPaint && paint != null) {
            int cell = texCell();
            paint.paint((mx - texGx()) / cell, (my - texGy()) / cell);
            return true;
        }
        if (draggingPicker) {
            // The picker remembers where it was last drawn, on whichever tab.
            picker.drag(mx, my);
            return true;
        }
        return super.mouseDragged(event, dx, dy);
    }

    @Override
    public boolean mouseReleased(MouseButtonEvent event) {
        comparing = false;
        Customize.bypass = false;
        if (draggingPicker && texture) settlePaint();
        draggingPicker = false;
        draggingPaint = false;
        draggingSpeed = false;
        dragStop = -1;
        picker.release();
        return super.mouseReleased(event);
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
        layout();
        int mx = (int) mouseX, my = (int) mouseY;
        if (tab == Tab.DYES && over(sx, dyeTop(), sw, sh - SET_H, mx, my)) {
            listScroll = Math.max(0, Math.min(maxListScroll(), listScroll - (float) scrollY * ROW_H));
            return true;
        }
        if (tab == Tab.BLOCKS && over(sx, sy, sw, sh, mx, my)) {
            swapScroll = Math.max(0, Math.min(maxSwapScroll(), swapScroll - (float) scrollY * SWAP_H));
            return true;
        }
        if (tab == Tab.BLOCKS && over(rx, ry, rw, rh, mx, my)) {
            blockScroll = Math.max(0, Math.min(maxBlockScroll(), blockScroll - (float) Math.signum(scrollY) * 2));
            return true;
        }
        if (tab == Tab.SKINS && hasItem && !trimmable() && bottomPanel() && over(rx, trimY(), rw, TRIM_H, mx, my)) {
            variantRow = Math.max(0, variantRow - (int) Math.signum(scrollY));
            return true;
        }
        if (tab == Tab.SKINS && over(rx, gridTop(), rw, gridH(), mx, my)) {
            lookScroll = Math.max(0, Math.min(maxLookScroll(), lookScroll - (float) Math.signum(scrollY) * CELL * 2));
            return true;
        }
        if (tab == Tab.ITEM && texture && paint != null && over(partsX(), texGridY(), partsW() + 6, TEX_GRID, mx, my)) {
            partScroll = Math.max(0, Math.min(maxPartScroll(), partScroll - (int) Math.signum(scrollY)));
            return true;
        }
        if (tab == Tab.ITEM && over(rx, colourY(), rw, colourH(), mx, my)) {
            chipScroll = Math.max(0, Math.min(maxChipScroll(), chipScroll - (float) Math.signum(scrollY)));
            return true;
        }
        return super.mouseScrolled(mouseX, mouseY, scrollX, scrollY);
    }

    @Override
    public boolean charTyped(CharacterEvent event) {
        char c = (char) event.codepoint();
        if ((tab == Tab.DYES || tab == Tab.NAME || tab == Tab.ITEM && texture) && picker.charTyped(c)) return true;
        if (nickField.typed(c) || name.typed(c) || hex.typed(c) || dyeName.typed(c) || lookSearch.typed(c) || blockSearch.typed(c)) return true;
        if (tab == Tab.BLOCKS && swap != null && c > 32) {
            blockSearch.focused = true;
            return blockSearch.typed(c);
        }
        // Typing anywhere on Skins searches: the grid is long and the name is what you know.
        if (tab == Tab.SKINS && c > 32) {
            lookSearch.focused = true;
            return lookSearch.typed(c);
        }
        return super.charTyped(event);
    }

    @Override
    public boolean keyPressed(KeyEvent event) {
        if ((tab == Tab.DYES || tab == Tab.NAME || tab == Tab.ITEM && texture) && picker.keyPressed(event.key())) return true;
        if (tab == Tab.ITEM && texture && paint != null && event.hasControlDown() && event.key() == 90) {
            paint.undo();
            bindPaintPicker();
            return true;
        }
        if (nickField.key(event) || name.key(event) || hex.key(event) || dyeName.key(event) || lookSearch.key(event) || blockSearch.key(event)) return true;
        // Tab walks the tabs, Shift+Tab back, so the whole screen works from the keyboard.
        if (event.key() == 258) {
            int at = 0;
            for (int i = 0; i < TABS.length; i++) if (TABS[i] == tab) at = i;
            for (int k = 1; k <= TABS.length; k++) {
                Tab t = TABS[Math.floorMod(at + (event.hasShiftDown() ? -k : k), TABS.length)];
                if (usable(t)) { tab(t); break; }
            }
            return true;
        }
        if ((tab == Tab.DYES || tab == Tab.NAME) && event.hasControlDown() && event.key() == 86) { paste(); return true; }
        return super.keyPressed(event);
    }

    @Override
    public void onClose() {
        Customize.changed();
        Customize.save();
        minecraft.setScreen(parent);
    }

    @Override
    public void removed() {
        Nick.save();
        savePaint();
        Customize.bypass = false;
        Customize.previewDye = null;
        Customize.changed();
        Customize.save();
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    static boolean over(int x, int y, int w, int h, int mx, int my) {
        return mx >= x && mx < x + w && my >= y && my < y + h;
    }
}
