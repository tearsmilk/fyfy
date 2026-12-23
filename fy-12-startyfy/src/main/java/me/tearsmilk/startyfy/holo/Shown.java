package me.tearsmilk.startyfy.holo;

import me.tearsmilk.startyfy.StartyFyPlugin;
import me.tearsmilk.startyfy.gui.Icons;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.entity.ArmorStand;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;

import java.util.ArrayList;
import java.util.List;

/**
 * The entities of one page as they stand in the world, for everybody or for one player. All methods on the thread that
 * owns the place.
 */
final class Shown {

    /** Lines of text that stand together, or one item. */
    private static final class Part {
        final String item;
        final List<Integer> lines = new ArrayList<>();
        Entity entity;
        String text;
        double y;

        Part(String item) {
            this.item = item;
        }
    }

    private static final double LINE = .25;
    private static final double OLD_LINE = .27;
    private static final double ITEM = .55;

    private final StartyFyPlugin plugin;
    private final List<Part> parts = new ArrayList<>();
    private final Location base;
    private final Displays.Look look;
    private final Player only;
    final double height;

    /** @param base the middle of the upper edge. @param only the one player who sees it, or null for everybody */
    Shown(StartyFyPlugin plugin, Location base, List<String> lines, Displays.Look look, Player only) {
        this.plugin = plugin;
        this.base = base;
        this.look = look;
        this.only = only;
        Part last = null;
        for (int i = 0; i < lines.size(); i++) {
            String l = lines.get(i);
            if (l.startsWith(Holo.ITEM)) {
                parts.add(new Part(l.substring(Holo.ITEM.length()).trim()));
                last = null;
            } else {
                if (last == null || !Displays.MODERN) {
                    parts.add(last = new Part(null));
                }
                last.lines.add(i);
            }
        }
        double y = 0;
        double scale = Displays.MODERN ? look.scale : 1;
        for (Part p : parts) {
            y -= (p.item != null ? ITEM : Displays.MODERN ? LINE * p.lines.size() : OLD_LINE) * scale;
            p.y = y;
        }
        height = -y;
    }

    /** @param texts one for every line of the page, already filled in; spawns what is missing and changes what is different */
    void update(List<String> texts) {
        for (Part p : parts) {
            StringBuilder b = new StringBuilder();
            for (int n : p.lines) {
                b.append(b.length() == 0 && n == p.lines.get(0) ? "" : "\n").append(n < texts.size() ? texts.get(n) : "");
            }
            String text = b.toString();
            boolean gone = p.entity == null || !p.entity.isValid();
            if (gone) {
                Location at = base.clone().add(0, p.y, 0);
                if (p.item != null) {
                    p.entity = Displays.item(at.add(0, ITEM * look.scale / (Displays.MODERN ? 2 : 4), 0), Icons.look(p.item, Material.STONE), look, only == null);
                } else if (Displays.MODERN) {
                    p.entity = Displays.text(at, text, look, only == null);
                } else {
                    p.entity = Displays.stand(at.subtract(0, .1, 0), text); // the name of a small marker hangs a little above it
                }
                if (only != null) {
                    Displays.show(plugin, only, p.entity, true);
                }
            } else if (p.item == null && !text.equals(p.text)) {
                if (Displays.MODERN) {
                    Displays.set(p.entity, "setText", text);
                } else {
                    Displays.name((ArmorStand) p.entity, text);
                }
            } else if (p.item != null && !Displays.MODERN) {
                p.entity.getPassengers().forEach(i -> i.setTicksLived(1)); // an item would vanish after five minutes
            }
            p.text = text;
        }
    }

    void remove() {
        for (Part p : parts) {
            if (p.entity != null) {
                Displays.remove(p.entity);
                p.entity = null;
            }
        }
    }
}
