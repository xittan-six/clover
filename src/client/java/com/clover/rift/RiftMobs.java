package com.clover.rift;

import com.clover.Text;
import com.clover.ui.Draw;
import com.clover.ui.Setting;
import com.mojang.authlib.properties.Property;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelRenderEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.core.component.DataComponents;
import net.minecraft.gizmos.GizmoStyle;
import net.minecraft.gizmos.Gizmos;
import net.minecraft.gizmos.TextGizmo;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.decoration.ArmorStand;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Base64;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.WeakHashMap;

/**
 * A small box round whoever the step in hand needs: the NPC to talk to, the mob to fight.
 *
 * Only what you can already see. Nothing behind a wall is boxed, named or counted, because
 * showing mobs through walls is against Hypixel's rules.
 */
final class RiftMobs {
    private RiftMobs() { }

    private static final int EVERY = 3;
    private static final double RANGE = 64;
    /** How far a name may float from the body it belongs to. */
    private static final double ASIDE = 1, BELOW = 3.5;
    private static final double GROW = .06;

    private static boolean boxes = true, names = true;
    private static int npcColour = 0xFF55FFA0, mobColour = 0xFFFF6B6B;
    private static double thickness = 2.5;

    /** Its box is kept relative to it, so it moves as smoothly as it does. */
    record Seen(Entity body, AABB box, String name, boolean npc) { }

    private static List<Seen> seen = List.of();
    private static Map<String, String> heads;
    /** By stack, so a skin is only decoded once. */
    private static final Map<ItemStack, String> skins = new WeakHashMap<>();
    private static int ticks;

    static List<Setting> settings() {
        return List.of(
                new Setting.Section("Quest mobs and NPCs", "Only while you can see them."),
                new Setting.Toggle("Boxes", "A small box around who the step needs.", () -> boxes, v -> boxes = v),
                new Setting.Toggle("Names on boxes", "Who it is and how far.", () -> names, v -> names = v),
                new Setting.Color("NPC colour", "People to talk to.", () -> npcColour, v -> npcColour = v),
                new Setting.Color("Mob colour", "Things to fight or catch.", () -> mobColour, v -> mobColour = v),
                new Setting.Slider("Box thickness", "How thick the outline is.", 1, 6, .5, () -> thickness, v -> thickness = v, "px"));
    }

    static void init() {
        ClientTickEvents.END_CLIENT_TICK.register(RiftMobs::tick);
        LevelRenderEvents.BEFORE_GIZMOS.register(ctx -> draw());
    }

    /** Who the step needs that is in view, nearest first. */
    static List<Seen> seen() { return seen; }

    private static void tick(Minecraft mc) {
        RiftStep s = RiftGuide.enabled && mc.level != null && mc.player != null && RiftGuide.here() ? RiftGuide.current() : null;
        if (s == null) {
            seen = List.of();
            return;
        }
        if (++ticks % EVERY != 0) return;
        if (heads == null) heads = RiftStep.heads();
        Set<String> wanted = wanted(s);
        List<Seen> out = new ArrayList<>();
        Set<Entity> taken = new HashSet<>();
        for (Entity e : mc.level.entitiesForRendering()) {
            if (e == mc.player || e.distanceToSqr(mc.player) > RANGE * RANGE || person(e)) continue;
            Seen found = look(mc, e, wanted);
            if (found == null || !taken.add(found.body()) || !visible(mc, found.box().move(found.body().position()))) continue;
            out.add(found);
        }
        out.sort(java.util.Comparator.comparingDouble(f -> f.body().distanceToSqr(mc.player)));
        seen = List.copyOf(out);
    }

    /** The step's own list, whoever it says to talk to, and the names on its markers. */
    private static Set<String> wanted(RiftStep s) {
        Set<String> out = new LinkedHashSet<>(s.mobs());
        if (s.has("talk")) out.add(s.rule("talk"));
        // "Red" and "Effigy 1" are places, not names.
        if (!s.has("colors")) for (RiftStep.Place p : s.at()) if (p.label().chars().noneMatch(Character::isDigit)) out.add(p.label());
        return out;
    }

    /** Hypixel's NPCs are players too, but only a real one has a random id. */
    private static boolean person(Entity e) { return e instanceof Player && e.getUUID().version() == 4; }

