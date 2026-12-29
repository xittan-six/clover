package com.clover.ui;

import com.clover.chat.Chat;
import com.clover.chat.Chat.Line;
import com.clover.chat.Chat.Person;
import com.clover.chat.Chat.Sent;
import com.clover.chat.Chat.State;
import com.clover.chat.Popups;
import com.clover.custom.Field;
import com.clover.hud.Gifs;
import com.clover.hud.Pictures;
import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.PlayerFaceExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.CharacterEvent;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;

import java.nio.file.Path;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/** Your friends on the left, what you wrote each other on the right. */
public final class MessagesScreen extends Screen {
    private static final int HEAD = 32, PAD = 12, WIDEST = 560, ROW = 30, INPUT = 22, SMALL = 16;
    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("h:mm a", Locale.ENGLISH), DAY = DateTimeFormatter.ofPattern("EEEE, MMM d", Locale.ENGLISH);

    private final Font font = CloverFont.get();
    private final Screen parent;
    private Person open;
    /** What is written but not sent, for each friend. */
    private final Map<Person, String> drafts = new HashMap<>();
    private final Field name = new Field(16, s -> { }), words = new Field(Chat.LONGEST, s -> { });
    private final Map<String, Anim> hovers = new HashMap<>();
    private final Anim glide = new Anim(), listGlide = new Anim();
    private final Chrome.Tip tip = new Chrome.Tip();
    /** From the newest up: 0 is the bottom, where a conversation starts. */
    private int scroll, listScroll, tall, listTall;
    /** The button that asks once more before it does something. */
    private String sure = "";
    private long sureAt;

    private record Spot(int x, int y, int w, int h, Runnable run) { }
    private final List<Spot> spots = new ArrayList<>();

    public MessagesScreen(Screen parent, Person open) {
        super(Component.literal("Messages"));
        this.parent = parent;
        if (open == null) open = Chat.people().stream().filter(p -> p.state == State.FRIEND).max(java.util.Comparator.comparingInt((Person p) -> Math.min(1, p.unread)).thenComparing(Person::last)).orElse(null);
        show(open);
        if (open == null) name.focused = true;
    }

    /** Whether this friend's messages are what is on the screen. */
    public boolean reading(Person p) { return open == p; }

    private void show(Person p) {
        if (open != null) drafts.put(open, words.text);
        open = p;
        words.set(p == null ? "" : drafts.getOrDefault(p, ""));
        words.focused = p != null && p.state == State.FRIEND;
        if (words.focused) name.focused = false;
        scroll = 0;
        glide.set(0);
        sure = "";
        if (p != null) Chat.read(p);
    }

    // -- geometry ----------------------------------------------------------------------------

    private int pw() { return Math.min(Theme.panelW(width), WIDEST + PAD * 2); }
    private int ph() { return Theme.panelH(height); }
    private int px() { return (width - pw()) / 2; }
    private int py() { return Theme.panelY(height); }
    private int listW() { return Math.clamp(pw() * 34 / 100, 104, 176); }
    private int top() { return py() + HEAD; }
    private int bottom() { return py() + ph() - PAD; }
    private int cx() { return px() + PAD + listW() + 10; }
    private int cw() { return px() + pw() - PAD - cx(); }

    // -- drawing -----------------------------------------------------------------------------

