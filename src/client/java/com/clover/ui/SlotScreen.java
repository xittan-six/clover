package com.clover.ui;

import com.clover.CloverClient;
import com.clover.Config;
import com.clover.hud.Pictures;
import com.clover.visual.InventoryStyle;
import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.CharacterEvent;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.world.inventory.Slot;

import java.nio.file.Path;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.function.UnaryOperator;

/**
 * Slots one by one: the inventory as it will look on the left, and on the right the look of the
 * slots picked in it. Click picks a slot, dragging paints over several, shift adds to the pick.
 */
public final class SlotScreen extends Screen {
    private static final int W = 176, H = 166, HEAD = 40, GAP = 14;

    private final Font font = CloverFont.get();
    private final Screen parent;
    private final Set<String> picked = new LinkedHashSet<>();
    private final SettingsScreen rows;
    private final Anim doneHover = new Anim(), allHover = new Anim(), clearHover = new Anim();
    private boolean painting;
    private int scroll;
    /** Reset all takes a second click, because there is no undo. */
    private boolean sure;

    private SlotScreen(Screen parent) {
        super(Component.literal("Slots one by one"));
        this.parent = parent;
        this.rows = SettingsScreen.embedded(this, "Clover", new Module("inventory.style.slots", "Slots one by one", "", "Inventory", null, null, List.of(
                new Setting.Choice("Shape", "", InventoryStyle.SHAPES, () -> look().shape(), v -> edit(l -> l.shape(v))),
                new Setting.Color("Colour", "", () -> look().colour(), v -> edit(l -> shown(l).colour(v))),
                new Setting.Slider("Strength", "How solid the backing is.", 0, 100, 5, () -> look().strength(), v -> edit(l -> shown(l).strength(v)), "%"),
                new Setting.Toggle("Outline", "", () -> look().outlined(), v -> edit(l -> l.outlined(v))),
                new Setting.Color("Outline colour", "", () -> look().outline(), v -> edit(l -> l.outline(v))),
                new Setting.Action("Picture", "A picture or GIF inside.", "Choose", () -> Pictures.choose(this::picture, InventoryStyle::fail)),
                new Setting.Action("No picture", "", "Remove", () -> edit(l -> l.picture(""))),
                new Setting.Action("Same as the rest", "Undo these slots' own look.", "Reset", () -> picked.forEach(k -> InventoryStyle.look(k, null))))));
    }

