package com.clover.custom;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.client.renderer.entity.state.EntityRenderState;
import net.minecraft.client.renderer.entity.state.HumanoidRenderState;
import net.minecraft.client.renderer.entity.state.LivingEntityRenderState;
import net.minecraft.resources.Identifier;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import org.joml.Quaternionf;
import org.joml.Vector3f;

import java.util.ArrayList;
import java.util.List;

/**
 * A rune playing on the customizer's stage: on you for armour, on a zombie as it dies for a
 * weapon, on an arrow in flight for a bow, and on a log or some wheat for a tool.
 *
 * The world is behind the panel, so its particles would not be seen. This runs the same effects
 * (RuneFx) into a small list of its own and draws them flat, turned with the figure.
 */
final class RunePreview implements RuneFx.Out {

    private static final class Mote {
        /** The picture, or null for the game's dust, whose picture goes by its age. */
        String sprite;
        int colour, life, age;
        float size, fall;
        double x, y, z, ox, oy, oz, vx, vy, vz;
        /** Where a particle that flies in ends up. */
        double[] to;
    }

    private static final int LOOP = 56, DIES = 22;

    private final List<Mote> motes = new ArrayList<>();
    private final RandomSource random = RandomSource.create();
    private Runes.Rune playing;
    private int level = 3;
    private long last, tick;
    private double path, drift;
    private LivingEntity zombie;

    // How the scene is put on the screen.
    private double cx, floor, scale, sin, cos, tilt;

    /** Which way the figure stands when nobody is turning it, for the best view of the rune. */
    float turn(Runes.Rune r, Runes.Fit fit) {
        float sway = (float) Math.sin(System.currentTimeMillis() / 1500.0);
        if (r != null && (r.id().equals("PEAFOWL") || r.id().equals("TURKEY"))) return 165 + sway * 22;
        return switch (fit) {
            case BOOTS -> 118 + sway * 10;
            // Side on, so that it falls towards you and not out of the picture.
            case WEAPON -> 66 + sway * 8;
            default -> sway * 26;
        };
    }

    /** Plays it from the start, for when what it is made of has changed. */
    void restart() { playing = null; }

    void draw(GuiGraphicsExtractor g, Runes.Rune r, int level, Runes.Fit fit, ItemStack item, HumanoidRenderState you, float yaw,
              int x, int y, int w, int h) {
        if (r != playing) {
            playing = r;
            motes.clear();
            tick = 0;
            path = 0;
        }
        this.level = level;
        long now = System.currentTimeMillis();
        if (now - last > 400) last = now;
        while (now - last >= 50) {
            last += 50;
            step(fit);
        }
        float partial = (now - last) / 50f;

        cx = x + w / 2.0;
        // A chest or helmet rune reaches well past the body, and a trail needs the floor to run along.
        double tall = fit == Runes.Fit.HELMET ? 3.1 : fit == Runes.Fit.CHEST ? 2.6 : fit == Runes.Fit.WEAPON ? 2.9 : 2.5;
        scale = Math.min(w / (fit == Runes.Fit.CHEST ? 3.1 : 2.7), h / tall);
        floor = y + h - scale * (fit == Runes.Fit.BOOTS ? .42 : .3);
        double a = Math.toRadians(yaw);
        sin = Math.sin(a);
        cos = Math.cos(a);

        // Seen from a little above, and from further up for what lies on the ground.
        tilt = Math.toRadians(fit == Runes.Fit.BOOTS || r != null && r.id().equals("SNOWRIDER") ? 26 : fit.worn() || fit == Runes.Fit.WEAPON ? 8 : 0);

        g.enableScissor(x, y, x + w, y + h);
        try {
            motes(g, partial, false);
            g.nextStratum();
            figure(g, fit, item, you, yaw, partial, x, y, w, h);
            g.nextStratum();
            motes(g, partial, true);
        } finally {
            g.disableScissor();
        }
    }

