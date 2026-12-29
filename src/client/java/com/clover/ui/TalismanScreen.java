package com.clover.ui;

import com.clover.SkyBlock;
import com.clover.SkyBlock.Mode;
import com.clover.Text;
import com.clover.ask.Answer;
import com.clover.ask.TalismanBag;
import com.clover.ask.Talismans;
import com.clover.ask.Talismans.Ease;
import com.clover.ask.Talismans.Step;
import com.clover.craft.Recipes;
import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.ConfirmLinkScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.CharacterEvent;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;

import java.net.URI;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/** Every talisman from the easiest to the hardest, for either kind of profile. A click opens one up into the steps to get it. */
public final class TalismanScreen extends Screen {
    private static final int HEAD = 32, PAD = 12, WIDEST = 500;
    private static final String[] SORTS = {"Easiest first", "Best value"};
    private static final String BASICS = "?";

    // Kept for the session, so a look at a recipe doesn't lose your place.
    private static String query = "", open;
    private static int sort;
    private static boolean owned, basics;

    private final Font font = CloverFont.get();
    private final Screen parent;
    private final Anim glide = new Anim(), searchHover = new Anim(), barHot = new Anim();
    private final Map<String, Anim> hovers = new HashMap<>();
    private final Draw.Caret caret = new Draw.Caret();
    private final Chrome.Tip tip = new Chrome.Tip();
    /** The profile being played, or the other kind when that was picked. */
    private Mode mode = SkyBlock.mode();
    private Talismans.Guide guide;
    private int scroll;
    /** One to bring into view once it is laid out. */
    private String show;

    private interface Paint { void at(GuiGraphicsExtractor g, int y, boolean hot); }
    private record Block(int x, int y, int w, int h, Paint paint, Runnable click, String hint, String id) { }
    private List<Block> blocks = List.of();
    private int laidW = -1, tall;

    private record Spot(int x, int y, int w, int h, Runnable run) { }
    private final List<Spot> spots = new ArrayList<>();
    private boolean dragging;
    private int grab;

    public TalismanScreen(Screen parent, String id) {
        super(Component.literal("Talisman Guide"));
        this.parent = parent;
        if (id != null) {
            open = show = id;
            query = "";
            sort = 0;
        }
    }

    /** Its name's own colour, light enough to read. */
    public static int colour(String id) {
        Recipes.Entry e = Recipes.known(id);
        return Draw.lerp(Text.colourOf(e.name(), e.plain()), 0xFFFFFFFF, .28f);
    }

    // -- geometry ----------------------------------------------------------------------

    private int pw() { return Math.min(Theme.panelW(width), WIDEST + PAD * 2); }
    private int ph() { return Theme.panelH(height); }
    private int px() { return (width - pw()) / 2; }
    private int py() { return Theme.panelY(height); }
    private int left() { return px() + PAD; }
    private int inner() { return pw() - PAD * 2; }
    private int top() { return py() + HEAD + 44; }
    private int room() { return py() + ph() - PAD + 4 - top(); }
    private int maxScroll() { return Math.max(0, tall - room()); }

    // -- laying out --------------------------------------------------------------------

