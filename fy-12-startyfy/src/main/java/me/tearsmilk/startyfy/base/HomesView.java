package me.tearsmilk.startyfy.base;

import me.tearsmilk.startyfy.StartyFyPlugin;
import me.tearsmilk.startyfy.api.ClaimInfo;
import me.tearsmilk.startyfy.api.ClaimsApi;
import me.tearsmilk.startyfy.gui.Icons;
import me.tearsmilk.startyfy.gui.Menu;
import me.tearsmilk.startyfy.util.Ground;
import me.tearsmilk.startyfy.util.Messages;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.OfflinePlayer;
import org.bukkit.World;
import org.bukkit.entity.Player;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;

/** /homes PLAYER for admins: his homes behind copper doors, then his claims behind oxidised ones, a chain after each. */
final class HomesView {

    /** Five lines without the last place, so that a door and its chain stay together. */
    static final int PAIRS = 22;

    enum What { HOME, HOME_CHAIN, CLAIM, CLAIM_CHAIN }

    /** One place of the menu. */
    static final class Cell {
        final int slot;
        final What what;
        /** Which home or claim, from 0. */
        final int index;

        Cell(int slot, What what, int index) {
            this.slot = slot;
            this.what = what;
            this.index = index;
        }
    }

    private final StartyFyPlugin plugin;

    HomesView(StartyFyPlugin plugin) {
        this.plugin = plugin;
    }

    static int pages(int homes, int claims) {
        return Math.max(1, (homes + claims + PAIRS - 1) / PAIRS);
    }

    static List<Cell> layout(int homes, int claims, int page) {
        List<Cell> out = new ArrayList<>();
        for (int i = page * PAIRS; i < Math.min(homes + claims, (page + 1) * PAIRS); i++) {
            int slot = (i - page * PAIRS) * 2;
            boolean home = i < homes;
            int index = home ? i : i - homes;
            out.add(new Cell(slot, home ? What.HOME : What.CLAIM, index));
            out.add(new Cell(slot + 1, home ? What.HOME_CHAIN : What.CLAIM_CHAIN, index));
        }
        return out;
    }

    void open(Player p, OfflinePlayer who, String name, Map<String, String> homes, int wanted) {
        List<Map.Entry<String, String>> doors = new ArrayList<>(homes.entrySet());
        List<ClaimInfo> claims = new ArrayList<>(ClaimsApi.getClaimsOf(who.getUniqueId()));
        int pages = pages(doors.size(), claims.size());
        int page = Math.max(0, Math.min(pages - 1, wanted));
        Icons icons = plugin.icons();
        Menu m = icons.menu(p, "homes-of", 6, "player", name, "homes", String.valueOf(doors.size()), "claims", String.valueOf(claims.size()));
        for (Cell c : layout(doors.size(), claims.size(), page)) {
            switch (c.what) {
                case HOME: {
                    Map.Entry<String, String> e = doors.get(c.index);
                    m.put(c.slot, icons.button(p, "homes-of", "home", Material.OAK_DOOR, "home", e.getKey(), "place", Spot.show(e.getValue())), (pl, click) -> {
                        if (click.isRightClick()) {
                            go(pl, Spot.read(e.getValue()), name + ": " + e.getKey());
                        } else {
                            open(pl, who, name, homes, page); // every click uses up the drawn menu: draw it again
                        }
                    });
                    break;
                }
                case CLAIM: {
                    ClaimInfo claim = claims.get(c.index);
                    double[] at = place(claim);
                    m.put(c.slot, icons.button(p, "homes-of", "claim", Material.IRON_DOOR, "claim", claim.getName(), "world", claim.getWorld(),
                            "x", String.valueOf((int) Math.floor(at[0])), "y", String.valueOf((int) Math.floor(at[1])), "z", String.valueOf((int) Math.floor(at[2])),
                            "owner", owners(claim, who, name), "members", String.valueOf(claim.getMembers().size())), (pl, click) -> {
                        if (click.isRightClick()) {
                            go(pl, claim);
                        } else {
                            open(pl, who, name, homes, page);
                        }
                    });
                    break;
                }
                default:
                    m.put(c.slot, icons.button(p, "homes-of", c.what == What.HOME_CHAIN ? "home-chain" : "claim-chain", Material.IRON_BARS), null);
            }
        }
        if (doors.isEmpty() && claims.isEmpty()) {
            m.put(22, icons.button(p, "homes-of", "empty", Material.BARRIER), null);
        }
        if (page > 0) {
            m.put(45, icons.button(p, "common", "previous", Material.ARROW), (pl, click) -> open(pl, who, name, homes, page - 1));
        }
        m.put(49, icons.button(p, "homes-of", "close", Material.BARRIER, "page", String.valueOf(page + 1), "pages", String.valueOf(pages)), (pl, click) -> pl.closeInventory());
        if (page < pages - 1) {
            m.put(53, icons.button(p, "common", "next", Material.ARROW), (pl, click) -> open(pl, who, name, homes, page + 1));
        }
        plugin.menus().open(p, m);
    }

    private static String owners(ClaimInfo claim, OfflinePlayer who, String name) {
        return claim.getOwners().stream().map(id -> id.equals(who.getUniqueId()) ? name : name(id)).sorted().collect(Collectors.joining(", "));
    }

    private static String name(UUID id) {
        String name = Bukkit.getOfflinePlayer(id).getName();
        return name == null ? id.toString().substring(0, 8) : name;
    }

    /** Its home, else the middle of it. */
    private static double[] place(ClaimInfo c) {
        double[] home = c.getHome();
        if (home != null) {
            return home;
        }
        int[] a = c.getMin();
        int[] b = c.getMax();
        return new double[] {(a[0] + b[0]) / 2 + 0.5, (a[1] + b[1]) / 2, (a[2] + b[2]) / 2 + 0.5, 0, 0};
    }

    private void go(Player p, ClaimInfo claim) {
        World w = Bukkit.getWorld(claim.getWorld());
        double[] at = place(claim);
        Location to = w == null ? null : new Location(w, at[0], at[1], at[2], (float) at[3], (float) at[4]);
        if (to == null || claim.getHome() != null) {
            go(p, to, claim.getName());
            return;
        }
        p.closeInventory();
        Ground.at(plugin.sched(), to, () -> { // the middle may be deep in the rock: the ground above it
            Location top = to.clone();
            top.setY(w.getEnvironment() == World.Environment.NETHER ? to.getY() : w.getHighestBlockYAt(to) + 1);
            plugin.sched().entity(p, () -> go(p, top, claim.getName()));
        });
    }

    private void go(Player p, Location to, String what) {
        p.closeInventory();
        if (to == null) {
            plugin.messages().send(p, "travel.no-world");
        } else {
            plugin.travel().go(p, to, () -> plugin.messages().send(p, "home.here", "home", Messages.literal(what)));
        }
    }
}