    private boolean button(GuiGraphicsExtractor g, String key, int x, int y, int w, int h, String label, boolean primary, int mx, int my, Runnable run) {
        boolean hot = Chrome.contains(x, y, w, h, mx, my);
        Anim a = hovers.computeIfAbsent(key, k -> new Anim());
        a.to(hot ? 1 : 0, Theme.EASE_FAST);
        Chrome.button(g, font, a, x, y, w, h, label, primary);
        spots.add(new Spot(x, y, w, h, run));
        return hot;
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor g, int mx, int my, float delta) {
        spots.clear();
        // Removed, or blocked, by either side.
        if (open != null && open.state != State.FRIEND && open.state != State.ASKED && open.state != State.ASKING) show(null);
        if (open != null) Chat.read(open);
        Chrome.backdrop(g, width, height, 1f);
        Chrome.panel(g, px(), py(), pw(), ph(), Theme.RADIUS_LG, Draw.alpha(Theme.surface(), Math.max(.92f, Theme.panelOpacity())));
        Chrome.motif(g, px(), py(), pw(), Theme.RADIUS_LG);
        Draw.textBold(g, font, "Messages", px() + PAD + 2, py() + 13, Theme.text());
        String notice = Chat.notice();
        if (notice.isEmpty() && !Chat.connected()) notice = Chat.status();
        if (!notice.isEmpty()) Draw.text(g, font, Draw.fit(font, notice, pw() - PAD * 2 - 70), px() + PAD + 10 + Draw.boldWidth(font, "Messages"), py() + 13, Theme.dim());
        list(g, mx, my);
        Draw.rect(g, cx() - 6, top(), 1, bottom() - top(), Theme.border());
        if (open == null) empty(g);
        else talk(g, mx, my);
        g.nextStratum();
        tip.draw(g, font, mx, my, width, height);
    }

    private void empty(GuiGraphicsExtractor g) {
        boolean none = Chat.people().stream().noneMatch(p -> p.state == State.FRIEND);
        List<String> lines = Draw.wrap(font, none ? "Add a friend by their Minecraft name. Once they say yes, you can write to each other and send pictures and GIFs. They need Clover too."
                : "Pick a friend to see your messages.", Math.min(cw() - 20, 230), 6);
        int y = (top() + bottom()) / 2 - lines.size() * 6 - 12;
        MenuIcons.icon(g, MenuIcons.CHAT, cx() + cw() / 2 - 10, y - 14, 20, Draw.alpha(Theme.accent(), .8f));
        for (String l : lines) Draw.textCentered(g, font, l, cx() + cw() / 2, (y += 12) + 2, Theme.muted());
    }

    private void list(GuiGraphicsExtractor g, int mx, int my) {
        int x = px() + PAD, w = listW(), y = top();
        name.draw(g, font, x, y, w - 36, 18, "Add by name", mx, my);
        button(g, "add", x + w - 32, y, 32, 18, "Add", !name.text.isBlank(), mx, my, this::addTyped);
        y += 24;
        int from = y, room = bottom() - from, offset = Math.round(listGlide.to(listScroll, 22f));
        g.enableScissor(x - 2, from, x + w + 2, bottom());
        y -= offset;
        State last = null;
        for (Person p : Chat.people()) {
            if (p.state != last && p.state != State.FRIEND) {
                Chrome.sectionLabel(g, font, switch (p.state) { case ASKING -> "Want to be friends"; case ASKED -> "Waiting for a yes"; default -> "Blocked"; }, x, y + 4);
                y += 16;
            } else if (last == State.ASKING && p.state == State.FRIEND) {
                Chrome.sectionLabel(g, font, "Friends", x, y + 4);
                y += 16;
            }
            last = p.state;
            int h = p.state == State.ASKING ? ROW + 14 : ROW;
            person(g, p, x, y, w, h, mx, my, my >= from && my < bottom(), from);
            y += h + 3;
        }
        listTall = y + offset - from;
        g.disableScissor();
        listScroll = Math.clamp(listScroll, 0, Math.max(0, listTall - room));
    }

