package me.tearsmilk.bossfy.service;

import me.tearsmilk.bossfy.BossFyPlugin;
import me.tearsmilk.bossfy.arena.Spot;
import me.tearsmilk.bossfy.fight.Fight;
import me.tearsmilk.bossfy.util.Compat;
import me.tearsmilk.bossfy.util.Messages;
import me.tearsmilk.bossfy.util.SafeFile;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.NamespacedKey;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Ageable;
import org.bukkit.entity.ArmorStand;
import org.bukkit.entity.Entity;
import org.bukkit.entity.EntityType;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.persistence.PersistentDataType;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Altars, own NPCs and links to NPCs of Citizens, in places.yml. The entities are never saved with the
 * world and are put back whenever they are missing, so there is always exactly one of each.
 */
public final class Places {

    public enum Kind { ALTAR, NPC, CITIZENS }

    public static final class Place {
        public final Kind kind;
        /** Of an NPC: its name in commands. Of an altar: "world x y z". Of Citizens: the number. */
        public final String id;
        public final String world;
        public final Spot spot;
        /** Bosses of this place come only there; null: any arena. */
        public final String arena;
        final String entity;
        final String name;

        /** Only for the thread that owns the place. */
        private LivingEntity body;
        private final List<ArmorStand> lines = new ArrayList<>();
        private final List<String> texts = new ArrayList<>();
        private volatile boolean gone;

        Place(Kind kind, String id, String world, Spot spot, String arena, String entity, String name) {
            this.kind = kind;
            this.id = id;
            this.world = world;
            this.spot = spot;
            this.arena = arena;
            this.entity = entity;
            this.name = name;
        }

        Location at() {
            World w = world == null ? null : Bukkit.getWorld(world);
            return w == null ? null : spot.in(w);
        }
    }

    private static final double LINE = 0.27;

    private final BossFyPlugin plugin;
    private final File file;
    private final NamespacedKey key;
    private final Map<String, Place> places = new ConcurrentHashMap<>();
    private final ThreadLocal<Boolean> spawning = ThreadLocal.withInitial(() -> false);
    private boolean broken;

    Places(BossFyPlugin plugin) {
        this.plugin = plugin;
        this.file = new File(plugin.getDataFolder(), "places.yml");
        this.key = new NamespacedKey(plugin, "place");
    }

    // ---------------------------------------------------------------- the file

    void load() {
        if (!file.exists()) {
            return;
        }
        YamlConfiguration y;
        try {
            y = SafeFile.parse(SafeFile.read(file));
        } catch (IOException | InvalidConfigurationException e) {
            broken = true;
            plugin.getLogger().severe("places.yml has an error, altars and NPCs do not work until it is fixed and the server is restarted: " + e.getMessage());
            return;
        }
        for (Kind k : Kind.values()) {
            ConfigurationSection s = y.getConfigurationSection(k.name().toLowerCase(java.util.Locale.ROOT));
            for (String id : s == null ? Collections.<String>emptySet() : s.getKeys(false)) {
                try {
                    String arena = s.getString(id + ".arena", "");
                    Place p = new Place(k, id, s.getString(id + ".world"), k == Kind.CITIZENS ? null : Spot.parse(s.getString(id + ".at")),
                            arena.isEmpty() ? null : arena, s.getString(id + ".entity"), s.getString(id + ".name"));
                    places.put(k + " " + id, p);
                } catch (RuntimeException e) {
                    plugin.getLogger().warning("places.yml, " + id + ": " + e.getMessage());
                }
            }
        }
    }

    private void save() {
        YamlConfiguration y = new YamlConfiguration();
        for (Place p : new TreeMap<>(places).values()) {
            String k = p.kind.name().toLowerCase(java.util.Locale.ROOT) + "." + p.id + ".";
            y.set(k + "world", p.world);
            y.set(k + "at", p.spot == null ? null : p.spot.toString());
            y.set(k + "arena", p.arena == null ? "" : p.arena);
            y.set(k + "entity", p.entity);
            y.set(k + "name", p.name);
        }
        plugin.io(() -> {
            try {
                SafeFile.write(file, y.saveToString());
            } catch (IOException e) {
                plugin.trouble("Writing places.yml", e);
            }
        });
    }