    private void lay() {
        Talismans.Guide now = TalismanBag.guide(mode);
        int w = inner() - 8;
        if (now == null || now == guide && laidW == w) return;
        guide = now;
        laidW = w;
        List<Block> out = new ArrayList<>();
        int y = basics(out, 2, w);
        if (guide.priceless) y = lines(out, "Clover can't reach today's prices, so this goes by getting everything yourself.", 0, y, w, Theme.neg()) + 3;
        String q = query.trim().toLowerCase(Locale.ROOT);
        List<Step> steps = new ArrayList<>(guide.steps);
        steps.removeIf(s -> s.owned() != owned && !(s.id().equals(open) && s.id().equals(show)));
        if (!q.isEmpty()) steps.removeIf(s -> !Recipes.known(s.id()).plain().toLowerCase(Locale.ROOT).contains(q) && !s.rarity().equals(q) && !guide.brief(s).toLowerCase(Locale.ROOT).contains(q));
        if (sort == 1) steps.sort(Comparator.comparingDouble(Step::value));
        if (owned) steps.sort(Comparator.comparingInt((Step s) -> -s.power()).thenComparing(s -> Recipes.known(s.id()).plain()));
        Ease last = null;
        for (Step s : steps) {
            if (sort == 0 && !owned && s.ease() != last) {
                last = s.ease();
                Ease e = last;
                List<Step> same = steps.stream().filter(t -> t.ease() == e).toList();
                y = heading(out, e.label, same.size() + ", +" + same.stream().mapToInt(Step::gain).sum() + " power", y + 4, w);
            }
            y = row(out, s, y, w);
        }
        if (steps.isEmpty()) y = lines(out, !q.isEmpty() ? "No talisman matches that." : !owned ? "You have every talisman there is." : TalismanBag.seen() ? "Nothing here yet."
                : "Open your Accessory Bag once, every page of it, and what you have shows up here.", 2, y + 6, w - 4, Theme.muted());
        blocks = out;
        tall = y + 2;
        if (show != null) {
            for (Block b : out) if (show.equals(b.id())) {
                scroll = b.y() - 20;
                glide.set(Math.clamp(scroll, 0, maxScroll()));
            }
            show = null;
        }
        scroll = Math.clamp(scroll, 0, maxScroll());
    }

    private void redo() { laidW = -1; }

    private int lines(List<Block> out, String text, int x, int y, int w, int colour) {
        for (String l : Draw.wrap(font, text, w, 8)) {
            out.add(new Block(x, y, 0, 11, (g, at, hot) -> Draw.text(g, font, l, left() + x, at, colour), null, null, null));
            y += 11;
        }
        return y;
    }

    private int heading(List<Block> out, String text, String side, int y, int w) {
        out.add(new Block(0, y, w, 14, (g, at, hot) -> {
            Chrome.sectionLabel(g, font, text, left(), at + 2);
            Draw.textRight(g, font, side, left() + w - 2, at + 2, Theme.dim());
        }, null, null, null));
        return y + 15;
    }

    private int basics(List<Block> out, int y, int w) {
        List<String> says = new ArrayList<>();
        if (basics) {
            boolean alone = mode != Mode.NORMAL;
            for (String s : new String[]{
                    "Every talisman in your Accessory Bag gives Accessory Power: 3 for a common one, 5 uncommon, 8 rare, 12 epic, 16 legendary and 22 mythic. Pick a power at Maxwell in the Hub to turn that into stats.",
                    "Only the best of a family counts. A Speed Ring replaces the Speed Talisman, so an upgrade adds just the difference. The + beside each one here is that difference.",
                    alone ? "Start with the four the Combat Merchant sells, then the ones made from low collections. Quests and races come next: they cost nothing but time."
                            : "Start at the top and buy your way down. When a higher tier is no dearer than a lower one, the guide leaves the lower one out.",
                    alone ? "Raise every collection to IV before pushing one to IX. The early levels go fast, and most of them unlock a talisman."
                            : "Then switch to Best value, which weighs the cost against the power it adds. Upgrading one you have is often cheaper than a new family.",
                    "Slayer levels open many of the good ones, for both the recipe and wearing it. Zombie, spider and wolf come first.",
                    "A Recombobulator 3000 raises one by a rarity. Save them for epic and legendary ones, where that adds 4 and 6 power rather than 2.",
                    "Run out of slots? The bag grows with your Redstone collection, and Jacobus in the Hub sells more."})
                says.add(s);
        }
        List<List<String>> wrapped = says.stream().map(s -> Draw.wrap(font, s, w - 30, 6)).toList();
        int h = 20 + (basics ? wrapped.stream().mapToInt(l -> l.size() * 10 + 5).sum() + 3 : 0);
        out.add(new Block(0, y, w, h, (g, at, hot) -> {
            Draw.roundedRect(g, left(), at, w, h, Theme.RADIUS_SM, Draw.alpha(Theme.accent(), hot ? .17f : .11f));
            Draw.chevron(g, left() + 10, at + 10, Theme.accent(), basics ? 1f : 0f);
            Draw.text(g, font, mode == Mode.NORMAL ? "How talismans work, and where to start" : "How talismans work, and where to start on " + mode.label, left() + 20, at + 6, Theme.text());
            int ty = at + 21;
            for (int i = 0; i < wrapped.size(); i++) {
                Draw.textRight(g, font, (i + 1) + ".", left() + 17, ty, Theme.accent());
                for (String l : wrapped.get(i)) { Draw.text(g, font, l, left() + 21, ty, Draw.lerp(Theme.muted(), Theme.text(), .5f)); ty += 10; }
                ty += 5;
            }
        }, () -> { basics = !basics; redo(); }, null, BASICS));
        return y + h + 5;
    }

