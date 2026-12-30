package com.clover.ui;

import com.clover.Config;
import com.clover.SkyBlock;
import com.clover.Text;
import com.clover.ask.Answer;
import com.clover.ask.AskClover;
import com.clover.ask.Market;
import com.clover.ask.Wiki;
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
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletableFuture;

/** The question box, with the answer under it. Anything in an answer that leads somewhere can be clicked. */
public final class AskScreen extends Screen {
    private static final int HEAD = 32, PAD = 12, WIDEST = 460, LONGEST = 160;
    /** The small window: how wide, how far in, and how many rows of a section it shows before you ask for the rest. */
    private static final int SMALL = 256, SMALL_PAD = 8, STRIP = 7, FEW = 3;
    private static final String[] EXAMPLES = {"How do I get Glacial Scythe the fastest way?", "How much money would I make an hour farming carrots?",
            "What's the best crop to farm for money?", "How does Magic Find work?", "What does a Yeti drop?", "What's the drop chance of a Judgement Core?", "What are the easiest talismans to get?", "How much is a Recombobulator?", "Where is the Wool Weaver?"};
    private static final String[] EXAMPLE_ICONS = {"GLACIAL_SCYTHE", "CARROT_ITEM", "ENCHANTED_HAY_BALE", null, "BLUE_ICE_HUNK", "JUDGEMENT_CORE", "SPEED_TALISMAN", "RECOMBOBULATOR_3000", null};

    private final Font font = CloverFont.get();
    private final Screen parent;
    private final CompletableFuture<Void> ready;
    private final Deque<String> back = new ArrayDeque<>();
    private final Anim glide = new Anim(), searchHover = new Anim(), askHover = new Anim(), backHover = new Anim(), barHot = new Anim(), sizeHover = new Anim(), grow = new Anim(), stripHover = new Anim();
    private final Map<String, Anim> hovers = new HashMap<>();
    private final Draw.Caret caret = new Draw.Caret();
    private final Chrome.Tip tip = new Chrome.Tip();

    private String query = "", asked;
    private Answer answer;
    private int news, scroll, recall = -1;
    private long answeredAt;

    /** A line of the page: where it goes, and how to draw it. Laid out once for each answer and width. */
    private interface Paint { void at(GuiGraphicsExtractor g, int y, boolean hot); }
    private record Block(int x, int y, int w, int h, Paint paint, Answer.Act click, String hint, Runnable run) {
        Block(int x, int y, int w, int h, Paint paint, Answer.Act click, String hint) { this(x, y, w, h, paint, click, hint, null); }
        boolean leads() { return click != null || run != null; }
    }
    private List<Block> blocks = List.of();
    private int laidW = -1, tall;

    private record Spot(int x, int y, int w, int h, Runnable run) { }
    private final List<Spot> spots = new ArrayList<>();
    private boolean dragging, moving, settled;
    private int grab, grabX, grabY;
    /** The sections of this answer that were opened up. */
    private final Set<String> open = new HashSet<>();

    public AskScreen(Screen parent, String question) {
        super(Component.literal("Ask Clover"));
        this.parent = parent;
        ready = AskClover.ready();
        if (question != null && !question.isBlank()) {
            query = trimmed(question);
            asked = query.trim();
            AskClover.asked(asked);
        }
    }

    // -- asking ------------------------------------------------------------------------

    private static String trimmed(String q) { return q.length() > LONGEST ? q.substring(0, LONGEST) : q; }

    private void ask(String question, boolean remember) {
        if (question.isBlank()) return;
        if (remember && asked != null && !asked.equalsIgnoreCase(question.trim())) back.push(asked);
        query = trimmed(question.trim());
        asked = query;
        AskClover.asked(asked);
        recall = -1;
        answer = null;
        open.clear();
        scroll = 0;
        glide.set(0);
        laidW = -1;
    }

