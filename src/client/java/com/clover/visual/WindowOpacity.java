package com.clover.visual;

import com.clover.hud.Toast;
import com.clover.ui.Module;
import com.clover.ui.Setting;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.minecraft.client.Minecraft;

import java.util.List;

/**
 * The whole Minecraft window made see-through, so whatever is open behind it (a video, a
 * guide, a chat) shows through without a second monitor. A key flips it between see-through
 * and solid, for when you need to see the game clearly again.
 *
 * Done by the window itself (GLFW's window opacity), so the game, its menus and this mod
 * all fade together. Windows only honours it for a windowed or borderless window, not
 * exclusive fullscreen.
 */
public final class WindowOpacity {

    private WindowOpacity() { }

    public static final String ID = "visual.windowOpacity";
    private static boolean enabled;
    /** Whether the window is see-through right now; the key flips this. */
    private static boolean seeThrough = true;
    private static double opacity = 70;
    /** The opacity last given to the window, so it is only set again when it changes. */
    private static float applied = 1f;

    public static Module module() {
        return new Module(ID, "Window Opacity",
                "Makes the game window see-through.",
                "General", () -> enabled, v -> enabled = v, List.of(
                new Setting.Slider("Opacity", "How solid the window is while see-through. 100% is normal; lower shows more of what is behind it.",
                        15, 100, 5, () -> opacity, v -> opacity = v, "%"),
                new Setting.Toggle("See-through", "Whether the window is see-through right now. The key below flips this.",
                        () -> seeThrough, v -> seeThrough = v),
                new Setting.KeyAction("visual.windowOpacity.flip", "See-through key",
                        "Flip the window between see-through and solid.", "Flip", WindowOpacity::flip)));
    }

    public static void init() {
        ClientTickEvents.END_CLIENT_TICK.register(WindowOpacity::apply);
    }

    private static void flip() {
        seeThrough = !seeThrough;
        Toast.toggled("See-through window", seeThrough);
    }

    private static void apply(Minecraft mc) {
        if (mc.getWindow() == null) return;
        float want = enabled && seeThrough ? (float) Math.max(.15, Math.min(1, opacity / 100.0)) : 1f;
        if (Math.abs(want - applied) < .001f) return;
        try {
            org.lwjgl.sdl.SDLVideo.SDL_SetWindowOpacity(mc.getWindow().handle(), want);
            applied = want;
        } catch (Throwable t) {
            // A platform without window opacity: stop trying rather than fail every tick.
            applied = want;
            System.err.println("[Clover] window opacity is not available: " + t);
        }
    }
}
