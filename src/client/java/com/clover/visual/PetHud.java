package com.clover.visual;

import com.clover.Servers;
import com.clover.SkyBlock;
import com.clover.Text;
import com.clover.hud.Hud;
import com.clover.ui.Draw;
import com.clover.ui.Module;
import com.clover.ui.Setting;
import com.clover.ui.Theme;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.message.v1.ClientReceiveMessageEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.core.component.DataComponents;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The pet you have out.
 *
 * Learned from three places, newest wins: the tab list's Pet widget, the Autopet and summon
 * lines in chat, and the Pets menu, where the one that is out says "Click to despawn!". Only
 * the menu shows a pet's head and held item, so those are remembered by name from there.
 */
public final class PetHud {
    private PetHud() { }

    private static final String ID = "hud.pet";
    private static final Pattern PET = Pattern.compile("\\[Lvl (\\d{1,3})] (.+)$");
    private static final Pattern AUTOPET = Pattern.compile("^Autopet equipped your (.+?)! VIEW RULE$");
    private static final Pattern SUMMON = Pattern.compile("^You summoned your (.+?)!$");
    private static final Pattern DESPAWN = Pattern.compile("^You despawned your .+!$");
    private static final Pattern HELD = Pattern.compile("^Held Item: (.+)$");

    record Pet(int level, String name, int colour) { }
    private record Known(Pet pet, ItemStack icon, String held, int heldColour) { }

    private static boolean enabled = false;
    private static double opacity = 25;
    private static Pet active;
    private static final Map<String, Known> known = new HashMap<>();
    private static int ticks;

    private static final class Samples {
        static final ItemStack ICON = new ItemStack(Items.DRAGON_HEAD);
    }

    public static Module module() {
        return new Module(ID, "Active Pet", "The pet you have out and what it holds.", "HUD",
                () -> enabled, v -> enabled = v, List.of(
                new Setting.Slider("Background opacity", "Darkness behind the pet.", 0, 100, 5, () -> opacity, v -> opacity = v, "%"),
                new Setting.Note("Held item and icon", () -> "Open your Pets menu once and Clover remembers them."),
                Hud.position()));
    }

    public static void init() {
        Hud.add(ID, "Active Pet", .66f, .86f, () -> enabled && active != null && SkyBlock.here(), PetHud::draw);
        ClientTickEvents.END_CLIENT_TICK.register(PetHud::tick);
        ClientReceiveMessageEvents.GAME.register((message, overlay) -> { if (!overlay && Servers.active()) chat(Text.legacy(message)); });
        ClientReceiveMessageEvents.GAME_CANCELED.register((message, overlay) -> { if (!overlay && Servers.active()) chat(Text.legacy(message)); });
    }

    private static void chat(String raw) {
        String line = Text.strip(raw).trim();
        Matcher m = AUTOPET.matcher(line);
        if (m.matches()) {
            Pet pet = read(raw.substring(0, raw.lastIndexOf('!')));
            if (pet != null) active = pet;
            return;
        }
        m = SUMMON.matcher(line);
        if (m.matches()) {
            // No level in this line, so the one last seen for that pet stands.
            String name = m.group(1);
            Known was = known.get(name);
            active = was != null ? was.pet() : new Pet(0, name, colour(raw, name));
        } else if (DESPAWN.matcher(line).matches()) active = null;
    }

    private static void tick(Minecraft mc) {
        if (!enabled || mc.player == null || ++ticks % 5 != 0 || !SkyBlock.here()) return;
        List<String> tab = SkyBlock.tabColoured();
        for (int i = 0; i + 1 < tab.size(); i++) {
            if (!Text.strip(tab.get(i)).trim().equals("Pet:")) continue;
            Pet pet = read(tab.get(i + 1));
            if (pet != null) active = pet;
            else if (Text.strip(tab.get(i + 1)).trim().equalsIgnoreCase("No pet selected")) active = null;
            break;
        }
        if (mc.gui.screen() instanceof AbstractContainerScreen<?> screen && Text.plain(screen.getTitle()).startsWith("Pets")) menu(screen);
    }

    private static void menu(AbstractContainerScreen<?> screen) {
        for (var slot : screen.getMenu().slots) {
            ItemStack stack = slot.getItem();
            if (slot.container instanceof Inventory || stack.isEmpty()) continue;
            Pet pet = read(Text.legacy(stack.getHoverName()));
            var lore = stack.get(DataComponents.LORE);
            if (pet == null || lore == null) continue;
            String held = "";
            int heldColour = 0xFFFFFFFF;
            boolean out = false;
            for (var line : lore.lines()) {
                String text = Text.plain(line);
                Matcher m = HELD.matcher(text);
                if (m.matches()) {
                    held = m.group(1);
                    heldColour = colour(Text.legacy(line), held);
                }
                if (text.equals("Click to despawn!")) out = true;
            }
            Known was = known.get(pet.name());
            // Two of the same pet cannot be told apart by name; the one that is out is the one that matters.
            if (out || was == null || !was.pet().equals(active)) known.put(pet.name(), new Known(pet, stack.copy(), held, heldColour));
            if (out) active = pet;
        }
    }

    /** "[Lvl 100] §6Ender Dragon", wherever it sits in the text. */
    static Pet read(String raw) {
        String plain = Text.strip(raw).trim();
        Matcher m = PET.matcher(plain);
        if (!m.find()) return null;
        String name = m.group(2).replaceAll("\\s*[✦\uE000-\uF8FF]$", "").trim();
        return name.isEmpty() || name.length() > 60 ? null : new Pet(Integer.parseInt(m.group(1)), name, colour(raw, name));
    }

    /** The colour the name is written in, which is the pet's rarity. */
    private static int colour(String raw, String name) { return Text.colourOf(raw, name); }

    private static int[] draw(GuiGraphicsExtractor g, Font font, int x, int y, boolean sample) {
        boolean example = active == null;
        Pet pet = example ? new Pet(100, "Ender Dragon", 0xFFFFAA00) : active;
        Known k = example ? null : known.get(pet.name());
        ItemStack icon = example ? Samples.ICON : k == null ? ItemStack.EMPTY : k.icon();
        String held = example ? "Lucky Clover" : k == null ? "" : k.held();
        int tx = x + 4 + (icon.isEmpty() ? 0 : 20);
        String level = pet.level() > 0 ? "Lvl " + pet.level() + " " : "";
        int w = tx - x + 4 + Math.max(font.width(level) + font.width(pet.name()), font.width(held));
        int h = held.isEmpty() ? icon.isEmpty() ? 17 : 24 : 28;
        if (g == null) return new int[]{w, h};
        if (opacity > 0) Draw.roundedRect(g, x, y, w, h, 4, Draw.alpha(Theme.bg(), (float) (opacity / 100)));
        if (!icon.isEmpty()) g.item(icon, x + 4, y + (h - 16) / 2);
        int ty = held.isEmpty() ? y + (h - 8) / 2 : y + 5;
        Draw.text(g, font, level, tx, ty, Draw.lerp(Theme.muted(), Theme.text(), .55f));
        Draw.text(g, font, pet.name(), tx + font.width(level), ty, pet.colour());
        if (!held.isEmpty()) Draw.text(g, font, held, tx, ty + 11, example ? 0xFFAA00AA : k.heldColour());
        return new int[]{w, h};
    }
}