    private void back() {
        if (asked == null) return;
        if (!back.isEmpty()) {
            ask(back.pop(), false);
            return;
        }
        asked = null;
        answer = null;
        query = "";
        scroll = 0;
        glide.set(0);
        laidW = -1;
    }

    /** Works the answer out, and again whenever a price it was waiting for comes in. */
    private void think() {
        if (asked == null || !ready.isDone()) return;
        long now = System.currentTimeMillis();
        // Many prices can land together, so they're taken a few at a time.
        if (answer != null && (news == Market.news() || now - answeredAt < 200)) return;
        news = Market.news();
        answeredAt = now;
        answer = Wiki.answer(asked, Market.NOW);
        laidW = -1;
    }

    private void act(Answer.Act a) {
        switch (a.kind()) {
            case ASK -> ask(a.value(), true);
            case RECIPE -> minecraft.gui.setScreen(new RecipeScreen(this, a.value()));
            case GUIDE -> minecraft.gui.setScreen(new TalismanScreen(this, a.value().isEmpty() ? null : a.value()));
            case LINK -> ConfirmLinkScreen.confirmLinkNow(this, URI.create(a.value()));
            case COMMAND -> {
                minecraft.gui.setScreen(null);
                if (minecraft.getConnection() != null) minecraft.getConnection().sendCommand(a.value());
            }
        }
    }

    // -- geometry ----------------------------------------------------------------------

    private static boolean small() { return AskClover.compact(); }

    /** Between the two sizes, keeping the question and the answer. */
    private void resize() {
        AskClover.compact(!small());
        Config.save(com.clover.CloverClient.registry());
        laidW = -1;
        scroll = 0;
        glide.set(0);
        settled = false;
    }

    private int pad() { return small() ? SMALL_PAD : PAD; }
    private int pw() { return small() ? Math.min(width - 8, SMALL) : Math.min(Theme.panelW(width), WIDEST + PAD * 2); }
    private int ph() { return small() ? Math.round(grow.value()) : Theme.panelH(height); }
    private int px() { return small() ? Math.round((width - pw()) * AskClover.atX()) : (width - pw()) / 2; }
    /** Where it hangs from, so that it only grows downwards. It moves up when there is no room for the rest. */
    private int py() { return small() ? Math.clamp(Math.round((height - smallest()) * AskClover.atY()), 2, Math.max(2, height - ph() - 2)) : Theme.panelY(height); }
    private static int smallest() { return STRIP + 18 + SMALL_PAD; }
    private int most() { return Math.max(smallest(), Math.min(height - 8, Math.round(height * .62f))); }
    private int left() { return px() + pad(); }
    private int inner() { return pw() - pad() * 2; }
    private int top() { return small() ? py() + STRIP + 18 + 6 : py() + HEAD + 22; }
    private int room() { return py() + ph() - (small() ? 5 : PAD - 4) - top(); }
    /** The same once the window has its full height, so scrolling doesn't depend on how far it has grown. */
    private int fullRoom() { return small() ? Math.min(most(), STRIP + 18 + 6 + tall + 5) - STRIP - 18 - 6 - 5 : room(); }
    private int bar() { return px() + pw() - pad() - (small() ? 2 : 4); }
    private int maxScroll() { return Math.max(0, tall - fullRoom()); }

    // -- laying out --------------------------------------------------------------------

    private void lay() {
        int w = inner() - (small() ? 6 : 8);
        if (laidW == w) return;
        laidW = w;
        List<Block> out = new ArrayList<>();
        int y = small() ? asked == null ? smallWelcome(out, w) : answer == null ? 14 : smallAnswer(out, w) : asked == null ? welcome(out, w) : answer == null ? 0 : answer(out, w);
        blocks = out;
        tall = y;
        scroll = Math.clamp(scroll, 0, maxScroll());
    }

