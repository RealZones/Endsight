package com.endsight.ui;

import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.network.chat.Component;

/** A small transactional editor: Escape leaves the saved value alone. */
final class TextSettingScreen extends Screen {
    private final Screen parent;
    private final Setting.Text setting;
    private EditBox input;
    private Button save;

    TextSettingScreen(Screen parent, Setting.Text setting) {
        super(Component.literal(setting.label()));
        this.parent = parent;
        this.setting = setting;
    }

    @Override protected void init() {
        String draft = input == null ? setting.get().get() : input.getValue();
        int w = Math.min(360, width - 32), x = (width - w) / 2, y = height / 2;
        input = new EditBox(font, x, y, w, 22, title);
        input.setMaxLength(setting.maxLength());
        input.setValue(draft);
        addRenderableWidget(input);
        save = addRenderableWidget(Button.builder(Component.literal("Save"), b -> commit())
                .bounds(x + w - 82, y + 36, 82, 20).build());
        addRenderableWidget(Button.builder(Component.literal("Cancel"), b -> onClose())
                .bounds(x, y + 36, 82, 20).build());
        input.setResponder(value -> save.active = setting.valid().test(value));
        save.active = setting.valid().test(input.getValue());
        setInitialFocus(input);
    }

    private void commit() {
        if (!setting.valid().test(input.getValue())) return;
        setting.set().accept(input.getValue().trim());
        onClose();
    }

    @Override public void extractRenderState(GuiGraphicsExtractor g, int mx, int my, float delta) {
        int w = Math.min(392, width - 12), x = (width - w) / 2, y = height / 2;
        Draw.roundedRect(g, x, y - 76, w, 150, Theme.RADIUS_LG, Theme.bg());
        Draw.textCentered(g, font, setting.label(), width / 2, y - 62, Theme.text());
        var lines = Draw.wrap(font, setting.description(), w - 32, 3);
        for (int i = 0; i < lines.size(); i++)
            Draw.text(g, font, lines.get(i), x + 16, y - 44 + i * 11, Theme.muted());
        if (!save.active) Draw.text(g, font, "Enter a valid value, such as 500k, 2.5m or 1b.", x + 16, y + 25, Theme.neg());
        super.extractRenderState(g, mx, my, delta);
    }

    @Override public boolean keyPressed(KeyEvent event) {
        if (event.key() == 257 || event.key() == 335) { commit(); return true; }
        return super.keyPressed(event);
    }

    @Override public void onClose() { minecraft.setScreen(parent); }
    @Override public boolean isPauseScreen() { return false; }
}
