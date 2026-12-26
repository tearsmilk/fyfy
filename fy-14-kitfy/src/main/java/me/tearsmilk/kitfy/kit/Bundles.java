package me.tearsmilk.kitfy.kit;

import me.tearsmilk.kitfy.KitFyPlugin;
import me.tearsmilk.kitfy.core.Clock;
import me.tearsmilk.kitfy.core.Span;
import me.tearsmilk.kitfy.gui.Icons;
import me.tearsmilk.kitfy.util.Compat;
import me.tearsmilk.kitfy.util.Messages;
import me.tearsmilk.kitfy.util.SafeFile;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.OfflinePlayer;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.inventory.ItemFlag;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.persistence.PersistentDataType;

import java.io.File;
import java.io.IOException;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.UUID;

/** Kits to carry around. This makes the items and reads them; {@link Claims#use} opens them. */
public final class Bundles {

    private final KitFyPlugin plugin;
    private final NamespacedKey key;
    private final Random random = new SecureRandom();
    private byte[] secret;

    public Bundles(KitFyPlugin plugin) {
        this.plugin = plugin;
        this.key = new NamespacedKey(plugin, "bundle");
    }

    /** @param known how many bundles were used before: with a new secret all the ones out there are strangers */
    public void load(int known) {
        File file = new File(plugin.getDataFolder(), "secret.txt");
        try {
            byte[] text = SafeFile.read(file);
            secret = text == null ? null : Base64.getDecoder().decode(SafeFile.text(text).trim());
        } catch (IOException | InvalidConfigurationException | IllegalArgumentException e) {
            plugin.getLogger().severe("secret.txt cannot be read: " + e.getMessage());
        }
        if (secret != null && secret.length >= 16) {
            return;
        }
        if (file.exists() || known > 0) {
            plugin.getLogger().severe("secret.txt is missing or damaged. Bundles that players already have cannot be opened until you put the old file back. A new one is made now.");
        }
        secret = new byte[32];
        random.nextBytes(secret);
        try {
            if (file.exists()) {
                SafeFile.copy(file, SafeFile.read(file), "broken");
            }
            SafeFile.write(file, Base64.getEncoder().encodeToString(secret) + "\n");
        } catch (IOException e) {
            plugin.getLogger().severe("secret.txt could not be written, bundles made now will not open after a restart: " + e.getMessage());
        }
    }

    /** @param kit id, or "?name" of a list. @param owner null = anybody may open it */
    public Tag create(String kit, UUID owner) {
        byte[] id = new byte[9];
        random.nextBytes(id);
        long seconds = Math.max(0, Span.seconds(plugin.getConfig().get("bundles.expire", "0")));
        return Tag.make(secret, kit, Base64.getUrlEncoder().withoutPadding().encodeToString(id), owner, seconds == 0 ? 0 : Clock.now() + seconds * 1000);
    }

    // ---------------------------------------------------------------- the item

    /** Whether it calls itself a bundle of ours, genuine or not. */
    public boolean is(ItemStack item) {
        return text(item) != null;
    }

    private String text(ItemStack item) {
        if (item == null || item.getType() == Material.AIR || !item.hasItemMeta()) {
            return null;
        }
        return item.getItemMeta().getPersistentDataContainer().get(key, PersistentDataType.STRING);
    }

    /** Null when it is none, or not a genuine one. */
    public Tag read(ItemStack item) {
        String text = text(item);
        return text == null ? null : Tag.read(secret, text);
    }

    private static String first(String... texts) {
        for (String t : texts) {
            if (t != null && !t.isEmpty()) {
                return t;
            }
        }
        return "";
    }

