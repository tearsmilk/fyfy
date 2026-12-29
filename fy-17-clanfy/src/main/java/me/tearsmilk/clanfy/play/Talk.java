package me.tearsmilk.clanfy.play;

import me.tearsmilk.clanfy.ClanFyPlugin;
import me.tearsmilk.clanfy.core.Clan;
import me.tearsmilk.clanfy.util.Hooks;
import me.tearsmilk.clanfy.util.Login;
import me.tearsmilk.clanfy.util.Messages;
import me.tearsmilk.clanfy.util.Texts;
import net.kyori.adventure.text.Component;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.AsyncPlayerChatEvent;
import org.bukkit.event.player.PlayerQuitEvent;

import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;

/**
 * What is typed: the clan chat, and answers a menu has asked for. It uses the old chat event on purpose: chat plugins that
 * mute and filter with it come before, and those that write the line come after and find it cancelled.
 */
public final class Talk implements Listener {

    private record Question(long until, Consumer<String> answer) {}

    private final ClanFyPlugin plugin;
    private final Set<UUID> inClan = ConcurrentHashMap.newKeySet();
    /** The line he is saying right now goes to the clan, whatever is switched on. */
    private final Set<UUID> once = ConcurrentHashMap.newKeySet();
    private final Map<UUID, Question> questions = new ConcurrentHashMap<>();

    public Talk(ClanFyPlugin plugin) {
        this.plugin = plugin;
    }

    /** The next line he types is the answer and nobody else sees it. */
    public void ask(Player p, long seconds, Consumer<String> answer) {
        questions.put(p.getUniqueId(), new Question(System.currentTimeMillis() + seconds * 1000, answer));
    }

    /** @return whether there was a question */
    public boolean forget(Player p) {
        Question q = questions.remove(p.getUniqueId());
        return q != null && q.until > System.currentTimeMillis();
    }

    /** @return whether his lines go to the clan now */
    public boolean toggle(Player p) {
        return inClan.remove(p.getUniqueId()) ? false : inClan.add(p.getUniqueId());
    }

    public void leave(UUID who) {
        inClan.remove(who);
    }

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    @SuppressWarnings("deprecation")
    public void onAnswer(AsyncPlayerChatEvent e) {
        Question q = questions.remove(e.getPlayer().getUniqueId());
        if (q != null && q.until > System.currentTimeMillis()) {
            e.setCancelled(true);
            String text = e.getMessage().trim();
            plugin.sched().entity(e.getPlayer(), () -> q.answer.accept(text));
        }
    }

    @EventHandler(priority = EventPriority.NORMAL, ignoreCancelled = true)
    @SuppressWarnings("deprecation")
    public void onChat(AsyncPlayerChatEvent e) {
        Player p = e.getPlayer();
        String sign = plugin.getConfig().getString("chat.prefix", "#");
        boolean signed = !sign.isEmpty() && e.getMessage().startsWith(sign) && e.getMessage().length() > sign.length();
        if ((signed || once.contains(p.getUniqueId()) || inClan.contains(p.getUniqueId())) && plugin.book().of(p.getUniqueId()) != null) {
            e.setCancelled(true);
            say(p, signed ? e.getMessage().substring(sign.length()).trim() : e.getMessage());
        }
    }

    @EventHandler(priority = EventPriority.MONITOR)
    @SuppressWarnings("deprecation")
    public void onSaid(AsyncPlayerChatEvent e) {
        once.remove(e.getPlayer().getUniqueId());
    }

    /** One line to the clan. It goes the way of the chat, so who is muted there is muted here. */
    public void sayOnce(Player p, String text) {
        String line = text.replaceAll("^[/\\s]+", "");
        if (!line.isEmpty()) {
            once.add(p.getUniqueId());
            p.chat(line);
        }
    }

    /** To everybody of his clan who is here. Any thread. */
    private void say(Player from, String text) {
        Clan c = plugin.book().of(from.getUniqueId());
        String plain = text.replace("\u00a7", "").trim();
        if (c == null || plain.isEmpty()) {
            return;
        }
        String muted = Hooks.placeholders(from, plugin.getConfig().getString("chat.muted", ""));
        if (muted.equalsIgnoreCase("yes") || muted.equalsIgnoreCase("true")) {
            plugin.messages().send(from, "chat.muted");
            return;
        }
        String line = Messages.format(from, plugin.messages().raw("chat.format", "{player}: {text}"), "player", from.getName(), "clan", c.name(), "text", "\u0001");
        Component out = Texts.component(line).replaceText(b -> b.matchLiteral("\u0001").replacement(Component.text(plain))); // what he types is never read as colours or placeholders
        for (UUID id : c.everybody()) {
            Player to = Bukkit.getPlayer(id);
            if (to != null && Login.passed(to)) { // until then it may be anybody with this name
                to.sendMessage(out);
            }
        }
        if (plugin.getConfig().getBoolean("chat.log", true)) {
            plugin.getLogger().info("[" + c.name() + "] " + from.getName() + ": " + plain);
        }
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent e) {
        questions.remove(e.getPlayer().getUniqueId());
        inClan.remove(e.getPlayer().getUniqueId());
        once.remove(e.getPlayer().getUniqueId());
    }
}
