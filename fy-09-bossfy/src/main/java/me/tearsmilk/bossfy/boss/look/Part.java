package me.tearsmilk.bossfy.boss.look;

import me.tearsmilk.bossfy.util.Compat;
import me.tearsmilk.bossfy.util.Items;
import me.tearsmilk.bossfy.util.Params;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.block.data.BlockData;
import org.bukkit.entity.ArmorStand;
import org.bukkit.entity.Entity;
import org.bukkit.entity.EntityType;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;

import java.lang.reflect.Constructor;
import java.util.function.Function;

/**
 * A block or an item in the air. Display entities where the server has them (1.19.4 and newer), an invisible
 * armour stand with the thing on its head on older servers. It is only moved, on the thread of the arena.
 */
public final class Part {

    /** What a part shows; read once with the boss. */
    public static final class Skin {
        final String item;
        final Material block;
        final double scale;

        private Skin(String item, Material block, double scale) {
            this.item = item;
            this.block = block;
            this.scale = scale;
        }

        /** Settings "block" or "item", and "scale". Null when neither is written. */
        public static Skin read(Params p, String block, String item, double scale) {
            String b = p.string("block", block);
            String i = p.string("item", item);
            double s = p.number("scale", scale, 0.1, 12);
            if (i != null && !i.isEmpty()) {
                return new Skin(i, null, s);
            }
            Material m = b == null || b.isEmpty() ? null : Compat.material(b);
            if (m == null || !m.isBlock()) {
                if (b != null && !b.isEmpty()) {
                    p.problem("'block': this server has no block '" + b + "'");
                }
                return null;
            }
            return new Skin(null, m, s);
        }

        public static Skin block(Material block, double scale) {
            return new Skin(null, block, scale);
        }

        ItemStack stack() {
            return item != null ? Items.parse(item) : block.isItem() ? new ItemStack(block) : null;
        }
    }

    private static final EntityType BLOCK = Compat.entity("BLOCK_DISPLAY");
    private static final EntityType ITEM = Compat.entity("ITEM_DISPLAY");

    public final Entity entity;
    private final boolean stand;
    private final double drop;

    private Part(Entity entity, boolean stand, double drop) {
        this.entity = entity;
        this.stand = stand;
        this.drop = drop;
    }

    /**
     * @param spawner makes the entity of this type at the place, marked as a part of the fight; may return null
     * @return null when nothing could be made: looks are never worth an error
     */
    public static Part make(Skin skin, Location at, Function<EntityType, Entity> spawner) {
        if (skin == null) {
            return null;
        }
        EntityType type = skin.block != null ? BLOCK : ITEM;
        if (type == null) {
            return stand(skin, spawner);
        }
        ItemStack item = skin.block == null ? skin.stack() : null;
        if (skin.block == null && item == null) {
            return null;
        }
        Entity e = spawner.apply(type);
        if (e == null) {
            return null;
        }
        try {
            float s = (float) skin.scale;
            if (skin.block != null) {
                e.getClass().getMethod("setBlock", BlockData.class).invoke(e, skin.block.createBlockData());
                transform(e, new float[] {-s / 2, -s / 2, -s / 2}, s);
            } else {
                e.getClass().getMethod("setItemStack", ItemStack.class).invoke(e, item);
                transform(e, new float[] {0, 0, 0}, s);
            }
            e.getClass().getMethod("setViewRange", float.class).invoke(e, 2f);
        } catch (ReflectiveOperationException | RuntimeException | LinkageError x) {
            e.remove();
            return null;
        }
        try {
            e.getClass().getMethod("setTeleportDuration", int.class).invoke(e, 3);
        } catch (ReflectiveOperationException | RuntimeException x) {
            // before 1.20.2 the client does not smooth the movement
        }
        return new Part(e, false, 0);
    }

    private static void transform(Entity e, float[] move, float scale) throws ReflectiveOperationException {
        Class<?> vector = Class.forName("org.joml.Vector3f");
        Class<?> turn = Class.forName("org.joml.Quaternionf");
        Class<?> transformation = Class.forName("org.bukkit.util.Transformation");
        Constructor<?> v = vector.getConstructor(float.class, float.class, float.class);
        Object none = turn.getConstructor().newInstance();
        Object t = transformation.getConstructor(vector, turn, vector, turn)
                .newInstance(v.newInstance(move[0], move[1], move[2]), none, v.newInstance(scale, scale, scale), none);
        e.getClass().getMethod("setTransformation", transformation).invoke(e, t);
    }

    private static Part stand(Skin skin, Function<EntityType, Entity> spawner) {
        ItemStack item = skin.stack();
        Entity e = item == null ? null : spawner.apply(EntityType.ARMOR_STAND);
        if (!(e instanceof ArmorStand)) {
            return null;
        }
        ArmorStand a = (ArmorStand) e;
        boolean small = skin.scale < 0.6;
        a.setVisible(false);
        a.setMarker(true);
        a.setGravity(false);
        a.setBasePlate(false);
        a.setSmall(small);
        if (a.getEquipment() != null) {
            a.getEquipment().setItem(EquipmentSlot.HEAD, item);
        }
        return new Part(a, true, small ? 1.0 : 1.7);
    }

    /** @param center middle of the thing, its yaw and pitch turn it */
    public void move(Location center) {
        if (entity.isValid()) {
            Location l = center.clone();
            if (stand) {
                l.subtract(0, drop, 0);
                l.setPitch(0);
            }
            Compat.teleport(entity, l);
        }
    }

    public boolean valid() {
        return entity.isValid();
    }

    public void remove() {
        entity.remove();
    }

}
