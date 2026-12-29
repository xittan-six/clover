package com.clover.mining;

import com.clover.SkyBlock;
import com.clover.Text;
import com.clover.custom.Customize;
import com.clover.hud.Alerts;
import com.clover.ui.Draw;
import com.clover.ui.Module;
import com.clover.ui.Setting;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelRenderEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.gizmos.GizmoProperties;
import net.minecraft.gizmos.GizmoStyle;
import net.minecraft.gizmos.Gizmos;
import net.minecraft.gizmos.TextGizmo;
import net.minecraft.world.entity.Display;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.decoration.ArmorStand;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;

/**
 * Lights up the tickets of the Dwarven Mines' Raffle, through walls and whatever stands in front.
 *
 * A ticket is a Name Tag with the id MINING_RAFFLE_TICKET. It is looked for as an item on the ground,
 * and on armor stands and item displays, which Hypixel uses for other things that lie about. A plain
 * Name Tag counts only while the sidebar or the tab list says a raffle is on.
 */
public final class RaffleTickets {
    private RaffleTickets() { }

    private static final String TICKET = "MINING_RAFFLE_TICKET", MINES = "Dwarven Mines";
    private static final Pattern NAMED = Pattern.compile("^(?:[\\d,]+x? )?Raffle Tickets?(?: x[\\d,]+)?$", Pattern.CASE_INSENSITIVE);

    private static boolean enabled = true, through = true, tracer, distance = true, alert = true, pulse = true;
    private static int colour = 0xFFFFD54A;
    private static double size = 100;

    private static final List<Entity> TICKETS = new ArrayList<>();
    private static Object world;
    private static boolean running;

    public static Module module() {
        return new Module("mining.raffle", "Raffle Tickets", "Lights up raffle tickets in the Dwarven Mines, through walls.", "Mining",
                () -> enabled, v -> enabled = v, List.of(
                new Setting.Color("Colour", "The box and glow on each ticket.", () -> colour, v -> colour = v),
                new Setting.Slider("Size", "How big the box is.", 50, 250, 10, () -> size, v -> size = v, "%"),
                new Setting.Toggle("Pulse", "The glow slowly breathes.", () -> pulse, v -> pulse = v),
                new Setting.Toggle("Show distance", "How far away each ticket is.", () -> distance, v -> distance = v),
                new Setting.Toggle("Line to the nearest", "Points from your crosshair to the closest ticket.", () -> tracer, v -> tracer = v),
                new Setting.Toggle("Raffle alert", "Big text when a raffle starts.", () -> alert, v -> alert = v),
                new Setting.Toggle("Through walls", "Shows tickets behind blocks, players and mobs too.", () -> through, v -> through = v),
                new Setting.Note("Worth knowing", () -> "Seeing things through walls can be against Hypixel's rules, so use it at your own risk. "
                        + "With Through walls off, only tickets in plain sight light up.")));
    }

    public static void init() {
        ClientTickEvents.END_CLIENT_TICK.register(RaffleTickets::tick);
        LevelRenderEvents.BEFORE_GIZMOS.register(ctx -> draw());
    }

    private static boolean here() { return SkyBlock.here() && (SkyBlock.area().equals(MINES) || SkyBlock.area().isEmpty() && SkyBlock.mines()); }

    /** The event by name, but not the Lucky Raffle commission, which is there without one. */
    private static boolean raffle(String line) {
        String l = line.toLowerCase(Locale.ROOT);
        return l.contains("raffle") && !l.contains("lucky raffle") && !l.contains("%") && !l.contains("done");
    }

    private static void tick(Minecraft mc) {
        TICKETS.clear();
        if (mc.level != world) {
            world = mc.level;
            running = false;
        }
        if (!enabled || mc.level == null || mc.player == null || !here()) {
            running = false;
            return;
        }
        boolean on = SkyBlock.sidebar().stream().anyMatch(RaffleTickets::raffle) || SkyBlock.tab().stream().anyMatch(RaffleTickets::raffle);
        if (on && !running && alert) Alerts.show("RAFFLE", "Collect tickets for the Raffle Box", colour);
        running = on;
        for (Entity e : mc.level.entitiesForRendering()) if (ticket(e)) TICKETS.add(e);
    }

    private static boolean ticket(Entity e) {
        if (e instanceof ItemEntity item) return ticket(item.getItem());
        if (e instanceof Display.ItemDisplay display) return ticket(display.getSlot(0).get());
        if (!(e instanceof ArmorStand stand)) return false;
        if (stand.hasCustomName() && NAMED.matcher(Text.plain(stand.getCustomName()).trim()).matches()) return true;
        return ticket(stand.getItemBySlot(EquipmentSlot.HEAD)) || ticket(stand.getItemBySlot(EquipmentSlot.MAINHAND));
    }

    private static boolean ticket(ItemStack stack) {
        if (stack.isEmpty()) return false;
        return Customize.skyBlockId(stack).equals(TICKET) || NAMED.matcher(Text.plain(stack.getHoverName()).trim()).matches()
                // Something else's Name Tag says what it is.
                || running && stack.is(Items.NAME_TAG) && Customize.skyBlockId(stack).isEmpty();
    }

    private static void draw() {
        Minecraft mc = Minecraft.getInstance();
        if (!enabled || TICKETS.isEmpty() || mc.level == null || mc.level != world || mc.player == null) return;
        float part = mc.getDeltaTracker().getGameTimeDeltaPartialTick(true);
        Vec3 eye = mc.player.getEyePosition(part);
        int c = Setting.Color.live(colour);
        float power = pulse ? .8f + .2f * (float) Math.sin(System.currentTimeMillis() / 260.0) : 1f;
        Vec3 nearest = null;
        for (Entity e : TICKETS) {
            // Picked up since the last tick.
            if (e.isRemoved()) continue;
            Vec3 at = e.getPosition(part).add(0, e instanceof ArmorStand ? 1 : e.getBbHeight() / 2 + .1, 0);
            double far = at.distanceTo(eye);
            if (nearest == null || far < nearest.distanceTo(eye)) nearest = at;
            // Grows a little with distance, or one across the palace would be a speck.
            double half = (.22 + Math.min(far, 80) * .006) * size / 100;
            AABB box = new AABB(at, at).inflate(half);
            top(Gizmos.cuboid(box.inflate(half * .7), GizmoStyle.fill(Draw.alpha(c, .10f * power))));
            top(Gizmos.cuboid(box.inflate(half * .3), GizmoStyle.fill(Draw.alpha(c, .16f * power))));
            top(Gizmos.cuboid(box, GizmoStyle.strokeAndFill(c, 2.5f, Draw.alpha(c, .34f * power))));
            if (distance && far > 4) top(Gizmos.billboardText(Math.round(far) + "m", at.add(0, half * 1.7 + .15 + far * .012, 0),
                    TextGizmo.Style.forColorAndCentered(0xFFFFFFFF).withScale((float) Math.max(.35, Math.min(far, 80) * .025))));
        }
        if (tracer && nearest != null) top(Gizmos.line(eye.add(mc.player.getViewVector(part).scale(.6)), nearest, Draw.alpha(c, .8f), 2.5f));
    }

    private static void top(GizmoProperties gizmo) { if (through) gizmo.setAlwaysOnTop(); }
}