    private int row(List<Block> out, Step s, int y, int w) {
        boolean wide = s.id().equals(open);
        String price = s.price(), gain = "+" + s.gain(), name = Recipes.known(s.id()).plain(), brief = guide.brief(s);
        int side = Math.max(font.width(price), font.width(gain) + 3) + 12, colour = colour(s.id());
        String fit = Draw.fit(font, name, w - 26 - side), under = Draw.fit(font, brief.isEmpty() ? s.rarity() : brief, w - 26 - side);
        int from = y;
        // The card behind all of it, whose height is known once the rest is laid out.
        int slot = out.size();
        out.add(null);
        int end = y + 24;
        if (wide) end = detail(out, s, end + 2, w) + 4;
        int h = end - from;
        out.set(slot, new Block(0, from, w, wide ? 24 : h, (g, at, hot) -> {
            Draw.roundedRect(g, left(), at, w, h, Theme.RADIUS_SM, hot || wide ? Theme.cardHot() : Theme.card());
            if (wide) Draw.roundedRect(g, left(), at + 4, 2, h - 8, 1, Theme.accent());
            g.item(Recipes.stack(s.id()), left() + 5, at + 4);
            Draw.text(g, font, fit, left() + 26, at + 3, colour);
            Draw.text(g, font, under, left() + 26, at + 13, Theme.dim());
            Draw.textRight(g, font, price, left() + w - 7, at + 3, s.owned() ? Theme.pos() : Theme.text());
            Draw.textRight(g, font, gain, left() + w - 7, at + 13, Theme.accent());
        }, () -> { open = wide ? null : s.id(); UiSounds.toggled(!wide); redo(); }, null, s.id()));
        return end + 3;
    }