    private int welcome(List<Block> out, int w) {
        int y = 2;
        for (String line : Draw.wrap(font, "Ask how to get something, what it costs, what drops it, how something works, or anything else the SkyBlock wiki knows.", w, 3)) y = line(out, line, 0, y, Theme.muted());
        y = heading(out, "Try one", y + 8, w);
        for (int i = 0; i < EXAMPLES.length; i++) y = question(out, EXAMPLES[i], EXAMPLE_ICONS[i], y, w);
        List<String> recent = AskClover.recent();
        if (!recent.isEmpty()) {
            y = heading(out, "Asked before", y + 6, w);
            for (String q : recent) y = question(out, q, null, y, w);
        }
        return y;
    }

    // -- the small window ----------------------------------------------------------------

    private int smallWelcome(List<Block> out, int w) {
        List<String> recent = AskClover.recent(), show = recent.isEmpty() ? List.of(EXAMPLES).subList(0, FEW) : recent.subList(0, Math.min(FEW, recent.size()));
        int y = 0;
        for (String q : show) {
            out.add(new Block(0, y, w, 14, (g, at, hot) -> {
                if (hot) Draw.roundedRect(g, left(), at, w, 14, Theme.RADIUS_SM, Theme.cardHot());
                Draw.text(g, font, Draw.fit(font, q, w - 8), left() + 4, at + 3, hot ? Theme.text() : Theme.muted());
            }, new Answer.Act("", Answer.Kind.ASK, q), null));
            y += 14;
        }
        return y;
    }

    /** The short answer first, and what backs it up only as far as it is asked for. */
    private int smallAnswer(List<Block> out, int w) {
        boolean icon = answer.icon != null;
        int from = icon ? 20 : 2, y = 0;
        String title = Draw.fitBold(font, answer.title, w - from);
        out.add(new Block(0, 0, w, 16, (g, at, hot) -> {
            if (icon) g.item(Recipes.stack(answer.icon), left(), at);
            Draw.textBold(g, font, title, left() + from, at + 4, Theme.accent());
        }, null, null));
        y += 18;
        for (int i = 0; i < answer.says.size(); i++) {
            int colour = i == 0 ? Theme.text() : Theme.muted();
            // One long answer is still short enough here with the rest a click away.
            List<String> lines = Draw.wrap(font, answer.says.get(i), w - 4, open.contains("") ? 40 : i == 0 ? 6 : 2);
            for (String l : lines) y = line(out, l, 2, y, colour);
            y += 2;
        }
        if (answer.waiting || answer.reading) y = line(out, answer.waiting ? "Looking up prices…" : "Reading the wiki…", 2, y, Theme.dim()) + 2;
        boolean first = true;
        for (Answer.Section s : answer.sections) {
            if (s.rows().isEmpty()) continue;
            boolean whole = open.contains(s.heading());
            int show = whole ? s.rows().size() : first ? Math.min(FEW, s.rows().size()) : 0, more = s.rows().size() - show;
            y = smallHeading(out, s.heading(), more > 0 && show == 0 ? s.rows().size() + "" : "", whole || more > 0, whole, y + 2, w);
            for (Answer.Row r : s.rows().subList(0, show)) y = smallRow(out, r, y, w, whole);
            if (more > 0 && show > 0) y = smallMore(out, s.heading(), "Show " + more + " more", y, w);
            first = false;
        }
        if (!answer.notes.isEmpty() || answer.says.size() > 1 || !answer.acts.isEmpty()) {
            if (open.contains("")) {
                y += 3;
                for (String n : answer.notes) for (String l : Draw.wrap(font, n, w - 4, 8)) y = line(out, l, 2, y, Theme.dim());
                y = buttons(out, y + 4, w) - 4;
                y = smallMore(out, "", "Less", y, w);
            } else y = smallMore(out, "", answer.notes.isEmpty() ? "More" : "More and notes", y + 1, w);
        }
        return y;
    }

    private void turn(String key) {
        if (!open.remove(key)) open.add(key);
        laidW = -1;
    }

