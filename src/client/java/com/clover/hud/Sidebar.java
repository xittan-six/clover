package com.clover.hud;

import com.clover.CloverClient;
import com.clover.Config;
import com.clover.Text;
import com.clover.ui.CloverFont;
import com.clover.ui.Draw;
import com.clover.ui.Module;
import com.clover.ui.Setting;
import com.clover.ui.Theme;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.numbers.NumberFormat;
import net.minecraft.network.chat.numbers.StyledFormat;
import net.minecraft.world.scores.Objective;
import net.minecraft.world.scores.PlayerScoreEntry;
import net.minecraft.world.scores.PlayerTeam;
import net.minecraft.world.scores.Scoreboard;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Properties;
import java.util.regex.Pattern;

/**
 * The server's scoreboard, drawn the player's way in place of the game's.
 *
 * The game still decides whether there is one and which: ScoreboardMixin hands over what it was
 * about to draw. Only the drawing changes, so features that read the scoreboard see all of it,
 * hidden lines included.
 */
public final class Sidebar {
    private Sidebar() { }

    public static final String ID = "hud.scoreboard";
    private static final String GLASS = "Glass", PLAIN = "Rounded", SQUARE = "Square", NONE = "None";
    private static final String CLOVER = "Clover", GAME = "Minecraft";
    private static final String FILL = "Fill the scoreboard", WHOLE = "Show all of it", STRETCH = "Stretch";
    private static final int MOST = 15;
    private static final Pattern ADDRESS = Pattern.compile("(?i)(^|\\s)[a-z0-9-]+(\\.[a-z0-9-]+)*\\.(net|com|gg|org|io|me|co)\\s*$");
    private static final Pattern DATE = Pattern.compile("\\b\\d{1,2}/\\d{1,2}/\\d{2,4}\\b");
    private static final Pattern WORDS = Pattern.compile("[\\p{L}\\p{N}]");
    private static final Comparator<PlayerScoreEntry> ORDER = Comparator.comparing(PlayerScoreEntry::value).reversed()
            .thenComparing(PlayerScoreEntry::owner, String.CASE_INSENSITIVE_ORDER);

    private static boolean enabled = true;
    private static String style = GLASS, font = CLOVER;
    private static boolean matchTheme = true, border = true, showTitle = true, line = true, ownColours = true, shadow = true;
    private static boolean numbers, noBlanks, noAddress, noDate;
    private static int fill = 0xFF0C1712, edge = 0xFF5FD38A, titleColour = 0xFF8CF0AE, textColour = 0xFFE9F5EC;
    private static double strength = 70, padding = 6, spacing = 1;
    private static String title = "", hide = "";
    private static boolean pictured = true, smooth = true;
    private static String picture = "", fit = FILL;
    private static double pictureStrength = 100, darken = 35, zoom = 100, across = 50, down = 50, speed = 100;

    private static String message = "";
    private static long messageAt;

    private static Objective objective;
    private static long drawnAt;

    private record Line(Component text, Component score) { }