    private void person(GuiGraphicsExtractor g, Person p, int x, int y, int w, int h, int mx, int my, boolean inside, int from) {
        boolean hot = inside && Chrome.contains(x, y, w, h, mx, my);
        if (p == open) {
            Draw.roundedRect(g, x, y, w, h, Theme.RADIUS_SM, Theme.accentSoft());
            Draw.roundedRect(g, x + 2, y + 6, 2, h - 12, 1, Theme.accent());
        } else Draw.roundedRect(g, x, y, w, h, Theme.RADIUS_SM, hot ? Theme.cardHot() : Theme.card());
        PlayerFaceExtractor.extractRenderState(g, p.face(), x + 7, y + 7, 16);
        int tx = x + 29, badge = p.unread > 0 ? Chrome.pillWidth(font, "" + p.unread) + 6 : 0, room = w - 29 - 6 - badge;
        // Added before the row's own spot, and the first one under the mouse is the one that counts.
        if (p.state == State.ASKING) {
            Draw.textBold(g, font, Draw.fitBold(font, p.shown(), room), tx, y + 4, Theme.text());
            int bw = (w - 29 - 6 - 4) / 2;
            if (y + 18 >= from) {
                button(g, "yes" + p.id, tx, y + 17, bw, SMALL, "Accept", true, mx, my, () -> { Chat.befriend(p); show(p); });
                button(g, "no" + p.id, tx + bw + 4, y + 17, bw, SMALL, "Ignore", false, mx, my, () -> Chat.remove(p));
            }
            return;
        }
        if (p.state == State.BLOCKED) {
            Draw.text(g, font, Draw.fit(font, p.shown(), room - 56), tx, y + 11, Theme.dim());
            if (y + 7 >= from) button(g, "un" + p.id, x + w - 60, y + 7, 54, SMALL, "Unblock", false, mx, my, () -> Chat.unblock(p));
            return;
        }
        Draw.textBold(g, font, Draw.fitBold(font, p.shown(), room), tx, y + 6, p.state == State.FRIEND ? Theme.text() : Theme.muted());
        Line l = p.lines.isEmpty() ? null : p.lines.getLast();
        String under = p.state == State.ASKED ? "Asked" : l == null ? "Say hi" : (l.mine ? "You: " : "") + (l.text.isEmpty() ? "Picture" : l.text);
        Draw.text(g, font, Draw.fit(font, under, room), tx, y + 17, p.unread > 0 ? Theme.text() : Theme.dim());
        if (p.unread > 0) Chrome.pill(g, font, "" + p.unread, x + w - badge, y + 9, Theme.onAccent(), Theme.accent());
        int a = Math.max(y, from), b = Math.min(y + h, bottom());
        if (b > a) spots.add(new Spot(x, a, w, b - a, () -> show(p)));
    }

    private void talk(GuiGraphicsExtractor g, int mx, int my) {
        int x = cx(), w = cw(), y = top();
        Person p = open;
        PlayerFaceExtractor.extractRenderState(g, p.face(), x, y, 18);
        Draw.textBold(g, font, Draw.fitBold(font, p.shown(), w - 24 - 116), x + 24, y + 5, Theme.text());
        ask(g, "Block", x + w - 48, y + 1, 48, mx, my, "They can't write or ask again, and aren't told.", () -> Chat.block(p));
        ask(g, "Remove", x + w - 102, y + 1, 50, mx, my, "Ends the friendship and clears your messages.", () -> Chat.remove(p));
        y += 24;
        int inputY = bottom() - INPUT, end = inputY - 6;
        if (p.state == State.FRIEND) {
            words.draw(g, font, x, inputY, w - 96, INPUT, "Write to " + p.shown(), mx, my);
            boolean hot = button(g, "picture", x + w - 92, inputY, 46, INPUT, "Picture", false, mx, my, this::pick);
            if (hot) tip.offer("Picture or GIF", "Pick a file. You can also drop one here, paste one with Ctrl+V, or send a link to a GIF.");
            button(g, "send", x + w - 42, inputY, 42, INPUT, "Send", !words.text.isBlank(), mx, my, this::send);
        } else Draw.text(g, font, Draw.fit(font, p.state == State.ASKED ? "You can write once " + p.shown() + " says yes." : "Accept " + p.shown() + "'s request to write.", w), x, inputY + 7, Theme.dim());

        int room = end - y, offset = Math.round(glide.to(scroll, 22f));
        g.enableScissor(x - 2, y, x + w + 2, end);
        int at = end + offset - 2, most = Math.max(60, w * 74 / 100), all = 0;
        for (int i = p.lines.size() - 1; i >= 0; i--) {
            Line l = p.lines.get(i), before = i > 0 ? p.lines.get(i - 1) : null, after = i < p.lines.size() - 1 ? p.lines.get(i + 1) : null;
            int h = bubble(g, p, l, after, x, at, w, most, y, end, mx, my);
            at -= h;
            all += h;
            ZonedDateTime when = Instant.ofEpochMilli(l.at).atZone(ZoneId.systemDefault());
            if (before == null || !Instant.ofEpochMilli(before.at).atZone(ZoneId.systemDefault()).toLocalDate().equals(when.toLocalDate())) {
                at -= 16;
                all += 16;
                if (at > y - 16 && at < end) Draw.textCentered(g, font, day(when.toLocalDate()), x + w / 2, at + 4, Theme.dim());
            }
        }
        tall = all + 4;
        g.disableScissor();
        scroll = Math.clamp(scroll, 0, Math.max(0, tall - room));
        if (tall > room) Draw.scrollbar(g, x + w - 1, y, room, tall - room, tall - room - offset, 0);
    }

