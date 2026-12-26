package me.tearsmilk.startyfy.npc;

import me.tearsmilk.startyfy.util.ItemCodec;
import me.tearsmilk.startyfy.util.Skin;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;

import java.util.ArrayList;
import java.util.Collections;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/** What the owner has set up. Every change replaces whole values, so any thread may read. */
final class Npc {

    static final String PLAYER = "PLAYER";

    final String name;
    volatile String world;
    /** x, y, z, yaw, pitch */
    volatile double[] at;
    volatile String type = PLAYER;
    volatile String skinName = "";
    volatile Skin skin;
    volatile List<String> lines = Collections.emptyList();
    volatile Map<EquipmentSlot, ItemStack> gear = Collections.emptyMap();
    volatile List<String> clicks = Collections.emptyList();
    volatile boolean looks = true;
    /** Seconds between two clicks of one player. */
    volatile int cooldown;
    volatile double price;
    volatile String permission = "";
    /** Grows with every change that is seen in the world. */
    volatile int version;

    Npc(String name) {
        this.name = name;
    }

    void move(Location l) {
        world = l.getWorld().getName();
        at = new double[] {l.getX(), l.getY(), l.getZ(), l.getYaw(), l.getPitch()};
        version++;
    }

    Location place() {
        World w = Bukkit.getWorld(world);
        double[] a = at;
        return w == null ? null : new Location(w, a[0], a[1], a[2], (float) a[3], (float) a[4]);
    }

    double far(Location l) {
        if (l.getWorld() == null || !l.getWorld().getName().equals(world)) {
            return Double.MAX_VALUE;
        }
        double[] a = at;
        double x = l.getX() - a[0];
        double y = l.getY() - a[1];
        double z = l.getZ() - a[2];
        return x * x + y * y + z * z;
    }

    boolean isPlayer() {
        return type.equals(PLAYER);
    }

    void gear(EquipmentSlot slot, ItemStack item) {
        Map<EquipmentSlot, ItemStack> next = new EnumMap<>(EquipmentSlot.class);
        next.putAll(gear);
        if (item == null) {
            next.remove(slot);
        } else {
            next.put(slot, item);
        }
        gear = next;
        version++;
    }

    Npc copy(String newName, Location l) {
        Npc n = new Npc(newName);
        n.type = type;
        n.skinName = skinName;
        n.skin = skin;
        n.lines = lines;
        n.gear = gear;
        n.clicks = clicks;
        n.looks = looks;
        n.cooldown = cooldown;
        n.price = price;
        n.permission = permission;
        n.move(l);
        return n;
    }

    void write(ConfigurationSection s) {
        double[] a = at;
        s.set("world", world);
        s.set("at", a[0] + " " + a[1] + " " + a[2] + " " + a[3] + " " + a[4]);
        s.set("type", type);
        s.set("lines", lines);
        Skin k = skin;
        if (k != null) {
            s.set("skin.name", skinName);
            s.set("skin.value", k.value);
            s.set("skin.signature", k.signature);
        }
        gear.forEach((slot, item) -> s.set("gear." + slot.name(), ItemCodec.write(item)));
        s.set("clicks", clicks.isEmpty() ? null : clicks);
        s.set("looks", looks);
        s.set("cooldown", cooldown == 0 ? null : cooldown);
        s.set("price", price == 0 ? null : price);
        s.set("permission", permission.isEmpty() ? null : permission);
    }

    static Npc read(String name, ConfigurationSection s) {
        Npc n = new Npc(name);
        n.world = Objects.requireNonNull(s.getString("world"), "world");
        String[] p = s.getString("at", "").split(" ");
        n.at = new double[5];
        for (int i = 0; i < 5; i++) {
            n.at[i] = i < p.length || i < 3 ? Double.parseDouble(p[i]) : 0;
        }
        n.type = s.getString("type", PLAYER);
        n.lines = new ArrayList<>(s.getStringList("lines"));
        if (s.getString("skin.value") != null) {
            n.skinName = s.getString("skin.name", "");
            n.skin = new Skin(s.getString("skin.value"), s.getString("skin.signature"));
        }
        ConfigurationSection g = s.getConfigurationSection("gear");
        for (String k : g == null ? Collections.<String>emptySet() : g.getKeys(false)) {
            ItemStack item = ItemCodec.read(g.getString(k));
            if (item != null) {
                n.gear(EquipmentSlot.valueOf(k), item);
            }
        }
        n.clicks = new ArrayList<>(s.getStringList("clicks"));
        n.looks = !s.isSet("looks") || s.getBoolean("looks");
        n.cooldown = Math.max(0, s.getInt("cooldown"));
        n.price = Math.max(0, s.getDouble("price"));
        n.permission = s.getString("permission") == null ? "" : s.getString("permission");
        return n;
    }
}