    /** The steps, the parts, the family and the buttons, inside an opened row. */
    private int detail(List<Block> out, Step s, int y, int w) {
        int n = 1, soft = Draw.lerp(Theme.muted(), Theme.text(), .6f);
        for (String step : guide.how(s)) {
            String number = n++ + ".";
            int at_ = y;
            out.add(new Block(0, at_, 0, 10, (g, at, hot) -> Draw.textRight(g, font, number, left() + 22, at, Theme.accent()), null, null, null));
            y = lines(out, step, 27, y, w - 36, soft) + 2;
        }
        List<Answer.Row> parts = guide.parts(s);
        if (!parts.isEmpty()) y += 2;
        for (Answer.Row r : parts) {
            int value = font.width(r.value()) + 8;
            String name = Draw.fit(font, r.text(), w - 60 - value);
            List<String> sub = r.sub().isEmpty() ? List.of() : Draw.wrap(font, r.sub(), w - 62, 3);
            int h = Math.max(20, 14 + sub.size() * 10);
            out.add(new Block(10, y, w - 18, h, (g, at, hot) -> {
                Draw.roundedRect(g, left() + 10, at, w - 18, h, Theme.RADIUS_SM, hot ? Theme.hover() : Draw.alpha(Theme.bg(), .35f));
                g.item(Recipes.stack(r.icon()), left() + 13, at + (h - 16) / 2);
                int ty = at + (sub.isEmpty() ? 6 : 3);
                Draw.text(g, font, name, left() + 34, ty, colour(r.icon()));
                Draw.textRight(g, font, r.value(), left() + w - 14, ty, r.tone() == Answer.Tone.GOOD ? Theme.pos() : Theme.text());
                for (String l : sub) { ty += 10; Draw.text(g, font, l, left() + 34, ty, Theme.dim()); }
            }, r.click() == null ? null : () -> minecraft.gui.setScreen(new AskScreen(this, r.click().value() + (mode == SkyBlock.mode() ? "" : mode == Mode.NORMAL ? " on a normal profile" : " on ironman"))), null, null));
            y += h + 2;
        }
        List<String> family = Talismans.family(s.id());
        if (family.size() > 1) {
            y += 3;
            int x = 27;
            out.add(new Block(27, y, 0, 10, (g, at, hot) -> Draw.text(g, font, "Family", left() + 12, at + 5, Theme.dim()), null, null, null));
            x += font.width("Family") - 9;
            for (String id : family) {
                if (x + 20 > w) { x = 27 + font.width("Family") - 9; y += 20; }
                int fx = x;
                boolean me = id.equals(s.id());
                out.add(new Block(x, y, 18, 18, (g, at, hot) -> {
                    Draw.roundedRect(g, left() + fx, at, 18, 18, Theme.RADIUS_SM, hot ? Theme.hover() : Draw.alpha(Theme.bg(), .35f));
                    if (me) Draw.roundedRing(g, left() + fx, at, 18, 18, Theme.RADIUS_SM, Theme.accent());
                    g.item(Recipes.stack(id), left() + fx + 1, at + 1);
                }, me ? null : () -> pick(id), Recipes.known(id).plain(), null));
                x += 21;
            }
            y += 21;
        }
        y += 3;
        int x = 10;
        x = button(out, "Ask Clover", x, y, () -> minecraft.gui.setScreen(new AskScreen(this, Talismans.question(s.id(), mode))));
        if (!Recipes.of(s.id()).isEmpty()) x = button(out, "Recipe", x, y, () -> minecraft.gui.setScreen(new RecipeScreen(this, s.id())));
        x = button(out, "Wiki", x, y, () -> ConfirmLinkScreen.confirmLinkNow(this, URI.create(Talismans.wiki(s.id()))));
        // What the bag or the inventory shows needs no mark.
        if (!s.owned() || TalismanBag.marked(s.id())) button(out, s.owned() ? "I don't have this" : "I have this", x, y, () -> {
            TalismanBag.mark(s.id());
            TalismanBag.changed();
            open = null;
        });
        return y + 17;
    }

    private int button(List<Block> out, String label, int x, int y, Runnable run) {
        int bw = font.width(label) + 14;
        out.add(new Block(x, y, bw, 15, (g, at, hot) -> {
            Anim hover = hovers.computeIfAbsent(label, k -> new Anim());
            hover.to(hot ? 1 : 0, Theme.EASE_FAST);
            Chrome.button(g, font, hover, left() + x, at, bw, 15, label, false);
        }, run, null, null));
        return x + bw + 4;
    }

    /** Opens another of the family, or the one that takes its place when it isn't worth getting by itself. */
    private void pick(String id) {
        List<String> family = Talismans.family(id);
        for (int i = family.indexOf(id); i < family.size(); i++) {
            String next = family.get(i);
            Step to = guide.steps.stream().filter(s -> s.id().equals(next)).findFirst().orElse(null);
            if (to == null) continue;
            query = "";
            owned = to.owned();
            open = show = next;
            redo();
            return;
        }
    }

