package me.tearsmilk.volcanofy.event;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/** Points of the players in one volcano. Safe from any thread. */
public final class Score {

    public static final class Row {
        public final UUID player;
        public final String name;
        /** Pieces of loot picked up. */
        public final int loot;
        /** Won the heart. */
        public final boolean heart;
        final long at;

        Row(UUID player, String name, int loot, boolean heart, long at) {
            this.player = player;
            this.name = name;
            this.loot = loot;
            this.heart = heart;
            this.at = at;
        }
    }

    private final Map<UUID, Row> rows = new ConcurrentHashMap<>();

    /** @return pieces the player has now */
    public int loot(UUID player, String name, int pieces) {
        return rows.compute(player, (k, r) -> new Row(player, name, (r == null ? 0 : r.loot) + pieces, r != null && r.heart, System.nanoTime())).loot;
    }

    public void heart(UUID player, String name) {
        rows.compute(player, (k, r) -> new Row(player, name, r == null ? 0 : r.loot, true, r == null ? System.nanoTime() : r.at));
    }

    public Row of(UUID player) {
        return rows.get(player);
    }

    /** The most loot first; of equals the one who got there earlier. */
    public List<Row> top() {
        List<Row> out = new ArrayList<>(rows.values());
        out.sort((a, b) -> a.loot != b.loot ? Integer.compare(b.loot, a.loot) : Long.compare(a.at - b.at, 0));
        return out;
    }
}
