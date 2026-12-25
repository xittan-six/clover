package com.clover.ui;

import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;

/** A small transactional editor: Escape leaves the saved value alone. */
public final class TextSettingScreen extends Screen {
    /** In place of the one every Screen is given. */
    private final net.minecraft.client.gui.Font font = com.clover.ui.CloverFont.get();
    private final Screen parent;
    private final Setting.Text setting;
    private EditBox input;
    private boolean valid;
    private final Anim saveHover = new Anim(), cancelHover = new Anim();
    private static final int BUTTON_W = 82, BUTTON_H = 20;

    public TextSettingScreen(Screen parent, Setting.Text setting) {
        super(Component.literal(setting.label()));
        this.parent = parent;
        this.setting = setting;
    }

    @Override protected void init() {
        String draft = input == null ? setting.get().get() : input.getValue();
        input = new EditBox(font, fieldX() + 8, fieldY() + 7, fieldW() - 16, 10, title);
        input.setBordered(false);
        input.setTextShadow(false);
        input.setTextColor(Theme.text());
        input.setMaxLength(setting.maxLength());
        input.setValue(draft);
        addRenderableWidget(input);
        input.setResponder(value -> valid = setting.valid().test(value));
        valid = setting.valid().test(input.getValue());
        setInitialFocus(input);
    }

    private int fieldW() { return Math.min(360, width - 32); }
    private int fieldX() { return (width - fieldW()) / 2; }
    private int fieldY() { return height / 2 - 12; }
    private int buttonY() { return height / 2 + 36; }
    private int saveX() { return fieldX() + fieldW() - BUTTON_W; }

    private void commit() {
        if (!setting.valid().test(input.getValue())) return;
        setting.set().accept(input.getValue().trim());
        onClose();
    }

    @Override public void extractRenderState(GuiGraphicsExtractor g, int mx, int my, float delta) {
        int w = Math.min(392, width - 12), x = (width - w) / 2, y = height / 2;
        Chrome.backdrop(g, width, height, 1f);
        Chrome.panel(g, x, y - 76, w, 150, Theme.RADIUS_LG, Draw.alpha(Theme.surface(), Math.max(.94f, Theme.panelOpacity())));
        Chrome.motif(g, x, y - 76, w, Theme.RADIUS_LG);
        Draw.textBold(g, font, setting.label(), width / 2 - Draw.boldWidth(font, setting.label()) / 2, y - 62, Theme.text());
        int fx = fieldX(), fy = fieldY(), fw = fieldW();
        Draw.glow(g, fx, fy, fw, 23, Theme.RADIUS_SM, valid ? Theme.accent() : Theme.neg(), .5f);
        Draw.box(g, fx, fy, fw, 23, Theme.RADIUS_SM, Theme.input(), Draw.alpha(valid ? Theme.accent() : Theme.neg(), .8f));
        var lines = Draw.wrap(font, setting.description(), w - 32, 3);
        for (int i = 0; i < lines.size(); i++)
            Draw.text(g, font, lines.get(i), x + 16, y - 42 + i * 11, Theme.muted());
        if (!valid) Draw.text(g, font, "That can't be used here. Try something else.", x + 16, y + 18, Theme.neg());
        cancelHover.to(Chrome.contains(fx, buttonY(), BUTTON_W, BUTTON_H, mx, my) ? 1 : 0, Theme.EASE_FAST);
        saveHover.to(valid && Chrome.contains(saveX(), buttonY(), BUTTON_W, BUTTON_H, mx, my) ? 1 : 0, Theme.EASE_FAST);
        Chrome.button(g, font, cancelHover, fx, buttonY(), BUTTON_W, BUTTON_H, "Cancel", false);
        Chrome.button(g, font, saveHover, saveX(), buttonY(), BUTTON_W, BUTTON_H, "Save", valid);
        super.extractRenderState(g, mx, my, delta);
    }

    @Override public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
        if (event.button() == InputConstants.MOUSE_BUTTON_LEFT) {
            if (Chrome.contains(saveX(), buttonY(), BUTTON_W, BUTTON_H, event.x(), event.y())) { commit(); return true; }
            if (Chrome.contains(fieldX(), buttonY(), BUTTON_W, BUTTON_H, event.x(), event.y())) { onClose(); return true; }
        }
        return super.mouseClicked(event, doubleClick);
    }

    @Override public boolean keyPressed(KeyEvent event) {
        if (event.key() == InputConstants.KEY_RETURN || event.key() == InputConstants.KEY_NUMPADENTER) { commit(); return true; }
        return super.keyPressed(event);
    }

    @Override public void onClose() { minecraft.gui.setScreen(parent); }
    @Override public boolean isPauseScreen() { return false; }
}
