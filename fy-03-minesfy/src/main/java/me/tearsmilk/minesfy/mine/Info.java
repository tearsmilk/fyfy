package me.tearsmilk.minesfy.mine;

import me.tearsmilk.minesfy.MinesFyPlugin;
import org.bukkit.block.data.BlockData;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/** Values for holograms, menus and placeholders, in one place so they always agree. */
public final class Info {

    private final MinesFyPlugin plugin;

    public Info(MinesFyPlugin plugin) {
        this.plugin = plugin;
    }

    /** {name}, value pairs for Messages.format. */
    public String[] values(Mine m) {
        MineType type;
        int left;
        int total;
        double percent;
        long seconds;
        int queue;
        boolean resetting;
        synchronized (m) {
            type = plugin.store().type(m.current);
            left = m.left();
            total = m.total;
            percent = m.percent();
            seconds = m.secondsLeft();
            queue = m.queue.size();
            resetting = m.resetting;
        }
        MineType next = plugin.service().known(m);
        String none = plugin.messages().plain("info.none");
        return new String[] {"mine", m.name, "id", m.id,
                "type", type == null ? none : type.name,
                "rarity", type == null ? none : plugin.store().rarity(type.rarity).name,
                "percent", String.valueOf((int) Math.ceil(percent)), "bar", bar(percent),
                "left", String.valueOf(left), "total", String.valueOf(total), "mined", String.valueOf(total - left),
                "time", resetting ? plugin.messages().plain("info.resetting") : seconds < 0 ? plugin.messages().plain("info.never") : time(seconds),
                "next", next == null ? plugin.messages().plain("info.random") : next.name,
                "queue", String.valueOf(queue), "threshold", number(m.threshold)};
    }

    private String bar(double percent) {
        int length = 20;
        int full = (int) Math.round(percent * length / 100D);
        StringBuilder out = new StringBuilder(plugin.messages().plain("info.bar-full"));
        for (int i = 0; i < length; i++) {
            if (i == full) {
                out.append(plugin.messages().plain("info.bar-empty"));
            }
            out.append('|');
        }
        return out.toString();
    }

    public static String time(long seconds) {
        return seconds >= 3600 ? String.format("%d:%02d:%02d", seconds / 3600, seconds / 60 % 60, seconds % 60)
                : String.format("%d:%02d", seconds / 60, seconds % 60);
    }

    public static String number(double v) {
        return v == Math.rint(v) ? String.valueOf((long) v) : String.format(Locale.US, "%.2f", v).replaceAll("\\.?0+$", "");
    }

    /** "Name 35%" lines, the biggest share first. */
    public List<String> blocks(MineType t, int max) {
        List<String> out = new ArrayList<>();
        if (t == null) {
            return out;
        }
        List<Map.Entry<String, Double>> list = new ArrayList<>(t.blocks.entrySet());
        list.sort((a, b) -> Double.compare(b.getValue(), a.getValue()));
        double sum = 0;
        for (Map.Entry<String, Double> e : list) {
            sum += MineType.parse(e.getKey()) == null ? 0 : e.getValue();
        }
        for (Map.Entry<String, Double> e : list) {
            BlockData d = MineType.parse(e.getKey());
            if (d == null || out.size() >= max) {
                continue;
            }
            out.add(plugin.messages().raw("info.block", "{block} {percent}%").replace("{block}", name(d.getMaterial().name()))
                    .replace("{percent}", number(e.getValue() * 100D / sum)));
        }
        return out;
    }

    /** Block and item names from the language file, otherwise "Diamond Ore" from the id. */
    public String name(String material) {
        String key = material.toLowerCase(Locale.ROOT);
        String known = plugin.messages().raw("materials." + key, null);
        if (known != null) {
            return known;
        }
        StringBuilder out = new StringBuilder();
        for (String word : key.split("_")) {
            out.append(out.length() == 0 ? "" : " ").append(Character.toUpperCase(word.charAt(0))).append(word.substring(1));
        }
        return out.toString();
    }
}
