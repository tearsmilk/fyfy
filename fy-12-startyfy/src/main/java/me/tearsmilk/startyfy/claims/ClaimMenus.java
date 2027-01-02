package me.tearsmilk.startyfy.claims;

import me.tearsmilk.startyfy.StartyFyPlugin;
import me.tearsmilk.startyfy.brand.Brand;
import me.tearsmilk.startyfy.economy.Economy;
import me.tearsmilk.startyfy.gui.Icons;
import me.tearsmilk.startyfy.gui.Menu;
import me.tearsmilk.startyfy.util.Messages;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.SkullMeta;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.function.IntConsumer;

/** /rg without words: claims, their people and flags. Every click asks again whether he still may. */
final class ClaimMenus {

    private static final int PAGE = 28;

    private final ClaimsModule claims;
    private final StartyFyPlugin plugin;
    ClaimCommands commands;

    ClaimMenus(ClaimsModule claims, StartyFyPlugin plugin) {
        this.claims = claims;
        this.plugin = plugin;
    }

    private static int slot(int i) {
        return 10 + i / 7 * 9 + i % 7;
    }

    private void pages(Player p, Menu m, int size, int page, IntConsumer go, Runnable back) {
        Icons i = plugin.icons();
        if (page > 0) {
            m.put(45, i.button(p, "common", "previous", Material.ARROW), (x, t) -> go.accept(page - 1));
        }
        if (size > (page + 1) * PAGE) {
            m.put(53, i.button(p, "common", "next", Material.ARROW), (x, t) -> go.accept(page + 1));
        }
        if (back != null) {
            m.put(49, i.button(p, "common", "back", Material.SPECTRAL_ARROW), (x, t) -> back.run());
        }
    }

    void open(Player p) {
        list(p, 0);
    }

    private void list(Player p, int page) {
        Icons i = plugin.icons();
        Menu m = i.menu(p, "claims", 6);
        List<Claim> all = claims.of(p.getUniqueId(), false);
        for (int n = 0; n < PAGE && page * PAGE + n < all.size(); n++) {
            Claim c = all.get(page * PAGE + n);
            m.put(slot(n), i.button(p, "claims", c.owns(p.getUniqueId()) ? "own" : "guest", Material.GRASS_BLOCK, claims.values(c)), (x, t) -> claim(p, c.name));
        }
        long most = claims.limit(p, "count", claims.count);
        Claim here = claims.at(p.getLocation());
        m.put(4, i.button(p, "claims", "help", Material.BOOK, "count", String.valueOf(claims.of(p.getUniqueId(), true).size()),
                "limit", most == Long.MAX_VALUE ? "∞" : String.valueOf(most), "claim", here == null ? plugin.messages().raw("claims.free-land", "") : here.name), null);
        m.put(47, i.button(p, "claims", "wand", Material.WOODEN_AXE), (x, t) -> {
            p.closeInventory();
            p.performCommand(Brand.command("rg wand"));
        });
        if (!claims.blocks.kinds().isEmpty()) {
            m.put(51, i.button(p, "claims", "shop", Material.LODESTONE), (x, t) -> shop(p));
        }
        pages(p, m, all.size(), page, n -> list(p, n), null);
        plugin.menus().open(p, m);
    }

    /** The claim with this name, or null after telling him that it is gone. */
    private Claim fresh(Player p, Claim old) {
        if (old.box == null) {
            return p.hasPermission(ClaimsModule.ADMIN) ? old : null;
        }
        Claim c = claims.index().byName(old.name);
        if (c == null) {
            p.closeInventory();
            plugin.messages().send(p, "claims.unknown", "claim", old.name);
        }
        return c;
    }

    private boolean manage(Player p, Claim c) {
        if (c != null && !commands.manages(p, c)) {
            plugin.messages().send(p, "claims.not-yours", "claim", c.name);
            p.closeInventory();
            return false;
        }
        return c != null;
    }