    private void figure(GuiGraphicsExtractor g, Runes.Fit fit, ItemStack item, HumanoidRenderState you, float yaw, float partial, int x, int y, int w, int h) {
        long at = tick % LOOP;
        switch (fit) {
            case HELMET, CHEST, BOOTS -> {
                if (you == null) return;
                if (fit == Runes.Fit.BOOTS && playing != null) {
                    you.walkAnimationPos = (tick + partial) * .75f;
                    you.walkAnimationSpeed = .7f;
                }
                stand(g, you, yaw, x, y, w, h);
            }
            case WEAPON -> {
                Minecraft mc = Minecraft.getInstance();
                if (zombie == null && mc.level != null) {
                    zombie = EntityTypes.ZOMBIE.create(mc.level, EntitySpawnReason.COMMAND);
                    // Drawing it asks for its number, and one that never joins the world is not given any.
                    if (zombie != null) zombie.setId(-7_200_000);
                }
                if (zombie == null || playing != null && at > DIES + 14) return;
                EntityRenderState made = mc.getEntityRenderDispatcher().getRenderer(zombie).createRenderState(zombie, 1f);
                if (!(made instanceof LivingEntityRenderState state)) return;
                state.shadowPieces.clear();
                state.nameTag = null;
                state.lightCoords = 0xF000F0;
                state.deathTime = playing == null || at < DIES ? 0 : at - DIES + partial;
                state.hasRedOverlay = playing != null && at >= DIES;
                stand(g, state, yaw, x, y, w, h);
            }
            case BOW -> {
                double[] p = arrow(at + partial), q = arrow(at + partial + 1);
                float angle = (float) Math.atan2(-(q[1] - p[1]), q[0] - p[0]);
                icon(g, new ItemStack(Items.ARROW), cx + p[0] * scale, floor - p[1] * scale, scale * .55, angle + Mth.PI / 4);
            }
            default -> {
                if (playing != null && at % 28 > 18) return;
                icon(g, new ItemStack(fit == Runes.Fit.AXE ? Items.OAK_LOG : Items.WHEAT), cx, floor - scale * .95, scale * .85, 0);
            }
        }
    }

    private void stand(GuiGraphicsExtractor g, LivingEntityRenderState state, float yaw, int x, int y, int w, int h) {
        state.bodyRot = 180f + yaw;
        state.yRot = 0;
        state.xRot = 0;
        // The figure is centred in its box, so the box is lined up for its feet to be on the floor.
        float up = (float) ((floor - (y + h / 2.0)) / scale);
        g.entity(state, (float) scale, new Vector3f(0, up, 0), new Quaternionf().rotateZ((float) Math.PI).rotateX((float) -tilt), new Quaternionf(), x, y, x + w, y + h);
    }

    private static void icon(GuiGraphicsExtractor g, ItemStack stack, double x, double y, double size, float angle) {
        g.pose().pushMatrix();
        g.pose().translate((float) x, (float) y);
        g.pose().rotate(angle);
        g.pose().scale((float) (size / 16), (float) (size / 16));
        g.fakeItem(stack, -8, -8);
        g.pose().popMatrix();
    }

    /** Where the arrow is on its way across the stage: left to right, up and over. */
    private static double[] arrow(double at) {
        double k = at / LOOP * 1.25;
        return new double[]{-1.75 + k * 3.5, .75 + Math.sin(Math.min(1.2, k) * Math.PI) * .75};
    }

    // ── the scene, twenty times a second ─────────────────────────────────────

    private void step(Runes.Fit fit) {
        long at = tick % LOOP;
        // Walking on the spot: the ground, and what is dropped on it, goes by instead.
        drift = fit == Runes.Fit.BOOTS ? .085 : 0;
        motes.removeIf(m -> ++m.age >= m.life);
        for (Mote m : motes) {
            m.ox = m.x;
            m.oy = m.y;
            m.oz = m.z;
            if (m.to != null) {
                double k = 1 - (double) m.age / m.life;
                m.x = m.to[0] + m.vx * k;
                m.y = m.to[1] + m.vy * k;
                m.z = m.to[2] + m.vz * k;
                continue;
            }
            m.vy -= m.fall;
            m.x += m.vx;
            m.y = Math.max(m.life <= 4 ? -9 : .02, m.y + m.vy);
            m.z += m.vz - drift;
            if (m.life > 4) {
                m.vx *= .94;
                m.vy *= .97;
                m.vz *= .94;
            }
        }
        if (playing != null) {
            switch (fit) {
                case HELMET, CHEST -> RuneFx.worn(playing, new RuneFx.Body(0, 0, 0, 0, 0, 0, 0, 0, 1.8, tick, 0, false), this);
                case BOOTS -> {
                    path += .16;
                    RuneFx.worn(playing, new RuneFx.Body(0, 0, 0, 0, 0, .16, 0, 0, 1.8, tick, path, false), this);
                }
                case WEAPON -> {
                    if (at < DIES) break;
                    // Whoever killed it stands towards you, so what flies to them flies at the glass.
                    if (at == DIES) over = false;
                    if (!over) over = !RuneFx.kill(playing, (int) at - DIES, 0, 0, 0, .6, 1.8, 1.1, 0, 1.4, this);
                }
                case BOW -> {
                    double[] p = arrow(at), q = arrow(at + 1);
                    if (at < LOOP - 2) RuneFx.arrow(playing, (int) at, p[0], p[1], 0, q[0], q[1], 0, this);
                }
                default -> {
                    if (at % 28 == 18) RuneFx.block(playing, 0, .95, 0, this);
                }
            }
        }
        tick++;
    }

    private boolean over;