    // -- drawing -----------------------------------------------------------------------

    /** Labels side by side, the picked one lit. */
    private int tabs(GuiGraphicsExtractor g, String[] labels, int on, int x, int y, int mx, int my, java.util.function.IntConsumer pick) {
        for (int i = 0; i < labels.length; i++) {
            int w = font.width(labels[i]) + 14, n = i;
            boolean hot = Chrome.contains(x, y, w, 16, mx, my);
            Anim hover = hovers.computeIfAbsent("tab " + labels[i], k -> new Anim());
            hover.to(hot || i == on ? 1 : 0, Theme.EASE_FAST);
            Draw.roundedRect(g, x, y, w, 16, Theme.RADIUS_SM, i == on ? Draw.alpha(Theme.accent(), .24f) : hot ? Theme.cardHot() : Theme.card());
            if (i == on) Draw.roundedRing(g, x, y, w, 16, Theme.RADIUS_SM, Draw.alpha(Theme.accent(), .6f));
            Draw.textCentered(g, font, labels[i], x + w / 2, y + 4, Draw.lerp(Theme.muted(), Theme.text(), hover.value()));
            spots.add(new Spot(x, y, w, 16, () -> { pick.accept(n); scroll = 0; glide.set(0); redo(); }));
            x += w + 4;
        }
        return x;
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor g, int mx, int my, float delta) {
        lay();
        spots.clear();
        Chrome.backdrop(g, width, height, 1f);
        Chrome.panel(g, px(), py(), pw(), ph(), Theme.RADIUS_LG, Draw.alpha(Theme.surface(), Math.max(.9f, Theme.panelOpacity())));
        Chrome.motif(g, px(), py(), pw(), Theme.RADIUS_LG);
        Draw.textBold(g, font, "Talisman Guide", left() + 2, py() + 13, Theme.text());
        if (guide != null) {
            String have = guide.have + " of " + guide.families + " kinds, " + String.format(Locale.ROOT, "%,d of %,d power", guide.power, guide.most);
            int room = inner() - Draw.boldWidth(font, "Talisman Guide") - 14;
            Draw.textRight(g, font, Draw.fit(font, guide.waiting ? "Looking up prices…" : !TalismanBag.seen() ? "Open your Accessory Bag to hide what you have" : have, room), left() + inner() - 2, py() + 13, Theme.dim());
        }

        int sy = py() + HEAD - 4;
        searchHover.to(Chrome.contains(left(), sy, inner(), 20, mx, my) ? 1 : 0, Theme.EASE_FAST);
        Chrome.search(g, font, left(), sy, inner(), 20, query, "Search talismans, places or people", 1f, searchHover.value(), caret, true);
        if (!query.isEmpty()) spots.add(new Spot(left() + inner() - 18, sy, 18, 20, () -> search("")));

        // Stranded and Bingo can't trade either, so they stand in for Ironman while one is played.
        Mode other = SkyBlock.mode() == Mode.NORMAL ? Mode.IRONMAN : SkyBlock.mode();
        int ty = sy + 24, tx = tabs(g, new String[]{"Normal", other.label}, mode == Mode.NORMAL ? 0 : 1, left(), ty, mx, my, i -> mode = i == 0 ? Mode.NORMAL : other);
        tx = tabs(g, SORTS, owned ? -1 : sort, tx + 8, ty, mx, my, i -> { sort = i; owned = false; });
        tabs(g, new String[]{"Owned"}, owned ? 0 : -1, tx + 8, ty, mx, my, i -> owned = !owned);

        int top = top(), h = room();
        if (guide == null) Draw.text(g, font, "Reading up on talismans…", left(), top + 6, Theme.dim());
        int offset = Math.round(glide.to(scroll, 22f));
        boolean inside = my >= top && my < top + h;
        g.enableScissor(px() + 2, top, px() + pw() - 2, top + h);
        for (Block b : blocks) {
            int y = top + b.y() - offset;
            // An opened card reaches further down than the part of it that can be clicked.
            if (y > top + h || y + (b.id() != null ? 2000 : b.h()) < top) continue;
            boolean hot = b.click() != null && inside && Chrome.contains(left() + b.x(), y, b.w(), b.h(), mx, my);
            b.paint().at(g, y, hot);
            if (hot && b.hint() != null) tip.offer(b, b.hint());
            int from = Math.max(top, y), to = Math.min(top + h, y + b.h());
            if (b.click() != null && to > from) spots.add(new Spot(left() + b.x(), from, b.w(), to - from, b.click()));
        }
        g.disableScissor();
        if (maxScroll() > 0) {
            boolean over = Chrome.contains(px() + pw() - PAD - 4, top, 8, h, mx, my);
            Draw.scrollbar(g, px() + pw() - PAD - 1, top, h, maxScroll(), offset, barHot.to(over || dragging ? 1 : 0, Theme.EASE_FAST));
        }
        g.nextStratum();
        tip.draw(g, font, mx, my, width, height);
    }

