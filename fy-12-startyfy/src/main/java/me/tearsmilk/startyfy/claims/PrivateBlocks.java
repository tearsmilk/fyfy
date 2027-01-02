package me.tearsmilk.startyfy.claims;

import me.tearsmilk.startyfy.StartyFyPlugin;
import me.tearsmilk.startyfy.axe.Box;
import me.tearsmilk.startyfy.axe.ServerBlocks;
import me.tearsmilk.startyfy.brand.Brand;
import me.tearsmilk.startyfy.gui.Icons;
import me.tearsmilk.startyfy.util.Compat;
import me.tearsmilk.startyfy.util.Messages;
import me.tearsmilk.startyfy.util.Problems;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.block.Block;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.entity.Item;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockBurnEvent;
import org.bukkit.event.block.BlockDropItemEvent;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.entity.EntityChangeBlockEvent;
import org.bukkit.event.inventory.PrepareItemCraftEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.Recipe;
import org.bukkit.inventory.ShapedRecipe;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.persistence.PersistentDataType;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Blocks that protect the land around them when they are placed. Each kind may be crafted, come from a natural ore mined
 * with Silk Touch, be sold in /rg blocks or only be given; the strong ones have a durability that only {@link #damage}
 * (the API for special explosives) takes away. Claim blocks are never moved, burnt, griefed or blown up.
 */
final class PrivateBlocks implements Listener {

    static final class Kind {
        final String id;
        final Material block;
        final String look;
        /** Blocks to every side; height 0 = the whole height of the world. */
        final int radius;
        final int height;
        /** 0 = not for sale */
        final double price;
        /** 0 = not worn by anything; else what the special explosives have to take away. */
        final int durability;
        /** Natural blocks that drop this kind when mined with Silk Touch. */
        final List<Material> silk;
        /** Three lines of a crafting grid and what each letter is; null = not crafted. */
        final List<String> shape;
        final Map<Character, Material> ingredients;
        /** Not shown in /rg blocks (old kinds whose claims still stand). */
        final boolean hidden;
        /** Recipes of the game that this one replaces, for example netherite_block. */
        List<String> replaces = Collections.emptyList();
        /** Such claims are never shown by a search for bases (/rtp base). */
        boolean noBaseSearch;
        /** What its durability was in an older version; claims and items of that time keep the difference. */
        int former;

        Kind(String id, Material block, String look, int radius, int height, double price) {
            this(id, block, look, radius, height, price, 0, Collections.<Material>emptyList(), null, Collections.<Character, Material>emptyMap(), false);
        }

        Kind(String id, Material block, String look, int radius, int height, double price, int durability, List<Material> silk, List<String> shape,
             Map<Character, Material> ingredients, boolean hidden) {
            this.id = id;
            this.block = block;
            this.look = look;
            this.radius = radius;
            this.height = height;
            this.price = price;
            this.durability = durability;
            this.silk = silk;
            this.shape = shape;
            this.ingredients = ingredients;
            this.hidden = hidden;
        }

        int width() {
            return radius * 2 + 1;
        }

        String[] values(StartyFyPlugin plugin) {
            return values(plugin, durability);
        }

        String[] values(StartyFyPlugin plugin, int left) {
            return values(plugin, left, durability);
        }

        String[] values(StartyFyPlugin plugin, int left, int max) {
            String w = String.valueOf(width());
            return new String[] {"width", w, "height", height == 0 ? plugin.messages().raw("claims.whole-height", "") : plugin.messages().raw("claims.height-cube", "{size} ({half})")
                    .replace("{size}", String.valueOf(height * 2 + 1)).replace("{half}", String.valueOf(height)),
                    "price", plugin.messages().number(price), "kind", id, "durability", String.valueOf(left), "max", String.valueOf(max)};
        }
    }

    private final StartyFyPlugin plugin;
    private final ClaimsModule claims;
    private final NamespacedKey key;
    private final NamespacedKey wornKey;
    private final NamespacedKey bonusKey;
    /** The durability of its kind when the item was made; items without it were made before the protected block got weaker. */
    private final NamespacedKey baseKey;
    /** The name of the claim the block held; placed again, it gets that name back when it is free. */
    private final NamespacedKey nameKey;
    private volatile Map<String, Kind> kinds = Collections.emptyMap();
    private volatile boolean plain;
    private final List<NamespacedKey> recipes = new ArrayList<>();
    /** Recipes of the game taken out for a claim block; they come back when the module stops. */
    private final List<Recipe> vanilla = new ArrayList<>();
    /** The recipes are in the server: a new reading of the file puts them in again. */
    private boolean live;

    PrivateBlocks(StartyFyPlugin plugin, ClaimsModule claims) {
        this.plugin = plugin;
        this.claims = claims;
        this.key = Brand.key("private-block");
        this.wornKey = Brand.key("private-block-worn");
        this.bonusKey = Brand.key("private-block-bonus");
        this.baseKey = Brand.key("private-block-base");
        this.nameKey = Brand.key("private-block-name");
    }

    void reload(ConfigurationSection s, Problems problems) {
        Map<String, Kind> out = new LinkedHashMap<>();
        ConfigurationSection list = s == null ? null : s.getConfigurationSection("list");
        for (String id : list == null ? Collections.<String>emptySet() : list.getKeys(false)) {
            ConfigurationSection k = list.getConfigurationSection(id);
            String look = k == null ? null : k.getString("item");
            ItemStack item = look == null ? null : me.tearsmilk.startyfy.util.Items.parse(look);
            String where = "private-blocks.list." + id;
            if (item == null || !item.getType().isBlock()) {
                problems.add("modules/claims.yml", where + ": no such block " + look);
                continue;
            }
            int radius = k.contains("size") ? Math.max(0, (k.getInt("size") - 1) / 2) : Math.max(0, k.getInt("radius"));
            if (k.contains("size") && k.getInt("size") % 2 == 0) {
                problems.add("modules/claims.yml", where + ".size: an odd number, the block stands in the middle - " + k.getInt("size"));
            }
            List<Material> silk = new ArrayList<>();
            for (String m : k.getStringList("silk-touch")) {
                Material mat = Compat.material(m);
                if (mat != null) {
                    silk.add(mat); // DEEPSLATE_EMERALD_ORE and the like are unknown before 1.17
                }
            }
            List<String> shape = null;
            Map<Character, Material> ingredients = new LinkedHashMap<>();
            ConfigurationSection recipe = k.getConfigurationSection("recipe");
            if (recipe != null) {
                shape = recipe.getStringList("shape");
                ConfigurationSection keys = recipe.getConfigurationSection("keys");
                boolean good = shape.size() >= 1 && shape.size() <= 3 && keys != null;
                for (String row : shape) {
                    good &= row.length() >= 1 && row.length() <= 3;
                }
                for (String letter : keys == null ? Collections.<String>emptySet() : keys.getKeys(false)) {
                    Material mat = Compat.material(keys.getString(letter));
                    if (letter.length() != 1 || mat == null || !mat.isItem()) {
                        good = false;
                    } else {
                        ingredients.put(letter.charAt(0), mat);
                    }
                }
                for (String row : good ? shape : Collections.<String>emptyList()) {
                    for (char c : row.toCharArray()) {
                        good &= c == ' ' || ingredients.containsKey(c);
                    }
                }
                if (!good) {
                    problems.add("modules/claims.yml", where + ".recipe: shape of up to three rows of three letters, keys: a material for every letter");
                    shape = null;
                }
            }
            Kind made = new Kind(id.toLowerCase(Locale.ROOT), item.getType(), look, radius, Math.max(0, k.getInt("height")),
                    Math.max(0, k.getDouble("price")), Math.max(0, k.getInt("durability")), silk, shape, ingredients, k.getBoolean("hidden"));
            made.replaces = k.getStringList("replaces-vanilla");
            made.noBaseSearch = k.getBoolean("no-base-search");
            made.former = Math.max(0, k.getInt("former-durability"));
            out.put(made.id, made);
        }
        kinds = out;
        plain = s != null && s.getBoolean("plain-blocks-too");
        java.util.Set<String> by = new java.util.HashSet<>();
        for (String x : s == null || !s.contains("blown-by") ? java.util.Arrays.asList("tnt", "tnt_minecart", "creeper") : s.getStringList("blown-by")) {
            by.add(source(x.trim()));
        }
        blownBy = by;
        if (live) {
            recipes();
        }
    }

    /** The crafting recipes of the kinds, again after every reading of the file. Global thread. */
    void recipes() {
        unrecipe();
        live = true;
        for (Kind k : kinds.values()) {
            if (k.shape == null) {
                continue;
            }
            for (String v : k.replaces) {
                NamespacedKey game = NamespacedKey.minecraft(v.toLowerCase(Locale.ROOT).replace("minecraft:", ""));
                try {
                    Recipe old = Bukkit.getRecipe(game);
                    if (old != null && Bukkit.removeRecipe(game)) {
                        vanilla.add(old);
                    }
                } catch (RuntimeException | LinkageError e) {
                    plugin.getLogger().warning("The recipe " + game + " could not be replaced by the claim block " + k.id + ": " + e);
                }
            }
            NamespacedKey name = Brand.key("claim-block-" + k.id);
            try {
                ShapedRecipe r = new ShapedRecipe(name, item(k, null));
                r.shape(k.shape.toArray(new String[0]));
                for (Map.Entry<Character, Material> e : k.ingredients.entrySet()) {
                    r.setIngredient(e.getKey(), e.getValue());
                }
                if (Bukkit.addRecipe(r)) {
                    recipes.add(name);
                }
            } catch (RuntimeException e) {
                plugin.trouble("The recipe of the claim block " + k.id, e);
            }
        }
    }

    void unrecipe() {
        for (NamespacedKey k : recipes) {
            try {
                Bukkit.removeRecipe(k);
            } catch (RuntimeException | LinkageError e) {
                // an old server keeps it until the restart
            }
        }
        recipes.clear();
        for (Recipe r : vanilla) {
            try {
                Bukkit.addRecipe(r);
            } catch (RuntimeException | LinkageError e) {
                // back with the next restart
            }
        }
        vanilla.clear();
        live = false;
    }

    Collection<Kind> kinds() {
        return kinds.values();
    }

    Kind kind(String id) {
        return id == null ? null : kinds.get(id.toLowerCase(Locale.ROOT));
    }

    ItemStack item(Kind k, Player p) {
        return item(k, p, 0);
    }

    /** @param worn what the special explosives have taken away already; it stays with the block */
    ItemStack item(Kind k, Player p, int worn) {
        return item(k, p, worn, 0);
    }

    /** @param bonus durability bought on top; it stays with the block too */
    ItemStack item(Kind k, Player p, int worn, int bonus) {
        return item(k, p, worn, bonus, null);
    }

    /** @param claim the name of the claim the block held, or null; it is written under the description */
    ItemStack item(Kind k, Player p, int worn, int bonus, String claim) {
        if (plain && k.durability <= 0 && !k.hidden) {
            return new ItemStack(k.block); // tiers 1-4 are plain blocks of the game: placed, they are the claim
        }
        return display(k, p, worn, bonus, claim);
    }

    /** The item with the name and description of its tier, for menus (and the strong tiers themselves). */
    ItemStack display(Kind k, Player p) {
        return display(k, p, 0, 0, null);
    }

    private ItemStack display(Kind k, Player p, int worn, int bonus, String claim) {
        String button = plugin.messages().raw("gui.claims.block-" + k.id + ".name", null) != null ? "block-" + k.id : "private-block";
        ItemStack i = plugin.icons().text(Icons.look(k.look, k.block), p, "claims", button, k.values(plugin, Math.max(0, k.durability + bonus - worn), k.durability + bonus));
        ItemMeta m = i.getItemMeta();
        m.getPersistentDataContainer().set(key, PersistentDataType.STRING, k.id);
        if (worn > 0) {
            m.getPersistentDataContainer().set(wornKey, PersistentDataType.INTEGER, worn);
        }
        if (bonus > 0) {
            m.getPersistentDataContainer().set(bonusKey, PersistentDataType.INTEGER, bonus);
        }
        if (k.durability > 0) {
            m.getPersistentDataContainer().set(baseKey, PersistentDataType.INTEGER, k.durability);
        }
        if (!k.hidden) {
            List<String> lore = m.hasLore() ? new ArrayList<>(m.getLore()) : new ArrayList<>();
            lore.add(Messages.format(p, plugin.messages().raw("claims.item-sneak", "&#9AA4B2Shift + поставить — обычный блок")));
            m.setLore(lore);
        }
        if (claim != null) {
            m.getPersistentDataContainer().set(nameKey, PersistentDataType.STRING, claim);
            List<String> lore = m.hasLore() ? new ArrayList<>(m.getLore()) : new ArrayList<>();
            lore.add(Messages.format(p, plugin.messages().raw("claims.item-claim", "&#9AA4B2Приват: &#E8ECF1{claim}"), "claim", claim));
            m.setLore(lore);
        }
        i.setItemMeta(m);
        return i;
    }

    /** Whether a claim hangs on this block. */
    boolean is(Block b) {
        return of(b) != null;
    }

    Claim of(Block b) {
        return of(b.getWorld().getName(), b.getX(), b.getY(), b.getZ());
    }

    Claim of(String world, int x, int y, int z) {
        for (Claim c : claims.index().allAt(world, x, y, z)) {
            if (c.block != null && c.block[0] == x && c.block[1] == y && c.block[2] == z) {
                return c;
            }
        }
        return null;
    }

    /** What the block of this claim still holds out, or -1 when it is not worn by anything. */
    int left(Claim c) {
        Kind k = kind(c.kind);
        return k == null || k.durability <= 0 ? -1 : Math.max(0, max(c) - c.wear);
    }

    /** The durability of its block and what was bought on top. */
    int max(Claim c) {
        Kind k = kind(c.kind);
        return k == null ? 0 : k.durability + (k.durability > 0 ? c.bonus : 0);
    }

    /** Durability as the hologram and /ps info show it: blocks without one count as 1 of 1. */
    int shownMax(Claim c) {
        Kind k = kind(c.kind);
        return k == null ? 1 : Math.max(1, max(c));
    }

    int shownLeft(Claim c) {
        Kind k = kind(c.kind);
        return k == null || k.durability <= 0 ? 1 : Math.max(0, max(c) - c.wear);
    }

    /** Whether a search for bases (/rtp base) must not find this claim. */
    boolean hiddenFromBaseSearch(Claim c) {
        Kind k = c == null || c.block == null ? null : kind(c.kind);
        return k != null && k.noBaseSearch;
    }

    /** The tier of a real claim block item, or null. */
    String kindOf(ItemStack i) {
        return i == null || !i.hasItemMeta() ? null : i.getItemMeta().getPersistentDataContainer().get(key, PersistentDataType.STRING);
    }

        /** The lines above a claim block; empty = none. */
    List<String> hologram(Claim c) {
        Kind k = kind(c.kind);
        if (k == null) {
            return Collections.emptyList();
        }
        List<String> lines = plugin.messages().rawList("claims.hologram." + k.id);
        if (lines.isEmpty()) {
            lines = plugin.messages().rawList("claims.hologram.default");
        }
        String[] values = ClaimsModule.with(k.values(plugin, Math.max(0, max(c) - c.wear), max(c)), "owner", Messages.literal(claims.owners(c)),
                "left", String.valueOf(shownLeft(c)), "shown-max", String.valueOf(shownMax(c)));
        List<String> out = new ArrayList<>();
        for (String line : lines) {
            out.add(Messages.format(null, line, values));
        }
        return out;
    }

    /**
     * The special explosives: takes durability from a claim block, and at 0 the block and its claim are gone. On the thread of the block.
     * @return what is left, 0 = it broke, -1 = no claim block with a durability here
     */
    int damage(Block b, int amount) {
        Claim c = of(b);
        Kind k = c == null ? null : kind(c.kind);
        if (k == null || k.durability <= 0 || amount <= 0) {
            return -1;
        }
        int left;
        synchronized (claims) {
            if (claims.index().byName(c.name) != c) {
                return -1; // replaced in this moment
            }
            c.wear = Math.min(max(c), c.wear + amount);
            left = max(c) - c.wear;
            claims.save();
        }
        if (left > 0) {
            return left;
        }
        knockOut(c, k, b, "claims.block-destroyed", "explosives");
        return 0;
    }

    /**
     * The claim is gone and its block falls to the ground as the claim item for anyone to pick up: full durability, bought
     * durability kept. Once: only the call that really removed the claim drops it. On the thread of the block.
     */
    private boolean knockOut(Claim c, Kind k, Block b, String message, String by) {
        if (!claims.index().remove(c)) {
            return false;
        }
        claims.save();
        b.setType(Material.AIR);
        ItemStack drop = item(k, null, 0, c.bonus, null); // a neutral block: whoever takes it makes a claim of his own
        org.bukkit.Location at = b.getLocation().add(0.5, 0.5, 0.5);
        // a tick later: the explosion that knocked it out would blow the item away too
        plugin.sched().regionLater(at, () -> at.getWorld().dropItemNaturally(at, drop), 1L);
        for (java.util.UUID owner : c.owners()) {
            Player p = Bukkit.getPlayer(owner);
            if (p != null) {
                plugin.messages().send(p, message, "claim", c.name);
            }
        }
        plugin.getLogger().info("The claim block of " + c.name + " (" + k.id + ") was knocked out by " + by + " and dropped at " + b.getWorld().getName() + " " + b.getX() + " " + b.getY() + " " + b.getZ());
        return true;
    }

    // ---------------------------------------------------------------- TNT

    /** Explosions that knock out the claim blocks without durability (tiers 1-4): entity types, lower case. */
    private volatile java.util.Set<String> blownBy = new java.util.HashSet<>(java.util.Arrays.asList("tnt", "tnt_minecart", "creeper"));
    /** Claim blocks an explosion reached, kept from its first look until its end. */
    private final Map<org.bukkit.event.entity.EntityExplodeEvent, List<Block>> reached = java.util.Collections.synchronizedMap(new java.util.WeakHashMap<>());

    /** The same names on every version: PRIMED_TNT and MINECART_TNT were the names before 1.20.5. */
    static String source(String type) {
        String t = type.toLowerCase(Locale.ROOT);
        return t.equals("primed_tnt") ? "tnt" : t.equals("minecart_tnt") ? "tnt_minecart" : t;
    }

    /** Before any protection takes blocks out of the list: which weak claim blocks the TNT really reached. */
    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void onBlast(org.bukkit.event.entity.EntityExplodeEvent event) {
        if (!blownBy.contains(source(event.getEntityType().name()))) {
            return;
        }
        List<Block> weak = new ArrayList<>();
        for (Block b : event.blockList()) {
            Claim c = of(b);
            Kind k = c == null ? null : kind(c.kind);
            if (k != null && k.durability <= 0 && stands(c, b)) {
                weak.add(b);
            }
        }
        if (!weak.isEmpty()) {
            reached.put(event, weak);
        }
    }

    /** After it: those claim blocks fall out, whatever the rules of the claim did to the rest. */
    @EventHandler(priority = EventPriority.MONITOR)
    public void onBlasted(org.bukkit.event.entity.EntityExplodeEvent event) {
        List<Block> weak = reached.remove(event);
        if (weak == null || event.isCancelled()) {
            return;
        }
        for (Block b : weak) {
            Claim c = of(b);
            Kind k = c == null ? null : kind(c.kind);
            if (k != null && k.durability <= 0 && stands(c, b)) {
                knockOut(c, k, b, "claims.block-blown", "TNT");
            }
        }
    }

        private Kind placed(ItemStack hand) {
        if (hand.hasItemMeta()) {
            String id = hand.getItemMeta().getPersistentDataContainer().get(key, PersistentDataType.STRING);
            if (id != null) {
                return kinds.get(id);
            }
        }
        return plain ? plainKind(hand.getType()) : null;
    }

    /** The tier a plain block of the game is (iron block: the tiny one; deepslate emerald ore: the large one), or null. Never a hidden tier. */
    Kind plainKind(Material m) {
        for (Kind k : kinds.values()) {
            if (!k.hidden && k.block == m) {
                return k;
            }
        }
        for (Kind k : kinds.values()) {
            if (!k.hidden && k.silk.contains(m)) {
                return k;
            }
        }
        return null;
    }

    private boolean ours(ItemStack i) {
        return i != null && i.hasItemMeta() && i.getItemMeta().getPersistentDataContainer().has(key, PersistentDataType.STRING);
    }

    /** Refusals first, while other plugins may still decide. */
    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onPlace(BlockPlaceEvent event) {
        Kind k = placed(event.getItemInHand());
        Player p = event.getPlayer();
        if (k == null) {
            ItemStack now = converted(event.getItemInHand());
            if (now != null) { // an old claim block: it becomes the new one in his hand, he places that
                event.setCancelled(true);
                if (event.getHand() == org.bukkit.inventory.EquipmentSlot.OFF_HAND) {
                    p.getInventory().setItemInOffHand(now);
                } else {
                    p.getInventory().setItemInMainHand(now);
                }
                plugin.messages().send(p, "claims.block-converted");
                return;
            }
            if (ours(event.getItemInHand())) { // a kind the owner has taken out of the file: it stays an item
                event.setCancelled(true);
                plugin.messages().send(p, "claims.no-kind", "kind", Messages.literal(String.valueOf(kindOf(event.getItemInHand()))));
            }
            return;
        }
        if (p.isSneaking()) { // Shift + place: a plain block of the game, no claim (beacons, decoration)
            if (k.hidden || !plainItem(event.getItemInHand())) {
                event.setCancelled(true);
                plugin.messages().send(p, k.hidden ? "claims.sneak-hidden" : "claims.sneak-upgraded");
            }
            return;
        }
        if (!p.hasPermission("startyfy.claims.create")) {
            event.setCancelled(true);
        }
    }

    /**
     * The claim is made only when the block really stands: after every other plugin, and never where the server takes the
     * block back (spawn protection and the like). When the claim cannot be made the placing is undone and the item stays.
     */
    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onPlaced(BlockPlaceEvent event) {
        Kind k = placed(event.getItemInHand());
        if (k == null || !event.canBuild() || event.getPlayer().isSneaking()) {
            return;
        }
        Player p = event.getPlayer();
        Block b = event.getBlockPlaced();
        int low = k.height == 0 ? ServerBlocks.minY(b.getWorld()) : Math.max(ServerBlocks.minY(b.getWorld()), b.getY() - k.height);
        int high = k.height == 0 ? b.getWorld().getMaxHeight() - 1 : Math.min(b.getWorld().getMaxHeight() - 1, b.getY() + k.height);
        Box box = new Box(b.getX() - k.radius, low, b.getZ() - k.radius, b.getX() + k.radius, high, b.getZ() + k.radius);
        String name = p.getName().replaceAll("[^\\p{L}\\p{N}_-]", "");
        int n = 1;
        while (claims.index().byName(name + "-" + n) != null) {
            n++;
        }
        Claim c = claims.make(p, name + "-" + n, b.getWorld(), box, new int[] {b.getX(), b.getY(), b.getZ()}, k.id);
        if (c == null) {
            event.setCancelled(true); // the server puts the block back into his hand
            return;
        }
        c.material = b.getType().name();
        ItemMeta hand = event.getItemInHand().getItemMeta();
        Integer worn = hand == null ? null : hand.getPersistentDataContainer().get(wornKey, PersistentDataType.INTEGER);
        Integer bonus = hand == null ? null : hand.getPersistentDataContainer().get(bonusKey, PersistentDataType.INTEGER);
        if (k.durability > 0 && hand != null && ours(event.getItemInHand()) && !hand.getPersistentDataContainer().has(baseKey, PersistentDataType.INTEGER) && k.former > k.durability) {
            bonus = (bonus == null ? 0 : bonus) + k.former - k.durability; // made while the block was stronger
        }
        if (k.durability > 0 && (worn != null && worn > 0 || bonus != null && bonus > 0)) {
            c.bonus = bonus == null ? 0 : Math.max(0, bonus);
            c.wear = worn == null ? 0 : Math.min(max(c) - 1, Math.max(0, worn));
        }
        claims.save();
    }

    /** Looks a kind had in older versions: its claims placed then still stand on them. */
    private static final Map<String, List<String>> FORMER = new java.util.HashMap<>();

    static {
        FORMER.put("protected", java.util.Arrays.asList("REINFORCED_DEEPSLATE", "OBSIDIAN"));
        FORMER.put("unique", java.util.Arrays.asList("MUD_BRICKS", "BRICKS"));
    }

    /** Whether the block at the place of the claim is still its claim block, not something put there later. */
    boolean stands(Claim c, Block b) {
        Kind k = kind(c.kind);
        if (c.material != null) {
            return b.getType().name().equals(c.material);
        }
        if (k == null) {
            return b.getType() != Material.AIR;
        }
        List<String> former = FORMER.get(k.id);
        return b.getType() == k.block || former != null && former.contains(b.getType().name());
    }

    /** Only an owner or an admin may take the block; decided before other plugins. */
    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onBreak(BlockBreakEvent event) {
        Claim c = of(event.getBlock());
        if (c == null || !stands(c, event.getBlock())) {
            return;
        }
        Player p = event.getPlayer();
        if (!c.owns(p.getUniqueId()) && !p.hasPermission(ClaimsModule.ADMIN)) {
            event.setCancelled(true);
            claims.refusals.later(event, () -> plugin.messages().send(p, "claims.block-owner"));
        }
    }

    /**
     * The claim goes with its block, after every other plugin has let the block go. The block comes back as it was, once:
     * only when this break really ended the claim. A block that is not the claim block (the claim outlived it) ends the
     * claim and gives nothing.
     */
    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onBroken(BlockBreakEvent event) {
        Block b = event.getBlock();
        Claim c = of(b);
        if (c == null) {
            return;
        }
        Player p = event.getPlayer();
        boolean real = stands(c, b);
        if (!real) {
            if (claims.index().remove(c)) {
                claims.save();
                plugin.getLogger().info("The claim " + c.name + " had lost its block at " + b.getWorld().getName() + " " + b.getX() + " " + b.getY() + " " + b.getZ() + ", it is removed");
            }
            return;
        }
        Kind k = c.kind == null ? null : kinds.get(c.kind);
        if (!claims.drop(p, c)) {
            return;
        }
        event.setDropItems(false);
        event.setExpToDrop(0);
        if (p.getGameMode() != GameMode.CREATIVE) {
            // never tied to the old claim: it may be sold, whoever places it makes a claim of his own
            b.getWorld().dropItemNaturally(b.getLocation(), k == null || plain && k.price == 0 && k.shape == null && k.silk.isEmpty() && k.durability == 0
                    ? instead(b.getType(), 1) : item(k, p, c.wear, c.bonus, null));
        }
    }

    // ---------------------------------------------------------------- the three first claim blocks, taken out

    /** Kinds of the first version that are gone; their items become the new block of the same material, or a plain block. */
    static final List<String> GONE = java.util.Arrays.asList("small", "middle", "big");

    /** What a block of this material is now: the claim block of that material (iron: the tiny one), else the plain block. */
    ItemStack instead(Material m, int amount) {
        for (Kind k : kinds.values()) {
            if (k.block == m && !k.hidden && k.durability == 0) {
                ItemStack i = item(k, null);
                i.setAmount(amount);
                return i;
            }
        }
        return new ItemStack(m, amount);
    }

    /** The item that an old claim block item is now, or null when it is not one. */
    ItemStack converted(ItemStack i) {
        String id = kindOf(i);
        if (id != null && kinds.containsKey(id)) {
            Kind k = kinds.get(id);
            if (plain && k.durability <= 0 && !k.hidden) { // a claim item of tiers 1-4 from before: now the plain block
                return new ItemStack(k.block, i.getAmount());
            }
            return neutral(i, null); // a block of an older version still naming its old claim
        }
        if (id == null || !GONE.contains(id)) {
            return null;
        }
        return instead(i.getType(), i.getAmount());
    }

    /** Every old claim block item in these contents becomes the new one, the same number. @return how many stacks changed */
    int convert(org.bukkit.inventory.Inventory inv) {
        int n = 0;
        ItemStack[] all = inv.getContents();
        for (int s = 0; s < all.length; s++) {
            ItemStack now = converted(all[s]);
            if (now != null) {
                inv.setItem(s, now);
                n++;
            }
        }
        return n;
    }

    private void convert(Player p) {
        convert(p.getInventory());
        convert(p.getEnderChest());
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onJoin(org.bukkit.event.player.PlayerJoinEvent event) {
        Player p = event.getPlayer();
        plugin.sched().entityLater(p, () -> convert(p), 5L);
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onOpen(org.bukkit.event.inventory.InventoryOpenEvent event) {
        convert(event.getInventory());
        if (event.getPlayer() instanceof Player) {
            convert(((Player) event.getPlayer()).getInventory());
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onHeld(org.bukkit.event.player.PlayerItemHeldEvent event) {
        Player p = event.getPlayer();
        ItemStack now = converted(p.getInventory().getItem(event.getNewSlot()));
        if (now != null) {
            p.getInventory().setItem(event.getNewSlot(), now);
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onPickup(org.bukkit.event.entity.EntityPickupItemEvent event) {
        ItemStack now = converted(event.getItem().getItemStack());
        if (now != null) {
            event.getItem().setItemStack(now);
            return;
        }
        ItemStack neutral = neutral(event.getItem().getItemStack(), event.getEntity().getUniqueId());
        if (neutral != null) {
            event.getItem().setItemStack(neutral);
        }
    }

    /** An item of an older version with the name of its old claim: without the name line, worn and bought durability kept. null = nothing to change. */
    ItemStack neutral(ItemStack i, java.util.UUID taker) {
        ItemMeta m = i == null ? null : i.getItemMeta();
        String name = m == null ? null : m.getPersistentDataContainer().get(nameKey, PersistentDataType.STRING);
        Kind k = name == null ? null : kind(kindOf(i));
        if (k == null) {
            return null;
        }
        Integer worn = m.getPersistentDataContainer().get(wornKey, PersistentDataType.INTEGER);
        Integer bonus = m.getPersistentDataContainer().get(bonusKey, PersistentDataType.INTEGER);
        ItemStack out = item(k, null, worn == null ? 0 : worn, bonus == null ? 0 : bonus, null);
        out.setAmount(i.getAmount());
        return out;
    }

        /** A natural ore mined with Silk Touch becomes the claim block of its kind. */
    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onDrop(BlockDropItemEvent event) {
        if (plain) {
            return; // the ore stays an ore: placed, it is the claim block anyway
        }
        Player p = event.getPlayer();
        ItemStack tool = p.getInventory().getItemInMainHand();
        if (tool == null || !tool.containsEnchantment(Enchantment.SILK_TOUCH)) {
            return;
        }
        for (Item drop : event.getItems()) {
            ItemStack stack = drop.getItemStack();
            if (ours(stack)) {
                continue;
            }
            for (Kind k : kinds.values()) {
                if (k.silk.contains(stack.getType()) && k.silk.contains(event.getBlockState().getType())) {
                    ItemStack block = item(k, p);
                    block.setAmount(stack.getAmount());
                    drop.setItemStack(block);
                    break;
                }
            }
        }
    }

    /** Claim blocks are not ingredients: a claim block cannot be crafted into slabs or ingots. */
    @EventHandler(priority = EventPriority.HIGH)
    public void onCraft(PrepareItemCraftEvent event) {
        Recipe r = event.getRecipe();
        if (r instanceof ShapedRecipe && recipes.contains(((ShapedRecipe) r).getKey())) {
            return;
        }
        boolean back = r instanceof org.bukkit.Keyed && "minecraft".equals(((org.bukkit.Keyed) r).getKey().getNamespace());
        for (ItemStack i : event.getInventory().getMatrix()) {
            if (ours(i) && !(back && reversible(i))) {
                event.getInventory().setResult(null);
                return;
            }
        }

    }

    /** A claim block made from a recipe of the game (9 netherite ingots), never placed, worn or upgraded: it may go back. */
    private boolean reversible(ItemStack i) {
        Kind k = kind(kindOf(i));
        ItemMeta m = i.getItemMeta();
        return k != null && (!k.replaces.isEmpty() || plain && plainKind(i.getType()) == k) && m != null && !m.getPersistentDataContainer().has(wornKey, PersistentDataType.INTEGER)
                && !m.getPersistentDataContainer().has(bonusKey, PersistentDataType.INTEGER);
    }

    /** No upgrades and no wear: the only claim blocks /ps unhide may use up. */
    boolean plainItem(ItemStack i) {
        ItemMeta m = i == null ? null : i.getItemMeta();
        return m != null && !m.getPersistentDataContainer().has(wornKey, PersistentDataType.INTEGER) && !m.getPersistentDataContainer().has(bonusKey, PersistentDataType.INTEGER);
    }

        /** Withers, the dragon, endermen: no mob takes a claim block. */
    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onChange(EntityChangeBlockEvent event) {
        if (is(event.getBlock())) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onBurn(BlockBurnEvent event) {
        if (is(event.getBlock())) {
            event.setCancelled(true);
        }
    }
}
