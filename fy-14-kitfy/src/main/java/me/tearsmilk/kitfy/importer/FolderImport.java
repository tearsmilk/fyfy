package me.tearsmilk.kitfy.importer;

import me.tearsmilk.kitfy.core.Span;
import me.tearsmilk.kitfy.kit.Kit;
import me.tearsmilk.kitfy.kit.Kits;
import me.tearsmilk.kitfy.util.SafeFile;
import org.bukkit.configuration.InvalidConfigurationException;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

/**
 * Plugins that keep every kit in a file of its own, with whole Bukkit items in it: Name, Cooldown, Permission,
 * OneTimeUse, FirstTimeJoinKit and Inventory with Main and Armor. Only reads.
 */
public final class FolderImport {

    private FolderImport() {}

    private static File kits(File plugin) {
        for (String name : new String[] {"Kits", "kits"}) {
            File f = new File(plugin, name);
            if (f.isDirectory()) {
                return f;
            }
        }
        return null;
    }

    private static List<File> files(File folder) {
        File[] all = folder == null ? null : folder.listFiles((d, name) -> name.toLowerCase(Locale.ROOT).endsWith(".yml"));
        if (all == null) {
            return Collections.emptyList();
        }
        Arrays.sort(all);
        return Arrays.asList(all);
    }

    /** Whether this folder of a plugin has kits of this kind. */
    public static boolean fits(File plugin) {
        for (File f : files(kits(plugin))) {
            try {
                String text = SafeFile.text(SafeFile.read(f));
                if (text.contains("Inventory:") && text.contains("Main:")) {
                    return true;
                }
            } catch (IOException | InvalidConfigurationException e) {
                // the next one
            }
        }
        return false;
    }

    public static Found read(File plugin) {
        Found out = new Found();
        for (File f : files(kits(plugin))) {
            try {
                Found.One k = kit(f.getName().substring(0, f.getName().length() - 4), RawYaml.read(SafeFile.text(SafeFile.read(f))));
                if (k == null) {
                    out.notes.add(f.getName() + ": this is not a kit");
                } else if (!Kit.validId(k.id)) {
                    out.notes.add(f.getName() + ": \"" + k.id + "\" cannot be the name of a kit here (small latin letters, digits, _ + and -)");
                } else {
                    out.kits.add(k);
                }
            } catch (IOException | InvalidConfigurationException | RuntimeException e) {
                out.notes.add(f.getName() + " cannot be read: " + String.valueOf(e.getMessage()).split("\n")[0]);
            }
        }
        looks(new File(plugin, "config.yml"), out);
        cooldowns(plugin, out);
        return out;
    }

    /** Package-private for tests. Null when it is no kit. */
    static Found.One kit(String file, Map<String, Object> y) {
        if (!(y.get("Inventory") instanceof Map)) {
            return null;
        }
        Found.One k = new Found.One(String.valueOf(y.getOrDefault("Name", file)).trim().toLowerCase(Locale.ROOT));
        k.settings.put("name", y.getOrDefault("DisplayName", ""));
        Object cooldown = y.get("Cooldown");
        long seconds = cooldown == null ? 0 : Span.seconds(cooldown);
        if (seconds < 0) {
            k.notes.add("Cooldown \"" + cooldown + "\" is not understood, it is 0 now");
        }
        k.settings.put("cooldown", Span.text(Math.max(0, seconds)));
        k.settings.put("one-time", Boolean.TRUE.equals(y.get("OneTimeUse")));
        k.settings.put("first-join", Boolean.TRUE.equals(y.get("FirstTimeJoinKit")));
        Object permission = y.get("Permission");
        if (permission != null && !String.valueOf(permission).trim().isEmpty()) {
            k.settings.put("permissions", Collections.singletonList(String.valueOf(permission).trim()));
        }
        Object commands = y.get("Commands");
        if (commands instanceof List && !((List<?>) commands).isEmpty()) {
            List<Object> lines = new ArrayList<>();
            ((List<?>) commands).forEach(c -> lines.add(String.valueOf(c).replace("%player%", "{player}").replace("%player_name%", "{player}")));
            k.settings.put("commands", lines);
        }
        for (String key : y.keySet()) {
            if (!Arrays.asList("Name", "DisplayName", "Cooldown", "OneTimeUse", "FirstTimeJoinKit", "Permission", "Commands", "Inventory").contains(key)) {
                k.notes.add("the setting " + key + " is not known here: " + y.get(key));
            }
        }
        ((Map<?, ?>) y.get("Inventory")).forEach((part, items) -> {
            String where = String.valueOf(part).toLowerCase(Locale.ROOT);
            int first = where.equals("main") ? 0 : where.equals("armor") ? 36 : where.equals("offhand") || where.equals("extra") ? 40 : -1;
            List<?> list = items instanceof List ? (List<?>) items : Collections.singletonList(items);
            for (int i = 0; i < list.size(); i++) {
                Object item = list.get(i);
                if (item == null) {
                    continue;
                }
                if (!RawYaml.isItem(item)) {
                    k.notes.add(part + ", place " + i + ": this is not an item: " + item);
                    continue;
                }
                int slot = first < 0 || first + i > 40 || first == 0 && i > 35 ? -1 : first + i;
                k.items.add(new Kits.Slot(slot, item, 1));
            }
        });
        return k;
    }