    public static Module module() {
        return new Module(ID, "Custom Scoreboard", "Restyle the scoreboard and choose its lines.", "HUD",
                () -> enabled, v -> enabled = v, List.of(
                new Setting.Section("Place", "Where it sits and how big it is."),
                Hud.position(),
                new Setting.Slider("Size", "How big the scoreboard is.", Math.round(HudLayout.MIN_SCALE * 100), Math.round(HudLayout.MAX_SCALE * 100), 10,
                        () -> Math.round(HudLayout.scale(ID) * 100), v -> HudLayout.setScale(ID, (float) v / 100f), "%"),
                new Setting.Section("Background", "The panel behind the text."),
                new Setting.Choice("Style", "The shape of the panel.", List.of(GLASS, PLAIN, SQUARE, NONE), () -> style, v -> style = v),
                new Setting.Toggle("Match the theme", "Background, border and title take your theme's colours.", () -> matchTheme, v -> matchTheme = v),
                new Setting.Color("Background colour", "Used when it does not match the theme.", () -> fill, v -> fill = v),
                new Setting.Slider("Background strength", "Zero is clear.", 0, 100, 5, () -> strength, v -> strength = v, "%"),
                new Setting.Toggle("Border", "A thin line around the panel.", () -> border, v -> border = v),
                new Setting.Color("Border colour", "Used when it does not match the theme.", () -> edge, v -> edge = v),
                new Setting.Slider("Padding", "Room between the text and the edge.", 2, 14, 1, () -> padding, v -> padding = v, "px"),
                new Setting.Section("Picture", "Your own picture or GIF behind the lines."),
                new Setting.Note("Your picture", Sidebar::status),
                new Setting.Action("Choose a picture", "A PNG, JPG or GIF from your computer.", "Choose", () -> Pictures.choose(Sidebar::picture, Sidebar::say)),
                new Setting.Toggle("Show the picture", "Hide it for now without removing it.", () -> pictured, v -> pictured = v),
                new Setting.Choice("Picture fit", "What to do when it is not the scoreboard's shape.", List.of(FILL, WHOLE, STRETCH), () -> fit, v -> fit = v),
                new Setting.Slider("Zoom", "Go closer into the picture.", 100, 400, 5, () -> zoom, v -> zoom = v, "%"),
                new Setting.Slider("Left or right", "Which part shows when the sides are cut off.", 0, 100, 1, () -> across, v -> across = v, "%"),
                new Setting.Slider("Up or down", "Which part shows when the top or bottom is cut off.", 0, 100, 1, () -> down, v -> down = v, "%"),
                new Setting.Slider("Picture strength", "Lower lets the background show through.", 10, 100, 5, () -> pictureStrength, v -> pictureStrength = v, "%"),
                new Setting.Slider("Darken", "Dims the picture so the lines are easy to read.", 0, 90, 5, () -> darken, v -> darken = v, "%"),
                new Setting.Slider("GIF speed", "100% is the GIF's own speed.", 25, 400, 5, () -> speed, v -> speed = v, "%"),
                new Setting.Toggle("Smooth pictures", "Turn off for sharp pixel art.", () -> smooth, v -> smooth = v),
                new Setting.Action("Remove the picture", "The file you chose it from is not touched.", "Remove", () -> picture("")),
                new Setting.Section("Title", "The top line."),
                new Setting.Toggle("Show the title", "", () -> showTitle, v -> showTitle = v),
                new Setting.Text("Your own title", "Shown instead of the server's. Leave it empty for the server's. Colour codes like &a work.", 40,
                        () -> title, v -> title = v, v -> true),
                new Setting.Color("Title colour", "For your own title, or when the server's colours are off.", () -> titleColour, v -> titleColour = v),
                new Setting.Toggle("Line under the title", "", () -> line, v -> line = v),
                new Setting.Section("Text", "How the lines are written."),
                new Setting.Choice("Font", "Clover's smooth letters or the game's own.", List.of(CLOVER, GAME), () -> font, v -> font = v),
                new Setting.Toggle("Server's colours", "Keep the colours the server gives each line.", () -> ownColours, v -> ownColours = v),
                new Setting.Color("Text colour", "Used when the server's colours are off.", () -> textColour, v -> textColour = v),
                new Setting.Toggle("Text shadow", "", () -> shadow, v -> shadow = v),
                new Setting.Slider("Line spacing", "Extra room between lines.", 0, 6, 1, () -> spacing, v -> spacing = v, "px"),
                new Setting.Section("Lines", "Which lines you see."),
                new Setting.Toggle("Score numbers", "The numbers down the right side.", () -> numbers, v -> numbers = v),
                new Setting.Toggle("Hide empty lines", "", () -> noBlanks, v -> noBlanks = v),
                new Setting.Toggle("Hide the date", "The line with the date and server name.", () -> noDate, v -> noDate = v),
                new Setting.Toggle("Hide the server address", "The web address at the bottom.", () -> noAddress, v -> noAddress = v),
                new Setting.Text("Hide lines with", "Hides every line that has one of these in it. Put a comma between them, like Bits, Copper.", 120,
                        () -> hide, v -> hide = v, v -> true)));
    }

    public static void init() {
        HudLayout.register(ID, "Scoreboard", .995f, .5f, Sidebar::render);
    }

    // -- the picture ---------------------------------------------------------------------

    private static void say(String s) {
        message = s;
        messageAt = System.currentTimeMillis();
    }

