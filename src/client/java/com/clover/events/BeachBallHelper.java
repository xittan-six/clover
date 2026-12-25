package com.clover.events;

import com.clover.SkyBlock;
import com.clover.ui.Draw;
import com.clover.ui.Module;
import com.clover.ui.Setting;
import com.mojang.authlib.properties.Property;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelRenderEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.core.component.DataComponents;
import net.minecraft.gizmos.GizmoPrimitives;
import net.minecraft.gizmos.Gizmos;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.decoration.ArmorStand;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;

/**
 * A circle on the ground where a thrown Bouncy Beach Ball comes down, for the Year of the Seal.
 *
 * Hypixel's ball is an armor stand wearing the ball as its head, known by the head's skin. The
 * circle is drawn over everything else, so a crowd standing on it does not hide it.
 */
public final class BeachBallHelper {
    private BeachBallHelper() { }

    private static final String LANDS = "Where it lands", UNDER = "Under the ball";
    private static final String ALL = "All balls", MINE = "Only mine";
    /** The skins of the ball and of the giant one, whose item and thrown ball may differ. */
    private static final String NORMAL = "2adf9d71367cd6e505fb48caaa5acdcdff2a09f66c488daf04d045ee0bf528e1";
    private static final List<String> GIANT = List.of("299ea120bd83d0c81a3c4627f5bce1b12fb03bcb57779c63dcc77e3f4ae8a793",
            "84bc6840f00d8ae486dad6e47e942c9d47e7a30c54947821eba7b8b16cc0f857");

    /** From an armor stand's feet to the underside of the head it wears. */
    private static final double HEAD = 1.45, SMALL_HEAD = .7;
    /** The ball bounces off a head, not the floor. */
    private static final double PLAYER = 1.8;
    private static final int DEEPEST = 64, POINTS = 48;
    /** As near as a ball just thrown is to who threw it. */
    private static final double THROWN = 4;
    /** Half a circle of the default size, in blocks. */
    private static final double RADIUS = .6, GIANT_TIMES = 2;

    private static final int SECOND = 20;
    /** Blocks a ball may drift up and down in a second without having been thrown, and ticks without moving before it is lying still. */
    private static final double BOB = .75;
    private static final int LYING = 6;

    private enum Kind { NONE, BALL, GIANT }

    private static final class Ball {
        final boolean giant, mine;
        final BallPath path = new BallPath();
        /** Where the circle belongs, and where it is on its way there. */
        Vec3 spot, shown;
        /** Its height over the last second, and when the server last moved it. */
        final double[] heights = new double[SECOND];
        long seen, movedAt;
        Vec3 last;

        /**
         * In the air, rather than lying or floating about somewhere: a thrown ball climbs or falls
         * more in any second, even over the top, than a decoration bobs.
         */
        boolean thrown(Vec3 at) {
            if (last == null || !last.equals(at)) movedAt = ticks;
            last = at;
            heights[(int) (seen++ % SECOND)] = at.y;
            double low = at.y, high = at.y;
            for (int i = 0; i < Math.min(seen, SECOND); i++) {
                low = Math.min(low, heights[i]);
                high = Math.max(high, heights[i]);
            }
            return high - low > BOB && ticks - movedAt <= LYING;
        }
        Ball(boolean giant, boolean mine) { this.giant = giant; this.mine = mine; }
    }

    private static boolean enabled = true, turns = true;
    private static String where = LANDS, whose = ALL;
    private static int colour = 0xFFFFB02E, under = 0xFF4DFF88;
    private static double size = 100, thickness = 4, fill = 30;

    private static final Map<Integer, Ball> balls = new HashMap<>();
    /** By stack, so a skin is only decoded once. */
    private static final Map<ItemStack, Kind> kinds = new WeakHashMap<>();
    private static Object world;
    private static long ticks, drawnAt;

    public static Module module() {
        return new Module("events.beachBall", "Beach Ball Helper", "Circles the spot on the ground where a beach ball will land.",
                "Year of the Seal", () -> enabled, v -> { enabled = v; balls.clear(); }, List.of(
                new Setting.Section("Circle", "Only while a ball is in the air. It shows through players."),
                new Setting.Choice("Place", "The landing spot, or right below the ball.", List.of(LANDS, UNDER), () -> where, v -> where = v),
                new Setting.Choice("Whose balls", "Everyone's nearby, or only the ones you throw.", List.of(ALL, MINE), () -> whose, v -> whose = v),
                new Setting.Slider("Circle size", "How wide the circle is.", 50, 300, 10, () -> size, v -> size = v, "%"),
                new Setting.Section("Look"),
                new Setting.Color("Circle colour", "The circle on the ground.", () -> colour, v -> colour = v),
                new Setting.Toggle("Change when you're in it", "Another colour once you stand in the circle.", () -> turns, v -> turns = v),
                new Setting.Color("In the circle", "The colour while you stand in it.", () -> under, v -> under = v),
                new Setting.Slider("Line thickness", "How thick the ring is.", 1, 10, .5, () -> thickness, v -> thickness = v, "px"),
                new Setting.Slider("Fill", "How solid the inside is.", 0, 100, 5, () -> fill, v -> fill = v, "%")));
    }

    public static void init() {
        ClientTickEvents.END_CLIENT_TICK.register(BeachBallHelper::tick);
        LevelRenderEvents.BEFORE_GIZMOS.register(ctx -> draw());
    }