    public static void open() {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player != null) mc.gui.setScreen(new SlotScreen(mc.gui.screen()));
    }

    /** The first picked slot's look stands for all of them in the controls. */
    private InventoryStyle.Look look() { return InventoryStyle.look(picked.isEmpty() ? "" : picked.iterator().next()); }

    /** Colouring a slot that has no shape would show nothing, so it gets one. */
    private static InventoryStyle.Look shown(InventoryStyle.Look l) { return l.shape().equals(InventoryStyle.NO_SHAPE) ? l.shape("Rounded") : l; }

    private void edit(UnaryOperator<InventoryStyle.Look> change) {
        for (String key : picked) InventoryStyle.look(key, change.apply(InventoryStyle.look(key)));
    }

    private void picture(String name) {
        if (picked.isEmpty()) Pictures.delete(name);
        else edit(l -> l.picture(name));
        Config.save(CloverClient.registry());
    }

    @Override
    protected void init() { rows.init(width, height); }

    @Override
    public void tick() { rows.tick(); }

    // -- geometry ----------------------------------------------------------------------

    private int panelW() { return Math.min(width - 16, 700); }
    private int panelH() { return Math.min(height - 16, 420); }
    private int panelX() { return (width - panelW()) / 2; }
    private int panelY() { return (height - panelH()) / 2; }
    private int listW() { return Math.max(190, Math.min(300, panelW() / 2 - GAP)); }
    private int listX() { return panelX() + panelW() - listW() - 4; }
    private int top() { return panelY() + HEAD; }
    private int bottom() { return panelY() + panelH() - 34; }

    private float scale() {
        float room = Math.min((listX() - panelX() - GAP * 2) / (float) W, (bottom() - top() - 14) / (float) H);
        return Math.max(.5f, Math.min(3f, room >= 1 ? (float) Math.floor(room * 4) / 4 : room));
    }

    private int previewX() { return panelX() + (listX() - panelX() - Math.round(W * scale())) / 2; }
    private int previewY() { return top() + (bottom() - top() - 14 - Math.round(H * scale())) / 2; }

    private int buttonX(int i) { return i == 2 ? panelX() + panelW() - 96 : panelX() + GAP + i * 92; }

    private Slot at(double mx, double my) {
        double x = (mx - previewX()) / scale(), y = (my - previewY()) / scale();
        for (Slot slot : minecraft.player.inventoryMenu.slots)
            if (x >= slot.x - 1 && x < slot.x + 17 && y >= slot.y - 1 && y < slot.y + 17) return slot;
        return null;
    }

    private void place() {
        int full = rows.embeddedHeight(listW(), "");
        scroll = Math.max(0, Math.min(scroll, full - (bottom() - top())));
        rows.embeddedBounds(listX(), top() - scroll, listW(), top(), bottom(), "");
        rows.embeddedPopupBounds(panelX() + 4, panelY() + 4, panelX() + panelW() - 4, panelY() + panelH() - 4);
    }

    // -- drawing -----------------------------------------------------------------------

    @Override
    public void extractRenderState(GuiGraphicsExtractor g, int mx, int my, float delta) {
        Chrome.backdrop(g, width, height, 1f);
        Chrome.panel(g, panelX(), panelY(), panelW(), panelH(), Theme.RADIUS_LG, Draw.alpha(Theme.surface(), Math.max(.9f, Theme.panelOpacity())));
        Chrome.motif(g, panelX(), panelY(), panelW(), Theme.RADIUS_LG);
        Draw.textBold(g, font, "Slots one by one", panelX() + GAP, panelY() + 12, Theme.text());
        String note = InventoryStyle.message();
        Draw.text(g, font, Draw.fit(font, note.isEmpty() ? "Click a slot. Drag or Shift to pick more." : note, listX() - panelX() - GAP * 2),
                panelX() + GAP, panelY() + 25, Theme.muted());

        g.nextStratum();
        var pose = g.pose();
        pose.pushMatrix();
        pose.translate(previewX(), previewY());
        pose.scale(scale(), scale());
        InventoryStyle.drawPreview(g, W, H);
        for (Slot slot : minecraft.player.inventoryMenu.slots) InventoryStyle.drawSlot(g, slot.x, slot.y, InventoryStyle.look(InventoryStyle.key(slot)));
        g.nextStratum();
        for (Slot slot : minecraft.player.inventoryMenu.slots) if (slot.hasItem()) g.item(slot.getItem(), slot.x, slot.y);
        g.nextStratum();
        Slot hot = at(mx, my);
        for (Slot slot : minecraft.player.inventoryMenu.slots) {
            String key = InventoryStyle.key(slot);
            if (picked.contains(key)) {
                Draw.roundedRect(g, slot.x - 1, slot.y - 1, 18, 18, 3, Draw.alpha(Theme.accent(), .22f));
                Draw.roundedRing(g, slot.x - 2, slot.y - 2, 20, 20, 4, Theme.accent());
            } else if (slot == hot) Draw.roundedRing(g, slot.x - 2, slot.y - 2, 20, 20, 4, Draw.alpha(Theme.text(), .7f));
            if (InventoryStyle.own(key)) Draw.roundedRect(g, slot.x + 13, slot.y, 3, 3, 1, Theme.accent());
        }
        pose.popMatrix();
        g.nextStratum();

        Draw.textBold(g, font, picked.isEmpty() ? "No slot picked" : picked.size() == 1 ? "1 slot picked" : picked.size() + " slots picked",
                listX() + 16, panelY() + 18, picked.isEmpty() ? Theme.muted() : Theme.accent());
        if (picked.isEmpty()) {
            List<String> lines = Draw.wrap(font, "Pick a slot on the left to give it its own shape, colour, or picture. The rest keep the look from the settings page.", listW() - 40, 5);
            for (int i = 0; i < lines.size(); i++) Draw.text(g, font, lines.get(i), listX() + 16, top() + 10 + i * 11, Theme.dim());
        } else {
            place();
            g.enableScissor(listX(), top(), listX() + listW(), bottom());
            try { rows.renderEmbedded(g, mx, my); }
            finally { g.disableScissor(); }
        }

        button(g, 0, allHover, "Pick all", mx, my, false);
        button(g, 1, clearHover, sure ? "Really reset?" : "Reset all", mx, my, false);
        button(g, 2, doneHover, "Done", mx, my, true);
        if (!picked.isEmpty()) rows.renderEmbeddedOverlay(g, mx, my);
    }

    private void button(GuiGraphicsExtractor g, int i, Anim hover, String label, int mx, int my, boolean primary) {
        hover.to(over(i, mx, my) ? 1 : 0, Theme.EASE_FAST);
        Chrome.button(g, font, hover, buttonX(i), panelY() + panelH() - 28, 84, 20, label, primary);
    }

    private boolean over(int i, double mx, double my) { return Chrome.contains(buttonX(i), panelY() + panelH() - 28, 84, 20, mx, my); }

    // -- input -------------------------------------------------------------------------

    @Override
    public boolean mouseClicked(MouseButtonEvent event, boolean twice) {
        if (!picked.isEmpty()) {
            place();
            if (rows.mouseClicked(event, twice)) return true;
        }
        if (event.button() != InputConstants.MOUSE_BUTTON_LEFT) return super.mouseClicked(event, twice);
        double mx = event.x(), my = event.y();
        if (!over(1, mx, my)) sure = false;
        if (over(2, mx, my)) { onClose(); return true; }
        if (over(0, mx, my)) {
            for (Slot slot : minecraft.player.inventoryMenu.slots) picked.add(InventoryStyle.key(slot));
            return true;
        }
        if (over(1, mx, my)) {
            sure = !sure;
            if (sure) return true;
            for (Slot slot : minecraft.player.inventoryMenu.slots) InventoryStyle.look(InventoryStyle.key(slot), null);
            return true;
        }
        Slot slot = at(mx, my);
        if (slot == null) return super.mouseClicked(event, twice);
        String key = InventoryStyle.key(slot);
        rows.cancelInteractions();
        if (!event.hasShiftDown()) {
            picked.clear();
            picked.add(key);
            painting = true;
        } else if (!picked.remove(key)) {
            picked.add(key);
            painting = true;
        }
        return true;
    }

    @Override
    public boolean mouseDragged(MouseButtonEvent event, double dx, double dy) {
        if (painting) {
            Slot slot = at(event.x(), event.y());
            if (slot != null) picked.add(InventoryStyle.key(slot));
            return true;
        }
        return rows.mouseDragged(event, dx, dy) || super.mouseDragged(event, dx, dy);
    }

    @Override
    public boolean mouseReleased(MouseButtonEvent event) {
        painting = false;
        return rows.mouseReleased(event) || super.mouseReleased(event);
    }

    @Override
    public boolean mouseScrolled(double mx, double my, double sx, double sy) {
        if (!rows.popupScrolled(mx, my, sy)) scroll = Math.max(0, scroll + (int) (-sy * 24));
        return true;
    }

    @Override
    public boolean charTyped(CharacterEvent event) { return rows.capturesKeyboard() && rows.charTyped(event) || super.charTyped(event); }

    @Override
    public boolean keyPressed(KeyEvent event) { return !picked.isEmpty() && rows.keyPressed(event) || super.keyPressed(event); }

    @Override
    public void onFilesDrop(List<Path> files) {
        if (picked.isEmpty()) InventoryStyle.fail("Pick a slot first, then drag the picture here.");
        else if (!files.isEmpty()) Pictures.add(files.getFirst(), this::picture, InventoryStyle::fail);
    }

    @Override
    public void onClose() {
        Config.save(CloverClient.registry());
        minecraft.gui.setScreen(parent);
    }

    @Override
    public boolean isPauseScreen() { return false; }
}
