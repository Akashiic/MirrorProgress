package com.akashic.mirrorprogress.command.chat;

import java.util.ArrayList;
import java.util.List;
import net.md_5.bungee.api.chat.BaseComponent;
import net.md_5.bungee.api.chat.ClickEvent;
import net.md_5.bungee.api.chat.HoverEvent;
import net.md_5.bungee.api.chat.TextComponent;
import org.bukkit.ChatColor;

/**
 * One line of chat made of parts; a part may show a tooltip and fill or run a command when clicked. The legacy
 * text of each part starts from the default style, in the chat components and in the plain text alike.
 */
public final class ChatLine {

    /** A run of text. {@code hover} and {@code command} are optional. */
    record Part(String legacy, String hover, String command, boolean run) {
        boolean plain() {
            return hover == null && command == null;
        }
    }

    private final List<Part> parts = new ArrayList<>();

    public static ChatLine of(String text) {
        return new ChatLine().add(text);
    }

    /** Text with {@code &} colour codes. */
    public ChatLine add(String text) {
        return add(new Part(color(text), null, null, false));
    }

    /** Text that shows {@code hover} (several lines allowed, {@code &} codes) under the mouse. */
    public ChatLine hover(String text, String hover) {
        return add(new Part(color(text), color(hover), null, false));
    }

    /** Text that, clicked, puts {@code command} in the chat box for the staff member to complete. */
    public ChatLine suggest(String text, String hover, String command) {
        return add(new Part(color(text), color(hover), command, false));
    }

    /** Text that, clicked, runs {@code command}. */
    public ChatLine run(String text, String hover, String command) {
        return add(new Part(color(text), color(hover), command, true));
    }

    public ChatLine append(ChatLine other) {
        parts.addAll(other.parts);
        return this;
    }

    ChatLine add(Part part) {
        if (!part.legacy().isEmpty()) {
            parts.add(part);
        }
        return this;
    }

    List<Part> parts() {
        return parts;
    }

    public int width() {
        int width = 0;
        for (Part part : parts) {
            width += ChatFont.width(part.legacy());
        }
        return width;
    }

    /** The line as plain legacy text, for the console and for servers without chat components. */
    public String legacy() {
        var text = new StringBuilder();
        for (Part part : parts) {
            if (!text.isEmpty()) {
                text.append(ChatColor.RESET);
            }
            text.append(part.legacy());
        }
        return text.toString();
    }

    /** Whether any part has a tooltip or a click action. */
    boolean interactive() {
        return parts.stream().anyMatch(part -> !part.plain());
    }

    BaseComponent[] components() {
        List<BaseComponent> result = new ArrayList<>();
        for (Part part : parts) {
            HoverEvent hover = part.hover() == null ? null
                : new HoverEvent(HoverEvent.Action.SHOW_TEXT, TextComponent.fromLegacyText(part.hover()));
            ClickEvent click = part.command() == null ? null : new ClickEvent(
                part.run() ? ClickEvent.Action.RUN_COMMAND : ClickEvent.Action.SUGGEST_COMMAND, part.command());
            for (BaseComponent component : TextComponent.fromLegacyText(part.legacy())) {
                component.setHoverEvent(hover);
                component.setClickEvent(click);
                result.add(component);
            }
        }
        return result.toArray(new BaseComponent[0]);
    }

    static String color(String text) {
        return text == null ? null : ChatColor.translateAlternateColorCodes('&', text);
    }
}
