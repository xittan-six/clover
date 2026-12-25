package com.clover.ui;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import org.lwjgl.glfw.GLFW;

/**
 * How a button feels, in one place.
 *
 * Every button in the menu used to be a flat rounded rectangle whose colour faded on hover.
 * It was smooth but it said nothing about being pressed, so a click only showed up as the
 * thing it did. This gives them all the same short list of cues, each one small:
 *
 *  - a soft halo that grows around the button as the cursor arrives,
 *  - a thin highlight along its top edge, the light catching it,
 *  - a glint that crosses it once as the cursor comes in (never on the way out),
 *  - a press: the body shrinks a few percent and darkens while the mouse is held,
 *  - a small spring on release, so it settles instead of stopping dead,
 *  - a ring and a wash of accent that spread out from the button at the click.
 *
 * Nothing here owns per-button state. The caller already has a hover {@link Anim} for the
 * button, and passes its value; the press, release and click are read from the mouse itself
 * and are shared, because there is only one pointer and it can only be pressing one thing.
 * That keeps the cost to what the old fill cost, and leaves every hit box where it was.
 *
 * The shapes are scaled, the label is not: bitmap text scaled by a fraction blurs, and a
 * label that stays put while the button gives under it reads as the button being pushed.
 */
public final class Btn {

    private Btn() {
    }

    /** How much of its size a button gives up while held. */
    private static final float PRESS_SHRINK = .05f;
    /** How far past its size a button springs on release. */
    private static final float SPRING = .07f;
    private static final float SPRING_MS = 300f;
    private static final float FLASH_MS = 380f;

    private static final Anim HELD = new Anim(0f);
    private static boolean wasDown;
    private static long pressAt = -1, releaseAt = -1;

    private static boolean leftDown() {
        Minecraft mc = Minecraft.getInstance();
        // No game in the geometry checks: nothing is ever held there.
        if (mc == null || mc.getWindow() == null) return false;
        return GLFW.glfwGetMouseButton(mc.getWindow().handle(), GLFW.GLFW_MOUSE_BUTTON_LEFT)
                == GLFW.GLFW_PRESS;
    }

    /**
     * Whether the left button is down, 0..1 and eased: quick to go in, a little slower to let go.
     *
     * Safe to call from anywhere and as often as you like. The easing is {@link Anim#to}, which
     * gives the same answer however many times a frame it is asked, and the press and release
     * moments are noted the first time the change is seen.
     */
    public static float held() {
        boolean down = leftDown();
        long now = System.nanoTime();
        if (down && !wasDown) pressAt = now;
        if (!down && wasDown) releaseAt = now;
        wasDown = down;
        return HELD.to(down ? 1f : 0f, down ? 45f : 24f);
    }

    /** How pressed a control with this hover is, 0..1. Zero unless the cursor is on it. */
    public static float press(float hover) {
        return hover * held();
    }

    /** Pixels to push a label down while its button is held: one, or none. Whole units, so text stays crisp. */
    public static int nudge(float hover) {
        return press(hover) > .5f ? 1 : 0;
    }

    /** 0..1 through the click flash, or -1 when there is none. */
    private static float flash() {
        if (pressAt < 0) return -1f;
        float t = (System.nanoTime() - pressAt) / 1e6f / FLASH_MS;
        return t >= 1f ? -1f : t;
    }

    /** The overshoot after letting go: up and back in {@link #SPRING_MS}, only on what is hovered. */
    private static float spring(float hover) {
        if (releaseAt < 0 || hover < .5f) return 0f;
        float t = (System.nanoTime() - releaseAt) / 1e6f / SPRING_MS;
        if (t >= 1f) return 0f;
        return SPRING * hover * (float) Math.sin(Math.PI * t) * (1f - t);
    }

    /** Convenience for the common case of a hover {@link Anim} that has already been stepped this frame. */
    public static void draw(GuiGraphicsExtractor g, Anim hover, int x, int y, int w, int h, int radius,
                            int rest, int lit, int glow, float glowAmount) {
        draw(g, hover.value(), hover.rising(), x, y, w, h, radius, rest, lit, glow, glowAmount);
    }