    private int smallHeading(List<Block> out, String text, String count, boolean turns, boolean whole, int y, int w) {
        out.add(new Block(0, y, w, 13, (g, at, hot) -> {
            if (hot) Draw.roundedRect(g, left(), at, w, 13, Theme.RADIUS_SM, Theme.cardHot());
            Draw.text(g, font, Draw.fit(font, text, w - 34), left() + 2, at + 3, hot ? Theme.text() : Theme.label());
            if (!count.isEmpty()) Draw.textRight(g, font, count, left() + w - 14, at + 3, Theme.dim());
            if (turns) Draw.chevron(g, left() + w - 7, at + 6, hot ? Theme.text() : Theme.dim(), whole ? 1 : 0);
        }, null, null, turns ? () -> turn(text) : null));
        return y + 14;
    }

    private int smallMore(List<Block> out, String key, String label, int y, int w) {
        int bw = font.width(label) + 8;
        out.add(new Block(0, y, bw, 12, (g, at, hot) -> Draw.text(g, font, label, left() + 2, at + 2, hot ? Theme.text() : Theme.accent()), null, null, () -> turn(key)));
        return y + 13;
    }

    private int smallRow(List<Block> out, Answer.Row r, int y, int w, boolean whole) {
        boolean icon = r.icon() != null;
        int from = icon ? 18 : 4, value = r.value().isEmpty() ? 0 : font.width(r.value()) + 6;
        List<String> name = Draw.wrap(font, r.text(), w - from - value - 4, whole ? 24 : icon ? 1 : 2);
        int h = Math.max(icon ? 15 : 12, name.size() * 10 + 3);
        int tone = switch (r.tone()) { case GOOD -> Theme.pos(); case BAD -> Theme.neg(); case DIM -> Theme.dim(); default -> Theme.text(); };
        out.add(new Block(0, y, w, h, (g, at, hot) -> {
            Draw.roundedRect(g, left(), at, w, h, 2, hot && r.click() != null ? Theme.cardHot() : Draw.alpha(Theme.card(), .22f));
            if (icon) {
                var pose = g.pose();
                pose.pushMatrix();
                pose.translate(left() + 2, at + (h - 12) / 2f);
                pose.scale(.75f, .75f);
                g.item(Recipes.stack(r.icon()), 0, 0);
                pose.popMatrix();
            }
            int ty = at + (h - name.size() * 10) / 2 + 1;
            if (value > 0) Draw.textRight(g, font, r.value(), left() + w - 4, ty, tone);
            for (String l : name) {
                Draw.text(g, font, l, left() + from, ty, Theme.text());
                ty += 10;
            }
        }, r.click(), r.sub().isEmpty() ? null : r.sub()));
        return y + h + 1;
    }

    private void smallHead(GuiGraphicsExtractor g, int mx, int my) {
        int y = py(), sy = y + STRIP, right = left() + inner(), bw = 16;
        boolean over = moving || Chrome.contains(px(), y, pw(), STRIP, mx, my);
        float lit = stripHover.to(over ? 1 : 0, Theme.EASE_FAST);
        Draw.roundedRect(g, px() + pw() / 2 - 11, y + 3, 22, 2, 1, Draw.lerp(Theme.line(), Theme.accent(), lit));
        right -= bw;
        boolean hot = Chrome.contains(right, sy, bw, 18, mx, my);
        sizeHover.to(hot ? 1 : 0, Theme.EASE_FAST);
        Chrome.button(g, font, sizeHover, right, sy, bw, 18, "", false);
        MenuIcons.arrow(g, right + 2, sy + 3, MenuIcons.Arrow.UP, hot ? Theme.text() : Theme.muted());
        if (hot) tip.offer("size", "Full size");
        spots.add(new Spot(right, sy, bw, 18, this::resize));
        if (asked != null) {
            right -= bw + 3;
            hot = Chrome.contains(right, sy, bw, 18, mx, my);
            backHover.to(hot ? 1 : 0, Theme.EASE_FAST);
            Chrome.button(g, font, backHover, right, sy, bw, 18, "", false);
            MenuIcons.arrow(g, right + 2, sy + 3, MenuIcons.Arrow.LEFT, hot ? Theme.text() : Theme.muted());
            if (hot) tip.offer("back", "Back");
            spots.add(new Spot(right, sy, bw, 18, this::back));
        }
        int sw = right - 4 - left();
        searchHover.to(Chrome.contains(left(), sy, sw, 18, mx, my) ? 1 : 0, Theme.EASE_FAST);
        Chrome.search(g, font, left(), sy, sw, 18, query, "Ask about SkyBlock", 1f, searchHover.value(), caret, true);
        if (!query.isEmpty()) spots.add(new Spot(left() + sw - 18, sy, 18, 18, () -> query = ""));
    }

