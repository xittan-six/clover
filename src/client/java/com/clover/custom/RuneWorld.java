package com.clover.custom;

import com.clover.SkyBlock;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.event.client.player.ClientPlayerBlockBreakEvents;
import net.fabricmc.fabric.api.event.player.AttackEntityCallback;
import net.minecraft.client.CameraType;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.particle.Particle;
import net.minecraft.client.particle.SingleQuadParticle;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.BlockParticleOption;
import net.minecraft.core.particles.DustParticleOptions;
import net.minecraft.core.particles.ItemParticleOption;
import net.minecraft.core.particles.ParticleOptions;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.data.AtlasIds;
import net.minecraft.resources.Identifier;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundSource;
import net.minecraft.tags.BlockTags;
import net.minecraft.util.RandomSource;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LightningBolt;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.decoration.ArmorStand;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.projectile.arrow.AbstractArrow;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * When runes play in the world: all the time for what is worn, along an arrow's flight, where a
 * mob you fought dies, and where a log or crop you broke was.
 *
 * It only watches what your game already knows and draws particles on your own screen. Nothing
 * is sent and nothing is pressed for you. Other Clover players' runes show on what they wear and
 * on their arrows; who killed a mob is not something the server says, so their weapon runes do not.
 */
final class RuneWorld {

    static boolean show = true, sounds = true;
    static final String NONE = "Off", HELD = "Weapons and tools", ALL = "All";
    /** Which of your own runes play while you look through your own eyes. */
    static String firstPerson = NONE;
    /** Whether shapes and items are made of the game's own dust and crumbs rather than Clover's dots and pictures. */
    static boolean plain;
    static double amount = 100;

    /** How far off other players' runes are drawn, and how long after a hit a death still counts as yours. */
    private static final double FAR = 40, NEAR = 12;
    private static final int HIT = 100, USED = 20;

    private static long tick;
    private static final Map<UUID, Double> PATHS = new HashMap<>();

    /** A rune with the level it was put on at. */
    record On(Runes.Rune rune, int level) {
    }

    private record Flight(On on, boolean mine, int since, Vec3 at) {
    }

    private record Hit(On on, long at, double x, double y, double z, double width, double height) {
    }

    private static final class Burst {
        final On on;
        final double x, y, z, width, height;
        int age;
        /** Played on purpose from the customizer. */
        boolean shown;

        Burst(On on, double x, double y, double z, double width, double height) {
            this.on = on;
            this.x = x;
            this.y = y;
            this.z = z;
            this.width = width;
            this.height = height;
        }
    }

    private static final Map<Integer, Flight> ARROWS = new HashMap<>();
    private static final Map<Integer, Hit> HITS = new HashMap<>();
    private static final Set<Integer> DEAD = new HashSet<>();
    private static final List<Burst> BURSTS = new ArrayList<>();
    private static final Map<BlockPos, BlockState> AIMED = new HashMap<>();
    private static final Map<BlockPos, Long> BROKEN = new HashMap<>();
    private static ClientLevel in;
    private static On using;
    private static long usedAt = -1000;

    private RuneWorld() {
    }

    static void init() {
        ClientTickEvents.END_CLIENT_TICK.register(RuneWorld::tick);
        AttackEntityCallback.EVENT.register((player, level, hand, entity, hit) -> {
            if (player == Minecraft.getInstance().player && entity instanceof LivingEntity) {
                On on = held(Runes.Fit.WEAPON);
                if (on != null) HITS.put(entity.getId(), hit(on, entity));
            }
            return InteractionResult.PASS;
        });
        ClientPlayerBlockBreakEvents.AFTER.register((level, player, pos, state) -> broke(pos, state));
    }

    private static Hit hit(On on, Entity e) {
        return new Hit(on, tick, e.getX(), e.getY(), e.getZ(), e.getBbWidth(), e.getBbHeight());
    }

    /** The rune on this item, if it is one that fits there, or null. */
    private static On rune(Player owner, ItemStack stack, Runes.Fit fit) {
        if (stack.isEmpty()) return null;
        Customize.Style s = owner == Minecraft.getInstance().player ? Customize.style(stack) : SharedLooks.style(owner.getUUID(), stack);
        Runes.Rune r = Runes.of(s);
        return r == null || r.fit() != fit ? null : new On(r, s.runeLevel);
    }