    // -- input -------------------------------------------------------------------------

    private void search(String q) {
        query = q.length() > 40 ? q.substring(0, 40) : q;
        scroll = 0;
        glide.set(0);
        redo();
    }

    @Override
    public boolean mouseClicked(MouseButtonEvent event, boolean twice) {
        double x = event.x(), y = event.y();
        if (event.button() == 4) { onClose(); return true; }
        if (event.button() != InputConstants.MOUSE_BUTTON_LEFT) return super.mouseClicked(event, twice);
        if (maxScroll() > 0 && Chrome.contains(px() + pw() - PAD - 4, top(), 8, room(), x, y)) {
            int thumb = Draw.scrollbar(null, 0, top(), room(), maxScroll(), scroll, 0), size = Draw.scrollThumb(room(), maxScroll());
            dragging = true;
            grab = y >= thumb && y < thumb + size ? (int) y - thumb : size / 2;
            drag(y);
            return true;
        }
        for (Spot s : List.copyOf(spots)) if (Chrome.contains(s.x(), s.y(), s.w(), s.h(), x, y)) {
            s.run().run();
            return true;
        }
        return super.mouseClicked(event, twice);
    }

    private void drag(double y) {
        scroll = Draw.scrollFromThumb(top(), room(), maxScroll(), (int) y, grab);
        glide.set(scroll);
    }

    @Override
    public boolean mouseDragged(MouseButtonEvent event, double dx, double dy) {
        if (!dragging) return super.mouseDragged(event, dx, dy);
        drag(event.y());
        return true;
    }

    @Override
    public boolean mouseReleased(MouseButtonEvent event) {
        dragging = false;
        return super.mouseReleased(event);
    }

    @Override
    public boolean mouseScrolled(double mx, double my, double sx, double sy) {
        scroll = Math.clamp(scroll - Math.round(sy * 36), 0, maxScroll());
        return true;
    }

    @Override
    public boolean charTyped(CharacterEvent event) {
        if (event.codepoint() < 32 || query.isEmpty() && event.codepoint() == ' ') return true;
        search(query + Character.toString(event.codepoint()));
        return true;
    }

    @Override
    public boolean keyPressed(KeyEvent event) {
        if (event.key() == InputConstants.KEY_BACKSPACE) {
            if (!query.isEmpty()) search(event.hasControlDown() ? query.replaceFirst("\\S*\\s*$", "") : query.substring(0, query.offsetByCodePoints(query.length(), -1)));
            return true;
        }
        return super.keyPressed(event);
    }

    @Override
    public void onClose() { minecraft.gui.setScreen(parent); }

    @Override
    public boolean isPauseScreen() { return false; }
}