    @Override
    public void extractBackground(GuiGraphicsExtractor g, int mouseX, int mouseY, float partialTick) {
        // The small window leaves the game as it is.
        if (!small()) super.extractBackground(g, mouseX, mouseY, partialTick);
    }

    // -- rows ----------------------------------------------------------------------------

    private int question(List<Block> out, String q, String icon, int y, int w) {
        out.add(new Block(0, y, w, 20, (g, at, hot) -> {
            Draw.roundedRect(g, left(), at, w, 20, Theme.RADIUS_SM, hot ? Theme.cardHot() : Theme.card());
            if (icon != null) g.item(Recipes.stack(icon), left() + 4, at + 2);
            else MenuIcons.search(g, left() + 6, at + 4, hot ? Theme.accent() : Theme.dim());
            Draw.text(g, font, Draw.fit(font, q, w - 34), left() + 26, at + 6, hot ? Theme.text() : Theme.muted());
        }, new Answer.Act("", Answer.Kind.ASK, q), null));
        return y + 23;
    }

    private int line(List<Block> out, String text, int x, int y, int colour) {
        out.add(new Block(x, y, 0, 11, (g, at, hot) -> Draw.text(g, font, text, left() + x, at, colour), null, null));
        return y + 11;
    }

    private int heading(List<Block> out, String text, int y, int w) {
        out.add(new Block(0, y, w, 14, (g, at, hot) -> Chrome.sectionLabel(g, font, text, left(), at + 2), null, null));
        return y + 15;
    }

    private int answer(List<Block> out, int w) {
        int y = 2;
        boolean icon = answer.icon != null;
        int from = icon ? 24 : 0;
        String title = Draw.fitBold(font, answer.title, w - from);
        out.add(new Block(0, y, w, 18, (g, at, hot) -> {
            if (icon) g.item(Recipes.stack(answer.icon), left() + 1, at);
            Draw.textBold(g, font, title, left() + from, at + 4, Theme.text());
        }, null, null));
        y += 22;

        // The answer itself, set apart from what backs it up.
        List<String> says = new ArrayList<>();
        List<Integer> starts = new ArrayList<>();
        for (String s : answer.says) {
            starts.add(says.size());
            says.addAll(Draw.wrap(font, s, w - 20, 14));
        }
        if (!says.isEmpty()) {
            int h = says.size() * 11 + (answer.says.size() - 1) * 4 + 11;
            out.add(new Block(0, y, w, h, (g, at, hot) -> {
                Draw.roundedRect(g, left(), at, w, h, Theme.RADIUS, Draw.alpha(Theme.accent(), .11f));
                Draw.roundedRect(g, left() + 3, at + 5, 2, h - 10, 1, Theme.accent());
                int ty = at + 6;
                for (int i = 0; i < says.size(); i++) {
                    if (i > 0 && starts.contains(i)) ty += 4;
                    Draw.text(g, font, says.get(i), left() + 11, ty, starts.size() < 2 || i < starts.get(1) ? Theme.text() : Draw.lerp(Theme.muted(), Theme.text(), .5f));
                    ty += 11;
                }
            }, null, null));
            y += h + 6;
        }
        if (answer.waiting || answer.reading) {
            String busy = answer.waiting && answer.reading ? "Looking up prices and reading the wiki" : answer.reading ? "Reading the wiki" : "Looking up prices";
            out.add(new Block(0, y, w, 12, (g, at, hot) -> {
                float t = System.currentTimeMillis() % 1200 / 1200f;
                for (int i = 0; i < 3; i++) Draw.roundedRect(g, left() + 2 + i * 6, at + 3, 4, 4, 2, Draw.alpha(Theme.accent(), .3f + .7f * Math.max(0, 1 - Math.abs(t * 4 - .5f - i))));
                Draw.text(g, font, busy, left() + 24, at + 1, Theme.dim());
            }, null, null));
            y += 16;
        }
        y = buttons(out, y, w);
        for (Answer.Section s : answer.sections) {
            if (s.rows().isEmpty()) continue;
            y = heading(out, s.heading(), y + 4, w);
            for (Answer.Row r : s.rows()) y = row(out, r, y, w);
        }
        if (!answer.notes.isEmpty()) {
            y += 6;
            for (String n : answer.notes) {
                for (String l : Draw.wrap(font, n, w, 5)) y = line(out, l, 0, y, Theme.dim());
                y += 3;
            }
        }
        return y;
    }