    private static On held(Runes.Fit fit) {
        LocalPlayer me = Minecraft.getInstance().player;
        return me == null || !on() ? null : rune(me, me.getMainHandItem(), fit);
    }

    private static boolean on() {
        return show && Customize.on();
    }

    /** Whether your own rune stays away because you are in first person. */
    private static boolean hidden(Runes.Fit fit) {
        return !firstPerson.equals(ALL) && Minecraft.getInstance().options.getCameraType().isFirstPerson() && (fit.worn() || firstPerson.equals(NONE));
    }

    private static void tick(Minecraft mc) {
        if (mc.level != in) {
            in = mc.level;
            ARROWS.clear();
            HITS.clear();
            DEAD.clear();
            BURSTS.clear();
            AIMED.clear();
            BROKEN.clear();
            PATHS.clear();
            endDemo(mc);
        }
        if (mc.level == null || mc.player == null || mc.isPaused()) return;
        tick++;
        demo(mc);
        if (on()) {
            for (Player p : mc.level.players()) worn(mc, p);
            arrows(mc);
            kills(mc);
            blocks(mc);
        }
        LocalPlayer me = mc.player;
        for (Iterator<Burst> i = BURSTS.iterator(); i.hasNext(); ) {
            Burst b = i.next();
            if (!b.shown && hidden(b.on.rune().fit())) {
                i.remove();
                continue;
            }
            if (!RuneFx.kill(b.on.rune(), b.age++, b.x, b.y, b.z, b.width, b.height, me.getX(), me.getY(), me.getZ(), new World(b.on.level()))) i.remove();
        }
    }

    // ── worn ─────────────────────────────────────────────────────────────────

    private static void worn(Minecraft mc, Player p) {
        boolean mine = p == mc.player;
        if (!mine && (SharedLooks.isEmpty() || p.distanceToSqr(mc.player) > FAR * FAR)) return;
        if (p.isInvisible() || p.isSpectator()) return;
        if (mine && hidden(Runes.Fit.CHEST)) return;
        On head = rune(p, p.getItemBySlot(EquipmentSlot.HEAD), Runes.Fit.HELMET);
        On chest = rune(p, p.getItemBySlot(EquipmentSlot.CHEST), Runes.Fit.CHEST);
        On feet = rune(p, p.getItemBySlot(EquipmentSlot.FEET), Runes.Fit.BOOTS);
        if (head == null && chest == null && feet == null) return;
        for (On on : new On[]{head, chest, feet}) if (on != null) wear(p, on);
    }

    private static void wear(Player p, On on) {
        double vx = p.getX() - p.xo, vy = p.getY() - p.yo, vz = p.getZ() - p.zo, d = Math.sqrt(vx * vx + vz * vz);
        // A warp is not a walk.
        if (d > 8) vx = vy = vz = d = 0;
        double path = on.rune().fit() == Runes.Fit.BOOTS ? PATHS.merge(p.getUUID(), d, Double::sum) : 0;
        RuneFx.worn(on.rune(), new RuneFx.Body(p.getX(), p.getY(), p.getZ(), vx, vy, vz, p.yBodyRot, p.getYHeadRot(),
                p.getBbHeight(), tick, path, home(on.rune().id(), SkyBlock.area())), new World(on.level()));
    }

    /** Whether this rune has its special look on the island you are on. */
    static boolean home(String rune, String area) {
        return switch (rune) {
            case "GRAND_SEARING" -> area.equals("Crimson Isle");
            case "GRAND_FREEZING" -> area.equals("Jerry's Workshop");
            case "GRAND_GARDENING" -> area.equals("Garden") || area.equals("The Farming Islands");
            case "GRAND_LEAFING" -> area.equals("The Park") || area.equals("Galatea");
            default -> false;
        };
    }

    // ── arrows ───────────────────────────────────────────────────────────────