    private static Seen look(Minecraft mc, Entity e, Set<String> wanted) {
        String head = head(e);
        if (head != null && wanted.contains(head)) {
            AABB box = e instanceof ArmorStand stand
                    ? AABB.ofSize(new Vec3(0, stand.isSmall() ? .95 : 1.7, 0), .65, .65, .65)
                    : e.getBoundingBox().move(e.position().scale(-1));
            return new Seen(e, box, head, false);
        }
        String text = Text.plain(e instanceof Player || e.hasCustomName() ? e.getName() : null);
        String kind = Text.plain(e.getType().getDescription());
        for (String name : wanted) {
            boolean named = says(text, name);
            // The eyes and an ordinary spider carry no name of their own.
            if (!named && !(kind.equals(name) && (name.equals("Spider") || name.equals("Silverfish")))) continue;
            boolean npc = named && !text.contains("❤") && !text.contains("[Lv");
            if (!(e instanceof ArmorStand stand)) return e.isInvisible() ? null : new Seen(e, e.getBoundingBox().move(e.position().scale(-1)), name, npc);
            LivingEntity body = under(mc, stand);
            if (body != null) return new Seen(body, body.getBoundingBox().move(body.position().scale(-1)), name, npc);
            double foot = stand.isMarker() ? -2.1 : 0;
            return new Seen(stand, new AABB(-.4, foot, -.4, .4, foot + 1.9, .4), name, npc);
        }
        return null;
    }

    /** The name as a word of its own: "Kat" is not in "Katana". */
    private static boolean says(String text, String name) {
        String in = text.toLowerCase(Locale.ROOT), of = name.toLowerCase(Locale.ROOT);
        for (int at = in.indexOf(of); at >= 0; at = in.indexOf(of, at + 1)) {
            int end = at + of.length();
            if ((at == 0 || !Character.isLetter(in.charAt(at - 1))) && (end == in.length() || !Character.isLetter(in.charAt(end)))) return true;
        }
        return false;
    }

    /** The body a floating name belongs to. */
    private static LivingEntity under(Minecraft mc, ArmorStand tag) {
        LivingEntity best = null;
        AABB around = new AABB(tag.position(), tag.position()).inflate(ASIDE, 0, ASIDE).expandTowards(0, -BELOW, 0).expandTowards(0, .5, 0);
        for (LivingEntity e : mc.level.getEntitiesOfClass(LivingEntity.class, around, e -> !(e instanceof ArmorStand) && e != mc.player && !person(e) && !e.isInvisible()))
            if (best == null || e.distanceToSqr(tag) < best.distanceToSqr(tag)) best = e;
        return best;
    }

    private static String head(Entity e) {
        if (!(e instanceof LivingEntity living)) return null;
        ItemStack stack = living.getItemBySlot(EquipmentSlot.HEAD);
        if (stack.isEmpty() || !stack.has(DataComponents.PROFILE)) return null;
        String name = skins.computeIfAbsent(stack, s -> {
            for (Property skin : s.get(DataComponents.PROFILE).partialProfile().properties().get("textures")) try {
                String text = new String(Base64.getDecoder().decode(skin.value()), StandardCharsets.UTF_8);
                for (Map.Entry<String, String> h : heads.entrySet()) if (text.contains(h.getKey())) return h.getValue();
            } catch (IllegalArgumentException ignored) {
                // Not a skin at all.
            }
            return "";
        });
        return name.isEmpty() ? null : name;
    }

    /** Whether any of it can be seen from where you stand: its top, middle or foot. */
    private static boolean visible(Minecraft mc, AABB box) {
        Vec3 eye = mc.player.getEyePosition(), mid = box.getCenter();
        for (double y : new double[]{box.maxY - .1, mid.y, box.minY + .1})
            if (mc.level.clip(new ClipContext(eye, new Vec3(mid.x, y, mid.z), ClipContext.Block.VISUAL, ClipContext.Fluid.NONE, mc.player)).getType() == HitResult.Type.MISS) return true;
        return false;
    }

    private static void draw() {
        Minecraft mc = Minecraft.getInstance();
        if (!boxes || mc.player == null || !RiftGuide.enabled) return;
        float part = mc.getDeltaTracker().getGameTimeDeltaPartialTick(true);
        for (Seen s : seen) {
            if (s.body().isRemoved()) continue;
            Vec3 at = s.body().getPosition(part);
            AABB box = s.box().move(at).inflate(GROW);
            int c = Setting.Color.live(s.npc() ? npcColour : mobColour);
            Gizmos.cuboid(box, GizmoStyle.strokeAndFill(c, (float) thickness, Draw.alpha(c, .12f)));
            if (!names) continue;
            double far = Math.sqrt(s.body().distanceToSqr(mc.player));
            Gizmos.billboardText(s.name() + "  " + Math.round(far) + "m", new Vec3(at.x, box.maxY + .75, at.z),
                    TextGizmo.Style.forColorAndCentered(c).withScale((float) Math.max(.4, far * .03)));
        }
    }
}
