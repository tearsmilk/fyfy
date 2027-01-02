package me.tearsmilk.eventyfy.loot;

import me.tearsmilk.eventyfy.EventyFyPlugin;
import me.tearsmilk.eventyfy.module.Module;
import me.tearsmilk.eventyfy.util.ItemCodec;
import me.tearsmilk.eventyfy.util.Messages;
import me.tearsmilk.eventyfy.util.OwnedYaml;
import me.tearsmilk.eventyfy.util.Problems;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;

import java.io.File;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.List;
import java.util.Random;
import java.util.UUID;

/** Lists of loot, items saved in the game, the storage of prizes, seeds. */
public final class LootModule implements Module {

    private final EventyFyPlugin plugin;
    private final SavedItems saved;
    private final LootTables tables;
    private final Claims claims;
    private final Seeds seeds;

    public LootModule(EventyFyPlugin plugin) {
        this.plugin = plugin;
        File folder = plugin.getDataFolder();
        saved = new SavedItems(new OwnedYaml(new File(folder, "items.yml"), plugin.getLogger(), plugin::io, null));
        tables = new LootTables(new OwnedYaml(new File(folder, "loot.yml"), plugin.getLogger(), plugin::io, () -> plugin.bundled("loot.yml")), saved, plugin.getLogger());
        claims = new Claims(plugin);
        seeds = new Seeds(plugin, claims);
    }

    @Override
    public void enable() {
        claims.load();
        Bukkit.getPluginManager().registerEvents(claims, plugin);
        Bukkit.getPluginManager().registerEvents(seeds, plugin);
        LootCommands.register(plugin, this);
        for (Player p : Bukkit.getOnlinePlayers()) { // the plugin was loaded while the server runs
            plugin.sched().entity(p, () -> claims.welcome(p));
        }
        plugin.sched().globalLater(claims::settle, 60);
        plugin.sched().globalTimer(() -> {
            claims.settle();
            claims.compact();
        }, 20L * 60);
    }

    @Override
    public void reload(Problems problems) {
        plugin.saveMissing("loot.yml");
        saved.load();
        tables.load(problems);
        seeds.reload(problems);
        plugin.kinds().all().forEach(k -> {
            for (String t : k.tables()) {
                if (tables.get(t) == null) {
                    problems.add(k.event.file + ", " + k.id + (k.presents != null ? ", presents" : ", eruption"), "loot.yml has no list '" + t + "'");
                }
            }
        });
    }

    @Override
    public void disable() {
        saved.flush();
        tables.flush();
    }

    public LootTables tables() {
        return tables;
    }

    public SavedItems saved() {
        return saved;
    }

    public Claims claims() {
        return claims;
    }

    public Seeds seeds() {
        return seeds;
    }

    /** Name of a prize for a text: "Diamond", "150 coins", or the label of a command. */
    public String name(LootTable.Entry e, ItemStack item, double amount) {
        if (!e.label.isEmpty()) {
            return Messages.format(null, e.label);
        }
        return e.money != null ? plugin.messages().get("loot.money", "amount", plugin.messages().number(amount))
                : item != null ? Names.of(plugin, item) : plugin.messages().get("loot.surprise");
    }

    /** "Diamond x3, 150 coins" for a message. */
    public String describe(List<LootTable.Prize> prizes) {
        List<String> out = new ArrayList<>();
        for (LootTable.Prize z : prizes) {
            ItemStack item = z.entry.item == null ? null : z.entry.item(saved::get);
            String name = name(z.entry, item, z.amount);
            out.add(z.entry.item != null && z.amount > 1 ? plugin.messages().get("loot.ready", "item", name, "amount", String.valueOf((int) z.amount)) : name);
        }
        return String.join(plugin.messages().get("loot.comma"), out);
    }

    /** Things a player has won for sure. Written down first, then handed over; what does not fit waits in the storage. Any thread. */
    public void owe(UUID player, String playerName, List<LootTable.Prize> prizes, String source) {
        List<Claim> all = new ArrayList<>();
        for (LootTable.Prize z : prizes) {
            all.addAll(claims(player, playerName, z, source));
        }
        give(player, all);
    }

    void give(UUID player, Collection<Claim> all) {
        if (all.isEmpty()) {
            return;
        }
        claims.add(all, () -> {
            Player p = plugin.isEnabled() ? Bukkit.getPlayer(player) : null;
            if (p != null) {
                plugin.sched().entity(p, () -> {
                    if (claims.collect(p, all) > 0) {
                        plugin.messages().send(p, "rewards.stored", "count", String.valueOf(claims.count(player)));
                    }
                });
            }
        });
    }

    private List<Claim> claims(UUID player, String playerName, LootTable.Prize z, String source) {
        long now = System.currentTimeMillis();
        LootTable.Entry e = z.entry;
        if (e.money != null) {
            return z.amount <= 0 ? Collections.emptyList()
                    : Collections.singletonList(new Claim(Claims.newId(), player, Claim.Kind.MONEY, String.valueOf(z.amount), e.currency, source, now, e.label));
        }
        if (e.command != null) {
            return Collections.singletonList(new Claim(Claims.newId(), player, Claim.Kind.COMMAND, command(e, playerName), "", source, now, e.label));
        }
        ItemStack item = e.item(saved::get);
        if (item == null) {
            plugin.getLogger().warning("loot.yml: '" + e.item + "' does not exist on this server, " + playerName + " got nothing for it");
            return Collections.emptyList();
        }
        List<Claim> out = new ArrayList<>();
        for (int left = (int) z.amount; left > 0; left -= item.getMaxStackSize()) {
            ItemStack part = item.clone();
            part.setAmount(Math.min(left, item.getMaxStackSize()));
            out.add(new Claim(Claims.newId(), player, Claim.Kind.ITEM, ItemCodec.write(part), "", source, now, ""));
        }
        return out;
    }

    private static String command(LootTable.Entry e, String player) {
        String c = e.command.trim().replace("{player}", player).replace("%player%", player);
        return c.startsWith("/") ? c.substring(1) : c;
    }

    /** Several rolls of one list. */
    public List<LootTable.Prize> roll(String table, int rolls, Random random) {
        LootTable t = tables.get(table);
        List<LootTable.Prize> out = new ArrayList<>();
        for (int i = 0; i < rolls && t != null; i++) {
            LootTable.Prize z = t.roll(random, tables::get);
            if (z != null) {
                out.add(z);
            }
        }
        return out;
    }
}