    /** The same tag always makes the same bundle. */
    public ItemStack item(Tag tag, OfflinePlayer reader) {
        ConfigurationSection c = plugin.getConfig();
        Kit k = tag.mystery() ? null : plugin.kits().get(tag.kit);
        ConfigurationSection list = tag.mystery() ? c.getConfigurationSection("mystery." + tag.kit.substring(1)) : null;
        String material = first(k == null ? "" : k.bundle.material, list == null ? "" : list.getString("material"), c.getString("bundles.material"), "CHEST");
        ItemStack item = Icons.ref(material, Material.CHEST);
        ItemMeta meta = item.getItemMeta();
        String color = first(k == null ? "" : k.bundle.color, list == null ? "" : list.getString("color"), "{#accent}");
        String badge = first(k == null ? "" : k.bundle.badge, list == null ? "" : list.getString("badge"));
        String name = first(k == null ? "" : k.bundle.name, list == null ? "" : list.getString("name"), k == null ? "" : plugin.name(k), tag.mystery() ? tag.kit.substring(1) : tag.kit);
        Messages m = plugin.messages();
        String[] values = {"kit", name, "color", color, "badge", badge, "count", String.valueOf(count(k)),
                "contents", contents(k), "until", tag.expires == 0 ? "" : m.raw("bundle.until-line", "").replace("{time}", plugin.date(tag.expires)),
                "owner", tag.owner == null ? "" : m.raw("bundle.owner-line", "").replace("{player}", String.valueOf(org.bukkit.Bukkit.getOfflinePlayer(tag.owner).getName()))};
        meta.setDisplayName(Messages.format(reader, m.raw(tag.mystery() ? "bundle.mystery-name" : "bundle.name", "{kit}"), values));
        List<String> raw = k != null && !k.bundle.lore.isEmpty() ? k.bundle.lore : m.rawList(tag.mystery() ? "bundle.mystery-lore" : "bundle.lore");
        meta.setLore(Icons.lines(reader, raw, values));
        meta.addItemFlags(ItemFlag.HIDE_ATTRIBUTES);
        Compat.hideMore(meta);
        meta.getPersistentDataContainer().set(key, PersistentDataType.STRING, tag.toString());
        item.setItemMeta(meta);
        return c.getBoolean("bundles.glow", true) ? Icons.glow(item) : item;
    }

    private static int count(Kit k) {
        int n = 0;
        for (Version.Entry e : k == null || k.version == null ? new ArrayList<Version.Entry>() : k.version.entries) {
            n += e.item() == null ? 0 : 1;
        }
        return n;
    }

    /** The things with a name of their own; the others are easier to see in the preview. */
    private String contents(Kit k) {
        int most = plugin.getConfig().getInt("bundles.contents-lines", 6);
        Map<String, Integer> named = new LinkedHashMap<>();
        for (Version.Entry e : k == null || k.version == null || most <= 0 ? new ArrayList<Version.Entry>() : k.version.entries) {
            ItemStack item = e.item();
            if (item != null && item.hasItemMeta() && item.getItemMeta().hasDisplayName()) {
                named.merge(item.getItemMeta().getDisplayName(), item.getAmount(), Integer::sum);
            }
        }
        StringBuilder out = new StringBuilder();
        int n = 0;
        for (Map.Entry<String, Integer> e : named.entrySet()) {
            if (n++ == most) {
                out.append(plugin.messages().raw("bundle.more-line", "+{count}").replace("{count}", String.valueOf(named.size() - most))).append('\n');
                break;
            }
            out.append(plugin.messages().raw("bundle.item-line", "{item} x{amount}").replace("{item}", e.getKey()).replace("{amount}", String.valueOf(e.getValue()))).append('\n');
        }
        return out.toString();
    }

    /**
     * One of the kits of a list, by their weights: always the same one for the same bundle, so that nobody tries until
     * he likes it. Null when there is none that can be given.
     */
    public Kit pick(Tag tag) {
        ConfigurationSection s = plugin.getConfig().getConfigurationSection("mystery." + tag.kit.substring(1) + ".kits");
        Map<Kit, Double> weights = new LinkedHashMap<>();
        double all = 0;
        for (String id : s == null ? new ArrayList<String>() : new ArrayList<>(s.getKeys(false))) {
            Kit k = plugin.kits().get(id);
            double w = s.getDouble(id);
            if (k != null && k.version != null && w > 0) {
                weights.put(k, w);
                all += w;
            }
        }
        double left = tag.chance(secret) * all;
        Kit last = null;
        for (Map.Entry<Kit, Double> e : weights.entrySet()) {
            last = e.getKey();
            left -= e.getValue();
            if (left < 0) {
                return last;
            }
        }
        return last;
    }

    public List<String> lists() {
        ConfigurationSection s = plugin.getConfig().getConfigurationSection("mystery");
        return s == null ? new ArrayList<>() : new ArrayList<>(s.getKeys(false));
    }
}