    private int buttons(List<Block> out, int y, int w) {
        int x = 0;
        for (Answer.Act a : answer.acts) {
            int bw = font.width(a.label()) + 16;
            if (x > 0 && x + bw > w) {
                x = 0;
                y += 20;
            }
            String hint = switch (a.kind()) {
                case LINK -> "Opens in your browser";
                case COMMAND -> "Runs /" + a.value() + ". You need a Booster Cookie for that away from the Hub";
                default -> null;
            };
            int at_ = x;
            out.add(new Block(x, y, bw, 16, (g, at, hot) -> {
                Anim hover = hovers.computeIfAbsent(a.label(), k -> new Anim());
                hover.to(hot ? 1 : 0, Theme.EASE_FAST);
                Chrome.button(g, font, hover, left() + at_, at, bw, 16, a.label(), false);
            }, a, hint));
            x += bw + 5;
        }
        return answer.acts.isEmpty() ? y : y + 22;
    }

    private int row(List<Block> out, Answer.Row r, int y, int w) {
        boolean icon = r.icon() != null;
        int from = icon ? 24 : 8, value = r.value().isEmpty() ? 0 : font.width(r.value()) + 10;
        List<String> name = Draw.wrap(font, r.text(), w - from - value - 6, icon ? 4 : 24), sub = r.sub().isEmpty() ? List.of() : Draw.wrap(font, r.sub(), w - from - 8, icon ? 3 : 16);
        int lines = name.size() + sub.size(), h = Math.max(20, lines * 10 + (lines == 1 ? 10 : 6));
        int colour = icon && r.icon() != null && Recipes.item(r.icon()) != null && r.text().startsWith(Recipes.known(r.icon()).plain())
                ? Draw.lerp(Text.colourOf(Recipes.known(r.icon()).name(), Recipes.known(r.icon()).plain()), 0xFFFFFFFF, .28f) : Theme.text();
        int tone = switch (r.tone()) { case GOOD -> Theme.pos(); case BAD -> Theme.neg(); case DIM -> Theme.dim(); default -> Theme.text(); };
        out.add(new Block(0, y, w, h, (g, at, hot) -> {
            Draw.roundedRect(g, left(), at, w, h, Theme.RADIUS_SM, hot && r.click() != null ? Theme.cardHot() : Theme.card());
            if (icon) g.item(Recipes.stack(r.icon()), left() + 4, at + (h - 16) / 2);
            int ty = at + (h - lines * 10) / 2 + 1;
            if (value > 0) Draw.textRight(g, font, r.value(), left() + w - 7, ty, tone);
            for (String l : name) { Draw.text(g, font, l, left() + from, ty, colour); ty += 10; }
            for (String l : sub) { Draw.text(g, font, l, left() + from, ty, Theme.dim()); ty += 10; }
        }, r.click(), null));
        return y + h + 3;
    }