    private static void arrows(Minecraft mc) {
        Set<Integer> alive = new HashSet<>();
        for (Entity e : mc.level.entitiesForRendering()) {
            if (!(e instanceof AbstractArrow arrow)) continue;
            int id = arrow.getId();
            alive.add(id);
            Flight f = ARROWS.get(id);
            if (f == null) {
                Player from = shooter(mc, arrow);
                ARROWS.put(id, new Flight(from == null ? null : rune(from, from.getMainHandItem(), Runes.Fit.BOW), from == mc.player, 0, arrow.position()));
                continue;
            }
            if (f.on() == null) continue;
            Vec3 now = arrow.position();
            if (now.distanceTo(f.at()) < 20 && !(f.mine() && hidden(Runes.Fit.BOW)))
                RuneFx.arrow(f.on().rune(), f.since(), f.at().x, f.at().y, f.at().z, now.x, now.y, now.z, new World(f.on().level()));
            ARROWS.put(id, new Flight(f.on(), f.mine(), f.since() + 1, now));
        }
        ARROWS.keySet().retainAll(alive);
    }

    /** Whose arrow it is: as the server says, or else whoever with a bow it appeared next to. */
    private static Player shooter(Minecraft mc, AbstractArrow arrow) {
        if (arrow.getOwner() != null) return arrow.getOwner() instanceof Player p ? p : null;
        Player best = null;
        double near = 9;
        for (Player p : mc.level.players()) {
            double d = p.getEyePosition().distanceToSqr(arrow.position());
            if (d < near && Runes.fit(p.getMainHandItem()) == Runes.Fit.BOW) {
                near = d;
                best = p;
            }
        }
        return best;
    }

    // ── kills ────────────────────────────────────────────────────────────────

    private static void kills(Minecraft mc) {
        On on = held(Runes.Fit.WEAPON);
        // An ability kills without a hit of its own, so a swing or a right click counts for a moment.
        if (on != null && mc.gui.screen() == null && (mc.options.keyAttack.isDown() || mc.options.keyUse.isDown() || mc.player.isSwinging())) {
            using = on;
            usedAt = tick;
        }
        if (HITS.isEmpty() && tick - usedAt > USED) {
            DEAD.clear();
            return;
        }
        Set<Integer> there = new HashSet<>();
        for (Entity e : mc.level.entitiesForRendering()) {
            if (!(e instanceof LivingEntity mob) || e == mc.player || e instanceof ArmorStand) continue;
            // Some of Hypixel's mobs are made as players; a real player's id is always a random one.
            if (e instanceof Player && e.getUUID().version() == 4) continue;
            int id = e.getId();
            there.add(id);
            Hit was = HITS.get(id);
            // An ability hurts without a hit of its own. Remembering it catches mobs that vanish as they die.
            if (mob.hurtTime > 0 && using != null && tick - usedAt <= USED && !mob.isDeadOrDying() && e.distanceToSqr(mc.player) < NEAR * NEAR) was = hit(using, e);
            if (was != null) HITS.put(id, new Hit(was.on(), was.at(), e.getX(), e.getY(), e.getZ(), e.getBbWidth(), e.getBbHeight()));
            if (!mob.isDeadOrDying() || !DEAD.add(id)) continue;
            HITS.remove(id);
            On by = was != null ? was.on() : tick - usedAt <= USED && e.distanceToSqr(mc.player) < NEAR * NEAR ? using : null;
            if (by != null) burst(new Burst(by, e.getX(), e.getY(), e.getZ(), e.getBbWidth(), e.getBbHeight()));
        }
        for (Iterator<Map.Entry<Integer, Hit>> i = HITS.entrySet().iterator(); i.hasNext(); ) {
            Map.Entry<Integer, Hit> h = i.next();
            Hit was = h.getValue();
            // Gone right after your hit, with no death shown: the server took it away as it died.
            boolean gone = !there.contains(h.getKey());
            if (gone && tick - was.at() <= USED && mc.player.distanceToSqr(was.x(), was.y(), was.z()) < NEAR * NEAR)
                burst(new Burst(was.on(), was.x(), was.y(), was.z(), was.width(), was.height()));
            if (gone || tick - was.at() > HIT) i.remove();
        }
        DEAD.retainAll(there);
    }

    /** A room cleared at once would bury the screen, so only so many play together. */
    private static void burst(Burst b) {
        if (BURSTS.size() < 12 && (b.shown || !hidden(b.on.rune().fit()))) BURSTS.add(b);
    }