    private static void tick(Minecraft mc) {
        if (mc.level != world) {
            world = mc.level;
            balls.clear();
        }
        if (!enabled || mc.level == null || mc.player == null || !SkyBlock.here()) {
            balls.clear();
            return;
        }
        ticks++;
        for (Entity entity : mc.level.entitiesForRendering()) {
            if (!(entity instanceof ArmorStand stand) || balls.containsKey(stand.getId())) continue;
            Kind kind = kind(stand.getItemBySlot(EquipmentSlot.HEAD));
            if (kind != Kind.NONE) balls.put(stand.getId(), new Ball(kind == Kind.GIANT, thrownByMe(mc, stand)));
        }
        balls.keySet().removeIf(id -> !(mc.level.getEntity(id) instanceof ArmorStand stand)
                || kind(stand.getItemBySlot(EquipmentSlot.HEAD)) == Kind.NONE);
        balls.forEach((id, ball) -> follow(mc, (ArmorStand) mc.level.getEntity(id), ball));
    }

    private static Kind kind(ItemStack stack) {
        if (!stack.is(Items.PLAYER_HEAD)) return Kind.NONE;
        return kinds.computeIfAbsent(stack, s -> {
            var profile = s.get(DataComponents.PROFILE);
            if (profile == null) return Kind.NONE;
            for (Property skin : profile.partialProfile().properties().get("textures")) {
                String text;
                try {
                    text = new String(Base64.getDecoder().decode(skin.value()), StandardCharsets.UTF_8);
                } catch (IllegalArgumentException e) {
                    continue;
                }
                if (text.contains(NORMAL)) return Kind.BALL;
                if (GIANT.stream().anyMatch(text::contains)) return Kind.GIANT;
            }
            return Kind.NONE;
        });
    }

    /** Nothing says whose a ball is, so it is whoever was nearest when it appeared. */
    private static boolean thrownByMe(Minecraft mc, Entity ball) {
        double me = beside(mc.player, ball);
        if (me > THROWN) return false;
        for (Player other : mc.level.players()) if (other != mc.player && beside(other, ball) < me) return false;
        return true;
    }

    private static double beside(Entity a, Entity b) {
        return Math.hypot(a.getX() - b.getX(), a.getZ() - b.getZ());
    }

    private static void follow(Minecraft mc, ArmorStand stand, Ball ball) {
        // Where the server last said it is. What is drawn trails a few ticks behind that.
        Vec3 at = stand.getPositionCodec().getBase();
        if (stand.isPassenger() || at.distanceToSqr(stand.position()) > 64) at = stand.position();
        ball.path.add(ticks, at.x, at.y, at.z);
        if (!ball.thrown(at)) {
            ball.spot = ball.shown = null;
            return;
        }
        double head = stand.isSmall() ? SMALL_HEAD : HEAD;
        Vec3 below = ground(mc, stand, at.add(0, head, 0));
        Vec3 spot = below;
        if (where.equals(LANDS) && below != null) {
            // The ground there may be higher or lower than here, which moves the spot again.
            double floor = below.y;
            for (int i = 0; i < 3; i++) {
                BallPath.Landing landing = ball.path.landing(floor + PLAYER - head);
                if (landing == null) break;
                Vec3 there = ground(mc, stand, new Vec3(landing.x(), Math.max(at.y + head, floor + PLAYER), landing.z()));
                if (there == null) break;
                spot = there;
                if (Math.abs(there.y - floor) < .1) break;
                floor = there.y;
            }
        }
        ball.spot = spot;
    }

    /** The top of whatever is below, water included. */
    private static Vec3 ground(Minecraft mc, Entity ball, Vec3 from) {
        HitResult hit = mc.level.clip(new ClipContext(from, from.add(0, -DEEPEST, 0), ClipContext.Block.COLLIDER, ClipContext.Fluid.ANY, ball));
        return hit.getType() == HitResult.Type.MISS ? null : hit.getLocation();
    }

    private static void draw() {
        long now = System.nanoTime();
        double since = Math.min(.1, (now - drawnAt) / 1e9);
        drawnAt = now;
        if (balls.isEmpty()) return;
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null) return;
        Vec3 me = mc.player.getPosition(mc.getDeltaTracker().getGameTimeDeltaPartialTick(true));
        for (Ball ball : balls.values()) {
            if (ball.spot == null || whose.equals(MINE) && !ball.mine) continue;
            // Glides to a better guess, but a new throw or bounce starts where it belongs.
            ball.shown = ball.shown == null || ball.shown.distanceToSqr(ball.spot) > 16 ? ball.spot
                    : ball.shown.lerp(ball.spot, 1 - Math.exp(-since * 14));
            double radius = RADIUS * size / 100 * (ball.giant ? GIANT_TIMES : 1);
            boolean in = turns && Math.hypot(me.x - ball.shown.x, me.z - ball.shown.z) <= radius && Math.abs(me.y - ball.shown.y) < 3;
            int c = Setting.Color.live(in ? under : colour);
            circle(ball.shown.add(0, .03, 0), radius, c);
        }
    }

    private static void circle(Vec3 at, double radius, int c) {
        float line = (float) thickness;
        int inside = Draw.alpha(c, (float) (fill / 100));
        Gizmos.addGizmo((GizmoPrimitives out, float alpha) -> {
            Vec3[] ring = new Vec3[POINTS + 1];
            for (int i = 0; i <= POINTS; i++) {
                double turn = Math.PI * 2 * (i % POINTS) / POINTS;
                ring[i] = at.add(Math.cos(turn) * radius, 0, Math.sin(turn) * radius);
            }
            if (fill > 0) out.addTriangleFan(ring, inside);
            for (int i = 0; i < POINTS; i++) out.addLine(ring[i], ring[i + 1], c, line);
        }).setAlwaysOnTop();
    }
}