    void claim(Player p, String name) {
        Claim c = claims.index().byName(name);
        if (c == null) {
            list(p, 0);
            return;
        }
        Icons i = plugin.icons();
        Menu m = i.menu(p, "claim", 5, "claim", c.name);
        m.put(4, i.button(p, "claim", "info", Material.PAPER, claims.values(c)), null);
        m.put(20, i.button(p, "claim", "people", Material.PLAYER_HEAD, claims.values(c)), (x, t) -> people(p, c, 0));
        m.put(21, i.button(p, "claim", "flags", Material.LEVER), (x, t) -> flags(p, c));
        m.put(22, i.button(p, "claim", "border", Material.BLAZE_POWDER), (x, t) -> {
            p.closeInventory();
            p.performCommand(Brand.command("rg show ") + c.name);
        });
        m.put(23, i.button(p, "claim", "home", Material.RED_BED), (x, t) -> {
            p.closeInventory();
            Claim now = fresh(p, c);
            if (now != null) {
                commands.home(p, now);
            }
        });
        if (commands.manages(p, c)) {
            m.put(24, i.button(p, "claim", "rename", Material.NAME_TAG), (x, t) -> plugin.prompts().ask(p, "claims.type-name", line -> {
                Claim now = fresh(p, c);
                if (line != null && manage(p, now)) {
                    commands.rename(p, now, line);
                }
            }));
            m.put(31, i.button(p, "claim", "remove", Material.LAVA_BUCKET), (x, t) -> sure(p, c));
        }
        m.put(40, i.button(p, "common", "back", Material.SPECTRAL_ARROW), (x, t) -> list(p, 0));
        plugin.menus().open(p, m);
    }

    void sure(Player p, Claim c) {
        Icons i = plugin.icons();
        Menu m = i.menu(p, "claim-remove", 3, "claim", c.name);
        m.put(11, i.button(p, "claim-remove", "yes", Material.LIME_CONCRETE, claims.values(c)), (x, t) -> {
            Claim now = fresh(p, c);
            if (manage(p, now)) {
                p.closeInventory();
                if (now.block != null) {
                    plugin.messages().send(p, "claims.break-block", "x", String.valueOf(now.block[0]), "y", String.valueOf(now.block[1]), "z", String.valueOf(now.block[2]));
                } else {
                    claims.drop(p, now);
                }
            }
        });
        m.put(15, i.button(p, "claim-remove", "no", Material.RED_CONCRETE), (x, t) -> claim(p, c.name));
        plugin.menus().open(p, m);
    }

    // ---------------------------------------------------------------- people

    private void people(Player p, Claim c, int page) {
        Icons i = plugin.icons();
        boolean manages = commands.manages(p, c);
        Menu m = i.menu(p, "claim-people", 6, "claim", c.name);
        List<UUID> all = new ArrayList<>(c.owners());
        all.addAll(c.members());
        for (int n = 0; n < PAGE && page * PAGE + n < all.size(); n++) {
            UUID id = all.get(page * PAGE + n);
            boolean owner = c.owns(id);
            String name = claims.nameOf(id);
            ItemStack head = i.button(p, "claim-people", owner ? "owner" : manages ? "member" : "member-view", Material.PLAYER_HEAD, "player", Messages.literal(name));
            Player on = Bukkit.getPlayer(id);
            if (on != null && head.getItemMeta() instanceof SkullMeta) {
                SkullMeta meta = (SkullMeta) head.getItemMeta();
                meta.setOwningPlayer(on);
                head.setItemMeta(meta);
            }
            m.put(slot(n), head, owner || !manages ? null : (x, t) -> {
                Claim now = fresh(p, c);
                if (manage(p, now)) {
                    if (now.member(id, false)) {
                        claims.save();
                        plugin.messages().send(p, "claims.member-removed", "player", Messages.literal(name), "claim", now.name);
                    }
                    people(p, now, page);
                }
            });
        }
        if (manages) {
            m.put(51, i.button(p, "claim-people", "add", Material.EMERALD), (x, t) -> plugin.prompts().ask(p, "claims.type-player", line -> {
                Claim now = fresh(p, c);
                if (line != null && manage(p, now)) {
                    commands.change(p, now, line, false, true);
                }
            }));
        }
        pages(p, m, all.size(), page, n -> people(p, c, n), () -> claim(p, c.name));
        plugin.menus().open(p, m);
    }

    // ---------------------------------------------------------------- flags