    boolean broken() {
        return broken;
    }

    // ---------------------------------------------------------------- the list

    Collection<Place> all(Kind kind) {
        List<Place> out = new ArrayList<>();
        for (Place p : new TreeMap<>(places).values()) {
            if (p.kind == kind) {
                out.add(p);
            }
        }
        return out;
    }

    Place get(Kind kind, String id) {
        return places.get(kind + " " + id);
    }

    /** Replaces one of the same kind and id. */
    void put(Place p) {
        remove(places.put(p.kind + " " + p.id, p));
        save();
        check(p);
    }

    boolean remove(Kind kind, String id) {
        Place p = places.remove(kind + " " + id);
        remove(p);
        save();
        return p != null;
    }

    private void remove(Place p) {
        if (p != null) {
            p.gone = true;
            Location at = p.spot == null ? null : p.at();
            if (at != null) {
                plugin.sched().regionLater(at, () -> clear(p), 1);
            }
        }
    }

    static String altarId(Block b) {
        return b.getWorld().getName().replace('.', '_') + " " + b.getX() + " " + b.getY() + " " + b.getZ();
    }

    public Place altar(Block b) {
        return b == null ? null : get(Kind.ALTAR, altarId(b));
    }

    /** The NPC this entity is, or null; its hologram is not an NPC. */
    Place npc(Entity e) {
        String id = e.getPersistentDataContainer().get(key, PersistentDataType.STRING);
        return id == null || e instanceof ArmorStand && ((ArmorStand) e).isMarker() ? null : get(Kind.NPC, id);
    }

    boolean ours(Entity e) {
        return e.getPersistentDataContainer().has(key, PersistentDataType.STRING);
    }

    boolean spawning() {
        return spawning.get();
    }

    // ---------------------------------------------------------------- entities

    /** Global thread, every two seconds. */
    void tick() {
        places.values().forEach(this::check);
    }

    private void check(Place p) {
        Location at = p.spot == null ? null : p.at();
        if (at != null) {
            plugin.sched().regionLater(at, () -> show(p, at), 1);
        }
    }

    private void show(Place p, Location at) {
        if (p.gone || !at.getWorld().isChunkLoaded(at.getBlockX() >> 4, at.getBlockZ() >> 4)) {
            return;
        }
        if (p.kind == Kind.NPC && (p.body == null || !p.body.isValid())) {
            sweep(p, at);
            p.lines.clear();
            p.body = body(p, at);
            if (p.body == null) {
                return;
            }
        }
        if (p.kind == Kind.NPC && p.body.getLocation().distanceSquared(at) > 0.04) {
            Compat.teleport(p.body, at);
        }
        List<String> texts = new ArrayList<>();
        if (p.kind == Kind.NPC) {
            texts.add(p.name == null || p.name.isEmpty() ? plugin.messages().raw("npc.name", "") : p.name);
        }
        for (String line : plugin.messages().rawList(p.kind == Kind.NPC ? "npc.hologram" : "altar.hologram")) {
            texts.add(line);
        }
        texts.replaceAll(t -> Messages.name(t, values(p)));
        double height = p.kind == Kind.NPC ? p.body.getHeight() + 0.15 : 1.3;
        Location top = p.kind == Kind.NPC ? at.clone().add(0, height, 0) : at.getBlock().getLocation().add(0.5, height, 0.5);
        boolean valid = p.lines.size() == texts.size();
        for (ArmorStand a : p.lines) {
            valid &= a.isValid();
        }
        if (!valid) {
            p.lines.forEach(Entity::remove);
            p.lines.clear();
            p.texts.clear();
            if (p.kind == Kind.ALTAR) {
                sweep(p, at);
            }
            for (int i = 0; i < texts.size(); i++) {
                ArmorStand a = (ArmorStand) spawn(p, top.clone().add(0, (texts.size() - 1 - i) * LINE, 0), EntityType.ARMOR_STAND);
                a.setVisible(false);
                a.setMarker(true);
                a.setGravity(false);
                p.lines.add(a);
                p.texts.add("");
            }
        }
        for (int i = 0; i < texts.size(); i++) {
            if (!texts.get(i).equals(p.texts.get(i))) {
                p.lines.get(i).setCustomName(texts.get(i));
                p.lines.get(i).setCustomNameVisible(!texts.get(i).isEmpty());
                p.texts.set(i, texts.get(i));
            }
        }
    }