    private static String day(LocalDate d) {
        LocalDate now = LocalDate.now();
        return d.equals(now) ? "Today" : d.equals(now.minusDays(1)) ? "Yesterday" : DAY.format(d);
    }

    /** Draws one message with its foot at {@code foot}, and returns the room it took. */
    private int bubble(GuiGraphicsExtractor g, Person p, Line l, Line after, int x, int foot, int w, int most, int top, int end, int mx, int my) {
        // The time once under a run of messages, and always when something went wrong.
        boolean failed = l.mine && l.sent == Sent.FAILED;
        boolean stamp = failed || after == null || after.mine != l.mine || after.at - l.at > 5 * 60_000;
        int under = stamp ? 12 : 2, bw, bh;
        List<String> lines = l.text.isEmpty() ? List.of() : Draw.wrap(font, l.text, most - 14, 40);
        int[] pic = l.picture ? l.w > 0 ? Popups.fit(l.w, l.h, most, 130) : new int[]{Math.min(most, 116), 24} : null;
        if (pic != null) {
            bw = pic[0];
            bh = pic[1];
        } else {
            int widest = 0;
            for (String s : lines) widest = Math.max(widest, font.width(s));
            bw = widest + 14;
            bh = lines.size() * 10 + 8;
        }
        int all = bh + under + 1, y = foot - under - bh;
        if (y > end || foot < top) return all;
        int bx = l.mine ? x + w - bw - 6 : x;
        if (pic != null && l.w > 0) {
            Pictures.drawHeld(g, l.key(), bx, y, bw, bh);
            Draw.roundedRing(g, bx, y, bw, bh, 1, Theme.border());
        } else if (pic != null) {
            boolean can = !l.mine && !l.lost, hot = can && my >= top && my < end && Chrome.contains(bx, y, bw, bh, mx, my);
            Draw.roundedRect(g, bx, y, bw, bh, Theme.RADIUS_SM, hot ? Theme.cardHot() : Theme.card());
            Draw.textCentered(g, font, l.mine ? l.lost ? "Picture" : "Getting it ready…" : l.lost ? "Picture, no longer here" : "Show the picture", bx + bw / 2, y + 8, can ? Theme.accent() : Theme.dim());
            if (can) spots.add(new Spot(bx, Math.max(y, top), bw, Math.min(y + bh, end) - Math.max(y, top), () -> Chat.see(p, l, null)));
        } else {
            if (l.mine) Draw.gradient(g, bx, y, bw, bh, Theme.RADIUS_SM, Theme.accent(), Theme.accent2(), false);
            else Draw.roundedRect(g, bx, y, bw, bh, Theme.RADIUS_SM, Theme.raised());
            for (int i = 0; i < lines.size(); i++) Draw.text(g, font, lines.get(i), bx + 7, y + 5 + i * 10, l.mine ? Theme.onAccent() : Theme.text());
        }
        if (stamp) {
            String says = failed ? l.why : TIME.format(Instant.ofEpochMilli(l.at).atZone(ZoneId.systemDefault()))
                    + (!l.mine || after != null ? "" : switch (l.sent) { case SENDING -> " · Sending"; case THERE -> " · Delivered"; default -> " · Sent"; });
            int colour = failed ? Theme.neg() : Theme.dim();
            if (l.mine) Draw.textRight(g, font, Draw.fit(font, says, w - 8), x + w - 6, y + bh + 2, colour);
            else Draw.text(g, font, says, bx + 1, y + bh + 2, colour);
        }
        return all;
    }

