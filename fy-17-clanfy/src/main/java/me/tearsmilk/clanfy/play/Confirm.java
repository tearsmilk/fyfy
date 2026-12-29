package me.tearsmilk.clanfy.play;

import me.tearsmilk.clanfy.ClanFyPlugin;
import me.tearsmilk.clanfy.core.Clan;
import me.tearsmilk.clanfy.core.Pending;
import me.tearsmilk.clanfy.util.Messages;
import me.tearsmilk.clanfy.util.Texts;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.event.ClickEvent;
import net.kyori.adventure.text.event.HoverEvent;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerQuitEvent;

import java.util.UUID;

/** "Really?" in the chat, again and again until he clicks one of the buttons or the time is over. */
public final class Confirm implements Listener {

    /** @param clan the clan it is about, 0 = he has none */
    private record What(String path, String[] values, long clan, Runnable yes) {}

    private final ClanFyPlugin plugin;
    private final Pending<What> pending = new Pending<>();
    private int ticks;

    public Confirm(ClanFyPlugin plugin) {
        this.plugin = plugin;
        plugin.sched().globalTimer(this::tick, 10L);
    }

    private long clan(UUID who) {
        Clan c = plugin.book().of(who);
        return c == null ? 0 : c.id();
    }

    /** @param path the question in the texts */
    public void ask(Player p, String path, Runnable yes, String... values) {
        UUID id = p.getUniqueId();
        What what = new What(path, values, clan(id), yes);
        pending.ask(id, what, System.currentTimeMillis() + plugin.answerSeconds() * 1000);
        show(p, what);
        plugin.sound(p, "request");
    }

    private void show(Player p, What what) {
        String token = pending.token(p.getUniqueId());
        for (String line : plugin.messages().rawList("confirm.question")) {
            if (line.equals("{question}")) {
                p.sendMessage(Texts.component(Messages.format(p, plugin.messages().raw(what.path, ""), what.values)));
            } else if (line.equals("{agree}")) {
                p.sendMessage(button(p, "confirm.agree", "/clan confirm " + token));
            } else if (line.equals("{refuse}")) {
                p.sendMessage(button(p, "confirm.refuse", "/clan cancel " + token));
            } else {
                p.sendMessage(Texts.component(Messages.format(p, line)));
            }
        }
    }

    /** A text that runs a command, PATH-hover is what is seen when the mouse is on it. */
    public Component button(Player p, String path, String command, String... values) {
        return Texts.component(Messages.format(p, plugin.messages().raw(path, ""), values)).clickEvent(ClickEvent.runCommand(command))
                .hoverEvent(HoverEvent.showText(Texts.component(Messages.format(p, plugin.messages().raw(path + "-hover", ""), values))));
    }

    private void tick() {
        for (UUID id : pending.late(System.currentTimeMillis())) {
            Player p = Bukkit.getPlayer(id);
            if (p != null) {
                plugin.messages().send(p, "confirm.late");
            }
        }
        ticks += 10;
        int every = (int) Math.max(10, Math.round(plugin.getConfig().getDouble("confirm.repeat-seconds", 2.5) * 20 / 10) * 10);
        if (ticks >= every) {
            ticks = 0;
            pending.all().forEach((id, what) -> {
                Player p = Bukkit.getPlayer(id);
                if (p != null) {
                    show(p, what);
                }
            });
        }
    }

    /** A button. @param token null when he has typed the command himself */
    public void answer(Player p, String token, boolean yes) {
        UUID id = p.getUniqueId();
        What what = token == null ? null : pending.take(id, token, System.currentTimeMillis());
        if (!yes && (what != null || token == null && pending.cancel(id, System.currentTimeMillis()))) {
            plugin.messages().send(p, "confirm.cancelled");
        } else if (what == null || what.clan != clan(id)) {
            plugin.messages().send(p, "confirm.none");
        } else {
            what.yes.run();
        }
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent e) {
        pending.forget(e.getPlayer().getUniqueId());
    }
}