    private static Material look(Flag f) {
        switch (f) {
            case BUILD: return Material.BRICKS;
            case USE: return Material.LEVER;
            case CHESTS: return Material.CHEST;
            case ANIMALS: return Material.LEAD;
            case VEHICLES: return Material.MINECART;
            case ENTRY: return Material.OAK_DOOR;
            case PEARLS: return Material.ENDER_PEARL;
            case PICKUP: return Material.HOPPER;
            case PVP: return Material.IRON_SWORD;
            case MONSTERS: return Material.ZOMBIE_HEAD;
            case EXPLOSIONS: return Material.TNT;
            case FIRE: return Material.FLINT_AND_STEEL;
            case MOB_GRIEF: return Material.CREEPER_HEAD;
            case LEAVES: return Material.OAK_LEAVES;
            case HUNGER: return Material.BREAD;
            default: return Material.OAK_SIGN;
        }
    }

    void flags(Player p, Claim c) {
        Icons i = plugin.icons();
        Messages t = plugin.messages();
        boolean manages = c.box == null ? p.hasPermission(ClaimsModule.ADMIN) : commands.manages(p, c);
        Menu m = i.menu(p, "claim-flags", 6, "claim", c.box == null ? c.world : c.name);
        int n = 0;
        for (Flag f : Flag.values()) {
            if (f.text && c.box == null) {
                continue;
            }
            String v = c.flag(f);
            boolean allowed = v != null ? v.equals("allow") : c.box == null || claims.usual.getOrDefault(f, f.byDefault);
            boolean may = manages && commands.mayChange(p, f);
            ItemStack item = i.button(p, "claim-flags", f.id, look(f), "value", f.text ? v == null ? t.raw("claims.nobody", "-") : Messages.literal(v)
                    : t.raw("claims.value." + (allowed ? "allow" : "deny"), "") + (v == null ? t.raw("claims.value.usual", "") : ""));
            List<String> more = new ArrayList<>();
            for (String line : t.rawList("claims.flag-hint." + (!may ? "locked" : f.text ? "text" : "switch"))) {
                more.add(Messages.format(null, line));
            }
            Icons.more(item, more);
            m.put(slot(n++), allowed && !f.text ? Icons.glow(item) : item, !may ? null : (x, click) -> {
                Claim now = fresh(p, c);
                if (now == null || now.box != null && !manage(p, now)) {
                    return;
                }
                if (f.text) {
                    if (click.isRightClick()) {
                        commands.set(p, now, f, "reset");
                        flags(p, now);
                    } else {
                        plugin.prompts().ask(p, "claims.type-text", line -> {
                            Claim then = fresh(p, now);
                            if (line != null && manage(p, then)) {
                                commands.set(p, then, f, line);
                            }
                        });
                    }
                    return;
                }
                commands.set(p, now, f, click.isRightClick() ? "reset" : allowed ? "deny" : "allow");
                flags(p, now);
            });
        }
        if (c.box != null) {
            m.put(49, i.button(p, "common", "back", Material.SPECTRAL_ARROW), (x, k) -> claim(p, c.name));
        }
        plugin.menus().open(p, m);
    }

    // ---------------------------------------------------------------- private blocks

    void shop(Player p) {
        Icons i = plugin.icons();
        Menu m = i.menu(p, "claim-shop", 5);
        Economy eco = plugin.economy().resolve(null);
        int n = 0;
        for (PrivateBlocks.Kind k : claims.blocks.kinds()) {
            if (n >= 21) {
                break;
            }
            if (k.hidden) {
                continue;
            }
            boolean sale = k.price > 0 && eco != null;
            ItemStack item = sale ? i.text(Icons.look(k.look, k.block), p, "claim-shop", "sale", k.values(plugin)) : claims.blocks.display(k, p);
            m.put(slot(n++), item, !sale ? null : (x, t) -> {
                p.closeInventory();
                if (p.getInventory().firstEmpty() < 0) {
                    plugin.messages().send(p, "claims.no-room");
                } else if (!eco.withdraw(p, k.price)) {
                    plugin.messages().send(p, "claims.no-money", k.values(plugin));
                } else {
                    p.getInventory().addItem(claims.blocks.item(k, p));
                    plugin.messages().send(p, "claims.bought", k.values(plugin));
                }
            });
        }
        m.put(40, i.button(p, "common", "back", Material.SPECTRAL_ARROW), (x, t) -> list(p, 0));
        plugin.menus().open(p, m);
    }
}
