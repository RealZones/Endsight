package com.endsight.ui;

import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;

/** A small transactional editor over the menu: Escape leaves the saved value alone. */
final class TextSettingScreen extends Screen {
    private static final int H = 118, FIELD_H = 20, BUTTON_W = 82, BUTTON_H = 20;
    private final Screen parent;
    private final Setting.Text setting;
    private EditBox input;

    TextSettingScreen(Screen parent, Setting.Text setting) {
        super(Component.literal(setting.label()));
        this.parent = parent;
        this.setting = setting;
    }

    private int w() { return Math.min(360, width - 16); }
    private int x() { return (width - w()) / 2; }
    private int y() { return Math.max(4, (height - H) / 2); }
    private int fieldY() { return y() + 44; }
    private int buttonY() { return y() + H - BUTTON_H - 12; }
    private int saveX() { return x() + w() - 14 - BUTTON_W; }
    private int cancelX() { return saveX() - BUTTON_W - 6; }
    private boolean valid() { return setting.valid().test(input.getValue()); }

    @Override protected void init() {
        String draft = input == null ? setting.get().get() : input.getValue();
        // The box draws only its text; the field round it is ours, so it matches the menu.
        input = new EditBox(font, x() + 21, fieldY() + 6, w() - 42, FIELD_H - 8, title);
        input.setBordered(false);
        input.setMaxLength(setting.maxLength());
        input.setValue(draft);
        addRenderableWidget(input);
        setInitialFocus(input);
    }

    private void commit() {
        if (!valid()) return;
        setting.set().accept(input.getValue().trim());
        onClose();
    }

    @Override public void extractRenderState(GuiGraphicsExtractor g, int mx, int my, float delta) {
        int w = w(), x = x(), y = y();
        Chrome.behind(parent, g, width, height, delta, true);
        Chrome.sheet(g, x, y, w, H);
        Draw.text(g, font, Draw.fit(font, "§l" + setting.label(), w - 90), x + 14, y + 13, Theme.text());
        Draw.textRight(g, font, input.getValue().length() + " / " + setting.maxLength(), x + w - 14, y + 13, Theme.muted());
        boolean valid = valid();
        Draw.text(g, font, Draw.fit(font, valid ? setting.description() : "That value will not work here.", w - 28), x + 14, y + 27,
                valid ? Theme.muted() : Theme.neg());
        Chrome.field(g, x + 14, fieldY(), w - 28, FIELD_H, input.isFocused());
        button(g, cancelX(), "Cancel", false, true, mx, my);
        button(g, saveX(), "Save", true, valid, mx, my);
        super.extractRenderState(g, mx, my, delta);
    }

    private void button(GuiGraphicsExtractor g, int bx, String label, boolean main, boolean live, int mx, int my) {
        boolean hot = live && over(bx, mx, my);
        int fill = main && live ? Draw.lerp(Theme.base(), Theme.accent(), hot ? .55f : .4f) : hot ? Theme.hover() : Theme.control();
        Draw.roundedRect(g, bx, buttonY(), BUTTON_W, BUTTON_H, 3, fill);
        Draw.textCentered(g, font, label, bx + BUTTON_W / 2, buttonY() + 6, live ? Theme.text() : Theme.muted());
    }

    private boolean over(int bx, double mx, double my) {
        return mx >= bx && mx < bx + BUTTON_W && my >= buttonY() && my < buttonY() + BUTTON_H;
    }

    @Override public boolean mouseClicked(MouseButtonEvent event, boolean twice) {
        if (event.button() == 0) {
            if (over(saveX(), event.x(), event.y())) { commit(); return true; }
            if (over(cancelX(), event.x(), event.y())) { onClose(); return true; }
        }
        // The only thing here to type into, so a click elsewhere does not take the keyboard off it.
        super.mouseClicked(event, twice);
        setFocused(input);
        return true;
    }

    @Override public boolean keyPressed(KeyEvent event) {
        if (event.key() == 257 || event.key() == 335) { commit(); return true; }
        return super.keyPressed(event);
    }

    @Override public void onClose() { minecraft.setScreen(parent); }
    @Override public boolean isPauseScreen() { return false; }
}