    // ── drawing ──────────────────────────────────────────────────────────────

    private void motes(GuiGraphicsExtractor g, float partial, boolean front) {
        for (Mote m : motes) {
            double x = Mth.lerp(partial, m.ox, m.x), y = Mth.lerp(partial, m.oy, m.y), z = Mth.lerp(partial, m.oz, m.z);
            double depth = z * cos + x * sin;
            if (depth > 0 != front) continue;
            float left = m.life - m.age - partial, shrink = m.life <= 4 || left >= 5 ? 1 : Math.max(0, left / 5);
            double size = m.size * 2 * scale * shrink;
            if (size < .4) continue;
            g.pose().pushMatrix();
            g.pose().translate((float) (cx + (x * cos - z * sin) * scale), (float) (floor - (y * Math.cos(tilt) - depth * Math.sin(tilt)) * scale));
            g.pose().scale((float) (size / 16), (float) (size / 16));
            String sprite = m.sprite != null ? m.sprite : "textures/particle/generic_" + Math.clamp(7 - (int) ((m.age + partial) * 8 / m.life), 0, 7) + ".png";
            g.blit(RenderPipelines.GUI_TEXTURED, Identifier.parse(sprite), -8, -8, 0f, 0f, 16, 16, 16, 16, m.colour);
            g.pose().popMatrix();
        }
    }

    private Mote add(String sprite, int colour, float size, int life, float fall, double x, double y, double z, double vx, double vy, double vz) {
        Mote m = new Mote();
        m.sprite = sprite;
        m.colour = 0xFF000000 | colour;
        m.size = size;
        m.life = life;
        m.fall = fall;
        m.x = m.ox = x;
        m.y = m.oy = y;
        m.z = m.oz = z;
        m.vx = vx;
        m.vy = vy;
        m.vz = vz;
        if (motes.size() < 900) motes.add(m);
        return m;
    }

    @Override
    public float amount() {
        return RuneWorld.strength(level);
    }

    @Override
    public RandomSource random() {
        return random;
    }

    @Override
    public void bit(RuneFx.Bit b, int colour, double x, double y, double z, double vx, double vy, double vz) {
        String sprite = b == RuneFx.Bit.ENCHANT ? "sga_" + (char) ('a' + random.nextInt(26)) : b.sprite;
        int c = b.tint == 0 ? colour : b.tint;
        // The game reads a note's sideways speed as its pitch, and colours it by that.
        if (b == RuneFx.Bit.NOTE) {
            c = Mth.hsvToRgb((float) vx % 1f, .8f, 1f);
            vx = 0;
        }
        int life = b.life + random.nextInt(6);
        Mote m = add("textures/particle/" + sprite + ".png", c, b.size * .62f, life, b.fall, x, y, z, vx, vy, vz);
        if (b.homing()) {
            m.to = new double[]{x, y, z};
            m.x = m.ox = x + vx;
            m.y = m.oy = y + vy;
            m.z = m.oz = z + vz;
        }
    }

    @Override
    public void dot(int colour, float size, int life, double x, double y, double z, double vx, double vy, double vz) {
        if (RuneWorld.plain) add(null, colour, size * 1.25f, Math.max(6, life), 0, x, y, z, vx, vy, vz);
        else add("clover:textures/particle/dot.png", colour, size, life, 0, x, y, z, vx, vy, vz);
    }

    @Override
    public void drop(int colour, float size, int life, float fall, double x, double y, double z, double vx, double vy, double vz) {
        if (RuneWorld.plain) add("textures/block/redstone_block.png", 0x999999, .05f, life, fall, x, y, z, vx, vy, vz);
        else add("clover:textures/particle/dot.png", colour, size, life, fall, x, y, z, vx, vy, vz);
    }

    @Override
    public void picture(String texture, float size, int life, float fall, double x, double y, double z, double vx, double vy, double vz) {
        // The game's item particles are crumbs, a quarter of the picture across.
        add("textures/" + texture + ".png", 0xFFFFFF, RuneWorld.plain ? size * .55f : size, life, fall, x, y, z, vx, vy, vz);
    }

    /** The stage is silent: it would play the same bark every three seconds. */
    @Override
    public void sound(String id, float volume, float pitch) {
    }

    @Override
    public void lightning(double x, double y, double z) {
        double px = 0, py = 3.4;
        while (py > 0) {
            double nx = py < .4 ? 0 : (random.nextDouble() - .5) * .5, ny = Math.max(0, py - .35);
            for (int i = 0; i < 6; i++) dot(i % 2 == 0 ? 0xFFFFFF : 0xBFD4FF, .05f, 10, x + px + (nx - px) * i / 6, y + py + (ny - py) * i / 6, z + .05, 0, 0, 0);
            px = nx;
            py = ny;
        }
    }
}
