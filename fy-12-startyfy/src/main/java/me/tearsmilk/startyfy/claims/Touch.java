package me.tearsmilk.startyfy.claims;

import org.bukkit.Material;
import org.bukkit.entity.AreaEffectCloud;
import org.bukkit.entity.ArmorStand;
import org.bukkit.entity.Boss;
import org.bukkit.entity.EnderCrystal;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Flying;
import org.bukkit.entity.Hanging;
import org.bukkit.entity.Hoglin;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Monster;
import org.bukkit.entity.Player;
import org.bukkit.entity.Projectile;
import org.bukkit.entity.Shulker;
import org.bukkit.entity.Slime;
import org.bukkit.entity.TNTPrimed;
import org.bukkit.entity.Tameable;
import org.bukkit.entity.Vehicle;
import org.bukkit.inventory.ItemStack;

import java.util.Arrays;
import java.util.EnumMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

/** Which flag belongs to a block or an entity, and who stands behind an arrow. */
final class Touch {

    private static final Set<String> HOLDS_ITEMS = new HashSet<>(Arrays.asList("CHEST", "TRAPPED_CHEST", "BARREL", "FURNACE", "BLAST_FURNACE", "SMOKER", "HOPPER",
            "DROPPER", "DISPENSER", "BREWING_STAND", "CHISELED_BOOKSHELF", "DECORATED_POT", "LECTERN", "JUKEBOX", "CAMPFIRE", "SOUL_CAMPFIRE", "CRAFTER", "BEACON"));
    private static final Set<String> CHANGES = new HashSet<>(Arrays.asList("CAKE", "COMPOSTER", "BEEHIVE", "BEE_NEST", "RESPAWN_ANCHOR", "CAULDRON", "WATER_CAULDRON",
            "LAVA_CAULDRON", "POWDER_SNOW_CAULDRON", "REPEATER", "COMPARATOR", "DAYLIGHT_DETECTOR", "NOTE_BLOCK", "SWEET_BERRY_BUSH", "CAVE_VINES", "CAVE_VINES_PLANT",
            "DRAGON_EGG", "END_PORTAL_FRAME", "REDSTONE_WIRE", "TNT", "PUMPKIN", "SUSPICIOUS_SAND", "SUSPICIOUS_GRAVEL", "FLOWER_POT", "LODESTONE", "FARMLAND", "TURTLE_EGG"));
    /** Things that may be used while looking at a foreign block: they do nothing to it. */
    private static final Set<String> HARMLESS = new HashSet<>(Arrays.asList("BOW", "CROSSBOW", "TRIDENT", "SHIELD", "ENDER_PEARL", "ENDER_EYE", "SPLASH_POTION",
            "LINGERING_POTION", "POTION", "EXPERIENCE_BOTTLE", "SNOWBALL", "EGG", "BLUE_EGG", "BROWN_EGG", "FISHING_ROD", "WRITTEN_BOOK", "WRITABLE_BOOK", "MAP", "FILLED_MAP",
            "SPYGLASS", "GOAT_HORN", "FIREWORK_ROCKET", "WIND_CHARGE", "COMPASS", "CLOCK", "MILK_BUCKET"));

    private static final Map<Material, Flag> BLOCKS = new EnumMap<>(Material.class);

    static {
        for (Material m : Material.values()) {
            String n = m.name();
            if (n.startsWith("LEGACY_") || !m.isBlock()) {
                continue;
            }
            if (HOLDS_ITEMS.contains(n) || n.endsWith("SHULKER_BOX") || n.endsWith("_SHELF") || n.endsWith("COPPER_CHEST")) {
                BLOCKS.put(m, Flag.CHESTS);
            } else if (CHANGES.contains(n) || n.startsWith("POTTED_") || n.endsWith("CANDLE") || n.endsWith("CANDLE_CAKE") || n.endsWith("_SIGN") || n.endsWith("GOLEM_STATUE")) {
                BLOCKS.put(m, Flag.BUILD);
            } else if (m.isInteractable() && !n.endsWith("_STAIRS") && !n.endsWith("_FENCE") && !n.equals("REDSTONE_ORE") && !n.equals("DEEPSLATE_REDSTONE_ORE")
                    && !n.equals("MOVING_PISTON") || n.endsWith("_PLATE") || n.equals("TRIPWIRE")) {
                BLOCKS.put(m, Flag.USE);
            }
        }
    }

    private Touch() {}

    /** Asked before somebody clicks the block or steps on it; null = nothing happens to it. */
    static Flag block(Material m) {
        return BLOCKS.get(m);
    }

    static boolean harmless(ItemStack item, Material on) {
        if (item == null || item.getType() == Material.AIR) {
            return true;
        }
        Material m = item.getType();
        if (m.name().equals("POTION") && on.name().endsWith("DIRT")) {
            return false; // water makes mud of it
        }
        return m.isEdible() && !m.name().endsWith("BERRIES") && !m.name().equals("CARROT") && !m.name().equals("POTATO") || HARMLESS.contains(m.name());
    }

    /** Monsters are nobody's property. */
    static boolean enemy(Entity e) {
        return e instanceof Monster || e instanceof Slime || e instanceof Flying || e instanceof Shulker || e instanceof Hoglin || e instanceof Boss;
    }

    static boolean thing(Entity e) {
        String t = e.getType().name();
        return e instanceof ArmorStand || e instanceof Hanging || e instanceof EnderCrystal || t.endsWith("_DISPLAY") || t.equals("INTERACTION") || t.equals("MANNEQUIN");
    }

    /** Asked before somebody hurts it; null = players, monsters and what belongs to nobody. */
    static Flag hurt(Entity e, Player by) {
        if (thing(e)) {
            return Flag.BUILD;
        }
        if (e instanceof LivingEntity) {
            return e instanceof Player || enemy(e) || own(e, by) ? null : Flag.ANIMALS;
        }
        return e instanceof Vehicle ? Flag.VEHICLES : null;
    }

    /** Asked before somebody clicks it. */
    static Flag click(Entity e, Player by) {
        if (thing(e)) {
            return Flag.BUILD;
        }
        if (e instanceof LivingEntity) {
            return e instanceof Player || own(e, by) ? null : e instanceof org.bukkit.entity.AbstractVillager ? Flag.USE : Flag.ANIMALS;
        }
        return e instanceof Vehicle ? e instanceof org.bukkit.inventory.InventoryHolder ? Flag.CHESTS : Flag.VEHICLES : null;
    }

    private static boolean own(Entity e, Player by) {
        return by != null && e instanceof Tameable && ((Tameable) e).getOwner() != null && by.getUniqueId().equals(((Tameable) e).getOwner().getUniqueId());
    }

    /** The player who has thrown, lit or sent this, or null. */
    static Player behind(Entity e) {
        for (int i = 0; e != null && i < 4; i++) {
            if (e instanceof Player) {
                return (Player) e;
            }
            Object next = null;
            if (e instanceof Projectile) {
                next = ((Projectile) e).getShooter();
            } else if (e instanceof TNTPrimed) {
                next = ((TNTPrimed) e).getSource();
            } else if (e instanceof AreaEffectCloud) {
                next = ((AreaEffectCloud) e).getSource();
            } else if (e instanceof Tameable) {
                next = ((Tameable) e).getOwner();
            }
            e = next instanceof Entity ? (Entity) next : null;
        }
        return null;
    }
}