    // -- drawing -----------------------------------------------------------------------

    @Override
    public void extractRenderState(GuiGraphicsExtractor g, int mx, int my, float delta) {
        think();
        lay();
        spots.clear();
        if (small()) {
            int full = Math.min(most(), STRIP + 18 + 6 + tall + 5);
            if (settled) grow.to(full, Theme.EASE_SLOW);
            else grow.set(full);
            settled = true;
            Chrome.panel(g, px(), py(), pw(), ph(), Theme.RADIUS, Draw.alpha(Theme.surface(), Math.max(.86f, Theme.panelOpacity())));
            smallHead(g, mx, my);
        } else {
            Chrome.backdrop(g, width, height, 1f);
            Chrome.panel(g, px(), py(), pw(), ph(), Theme.RADIUS_LG, Draw.alpha(Theme.surface(), Math.max(.9f, Theme.panelOpacity())));
            Chrome.motif(g, px(), py(), pw(), Theme.RADIUS_LG);
            Draw.textBold(g, font, "Ask Clover", left() + 2, py() + 13, Theme.text());
            // Which kind of profile the answers are for, so a wrong guess would show.
            if (SkyBlock.here()) Draw.text(g, font, SkyBlock.mode().label + " profile", left() + 10 + Draw.boldWidth(font, "Ask Clover"), py() + 13, Theme.dim());
            int cx = px() + pw() - PAD - 58;
            boolean over = Chrome.contains(cx, py() + 7, 58, 18, mx, my);
            sizeHover.to(over ? 1 : 0, Theme.EASE_FAST);
            Chrome.button(g, font, sizeHover, cx, py() + 7, 58, 18, "Compact", false);
            spots.add(new Spot(cx, py() + 7, 58, 18, this::resize));
            if (asked != null) {
                int bx = cx - 50;
                boolean hot = Chrome.contains(bx, py() + 7, 46, 18, mx, my);
                backHover.to(hot ? 1 : 0, Theme.EASE_FAST);
                Chrome.button(g, font, backHover, bx, py() + 7, 46, 18, "Back", false);
                spots.add(new Spot(bx, py() + 7, 46, 18, this::back));
            }

            int sy = py() + HEAD - 4, sw = inner() - 44;
            searchHover.to(Chrome.contains(left(), sy, sw, 20, mx, my) ? 1 : 0, Theme.EASE_FAST);
            Chrome.search(g, font, left(), sy, sw, 20, query, "Ask anything about SkyBlock", 1f, searchHover.value(), caret, true);
            if (!query.isEmpty()) spots.add(new Spot(left() + sw - 18, sy, 18, 20, () -> query = ""));
            boolean overAsk = Chrome.contains(left() + sw + 6, sy, 38, 20, mx, my);
            askHover.to(overAsk ? 1 : 0, Theme.EASE_FAST);
            Chrome.button(g, font, askHover, left() + sw + 6, sy, 38, 20, "Ask", !query.isBlank());
            spots.add(new Spot(left() + sw + 6, sy, 38, 20, () -> ask(query, true)));
        }

        int top = top(), h = room();
        if (asked != null && answer == null) Draw.text(g, font, "Reading up on SkyBlock…", left() + (small() ? 2 : 0), top + (small() ? 2 : 6), Theme.dim());
        int offset = Math.round(glide.to(scroll, 22f));
        boolean inside = my >= top && my < top + h;
        g.enableScissor(px() + 2, top, px() + pw() - 2, top + h);
        for (Block b : blocks) {
            int y = top + b.y() - offset;
            if (y + b.h() < top || y > top + h) continue;
            boolean over = inside && Chrome.contains(left() + b.x(), y, b.w(), b.h(), mx, my), hot = over && b.leads();
            b.paint().at(g, y, hot);
            if (over && b.hint() != null) tip.offer(b.click() == null || b.click().label().isEmpty() ? b.hint() : b.click().label(), b.hint());
            if (!b.leads()) continue;
            int from = Math.max(top, y), to = Math.min(top + h, y + b.h());
            if (to > from) spots.add(new Spot(left() + b.x(), from, b.w(), to - from, b.run() != null ? b.run() : () -> act(b.click())));
        }
        g.disableScissor();
        if (maxScroll() > 0) {
            boolean over = Chrome.contains(bar(), top, 8, h, mx, my);
            Draw.scrollbar(g, bar() + 3, top, h, maxScroll(), offset, barHot.to(over || dragging ? 1 : 0, Theme.EASE_FAST));
        }
        g.nextStratum();
        tip.draw(g, font, mx, my, width, height);
    }

