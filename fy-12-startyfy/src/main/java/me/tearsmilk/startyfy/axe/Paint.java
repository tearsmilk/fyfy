package me.tearsmilk.startyfy.axe;

import java.util.Map;
import java.util.Random;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.atomic.AtomicLong;

/** The works behind the commands. */
final class Paint {

    private final ServerBlocks blocks;

    Paint(AxeModule axe) {
        this.blocks = axe.blocks();
    }

    private static Box inWorld(Box b, org.bukkit.World w) {
        return b.cut(new Box(b.x1, ServerBlocks.minY(w), b.z1, b.x2, w.getMaxHeight() - 1, b.z2));
    }

    private static final Work NOTHING = new Work() {
        @Override
        public java.util.List<int[]> chunks() {
            return java.util.Collections.emptyList();
        }

        @Override
        public Part part(int cx, int cz) {
            return c -> false;
        }

        @Override
        public long steps() {
            return 0;
        }
    };

    /** Fills a figure. Masks see the column as it was before. */
    Work fill(org.bukkit.World w, Shape shape, Mask mask, Pattern pattern) {
        Box box = inWorld(shape.box, w);
        if (box == null) {
            return NOTHING;
        }
        return Work.columns(box, (c, x, z) -> {
            Random random = ThreadLocalRandom.current();
            State[] next = new State[box.height()];
            for (int y = box.y1; y <= box.y2; y++) {
                if (shape.contains(x, y, z) && mask.test(c, x, y, z)) {
                    next[y - box.y1] = pattern.at(x, y, z, c.get(y), random);
                }
            }
            for (int y = box.y1; y <= box.y2; y++) {
                if (next[y - box.y1] != null) {
                    c.set(y, next[y - box.y1]);
                }
            }
        });
    }

    /** On top of the highest block of each column. */
    Work overlay(org.bukkit.World w, Box sel, Mask mask, Pattern pattern) {
        Box box = inWorld(sel, w);
        return box == null ? NOTHING : Work.columns(box, (c, x, z) -> {
            for (int y = box.y2; y >= box.y1; y--) {
                if (!c.get(y).isAir()) {
                    if (c.get(y + 1).isAir() && mask.test(c, x, y, z)) {
                        c.set(y + 1, pattern.at(x, y + 1, z, State.AIR, ThreadLocalRandom.current()));
                    }
                    return;
                }
            }
        });
    }

    Work copy(Box box, Clip into, Mask mask, boolean contents) {
        return Work.columns(box, (c, x, z) -> {
            for (int y = Math.max(box.y1, c.minY()); y <= Math.min(box.y2, c.maxY()); y++) {
                State s = c.get(y);
                if (mask.test(c, x, y, z)) {
                    into.set(x - box.x1, y - box.y1, z - box.z1, s, contents ? c.tile(y) : null);
                }
            }
        });
    }

    /** The clipboard, repeated over the target box. */
    Work paste(org.bukkit.World w, Box target, Clip clip, Mask mask, boolean air, boolean contents) {
        Box box = inWorld(target, w);
        return box == null ? NOTHING : Work.columns(box, (c, x, z) -> {
            boolean[] ok = null;
            if (mask != Mask.ALL) {
                ok = new boolean[box.height()];
                for (int y = box.y1; y <= box.y2; y++) {
                    ok[y - box.y1] = mask.test(c, x, y, z);
                }
            }
            int cx = Math.floorMod(x - target.x1, clip.width);
            int cz = Math.floorMod(z - target.z1, clip.length);
            for (int y = box.y1; y <= box.y2; y++) {
                int cy = Math.floorMod(y - target.y1, clip.height);
                State s = clip.get(cx, cy, cz);
                if (s != null && (air || !s.isAir()) && (ok == null || ok[y - box.y1])) {
                    c.set(y, s, contents ? clip.tile(cx, cy, cz) : null);
                }
            }
        });
    }

    /** Collects yes/no answers about blocks. */
    Work scan(Box box, Terrain.Bits into, java.util.function.Predicate<State> what) {
        return Work.columns(box, (c, x, z) -> {
            for (int y = Math.max(box.y1, c.minY()); y <= Math.min(box.y2, c.maxY()); y++) {
                if (what.test(c.get(y))) {
                    into.set(x, y, z);
                }
            }
        });
    }

    Work heights(Box box, int[][] into) {
        return Work.columns(box, (c, x, z) -> {
            int h = Terrain.NONE;
            for (int y = Math.min(box.y2, c.maxY()); y >= Math.max(box.y1, c.minY()); y--) {
                if (blocks.solid(c.get(y))) {
                    h = y;
                    break;
                }
            }
            into[x - box.x1][z - box.z1] = h;
        });
    }