    // ── blocks ───────────────────────────────────────────────────────────────

    /**
     * Your game does not always see a block go by itself: on some islands the server takes it
     * away. So the blocks you were breaking are remembered, and one that changes counts too.
     */
    private static void blocks(Minecraft mc) {
        if (held(Runes.Fit.AXE) == null && held(Runes.Fit.HOE) == null) {
            AIMED.clear();
            return;
        }
        for (Map.Entry<BlockPos, BlockState> e : Map.copyOf(AIMED).entrySet()) {
            BlockState now = mc.level.getBlockState(e.getKey());
            if (now.getBlock() != e.getValue().getBlock()) {
                AIMED.remove(e.getKey());
                broke(e.getKey(), e.getValue());
            }
        }
        if (mc.options.keyAttack.isDown() && mc.gui.screen() == null
                && mc.hitResult instanceof BlockHitResult at && at.getType() == HitResult.Type.BLOCK) {
            if (AIMED.size() > 8) AIMED.clear();
            AIMED.put(at.getBlockPos().immutable(), mc.level.getBlockState(at.getBlockPos()));
        } else if (!mc.options.keyAttack.isDown() && tick % 20 == 0) AIMED.clear();
        BROKEN.values().removeIf(t -> tick - t > 10);
    }

    private static void broke(BlockPos pos, BlockState state) {
        On axe = held(Runes.Fit.AXE), hoe = held(Runes.Fit.HOE);
        On on = axe != null && wood(state) ? axe : hoe != null && crop(state) ? hoe : null;
        if (on == null || BROKEN.put(pos.immutable(), tick) != null || hidden(on.rune().fit())) return;
        RuneFx.block(on.rune(), pos.getX() + .5, pos.getY() + .5, pos.getZ() + .5, new World(on.level()));
    }

    private static boolean wood(BlockState s) {
        String path = path(s);
        return s.is(BlockTags.LOGS) || path.endsWith("_wood") || path.endsWith("_log") || path.endsWith("_stem") && !path.startsWith("melon") && !path.startsWith("pumpkin");
    }

    private static final Set<String> CROPS = Set.of("wheat", "carrots", "potatoes", "beetroots", "nether_wart", "cocoa", "sugar_cane",
            "cactus", "melon", "pumpkin", "carved_pumpkin", "brown_mushroom", "red_mushroom", "brown_mushroom_block", "red_mushroom_block",
            "sunflower", "rose_bush", "torchflower", "torchflower_crop", "pitcher_crop");

    private static boolean crop(BlockState s) {
        return s.is(BlockTags.CROPS) || CROPS.contains(path(s));
    }

    private static String path(BlockState s) {
        return BuiltInRegistries.BLOCK.getKey(s.getBlock()).getPath();
    }

    // ── showing one on purpose ───────────────────────────────────────────────

    private static On demo;
    private static int demoAt;
    private static CameraType camera;
    private static Vec3 demoFrom, demoSpeed;

