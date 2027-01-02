package me.tearsmilk.startyfy.gui;

import me.tearsmilk.startyfy.StartyFyPlugin;
import org.bukkit.Material;
import org.bukkit.entity.Player;

import java.util.function.IntConsumer;

/** A menu of any number of equal icons: centred lines inside the frame, arrows when there are more than fit. */
public final class Pages {

    private static final int PAGE = 28;
    private static final String[] COLUMNS = {"", "4", "35", "246", "1357", "23456", "123567", "1234567"};

    public final Menu menu;
    private final StartyFyPlugin plugin;
    private final Player player;
    private final int count;
    private final int page;
    private final int lines;

    public Pages(StartyFyPlugin plugin, Player player, String key, int count, int page, String... values) {
        this.plugin = plugin;
        this.player = player;
        this.count = count;
        this.page = Math.max(0, Math.min(page, (count - 1) / PAGE));
        this.lines = Math.max(1, (here() + 6) / 7);
        this.menu = plugin.icons().menu(player, key, lines + 2, values);
    }

    public int from() {
        return page * PAGE;
    }

    /** How many are on this page. */
    public int here() {
        return Math.max(0, Math.min(PAGE, count - from()));
    }

    public int slot(int index) {
        int left = index;
        for (int line = 0; line < lines; line++) {
            int here = here() / lines + (line < here() % lines ? 1 : 0);
            if (left < here) {
                return (line + 1) * 9 + COLUMNS[here].charAt(left) - '0';
            }
            left -= here;
        }
        throw new IndexOutOfBoundsException(String.valueOf(index));
    }

    /** @param to draws another page */
    public void open(IntConsumer to) {
        Icons icons = plugin.icons();
        int bottom = menu.size() - 9;
        if (page > 0) {
            menu.put(bottom, icons.button(player, "common", "previous", Material.ARROW), (p, c) -> to.accept(page - 1));
        }
        if (count > from() + PAGE) {
            menu.put(bottom + 8, icons.button(player, "common", "next", Material.ARROW), (p, c) -> to.accept(page + 1));
        }
        plugin.menus().open(player, menu);
    }
}
