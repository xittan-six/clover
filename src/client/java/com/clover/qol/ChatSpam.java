package com.clover.qol;

import com.clover.Servers;
import com.clover.Text;
import com.clover.ui.Module;
import com.clover.ui.Setting;
import net.fabricmc.fabric.api.client.message.v1.ClientReceiveMessageEvents;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.ChatComponent;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;

import java.util.List;
import java.util.regex.Pattern;

/** Folds the lines an ability repeats at you into one with a count, or hides them. */
public final class ChatSpam {
    private ChatSpam() { }

    private static final Pattern COOLDOWN = Pattern.compile("^(?:This (?:item's )?ability is|Your pickaxe ability is|This item is) on cooldown.*");
    private static final Pattern MANA = Pattern.compile("^(?:You do not have enough mana.*|NOT ENOUGH MANA!?)$");
    private static final Pattern BLOCKED = Pattern.compile("^There are blocks in the way!$");
    private static final Pattern HITS = Pattern.compile("^Your .+ hit [\\d,]+ enem(?:y|ies) for [\\d,.]+ damage\\.$");
    private static final String STACK = "Stack", HIDE = "Hide";

    private static boolean enabled = false, hits = true;
    private static String mode = STACK;
    private static Component stacked;
    private static Pattern stackedKind;
    private static int count;

    public static Module module() {
        return new Module("chat.spam", "Chat Spam", "Folds repeated ability messages.", "Chat & Alerts",
                () -> enabled, v -> enabled = v, List.of(
                new Setting.Choice("Mode", "Stack: one line with a count. Hide: none.", List.of(STACK, HIDE), () -> mode, v -> mode = v),
                new Setting.Toggle("Damage lines", "Also the \"Your Implosion hit 3 enemies\" lines.", () -> hits, v -> hits = v)));
    }

    public static void init() {
        ClientReceiveMessageEvents.ALLOW_GAME.register((message, overlay) -> {
            if (!enabled || overlay || !Servers.active()) return true;
            Pattern kind = kind(Text.plain(message));
            if (kind == null) return true;
            if (mode.equals(STACK)) stack(message, kind);
            return false;
        });
    }

    static Pattern kind(String line) {
        for (Pattern p : List.of(COOLDOWN, MANA, BLOCKED)) if (p.matcher(line).matches()) return p;
        return hits && HITS.matcher(line).matches() ? HITS : null;
    }

    private static void stack(Component message, Pattern kind) {
        ChatComponent chat = Minecraft.getInstance().gui.hud.getChat();
        var all = chat.allMessages;
        // Only the newest line grows, so a count never jumps up past something else you were sent.
        if (stacked != null && kind == stackedKind && !all.isEmpty() && all.getFirst().content() == stacked) {
            all.removeFirst();
            chat.refreshTrimmedMessages();
            count++;
        } else count = 1;
        MutableComponent line = Component.empty().append(message);
        if (count > 1) line.append(Component.literal(" x" + count).withStyle(ChatFormatting.GRAY));
        stacked = line;
        stackedKind = kind;
        chat.addServerSystemMessage(line);
    }
}
