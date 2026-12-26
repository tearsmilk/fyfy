package me.tearsmilk.startyfy.holo;

import me.tearsmilk.startyfy.StartyFyPlugin;
import me.tearsmilk.startyfy.util.Messages;
import org.bukkit.Location;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Keeps one hologram in the world while somebody is near. Pages without anything personal stand there once for all,
 * others once for every player who looks. Fields without "volatile" belong to the thread that owns the place.
 */
public final class Stage {

    private static final class View {
        final Player player;
        volatile int page;
        volatile long since = System.currentTimeMillis();
        /** Texts of his page, filled in on his thread. */
        volatile List<String> texts = Collections.emptyList();
        volatile int textsOf = -1;

        View(Player player) {
            this.player = player;
        }
    }

    private final StartyFyPlugin plugin;
    final Holo holo;
    private final Map<UUID, View> views = new ConcurrentHashMap<>();

    private final Map<UUID, Shown> personal = new HashMap<>();
    private final Map<UUID, Integer> shownPage = new HashMap<>();
    private Shown shared;
    private int sharedPage;
    private Entity button;
    private int built = -1;
    private Location at;
    private volatile boolean closed;

    public Stage(StartyFyPlugin plugin, Holo holo) {
        this.plugin = plugin;
        this.holo = holo;
    }

    /** Whether every player gets his own copy. */
    private boolean isPersonal() {
        if (!Displays.PERSONAL) {
            return false;
        }
        if (holo.pages() > 1 || !holo.permission.isEmpty()) {
            return true;
        }
        for (String l : holo.page(0)) {
            if (l.indexOf('%') >= 0 && !l.startsWith(Holo.ITEM) || l.contains("{player}")) {
                return true;
            }
        }
        return false;
    }

    /** On the thread of the player, twice a second. @param near whether he is close enough */
    public void look(Player p, boolean near) {
        View v = views.get(p.getUniqueId());
        if (!near || closed) {
            if (v != null) {
                leave(p.getUniqueId());
            }
            return;
        }
        if (v == null || v.player != p) {
            views.put(p.getUniqueId(), v = new View(p));
        }
        int pages = holo.pages();
        if (holo.turn > 0 && pages > 1 && System.currentTimeMillis() - v.since >= holo.turn * 1000L) {
            v.page++;
            v.since = System.currentTimeMillis();
        }
        if (v.page >= pages) {
            v.page = 0;
        }
        v.texts = fill(p, holo.page(v.page));
        v.textsOf = v.page;
        run();
    }

    private static List<String> fill(Player p, List<String> lines) {
        List<String> out = new ArrayList<>();
        for (String l : lines) {
            out.add(l.startsWith(Holo.ITEM) ? "" : p == null ? Messages.shared(l) : Messages.format(p, l, "player", Messages.literal(p.getName())));
        }
        return out;
    }

    public void leave(UUID id) {
        if (views.remove(id) != null) {
            run();
        }
    }

    /** @return whether there is another page */
    boolean next(Player p) {
        View v = views.get(p.getUniqueId());
        if (v == null || holo.pages() < 2) {
            return false;
        }
        v.page = (v.page + 1) % holo.pages();
        v.since = System.currentTimeMillis();
        look(p, true);
        return true;
    }

    public void close() {
        closed = true;
        views.clear();
        run();
    }

    private void run() {
        Location l = at != null ? at : holo.place();
        if (l != null && plugin.isEnabled()) {
            plugin.sched().regionLater(l, this::build, 1L);
        }
    }

    /** At the end of the plugin there is no later. */
    public void closeNow() {
        closed = true;
        views.clear();
        if (at != null && !plugin.sched().isFolia()) { // a stopping Folia removes entities itself, and nothing of ours is saved
            clear();
        }
    }

    private void clear() {
        personal.values().forEach(Shown::remove);
        personal.clear();
        shownPage.clear();
        if (shared != null) {
            shared.remove();
            shared = null;
        }
        if (button != null) {
            button.remove();
            button = null;
        }
        at = null;
    }

    // ---------------------------------------------------------------- the thread that owns the place

    private void build() {
        if (closed || views.isEmpty() || built != holo.version) {
            clear();
            built = holo.version;
        }
        Location now = holo.place();
        if (closed || views.isEmpty() || now == null) {
            return;
        }
        if (!plugin.sched().owns(now)) { // moved into another region in between
            plugin.sched().regionLater(now, this::build, 1L);
            return;
        }
        if (!now.getWorld().isChunkLoaded(now.getBlockX() >> 4, now.getBlockZ() >> 4)) {
            return;
        }
        at = now;
        Displays.Look look = holo.look();
        double high = .5;
        if (isPersonal()) {
            personal.entrySet().removeIf(e -> {
                View v = views.get(e.getKey());
                if (v == null || v.textsOf != shownPage.getOrDefault(e.getKey(), -1)) {
                    e.getValue().remove();
                    return true;
                }
                return false;
            });
            for (View v : views.values()) {
                int page = v.textsOf;
                List<String> texts = v.texts;
                if (page < 0 || !plugin.sched().owns(v.player)) {
                    continue; // he is still in another region: a moment later he is not
                }
                Shown s = personal.get(v.player.getUniqueId());
                if (s == null) {
                    s = new Shown(plugin, now, holo.page(page), look, v.player);
                    personal.put(v.player.getUniqueId(), s);
                    shownPage.put(v.player.getUniqueId(), page);
                }
                s.update(texts);
                high = Math.max(high, s.height);
            }
        } else {
            int page = 0;
            for (View v : views.values()) {
                page = v.page; // old servers: all see the same page
            }
            if (shared != null && page != sharedPage) {
                shared.remove();
                shared = null;
            }
            if (shared == null) {
                shared = new Shown(plugin, now, holo.page(page), look, null);
                sharedPage = page;
            }
            shared.update(fill(null, holo.page(page)));
            high = shared.height;
        }
        boolean clicks = holo.pages() > 1 || !holo.clicks().isEmpty();
        if (clicks && (button == null || !button.isValid())) {
            button = Displays.button(now.clone().subtract(0, Displays.MODERN ? high : 1.9, 0), 2 * Math.max(.5, look.scale), high);
            HoloModule.mark(plugin, button, holo.name);
        }
    }

    Set<UUID> viewers() {
        return views.keySet();
    }
}
