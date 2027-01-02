package me.tearsmilk.skillsfy.gui;

import me.tearsmilk.skillsfy.SkillsFyPlugin;
import me.tearsmilk.skillsfy.engine.Skill;
import me.tearsmilk.skillsfy.hook.Hooks;
import me.tearsmilk.skillsfy.util.Colors;
import me.tearsmilk.skillsfy.util.Messages;
import org.bukkit.Material;
import org.bukkit.configuration.file.YamlConfiguration;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

/** Writes a menu with all skills as a ready file for other menu plugins. A click there opens the menu of this plugin. */
public final class MenuExporter {

    public static final List<String> TARGETS = Collections.unmodifiableList(Arrays.asList("deluxemenus", "chestcommands"));

    private final SkillsFyPlugin plugin;
    private boolean deluxe;
    private YamlConfiguration out;

    public MenuExporter(SkillsFyPlugin plugin) {
        this.plugin = plugin;
    }

    private static String amp(String text) {
        return Colors.toAmpersand(Messages.format(null, text));
    }

    /** @param target one of {@link #TARGETS} @return the files, below plugins/SkillsFy/export */
    public List<File> export(String target) throws IOException {
        deluxe = target.equals("deluxemenus");
        YamlConfiguration menus = plugin.read("menus.yml");
        menus.setDefaults(plugin.bundled("menus.yml"));
        List<Skill> skills = new ArrayList<>(plugin.engine().skills());
        skills = skills.subList(0, Math.min(28, skills.size()));
        int lines = Math.max(1, Math.min(4, (skills.size() + 6) / 7));
        int size = (lines + 2) * 9;
        String title = amp(plugin.messages().plain("gui.profile.title"));
        out = new YamlConfiguration();
        if (deluxe) {
            out.set("menu_title", title);
            out.set("open_command", Collections.singletonList("skillsmenu"));
            out.set("size", size);
        } else {
            out.set("menu-settings.name", title);
            out.set("menu-settings.rows", size / 9);
            out.set("menu-settings.commands", Collections.singletonList("skillsmenu"));
        }
        int[] slots = Look.spread(skills.size(), lines);
        for (int i = 0; i < skills.size(); i++) {
            Skill skill = skills.get(i);
            List<String> lore = new ArrayList<>();
            skill.description.forEach(d -> lore.add(amp("&7" + d)));
            button("skill" + i, skill.icon, slots[i], amp(Menus.name(skill)), lore, "skills info " + skill.id);
        }
        String[][] more = {{"tops", "top"}, {"shop", "shop"}, {"claims", "claim"}, {"settings", "settings"}};
        int[] places = {2, 3, 5, 6};
        for (int i = 0; i < more.length; i++) {
            button(more[i][0], menus.getString("profile." + more[i][0]), size - 9 + places[i],
                    amp(plugin.messages().plain("gui.profile." + more[i][0] + ".name")), Collections.emptyList(), "skills " + more[i][1]);
        }
        File file = new File(plugin.getDataFolder(), "export/" + (deluxe ? "DeluxeMenus/gui_menus/" : "ChestCommands/menu/") + "skillsfy.yml");
        out.save(file);
        return Collections.singletonList(file);
    }

    private void button(String key, String icon, int slot, String name, List<String> lore, String command) {
        String p = (deluxe ? "items." : "") + key + ".";
        if (deluxe) {
            item(p, icon);
            out.set(p + "slot", slot);
            out.set(p + "display_name", name);
            out.set(p + "lore", lore);
            out.set(p + "click_commands", Collections.singletonList("[player] " + command));
        } else {
            out.set(p + "MATERIAL", material(icon));
            out.set(p + "POSITION-X", slot % 9 + 1);
            out.set(p + "POSITION-Y", slot / 9 + 1);
            out.set(p + "NAME", name);
            out.set(p + "LORE", lore);
            out.set(p + "ACTIONS", Collections.singletonList(command));
        }
    }

    private static String material(String line) {
        return Icons.item(line, Material.BOOK).getType().name();
    }

    /** Material, model and shine; a custom item is written as "nexo-id". */
    private void item(String path, String line) {
        String[] words = line.trim().split("\\s+");
        if (Hooks.isCustomRef(words[0])) {
            String[] ref = words[0].split(":", 2);
            out.set(path + "material", ref[0].toLowerCase(Locale.ROOT) + "-" + ref[1]);
        } else {
            out.set(path + "material", material(line));
        }
        for (int i = 1; i < words.length; i++) {
            String low = words[i].toLowerCase(Locale.ROOT);
            if (low.equals("glow")) {
                out.set(path + "enchantments", Collections.singletonList("lure;1"));
                out.set(path + "item_flags", Collections.singletonList("HIDE_ENCHANTS"));
            } else if (low.matches("cmd=\\d{1,9}")) {
                out.set(path + "model_data", Integer.parseInt(low.substring(4)));
            } else if (low.startsWith("model=")) {
                out.set(path + "item_model", words[i].substring(6));
            }
        }
    }
}
