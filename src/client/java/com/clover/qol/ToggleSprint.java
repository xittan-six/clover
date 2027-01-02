package com.clover.qol;

import com.clover.CloverClient;
import com.clover.hooks.SprintInvoker;
import com.clover.hud.Hud;
import com.clover.hud.Readout;
import com.clover.ui.Module;
import com.clover.ui.Setting;
import com.mojang.blaze3d.platform.InputConstants;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.resources.Identifier;
import net.minecraft.world.entity.ai.attributes.Attributes;

import java.util.List;

/**
 * Sprints whenever you walk, until it is switched off. It stands in for holding the sprint key
 * and nothing more: you still walk yourself, and hunger or a wall stops you as always.
 */
public final class ToggleSprint {
    private ToggleSprint() { }

    private static final String ID = "qol.toggleSprint";
    private static boolean enabled, show = true;
    /** On from the start, so switching the feature on is enough to sprint. */
    private static boolean sprinting = true;
    /** A sprint key that is let go within this many ticks was tapped. Any longer and it was held, as without the feature. */
    private static final int TAP = 8;
    /** A held key repeats, and only its first press counts. */
    private static boolean held;
    private static int pressedAt;

    private static final Identifier BOOST = Identifier.withDefaultNamespace("sprinting");
    /** How long the boost can be gone before it counts as lost, and how long until it is asked for again. */
    private static final int LOST = 6, AGAIN = 20, MOST = 640;
    private static LocalPlayer player;
    /** As if the key was let go for a tick. That tells the server you stopped, and then that you sprint. */
    private static boolean rest;
    /** Since a new world, whether its server has been told. */
    private static boolean told;
    private static int without, with, wait, next = AGAIN;

    public static Module module() {
        return new Module(ID, "Toggle Sprint", "Sprints whenever you walk. Tap your sprint key to stop, and again to go on.", "Movement",
                () -> enabled, v -> { enabled = v; sprinting = true; }, List.of(
                new Setting.KeyAction(ID + ".switch", "Sprint switch key", "A key of its own to switch sprinting on and off. Tapping your sprint key works too.", "Switch", ToggleSprint::press),
                new Setting.Toggle("Show on screen", "A small readout says if sprinting is on.", () -> show, v -> show = v),
                Hud.position()));
    }

    public static void init() {
        Hud.add(ID, "Toggle Sprint", .01f, .97f, () -> enabled && show, ToggleSprint::draw);
        ClientTickEvents.END_CLIENT_TICK.register(ToggleSprint::tick);
    }

    /** Every key and button the game hears while no screen is open, from SprintPressMixin. */
    public static void key(InputConstants.Key key, boolean down) {
        Minecraft mc = Minecraft.getInstance();
        if (!enabled || mc.player == null || !mc.options.keySprint.matches(key)) return;
        if (down && !held) pressedAt = mc.player.tickCount;
        boolean tapped = held && !down && mc.player.tickCount - pressedAt < TAP;
        held = down;
        if (tapped) turn();
    }

    /** The feature's own key. It also turns the feature on, so it is never a key that does nothing. */
    private static void press() {
        if (enabled) turn();
        else CloverClient.registry().all().stream().filter(m -> m.id().equals(ID)).findFirst().ifPresent(Module::toggle);
    }

    private static void turn() {
        sprinting = !sprinting;
        Minecraft mc = Minecraft.getInstance();
        // The game would keep going until you stop walking.
        if (!sprinting && mc.player != null) mc.player.setSprinting(false);
    }

    /** A screen opened or the window lost focus, so the key's release may never be heard. */
    public static void released() {
        held = false;
    }

    /**
     * The game tells the server only when sprinting starts or stops. A server you arrive at while sprinting never hears of it,
     * and a server that thinks you walk takes the speed away, while your game goes on thinking that you sprint.
     */
    private static void tick(Minecraft mc) {
        rest = false;
        LocalPlayer p = mc.player;
        if (p != player) {
            player = p;
            told = false;
            without = with = wait = 0;
            next = AGAIN;
        }
        if (p == null || !enabled || !(sprinting || held)) return;
        if (wait > 0) wait--;
        if (!p.isSprinting()) {
            without = 0;
            // Another mod can leave the sprint key out.
            if (((SprintInvoker) p).clover$canStartSprinting()) p.setSprinting(true);
            return;
        }
        var speed = p.getAttribute(Attributes.MOVEMENT_SPEED);
        if (!told) {
            told = true;
            again(p);
        } else if (speed != null && !speed.hasModifier(BOOST)) {
            with = 0;
            if (++without < LOST || wait > 0) return;
            // A place can be meant to have no sprinting, so it asks less and less often.
            wait = next;
            next = Math.min(MOST, next * 2);
            again(p);
        } else {
            without = 0;
            if (++with > 100) next = AGAIN;
        }
    }

    private static void again(LocalPlayer p) {
        without = 0;
        rest = true;
        p.setSprinting(false);
    }

    /** Whether the sprint key counts as held. With the game's own toggle option, down can mean it was pressed long ago. */
    public static boolean holding(boolean down) {
        if (enabled && rest) return false;
        return enabled ? sprinting || held || down && !Minecraft.getInstance().options.toggleSprint().get() : down;
    }

    private static int[] draw(GuiGraphicsExtractor g, Font font, int x, int y, boolean sample) {
        String state = sprinting ? "On" : "Off";
        int w = Readout.width(font, "Sprint", "Off");
        if (g != null) Readout.draw(g, font, x, y, w, "Sprint", state, sprinting, -1);
        return new int[]{w, Readout.height(false)};
    }
}
