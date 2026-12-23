package me.tearsmilk.bossfy.service;

import me.tearsmilk.bossfy.ability.AbilityRegistry;
import me.tearsmilk.bossfy.boss.BossRegistry;
import me.tearsmilk.bossfy.boss.BossType;
import me.tearsmilk.bossfy.boss.DamageLedger;
import me.tearsmilk.bossfy.util.Items;
import me.tearsmilk.bossfy.util.Params;
import me.tearsmilk.bossfy.util.Problems;
import org.bukkit.Bukkit;
import org.bukkit.NamespacedKey;
import org.bukkit.Server;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.enchantments.EnchantmentTarget;
import org.bukkit.inventory.ItemFactory;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.LeatherArmorMeta;
import org.junit.BeforeClass;
import org.junit.Test;

import java.io.InputStreamReader;
import java.lang.reflect.Field;
import java.lang.reflect.Proxy;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.UUID;
import java.util.logging.Logger;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

/** Every bundled boss with the rewards, cores and menus. The API here is 1.16.5, so a name that only newer versions know is found. */
public class CatalogTest {

    /** Just enough of a server to make items. */
    @BeforeClass
    public static void server() throws Exception {
        if (Bukkit.getServer() == null) {
            Object meta = proxy((p, m, a) -> answer(p, m.getName(), m.getReturnType(), a), LeatherArmorMeta.class);
            Object factory = proxy((p, m, a) -> m.getName().equals("isApplicable") || m.getName().equals("equals") ? (Object) true
                    : m.getName().equals("updateMaterial") ? a[1] : m.getName().equals("getItemMeta") || m.getName().equals("asMetaFor") ? meta : null, ItemFactory.class);
            Bukkit.setServer((Server) proxy((p, m, a) -> m.getName().equals("getItemFactory") ? factory : m.getName().equals("getLogger") ? Logger.getLogger("test")
                    : m.getReturnType() == String.class ? "test" : answer(p, m.getName(), m.getReturnType(), a), Server.class));
        }
        for (Field f : Enchantment.class.getFields()) {
            if (f.getType() == Enchantment.class && Enchantment.getByKey(((Enchantment) f.get(null)).getKey()) == null) {
                Enchantment.registerEnchantment(new Known(((Enchantment) f.get(null)).getKey()));
            }
        }
    }

    private static Object proxy(java.lang.reflect.InvocationHandler h, Class<?>... types) {
        return Proxy.newProxyInstance(CatalogTest.class.getClassLoader(), types, h);
    }

    private static Object answer(Object self, String name, Class<?> type, Object[] args) {
        return name.equals("clone") ? self : name.equals("equals") ? self == args[0] : type == boolean.class ? (Object) false : type == int.class ? (Object) 0 : null;
    }

    private static final class Known extends Enchantment {
        Known(NamespacedKey key) {
            super(key);
        }

        @Override
        public String getName() {
            return getKey().getKey();
        }

        @Override
        public int getMaxLevel() {
            return 5;
        }

        @Override
        public int getStartLevel() {
            return 1;
        }

        @Override
        public EnchantmentTarget getItemTarget() {
            return EnchantmentTarget.BREAKABLE;
        }

        @Override
        public boolean isTreasure() {
            return false;
        }

        @Override
        public boolean isCursed() {
            return false;
        }

        @Override
        public boolean conflictsWith(Enchantment other) {
            return false;
        }

        @Override
        public boolean canEnchantItem(ItemStack item) {
            return true;
        }
    }

    private static YamlConfiguration yaml(String name) {
        return YamlConfiguration.loadConfiguration(new InputStreamReader(CatalogTest.class.getResourceAsStream("/" + name), StandardCharsets.UTF_8));
    }

    private static BossRegistry bosses(String language) throws Exception {
        org.junit.Assume.assumeTrue("the content is not merged yet", java.util.Arrays.stream(me.tearsmilk.bossfy.content.ContentModule.class.getMethods())
                .anyMatch(m -> m.getName().equals("abilities")));
        AbilityRegistry a = new AbilityRegistry();
        me.tearsmilk.bossfy.content.ContentModule.class.getMethod("abilities", AbilityRegistry.class).invoke(null, a);
        BossRegistry r = new BossRegistry(a);
        me.tearsmilk.bossfy.content.ContentModule.class.getMethod("looks", me.tearsmilk.bossfy.BossFyPlugin.class, BossRegistry.class).invoke(null, null, r);
        Problems p = new Problems(language);
        r.load(yaml("bosses.yml"), p);
        assertEquals(Collections.emptyList(), p.list());
        assertTrue(r.all().size() >= 48);
        return r;
    }

