package me.tearsmilk.skillsfy.perk;

import me.tearsmilk.skillsfy.logic.Chain;
import me.tearsmilk.skillsfy.logic.Mix;
import me.tearsmilk.skillsfy.logic.Scale;
import me.tearsmilk.skillsfy.util.Items;
import org.bukkit.block.Block;
import org.bukkit.block.TileState;
import org.bukkit.entity.Item;
import org.bukkit.entity.Mob;
import org.bukkit.entity.Player;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.entity.EntityDeathEvent;
import org.bukkit.event.player.PlayerFishEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.loot.LootContext;
import org.bukkit.util.Vector;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ThreadLocalRandom;

/** What comes out of blocks, creatures and water. */
final class BlockEffects {

    private BlockEffects() {
    }

    /**
     * The usual loot once more. What lies in chests, hangs on the block or was carried by the creature is never doubled:
     * the loot is rolled again from the tables of the game.
     */
    static final class ExtraDrop extends Effect {
        private final Scale chance;
        private final String from;

        ExtraDrop(Params p) {
            chance = p.scale("chance", null);
            from = p.word("from", "block", "block", "mob", "fish");
        }

        private int times(Live l, Act a) {
            return Math.min(3, Mix.times(l.v(chance), ThreadLocalRandom.current().nextDouble()));
        }

        @Override
        void onBreak(Live l, Act a, BlockBreakEvent e, Breaking b) {
            if (!from.equals("block") || !b.natural || !b.drops || a.block.getState() instanceof TileState) {
                return;
            }
            for (int n = times(l, a); n > 0; n--) {
                for (ItemStack i : a.block.getDrops(a.tool, a.player)) {
                    if (i != null && i.getAmount() > 0 && !i.getType().isAir() && l.module.doubles(i)) {
                        b.extra.add(i.clone());
                    }
                }
            }
        }

        @Override
        void kill(Live l, Act a, EntityDeathEvent e, boolean farmed) {
            if (!from.equals("mob") || farmed || !(e.getEntity() instanceof Mob) || ((Mob) e.getEntity()).getLootTable() == null || e.getDrops().isEmpty()) {
                return;
            }
            LootContext context = new LootContext.Builder(e.getEntity().getLocation()).killer(a.player).lootedEntity(e.getEntity()).build();
            for (int n = times(l, a); n > 0; n--) {
                try {
                    Collection<ItemStack> loot = ((Mob) e.getEntity()).getLootTable().populateLoot(ThreadLocalRandom.current(), context);
                    loot.removeIf(i -> i == null || i.getType().isAir() || !l.module.doubles(i));
                    e.getDrops().addAll(loot);
                } catch (RuntimeException x) {
                    return; // some tables of data packs want more than Bukkit can tell them
                }
            }
        }

        @Override
        void fish(Live l, Act a, PlayerFishEvent e) {
            if (!from.equals("fish") || e.getState() != PlayerFishEvent.State.CAUGHT_FISH || !(e.getCaught() instanceof Item)) {
                return;
            }
            Item item = (Item) e.getCaught();
            ItemStack stack = item.getItemStack();
            if (stack.getType().name().matches("COD|SALMON|TROPICAL_FISH|PUFFERFISH")) {
                stack.setAmount(Math.min(stack.getMaxStackSize(), stack.getAmount() * (1 + times(l, a))));
                item.setItemStack(stack);
            }
        }
    }

    /** With a chance one item of a list, the number behind it is its weight. */
    static final class BonusItem extends Effect {
        private final Scale chance;
        private final String from;
        private final List<ItemStack> items = new ArrayList<>();
        private final List<Double> weights = new ArrayList<>();
        private double sum;

        BonusItem(Params p) {
            chance = p.scale("chance", null);
            from = p.word("from", "block", "block", "mob", "fish");
            for (Map.Entry<?, ?> e : p.map("items").entrySet()) {
                ItemStack item = Items.parse(String.valueOf(e.getKey()));
                if (item == null || item.getType().isAir()) {
                    throw new IllegalArgumentException("items: there is no \"" + e.getKey() + "\"");
                }
                double weight = Scale.parse(e.getValue()).at(1, 1);
                if (!(weight > 0)) {
                    throw new IllegalArgumentException("items: " + e.getKey() + ": the weight must be greater than 0");
                }
                items.add(item);
                weights.add(weight);
                sum += weight;
            }
            if (items.isEmpty()) {
                throw new IllegalArgumentException("items is missing: {DIAMOND: 1, COAL: 20}");
            }
        }

        private ItemStack pick() {
            double at = ThreadLocalRandom.current().nextDouble() * sum;
            int i = 0;
            for (; i < items.size() - 1; i++) {
                at -= weights.get(i);
                if (at < 0) {
                    break;
                }
            }
            return items.get(i).clone();
        }

        @Override
        void onBreak(Live l, Act a, BlockBreakEvent e, Breaking b) {
            if (from.equals("block") && b.natural && b.drops && a.roll(l.v(chance))) {
                b.extra.add(pick());
            }
        }

