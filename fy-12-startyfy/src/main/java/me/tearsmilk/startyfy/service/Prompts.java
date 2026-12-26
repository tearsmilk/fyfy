package me.tearsmilk.startyfy.service;

import me.tearsmilk.startyfy.StartyFyPlugin;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.AsyncPlayerChatEvent;
import org.bukkit.event.player.PlayerQuitEvent;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;

/** Asks a player to type something into the chat; nobody else sees the answer. */
public final class Prompts implements Listener {

    private static final class Question {
        final Consumer<String> answer;
        final long until;

        Question(Consumer<String> answer) {
            this.answer = answer;
            this.until = System.currentTimeMillis() + 60_000;
        }
    }

    private final StartyFyPlugin plugin;
    private final Map<UUID, Question> open = new ConcurrentHashMap<>();

    public Prompts(StartyFyPlugin plugin) {
        this.plugin = plugin;
    }

    /**
     * Closes the menu and waits a minute for one line. "cancel" or "отмена" ends it.
     * @param question a key of the texts: what to type
     * @param answer gets the line on the thread of the player, null when he cancelled
     */
    public void ask(Player player, String question, Consumer<String> answer, String... values) {
        player.closeInventory();
        open.put(player.getUniqueId(), new Question(answer));
        plugin.messages().send(player, question, values);
        plugin.messages().send(player, "prompt.hint");
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onChat(AsyncPlayerChatEvent event) {
        Player p = event.getPlayer();
        Question q = event.isCancelled() ? null : open.remove(p.getUniqueId());
        if (q == null || q.until < System.currentTimeMillis()) {
            return;
        }
        event.setCancelled(true);
        String text = event.getMessage().trim();
        boolean cancel = text.equalsIgnoreCase("cancel") || text.equalsIgnoreCase("отмена");
        plugin.sched().entity(p, () -> q.answer.accept(cancel ? null : text));
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        open.remove(event.getPlayer().getUniqueId());
    }
}
