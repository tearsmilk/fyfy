package me.tearsmilk.startyfy.util;

import net.md_5.bungee.api.chat.BaseComponent;
import net.md_5.bungee.api.chat.ClickEvent;
import net.md_5.bungee.api.chat.HoverEvent;
import net.md_5.bungee.api.chat.TextComponent;
import net.md_5.bungee.api.chat.hover.content.Text;
import org.bukkit.entity.Player;

/** Lines of chat that can be clicked. */
public final class Clicks {

    private Clicks() {}

    /** A piece of text (colours done already). @param command runs it, "?..." only writes it into the line; null = nothing. @param hint null = none */
    public static TextComponent part(String text, String command, String hint) {
        TextComponent c = new TextComponent(TextComponent.fromLegacyText(text));
        if (command != null) {
            boolean suggest = command.startsWith("?");
            c.setClickEvent(new ClickEvent(suggest ? ClickEvent.Action.SUGGEST_COMMAND : ClickEvent.Action.RUN_COMMAND, suggest ? command.substring(1) : command));
        }
        if (hint != null && !hint.isEmpty()) {
            c.setHoverEvent(new HoverEvent(HoverEvent.Action.SHOW_TEXT, new Text(TextComponent.fromLegacyText(hint))));
        }
        return c;
    }

    public static void send(Player to, BaseComponent... parts) {
        to.spigot().sendMessage(parts);
    }

    /** Two buttons. */
    public static void send(Player to, String a, String commandA, String hintA, String between, String b, String commandB, String hintB) {
        send(to, part(a, commandA, hintA), new TextComponent(between), part(b, commandB, hintB));
    }
}