    /** A button that has to be pressed twice. */
    private void ask(GuiGraphicsExtractor g, String label, int x, int y, int w, int mx, int my, String what, Runnable run) {
        boolean asking = sure.equals(label) && System.currentTimeMillis() - sureAt < 4000;
        boolean hot = button(g, label, x, y, w, SMALL, asking ? "Sure?" : label, asking, mx, my, () -> {
            if (asking) {
                sure = "";
                run.run();
            } else {
                sure = label;
                sureAt = System.currentTimeMillis();
            }
        });
        if (hot) tip.offer(label, what);
    }

    // -- doing -----------------------------------------------------------------------------------

    private void addTyped() {
        String typed = name.text.trim();
        if (typed.isEmpty()) return;
        name.set("");
        Chat.add(typed, p -> { if (minecraft != null && minecraft.gui.screen() == this && p.state != State.BLOCKED && open == null) show(p); });
    }

    private void send() {
        if (open == null || open.state != State.FRIEND || words.text.isBlank()) return;
        Chat.send(open, words.text);
        words.set("");
        scroll = 0;
    }

    private void pick() {
        Person to = open;
        Gifs.pick("Pictures and GIFs", "png;jpg;jpeg;bmp;gif", false, files -> minecraft.execute(() -> { if (!files.isEmpty()) Chat.file(to, files.getFirst()); }), () -> { });
    }

    @Override
    public void onFilesDrop(List<Path> files) {
        if (open != null && open.state == State.FRIEND) for (Path f : files.subList(0, Math.min(4, files.size()))) Chat.file(open, f);
    }

    @Override
    public boolean mouseClicked(MouseButtonEvent event, boolean twice) {
        int x = (int) event.x(), y = (int) event.y();
        if (event.button() != InputConstants.MOUSE_BUTTON_LEFT) return super.mouseClicked(event, twice);
        int lx = px() + PAD;
        name.focused = false;
        if (Chrome.contains(lx, top(), listW() - 36, 18, x, y)) {
            words.focused = false;
            name.clickAt(font, lx, x);
            return true;
        }
        if (open != null && open.state == State.FRIEND) {
            words.focused = true;
            if (Chrome.contains(cx(), bottom() - INPUT, cw() - 96, INPUT, x, y)) {
                words.clickAt(font, cx(), x);
                return true;
            }
        }
        for (Spot s : List.copyOf(spots)) if (Chrome.contains(s.x(), s.y(), s.w(), s.h(), x, y)) {
            s.run().run();
            return true;
        }
        return super.mouseClicked(event, twice);
    }

    @Override
    public boolean mouseScrolled(double mx, double my, double sx, double sy) {
        if (mx < cx() - 6) listScroll = Math.max(0, listScroll - (int) Math.round(sy * 30));
        else scroll = Math.max(0, scroll + (int) Math.round(sy * 36));
        return true;
    }

    @Override
    public boolean charTyped(CharacterEvent event) {
        Field f = name.focused ? name : words.focused ? words : null;
        if (f != null && event.codepoint() >= 32 && event.codepoint() != 127) f.insert(Character.toString(event.codepoint()));
        return true;
    }

    @Override
    public boolean keyPressed(KeyEvent event) {
        int key = event.key();
        if (key == InputConstants.KEY_ESCAPE) return super.keyPressed(event);
        if (key == InputConstants.KEY_RETURN || key == InputConstants.KEY_NUMPADENTER) {
            if (name.focused) addTyped();
            else send();
            return true;
        }
        if (key == InputConstants.KEY_TAB) {
            boolean toName = words.focused;
            name.focused = toName || open == null;
            words.focused = !name.focused && open.state == State.FRIEND;
            return true;
        }
        // Text wins, so a copied cell or a web page's words don't turn into a picture of them.
        if (event.isPaste() && words.focused && minecraft.keyboardHandler.getClipboard().isBlank() && Chat.paste(open)) return true;
        if (name.focused && name.key(event) || words.focused && words.key(event)) return true;
        return super.keyPressed(event);
    }

    @Override
    public void onClose() { minecraft.gui.setScreen(parent); }

    @Override
    public boolean isPauseScreen() { return false; }
}