    private static String status() {
        if (System.currentTimeMillis() - messageAt < 6000) return message;
        return picture.isEmpty() ? "None yet. Choose one below, or drag a picture or GIF onto this window." : picture + ". Drag another onto this window to change it.";
    }

    /** A file dragged onto this feature's page. */
    public static void dropped(List<Path> files) {
        if (!files.isEmpty()) Pictures.add(files.getFirst(), Sidebar::picture, Sidebar::say);
    }

    private static void picture(String name) {
        String was = picture;
        picture = name;
        if (!name.isEmpty()) {
            enabled = pictured = true;
            say("Added " + name);
        } else if (!was.isEmpty()) say("Removed " + was);
        // Every choice makes a copy of its own, so nothing else can be showing the old one.
        if (!was.equals(name)) Pictures.delete(was);
        Config.save(CloverClient.registry());
    }

    public static void save(Properties p) { p.setProperty("scoreboard.picture", picture); }

    public static void load(Properties p) {
        String name = p.getProperty("scoreboard.picture", "");
        picture = Pictures.exists(name) ? name : "";
    }

    // -- drawing -------------------------------------------------------------------------

    /** Whether the scoreboard is Clover's. */
    public static boolean draws() { return enabled; }

    /** From ScoreboardMixin. True when the game should not draw its own. */
    public static boolean draw(GuiGraphicsExtractor g, Objective shown) {
        if (!enabled) return false;
        objective = shown;
        drawnAt = System.currentTimeMillis();
        HudLayout.draw(ID, g, Minecraft.getInstance().font, false);
        return true;
    }

    private static List<Line> lines(boolean sample) {
        List<Line> out = new ArrayList<>();
        // Edit HUD shows the real one when there is one.
        if (objective == null || sample && System.currentTimeMillis() - drawnAt > 1000) {
            if (!sample) return out;
            for (String s : new String[]{"§707/14/26 §8m42B", "", "§fLate Summer 11th", "§710:40pm", "§7⏣ §bVillage", "", "§fPurse: §61,234,567", "§fBits: §b4,200", "", "§ewww.example.net"})
                if (wanted(s.replaceAll("§.", ""))) out.add(new Line(Component.literal(s), Component.literal("§c" + (10 - out.size()))));
            return out;
        }
        // The scoreboard only changes with the game's ticks, and is drawn far more often.
        long tick = Minecraft.getInstance().level == null ? -1 : Minecraft.getInstance().level.getGameTime();
        String chosen = noBlanks + "|" + noDate + "|" + noAddress + "|" + hide;
        if (keptOf == objective && keptAt == tick && tick >= 0 && kept != null && chosen.equals(keptFor)) return kept;
        Scoreboard board = objective.getScoreboard();
        NumberFormat format = objective.numberFormatOrDefault(StyledFormat.SIDEBAR_DEFAULT);
        board.listPlayerScores(objective).stream().filter(e -> !e.isHidden()).sorted(ORDER).limit(MOST).forEach(e -> {
            PlayerTeam team = board.getPlayersTeam(e.owner());
            Component text = PlayerTeam.formatNameForTeam(team, e.ownerName());
            if (wanted(Text.plain(text))) out.add(new Line(text, e.formatValue(format)));
        });
        keptOf = objective;
        keptAt = tick;
        keptFor = chosen;
        return kept = out;
    }

    private static List<Line> kept;
    private static Objective keptOf;
    private static long keptAt;
    private static String keptFor = "";

    private static boolean wanted(String text) {
        if (noBlanks && !WORDS.matcher(text).find()) return false;
        if (noDate && DATE.matcher(text).find()) return false;
        if (noAddress && ADDRESS.matcher(text).find()) return false;
        if (!hide.isBlank()) {
            String low = text.toLowerCase(Locale.ROOT);
            for (String word : hide.toLowerCase(Locale.ROOT).split(",")) if (!word.isBlank() && low.contains(word.trim())) return false;
        }
        return true;
    }