    private static Loot loot(BossType b, Problems p) {
        YamlConfiguration y = yaml("rewards.yml");
        List<Params> from = new ArrayList<>();
        if (b.loot != null) {
            from.add(new Params(b.loot, "bosses.yml, " + b.id + ", loot", p));
        }
        ConfigurationSection theme = y.getConfigurationSection("themes." + b.theme);
        assertNotNull("rewards.yml has nothing for " + b.theme, theme);
        from.add(new Params(theme, "rewards.yml, " + b.theme, p));
        from.add(new Params(y.getConfigurationSection("default"), "rewards.yml, default", p));
        return new Loot(n -> null, from.toArray(new Params[0]));
    }

    @Test
    public void rewardsOfEveryBossAreRightAndFitTheMenu() throws Exception {
        for (BossType b : bosses("ru_ru").all()) {
            Problems p = new Problems("en_en");
            Loot l = loot(b, p);
            assertEquals(b.id, Collections.emptyList(), p.list());
            assertTrue(b.id, l.pool > 0 && l.rolls > 0 && !l.items.isEmpty() && !l.everyone.isEmpty() && l.top.size() >= 3 && !l.lastHit.isEmpty());
            int shown = 1 + l.items.size() + l.everyone.size() + l.lastHit.size();
            for (List<Loot.Entry> of : l.top.values()) {
                shown += of.size();
            }
            assertTrue(b.id + " drops " + shown + " different things, the menu shows 21", shown <= 21);
            assertTrue(b.id + " phases", b.phases.size() <= 7);
            for (List<Loot.Entry> all : lists(l)) {
                for (Loot.Entry e : all) {
                    assertTrue(b.id + ": a command needs a label", e.command == null || !e.label.isEmpty());
                    assertTrue(b.id + ": core " + e.core, e.core == null || e.core.matches("random|own|theme"));
                }
            }
        }
    }

    private static List<List<Loot.Entry>> lists(Loot l) {
        List<List<Loot.Entry>> out = new ArrayList<>(l.top.values());
        out.add(l.items);
        out.add(l.everyone);
        out.add(l.lastHit);
        return out;
    }

    @Test
    public void iconsOfBossesAndMenusExist() throws Exception {
        for (BossType b : bosses("en_en").all()) {
            assertNotNull(b.id + " icon " + b.icon, Items.parse(b.icon));
        }
        YamlConfiguration y = yaml("menus.yml");
        for (String k : y.getKeys(true)) {
            if (y.isString(k)) {
                assertNotNull(k, Items.parse(y.getString(k)));
            }
        }
        for (String t : yaml("bosses.yml").getConfigurationSection("themes").getKeys(false)) {
            assertNotNull(t, y.getString("themes." + t));
        }
    }

    @Test
    public void everyAbilityHasATextForTheMenu() throws Exception {
        for (String language : new String[] {"ru_ru", "en_en"}) {
            YamlConfiguration y = yaml("messages_" + language + ".yml");
            for (BossType b : bosses(language).all()) {
                b.phases.forEach(p -> p.abilities.forEach(a -> assertNotNull(language + " " + a.type, y.getString("abilities." + a.type))));
            }
        }
    }

    /** A core is read without complaint, and money of a called boss is never worth its price. */
    @Test
    public void nobodyEarnsMoneyByBuyingCores() throws Exception {
        YamlConfiguration conf = yaml("config.yml");
        double percent = conf.getDouble("cores.max-money-percent");
        assertTrue(percent > 0 && percent < 100);
        for (BossType b : bosses("ru_ru").all()) {
            Problems p = new Problems("en_en");
            Cores.Core core = new Cores.Core(b.id, b, b.theme, b.name, new Params(b.core != null ? b.core
                    : conf.getConfigurationSection("cores.boss"), b.id, p), 5000, "NETHER_STAR");
            assertEquals(Collections.emptyList(), p.list());
            assertTrue(b.id + " core " + core.price, core.sold && core.price >= conf.getDouble("cores.random.price"));
            Loot l = loot(b, p);
            for (int fighters : new int[] {1, 2, 5, 30}) {
                DamageLedger d = new DamageLedger(fighters * 100);
                UUID last = null;
                for (int i = 0; i < fighters; i++) {
                    d.hit(last = UUID.randomUUID(), "p" + i, 100);
                }
                double sum = 0;
                for (Map.Entry<UUID, List<Loot.Prize>> e : l.roll(d.ranking(), last, new Random(7)).entrySet()) {
                    for (Loot.Prize x : e.getValue()) {
                        sum += x.entry == null || x.entry.money != null ? x.amount : 0;
                    }
                }
                double paid = sum * Rewards.part(sum, conf.getDouble("cores.random.price"), percent);
                assertTrue(b.id + " pays " + paid, paid > 0 && paid < conf.getDouble("cores.random.price"));
            }
        }
    }
}
