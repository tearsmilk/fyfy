package me.tearsmilk.startyfy.claims;

import me.tearsmilk.startyfy.StartyFyPlugin;
import me.tearsmilk.startyfy.holo.Displays;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.entity.Entity;

import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Text above every claim block in a loaded chunk: its name, size, durability. The entities are never saved with the world;
 * an unloaded chunk takes them away and they come again with it.
 */
final class ClaimHolos {

    private static final double HIGH = 1.15;
    private static final double LINE = 0.27;

    private static final class Shown {
        volatile Entity[] entities;
        volatile String text;
        volatile boolean busy;
        volatile Location at;
    }

    private final ClaimsModule claims;
    private final StartyFyPlugin plugin;
    private final Map<String, Shown> shown = new ConcurrentHashMap<>();
    /** The module stopped: a drawing still on its way takes its entities away again. */
    private volatile boolean closed;

    ClaimHolos(ClaimsModule claims, StartyFyPlugin plugin) {
        this.claims = claims;
        this.plugin = plugin;
    }

    private static boolean alive(Entity[] all) {
        if (all == null || all.length == 0) {
            return false;
        }
        for (Entity e : all) {
            if (e == null || !e.isValid()) {
                return false;
            }
        }
        return true;
    }

    /** Every second on the global thread. */
    void tick() {
        if (closed) {
            return;
        }
        Set<String> here = new HashSet<>();
        for (Claim c : claims.index().all()) {
            if (c.block == null) {
                continue;
            }
            World w = Bukkit.getWorld(c.world);
            boolean loaded;
            try {
                loaded = w != null && w.isChunkLoaded(c.block[0] >> 4, c.block[2] >> 4);
            } catch (RuntimeException e) {
                loaded = false;
            }
            if (!loaded) {
                continue;
            }
            List<String> lines = claims.blocks.hologram(c);
            if (lines.isEmpty()) {
                continue;
            }
            String key = c.world + ":" + c.block[0] + ":" + c.block[1] + ":" + c.block[2];
            here.add(key);
            Shown s = shown.computeIfAbsent(key, k -> new Shown());
            String text = String.join("\n", lines);
            if (s.busy || alive(s.entities) && text.equals(s.text)) {
                continue;
            }
            s.busy = true;
            Location at = new Location(w, c.block[0] + .5, c.block[1] + HIGH, c.block[2] + .5);
            s.at = at;
            plugin.sched().regionLater(at, () -> {
                try {
                    if (closed) {
                        return;
                    }
                    draw(s, at, lines, text);
                    if (closed) {
                        remove(s.entities);
                    }
                } catch (RuntimeException e) {
                    plugin.getLogger().fine("claim hologram at " + at + ": " + e);
                } finally {
                    s.busy = false;
                }
            }, 1L);
        }
        for (Map.Entry<String, Shown> e : shown.entrySet()) {
            if (!here.contains(e.getKey()) && !e.getValue().busy) {
                Shown s = shown.remove(e.getKey());
                if (s != null && s.entities != null && s.at != null) {
                    Entity[] all = s.entities;
                    plugin.sched().regionLater(s.at, () -> remove(all), 1L);
                }
            }
        }
    }

    private void draw(Shown s, Location at, List<String> lines, String text) {
        Entity[] old = s.entities;
        if (Displays.MODERN) {
            if (alive(old) && old.length == 1) {
                Displays.set(old[0], "setText", text);
            } else {
                remove(old);
                Displays.Look look = new Displays.Look();
                s.entities = new Entity[] {Displays.text(at, text, look, true)};
            }
        } else { // one invisible stand per line
            if (alive(old) && old.length == lines.size()) {
                for (int i = 0; i < lines.size(); i++) {
                    old[i].setCustomName(lines.get(i));
                }
            } else {
                remove(old);
                Entity[] all = new Entity[lines.size()];
                for (int i = 0; i < lines.size(); i++) {
                    all[i] = Displays.stand(at.clone().add(0, (lines.size() - 1 - i) * LINE, 0), lines.get(i));
                }
                s.entities = all;
            }
        }
        s.text = text;
    }

    private static void remove(Entity[] all) {
        if (all != null) {
            for (Entity e : all) {
                if (e != null && e.isValid()) {
                    e.remove();
                }
            }
        }
    }

    /** The module stops: the texts go at once where that is allowed. */
    void clear() {
        closed = true;
        for (Shown s : shown.values()) {
            Entity[] all = s.entities;
            if (all == null || s.at == null) {
                continue;
            }
            if (plugin.isEnabled() && plugin.sched().isFolia()) {
                plugin.sched().regionLater(s.at, () -> remove(all), 1L);
            } else {
                try {
                    remove(all);
                } catch (RuntimeException e) {
                    // Folia during shutdown: they are not saved anyway
                }
            }
        }
        shown.clear();
    }
}