    private static int[] render(GuiGraphicsExtractor g, Font given, int x, int y, boolean sample) {
        Font f = font.equals(CLOVER) ? CloverFont.get() : CloverFont.game();
        List<Line> lines = lines(sample);
        Component head = null;
        if (showTitle) {
            boolean own = !title.isBlank();
            Component server = sample && (objective == null || System.currentTimeMillis() - drawnAt > 1000)
                    ? Component.literal("§e§lSKYBLOCK") : objective == null ? Component.empty() : objective.getDisplayName();
            head = own ? Component.literal(title.replaceAll("&([0-9a-fk-orA-FK-OR])", "§$1")) : ownColours ? server : Component.literal(Text.plain(server));
        }
        if (lines.isEmpty() && head == null) return new int[]{0, 0};

        int gap = numbers ? 8 : 0, textW = head == null ? 0 : f.width(head);
        for (Line l : lines) textW = Math.max(textW, f.width(l.text()) + (numbers ? gap + f.width(l.score()) : 0));
        int pad = (int) padding, row = 9 + (int) spacing, headH = head == null ? 0 : 9 + (line ? 7 : 4);
        int w = textW + pad * 2, h = pad * 2 + headH + Math.max(0, lines.size() * row - (int) spacing);
        if (g == null) return new int[]{w, h};

        panel(g, x, y, w, h);
        int ty = y + pad;
        if (head != null) {
            int c = title.isBlank() && ownColours ? 0xFFFFFFFF : matchTheme ? Theme.accent() : Setting.Color.live(titleColour);
            text(g, f, head, x + (w - f.width(head)) / 2, ty, c);
            if (line) {
                int lc = matchTheme ? Theme.accent() : Setting.Color.live(edge), mid = x + w / 2, half = (w - pad * 2) / 2;
                int strong = Draw.alpha(lc, .6f), gone = Draw.alpha(lc, 0f);
                Draw.gradient(g, mid, ty + 11, half, 1, 0, strong, gone, false);
                Draw.gradient(g, mid - half, ty + 11, half, 1, 0, gone, strong, false);
            }
            ty += headH;
        }
        int plain = Setting.Color.live(textColour);
        for (Line l : lines) {
            text(g, f, ownColours ? l.text() : Component.literal(Text.plain(l.text())), x + pad, ty, ownColours ? 0xFFFFFFFF : plain);
            if (numbers) text(g, f, l.score(), x + w - pad - f.width(l.score()), ty, 0xFFFFFFFF);
            ty += row;
        }
        return new int[]{w, h};
    }

    private static void panel(GuiGraphicsExtractor g, int x, int y, int w, int h) {
        boolean shown = pictured && Pictures.exists(picture);
        if (style.equals(NONE)) {
            if (shown) picture(g, x, y, w, h);
            return;
        }
        int back = matchTheme ? Theme.bg() : Setting.Color.live(fill), rim = matchTheme ? Theme.accent() : Setting.Color.live(edge);
        float a = (float) strength / 100f;
        // A picture has square corners, so the panel and its border take them too.
        int r = shown || style.equals(SQUARE) ? 0 : Theme.RADIUS_SM;
        if (a > 0) Draw.roundedRect(g, x, y, w, h, r, Draw.alpha(back, a));
        if (style.equals(GLASS) && a > 0) {
            Draw.gradient(g, x, y, w, Math.min(h, 28), r, Draw.alpha(rim, .16f * a), Draw.alpha(rim, 0f), true);
            Draw.rect(g, x + r, y + 1, w - r * 2, 1, Draw.alpha(0xFFFFFFFF, .14f * a));
        }
        if (shown) picture(g, x, y, w, h);
        if (border) Draw.roundedRing(g, x, y, w, h, r, Draw.alpha(rim, .55f));
    }

    private static void picture(GuiGraphicsExtractor g, int x, int y, int w, int h) {
        g.nextStratum();
        Pictures.draw(g, picture, x, y, w, h, fit.equals(FILL) ? Pictures.Fit.FILL : fit.equals(WHOLE) ? Pictures.Fit.WHOLE : Pictures.Fit.STRETCH,
                (float) zoom / 100f, (float) across / 100f, (float) down / 100f, (float) pictureStrength / 100f, smooth, (float) speed / 100f);
        g.nextStratum();
        if (darken > 0) Draw.rect(g, x, y, w, h, Draw.alpha(0xFF000000, (float) darken / 100f));
    }

    private static void text(GuiGraphicsExtractor g, Font f, Component s, int x, int y, int colour) {
        colour = Draw.faded(colour);
        if (colour >>> 24 > 5) g.text(f, s, x, y, colour, shadow && !Draw.flat());
    }
}
