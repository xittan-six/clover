package com.clover;

import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.Style;
import net.minecraft.network.chat.TextColor;

import java.util.Arrays;
import java.util.Optional;
import java.util.regex.Pattern;

/** Reading the server's text: colour codes, and telling a person talking from an announcement. */
public final class Text {
    private Text() { }

    private static final Pattern CODE = Pattern.compile("§[0-9A-Fa-fK-Ok-oRrXx]");
    /** An optional channel ("Party > "), SkyBlock level and rank, then one bare name and a colon. */
    private static final Pattern PLAYER = Pattern.compile(
            "^(?:[A-Za-z-]+ > )?(?:From |To )?(?:\\[[^\\]]*] ?)*[^\\w\\s\\[]*\\s?(?:\\[[^\\]]*] ?)*(\\w{1,16})(?: \\[[^\\]]*])?: .*");
    private static final ChatFormatting[] COLOURS = Arrays.stream(ChatFormatting.values())
            .filter(f -> TextColor.fromLegacyFormat(f) != null).toArray(ChatFormatting[]::new);

    public static String strip(String s) {
        return s == null ? "" : s.indexOf('§') < 0 ? s : CODE.matcher(s).replaceAll("");
    }

    public static String plain(Component c) {
        return c == null ? "" : strip(c.getString()).trim();
    }

    /**
     * True when this line is a person talking. Player chat arrives through the same event as
     * the server's announcements, so without this anyone could set off an alert by typing it.
     * "[NPC] Mort:" and "[BOSS] The Watcher:" are the server speaking.
     */
    public static boolean player(String line) {
        return !line.startsWith("[NPC]") && !line.startsWith("[BOSS]") && !line.startsWith("[STATUE]")
                && PLAYER.matcher(line).matches();
    }

    /** Who is talking in a line {@link #player} says is a person, or "". */
    public static String speaker(String line) {
        var m = PLAYER.matcher(line);
        return player(line) && m.matches() ? m.group(1) : "";
    }

    /** The text with its colours written in as section codes, whichever way the server sent them. */
    public static String legacy(Component c) {
        StringBuilder out = new StringBuilder();
        c.visit((style, text) -> {
            TextColor colour = style.getColor();
            if (colour != null && !text.contains("§"))
                for (ChatFormatting f : COLOURS) if (TextColor.fromLegacyFormat(f).getValue() == colour.getValue()) {
                    out.append('§').append(f.toString().charAt(1));
                    break;
                }
            out.append(text);
            return Optional.empty();
        }, Style.EMPTY);
        return out.toString();
    }

    /** The colour {@code part} is written in inside text from {@link #legacy}, or white. */
    public static int colourOf(String legacy, String part) {
        int at = legacy.indexOf(part);
        for (int code = at < 1 ? -1 : legacy.lastIndexOf('§', at); code >= 0 && code + 1 < legacy.length(); code = code == 0 ? -1 : legacy.lastIndexOf('§', code - 1)) {
            ChatFormatting f = ChatFormatting.getByCode(legacy.charAt(code + 1));
            TextColor colour = f == null ? null : TextColor.fromLegacyFormat(f);
            if (colour != null) return 0xFF000000 | colour.getValue();
        }
        return 0xFFFFFFFF;
    }
}
