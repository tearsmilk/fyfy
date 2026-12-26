package me.tearsmilk.trophyfy.util;

import me.tearsmilk.trophyfy.scheduler.SchedulerAdapter;
import net.md_5.bungee.api.ChatMessageType;
import net.md_5.bungee.api.chat.TextComponent;
import org.bukkit.Sound;
import org.bukkit.entity.Player;

import java.util.Locale;

/**
 * Player-facing feedback (title / action bar / sound) routed through the
 * scheduler so it is always applied on the right thread (important on Folia).
 */
public final class Notify {

    private final SchedulerAdapter scheduler;

    public Notify(SchedulerAdapter scheduler) {
        this.scheduler = scheduler;
    }

    public void title(Player player, String title, String subtitle) {
        scheduler.runAtEntity(player, () ->
                player.sendTitle(title == null ? "" : title,
                        subtitle == null ? "" : subtitle, 10, 50, 10));
    }

    public void actionBar(Player player, String text) {
        scheduler.runAtEntity(player, () ->
                player.spigot().sendMessage(ChatMessageType.ACTION_BAR, new TextComponent(text)));
    }

    public void sound(Player player, String soundName, float volume, float pitch) {
        if (soundName == null || soundName.isEmpty()) {
            return;
        }
        final Sound sound;
        try {
            sound = Sound.valueOf(soundName.toUpperCase(Locale.ROOT).trim());
        } catch (IllegalArgumentException ex) {
            return; // unknown sound name, silently skip
        }
        scheduler.runAtEntity(player, () ->
                player.playSound(player.getLocation(), sound, volume, pitch));
    }
}