    /** Moves the ground of each column up or down to its new height; plants on top go with it. */
    Work level(Box box, int[][] before, int[][] after, Mask mask) {
        return Work.columns(box, (c, x, z) -> {
            int from = before[x - box.x1][z - box.z1];
            int to = after[x - box.x1][z - box.z1];
            if (from == Terrain.NONE || from == to || !mask.test(c, x, from, z)) {
                return;
            }
            int low = Math.max(box.y1, c.minY());
            to = Math.max(low, Math.min(c.maxY() - 1, to));
            int d = to - from;
            State[] old = new State[from - low + 1];
            for (int y = low; y <= from; y++) {
                old[y - low] = c.get(y);
            }
            State plant = c.get(from + 1);
            State above = blocks.liquid(plant) ? plant : State.AIR;
            boolean moves = !plant.isAir() && !blocks.liquid(plant) && !blocks.solid(plant);
            for (int y = to; y >= low; y--) {
                c.set(y, old[Math.max(0, Math.min(old.length - 1, y - d - low))]);
            }
            for (int y = to + 1; y <= from; y++) {
                c.set(y, above);
            }
            if (moves) {
                if (d < 0) {
                    c.set(from + 1, State.AIR);
                }
                c.set(to + 1, plant);
            }
        });
    }

    /** One layer of grass, three of earth, stone below. */
    Work naturalize(Box box, Mask mask) {
        State grass = blocks.find("grass_block");
        State dirt = blocks.find("dirt");
        State stone = blocks.find("stone");
        return Work.columns(box, (c, x, z) -> {
            int depth = -1;
            for (int y = Math.min(c.maxY(), box.y2); y >= Math.max(c.minY(), box.y1); y--) {
                State s = c.get(y);
                String t = s.shortType();
                boolean earth = t.equals("grass_block") || t.equals("dirt") || t.equals("stone") || t.equals("coarse_dirt") || t.equals("podzol") || t.equals("mycelium");
                if (!earth) {
                    depth = blocks.solid(s) ? Math.max(depth, 0) : -1;
                    continue;
                }
                depth++;
                if (mask.test(c, x, y, z)) {
                    c.set(y, depth == 0 ? grass : depth < 4 ? dirt : stone);
                }
            }
        });
    }

    interface Top {
        /** @param y the highest block that is no air */
        void at(Cells c, int x, int y, int z);
    }

    /** The surface inside of a round area. */
    Work surface(int cx, int cy, int cz, int radius, Top top) {
        Box box = new Box(cx - radius, cy - radius, cz - radius, cx + radius, cy + radius, cz + radius);
        return Work.columns(box, (c, x, z) -> {
            if ((x - cx) * (x - cx) + (z - cz) * (z - cz) > (radius + .5) * (radius + .5)) {
                return;
            }
            for (int y = Math.min(c.maxY(), box.y2); y >= Math.max(c.minY(), box.y1); y--) {
                if (!c.get(y).isAir()) {
                    top.at(c, x, y, z);
                    return;
                }
            }
        });
    }

    Top green() {
        State grass = blocks.find("grass_block");
        return (c, x, y, z) -> {
            String t = c.get(y).shortType();
            if (t.equals("dirt") || t.equals("coarse_dirt")) {
                c.set(y, grass);
            }
        };
    }

    Top snow() {
        State snow = blocks.find("snow");
        State ice = blocks.find("ice");
        return (c, x, y, z) -> {
            State s = c.get(y);
            if (s.shortType().equals("water") && "0".equals(s.get("level"))) {
                c.set(y, ice);
            } else if (blocks.occluding(s) || s.type.endsWith("_leaves")) {
                if (s.shortType().equals("grass_block")) {
                    c.set(y, s.with("snowy", "true"));
                }
                if (y < c.maxY()) {
                    c.set(y + 1, snow);
                }
            }
        };
    }

    Top thaw() {
        State water = blocks.find("water");
        return (c, x, y, z) -> {
            String t = c.get(y).shortType();
            if (t.equals("ice")) {
                c.set(y, water);
            } else if (t.equals("snow")) {
                c.set(y, State.AIR);
                State under = c.get(y - 1);
                if (under.shortType().equals("grass_block")) {
                    c.set(y - 1, under.with("snowy", "false"));
                }
            }
        };
    }

    /** Every marked block gets a new state. */
    Work marked(Terrain.Bits bits, Mask mask, java.util.function.UnaryOperator<State> change) {
        return Work.columns(bits.box, (c, x, z) -> {
            for (int y = Math.max(bits.box.y1, c.minY()); y <= Math.min(bits.box.y2, c.maxY()); y++) {
                if (bits.get(x, y, z) && mask.test(c, x, y, z)) {
                    c.set(y, change.apply(c.get(y)));
                }
            }
        });
    }

    Work count(Box box, Mask mask, AtomicLong matching, Map<String, AtomicLong> kinds) {
        return Work.columns(box, (c, x, z) -> {
            for (int y = Math.max(box.y1, c.minY()); y <= Math.min(box.y2, c.maxY()); y++) {
                if (mask.test(c, x, y, z)) {
                    matching.incrementAndGet();
                    if (kinds != null) {
                        kinds.computeIfAbsent(c.get(y).shortType(), k -> new AtomicLong()).incrementAndGet();
                    }
                }
            }
        });
    }

    static Map<String, AtomicLong> counts() {
        return new ConcurrentHashMap<>();
    }
}
