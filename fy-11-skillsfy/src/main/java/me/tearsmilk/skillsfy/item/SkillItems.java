package me.tearsmilk.skillsfy.item;

import me.tearsmilk.skillsfy.SkillsFyPlugin;
import me.tearsmilk.skillsfy.booster.Boosters;
import me.tearsmilk.skillsfy.data.Data;
import me.tearsmilk.skillsfy.data.Profile;
import me.tearsmilk.skillsfy.engine.Skill;
import me.tearsmilk.skillsfy.logic.Scale;
import me.tearsmilk.skillsfy.logic.Span;
import me.tearsmilk.skillsfy.util.Compat;
import me.tearsmilk.skillsfy.util.Items;
import me.tearsmilk.skillsfy.util.Messages;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.entity.Player;
import org.bukkit.event.Event;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.inventory.PrepareItemCraftEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.persistence.PersistentDataType;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.function.Predicate;

/**
 * Items of the plugin: held in the hand and used with the right button. What an item gives is written in its data:
 * "scroll:mining:500", "booster:mining:2:3600", "global-booster:*:1.5:1800", "points:5".
 */
public final class SkillItems implements Listener {

    private static final String GLOBAL = "global ";

    /** Read from the text of an item. */
    private static final class Gift {
        final String kind;
        final String skill;
        final double value;
        final long seconds;

        Gift(String kind, String skill, double value, long seconds) {
            this.kind = kind;
            this.skill = skill;
            this.value = value;
            this.seconds = seconds;
        }

        @Override
        public String toString() {
            String v = Scale.text(value);
            return kind.equals("points") ? kind + ":" + v : kind + ":" + skill + ":" + v + (seconds > 0 ? ":" + seconds : "");
        }
    }

    private final SkillsFyPlugin plugin;
    private final Boosters boosters;
    private final NamespacedKey key;

    public SkillItems(SkillsFyPlugin plugin, Boosters boosters) {
        this.plugin = plugin;
        this.boosters = boosters;
        this.key = new NamespacedKey(plugin, "gift");
    }

    static boolean isOwn(String line) {
        return line.matches("(scroll|booster|global-booster|points):.*");
    }

    private Gift gift(String text) {
        String[] p = text.toLowerCase(Locale.ROOT).split(":");
        boolean booster = p[0].endsWith("booster");
        if (p.length != (p[0].equals("points") ? 2 : booster ? 4 : 3)) {
            throw new IllegalArgumentException("\"" + text + "\", expected: scroll:SKILL:XP, booster:SKILL:MULTIPLIER:TIME, global-booster:SKILL:MULTIPLIER:TIME, points:NUMBER");
        }
        String skill = p[0].equals("points") ? "*" : p[1];
        if (plugin.engine().skill(skill) == null && !(skill.equals("*") && !p[0].equals("scroll"))) {
            throw new IllegalArgumentException("\"" + text + "\": there is no skill \"" + skill + "\"");
        }
        double value;
        try {
            value = Double.parseDouble(p[p[0].equals("points") ? 1 : 2]);
        } catch (NumberFormatException e) {
            value = 0;
        }
        if (!(value > 0) || value > 1e9 || p[0].equals("points") && value != Math.rint(value) || booster && value <= 1) {
            throw new IllegalArgumentException("\"" + text + "\": " + (booster ? "the multiplier must be greater than 1" : "the number is wrong"));
        }
        return new Gift(p[0], skill, value, booster ? Span.parse(p[3]) : 0);
    }

    private String[] values(Gift g) {
        Skill s = plugin.engine().skill(g.skill);
        return new String[] {"skill", boosters.skill(g.skill), "color", s == null ? "#FFD166" : s.color, "value", g.kind.endsWith("booster") ? Scale.text(g.value) : plugin.messages().number(g.value),
                "time", plugin.messages().time(g.seconds)};
    }

    /** One item. @param text as above. @throws IllegalArgumentException with the reason */
    public ItemStack item(String text) {
        Gift g = gift(text);
        ItemStack item = Items.parse(plugin.getConfig().getString("items." + g.kind));
        if (item == null) {
            plugin.getLogger().warning("config.yml: items." + g.kind + ": no such item, PAPER is used");
            item = new ItemStack(Material.PAPER);
        }
        ItemMeta meta = item.getItemMeta();
        meta.setDisplayName(plugin.messages().get("item." + g.kind + ".name", values(g)));
        List<String> lore = new ArrayList<>();
        for (String line : plugin.messages().rawList("item." + g.kind + ".lore")) {
            lore.add(Messages.format(null, line, values(g)));
        }
        meta.setLore(lore);
        meta.getPersistentDataContainer().set(key, PersistentDataType.STRING, g.toString());
        item.setItemMeta(meta);
        return item;
    }