    // -- input -------------------------------------------------------------------------

    @Override
    public boolean mouseClicked(MouseButtonEvent event, boolean twice) {
        double x = event.x(), y = event.y();
        // The button on the side of a mouse goes back, as it does in a browser.
        if (event.button() == 4) { back(); return true; }
        if (event.button() != InputConstants.MOUSE_BUTTON_LEFT) return super.mouseClicked(event, twice);
        if (maxScroll() > 0 && Chrome.contains(bar(), top(), 8, room(), x, y)) {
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
        if (small() && Chrome.contains(px(), py(), pw(), top() - py(), x, y)) {
            moving = true;
            grabX = (int) x - px();
            grabY = (int) y - py();
            return true;
        }
        // The game is in view beside it, so a click there goes back to it.
        if (small() && !Chrome.contains(px(), py(), pw(), ph(), x, y)) {
            onClose();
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
        if (moving) {
            AskClover.at((float) (event.x() - grabX) / Math.max(1, width - pw()), (float) (event.y() - grabY) / Math.max(1, height - smallest()));
            return true;
        }
        if (!dragging) return super.mouseDragged(event, dx, dy);
        drag(event.y());
        return true;
    }

    @Override
    public boolean mouseReleased(MouseButtonEvent event) {
        if (moving) Config.save(com.clover.CloverClient.registry());
        dragging = moving = false;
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
        query = trimmed(query + Character.toString(event.codepoint()));
        return true;
    }

    @Override
    public boolean keyPressed(KeyEvent event) {
        int key = event.key();
        if (key == InputConstants.KEY_RETURN || key == InputConstants.KEY_NUMPADENTER) {
            ask(query, true);
            return true;
        }
        if (key == InputConstants.KEY_BACKSPACE) {
            // Ctrl takes a whole word, as it does everywhere else.
            if (!query.isEmpty()) query = event.hasControlDown() ? query.replaceFirst("\\S*\\s*$", "") : query.substring(0, query.offsetByCodePoints(query.length(), -1));
            return true;
        }
        if (event.isPaste()) {
            query = trimmed(query + minecraft.keyboardHandler.getClipboard().replaceAll("\\s+", " ").replaceAll("\\p{Cntrl}", ""));
            return true;
        }
        if (key == InputConstants.KEY_UP || key == InputConstants.KEY_DOWN) {
            List<String> recent = AskClover.recent();
            if (recent.isEmpty()) return true;
            recall = Math.clamp(recall + (key == InputConstants.KEY_UP ? 1 : -1), -1, recent.size() - 1);
            query = recall < 0 ? "" : recent.get(recall);
            return true;
        }
        return super.keyPressed(event);
    }

    @Override
    public void onClose() { minecraft.gui.setScreen(parent); }

    @Override
    public boolean isPauseScreen() { return false; }
}
