package com.clover.visual;

import com.clover.SkyBlock;
import com.clover.ui.Draw;
import com.clover.ui.Module;
import com.clover.ui.Setting;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelRenderEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.particles.ParticleType;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.gizmos.GizmoStyle;
import net.minecraft.gizmos.Gizmos;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.level.chunk.status.ChunkStatus;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * A glow round Ender Nodes in The End.
 *
 * Hypixel now makes a node a Purple Terracotta block, so those glow as soon as they are near.
 * Nodes used to look like the End Stone or Obsidian round them, told apart only by the portal and
 * witch particles sent a quarter of a block off each open face; that still counts as a node too.
 * The glow is part of the world, so a node behind other blocks stays hidden behind them.
 */
public final class EnderNodeGlow {
    private EnderNodeGlow() { }

    private static final double OFF_FACE = .25, SLACK = .02;
    /** Of each kind, so a stray particle or two never lights a block. */
    private static final int NEEDED = 3;
    private static final long FORGET_MS = 3_000;
    private static final int LAYERS = 4;
    /** How often to look for node blocks. */
    private static final int SCAN_TICKS = 10;
    private static final String BOTH = "Glow and outline", GLOW = "Glow only", OUTLINE = "Outline only", SOLID = "Solid block";

    private static final class Node {
        final BlockState block;
        int portal, witch;
        long seen;
        Node(BlockState block) { this.block = block; }
        boolean lit() { return portal >= NEEDED && witch >= NEEDED; }
    }

    private static boolean enabled = true, pulse = true;
    private static int colour = 0xFFC45CFF;
    private static double strength = 85, size = 18, thickness = 2.5, pulseSpeed = 100, pulseDepth = 40, reach = 48;
    private static String style = BOTH;
    private static boolean matchOutline = true, fade;
    private static int outlineColour = 0xFFFFFFFF;
    private static final Map<BlockPos, Node> nodes = new HashMap<>();
    private static final Set<BlockPos> blocks = new HashSet<>();
    private static Object world;
    private static int untilScan;

    public static Module module() {
        return new Module("visual.enderNodes", "Ender Node Glow", "Makes Ender Nodes glow in The End.", "The End",
                () -> enabled, v -> { enabled = v; clear(); }, List.of(
                new Setting.Section("Look", "What a node looks like."),
                new Setting.Choice("Style", "How a node is marked.", List.of(BOTH, GLOW, OUTLINE, SOLID), () -> style, v -> style = v),
                new Setting.Color("Glow colour", "The light on and around the block.", () -> colour, v -> colour = v),
                new Setting.Slider("Strength", "How bright the glow is.", 10, 100, 5, () -> strength, v -> strength = v, "%"),
                new Setting.Slider("Glow size", "How far the glow reaches off the block.", 0, 60, 2, () -> size, v -> size = v, "%"),
                new Setting.Section("Outline", "The line along the block's edges."),
                new Setting.Toggle("Match the glow", "The outline uses the glow colour.", () -> matchOutline, v -> matchOutline = v),
                new Setting.Color("Outline colour", "Used when it does not match the glow.", () -> outlineColour, v -> outlineColour = v),
                new Setting.Slider("Outline thickness", "How thick the line is.", 1, 8, .5, () -> thickness, v -> thickness = v, "px"),
                new Setting.Section("Animation"),
                new Setting.Toggle("Pulse", "The glow slowly breathes.", () -> pulse, v -> pulse = v),
                new Setting.Slider("Pulse speed", "How fast it breathes.", 25, 300, 25, () -> pulseSpeed, v -> pulseSpeed = v, "%"),
                new Setting.Slider("Pulse depth", "How far it dims each time.", 10, 90, 5, () -> pulseDepth, v -> pulseDepth = v, "%"),
                Setting.Section.advanced("Which nodes glow."),
                new Setting.Slider("Range", "Nodes further away than this do not glow.", 8, 96, 4, () -> reach, v -> { reach = v; untilScan = 0; }, " blocks"),
                new Setting.Toggle("Fade with distance", "Nodes far away glow more softly.", () -> fade, v -> fade = v)));
    }

    public static void init() {
        ClientTickEvents.END_CLIENT_TICK.register(EnderNodeGlow::tick);
        LevelRenderEvents.BEFORE_GIZMOS.register(ctx -> draw());
    }

    /** Every particle the server sends, from ServerParticlesMixin. */
    public static void particle(ParticleType<?> type, double x, double y, double z) {
        if (!enabled || !SkyBlock.end()) return;
        boolean portal = type == ParticleTypes.PORTAL;
        if (!portal && type != ParticleTypes.WITCH) return;
        Minecraft mc = Minecraft.getInstance();
        BlockPos at = BlockPos.containing(x, y, z);
        double[] in = {x - at.getX(), y - at.getY(), z - at.getZ()};
        for (Direction side : Direction.values()) {
            // How far the particle is from the block on this side of it.
            double part = in[side.getAxis().ordinal()];
            double gap = side.getAxisDirection() == Direction.AxisDirection.POSITIVE ? 1 - part : part;
            if (Math.abs(gap - OFF_FACE) > SLACK) continue;
            BlockPos block = at.relative(side);
            if (!solid(mc, block)) continue;
            BlockState state = mc.level.getBlockState(block);
            // Particles still on their way when a node is mined must not light the bedrock left behind.
            if (state.is(Blocks.BEDROCK)) continue;
            Node node = nodes.get(block);
            if (node == null || node.block != state) nodes.put(block, node = new Node(state));
            if (portal) node.portal++; else node.witch++;
            node.seen = System.currentTimeMillis();
        }
    }