    /** portable-kits of its config.yml: how a kit looks as a bundle. */
    private static void looks(File file, Found out) {
        Object all;
        try {
            byte[] bytes = SafeFile.read(file);
            Object portable = bytes == null ? null : RawYaml.read(SafeFile.text(bytes)).get("portable-kits");
            all = portable instanceof Map ? ((Map<?, ?>) portable).get("kits") : null;
        } catch (IOException | InvalidConfigurationException e) {
            out.notes.add("config.yml cannot be read: " + String.valueOf(e.getMessage()).split("\n")[0]);
            return;
        }
        if (!(all instanceof Map)) {
            return;
        }
        ((Map<?, ?>) all).forEach((id, look) -> {
            Found.One k = out.kits.stream().filter(x -> x.id.equalsIgnoreCase(String.valueOf(id))).findFirst().orElse(null);
            Map<?, ?> m = look instanceof Map ? (Map<?, ?>) look : Collections.emptyMap();
            StringBuilder said = new StringBuilder();
            for (String[] key : new String[][] {{"display-name", "name"}, {"color", "color"}, {"badge", "badge"}}) {
                String value = m.get(key[0]) == null ? "" : String.valueOf(m.get(key[0]));
                if (!value.isEmpty()) {
                    said.append(", ").append(key[1]).append(": ").append(value);
                    if (k != null) {
                        k.settings.put("bundle." + key[1], value);
                    }
                }
            }
            if (k == null) {
                out.notes.add("bundle look for \"" + id + "\", but there is no file of such a kit" + said);
            }
        });
    }

    /**
     * Cooldowns.yml: players and kits with a time, in either order. A time in the future is the end of a cooldown, one in
     * the past the moment of the claim; seconds and milliseconds are both understood.
     */
    private static void cooldowns(File plugin, Found out) {
        for (String name : new String[] {"Cooldowns/Cooldowns.yml", "Cooldowns.yml", "cooldowns.yml"}) {
            File f = new File(plugin, name);
            if (!f.isFile()) {
                continue;
            }
            try {
                int before = out.used.size();
                walk(RawYaml.read(SafeFile.text(SafeFile.read(f))), null, null, out);
                out.notes.add(name + ": " + (out.used.size() - before) + " entries");
            } catch (IOException | InvalidConfigurationException e) {
                out.notes.add(name + " cannot be read: " + String.valueOf(e.getMessage()).split("\n")[0]);
            }
            return;
        }
    }

    static void walk(Object value, UUID player, String kit, Found out) {
        if (value instanceof Map) {
            ((Map<?, ?>) value).forEach((k, v) -> {
                String key = String.valueOf(k);
                UUID id = null;
                try {
                    id = key.length() == 36 ? UUID.fromString(key) : null;
                } catch (IllegalArgumentException e) {
                    // a kit then
                }
                boolean known = out.kits.stream().anyMatch(x -> x.id.equalsIgnoreCase(key));
                walk(v, id != null ? id : player, known ? key.toLowerCase(Locale.ROOT) : kit, out);
            });
        } else if (value instanceof Number && player != null && kit != null) {
            long time = ((Number) value).longValue();
            out.used.add(new Found.Used(player, kit, time < 100_000_000_000L ? time * 1000 : time));
        }
    }
}