    /** {arena}, {next}: what is going on, for the lines above. */
    private String[] values(Place p) {
        return new String[] {"arena", p.arena == null ? plugin.messages().plain("altar.any-arena") : p.arena, "state", state(p.arena)};
    }

    /** One short line about the present fight or the next one, coloured by the caller. */
    public String state(String arena) {
        Messages m = plugin.messages();
        for (Fight f : plugin.fights().all()) {
            if (arena == null || f.arena.id.equals(arena)) {
                return Messages.format(null, m.raw("state." + f.state().name().toLowerCase(java.util.Locale.ROOT), ""), f.values());
            }
        }
        long next = plugin.cycle().nextIn();
        return plugin.cycle().waiting() ? m.get("state.waiting", "count", String.valueOf(plugin.getConfig().getInt("schedule.min-players")))
                : next < 0 ? m.get("state.none") : m.get("state.next", "time", m.time(next));
    }

    private Entity spawn(Place p, Location at, EntityType type) {
        spawning.set(true);
        Entity e;
        try {
            e = at.getWorld().spawnEntity(at, type);
        } finally {
            spawning.set(false);
        }
        e.setPersistent(false);
        e.setInvulnerable(true);
        e.setSilent(true);
        e.getPersistentDataContainer().set(key, PersistentDataType.STRING, p.id);
        return e;
    }

    private LivingEntity body(Place p, Location at) {
        EntityType type = Compat.entity(p.entity);
        if (type == null || type.getEntityClass() == null || !LivingEntity.class.isAssignableFrom(type.getEntityClass())) {
            type = EntityType.VILLAGER;
        }
        LivingEntity e = (LivingEntity) spawn(p, at, type);
        if (!e.isValid()) {
            return null; // refused by another plugin; tried again in two seconds
        }
        e.setAI(false);
        e.setGravity(false);
        e.setCollidable(false);
        e.setRemoveWhenFarAway(false);
        e.setCanPickupItems(false);
        if (e instanceof Ageable) {
            ((Ageable) e).setAdult();
        }
        if (e.getEquipment() != null) {
            e.getEquipment().clear();
        }
        // no name of its own: the lines above are the name
        return e;
    }

    /** Whatever is left here of an earlier body or its lines. */
    private void sweep(Place p, Location at) {
        for (Entity e : at.getWorld().getNearbyEntities(at, 2, 4, 2)) {
            if (p.id.equals(e.getPersistentDataContainer().get(key, PersistentDataType.STRING))) {
                e.remove();
            }
        }
    }

    private void clear(Place p) {
        if (p.body != null) {
            p.body.remove();
            p.body = null;
        }
        p.lines.forEach(Entity::remove);
        p.lines.clear();
    }

    /** On Folia nobody may touch the entities any more; they are not saved, so nothing stays. */
    void disable() {
        if (!plugin.sched().isFolia()) {
            places.values().forEach(this::clear);
        }
    }

    /** Looking the same way as the player, in the middle of his block. */
    static Spot stand(Player p) {
        Location l = p.getLocation();
        return new Spot(l.getBlockX() + 0.5, l.getY(), l.getBlockZ() + 0.5, Math.round(l.getYaw() / 45) * 45f, 0);
    }

}