    /**
     * The button's body: everything except its label, which the caller draws on top.
     *
     * @param hover        0..1, the cursor arriving
     * @param rising       whether it is arriving (the glint) rather than leaving
     * @param rest         fill with the cursor away
     * @param lit          fill with the cursor on it
     * @param glow         halo and click-ring colour, usually the accent
     * @param glowAmount   0 for no halo, 1 for the full one: a quiet utility button wants none
     */
    public static void draw(GuiGraphicsExtractor g, float hover, boolean rising, int x, int y, int w, int h,
                            int radius, int rest, int lit, int glow, float glowAmount) {
        if (w <= 0 || h <= 0) return;
        int r = Math.max(0, Math.min(radius, Math.min(w, h) / 2));
        float press = press(hover);
        float scale = 1f - PRESS_SHRINK * press + spring(hover);

        // The halo sits outside the button and is not scaled with it, so it holds still
        // while the button underneath gives.
        if (glowAmount > 0f && hover > .02f) {
            Draw.roundedRect(g, x - 2, y - 2, w + 4, h + 4, r + 2, Draw.alpha(glow, .07f * glowAmount * hover));
            Draw.roundedRect(g, x - 1, y - 1, w + 2, h + 2, r + 1, Draw.alpha(glow, .12f * glowAmount * hover));
        }

        boolean scaled = Math.abs(scale - 1f) > .002f;
        var pose = g.pose();
        if (scaled) {
            float cx = x + w / 2f, cy = y + h / 2f;
            pose.pushMatrix();
            pose.translate(cx, cy);
            pose.scale(scale, scale);
            pose.translate(-cx, -cy);
        }

        int body = Draw.lerp(rest, lit, hover);
        // Same alpha, colour toward black: pressed reads as pushed in, not as faded out.
        body = Draw.lerp(body, body & 0xFF000000, .18f * press);
        Draw.roundedRect(g, x, y, w, h, r, body);

        // The light catching the top edge. Inset by the radius so it stops where the curve starts.
        if (hover > .02f && w > 2 * r + 4 && h > 4) {
            Draw.rect(g, x + r, y + 1, w - 2 * r, 1, Draw.alpha(Theme.text(), .10f * hover));
        }

        // A glint across the button as the cursor comes in. It rides the hover value itself, so
        // it needs no clock of its own: it is brightest halfway through the fade and gone at
        // either end. Kept clear of the corners, where a straight band would poke out.
        if (rising && Theme.decorative() && hover > .03f && hover < .97f && w > 2 * r + 18) {
            float amp = 4f * hover * (1f - hover);
            int band = Math.max(9, w / 4), edge = band / 3, mid = band - 2 * edge;
            int bx = x + r + Math.round((w - 2 * r - band) * hover);
            int tint = Theme.text();
            Draw.rect(g, bx, y + 1, edge, h - 2, Draw.alpha(tint, .04f * amp));
            Draw.rect(g, bx + edge, y + 1, mid, h - 2, Draw.alpha(tint, .10f * amp));
            Draw.rect(g, bx + edge + mid, y + 1, edge, h - 2, Draw.alpha(tint, .04f * amp));
        }

        float ft = flash();
        boolean flashing = ft >= 0f && hover > .5f;
        if (flashing) {
            Draw.roundedRect(g, x, y, w, h, r, Draw.alpha(Theme.accent(), .22f * (1f - ft)));
        }

        if (scaled) pose.popMatrix();

        // The ring leaves the button and thins out as it goes.
        if (flashing) {
            int grow = Math.round(4f * Anim.outCubic(ft));
            Draw.roundedRing(g, x - grow, y - grow, w + 2 * grow, h + 2 * grow, r + grow,
                    Draw.alpha(glow, .6f * (1f - ft)));
        }
    }
}
