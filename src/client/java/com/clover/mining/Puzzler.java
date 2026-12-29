package com.clover.mining;

import com.clover.SkyBlock;
import com.clover.Text;
import com.clover.ui.Draw;
import com.clover.ui.Module;
import com.clover.ui.Setting;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.message.v1.ClientReceiveMessageEvents;
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelRenderEvents;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.gizmos.GizmoStyle;
import net.minecraft.gizmos.Gizmos;
import net.minecraft.gizmos.TextGizmo;
import net.minecraft.network.chat.Component;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Solves the Puzzler's daily puzzle in the Dwarven Mines. His arrows are steps over the floor in front of him,
 * from the block in its middle, and the block they end on is the one to mine.
 */
public final class Puzzler {
    private Puzzler() { }

    private static final Pattern ARROWS = Pattern.compile("^\\[NPC] Puzzler: ([▲▶◀▼\\s\\uFE0E\\uFE0F]{4,})$"), SOLVED = Pattern.compile("^Puzzler gave you .+ for solving the puzzle!$");
    private static final BlockPos MIDDLE = new BlockPos(181, 195, 135);
    private static final long LASTS = 5 * 60_000;

    private static boolean enabled = true, trail = true, say = true;
    private static int colour = 0xFF5CE87B;

    private static BlockPos answer;
    private static List<BlockPos> path = List.of();
    private static BlockState was;
    private static Object world;
    private static long at;

    public static Module module() {
        return new Module("mining.puzzler", "Puzzler Solver", "Shows which block the Puzzler wants you to mine.", "Mining",
                () -> enabled, v -> { enabled = v; clear(); }, List.of(
                new Setting.Color("Colour", "The block to mine.", () -> colour, v -> colour = v),
                new Setting.Toggle("Show the way", "A line along the steps his arrows take.", () -> trail, v -> trail = v),
                new Setting.Toggle("Say it in chat", "Tells you how far the block is from the middle.", () -> say, v -> say = v),
                new Setting.Note("How to use it", () -> "Talk to the Puzzler in the Dwarven Mines and mine the block that lights up. He has a new puzzle each day.")));
    }

    public static void init() {
        ClientReceiveMessageEvents.GAME.register((message, overlay) -> { if (!overlay) chat(Text.plain(message).trim()); });
        ClientReceiveMessageEvents.GAME_CANCELED.register((message, overlay) -> { if (!overlay) chat(Text.plain(message).trim()); });
        ClientTickEvents.END_CLIENT_TICK.register(mc -> {
            if (answer == null) return;
            // Mined, left, or never got round to it.
            if (mc.level != world || mc.level == null || System.currentTimeMillis() - at > LASTS) clear();
            else if (mc.level.isLoaded(answer)) {
                BlockState now = mc.level.getBlockState(answer);
                if (was == null || was.isAir()) was = now;
                else if (now.isAir() || now.getBlock() != was.getBlock()) clear();
            }
        });
        LevelRenderEvents.BEFORE_GIZMOS.register(ctx -> draw());
    }

    private static void clear() {
        answer = null;
        path = List.of();
        was = null;
    }

    /** Every block the arrows pass, the last one being the answer. He faces the player, so his left is east. */
    static List<BlockPos> solve(String arrows) {
        List<BlockPos> out = new java.util.ArrayList<>(List.of(MIDDLE));
        for (char c : arrows.toCharArray()) {
            BlockPos p = out.getLast();
            switch (c) {
                case '▲' -> out.add(p.south());
                case '▼' -> out.add(p.north());
                case '◀' -> out.add(p.east());
                case '▶' -> out.add(p.west());
                default -> { }
            }
        }
        return out;
    }

    private static void chat(String line) {
        if (!enabled || !SkyBlock.here()) return;
        if (SOLVED.matcher(line).matches()) clear();
        Matcher m = ARROWS.matcher(line);
        Minecraft mc = Minecraft.getInstance();
        if (!m.matches() || mc.level == null) return;
        clear();
        path = solve(m.group(1));
        answer = path.getLast();
        world = mc.level;
        at = System.currentTimeMillis();
        if (!say) return;
        int up = answer.getZ() - MIDDLE.getZ(), left = answer.getX() - MIDDLE.getX();
        String where = (up == 0 ? "" : Math.abs(up) + (up > 0 ? " forward" : " back")) + (up != 0 && left != 0 ? " and " : "")
                + (left == 0 ? "" : Math.abs(left) + (left > 0 ? " left" : " right"));
        // After his own line, not before it.
        mc.schedule(() -> mc.gui.hud.getChat().addClientSystemMessage(Component.literal("Clover ").withStyle(ChatFormatting.GREEN)
                .append(Component.literal(where.isEmpty() ? "Mine the block in the middle." : "Mine the lit block, " + where + " from the middle.").withStyle(ChatFormatting.GRAY))));
    }

    private static void draw() {
        Minecraft mc = Minecraft.getInstance();
        if (answer == null || mc.level == null || mc.level != world || mc.player == null) return;
        int c = Setting.Color.live(colour);
        float power = .75f + .25f * (float) Math.sin(System.currentTimeMillis() / 230.0);
        if (trail) for (int i = 1; i < path.size(); i++)
            Gizmos.line(top(path.get(i - 1)), top(path.get(i)), Draw.alpha(c, .55f), 3f);
        AABB box = new AABB(answer).inflate(.004);
        Gizmos.cuboid(box, GizmoStyle.strokeAndFill(c, 3f, Draw.alpha(c, .6f * power)));
        Gizmos.cuboid(new AABB(answer).inflate(.05), GizmoStyle.fill(Draw.alpha(c, .16f * power)));
        Gizmos.billboardText("Mine this", Vec3.atCenterOf(answer).add(0, 1.05, 0), TextGizmo.Style.forColorAndCentered(0xFFFFFFFF).withScale(.4f));
    }

    private static Vec3 top(BlockPos p) { return new Vec3(p.getX() + .5, p.getY() + 1.03, p.getZ() + .5); }
}