        @Override
        void kill(Live l, Act a, EntityDeathEvent e, boolean farmed) {
            if (from.equals("mob") && !farmed && !(e.getEntity() instanceof Player) && a.roll(l.v(chance))) {
                e.getDrops().add(pick());
            }
        }

        @Override
        void fish(Live l, Act a, PlayerFishEvent e) {
            if (from.equals("fish") && e.getState() == PlayerFishEvent.State.CAUGHT_FISH && e.getCaught() instanceof Item && a.roll(l.v(chance))) {
                ItemStack found = pick();
                l.module.give(a.player, found);
                l.module.plugin().messages().send(a.player, "perk.found", "item", l.module.name(found));
            }
        }
    }

    static final class Exp extends Effect {
        private final Scale percent;
        private final String from;

        Exp(Params p) {
            percent = p.scale("percent", null);
            from = p.word("from", "block", "block", "mob", "fish");
        }

        @Override
        double exp(Live l, Act a, String what) {
            return from.equals(what) ? l.v(percent) : 0;
        }
    }

    /** More blocks fall with the first one. Every one is broken by the player himself, so protection, wear and drops are as usual. */
    static final class Chained extends Effect {
        private final String shape;
        private final Scale max;
        private final Scale radius;
        private final Scale reach;

        Chained(Params p) {
            shape = p.word("shape", "vein", "vein", "tree", "square", "line");
            max = p.scale("max", null);
            radius = p.scale("radius", 1D);
            reach = p.scale("reach", 8D);
        }

        /** Ore in deep rock belongs to the same vein. */
        private static String kind(Block b) {
            return b.getType().name().replace("DEEPSLATE_", "").replaceFirst("_(WOOD|STEM|HYPHAE)$", "_LOG").replace("STRIPPED_", "");
        }

        @Override
        void onBreak(Live l, Act a, BlockBreakEvent e, Breaking b) {
            Player p = a.player;
            if (l.module.plugin().engine().inExtra() || !b.drops) {
                return;
            }
            Block first = a.block;
            String kind = kind(first);
            boolean square = shape.equals("square") || shape.equals("line");
            boolean crop = PerkListener.ripe(first);
            int limit = Math.max(0, Math.min(200, (int) l.v(max)));
            Chain.Same same = (x, y, z) -> {
                Block o = first.getRelative(x, y, z);
                if (o.getY() < l.module.floor(o.getWorld()) || o.getY() >= o.getWorld().getMaxHeight() || !o.getWorld().isChunkLoaded(o.getX() >> 4, o.getZ() >> 4)
                        || !l.module.plugin().sched().owns(o.getLocation()) || o.getType().isAir()) {
                    return false;
                }
                if (square ? !l.effect.fits(new Act(p).block(o, o.getType())) : !kind(o).equals(kind)) {
                    return false;
                }
                // a house of logs is not a tree, and a young plant is not a harvest
                return !(o.getState() instanceof TileState) && (crop ? PerkListener.ripe(o) : shape.equals("line") || shape.equals("square") || !l.module.plugin().engine().placed(o));
            };
            List<int[]> spots;
            Vector look = p.getEyeLocation().getDirection();
            double ax = Math.abs(look.getX());
            double ay = Math.abs(look.getY());
            double az = Math.abs(look.getZ());
            int dx = ax >= ay && ax >= az ? (int) Math.signum(look.getX()) : 0;
            int dy = dx == 0 && ay >= az ? (int) Math.signum(look.getY()) : 0;
            int dz = dx == 0 && dy == 0 ? (int) Math.signum(look.getZ()) : 0;
            switch (shape) {
                case "square":
                    spots = Chain.square(same, Math.min(3, (int) l.v(radius)), limit, dx, dy, dz);
                    break;
                case "line":
                    spots = Chain.line(same, limit, dx, dy, dz);
                    break;
                default:
                    spots = Chain.vein(same, limit, (int) l.v(reach), shape.equals("tree"));
            }
            List<Block> blocks = new ArrayList<>();
            spots.forEach(s -> blocks.add(first.getRelative(s[0], s[1], s[2])));
            l.module.breakMore(p, first, blocks);
        }
    }

    /** Raw ore turns into what a furnace makes of it. */
    static final class Smelt extends Effect {
        final Scale chance;

        Smelt(Params p) {
            chance = p.scale("chance", null);
        }
    }

    static final class Magnet extends Effect {
        Magnet(Params p) {
        }
    }

    static final class Replant extends Effect {
        private final Scale chance;

        Replant(Params p) {
            chance = p.scale("chance", null);
        }

        @Override
        void onBreak(Live l, Act a, BlockBreakEvent e, Breaking b) {
            if (PerkListener.ripe(a.block) && a.roll(l.v(chance))) {
                l.module.replant(a.player, a.block);
            }
        }
    }

    static final class KeepTool extends Effect {
        final Scale chance;

        KeepTool(Params p) {
            chance = p.scale("chance", null);
        }
    }

    static final class Bite extends Effect {
        final Scale percent;

        Bite(Params p) {
            percent = p.scale("percent", null);
        }
    }
}