    private static boolean solid(Minecraft mc, BlockPos pos) {
        return mc.level != null && mc.level.getBlockState(pos).isCollisionShapeFullBlock(mc.level, pos);
    }

    private static boolean nodeBlock(BlockState state) {
        return state.is(Blocks.DYED_TERRACOTTA.purple());
    }

    private static void clear() {
        nodes.clear();
        blocks.clear();
        untilScan = 0;
    }

    /** Finds the node blocks near the player, skipping every section that holds none. */
    private static void scan(Minecraft mc) {
        blocks.clear();
        BlockPos me = mc.player.blockPosition();
        int far = (int) Math.ceil(reach);
        for (int cx = me.getX() - far >> 4; cx <= me.getX() + far >> 4; cx++)
            for (int cz = me.getZ() - far >> 4; cz <= me.getZ() + far >> 4; cz++) {
                LevelChunk chunk = mc.level.getChunkSource().getChunk(cx, cz, ChunkStatus.FULL, false);
                if (chunk == null) continue;
                LevelChunkSection[] sections = chunk.getSections();
                for (int i = 0; i < sections.length; i++) {
                    if (sections[i].hasOnlyAir() || !sections[i].maybeHas(EnderNodeGlow::nodeBlock)) continue;
                    int bottom = chunk.getSectionYFromSectionIndex(i) << 4;
                    for (int y = 0; y < 16; y++)
                        for (int z = 0; z < 16; z++)
                            for (int x = 0; x < 16; x++) {
                                if (!nodeBlock(sections[i].getBlockState(x, y, z))) continue;
                                BlockPos pos = new BlockPos((cx << 4) + x, bottom + y, (cz << 4) + z);
                                if (pos.closerThan(me, reach)) blocks.add(pos);
                            }
                }
            }
    }

    private static void tick(Minecraft mc) {
        if (mc.level != world) {
            world = mc.level;
            clear();
        }
        if (!enabled || mc.level == null || mc.player == null || !SkyBlock.end()) {
            clear();
            return;
        }
        if (--untilScan <= 0) {
            untilScan = SCAN_TICKS;
            scan(mc);
        }
        long now = System.currentTimeMillis();
        nodes.values().removeIf(node -> now - node.seen > FORGET_MS);
    }

    /** Every frame, so the glow is gone in the same frame as the block it was on. */
    private static void draw() {
        Minecraft mc = Minecraft.getInstance();
        if (!enabled || mc.level == null || mc.level != world || mc.player == null) return;
        // Mined: a node turns into bedrock.
        blocks.removeIf(pos -> !nodeBlock(mc.level.getBlockState(pos)));
        nodes.entrySet().removeIf(e -> mc.level.getBlockState(e.getKey()) != e.getValue().block);
        if (blocks.isEmpty() && nodes.isEmpty()) return;
        long now = System.currentTimeMillis();
        // Dips from full strength by the chosen depth, and back.
        float power = (float) (strength / 100);
        if (pulse) power *= 1 - (float) (pulseDepth / 100 * (.5 - .5 * Math.sin(now * pulseSpeed / 100 / 350.0)));
        Vec3 eye = mc.player.getEyePosition();
        for (BlockPos pos : blocks) glow(pos, eye, power);
        for (var e : nodes.entrySet())
            if (e.getValue().lit() && !blocks.contains(e.getKey())) glow(e.getKey(), eye, power);
    }

    private static void glow(BlockPos pos, Vec3 eye, float power) {
        double away = Math.sqrt(eye.distanceToSqr(Vec3.atCenterOf(pos)));
        if (away > reach + 1) return;
        if (fade) power *= 1 - .85f * (float) Math.min(1, away / reach);
        int light = Setting.Color.live(colour), edge = matchOutline ? light : Setting.Color.live(outlineColour);
        if (style.equals(SOLID)) {
            Gizmos.cuboid(new AABB(pos).inflate(.01), GizmoStyle.fill(Draw.alpha(light, power)));
            return;
        }
        // Shells that thin out as they widen read as light coming off the block.
        if (!style.equals(OUTLINE)) for (int i = 0; i < LAYERS; i++)
            Gizmos.cuboid(new AABB(pos).inflate(.01 + size / 100 * i / (LAYERS - 1)), GizmoStyle.fill(Draw.alpha(light, power * .42f / (i + 1))));
        if (!style.equals(GLOW))
            Gizmos.cuboid(new AABB(pos).inflate(.015), GizmoStyle.stroke(Draw.alpha(edge, Math.min(1f, power * 1.5f)), (float) thickness));
    }
}