    /** Plays a rune where you stand, wherever you are, so it can be seen without a mob or a walk. */
    static void demo(Runes.Rune rune, int level) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null) return;
        endDemo(mc);
        demo = new On(rune, level);
        demoAt = 0;
        if (rune.fit().worn() && mc.options.getCameraType().isFirstPerson()) {
            camera = mc.options.getCameraType();
            // A tail is on your back and a face on your front; most others look right from either.
            mc.options.setCameraType(rune.fit() == Runes.Fit.BOOTS || rune.id().equals("PEAFOWL") || rune.id().equals("TURKEY")
                    ? CameraType.THIRD_PERSON_BACK : CameraType.THIRD_PERSON_FRONT);
        }
    }

    private static void endDemo(Minecraft mc) {
        demo = null;
        if (camera != null) mc.options.setCameraType(camera);
        camera = null;
    }

    private static void demo(Minecraft mc) {
        if (demo == null) return;
        LocalPlayer me = mc.player;
        int at = demoAt++;
        Vec3 look = Vec3.directionFromRotation(0, me.getYRot());
        Vec3 ahead = me.position().add(look.scale(3));
        switch (demo.rune().fit()) {
            case WEAPON -> {
                if (at % 40 == 0) {
                    Burst b = new Burst(demo, ahead.x, ahead.y, ahead.z, .6, 1.8);
                    b.shown = true;
                    burst(b);
                }
            }
            case BOW -> {
                if (at % 40 == 0) {
                    demoFrom = me.getEyePosition().add(look.scale(1)).add(0, -.1, 0);
                    demoSpeed = look.scale(1.1).add(0, .22, 0);
                }
                if (at % 40 < 26) {
                    Vec3 to = demoFrom.add(demoSpeed);
                    RuneFx.arrow(demo.rune(), at % 40, demoFrom.x, demoFrom.y, demoFrom.z, to.x, to.y, to.z, new World(demo.level()));
                    demoFrom = to;
                    demoSpeed = demoSpeed.scale(.99).add(0, -.03, 0);
                }
            }
            case AXE, HOE -> {
                if (at % 20 == 0) RuneFx.block(demo.rune(), ahead.x, ahead.y + 1, ahead.z, new World(demo.level()));
            }
            default -> {
                // Already playing if you are wearing it.
                EquipmentSlot slot = switch (demo.rune().fit()) {
                    case HELMET -> EquipmentSlot.HEAD;
                    case CHEST -> EquipmentSlot.CHEST;
                    default -> EquipmentSlot.FEET;
                };
                On worn = on() ? rune(me, me.getItemBySlot(slot), demo.rune().fit()) : null;
                if (worn == null || worn.rune() != demo.rune()) wear(me, demo);
            }
        }
        if (at >= (demo.rune().fit().worn() ? 160 : 119)) endDemo(mc);
    }

    // ── drawing in the world ─────────────────────────────────────────────────

    private record World(int level, ClientLevel in, RandomSource random) implements RuneFx.Out {
        World(int level) {
            this(level, Minecraft.getInstance().level, Minecraft.getInstance().level.getRandom());
        }

        @Override
        public float amount() {
            return (float) (amount / 100) * strength(level);
        }

        /** Whatever is right at your eyes would only be a blur over the screen. */
        private boolean blinding(double x, double y, double z) {
            Minecraft mc = Minecraft.getInstance();
            return mc.options.getCameraType().isFirstPerson() && mc.player.getEyePosition().distanceToSqr(x, y, z) < .5;
        }

        @Override
        public void bit(RuneFx.Bit b, int colour, double x, double y, double z, double vx, double vy, double vz) {
            // Straight to the engine: the game's Particles setting would drop these, and runes have an amount of their own.
            if (!blinding(x, y, z)) Minecraft.getInstance().particleEngine.createParticle(b.made.apply(colour), x, y, z, vx, vy, vz);
        }

        @Override
        public void dot(int colour, float size, int life, double x, double y, double z, double vx, double vy, double vz) {
            // The game's dust fades in and out, so what is redrawn every other tick is left a little longer.
            if (plain) game(new DustParticleOptions(colour & 0xFFFFFF, Math.clamp(size / .085f, .35f, 3f)), 1, Math.max(6, life), x, y, z, vx, vy, vz);
            else add(Speck.sprite("clover:dot"), colour, size, life, 0, x, y, z, vx, vy, vz);
        }

        /** One of the game's own particles, kept to the speed and time the rune asks for. */
        private void game(ParticleOptions what, float scale, int life, double x, double y, double z, double vx, double vy, double vz) {
            if (blinding(x, y, z)) return;
            Particle p = Minecraft.getInstance().particleEngine.createParticle(what, x, y, z, 0, 0, 0);
            if (p == null) return;
            p.setParticleSpeed(vx, vy, vz);
            p.setLifetime(life);
            p.scale(scale);
        }

        @Override
        public void drop(int colour, float size, int life, float fall, double x, double y, double z, double vx, double vy, double vz) {
            if (plain) game(new BlockParticleOption(ParticleTypes.BLOCK, Blocks.REDSTONE_BLOCK.defaultBlockState()), 1, life, x, y, z, vx, vy, vz);
            else add(Speck.sprite("clover:dot"), colour, size, life, fall, x, y, z, vx, vy, vz);
        }

        @Override
        public void picture(String texture, float size, int life, float fall, double x, double y, double z, double vx, double vy, double vz) {
            if (plain) game(new ItemParticleOption(ParticleTypes.ITEM, item(texture)), Math.max(1, size / .09f), Math.max(6, life), x, y, z, vx, vy, vz);
            else add(Speck.sprite(texture), 0xFFFFFF, size, life, fall, x, y, z, vx, vy, vz);
        }

        private void add(TextureAtlasSprite sprite, int colour, float size, int life, float fall,
                         double x, double y, double z, double vx, double vy, double vz) {
            if (!blinding(x, y, z)) Minecraft.getInstance().particleEngine.add(new Speck(in, sprite, colour, size, life, fall, x, y, z, vx, vy, vz));
        }

        @Override
        public void sound(String id, float volume, float pitch) {
            SoundEvent s = sounds ? RuneWorld.sound(id) : null;
            LocalPlayer me = Minecraft.getInstance().player;
            if (s != null && me != null) in.playLocalSound(me.getX(), me.getY(), me.getZ(), s, SoundSource.PLAYERS, volume, pitch, false);
        }

        @Override
        public void lightning(double x, double y, double z) {
            Bolt bolt = new Bolt(in);
            bolt.setPos(x, y, z);
            in.addEntity(bolt);
            sound("entity.lightning_bolt.impact", .5f, 1f);
        }
    }

    /** The item a picture is of: "block/peony_top" is a peony. */
    static Item item(String texture) {
        return BuiltInRegistries.ITEM.getValue(Identifier.withDefaultNamespace(texture.substring(texture.indexOf('/') + 1).replace("_top", "")));
    }

    static float strength(int level) {
        return level <= 1 ? .45f : level == 2 ? .7f : 1f;
    }

    static SoundEvent sound(String id) {
        return BuiltInRegistries.SOUND_EVENT.getValue(Identifier.withDefaultNamespace(id));
    }

    /**
     * The game's own lightning, for a third of a second. Its own tick would play thunder heard across the
     * whole island and light up the sky, which is far too much for every mob.
     */
    private static final class Bolt extends LightningBolt {
        private static int next = -7_300_000;
        private int left = 7;

        Bolt(ClientLevel level) {
            super(EntityTypes.LIGHTNING_BOLT, level);
            // Far below any id a server hands out, so it can never stand in for a real mob.
            setId(next--);
            setVisualOnly(true);
        }

        @Override
        public void tick() {
            if (left-- <= 0) discard();
            else if (left % 3 == 0) seed = random.nextLong();
        }
    }

    /** One picture in the air: a dot of a shape, or a whole item. */
    private static final class Speck extends SingleQuadParticle {
        private final Layer layer;

        Speck(ClientLevel level, TextureAtlasSprite sprite, int colour, float size, int life, float fall,
              double x, double y, double z, double vx, double vy, double vz) {
            super(level, x, y, z, sprite);
            layer = Layer.bySprite(sprite);
            quadSize = size;
            lifetime = Math.max(1, life);
            // The game takes a twenty-fifth of a particle's gravity off its speed each tick.
            gravity = fall * 25;
            friction = fall == 0 ? 1 : .98f;
            hasPhysics = fall != 0;
            xd = vx;
            yd = vy;
            zd = vz;
            setColor(((colour >> 16) & 255) / 255f, ((colour >> 8) & 255) / 255f, (colour & 255) / 255f);
        }

        static TextureAtlasSprite sprite(String texture) {
            Identifier id = Identifier.parse(texture);
            return Minecraft.getInstance().getAtlasManager().getAtlasOrThrow(texture.startsWith("item/") ? AtlasIds.ITEMS
                    : texture.startsWith("block/") ? AtlasIds.BLOCKS : AtlasIds.PARTICLES).getSprite(id);
        }

        /** Full size until its last few ticks, then away to nothing. The dots of a shape live too short to shrink. */
        @Override
        public float getQuadSize(float partial) {
            float left = lifetime - age - partial;
            return lifetime <= 4 || left >= 6 ? quadSize : quadSize * Math.max(0, left / 6);
        }

        @Override
        protected Layer getLayer() {
            return layer;
        }
    }
}