    private String text(ItemStack item) {
        return item == null || item.getType().isAir() || !item.hasItemMeta() ? null : item.getItemMeta().getPersistentDataContainer().get(key, PersistentDataType.STRING);
    }

    @EventHandler(priority = EventPriority.HIGH)
    public void onUse(PlayerInteractEvent e) {
        String text = e.getHand() == null ? null : text(e.getItem());
        if (text == null || e.getAction() != Action.RIGHT_CLICK_AIR && e.getAction() != Action.RIGHT_CLICK_BLOCK) {
            return;
        }
        if (e.getAction() == Action.RIGHT_CLICK_BLOCK && e.getClickedBlock().getType().isInteractable() && !e.getPlayer().isSneaking()) {
            e.setUseItemInHand(Event.Result.DENY); // a chest or a door is opened, the item stays
            return;
        }
        e.setCancelled(true);
        use(e.getPlayer(), e.getHand(), text);
    }

    private void use(Player p, EquipmentSlot hand, String text) {
        Gift g;
        try {
            g = gift(text);
        } catch (IllegalArgumentException e) {
            plugin.messages().send(p, "item.gone"); // the skill was removed from skills.yml
            return;
        }
        Profile profile = plugin.data().get(p);
        if (profile.isBroken()) {
            plugin.messages().send(p, "data.closed");
            return;
        }
        String id = UUID.randomUUID().toString().substring(0, 13);
        Skill skill = plugin.engine().skill(g.skill);
        double was = skill == null ? 0 : profile.view().xp(skill.id);
        if (g.kind.equals("scroll") && was >= skill.total(skill.maxLevel)) {
            plugin.messages().send(p, "item.max", values(g));
            return;
        }
        Predicate<Data> change;
        switch (g.kind) {
            case "scroll":
                change = d -> {
                    plugin.engine().apply(d, skill, Math.min(skill.total(skill.maxLevel), d.xp(skill.id) + g.value));
                    return true;
                };
                break;
            case "points":
                change = d -> {
                    d.points += (int) g.value;
                    return true;
                };
                break;
            case "booster":
                change = d -> Boosters.add(d, id, g.skill, g.value, g.seconds, p.getName());
                break;
            default:
                change = d -> {
                    d.settings.put(GLOBAL + id, g.skill + ";" + g.value + ";" + g.seconds);
                    return true;
                };
        }
        // the item is asked again: nothing may come between the look and the change
        ItemStack item = hand == EquipmentSlot.OFF_HAND ? p.getInventory().getItemInOffHand() : p.getInventory().getItemInMainHand();
        if (!text.equals(text(item)) || !plugin.data().bound(p, change, () -> {
            ItemStack rest = item.clone();
            rest.setAmount(item.getAmount() - 1);
            ItemStack to = rest.getAmount() > 0 ? rest : null;
            if (hand == EquipmentSlot.OFF_HAND) {
                p.getInventory().setItemInOffHand(to);
            } else {
                p.getInventory().setItemInMainHand(to);
            }
        })) {
            return;
        }
        Compat.sound(p.getLocation(), "entity.player.levelup", 0.6f, 1.6f);
        if (g.kind.equals("scroll")) {
            plugin.engine().after(profile, skill, was);
        } else if (g.kind.equals("booster")) {
            boosters.started(p, g.skill, g.value, g.seconds);
            return;
        } else if (g.kind.equals("global-booster")) {
            p.saveData(); // everybody has it from now on, so the item must not come back after a crash
            globals(p);
            return;
        }
        plugin.messages().send(p, "item." + g.kind + ".used", values(g));
    }

    /** Boosters for everybody that were used and are not at the server yet. */
    private void globals(Player p) {
        Profile profile = plugin.data().get(p);
        Map<String, String> found = new HashMap<>(profile.view().settings);
        found.keySet().removeIf(k -> !k.startsWith(GLOBAL));
        found.forEach((k, v) -> {
            String[] x = v.split(";");
            boosters.give(null, k.substring(GLOBAL.length()), x[0], Double.parseDouble(x[1]), Long.parseLong(x[2]), p.getName());
            if (plugin.data().saveNow(plugin.data().server())) {
                profile.edit(d -> d.settings.remove(k) != null);
            }
        });
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onJoin(PlayerJoinEvent e) {
        globals(e.getPlayer());
    }

    /** An item of the plugin may be a block or be good for crafting: then it would be lost by mistake. */
    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onPlace(BlockPlaceEvent e) {
        if (text(e.getItemInHand()) != null) {
            e.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.HIGH)
    public void onCraft(PrepareItemCraftEvent e) {
        for (ItemStack i : e.getInventory().getMatrix()) {
            if (text(i) != null) {
                e.getInventory().setResult(null);
                return;
            }
        }
    }
}
